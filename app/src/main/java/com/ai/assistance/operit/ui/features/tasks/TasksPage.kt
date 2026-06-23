package com.ai.assistance.operit.ui.features.tasks

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ai.assistance.operit.core.agentrun.AgentRun
import com.ai.assistance.operit.core.agentrun.AgentRunStatus
import com.ai.assistance.operit.core.approvals.ApprovalRequest
import com.ai.assistance.operit.core.bots.Bot
import com.ai.assistance.operit.core.bots.BotRepository
import com.ai.assistance.operit.core.bots.BotScheduler
import com.ai.assistance.operit.core.bots.TriggerSpec
import com.ai.assistance.operit.core.bots.TriggerType
import com.ai.assistance.operit.core.bots.WebhookServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** View mode for the calendar. */
private enum class ViewMode { DAY, WEEK, MONTH }

/**
 * Tasks page — calendar-style view for all bots, runs, approvals, and subagents.
 *
 * Supports Day / Week / Month views, Google-Calendar-like.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksPage(
    onNavigateToChat: (String) -> Unit = {},
) {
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
    var selectedDayOffset by remember { mutableStateOf(0) }
    var viewMode by remember { mutableStateOf(ViewMode.WEEK) }

    // Navigation state for week/month views (start of the displayed period)
    var calendarNavOffset by remember { mutableStateOf(0) } // 0 = current week/month, -1 = previous, +1 = next

    val today: Long = remember {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.timeInMillis
    }

    // Reactive load
    val reloadSignal = remember { MutableStateFlow(0) }
    LaunchedEffect(Unit) {
        scope.launch {
            repository.botUpdateEvents.collect { reloadSignal.value = reloadSignal.value + 1 }
        }
        scope.launch {
            approvalRepository.events.collect { reloadSignal.value = reloadSignal.value + 1 }
        }
        scope.launch {
            com.ai.assistance.operit.core.agentrun.AgentRunRepository
                .getInstance(context).runUpdateEvents.collect { reloadSignal.value = reloadSignal.value + 1 }
        }
    }
    LaunchedEffect(reloadSignal.value) {
        bots = repository.getAllBots().getOrNull().orEmpty()
        pendingApprovals = approvalRepository.listPending().getOrNull().orEmpty()
        val runRepo = com.ai.assistance.operit.core.agentrun.AgentRunRepository.getInstance(context)
        runs = runRepo.listRuns(limit = 1000).getOrNull().orEmpty()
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
            // Pending approvals section
            PendingApprovalsSection(
                approvals = pendingApprovals,
                bots = bots.associateBy { it.id },
                onRespond = { approvalToRespond = it },
            )

            // View mode toggle + nav
            ViewModeBar(
                selected = viewMode,
                onSelect = { viewMode = it },
                onPrev = {
                    when (viewMode) {
                        ViewMode.DAY -> selectedDayOffset -= 1
                        ViewMode.WEEK -> calendarNavOffset -= 1
                        ViewMode.MONTH -> calendarNavOffset -= 1
                    }
                },
                onNext = {
                    when (viewMode) {
                        ViewMode.DAY -> selectedDayOffset += 1
                        ViewMode.WEEK -> calendarNavOffset += 1
                        ViewMode.MONTH -> calendarNavOffset += 1
                    }
                },
                onToday = {
                    selectedDayOffset = 0; calendarNavOffset = 0
                },
            )

            // Calendar content area
            when (viewMode) {
                ViewMode.DAY -> DayView(
                    runs = runs,
                    bots = bots.associateBy { it.id },
                    today = today,
                    dayOffset = selectedDayOffset,
                    modifier = Modifier.weight(1f),
                    onRunClick = { run -> onNavigateToChat(run.chatId) },
                )
                ViewMode.WEEK -> WeekView(
                    runs = runs,
                    bots = bots.associateBy { it.id },
                    today = today,
                    weekOffset = calendarNavOffset,
                    modifier = Modifier.weight(1f),
                    onRunClick = { run -> onNavigateToChat(run.chatId) },
                )
                ViewMode.MONTH -> MonthView(
                    runs = runs,
                    bots = bots.associateBy { it.id },
                    today = today,
                    monthOffset = calendarNavOffset,
                    modifier = Modifier.weight(1f),
                    onDayClick = { dayOffset -> selectedDayOffset = dayOffset; viewMode = ViewMode.DAY },
                )
            }

            // Bot list below the calendar
            Text(
                "Bots",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 4.dp),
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
                    modifier = Modifier.height(240.dp),
                ) {
                    items(bots, key = { it.id }) { bot ->
                        BotCard(
                            bot = bot,
                            onTrigger = {
                                onNavigateToChat("")
                                scope.launch(Dispatchers.IO) {
                                    com.ai.assistance.operit.core.bots.BotTools(context).triggerBot(
                                        com.ai.assistance.operit.data.model.AITool(
                                            name = "trigger_bot",
                                            parameters = listOf(
                                                com.ai.assistance.operit.data.model.ToolParameter("bot_id", bot.id),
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
    botToDelete?.let { bot ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { botToDelete = null },
            title = { Text("Delete bot?") },
            text = {
                Text("'${bot.name}' will be removed and any pending scheduled/webhook triggers will be cancelled. Past runs remain for reference.")
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        scope.launch {
                            when (bot.triggerType) {
                                TriggerType.SCHEDULED -> BotScheduler.cancelBot(context, bot.id)
                                TriggerType.WEBHOOK -> WebhookServer.getInstance(context).reconcileRoutes()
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
        val bot = runs.firstOrNull { it.runId == runId }?.botId?.let { id -> bots.firstOrNull { it.id == id } }
        RunDetailDialog(runId = runId, bot = bot, onDismiss = { selectedRunId = null })
    }
    approvalToRespond?.let { approval ->
        ApprovalResponseDialog(approval = approval, onDismiss = { approvalToRespond = null })
    }
}

// ── View mode toggle ─────────────────────────────────────────────────────

@Composable
private fun ViewModeBar(
    selected: ViewMode,
    onSelect: (ViewMode) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrev) {
                Icon(Icons.Outlined.ChevronLeft, contentDescription = "Previous")
            }
            IconButton(onClick = onToday) {
                Surface(shape = RoundedCornerShape(4.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Text(
                        "Today",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            IconButton(onClick = onNext) {
                Icon(Icons.Outlined.ChevronRight, contentDescription = "Next")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ViewMode.entries.forEach { mode ->
                FilterChip(
                    selected = selected == mode,
                    onClick = { onSelect(mode) },
                    label = { Text(mode.name) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                    ),
                )
            }
        }
    }
}

// ── Day view ─────────────────────────────────────────────────────────────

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
        val sdf = SimpleDateFormat("EEEE, MMM d", Locale.getDefault())
        val suffix = when (dayOffset) {
            0 -> " (Today)"
            -1 -> " (Yesterday)"
            1 -> " (Tomorrow)"
            else -> ""
        }
        sdf.format(cal.time) + suffix
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            dayLabel,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        if (dayRuns.isEmpty()) {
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
        } else {
            val runsByHour = dayRuns.groupBy { run ->
                Calendar.getInstance().apply { timeInMillis = run.startedAt }
                    .get(Calendar.HOUR_OF_DAY)
            }
            LazyColumn(modifier = Modifier.weight(1f)) {
                for ((hour, hourRuns) in runsByHour.toSortedMap()) {
                    item(key = "hour_$hour") {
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

// ── Week view (Google Calendar style) ────────────────────────────────────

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

    val dayLabels = remember(weekStart) {
        val fmt = SimpleDateFormat("d", Locale.getDefault())
        val dayFmt = SimpleDateFormat("EEE", Locale.getDefault())
        (0..6).map { dayOff ->
            val ms = weekStart + dayOff * 24L * 60L * 60L * 1000L
            dayFmt.format(Date(ms)) to fmt.format(Date(ms))
        }
    }

    val runsByDay = remember(runs, weekStart) {
        (0..6).associate { dayOff ->
            val start = weekStart + dayOff * 24L * 60L * 60L * 1000L
            val end = start + 24L * 60L * 60L * 1000L
            dayOff to runs.filter { it.startedAt in start until end }
        }
    }

    val todayDayOfWeek = remember(today) {
        Calendar.getInstance().apply { timeInMillis = today }.get(Calendar.DAY_OF_WEEK)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Header row: day names
        Row(modifier = Modifier.fillMaxWidth()) {
            dayLabels.forEachIndexed { idx, (dayName, dayNum) ->
                val dayCal = Calendar.getInstance().apply {
                    timeInMillis = weekStart + idx * 24L * 60L * 60L * 1000L
                }
                val isToday = dayCal.get(Calendar.DAY_OF_YEAR) == Calendar.getInstance().get(Calendar.DAY_OF_YEAR) &&
                    dayCal.get(Calendar.YEAR) == Calendar.getInstance().get(Calendar.YEAR)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        dayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        shape = CircleShape,
                        color = if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                dayNum,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        // Pre-compute cached values outside LazyColumn (LazyListScope is not @Composable)
        val allScheduled = remember(bots) {
            bots.values.filter { it.triggerType == TriggerType.SCHEDULED }
        }
        val hasRuns = runsByDay.values.any { it.isNotEmpty() }
        val liveBots = remember(bots) {
            bots.values.filter { it.status == AgentRunStatus.LIVE }
        }
        val dormantBots = remember(bots) {
            bots.values.filter { it.status == AgentRunStatus.DORMANT }
        }

        // Runs grid
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 4.dp),
        ) {
            // Upcoming scheduled items
            if (allScheduled.isNotEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(
                                "⏰ Upcoming",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.height(4.dp))
                            for (bot in allScheduled) {
                                val nextRun = bot.nextRunAt?.let {
                                    val sdf = SimpleDateFormat("MMM d HH:mm", Locale.getDefault())
                                    sdf.format(Date(it))
                                } ?: "(none)"
                                Text(
                                    "${bot.name} — next: $nextRun",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // Runs this week
            if (hasRuns) {
                item {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        for (dayOff in 0..6) {
                            val dayRuns = runsByDay[dayOff].orEmpty()
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(2.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                for (run in dayRuns.take(5)) {
                                    val color = runStatusColor(run.status)
                                    Surface(
                                        onClick = { onRunClick(run) },
                                        color = color.copy(alpha = 0.15f),
                                        shape = RoundedCornerShape(4.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            run.botId?.let { bots[it]?.name?.take(12) } ?: "subagent",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = color,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                if (dayRuns.size > 5) {
                                    Text(
                                        "+${dayRuns.size - 5} more",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // LIVE bots section
            if (liveBots.isNotEmpty()) {
                item {
                    Surface(
                        color = Color(0xFF1B5E20).copy(alpha = 0.08f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(
                                "● Running now",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF1B5E20),
                            )
                            for (bot in liveBots) {
                                Text(
                                    "${bot.name} — running",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }

            // Dormant bots section
            if (dormantBots.isNotEmpty()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(
                                "💤 Dormant (${dormantBots.size})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            for (bot in dormantBots) {
                                Text(
                                    bot.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── Month view ───────────────────────────────────────────────────────────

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
        val sdf = SimpleDateFormat("MMMM yyyy", Locale.getDefault())
        sdf.format(cal.time)
    }

    val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val firstDayOfWeek = cal.get(Calendar.DAY_OF_WEEK) - cal.firstDayOfWeek
    val startPadding = if (firstDayOfWeek < 0) firstDayOfWeek + 7 else firstDayOfWeek

    // Build a map: day-of-month -> count of runs on that day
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
        val map = mutableMapOf<Int, Int>()
        val nextMonth = Calendar.getInstance().apply {
            timeInMillis = monthStart
            add(Calendar.MONTH, 1)
        }.timeInMillis
        for (run in runs) {
            if (run.startedAt in monthStart until nextMonth) {
                val day = Calendar.getInstance().apply { timeInMillis = run.startedAt }.get(Calendar.DAY_OF_MONTH)
                map[day] = (map[day] ?: 0) + 1
            }
        }
        map
    }

    val todayDayOfMonth = remember(today) {
        if (monthOffset == 0) Calendar.getInstance().get(Calendar.DAY_OF_MONTH) else -1
    }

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
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        // Day name headers
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            dayNames.forEach { name ->
                Text(
                    name,
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Spacer(Modifier.height(4.dp))

        // Calendar grid
        val totalCells = startPadding + daysInMonth
        val rows = (totalCells + 6) / 7

        LazyColumn(modifier = Modifier.weight(1f)) {
            for (row in 0 until rows) {
                val rowIndex = row
                item(key = "week_$rowIndex") {
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                        for (col in 0..6) {
                            val cellIndex = rowIndex * 7 + col
                            val dayNum = cellIndex - startPadding + 1
                            val isValid = dayNum in 1..daysInMonth
                            val isToday = isValid && dayNum == todayDayOfMonth
                            val runCount = if (isValid) runsByDay[dayNum] ?: 0 else 0

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .then(
                                        if (isValid) Modifier.clickable { onDayClick(dayNum - 1) }
                                        else Modifier
                                    )
                                    .clip(RoundedCornerShape(6.dp))
                                    .then(
                                        if (isToday) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                                        else Modifier
                                    ),
                                contentAlignment = Alignment.TopCenter,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        if (isValid) dayNum.toString() else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isToday) MaterialTheme.colorScheme.primary
                                                else if (isValid) MaterialTheme.colorScheme.onSurface
                                                else Color.Transparent,
                                    )
                                    if (runCount > 0) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            repeat(minOf(runCount, 3)) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(5.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.primary)
                                                )
                                            }
                                        }
                                        if (runCount > 3) {
                                            Text(
                                                "…",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                                color = MaterialTheme.colorScheme.primary,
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

// ── Existing components (unchanged) ──────────────────────────────────────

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
                    androidx.compose.material3.TextButton(
                        onClick = { onRespond(approval) },
                    ) { Text("Respond") }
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
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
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
                        Icon(Icons.Outlined.Edit, contentDescription = "Edit ${bot.name}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Outlined.Delete, contentDescription = "Delete ${bot.name}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onTrigger) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = "Trigger ${bot.name}",
                            tint = MaterialTheme.colorScheme.primary)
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
                Text("Running… started $time", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (run.finalMessage != null) {
                Text(
                    run.finalMessage.take(160) + if (run.finalMessage.length > 160) "…" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                )
            } else {
                Text("started $time", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
