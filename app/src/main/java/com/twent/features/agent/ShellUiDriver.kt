package com.twent.features.agent

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityNodeInfo
import com.twent.core.tools.system.AndroidPermissionLevel
import com.twent.core.tools.system.ShellIdentity
import com.twent.core.tools.system.ShizukuAuthorizer
import com.twent.core.tools.system.shell.ShellExecutor
import com.twent.core.tools.system.shell.ShellExecutorFactory
import kotlinx.coroutines.delay

/**
 * Hybrid driver (fastest of both executors per action type).
 *
 * Measured/derived routing rationale:
 * - a11y ACTION_CLICK / dispatchGesture is ONE binder call into the system
 *   input pipeline (~tens of ms). A single shell `input tap` spawns a whole
 *   OS process — fork/exec of the `input` binary, which boots a fresh ART
 *   runtime before making the same binder call (~150-400ms fixed cost).
 *   So singles go a11y-first; shell is the FALLBACK when a11y fails or the
 *   OEM throttles gesture injection.
 * - Shell's one real edge: the fixed spawn cost is paid ONCE for N chained
 *   actions (Artemis burst style). Bursts (multi-tap) go shell-first —
 *   one `input tap … && sleep … && input tap …` invocation.
 * - Typing keeps shell `input text` first (one spawn beats SET_TEXT's
 *   focus/tap/verify round-trips on long values), a11y SET_TEXT fallback.
 * - Screenshot capture stays shell-first (`screencap`) in ScreenObserver —
 *   a11y takeScreenshot is rate-limited and blank-prone on OEM skins.
 *
 * Observation always stays accessibility (shell has no view hierarchy).
 *
 * Every shell call is capability-gated on [ShizukuAuthorizer.hasShizukuPermission]:
 * when Shizuku is dead or ungranted the call returns false and the caller
 * falls through to the accessibility path, so a mid-run Shizuku death
 * degrades instead of failing.
 */
class ShellUiDriver(service: AccessibilityService) : UiDriver(service) {

    companion object {
        /**
         * Cached elevated executor, process-wide: the driver is re-created per
         * access (AgentAccessibilityService.driver resolves fresh so a runtime
         * Shizuku toggle takes effect immediately), so a per-instance cache would
         * miss on every action. Resolving the executor (factory + binder liveness
         * ping) every tap added a fixed tax to EVERY action; resolve once per
         * process and re-resolve only when a dispatch fails.
         */
        private object ExecutorHolder {
            @Volatile
            var executor: ShellExecutor? = null
        }

        /** Process-wide executor cache invalidation (see [ShellExecutorFactory.clearCache]). */
        fun invalidateExecutorCache() {
            ExecutorHolder.executor = null
        }
    }

    private val appContext = service.applicationContext ?: service

    private fun shizukuExecutor(): ShellExecutor? {
        ExecutorHolder.executor?.let { cached ->
            if (cached.isAvailable() && cached.hasPermission().granted) return cached
            ExecutorHolder.executor = null
        }
        if (!ShizukuAuthorizer.hasShizukuPermission()) return null
        val executor = ShellExecutorFactory.getExecutor(appContext, AndroidPermissionLevel.SHIZUKU)
        if (!executor.isAvailable() || !executor.hasPermission().granted) return null
        ExecutorHolder.executor = executor
        return executor
    }

    /** Drops the cached executor so the next action re-resolves it. */
    private fun invalidateExecutor() {
        ExecutorHolder.executor = null
    }

    private suspend fun runShellInput(args: String): Boolean {
        val executor = shizukuExecutor() ?: return false
        return try {
            val result = executor.executeCommand("input $args", ShellIdentity.DEFAULT)
            if (!result.success) invalidateExecutor()
            result.success
        } catch (e: Exception) {
            invalidateExecutor()
            AgentLog.log("DISPATCH", "shell input failed, falling back to a11y: ${e.message}")
            false
        }
    }

    // ---- Singles: a11y-first, shell as fallback -------------------------------

    override suspend fun tapAt(x: Int, y: Int): Boolean {
        if (super.tapAt(x, y)) {
            AgentLog.log("DISPATCH", "tap device=($x,$y) via a11y gesture")
            return true
        }
        // a11y dispatch rejected (throttled / cancelled) — shell retries once.
        if (runShellInput("tap $x $y")) {
            AgentLog.log("DISPATCH", "tap device=($x,$y) via shizuku shell (a11y failed)")
            return true
        }
        return false
    }

