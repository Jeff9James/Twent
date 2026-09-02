package com.twent.ui.common.markdown

import com.twent.util.AppLogger
import android.view.MotionEvent
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.twent.R
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "CodeBlock"

private enum class CodeBlockPreviewType {
    MERMAID,
    HTML
}

/**
 *
 * 8. Mermaidchartsupport
 */
@Composable
fun EnhancedCodeBlock(code: String, language: String = "", modifier: Modifier = Modifier) {
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var showCopiedToast by remember { mutableStateOf(false) }
    var autoWrapEnabled by remember { mutableStateOf(true) }

    val isMermaid = language.equals("mermaid", ignoreCase = true)

    val isHtml = language.equals("html", ignoreCase = true) || language.equals("htm", ignoreCase = true)

    var showRenderedMermaid by remember { mutableStateOf(false) }

    var showRenderedHtml by remember { mutableStateOf(false) }

    var showFullscreenPreview by remember { mutableStateOf(false) }
    var fullscreenPreviewType by remember { mutableStateOf<CodeBlockPreviewType?>(null) }

    val configuration = LocalConfiguration.current
    val maxScrollableHeight = remember(configuration.screenHeightDp) {
        (configuration.screenHeightDp.dp * 0.65f).coerceIn(320.dp, 720.dp)
    }

    val verticalScrollState = rememberScrollState()
    var autoScrollEnabled by remember { mutableStateOf(true) }
    var userHasInteractedWithScroll by remember { mutableStateOf(false) }
    var isProgrammaticScroll by remember { mutableStateOf(false) }

    val isPreviewMode = (isMermaid && showRenderedMermaid) || (isHtml && showRenderedHtml)
    val isShowingCode = !isPreviewMode

    LaunchedEffect(verticalScrollState.isScrollInProgress) {
        if (!isShowingCode) return@LaunchedEffect
        if (verticalScrollState.isScrollInProgress) {
            if (!isProgrammaticScroll) {
                userHasInteractedWithScroll = true
            }
            return@LaunchedEffect
        }

        if (userHasInteractedWithScroll && !isProgrammaticScroll) {
            val threshold = 80
            val atBottom = verticalScrollState.value >= (verticalScrollState.maxValue - threshold)
            autoScrollEnabled = atBottom
        }
    }

    LaunchedEffect(code) {
        if (!isShowingCode) return@LaunchedEffect
        if (autoScrollEnabled) {
            isProgrammaticScroll = true
            try {
                withFrameNanos { }
                verticalScrollState.scrollTo(verticalScrollState.maxValue)
            } finally {
                isProgrammaticScroll = false
            }
        }
    }

    // processcopyevent
    val handleCopy: () -> Unit = {
        clipboardManager.setText(AnnotatedString(code))
        scope.launch {
            showCopiedToast = true
            delay(1500)
            showCopiedToast = false
        }
    }

    val handleToggleMermaid: () -> Unit = { showRenderedMermaid = !showRenderedMermaid }

    val handleToggleHtml: () -> Unit = { showRenderedHtml = !showRenderedHtml }

    val codeBlockBackground = Color(0xFF1E1E1E) // VS Code dark
    val toolbarBackground = Color(0xFF252526) // bright

    val codeLines = remember(code) { code.lines() }

    val lineCache = remember { mutableMapOf<String, AnnotatedString>() }

    val density = LocalDensity.current
    val codeLineHeightsPx = remember(code) { mutableStateMapOf<Int, Int>() }
    val defaultCodeLineHeightDp = with(density) { 16.sp.toDp() }

    val accessibilityDesc = if (language.isNotEmpty()) {
        "$language ${stringResource(R.string.code_block)}"
    } else {
        stringResource(R.string.code_block)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .semantics { contentDescription = accessibilityDesc },
        color = codeBlockBackground,
        shape = RoundedCornerShape(4.dp)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(toolbarBackground)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (language.isNotEmpty()) {
                    Text(
                        text = language,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFAAAAAA),
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isMermaid) {
                        IconButton(onClick = handleToggleMermaid, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription =
                                    if (showRenderedMermaid) stringResource(R.string.common_show_code) else stringResource(R.string.common_render_mermaid),
                                tint =
                                    if (showRenderedMermaid)
                                        MaterialTheme.colorScheme.primary
                                    else Color(0xFFAAAAAA),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    if (isHtml) {
                        IconButton(onClick = handleToggleHtml, modifier = Modifier.size(28.dp)) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = if (showRenderedHtml) stringResource(R.string.common_show_code) else stringResource(R.string.common_preview_html),
                                tint =
                                    if (showRenderedHtml)
                                        MaterialTheme.colorScheme.primary
                                    else Color(0xFFAAAAAA),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    if (isPreviewMode) {
                        IconButton(
                            onClick = {
                                fullscreenPreviewType =
                                    when {
                                        isMermaid && showRenderedMermaid -> CodeBlockPreviewType.MERMAID
                                        isHtml && showRenderedHtml -> CodeBlockPreviewType.HTML
                                        else -> null
                                    }
                                if (fullscreenPreviewType != null) {
                                    showFullscreenPreview = true
                                }
                            },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Fullscreen,
                                contentDescription = stringResource(R.string.common_fullscreen_preview),
                                tint = Color(0xFFAAAAAA),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = { autoWrapEnabled = !autoWrapEnabled },
                        modifier = Modifier.size(28.dp),
                        enabled = !isPreviewMode
                    ) {
                        Icon(
                            imageVector = Icons.Default.SwapHoriz,
                            contentDescription = if (autoWrapEnabled) stringResource(R.string.common_disable_autowrap) else stringResource(R.string.common_enable_autowrap),
                            tint = if (!autoWrapEnabled) MaterialTheme.colorScheme.primary else Color(
                                0xFFAAAAAA
                            ),
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    IconButton(onClick = handleCopy, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = stringResource(R.string.common_copy_code),
                            tint = Color(0xFFAAAAAA),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // codecontent
            if (isMermaid && showRenderedMermaid) {
                MermaidRenderer(code = code, modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp))
            } else if (isHtml && showRenderedHtml) {
                HtmlPreviewRenderer(
                    code = code,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                )
            } else {
                // showcode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .heightIn(max = maxScrollableHeight)
                        .verticalScroll(verticalScrollState)
                ) {
                    val digits = codeLines.size.toString().length.coerceAtLeast(2) // missing2wide

                    Column(
                        modifier =
                            Modifier
                                .background(Color(0xFF252526))
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        codeLines.forEachIndexed { index, _ ->
                            val codeLineHeightDp =
                                codeLineHeightsPx[index]?.let { with(density) { it.toDp() } }
                                    ?: defaultCodeLineHeightDp

                            Box(
                                modifier = Modifier.height(codeLineHeightDp),
                                contentAlignment = Alignment.TopEnd
                            ) {
                                Text(
                                    text = (index + 1).toString().padStart(digits),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    color = Color(0xFF6A737D),
                                    modifier = Modifier.padding(end = 4.dp)
                                )
                            }

                            if (index < codeLines.size - 1) {
                                Spacer(modifier = Modifier.height(4.dp))
                            }
                        }
                    }

                    val horizontalScrollState = rememberScrollState()
                    Box(
                        modifier = Modifier.weight(1f)
                    ) {
                        val content: @Composable () -> Unit = {
                            Column(
                                modifier = Modifier
                                    .padding(end = 8.dp, top = 8.dp)
                                    .then(
                                        if (autoWrapEnabled) {
                                            Modifier
                                        } else {
                                            Modifier.wrapContentWidth(unbounded = true)
                                        }
                                    )
                            ) {
                                codeLines.forEachIndexed { index, line ->
                                    val lineHash = line.hashCode()
                                    val lineKey = "$index:$lineHash"

                                    key(lineKey) {
                                        if (index > 0) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                        }

                                        val lineModifier =
                                            (if (autoWrapEnabled) {
                                                Modifier.fillMaxWidth()
                                            } else {
                                                Modifier.wrapContentWidth(unbounded = true)
                                            })
                                                .onSizeChanged { size ->
                                                    val old = codeLineHeightsPx[index]
                                                    if (old == null || old != size.height) {
                                                        codeLineHeightsPx[index] = size.height
                                                    }
                                                }

                                        CachedCodeLine(
                                            line = line,
                                            language = language,
                                            index = index,
                                            lineCache = lineCache,
                                            autoWrapEnabled = autoWrapEnabled,
                                            modifier = lineModifier
                                        )
                                    }
                                }
                            }
                        }

                        if (autoWrapEnabled) {
                            content()
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(horizontalScrollState)
                            ) {
                                content()
                            }
                        }
                    }
                }

                if (showCopiedToast) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.End)
                            .padding(4.dp),
                        color = Color(0xFF0366D6), // GitHub blue
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.common_copied),
                            color = Color.White,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }

    if (showFullscreenPreview) {
        Dialog(
            onDismissRequest = {
                showFullscreenPreview = false
            },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
                Box(modifier = Modifier.fillMaxSize()) {
                    when (fullscreenPreviewType) {
                        CodeBlockPreviewType.MERMAID -> MermaidRenderer(code = code, modifier = Modifier.fillMaxSize())
                        CodeBlockPreviewType.HTML -> HtmlPreviewRenderer(code = code, modifier = Modifier.fillMaxSize())
                        null -> Unit
                    }

                    IconButton(
                        onClick = { showFullscreenPreview = false },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.common_exit_fullscreen),
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MermaidRenderer(code: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current

    // createHTMLtemplate
    val htmlContent =
        remember(code) {
            """
        <!DOCTYPE html>
        <html>
        <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0, viewport-fit=cover">
            <meta name="theme-color" content="#1E1E1E">
            <title>Mermaid Diagram</title>
            <script src="https://cdn.jsdelivr.net/npm/mermaid@10.6.1/dist/mermaid.min.js"></script>
            <style>
                * { -webkit-tap-highlight-color: transparent; box-sizing: border-box; }
                html, body { overscroll-behavior: none; }
                html { --safe-top: env(safe-area-inset-top, 0px); --safe-bottom: env(safe-area-inset-bottom, 0px); }
                body { 
                    background-color: #1E1E1E; 
                    margin: 0; 
                    padding: 16px;
                    padding-top: calc(16px + var(--safe-top));
                    padding-bottom: calc(16px + var(--safe-bottom));
                    touch-action: pan-x pan-y;
                    overflow: auto;
                    -webkit-overflow-scrolling: touch;
                    height: 100vh;
                    height: 100dvh;
                }
                #diagram-wrapper {
                    display: block;
                    margin: 0 auto;
                    touch-action: pan-x pan-y;
                    overscroll-behavior: contain;
                }
                #diagram { 
                    display: inline-block;
                    touch-action: manipulation;
                }
                .mermaid { 
                    font-family: 'Courier New', Courier, monospace;
                    font-size: 14px;
                }
                
                .zoom-controls {
                    position: fixed;
                    bottom: calc(10px + var(--safe-bottom));
                    right: 10px;
                    display: flex;
                    flex-direction: column;
                    background-color: rgba(30, 30, 30, 0.7);
                    border-radius: 4px;
                    padding: 4px;
                }
                .zoom-btn {
                    background: #383838;
                    color: #AAA;
                    border: none;
                    width: 28px;
                    height: 28px;
                    margin: 2px;
                    font-size: 18px;
                    border-radius: 3px;
                    cursor: pointer;
                    display: flex;
                    align-items: center;
                    justify-content: center;
                    touch-action: manipulation;
                    -webkit-user-select: none;
                    user-select: none;
                }
                @media (hover: hover) and (pointer: fine) {
                    .zoom-btn:hover {
                        background: #505050;
                        color: #FFF;
                    }
                }
                .zoom-btn:active { background: #505050; color: #FFF; opacity: 0.9; }
            </style>
        </head>
        <body>
            <div id="diagram-wrapper">
                <div id="diagram">
                    <pre class="mermaid">
                        ${code.trim()}
                    </pre>
                </div>
            </div>
            <div class="zoom-controls">
                <button class="zoom-btn" onclick="zoomIn()">+</button>
                <button class="zoom-btn" onclick="zoomOut()">-</button>
                <button class="zoom-btn" onclick="resetZoom()">↺</button>
            </div>
            <script>
                mermaid.initialize({
                    startOnLoad: true,
                    theme: 'dark',
                    securityLevel: 'loose',
                    flowchart: { htmlLabels: true }
                });
                
                let scale = 1.0;
                const wrapper = document.getElementById('diagram-wrapper');
                const diagram = document.getElementById('diagram');
                const scroller = document.scrollingElement || document.documentElement;
                let baseWidth = 0;
                let baseHeight = 0;
                
                function zoomIn() {
                    scale = Math.min(scale + 0.2, 3.0);
                    applyZoom();
                }
                
                function zoomOut() {
                    scale = Math.max(scale - 0.2, 0.5);
                    applyZoom();
                }
                
                function resetZoom() {
                    scale = 1.0;
                    applyZoom();
                }
                
                function applyZoom() {
                    if (!baseWidth || !baseHeight) {
                        baseWidth = diagram.scrollWidth || diagram.getBoundingClientRect().width;
                        baseHeight = diagram.scrollHeight || diagram.getBoundingClientRect().height;
                    }
                    wrapper.style.width = (baseWidth * scale) + 'px';
                    wrapper.style.height = (baseHeight * scale) + 'px';
                    diagram.style.transform = 'scale(' + scale + ')';
                    diagram.style.transformOrigin = '0 0';
                }

                function captureBaseSize() {
                    baseWidth = 0;
                    baseHeight = 0;
                    wrapper.style.width = '';
                    wrapper.style.height = '';
                    diagram.style.transform = '';
                    diagram.style.transformOrigin = '';

                    let tries = 0;
                    function tick() {
                        const w = diagram.scrollWidth;
                        const h = diagram.scrollHeight;
                        if (w > 0 && h > 0) {
                            baseWidth = w;
                            baseHeight = h;
                            applyZoom();
                            return;
                        }
                        tries++;
                        if (tries < 60) {
                            requestAnimationFrame(tick);
                        } else {
                            baseWidth = diagram.getBoundingClientRect().width;
                            baseHeight = diagram.getBoundingClientRect().height;
                            applyZoom();
                        }
                    }
                    requestAnimationFrame(tick);
                }

                window.addEventListener('load', function() {
                    setTimeout(captureBaseSize, 0);
                });
                
                let isDragging = false;
                let startX, startY, scrollLeft, scrollTop;
                
                document.addEventListener('mousedown', function(e) {
                    if (e.target.closest('.zoom-controls')) return;
                    
                    isDragging = true;
                    startX = e.clientX;
                    startY = e.clientY;
                    scrollLeft = scroller.scrollLeft;
                    scrollTop = scroller.scrollTop;
                });
                
                document.addEventListener('mousemove', function(e) {
                    if (!isDragging) return;
                    e.preventDefault();
                    
                    const x = e.clientX;
                    const y = e.clientY;
                    const moveX = (x - startX);
                    const moveY = (y - startY);
                    
                    scroller.scrollTo(scrollLeft - moveX, scrollTop - moveY);
                });
                
                document.addEventListener('mouseup', function() {
                    isDragging = false;
                });
                
                document.addEventListener('touchstart', function(e) {
                    if (e.target.closest('.zoom-controls')) return;
                    if (e.touches.length === 1) {
                        isDragging = true;
                        startX = e.touches[0].clientX;
                        startY = e.touches[0].clientY;
                        scrollLeft = scroller.scrollLeft;
                        scrollTop = scroller.scrollTop;
                    }
                }, {passive: false});
                
                document.addEventListener('touchmove', function(e) {
                    if (!isDragging) return;
                    
                    if (e.touches.length === 1) {
                        const x = e.touches[0].clientX;
                        const y = e.touches[0].clientY;
                        const moveX = (x - startX);
                        const moveY = (y - startY);
                        
                        scroller.scrollTo(scrollLeft - moveX, scrollTop - moveY);
                    }
                }, {passive: false});
                
                document.addEventListener('touchend', function() {
                    isDragging = false;
                });
                
                let initialDistance = 0;
                let initialScale = 1.0;
                
                document.addEventListener('touchstart', function(e) {
                    if (e.touches.length === 2) {
                        initialDistance = Math.hypot(
                            e.touches[0].pageX - e.touches[1].pageX,
                            e.touches[0].pageY - e.touches[1].pageY
                        );
                        initialScale = scale;
                    }
                }, {passive: false});
                
                document.addEventListener('touchmove', function(e) {
                    if (e.touches.length === 2) {
                        e.preventDefault(); // default
                        
                        const distance = Math.hypot(
                            e.touches[0].pageX - e.touches[1].pageX,
                            e.touches[0].pageY - e.touches[1].pageY
                        );
                        
                        const delta = distance / initialDistance;
                        scale = Math.min(Math.max(initialScale * delta, 0.5), 3.0);
                        applyZoom();
                    }
                }, {passive: false});
            </script>
        </body>
        </html>
        """.trimIndent()
        }

    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true // DOMstorage
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true

            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.displayZoomControls = false

            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW

            webViewClient =
                object : android.webkit.WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: android.webkit.WebView,
                        url: String
                    ): Boolean {
                        return true
                    }

                    override fun onPageFinished(view: android.webkit.WebView, url: String) {
                        super.onPageFinished(view, url)
                        view.evaluateJavascript(
                            """
                        document.body.style.webkitUserSelect = 'none';
                        document.body.style.userSelect = 'none';
                    """.trimIndent(),
                            null
                        )
                    }
                }

            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> v.parent.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.parent.requestDisallowInterceptTouchEvent(false)
                }
                false
            }

            setBackgroundColor(android.graphics.Color.parseColor("#1E1E1E"))
        }
    }

    DisposableEffect(webView) {
        onDispose {
            try {
                webView.stopLoading()
                webView.loadUrl("about:blank")
                webView.clearHistory()
                webView.removeAllViews()
                webView.destroy()
            } catch (_: Throwable) {
            }
        }
    }

    LaunchedEffect(htmlContent) {
        webView.loadDataWithBaseURL(
            "https://mermaid.js.org/",
            htmlContent,
            "text/html",
            "UTF-8",
            null
        )
    }

    val nestedScrollInterop = rememberNestedScrollInteropConnection()
    AndroidView(
        factory = { webView },
        modifier = modifier.nestedScroll(nestedScrollInterop)
    )
}

