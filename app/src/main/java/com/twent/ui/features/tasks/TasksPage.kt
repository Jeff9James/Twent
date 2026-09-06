package com.twent.ui.features.tasks

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.twent.core.agentrun.AgentRun
import com.twent.core.agentrun.AgentRunStatus
import com.twent.core.approvals.ApprovalRequest
import com.twent.core.bots.Bot
import com.twent.core.bots.BotRepository
import com.twent.core.bots.BotScheduler
import com.twent.core.bots.TriggerSpec
import com.twent.core.bots.TriggerType
import com.twent.core.bots.WebhookServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** View mode for the calendar. */
private enum class ViewMode(val label: String) { DAY("Day"), WEEK("Week"), MONTH("Month"), YEAR("Year") }

/**
 * Tasks page — calendar-style view for all bots, runs, approvals, and subagents.
 *
 * Supports Day/Week/Month/Year views with vertical + horizontal scroll, and a
 * collapsible calendar section.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksPage(
    onNavigateToChat: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { BotRepository.getInstance(context) }
    val approvalRepository = remember { com.twent.core.approvals.ApprovalRepository.getInstance(context) }

    var bots by remember { mutableStateOf<List<Bot>>(emptyList()) }
    var runs by remember { mutableStateOf<List<AgentRun>>(emptyList()) }
    var pendingApprovals by remember { mutableStateOf<List<ApprovalRequest>>(emptyList()) }
    var watches by remember { mutableStateOf<List<com.twent.api.chat.brain.ledger.WatchDefinition>>(emptyList()) }
    var firedWatchIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var watchToCancel by remember { mutableStateOf<com.twent.api.chat.brain.ledger.WatchDefinition?>(null) }
    var showCreateForm by remember { mutableStateOf(false) }
    var botToEdit by remember { mutableStateOf<Bot?>(null) }
    var botToDelete by remember { mutableStateOf<Bot?>(null) }
    var selectedRunId by remember { mutableStateOf<String?>(null) }
    var approvalToRespond by remember { mutableStateOf<ApprovalRequest?>(null) }
    var selectedDayOffset by remember { mutableIntStateOf(0) }
    var viewMode by remember { mutableStateOf(ViewMode.WEEK) }
    var calendarNavOffset by remember { mutableIntStateOf(0) }
    var yearOffset by remember { mutableIntStateOf(0) }
    var calendarExpanded by remember { mutableStateOf(true) }

    val today: Long = remember {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.timeInMillis
    }

    val reloadSignal = remember { MutableStateFlow(0) }
    LaunchedEffect(Unit) {
        scope.launch { repository.botUpdateEvents.collect { reloadSignal.value++ } }
        scope.launch { approvalRepository.events.collect { reloadSignal.value++ } }
        scope.launch {
            com.twent.core.agentrun.AgentRunRepository
                .getInstance(context).runUpdateEvents.collect { reloadSignal.value++ }
        }
    }
    LaunchedEffect(reloadSignal.value) {
        bots = repository.getAllBots().getOrNull().orEmpty()
        pendingApprovals = approvalRepository.listPending().getOrNull().orEmpty()
        val runRepo = com.twent.core.agentrun.AgentRunRepository.getInstance(context)
        runs = runRepo.listRuns(limit = 1000).getOrNull().orEmpty()
        // Watches: durable attention state + live fire evaluation (orange section below)
        try {
            val wm = com.twent.api.chat.brain.TwWatchManager.getInstance(context)
            watches = wm.getAll().filter { it.status != "CANCELLED" }
            firedWatchIds = try {
                val commits = com.twent.api.chat.brain.ledger.TwLedgerStore.getInstance(context).readAll()
                wm.evaluate(commits).map { it.watchId }.toSet()
            } catch (_: Exception) { emptySet() }
        } catch (_: Exception) { }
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
            PendingApprovalsSection(
                approvals = pendingApprovals,
                bots = bots.associateBy { it.id },
                onRespond = { approvalToRespond = it },
            )

            WatchesSection(
                watches = watches,
                firedWatchIds = firedWatchIds,
                onCancel = { watchToCancel = it },
            )

            ViewModeBar(
                selected = viewMode,
                expanded = calendarExpanded,
                todayLabel = remember(viewMode, selectedDayOffset, calendarNavOffset, yearOffset) {
                    when (viewMode) {
                        ViewMode.DAY -> {
                            val c = Calendar.getInstance().apply { timeInMillis = today + selectedDayOffset * 24L * 60L * 60L * 1000L }
                            SimpleDateFormat("d MMM", Locale.getDefault()).format(c.time)
                        }
                        ViewMode.WEEK -> {
                            val c = Calendar.getInstance().apply {
                                timeInMillis = today
                                firstDayOfWeek = firstDayOfWeek
                            }
                            c.set(Calendar.DAY_OF_WEEK, c.firstDayOfWeek)
                            c.add(Calendar.WEEK_OF_YEAR, calendarNavOffset)
                            SimpleDateFormat("d MMM", Locale.getDefault()).format(c.time)
                        }
                        ViewMode.MONTH -> {
                            val c = Calendar.getInstance().apply {
                                timeInMillis = today
                                set(Calendar.DAY_OF_MONTH, 1)
                                add(Calendar.MONTH, calendarNavOffset)
                            }
                            SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(c.time)
                        }
                        ViewMode.YEAR -> {
                            val c = Calendar.getInstance().apply {
                                timeInMillis = today
                                set(Calendar.DAY_OF_YEAR, 1)
                                add(Calendar.YEAR, yearOffset)
                            }
                            SimpleDateFormat("yyyy", Locale.getDefault()).format(c.time)
                        }
                    }
                },
                onToggleExpand = { calendarExpanded = !calendarExpanded },
                onSelect = {
                    viewMode = it
                    calendarExpanded = true
                },
                onPrev = {
                    when (viewMode) {
                        ViewMode.DAY -> selectedDayOffset -= 1
                        ViewMode.WEEK -> calendarNavOffset -= 1
                        ViewMode.MONTH -> calendarNavOffset -= 1
                        ViewMode.YEAR -> yearOffset -= 1
                    }
                },
                onNext = {
                    when (viewMode) {
                        ViewMode.DAY -> selectedDayOffset += 1
                        ViewMode.WEEK -> calendarNavOffset += 1
                        ViewMode.MONTH -> calendarNavOffset += 1
                        ViewMode.YEAR -> yearOffset += 1
                    }
                },
                onToday = {
                    viewMode = ViewMode.MONTH
                    selectedDayOffset = 0
                    calendarNavOffset = 0
                    yearOffset = 0
                },
            )

            AnimatedVisibility(
                visible = calendarExpanded,
                enter = expandVertically(),
                exit = shrinkVertically(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    when (viewMode) {
                        ViewMode.DAY -> DayView(
                            runs = runs,
                            bots = bots.associateBy { it.id },
                            today = today,
                            dayOffset = selectedDayOffset,
                            modifier = Modifier.fillMaxWidth(),
                            onRunClick = { run -> onNavigateToChat(run.chatId) },
                        )
                        ViewMode.WEEK -> WeekView(
                            runs = runs,
                            bots = bots.associateBy { it.id },
                            today = today,
                            weekOffset = calendarNavOffset,
                            modifier = Modifier.fillMaxWidth(),
                            onRunClick = { run -> onNavigateToChat(run.chatId) },
                        )
                        ViewMode.MONTH -> MonthView(
                            runs = runs,
                            bots = bots.associateBy { it.id },
                            today = today,
                            monthOffset = calendarNavOffset,
                            modifier = Modifier.fillMaxWidth(),
                            onDayClick = { dayOffset ->
                                selectedDayOffset = dayOffset
                                viewMode = ViewMode.DAY
                            },
                        )
                        ViewMode.YEAR -> YearView(
                            runs = runs,
                            today = today,
                            yearOffset = yearOffset,
                            onMonthClick = { monthOff ->
                                calendarNavOffset = monthOff
                                viewMode = ViewMode.MONTH
                            },
                        )
                    }
                }
            }

            BotListHeader(expanded = calendarExpanded, onToggle = { calendarExpanded = !calendarExpanded })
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
                ) {
                    items(bots, key = { it.id }) { bot ->
                        BotCard(
                            bot = bot,
                            onTrigger = {
                                onNavigateToChat("")
                                scope.launch(Dispatchers.IO) {
                                    com.twent.core.bots.BotTools(context).triggerBot(
                                        com.twent.data.model.AITool(
                                            name = "trigger_bot",
                                            parameters = listOf(
                                                com.twent.data.model.ToolParameter("bot_id", bot.id),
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

    if (showCreateForm) BotFormDialog(onDismiss = { showCreateForm = false })
    botToEdit?.let { bot -> BotFormDialog(initial = bot, onDismiss = { botToEdit = null }) }
    botToDelete?.let {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { botToDelete = null },
            title = { Text("Delete bot?") },
            text = {
                Text("'${it.name}' will be removed and any pending scheduled/webhook triggers will be cancelled. Past runs remain for reference.")
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        scope.launch {
                            when (it.triggerType) {
                                TriggerType.SCHEDULED -> BotScheduler.cancelBot(context, it.id)
                                TriggerType.WEBHOOK -> WebhookServer.getInstance(context).reconcileRoutes()
                                else -> {}
                            }
                            repository.deleteBot(it.id)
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
        val bot = runs.firstOrNull { it.runId == runId }?.botId?.let { id -> bots.firstOrNull { it.id == id } }
        RunDetailDialog(runId = runId, bot = bot, onDismiss = { selectedRunId = null })
    }
    approvalToRespond?.let { approval ->
        ApprovalResponseDialog(approval = approval, onDismiss = { approvalToRespond = null })
    }
    watchToCancel?.let {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { watchToCancel = null },
            title = { Text("Cancel watch?") },
            text = {
                Text("'${it.title}' will stop monitoring. Past gate decisions remain in history for reference.")
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            try {
                                com.twent.api.chat.brain.TwWatchManager.getInstance(context)
                                    .updateStatus(it.id, "CANCELLED")
                            } catch (_: Exception) {}
                            reloadSignal.value++
                        }
                        watchToCancel = null
                    },
                ) { Text("Cancel watch", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { watchToCancel = null }) { Text("Keep") }
            },
        )
    }
}

@Composable
private fun ViewModeBar(
    selected: ViewMode,
    expanded: Boolean,
    todayLabel: String,
    onToggleExpand: () -> Unit,
    onSelect: (ViewMode) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrev) {
                Icon(Icons.Outlined.ChevronLeft, contentDescription = "Previous")
            }
            TextButton(onClick = onToday) {
                Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(
                        todayLabel,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Outlined.ChevronRight, contentDescription = "Next")
            }
            IconButton(onClick = onToggleExpand) {
                Icon(
                    if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    contentDescription = if (expanded) "Collapse calendar" else "Expand calendar",
                )
            }
        }

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ViewMode.entries.forEach { mode ->
                FilterChip(
                    selected = selected == mode,
                    onClick = { onSelect(mode) },
                    label = { Text(mode.label, maxLines = 1, softWrap = false) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                    ),
                )
            }
        }
    }
}

/** Distinct indicator color for watches — bots use primary, subagent runs use status colors. */
private val WatchOrange = Color(0xFFF57C00)

