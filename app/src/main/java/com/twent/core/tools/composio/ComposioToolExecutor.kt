package com.twent.core.tools.composio

import android.content.Context
import com.twent.data.integration.ComposioApiService
import com.twent.data.integration.ToolExecutionResponse
import com.twent.data.integration.IntegrationRepository
import com.twent.data.integration.model.AccountStatus
import com.twent.data.integration.model.ConnectedAccount
import com.twent.util.AppLogger
import com.twent.core.tools.StringResultData
import com.twent.core.tools.ToolExecutor
import com.twent.data.model.AITool
import com.twent.data.model.ToolResult
import com.twent.data.model.ToolValidationResult
import com.twent.data.preferences.ApiPreferences
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/**
 * Composio tool executor — bridges the AI Chat agent to Composio's 100+ integration tools.
 *
 * Architecture mirrors MCPToolExecutor:
 * - composio_tool(toolkit="github", tool="create_issue", params={...})
 * - Executor looks up connected accounts → picks the right auth → calls Composio REST API
 *
 * Connected accounts from IntegrationRepository carry the Composio account IDs (ca_xxx)
 * which the ComposioApiService uses to route authenticated API calls.
 */
class ComposioToolExecutor(private val context: Context) : ToolExecutor {

    companion object {
        private const val TAG = "ComposioToolExecutor"

        /**
         * Error prefix returned when a toolkit has no connected account.
         * The chat UI detects this prefix and shows an on-the-fly auth dialog
         * instead of displaying a raw error to the user.
         * Format: "NEEDS_AUTH:<toolkit_slug>"
         */
        const val NEEDS_AUTH_PREFIX = "NEEDS_AUTH:"

        /**
         * Pending retry state for on-the-fly auth.
         * When the user triggers auth from the chat UI, we store the original
         * AITool + toolkit slug here. After the user completes auth in the browser,
         * the chat UI calls [completePendingRetry] to re-execute the tool.
         */
        data class PendingAuthRetry(
            val tool: AITool,
            val toolkitSlug: String,
            val onRetry: suspend (AITool) -> Unit
        )

        @Volatile
        var pendingAuthRetry: PendingAuthRetry? = null
            private set

        /**
         * Deferred that lets processToolResults() suspend until auth completes.
         * Completed with the toolkit slug on success, or null on cancel/timeout.
         */
        @Volatile
        var authCompletionDeferred: kotlinx.coroutines.CompletableDeferred<String?>? = null

        /**
         * Store a pending retry. Called by the chat UI when the user taps "Connect"
         * on the NEEDS_AUTH dialog.
         */
        fun storePendingRetry(tool: AITool, toolkitSlug: String, onRetry: suspend (AITool) -> Unit) {
            pendingAuthRetry = PendingAuthRetry(tool, toolkitSlug, onRetry)
            AppLogger.d(TAG, "Stored pending auth retry for toolkit '$toolkitSlug'")
        }

        /**
         * Complete the pending retry by re-executing the tool.
         * Called by the chat UI after the user returns from browser auth.
         */
        suspend fun completePendingRetry(): Boolean {
            val retry = pendingAuthRetry ?: return false
            pendingAuthRetry = null
            AppLogger.d(TAG, "Completing pending auth retry for toolkit '${retry.toolkitSlug}'")
            return try {
                retry.onRetry(retry.tool)
                true
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to complete pending auth retry", e)
                false
            }
        }

        /**
         * Clear the pending retry (e.g. if user cancels the auth dialog).
         */
        fun clearPendingRetry() {
            pendingAuthRetry = null
            authCompletionDeferred = null
            AppLogger.d(TAG, "Cleared pending auth retry and completion deferred")
        }
    }

    private val composioApi: ComposioApiService by lazy {
        ComposioApiService.getInstance(context)
    }

    private val integrationRepo: IntegrationRepository by lazy {
        IntegrationRepository.getInstance(context)
    }

    private val apiPreferences: ApiPreferences by lazy {
        ApiPreferences.getInstance(context)
    }

    /**
     * Local user ID for Composio API calls.
     * Previously delegated to com.twent.voice.utilities.UserIdManager,
     * which has been deleted. Now uses SharedPreferences for persistence.
     */
    private fun getOrCreateUserId(): String {
        val prefs = context.getSharedPreferences("composio_prefs", Context.MODE_PRIVATE)
        var userId = prefs.getString("user_id", null)
        if (userId == null) {
            userId = "user_${java.util.UUID.randomUUID().toString().take(8)}"
            prefs.edit().putString("user_id", userId).apply()
        }
        return userId
    }

    /** Parse the raw tool parameter string value into appropriate types */
    private fun parseParamValue(value: String, expectedType: String?): Any {
        return when (expectedType?.lowercase()) {
            "integer", "number" -> value.toIntOrNull() ?: value
            "boolean"          -> value.toBooleanStrictOrNull() ?: value
            "array",  "object" -> try {
                val json = JSONObject(value)
                val map = mutableMapOf<String, Any>()
                json.keys().forEach { key -> map[key] = json.get(key) }
                map
            } catch (_: Exception) { value }
            else                  -> value
        }
    }

