package com.twent.core.agents

import android.content.Context
import com.twent.core.agentrun.AgentRun
import com.twent.core.agentrun.AgentRunExecutor
import com.twent.core.bots.AgentType
import com.twent.core.tools.StringResultData
import com.twent.data.model.AITool
import com.twent.data.model.ToolResult
import com.twent.util.AppLogger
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

    private fun success(tool: AITool, message: String): ToolResult =
        ToolResult(toolName = tool.name, success = true, result = StringResultData(message))

    private fun failure(tool: AITool, error: String): ToolResult =
        ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = error)

    companion object {
        private const val TAG = "SubagentTools"
        /** Matches the default from the requirements doc. Configurable per-call via parent_depth. */
        const val MAX_DEPTH = 3
        /** Max delegation calls per session before forcing the LLM to work with existing results. */
        const val MAX_DELEGATIONS_PER_SESSION = 2
        /** Reset delegation counter after 5 minutes of inactivity. */
        const val DELEGATION_COOLDOWN_MS = 300_000L
    }
}
