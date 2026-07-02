package com.twent.ui.features.chat.components.part

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Web
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.twent.ui.theme.OrangePrimary
import com.twent.ui.theme.CyanPrimary
import com.twent.ui.theme.SteelPrimary
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.twent.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun CompactToolDisplay(
        toolName: String,
        params: String = "",
        textColor: Color,
        modifier: Modifier = Modifier,
        enableDialog: Boolean = true  // newparameters：yesnoenablefeature，defaultenable
) {
    val context = LocalContext.current
    var showDetailDialog by remember { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current
    val hasParams = params.isNotBlank()
    val semanticDescription = remember(toolName, params.length) {
        buildToolSemanticDescription(context, toolName, params)
    }

    if (showDetailDialog && hasParams && enableDialog) {
        ContentDetailDialog(
            title = "$toolName ${context.getString(R.string.tool_call_parameters)}",
            content = params,
            icon = getToolIcon(toolName),
            onDismiss = { showDetailDialog = false }
        )
    }

    Row(
            modifier =
                    modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(4.dp))
                            .clearAndSetSemantics {
                                contentDescription = semanticDescription
                            }
                            .clickable(enabled = hasParams && enableDialog) {
                                if (hasParams && enableDialog) showDetailDialog = true
                            }
                            .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
                imageVector = getToolIcon(toolName),
                contentDescription = context.getString(R.string.tool_call),
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                modifier = Modifier.size(16.dp)
        )

        Spacer(modifier = Modifier.width(8.dp))

        // toolname
        Text(
                text = toolName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.widthIn(min = 80.dp, max = 120.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
        )

        if (params.isNotBlank()) {
            val summary = remember(params.length) {
                val firstParamRegex = "<param.*?>([^<]*)<\\/param>".toRegex()
                val match = firstParamRegex.find(params)
                match?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
                    ?: params.replace("\n", " ").trim() // iforvaluefornull，showcleanupbackoriginalparameters
            }
            Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = textColor.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun DetailedToolDisplay(
        toolName: String,
        params: String = "",
        textColor: Color,
        modifier: Modifier = Modifier,
        enableDialog: Boolean = true  // newparameters：yesnoenablefeature，defaultenable
) {
    val context = LocalContext.current
    var showDetailDialog by remember { mutableStateOf(false) }
    val clipboardManager = LocalClipboardManager.current
    val hasParams = params.isNotBlank()
    val semanticDescription = remember(toolName, params.length) {
        buildToolSemanticDescription(context, toolName, params)
    }

    if (showDetailDialog && hasParams && enableDialog) {
        ContentDetailDialog(
            title = "$toolName ${context.getString(R.string.tool_call_parameters)}",
            content = params,
            icon = getToolIcon(toolName),
            onDismiss = { showDetailDialog = false }
        )
    }

    Card(
            modifier =
                    modifier.fillMaxWidth()
                            .padding(top = 4.dp)
                            .clearAndSetSemantics {
                                contentDescription = semanticDescription
                            }
                            .clickable(enabled = hasParams && enableDialog) {
                                if (hasParams && enableDialog) showDetailDialog = true
                            },
            colors =
                    CardDefaults.cardColors(
                            containerColor =
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)
                    ),
            border =
                    BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                    ),
            shape = RoundedCornerShape(8.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                        imageVector = getToolIcon(toolName),
                        contentDescription = context.getString(R.string.tool_call),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                        modifier = Modifier.size(16.dp)
                )

                Spacer(modifier = Modifier.width(8.dp))

                // toolname
                Text(
                        text = toolName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                )

                if (hasParams) {
                    val lineCount = remember(params.length) { params.lines().size }
                    Text(
                            text = "$lineCount ${context.getString(R.string.lines_count)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (params.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))

                val lines = remember(params.length) {
                    params.lines().map { line ->
                        normalizeIndentForDisplay(unescapeXmlForDisplay(line))
                    }
                }

                val listState = rememberLazyListState()

                LaunchedEffect(lines.size) {
                    if (lines.isNotEmpty()) listState.animateScrollToItem(lines.lastIndex)
                }

                Box(
                        modifier =
                                Modifier.fillMaxWidth()
                                        .heightIn(min = 10.dp, max = 200.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                                MaterialTheme.colorScheme.surfaceVariant.copy(
                                                        alpha = 0.5f
                                                )
                                        )
                ) {
                    CodeContentWithLineNumbers(
                            lines = lines,
                            textColor = textColor,
                            listState = listState,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun CodeContentWithLineNumbers(
    lines: List<String>,
    textColor: Color,
    listState: LazyListState,
    modifier: Modifier = Modifier
) {
    LazyColumn(modifier = modifier, state = listState) {
        itemsIndexed(items = lines, key = { index, _ -> index }) { index, line ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Box(
                        modifier = Modifier.width(40.dp).padding(end = 8.dp),
                        contentAlignment = Alignment.CenterEnd
                ) {
                    Text(
                            text = "${index + 1}",
                            style =
                                    MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp
                                    ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                }

                Box(modifier = Modifier.weight(1f)) {
                    val lineLengthLimit = 300
                    val isXmlTagLine = remember(line) {
                        val t = line.trimStart()
                        if (!t.startsWith("<") || !t.contains(">")) {
                            false
                        } else {
                            val second = t.getOrNull(1)
                            val idx = if (second == '/') 2 else 1
                            t.getOrNull(idx)?.isLetter() == true
                        }
                    }

                    if (isXmlTagLine && line.length < lineLengthLimit) {
                        FormattedXmlText(
                                text = line,
                                textColor = textColor.copy(alpha = 0.8f),
                                modifier = Modifier.padding(vertical = 2.dp)
                        )
                    } else {
                        Text(
                                text = line,
                                style =
                                        MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp
                                        ),
                                color = textColor.copy(alpha = 0.8f),
                                softWrap = true
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun FormattedXmlText(text: String, textColor: Color, modifier: Modifier = Modifier) {
    var formattedText by remember(text) { mutableStateOf<AnnotatedString?>(null) }
    
    LaunchedEffect(text) {
        val result = withContext(Dispatchers.Default) {
            buildAnnotatedString {
                val displayText = text.trimEnd()
                val leadingWhitespace = displayText.takeWhile { it == ' ' || it == '\t' }
                val contentText = displayText.drop(leadingWhitespace.length)

                if (leadingWhitespace.isNotEmpty()) {
                    append(leadingWhitespace)
                }

                when {
                    // XMLtag
                    contentText.startsWith("<") && contentText.contains(">") -> {
                        var inTag = false
                        var inAttr = false

                        for (i in contentText.indices) {
                            val char = contentText[i]
                            when {
                                char == '<' -> {
                                    inTag = true
                                    withStyle(SpanStyle(color = Color(0xFF9C27B0))) { // purple
                                        append(char)
                                    }
                                }
                                char == '>' -> {
                                    inTag = false
                                    withStyle(SpanStyle(color = Color(0xFF9C27B0))) { // purple
                                        append(char)
                                    }
                                }
                                char == '=' -> {
                                    inAttr = true
                                    withStyle(SpanStyle(color = Color(0xFF757575))) { // gray
                                        append(char)
                                    }
                                }
                                char == '"' -> {
                                    if (inAttr) {
                                        withStyle(SpanStyle(color = Color(0xFF4CAF50))) { // green
                                            append(char)
                                        }
                                    } else {
                                        append(char)
                                    }
                                    inAttr = !inAttr
                                }
                                inTag && char.isLetterOrDigit() -> {
                                    withStyle(SpanStyle(color = CyanPrimary)) { // blue
                                        append(char)
                                    }
                                }
                                inAttr -> {
                                    withStyle(SpanStyle(color = Color(0xFF4CAF50))) { // green
                                        append(char)
                                    }
                                }
                                else -> {
                                    append(char)
                                }
                            }
                        }
                    }
                    // normaltext
                    else -> {
                        append(contentText)
                    }
                }
            }
        }
        formattedText = result
    }

    Text(
            text = formattedText ?: AnnotatedString(text.trimEnd()),
            style =
                    MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = textColor
                    ),
            softWrap = true,
            modifier = modifier
    )
}

private fun unescapeXmlForDisplay(input: String): String {
    var result = input

    if (result.startsWith("<![CDATA[") && result.endsWith("]]>") ) {
        result = result.substring(9, result.length - 3)
    }

    if (result.endsWith("]]>") ) {
        result = result.substring(0, result.length - 3)
    }

    if (result.startsWith("<![CDATA[") ) {
        result = result.substring(9)
    }

    return result.replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
}

private fun normalizeIndentForDisplay(line: String): String {
    if (line.isEmpty()) return line

    var i = 0
    var levels = 0
    var spaces = 0
    while (i < line.length) {
        when (val ch = line[i]) {
            '\t' -> {
                if (spaces > 0) {
                    levels++
                    spaces = 0
                }
                levels++
                i++
            }
            ' ' -> {
                spaces++
                if (spaces == 4) {
                    levels++
                    spaces = 0
                }
                i++
            }
            else -> break
        }
    }

    if (spaces > 0) {
        levels++
    }

    if (levels == 0) return line
    return " ".repeat(levels) + line.substring(i)
}

private fun buildToolSemanticDescription(context: android.content.Context, toolName: String, params: String): String {
    val toolLabel = context.getString(R.string.tool_call)
    if (params.isBlank()) {
        return "$toolLabel: $toolName"
    }
    val paramsLabel = context.getString(R.string.tool_call_parameters)
    val preview = buildParamsHeadPreview(params)
    return "$toolLabel: $toolName, $paramsLabel: $preview"
}

private fun buildParamsHeadPreview(params: String, maxChars: Int = 120): String {
    val firstParamRegex = "<param.*?>([^<]*)<\\/param>".toRegex()
    val matched = firstParamRegex.find(params)?.groupValues?.get(1)?.trim()
    val cleaned = (matched?.takeIf { it.isNotEmpty() } ?: params)
        .replace("\n", " ")
        .trim()
    return if (cleaned.length <= maxChars) cleaned else cleaned.take(maxChars) + "..."
}


private fun getToolIcon(toolName: String): ImageVector {
    return when {
        // filetool
        toolName.contains("file") || toolName.contains("read") || toolName.contains("write") ->
                Icons.Default.FileOpen

        toolName.contains("search") || toolName.contains("find") || toolName.contains("query") ->
                Icons.Default.Search

        toolName.contains("terminal") ||
                toolName.contains("exec") ||
                toolName.contains("command") ||
                toolName.contains("shell") -> Icons.Default.Terminal

        // codetool
        toolName.contains("code") || toolName.contains("ffmpeg") -> Icons.Default.Code

        toolName.contains("http") || toolName.contains("web") || toolName.contains("visit") ->
                Icons.Default.Web

        else -> Icons.AutoMirrored.Filled.ArrowForward
    }
}
