package com.twent.features.agent.pip

/*
 * Pip interaction model, ported from Freedive (github.com/LarryWg/freedive),
 * MIT License, Copyright (c) 2026 Larry Wang.
 *
 * What is ported here is Freedive's behaviour, not its code: one action is
 * previewed before it is sent, a target that changed invalidates the review,
 * edits need an explicit allow-once, and the result of every action is checked
 * before the run claims anything happened.
 *
 * This file is deliberately free of Android imports so the rules can be
 * unit-tested on the JVM (see app/src/test/java/com/twent/features/agent/pip).
 */

/**
 * How much trust one action needs before it is dispatched.
 *
 * QUICK actions are ordinary navigation — taps, scrolling, going back, opening
 * an app. They run after a short preview, the way Freedive's quick navigation
 * does, because waiting for a tap on every step makes the agent useless.
 *
 * REVIEW actions change something: typing into a field, dragging, or anything
 * that is not recognised. They wait for the user to press "Allow once".
 *
 * USER_ONLY actions are never sent by the agent. Freedive leaves purchases,
 * sending, deletion, login and permission decisions to the user, and so does
 * this: the run stops and says what it was about to do.
 */
enum class PipRisk { QUICK, REVIEW, USER_ONLY }

/** Screen bounds of the target, in device pixels. */
data class PipBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val isEmpty: Boolean get() = right <= left || bottom <= top
}

/**
 * One action, described for a person, bound to the exact target it was built
 * for. [signature] is what an approval covers: if the screen or the target
 * changes, the signature changes and the approval is void.
 */
data class PipPreview(
    val title: String,
    val detail: String,
    val risk: PipRisk,
    val target: PipBounds?,
    val signature: String,
    /** Element index this action targets, when it targets one. */
    val index: Int? = null,
)

/** Builds previews and classifies risk. Pure: no screen access, no dispatch. */
object PipActions {

    /**
     * Labels that mean an action leaves the phone's data or the user's money
     * somewhere the agent cannot take back. Matching is on the visible label,
     * which is what the user sees before approving — so it errs towards asking.
     */
    private val userOnlyWords = listOf(
        "buy", "pay", "purchase", "place order", "place your order", "checkout",
        "send", "delete", "remove", "uninstall", "erase", "clear data", "factory reset",
        "sign in", "log in", "login", "sign up", "create account", "register",
        "subscribe", "allow", "grant", "install", "transfer", "confirm payment",
        "block", "report", "call", "dial",
    )

    /**
     * Tools that are bookkeeping rather than a gesture on the screen: planning,
     * milestone marks, a screenshot, a wait, and the two that end the run.
     * They get no cursor, no review and no verification — a task_complete must
     * never ask the user to approve "complete the task".
     */
    private val silentTools = setOf(
        "set_plan", "mark_milestone", "take_screenshot", "wait", "ask_user", "task_complete",
    )

    fun isSilent(tool: String): Boolean = tool in silentTools

    /**
     * Tools that name an element by its index in a snapshot. If the foreground
     * app has changed since that snapshot was taken, the index means nothing —
     * it may now point at a different control in a different app.
     */
    fun targetsElement(tool: String): Boolean = tool in setOf(
        "tap", "multi_tap", "tap_ocr", "type", "scroll",
    )

    /** True when [label] names something only the user may decide. */
    fun isUserOnly(label: String?): Boolean {
        val text = label?.trim()?.lowercase() ?: return false
        if (text.isEmpty()) return false
        return userOnlyWords.any { text == it || text.contains(it) }
    }

    /**
     * Risk for one tool call. Unknown tools fall to REVIEW rather than QUICK:
     * a tool this file has not been taught about should not run unapproved.
     */
    fun risk(tool: String, label: String?, text: String? = null): PipRisk {
        if (isUserOnly(label)) return PipRisk.USER_ONLY
        // Typed text that reads like a message is the one place where a field
        // edit is really a send: Freedive refuses to send messages from a
        // script, and the same rule is cheaper to apply here than to explain.
        if (text != null && isUserOnly(text.take(48))) return PipRisk.USER_ONLY
        return when (tool) {
            "tap", "multi_tap", "tap_ocr", "scroll", "swipe", "pinch",
            "back", "home", "open_app", "open_url", "wait",
            "set_plan", "mark_milestone", "take_screenshot",
            -> PipRisk.QUICK
            "type", "drag" -> PipRisk.REVIEW
            else -> PipRisk.REVIEW
        }
    }

    fun signature(tool: String, index: Int?, bounds: PipBounds?, label: String?): String =
        buildString {
            append(tool)
            append('|').append(index ?: -1)
            append('|').append(bounds?.let { "${it.left},${it.top},${it.right},${it.bottom}" } ?: "-")
            append('|').append(label?.take(64) ?: "")
        }

    /**
     * The one line shown above the cursor, in the user's words rather than the
     * tool's: "Tap “Search”", "Type “orchids” into “Title”".
     */
    fun title(tool: String, label: String?, text: String?, direction: String?, submit: Boolean = false): String {
        val named = label?.trim()?.takeIf { it.isNotEmpty() }
        return when (tool) {
            "tap", "multi_tap", "tap_ocr" ->
                if (named != null) "Tap “$named”" else "Tap the highlighted point"
            "type" -> {
                val body = text?.let { "“${it.take(40)}”" } ?: "text"
                val into = if (named != null) " into “$named”" else " into the field"
                // press_enter is the same gesture for "search" and for "send" in
                // a chat app, so the preview says Enter and the user decides.
                "Type $body$into" + if (submit) " and press Enter" else ""
            }
            "scroll" -> "Scroll ${direction?.lowercase() ?: "down"}"
            "swipe" -> "Swipe ${direction?.lowercase() ?: "up"}"
            "pinch" -> "Pinch ${direction?.lowercase() ?: ""}".trim()
            "drag" -> if (named != null) "Drag “$named”" else "Drag the highlighted item"
            "back" -> "Go back"
            "home" -> "Go home"
            "open_app" -> if (named != null) "Open $named" else "Open the app"
            "open_url" -> if (named != null) "Open $named" else "Open the link"
            "wait" -> "Wait for the screen"
            "set_plan" -> "Plan the next steps"
            "mark_milestone" -> "Mark a step done"
            "take_screenshot" -> "Look at the screen"
            else -> "Do ${tool.replace('_', ' ')}"
        }
    }

    fun preview(
        tool: String,
        index: Int?,
        label: String?,
        text: String?,
        direction: String?,
        app: String?,
        bounds: PipBounds?,
        submit: Boolean = false,
    ): PipPreview {
        val risk = risk(tool, label, text)
        val detail = buildString {
            append(
                when (risk) {
                    PipRisk.QUICK -> "Quick action"
                    PipRisk.REVIEW -> "Needs your OK"
                    PipRisk.USER_ONLY -> "You do this one"
                },
            )
            if (!app.isNullOrBlank()) append(" · ").append(app)
        }
        return PipPreview(
            title = title(tool, label, text, direction, submit),
            detail = detail,
            risk = risk,
            target = bounds,
            signature = signature(tool, index, bounds, label),
            index = index,
        )
    }
}
