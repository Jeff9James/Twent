package com.ai.assistance.operit.ui.features.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.bots.Bot
import com.ai.assistance.operit.core.bots.BotRepository
import com.ai.assistance.operit.core.bots.BotScheduler
import com.ai.assistance.operit.core.bots.CreatedBy
import com.ai.assistance.operit.core.bots.CronParser
import com.ai.assistance.operit.core.bots.TriggerSpec
import com.ai.assistance.operit.core.bots.TriggerType
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import java.util.TimeZone

/**
 * Bot creation form for technical users. Per the user's spec: "these 'bots', can either be
 * created by the user (if technical) or by the AI Agent in the AI Chat page (if user=non-
 * technical)". Today only the AI path works (create_bot tool); this dialog closes the
 * user path.
 *
 * Supported trigger types in v1:
 * - MANUAL: bot exists, fires only when user/chat-agent triggers it explicitly.
 * - SCHEDULED: bot fires on a cron expression. WorkManager schedules via BotScheduler.
 *
 * WEBHOOK / MCP_EVENT / COMPOSIO_EVENT are intentionally not exposed in the form yet
 * because their dispatchers aren't built (those need HTTP server / MCP event subscriptions
 * / Composio Triggers API). The form only offers what the system can actually fire today.
 * Adding the rest is a follow-on once those subsystems ship.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BotCreationDialog(
    onDismiss: () -> Unit,
    onCreated: (Bot) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { BotRepository.getInstance(context) }

    var name by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var triggerType by remember { mutableStateOf(TriggerType.MANUAL) }
    var cronExpression by remember { mutableStateOf("0 9 * * *") }
    var timezone by remember { mutableStateOf(TimeZone.getDefault().id) }
    var webhookPath by remember { mutableStateOf("/my-bot") }
    var webhookSecret by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    fun validateAndBuild(): Bot? {
        if (name.isBlank()) { error = "Name is required"; return null }
        if (prompt.isBlank()) { error = "Prompt is required"; return null }
        val spec: TriggerSpec = when (triggerType) {
            TriggerType.MANUAL -> TriggerSpec.None
            TriggerType.SCHEDULED -> {
                if (cronExpression.isBlank()) {
                    error = "Cron expression is required for SCHEDULED"; return null
                }
                val tz = runCatching { TimeZone.getTimeZone(timezone) }.getOrNull()
                    ?: TimeZone.getDefault()
                val nextFire = CronParser.nextFireMillis(cronExpression, tz, System.currentTimeMillis())
                if (nextFire == null) {
                    error = "Cron expression is not in a supported pattern (see field help)"
                    return null
                }
                TriggerSpec.Schedule(cronExpression = cronExpression, timezone = timezone)
            }
            TriggerType.WEBHOOK -> {
                if (webhookPath.isBlank()) { error = "Path is required for WEBHOOK"; return null }
                if (!webhookPath.startsWith("/")) {
                    error = "Path must start with '/' (e.g. /my-bot)"; return null
                }
                if (webhookSecret.isBlank()) { error = "Secret is required for WEBHOOK"; return null }
                TriggerSpec.Webhook(path = webhookPath, secret = webhookSecret)
            }
            TriggerType.MCP_EVENT -> {
                error = "MCP_EVENT trigger type ships in a follow-on iteration"
                return null
            }
            TriggerType.COMPOSIO_EVENT -> {
                error = "COMPOSIO_EVENT trigger type ships in a follow-on iteration"
                return null
            }
        }
        return Bot(
            name = name.trim(),
            prompt = prompt.trim(),
            triggerType = triggerType,
            triggerSpec = spec,
            createdBy = CreatedBy.USER,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New bot") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("Name") },
                    placeholder = { Text("Daily summary") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it; error = null },
                    label = { Text("Initial prompt (instructions for the bot)") },
                    placeholder = { Text("Read my unread emails and summarize them in 3 bullets.") },
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Trigger",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = triggerType == TriggerType.MANUAL,
                        onClick = { triggerType = TriggerType.MANUAL; error = null },
                        label = { Text("Manual") },
                    )
                    FilterChip(
                        selected = triggerType == TriggerType.SCHEDULED,
                        onClick = { triggerType = TriggerType.SCHEDULED; error = null },
                        label = { Text("Scheduled") },
                    )
                    FilterChip(
                        selected = triggerType == TriggerType.WEBHOOK,
                        onClick = { triggerType = TriggerType.WEBHOOK; error = null },
                        label = { Text("Webhook") },
                    )
                }
                if (triggerType == TriggerType.SCHEDULED) {
                    OutlinedTextField(
                        value = cronExpression,
                        onValueChange = { cronExpression = it; error = null },
                        label = { Text("Cron expression (5 fields)") },
                        placeholder = { Text("0 9 * * *  =  every day at 09:00") },
                        supportingText = {
                            Text(
                                "Supports *, */N, M H, ranges like 1-5 (Mon-Fri). " +
                                "Day-of-month / month / named values not yet supported.",
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = timezone,
                        onValueChange = { timezone = it; error = null },
                        label = { Text("Timezone (IANA id)") },
                        placeholder = { Text("America/Los_Angeles") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (triggerType == TriggerType.WEBHOOK) {
                    OutlinedTextField(
                        value = webhookPath,
                        onValueChange = { webhookPath = it; error = null },
                        label = { Text("Path") },
                        placeholder = { Text("/my-bot") },
                        supportingText = {
                            Text("Local server listens on 0.0.0.0:8765. Send POST with header X-Bot-Token: <secret>.")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = webhookSecret,
                        onValueChange = { webhookSecret = it; error = null },
                        label = { Text("Secret (token)") },
                        placeholder = { Text("any unguessable string") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (error != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        error!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    val bot = validateAndBuild() ?: return@TextButton
                    saving = true
                    error = null
                    scope.launch {
                        val result = repository.createBot(bot)
                        result.fold(
                            onSuccess = { created ->
                                if (created.triggerType == TriggerType.SCHEDULED) {
                                    BotScheduler.scheduleBot(context, created)
                                }
                                if (created.triggerType == TriggerType.WEBHOOK) {
                                    com.ai.assistance.operit.core.bots.WebhookServer
                                        .getInstance(context)
                                        .reconcileRoutes()
                                }
                                onCreated(created)
                                onDismiss()
                            },
                            onFailure = { e ->
                                error = e.message ?: "Save failed"
                                saving = false
                            },
                        )
                    }
                },
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("Cancel") }
        },
    )
}