    /** Truncate result strings to avoid token overflow */
    private suspend fun truncateResult(result: String): String {
        val maxLen = apiPreferences.getMaxTextResultLength()
        return if (result.length <= maxLen) result
        else result.substring(0, maxLen) +
            "\n\n[... Result truncated. ${result.length - maxLen} additional characters omitted.]"
    }

    data class ResolvedAccount(val accountId: String, val entityId: String)
/**
     * Find the best connected account for a given toolkit slug.
     *
     * IMPORTANT: reads directly from Composio API (via listConnections), NOT from local JSON files.
     * Local JSON files are only written by the OAuth callback handler, which doesn't exist in this app.
     * loadIntegrations() also reads from Composio API directly — this must match that behavior.
     *
     * Composio v3 requires BOTH account_id AND user_id (entity_id) when executing tools.
     * The user_id was passed to Composio when the connection was created via createAuthLink.
     * Composio returns it in the connected_accounts list response as "user_id".
     *
     * We fetch BOTH active AND non-active (EXPIRED, REVOKED, ERROR) connections and look for
     * the best match. entity_id is required — must come from Composio's user_id or local UserIdManager.
     */
    private suspend fun findAccountForToolkit(toolkit: String): ResolvedAccount? {
        // Get ALL connections (not just ACTIVE) so we can detect stale ones too
        val connectionsResult = composioApi.listConnectionsAllStatuses()
        val connections = connectionsResult.getOrNull()

        val target = toolkit.lowercase()

        // Try to find an ACTIVE connection first, then fall back to any connection
        var connection = connections?.firstOrNull { conn ->
            val connToolkit = conn.toolkit.lowercase()
            connToolkit == target ||
            connToolkit.contains(target) ||
            connToolkit.endsWith("_$target") ||
            connToolkit == "composio_$target"
        }

        // If no match yet, try again with broader matching (in case toolkit name has underscores)
        if (connection == null && connections != null) {
            AppLogger.d(TAG, "No exact toolkit match for '$target', trying substring match across ${connections.size} connections")
            connection = connections.firstOrNull { conn ->
                val connToolkit = conn.toolkit.lowercase()
                connToolkit.contains(target) || target.contains(connToolkit)
            }
        }

        if (connection == null) {
            AppLogger.w(TAG, "No Composio connection found for toolkit '$target'. Available: ${connections?.map { "\"${it.toolkit}\" (${it.status})" }}")
            return null
        }

        // accountId: use the Composio connection ID (ca_xxx)
        val accountId = connection.id

        // entityId: MUST be provided. Try in order:
        // 1. Composio's user_id field (set at auth time)
        // 2. Local UserIdManager as fallback
        // NOTE: if user_id is null/blank in Composio's response, the connection was created
        // without passing a user_id during the OAuth flow — the fallback will NOT match
        // what Composio stored, and the tool will fail with 1811. In that case the user
        // needs to reconnect from the Integrations page so the new auth includes user_id.
        val localUserId = getOrCreateUserId()
        val entityId = connection.userId?.takeIf { it.isNotBlank() } ?: run {
            // user_id wasn't in the list response — try fetching the individual connection directly
            AppLogger.w(TAG, "user_id missing from list, fetching connection '${connection.id}' details directly...")
            val detailResult = composioApi.getConnectionDetails(connection.id)
            val detailUserId = detailResult.getOrNull()
            if (!detailUserId.isNullOrBlank()) {
                AppLogger.d(TAG, "Got user_id from connection details: '$detailUserId'")
                detailUserId
            } else {
                AppLogger.w(TAG, "No user_id from details either. Using local UserIdManager fallback ('$localUserId'). If tool fails with 1811, reconnect Gmail from Integrations page.")
                localUserId
            }
        }

        AppLogger.d(TAG, "Resolved account for '$toolkit': accountId=$accountId, entityId=$entityId, status=${connection.status}")
        return ResolvedAccount(accountId, entityId)
    }

    /** Check if Composio API is configured */
    private fun checkConfigured(): Boolean {
        if (!composioApi.isConfigured()) {
            AppLogger.w(TAG, "Composio API key not configured")
            return false
        }
        return true
    }

    override fun invoke(tool: AITool): ToolResult {
        // --- Step 1: Extract parameters ---
        // Accept both old names (toolkit/tool/params) and new names (tool_name/parameters)
        val toolkitParam = tool.parameters.find { it.name == "toolkit" || it.name == "toolkit_slug" }?.value
        val toolNameParam = tool.parameters.find { it.name == "tool" || it.name == "tool_name" }?.value
        val paramsParam = tool.parameters.find { it.name == "params" || it.name == "parameters" }?.value

        if (toolNameParam.isNullOrBlank()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Missing required parameter: 'tool' (the Composio tool name, e.g. 'github_create_issue')"
            )
        }

        // --- Step 2: Parse params JSON into Map<String, Any> ---
        val parameters: Map<String, Any> = if (!paramsParam.isNullOrBlank()) {
            try {
                val json = JSONObject(paramsParam)
                val map = mutableMapOf<String, Any>()
                json.keys().forEach { key -> map[key] = json.get(key) }
                map
            } catch (e: Exception) {
                return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Failed to parse 'params' as JSON object: ${e.message}"
                )
            }
        } else emptyMap()

