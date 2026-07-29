package com.twent.core.agents

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.twent.core.agentrun.AgentRun
import com.twent.core.agentrun.AgentRunExecutor
import com.twent.core.bots.AgentType
import com.twent.core.bots.BotTools
import com.twent.core.tools.StringResultData
import com.twent.data.model.AITool
import com.twent.data.model.ToolResult
import com.twent.util.AppLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Subagent delegation: the chat AI Agent's tool surface for spawning ephemeral child runs.
 *
 * Mirrors Hermes Agent's [delegate_task] pattern:
 *   1. The head (chat) agent decides a subtask warrants its own focused run.
 *   2. It calls `delegate_subagent(task_description, ...)` with the subtask as a string.
 *   3. A fresh [AgentRun] executes against the SAME EnhancedAIService, the SAME system
 *      prompts, the SAME tool set, the SAME LLM config — only the initial user message
 *      (the task description) differs.
 *   4. The run is marked [isSubTask] = true so it does NOT claim the foreground AI
 *      service notification slot — that slot stays with the head chat agent.
 *   5. The final assistant message is returned as the tool result. The head agent
 *      continues with that result in its own context.
 *
 * [agent_type] parameter selects which agent variant runs the subtask:
 * - `AI_CHAT` (default): runs through [AgentRunExecutor] — same as the existing behavior.
 * - `OVERLAY`: launches the overlay voice agent via [com.twent.voice.ConversationalAgentService]
 *   with the task description auto-inserted. The overlay runs asynchronously and executes
 *   the task using screen observation and UI automation.
 *
 * Why a fresh run (not a continuation of the parent's chat history):
 *   - Subagents must not inherit the parent's conversation context — that would let one
 *     parent's polluted history corrupt every delegated subtask's reasoning.
 *   - Per the user's spec: "each subagent must have the exact same system prompt(s) and
 *     available tools as the AI Agent in the AI Chat page" — meaning the *capability*
 *     is identical, not the conversation state.
 *
 * Recursive delegation: a subagent can call `delegate_subagent` itself, bounded by a
 * configured max depth (default 3). The depth propagates via [AgentRun.depth] so a depth
 * check at the executor rejects runaway recursion.
 */
class SubagentTools(private val context: Context) {

    private val executor = AgentRunExecutor(context)

    /**
     * Per-session delegation counter to prevent infinite re-delegation loops.
     * When the chat agent's LLM gets a bad subagent result and keeps re-delegating
     * the same task, this counter stops it after [MAX_DELEGATIONS_PER_SESSION] calls.
     * Resets after [DELEGATION_COOLDOWN_MS] of inactivity.
     */
    private var delegationCount = 0
    private var lastDelegationTime = 0L

    private fun checkDelegationLimit(): String? {
        val now = System.currentTimeMillis()
        // Reset counter if enough time has passed (fresh conversation)
        if (now - lastDelegationTime > DELEGATION_COOLDOWN_MS) {
            delegationCount = 0
        }
        delegationCount++
        lastDelegationTime = now
        if (delegationCount > MAX_DELEGATIONS_PER_SESSION) {
            return "Delegation limit reached ($MAX_DELEGATIONS_PER_SESSION per session). " +
                "You must work with the results you already have. Do NOT call delegate_subagent again."
        }
        return null // OK to proceed
    }

    /**
     * Tool executor: delegate_subagent.
     * result. The head agent sees only the final message in its own context (not the full
     * transcript) — matches the user's spec: "each subagent must have the exact same system
     * prompt(s) and available tools". The transcript lives in the per-chatId EnhancedAIService
     * for later inspection via the calendar page.
     *
     * When `agent_type` is "OVERLAY", the overlay voice agent is launched with the task
     * description auto-inserted and runs asynchronously via the ConversationalAgentService.
     */
    fun delegateSubagent(tool: AITool): ToolResult {
        // Enforce per-session delegation limit to prevent infinite re-delegation loops
        val limitError = checkDelegationLimit()
        if (limitError != null) {
            AppLogger.w(TAG, "delegate_subagent: $limitError")
            return failure(tool, limitError)
        }

        val taskDescription = tool.parameters.find { it.name == "task_description" }?.value ?: ""
        if (taskDescription.isBlank()) return failure(tool, "task_description is required")

        val agentTypeStr = tool.parameters.find { it.name == "agent_type" }?.value ?: "AI_CHAT"
        val agentType = runCatching { AgentType.valueOf(agentTypeStr.uppercase()) }
            .getOrNull()
            ?: return failure(tool, "agent_type must be one of ${AgentType.values().joinToString { it.name }}")

        // OVERLAY agent: launch ConversationalAgentService with the task description
        if (agentType == AgentType.OVERLAY) {
            // delegateOverlaySubagent is suspend; bridge from non-suspend executor
            return kotlinx.coroutines.runBlocking { delegateOverlaySubagent(tool, taskDescription) }
        }

        // AI_CHAT agent: existing path via AgentRunExecutor
        val parentDepth = tool.parameters.find { it.name == "parent_depth" }?.value?.toIntOrNull() ?: 1
        if (parentDepth >= MAX_DEPTH) {
            return failure(tool, "Maximum subagent delegation depth ($MAX_DEPTH) exceeded")
        }

        val run = AgentRun(
            parentRunId = null,  // populated by the parent run if available
            initialMessage = taskDescription,
            isSubTask = true,
            depth = parentDepth + 1,
        )
        AppLogger.d(TAG, "delegate_subagent: spawning depth-${run.depth} subagent, run=${run.runId} via AI_CHAT")

        // Register with the UI tracker so SubagentCard shows a spinner
        SubagentRunTracker.register(
            runId = run.runId,
            chatId = run.chatId,
            taskDescription = taskDescription,
            depth = run.depth,
        )

        return runCatching {
            runBlocking { executor.execute(run).first() }
        }.fold(
            onSuccess = { result ->
                SubagentRunTracker.unregister(run.runId)
                AppLogger.d(TAG, "delegate_subagent: depth-${run.depth} completed in ${result.durationMs}ms")
                success(tool, result.finalMessage)
            },
            onFailure = { e ->
                SubagentRunTracker.unregister(run.runId)
                AppLogger.e(TAG, "delegate_subagent: depth-${run.depth} failed", e)
                failure(tool, "subagent failed: ${e.message ?: "unknown error"}")
            },
        )
    }

    /**
     * Launches the overlay voice agent with the subagent's task description auto-inserted.
     * Waits synchronously for the overlay to complete and returns its final message.
     *
     * Uses a [CompletableDeferred] set on [com.twent.voice.v2.AgentService.taskCompletionDeferred]
     * so the overlay signals completion back to this caller. Times out after [OVERLAY_TIMEOUT_MS].
     */
    private suspend fun delegateOverlaySubagent(tool: AITool, taskDescription: String): ToolResult {
        // Prepend focused task instructions so the overlay doesn't wander off
        val focusedTask = "[DELEGATED TASK — FOCUS]\n" +
            "You have ONE specific task. Do EXACTLY what is described below and nothing else.\n" +
            "Do NOT open extra apps, click extra links, or explore beyond what is needed.\n" +
            "As soon as you have the information or have completed the action, call 'done' immediately.\n" +
            "Return the specific result (text, data, confirmation) — not a description of what you did.\n\n" +
            "TASK: $taskDescription"
        AppLogger.d(TAG, "delegate_subagent: launching overlay for task=\"${focusedTask.take(80)}...\"")

        // If the overlay is already running, return an error instead of queueing
        if (com.twent.voice.v2.AgentService.isRunning) {
            val currentTask = com.twent.voice.v2.AgentService.currentTask ?: "unknown"
            return failure(tool, "Overlay agent is already running task: \"$currentTask\". Ask the user to wait or stop the current task first.")
        }

        val deferred = CompletableDeferred<String?>()
        com.twent.voice.v2.AgentService.taskCompletionDeferred = deferred

        val serviceIntent = Intent(context, com.twent.voice.ConversationalAgentService::class.java).apply {
            action = BotTools.ACTION_START_OVERLAY_BOT
            putExtra(BotTools.EXTRA_INITIAL_PROMPT, focusedTask)
            putExtra(BotTools.EXTRA_BOT_ID, "")  // subagent, not a bot
            putExtra(BotTools.EXTRA_BOT_NAME, "Subagent")
        }

        return try {
            ContextCompat.startForegroundService(context, serviceIntent)
            AppLogger.d(TAG, "delegate_subagent: overlay launched, waiting for completion...")

            // Wait for the overlay to complete, up to OVERLAY_TIMEOUT_MS
            val result = withContext(Dispatchers.IO) {
                withTimeoutOrNull(OVERLAY_TIMEOUT_MS) {
                    deferred.await()
                }
            }

            when {
                result == null -> {
                    AppLogger.w(TAG, "delegate_subagent: overlay timed out after ${OVERLAY_TIMEOUT_MS / 1000}s")
                    success(
                        tool,
                        "Overlay subagent timed out after ${OVERLAY_TIMEOUT_MS / 1000} seconds.\n" +
                            "Task: \"${taskDescription.take(200)}${if (taskDescription.length > 200) "…" else ""}\"\n" +
                            "The overlay may still be running. The user can check its progress."
                    )
                }
                else -> {
                    AppLogger.d(TAG, "delegate_subagent: overlay completed with result: ${result.take(200)}")
                    success(
                        tool,
                        "Overlay subagent completed.\n" +
                            "Task: \"${taskDescription.take(200)}${if (taskDescription.length > 200) "…" else ""}\"\n" +
                            "Result:\n$result"
                    )
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "delegate_subagent: overlay delegation failed", e)
            failure(tool, "Overlay delegation failed: ${e.message ?: "unknown error"}")
        } finally {
            // Clean up: only clear the deferred if it's still ours
            if (com.twent.voice.v2.AgentService.taskCompletionDeferred === deferred) {
                com.twent.voice.v2.AgentService.taskCompletionDeferred = null
            }
        }
    }

    private fun success(tool: AITool, message: String): ToolResult =
        ToolResult(toolName = tool.name, success = true, result = StringResultData(message))

    private fun failure(tool: AITool, error: String): ToolResult =
        ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = error)

    companion object {
        private const val TAG = "SubagentTools"
        /** Matches the default from the requirements doc. Configurable per-call via parent_depth. */
        const val MAX_DEPTH = 3
        /** Timeout for overlay delegation: 3 minutes (overlay tasks can involve multiple steps). */
        const val OVERLAY_TIMEOUT_MS = 180_000L
        /** Max delegation calls per session before forcing the LLM to work with existing results. */
        const val MAX_DELEGATIONS_PER_SESSION = 2
        /** Reset delegation counter after 5 minutes of inactivity. */
        const val DELEGATION_COOLDOWN_MS = 300_000L
    }
}
