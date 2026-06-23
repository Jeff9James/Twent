package com.ai.assistance.operit.core.agentrun

import android.content.Context
import com.ai.assistance.operit.api.chat.EnhancedAIService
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
 * Why this design:
 *
 * - The chat AI Agent already implements the full agentic loop (system prompt assembly, tool
 *   registration, function-calling, streaming, retry, error handling). Re-implementing any of
 *   it for bots would diverge from chat and violate Step 5's "same exact LLM config, AI Model,
 *   provider, API key" guarantee. We re-use the same code path.
 *
 * - Each run gets a unique [chatId] passed to [EnhancedAIService.getChatInstance]. That isolates
 *   the run's conversation history from other concurrent runs AND from the user's main chats.
 *   When the run completes, the transcript is durable for viewing on the calendar page but
 *   does not bleed into the next run (per the user's answer to the first clarification: "each
 *   bot run is a fresh chat session that DOES NOT need context AT ALL from previous sessions").
 *
 * - [AgentRun.isSubTask] = true is set for subagent delegations. This tells [EnhancedAIService]
 *   not to start its foreground notification slot — the slot stays with whatever chat or
 *   top-level bot spawned the subagent. Without this, two concurrent subagents would fight
 *   over the foreground notification and the user would see confusing state.
 *
 * Type-bridging note: [EnhancedAIService.sendMessage] returns the project's custom
 * `com.ai.assistance.operit.util.stream.Stream<String>` (not `kotlinx.coroutines.flow.Flow`).
 * We bridge via [kotlinx.coroutines.flow.flow] + [kotlinx.coroutines.flow.flowOn] and call the
 * Stream's suspend `collect(onEach)` directly — both APIs are suspend functions on the same
 * coroutine dispatcher so this is a transparent pass-through.
 *
 * Synchronous execution only for now. The asynchronous-handle-with-approval-pause variant
 * (the version the calendar page needs to show "WAITING_APPROVAL" rows) builds on top of this
 * in the next iteration — see requirements doc "Approval routing".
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
     *
     * Persistence: writes the run record to [AgentRunRepository] at start (status=LIVE) and
     * updates it at completion (status=COMPLETED, endedAt set, final message captured).
     * The calendar page subscribes to `AgentRunRepository.runUpdateEvents` and refreshes when
     * either event fires.
     */
    fun execute(run: AgentRun): Flow<AgentRunResult> = flow {
        val startedAt = run.startedAt
        val repository = AgentRunRepository.getInstance(context)

        // Persist the start of the run so the calendar page can show it as LIVE.
        repository.createRun(run)

        val service = EnhancedAIService.getChatInstance(context, run.chatId)
        val stream: Stream<String> = service.sendMessage(
            // Prepend a [Run context] block so the AI knows its runId/chatId/botId. This is
            // how the AI provides those values to the request_approval tool call (it has no
            // other way to discover them). The block is small and human-readable if it ever
            // surfaces in a transcript.
            message = "[Run context: runId=${run.runId} chatId=${run.chatId} botId=${run.botId ?: "(none)"}\nWhen calling request_approval, pass run_id and chat_id from this context.]\n\n${run.initialMessage}",
            chatId = run.chatId,
            chatHistory = emptyList(),
            isSubTask = run.isSubTask,
            maxTokens = 32768,
            tokenUsageThreshold = 0.95,
            // Transcript capture: EnhancedAIService calls this once with the complete
            // conversation history after the stream terminates (success or failure).
            // We update the AgentRun record in-place so the Run detail dialog can
            // show every turn, not just the final response.
            onConversationUpdate = { history ->
                val entries = history.map { (role, content) ->
                    com.ai.assistance.operit.core.agentrun.TranscriptEntry(role, content)
                }
                repository.updateRun(run.copy(transcript = entries))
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

    private companion object {
        private const val TAG = "AgentRunExecutor"
    }
}
