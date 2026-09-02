package com.twent.ui.features.tasks

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.twent.core.bots.AgentType
import com.twent.core.bots.Bot
import com.twent.core.bots.BotRepository
import com.twent.core.bots.BotScheduler
import com.twent.core.bots.CreatedBy
import com.twent.core.bots.CronParser
import com.twent.core.bots.TriggerSpec
import com.twent.core.bots.TriggerType
import com.twent.core.agentrun.AgentRunStatus
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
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
 * WEBHOOK / MCP_EVENT trigger types (other than WEBHOOK) are intentionally
 * blocked with explicit errors — those dispatchers aren't built yet. The form only offers
 * what the system can actually fire today.
 *
 * @param initial Optional existing bot. If non-null, the form pre-fills with the bot's
 * current values and submits via updateBot (preserving id + createdAt + createdBy).
 * If null, the form is in "create" mode and generates a fresh UUID on submit.
 */
private enum class ScheduleRepeat { DAILY, WEEKDAYS, WEEKLY, ONCE }

private fun parseCronForUi(cron: String): Triple<ScheduleRepeat, Int, Int> {
    // Returns (repeat, hour, minute) best-guess from cron. Falls back to DAILY 09:00.
    val fields = cron.trim().split(Regex("\\s+"))
    if (fields.size != 5) return Triple(ScheduleRepeat.DAILY, 9, 0)
    val minute = fields[0].toIntOrNull() ?: 0
    val hour = fields[1].toIntOrNull() ?: 9
    val dayOfMonth = fields[2]
    val month = fields[3]
    val dow = fields[4]
    // Once is encoded as M H D M *  (specific day+month, wildcard dow)
    if (dayOfMonth != "*" && month != "*") return Triple(ScheduleRepeat.ONCE, hour, minute)
    return when (dow) {
        "*" -> Triple(ScheduleRepeat.DAILY, hour, minute)
        "1-5" -> Triple(ScheduleRepeat.WEEKDAYS, hour, minute)
        else -> Triple(ScheduleRepeat.WEEKLY, hour, minute)
    }
}

private fun parseWeeklyDow(cron: String): Int {
    val fields = cron.trim().split(Regex("\\s+"))
    if (fields.size != 5) return 1
    val dow = fields[4]
    // Only single numeric dow is considered a weekly day; otherwise default Monday=1
    val v = dow.toIntOrNull()
    return if (v != null && v in 1..7) v else 1
}

private fun buildCron(
    repeat: ScheduleRepeat,
    hour: Int,
    minute: Int,
    dateMillis: Long,
    weeklyDow: Int,
): String {
    return when (repeat) {
        ScheduleRepeat.DAILY -> "$minute $hour * * *"
        ScheduleRepeat.WEEKDAYS -> "$minute $hour * * 1-5"
        ScheduleRepeat.WEEKLY -> "$minute $hour * * $weeklyDow"
        ScheduleRepeat.ONCE -> {
            val cal = Calendar.getInstance().apply { timeInMillis = dateMillis }
            val day = cal.get(Calendar.DAY_OF_MONTH)
            val month = cal.get(Calendar.MONTH) + 1
            "$minute $hour $day $month *"
        }
    }
}