@Composable
fun HtmlPreviewRenderer(code: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current

    val htmlContent = remember(code) { code.trim() }

    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = false
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true

            webViewClient =
                object : android.webkit.WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: android.webkit.WebView,
                        url: String
                    ): Boolean {
                        return true
                    }
                }

            setBackgroundColor(android.graphics.Color.WHITE)

            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> v.parent.requestDisallowInterceptTouchEvent(true)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.parent.requestDisallowInterceptTouchEvent(false)
                }
                false
            }
        }
    }

    DisposableEffect(webView) {
        onDispose {
            try {
                webView.stopLoading()
                webView.loadUrl("about:blank")
                webView.clearHistory()
                webView.removeAllViews()
                webView.destroy()
            } catch (_: Throwable) {
            }
        }
    }

    LaunchedEffect(htmlContent) {
        webView.loadDataWithBaseURL(
            null,
            htmlContent,
            "text/html",
            "UTF-8",
            null
        )
    }

    val nestedScrollInterop = rememberNestedScrollInteropConnection()
    AndroidView(
        factory = { webView },
        modifier = modifier.nestedScroll(nestedScrollInterop)
    )
}

@Composable
private fun CachedCodeLine(
    line: String,
    language: String,
    index: Int,
    lineCache: MutableMap<String, AnnotatedString>,
    autoWrapEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val cacheKey = "$language:$line"

    val highlightedLine =
        if (lineCache.containsKey(cacheKey)) {
            lineCache[cacheKey]!!
        } else {
            val lineStart = if (line.length > 15) line.substring(0, 15) + "..." else line
            val result = highlightSyntaxLine(line, language)
            lineCache[cacheKey] = result
            result
        }

    Text(
        text = highlightedLine,
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = Color.White,
        maxLines = if (autoWrapEnabled) Int.MAX_VALUE else 1,
        softWrap = autoWrapEnabled,
        overflow = TextOverflow.Clip,
        modifier = modifier
    )
}

