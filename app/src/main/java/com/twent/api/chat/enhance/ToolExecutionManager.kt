package com.twent.api.chat.enhance

import com.twent.util.AppLogger
import com.twent.core.tools.AIToolHandler
import com.twent.core.tools.StringResultData
import com.twent.core.tools.ToolExecutor
import com.twent.data.model.ToolInvocation
import com.twent.data.model.ToolResult
import com.twent.core.tools.packTool.PackageManager
import com.twent.util.stream.StreamCollector
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import com.twent.data.model.AITool
import com.twent.data.model.ToolParameter
import com.twent.ui.common.displays.MessageContentParser
import com.twent.util.ChatMarkupRegex
import com.twent.util.stream.plugins.StreamXmlPlugin
import com.twent.util.stream.splitBy
import com.twent.util.stream.stream
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow

/** Utility class for managing tool executions */
object ToolExecutionManager {
    private const val TAG = "ToolExecutionManager"

    // ─── Power Toggle: /yolo ───────────────────────────────────────────────────
    // When yoloMode is true, checkToolPermission skips ALL dangerous-command
    // approval checks. Set via TwPowerToggles.handle("/yolo").
    // ──────────────────────────────────────────────────────────────────────────

    @Volatile
    private var yoloMode: Boolean = false

    @JvmStatic
    fun setYoloMode(enabled: Boolean) {
        yoloMode = enabled
        AppLogger.d(TAG, "YOLO mode: $enabled")
    }

    @JvmStatic
    fun isYoloMode(): Boolean = yoloMode

    private fun ensureEndsWithNewline(content: String): String {
        return if (content.endsWith("\n")) content else "$content\n"
    }

    /**
     */
    suspend fun extractToolInvocations(response: String): List<ToolInvocation> {
        val invocations = mutableListOf<ToolInvocation>()
        val content = response

        val charStream = content.stream()
        val plugins = listOf(StreamXmlPlugin())

charStream.splitBy(plugins).collect { group ->
            val chunkContent = StringBuilder()
            group.stream.collect { chunk -> chunkContent.append(chunk) }
            val chunkString = chunkContent.toString()

            if (chunkString.isEmpty()) return@collect

            if ((chunkString.startsWith("<tool") || chunkString.startsWith("<tool_call")) && 
                (chunkString.contains("</tool>") || chunkString.contains("</tool_call>"))) {
                
                // Try XML format first (<tool name="..."><param name="...">...</param></tool>)
                val nameMatch = MessageContentParser.namePattern.find(chunkString)
                val toolName = nameMatch?.groupValues?.get(1)
                
                // If no XML tool name found, try JSON format (<tool_call>{"name": "...", "arguments": {...}}</tool_call>)
                val jsonName = if (toolName.isNullOrEmpty()) {
                    val jsonMatch = ChatMarkupRegex.jsonToolCallPattern.find(chunkString)
                    jsonMatch?.groupValues?.get(1)
                } else toolName
                
                if (jsonName.isNullOrEmpty()) return@collect

                val parameters = mutableListOf<ToolParameter>()
                
                // Try XML param format first
                MessageContentParser.toolParamPattern.findAll(chunkString)
                    .forEach { paramMatch ->
                        val paramName = paramMatch.groupValues[1]
                        val paramValue = paramMatch.groupValues[2]
                        parameters.add(ToolParameter(paramName, unescapeXml(paramValue)))
                    }
                
                // If no XML params found, try JSON arguments format
                if (parameters.isEmpty()) {
                    val jsonArgsMatch = ChatMarkupRegex.jsonArgumentsPattern.find(chunkString)
                    if (jsonArgsMatch != null) {
                        val argsContent = jsonArgsMatch.groupValues[1]
                        // Parse JSON arguments: "key": "value" or "key": number
                        val jsonArgPattern = Regex("""\"(\w+)\"\s*:\s*(?:"([^"]*)"|(\d+\.?\d*)|(\{[\s\S]*?\})|(\[[\s\S]*?\]))""")
                        jsonArgPattern.findAll(argsContent).forEach { argMatch ->
                            val paramName = argMatch.groupValues[1]
                            val paramValue = argMatch.groupValues.getOrNull(3) ?: 
                                        argMatch.groupValues.getOrNull(4) ?: 
                                        argMatch.groupValues.getOrNull(5) ?: 
                                        argMatch.groupValues.getOrNull(6) ?: ""
                            parameters.add(ToolParameter(paramName, paramValue))
                        }
                    }
                }

                val tool = AITool(name = jsonName, parameters = parameters)
                invocations.add(ToolInvocation(tool, chunkString, chunkString.indices))
            }
        }

        AppLogger.d(
            TAG,
            "Found ${invocations.size} tool invocations: ${invocations.map { it.tool.name }}"
        )
        return invocations
    }