/**
 * Watches section — durable attention state with live fire evaluation.
 * Orange throughout so watches never read as bots (primary) or runs (status colors).
 * FIRED = predicate matched or silence window expired; the background tick (~10 min,
 * app backgrounded, notifications on) then posts the ping + stages the run.
 */
@Composable
private fun WatchesSection(
    watches: List<com.twent.api.chat.brain.ledger.WatchDefinition>,
    firedWatchIds: Set<String>,
    onCancel: (com.twent.api.chat.brain.ledger.WatchDefinition) -> Unit,
) {
    if (watches.isEmpty()) return
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Schedule, contentDescription = null, tint = WatchOrange)
            Spacer(Modifier.width(6.dp))
            Text(
                "Watches (${watches.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = WatchOrange,
            )
        }
        Spacer(Modifier.height(6.dp))
        watches.sortedWith(
            compareByDescending<com.twent.api.chat.brain.ledger.WatchDefinition> { it.id in firedWatchIds }
                .thenByDescending { it.priority }
        ).forEach { watch ->
            val fired = watch.id in firedWatchIds
            Card(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (fired) WatchOrange.copy(alpha = 0.14f)
                    else MaterialTheme.colorScheme.surface,
                ),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.size(10.dp).clip(CircleShape)
                            .background(if (fired) WatchOrange else WatchOrange.copy(alpha = 0.45f)),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(watch.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            watchStatusLine(watch, fired),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        color = if (fired) WatchOrange.copy(alpha = 0.2f)
                        else MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            if (fired) "FIRED" else watch.status,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (fired || watch.status == "OPEN") WatchOrange
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    if (watch.status == "OPEN" || watch.status == "SNOOZED") {
                        IconButton(onClick = { onCancel(watch) }) {
                            Icon(
                                Icons.Outlined.Delete,
                                contentDescription = "Cancel ${watch.title}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun watchStatusLine(
    watch: com.twent.api.chat.brain.ledger.WatchDefinition,
    fired: Boolean,
): String {
    if (fired) return "Firing now — ping + staged run on next background tick (app backgrounded)"
    if (watch.status != "OPEN") return "Status ${watch.status.lowercase()}"
    val silence = watch.silenceWindowMs
    if (silence != null && silence > 0) {
        val remainingMs = (watch.createdAt + silence) - System.currentTimeMillis()
        if (remainingMs <= 0) return "Silence window expired — fires next background tick"
        val mins = (remainingMs / 60_000L).coerceAtLeast(1L)
        return if (mins >= 60) "Silence watch — fires if quiet for ${mins / 60}h ${mins % 60}m more"
        else "Silence watch — fires if quiet for ${mins}m more"
    }
    return "Predicate '${watch.predicate}' — fires on match"
}

@Composable
private fun BotListHeader(expanded: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Bots",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.weight(1f))
        Icon(
            if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
            contentDescription = null,
        )
    }
}

@Composable
private fun DayView(
    runs: List<AgentRun>,
    bots: Map<String, Bot>,
    today: Long,
    dayOffset: Int,
    modifier: Modifier = Modifier,
    onRunClick: (AgentRun) -> Unit,
) {
    val dayStart = today + dayOffset * 24L * 60L * 60L * 1000L
    val dayEnd = dayStart + 24L * 60L * 60L * 1000L
    val dayRuns = remember(runs, dayOffset) {
        runs.filter { it.startedAt in dayStart until dayEnd }
            .sortedBy { it.startedAt }
    }
    val dayLabel = remember(dayOffset) {
        val cal = Calendar.getInstance()
        cal.timeInMillis = dayStart
        val suffix = when (dayOffset) {
            0 -> "Today"
            -1 -> "Yesterday"
            1 -> "Tomorrow"
            else -> ""
        }
        val formattedLabel = SimpleDateFormat("EEEE, d MMM", Locale.getDefault()).format(Date(dayStart))
        val dayName = Calendar.getInstance().apply { timeInMillis = dayStart }.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, Locale.getDefault())
        "$formattedLabel  •  $dayName"
    }

    val runsByHour = remember(dayRuns) {
        dayRuns.groupBy { run ->
            Calendar.getInstance().apply { timeInMillis = run.startedAt }
                .get(Calendar.HOUR_OF_DAY)
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            dayLabel,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        LazyColumn(modifier = Modifier.fillMaxWidth()) {
            for (hour in 0..23) {
                val hourRuns = runsByHour[hour].orEmpty()
                item(key = "hour_$hour") {
                    val isCurrentHour = hour == Calendar.getInstance().get(Calendar.HOUR_OF_DAY) && dayOffset == 0
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                               when {
                                    isCurrentHour -> MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                    hour % 2 == 0 -> MaterialTheme.colorScheme.surface.copy(alpha = 0.30f)
                                    else -> Color.Transparent
                                }
                            )
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .width(64.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isCurrentHour)
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                    else
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                )
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.End,
                        ) {
                            Text(
                                "%02d:00".format(hour),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isCurrentHour) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isCurrentHour) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Divider(
                            modifier = Modifier
                                .fillMaxHeight()
                                .width(1.dp)
                                .padding(vertical = 4.dp),
                            color = if (isCurrentHour) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (hourRuns.isEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(28.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Text(
                                        "—",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                    )
                                }
                            } else {
                                hourRuns.forEach { run ->
                                    RunTimelineRow(run = run, bot = bots[run.botId], onClick = { onRunClick(run) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekView(
    runs: List<AgentRun>,
    bots: Map<String, Bot>,
    today: Long,
    weekOffset: Int,
    modifier: Modifier = Modifier,
    onRunClick: (AgentRun) -> Unit,
) {
    val weekStart = remember(weekOffset) {
        val cal = Calendar.getInstance()
        cal.timeInMillis = today
        cal.set(Calendar.DAY_OF_WEEK, cal.firstDayOfWeek)
        cal.add(Calendar.WEEK_OF_YEAR, weekOffset)
        cal.timeInMillis
    }

    val weekLabel = remember(weekStart) {
        val fmt = SimpleDateFormat("d MMM", Locale.getDefault())
        val start = fmt.format(Date(weekStart))
        val end = fmt.format(Date(weekStart + 6L * 24L * 60L * 60L * 1000L))
        "$start - $end"
    }

    val runsByDay = remember(runs, weekStart) {
        (0..6).associate { dayOff ->
            val start = weekStart + dayOff * 24L * 60L * 60L * 1000L
            val end = start + 24L * 60L * 60L * 1000L
            dayOff to runs.filter { it.startedAt in start until end }.sortedBy { it.startedAt }
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            weekLabel,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        val dayNameFmt = remember { SimpleDateFormat("EEE", Locale.getDefault()) }
        val dayNumFmt = remember { SimpleDateFormat("d", Locale.getDefault()) }
        LazyRow(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(7) { idx ->
                val dayDate = weekStart + idx * 24L * 60L * 60L * 1000L
                val cal = Calendar.getInstance().apply { timeInMillis = dayDate }
                val isToday = cal.get(Calendar.DAY_OF_YEAR) == Calendar.getInstance().get(Calendar.DAY_OF_YEAR) &&
                    cal.get(Calendar.YEAR) == Calendar.getInstance().get(Calendar.YEAR)
                val dayRuns = runsByDay[idx].orEmpty()
                Column(
                    modifier = Modifier
                        .width(140.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (isToday)
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                            else
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
                        )
                        .padding(vertical = 12.dp, horizontal = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        dayNameFmt.format(Date(dayDate)),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        color = if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent,
                        shape = CircleShape,
                        modifier = Modifier.size(30.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                dayNumFmt.format(Date(dayDate)),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    if (dayRuns.isEmpty()) {
                        Text(
                            "No runs",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            textAlign = TextAlign.Center,
                        )
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(dayRuns) { run ->
                                val label = botNameFor(run, bots).take(24).ifEmpty { "subagent" }
                                Surface(
                                    onClick = { onRunClick(run) },
                                    shape = RoundedCornerShape(10.dp),
                                    color = runStatusColor(run.status).copy(alpha = 0.18f),
                                ) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = runStatusColor(run.status),
                                        overflow = TextOverflow.Ellipsis,
                                        maxLines = 2,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthView(
    runs: List<AgentRun>,
    bots: Map<String, Bot>,
    today: Long,
    monthOffset: Int,
    modifier: Modifier = Modifier,
    onDayClick: (Int) -> Unit,
) {
    val cal = remember(monthOffset) { Calendar.getInstance().apply {
        timeInMillis = today
        set(Calendar.DAY_OF_MONTH, 1)
        add(Calendar.MONTH, monthOffset)
    }}

    val monthTitle = remember(monthOffset) {
        SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(cal.time)
    }

    val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val firstDayOfWeek = cal.get(Calendar.DAY_OF_WEEK) - cal.firstDayOfWeek
    val startPadding = if (firstDayOfWeek < 0) firstDayOfWeek + 7 else firstDayOfWeek

    val monthStart = remember(monthOffset) {
        Calendar.getInstance().apply {
            timeInMillis = today
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, monthOffset)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    val runsByDay = remember(runs, monthOffset) {
        val nextMonth = Calendar.getInstance().apply {
            timeInMillis = monthStart
            add(Calendar.MONTH, 1)
        }.timeInMillis
        runs.filter { it.startedAt in monthStart until nextMonth }
            .groupBy { Calendar.getInstance().apply { timeInMillis = it.startedAt }.get(Calendar.DAY_OF_MONTH) }
    }

    val todayDayOfMonth = remember(today) { if (monthOffset == 0) Calendar.getInstance().get(Calendar.DAY_OF_MONTH) else -1 }

    val dayNames = remember {
        val fmt = SimpleDateFormat("EEE", Locale.getDefault())
        val cal2 = Calendar.getInstance()
        cal2.set(Calendar.DAY_OF_WEEK, cal2.firstDayOfWeek)
        (0..6).map { fmt.format(cal2.apply { add(Calendar.DAY_OF_WEEK, it) }.time) }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            monthTitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )

        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
            dayNames.forEach { name ->
                Text(
                    name,
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        val totalCells = startPadding + daysInMonth
        val rows = (totalCells + 6) / 7

        LazyColumn(modifier = Modifier.fillMaxWidth()) {
            for (row in 0 until rows) {
                val rowIndex = row
                item(key = "week_$rowIndex") {
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp)) {
                        for (col in 0..6) {
                            val cellIndex = rowIndex * 7 + col
                            val dayNum = cellIndex - startPadding + 1
                            val isValid = dayNum in 1..daysInMonth
                            val isToday = isValid && dayNum == todayDayOfMonth
                            val runCount = if (isValid) (runsByDay[dayNum]?.size ?: 0) else 0

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1.05f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (isToday) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                        else MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
                                    )
                                    .then(if (isValid) Modifier.clickable { onDayClick(dayNum - 1) } else Modifier),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                Column(
                                    modifier = Modifier.padding(vertical = 6.dp, horizontal = 2.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        if (isValid) dayNum.toString() else "",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                        fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isToday) MaterialTheme.colorScheme.primary
                                        else if (isValid) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    )
                                    if (runCount > 0) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            repeat(minOf(runCount, 5)) { idx ->
                                                Box(
                                                    modifier = Modifier
                                                        .size(6.dp)
                                                        .clip(CircleShape)
                                                        .background(monthDotColors()[idx % monthDotColors().size]),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun YearView(
    runs: List<AgentRun>,
    today: Long,
    yearOffset: Int,
    onMonthClick: (Int) -> Unit,
) {
    val yearCal = remember(yearOffset) {
        Calendar.getInstance().apply {
            timeInMillis = today
            set(Calendar.DAY_OF_YEAR, 1)
            add(Calendar.YEAR, yearOffset)
        }
    }
    val year = yearCal.get(Calendar.YEAR)
    val yearLabel = remember(year) { SimpleDateFormat("yyyy", Locale.getDefault()).format(yearCal.time) }

    val monthCounts = remember(runs, yearOffset) {
        val target = Calendar.getInstance().apply {
            timeInMillis = today
            set(Calendar.DAY_OF_YEAR, 1)
            add(Calendar.YEAR, yearOffset)
        }
        val start = Calendar.getInstance().apply {
            timeInMillis = today
            set(Calendar.YEAR, target.get(Calendar.YEAR))
            set(Calendar.MONTH, Calendar.JANUARY)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val end = Calendar.getInstance().apply {
            timeInMillis = start
            add(Calendar.YEAR, 1)
        }.timeInMillis
        val map = mutableMapOf<Int, Int>()
        for (run in runs) {
            if (run.startedAt in start until end) {
                val m = Calendar.getInstance().apply { timeInMillis = run.startedAt }.get(Calendar.MONTH)
                map[m] = (map[m] ?: 0) + 1
            }
        }
        map
    }

    val monthNames = remember {
        (0 until 12).map { SimpleDateFormat("MMMM", Locale.getDefault()).format(Calendar.getInstance().apply { set(Calendar.MONTH, it); set(Calendar.DAY_OF_MONTH, 1) }.time) }
    }
    val currentMonth = Calendar.getInstance().get(Calendar.MONTH)
    val currentYear = Calendar.getInstance().get(Calendar.YEAR)
    val targetYear = yearCal.get(Calendar.YEAR)

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            yearLabel,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )

        Divider(modifier = Modifier.padding(horizontal = 16.dp), thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))

        LazyColumn(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 10.dp)) {

            items(12) { month ->
                val isCurrent = targetYear == currentYear && month == currentMonth
                val weekCounts = remember(monthCounts, month, targetYear) {
                    val start = Calendar.getInstance().apply {
                        timeInMillis = today
                        set(Calendar.YEAR, targetYear)
                        set(Calendar.MONTH, month)
                        set(Calendar.DAY_OF_MONTH, 1)
                        set(Calendar.HOUR_OF_DAY, 0)
                        set(Calendar.MINUTE, 0)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    val end = Calendar.getInstance().apply { timeInMillis = start; add(Calendar.MONTH, 1) }.timeInMillis
                    val mapped = mutableMapOf<Int, Int>()
                    for (i in 1..31) {
                        mapped[i] = 0
                    }
                    for (run in runs) {
                        if (run.startedAt in start until end) {
                            val day = Calendar.getInstance().apply { timeInMillis = run.startedAt }.get(Calendar.DAY_OF_MONTH)
                            mapped[day] = (mapped[day] ?: 0) + 1
                        }
                    }
                    val weeks = mutableListOf<Pair<Int, Int>>()
                    var day = 1
                    val daysInMonth = Calendar.getInstance().apply { timeInMillis = start }.getActualMaximum(Calendar.DAY_OF_MONTH)
                    while (day <= daysInMonth) {
                        var count = 0
                        val weekEnd = minOf(day + 6, daysInMonth)
                        for (d in day..weekEnd) {
                            count += mapped[d] ?: 0
                        }
                        weeks.add(day to count)
                        day = weekEnd + 1
                    }
                    weeks
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.width(64.dp), horizontalAlignment = Alignment.End) {
                        Text(
                            monthNames[month].take(3).uppercase(Locale.getDefault()),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            "${month + 1}",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    Divider(
                        modifier = Modifier
                            .padding(horizontal = 12.dp)
                            .width(1.dp)
                            .height(36.dp),
                        color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant,
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                monthNames[month],
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            val total = monthCounts[month] ?: 0
                            Surface(
                                color = if (total > 0) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surface.copy(alpha = 0.4f),
                                shape = CircleShape,
                                modifier = Modifier.size(28.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        "$total",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (total > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        if (weekCounts.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(18.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                for ((weekStartDay, count) in weekCounts) {
                                    val daysInWeek = if (weekCounts.last() == (weekStartDay to count)) {
                                        Calendar.getInstance().apply { timeInMillis = today; set(Calendar.MONTH, month); set(Calendar.DAY_OF_MONTH, 1) }.getActualMaximum(Calendar.DAY_OF_MONTH) - weekStartDay + 1
                                    } else 7
                                    val intensity = minOf(count.toFloat() / 3f, 1f)
                                    Box(
                                        modifier = Modifier
                                            .weight(daysInWeek.toFloat())
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(
                                                if (count > 0) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f + intensity * 0.7f)
                                                else Color.Transparent
                                            )
                                            .then(if (count > 0) Modifier.padding(2.dp) else Modifier),
                                        contentAlignment = Alignment.Center
                                    ) {}
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PendingApprovalsSection(
    approvals: List<ApprovalRequest>,
    bots: Map<String, Bot>,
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
                    TextButton(onClick = { onRespond(approval) }) { Text("Respond") }
                }
            }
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
                    Text(bot.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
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
                            Icons.Outlined.Edit,
                            contentDescription = "Edit ${bot.name}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Outlined.Delete,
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
    Surface(color = color.copy(alpha = 0.15f), shape = MaterialTheme.shapes.small) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun runStatusColor(status: AgentRunStatus): Color = when (status) {
    AgentRunStatus.LIVE -> MaterialTheme.colorScheme.primary
    AgentRunStatus.WAITING_APPROVAL -> MaterialTheme.colorScheme.tertiary
    AgentRunStatus.COMPLETED -> MaterialTheme.colorScheme.secondary
    AgentRunStatus.FAILED -> Color(0xFFB00020)
    AgentRunStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
    AgentRunStatus.DORMANT -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun botNameFor(run: AgentRun, bots: Map<String, Bot>): String {
    return run.botId?.let { id -> bots[id]?.name } ?: "(subagent)"
}

private fun triggerDescription(bot: Bot): String {
    val agentLabel = "chat"
    val type = bot.triggerType.name
    val detail = when (val spec = bot.triggerSpec) {
        is TriggerSpec.None -> ""
        is TriggerSpec.Schedule -> "${spec.cronExpression} (${spec.timezone})"
        is TriggerSpec.Webhook -> "path=${spec.path}"
        is TriggerSpec.McpEvent -> "${spec.mcpServerId}/${spec.eventName}"
    }
    val triggerPart = if (detail.isBlank()) "trigger=$type" else "trigger=$type · $detail"
    return "agent=$agentLabel · $triggerPart"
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
    val rowColor = when {
        run.status == AgentRunStatus.LIVE -> MaterialTheme.colorScheme.primary
        run.status == AgentRunStatus.WAITING_APPROVAL -> MaterialTheme.colorScheme.tertiary
        run.status == AgentRunStatus.FAILED -> Color(0xFFB00020)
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        if (isLive) "● $botName" else botName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = rowColor,
                    )
                }
                Text(
                    "${run.status.name} · $durationLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = rowColor,
                )
            }
            if (isLive) {
                Text("Running… started $time", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (run.finalMessage != null) {
                Text(
                    run.finalMessage.take(160) + if (run.finalMessage.length > 160) "…" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                )
            } else {
                Text("started $time", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun monthDotColors(): List<Color> = listOf(
    Color(0xFF9C27B0),
    Color(0xFF64B5F6),
    Color(0xFF81C784),
)

@Preview
@Composable
private fun PreviewTasksPage() {
    TasksPage()
}
