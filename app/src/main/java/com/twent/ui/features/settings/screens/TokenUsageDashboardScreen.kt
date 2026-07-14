package com.twent.ui.features.settings.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.twent.R
import com.twent.data.db.AppDatabase
import com.twent.data.dao.TimeBucket
import com.twent.data.dao.ProviderModelSummary
import com.twent.data.dao.TokenSummary
import com.twent.ui.components.CustomScaffold
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ─── Period enum ──────────────────────────────────────────────────────────
enum class UsagePeriod(val label: String) {
    HOURLY("Hourly"),
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    QUARTERLY("Quarterly"),
    YEARLY("Yearly")
}

// ─── Main Dashboard Screen ────────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TokenUsageDashboardScreen(
    onBackPressed: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { AppDatabase.getDatabase(context).tokenUsageDao() }

    // ─── State ────────────────────────────────────────────────────────
    var selectedPeriod by remember { mutableStateOf(UsagePeriod.DAILY) }
    var startDate by remember { mutableLongStateOf(defaultStartDate()) }
    var endDate by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var isPickingStart by remember { mutableStateOf(true) }
    var selectedModel by remember { mutableStateOf<String?>(null) }

    // Data
    var summary by remember { mutableStateOf(TokenSummary(0, 0, 0, 0)) }
    var buckets by remember { mutableStateOf<List<TimeBucket>>(emptyList()) }
    var modelSummaries by remember { mutableStateOf<List<ProviderModelSummary>>(emptyList()) }
    var allModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }

    // Load data when period, date range, or model filter changes
    LaunchedEffect(selectedPeriod, startDate, endDate, selectedModel) {
        isLoading = true
        scope.launch {
            try {
                // Summary
                summary = dao.getSummaryBetween(startDate, endDate)

                // Buckets based on period
                buckets = when (selectedPeriod) {
                    UsagePeriod.HOURLY -> dao.getHourlyBuckets(startDate, endDate)
                    UsagePeriod.DAILY -> dao.getDailyBuckets(startDate, endDate)
                    UsagePeriod.WEEKLY -> dao.getWeeklyBuckets(startDate, endDate)
                    UsagePeriod.MONTHLY -> dao.getMonthlyBuckets(startDate, endDate)
                    UsagePeriod.QUARTERLY -> dao.getQuarterlyBuckets(startDate, endDate)
                    UsagePeriod.YEARLY -> dao.getYearlyBuckets(startDate, endDate)
                }

                // Per-model breakdown
                modelSummaries = dao.getPerModelSummaryBetween(startDate, endDate)

                // All available models for filter
                allModels = dao.getAllDistinctProviderModels()
            } catch (e: Exception) {
                // Graceful degradation — show empty state
            }
            isLoading = false
        }
    }

    CustomScaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    scope.launch {
                        dao.deleteAll()
                        // Reload
                        summary = TokenSummary(0, 0, 0, 0)
                        buckets = emptyList()
                        modelSummaries = emptyList()
                        allModels = emptyList()
                    }
                },
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ) {
                Icon(
                    imageVector = Icons.Default.RestartAlt,
                    contentDescription = "Reset all usage data"
                )
            }
        }
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ─── Title ────────────────────────────────────────────────
            item {
                Text(
                    text = stringResource(id = R.string.dashboard_title),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            // ─── Period Selector ──────────────────────────────────────
            item {
                PeriodSelector(
                    selected = selectedPeriod,
                    onSelect = { selectedPeriod = it }
                )
            }

            // ─── Date Range Row ───────────────────────────────────────
            item {
                DateRangeRow(
                    startDate = startDate,
                    endDate = endDate,
                    onPickStart = {
                        isPickingStart = true
                        showDatePicker = true
                    },
                    onPickEnd = {
                        isPickingStart = false
                        showDatePicker = true
                    },
                    onPreset = { preset ->
                        scope.launch {
                            val now = System.currentTimeMillis()
                            val cal = Calendar.getInstance()
                            when (preset) {
                                "today" -> {
                                    cal.set(Calendar.HOUR_OF_DAY, 0)
                                    cal.set(Calendar.MINUTE, 0)
                                    cal.set(Calendar.SECOND, 0)
                                    cal.set(Calendar.MILLISECOND, 0)
                                    startDate = cal.timeInMillis
                                    endDate = now
                                }
                                "7d" -> {
                                    cal.add(Calendar.DAY_OF_YEAR, -7)
                                    cal.set(Calendar.HOUR_OF_DAY, 0)
                                    cal.set(Calendar.MINUTE, 0)
                                    cal.set(Calendar.SECOND, 0)
                                    cal.set(Calendar.MILLISECOND, 0)
                                    startDate = cal.timeInMillis
                                    endDate = now
                                }
                                "30d" -> {
                                    cal.add(Calendar.DAY_OF_YEAR, -30)
                                    cal.set(Calendar.HOUR_OF_DAY, 0)
                                    cal.set(Calendar.MINUTE, 0)
                                    cal.set(Calendar.SECOND, 0)
                                    cal.set(Calendar.MILLISECOND, 0)
                                    startDate = cal.timeInMillis
                                    endDate = now
                                }
                                "90d" -> {
                                    cal.add(Calendar.DAY_OF_YEAR, -90)
                                    cal.set(Calendar.HOUR_OF_DAY, 0)
                                    cal.set(Calendar.MINUTE, 0)
                                    cal.set(Calendar.SECOND, 0)
                                    cal.set(Calendar.MILLISECOND, 0)
                                    startDate = cal.timeInMillis
                                    endDate = now
                                }
                                "all" -> {
                                    val oldest = dao.getOldestTimestamp()
                                    if (oldest != null) {
                                        startDate = oldest
                                        endDate = now
                                    }
                                }
                            }
                        }
                    }
                )
            }

            // ─── Model Filter ─────────────────────────────────────────
            if (allModels.isNotEmpty()) {
                item {
                    ModelFilterRow(
                        models = allModels,
                        selected = selectedModel,
                        onSelect = { selectedModel = it }
                    )
                }
            }

            // ─── Summary Cards ────────────────────────────────────────
            item {
                SummaryCards(summary = summary)
            }

            // ─── Bar Chart ────────────────────────────────────────────
            if (buckets.isNotEmpty()) {
                item {
                    BarChartSection(
                        buckets = buckets,
                        period = selectedPeriod
                    )
                }
            }

            // ─── Per-Model Breakdown ──────────────────────────────────
            if (modelSummaries.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(id = R.string.dashboard_model_breakdown),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(modelSummaries) { ms ->
                    ModelBreakdownCard(ms = ms)
                }
            }

            // ─── Empty State ──────────────────────────────────────────
            if (!isLoading && buckets.isEmpty() && modelSummaries.isEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.BarChart,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = stringResource(id = R.string.dashboard_no_data),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(id = R.string.dashboard_no_data_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(96.dp)) }
        }
    }

    // ─── Date Picker Dialog ───────────────────────────────────────────────
    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = if (isPickingStart) startDate else endDate
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let {
                        if (isPickingStart) startDate = it else endDate = it
                    }
                    showDatePicker = false
                }) {
                    Text("OK")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel")
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

// ─── Period Selector Chips ────────────────────────────────────────────────
@Composable
private fun PeriodSelector(
    selected: UsagePeriod,
    onSelect: (UsagePeriod) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        UsagePeriod.entries.forEach { period ->
            FilterChip(
                selected = selected == period,
                onClick = { onSelect(period) },
                label = { Text(period.label, style = MaterialTheme.typography.labelMedium) }
            )
        }
    }
}

