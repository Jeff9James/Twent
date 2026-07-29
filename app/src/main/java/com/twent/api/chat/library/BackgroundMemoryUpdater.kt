package com.twent.api.chat.library

import android.content.Context
import com.twent.util.AppLogger
import com.twent.util.ChatUtils
import com.twent.api.chat.brain.TwMemoryManager
import com.twent.api.chat.llmprovider.AIService
import com.twent.data.preferences.ApiPreferences
import com.twent.data.preferences.preferencesManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Background memory updater that runs after each AI response.
 *
 * Writes directly to TwMemoryManager (JSON brain storage).
 * Emits on [memoryUpdated] after every successful write so the Knowledge Base
 * page can auto-refresh without manual close/reopen.
 *
 * Key design:
 * - Fire-and-forget coroutine — never blocks the user
 * - Unified memory across ALL chat sessions (no session classification)
 * - LLM extracts knowledge, updates/creates/deletes memories
 * - Rate-limited to avoid flooding
 */
object BackgroundMemoryUpdater {
    private const val TAG = "BackgroundMemoryUpdater"
    private val coroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    // Rate limiting: don't process more than once per 10 seconds
    private var lastProcessTime = 0L
    private const val MIN_INTERVAL_MS = 10_000L

    /**
     * Emitted (with Unit) every time memories are successfully written.
     * MemoryViewModel observes this to auto-refresh the Knowledge Base graph.
     */
    private val _memoryUpdated = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val memoryUpdated = _memoryUpdated.asSharedFlow()

    /**
     * Trigger background memory update after an AI response completes.
     * This is fire-and-forget — it never blocks the caller.
     */
    fun triggerAfterResponse(
        context: Context,
        conversationHistory: List<Pair<String, String>>,
        aiResponse: String,
        aiService: AIService
    ) {
        coroutineScope.launch {
            try {
                processConversation(context, conversationHistory, aiResponse, aiService)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Background memory update failed", e)
            }
        }
    }

    private suspend fun processConversation(
        context: Context,
        conversationHistory: List<Pair<String, String>>,
        aiResponse: String,
        aiService: AIService
    ) {
        // Rate limiting
        val now = System.currentTimeMillis()
        if (now - lastProcessTime < MIN_INTERVAL_MS) {
            AppLogger.d(TAG, "Rate limited, skipping")
            return
        }
        lastProcessTime = now

        mutex.withLock {
            try {
                val profileId = preferencesManager.activeProfileIdFlow.first()
                val twMemoryManager = TwMemoryManager.getInstance(context)

                // Filter out system messages and clean user messages
                val processedHistory = conversationHistory
                    .filter { it.first != "system" }
                    .map { (role, content) ->
                        val cleaned = if (role == "user") {
                            content.replace(Regex("<memory>.*?</memory>", RegexOption.DOT_MATCHES_ALL), "").trim()
                        } else {
                            content
                        }
                        role to cleaned
                    }

                if (processedHistory.isEmpty()) {
                    AppLogger.d(TAG, "No history, skipping")
                    return@withLock
                }

                // Get the user's last message
                val lastUserMessage = processedHistory.lastOrNull { it.first == "user" }?.second ?: ""
                if (lastUserMessage.isEmpty()) {
                    AppLogger.d(TAG, "No user message, skipping")
                    return@withLock
                }

                // Get existing memories for context
                val existingMemories = twMemoryManager.searchMemories(
                    lastUserMessage + "\n" + aiResponse.take(1000),
                    topK = 10
                )

                // Get existing categories/folders
                val existingCategories = twMemoryManager.getAllCategories()

                // Build the extraction prompt (English only)
                val systemPrompt = buildBackgroundExtractionPrompt(
                    existingMemories = existingMemories,
                    existingCategories = existingCategories
                )

                // Build the user message for the LLM
                val userMessage = buildBackgroundExtractionMessage(
                    conversationHistory = processedHistory,
                    aiResponse = aiResponse
                )

                // Call the LLM
                val messages = listOf(
                    Pair("system", systemPrompt),
                    Pair("user", userMessage)
                )
                val result = StringBuilder()

                withContext(Dispatchers.IO) {
                    val stream = aiService.sendMessage(
                        context = context,
                        message = userMessage,
                        chatHistory = messages
                    )
                    stream.collect { content -> result.append(content) }
                }

                // Update token usage
                val apiPreferences = ApiPreferences.getInstance(context)
                apiPreferences?.updateTokensForProviderModel(
                    aiService.providerModel,
                    aiService.inputTokenCount,
                    aiService.outputTokenCount,
                    aiService.cachedInputTokenCount
                )
                apiPreferences?.incrementRequestCountForProviderModel(aiService.providerModel)

                // Parse and apply the LLM's memory decisions
                val rawResult = ChatUtils.removeThinkingContent(result.toString())
                val changed = parseAndApplyMemoryDecisions(twMemoryManager, rawResult)

                // Signal that memories were updated (even if LLM returned {}, we processed successfully)
                if (changed) {
                    _memoryUpdated.tryEmit(Unit)
                }

                AppLogger.d(TAG, "Background memory update completed successfully")

            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to process conversation for memory", e)
            }
        }
    }

