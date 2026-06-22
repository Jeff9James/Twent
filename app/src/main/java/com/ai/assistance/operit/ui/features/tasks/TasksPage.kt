package com.ai.assistance.operit.ui.features.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.agentrun.AgentRun
import com.ai.assistance.operit.core.agentrun.AgentRunStatus
import com.ai.assistance.operit.core.approvals.ApprovalRequest
import com.ai.assistance.operit.core.bots.Bot
import com.ai.assistance.operit.core.bots.BotRepository
import com.ai.assistance.operit.core.bots.BotScheduler
import com.ai.assistance.operit.core.bots.TriggerSpec
import com.ai.assistance.operit.core.bots.TriggerType
import com.ai.assistance.operit.core.bots.WebhookServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tasks page — entry point for the bots+subagents calendar view (Step 4).
 *
 * This is the foundation. It renders:
 * - The configured bot list (read from [BotRepository], reactively updated via the
 *   repository's `botUpdateEvents` SharedFlow)
 * - A per-bot card showing trigger type, status (DORMANT/LIVE/WAITING_APPROVAL), and the
 *   next scheduled run time (when applicable)
 * - A manual-trigger button on each card so the user can fire any bot immediately
 *   (regardless of its configured trigger type — per Step 2 spec)
 * - A FAB that opens the "ask the AI to create a bot" guidance dialog
 *
 * What this is NOT (yet — coming in follow-on commits):
 * - The Google-Calendar-like timeline view (requires run persistence first)
 * - The "pending approvals" section at top
 * - The bot creation FORM (technical users currently go through chat; FAB routes them
 *   to chat for now)
 * - The run transcript viewer
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { BotRepository.getInstance(context) }
    val approvalRepository = remember { com.ai.assistance.operit.core.approvals.ApprovalRepository.getInstance(context) }

    var bots by remember { mutableStateOf<List<Bot>>(emptyList()) }
    var runs by remember { mutableStateOf<List<AgentRun>>(emptyList()) }
    var pendingApprovals by remember { mutableStateOf<List<ApprovalRequest>>(emptyList()) }
    var showCreateForm by remember { mutableStateOf(false) }
    var botToEdit by remember { mutableStateOf<Bot?>(null) }
    var botToDelete by remember { mutableStateOf<Bot?>(null) }
    var selectedRunId by remember { mutableStateOf<String?>(null) }
    var approvalToRespond by remember { mutableStateOf<ApprovalRequest?>(null) }
    var selectedDayOffset by remember { mutableStateOf(0) } // 0 = today, -1 = yesterday, +1 = tomorrow

    val today: Long = remember {
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        cal.timeInMillis
    }

    // Reactive load: initial fetch + re-fetch whenever the repository emits a change.
    val reloadSignal = remember { MutableStateFlow(0) }
    LaunchedEffect(Unit) {
        scope.launch {
            repository.botUpdateEvents.collect { reloadSignal.value = reloadSignal.value + 1 }
        }
        scope.launch {
            approvalRepository.events.collect { reloadSignal.value = reloadSignal.value + 1 }
        }
    }
    LaunchedEffect(reloadSignal.value) {
        bots = repository.getAllBots().getOrNull().orEmpty()
        pendingApprovals = approvalRepository.listPending().getOrNull().orEmpty()
        val dayStart = today + selectedDayOffset * 24L * 60L * 60L * 1000L
        val dayEnd = dayStart + 24L * 60L * 60L * 1000L
        runs = com.ai.assistance.operit.core.agentrun.AgentRunRepository
            .getInstance(context)
            .listRuns(limit = 500)
            .getOrNull()
            .orEmpty()
            .filter { it.startedAt in dayStart until dayEnd }
    }

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreateForm = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New bot") },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            // Pending approvals appear above the timeline so they're impossible to miss.
            // Each approval shows the bot name, the question, and a Respond button.
            PendingApprovalsSection(
                approvals = pendingApprovals,
                bots = bots.associateBy { it.id },
                onRespond = { approvalToRespond = it },
            )

            DaySelector(
                today = today,
                dayOffset = selectedDayOffset,
                onDayChange = { delta -> selectedDayOffset += delta },
            )

            TimelineSection(
                runs = runs,
                bots = bots.associateBy { it.id },
                modifier = Modifier.weight(1f, fill = false),
                onRunClick = { run -> selectedRunId = run.runId },
            )

            // Bot list — scrollable. Always shown so the user can browse + manually trigger.
            Text(
                "Bots",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp),
            )
            if (bots.isEmpty()) {
                Text(
                    "No bots configured. Tap \"New bot\" to ask the AI to create one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(bots, key = { it.id }) { bot ->
                        BotCard(
                            bot = bot,
                            onTrigger = {
                                scope.launch {
                                    val tools = com.ai.assistance.operit.core.bots.BotTools(context)
                                    tools.triggerBot(
                                        com.ai.assistance.operit.data.model.AITool(
                                            name = "trigger_bot",
                                            parameters = listOf(
                                                com.ai.assistance.operit.data.model.ToolParameter(
                                                    "bot_id", bot.id,
                                                ),
                                            ),
                                            description = "",
                                        ),
                                    )
                                }
                            },
                            onEdit = { botToEdit = bot },
                            onDelete = { botToDelete = bot },
                        )
                    }
                }
            }
        }
    }

    if (showCreateForm) {
        BotFormDialog(onDismiss = { showCreateForm = false })
    }

    botToEdit?.let { bot ->
        BotFormDialog(
            initial = bot,
            onDismiss = { botToEdit = null },
        )
    }

    botToDelete?.let { bot ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { botToDelete = null },
            title = { Text("Delete bot?") },
            text = {
                Text("'${bot.name}' will be removed and any pending scheduled/webhook triggers will be cancelled. Past runs remain in the timeline for reference.")
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        scope.launch {
                            // Cancel dispatchers FIRST so a race doesn't re-create the
                            // schedule after delete.
                            when (bot.triggerType) {
                                com.ai.assistance.operit.core.bots.TriggerType.SCHEDULED ->
                                    BotScheduler.cancelBot(context, bot.id)
                                com.ai.assistance.operit.core.bots.TriggerType.WEBHOOK ->
                                    WebhookServer.getInstance(context).reconcileRoutes()
                                else -> {}
                            }
                            repository.deleteBot(bot.id)
                        }
                        botToDelete = null
                    },
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { botToDelete = null }) { Text("Cancel") }
            },
        )
    }

    selectedRunId?.let { runId ->
        // Find the bot for this run (the timeline already had the bots map, but we
        // re-look-up here in case the run row is opened from a context where the
        // timeline isn't visible).
        val bot = runs.firstOrNull { it.runId == runId }?.botId?.let { id -> bots.firstOrNull { it.id == id } }
        RunDetailDialog(
            runId = runId,
            bot = bot,
            onDismiss = { selectedRunId = null },
        )
    }

    approvalToRespond?.let { approval ->
        ApprovalResponseDialog(
            approval = approval,
            onDismiss = { approvalToRespond = null },
        )
    }
}

