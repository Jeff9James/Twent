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
 * Elevated overlay-agent driver: every agent ACTION executes through the
 * Shizuku ADB-level shell; accessibility remains only the observation channel
 * (element discovery, tree verification) because shell has no view-hierarchy
 * awareness.
 *
 * Action routing in elevated mode:
 * - tap / node click -> `input tap x y`
 * - swipe / scroll -> `input swipe ...`
 * - back / home -> `input keyevent 4/3`
 * - submit (IME enter) -> `input keyevent 66`
 * - type -> `input text` (ASCII-only; spaces as %s), verified against the
 *   live tree, with automatic fallback to the inherited ACTION_SET_TEXT path
 *   for non-ASCII/quoted text or when verification fails
 * - pinch -> inherited accessibility gesture (shell `input` cannot do
 *   multi-touch; no shell equivalent exists)
 * - app launch -> inherited intents (already a direct system call)
 *
 * Every call is capability-gated on [ShizukuAuthorizer.hasShizukuPermission]:
 * when Shizuku is dead or ungranted the call falls through to the normal
 * accessibility path, so a mid-run Shizuku death degrades instead of failing.
 */
class ShellUiDriver(service: AccessibilityService) : UiDriver(service) {

    /**
     * Cached elevated executor, process-wide: the driver is now re-created
     * per access (AgentAccessibilityService.driver resolves fresh so a
     * runtime Shizuku toggle takes effect immediately), so a per-instance
     * cache would miss on every action. Resolving the executor (factory +
     * binder liveness ping) every tap added a fixed tax to EVERY action;
     * resolve once per process and re-resolve only when a dispatch fails.
     */
    private object ExecutorHolder {
        @Volatile
        var executor: ShellExecutor? = null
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

    /** Process-wide executor cache invalidation (see [ShellExecutorFactory.clearCache]). */
    fun invalidateExecutorCache() {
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

    override suspend fun tapAt(x: Int, y: Int): Boolean {
        if (runShellInput("tap $x $y")) {
            AgentLog.log("DISPATCH", "tap device=($x,$y) via shizuku shell")
            return true
        }
        return super.tapAt(x, y)
    }

    /**
     * Chained multi-tap in ONE shell invocation (Artemis adb_driver.tap
     * times/delay_ms equivalent): `input tap x y && sleep d && input tap…`.
     * One binder process spawn instead of N — the fixed spawn cost dominates
     * rapid consecutive taps (e.g. 7 taps to unlock developer options). The
     * executor routes `&&` through `sh -c` automatically. Falls back to
     * sequential accessibility taps when Shizuku is unavailable.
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
        if (runShellInput("swipe $x1 $y1 $x2 $y2 $durationMs")) {
            AgentLog.log("DISPATCH", "swipe device=($x1,$y1,$x2,$y2) via shizuku shell")
            return true
        }
        return super.swipe(x1, y1, x2, y2, durationMs)
    }

    override suspend fun click(node: AccessibilityNodeInfo?): Boolean {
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
                        "click via shizuku shell tap=(${bounds.centerX()},${bounds.centerY()})"
                )
                return true
            }
        }
        return super.click(node)
    }

    override suspend fun pressBack(): Boolean {
        if (runShellInput("keyevent 4")) return true
        return super.pressBack()
    }

    override suspend fun pressHome(): Boolean {
        if (runShellInput("keyevent 3")) return true
        return super.pressHome()
    }

    override suspend fun pressImeAction(node: AccessibilityNodeInfo?): Boolean {
        if (runShellInput("keyevent 66")) return true
        return super.pressImeAction(node)
    }

    override suspend fun typeText(node: AccessibilityNodeInfo?, value: String): TextInputResult {
        if (node == null || value.isEmpty()) return TextInputResult.FAILED
        // `input text` is ASCII-only, needs %s for spaces, and our argv splitter
        // strips quotes — anything outside that goes straight to the a11y path.
        if (value.any { it.code > 127 } || value.any { it == '"' || it == '\'' || it == '%' }) {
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
