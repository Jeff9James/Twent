package com.twent.features.agent

import com.twent.features.agent.llm.ContentBlock
import kotlinx.serialization.json.JsonPrimitive

/**
 * Artemis Safety Net, adapted to Twent's on-device Shizuku + accessibility
 * stack. Runs in BOTH Flash and Pro profiles, synchronously, with zero extra
 * LLM calls.
 *
 * Two jobs:
 * 1. Pre-action precondition: the model acts on the last observation, but the
 *    screen may have changed since. If the action targets an element index
 *    that no longer exists, skip the dispatch and tell the model to
 *    re-observe instead of tapping a stale target (Artemis
 *    `_validate_action_precondition`, minus the pixel-VLM fallback — the tree
 *    refresh plus post-action screenshot escalation covers it on-device).
 * 2. Post-action sweep: detect system interruptions in the fresh observation
 *    (app crash / ANR dialogs) and clear the safe ones with Back; surface
 *    permission dialogs as an ask_user instruction instead of touching them.
 *
 * HARD RULE: SafetyNet never taps "Allow" or grants a permission itself.
 * Granting is an irreversible user decision — it goes through ask_user.
 */
object SafetyNet {

    /**
     * Pure bounds sanity for the XML-half grounding gate: non-empty, on-screen,
     * and big enough to be a real target (filters zero-area / off-screen nodes
     * that hierarchy parsers like Artemis `hierarchy.py` also drop).
     */
    fun boundsSane(bounds: android.graphics.Rect, screenW: Int, screenH: Int): Boolean {
        if (bounds.isEmpty) return false
        if (bounds.width() < 4 || bounds.height() < 4) return false
        if (screenW > 0 && screenH > 0) {
            if (bounds.left >= screenW || bounds.top >= screenH) return false
            if (bounds.right <= 0 || bounds.bottom <= 0) return false
        }
        return true
    }

    /** Extracts the element-index argument of an index-targeted action. */
    fun indexArg(block: ContentBlock): Int? {
        val input = block.input ?: return null
        return (input["index"] as? JsonPrimitive)?.content?.toIntOrNull()
    }

    /**
     * Post-action sweep over the fresh observation text. Returns a note for
     * the model when something was found/cleared, null when clean.
     *
     * Crash/ANR dialogs are safe to dismiss with Back (the action is
     * equivalent to the user acknowledging the dialog; the run then
     * re-observes whatever is underneath). Anything else is report-only.
     *
     * @param keyboardVisible an IME window is present ([AgentLoop] derives it
     * from the window list). Only dismissed when [stuck] — never fights live
     * typing by dismissing the keyboard under an in-progress input.
     * @param expectedPkg last stable foreground package. An unexpected jump
     * to a system surface (crash host) backs out once.
     */
    suspend fun sweep(
        driver: UiDriver,
        screenText: String,
        packageName: String?,
        keyboardVisible: Boolean = false,
        expectedPkg: String? = null,
        stuck: Boolean = false,
    ): String? {
        val lower = screenText.lowercase()

        val crash = lower.contains("has stopped") ||
            lower.contains("isn't responding") ||
            lower.contains("isnt responding") ||
            lower.contains("keeps stopping") ||
            lower.contains("app not responding")
        if (crash) {
            val dismissed = runCatching { driver.pressBack() }.getOrDefault(false)
            AgentLog.log(
                "SAFETYNET",
                "crash/ANR dialog (pkg=$packageName) dismissed=$dismissed",
            )
            return if (dismissed) {
                "A system crash/ANR dialog was showing and has been dismissed " +
                    "with Back. Re-observe: the app may have closed or restarted."
            } else {
                "A system crash/ANR dialog may be showing and could not be " +
                    "dismissed. If the screen looks stuck on it, press back."
            }
        }

        val permission = lower.contains("allow") &&
            (lower.contains("permission") || lower.contains("access") ||
                lower.contains("location") || lower.contains("microphone") ||
                lower.contains("camera") || lower.contains("contacts") ||
                lower.contains("notifications"))
        if (permission) {
            AgentLog.log("SAFETYNET", "permission dialog visible (pkg=$packageName), not touching it")
            return "A system PERMISSION dialog is showing. Do NOT tap Allow " +
                "yourself — use ask_user to get the user's explicit decision first."
        }

        // Package drift: the foreground jumped to a system crash surface while
        // a stable app package was expected. Back out once and re-observe.
        if (expectedPkg != null && packageName != null && packageName != expectedPkg &&
            (packageName == "com.android.systemui" || packageName == "android")
        ) {
            val backedOut = runCatching { driver.pressBack() }.getOrDefault(false)
            AgentLog.log(
                "SAFETYNET",
                "package drift $expectedPkg → $packageName, backedOut=$backedOut",
            )
            return "The foreground unexpectedly left $expectedPkg for a system screen. " +
                (if (backedOut) "Pressed Back once — re-observe and continue." else "Press back to return.")
        }

        // Keyboard obstruction: only when the run is demonstrably stuck, so a
        // healthy typing flow never loses its keyboard mid-input.
        if (keyboardVisible && stuck) {
            val dismissed = runCatching { driver.pressBack() }.getOrDefault(false)
            AgentLog.log("SAFETYNET", "keyboard dismissed while stuck: $dismissed")
            return "The keyboard was up while no progress was being made" +
                (if (dismissed) " — dismissed it with Back." else " and could not be dismissed.") +
                " Re-observe and pick a different strategy."
        }

        return null
    }
}
