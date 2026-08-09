package com.twent.ui.features.tasks

import android.app.Activity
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
import com.twent.core.bots.Bot
import com.twent.core.bots.BotRepository
import com.twent.core.bots.BotScheduler
import com.twent.core.bots.AgentType
import com.twent.core.bots.CreatedBy
import com.twent.core.bots.CronParser
import com.twent.core.bots.TriggerSpec
import com.twent.core.bots.TriggerType
import com.twent.core.agentrun.AgentRunStatus
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import java.util.TimeZone

/**
 * Bot form for both creating and editing bots. Per the user's spec: "these 'bots', can
 * either be created by the user (if technical) or by the AI Agent in the AI Chat page".
 * For v1 the user-driven path is this dialog. The AI path is the `create_bot` tool.
 *
 * Supported trigger types:
 * - MANUAL: bot exists, fires only when user/chat-agent triggers it explicitly.
 * - SCHEDULED: bot fires on a cron expression. WorkManager schedules via BotScheduler.
 * - WEBHOOK: bot fires on a local HTTP POST with valid X-Bot-Token. NanoHTTPD + WebhookServer.
 *
 * WEBHOOK / MCP_EVENT / COMPOSIO_EVENT trigger types (other than WEBHOOK) are intentionally
 * blocked with explicit errors — those dispatchers aren't built yet. The form only offers
 * what the system can actually fire today.
 *
 * @param initial Optional existing bot. If non-null, the form pre-fills with the bot's
 * current values and submits via updateBot (preserving id + createdAt + createdBy).
 * If null, the form is in "create" mode and generates a fresh UUID on submit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BotFormDialog(
    initial: Bot? = null,
    onDismiss: () -> Unit,
    onSaved: (Bot) -> Unit = {},
) {
    // Guard: Do Not show dialog if the activity is finishing (prevents BadTokenException)
    if ((LocalContext.current as? Activity)?.isFinishing == true) return

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { BotRepository.getInstance(context) }

    val isEdit = initial != null

    var name by remember { mutableStateOf(initial?.name ?: "") }
    var prompt by remember { mutableStateOf(initial?.prompt ?: "") }
    var agentType by remember { mutableStateOf(initial?.agentType ?: AgentType.AI_CHAT) }
    var triggerType by remember { mutableStateOf(initial?.triggerType ?: TriggerType.MANUAL) }
    var cronExpression by remember { mutableStateOf(
        (initial?.triggerSpec as? TriggerSpec.Schedule)?.cronExpression ?: "0 9 * * *"
    ) }
    var timezone by remember { mutableStateOf(
        (initial?.triggerSpec as? TriggerSpec.Schedule)?.timezone ?: TimeZone.getDefault().id
    ) }
    var webhookPath by remember { mutableStateOf(
        (initial?.triggerSpec as? TriggerSpec.Webhook)?.path ?: "/my-bot"
    ) }
    var webhookSecret by remember { mutableStateOf(
        (initial?.triggerSpec as? TriggerSpec.Webhook)?.secret ?: ""
    ) }
    var mcpServerId by remember { mutableStateOf(
        (initial?.triggerSpec as? TriggerSpec.McpEvent)?.mcpServerId ?: ""
    ) }
    var mcpEventName by remember { mutableStateOf(
        (initial?.triggerSpec as? TriggerSpec.McpEvent)?.eventName ?: ""
    ) }
    var composioToolkit by remember { mutableStateOf(
        (initial?.triggerSpec as? TriggerSpec.ComposioEvent)?.toolkit ?: ""
    ) }
    var composioTriggerName by remember { mutableStateOf(
        (initial?.triggerSpec as? TriggerSpec.ComposioEvent)?.triggerName ?: ""
    ) }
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
                if (mcpServerId.isBlank()) { error = "Server id is required for MCP_EVENT"; return null }
                if (mcpEventName.isBlank()) { error = "Event name is required for MCP_EVENT"; return null }
                // Note: McpEventDispatcher is a scaffold. The user must register an
                // McpEventSource for the bot to actually fire. We persist the config
                // anyway so the bot is configured correctly when the user wires it up.
                TriggerSpec.McpEvent(mcpServerId = mcpServerId, eventName = mcpEventName)
            }
            TriggerType.COMPOSIO_EVENT -> {
                if (composioToolkit.isBlank()) { error = "Toolkit is required for COMPOSIO_EVENT"; return null }
                if (composioTriggerName.isBlank()) { error = "Trigger name is required for COMPOSIO_EVENT"; return null }
                // Note: ComposioEventDispatcher polls the API. The user must call
                // ComposioEventDispatcher.setApiKey(...) for the bot to actually fire.
                TriggerSpec.ComposioEvent(toolkit = composioToolkit, triggerName = composioTriggerName)
            }
        }
        // Preserve id, createdBy, createdAt on edit; generate fresh on create.
        return Bot(
            id = initial?.id ?: java.util.UUID.randomUUID().toString(),
            name = name.trim(),
            prompt = prompt.trim(),
            agentType = agentType,
            triggerType = triggerType,
            triggerSpec = spec,
            createdBy = initial?.createdBy ?: CreatedBy.USER,
            memoryEnabled = initial?.memoryEnabled ?: false,
            status = initial?.status ?: AgentRunStatus.DORMANT,
            lastRunAt = initial?.lastRunAt,
            nextRunAt = initial?.nextRunAt,
            createdAt = initial?.createdAt ?: System.currentTimeMillis(),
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
                    "Agent Type",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = agentType == AgentType.AI_CHAT,
                        onClick = { agentType = AgentType.AI_CHAT; error = null },
                        label = { Text("AI Chat") },
                    )
                    FilterChip(
                        selected = agentType == AgentType.OVERLAY,
                        onClick = { agentType = AgentType.OVERLAY; error = null },
                        label = { Text("Overlay") },
                    )
                }
                Text(
                    if (agentType == AgentType.OVERLAY)
                        "Runs through the overlay agent (home/power long-press): UI automation, on-screen explanations, dynamic island, cursor pointer + shape highlighter, TTS."
                    else
                        "Standard text agent in the AI Chat page.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    FilterChip(
                        selected = triggerType == TriggerType.MCP_EVENT,
                        onClick = { triggerType = TriggerType.MCP_EVENT; error = null },
                        label = { Text("MCP") },
                    )
                    FilterChip(
                        selected = triggerType == TriggerType.COMPOSIO_EVENT,
                        onClick = { triggerType = TriggerType.COMPOSIO_EVENT; error = null },
                        label = { Text("Composio") },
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
                if (triggerType == TriggerType.MCP_EVENT) {
                    OutlinedTextField(
                        value = mcpServerId,
                        onValueChange = { mcpServerId = it; error = null },
                        label = { Text("MCP server id") },
                        placeholder = { Text("e.g. my-mcp-server") },
                        supportingText = {
                            Text("McpEventDispatcher must be wired with an McpEventSource for this id. Most MCP servers Do Not push events — consider WEBHOOK with an MCP server that forwards.")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = mcpEventName,
                        onValueChange = { mcpEventName = it; error = null },
                        label = { Text("Event name") },
                        placeholder = { Text("e.g. new_message") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (triggerType == TriggerType.COMPOSIO_EVENT) {
                    OutlinedTextField(
                        value = composioToolkit,
                        onValueChange = { composioToolkit = it; error = null },
                        label = { Text("Composio toolkit") },
                        placeholder = { Text("e.g. gmail, github, slack") },
                        supportingText = {
                            Text("ComposioEventDispatcher.setApiKey(...) must be called with a valid Composio API key for polling to work.")
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = composioTriggerName,
                        onValueChange = { composioTriggerName = it; error = null },
                        label = { Text("Composio trigger name") },
                        placeholder = { Text("e.g. NEW_EMAIL") },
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
                        val result = if (isEdit) {
                            // On edit: tear down old dispatcher wiring FIRST so a race
                            // doesn't re-create the previous schedule after update.
                                        when (initial?.triggerType) {
                                            TriggerType.SCHEDULED -> BotScheduler.cancelBot(context, bot.id)
                                            TriggerType.WEBHOOK ->
                                                com.twent.core.bots.WebhookServer
                                                    .getInstance(context).reconcileRoutes()
                                            TriggerType.MCP_EVENT ->
                                                com.twent.core.bots.McpEventDispatcher.start()
                                            TriggerType.COMPOSIO_EVENT ->
                                                com.twent.core.bots.ComposioEventDispatcher.start()
                                            else -> {}
                                        }
                            repository.updateBot(bot)
                        } else {
                            repository.createBot(bot)
                        }
                        result.fold(
                            onSuccess = { saved ->
                                // Wire up new dispatchers for the saved bot.
                                when (saved.triggerType) {
                                    TriggerType.SCHEDULED ->
                                        BotScheduler.scheduleBot(context, saved)
                                    TriggerType.WEBHOOK ->
                                        com.twent.core.bots.WebhookServer
                                            .getInstance(context).reconcileRoutes()
                                    TriggerType.MCP_EVENT ->
                                        com.twent.core.bots.McpEventDispatcher.start()
                                    TriggerType.COMPOSIO_EVENT ->
                                        com.twent.core.bots.ComposioEventDispatcher.start()
                                    else -> {}
                                }
                                onSaved(saved)
                                onDismiss()
                            },
                            onFailure = { e ->
                                error = e.message ?: "Save failed"
                                saving = false
                            },
                        )
                    }
                },
            ) { Text(if (isEdit) "Save" else "Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("Cancel") }
        },
    )
}
