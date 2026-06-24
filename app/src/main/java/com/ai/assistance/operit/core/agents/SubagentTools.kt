package com.ai.assistance.operit.core.agents

import android.content.Context
import com.ai.assistance.operit.core.agentrun.AgentRun
import com.ai.assistance.operit.core.agentrun.AgentRunExecutor
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.util.AppLogger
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
     * Tool executor: delegate_subagent. Returns the subagent's final message as the tool
     * result. The head agent sees only the final message in its own context (not the full
     * transcript) — matches the user's spec: "each subagent must have the exact same system
     * prompt(s) and available tools". The transcript lives in the per-chatId EnhancedAIService
     * for later inspection via the calendar page.
     */
    fun delegateSubagent(tool: AITool): ToolResult {
        val taskDescription = tool.parameters.find { it.name == "task_description" }?.value ?: ""
        if (taskDescription.isBlank()) return failure(tool, "task_description is required")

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
        AppLogger.d(TAG, "delegate_subagent: spawning depth-${run.depth} subagent, run=${run.runId}")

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
    }
}