private fun formatScheduleSummary(
    repeat: ScheduleRepeat,
    hour: Int,
    minute: Int,
    dateMillis: Long,
    weeklyDow: Int,
): String {
    val timeStr = String.format(Locale.getDefault(), "%02d:%02d", hour, minute)
    // 12h display
    val h12 = when {
        hour == 0 -> "12:${String.format("%02d", minute)} AM"
        hour < 12 -> "$hour:${String.format("%02d", minute)} AM"
        hour == 12 -> "12:${String.format("%02d", minute)} PM"
        else -> "${hour - 12}:${String.format("%02d", minute)} PM"
    }
    return when (repeat) {
        ScheduleRepeat.DAILY -> "Daily at $h12 ($timeStr)"
        ScheduleRepeat.WEEKDAYS -> "Weekdays (Mon–Fri) at $h12"
        ScheduleRepeat.WEEKLY -> {
            val names = listOf("", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
            "Every ${names[weeklyDow]} at $h12"
        }
        ScheduleRepeat.ONCE -> {
            val fmt = SimpleDateFormat("EEE, MMM d, yyyy", Locale.getDefault())
            "Once on ${fmt.format(Date(dateMillis))} at $h12"
        }
    }
}

private fun cronToHuman(cron: String, dateMillis: Long, weeklyDow: Int): String {
    val (repeat, hour, minute) = parseCronForUi(cron)
    // For ONCE we need real date; for WEEKLY use weeklyDow
    val effectiveDow = if (repeat == ScheduleRepeat.WEEKLY) weeklyDow else 1
    return formatScheduleSummary(repeat, hour, minute, dateMillis, effectiveDow)
}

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

    // --- Scheduled picker state (replaces raw cron text field) ---
    val initialCron = (initial?.triggerSpec as? TriggerSpec.Schedule)?.cronExpression ?: "0 9 * * *"
    val parsed = remember(initialCron) { parseCronForUi(initialCron) }
    var scheduleRepeat by remember { mutableStateOf(parsed.first) }
    var scheduleHour by remember { mutableIntStateOf(parsed.second) }
    var scheduleMinute by remember { mutableIntStateOf(parsed.third) }
    var scheduleWeeklyDow by remember { mutableIntStateOf(parseWeeklyDow(initialCron)) }
    // For ONCE we store the chosen date; for other modes it's ignored but kept for round-trip
    var scheduleDateMillis by remember {
        mutableLongStateOf(
            (initial?.triggerSpec as? TriggerSpec.Schedule)?.let {
                // Try to reconstruct date from cron if ONCE, otherwise tomorrow default
                if (parsed.first == ScheduleRepeat.ONCE) {
                    try {
                        val f = it.cronExpression.trim().split(Regex("\\s+"))
                        val d = f[2].toInt()
                        val m = f[3].toInt()
                        val y = Calendar.getInstance().get(Calendar.YEAR)
                        Calendar.getInstance().apply {
                            set(Calendar.MONTH, m - 1)
                            set(Calendar.DAY_OF_MONTH, d)
                            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                            // If date already passed this year, keep next year
                            if (timeInMillis < System.currentTimeMillis()) add(Calendar.YEAR, 1)
                        }.timeInMillis
                    } catch (_: Exception) { System.currentTimeMillis() + 24L * 60 * 60 * 1000 }
                } else System.currentTimeMillis() + 24L * 60 * 60 * 1000
            } ?: (System.currentTimeMillis() + 24L * 60 * 60 * 1000)
        )
    }
    var showScheduleDatePicker by remember { mutableStateOf(false) }
    var showScheduleTimePicker by remember { mutableStateOf(false) }
    val timezoneId = remember { TimeZone.getDefault().id }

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
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    fun validateAndBuild(): Bot? {
        if (name.isBlank()) { error = "Name is required"; return null }
        if (prompt.isBlank()) { error = "Prompt is required"; return null }
        val spec: TriggerSpec = when (triggerType) {
            TriggerType.MANUAL -> TriggerSpec.None
            TriggerType.SCHEDULED -> {
                val cronExpression = buildCron(scheduleRepeat, scheduleHour, scheduleMinute, scheduleDateMillis, scheduleWeeklyDow)
                val tz = runCatching { TimeZone.getTimeZone(timezoneId) }.getOrNull()
                    ?: TimeZone.getDefault()
                val nextFire = CronParser.nextFireMillis(cronExpression, tz, System.currentTimeMillis())
                if (nextFire == null) {
                    error = "Schedule could not be resolved — try a different date/time"
                    return null
                }
                // For ONCE ensure date is not in the past (at chosen time)
                if (scheduleRepeat == ScheduleRepeat.ONCE) {
                    val cal = Calendar.getInstance().apply {
                        timeInMillis = scheduleDateMillis
                        set(Calendar.HOUR_OF_DAY, scheduleHour)
                        set(Calendar.MINUTE, scheduleMinute)
                        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                    }
                    if (cal.timeInMillis <= System.currentTimeMillis()) {
                        error = "Date/time must be in the future for a one-time schedule"
                        return null
                    }
                }
                TriggerSpec.Schedule(cronExpression = cronExpression, timezone = timezoneId)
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
                TriggerSpec.McpEvent(mcpServerId = mcpServerId, eventName = mcpEventName)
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
        title = { Text(if (isEdit) "Edit bot" else "New bot") },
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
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
                }
                if (triggerType == TriggerType.SCHEDULED) {
                    Text(
                        "Schedule",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    // Repeat frequency — horizontally scrollable so \"Once\" / last chip is never clipped
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = scheduleRepeat == ScheduleRepeat.DAILY,
                            onClick = { scheduleRepeat = ScheduleRepeat.DAILY; error = null },
                            label = { Text("Daily") },
                        )
                        FilterChip(
                            selected = scheduleRepeat == ScheduleRepeat.WEEKDAYS,
                            onClick = { scheduleRepeat = ScheduleRepeat.WEEKDAYS; error = null },
                            label = { Text("Weekdays") },
                        )
                        FilterChip(
                            selected = scheduleRepeat == ScheduleRepeat.WEEKLY,
                            onClick = { scheduleRepeat = ScheduleRepeat.WEEKLY; error = null },
                            label = { Text("Weekly") },
                        )
                        FilterChip(
                            selected = scheduleRepeat == ScheduleRepeat.ONCE,
                            onClick = { scheduleRepeat = ScheduleRepeat.ONCE; error = null },
                            label = { Text("Once") },
                        )
                    }
                    if (scheduleRepeat == ScheduleRepeat.WEEKLY) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            val dagen = listOf(1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat", 7 to "Sun")
                            dagen.forEach { (num, label) ->
                                FilterChip(
                                    selected = scheduleWeeklyDow == num,
                                    onClick = { scheduleWeeklyDow = num; error = null },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                    // Date + Time pickers — date only matters for ONCE; for other repeats show only time to avoid congestion
                    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }
                    val showDate = scheduleRepeat == ScheduleRepeat.ONCE
                    if (showDate) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedCard(
                                modifier = Modifier.weight(1f),
                                onClick = { showScheduleDatePicker = true },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CalendarToday,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Column {
                                        Text(
                                            text = "Date",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = dateFormat.format(Date(scheduleDateMillis)),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                            val time12 = when {
                                scheduleHour == 0 -> "12:${String.format("%02d", scheduleMinute)} AM"
                                scheduleHour < 12 -> "$scheduleHour:${String.format("%02d", scheduleMinute)} AM"
                                scheduleHour == 12 -> "12:${String.format("%02d", scheduleMinute)} PM"
                                else -> "${scheduleHour - 12}:${String.format("%02d", scheduleMinute)} PM"
                            }
                            OutlinedCard(
                                modifier = Modifier.weight(1f),
                                onClick = { showScheduleTimePicker = true },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AccessTime,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Column {
                                        Text(
                                            text = "Time",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        Text(
                                            text = time12,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        val time12 = when {
                            scheduleHour == 0 -> "12:${String.format("%02d", scheduleMinute)} AM"
                            scheduleHour < 12 -> "$scheduleHour:${String.format("%02d", scheduleMinute)} AM"
                            scheduleHour == 12 -> "12:${String.format("%02d", scheduleMinute)} PM"
                            else -> "${scheduleHour - 12}:${String.format("%02d", scheduleMinute)} PM"
                        }
                        OutlinedCard(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { showScheduleTimePicker = true },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AccessTime,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                                Column {
                                    Text(
                                        text = "Time",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = time12,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                        }
                    }
                    // Human-readable summary + timezone
                    val summary = formatScheduleSummary(scheduleRepeat, scheduleHour, scheduleMinute, scheduleDateMillis, scheduleWeeklyDow)
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        "Timezone: $timezoneId  •  ${buildCron(scheduleRepeat, scheduleHour, scheduleMinute, scheduleDateMillis, scheduleWeeklyDow)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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

    // --- Material 3 Date Picker dialog ---
    if (showScheduleDatePicker) {
        val dateState = rememberDatePickerState(initialSelectedDateMillis = scheduleDateMillis)
        DatePickerDialog(
            onDismissRequest = { showScheduleDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    dateState.selectedDateMillis?.let { scheduleDateMillis = it }
                    showScheduleDatePicker = false
                    error = null
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showScheduleDatePicker = false }) { Text("Cancel") }
            },
        ) { DatePicker(state = dateState) }
    }

    // --- Material 3 Time Picker dialog ---
    if (showScheduleTimePicker) {
        val timeState = rememberTimePickerState(initialHour = scheduleHour, initialMinute = scheduleMinute, is24Hour = false)
        AlertDialog(
            onDismissRequest = { showScheduleTimePicker = false },
            title = { Text("Pick time") },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(onClick = {
                    scheduleHour = timeState.hour
                    scheduleMinute = timeState.minute
                    showScheduleTimePicker = false
                    error = null
                }) { Text("OK") }
            },
            dismissButton = {
                TextButton(onClick = { showScheduleTimePicker = false }) { Text("Cancel") }
            },
        )
    }
}
