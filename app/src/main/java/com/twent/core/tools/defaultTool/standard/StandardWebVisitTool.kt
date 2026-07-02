package com.twent.core.tools.defaultTool.standard

import android.content.Context
import android.graphics.Color as AndroidColor
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.twent.util.AppLogger
import android.view.Gravity
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.twent.R
import com.twent.core.tools.StringResultData
import com.twent.core.tools.ToolExecutor
import com.twent.core.tools.VisitWebResultData
import com.twent.data.model.AITool
import com.twent.data.model.ToolResult
import com.twent.data.model.ToolValidationResult
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import org.json.JSONObject

/** Tool for web page visiting and content extraction */
class StandardWebVisitTool(private val context: Context) : ToolExecutor {

    companion object {
        private const val TAG = "WebVisitTool"
        private const val USER_AGENT =
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/108.0.0.0 Safari/537.36"

        private const val USER_AGENT_MOBILE_ANDROID =
                "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        // Cache to store visit results
        private val visitCache = ConcurrentHashMap<String, VisitWebResultData>()

        fun getCachedVisitResult(visitKey: String): VisitWebResultData? {
            if (visitKey.isBlank()) return null
            return visitCache[visitKey]
        }
    }

    // createOkHttpClientinstance，configurationtimeout
    private val client =
            OkHttpClient.Builder()
                    .connectTimeout(10, TimeUnit.SECONDS)
                    .readTimeout(15, TimeUnit.SECONDS)
                    .build()

    private var webViewReference: WebView? = null
    private var overlayWindowManager: WindowManager? = null
    private var overlayComposeView: ComposeView? = null
    private var overlayLayoutParams: WindowManager.LayoutParams? = null

    private var overlayLifecycleOwner: ServiceLifecycleOwner? = null

    private var indicatorComposeView: ComposeView? = null
    private var indicatorLayoutParams: WindowManager.LayoutParams? = null

    private val isExpandedState = mutableStateOf(false)
    private val isExpandedByUserState = mutableStateOf(false)
    private val isCaptchaDetectedState = mutableStateOf(false)

    override fun invoke(tool: AITool): ToolResult {
        val url = tool.parameters.find { it.name == "url" }?.value
        val visitKey = tool.parameters.find { it.name == "visit_key" }?.value
        val linkNumberStr = tool.parameters.find { it.name == "link_number" }?.value
        val includeImageLinksParam = tool.parameters.find { it.name == "include_image_links" }?.value
        val headersParam = tool.parameters.find { it.name == "headers" }?.value
        val userAgentParam = tool.parameters.find { it.name == "user_agent" }?.value
        val userAgentPresetParam = tool.parameters.find { it.name == "user_agent_preset" }?.value

        val targetUrl = when {
            !visitKey.isNullOrBlank() && !linkNumberStr.isNullOrBlank() -> {
                val linkNumber = linkNumberStr.toIntOrNull()
                if (linkNumber == null) {
                    return ToolResult(tool.name, false, StringResultData(""), "Invalid link number.")
                }

                val cachedVisit = visitCache[visitKey]
                if (cachedVisit == null) {
                    return ToolResult(tool.name, false, StringResultData(""), "Invalid visit key.")
                }

                val link = cachedVisit.links.getOrNull(linkNumber - 1)
                if (link == null) {
                    return ToolResult(tool.name, false, StringResultData(""), "Link number out of bounds.")
                }
                link.url
            }
            !url.isNullOrBlank() -> url
            else -> {
                return ToolResult(
                        toolName = tool.name,
                        success = false,
                        result = StringResultData(""),
                        error = "Either 'url' or both 'visit_key' and 'link_number' must be provided."
                )
            }
        }

        fun parseHeaders(headersJson: String?): Map<String, String> {
            if (headersJson.isNullOrBlank()) return emptyMap()
            return try {
                val obj = JSONObject(headersJson)
                val keys = obj.keys()
                val result = mutableMapOf<String, String>()
                while (keys.hasNext()) {
                    val rawName = keys.next()
                    val rawValue = obj.optString(rawName, "")
                    val name = sanitizeHeaderName(rawName) ?: continue
                    val value = sanitizeHeaderValue(rawValue)
                    result[name] = value
                }
                result
            } catch (_: Exception) {
                emptyMap()
            }
        }

        fun resolveUserAgent(preset: String?, override: String?): String {
            if (!override.isNullOrBlank()) return override
            return when (preset?.trim()?.lowercase()) {
                "desktop", "pc", "default", "windows" -> USER_AGENT
                "android", "mobile_android", "mobile" -> USER_AGENT_MOBILE_ANDROID
                else -> USER_AGENT
            }
        }

        fun parseBoolean(raw: String?): Boolean {
            return when (raw?.trim()?.lowercase()) {
                "true", "1", "yes", "y", "on" -> true
                else -> false
            }
        }

        val includeImageLinks = parseBoolean(includeImageLinksParam)

        val targetUri = runCatching { android.net.Uri.parse(targetUrl) }.getOrNull()
        val targetScheme = targetUri?.scheme?.lowercase()
        if (targetScheme != "http" && targetScheme != "https") {
            return ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Unsupported URL scheme: ${targetScheme ?: "unknown"}"
            )
        }

        val headers = parseHeaders(headersParam)
        val resolvedUserAgent = resolveUserAgent(userAgentPresetParam, userAgentParam)

