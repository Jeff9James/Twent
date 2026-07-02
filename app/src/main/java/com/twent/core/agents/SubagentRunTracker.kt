package com.twent.core.agents

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object SubagentRunTracker {

    private val _activeRuns = MutableStateFlow<Map<String, RunningSubagent>>(emptyMap())
    val activeRuns: StateFlow<Map<String, RunningSubagent>> = _activeRuns.asStateFlow()

    data class RunningSubagent(
        val runId: String,
        val chatId: String,
        val taskDescription: String,
        val depth: Int,
    )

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

    fun unregister(runId: String) {
        _activeRuns.value = _activeRuns.value.filterValues { it.runId != runId }
    }

    fun findByTaskDescription(taskDescription: String): RunningSubagent? {
        return _activeRuns.value[taskDescription]
    }

    fun reset() {
        _activeRuns.value = emptyMap()
    }
}
