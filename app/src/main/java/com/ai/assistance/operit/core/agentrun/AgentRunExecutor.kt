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
 * On run completion the conversation is persisted as a [ChatHistory] via [ChatHistoryManager]
 * so the bot/subagent conversation appears as a clickable session in the AI Chat page's
 * session list with a "🤖 Bot: <name>" or "🧠 Subagent" title.
 */
class AgentRunExecutor(private val context: Context) {

    fun execute(run: AgentRun): Flow<AgentRunResult> = flow {
        val startedAt = run.startedAt
        val repository = AgentRunRepository.getInstance(context)
        val chatHistoryManager = ChatHistoryManager.getInstance(context)
        val title = buildChatTitle(run)
        val source = if (run.botId != null) "bot_run" else "subagent_run"

        // Persist the start of the run so the calendar page can show it as LIVE.
        repository.createRun(run)

        // Create the chat session with an initial user message and an empty AI message.
        // The user message gets timestamp = T, the AI message gets T+1 so it appears
        // BELOW the user prompt in the chat UI (messages sorted by timestamp ascending).
        val baseTimestamp = System.currentTimeMillis()
        runCatching {
            val initialMessages = mutableListOf(
                ChatMessage(sender = "user", content = run.initialMessage, timestamp = baseTimestamp),
                ChatMessage(sender = "ai", content = "", timestamp = baseTimestamp + 1),
            )
            chatHistoryManager.saveChatHistory(
                ChatHistory(
                    id = run.chatId,
                    title = title,
                    messages = initialMessages,
                    source = source,
                )
            )
            AppLogger.d(TAG, "Bot chat session registered: $title ($source)")
        }.onFailure { e ->
            AppLogger.w(TAG, "Failed to register bot chat at start: ${e.message}")
        }

        val service = EnhancedAIService.getChatInstance(context, run.chatId)
        val stream: Stream<String> = service.sendMessage(
            message = "[Run context: runId=${run.runId} chatId=${run.chatId} botId=${run.botId ?: "(none)"}\nWhen calling request_approval, pass run_id and chat_id from this context.]\n\n${run.initialMessage}",
            chatId = run.chatId,
            chatHistory = emptyList(),
            isSubTask = run.isSubTask,
            maxTokens = 131072,
            tokenUsageThreshold = 0.95,
            onConversationUpdate = { history ->
                val entries = history.map { (role, content) ->
                    TranscriptEntry(role, content)
                }
                repository.updateRun(run.copy(transcript = entries))
            },
        )

        val response = StringBuilder()
        var failed = false
        try {
            stream.collect { chunk ->
                response.append(chunk)
                // Stream each chunk to Room so the chat UI shows the response in real-time
                val currentText = response.toString()
                runCatching {
                    chatHistoryManager.updateMessage(
                        chatId = run.chatId,
                        message = ChatMessage(
                            sender = "ai",
                            content = currentText,
                            timestamp = baseTimestamp + 1,
                        ),
                    )
                }.onFailure { e ->
                    AppLogger.w(TAG, "Failed to stream chunk to chat: ${e.message}")
                }
            }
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

            // Final save: persist the complete message content as the definitive snapshot
            runCatching {
                val messages = mutableListOf(
                    ChatMessage(sender = "user", content = run.initialMessage, timestamp = baseTimestamp),
                    ChatMessage(sender = "ai", content = response.toString(), timestamp = baseTimestamp + 1),
                )
                chatHistoryManager.saveChatHistory(
                    ChatHistory(
                        id = run.chatId,
                        title = title,
                        messages = messages,
                        source = source,
                    )
                )
            }.onFailure { e ->
                AppLogger.w(TAG, "Failed to persist bot chat final snapshot: ${e.message}")
            }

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

    private suspend fun buildChatTitle(run: AgentRun): String {
        if (run.botId != null) {
            val botName = runCatching {
                BotRepository.getInstance(context).getBotById(run.botId!!).getOrNull()?.name
            }.getOrNull()
            if (!botName.isNullOrBlank()) return "🤖 Bot: $botName"
        }
        val preview = run.initialMessage.take(80).replace("\n", " ").trim()
        val prefix = if (run.botId != null) "🤖 Bot" else "🧠 Subagent"
        return "$prefix: $preview"
    }

    private companion object {
        private const val TAG = "AgentRunExecutor"
    }
}
