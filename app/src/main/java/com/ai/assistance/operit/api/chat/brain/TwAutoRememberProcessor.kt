package com.ai.assistance.operit.api.chat.brain

import android.content.Context
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.api.chat.llmprovider.AIServiceFactory
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.preferences.ApiPreferences
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONArray

/**
 * Data class representing a single memory operation extracted by the LLM.
 */
data class TwAutoRememberOperation(
    val action: String, // "create", "update", "delete"
    val title: String,
    val content: String,
    val category: String = "general",
    val importance: Int = 5,
    val tags: List<String> = emptyList(),
    val entities: List<String> = emptyList(), // entity graph linking — same as tw_remember
    val old_title: String = "" // for update/delete — identifies existing memory by title
)

/**
 * Summary of what the auto-remember pass produced.
 */
data class TwAutoRememberResult(
    val created: Int = 0,
    val updated: Int = 0,
    val deleted: Int = 0,
    val errors: List<String> = emptyList()
)

/**
 * Auto-Remember Processor for the AI Chat page.
 *
 * At the end of each chat conversation, this processor makes a FRESH LLM API call
 * to the same underlying model the user has configured in the "Models & Parameters
 * Configuration" settings page — NOT reusing the chat session's context.
 *
 * The conversation history is passed to a brand-new LLM context with a specialized
 * "extract memories" prompt. The LLM returns structured JSON operations
 * (create / update / delete) which are then applied to the agent's permanent memory
 * via TwMemoryManager.
 *
 * WHY THIS DESIGN:
 * - Uses the exact same provider + model + parameters the user chose for chatting
 * - But starts with a FRESH context (no accumulated chat history in the model's state)
 * - The prompt instructs the LLM to act as a memory curator, not a chat partner
 * - Non-streaming call — we need the complete response to parse JSON
 * - Runs on Dispatchers.IO to avoid blocking the UI
 */
object TwAutoRememberProcessor {
    private const val TAG = "TwAutoRememberProcessor"

    /**
     * Minimum number of user+assistant messages required to trigger auto-remember.
     * Prevents wasteful calls on very short or test conversations.
     */
    private const val MIN_MESSAGES = 4

    /**
     * Maximum conversation history length sent to the LLM.
     * Prevents blowing past token limits for very long chats.
     */
    private const val MAX_CONVERSATION_CHARS = 60_000

    /**
     * The system prompt given to the FRESH LLM instance.
     *
     * This is NOT a chat system prompt — it's a task instruction for memory curation.
     * The LLM receives this prompt ONCE with the full conversation history,
     * and produces a JSON array of operations in one shot.
     */
    private val AUTO_REMEMBER_SYSTEM_PROMPT = buildString {
        appendLine("You are an intelligent memory curator for an AI assistant.")
        appendLine()
        appendLine("Your ONLY task: read the entire conversation below and extract information")
        appendLine("worth remembering for future sessions. Output structured JSON operations.")
        appendLine()
        appendLine("What to extract:")
        appendLine("  - User preferences, habits, and stylistic choices")
        appendLine("  - Project details, goals, and progress")
        appendLine("  - Personal information (respect privacy — keep factual)")
        appendLine("  - Key decisions made during the conversation")
        appendLine("  - Technical details about the user's setup or codebase")
        appendLine("  - Instructions on HOW the user wants things done")
        appendLine("  - Important context that will be useful in future conversations")
        appendLine()
        appendLine("For each item, decide the action:")
        appendLine("  create — a completely new piece of information to remember")
        appendLine("  update — new details supersede or extend an existing memory (set old_title)")
        appendLine("  delete — an existing memory is no longer relevant (set old_title)")
        appendLine()
        appendLine("Skip: greetings, pleasantries, one-time small talk, trivial acknowledgments.")
        appendLine()
        appendLine("OUTPUT FORMAT — Return ONLY a valid JSON object with this exact structure,")
        appendLine("no other text before or after:")
        appendLine()
        appendLine("""{"operations":[""")
        appendLine("""  {"action":"create","title":"Short title","content":"Detailed memory content","category":"user_preference","importance":5,"tags":["tag1"],"entities":["entity_name"]},""")
        appendLine("""  {"action":"update","title":"Updated title","content":"Updated content","old_title":"Existing memory title","category":"user_preference","importance":5,"entities":["new_entity"]},""")
        appendLine("""  {"action":"delete","title":"Existing memory title to remove"}""")
        appendLine("""]}""")
        appendLine()
        appendLine("If nothing is worth remembering from this session, return: {\"operations\":[]}")
        appendLine()
        appendLine("IMPORTANT:")
        appendLine("- 'importance' is 1-10 (10 = most important, 5 = default)")
        appendLine("- 'category' is any descriptive string naming the domain of this memory (e.g., user_preference, project_info, coding_practice, architecture, personal_info, instruction, fact, habit, tool_usage)")
        appendLine("- 'tags' are comma-separated keywords for searchability")
        appendLine("- 'entities' are proper nouns / key names / identifiers for entity-graph linking (same as tw_remember)")
        appendLine("- 'old_title' for update/delete must match an existing memory title exactly")
        appendLine("- For 'create', omit 'old_title'")
        appendLine("- Keep titles concise (under 60 chars) and content under 500 chars")
    }