    /**
     * Unescapes XML special characters
     * @param input The XML escaped string
     * @return Unescaped string
     */
    private fun unescapeXml(input: String): String {
        var result = input

        if (result.startsWith("<![CDATA[") && result.endsWith("]]>")) {
            result = result.substring(9, result.length - 3)
        }

        if (result.endsWith("]]>")) {
            result = result.substring(0, result.length - 3)
        }

        if (result.startsWith("<![CDATA[")) {
            result = result.substring(9)
        }

        return result.replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
    }

    /**
     * Execute a tool safely, with parameter validation
     *
     * @param invocation The tool invocation to execute
     * @param executor The tool executor to use
     * @return The result of the tool execution
     */
    fun executeToolSafely(invocation: ToolInvocation, executor: ToolExecutor): Flow<ToolResult> {
        val validationResult = executor.validateParameters(invocation.tool)
        if (!validationResult.valid) {
            return flow {
                emit(
                    ToolResult(
                        toolName = invocation.tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Invalid parameters: ${validationResult.errorMessage}"
                    )
                )
            }
        }

        return executor.invokeAndStream(invocation.tool).catch { e ->
            AppLogger.e(TAG, "Tool execution error: ${invocation.tool.name}", e)
            emit(
                ToolResult(
                    toolName = invocation.tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Tool execution error: ${e.message}"
                )
            )
        }
    }

    /**
     * Check if a tool requires permission and verify if it has permission
     *
     * @param toolHandler The AIToolHandler instance to use for permission checks
     * @param invocation The tool invocation to check permissions for
     * @return A pair containing (has permission, error result if no permission)
     */
    suspend fun checkToolPermission(
        toolHandler: AIToolHandler,
        invocation: ToolInvocation
    ): Pair<Boolean, ToolResult?> {
        // ─── /yolo bypass: skip ALL permission checks ──────────────────────────
        if (yoloMode) {
            AppLogger.d(TAG, "YOLO: skipping permission check for ${invocation.tool.name}")
            return Pair(true, null)
        }
        // ─────────────────────────────────────────────────────────────────────

        val hasPromptForPermission = !invocation.rawText.contains("deny_tool")

        if (hasPromptForPermission) {
            val toolPermissionSystem = toolHandler.getToolPermissionSystem()
            val hasPermission = toolPermissionSystem.checkToolPermission(invocation.tool)

            if (!hasPermission) {
                val errorResult =
                    ToolResult(
                        toolName = invocation.tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "User cancelled the tool execution."
                    )

                return Pair(false, errorResult)
            }
        }

        return Pair(true, null)
    }

