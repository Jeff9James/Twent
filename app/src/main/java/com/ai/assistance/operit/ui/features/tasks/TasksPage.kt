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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CalendarMonth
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.agentrun.AgentRunStatus
import com.ai.assistance.operit.core.bots.Bot
import com.ai.assistance.operit.core.bots.BotRepository
import com.ai.assistance.operit.core.bots.CreatedBy
import com.ai.assistance.operit.core.bots.TriggerSpec
import com.ai.assistance.operit.core.bots.TriggerType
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

    var bots by remember { mutableStateOf<List<Bot>>(emptyList()) }
    var showCreateHint by remember { mutableStateOf(false) }

    // Reactive load: initial fetch + re-fetch whenever the repository emits a change.
    val reloadSignal = remember { MutableStateFlow(0) }
    LaunchedEffect(Unit) {
        // Subscribe to repository events
        scope.launch {
            repository.botUpdateEvents.collect { reloadSignal.value = reloadSignal.value + 1 }
        }
    }
    LaunchedEffect(reloadSignal.value) {
        bots = repository.getAllBots().getOrNull().orEmpty()
    }

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreateHint = true },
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
            PendingApprovalsPlaceholder()

            if (bots.isEmpty()) {
                EmptyTasksState(modifier = Modifier.fillMaxSize())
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
                                // Fire-and-forget trigger: launch a coroutine that calls
                                // AgentRunExecutor via BotTools. The repository's
                                // botUpdateEvents will refresh this list once the run
                                // records its result back. The full UI for "running
                                // bot" state lands with run persistence.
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
                        )
                    }
                }
            }
        }
    }

    if (showCreateHint) {
        CreateBotHintDialog(onDismiss = { showCreateHint = false })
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
private fun BotCard(bot: Bot, onTrigger: () -> Unit) {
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
 * Lightweight dialog: bots are created via chat (create_bot tool) for now. Technical users
 * can ask the AI in plain language. This dialog explains the current path so users don't
 * wonder why there's no form yet.
 */
@Composable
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
                "A direct bot-creation form lands here in a follow-on iteration."
            )
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Got it") } },
    )
}