    /**
     * Run the auto-remember process.
     *
     * @param context              Android application context
     * @param conversationHistory  The chat session's conversation history (role, content) pairs
     * @param memoryManager        The TwMemoryManager to query existing memories and apply operations
     * @return                     Summary of what was created, updated, deleted
     */
    suspend fun process(
        context: Context,
        conversationHistory: List<Pair<String, String>>,
        memoryManager: TwMemoryManager
    ): TwAutoRememberResult {
        // ── Guard: need enough messages ────────────────────────────────────
        val filteredHistory = conversationHistory.filter { (role, _) ->
            role == "user" || role == "assistant"
        }
        if (filteredHistory.size < MIN_MESSAGES) {
            AppLogger.d(TAG, "Skipping auto-remember: only ${filteredHistory.size} " +
                    "user/assistant messages (need $MIN_MESSAGES)")
            return TwAutoRememberResult()
        }

        return withContext(Dispatchers.IO) {
            try {
                // ── Step 1: Get the same model config as CHAT ──────────────
                val modelConfigData = try {
                    EnhancedAIService.getModelConfigForFunction(context, FunctionType.CHAT)
                } catch (e: Exception) {
                    AppLogger.w(TAG, "Failed to get CHAT model config: ${e.message}")
                    return@withContext TwAutoRememberResult(
                        errors = listOf("Cannot get CHAT model config: ${e.message}")
                    )
                }

                // ── Step 2: Get custom headers and ModelConfigManager ──────
                val apiPreferences = ApiPreferences.getInstance(context)
                val customHeadersJson = try {
                    apiPreferences.getCustomHeaders()
                } catch (e: Exception) {
                    AppLogger.w(TAG, "Failed to get custom headers: ${e.message}")
                    "{}"
                }
                val modelConfigManager = ModelConfigManager(context)

                // ── Step 3: Create a FRESH AIService instance ──────────────
                // This is the key design choice: we create a brand-new service
                // with the SAME config as CHAT but NO chat session context.
                // The service is used for one non-streaming call and discarded.
                val freshService = try {
                    AIServiceFactory.createService(
                        config = modelConfigData,
                        customHeadersJson = customHeadersJson,
                        modelConfigManager = modelConfigManager,
                        context = context
                    )
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Failed to create AIService for auto-remember", e)
                    return@withContext TwAutoRememberResult(
                        errors = listOf("Cannot create AIService: ${e.message}")
                    )
                }

                // ── Step 4: Format the conversation history ────────────────
                val historyText = buildString {
                    var totalChars = 0
                    for ((role, content) in filteredHistory) {
                        val label = when (role) {
                            "user" -> "User"
                            "assistant" -> "Assistant"
                            else -> role.replaceFirstChar { it.uppercase() }
                        }
                        val line = "$label: $content\n\n"
                        if (totalChars + line.length > MAX_CONVERSATION_CHARS) {
                            appendLine("...[conversation truncated at ${MAX_CONVERSATION_CHARS / 1000}K chars]...")
                            break
                        }
                        append(line)
                        totalChars += line.length
                    }
                }

                // ── Step 5: Include existing memory titles for context ─────
                val existingMemories = try {
                    memoryManager.getAllEntries()
                } catch (_: Exception) { emptyList() }

                val existingContext = if (existingMemories.isNotEmpty()) {
                    buildString {
                        appendLine("\n=== EXISTING MEMORIES (for reference) ===")
                        for (mem in existingMemories) {
                            appendLine("- \"${mem.title}\" [${mem.category}] importance=${mem.importance}")
                        }
                        appendLine("=== END EXISTING MEMORIES ===\n")
                    }
                } else ""

                val fullUserMessage = (
                        "Analyze the following conversation and extract memories.\n" +
                        existingContext +
                        "\nConversation:\n\n$historyText"
                )

                // ── Step 6: Make a NON-STREAMING LLM call ─────────────────
                AppLogger.d(TAG, "Calling auto-remember LLM (${filteredHistory.size} msgs, " +
                        "${existingMemories.size} existing memories)...")

                val responseStream = freshService.sendMessage(
                    context = context,
                    message = fullUserMessage,
                    chatHistory = listOf(
                        "system" to AUTO_REMEMBER_SYSTEM_PROMPT
                    ),
                    modelParameters = emptyList(),
                    enableThinking = false,
                    stream = false, // Non-streaming — collect the full JSON response
                    availableTools = null, // No tools — pure memory extraction
                    onTokensUpdated = { _, _, _ -> },
                    onNonFatalError = { e ->
                        AppLogger.w(TAG, "Non-fatal error during auto-remember: ${e.message}")
                    }
                )

                // ── Step 7: Collect the full response ──────────────────────
                val fullResponse = StringBuilder()
                responseStream.collect { chunk ->
                    fullResponse.append(chunk)
                }

                val llmOutput = fullResponse.toString().trim()
                if (llmOutput.isBlank()) {
                    AppLogger.d(TAG, "Auto-remember: LLM returned empty response")
                    TwAutoRememberResult()
                } else {
                    // ── Step 8: Parse and execute operations ───────────────
                    val result = executeOperations(llmOutput, memoryManager)
                    AppLogger.d(TAG, "Auto-remember result: " +
                            "created=${result.created}, " +
                            "updated=${result.updated}, " +
                            "deleted=${result.deleted}, " +
                            "errors=${result.errors.size}")
                    result
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Auto-remember failed unexpectedly", e)
                TwAutoRememberResult(errors = listOf("Unexpected error: ${e.message ?: "?"}"))
            }
        }
    }

    // ─── PARSING & EXECUTION ───────────────────────────────────────────────

    /**
     * Parse the LLM's JSON response and execute the memory operations.
     */
    private suspend fun executeOperations(
        llmOutput: String,
        memoryManager: TwMemoryManager
    ): TwAutoRememberResult {
        val operations = parseOperations(llmOutput)
        if (operations.isEmpty()) {
            AppLogger.d(TAG, "Auto-remember: no operations parsed from response")
            return TwAutoRememberResult()
        }

        var created = 0
        var updated = 0
        var deleted = 0
        val errors = mutableListOf<String>()

        for (op in operations) {
            try {
                AppLogger.d(TAG, "Executing: ${op.action} '${op.title}'")
                when (op.action.lowercase()) {
                    "create" -> {
                        if (op.title.isNotBlank() && op.content.isNotBlank()) {
                            memoryManager.addMemory(
                                title = op.title.trim(),
                                content = op.content.trim(),
                                category = op.category.ifBlank { "general" },
                                importance = op.importance.coerceIn(1, 10),
                                source = "agent_memory",
                                tags = op.tags.map { it.trim() }.filter { it.isNotBlank() },
                                entities = op.entities.map { it.trim() }.filter { it.isNotBlank() }
                            )
                            created++
                        } else {
                            errors.add("create '${op.title}': title or content blank")
                        }
                    }
                    "update" -> {
                        val targetTitle = op.old_title.ifBlank { op.title }
                        if (targetTitle.isNotBlank() && op.content.isNotBlank()) {
                            val brain = memoryManager.loadMemory()
                            val found = brain.memories.find {
                                it.title == targetTitle || it.id == targetTitle
                            }
                            if (found != null) {
                                // Replace the entry with updated content — same params as tw_remember
                                val updatedEntry = found.copy(
                                    title = op.title.ifBlank { found.title }.trim(),
                                    content = op.content.trim(),
                                    category = if (op.category.isNotBlank() && op.category != "general") op.category else found.category,
                                    tags = if (op.tags.isNotEmpty()) op.tags.map { it.trim() }.filter { it.isNotBlank() } else found.tags,
                                    entities = if (op.entities.isNotEmpty()) op.entities.map { it.trim() }.filter { it.isNotBlank() } else found.entities,
                                    importance = if (op.importance in 1..10) op.importance else found.importance,
                                    lastAccessedAt = System.currentTimeMillis()
                                )
                                brain.memories.removeAll { it.id == found.id }
                                brain.memories.add(updatedEntry)
                                memoryManager.saveMemory(brain)
                                updated++
                            } else {
                                // Fall back to create if target not found
                                memoryManager.addMemory(
                                    title = op.title.ifBlank { targetTitle }.trim(),
                                    content = op.content.trim(),
                                    category = op.category.ifBlank { "general" },
                                    importance = op.importance.coerceIn(1, 10),
                                    source = "agent_memory",
                                    tags = op.tags.map { it.trim() }.filter { it.isNotBlank() },
                                    entities = op.entities.map { it.trim() }.filter { it.isNotBlank() }
                                )
                                created++
                            }
                        } else {
                            errors.add("update '${op.title}': target or content blank")
                        }
                    }
                    "delete" -> {
                        val targetTitle = op.title
                        if (targetTitle.isNotBlank()) {
                            val brain = memoryManager.loadMemory()
                            val found = brain.memories.find {
                                it.title == targetTitle || it.id == targetTitle
                            }
                            if (found != null) {
                                brain.memories.removeAll { it.id == found.id }
                                memoryManager.saveMemory(brain)
                                deleted++
                            } else {
                                errors.add("delete '${targetTitle}': not found")
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "Failed to execute: ${op.action} '${op.title}': ${e.message}")
                errors.add("${op.action} '${op.title}': ${e.message}")
            }
        }

        return TwAutoRememberResult(created, updated, deleted, errors)
    }

    /**
     * Parse the LLM JSON response into operation objects.
     * Handles markdown code fences if present.
     */
    private fun parseOperations(llmOutput: String): List<TwAutoRememberOperation> {
        // Strip markdown code fences
        var jsonStr = llmOutput.trim()
        if (jsonStr.startsWith("```")) {
            jsonStr = jsonStr.substringAfter('\n')
            jsonStr = jsonStr.substringBeforeLast("```")
            jsonStr = jsonStr.trim()
        }

        return try {
            val root = JSONObject(jsonStr)
            val opsArray: JSONArray = root.optJSONArray("operations") ?: return emptyList()

            val ops = mutableListOf<TwAutoRememberOperation>()
            for (i in 0 until opsArray.length()) {
                val obj = opsArray.getJSONObject(i)
                val action = obj.optString("action", "").lowercase().trim()
                if (action !in setOf("create", "update", "delete")) continue

                val tags = mutableListOf<String>()
                val tagsArr = obj.optJSONArray("tags")
                if (tagsArr != null) {
                    for (j in 0 until tagsArr.length()) {
                        tagsArr.optString(j, "")?.takeIf { it.isNotBlank() }?.let { tags.add(it) }
                    }
                }

                val entities = mutableListOf<String>()
                val entitiesArr = obj.optJSONArray("entities")
                if (entitiesArr != null) {
                    for (j in 0 until entitiesArr.length()) {
                        entitiesArr.optString(j, "")?.takeIf { it.isNotBlank() }?.let { entities.add(it) }
                    }
                }

                ops.add(TwAutoRememberOperation(
                    action = action,
                    title = obj.optString("title", "").trim(),
                    content = obj.optString("content", "").trim(),
                    category = obj.optString("category", "general").trim(),
                    importance = obj.optInt("importance", 5),
                    tags = tags,
                    entities = entities,
                    old_title = obj.optString("old_title", "").trim()
                ))
            }
            ops
        } catch (e: Exception) {
            AppLogger.w(TAG, "Failed to parse LLM JSON response: ${e.message}")
            AppLogger.d(TAG, "Raw LLM output (first 500 chars): ${llmOutput.take(500)}")
            emptyList()
        }
    }

}
