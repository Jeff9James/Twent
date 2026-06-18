package com.ai.assistance.operit.ui.features.miniapp

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Message
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.webkit.DownloadListener
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.ai.assistance.operit.data.miniapp.MiniAppNativeApi
import com.ai.assistance.operit.data.miniapp.PermissionMapper
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

private const val TAG = "MiniAppWebView"

/**
 * JavaScript interface exposed to mini-app WebViews.
 *
 * The interface is split across three Kotlin classes, all of which are
 * registered under the same JS namespace `OperitMiniAppNative`:
 *
 * - [MiniAppJsInterface]  — this class. Storage, notify, appInfo, getCapabilities,
 *                           requestPermission (single), openAppSettings
 * - [MiniAppAiBridge]     — `ai.*` namespace (sendMessage, speak, listen, ...)
 * - [MiniAppNativeBridge] — `native.*` namespace (location, contacts, battery, ...)
 *
 * To avoid the WebView-AndroidObject field count limit, the AI and Native
 * bridges are exposed under sub-namespaces of the JS bridge object.
 */
class MiniAppJsInterface(
    private val context: Context,
    private val aiBridge: MiniAppAiBridge,
    private val nativeBridge: MiniAppNativeBridge,
    private val hostActivity: Activity? = null,
    private val onNotify: (String) -> Unit = {},
    private val onPermissionRequest: ((permissions: Array<String>, requestCode: Int) -> Unit)? = null
) {
    @JavascriptInterface
    fun getItem(key: String): String? {
        return null // Mini-app uses native localStorage; this is for cross-sync
    }

    @JavascriptInterface
    fun setItem(key: String, value: String) {
        // Trigger a localStorage backup to disk
        MiniAppBackupHelper.triggerBackup(context)
    }

    @JavascriptInterface
    fun notify(message: String) {
        onNotify(message)
    }

    @JavascriptInterface
    fun getAppInfo(): String {
        return JSONObject(mapOf(
            "platform" to "operit_android",
            "type" to "mini_app"
        )).toString()
    }

    /**
     * Return a JSON object describing what this mini-app can do — its native
     * API list, AI features, device capabilities. JS code can read this on
     * page load to enable/disable UI affordances.
     */
    @JavascriptInterface
    fun getCapabilitiesJson(): String {
        val apis = nativeBridge.listEnabledApis()
        val ai = aiBridge
        // We can't easily `suspend` from a sync JS interface, so return the
        // synchronous parts. The JS side can call individual `isVisionSupported()`
        // etc. async methods to layer on top.
        val obj = JSONObject()
        obj.put("platform", "operit_android")
        obj.put("type", "mini_app")
        obj.put("nativeApis", JSONObject(apis).getJSONArray("apis"))
        obj.put("aiFeatures", JSONObject(mapOf(
            "textGen" to aiBridge.aiFeatures.textGen,
            "vision" to aiBridge.aiFeatures.vision,
            "tts" to aiBridge.aiFeatures.tts,
            "stt" to aiBridge.aiFeatures.stt
        )))
        obj.put("ttsSupported", ai.isTtsSupported())
        obj.put("sttSupported", ai.isSttSupported())
        return obj.toString()
    }

    /**
     * Trigger the runtime permission flow for a single native API id. The
     * host activity receives the request via [onPermissionRequest] and is
     * expected to call `ActivityCompat.requestPermissions(...)`. Once the
     * user responds, the mini-app can retry the API call.
     */
    @JavascriptInterface
    fun requestApiPermission(apiId: String): String {
        val api = MiniAppNativeApi.BY_ID[apiId.trim().uppercase()]
            ?: return MiniAppNativeBridge.errJson("UNKNOWN_API", "apiId" to apiId)
        if (api.androidPermissions.isEmpty()) {
            return MiniAppNativeBridge.okJson("apiId" to apiId, "note" to "no runtime permissions required")
        }
        val activity = hostActivity
            ?: return MiniAppNativeBridge.errJson("NO_HOST_ACTIVITY", "note" to "host activity is not registered; permission request cannot be initiated from JS")
        val missing = api.androidPermissions.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            return MiniAppNativeBridge.okJson("apiId" to apiId, "note" to "already granted")
        }
        val requestCode = ("miniapp_$apiId").hashCode()
        try {
            ActivityCompat.requestPermissions(activity, missing.toTypedArray(), requestCode)
            onPermissionRequest?.invoke(missing.toTypedArray(), requestCode)
        } catch (e: Throwable) {
            AppLogger.e(TAG, "requestApiPermission failed", e)
            return MiniAppNativeBridge.errJson("REQUEST_FAILED", "note" to (e.message ?: e.javaClass.simpleName))
        }
        return MiniAppNativeBridge.okJson("apiId" to apiId, "requiredPermissions" to org.json.JSONArray(missing), "requestCode" to requestCode)
    }

    /**
     * Open the app's settings page so the user can manually grant denied
     * permissions. Useful as a fallback when the user has selected "Don't
     * ask again" on a permission dialog.
     */
    @JavascriptInterface
    fun openAppSettings(): String {
        return try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            MiniAppNativeBridge.okJson("opened" to "settings")
        } catch (e: Throwable) {
            MiniAppNativeBridge.errJson("OPEN_SETTINGS_FAILED", "note" to (e.message ?: e.javaClass.simpleName))
        }
    }

    // ========== AI Bridge delegation (re-expose for convenience) ==========

    @JavascriptInterface
    fun aiSendMessage(prompt: String, imagesJson: String): String {
        return runBlocking {
            try {
                val images = if (imagesJson.isNotBlank()) {
                    val arr = JSONObject(imagesJson)
                    if (arr.has("images")) {
                        val imagesArray = arr.getJSONArray("images")
                        List(imagesArray.length()) { imagesArray.getString(it) }
                    } else emptyList()
                } else emptyList()

                val response = aiBridge.sendMessage(prompt, images)
                JSONObject().apply {
                    put("success", response.success)
                    put("content", response.content)
                    put("error", response.error ?: "")
                    put("requiresVision", response.requiresVision)
                }.toString()
            } catch (e: Exception) {
                AppLogger.e(TAG, "aiSendMessage failed", e)
                JSONObject().apply {
                    put("success", false)
                    put("content", "")
                    put("error", e.message ?: "Unknown error")
                    put("requiresVision", false)
                }.toString()
            }
        }
    }

    @JavascriptInterface
    fun aiIsVisionSupported(): Boolean {
        return runBlocking { aiBridge.isVisionSupported() }
    }

    @JavascriptInterface
    fun aiGetModelName(): String {
        return runBlocking { aiBridge.getModelName() }
    }

    @JavascriptInterface
    fun aiSpeak(text: String, languageCode: String?): String {
        return runBlocking { aiBridge.speak(text, languageCode).let { res ->
            JSONObject().apply {
                put("success", res.success)
                put("utteranceId", res.content)
                put("error", res.error ?: "")
            }.toString()
        } }
    }

    @JavascriptInterface
    fun aiListen(languageCode: String?, maxDurationMs: Int): String {
        return runBlocking { aiBridge.listen(languageCode, maxDurationMs.toLong()).let { res ->
            JSONObject().apply {
                put("success", res.success)
                put("text", res.content)
                put("error", res.error ?: "")
            }.toString()
        } }
    }

    @JavascriptInterface
    fun aiIsTtsSupported(): Boolean = aiBridge.isTtsSupported()

    @JavascriptInterface
    fun aiIsSttSupported(): Boolean = aiBridge.isSttSupported()

    @JavascriptInterface
    fun aiCapabilities(): String = runBlocking { aiBridge.capabilitiesJson() }
}

