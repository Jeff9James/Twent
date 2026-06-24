package com.ai.assistance.operit.ui.features.chat.components.style.cursor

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.data.model.ChatMessage

/**
 * A collapsible Card that appears below an AI message when it contains a
 * [delegate_subagent] tool call. When collapsed, only the header ("🤖 Subagent")
 * and the task description are visible. When expanded, the full subagent response
 * content is shown, including tool calls and results made by the subagent.
 *
 * This keeps the main chat clean — subagent internals are one click away.
 *
 * Detects:
 *   <tool name="delegate_subagent">🔧 Tool: delegate_subagent\nParameters: {"task_description":"...",...}</tool>
 *   <tool_result name="delegate_subagent" status="...">...</tool_result>
 */
@Composable
fun SubagentCard(
    message: ChatMessage,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val result = remember(message.content, message.timestamp) {
        extractSubagentInfo(message.content)
    } ?: return

    var expanded by remember { mutableStateOf(false) }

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
            Icon(
                imageVector = Icons.Default.SmartToy,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Subagent",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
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

                // Tool call line
                if (result.toolCallDescription.isNotBlank()) {
                    Text(
                        text = result.toolCallDescription,
                        style = MaterialTheme.typography.bodySmall,
                        color = textColor.copy(alpha = 0.5f),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }

                // Tool result as the main body
                if (result.toolResultContent.isNotBlank()) {
                    Text(
                        text = result.toolResultContent,
                        style = MaterialTheme.typography.bodySmall,
                        color = textColor,
                    )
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