    private fun buildBackgroundExtractionPrompt(
        existingMemories: List<com.twent.api.chat.brain.TwMemoryEntry>,
        existingCategories: List<String>
    ): String {
        val memoriesPart = if (existingMemories.isNotEmpty()) {
            val memoryLines = existingMemories.joinToString("\n") {
                "- \"${it.title}\": ${it.content.take(150).replace("\n", " ")}..."
            }
            "Existing memories:\n$memoryLines"
        } else {
            "No existing memories yet."
        }

        val categoriesPart = if (existingCategories.isNotEmpty()) {
            "Existing categories: ${existingCategories.joinToString(", ")}"
        } else ""

        return """
You are a knowledge extraction expert. Analyze the conversation and extract valuable long-term knowledge to maintain the AI agent's memory.

$memoriesPart

$categoriesPart

[Memory Update Principles]:
- Your core task is to learn information BEYOND the AI's built-in knowledge.
- RECORD:
  - User-provided personal information, preferences, project details
  - Unique concepts produced in the conversation
  - File contents or data summaries the AI cannot obtain through normal channels
  - Events outside the AI's knowledge cutoff
  - Technical decisions, configurations, and their rationale
- SKIP:
  - Common, widely-known facts
  - Trivial small talk with no lasting value
  - Repetition of existing knowledge without new information
- UPDATE existing memories when new info improves/corrects/supplements them
- MERGE memories that describe the same concept from different angles
- DELETE memories that are now incorrect or obsolete

[Output Format]: Return compact JSON:
```json
{
  "new": [
    ["Title", "Content", ["tag1", "tag2"], "category_path"]
  ],
  "update": [
    ["Existing memory title to update", "New full content", "Reason", importance_1_to_10]
  ],
  "merge": [
    {
      "source_titles": ["Memory A", "Memory B"],
      "new_title": "Merged title",
      "new_content": "Merged content",
      "new_tags": ["tags"],
      "category_path": "category"
    }
  ],
  "delete": ["Title of memory to delete if it's now wrong"]
}
```

[Important]:
- MOST IMPORTANT: If the conversation is trivial (small talk) with no valuable long-term knowledge, return an empty JSON object `{}`.
- Only extract genuinely useful, lasting knowledge.
- Category paths should be meaningful and hierarchical (e.g., "projects/twent", "preferences/coding_style").
- Prefer reusing existing categories over creating new ones.
- Title should be concise and descriptive. Content should be comprehensive.
- For updates: use the EXACT title of the existing memory to update.
- For deletes: use the EXACT title of the memory to delete.

Only return a valid JSON object. Do not add any other content.
""".trimIndent()
    }

    private fun buildBackgroundExtractionMessage(
        conversationHistory: List<Pair<String, String>>,
        aiResponse: String
    ): String {
        val messageBuilder = StringBuilder()

        messageBuilder.appendLine("Conversation to analyze:")
        messageBuilder.appendLine()

        // Include recent conversation (last 10 messages max for token efficiency)
        val recentHistory = conversationHistory.takeLast(10)
        recentHistory.forEachIndexed { index, (role, content) ->
            val roleLabel = when (role) {
                "user" -> "User"
                "assistant" -> "AI"
                "tool" -> "Tool"
                else -> role
            }
            messageBuilder.appendLine("#${index + 1} $roleLabel: ${content.take(3000)}")
        }

        // Add the AI's final response separately for emphasis
        messageBuilder.appendLine()
        messageBuilder.appendLine("AI's final response:")
        messageBuilder.appendLine(aiResponse.take(3000))

        return messageBuilder.toString()
    }