private fun highlightSyntaxLine(line: String, language: String): AnnotatedString {
    val keywordColor = Color(0xFF569CD6) // blue - offkey
    val stringColor = Color(0xFFCE9178) // orangered - string
    val commentColor = Color(0xFF6A9955) // green - 
    val numberColor = Color(0xFFB5CEA8) // green - 
    val typeColor = Color(0xFF4EC9B0) //  - type
    val functionColor = Color(0xFFDCDCAA) // yellow - function
    val textColor = Color(0xFFD4D4D4) // shallowgray - normaltext

    return buildAnnotatedString {
        when (language.lowercase()) {
            "kotlin", "java", "swift", "typescript", "javascript", "dart" -> {
                val keywords =
                    setOf(
                        "fun",
                        "val",
                        "var",
                        "class",
                        "interface",
                        "object",
                        "return",
                        "if",
                        "else",
                        "when",
                        "for",
                        "while",
                        "do",
                        "break",
                        "continue",
                        "package",
                        "import",
                        "public",
                        "private",
                        "protected",
                        "internal",
                        "const",
                        "final",
                        "static",
                        "abstract",
                        "override",
                        "suspend",
                        "true",
                        "false",
                        "null",
                        "function",
                        "let",
                        "const",
                        "export",
                        "import",
                        "async",
                        "await",
                        "void",
                        "int",
                        "double"
                    )

                val types =
                    setOf(
                        "String",
                        "Int",
                        "Double",
                        "Float",
                        "Boolean",
                        "List",
                        "Map",
                        "Set",
                        "Array",
                        "Number",
                        "Object",
                        "Promise",
                        "void",
                        "any",
                        "never"
                    )

                if (line.trim().startsWith("//")) {
                    withStyle(SpanStyle(color = commentColor)) { append(line) }
                    return@buildAnnotatedString
                }

                val commentIndex = line.indexOf("//")
                if (commentIndex > 0) {
                    processCodePart(
                        line.substring(0, commentIndex),
                        keywords,
                        types,
                        keywordColor,
                        typeColor,
                        functionColor,
                        stringColor,
                        numberColor,
                        textColor
                    )

                    withStyle(SpanStyle(color = commentColor)) {
                        append(line.substring(commentIndex))
                    }
                } else {
                    processCodePart(
                        line,
                        keywords,
                        types,
                        keywordColor,
                        typeColor,
                        functionColor,
                        stringColor,
                        numberColor,
                        textColor
                    )
                }
            }

            "mermaid" -> {
                val mermaidKeywords =
                    setOf(
                        "graph",
                        "flowchart",
                        "sequenceDiagram",
                        "classDiagram",
                        "stateDiagram",
                        "pie",
                        "gantt",
                        "journey",
                        "gitGraph",
                        "LR",
                        "RL",
                        "TB",
                        "BT",
                        "TD",
                        "class",
                        "subgraph",
                        "end",
                        "title",
                        "participant",
                        "actor",
                        "note",
                        "activate",
                        "deactivate",
                        "loop",
                        "alt",
                        "else",
                        "opt",
                        "par",
                        "state",
                        "section"
                    )

                val arrows = setOf("-->", "---", "===", "---|", "--o", "--x", "===>", "->", "=>")
                val arrowPattern = arrows.joinToString("|") { Regex.escape(it) }
                val arrowRegex = Regex("(\\s*)(${arrowPattern})(\\s*)")

                val arrowMatch = arrowRegex.find(line)
                if (arrowMatch != null) {
                    val beforeArrow = line.substring(0, arrowMatch.range.first)
                    val arrow = arrowMatch.groupValues[2]
                    val afterArrow = line.substring(arrowMatch.range.last + 1)

                    withStyle(SpanStyle(color = textColor)) { append(beforeArrow) }
                    withStyle(SpanStyle(color = functionColor)) { append(arrow) }
                    withStyle(SpanStyle(color = textColor)) { append(afterArrow) }
                } else if (line.trim().startsWith("%")) {
                    withStyle(SpanStyle(color = commentColor)) { append(line) }
                } else {
                    var hasKeyword = false
                    for (keyword in mermaidKeywords) {
                        if (line.contains(keyword, ignoreCase = true)) {
                            val regex = Regex("\\b$keyword\\b", RegexOption.IGNORE_CASE)
                            val parts = regex.split(line)
                            if (parts.size > 1) {
                                hasKeyword = true
                                append(parts[0])
                                for (i in 1 until parts.size) {
                                    withStyle(SpanStyle(color = keywordColor)) { append(keyword) }
                                    append(parts[i])
                                }
                                break
                            }
                        }
                    }

                    if (!hasKeyword) {
                        withStyle(SpanStyle(color = textColor)) { append(line) }
                    }
                }
            }

            else -> {
                withStyle(SpanStyle(color = textColor)) { append(line) }
            }
        }
    }
}