    /**
     * Chained multi-tap in ONE shell invocation (Artemis adb_driver.tap
     * times/delay_ms equivalent): `input tap x y && sleep d && input tap…`.
     * One process spawn instead of N — the fixed spawn cost dominates rapid
     * consecutive taps (e.g. 7 taps to unlock developer options), which is
     * the one place shell beats a11y. The executor routes `&&` through
     * `sh -c` automatically. Falls back to sequential accessibility taps
     * when Shizuku is unavailable.
     */
    override suspend fun tapChained(x: Int, y: Int, times: Int, delayMs: Long): Boolean {
        val n = times.coerceIn(2, 10)
        val gap = (delayMs.coerceIn(0, 1_000) / 1000.0).let { "%.3f".format(it) }
        val cmd = List(n) { "input tap $x $y" }.joinToString(" && sleep $gap && ")
        if (runShellInput(cmd)) {
            AgentLog.log("DISPATCH", "multi-tap device=($x,$y) x$n gap=${gap}s via single shizuku shell")
            return true
        }
        return super.tapChained(x, y, n, delayMs)
    }

    override suspend fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): Boolean {
        if (super.swipe(x1, y1, x2, y2, durationMs)) {
            AgentLog.log("DISPATCH", "swipe device=($x1,$y1,$x2,$y2) via a11y gesture")
            return true
        }
        if (runShellInput("swipe $x1 $y1 $x2 $y2 $durationMs")) {
            AgentLog.log("DISPATCH", "swipe device=($x1,$y1,$x2,$y2) via shizuku shell (a11y failed)")
            return true
        }
        return false
    }

    override suspend fun click(node: AccessibilityNodeInfo?): Boolean {
        // a11y ACTION_CLICK is the cheapest possible click — pure semantics,
        // no gesture, no process. Shell only if it rejects the node.
        if (super.click(node)) {
            AgentLog.log("DISPATCH", "click via a11y ACTION_CLICK")
            return true
        }
        if (node != null && shizukuExecutor() != null) {
            var n: AccessibilityNodeInfo? = node
            var target: AccessibilityNodeInfo? = null
            while (n != null) {
                if (n.isClickable && n.isEnabled) {
                    target = n
                    break
                }
                n = n.parent
            }
            val t = target ?: node
            val bounds = android.graphics.Rect().also {
                runCatching { t.getBoundsInScreen(it) }
            }
            if (!bounds.isEmpty &&
                    runShellInput("tap ${bounds.centerX()} ${bounds.centerY()}")) {
                AgentLog.log(
                        "DISPATCH",
                        "click via shizuku shell tap=(${bounds.centerX()},${bounds.centerY()}) (a11y failed)"
                )
                return true
            }
        }
        return false
    }

    override suspend fun pressBack(): Boolean {
        if (super.pressBack()) return true
        return runShellInput("keyevent 4")
    }

    override suspend fun pressHome(): Boolean {
        if (super.pressHome()) return true
        return runShellInput("keyevent 3")
    }

    override suspend fun pressImeAction(node: AccessibilityNodeInfo?): Boolean {
        if (super.pressImeAction(node)) return true
        return runShellInput("keyevent 66")
    }

    // ---- Typing: shell-first (one spawn beats focus/SET_TEXT round-trips) ----

    override suspend fun typeText(node: AccessibilityNodeInfo?, value: String): TextInputResult {
        if (node == null || value.isEmpty()) return TextInputResult.FAILED
        // `input text` is ASCII-only, needs %s for spaces, and our argv splitter
        // strips quotes — anything outside that goes straight to the a11y path.
        if (value.any { it.code > 127 } || value.any { it == '\"' || it == '\'' || it == '%' }) {
            return super.typeText(node, value)
        }
        node.refresh()
        val bounds = android.graphics.Rect().also {
            runCatching { node.getBoundsInScreen(it) }
        }
        if (bounds.isEmpty) return super.typeText(node, value)
        // Real shell tap to focus (also opens custom web-editor sessions).
        if (!runShellInput("tap ${bounds.centerX()} ${bounds.centerY()}")) {
            return super.typeText(node, value)
        }
        delay(300)
        val focused = findNode { it.isEditable && it.isFocused } ?: node
        val escaped = value.replace(" ", "%s")
        // Short verify budget: the a11y fallback below runs its own full
        // verification, so don't pay 2.5s here AND there on a dead field.
        if (runShellInput("text $escaped") && textLandedEventually(value, 800)) {
            AgentLog.log("DISPATCH", "type: shell `input text` verified")
            return TextInputResult.SET_OK
        }
        AgentLog.log("DISPATCH", "type: shell input unverified, falling back to a11y")
        return super.typeText(focused, value)
    }
}