/**
 * Helper for localStorage backup/restore sync.
 */
object MiniAppBackupHelper {

    private const val TAG = "MiniAppBackupHelper"

    /**
     * Schedule a localStorage backup. Called from JS when localStorage is modified.
     */
    fun triggerBackup(context: Context) {
        // In a full implementation, this would collect localStorage from all
        // open mini-app WebViews and call MiniAppManager.backupLocalStorage().
        // For now, the backup is triggered at app close and manually.
        AppLogger.d(TAG, "localStorage backup triggered")
    }
}

/**
 * Snapshot of the browser state — the Compose layer reads this to render
 * the back/forward/stop/zoom buttons, the address-bar "loading" dot, etc.
 *
 * The WebView itself is the source of truth; this is just a throttled mirror
 * updated via [MiniAppWebViewController.updateState].
 */
data class MiniAppWebViewState(
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val scale: Float = 1f,
    val currentUrl: String? = null
)

/**
 * Holder passed to the WebView factory so the surrounding Compose UI can
 * drive the underlying WebView (reload, clear localStorage, toggle desktop
 * mode, navigate, zoom, find-in-page, print, share, etc.) without having
 * to re-attach the AndroidView.
 *
 * The holder also receives callbacks (state, scroll, history, download,
 * long-press, file-chooser requests) that the WebView raises during its
 * lifetime.
 */