    /**
     *
     */
    suspend fun executeInvocations(
        invocations: List<ToolInvocation>,
        toolHandler: AIToolHandler,
        packageManager: PackageManager,
        collector: StreamCollector<String>,
        callerName: String? = null,
        callerChatId: String? = null,
        callerCardId: String? = null
    ): List<ToolResult> = coroutineScope {
        withContext(Dispatchers.Default) {
            toolHandler.registerDefaultTools()
        }

        // 1. permissioncheck
        val permittedInvocations = mutableListOf<ToolInvocation>()
        val permissionDeniedResults = mutableListOf<ToolResult>()
        for (invocation in invocations) {
            val (hasPermission, errorResult) = checkToolPermission(toolHandler, invocation)
            if (hasPermission) {
                permittedInvocations.add(invocation)
            } else {
                errorResult?.let {
                    permissionDeniedResults.add(it)
                    val toolResultStatusContent =
                        ConversationMarkupManager.formatToolResultForMessage(it)
                    collector.emit(ensureEndsWithNewline(toolResultStatusContent))
                }
            }
        }

        val injectedInvocations =
            if (callerName.isNullOrBlank() && callerChatId.isNullOrBlank() && callerCardId.isNullOrBlank()) {
                permittedInvocations
            } else {
                val jsPackageNames = packageManager.getAvailablePackages().keys
                permittedInvocations.map { invocation ->
                    val toolNameParts = invocation.tool.name.split(':', limit = 2)
                    val packName = toolNameParts.getOrNull(0)
                    val isJsPackageTool = toolNameParts.size == 2 && packName != null && jsPackageNames.contains(packName)
                    if (!isJsPackageTool) {
                        invocation
                    } else {
                        val updatedParams = invocation.tool.parameters.toMutableList()
                        if (!callerName.isNullOrBlank()) {
                            val hasCallerParam = updatedParams.any { it.name == "__operit_package_caller_name" }
                            if (!hasCallerParam) {
                                updatedParams.add(ToolParameter("__operit_package_caller_name", callerName))
                            }
                        }
                        if (!callerChatId.isNullOrBlank()) {
                            val hasChatIdParam = updatedParams.any { it.name == "__operit_package_chat_id" }
                            if (!hasChatIdParam) {
                                updatedParams.add(ToolParameter("__operit_package_chat_id", callerChatId))
                            }
                        }
                        if (!callerCardId.isNullOrBlank()) {
                            val hasCallerCardParam = updatedParams.any { it.name == "__operit_package_caller_card_id" }
                            if (!hasCallerCardParam) {
                                updatedParams.add(ToolParameter("__operit_package_caller_card_id", callerCardId))
                            }
                        }
                        invocation.copy(
                            tool = invocation.tool.copy(parameters = updatedParams)
                        )
                    }
                }
            }

        val parallelizableToolNames = setOf(
            "list_files", "read_file", "read_file_part", "read_file_full", "file_exists",
            "find_files", "file_info", "grep_code", "query_memory", "calculate", "ffmpeg_info"
        )
        val (parallelInvocations, serialInvocations) = injectedInvocations.partition {
            parallelizableToolNames.contains(
                it.tool.name
            )
        }

        val executionResults = ConcurrentHashMap<ToolInvocation, ToolResult>()

        val parallelJobs = parallelInvocations.map { invocation ->
            async {
                val result = executeAndEmitTool(invocation, toolHandler, packageManager, collector)
                executionResults[invocation] = result
            }
        }

        for (invocation in serialInvocations) {
            val result = executeAndEmitTool(invocation, toolHandler, packageManager, collector)
            executionResults[invocation] = result
        }

        parallelJobs.awaitAll()

        val orderedAggregated = injectedInvocations.mapNotNull { executionResults[it] }

        permissionDeniedResults + orderedAggregated
    }