// ─── Date Range Row ───────────────────────────────────────────────────────
@Composable
private fun DateRangeRow(
    startDate: Long,
    endDate: Long,
    onPickStart: () -> Unit,
    onPickEnd: () -> Unit,
    onPreset: (String) -> Unit
) {
    val dateFormat = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Preset chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                "today" to "Today",
                "7d" to "7 Days",
                "30d" to "30 Days",
                "90d" to "90 Days",
                "all" to "All Time"
            ).forEach { (key, label) ->
                SuggestionChip(
                    onClick = { onPreset(key) },
                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                )
            }
        }

        // Custom date pickers
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedCard(
                modifier = Modifier.weight(1f),
                onClick = onPickStart
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarToday,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = "From",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = dateFormat.format(Date(startDate)),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            Icon(
                imageVector = Icons.Default.ArrowForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )

            OutlinedCard(
                modifier = Modifier.weight(1f),
                onClick = onPickEnd
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarMonth,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = "To",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = dateFormat.format(Date(endDate)),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

// ─── Model Filter ─────────────────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelFilterRow(
    models: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it }
    ) {
        OutlinedTextField(
            value = selected ?: "All Models",
            onValueChange = {},
            readOnly = true,
            label = { Text("Model Filter") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(),
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.FilterList,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
            }
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            DropdownMenuItem(
                text = { Text("All Models") },
                onClick = {
                    onSelect(null)
                    expanded = false
                }
            )
            models.forEach { model ->
                DropdownMenuItem(
                    text = { Text(model, maxLines = 1) },
                    onClick = {
                        onSelect(model)
                        expanded = false
                    }
                )
            }
        }
    }
}

