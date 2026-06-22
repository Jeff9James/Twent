package com.ai.assistance.operit.core.approvals

import com.ai.assistance.operit.core.agentrun.AgentRunStatus
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * A request from an AI run (chat agent or bot) for human/head-agent approval.
 *
 * Created when the AI calls the `request_approval(question)` tool mid-run. The user (or
 * the head chat agent, if it is actively running) sees the request in the Tasks page's
 * "Pending approvals" section and can respond via a follow-up AgentRun in the same
 * chatId — so the LLM retains the conversation context when it processes the response.
 *
 * Lifecycle:
 * ```
 *   PENDING   ── respond via follow-up run ──▶  ANSWERED
 *      │
 *      ├── rejected (user dismisses without responding) ──▶  REJECTED
 *      └── expires after the run ends and 24h pass without response ──▶  EXPIRED
 * ```
 *
 * A run can have at most one pending approval at a time. Creating a new approval for a
 * run that already has a pending one overwrites the old question — the new one is the
 * thing the user should respond to.
 */
@Serializable
data class ApprovalRequest(
    val id: String = UUID.randomUUID().toString(),
    val runId: String,
    val botId: String? = null,
    val chatId: String,
    val question: String,
    val status: ApprovalStatus = ApprovalStatus.PENDING,
    val response: String? = null,
    /** ChatId of the responder (the new AgentRun that contains their response). */
    val respondedByChatId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val answeredAt: Long? = null,
)

@Serializable
enum class ApprovalStatus {
    PENDING,
    ANSWERED,
    REJECTED,
    EXPIRED,
}

/**
 * Surfaces the approval request's status as a run-level status for the calendar UI.
 * PENDING → WAITING_APPROVAL; ANSWERED/REJECTED/EXPIRED → COMPLETED (the original
 * requesting run has already ended; the follow-up run is what the user actually wants
 * to see on the timeline).
 */
fun ApprovalRequest.toRunStatus(): AgentRunStatus = when (status) {
    ApprovalStatus.PENDING -> AgentRunStatus.WAITING_APPROVAL
    else -> AgentRunStatus.COMPLETED
}