private fun AnnotatedString.Builder.processCodePart(
    code: String,
    keywords: Set<String>,
    types: Set<String>,
    keywordColor: Color,
    typeColor: Color,
    functionColor: Color,
    stringColor: Color,
    numberColor: Color,
    textColor: Color
) {
    var inString = false
    var currentWord = ""
    var currentStringContent = ""

    fun appendWord() {
        if (currentWord.isEmpty()) return

        when {
            currentWord in keywords ->
                withStyle(SpanStyle(color = keywordColor)) { append(currentWord) }

            currentWord in types -> withStyle(SpanStyle(color = typeColor)) { append(currentWord) }
            currentWord.matches(Regex("[a-zA-Z_][a-zA-Z0-9_]*\\s*\\(")) -> {
                val functionName = currentWord.substring(0, currentWord.indexOfFirst { it == '(' })
                val params = currentWord.substring(functionName.length)
                withStyle(SpanStyle(color = functionColor)) { append(functionName) }
                withStyle(SpanStyle(color = textColor)) { append(params) }
            }

            currentWord.matches(Regex("\\d+(\\.\\d+)?")) ->
                withStyle(SpanStyle(color = numberColor)) { append(currentWord) }

            else -> withStyle(SpanStyle(color = textColor)) { append(currentWord) }
        }
        currentWord = ""
    }

    for (i in code.indices) {
        val c = code[i]

        // processstring
        if (c == '"' || c == '\'') {
            if (!inString) {
                // startstring
                appendWord()
                inString = true
                currentStringContent = c.toString()
            } else {
                currentStringContent += c
                withStyle(SpanStyle(color = stringColor)) { append(currentStringContent) }
                currentStringContent = ""
                inString = false
            }
            continue
        }

        if (inString) {
            currentStringContent += c
            continue
        }

        when {
            c.isLetterOrDigit() || c == '_' -> currentWord += c
            c.isWhitespace() -> {
                appendWord()
                append(c.toString())
            }

            else -> {
                appendWord()
                withStyle(SpanStyle(color = textColor)) { append(c.toString()) }
            }
        }
    }

    appendWord()

    if (currentStringContent.isNotEmpty()) {
        withStyle(SpanStyle(color = stringColor)) { append(currentStringContent) }
    }
}
