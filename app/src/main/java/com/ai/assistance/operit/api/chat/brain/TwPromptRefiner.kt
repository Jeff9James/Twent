package com.ai.assistance.operit.api.chat.brain

import android.content.Context
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.core.config.SystemToolPrompts
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.model.ToolPrompt
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * AI Prompt Refiner for the AI Chat page agent.
 *
 * THE PROBLEM:
 * The AI Chat agent has 100+ tools available. When users give simple prompts like
 * "create a workflow that fetches hackernews and summarizes it", the agent often:
 *   - Hallucinates tool names that don't exist
 *   - Uses wrong parameter formats
 *   - Misses required steps
 *   - Makes up tool configurations
 *
 * THE SOLUTION:
 * This PromptRefiner acts as a "planner" AI that sits between the user and the agent.
 * It takes:
 *   1. The user's simple/natural prompt
 *   2. The FULL list of available tools (names, descriptions, parameters) — dynamically loaded
 * And produces a super-detailed, step-by-step prompt that:
 *   - Names EXACT tools to call (no guessing)
 *   - Specifies EXACT parameter names and value formats
 *   - Breaks complex tasks into ordered steps
 *   - Includes verification steps
 *
 * ARCHITECTURE:
 *   User message → [TwPromptRefiner.refinePrompt()] → Enhanced prompt → Main Agent
 *
 * The refiner uses a FAST, CHEAP model call (low max_tokens, simple task) to avoid
 * adding significant latency.
 */
class TwPromptRefiner(private val context: Context) {

    companion object {
        private const val TAG = "TwPromptRefiner"

        @Volatile private var INSTANCE: TwPromptRefiner? = null

        // Max tokens for the refinement call — keep it fast
        private const val REFINEMENT_MAX_TOKENS = 2000

        // Timeout for the refinement call (ms)
        private const val REFINEMENT_TIMEOUT_MS = 20_000L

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
     * Uses a lightweight AI call to transform the prompt.
     *
     * @param userMessage The original user message
     * @param enhancedAiService The EnhancedAIService to get the AIService from
     * @return The refined prompt, or the original if refinement fails/times out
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

    /**
     * Perform the actual refinement via a lightweight AI call.
     */
    private suspend fun performRefinement(
        userMessage: String,
        enhancedAiService: EnhancedAIService
    ): String? {
        // Get the AIService for CHAT function type
        val aiService = try {
            enhancedAiService.getAIServiceForFunction(FunctionType.CHAT)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to get AIService for refinement", e)
            return null
        }

        // Build the refinement system prompt with DYNAMIC tool catalog
        val systemPrompt = buildRefinementSystemPrompt()

        // Create the chat history with system prompt
        val chatHistory = listOf(
            "system" to systemPrompt
        )

        // Send to the AI service with low token limit for speed
        val responseBuilder = StringBuilder()

        try {
            val responseStream = aiService.sendMessage(
                context = context,
                message = userMessage,
                chatHistory = chatHistory,
                enableThinking = false,
                stream = false, // Non-streaming for faster completion
                onTokensUpdated = { _, _, _ -> }, // Ignore token updates for refinement
                onNonFatalError = { error ->
                    AppLogger.w(TAG, "Refinement non-fatal error: $error")
                }
            )

            // Collect the full response
            responseStream.collect { chunk ->
                responseBuilder.append(chunk)
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "AI service call failed during refinement", e)
            return null
        }

        val refined = responseBuilder.toString().trim()

        // Strip any markdown code fences the model might add
        return stripCodeFences(refined)
    }

    /**
     * Strip markdown code fences from the refined prompt.
     */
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
     * Build the system prompt for the refinement AI.
     * Uses the EXACT tool catalog from SystemToolPrompts — no hardcoded shortcuts.
     */
    private fun buildRefinementSystemPrompt(): String {
        val toolCatalog = buildDynamicToolCatalog()

        return """
You are a PROMPT REFINER. Your ONLY job is to transform a simple user prompt into a super-detailed, step-by-step prompt for an AI agent that has access to many tools.

## RULES:
1. Output ONLY the refined prompt. No explanations, no preamble, no "Here's the refined prompt:".
2. Reference EXACT tool names from the tool catalog below. Do NOT invent tools that don't exist.
3. Specify EXACT parameter names from the tool catalog. Do NOT guess parameters.
4. Break complex tasks into numbered steps with specific tool calls.
5. Include verification steps where applicable (e.g., "verify the file exists by calling read_file").
6. Preserve the user's original intent — do not add requirements they didn't ask for.
7. For workflow creation, specify the FULL node structure with types, names, configs, and connections.
8. For file operations, specify EXACT file paths (use /sdcard/Download/ for user-accessible files).
9. For shell commands, provide the EXACT command to run.
10. Keep the refined prompt CONCISE but COMPLETE. No fluff or filler text.
11. If the user's message is already detailed enough, return it as-is with minimal additions (just add verification steps).

## AVAILABLE TOOL CATALOG (exact names, descriptions, and parameters):
$toolCatalog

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

Step 3: Call get_workflow with that workflow_id to verify it was created correctly with all 3 nodes and 2 connections.

---

User: "search the web for latest AI news and save it to a file"

Refined output:
Complete this task using these tools in order:

Step 1: Call mcp_tool with parameters:
- server: "ddg-search"
- tool: "search"
- params: {"query": "latest AI news today 2024", "max_results": 10}

Step 2: Process the search results and call write_file with parameters:
- path: "/sdcard/Download/ai_news_summary.txt"
- content: A formatted text file with the top AI news results, including titles, snippets, and source URLs

Step 3: Call read_file with path="/sdcard/Download/ai_news_summary.txt" to verify the file was written and is readable.

---

User: "open the settings app and turn on dark mode"

Refined output:
Complete this task using these tools in order:

Step 1: Call start_app with package_name: "com.android.settings" to open the Settings app.

Step 2: Call get_system_setting with setting: "dark_mode" to check the current dark mode state.

Step 3: If dark mode is not enabled, call modify_system_setting with:
- setting: "dark_mode"
- value: "on"

---

Now, refine this user prompt into a detailed, tool-specific prompt. Output ONLY the refined prompt:
""".trimIndent()
    }

    /**
     * Build the tool catalog dynamically from SystemToolPrompts.
     * Uses the EXACT registered tools with their full names, descriptions, and parameters.
     */
    private fun buildDynamicToolCatalog(): String {
        return try {
            val categories = SystemToolPrompts.getAIAllCategoriesEn()
            val sb = StringBuilder()

            for (category in categories) {
                sb.appendLine("### ${category.categoryName}")
                if (category.categoryHeader.isNotBlank()) {
                    sb.appendLine(category.categoryHeader)
                }
                sb.appendLine()

                for (tool in category.tools) {
                    sb.appendLine(tool.toCatalogEntry())
                }

                if (category.categoryFooter.isNotBlank()) {
                    sb.appendLine(category.categoryFooter)
                }
                sb.appendLine()
            }

            sb.toString().trim()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to build dynamic tool catalog, using fallback", e)
            "Error loading tools. Use your general knowledge of the available tools."
        }
    }

    /**
     * Format a single tool as a catalog entry with name, description, and parameters.
     */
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
}