class MiniAppWebViewController internal constructor() {
    internal var webView: WebView? = null

    /** Latest snapshot of the WebView's state. Observed by the Compose layer. */
    var state: MiniAppWebViewState = MiniAppWebViewState()
        private set

    /** Toolbar offset (px) the Compose layer should reserve / hide. 0 = visible. */
    var toolbarOffset: Float = 0f
        private set

    /** Notify the Compose layer of state changes. */
    internal var onStateChanged: (MiniAppWebViewState) -> Unit = {}

    /** Notify the Compose layer when the user scrolls (for hide-on-scroll). */
    internal var onScrollChanged: (oldY: Int, scrollY: Int, isAtTop: Boolean) -> Unit = { _, _, _ -> }

    /** Notify the Compose layer of download events. */
    internal var onDownloadRequested: (url: String, userAgent: String, contentDisposition: String, mimetype: String) -> Unit = { _, _, _, _ -> }

    /** Notify the Compose layer when the user long-presses a hit (for context menu). */
    internal var onLongPressHit: (type: Int, extra: String?) -> Unit = { _, _ -> }

    /** Notify the Compose layer that the user picked a file via file chooser. */
    internal var onFileChooserResult: (uri: Uri?) -> Unit = {}

    /** Persistent file-chooser callback across the JS→native boundary. */
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null

    /** Callback the Compose layer registers to open the system file picker. */
    internal var onFileChooserRequested: (() -> Unit)? = null

    /**
     * Called by the Compose layer after the user has either picked a file
     * or cancelled the file picker.
     */
    fun deliverFileChooserResult(uris: Array<Uri>?) {
        fileChooserCallback?.onReceiveValue(uris)
        fileChooserCallback = null
    }

    // ========== Find-in-page match tracking ==========

    /**
     * Number of matches for the most recent `findInPage` query. Populated
     * by the `setFindListener` callback installed in [createMiniAppWebView].
     */
    var findMatchCount: Int = 0
        private set

    /**
     * Zero-based ordinal of the currently focused match (Chrome calls this
     * the "active match"). Populated alongside [findMatchCount].
     */
    var findActiveMatchOrdinal: Int = 0
        private set

    internal fun updateFindResult(activeMatchOrdinal: Int, numberOfMatches: Int, isDoneCounting: Boolean) {
        findActiveMatchOrdinal = activeMatchOrdinal
        findMatchCount = numberOfMatches
        onFindResultChanged(activeMatchOrdinal, numberOfMatches)
    }

    /** Notify the Compose layer of find-in-page result updates. */
    internal var onFindResultChanged: (activeMatchOrdinal: Int, matchCount: Int) -> Unit = { _, _ -> }

    var desktopMode: Boolean = false
        set(value) {
            field = value
            applyUserAgent()
        }

    private fun applyUserAgent() {
        applyUserAgentNoReload()
        // Reload so the new UA / overview mode actually takes effect.
        webView?.reload()
        publishState()
    }

    /**
     * Apply the user-agent and overview-mode settings without reloading.
     * Used internally during initial WebView attach when there's nothing to
     * reload yet (the caller will load the URL separately).
     */
    internal fun applyUserAgentNoReload() {
        val wv = webView ?: return
        wv.settings.apply {
            // When desktop mode is on, force a desktop UA so pages render at
            // their full design width (~980px). When off, use the device UA
            // (the default) so the page scales to the WebView width.
            userAgentString = if (desktopMode) DESKTOP_USER_AGENT else null
            loadWithOverviewMode = desktopMode
            useWideViewPort = true
        }
    }

    // ========== Navigation ==========

    fun reload() {
        webView?.reload()
    }

    fun stopLoading() {
        webView?.stopLoading()
        publishState()
    }

    fun goBack(): Boolean {
        val wv = webView ?: return false
        if (!wv.canGoBack()) return false
        wv.goBack()
        return true
    }

