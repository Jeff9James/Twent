package com.twent.api.chat.brain

import android.content.Context
import com.twent.api.chat.EnhancedAIService
import com.twent.api.chat.llmprovider.AIServiceFactory
import com.twent.data.model.FunctionType
import com.twent.data.preferences.ApiPreferences
import com.twent.data.preferences.ModelConfigManager
import com.twent.util.AppLogger
import com.twent.util.stream.Stream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

object ProactiveFollowUpExtractor {

    private const val TAG = "ProactiveFollowUpExtractor"
    private const val MAX_CANDIDATES = 4
    private const val MAX_HISTORY_CHARS = 12_000

    private val SYSTEM_PROMPT = buildString {
        appendLine("You are a proactive assistant curator.")
        appendLine("Given a conversation, extract at most $MAX_CANDIDATES follow-up tasks.")
        appendLine("Focus on dropped threads, commitments, reminders, requests that need follow-up.")
        appendLine()
        appendLine("Return ONLY valid JSON in this exact schema:")
        appendLine("{ \"followups\": [ { \"title\": \"short\", \"description\": \"detailed\", \"priority\": 1-10, \"tags\": [\"...\"] } ] }")
        appendLine("If none, return { \"followups\": [] }")
        appendLine("Do not include greetings or trivial acknowledgments.")
    }

    suspend fun extractAndPersist(
        context: Context,
        conversationHistory: List<Pair<String, String>>
    ) {
        val historyText = conversationHistory
            .filter { (role, _) -> role.equals("user", true) || role.equals("assistant", true) }
            .joinToString("\n") { (role, content) -> "$role: $content" }
            .take(MAX_HISTORY_CHARS)

        if (historyText.isBlank()) return

        try {
            val candidates = callModel(context, historyText).filterNotNull()
            if (candidates.isEmpty()) return

            val manager = TwFollowUpManager.getInstance(context)
            candidates.take(MAX_CANDIDATES).forEach { c ->
                manager.add(
                    title = c.title,
                    description = c.description,
                    priority = c.priority.coerceIn(1, 10),
                    source = "auto_extract",
                    tags = c.tags,
                    entities = emptyList(),
                    extra = mapOf("origin" to "conversation_end")
                )
            }
            AppLogger.d(TAG, "Persisted ${candidates.size} follow-up candidates")
        } catch (e: Throwable) {
            AppLogger.w(TAG, "Follow-up extraction skipped: ${e.message}")
        }
    }

    private suspend fun callModel(context: Context, historyText: String): List<Candidate> {
        return withContext(Dispatchers.IO) {
            val modelConfig = try {
                EnhancedAIService.getModelConfigForFunction(context, FunctionType.CHAT)
            } catch (_: Exception) {
                return@withContext emptyList()
            }

            val apiPreferences = ApiPreferences.getInstance(context)
            val customHeadersJson = try {
                apiPreferences.getCustomHeaders()
            } catch (_: Exception) {
                "{}"
            }
            val modelConfigManager = ModelConfigManager(context)

            val service = try {
                AIServiceFactory.createService(
                    config = modelConfig,
                    customHeadersJson = customHeadersJson,
                    modelConfigManager = modelConfigManager,
                    context = context
                )
            } catch (e: Exception) {
                AppLogger.w(TAG, "Cannot create service for extraction: ${e.message}")
                return@withContext emptyList()
            }

            val prompt = buildString {
                appendLine(SYSTEM_PROMPT)
                appendLine()
                appendLine("CONVERSATION:")
                appendLine(historyText)
            }

            val response = try {
                val stream = service.sendMessage(
                    context = context,
                    message = prompt,
                    chatHistory = emptyList(),
                    modelParameters = emptyList(),
                    enableThinking = false,
                    stream = false,
                    availableTools = null,
                    preserveThinkInHistory = false
                )
                val sb = StringBuilder()
                stream.collect { chunk -> sb.append(chunk) }
                sb.toString()
            } catch (e: Exception) {
                AppLogger.w(TAG, "Follow-up extraction call failed: ${e.message}")
                return@withContext emptyList()
            }

            parseCandidates(response)
        }
    }

    private fun parseCandidates(raw: String?): List<Candidate> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val root = JSONObject(raw)
            val arr = root.optJSONArray("followups") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        Candidate(
                            title = obj.optString("title", "").trim(),
                            description = obj.optString("description", "").trim(),
                            priority = obj.optInt("priority", 5),
                            tags = jsonStringList(obj.optJSONArray("tags"))
                        )
                    )
                }
            }.filter { it.title.isNotBlank() && it.description.isNotBlank() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null || arr.length() == 0) return emptyList()
        val out = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val v = arr.optString(i, null)
            if (!v.isNullOrBlank()) out += v.trim()
        }
        return out
    }

    private data class Candidate(
        val title: String,
        val description: String,
        val priority: Int,
        val tags: List<String>
    )
}