    /**
     * @return true if any memory was actually changed (new/update/merge/delete)
     */
    private suspend fun parseAndApplyMemoryDecisions(
        twMemoryManager: TwMemoryManager,
        jsonString: String
    ): Boolean {
        try {
            val cleanJson = ChatUtils.extractJson(jsonString)
            if (cleanJson.isEmpty() || !cleanJson.startsWith("{")) {
                AppLogger.d(TAG, "No valid JSON in response, skipping")
                return false
            }

            // Handle empty result (trivial conversation)
            if (cleanJson == "{}") {
                AppLogger.d(TAG, "Conversation deemed trivial, no memory changes")
                return false
            }

            val json = JSONObject(cleanJson)
            AppLogger.d(TAG, "Processing memory decisions:\n${json.toString(2)}")

            var changed = false

            // Process NEW memories
            json.optJSONArray("new")?.let { newArray ->
                for (i in 0 until newArray.length()) {
                    val entityArr = newArray.getJSONArray(i)
                    val title = entityArr.getString(0)
                    val content = entityArr.getString(1)
                    val tags = entityArr.optJSONArray(2)?.let { tagsArray ->
                        List(tagsArray.length()) { j -> tagsArray.getString(j) }
                    } ?: emptyList()
                    val category = entityArr.optString(3, "general")

                    AppLogger.d(TAG, "Creating new memory: '$title'")
                    twMemoryManager.addMemory(
                        title = title,
                        content = content,
                        category = category,
                        importance = 5,
                        source = "background_extraction",
                        tags = tags
                    )
                    changed = true
                }
            }

            // Process UPDATE decisions
            json.optJSONArray("update")?.let { updateArray ->
                for (i in 0 until updateArray.length()) {
                    val updateArr = updateArray.getJSONArray(i)
                    val titleToUpdate = updateArr.getString(0)
                    val newContent = updateArr.getString(1)
                    val reason = updateArr.getString(2)
                    val newImportance = if (!updateArr.isNull(3)) updateArr.getInt(3) else 5

                    // Find the existing memory by title
                    val existingMemories = twMemoryManager.searchMemories(titleToUpdate, topK = 5)
                    val targetMemory = existingMemories.find { it.title.equals(titleToUpdate, ignoreCase = true) }

                    if (targetMemory != null) {
                        AppLogger.d(TAG, "Updating memory: '$titleToUpdate'. Reason: $reason")
                        // TwMemoryManager uses addMemory + supersede for updates
                        twMemoryManager.addMemory(
                            title = targetMemory.title,
                            content = newContent,
                            category = targetMemory.category,
                            importance = newImportance,
                            source = "background_extraction_update",
                            tags = targetMemory.tags
                        )
                        changed = true
                    } else {
                        AppLogger.w(TAG, "Could not find memory to update: '$titleToUpdate'")
                    }
                }
            }

            // Process MERGE decisions
            json.optJSONArray("merge")?.let { mergeArray ->
                for (i in 0 until mergeArray.length()) {
                    val mergeObj = mergeArray.getJSONObject(i)
                    val sourceTitles = mergeObj.getJSONArray("source_titles").let { titles ->
                        List(titles.length()) { j -> titles.getString(j) }
                    }
                    val newTitle = mergeObj.getString("new_title")
                    val newContent = mergeObj.getString("new_content")
                    val newTags = mergeObj.optJSONArray("new_tags")?.let { tags ->
                        List(tags.length()) { k -> tags.getString(k) }
                    } ?: emptyList()
                    val category = mergeObj.optString("category_path", "general")

                    // Find and delete source memories, then create merged one
                    val memoriesToDelete = mutableListOf<com.twent.api.chat.brain.TwMemoryEntry>()
                    for (sourceTitle in sourceTitles) {
                        val found = twMemoryManager.searchMemories(sourceTitle, topK = 5)
                            .find { it.title.equals(sourceTitle, ignoreCase = true) }
                        if (found != null) {
                            memoriesToDelete.add(found)
                        }
                    }

                    if (memoriesToDelete.isNotEmpty()) {
                        AppLogger.d(TAG, "Merging ${memoriesToDelete.map { it.title }} -> '$newTitle'")
                        for (mem in memoriesToDelete) {
                            twMemoryManager.deleteMemory(mem.id)
                        }
                        twMemoryManager.addMemory(
                            title = newTitle,
                            content = newContent,
                            category = category,
                            importance = 6,
                            source = "background_extraction_merge",
                            tags = newTags
                        )
                        changed = true
                    }
                }
            }

            // Process DELETE decisions
            json.optJSONArray("delete")?.let { deleteArray ->
                for (i in 0 until deleteArray.length()) {
                    val titleToDelete = deleteArray.getString(i)
                    val found = twMemoryManager.searchMemories(titleToDelete, topK = 5)
                        .find { it.title.equals(titleToDelete, ignoreCase = true) }

                    if (found != null) {
                        AppLogger.d(TAG, "Deleting memory: '$titleToDelete'")
                        twMemoryManager.deleteMemory(found.id)
                        changed = true
                    } else {
                        AppLogger.w(TAG, "Could not find memory to delete: '$titleToDelete'")
                    }
                }
            }

            return changed

        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to parse memory decisions: $jsonString", e)
            return false
        }
    }
}
