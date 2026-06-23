package com.ai.assistance.operit.core.agentrun

import android.content.Context
import com.ai.assistance.operit.api.chat.EnhancedAIService
import com.ai.assistance.operit.core.bots.BotRepository
import com.ai.assistance.operit.data.model.ChatHistory
import com.ai.assistance.operit.data.model.ChatMessage
import com.ai.assistance.operit.data.repository.ChatHistoryManager
import com.ai.assistance.operit.util.AppLogger
import com.ai.assistance.operit.util.stream.Stream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Executes an [AgentRun] by routing it through the existing [EnhancedAIService] — the very
 * same runtime used by AI Chat. This is the load-bearing primitive for bots and subagents:
 * the ONLY difference from chat is the initial user message comes from the bot config instead
 * of the user's keyboard.
 *
 * On run start, the chat session is registered with [ChatHistoryManager] so the bot/subagent
 * conversation appears as a clickable session in the AI Chat page's chat list, identifiable
 * by a "🤖 Bot: <name>" or "🧠 Subagent" title and source="bot_run"/"subagent_run".
 */
class AgentRunExecutor(private val context: Context) {

    /**
     * Run the agent to completion. Returns when the model's final message has been received
     * and the run terminates in [AgentRunStatus.COMPLETED], [FAILED], or [CANCELLED].
     *
     * This call is blocking for the duration of the LLM conversation (including any tool calls
     * the model makes). For multi-minute runs, callers should run this on a background
     * dispatcher.
     *
     * The returned [Flow] emits exactly one [AgentRunResult] then completes.
     */
    fun execute(run: AgentRun): Flow<AgentRunResult> = flow {
        val startedAt = run.startedAt
        val repository = AgentRunRepository.getInstance(context)
        val chatHistoryManager = ChatHistoryManager.getInstance(context)

        // Persist the start of the run so the calendar page can show it as LIVE.
        repository.createRun(run)

        // Build the chat title for the session list
        val title = buildChatTitle(run)

        // The source discriminator so the UI can show an icon / badge
        val source = if (run.botId != null) "bot_run" else "subagent_run"

        // Save the chat entity so it appears in the AI Chat page session list
        runCatching {
            chatHistoryManager.saveChatHistory(
                ChatHistory(
                    id = run.chatId,
                    title = title,
                    messages = emptyList(),
                    source = source,
                )
            )
        }.onFailure { e ->
            AppLogger.w(TAG, "Failed to register bot run chat: ${e.message}")
        }

        val service = EnhancedAIService.getChatInstance(context, run.chatId)
        val stream: Stream<String> = service.sendMessage(
            message = "[Run context: runId=${run.runId} chatId=${run.chatId} botId=${run.botId ?: "(none)"}\nWhen calling request_approval, pass run_id and chat_id from this context.]\n\n${run.initialMessage}",
            chatId = run.chatId,
            chatHistory = emptyList(),
            isSubTask = run.isSubTask,
            maxTokens = 32768,
            tokenUsageThreshold = 0.95,
            onConversationUpdate = { history ->
                val entries = history.map { (role, content) ->
                    TranscriptEntry(role, content)
                }
                repository.updateRun(run.copy(transcript = entries))
                // Also persist the transcript as ChatMessages so the session is readable
                // in the AI Chat page. Each turn becomes one ChatMessage.
                runCatching {
                    val messages = history.mapNotNull { (role, content) ->
                        when (role) {
                            "user" -> ChatMessage(sender = "user", content = content)
                            "assistant" -> ChatMessage(sender = "ai", content = content)
                            else -> null // skip system / tool messages for the readable view
                        }
                    }
                    if (messages.isNotEmpty()) {
                        chatHistoryManager.saveChatHistory(
                            ChatHistory(
                                id = run.chatId,
                                title = title,
                                messages = messages,
                                source = source,
                            )
                        )
                    }
                }.onFailure { e ->
                    AppLogger.w(TAG, "Failed to persist bot run transcript: ${e.message}")
                }
            },
        )

        val response = StringBuilder()
        var failed = false
        try {
            stream.collect { chunk -> response.append(chunk) }
        } catch (e: Throwable) {
            failed = true
            AppLogger.e(TAG, "AgentRun ${run.runId} failed during collection", e)
            throw e
        } finally {
            val endedAt = System.currentTimeMillis()
            val finalStatus = if (failed) AgentRunStatus.FAILED else AgentRunStatus.COMPLETED
            val finalRun = run.copy(
                status = finalStatus,
                endedAt = endedAt,
                finalMessage = response.toString(),
            )
            repository.updateRun(finalRun)
            AppLogger.d(TAG, "AgentRun ${run.runId} ended with status=$finalStatus (${endedAt - startedAt}ms)")
        }

        val endedAt = run.endedAt ?: System.currentTimeMillis()
        emit(
            AgentRunResult(
                runId = run.runId,
                chatId = run.chatId,
                finalMessage = response.toString(),
                status = AgentRunStatus.COMPLETED,
                startedAt = startedAt,
                endedAt = endedAt,
                durationMs = endedAt - startedAt,
            )
        )
    }.flowOn(Dispatchers.IO)

    /**
     * Build a human-readable chat-title for the session list.
     *
     * - Bot runs: "🤖 Bot: <name>"
     * - Subagent runs: "🧠 Subagent: <prompt preview>"
     */
    private suspend fun buildChatTitle(run: AgentRun): String {
        if (run.botId != null) {
            val botName = runCatching {
                BotRepository.getInstance(context).getBotById(run.botId!!).getOrNull()?.name
            }.getOrNull()
            if (!botName.isNullOrBlank()) return "🤖 Bot: $botName"
        }
        // Fallback: use a preview of the initial message
        val preview = run.initialMessage.take(80).replace("\n", " ").trim()
        val prefix = if (run.botId != null) "🤖 Bot" else "🧠 Subagent"
        return "$prefix: $preview"
    }

    private companion object {
        private const val TAG = "AgentRunExecutor"
    }
}
