package com.ai.assistance.operit.ui.features.miniapp

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.ai.assistance.operit.data.miniapp.MiniAppAiFeatures
import com.ai.assistance.operit.data.miniapp.MiniAppNativeApi
import com.ai.assistance.operit.data.miniapp.PermissionMapper
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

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

private const val TAG = "MiniAppWebView"

/**
 * Holder passed to the WebView factory so the surrounding Compose UI can
 * drive the underlying WebView (reload, clear localStorage, toggle desktop
 * mode, etc.) without having to re-attach the AndroidView.
 */
class MiniAppWebViewController internal constructor() {
    internal var webView: WebView? = null
    var desktopMode: Boolean = false
        set(value) {
            field = value
            applyUserAgent()
        }

    private fun applyUserAgent() {
        applyUserAgentNoReload()
        // Reload so the new UA / overview mode actually takes effect.
        webView?.reload()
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
        }
    }

    fun reload() {
        webView?.reload()
    }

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
 * This handles:
 * - JavaScript enabling
 * - localStorage / DOM storage
 * - Permission requests (camera, microphone, geolocation) via WebChromeClient
 * - JS bridge injection (OperitMiniApp)
 * - CORS/mixed content for localhost
 * - Page title + load progress reporting via [onTitleChanged] / [onProgressChanged]
 * - A [controller] that the host UI uses to reload, toggle desktop mode, and
 *   clear localStorage without having to re-attach the AndroidView.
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
    controller: MiniAppWebViewController = MiniAppWebViewController()
): WebView {
    val webView = WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
    }

    webView.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        databaseEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        // Honor the page's `<meta name="viewport">` and let the page
        // render at the WebView's actual width. CRITICAL: do NOT set
        // `layoutAlgorithm = TEXT_AUTOSIZING` here — that breaks click
        // and text-input event delivery on the WebView. The viewport
        // meta tag injected by `LocalWebServer.injectMiniAppScripts`
        // is sufficient for vh/vw/% to scale to the actual size.
        useWideViewPort = true
        loadWithOverviewMode = false
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
        defaultTextEncodingName = "UTF-8"
        // Don't apply OS-level text zoom on top of the page's own sizing
        textZoom = 100
        // Enable smooth scrolling for content that's taller than the viewport
        setEnableSmoothTransition(true)
        // Don't auto-focus on load — the mini-app can focus its own inputs
        setNeedInitialFocus(false)
        // Disable file scheme access for security
        allowUniversalAccessFromFileURLs = false
        allowFileAccessFromFileURLs = false
    }

    // CRITICAL: make the WebView focusable so text inputs can receive
    // soft-keyboard focus. By default `View.isFocusable` is false, which
    // means the user can SEE a text input but tapping it does nothing.
    webView.isFocusable = true
    webView.isFocusableInTouchMode = true
    // Request focus on the main thread (delay 100ms to let layout settle)
    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
        webView.requestFocus()
    }, 100)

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
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            url?.let(onPageFinished)
        }
    }

    webView.webChromeClient = object : WebChromeClient() {
        override fun onReceivedTitle(view: WebView?, title: String?) {
            super.onReceivedTitle(view, title)
            title?.let(onTitleChanged)
        }

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            super.onProgressChanged(view, newProgress)
            onProgressChanged(newProgress)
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
