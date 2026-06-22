package com.ai.assistance.operit.core.approvals

import android.content.Context
import com.ai.assistance.operit.core.tools.StringResultData
import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolResult
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.runBlocking

/**
 * Tool-side facade: chat agent AND bot runs can call [requestApproval] to halt for human /
 * head-agent decision. The caller doesn't halt mid-run; it produces a final response that
 * says "I've requested approval, the user will see it on the Tasks page". The follow-up
 * response from the user (or another agent) creates a new AgentRun in the same chatId so
 * the LLM retains conversation context.
 *
 * For the head-agent path: the head chat agent can also call [provideApproval] to answer
 * an approval request on behalf of a different run. This is what makes "head AI Agent's
 * decisions" work — when a bot run is waiting and the user has the head chat agent open,
 * the head agent sees the request via its own prompt (the head agent could be subscribed to
 * approval events) and answers via provideApproval.
 */
class ApprovalTools(private val context: Context) {

    private val repository = ApprovalRepository.getInstance(context)

    /**
     * Tool executor: request_approval. Creates a pending ApprovalRequest and returns a
     * short message acknowledging the request. The caller should produce a final
     * assistant turn that informs the user that approval is pending.
     */
    fun requestApproval(tool: AITool): ToolResult {
        val question = tool.parameters.find { it.name == "question" }?.value ?: ""
        if (question.isBlank()) {
            return failure(tool, "question is required")
        }
        val runId = tool.parameters.find { it.name == "run_id" }?.value
            ?: error("request_approval requires run_id parameter (injected by AgentRunExecutor)")
        val botId = tool.parameters.find { it.name == "bot_id" }?.value
        val chatId = tool.parameters.find { it.name == "chat_id" }?.value
            ?: error("request_approval requires chat_id parameter (injected by AgentRunExecutor)")

        val request = ApprovalRequest(
            runId = runId,
            botId = botId,
            chatId = chatId,
            question = question,
        )
        return runBlocking { repository.create(request) }.fold(
            onSuccess = {
                AppLogger.d(TAG, "request_approval: created ${it.id} for run=${it.runId}")
                success(tool, "Approval request recorded (id=${it.id}). The user will see it on the Tasks page and can respond via a follow-up run in the same chat context. End your current turn now.")
            },
            onFailure = { failure(tool, it.message ?: "unknown error") },
        )
    }

    /**
     * Tool executor: provide_approval. The head chat agent (or a tool-using user flow) calls
     * this to answer a pending ApprovalRequest. Marks the approval ANSWERED and stores the
     * response; a follow-up AgentRun in the same chatId should be started separately
     * (the follow-up is initiated by the user/head-agent themselves, not by this tool —
     * the tool just records the decision).
     */
    fun provideApproval(tool: AITool): ToolResult {
        val approvalId = tool.parameters.find { it.name == "approval_id" }?.value ?: ""
        if (approvalId.isBlank()) return failure(tool, "approval_id is required")
        val response = tool.parameters.find { it.name == "response" }?.value ?: ""
        if (response.isBlank()) return failure(tool, "response is required")

        val pending = runBlocking { repository.get(approvalId) }.getOrNull()
            ?: return failure(tool, "Approval not found: $approvalId")
        if (pending.status != ApprovalStatus.PENDING) {
            return failure(tool, "Approval $approvalId already ${pending.status.name}")
        }

        val answered = pending.copy(
            status = ApprovalStatus.ANSWERED,
            response = response,
            answeredAt = System.currentTimeMillis(),
        )
        return runBlocking { repository.update(answered) }.fold(
            onSuccess = {
                AppLogger.d(TAG, "provide_approval: ${it.id} answered")
                success(tool, "Approval recorded. To continue the original run with this response, start a follow-up AgentRun in the same chatId (${pending.chatId}) with the response as the initial user message.")
            },
            onFailure = { failure(tool, it.message ?: "unknown error") },
        )
    }

    /** Tool executor: list_pending_approvals. For the head agent / debugging. */
    fun listPendingApprovals(tool: AITool): ToolResult {
        val pending = runBlocking { repository.listPending() }.getOrNull().orEmpty()
        if (pending.isEmpty()) return success(tool, "No pending approvals.")
        val sb = StringBuilder("Pending approvals (${pending.size}):\n")
        pending.forEach { req ->
            sb.appendLine("- ${req.id}  run=${req.runId}  chat=${req.chatId.take(8)}  bot=${req.botId?.take(8) ?: "(no bot)"}  question=\"${req.question.take(120)}\"")
        }
        return success(tool, sb.toString().trim())
    }

    private fun success(tool: AITool, message: String): ToolResult =
        ToolResult(toolName = tool.name, success = true, result = StringResultData(message))

    private fun failure(tool: AITool, error: String): ToolResult =
        ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = error)

    companion object {
        private const val TAG = "ApprovalTools"
    }
}