        return try {
            val pageContent = visitWebPage(targetUrl, headers, resolvedUserAgent, includeImageLinks)
            ToolResult(toolName = tool.name, success = true, result = pageContent, error = null)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error visiting web page", e)

            ToolResult(
                    toolName = tool.name,
                    success = false,
                    result = StringResultData(""),
                    error = "Error visiting web page: ${e.message}"
            )
        }
    }

    @Composable
    private fun SearchingIndicator(
            onToggleFullscreen: () -> Unit,
            onDragBy: (dx: Int, dy: Int) -> Unit
    ) {
        val transition = rememberInfiniteTransition(label = "indicator")
        val primaryColor = MaterialTheme.colorScheme.primary

        val bobbingDp =
                transition.animateFloat(
                        initialValue = -2f,
                        targetValue = 2f,
                        animationSpec =
                                infiniteRepeatable(
                                        animation = tween(durationMillis = 900, easing = LinearEasing),
                                        repeatMode = RepeatMode.Reverse
                                ),
                        label = "bobbing"
                )

        val wiggleDeg =
                transition.animateFloat(
                        initialValue = -8f,
                        targetValue = 8f,
                        animationSpec =
                                infiniteRepeatable(
                                        animation = tween(durationMillis = 1200, easing = LinearEasing),
                                        repeatMode = RepeatMode.Reverse
                                ),
                        label = "wiggle"
                )

        val pulse =
                transition.animateFloat(
                        initialValue = 0.96f,
                        targetValue = 1.04f,
                        animationSpec =
                                infiniteRepeatable(
                                        animation = tween(durationMillis = 1100, easing = LinearEasing),
                                        repeatMode = RepeatMode.Reverse
                                ),
                        label = "pulse"
                )

        Surface(
                shape = CircleShape,
                color = Color.Transparent,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                modifier =
                        Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .pointerInput(Unit) {
                                    detectDragGestures { change, dragAmount ->
                                        onDragBy(dragAmount.x.roundToInt(), dragAmount.y.roundToInt())
                                    }
                                }
                                .clickable { onToggleFullscreen() }
        ) {
            Box(
                    modifier =
                            Modifier
                                    .fillMaxSize()
                                    .scale(pulse.value)
                                    .drawBehind {
                                        val radius = size.minDimension / 2f
                                        drawCircle(
                                                brush =
                                                        Brush.radialGradient(
                                                                colors =
                                                                        listOf(
                                                                                Color.White.copy(alpha = 0.40f),
                                                                                primaryColor.copy(alpha = 0.16f),
                                                                                Color.Transparent
                                                                        ),
                                                                center = Offset(size.width * 0.30f, size.height * 0.28f),
                                                                radius = radius * 1.15f
                                                        ),
                                                radius = radius
                                        )

                                        drawCircle(
                                                color = Color.White.copy(alpha = 0.20f),
                                                radius = radius * 0.22f,
                                                center = Offset(size.width * 0.28f, size.height * 0.28f)
                                        )

                                        drawCircle(
                                                color = Color.White.copy(alpha = 0.08f),
                                                radius = radius * 0.90f,
                                                center = Offset(size.width * 0.55f, size.height * 0.62f)
                                        )
                                    }
                                    .border(
                                            width = 1.dp,
                                            color = Color.White.copy(alpha = 0.35f),
                                            shape = CircleShape
                                    ),
                    contentAlignment = Alignment.Center
            ) {
                Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier =
                                Modifier
                                        .size(22.dp)
                                        .offset(y = bobbingDp.value.dp)
                                        .rotate(wiggleDeg.value)
                )
            }
        }
    }

    override fun validateParameters(tool: AITool): ToolValidationResult {
        val url = tool.parameters.find { it.name == "url" }?.value
        val visitKey = tool.parameters.find { it.name == "visit_key" }?.value
        val linkNumber = tool.parameters.find { it.name == "link_number" }?.value

        val isUrlVisit = !url.isNullOrBlank()
        val isKeyVisit = !visitKey.isNullOrBlank() && !linkNumber.isNullOrBlank()

        return if (isUrlVisit || isKeyVisit) {
            ToolValidationResult(valid = true)
        } else {
            ToolValidationResult(valid = false, errorMessage = "Either 'url' or both 'visit_key' and 'link_number' must be provided.")
        }
    }

    /** Visit web page and extract content */
    private fun visitWebPage(url: String, headers: Map<String, String>, userAgent: String, includeImageLinks: Boolean): VisitWebResultData {
        // Use WebView to visit the page and extract content
        val extractedJson = runBlocking { loadWebPageAndExtractContent(url, headers, userAgent, includeImageLinks) }

        return try {
            val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            val result = json.decodeFromString<ExtractedWebData>(extractedJson)

            val lines = result.content.split("\n")
            var title = result.title
            val metadata = mutableMapOf<String, String>()
            var contentStartIndex = 0

            for (i in lines.indices) {
                val line = lines[i].trim()
                if (line.startsWith("# ")) {
                    title = line.substring(2).trim()
                    contentStartIndex = i + 1
                    break
                }
            }

            var inMetadata = false
            var metadataEndIndex = contentStartIndex

            for (i in contentStartIndex until lines.size) {
                val line = lines[i].trim()

                if (line == "---METADATA---") {
                    inMetadata = true
                    metadataEndIndex = i + 1
                    continue
                }

                if (inMetadata) {
                    if (line == "---CONTENT---") {
                        metadataEndIndex = i + 1
                        break
                    }

                    val parts = line.split(":", limit = 2)
                    if (parts.size == 2) {
                        val key = parts[0].trim()
                        val value = parts[1].trim()
                        if (key.isNotEmpty() && value.isNotEmpty()) {
                            metadata[key] = value
                        }
                    }
                }
            }

            val content =
                    if (metadataEndIndex < lines.size) {
                        lines.subList(metadataEndIndex, lines.size).joinToString("\n")
                    } else {
                        result.content
                    }

            val visitKey = UUID.randomUUID().toString()
            val resultData = VisitWebResultData(
                    url = url,
                    title = title,
                    content = content,
                    metadata = metadata,
                    links = result.links.map { VisitWebResultData.LinkData(it.url, it.text) },
                    imageLinks = if (includeImageLinks) result.imageLinks else emptyList(),
                    visitKey = visitKey
            )
            visitCache[visitKey] = resultData
            resultData
        } catch (e: Exception) {
            AppLogger.e(TAG, "Error parsing extracted web content", e)
            // Fallback for old format or error
            VisitWebResultData(url = url, title = "Error", content = extractedJson)
        }
    }

    private suspend fun loadWebPageAndExtractContent(url: String, headers: Map<String, String>, userAgent: String, includeImageLinks: Boolean): String {
        return suspendCancellableCoroutine { continuation ->
            AppLogger.d(TAG, "Starting to load web page: $url")

            Handler(Looper.getMainLooper()).post {
                try {
                    val windowManager =
                            context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                    overlayWindowManager = windowManager

                    // createlifecyclemanager
                    val lifecycleOwner =
                            ServiceLifecycleOwner().apply {
                                handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
                                handleLifecycleEvent(Lifecycle.Event.ON_START)
                                handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
                            }

                    overlayLifecycleOwner = lifecycleOwner
                    isExpandedState.value = false
                    isExpandedByUserState.value = false
                    isCaptchaDetectedState.value = false

                    if (indicatorLayoutParams == null) {
                        indicatorLayoutParams = createIndicatorLayoutParams()
                    }

                    val params = setupWindowParams()
                    overlayLayoutParams = params

                    val composeView =
                            ComposeView(context).apply {
                                setViewCompositionStrategy(
                                        ViewCompositionStrategy.DisposeOnDetachedFromWindow
                                )

                                setViewTreeLifecycleOwner(lifecycleOwner)
                                setViewTreeViewModelStoreOwner(lifecycleOwner)
                                setViewTreeSavedStateRegistryOwner(lifecycleOwner)
                            }
                    overlayComposeView = composeView

                    composeView.setContent {
                        WebVisitUI(
                                url = url,
                                headers = headers,
                                userAgent = userAgent,
                                includeImageLinks = includeImageLinks,
                                onWebViewCreated = { webView ->
                                    webViewReference = webView
                                },
                                onContentExtracted = { content ->
                                    AppLogger.d(TAG, "Content extracted, length: ${content.length}")

                                    try {
                                        lifecycleOwner.handleLifecycleEvent(
                                                Lifecycle.Event.ON_PAUSE
                                        )
                                        lifecycleOwner.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                                        lifecycleOwner.handleLifecycleEvent(
                                                Lifecycle.Event.ON_DESTROY
                                        )

                                        // cleanupWebView
                                        cleanupWebView(webViewReference)

                                        removeIndicatorWindow()

                                        CoroutineScope(Dispatchers.Main).launch {
                                            composeView.setContent {}

                                            try {
                                                windowManager.removeView(composeView)
                                                AppLogger.d(TAG, "ComposeView removed from window")
                                            } catch (e: Exception) {
                                                AppLogger.e(
                                                        TAG,
                                                        "Error removing ComposeView: ${e.message}"
                                                )
                                            }

                                            if (overlayComposeView === composeView) {
                                                overlayComposeView = null
                                                overlayWindowManager = null
                                                overlayLayoutParams = null
                                                overlayLifecycleOwner = null
                                            }

                                            // resumecoroutine
                                            if (continuation.isActive) {
                                                continuation.resume(content)
                                            }
                                        }
                                    } catch (e: Exception) {
                                        AppLogger.e(TAG, "Error cleaning up resources: ${e.message}")
                                        if (continuation.isActive) {
                                            continuation.resume(
                                                    "Error extracting content: ${e.message}"
                                            )
                                        }
                                    }
                                },
                                onCaptchaStateChanged = { isCaptcha ->
                                    updateOverlayWindowLayout(isCaptcha)
                                },
                                isExpanded = isExpandedState,
                                onMinimizeRequested = {
                                    if (!isCaptchaDetectedState.value) {
                                        setExpanded(false)
                                    }
                                }
                        )
                    }

                    try {
                        windowManager.addView(composeView, params)
                        AppLogger.d(TAG, "Web browser window added")

                        showIndicatorWindow()

                        continuation.invokeOnCancellation {
                            Handler(Looper.getMainLooper()).post {
                                try {
                                    lifecycleOwner.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
                                    lifecycleOwner.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                                    lifecycleOwner.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)

                                    cleanupWebView(webViewReference)

                                    removeIndicatorWindow()

                                    composeView.setContent {}
                                    windowManager.removeView(composeView)
                                    AppLogger.d(TAG, "Web browser window removed on cancellation")
                                    if (overlayComposeView === composeView) {
                                        overlayComposeView = null
                                        overlayWindowManager = null
                                        overlayLayoutParams = null
                                        overlayLifecycleOwner = null
                                    }
                                } catch (e: Exception) {
                                    AppLogger.e(TAG, "Error removing view on cancellation: ${e.message}")
                                }
                            }
                        }
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "Error showing web browser: ${e.message}")
                        continuation.resume("Error displaying web browser: ${e.message}")
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error in loadWebPageAndExtractContent: ${e.message}")
                    continuation.resume("General error: ${e.message}")
                }
            }
        }
    }

    /** Setup window parameters for the WebView dialog */
    private fun setupWindowParams(): WindowManager.LayoutParams {
        val displayMetrics = context.resources.displayMetrics

        return WindowManager.LayoutParams().apply {
            // Set window type
            type =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    } else {
                        WindowManager.LayoutParams.TYPE_PHONE
                    }

            // Important: Do not set FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCHABLE
            // as they would prevent interaction with the WebView
            flags =
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE

            // Make window transparent to properly display the Compose UI
            format = PixelFormat.TRANSLUCENT

            val compactSizePx = (displayMetrics.density * 1f).toInt().coerceAtLeast(1)
            width = compactSizePx
            height = compactSizePx

            gravity = Gravity.TOP or Gravity.START

            val indicatorParams = indicatorLayoutParams
            if (indicatorParams != null) {
                x = indicatorParams.x
                y = indicatorParams.y
            }
        }
    }

    private fun createIndicatorLayoutParams(): WindowManager.LayoutParams {
        val displayMetrics = context.resources.displayMetrics
        val density = displayMetrics.density
        val sizePx = (density * 40f).roundToInt().coerceAtLeast(1)

        return WindowManager.LayoutParams(
                sizePx,
                sizePx,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    WindowManager.LayoutParams.TYPE_PHONE
                },
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val safeMargin = (density * 16f).roundToInt()
            x = safeMargin
            y = safeMargin
        }
    }

    private fun showIndicatorWindow() {
        val windowManager = overlayWindowManager ?: return
        val lifecycleOwner = overlayLifecycleOwner ?: return
        if (indicatorComposeView != null) return

        val params = indicatorLayoutParams ?: createIndicatorLayoutParams().also { indicatorLayoutParams = it }

        val view =
                ComposeView(context).apply {
                    setBackgroundColor(AndroidColor.TRANSPARENT)
                    setViewCompositionStrategy(
                            ViewCompositionStrategy.DisposeOnDetachedFromWindow
                    )

                    setViewTreeLifecycleOwner(lifecycleOwner)
                    setViewTreeViewModelStoreOwner(lifecycleOwner)
                    setViewTreeSavedStateRegistryOwner(lifecycleOwner)
                    setContent {
                        MaterialTheme {
                            SearchingIndicator(
                                    onToggleFullscreen = { setExpanded(true) },
                                    onDragBy = { dx, dy -> moveIndicatorBy(dx, dy) }
                            )
                        }
                    }
                }

        indicatorComposeView = view
        windowManager.addView(view, params)
    }

    private fun hideIndicatorWindow() {
        val windowManager = overlayWindowManager
        val view = indicatorComposeView
        if (windowManager != null && view != null) {
            try {
                windowManager.removeView(view)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error removing indicator view: ${e.message}")
            }
        }
        indicatorComposeView = null
    }

    private fun removeIndicatorWindow() {
        val windowManager = overlayWindowManager
        val view = indicatorComposeView
        if (windowManager != null && view != null) {
            try {
                windowManager.removeView(view)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error removing indicator view: ${e.message}")
            }
        }
        indicatorComposeView = null
        indicatorLayoutParams = null
    }

    private fun moveIndicatorBy(dx: Int, dy: Int) {
        val windowManager = overlayWindowManager ?: return
        val view = indicatorComposeView ?: return
        val params = indicatorLayoutParams ?: return

        val displayMetrics = context.resources.displayMetrics
        val maxX = (displayMetrics.widthPixels - params.width).coerceAtLeast(0)
        val maxY = (displayMetrics.heightPixels - params.height).coerceAtLeast(0)

        params.x = (params.x + dx).coerceIn(0, maxX)
        params.y = (params.y + dy).coerceIn(0, maxY)

        indicatorLayoutParams = params
        windowManager.updateViewLayout(view, params)
        syncWebOverlayToIndicator()
    }

    private fun syncWebOverlayToIndicator() {
        if (isExpandedState.value) return
        val windowManager = overlayWindowManager ?: return
        val view = overlayComposeView ?: return
        val overlayParams = overlayLayoutParams ?: return
        val indicatorParams = indicatorLayoutParams ?: return

        overlayParams.x = indicatorParams.x
        overlayParams.y = indicatorParams.y
        overlayLayoutParams = overlayParams
        if (view.windowToken != null) {
            windowManager.updateViewLayout(view, overlayParams)
        }
    }

    private fun setExpanded(expanded: Boolean) {
        isExpandedState.value = expanded
        isExpandedByUserState.value = expanded
        updateOverlayWindowLayout()
    }

    private fun updateOverlayWindowLayout(isCaptchaVerification: Boolean) {
        isCaptchaDetectedState.value = isCaptchaVerification
        if (isCaptchaVerification) {
            isExpandedState.value = true
        } else if (!isExpandedByUserState.value) {
            isExpandedState.value = false
        }
        updateOverlayWindowLayout()
    }

    private fun updateOverlayWindowLayout() {
        val windowManager = overlayWindowManager ?: return
        val view = overlayComposeView ?: return
        val params = (overlayLayoutParams ?: (view.layoutParams as? WindowManager.LayoutParams)) ?: return

        val displayMetrics = context.resources.displayMetrics
        val expanded = isExpandedState.value

        if (expanded) {
            params.width = WindowManager.LayoutParams.MATCH_PARENT
            params.height = WindowManager.LayoutParams.MATCH_PARENT
            params.gravity = Gravity.CENTER
            params.x = 0
            params.y = 0
            params.flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            hideIndicatorWindow()
        } else {
            val compactSizePx = (displayMetrics.density * 1f).toInt().coerceAtLeast(1)
            params.width = compactSizePx
            params.height = compactSizePx
            params.gravity = Gravity.TOP or Gravity.START
            params.flags =
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE

            if (indicatorComposeView == null) {
                showIndicatorWindow()
            }

            val indicatorParams = indicatorLayoutParams
            if (indicatorParams != null) {
                params.x = indicatorParams.x
                params.y = indicatorParams.y
            }
        }

        overlayLayoutParams = params
        if (view.windowToken != null) {
            windowManager.updateViewLayout(view, params)
        }
    }

    private fun cleanupWebView(webView: WebView?) {
        webView?.apply {
            stopLoading()

            // cleanupWebViewstate
            clearHistory()
            clearCache(true)
            clearFormData()
            clearSslPreferences()

            // cleanupJavaScriptstate
            evaluateJavascript("javascript:void(0);", null)

            loadUrl("about:blank")

            // pauseWebView
            onPause()

            handler?.removeCallbacksAndMessages(null)

            // destroyWebView
            destroy()
        }

        System.gc()
    }

    /** Compose UI for the web browser */
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun WebVisitUI(
            url: String,
            headers: Map<String, String>,
            userAgent: String,
            includeImageLinks: Boolean,
            onWebViewCreated: (WebView) -> Unit,
            onContentExtracted: (String) -> Unit,
            onCaptchaStateChanged: (Boolean) -> Unit,
            isExpanded: State<Boolean>,
            onMinimizeRequested: () -> Unit
    ) {
        val isLoading = remember { mutableStateOf(true) } // yesnocurrently
        val pageLoaded = remember { mutableStateOf(false) } // yesnoalreadydone
        val currentUrl = remember { mutableStateOf(url) } // currentURL
        val pageTitle = remember { mutableStateOf("") } // title

        // contentstate
        val pageContent = remember { mutableStateOf("") } // content
        val hasExtractedContent = remember { mutableStateOf(false) } // yesnoalreadycontent

        val extractionRequested = remember { mutableStateOf(false) }
        val loadToken = remember { mutableStateOf(0) }

        // automodestate
        val autoModeEnabled = remember { mutableStateOf(true) } // yesnoenableautomode
        val autoCountdownActive = remember { mutableStateOf(false) } // countdownyesno
        val autoCountdownSeconds = remember { mutableStateOf(5) } // countdown
        val isCaptchaVerification = remember { mutableStateOf(false) } // yesnoneedwantverify

        LaunchedEffect(isCaptchaVerification.value) {
            onCaptchaStateChanged(isCaptchaVerification.value)
        }

        LaunchedEffect(autoCountdownActive.value, isCaptchaVerification.value) {
            if (autoCountdownActive.value) {
                val countdownDuration = if (isCaptchaVerification.value) 60 else 5
                autoCountdownSeconds.value = countdownDuration

                for (i in countdownDuration downTo 1) {
                    autoCountdownSeconds.value = i
                    delay(1000)

                    if (!autoCountdownActive.value) {
                        break
                    }
                }

                if (autoCountdownActive.value) {
                    autoCountdownActive.value = false
                    if (pageContent.value.isNotEmpty() && !isCaptchaVerification.value) {
                        onContentExtracted(pageContent.value)
                    }
                }
            }
        }

        LaunchedEffect(loadToken.value) {
            if (loadToken.value <= 0) return@LaunchedEffect
            delay(10_000)
            if (!pageLoaded.value &&
                            !hasExtractedContent.value &&
                            !extractionRequested.value &&
                            autoModeEnabled.value &&
                            !isCaptchaVerification.value
            ) {
                val webView = webViewReference
                if (webView != null && webView.isAttachedToWindow) {
                    AppLogger.w(TAG, "Page load timeout (10s), force content extraction: ${currentUrl.value}")
                    pageLoaded.value = true
                    extractionRequested.value = true
                    isLoading.value = true
                    extractPageContent(webView, includeImageLinks) { content ->
                        isLoading.value = false
                        hasExtractedContent.value = true
                        pageContent.value = content

                        if (autoModeEnabled.value) {
                            autoCountdownActive.value = true
                            autoScrollToBottom(webView) {
                                AppLogger.d(TAG, "done")
                            }
                        }
                    }
                }
            }
        }

        MaterialTheme {
            Box(
                    modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center
            ) {
                Card(
                        modifier =
                                Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.9f),
                        shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                            modifier = Modifier.fillMaxSize().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Header
                        Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                    text = context.getString(R.string.webvisit_title),
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f)
                            )
                        }

                        // URL info
                        Box(
                                modifier =
                                        Modifier.fillMaxWidth()
                                                .border(
                                                        width = 1.dp,
                                                        color = MaterialTheme.colorScheme.outline,
                                                        shape = RoundedCornerShape(8.dp)
                                                )
                                                .padding(16.dp)
                        ) {
                            Column {
                                Text(
                                        text = context.getString(R.string.webvisit_url_label),
                                        fontSize = 16.sp
                                )

                                Spacer(modifier = Modifier.height(8.dp))

                                Text(
                                        text = currentUrl.value,
                                        fontSize = 14.sp,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                )

                                Spacer(modifier = Modifier.height(8.dp))

                                val statusText =
                                        when {
                                            !pageLoaded.value -> context.getString(R.string.webvisit_status_loading_page)
                                            isLoading.value -> context.getString(R.string.webvisit_status_waiting_page)
                                            isCaptchaVerification.value -> context.getString(R.string.webvisit_status_captcha, autoCountdownSeconds.value)
                                            autoCountdownActive.value -> context.getString(R.string.webvisit_status_extracting, autoCountdownSeconds.value)
                                            hasExtractedContent.value -> context.getString(R.string.webvisit_status_extracted_waiting)
                                            else -> context.getString(R.string.webvisit_status_waiting_extraction)
                                        }

                                Text(
                                        text = statusText,
                                        fontSize = 16.sp
                                )

                                if (pageTitle.value.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                            text = context.getString(R.string.webvisit_page_title, pageTitle.value),
                                            fontSize = 14.sp
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // WebView
                        AndroidView(
                                factory = { context ->
                                    createOptimizedWebView(context, url, userAgent, headers) { webView ->
                                        // Register created WebView instance for later cleanup
                                        onWebViewCreated(webView)

                                        // Configure WebViewClient
                                        webView.webViewClient =
                                                object : WebViewClient() {
                                                    private var lastLoadedUrl: String = ""

                                                    override fun onPageStarted(
                                                            view: WebView,
                                                            startedUrl: String,
                                                            favicon: android.graphics.Bitmap?
                                                    ) {
                                                        super.onPageStarted(view, startedUrl, favicon)
                                                        currentUrl.value = startedUrl
                                                        isLoading.value = true
                                                        pageLoaded.value = false
                                                        loadToken.value = loadToken.value + 1
                                                    }

                                                    override fun onPageFinished(
                                                            view: WebView,
                                                            loadedUrl: String
                                                    ) {
                                                        super.onPageFinished(view, loadedUrl)
                                                        AppLogger.d(TAG, "Loaded URL: $loadedUrl")

                                                        val isNewPage = lastLoadedUrl != loadedUrl
                                                        lastLoadedUrl = loadedUrl

                                                        currentUrl.value = loadedUrl
                                                        pageTitle.value = view.title ?: ""
                                                        pageLoaded.value = true

                                                        if (isNewPage) {
                                                            AppLogger.d(TAG, "ornew，state")
                                                            isLoading.value = true
                                                            hasExtractedContent.value = false
                                                            extractionRequested.value = false
                                                            pageContent.value = ""
                                                            autoCountdownActive.value = false
                                                            autoModeEnabled.value = true
                                                            isCaptchaVerification.value = false
                                                        }

                                                        if (loadedUrl.contains("google.com/sorry/index")) {
                                                            AppLogger.d(TAG, "Google CAPTCHA page detected, returning error.")
                                                            onContentExtracted("{\"error\":\"Google CAPTCHA detected. Please try again later or solve it in a browser.\"}")
                                                            return@onPageFinished
                                                        }

                                                        view.evaluateJavascript("(function() { return document.body.innerText.includes('verify') || document.body.innerHTML.includes('captcha'); })();") { result ->
                                                            val isCaptcha = result?.toBoolean() ?: false
                                                            if (isCaptcha && !isCaptchaVerification.value) {
                                                                isCaptchaVerification.value = true
                                                                autoModeEnabled.value = false // needwantmanualverify，disableautomode
                                                                autoCountdownActive.value = true // start60countdown
                                                            } else if (!isCaptcha && isCaptchaVerification.value) {
                                                                isCaptchaVerification.value = false
                                                                autoModeEnabled.value = true
                                                                triggerContentExtraction(view)
                                                            }
                                                        }

                                                        if (autoModeEnabled.value && !isCaptchaVerification.value) {
                                                            triggerContentExtraction(view)
                                                        }
                                                    }

                                                    private fun triggerContentExtraction(view: WebView) {
                                                        Handler(Looper.getMainLooper()).postDelayed({
                                                            if (!view.isAttachedToWindow) {
                                                                AppLogger.d(TAG, "WebViewnotagainto，skip")
                                                                return@postDelayed
                                                            }

                                                            if (!hasExtractedContent.value && !extractionRequested.value && autoModeEnabled.value) {
                                                                extractionRequested.value = true
                                                                isLoading.value = true
                                                                extractPageContent(view, includeImageLinks) { content ->
                                                                    isLoading.value = false
                                                                    hasExtractedContent.value = true
                                                                    pageContent.value = content

                                                                    if (autoModeEnabled.value) {
                                                                        autoCountdownActive.value = true
                                                                        autoScrollToBottom(view) {
                                                                            AppLogger.d(TAG, "done")
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        }, 800)
                                                    }

                                                    override fun shouldOverrideUrlLoading(
                                                            view: WebView,
                                                            request: WebResourceRequest
                                                    ): Boolean {
                                                        val uri = request.url
                                                        val newUrl = uri.toString()
                                                        AppLogger.d(TAG, "URL: $newUrl")

                                                        val scheme = uri.scheme?.lowercase()
                                                        if (scheme != "http" && scheme != "https") {
                                                            AppLogger.w(TAG, "Blocked navigation to unsupported URL scheme: $newUrl")
                                                            return true
                                                        }

                                                        currentUrl.value = newUrl

                                                        isLoading.value = true
                                                        pageLoaded.value = false

                                                        if (headers.isNotEmpty() && request.isForMainFrame) {
                                                            view.loadUrl(newUrl, headers)
                                                            return true
                                                        }

                                                        return false
                                                    }

                                                    override fun onReceivedError(
                                                            view: WebView,
                                                            errorCode: Int,
                                                            description: String,
                                                            failingUrl: String
                                                    ) {
                                                        AppLogger.e(
                                                                TAG,
                                                                "WebView error: $errorCode - $description"
                                                        )
                                                        super.onReceivedError(
                                                                view,
                                                                errorCode,
                                                                description,
                                                                failingUrl
                                                        )
                                                    }
                                                }

                                        return@createOptimizedWebView webView
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                update = { webView ->
                                    webViewReference = webView
                                    webView.requestFocus()
                                }
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                    onClick = {
                                        if (autoCountdownActive.value) {
                                            autoCountdownActive.value = false
                                        } else if (pageLoaded.value &&
                                                        !hasExtractedContent.value &&
                                                        autoModeEnabled.value
                                        ) {
                                            autoModeEnabled.value = false
                                        } else {
                                            onContentExtracted(context.getString(R.string.webvisit_cancelled))
                                        }
                                    }
                            ,
                                    modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                        when {
                                            autoCountdownActive.value -> context.getString(R.string.webvisit_button_cancel_countdown)
                                            pageLoaded.value &&
                                                    !hasExtractedContent.value &&
                                                    autoModeEnabled.value -> context.getString(R.string.webvisit_button_cancel_auto)
                                            else -> context.getString(R.string.webvisit_button_cancel)
                                        }
                                )
                            }

                            if (isExpanded.value && !isCaptchaVerification.value) {
                                OutlinedButton(
                                        onClick = onMinimizeRequested,
                                        modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                            imageVector = Icons.Filled.KeyboardArrowDown,
                                            contentDescription = null
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(context.getString(R.string.webvisit_button_minimize))
                                }
                            }

                            Button(
                                    onClick = {
                                        if (autoCountdownActive.value) {
                                            autoCountdownActive.value = false
                                            if (pageContent.value.isNotEmpty()) {
                                                onContentExtracted(pageContent.value)
                                            }
                                        } else if (hasExtractedContent.value) {
                                            onContentExtracted(pageContent.value)
                                        } else {
                                            webViewReference?.let { webView ->
                                                isLoading.value = true

                                                AppLogger.d(TAG, "triggercontent，current: ${currentUrl.value}")

                                                extractionRequested.value = true
                                                extractPageContent(webView, includeImageLinks) { content ->
                                                    isLoading.value = false
                                                    hasExtractedContent.value = true
                                                    pageContent.value = content

                                                    // ifyesautomode，startcountdown
                                                    if (autoModeEnabled.value) {
                                                        autoCountdownActive.value = true
                                                    }
                                                }
                                            }
                                                    ?: onContentExtracted(context.getString(R.string.webvisit_webview_unavailable))
                                        }
                                    },
                                    enabled = pageLoaded.value,
                                    colors =
                                            ButtonDefaults.buttonColors(
                                                    containerColor = MaterialTheme.colorScheme.primary
                                            ),
                                    modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                        when {
                                            autoCountdownActive.value ->
                                                    context.getString(R.string.webvisit_button_continue_now, autoCountdownSeconds.value)
                                            hasExtractedContent.value -> context.getString(R.string.webvisit_button_continue)
                                            !autoModeEnabled.value -> context.getString(R.string.webvisit_button_manual_extract)
                                            else -> context.getString(R.string.webvisit_button_extract)
                                        }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                                text =
                                        when {
                                            !pageLoaded.value -> stringResource(R.string.webvisit_help_loading_page)
                                            autoCountdownActive.value -> stringResource(R.string.webvisit_help_countdown)
                                            !hasExtractedContent.value && autoModeEnabled.value ->
                                                    stringResource(R.string.webvisit_help_cancel_auto)
                                            !hasExtractedContent.value && !autoModeEnabled.value ->
                                                    stringResource(R.string.webvisit_help_manual_mode)
                                            else -> stringResource(R.string.webvisit_help_extracted)
                                        },
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }
            }
        }
    }

    private fun createOptimizedWebView(
            context: Context,
            url: String,
            userAgent: String,
            headers: Map<String, String>,
            configure: (WebView) -> WebView
    ): WebView {
        return WebView(context).apply {
            layoutParams =
                    LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            1.0f
                    )

            // configurationWebViewsettings
            with(settings) {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false
                userAgentString = userAgent

                // enableApp Cache
//                try {
//                    val enableMethod = this::class.java.getMethod("setAppCacheEnabled", Boolean::class.javaPrimitiveType)
//                    enableMethod.invoke(this, true)
//                } catch (_: Exception) {
//                    // AppCache API removed on newer Android versions
//                }
//                try {
//                    val pathMethod = this::class.java.getMethod("setAppCachePath", String::class.java)
//                    pathMethod.invoke(this, context.cacheDir.absolutePath)
//                } catch (_: Exception) {
//                    // AppCache API removed on newer Android versions
//                }
                allowFileAccess = true

                cacheMode = android.webkit.WebSettings.LOAD_DEFAULT

                mediaPlaybackRequiresUserGesture = true

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }
            }

            isFocusable = true
            isFocusableInTouchMode = true
            requestFocus()

            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                cookieManager.setAcceptThirdPartyCookies(this, true)
            }

            setWillNotDraw(false)

            val configured = configure(this)

            if (headers.isNotEmpty()) {
                configured.loadUrl(url, headers)
            } else {
                configured.loadUrl(url)
            }
        }
    }

    private fun extractPageContent(webView: WebView, includeImageLinks: Boolean, callback: (String) -> Unit) {
        // checkWebViewyesnovalid
        if (!webView.isAttachedToWindow) {
            AppLogger.e(TAG, "WebView is not attached to window, cannot extract content")
            callback("Error: WebView is not attached to window")
            return
        }

        AppLogger.d(TAG, "Starting to extract content from web page")

        val extractionScript =
                """
            (function() {
                try {
                    console.log("Starting content extraction script");

                    var links = [];
                    var linkNodes = document.querySelectorAll('a');
                    for (var i = 0; i < linkNodes.length; i++) {
                        var node = linkNodes[i];
                        var href = node.href;
                        var text = node.innerText.trim();
                        if (href && text) {
                            links.push({url: href, text: text});
                        }
                    }
                    
                    // imagelink（optional）
                    var imageLinks = [];
                    if (${includeImageLinks.toString().lowercase()}) {
                        var normalizeImageUrl = function(u) {
                            if (!u) return null;
                            try {
                                u = String(u).trim();
                            } catch (e) {
                                return null;
                            }
                            if (!u) return null;
                            // download_file only supports http(s)
                            if (u.indexOf('http://') !== 0 && u.indexOf('https://') !== 0) return null;
                            // drop non-downloadable / noisy sources
                            if (u.indexOf('data:') === 0 || u.indexOf('blob:') === 0) return null;
                            var clean = u.split('#')[0];
                            var pathOnly = clean.split('?')[0].toLowerCase();
                            // exclude common icon/svg noise
                            if (pathOnly.endsWith('.svg')) return null;
                            return clean;
                        };
                        var imgNodes = document.querySelectorAll('img');
                        var imgSeen = {};
                        for (var j = 0; j < imgNodes.length; j++) {
                            var imgNode = imgNodes[j];
                            var imgUrlRaw = imgNode.currentSrc || imgNode.src || imgNode.getAttribute('data-src');
                            var imgUrl = normalizeImageUrl(imgUrlRaw);
                            if (imgUrl && !imgSeen[imgUrl]) {
                                imgSeen[imgUrl] = true;
                                imageLinks.push(imgUrl);
                            }
                        }
                    }

                    var result = {
                        title: document.title || "No Title",
                        url: window.location.href,
                        content: "",
                        links: links,
                        imageLinks: imageLinks
                    };
                    
                    var fullHtml = document.documentElement.outerHTML;
                    var fullText = document.body.innerText;
                    
                    var metadata = {};
                    
                    var metaTags = document.querySelectorAll('meta');
                    for (var i = 0; i < metaTags.length; i++) {
                        var name = metaTags[i].getAttribute('name') || 
                                   metaTags[i].getAttribute('property') || 
                                   metaTags[i].getAttribute('itemprop');
                        var content = metaTags[i].getAttribute('content');
                        
                        if (name && content) {
                            metadata[name] = content;
                        }
                    }
                    
                    var importantMetadata = ['description', 'keywords', 'author', 'og:title', 'og:description'];
                    var metaStr = "---METADATA---\n";
                    importantMetadata.forEach(function(key) {
                        if (metadata[key]) {
                            metaStr += key + ": " + metadata[key] + "\n";
                        }
                    });
                    
                    result.content = "# " + result.title + "\n\n" +
                                      metaStr + "\n" +
                                      "---CONTENT---\n" +
                                      fullText;
                                      
                    console.log("Content extraction complete");
                    return JSON.stringify(result);
                } catch(e) {
                    return JSON.stringify({error: "Error extracting content: " + e.toString()});
                }
            })();
        """.trimIndent()

        try {
            webView.evaluateJavascript(extractionScript) { resultContent ->
                try {
                    AppLogger.d(
                            TAG,
                            "Content extraction result received. Length: ${resultContent.length}"
                    )

                    val processedContent =
                            if (resultContent.startsWith("\"") && resultContent.endsWith("\"")) {
                                resultContent
                                        .substring(1, resultContent.length - 1)
                                        .replace("\\\"", "\"")
                                        .replace("\\\\", "\\")
                                        .replace("\\n", "\n")
                            } else {
                                resultContent
                            }

                    callback(processedContent)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Error processing extracted content", e)
                    callback("Error processing content: ${e.message}")
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Exception during JavaScript evaluation", e)
            callback("Error evaluating JavaScript: ${e.message}")
        }
    }

    private fun sanitizeHeaderName(name: String?): String? {
        val trimmed = name?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (trimmed.contains("\r") || trimmed.contains("\n")) return null
        if (trimmed.contains(":")) return null
        return trimmed
    }

    private fun sanitizeHeaderValue(value: String?): String {
        return value
            ?.replace("\r", "")
            ?.replace("\n", "")
            ?: ""
    }

    private fun autoScrollToBottom(webView: WebView, onScrollComplete: () -> Unit) {
        val scrollScript =
                """
            (function() {
                try {
                    var initialHeight = document.body.scrollHeight;
                    var scrollAttempts = 0;
                    var maxScrollAttempts = 3;
                    var scrollInterval;
                    var lastScrollHeight = 0;
                    
                    function smoothScroll() {
                        if (scrollAttempts >= maxScrollAttempts) {
                            clearInterval(scrollInterval);
                            console.log('autodone - tomostlargenext');
                            return true; // done
                        }
                        
                        var currentHeight = document.body.scrollHeight;
                        
                        if (currentHeight === lastScrollHeight && scrollAttempts > 0) {
                            scrollAttempts++;
                            console.log('contenthighnot，next: ' + scrollAttempts);
                        } else {
                            lastScrollHeight = currentHeight;
                        }
                        
                        var currentPosition = window.pageYOffset || document.documentElement.scrollTop;
                        var targetPosition = currentHeight - window.innerHeight;
                        var distance = targetPosition - currentPosition;
                        
                        if (Math.abs(distance) < 10) {
                            scrollAttempts++;
                            console.log('alreadynear，next: ' + scrollAttempts);
                            
                            window.scrollTo(0, targetPosition + 1);
                            
                            setTimeout(function() {
                                window.scrollTo(0, targetPosition);
                            }, 100);
                        } else {
                            window.scrollTo({
                                top: targetPosition,
                                behavior: 'smooth'
                            });
                            console.log('to: ' + targetPosition + '，high: ' + currentHeight);
                        }
                        
                        return scrollAttempts >= maxScrollAttempts;
                    }
                    
                    var isComplete = smoothScroll();
                    if (isComplete) {
                        return 'scroll-complete';
                    }
                    
                    scrollInterval = setInterval(function() {
                        var isComplete = smoothScroll();
                        if (isComplete) {
                            clearInterval(scrollInterval);
                            console.log('autodone');
                            return 'scroll-complete';
                        }
                    }, 1000); // eachnext
                    
                    setTimeout(function() {
                        clearInterval(scrollInterval);
                        console.log('autotimeoutdone');
                    }, 8000);
                    
                    return 'scrolling-started';
                } catch(e) {
                    console.error('throughoutwrong: ' + e);
                    return 'scroll-error: ' + e;
                }
            })();
        """.trimIndent()

        try {
            AppLogger.d(TAG, "startautoscript")
            webView.evaluateJavascript(scrollScript) { result -> AppLogger.d(TAG, "scriptstartresult: $result") }

            Handler(Looper.getMainLooper())
                    .postDelayed(
                            {
                                AppLogger.d(TAG, "autowaitdone，continueprocess")
                                onScrollComplete()
                            },
                            5000
                    ) // 5whenbetween
        } catch (e: Exception) {
            AppLogger.e(TAG, "scriptwhenoutwrong", e)
            onScrollComplete()
        }
    }
}

@kotlinx.serialization.Serializable
private data class ExtractedWebData(
    val title: String,
    val url: String,
    val content: String,
    val links: List<LinkInfo> = emptyList(),
    val imageLinks: List<String> = emptyList(),
    val error: String? = null
) {
    @kotlinx.serialization.Serializable
    data class LinkInfo(val url: String, val text: String)
}

private class ServiceLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val viewModelStoreField = ViewModelStore()
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    init {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            savedStateRegistryController.performRestore(null)
        } else {
            AppLogger.w(
                    "ServiceLifecycleOwner",
                    "Initializing not on main thread. This may cause issues."
            )
        }
    }

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val viewModelStore: ViewModelStore
        get() = viewModelStoreField

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    fun handleLifecycleEvent(event: Lifecycle.Event) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            lifecycleRegistry.handleLifecycleEvent(event)
        } else {
            Handler(Looper.getMainLooper()).post { lifecycleRegistry.handleLifecycleEvent(event) }
        }
    }
}
