package com.twent.ui.features.chat.components.style.cursor

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.twent.core.agents.SubagentRunTracker
import com.twent.data.model.ChatMessage
import com.twent.data.repository.ChatHistoryManager

/**
 * A collapsible Card that appears below an AI message when it contains a
 * [delegate_subagent] tool call.
 *
 * **While the subagent is running** (tool call present but no tool result yet):
 *   - A [CircularProgressIndicator] spinner appears next to the header
 *   - When expanded, the subagent's chat messages are loaded from Room and
 *     displayed in real-time (polling every ~1.5s), showing what tools the
 *     subagent is calling and what it's saying.
 *
 * **After the subagent completes** (both tool call and tool result present):
 *   - No spinner
 *   - When expanded, the completed result is shown
 *
 * Collapsed header always shows "🤖 Subagent" + task description (one-line).
 */
@Composable
fun SubagentCard(
    message: ChatMessage,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    // ── Slot-table safety ────────────────────────────────────────────────
    // Compose tracks opened composition groups in an IntStack.  Every
    // composable call (LocalContext, collectAsState, remember, …) pushes a
    // slot, and each function scope must pop exactly the same number via
    // endGroup/endRoot.  An early `return` AFTER composable calls leaves
    // orphan slots → the next recomposition's endGroup underflows the stack
    // (ArrayIndexOutOfBoundsException: length=N; index=-2 at IntStack.peek2).
    //
    // Fix: all early-exit guards happen BEFORE the first composable call.
    // 1) Plain string check — zero composition cost.
    // 2) Non-null result check — happens AFTER the one `remember` that
    //    produces it, but BEFORE LocalContext / collectAsState / any other
    //    composable call.  Because `remember` is a leaf-level slot (no
    //    nested group), a return immediately after it is safe.
    if (!message.content.contains("delegate_subagent")) return

    val result = remember(message.content, message.timestamp) {
        extractSubagentInfo(message.content)
    } ?: return

    // ── From here on, NO early returns — all composition slots are used. ──

    val context = LocalContext.current
    val activeRuns by SubagentRunTracker.activeRuns.collectAsState()

    // Determine if the subagent is still running: the message has a
    // delegate_subagent tool call but NO tool_result yet.
    val isRunning = remember(message.content, message.timestamp, activeRuns) {
        val taskDesc = extractToolParam(message.content, "task_description")
        taskDesc != null && SubagentRunTracker.findByTaskDescription(taskDesc) != null
    }

    // Find the subagent's chat ID (for live output when running)
    val subagentChatId = remember(message.content, message.timestamp, activeRuns) {
        val taskDesc = extractToolParam(message.content, "task_description")
        taskDesc?.let { SubagentRunTracker.findByTaskDescription(it) }?.chatId
    }

    var expanded by remember { mutableStateOf(false) }

    // Load live output from Room when the card is expanded + subagent running
    var liveMessages by remember(message.content, message.timestamp) {
        mutableStateOf<List<ChatMessage>>(emptyList())
    }
    LaunchedEffect(expanded, subagentChatId, isRunning) {
        if (expanded && subagentChatId != null && isRunning) {
            val chatHistoryManager = ChatHistoryManager.getInstance(context)
            while (true) {
                liveMessages = chatHistoryManager.loadChatMessages(subagentChatId)
                kotlinx.coroutines.delay(1500)
            }
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        ),
    ) {
        // Collapsed header — always visible
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Spinner when running
            if (isRunning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.width(8.dp))
            } else {
                Icon(
                    imageVector = Icons.Default.SmartToy,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.width(8.dp))
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isRunning) "Subagent • Running" else "Subagent",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isRunning) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.primary,
                )
                if (result.taskDescription.isNotBlank()) {
                    Text(
                        text = result.taskDescription,
                        style = MaterialTheme.typography.bodySmall,
                        color = textColor.copy(alpha = 0.7f),
                        maxLines = if (expanded) Int.MAX_VALUE else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }

        // Expanded body — only shown when clicked
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            Column(
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
            ) {
                HorizontalDivider(
                    modifier = Modifier.padding(bottom = 8.dp),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )

                if (isRunning && subagentChatId != null) {
                    // LIVE MODE: show subagent's current chat messages
                    Text(
                        text = "Live output (${liveMessages.size} messages so far)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    if (liveMessages.isEmpty()) {
                        Text(
                            text = "Waiting for subagent to start...",
                            style = MaterialTheme.typography.bodySmall,
                            color = textColor.copy(alpha = 0.5f),
                        )
                    } else {
                        liveMessages.forEach { msg ->
                            val label = when (msg.sender) {
                                "user" -> "Prompt"
                                "ai" -> "Response"
                                else -> msg.sender
                            }
                            val msgColor = if (msg.sender == "user")
                                textColor.copy(alpha = 0.6f)
                            else textColor
                            Text(
                                text = "$label: ${msg.content}",
                                style = MaterialTheme.typography.bodySmall,
                                color = msgColor,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                    }
                } else {
                    // COMPLETED MODE: the subagent's report comes first — the
                    // full reply + step report of what it did — then the raw
                    // tool call in dim text for reference.
                    if (result.toolResultContent.isNotBlank()) {
                        Text(
                            text = result.toolResultContent,
                            style = MaterialTheme.typography.bodySmall,
                            color = textColor,
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }

                    if (result.toolCallDescription.isNotBlank()) {
                        Text(
                            text = result.toolCallDescription,
                            style = MaterialTheme.typography.bodySmall,
                            color = textColor.copy(alpha = 0.5f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Extracted subagent delegation info from an AI message's XML content.
 */
private data class SubagentInfo(
    val taskDescription: String,
    val toolCallDescription: String,
    val toolResultContent: String,
)

/**
 * Parses [content] for a [delegate_subagent] tool call and its corresponding
 * tool result, returning [SubagentInfo] if found, or null if the message does
 * not contain subagent delegation.
 */
private fun extractSubagentInfo(content: String): SubagentInfo? {
    if (!content.contains("delegate_subagent")) return null

    val taskDescription = extractToolParam(content, "task_description")
    val toolCallText = extractToolCall(content, "delegate_subagent")
    val toolResultContent = extractToolResult(content, "delegate_subagent")

    if (toolCallText == null && toolResultContent == null) return null

    return SubagentInfo(
        taskDescription = taskDescription ?: "",
        toolCallDescription = toolCallText ?: "",
        toolResultContent = toolResultContent ?: "",
    )
}

/**
 * Extracts the content between <tool name="[toolName]"> and </tool>.
 */
private fun extractToolCall(content: String, toolName: String): String? {
    val startMarker = "<tool name=\"$toolName\""
    val startIdx = content.indexOf(startMarker)
    if (startIdx < 0) return null
    val tagEnd = content.indexOf('>', startIdx)
    if (tagEnd < 0) return null
    val endMarker = "</tool>"
    val endIdx = content.indexOf(endMarker, tagEnd)
    if (endIdx < 0) return null
    return content.substring(tagEnd + 1, endIdx).trim()
}

/**
 * Extracts the content between <tool_result name="[toolName]"> and </tool_result>,
 * stripping any inner XML like <content>...</content>.
 */
private fun extractToolResult(content: String, toolName: String): String? {
    val startMarker = "<tool_result name=\"$toolName\""
    val startIdx = content.indexOf(startMarker)
    if (startIdx < 0) return null
    val tagEnd = content.indexOf('>', startIdx)
    if (tagEnd < 0) return null
    val endMarker = "</tool_result>"
    val endIdx = content.indexOf(endMarker, tagEnd)
    if (endIdx < 0) return null
    var raw = content.substring(tagEnd + 1, endIdx).trim()

    // Strip <content>...</content> wrapper if present
    val contentStart = raw.indexOf("<content>")
    if (contentStart >= 0) {
        val contentEnd = raw.indexOf("</content>", contentStart)
        if (contentEnd >= 0) {
            raw = raw.substring(contentStart + "<content>".length, contentEnd).trim()
        }
    }

    // Strip <error>...</error> wrapper
    val errorStart = raw.indexOf("<error>")
    if (errorStart >= 0) {
        val errorEnd = raw.indexOf("</error>", errorStart)
        if (errorEnd >= 0) {
            raw = raw.substring(errorStart + "<error>".length, errorEnd).trim()
        }
    }

    // Strip StringResultData(value=...) wrapper from tool results
    val srdPrefix = "StringResultData(value="
    if (raw.startsWith(srdPrefix) && raw.endsWith(")")) {
        raw = raw.substring(srdPrefix.length, raw.length - 1).trim()
        // Handle nested quotes inside the value
        if (raw.startsWith("\"") && raw.endsWith("\"")) {
            raw = raw.substring(1, raw.length - 1)
        }
    }

    return raw
}

/**
 * Extracts the value of a JSON parameter named [paramName] from the tool call content.
 * The content looks like:
 *   🔧 Tool: delegate_subagent\nParameters: {"task_description":"Do X","parent_depth":1}
 */
private fun extractToolParam(content: String, paramName: String): String? {
    val paramsMarker = "Parameters: {"
    val paramsStart = content.indexOf(paramsMarker)
    if (paramsStart < 0) return null

    val afterColon = content.indexOf('{', paramsStart)
    if (afterColon < 0) return null

    // Find the closing brace of the top-level JSON object
    var depth = 0
    var foundOpen = false
    var closePos = -1
    for (i in afterColon until content.length) {
        when (content[i]) {
            '{' -> {
                depth++
                foundOpen = true
            }
            '}' -> {
                depth--
                if (foundOpen && depth == 0) {
                    closePos = i
                    break
                }
            }
        }
    }
    if (closePos < 0) return null

    val jsonStr = content.substring(afterColon, closePos + 1)

    // Simple JSON value extraction for the parameter
    val searchKey = "\"$paramName\""
    val keyIdx = jsonStr.indexOf(searchKey)
    if (keyIdx < 0) return null

    val colonIdx = jsonStr.indexOf(':', keyIdx + searchKey.length)
    if (colonIdx < 0) return null

    val valueStart = jsonStr.indexOf('"', colonIdx)
    if (valueStart < 0) return null

    // Find the closing quote, handling escaped quotes
    var valueEnd = -1
    var i = valueStart + 1
    while (i < jsonStr.length) {
        if (jsonStr[i] == '\\') {
            i += 2
            continue
        }
        if (jsonStr[i] == '"') {
            valueEnd = i
            break
        }
        i++
    }
    if (valueEnd < 0) return null

    return jsonStr.substring(valueStart + 1, valueEnd)
}
