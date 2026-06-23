package com.ai.assistance.operit.ui.features.tasks

import android.app.Activity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.agentrun.AgentRun
import com.ai.assistance.operit.core.agentrun.AgentRunRepository
import com.ai.assistance.operit.core.approvals.ApprovalRepository
import com.ai.assistance.operit.core.approvals.ApprovalRequest
import com.ai.assistance.operit.core.approvals.ApprovalStatus
import com.ai.assistance.operit.core.bots.BotRepository
import com.ai.assistance.operit.core.bots.BotScheduler
import kotlinx.coroutines.launch

/**
 * Dialog for responding to a pending approval request. The user provides a free-form
 * text response; on submit:
 *   1. Mark the ApprovalRequest as ANSWERED with the response
 *   2. Create a follow-up AgentRun in the same chatId so the LLM continues the
 *      conversation with the user's response as the new initial user message
 *
 * The follow-up is created without a botId (since it's the user responding, not a
 * bot firing) and is recorded as status=COMPLETED for the original requesting run
 * (the run itself has already ended by the time the user sees the dialog).
 */
@Composable
fun ApprovalResponseDialog(
    approval: ApprovalRequest,
    onDismiss: () -> Unit,
) {
    // Guard: don't show dialog if the activity is finishing (prevents BadTokenException)
    if ((LocalContext.current as? Activity)?.isFinishing == true) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val approvalRepo = remember { ApprovalRepository.getInstance(context) }
    val runRepo = remember { AgentRunRepository.getInstance(context) }
    val botRepo = remember { BotRepository.getInstance(context) }

    var response by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                )
                Spacer(Modifier.padding(4.dp))
                Text("Respond to approval request")
            }
        },
        text = {
            Column {
                Text(
                    "Question:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.padding(2.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        approval.question,
                        modifier = Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.padding(12.dp))
                OutlinedTextField(
                    value = response,
                    onValueChange = { response = it; error = null },
                    label = { Text("Your response") },
                    placeholder = { Text("Approve / reject / modify — your answer here will be the bot's next instruction") },
                    minLines = 3,
                    maxLines = 8,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Spacer(Modifier.padding(4.dp))
                    Text(
                        error!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !saving && response.isNotBlank(),
                onClick = {
                    saving = true
                    error = null
                    scope.launch {
                        // Mark the approval as answered
                        val updated = approval.copy(
                            status = ApprovalStatus.ANSWERED,
                            response = response,
                            answeredAt = System.currentTimeMillis(),
                        )
                        val approvalResult = approvalRepo.update(updated)
                        if (approvalResult.isFailure) {
                            error = approvalResult.exceptionOrNull()?.message ?: "Failed to record approval"
                            saving = false
                            return@launch
                        }

                        // Create a follow-up AgentRun in the same chatId. The follow-up
                        // has no botId (the user is responding, not a bot firing) and
                        // uses the same initialMessage that the original run had PLUS
                        // the user's response. The LLM will see the prior conversation
                        // context via EnhancedAIService's per-chatId storage.
                        val followUpRun = AgentRun(
                            chatId = approval.chatId,
                            parentRunId = approval.runId,
                            depth = 1,
                            initialMessage = "[Approval response to run ${approval.runId}]\n\nUser response: $response",
                            isSubTask = false,
                            status = com.ai.assistance.operit.core.agentrun.AgentRunStatus.LIVE,
                        )
                        val createResult = runRepo.createRun(followUpRun)
                        if (createResult.isFailure) {
                            error = createResult.exceptionOrNull()?.message ?: "Failed to create follow-up run"
                            saving = false
                            return@launch
                        }

                        // Dispatch the follow-up immediately via the executor. We use
                        // a direct AgentRunExecutor instantiation rather than going
                        // through BotTools to avoid a circular path through the chat
                        // agent's tool handler.
                        val executor = com.ai.assistance.operit.core.agentrun.AgentRunExecutor(context)
                        try {
                            executor.execute(followUpRun).collect { /* drain to completion */ }
                        } catch (e: Throwable) {
                            // Errors here are already persisted in the AgentRun by the
                            // executor's finally block; just log.
                        }
                        onDismiss()
                    }
                },
            ) { Text(if (saving) "Sending..." else "Send") }
        },
        dismissButton = {
            OutlinedButton(
                enabled = !saving,
                onClick = onDismiss,
            ) { Text("Cancel") }
        },
    )
}