@Composable
private fun PendingApprovalsPlaceholder() {
    // TODO(bots): once the request_approval mechanism is implemented, surface pending
    // approvals here as a prominent section at the top of the page. For now, render a
    // informational banner explaining that approval routing is the next thing to wire.
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.CalendarMonth,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(8.dp))
            Text(
                "Calendar timeline + pending approvals render in the next iteration.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PendingApprovalsSection(
    approvals: List<ApprovalRequest>,
    bots: Map<String, com.ai.assistance.operit.core.bots.Bot>,
    onRespond: (ApprovalRequest) -> Unit,
) {
    if (approvals.isEmpty()) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "Pending approvals (${approvals.size})",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.tertiary,
        )
        for (approval in approvals) {
            val botName = approval.botId?.let { bots[it]?.name } ?: "(head agent)"
            Surface(
                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.10f),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        "From: $botName",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        approval.question.take(240) + if (approval.question.length > 240) "…" else "",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    androidx.compose.material3.TextButton(
                        onClick = { onRespond(approval) },
                    ) { Text("Respond") }
                }
            }
        }
    }
}

@Composable
private fun EmptyTasksState(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Outlined.Bolt,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "No bots yet",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                "Ask the AI in chat to create one, or wait for the bot creation form landing here soon.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BotCard(
    bot: Bot,
    onTrigger: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        bot.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        triggerDescription(bot),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusDot(bot.status)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                bot.prompt.take(180) + if (bot.prompt.length > 180) "…" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "createdBy=${bot.createdBy.name}  id=${bot.id.take(8)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row {
                    IconButton(onClick = onEdit) {
                        Icon(
                            androidx.compose.material.icons.Icons.Outlined.Edit,
                            contentDescription = "Edit ${bot.name}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            androidx.compose.material.icons.Icons.Outlined.Delete,
                            contentDescription = "Delete ${bot.name}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onTrigger) {
                        Icon(
                            Icons.Outlined.PlayArrow,
                            contentDescription = "Trigger ${bot.name}",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusDot(status: AgentRunStatus) {
    val (color, label) = when (status) {
        AgentRunStatus.DORMANT -> MaterialTheme.colorScheme.onSurfaceVariant to "DORMANT"
        AgentRunStatus.LIVE -> MaterialTheme.colorScheme.primary to "LIVE"
        AgentRunStatus.WAITING_APPROVAL -> MaterialTheme.colorScheme.tertiary to "WAITING"
        AgentRunStatus.COMPLETED -> MaterialTheme.colorScheme.secondary to "DONE"
        AgentRunStatus.FAILED -> Color(0xFFB00020) to "FAILED"
        AgentRunStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant to "CANCELLED"
    }
    Surface(
        color = color.copy(alpha = 0.15f),
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.Medium,
        )
    }
}

private fun triggerDescription(bot: Bot): String {
    val type = bot.triggerType.name
    val detail = when (val spec = bot.triggerSpec) {
        is TriggerSpec.None -> ""
        is TriggerSpec.Schedule -> "${spec.cronExpression} (${spec.timezone})"
        is TriggerSpec.Webhook -> "path=${spec.path}"
        is TriggerSpec.McpEvent -> "${spec.mcpServerId}/${spec.eventName}"
        is TriggerSpec.ComposioEvent -> "${spec.toolkit}/${spec.triggerName}"
    }
    return if (detail.isBlank()) "trigger=$type" else "trigger=$type · $detail"
}

/**
 * Lightweight dialog placeholder — bots can also be created via the AI Chat's create_bot
 * tool. This dialog was the v0 placeholder when only the chat path existed. The real form
 * is now [BotCreationDialog], opened by the FAB above.
 */
@Composable
@Suppress("unused")  // retained as a fallback for environments where the form can't be used
private fun CreateBotHintDialog(onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create a bot") },
        text = {
            Text(
                "Bots are created through the AI chat for now. Open AI Chat and ask things like:\n\n" +
                "• \"create a bot that summarizes my unread emails every morning at 9\"\n" +
                "• \"make a bot I can trigger manually that checks the weather in Tokyo\"\n" +
                "• \"set up a bot that fires when a GitHub issue is opened in my repo\"\n\n" +
                "Or use the 'New bot' button on this page to fill in the form directly."
            )
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Got it") } },
    )
}

/**
 * Date selector strip — ◀ [Today] ▶. Calendar-style nav. Persists nothing; the offset is
 * session-local.
 */
@Composable
private fun DaySelector(today: Long, dayOffset: Int, onDayChange: (Int) -> Unit) {
    val targetMillis = today + dayOffset * 24L * 60L * 60L * 1000L
    val label = remember(targetMillis) {
        val sdf = SimpleDateFormat("EEE, MMM d", Locale.getDefault())
        sdf.format(Date(targetMillis))
    }
    val subtitle = when (dayOffset) {
        0 -> "Today"
        -1 -> "Yesterday"
        1 -> "Tomorrow"
        else -> if (dayOffset < 0) "${-dayOffset} days ago" else "$dayOffset days ahead"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IconButton(onClick = { onDayChange(-1) }) {
            Icon(androidx.compose.material.icons.Icons.Outlined.ChevronLeft, contentDescription = "Previous day")
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = { onDayChange(1) }) {
            Icon(androidx.compose.material.icons.Icons.Outlined.ChevronRight, contentDescription = "Next day")
        }
    }
}

/**
 * Timeline section — vertical list of runs grouped by hour. Google-Calendar-like in spirit
 * (events placed at their time of day) rather than visual fidelity (no canvas — that would
 * require hand-rolled time-slot geometry for marginal gain).
 *
 * Each run renders as a compact row: time + bot name + status + duration. Tap-target is a
 * future enhancement (transcript viewer).
 */
@Composable
private fun TimelineSection(
    runs: List<AgentRun>,
    bots: Map<String, Bot>,
    modifier: Modifier = Modifier,
    onRunClick: (AgentRun) -> Unit,
) {
    val runsByHour = remember(runs) {
        runs.sortedBy { it.startedAt }.groupBy { run ->
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = run.startedAt }
            cal.get(java.util.Calendar.HOUR_OF_DAY)
        }
    }
    if (runs.isEmpty()) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(
                "No runs on this day.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        return
    }

    Column(modifier = modifier.fillMaxWidth()) {
        for ((hour, hourRuns) in runsByHour.toSortedMap()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Text(
                    "%02d:00".format(hour),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(56.dp),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (run in hourRuns) {
                        RunTimelineRow(
                            run = run,
                            bot = bots[run.botId],
                            onClick = { onRunClick(run) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RunTimelineRow(run: AgentRun, bot: Bot?, onClick: () -> Unit) {
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val time = timeFmt.format(Date(run.startedAt))
    val durationSec = ((run.endedAt ?: System.currentTimeMillis()) - run.startedAt) / 1000
    val durationLabel = if (durationSec < 60) "${durationSec}s"
                        else "${durationSec / 60}m ${durationSec % 60}s"
    val botName = bot?.name ?: run.botId?.take(8) ?: "(subagent)"
    val isLive = run.status == AgentRunStatus.LIVE
    val rowColor = when (run.status) {
        AgentRunStatus.LIVE -> MaterialTheme.colorScheme.primary
        AgentRunStatus.WAITING_APPROVAL -> MaterialTheme.colorScheme.tertiary
        AgentRunStatus.FAILED -> Color(0xFFB00020)
        else -> MaterialTheme.colorScheme.outline
    }
    Surface(
        onClick = onClick,
        color = rowColor.copy(alpha = 0.10f),
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    if (isLive) "● $botName" else botName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = rowColor,
                )
                Text(
                    "${run.status.name} · $durationLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = rowColor,
                )
            }
            if (run.status == AgentRunStatus.LIVE) {
                Text(
                    "Running… started $time",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (run.finalMessage != null) {
                Text(
                    run.finalMessage.take(160) + if (run.finalMessage.length > 160) "…" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                )
            } else {
                Text(
                    "started $time",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