// ─── Summary Cards ────────────────────────────────────────────────────────
@Composable
private fun SummaryCards(summary: TokenSummary) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(id = R.string.dashboard_summary),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SummaryStat(
                    label = "Total Tokens",
                    value = formatCount(summary.totalInput + summary.totalOutput),
                    modifier = Modifier.weight(1f)
                )
                SummaryStat(
                    label = "Requests",
                    value = summary.requestCount.toString(),
                    modifier = Modifier.weight(1f),
                    alignment = Alignment.CenterHorizontally
                )
                SummaryStat(
                    label = "Input",
                    value = formatCount(summary.totalInput),
                    modifier = Modifier.weight(1f),
                    alignment = Alignment.End
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SummaryStat(
                    label = "Output",
                    value = formatCount(summary.totalOutput),
                    modifier = Modifier.weight(1f)
                )
                if (summary.totalCached > 0) {
                    SummaryStat(
                        label = "Cached",
                        value = formatCount(summary.totalCached),
                        modifier = Modifier.weight(1f),
                        alignment = Alignment.CenterHorizontally
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    alignment: Alignment.Horizontal = Alignment.Start
) {
    Column(
        modifier = modifier,
        horizontalAlignment = alignment
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

// ─── Bar Chart ────────────────────────────────────────────────────────────
@Composable
private fun BarChartSection(
    buckets: List<TimeBucket>,
    period: UsagePeriod
) {
    val dateFormat = remember(period) {
        when (period) {
            UsagePeriod.HOURLY -> SimpleDateFormat("HH:mm", Locale.getDefault())
            UsagePeriod.DAILY -> SimpleDateFormat("M/d", Locale.getDefault())
            UsagePeriod.WEEKLY -> SimpleDateFormat("M/d", Locale.getDefault())
            UsagePeriod.MONTHLY -> SimpleDateFormat("MMM", Locale.getDefault())
            UsagePeriod.QUARTERLY -> SimpleDateFormat("QQQ", Locale.getDefault())
            UsagePeriod.YEARLY -> SimpleDateFormat("yyyy", Locale.getDefault())
        }
    }

    val inputColor = MaterialTheme.colorScheme.primary
    val outputColor = MaterialTheme.colorScheme.secondary
    val cachedColor = MaterialTheme.colorScheme.tertiary

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = stringResource(id = R.string.dashboard_usage_over_time),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                // Legend
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.padding(bottom = 8.dp)
                ) {
                    LegendItem(color = inputColor, label = "Input")
                    LegendItem(color = outputColor, label = "Output")
                    if (buckets.any { it.totalCached > 0 }) {
                        LegendItem(color = cachedColor, label = "Cached")
                    }
                }

                // Chart
                val maxTotal = remember(buckets) {
                    buckets.maxOfOrNull { it.totalInput + it.totalOutput + it.totalCached }?.toFloat()?.coerceAtLeast(1f) ?: 1f
                }

                if (buckets.isNotEmpty()) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                    ) {
                        val barCount = buckets.size
                        val totalWidth = size.width
                        val chartHeight = size.height - 30f // leave room for labels
                        val barSpacing = 4.dp.toPx()
                        val barWidth = ((totalWidth - barSpacing * (barCount + 1)) / barCount).coerceAtLeast(4.dp.toPx())
                        val usableBarWidth = barWidth.coerceAtMost(40.dp.toPx())

                        buckets.forEachIndexed { index, bucket ->
                            val x = barSpacing + index * (barWidth + barSpacing)
                            val inputH = (bucket.totalInput / maxTotal) * chartHeight
                            val outputH = (bucket.totalOutput / maxTotal) * chartHeight
                            val cachedH = (bucket.totalCached / maxTotal) * chartHeight

                            var yOffset = chartHeight

                            // Cached (bottom of stack)
                            if (cachedH > 0f) {
                                yOffset -= cachedH
                                drawRect(
                                    color = cachedColor,
                                    topLeft = Offset(x, yOffset),
                                    size = Size(usableBarWidth, cachedH)
                                )
                            }
                            // Output
                            if (outputH > 0f) {
                                yOffset -= outputH
                                drawRect(
                                    color = outputColor,
                                    topLeft = Offset(x, yOffset),
                                    size = Size(usableBarWidth, outputH)
                                )
                            }
                            // Input (top of stack)
                            if (inputH > 0f) {
                                yOffset -= inputH
                                drawRect(
                                    color = inputColor,
                                    topLeft = Offset(x, yOffset),
                                    size = Size(usableBarWidth, inputH)
                                )
                            }

                            // Date label
                            drawContext.canvas.nativeCanvas.apply {
                                val paint = android.graphics.Paint().apply {
                                    textSize = 10f * density
                                    color = android.graphics.Color.GRAY
                                    textAlign = android.graphics.Paint.Align.CENTER
                                }
                                val labelX = x + usableBarWidth / 2
                                val labelY = chartHeight + 20f
                                drawText(dateFormat.format(Date(bucket.bucketStart)), labelX, labelY, paint)
                            }
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No data for this period",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Canvas(modifier = Modifier.size(10.dp)) {
            drawRect(color = color)
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ─── Model Breakdown Card ─────────────────────────────────────────────────
@Composable
private fun ModelBreakdownCard(ms: ProviderModelSummary) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = ms.providerModel,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Input Tokens",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatCount(ms.totalInput),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Output Tokens",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatCount(ms.totalOutput),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "Requests",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = ms.requestCount.toString(),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (ms.totalCached > 0) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Cached input: ${formatCount(ms.totalCached)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
        }
    }
}

// ─── Helpers ──────────────────────────────────────────────────────────────
private fun formatCount(count: Int): String {
    return when {
        count >= 1_000_000 -> String.format("%.1fM", count / 1_000_000.0)
        count >= 1_000 -> String.format("%.1fK", count / 1_000.0)
        else -> count.toString()
    }
}

private fun defaultStartDate(): Long {
    val cal = Calendar.getInstance()
    cal.add(Calendar.DAY_OF_YEAR, -30)
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}