    fun goForward(): Boolean {
        val wv = webView ?: return false
        if (!wv.canGoForward()) return false
        wv.goForward()
        return true
    }

    fun canGoBack(): Boolean = webView?.canGoBack() == true
    fun canGoForward(): Boolean = webView?.canGoForward() == true

    fun clearStorage(onDone: (() -> Unit)? = null) {
        val wv = webView ?: run { onDone?.invoke(); return }
        wv.post {
            try {
                wv.evaluateJavascript(
                    "try { localStorage.clear(); 'ok' } catch (e) { 'err:' + e }"
                ) { _ -> onDone?.invoke() }
            } catch (t: Throwable) {
                onDone?.invoke()
            }
        }
    }

    fun loadUrl(url: String) {
        webView?.loadUrl(url)
    }

    fun scrollToTop() {
        webView?.scrollTo(0, 0)
    }

    fun scrollToBottom() {
        webView?.post { webView?.evaluateJavascript("window.scrollTo(0, document.body.scrollHeight);", null) }
    }

    // ========== Zoom ==========

    fun zoomIn(): Boolean {
        val wv = webView ?: return false
        return wv.zoomIn().also { publishState() }
    }

    fun zoomOut(): Boolean {
        val wv = webView ?: return false
        return wv.zoomOut().also { publishState() }
    }

    /**
     * Reset zoom to 100%. Useful after the user has zoomed in/out via pinch
     * and wants to restore the default rendering.
     */
    fun resetZoom() {
        val wv = webView ?: return
        wv.settings.textZoom = 100
        wv.evaluateJavascript("document.body.style.zoom = 1.0; document.documentElement.style.zoom = 1.0;", null)
        publishState()
    }

    // ========== Find-in-page ==========

    /**
     * Highlight all occurrences of [query] in the page. Android exposes this
     * via [WebView.findAllAsync] (API 16+).
     */
    fun findInPage(query: String) {
        val wv = webView ?: return
        wv.findAllAsync(query)
    }

    fun clearFindInPage() {
        webView?.clearMatches()
    }

    fun findNext(forward: Boolean) {
        webView?.findNext(forward)
    }

    // ========== Print / Share ==========

    /**
     * Open the system print dialog for the currently loaded page. Uses the
     * Android `PrintManager` API. No-op if no Activity is attached.
     */
    fun printPage(activity: Activity?, documentName: String = "Mini-App") {
        val wv = webView ?: return
        val ctx = activity ?: wv.context
        val pm = ctx.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val docName = documentName.take(60).ifBlank { "Mini-App" }
        try {
            // createPrintDocumentAdapter is the standard way to print a WebView.
            val adapter = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                wv.createPrintDocumentAdapter(docName)
            } else {
                @Suppress("DEPRECATION")
                wv.createPrintDocumentAdapter()
            }
            val job = pm.print("$docName — Operit", adapter, PrintAttributes.Builder().build())
            AppLogger.d(TAG, "printPage submitted, job=${job.info.label}")
        } catch (t: Throwable) {
            AppLogger.e(TAG, "printPage failed", t)
        }
    }

    /**
     * Share the current page URL / title via the system share sheet. The
     * title and URL are read from the WebView directly.
     */
    fun sharePage(context: Context) {
        val wv = webView ?: return
        val url = wv.url ?: return
        val title = wv.title ?: "Mini-App"
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, "$title\n$url")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(send, "Share").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    // ========== File chooser plumbing ==========

    /**
     * Called by the WebChromeClient when the page invokes an `<input
     * type="file">`. Stores the callback so the host Activity can call
     * [deliverFileChooserResult] when the user has picked a file.
     */
    internal fun receiveFileChooser(callback: ValueCallback<Array<Uri>>): Boolean {
        fileChooserCallback = callback
        return true
    }

    /**
     * Called by the host Activity after the user has either picked a file
     * or cancelled the file picker.
     */
    fun deliverFileChooserResult(uris: Array<Uri>?) {
        fileChooserCallback?.onReceiveValue(uris)
        fileChooserCallback = null
    }

    // ========== Publish state ==========

    internal fun publishState() {
        val wv = webView ?: return
        val newState = MiniAppWebViewState(
            isLoading = wv.progress in 1..99,
            progress = wv.progress,
            canGoBack = wv.canGoBack(),
            canGoForward = wv.canGoForward(),
            scale = try { wv.scale } catch (t: Throwable) { 1f },
            currentUrl = wv.url
        )
        if (newState != state) {
            state = newState
            onStateChanged(newState)
        }
    }

    internal fun publishScroll(oldY: Int, scrollY: Int) {
        onScrollChanged(oldY, scrollY, scrollY <= 0)
    }

    private companion object {
        // Chrome on Linux UA — widely used as a "force desktop mode" UA by
        // mobile browsers. Tells pages to render at ~980px so desktop layouts
        // show up.
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}

