package com.ai.assistance.operit.api.chat.brain

import android.content.Context
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.core.config.SystemToolPrompts
import com.ai.assistance.operit.core.tools.mcp.MCPManager
import com.ai.assistance.operit.core.tools.skill.SkillManager
import com.ai.assistance.operit.data.integration.ComposioApiService
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.ToolPrompt
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * AI Prompt Refiner for the AI Chat page agent.
 *
 * THE PROBLEM:
 * The AI Chat agent has 100+ tools available. When users give simple prompts,
 * the agent often hallucinates tool names, MCP servers, skills, or Composio
 * integrations that don't exist.
 *
 * THE SOLUTION:
 * This PromptRefiner acts as a "planner" AI that sits between the user and the agent.
 * It receives the FULL context of what's actually available:
 *   1. All registered system tools (exact names, descriptions, parameters)
 *   2. All installed skills (name + description)
 *   3. All connected MCP servers and their tools
 *   4. All connected Composio integrations
 *   5. The user's prompt
 * And produces a super-detailed, step-by-step prompt that references ONLY
 * tools, skills, MCP servers, and integrations that actually exist.
 *
 * ARCHITECTURE:
 *   User message → [TwPromptRefiner.refinePrompt()] → Enhanced prompt → Main Agent
 */
class TwPromptRefiner(private val context: Context) {

