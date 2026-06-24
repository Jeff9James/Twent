package com.ai.assistance.operit.core.agents

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tracks running subagents so the UI can show a spinner + live output
 * next to incomplete [delegate_subagent] tool calls.
 *
 * Registered by [SubagentTools.delegateSubagent] when a subagent starts
 * and unregistered when it completes (success or failure).
 *
 * The UI layer (SubagentCard) reads [activeRuns] to detect whether a
 * subagent matching its extracted task description is still in flight.
 */
object SubagentRunTracker {

    private val _activeRuns = MutableStateFlow<Map<String, RunningSubagent>>(emptyMap())
    val activeRuns: StateFlow<Map<String, RunningSubagent>> = _activeRuns.asStateFlow()

    data class RunningSubagent(
        val runId: String,
        val chatId: String,
        val taskDescription: String,
        val depth: Int,
    )

    /**
     * Register a subagent that is about to execute.
     * [taskDescription] is used as the key so the UI can match it against
     * the extracted task_description from the message content.
     */
    fun register(
        runId: String,
        chatId: String,
        taskDescription: String,
        depth: Int,
    ) {
        _activeRuns.value = _activeRuns.value + (taskDescription to RunningSubagent(
            runId = runId,
            chatId = chatId,
            taskDescription = taskDescription,
            depth = depth,
        ))
    }

    /**
     * Unregister a subagent that has completed (or failed).
     */
    fun unregister(runId: String) {
        _activeRuns.value = _activeRuns.value.filterValues { it.runId != runId }
    }

    /**
     * Find a running subagent by task description.
     */
    fun findByTaskDescription(taskDescription: String): RunningSubagent? {
        return _activeRuns.value[taskDescription]
    }
}
