package com.twent.core.agentrun

import android.content.Context
import com.twent.api.chat.EnhancedAIService
import com.twent.core.bots.AgentType
import com.twent.core.bots.BotRepository
import com.twent.data.model.ChatHistory
import com.twent.data.model.ChatMessage
import com.twent.data.repository.ChatHistoryManager
import com.twent.features.AppGraph
import com.twent.features.voice.DelegatedOverlayOutcome
import com.twent.features.voice.VoiceSessionController
import com.twent.util.AppLogger
import com.twent.util.stream.Stream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Executes an [AgentRun] by routing it through the right agent variant:
 * - [AgentType.AI_CHAT] (default): the existing [EnhancedAIService] — the very
 *   same runtime used by AI Chat. This is the load-bearing primitive for bots and
 *   subagents: the ONLY difference from chat is the initial user message comes
 *   from the bot config instead of the user's keyboard.
 * - [AgentType.OVERLAY]: the overlay AI agent the user drives via the home/power
 *   long-press — routed through the shared [AppGraph.voiceController] singleton
 *   (NEVER a fresh orchestrator), so a delegated run shows the exact same
 *   dynamic island, working pill, cursor pointer + shape highlighter, and TTS +
 *   text reply as a user-initiated one.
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
        val group = when (source) {
            "bot_run" -> "Bots"
            "subagent_run" -> "Subagents"
            else -> null
        }

        // Persist the start of the run so the calendar page can show it as LIVE.
        repository.createRun(run)

        // Create the chat session with an initial user message and an empty AI message.
        // The user message gets timestamp = T, the AI message gets T+1 so it appears
        // BELOW the user prompt in the chat UI (messages sorted by timestamp ascending).
        // Note: per-chunk Room updates Do Not trigger UI refreshes because the chat UI
        // uses a StateFlow, not a room Flow. The final saveChatHistory below is what
        // makes the response user-visible after the run completes.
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
                    group = group,
                )
            )
            AppLogger.d(TAG, "Bot chat session registered: $title ($source)")
        }.onFailure { e ->
            AppLogger.w(TAG, "Failed to register bot chat at start: ${e.message}")
        }

        // Update the main service's processing state so the chat UI shows progress
        // (the bot's own EnhancedAIService is a separate instance whose state the UI
        // doesn't observe).
        val mainService = EnhancedAIService.getInstance(context)
        mainService.updateProcessingState(com.twent.data.model.InputProcessingState.Processing(
            context.getString(com.twent.R.string.enhanced_processing_message)
        ))

        // Which agent variant runs this run: explicit on the run (subagents,
        // chat-fired bots), else the owning bot's configured agent type
        // (scheduler/webhook/MCP/Composio firings), else AI_CHAT.
        val agentType = resolveAgentType(run)

        var response = ""
        val responseBuilder = StringBuilder()
        var failed = false
        var cancelled = false
        try {
            response = if (agentType == AgentType.OVERLAY) {
                // OVERLAY agent: the EXACT same agent the user drives via the
                // home/power long-press — same dynamic island, working pill,
                // cursor pointer + shape highlighter, and TTS + text reply.
                // Runs through the shared AppGraph.voiceController singleton
                // (never a fresh orchestrator). The outcome carries the spoken
                // reply plus the agent's step report; the final message is the
                // reply followed by the report so the parent agent and the chat
                // session both see exactly what the subagent did.
                val outcome = runOverlay(run)
                val reply = outcome.reply
                if (reply == VoiceSessionController.STOPPED_REPLY) {
                    cancelled = true
                } else if (reply.startsWith(VoiceSessionController.DELEGATED_FAILURE_PREFIX) ||
                    reply.startsWith("Overlay agent is off") ||
                    reply.startsWith("No model configured")
                ) {
                    failed = true
                }
                outcome.stepReport.takeIf { it.isNotBlank() }
                    ?.let { "$reply\n\n$it" }
                    ?: reply
            } else {
                // AI_CHAT agent: existing path via EnhancedAIService.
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

                stream.collect { chunk ->
                    responseBuilder.append(chunk)
                    response = responseBuilder.toString()
                    // Stream each chunk to Room — the ChatHistoryDelegate observes
                    // chatUpdateEvents and reloads the StateFlow, making the bot's
                    // response appear in real-time in the chat UI.
                    val currentText = response
                    runCatching {
                        chatHistoryManager.saveChatHistory(
                            ChatHistory(
                                id = run.chatId,
                                title = title,
                                messages = listOf(
                                    ChatMessage(sender = "user", content = run.initialMessage, timestamp = baseTimestamp),
                                    ChatMessage(sender = "ai", content = currentText, timestamp = baseTimestamp + 1),
                                ),
                                source = source,
                                group = group,
                            )
                        )
                    }.onFailure { e ->
                        AppLogger.w(TAG, "Failed to stream chunk to chat: ${e.message}")
                    }
                }
                response
            }
        } catch (c: CancellationException) {
            cancelled = true
            throw c
        } catch (e: Throwable) {
            failed = true
            AppLogger.e(TAG, "AgentRun ${run.runId} failed during collection", e)
            throw e
        } finally {
            val endedAt = System.currentTimeMillis()
            val finalStatus = when {
                cancelled -> AgentRunStatus.CANCELLED
                failed -> AgentRunStatus.FAILED
                else -> AgentRunStatus.COMPLETED
            }
            val finalRun = run.copy(
                status = finalStatus,
                endedAt = endedAt,
                finalMessage = response,
            )
            repository.updateRun(finalRun)

            // Reset the main service's processing state back to Idle
            mainService.updateProcessingState(com.twent.data.model.InputProcessingState.Idle)

            // Final save: persist the complete message content
            runCatching {
                val messages = mutableListOf(
                    ChatMessage(sender = "user", content = run.initialMessage, timestamp = baseTimestamp),
                    ChatMessage(sender = "ai", content = response, timestamp = baseTimestamp + 1),
                )
                chatHistoryManager.saveChatHistory(
                    ChatHistory(
                        id = run.chatId,
                        title = title,
                        messages = messages,
                        source = source,
                        group = group,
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
                finalMessage = response,
                status = when {
                    cancelled -> AgentRunStatus.CANCELLED
                    failed -> AgentRunStatus.FAILED
                    else -> AgentRunStatus.COMPLETED
                },
                startedAt = startedAt,
                endedAt = endedAt,
                durationMs = endedAt - startedAt,
            )
        )
    }.flowOn(Dispatchers.IO)

    /**
     * Resolves which agent variant executes [run]: the run's explicit
     * [AgentRun.agentType] wins; otherwise the owning bot's configured
     * [AgentType]; otherwise [AgentType.AI_CHAT].
     */
    private suspend fun resolveAgentType(run: AgentRun): AgentType {
        run.agentType?.let { return it }
        val botId = run.botId ?: return AgentType.AI_CHAT
        return runCatching {
            BotRepository.getInstance(context).getBotById(botId).getOrNull()?.agentType
        }.getOrNull() ?: AgentType.AI_CHAT
    }

    /**
     * Executes an OVERLAY-type run through the SHARED overlay agent — the same
     * [com.twent.features.voice.VoiceSessionController] singleton the island
     * binds to. Returns the spoken reply plus a step report. ALL delegated
     * overlay runs — subagents (no owning bot) AND bots — pass
     * [VoiceSessionController.runDelegatedOverlayTask]'s
     * bringToForegroundOnFinish so the user is redirected to the Twent chat on
     * completion and never misses the report.
     */
    private suspend fun runOverlay(run: AgentRun): DelegatedOverlayOutcome {
        if (!AppGraph.isInitialized) AppGraph.init(context)
        return AppGraph.voiceController.runDelegatedOverlayTask(
            task = run.initialMessage,
            // Every delegated overlay execution (bot OR subagent) redirects to
            // the Twent app on completion so the user doesn't miss the result.
            bringToForegroundOnFinish = true,
        )
    }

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