    companion object {
        private const val TAG = "TwPromptRefiner"

        @Volatile private var INSTANCE: TwPromptRefiner? = null

        // Timeout for the refinement call (ms)
        private const val REFINEMENT_TIMEOUT_MS = 30_000L

        fun getInstance(context: Context): TwPromptRefiner {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TwPromptRefiner(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    /**
     * Always refine — every user message benefits from tool-aware prompt expansion.
     */
    fun shouldRefine(userMessage: String): Boolean = true

    /**
     * Refine a user prompt into a detailed, tool-aware prompt.
     */
    suspend fun refinePrompt(
        userMessage: String,
        enhancedAiService: EnhancedAIService
    ): String {
        return withContext(Dispatchers.IO) {
            try {
                val result = withTimeoutOrNull(REFINEMENT_TIMEOUT_MS) {
                    performRefinement(userMessage, enhancedAiService)
                }

                if (result != null && result.isNotBlank() && result.length > userMessage.length * 1.2) {
                    AppLogger.d(TAG, "Prompt refined successfully: ${userMessage.length} -> ${result.length} chars")
                    result
                } else {
                    AppLogger.d(TAG, "Refinement returned insufficient expansion, using original")
                    userMessage
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Prompt refinement failed, using original", e)
                userMessage
            }
        }
    }

    private suspend fun performRefinement(
        userMessage: String,
        enhancedAiService: EnhancedAIService
    ): String? {
        val aiService = try {
            enhancedAiService.getAIServiceForFunction(FunctionType.CHAT)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to get AIService for refinement", e)
            return null
        }

        val systemPrompt = buildRefinementSystemPrompt()

        val chatHistory = listOf("system" to systemPrompt)

        val responseBuilder = StringBuilder()

        try {
            val responseStream = aiService.sendMessage(
                context = context,
                message = userMessage,
                chatHistory = chatHistory,
                enableThinking = false,
                stream = false,
                onTokensUpdated = { _, _, _ -> },
                onNonFatalError = { error ->
                    AppLogger.w(TAG, "Refinement non-fatal error: $error")
                }
            )

            responseStream.collect { chunk ->
                responseBuilder.append(chunk)
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "AI service call failed during refinement", e)
            return null
        }

        val refined = responseBuilder.toString().trim()
        return stripCodeFences(refined)
    }

    private fun stripCodeFences(text: String): String {
        var result = text.trim()
        if (result.startsWith("```")) {
            result = result.replaceFirst(Regex("^```\\w*\\n?"), "")
        }
        if (result.endsWith("```")) {
            result = result.removeSuffix("```").trimEnd()
        }
        return result
    }

    /**
     * Build the full system prompt with ALL available context:
     * tools, skills, MCP servers, and Composio integrations.
     */
    private suspend fun buildRefinementSystemPrompt(): String {
        val toolCatalog = buildDynamicToolCatalog()
        val skillsCatalog = buildSkillsCatalog()
        val mcpCatalog = buildMcpCatalog()
        val composioCatalog = buildComposioCatalog()

        return """
You are a PROMPT REFINER. Your ONLY job is to transform a simple user prompt into a super-detailed, step-by-step prompt for an AI agent.

## CRITICAL RULES:
1. Output ONLY the refined prompt. No explanations, no preamble.
2. You may ONLY reference tools, skills, MCP servers, and Composio integrations listed below. NEVER invent or assume one exists.
3. If the user asks to use something that is NOT listed below, explicitly state in the refined prompt that it is not available and suggest alternatives from what IS listed.
4. Specify EXACT tool names and EXACT parameter names from the catalog. Do NOT guess.
5. Break complex tasks into numbered steps with specific tool calls.
6. Include verification steps where applicable.
7. Preserve the user's original intent — do not add requirements they didn't ask for.
8. For workflow creation, specify the FULL node structure with types, names, configs, and connections.
9. For file operations, specify EXACT file paths (use /sdcard/Download/ for user-accessible files).
10. For shell commands, provide the EXACT command to run.
11. For MCP tool calls, use server name and tool name EXACTLY as listed in the MCP section below.
12. For skill usage, use skill name EXACTLY as listed in the Skills section below.
13. For Composio integrations, use toolkit name EXACTLY as listed in the Composio section below.

## AVAILABLE TOOLS (exact names, descriptions, and parameters):
$toolCatalog

## INSTALLED SKILLS:
$skillsCatalog

## CONNECTED MCP SERVERS AND THEIR TOOLS:
$mcpCatalog

## CONNECTED COMPOSIO INTEGRATIONS:
$composioCatalog

## EXAMPLES:

User: "create a workflow that fetches hackernews and summarizes it, triggered manually by me"

Refined output:
Create a workflow with this exact structure using these tools in order:

Step 1: Call create_workflow with these parameters:
- name: "HackerNews Digest"
- description: "Fetches top HackerNews stories and summarizes them with AI"
- nodes: A JSON array containing these nodes:
  a. {type: "trigger", name: "Manual Start", config: {triggerType: "manual"}}
  b. {type: "execute_shell", name: "Fetch RSS", config: {command: "curl -s 'https://news.ycombinator.com/rss' | head -100", timeout_seconds: 30}}
  c. {type: "ai", name: "Summarize News", config: {prompt: "Summarize these HackerNews headlines into 5 concise bullet points:\n\n{Fetch RSS.output}", temperature: 0.3}}
- connections: [{from: "Manual Start", to: "Fetch RSS"}, {from: "Fetch RSS", to: "Summarize News"}]

Step 2: After creation, call trigger_workflow with the workflow_id returned from step 1 to test it.

Step 3: Call get_workflow with that workflow_id to verify it was created correctly.

---

Now, refine this user prompt into a detailed, tool-specific prompt. Output ONLY the refined prompt:
""".trimIndent()
    }

    // ─── TOOL CATALOG (from SystemToolPrompts) ─────────────────────────────

    private fun buildDynamicToolCatalog(): String {
        return try {
            val categories = SystemToolPrompts.getAIAllCategoriesEn()
            val sb = StringBuilder()

            for (category in categories) {
                sb.appendLine("### ${category.categoryName}")
                sb.appendLine()

                for (tool in category.tools) {
                    sb.appendLine(tool.toCatalogEntry())
                }
                sb.appendLine()
            }

            sb.toString().trim()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to build dynamic tool catalog", e)
            "(Error loading tools)"
        }
    }

    private fun ToolPrompt.toCatalogEntry(): String {
        val sb = StringBuilder()
        sb.append("- $name: $description")

        val params = parametersStructured
        if (params != null && params.isNotEmpty()) {
            sb.append("\n  Parameters:")
            for (p in params) {
                val req = if (p.required) "required" else "optional"
                val default = if (p.default != null) ", default: ${p.default}" else ""
                sb.append("\n    - ${p.name} (${p.type}, $req$default): ${p.description}")
            }
        } else if (parameters.isNotBlank()) {
            sb.append("\n  Parameters: $parameters")
        }

        if (details.isNotBlank()) {
            sb.append("\n  Details: $details")
        }
        if (notes.isNotBlank()) {
            sb.append("\n  Notes: $notes")
        }

        return sb.toString()
    }

    // ─── SKILLS CATALOG ────────────────────────────────────────────────────

    private fun buildSkillsCatalog(): String {
        return try {
            val skills = SkillManager.getInstance(context).getAvailableSkills()
            if (skills.isEmpty()) {
                return "(No skills installed)"
            }

            val sb = StringBuilder()
            sb.appendLine("The following skills are INSTALLED and AVAILABLE. Use `use_skill` tool to invoke them:")
            sb.appendLine()

            for ((name, pkg) in skills) {
                sb.appendLine("- $name: ${pkg.description}")
            }

            sb.toString().trim()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to load skills catalog", e)
            "(Error loading skills)"
        }
    }

    // ─── MCP SERVERS CATALOG ───────────────────────────────────────────────

    private fun buildMcpCatalog(): String {
        return try {
            val mcpManager = MCPManager.getInstance(context)
            val servers = mcpManager.getRegisteredServers()

            if (servers.isEmpty()) {
                return "(No MCP servers connected)"
            }

            val sb = StringBuilder()
            sb.appendLine("The following MCP servers are CONNECTED. Use `mcp_tool` tool with server and tool names EXACTLY as shown:")
            sb.appendLine()

            for ((name, config) in servers) {
                sb.appendLine("### MCP Server: $name")
                if (config.description.isNotBlank()) {
                    sb.appendLine("  Description: ${config.description}")
                }
                sb.appendLine("  Transport: ${config.transportType}")

                // Try to discover tools for this server
                try {
                    val client = mcpManager.getOrCreateClient(name)
                    if (client != null) {
                        val tools = runBlocking { client.getTools() }
                        if (tools.isNotEmpty()) {
                            sb.appendLine("  Tools:")
                            for (toolJson in tools) {
                                val toolName = toolJson.optString("name", "unknown")
                                val toolDesc = toolJson.optString("description", "")
                                sb.appendLine("    - $toolName: $toolDesc")

                                // Show input schema if available
                                val schema = toolJson.optJSONObject("inputSchema")
                                if (schema != null) {
                                    val props = schema.optJSONObject("properties")
                                    if (props != null) {
                                        val required = schema.optJSONArray("required")
                                        val paramList = mutableListOf<String>()
                                        val keys = props.keys()
                                        while (keys.hasNext()) {
                                            val key = keys.next()
                                            val prop = props.optJSONObject(key) ?: continue
                                            val type = prop.optString("type", "string")
                                            val desc = prop.optString("description", "")
                                            val isReq = required?.toString()?.contains(key) == true
                                            val reqStr = if (isReq) "required" else "optional"
                                            paramList.add("      - $key ($type, $reqStr): $desc")
                                        }
                                        if (paramList.isNotEmpty()) {
                                            sb.appendLine("    Parameters:")
                                            paramList.forEach { sb.appendLine(it) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    sb.appendLine("  (Could not discover tools: ${e.message})")
                }

                sb.appendLine()
            }

            sb.toString().trim()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to load MCP catalog", e)
            "(Error loading MCP servers)"
        }
    }

    // ─── COMPOSIO INTEGRATIONS CATALOG ─────────────────────────────────────

    private suspend fun buildComposioCatalog(): String {
        return try {
            val composio = ComposioApiService.getInstance(context)
            if (!composio.isConfigured()) {
                return "(Composio not configured — no API key set)"
            }

            val connectionsResult = composio.listConnectionsAllStatuses()
            val connections = connectionsResult.getOrElse {
                AppLogger.w(TAG, "Failed to list Composio connections: ${it.message}")
                emptyList()
            }

            if (connections.isEmpty()) {
                return "(No Composio integrations connected)"
            }

            val sb = StringBuilder()
            sb.appendLine("The following Composio integrations are CONNECTED. Use `composio_execute_tool` with toolkit name EXACTLY as shown:")
            sb.appendLine()

            // Group by toolkit
            val byToolkit = connections.groupBy { it.toolkit }
            for ((toolkit, conns) in byToolkit) {
                val active = conns.filter { it.status == "ACTIVE" }
                val other = conns.filter { it.status != "ACTIVE" }

                sb.appendLine("- Toolkit: $toolkit")
                if (active.isNotEmpty()) {
                    sb.appendLine("  Active accounts: ${active.joinToString(", ") { it.accountName }}")
                }
                if (other.isNotEmpty()) {
                    sb.appendLine("  Inactive/errored: ${other.joinToString(", ") { "${it.accountName} (${it.status})" }}")
                }
            }

            sb.appendLine()
            sb.appendLine("Use `composio_list_toolkits` to see all available toolkits, `composio_get_toolkit_docs` to see available actions for a toolkit.")

            sb.toString().trim()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to load Composio catalog", e)
            "(Error loading Composio integrations)"
        }
    }
}
/home/engine/.bashrc: line 1: syntax error near unexpected token `('
/home/engine/.bashrc: line 1: `. /etc/profile.d/workload-containment.shn# ~/.bashrc: executed by bash(1) for non-login shells.'
/home/engine/.bashrc: line 1: syntax error near unexpected token `('
/home/engine/.bashrc: line 1: `. /etc/profile.d/workload-containment.shn# ~/.bashrc: executed by bash(1) for non-login shells.'
/home/engine/.bashrc: line 1: syntax error near unexpected token `('
/home/engine/.bashrc: line 1: `. /etc/profile.d/workload-containment.shn# ~/.bashrc: executed by bash(1) for non-login shells.'
/home/engine/.bashrc: line 1: syntax error near unexpected token `('
/home/engine/.bashrc: line 1: `. /etc/profile.d/workload-containment.shn# ~/.bashrc: executed by bash(1) for non-login shells.'
/home/engine/.bashrc: line 1: syntax error near unexpected token `('
/home/engine/.bashrc: line 1: `. /etc/profile.d/workload-containment.shn# ~/.bashrc: executed by bash(1) for non-login shells.'
/home/engine/.bashrc: line 1: syntax error near unexpected token `('
/home/engine/.bashrc: line 1: `. /etc/profile.d/workload-containment.shn# ~/.bashrc: executed by bash(1) for non-login shells.'
