package com.twent.features.agent

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import com.twent.features.guide.GuideOverlayController
import com.twent.core.tools.system.AndroidPermissionLevel
import com.twent.data.preferences.androidPermissionPreferences
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/**
 * The engine's window into the system. While enabled, it holds a live handle
 * that [UiDriver], [ScreenObserver], and the agent loop use to read and drive
 * whatever app is on screen. Exposed as a process-wide singleton via [instance]
 * so the chat layer can reach it without binding manually.
 */
class AgentAccessibilityService : AccessibilityService() {

    /**
     * Resolves the automation driver for the CURRENT call. Re-selected on
     * every access, not frozen at onServiceConnected: the Shizuku permission
     * level is a runtime user toggle (demo screen switches it and clears the
     * executor cache), and Android rebinds the a11y service only on app
     * update/reboot — so a one-shot selection left runs silently executing on
     * whichever driver happened to be picked at bind time. Consumers already
     * read [driver] fresh; this makes the value itself fresh too.
     *
     * SHIZUKU installs [ShellUiDriver] (a11y observation + shell-backed
     * taps/swipes with per-call fallback); anything else keeps the plain
     * [UiDriver]. Re-selection is cheap (a SharedPreferences read + one
     * constructor), so per-access resolution is safe.
     */
    val driver: UiDriver
        get() = if (wantsShellDriver()) ShellUiDriver(this) else UiDriver(this)

    private fun wantsShellDriver(): Boolean = try {
        androidPermissionPreferences.getPreferredPermissionLevelSync() == AndroidPermissionLevel.SHIZUKU
    } catch (_: Exception) {
        false
    }

    lateinit var overlay: OverlayController
        private set

    lateinit var guideOverlay: GuideOverlayController
        private set

    /**
     * Uptime (ms) of the most recent UI change event. The agent loop watches this
     * to know when a screen has stopped mutating (event-debounced idle) instead
     * of sleeping a fixed amount after each action.
     */
    @Volatile
    var lastEventUptime: Long = 0L
        private set

    /** See [CaptureMode]. */
    @Volatile
    var captureMode: CaptureMode = CaptureMode.ACCESSIBILITY

    /**
     * Opt-in typing substrate. Default OFF (Twent's deliberate choice: SET_TEXT
     * + tap-to-focus covers native and custom web editors without becoming a
     * system-wide keyboard). When ON, [com.twent.features.agent.AgentInputMethodService]
     * injects text at the IME layer for the most hostile fields — strictly
     * superior to SET_TEXT there, but it transiently switches the device
     * keyboard, so it is never the default and is reverted immediately after use.
     */
    @Volatile
    var imeTypingEnabled: Boolean = false

    /** Opt-in: use MediaProjection (higher fidelity) for agent screenshots. */
    enum class CaptureMode {
        /** Default. Uses AccessibilityService.takeScreenshot (API 30+). */
        ACCESSIBILITY,

        /**
         * Uses Android's MediaProjection when a live projection token is
         * available (see [com.twent.core.tools.system.MediaProjectionHolder]).
         * Falls back to [ACCESSIBILITY] automatically when no projection is
         * active. Requires the user to have granted screen-capture consent.
         */
        MEDIA_PROJECTION,
    }

    private val screenshotExecutor = Executors.newSingleThreadExecutor()

    override fun onServiceConnected() {
        super.onServiceConnected()
        AgentLog.init(this)
        overlay = OverlayController(this)
        guideOverlay = GuideOverlayController(this)
        instance = this
    }

    /**
     * Resolves the automation driver from the stored permission level.
     * SHIZUKU installs [ShellUiDriver] (a11y observation + shell-backed
     * taps/swipes with per-call fallback); anything else keeps the plain
     * [UiDriver] so cold installs are untouched. [driver] re-resolves on
     * every access so a runtime toggle takes effect on the next action.
     */
    private fun selectDriver(): UiDriver {
        return try {
            if (androidPermissionPreferences.getPreferredPermissionLevelSync() ==
                    AndroidPermissionLevel.SHIZUKU) {
                ShellUiDriver(this)
            } else {
                UiDriver(this)
            }
        } catch (_: Exception) {
            UiDriver(this)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // The agent's own status/overlay updates are not target-app mutations.
        // Ignoring them keeps the event-debounced settle from waiting on our
        // progress UI, while events from the app being automated still count.
        if (event?.packageName?.toString() == packageName) return

        when (event?.eventType) {
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            -> lastEventUptime = SystemClock.uptimeMillis()
        }
    }

    override fun onInterrupt() = Unit

    /**
     * Captures the current screen via the platform accessibility screenshot API
     * (available API 30+). Returns null if capture fails or isn't supported.
     */
    suspend fun captureScreenshot(): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return suspendCancellableCoroutine { cont ->
            runCatching {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    screenshotExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val bitmap = runCatching {
                                val buffer = screenshot.hardwareBuffer
                                val colorSpace = screenshot.colorSpace
                                val bmp = Bitmap.wrapHardwareBuffer(buffer, colorSpace)
                                    ?.copy(Bitmap.Config.ARGB_8888, false)
                                buffer.close()
                                bmp
                            }.onFailure {
                                AgentLog.log("SCREENSHOT_FAIL", "bitmap conversion: $it")
                            }.getOrNull()
                            if (cont.isActive) cont.resume(bitmap)
                        }

                        override fun onFailure(errorCode: Int) {
                            AgentLog.log("SCREENSHOT_FAIL", "errorCode=$errorCode " + screenshotError(errorCode))
                            if (cont.isActive) cont.resume(null)
                        }
                    },
                )
            }.onFailure {
                AgentLog.log("SCREENSHOT_FAIL", "takeScreenshot threw: $it")
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        overlay.hide()
        guideOverlay.destroy()
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        screenshotExecutor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        @Volatile
        var instance: AgentAccessibilityService? = null
            private set

        val isConnected: Boolean get() = instance != null

        private fun screenshotError(code: Int): String = when (code) {
            AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR -> "(internal error)"
            AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS -> "(no accessibility access)"
            AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "(rate limited — captures too close together)"
            AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY -> "(invalid display)"
            else -> ""
        }
    }
}
