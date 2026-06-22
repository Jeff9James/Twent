package com.ai.assistance.operit.core.agentrun

import kotlinx.serialization.Serializable

/**
 * Output of an [AgentRun] once execution completes.
 *
 * Captures only the durable artifacts of the run — the full conversation transcript is
 * available via the per-chatId [com.ai.assistance.operit.api.chat.EnhancedAIService].
 */
@Serializable
data class AgentRunResult(
    val runId: String,
    val chatId: String,
    val finalMessage: String,
    val status: AgentRunStatus,
    val startedAt: Long,
    val endedAt: Long,
    val durationMs: Long,
    val toolCallCount: Int = 0,
)
