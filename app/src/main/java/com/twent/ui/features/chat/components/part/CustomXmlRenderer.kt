package com.twent.ui.features.chat.components.part

import android.webkit.WebView
import android.webkit.WebSettings
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.twent.R
import com.twent.ui.common.animations.SimpleAnimatedVisibility
import com.twent.ui.common.markdown.DefaultXmlRenderer
import com.twent.ui.common.markdown.XmlContentRenderer
import com.twent.ui.common.rememberLocal
import com.twent.ui.features.agents.genui.GenUiRenderer
import com.twent.util.ChatMarkupRegex

class CustomXmlRenderer(
    private val showThinkingProcess: Boolean = true,
    private val showStatusTags: Boolean = true,
    private val enableDialogs: Boolean = true,  // newparameters：yesnoenablefeature，defaultenable
    private val fallback: XmlContentRenderer = DefaultXmlRenderer()
) : XmlContentRenderer {
    private val builtInTags =
            setOf("think", "thinking", "search", "tool", "status", "tool_result", "html", "mood", "font", "details", "detail", "genui")

    @Composable
    override fun RenderXmlContent(xmlContent: String, modifier: Modifier, textColor: Color) {
        val trimmedContent = xmlContent.trim()
        val tagName = extractTagName(trimmedContent)
        
        val accessibilityDesc = when (tagName) {
            "tool" -> stringResource(R.string.tool_call_block)
            "tool_result" -> stringResource(R.string.tool_result_block)
            "think", "thinking" -> stringResource(R.string.thinking_process_block)
            "search" -> stringResource(R.string.search_content_block)
            "status" -> stringResource(R.string.status_info_block)
            "html" -> stringResource(R.string.html_content_block)
            "mood" -> stringResource(R.string.mood_tag_block)
            "font" -> stringResource(R.string.xml_block)
            "details", "detail" -> stringResource(R.string.xml_block)
            "genui" -> stringResource(R.string.xml_block)
            else -> stringResource(R.string.tool_call_block)
        }
        
        if (tagName == "think" || tagName == "thinking") {
            Box(modifier = modifier) {
                RenderXmlContentInternal(trimmedContent, tagName, textColor)
            }
        } else {
            Box(modifier = modifier.semantics { contentDescription = accessibilityDesc }) {
                RenderXmlContentInternal(trimmedContent, tagName, textColor)
            }
        }
    }
    
    @Composable
    private fun RenderXmlContentInternal(trimmedContent: String, tagName: String?, textColor: Color) {

        if ((tagName == "think" || tagName == "thinking") && !showThinkingProcess) {
            return
        }

        if (tagName == "status") {
            val typeMatch = ChatMarkupRegex.typeAttr.find(trimmedContent)
            val statusType = typeMatch?.groupValues?.get(1)
            if (statusType in listOf("completion", "complete", "wait_for_user_need") && !showStatusTags) {
                return
            }
        }


        if (tagName == null) {
            fallback.RenderXmlContent(trimmedContent, Modifier, textColor)
            return
        }

        if (!isXmlFullyClosed(trimmedContent)) {
            if (tagName in builtInTags && tagName != "tool" && tagName != "think" && tagName != "thinking" && tagName != "search") {
                return
            } else if (!(tagName in builtInTags)) {
                fallback.RenderXmlContent(trimmedContent, Modifier, textColor)
                return
            }
        }

        when (tagName) {
            "think" -> renderThinkContent(trimmedContent, Modifier, textColor)
            "thinking" -> renderThinkContent(trimmedContent, Modifier, textColor)
            "search" -> renderSearchContent(trimmedContent, Modifier, textColor)
            "tool" -> renderToolRequest(trimmedContent, Modifier, textColor)
            "tool_result" -> renderToolResult(trimmedContent, Modifier, textColor)
            "status" -> renderStatus(trimmedContent, Modifier, textColor)
            "html" -> renderHtmlContent(trimmedContent, Modifier, textColor)
            "mood" -> renderMoodTag(trimmedContent, Modifier, textColor)
            "font" -> FontTagRenderer.Render(trimmedContent, Modifier, textColor)
            "details", "detail" -> DetailsTagRenderer.Render(trimmedContent, Modifier, textColor)
            "genui" -> renderGenUi(trimmedContent, Modifier, textColor)
            else -> fallback.RenderXmlContent(trimmedContent, Modifier, textColor)
        }
    }

    private fun extractTagName(content: String): String? {
        val openTagRegex = "<([a-zA-Z_][a-zA-Z0-9_]*)".toRegex()
        return openTagRegex.find(content)?.groupValues?.getOrNull(1)
    }

    private fun isXmlFullyClosed(content: String): Boolean {
        val tagName = extractTagName(content) ?: return false

        if (content.endsWith("/>")) {
            return true
        }

        val closeTag = "</$tagName>"
        return content.contains(closeTag)
    }

    private fun extractContentFromXml(content: String, tagName: String): String {
        val startTag = "<$tagName"
        val endTag = "</$tagName>"

        val startTagEnd = content.indexOf('>', content.indexOf(startTag)) + 1
        val endIndex = content.lastIndexOf(endTag)

        return if (startTagEnd > 0 && endIndex > startTagEnd) {
            content.substring(startTagEnd, endIndex).trim()
        } else {
            content
        }
    }

    private fun extractParamsFromTool(content: String): Map<String, String> {
        val params = mutableMapOf<String, String>()

        val matches = ChatMarkupRegex.toolParamPattern.findAll(content)

        for (match in matches) {
            val name = match.groupValues[1]
            val value = match.groupValues[2].trim()
            params[name] = value
        }

        return params
    }

    @Composable
    private fun renderSearchContent(content: String, modifier: Modifier, textColor: Color) {
        val startTag = "<search>"
        val endTag = "</search>"
        val startIndex = content.indexOf(startTag) + startTag.length

        val searchText =
                if (content.contains(endTag)) {
                    val endIndex = content.lastIndexOf(endTag)
                    content.substring(startIndex, endIndex).trim()
                } else {
                    content.substring(startIndex).trim()
                }

        var expanded by remember { mutableStateOf(false) }  // defaultcollapse

        Column(modifier = modifier.fillMaxWidth().padding(horizontal = 0.dp, vertical = 4.dp)) {
            Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        expanded = !expanded
                    },
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
            ) {
                val rotation by
                        animateFloatAsState(
                                targetValue = if (expanded) 90f else 0f,
                                animationSpec = tween(durationMillis = 300),
                                label = "arrowRotation"
                        )

                Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = if (expanded) stringResource(R.string.common_collapse) else stringResource(R.string.common_expand),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                        modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = rotation }
                )

                Spacer(modifier = Modifier.width(4.dp))

                Text(
                        text = stringResource(id = R.string.search_sources),  // needwantaddstring
                        style = MaterialTheme.typography.labelMedium,
                        color = textColor.copy(alpha = 0.7f)
                )
            }

            AnimatedVisibility(
                    visible = expanded,
                    enter = androidx.compose.animation.fadeIn(animationSpec = tween(200)),
                    exit = androidx.compose.animation.fadeOut(animationSpec = tween(200))
            ) {
                if (searchText.isNotBlank()) {
                    Box(
                            modifier =
                                    Modifier.fillMaxWidth()
                                            .padding(top = 4.dp, bottom = 8.dp, start = 24.dp)
                    ) {
                        com.twent.ui.common.displays.MarkdownTextComposable(
                                text = searchText,
                                textColor = textColor.copy(alpha = 0.8f),
                                modifier = Modifier
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun renderThinkContent(content: String, modifier: Modifier, textColor: Color) {
        val isThinkingTag = content.contains("<thinking")
        val startTag = if (isThinkingTag) "<thinking>" else "<think>"
        val endTag = if (isThinkingTag) "</thinking>" else "</think>"
        val startIndex = content.indexOf(startTag) + startTag.length

        val thinkText =
                if (content.contains(endTag)) {
                    val endIndex = content.lastIndexOf(endTag)
                    content.substring(startIndex, endIndex).trim()
                } else {
                    content.substring(startIndex).trim()
                }

        var expandThinkingProcess by rememberLocal(key = "expand_thinking_process_default", defaultValue = false)
        val isThinkingInProgress = !isXmlFullyClosed(content)

        var expanded by remember { mutableStateOf(false) }
        val scrollState = rememberScrollState()
        var autoScrollEnabled by remember { mutableStateOf(true) }
        var userHasInteractedWithScroll by remember { mutableStateOf(false) }
        var isProgrammaticScroll by remember { mutableStateOf(false) }

        val accessibilityDesc = stringResource(R.string.thinking_process_block)

        LaunchedEffect(isThinkingInProgress, expandThinkingProcess) {
            expanded = if (isThinkingInProgress) {
                expandThinkingProcess
            } else {
                false
            }
        }

        LaunchedEffect(expanded) {
            if (expanded) {
                autoScrollEnabled = true
                userHasInteractedWithScroll = false
            }
        }

        LaunchedEffect(expanded, scrollState.isScrollInProgress) {
            if (!expanded) return@LaunchedEffect

            if (scrollState.isScrollInProgress) {
                if (!isProgrammaticScroll) {
                    userHasInteractedWithScroll = true
                }
                return@LaunchedEffect
            }

            if (userHasInteractedWithScroll && !isProgrammaticScroll) {
                val threshold = 80
                val atBottom = scrollState.value >= (scrollState.maxValue - threshold)
                autoScrollEnabled = atBottom
            }
        }

        LaunchedEffect(expanded, thinkText) {
            if (expanded && autoScrollEnabled) {
                isProgrammaticScroll = true
                try {
                    withFrameNanos { }
                    scrollState.scrollTo(scrollState.maxValue)
                } finally {
                    isProgrammaticScroll = false
                }
            }
        }

        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(start = 0.dp, top = 0.dp, end = 0.dp, bottom = 2.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = if (expanded && thinkText.isNotBlank()) {
                        "$accessibilityDesc\n$thinkText"
                    } else {
                        accessibilityDesc
                    }
                }
        ) {
            Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        val newExpandedValue = !expanded
                        expanded = newExpandedValue
                        if (isThinkingInProgress) {
                            expandThinkingProcess = newExpandedValue
                        }
                    },
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically
            ) {
                val rotation by
                        animateFloatAsState(
                                targetValue = if (expanded) 90f else 0f,
                                animationSpec = tween(durationMillis = 300),
                                label = "arrowRotation"
                        )

                Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = if (expanded) stringResource(R.string.common_collapse) else stringResource(R.string.common_expand),
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                        modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = rotation }
                )

                Spacer(modifier = Modifier.width(4.dp))

                Text(
                        text = stringResource(id = R.string.thinking_process),
                        style = MaterialTheme.typography.labelMedium,
                        color = textColor.copy(alpha = 0.7f)
                )
            }

            AnimatedVisibility(
                    visible = expanded,
                    enter = androidx.compose.animation.fadeIn(animationSpec = tween(200)),
                    exit = androidx.compose.animation.fadeOut(animationSpec = tween(200))
            ) {
                if (thinkText.isNotBlank()) {
                    Box(
                            modifier =
                                    Modifier.fillMaxWidth()
                                            .padding(top = 2.dp, bottom = 4.dp, start = 24.dp)
                                            .heightIn(max = 300.dp)
                                            .verticalScroll(scrollState)
                    ) {
                        Text(
                                text = thinkText,
                                color = textColor.copy(alpha = 0.6f),
                                style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun renderToolRequest(content: String, modifier: Modifier, textColor: Color) {
        val nameRegex = "name=\"([^\"]+)\"".toRegex()
        val nameMatch = nameRegex.find(content)
        val toolName = nameMatch?.groupValues?.get(1) ?: "Unknown tool"

        val params = extractParamsFromTool(content)

        // buildparametersshowtext
        val paramText = extractContentFromXml(content, "tool").trim()
        val paramsText = params.entries.joinToString("\n") { (name, value) -> "$name: $value" }

        val contentLengthThreshold = 200
        val isLongContent = paramText.length > contentLengthThreshold

        val isClosed = isXmlFullyClosed(content)

        // specialprocess apply_file tool
        if (toolName == "apply_file") {
            if (isClosed) {
                CompactToolDisplay(
                    toolName = toolName,
                    params = paramText, // completeoriginalparameters
                    textColor = textColor,
                    modifier = modifier,
                    enableDialog = enableDialogs
                )
            } else {
                DetailedToolDisplay(
                    toolName = toolName,
                    params = paramText,
                    textColor = textColor,
                    modifier = modifier,
                    enableDialog = enableDialogs
                )
            }
        } else {
            if (isLongContent) {
                // usingdetailedtoolshowcomponent
                DetailedToolDisplay(
                        toolName = toolName,
                        params = paramText,
                        textColor = textColor,
                        modifier = modifier,
                        enableDialog = enableDialogs  // enablestate
                )
            } else {
                CompactToolDisplay(
                        toolName = toolName,
                        params = paramText, // originalXMLtext
                        textColor = textColor,
                        modifier = modifier,
                        enableDialog = enableDialogs  // enablestate
                )
            }
        }
    }

    @Composable
    private fun renderToolResult(content: String, _modifier: Modifier, _textColor: Color) {
        val clipboardManager = LocalClipboardManager.current

        val nameMatch = ChatMarkupRegex.nameAttr.find(content)
        val toolName = nameMatch?.groupValues?.get(1) ?: stringResource(R.string.unknown_tool)

        val statusMatch = ChatMarkupRegex.statusAttr.find(content)
        val status = statusMatch?.groupValues?.get(1) ?: "success"
        val isSuccess = status.toLowerCase() == "success"

        val contentMatch = ChatMarkupRegex.contentTag.find(content)
        val resultContent = contentMatch?.groupValues?.get(1)?.trim() ?: ""

        if (toolName == "apply_file" && isSuccess && resultContent.contains("<file-diff")) {
            val pathRegex = "<file-diff path=\"([^\"]+)\"".toRegex()
            val detailsRegex = "details=\"([^\"]+)\"".toRegex()
            val cdataRegex = "<!\\[CDATA\\[(.*?)\\]\\]>".toRegex(RegexOption.DOT_MATCHES_ALL)

            val path = pathRegex.find(resultContent)?.groupValues?.get(1) ?: ""
            val details = detailsRegex.find(resultContent)?.groupValues?.get(1) ?: ""
            val diffContent = cdataRegex.find(resultContent)?.groupValues?.get(1)?.trim() ?: ""

            // unescape XML characters
            val unescapedDiffContent = diffContent
                .replace("<", "<")
                .replace(">", ">")
                .replace("&", "&")

            FileDiffDisplay(diff = FileDiff(path, unescapedDiffContent, details))
        } else {
            val errorContent =
                    if (!isSuccess) {
                        val errorMatch = ChatMarkupRegex.errorTag.find(resultContent)
                        errorMatch?.groupValues?.get(1)?.trim() ?: resultContent
                    } else {
                        val fileDiffRegex = """<file-diff.*</file-diff>""".toRegex(RegexOption.DOT_MATCHES_ALL)
                        resultContent.replace(fileDiffRegex, "").trim()
                    }

            // usingToolResultDisplaycomponentshowresult
            ToolResultDisplay(
                    toolName = toolName,
                    result = if (isSuccess) errorContent else errorContent, // now errorContent contains the cleaned result for success case
                    isSuccess = isSuccess,
                    onCopyResult = {
                        val textToCopy = if (isSuccess) errorContent else errorContent
                        if (textToCopy.isNotBlank()) {
                            clipboardManager.setText(AnnotatedString(textToCopy))
                        }
                    },
                    enableDialog = enableDialogs  // enablestate
            )
        }
    }

    @Composable
    private fun renderStatus(content: String, modifier: Modifier, textColor: Color) {
        val typeMatch = ChatMarkupRegex.typeAttr.find(content)
        val statusType = typeMatch?.groupValues?.get(1) ?: "info"

        val statusContent =
                if (statusType !in listOf("completion", "complete", "wait_for_user_need")) {
                    extractContentFromXml(content, "status")
                } else {
                    "" // specialstatetypenotneedwantcontent
                }

        val bgColor =
                when (statusType) {
                    "completion", "complete" ->
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                    "wait_for_user_need" ->
                            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.3f)
                    "warning" -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)
                }

        val borderColor =
                when (statusType) {
                    "completion", "complete" -> MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                    "wait_for_user_need" -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.3f)
                    "warning" -> MaterialTheme.colorScheme.error.copy(alpha = 0.3f)
                    else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
                }

        val statusText =
                when (statusType) {
                    "completion", "complete" -> "✓ Task completed"
                    "wait_for_user_need" -> "✓ Ready for further assistance"
                    "warning" ->
                            if (statusContent.isNotBlank()) statusContent
                            else "Warning: AI made a mistake"
                    else -> statusContent
                }

        Card(
                modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = bgColor),
                border = BorderStroke(width = 1.dp, color = borderColor),
                shape = RoundedCornerShape(8.dp)
        ) {
            Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color =
                            when (statusType) {
                                "completion", "complete" -> MaterialTheme.colorScheme.primary
                                "wait_for_user_need" -> MaterialTheme.colorScheme.tertiary
                                "warning" -> MaterialTheme.colorScheme.error
                                else -> textColor
                            },
                    modifier = Modifier.padding(12.dp),
                    maxLines = if (statusType == "warning") 1 else Int.MAX_VALUE
            )
        }
    }

    @Composable
    private fun renderHtmlContent(content: String, modifier: Modifier, textColor: Color) {
        val htmlContent = extractContentFromXml(content, "html")
        
        val classRegex = "class=\"([^\"]+)\"".toRegex()
        val classMatch = classRegex.find(content)
        val className = classMatch?.groupValues?.get(1)
        
        val colorRegex = "color=\"([^\"]+)\"".toRegex()
        val colorMatch = colorRegex.find(content)
        val customColor = colorMatch?.groupValues?.get(1)
        
        if (htmlContent.isNotBlank()) {
            val context = LocalContext.current
            
            val styledHtml = applyBuiltInStyles(htmlContent, className, customColor, textColor)
            
            val fullHtml = buildFullHtmlDocument(styledHtml, textColor)
            
            AndroidView(
                modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.apply {
                            javaScriptEnabled = false
                            domStorageEnabled = false
                            loadWithOverviewMode = true
                            useWideViewPort = true
                            builtInZoomControls = false
                            displayZoomControls = false
                        }
                        setLayerType(WebView.LAYER_TYPE_SOFTWARE, null)
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    }
                },
                update = { webView ->
                    webView.loadDataWithBaseURL(null, fullHtml, "text/html", "UTF-8", null)
                },
                onRelease = { webView ->
                    webView.destroy()
                }
            )
        }
    }
    
    /**
     */
    private fun buildFullHtmlDocument(bodyContent: String, textColor: Color): String {
        val textColorHex = String.format("#%06X", 0xFFFFFF and textColor.toArgb())
        
        return """
            <!DOCTYPE html>
            <html>
            <head>
                <meta charset="UTF-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0, viewport-fit=cover">
                <meta name="theme-color" content="#ffffff" media="(prefers-color-scheme: light)">
                <meta name="theme-color" content="#1e1e1e" media="(prefers-color-scheme: dark)">
                <link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Material+Symbols+Rounded:opsz,wght,FILL,GRAD@20..48,100..700,0..1,-50..200" />
                <style>
                    * {
                        margin: 0;
                        padding: 0;
                        box-sizing: border-box;
                        -webkit-tap-highlight-color: transparent;
                    }
                    html, body { overscroll-behavior: none; touch-action: manipulation; }
                    html {
                        --safe-top: env(safe-area-inset-top, 0px);
                        --safe-bottom: env(safe-area-inset-bottom, 0px);
                        --safe-left: env(safe-area-inset-left, 0px);
                        --safe-right: env(safe-area-inset-right, 0px);
                    }
                    body {
                        font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, 'Helvetica Neue', Arial, sans-serif;
                        font-size: 13px;
                        line-height: 1.4;
                        color: $textColorHex;
                        padding: 0;
                        padding-top: var(--safe-top);
                        padding-bottom: var(--safe-bottom);
                        padding-left: var(--safe-left);
                        padding-right: var(--safe-right);
                        background: transparent;
                        overscroll-behavior: none;
                    }
                    .material-symbols-rounded {
                        font-family: 'Material Symbols Rounded';
                        font-weight: normal;
                        font-style: normal;
                        font-size: 20px;
                        display: inline-block;
                        line-height: 1;
                        text-transform: none;
                        letter-spacing: normal;
                        word-wrap: normal;
                        white-space: nowrap;
                        direction: ltr;
                        font-variation-settings: 'FILL' 1, 'wght' 400, 'GRAD' 0, 'opsz' 24;
                    }
                    h1, h2, h3, h4, h5, h6 {
                        margin: 2px 0 3px 0;
                        font-weight: 600;
                        line-height: 1.3;
                        color: inherit;
                    }
                    h1 { font-size: 15px; }
                    h2 { font-size: 14px; }
                    h3 { font-size: 13px; }
                    h4 { font-size: 13px; }
                    h5 { font-size: 12px; }
                    h6 { font-size: 12px; }
                    p {
                        margin: 2px 0;
                        font-size: 13px;
                    }
                    a {
                        color: #007AFF;
                        text-decoration: none;
                        touch-action: manipulation;
                        -webkit-user-select: none;
                        user-select: none;
                    }
                    @media (hover: hover) and (pointer: fine) {
                        a:hover { text-decoration: underline; }
                    }
                    @media (hover: none) {
                        a:hover { text-decoration: none; }
                    }
                    a:active { opacity: 0.7; }
                    /* prevent long-press text selection on cards */
                    div, span, p { -webkit-user-select: text; }
                    button, .chip, .badge { -webkit-user-select: none; user-select: none; touch-action: manipulation; }
                    /* carousel / scroll containers */
                    .horizontal-scroll, .carousel, [data-carousel] { touch-action: pan-y; overscroll-behavior: contain; }
                    /* inputs never zoom */
                    input, textarea, select { font-size: 16px; max-width: 100%; }
                    strong, b {
                        font-weight: 600;
                    }
                </style>
            </head>
            <body>
                $bodyContent
            </body>
            </html>
        """.trimIndent()
    }
    
    /**
     * 
     */
    private fun applyBuiltInStyles(htmlContent: String, className: String?, customColor: String?, textColor: Color): String {
        if (className == null) return htmlContent
        
        var processedContent = processInlineComponents(htmlContent)
        
        return when (className) {
            "status-card" -> applyStatusCardStyle(processedContent, customColor)
            "info-card" -> applyInfoCardStyle(processedContent, customColor)
            "warning-card" -> applyWarningCardStyle(processedContent, customColor)
            "success-card" -> applySuccessCardStyle(processedContent, customColor)
            "metric-grid" -> applyMetricGridStyle(processedContent)
            else -> processedContent
        }
    }
    
    /**
     * - <metric label="xxx" value="yyy" />
     * - <badge type="xxx">text</badge>
     * - <progress value="80" />
     */
    private fun processInlineComponents(content: String): String {
        var result = content
        
        // process <metric> tag
        result = processMetricTags(result)
        
        // process <badge> tag
        result = processBadgeTags(result)
        
        // process <progress> tag
        result = processProgressTags(result)
        
        return result
    }
    
    /** process <metric label="tag" value="value" icon="icon_name" color="#xxx" /> */
    private fun processMetricTags(content: String): String {
        val metricRegex = """<metric\s+label="([^"]+)"\s+value="([^"]+)"(?:\s+icon="([^"]+)")?(?:\s+color="([^"]+)")?\s*/>""".toRegex()
        return metricRegex.replace(content) { matchResult ->
            val label = matchResult.groupValues[1]
            val value = matchResult.groupValues[2]
            val iconName = matchResult.groupValues.getOrNull(3) ?: "analytics"
            val color = matchResult.groupValues.getOrNull(4) ?: "#007AFF"
            
            val rgb = hexToRgb(color)
            val bgGradient = "linear-gradient(135deg, rgba($rgb, 0.08) 0%, rgba($rgb, 0.04) 100%)"
            val borderColor = "rgba($rgb, 0.15)"
            
            """
            <div style="
                display: inline-flex;
                align-items: center;
                gap: 4px;
                margin: 0 4px 4px 0;
                padding: 4px 8px;
                background: $bgGradient;
                border-radius: 8px;
                border: 1px solid $borderColor;
                min-width: 60px;
                box-shadow: 0 1px 4px rgba(0, 0, 0, 0.04);">
                <span class="material-symbols-rounded" style="font-size: 14px; color: $color;">$iconName</span>
                <div style="display: flex; flex-direction: column; gap: 0;">
                    <div style="font-size: 8px; color: rgba(120, 120, 128, 0.65); font-weight: 500; letter-spacing: 0.2px; text-transform: uppercase;">$label</div>
                    <div style="font-size: 11px; font-weight: 600; color: inherit; letter-spacing: -0.1px; line-height: 1.1;">$value</div>
                </div>
            </div>
            """.trimIndent()
        }
    }
    
    private fun hexToRgb(hex: String): String {
        val cleanHex = hex.removePrefix("#")
        return try {
            val r = cleanHex.substring(0, 2).toInt(16)
            val g = cleanHex.substring(2, 4).toInt(16)
            val b = cleanHex.substring(4, 6).toInt(16)
            "$r, $g, $b"
        } catch (e: Exception) {
            "0, 122, 255"
        }
    }
    
    /** process <badge type="success|info|warning|error" icon="icon_name">text</badge> */
    private fun processBadgeTags(content: String): String {
        val badgeRegex = """<badge(?:\s+type="([^"]+)")?(?:\s+icon="([^"]+)")?>([^<]+)</badge>""".toRegex()
        return badgeRegex.replace(content) { matchResult ->
            val type = matchResult.groupValues.getOrNull(1) ?: "info"
            val iconName = matchResult.groupValues.getOrNull(2)
            val text = matchResult.groupValues[3]
            
            val (bgColor, textColor, borderColor) = when (type) {
                "success" -> Triple("rgba(52, 199, 89, 0.15)", "#34C759", "rgba(52, 199, 89, 0.3)")
                "warning" -> Triple("rgba(255, 159, 10, 0.15)", "#FF9F0A", "rgba(255, 159, 10, 0.3)")
                "error" -> Triple("rgba(255, 69, 58, 0.15)", "#FF453A", "rgba(255, 69, 58, 0.3)")
                else -> Triple("rgba(120, 120, 128, 0.12)", "rgba(120, 120, 128, 0.9)", "rgba(120, 120, 128, 0.25)")
            }
            
            val iconHtml = if (iconName != null) {
                """<span class="material-symbols-rounded" style="font-size: 11px; margin-right: 2px;">$iconName</span>"""
            } else ""
            
            """<span style="
                display: inline-flex;
                align-items: center;
                padding: 2px 6px;
                margin: 0 2px;
                background: $bgColor;
                color: $textColor;
                border: 1px solid $borderColor;
                border-radius: 5px;
                font-size: 10px;
                font-weight: 600;
                letter-spacing: 0.1px;
                box-shadow: 0 1px 2px rgba(0, 0, 0, 0.04);
                ">$iconHtml$text</span>"""
        }
    }
    
    private fun processProgressTags(content: String): String {
        val progressRegex = """<progress\s+value="([^"]+)"(?:\s+label="([^"]+)")?\s*/>""".toRegex()
        return progressRegex.replace(content) { matchResult ->
            val valueStr = matchResult.groupValues[1]
            val label = matchResult.groupValues.getOrNull(2) ?: ""
            val value = valueStr.toIntOrNull() ?: 0
            val clampedValue = value.coerceIn(0, 100)
            
            val barColor = when {
                clampedValue >= 80 -> "#34C759"
                clampedValue >= 50 -> "#007AFF"
                clampedValue >= 30 -> "#FF9F0A"
                else -> "#FF453A"
            }
            
            val labelHtml = if (label.isNotEmpty()) {
                """<div style="font-size: 8px; color: rgba(120, 120, 128, 0.65); margin-bottom: 2px; font-weight: 500;">$label</div>"""
            } else ""
            
            """
            <div style="margin: 3px 0;">
                $labelHtml
                <div style="
                    width: 100%;
                    height: 2px;
                    background-color: rgba(120, 120, 128, 0.1);
                    border-radius: 1px;
                    overflow: hidden;">
                    <div style="
                        width: ${clampedValue}%;
                        height: 100%;
                        background: $barColor;
                        border-radius: 1px;
                        transition: width 0.3s ease;"></div>
                </div>
                <div style="font-size: 8px; color: rgba(120, 120, 128, 0.55); margin-top: 1px; text-align: right; font-weight: 500;">$clampedValue%</div>
            </div>
            """.trimIndent()
        }
    }
    
    private fun applyStatusCardStyle(content: String, customColor: String? = null): String {
        val rgb = if (customColor != null) hexToRgb(customColor) else null
        
        val bgGradient = if (rgb != null) {
            "linear-gradient(135deg, rgba($rgb, 0.1) 0%, rgba($rgb, 0.08) 100%)"
        } else {
            "linear-gradient(135deg, rgba(0, 122, 255, 0.1) 0%, rgba(88, 86, 214, 0.08) 100%)"
        }
        
        val borderColor = if (rgb != null) {
            "rgba($rgb, 0.2)"
        } else {
            "rgba(0, 122, 255, 0.2)"
        }
        
        val shadowColor = if (rgb != null) {
            "0 2px 8px rgba($rgb, 0.06), 0 1px 3px rgba(0, 0, 0, 0.04)"
        } else {
            "0 2px 8px rgba(0, 122, 255, 0.06), 0 1px 3px rgba(0, 0, 0, 0.04)"
        }
        
        return """
            <div style="
                background: $bgGradient;
                padding: 10px 12px;
                border-radius: 12px;
                margin: 4px 0;
                border: 1px solid $borderColor;
                box-shadow: $shadowColor;
                backdrop-filter: blur(8px);">
                $content
            </div>
        """.trimIndent()
    }
    
    private fun applyInfoCardStyle(content: String, customColor: String? = null): String {
        val rgb = if (customColor != null) hexToRgb(customColor) else "120, 120, 128"
        
        return """
            <div style="
                background: linear-gradient(135deg, rgba($rgb, 0.1) 0%, rgba($rgb, 0.06) 100%);
                padding: 10px 12px;
                border-radius: 12px;
                margin: 4px 0;
                border: 1px solid rgba($rgb, 0.18);
                box-shadow: 0 2px 8px rgba($rgb, 0.05), 0 1px 3px rgba(0, 0, 0, 0.03);
                backdrop-filter: blur(8px);">
                $content
            </div>
        """.trimIndent()
    }
    
    private fun applyWarningCardStyle(content: String, customColor: String? = null): String {
        val rgb = if (customColor != null) hexToRgb(customColor) else "255, 159, 10"
        
        return """
            <div style="
                background: linear-gradient(135deg, rgba($rgb, 0.12) 0%, rgba($rgb, 0.08) 100%);
                padding: 10px 12px;
                border-radius: 12px;
                margin: 4px 0;
                border: 1px solid rgba($rgb, 0.25);
                box-shadow: 0 2px 8px rgba($rgb, 0.08), 0 1px 3px rgba(0, 0, 0, 0.04);
                backdrop-filter: blur(8px);">
                $content
            </div>
        """.trimIndent()
    }
    
    private fun applySuccessCardStyle(content: String, customColor: String? = null): String {
        val rgb = if (customColor != null) hexToRgb(customColor) else "52, 199, 89"
        
        return """
            <div style="
                background: linear-gradient(135deg, rgba($rgb, 0.12) 0%, rgba($rgb, 0.08) 100%);
                padding: 10px 12px;
                border-radius: 12px;
                margin: 4px 0;
                border: 1px solid rgba($rgb, 0.25);
                box-shadow: 0 2px 8px rgba($rgb, 0.08), 0 1px 3px rgba(0, 0, 0, 0.04);
                backdrop-filter: blur(8px);">
                $content
            </div>
        """.trimIndent()
    }
    
    private fun applyMetricGridStyle(content: String): String {
        return """
            <div style="
                display: flex;
                flex-wrap: wrap;
                gap: 0;
                margin: 0 -4px;">
                $content
            </div>
        """.trimIndent()
    }

    /** 
     * 
     * 
     */
    @Composable
    private fun renderMoodTag(_content: String, _modifier: Modifier, _textColor: Color) {
    }

    /**
     *
     * The block content is the raw GenUI Lang source. The parser handles
     * incomplete/streaming input gracefully (drops invalid lines). The
     * renderer re-parses on every recomposition; per-line cost is microseconds.
     */
    @Composable
    private fun renderGenUi(content: String, modifier: Modifier, _textColor: Color) {
        val startTag = "<genui>"
        val endTag = "</genui>"
        val startIndex = content.indexOf(startTag).let { if (it < 0) 0 else it + startTag.length }
        val endIndex = content.lastIndexOf(endTag).let { if (it < 0) content.length else it }
        val source = content.substring(startIndex, endIndex)
        val isStreaming = !isXmlFullyClosed(content)
        GenUiRenderer(source = source, isStreaming = isStreaming, modifier = modifier.fillMaxWidth())
    }
}
