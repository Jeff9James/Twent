package com.ai.assistance.operit.ui.features.tasks

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.agentrun.AgentRun
import com.ai.assistance.operit.core.agentrun.AgentRunRepository
import com.ai.assistance.operit.core.agentrun.AgentRunStatus
import com.ai.assistance.operit.core.agentrun.TranscriptEntry
import com.ai.assistance.operit.core.bots.Bot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Tap-to-view details for a single run. Shows the full [AgentRun.finalMessage] (no
 * truncation) plus the bot's prompt and metadata. The full multi-turn conversation
 * transcript is not yet persisted — that's a follow-on. For now this is the
 * assistant's final response, which is what the calendar page previewed.
 *
 * The dialog loads the run record via [AgentRunRepository] asynchronously so a stale
 * [AgentRun] passed in by the caller (e.g., from the timeline's day-window filter) is
 * reconciled with the source of truth on open.
 */
@Composable
fun RunDetailDialog(
    runId: String,
    bot: Bot?,
    onDismiss: () -> Unit,
) {
    // Guard: don't show dialog if the activity is finishing (prevents BadTokenException)
    if ((LocalContext.current as? Activity)?.isFinishing == true) return

    val context = LocalContext.current
    val repository = remember { AgentRunRepository.getInstance(context) }

    var run by remember { mutableStateOf<AgentRun?>(null) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(runId) {
        run = repository.getRunById(runId).getOrNull()
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    bot?.name ?: "(bot name unavailable)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close")
                }
            }
        },
        text = {
            if (loading) {
                Text("Loading…", style = MaterialTheme.typography.bodyMedium)
            } else {
                val r = run
                if (r == null) {
                    Text(
                        "Run not found. It may have been removed.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 480.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RunMetadataRow(r)
                        if (bot != null) {
                            PromptSection("Bot prompt", bot.prompt)
                        }
                        // Show the full multi-turn transcript if it was captured. For LIVE
                        // runs (still streaming) this will be empty since onConversationUpdate
                        // hasn't fired yet. After completion, every turn of the conversation
                        // is rendered as a labeled block.
                        if (r.transcript.isNotEmpty()) {
                            TranscriptSection(r.transcript)
                        } else if (r.status == AgentRunStatus.LIVE) {
                            Text(
                                "Transcript not yet captured (run is still live).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        PromptSection("Final response", r.finalMessage ?: "(no response captured)")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun RunMetadataRow(run: AgentRun) {
    val sdf = remember { SimpleDateFormat("EEE, MMM d, HH:mm:ss", Locale.getDefault()) }
    val started = sdf.format(Date(run.startedAt))
    val durationMs = (run.endedAt ?: System.currentTimeMillis()) - run.startedAt
    val durationSec = durationMs / 1000
    val durationLabel = if (durationSec < 60) "${durationSec}s"
                        else "${durationSec / 60}m ${durationSec % 60}s"

    Surface(
        color = statusColor(run.status).copy(alpha = 0.10f),
        shape = MaterialTheme.shapes.small,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Status", style = MaterialTheme.typography.labelSmall)
                Text(run.status.name, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Started", style = MaterialTheme.typography.labelSmall)
                Text(started, style = MaterialTheme.typography.labelSmall)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Duration", style = MaterialTheme.typography.labelSmall)
                Text(durationLabel, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun TranscriptSection(transcript: List<TranscriptEntry>) {
    Column {
        Text(
            "Conversation (${transcript.size} turns)",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.padding(2.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            shape = MaterialTheme.shapes.small,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for ((index, entry) in transcript.withIndex()) {
                    TranscriptRow(index = index, entry = entry)
                }
            }
        }
    }
}

@Composable
private fun TranscriptRow(index: Int, entry: TranscriptEntry) {
    val roleColor = when (entry.role.lowercase()) {
        "user" -> MaterialTheme.colorScheme.primary
        "assistant" -> MaterialTheme.colorScheme.tertiary
        "system" -> MaterialTheme.colorScheme.onSurfaceVariant
        "tool" -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column {
        Text(
            "[${index + 1}] ${entry.role}",
            style = MaterialTheme.typography.labelSmall,
            color = roleColor,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            entry.content,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun PromptSection(label: String, body: String) {
    Column {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.padding(2.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
            shape = MaterialTheme.shapes.small,
        ) {
            Box(modifier = Modifier.padding(12.dp)) {
                Text(
                    body,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun statusColor(status: AgentRunStatus) = when (status) {
    AgentRunStatus.LIVE -> MaterialTheme.colorScheme.primary
    AgentRunStatus.WAITING_APPROVAL -> MaterialTheme.colorScheme.tertiary
    AgentRunStatus.FAILED -> androidx.compose.ui.graphics.Color(0xFFB00020)
    else -> MaterialTheme.colorScheme.outline
}