    /**
     */
    private suspend fun executeAndEmitTool(
        invocation: ToolInvocation,
        toolHandler: AIToolHandler,
        packageManager: PackageManager,
        collector: StreamCollector<String>
    ): ToolResult {
        val toolName = invocation.tool.name
        val executor = toolHandler.getToolExecutorOrActivate(toolName)
        if (executor == null) {
            val errorMessage =
                buildToolNotAvailableErrorMessage(toolName, packageManager, toolHandler)
            val notAvailableContent =
                ConversationMarkupManager.createToolNotAvailableError(toolName, errorMessage)
            collector.emit(ensureEndsWithNewline(notAvailableContent))
            return ToolResult(
                toolName = toolName,
                success = false,
                result = StringResultData(""),
                error = errorMessage
            )
        }

        val collectedResults = mutableListOf<ToolResult>()
        executeToolSafely(invocation, executor).collect { result ->
            collectedResults.add(result)
            // Suppress NEEDS_AUTH signals from chat stream — processToolResults handles them
            if (result.error?.startsWith(com.twent.core.tools.composio.ComposioToolExecutor.NEEDS_AUTH_PREFIX) != true) {
                val toolResultStatusContent =
                    ConversationMarkupManager.formatToolResultForMessage(result)
                collector.emit(ensureEndsWithNewline(toolResultStatusContent))
            }
        }

        if (collectedResults.isEmpty()) {
            return ToolResult(
                toolName = invocation.tool.name,
                success = false,
                result = StringResultData(""),
                error = "The tool execution returned no results."
            )
        }

        val lastResult = collectedResults.last()
        val combinedResultString = collectedResults.joinToString("\n") { res ->
            (if (res.success) res.result.toString() else "Step error: ${res.error ?: "Unknown error"}").trim()
        }.trim()

        return ToolResult(
            toolName = invocation.tool.name,
            success = lastResult.success,
            result = StringResultData(combinedResultString),
            error = lastResult.error
        )
    }

    /**
     */
    private suspend fun buildToolNotAvailableErrorMessage(
        toolName: String,
        packageManager: PackageManager,
        toolHandler: AIToolHandler
    ): String {
        return when {
            toolName.contains('.') && !toolName.contains(':') -> {
                val parts = toolName.split('.', limit = 2)
                "Tool invocation syntax error: for tools inside a package, use the 'packName:toolName' format instead of '${toolName}'. You may want to call '${parts.getOrNull(0)}:${parts.getOrNull(1)}'."
            }

            toolName.contains(':') -> {
                val parts = toolName.split(':', limit = 2)
                val packName = parts[0]
                val toolNamePart = parts.getOrNull(1) ?: ""
                val isJsPackageAvailable = packageManager.getAvailablePackages().containsKey(packName)
                val isMcpServerAvailable = packageManager.getAvailableServerPackages().containsKey(packName)
                val isAvailable = isJsPackageAvailable || isMcpServerAvailable

                if (!isAvailable) {
                    "The tool package or MCP server '$packName' does not exist."
                } else {
                    val packageTools =
                        packageManager.getPackageTools(packName)?.tools ?: emptyList()
                    val isAdviceTool = packageTools.any { it.advice && it.name == toolNamePart }
                    val isPackageActivated = packageTools
                        .filter { !it.advice }
                        .any { toolHandler.getToolExecutor("$packName:${it.name}") != null }

                    if (isAdviceTool) {
                        "Tool '$toolNamePart' is an advice-only entry in package '$packName' and is not executable."
                    } else if (isPackageActivated) {
                        "Tool '$toolNamePart' does not exist in tool package '$packName'. Available tools can be listed in the system prompt."
                    } else {
                        "Tool package '$packName' is not activated. Auto-activation was attempted but failed, or tool '$toolNamePart' does not exist. Check available packages in the system prompt."
                    }
                }
            }

            else -> {
                val isPackageName = packageManager.getAvailablePackages().containsKey(toolName)
                if (isPackageName) {
                    "Error: '$toolName' is a tool package, not a tool. Packages are automatically available — use 'packageName:toolName' format to call package tools."
                } else {
                    "Tool '${toolName}' is unavailable or does not exist. If this is a tool inside a package, call it using the 'packName:toolName' format."
                }
            }
        }
    }

}