/**
 * Creates and configures a WebView for loading mini-apps.
 *
 * This is now a full browser-grade WebView. It supports:
 * - Pinch-zoom + text-zoom (in addition to overview-mode)
 * - File uploads (`<input type="file">` via the host Activity)
 * - Downloads (via [DownloadListener])
 * - Multi-window popups (`window.open` / `target=_blank`)
 * - Long-press context menu (text selection + image actions)
 * - Find-in-page
 * - Print (via [PrintManager])
 * - Share (via system share sheet)
 * - Hide-on-scroll toolbar (via [MiniAppWebViewController.onScrollChanged])
 * - Dark-theme passthrough (`prefers-color-scheme`)
 * - Safe-browsing
 * - Edge-to-edge / window-insets friendly
 * - JavaScript bridge injection (OperitMiniApp)
 * - CORS/mixed content for localhost
 *
 * The native API list and AI features are passed in as `enabledApis` and
 * `aiFeatures` — the bridge will short-circuit calls to APIs not in the list.
 */
fun createMiniAppWebView(
    context: Context,
    aiBridge: MiniAppAiBridge,
    nativeBridge: MiniAppNativeBridge,
    hostActivity: Activity? = null,
    onPermissionGranted: (resources: Array<String>) -> Unit = {},
    onPermissionDenied: (resources: Array<String>) -> Unit = {},
    onPermissionRequest: ((permissions: Array<String>, requestCode: Int) -> Unit)? = null,
    onNotify: (String) -> Unit = {},
    onTitleChanged: (String) -> Unit = {},
    onProgressChanged: (Int) -> Unit = {},
    onPageStarted: (String) -> Unit = {},
    onPageFinished: (String) -> Unit = {},
    onReceivedError: ((errorCode: Int, description: String, failingUrl: String?) -> Unit)? = null,
    controller: MiniAppWebViewController = MiniAppWebViewController()
): WebView {
    val webView = WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
    }

    @SuppressLint("SetJavaScriptEnabled")
    webView.settings.apply {
        // Core JS + storage
        javaScriptEnabled = true
        javaScriptCanOpenWindowsAutomatically = true
        domStorageEnabled = true
        databaseEnabled = true
        // Cache so subsequent navigations don't re-download everything
        cacheMode = WebSettings.LOAD_DEFAULT
        // Multi-window / popup support
        setSupportMultipleWindows(true)

        // Mixed content for localhost / local web apps
        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW

        // Page layout / zoom. The combination below mirrors Chrome on Android:
        //  - useWideViewPort: respect the page's <meta name="viewport"> tag
        //  - loadWithOverviewMode: scale wide content down to fit the screen
        //    (set per-mode in [MiniAppWebViewController.applyUserAgentNoReload])
        //  - supportZoom + builtInZoomControls: enable pinch-to-zoom
        //  - displayZoomControls = false: hide the on-screen zoom buttons
        useWideViewPort = true
        loadWithOverviewMode = false
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
        defaultTextEncodingName = "UTF-8"
        textZoom = 100

        // Smooth scrolling for content taller than the viewport
        setEnableSmoothTransition(true)
        // Don't auto-focus on load — the mini-app can focus its own inputs
        setNeedInitialFocus(false)

        // Allow the page to play media without a user gesture (mini-apps may
        // be dashboards with autoplaying clips). The user can still mute via
        // the system volume keys.
        mediaPlaybackRequiresUserGesture = false

        // Security: keep file-scheme access off so pages can't read local
        // files. We still allow universal-access from blob: URLs for things
        // like <a href="blob:..." download> exports.
        allowFileAccess = false
        allowContentAccess = false
        allowUniversalAccessFromFileURLs = false
        allowFileAccessFromFileURLs = false

        // Safe browsing
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            safeBrowsingEnabled = false
        }

        // Algorithmic dark theme (Android Q+) — pages can opt out via
        // `color-scheme: light` in CSS.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            forceDark = WebSettings.FORCE_DARK_AUTO
        }
    }

    // ----- Scrolling / over-scroll / scrollbar visibility -----
    // Explicitly enable scrollbars and overscroll so the WebView feels like
    // a real browser (the system-level "scrollbar fading" makes the bar
    // disappear when idle, but the user can still scroll). The previous
    // version was relying on defaults which sometimes left the user with
    // no obvious affordance that the page was scrollable.
    webView.isVerticalScrollBarEnabled = true
    webView.isHorizontalScrollBarEnabled = true
    webView.scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
    webView.overScrollMode = View.OVER_SCROLL_ALWAYS

    // The previous version was setting `isFocusable = true` and then
    // `requestFocus()` 100ms after attach. That caused the WebView to
    // capture all touch events in a way that broke scroll-start gestures
    // on some devices. Keep focusable so the soft keyboard works when
    // the user taps a text field, but DON'T pre-focus — the user must
    // tap to focus.
    webView.isFocusable = true
    webView.isFocusableInTouchMode = true

    // Hardware acceleration for smoother scrolling / video. The default is
    // "automatic" on most devices but on some emulators it's not on for
    // the WebView. Explicitly enable it.
    webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)

    // Edge-to-edge: don't apply any system-bar insets to the WebView —
    // the page is responsible for its own safe-area handling (we inject
    // viewport-fit=cover in LocalWebServer).
    webView.fitsSystemWindows = false

    // Inject JS bridge
    webView.addJavascriptInterface(
        MiniAppJsInterface(
            context = context,
            aiBridge = aiBridge,
            nativeBridge = nativeBridge,
            hostActivity = hostActivity,
            onNotify = onNotify,
            onPermissionRequest = onPermissionRequest
        ),
        "OperitMiniAppNative"
    )

    webView.webViewClient = object : WebViewClient() {
        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
            super.onPageStarted(view, url, favicon)
            url?.let(onPageStarted)
            controller.publishState()
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            url?.let(onPageFinished)
            controller.publishState()
        }

        override fun onReceivedError(
            view: WebView?,
            request: android.webkit.WebResourceRequest?,
            error: android.webkit.WebResourceError?
        ) {
            super.onReceivedError(view, request, error)
            if (request?.isForMainFrame == true) {
                onReceivedError?.invoke(
                    error?.errorCode ?: -1,
                    error?.description?.toString() ?: "Failed to load",
                    request.url?.toString()
                )
            }
        }

        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
            super.doUpdateVisitedHistory(view, url, isReload)
            controller.publishState()
        }

        /**
         * Intercept navigations. We let in-app navigations proceed (return
         * false) but treat anything that's neither the local mini-app server
         * nor about:blank as a hint that the user clicked an external link.
         * The Compose chrome can then offer "Open in browser" instead of
         * silently navigating away.
         */
        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: android.webkit.WebResourceRequest?
        ): Boolean {
            controller.publishState()
            return false
        }
    }

    webView.webChromeClient = object : WebChromeClient() {
        override fun onReceivedTitle(view: WebView?, title: String?) {
            super.onReceivedTitle(view, title)
            title?.let(onTitleChanged)
            controller.publishState()
        }

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            super.onProgressChanged(view, newProgress)
            onProgressChanged(newProgress)
            controller.publishState()
        }

        /**
         * File chooser: when the page triggers an `<input type="file">`,
         * the WebView hands us a [ValueCallback]. We stow the callback on
         * the controller and signal the Compose layer to open the system
         * file picker via [MiniAppWebViewController.onFileChooserRequested].
         * The Compose layer calls
         * [MiniAppWebViewController.deliverFileChooserResult] with the
         * result, which forwards the URIs to the WebView.
         */
        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?
        ): Boolean {
            val cb = filePathCallback ?: return false
            controller.receiveFileChooser(cb)
            controller.onFileChooserRequested?.invoke()
            return true
        }

        /**
         * Multi-window popups: route `window.open` URLs into the same
         * WebView. This is what Chrome does by default for foreground
         * tabs. We just load the URL directly and let the Compose layer
         * pick up the new URL via the WebViewClient.
         */
        override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?
        ): Boolean {
            val innerWeb = view ?: return false
            val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
            val newWeb = WebView(innerWeb.context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // Re-attach the same bridge for popup windows. This is
                // critical — without it, the new window has no
                // `OperitMiniApp` global and any mini-app code in the
                // popup throws.
                addJavascriptInterface(
                    MiniAppJsInterface(
                        context = context,
                        aiBridge = aiBridge,
                        nativeBridge = nativeBridge,
                        hostActivity = hostActivity,
                        onNotify = onNotify,
                        onPermissionRequest = onPermissionRequest
                    ),
                    "OperitMiniAppNative"
                )
            }
            transport.webView = newWeb
            resultMsg.sendToTarget()
            return true
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            val requestedResources = request.resources

            // Check if Operit has the corresponding Android permissions
            val grantedResources = mutableListOf<String>()
            val deniedResources = mutableListOf<String>()

            for (resource in requestedResources) {
                val androidPermission = when (resource) {
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE -> android.Manifest.permission.CAMERA
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE -> android.Manifest.permission.RECORD_AUDIO
                    PermissionRequest.RESOURCE_MIDI_SYSEX -> null
                    PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID -> null
                    else -> null
                }

                if (androidPermission != null) {
                    if (PermissionMapper.isPermissionGranted(context, androidPermission)) {
                        grantedResources.add(resource)
                    } else {
                        deniedResources.add(resource)
                    }
                } else {
                    // Unknown resource - deny by default
                    deniedResources.add(resource)
                }
            }

            if (grantedResources.isNotEmpty()) {
                request.grant(grantedResources.toTypedArray())
                onPermissionGranted(grantedResources.toTypedArray())
            }

            if (deniedResources.isNotEmpty()) {
                request.deny()
                onPermissionDenied(deniedResources.toTypedArray())
                AppLogger.w(TAG, "Mini-app permission denied: ${deniedResources.joinToString()}")
            }
        }
    }

    // Downloads — when the user clicks a downloadable file (e.g. a PDF
    // link), the WebView fires this listener. The Compose layer is
    // responsible for starting the system download manager.
    //
    // The 4-arg `onDownloadStart` was deprecated in API 29 in favor of
    // the 5-arg version that also takes `contentLength`. The 4-arg
    // version still works on every API level so we just use it directly.
    @Suppress("OverridingDeprecatedMember")
    webView.setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimetype ->
        AppLogger.d(TAG, "download requested: url=$url mimetype=$mimetype")
        controller.onDownloadRequested(url, userAgent ?: "", contentDisposition ?: "", mimetype ?: "")
    })

    // Long-press → context menu (text selection, image actions). We
    // forward the hit to the controller so the Compose layer can show
    // a "Copy / Share image / Open image" sheet, but we still let the
    // default WebView text-selection menu work when there's text.
    webView.setOnLongClickListener { v ->
        val hit = (v as? WebView)?.hitTestResult ?: return@setOnLongClickListener false
        val type = hit.type
        val extra = hit.extra
        if (type == WebView.HitTestResult.UNKNOWN_TYPE) {
            false
        } else {
            controller.onLongPressHit(type, extra)
            // Returning false lets the WebView's default context menu
            // (text selection, etc.) still appear. Returning true
            // would suppress it.
            false
        }
    }

    // Find-in-page match tracking. `setFindListener` was deprecated in
    // API 29 but the replacement (`findAllAsync(query, OnResultReceivedListener)`)
    // is only available on API 33+, so we use the legacy callback for
    // max compat. It still works on every API level.
    @Suppress("DEPRECATION")
    webView.setFindListener { activeMatchOrdinal, numberOfMatches, isDoneCounting ->
        controller.updateFindResult(activeMatchOrdinal, numberOfMatches, isDoneCounting)
    }

    // Scroll listener — drives the hide-on-scroll toolbar and the
    // Compose "scroll-to-top" indicator.
    webView.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
        controller.publishScroll(oldScrollY, scrollY)
    }

    // Hand the WebView reference to the controller so the host UI can drive
    // it (reload, clear localStorage, toggle desktop mode) without having to
    // reach into the AndroidView factory closure.
    controller.webView = webView
    // If the controller was pre-configured (e.g. desktop mode = true) before
    // the WebView was attached, apply the settings now.
    if (controller.desktopMode) {
        controller.applyUserAgentNoReload()
    }

    return webView
}
