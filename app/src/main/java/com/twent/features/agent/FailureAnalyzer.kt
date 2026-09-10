package com.twent.features.agent

/**
 * Failure diagnosis (Artemis FailureAnalyzer, synchronous on-device edition).
 * No LLM call: it turns the loop's own counters into a pointed recovery
 * directive. Invoked when the LoopDetector fires or the no-change streak
 * hits 3/6/9 — i.e. exactly when the model is stuck and generic "try
 * something else" hints stop working.
 */
object FailureAnalyzer {

    /**
     * Builds a diagnosis + ordered recovery directive from live loop state.
     *
     * @param action theverb being hammered (e.g. "tap"), [paramSig] its
     * normalized target signature, [noChangeStreak] consecutive no-change
     * steps, [tier] the LoopDetector tier (null when this is a plain stall),
     * [sparse] whether the tree is currently unreadable.
     */
    fun diagnose(
        action: String,
        paramSig: String,
        noChangeStreak: Int,
        tier: LoopDetector.Tier?,
        sparse: Boolean,
    ): String {
        val what = buildString {
            append("FAILURE ANALYSIS: '$action' ($paramSig) produced no visible change ")
            append("$noChangeStreak time(s) in a row")
            if (tier != null) append("; loop tier=$tier")
            append(if (sparse) " on an UNREADABLE screen (sparse tree)." else ".")
        }
        val directive = when {
            sparse -> "The screen can't be read — take_screenshot, then tap_ocr/tap_coordinates. " +
                "Do NOT keep tapping blind indices."
            tier == LoopDetector.Tier.EXACT -> "You are repeating the identical action on an " +
                "identical screen. That element is dead. Ranked alternatives: (1) scroll to reveal " +
                "the real target, (2) press back and re-enter, (3) jump via open_url/open_app deep link."
            action == "type" -> "The field rejects input. Ranked alternatives: (1) tap the field first " +
                "to focus it, then type into the focused element, (2) find a different input element, " +
                "(3) the screen may need scrolling to expose the real form."
            action == "tap" || action == "tap_coordinates" || action == "tap_ocr" ->
                "The tap lands nowhere. Ranked alternatives: (1) pinch-zoom then tap the enlarged " +
                    "target, (2) scroll (the target may be off-screen), (3) wait 2s (content loading), " +
                    "(4) deep-link past this screen."
            action == "scroll" || action == "swipe" -> "Scrolling changes nothing: end of list, wrong " +
                "container, or a dialog is covering the page. Check for dialogs first, then scroll a " +
                "different container by index, or press back."
            else -> "Change strategy: different element, scroll, wait, back out, or deep-link. " +
                "Do not emit '$action' again with the same parameters."
        }
        return "$what $directive"
    }
}