// --- Step 3: Resolve account ID and entity ID ---
        val resolvedAccount = if (!toolkitParam.isNullOrBlank()) {
            runBlocking { findAccountForToolkit(toolkitParam) }
        } else null

        val accountId: String? = resolvedAccount?.accountId
        val entityId: String? = resolvedAccount?.entityId?.takeIf { it.isNotBlank() }

        if (resolvedAccount != null) {
            AppLogger.d(TAG, "Found account for toolkit '$toolkitParam': accountId=${resolvedAccount.accountId}, entityId=${resolvedAccount.entityId}")
            if (accountId != null && entityId != null) {
                AppLogger.d(TAG, "Will execute with account_id=$accountId and entity_id=$entityId")
            } else if (accountId != null) {
                AppLogger.w(TAG, "Connected account found but entityId is empty — tool may fail with 1811. User needs to re-authenticate from Integrations page.")
            }
        } else {
            AppLogger.w(TAG, "No active connected account found for toolkit '$toolkitParam'. Proceeding without account ID (unauthenticated tool call).")
        }

        // --- Step 4: Execute via Composio REST API ---
        if (!checkConfigured()) {
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "Composio API key not configured. Please add COMPOSIO_API_KEY to your BuildConfig/local.properties."
            )
        }

        // If there is NO connected account at all, we can't call authenticated tools.
        // (entityId can be blank when no account is found — this is handled by the fallback above.)
        if (accountId == null) {
            AppLogger.w(TAG, "No connected account found for toolkit '$toolkitParam'. Returning NEEDS_AUTH signal for on-the-fly auth.")
            // Return a structured error with NEEDS_AUTH prefix so the chat UI can intercept it
            // and show an on-the-fly auth dialog instead of a raw error.
            val toolkitSlug = toolkitParam ?: "unknown"
            // Store the pending retry so the auth flow can re-execute after the user authenticates.
            // The onRetry callback re-invokes this executor with the same tool.
            storePendingRetry(tool, toolkitSlug) { t -> invoke(t) }
            return ToolResult(
                toolName = tool.name,
                success = false,
                result = StringResultData(""),
                error = "$NEEDS_AUTH_PREFIX$toolkitSlug"
            )
        }

        return runBlocking {
            val execResult = composioApi.executeTool(
                toolName = toolNameParam,
                parameters = parameters,
                accountId = accountId,
                entityId = entityId ?: ""
            )

            execResult.fold(
                onSuccess = { response ->
                    if (!response.success) {
                        ToolResult(
                            toolName = tool.name,
                            success = false,
                            result = StringResultData(""),
                            error = response.error ?: "Composio tool reported failure"
                        )
                    } else {
                        val resultText = extractComposioResult(response)
                        val truncated = truncateResult(resultText)
                        ToolResult(
                            toolName = tool.name,
                            success = true,
                            result = StringResultData(truncated),
                            error = null
                        )
                    }
                },
                onFailure = { error ->
                    AppLogger.e(TAG, "Composio tool execution failed: ${error.message}", error)
                    ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Composio API error: ${error.message}"
                    )
                }
            )
        }
    }

    /**
     * Extract readable text from Composio's ToolExecutionResponse.
     * The API returns a `result` String field — try to parse as JSON for pretty-printing.
     */
    private fun extractComposioResult(response: ToolExecutionResponse): String {
        val raw: String = response.result?.toString() ?: ""

        if (raw.isBlank()) {
            return response.data ?: "OK"
        }

        // Try to pretty-print JSON for readability
        return try {
            val jsonObj = org.json.JSONObject(raw)
            val pretty = jsonObj.toString(2)
            val additionalData = response.data ?: ""
            if (additionalData.isNotBlank()) "$pretty\n\nAdditional data: $additionalData"
            else pretty
        } catch (_: Exception) {
            // Not JSON — return as-is
            if (raw.isNotBlank()) raw
            else response.data ?: "OK"
        }
    }

    override fun validateParameters(tool: AITool): ToolValidationResult {
        val toolName = tool.parameters.find { it.name == "tool" }?.value
        if (toolName.isNullOrBlank()) {
            return ToolValidationResult(
                valid = false,
                errorMessage = "Missing required parameter: 'tool'"
            )
        }
        return ToolValidationResult(valid = true)
    }
}
