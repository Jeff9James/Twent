package com.twent.features.agent.pip

/*
 * Pip interaction model, ported from Freedive (github.com/LarryWg/freedive),
 * MIT License, Copyright (c) 2026 Larry Wang.
 *
 * Freedive checks what changed after every action and says so when it cannot:
 * "another app took over" or "could not verify the result". This is that check,
 * as pure logic over two screen snapshots.
 */

/** The parts of a screen that decide whether an action landed. */
data class PipScreen(
    val packageName: String?,
    val structureHash: Int,
    val textDigest: Int,
) {
    companion object {
        fun of(packageName: String?, structureHash: Int, screenText: String): PipScreen =
            PipScreen(packageName, structureHash, screenText.hashCode())
    }
}

enum class PipVerdict {
    /** The screen changed in the app we acted on. */
    VERIFIED,

    /** Nothing moved. */
    NO_CHANGE,

    /** A different app owns the screen now. */
    LEFT_APP,

    /** No snapshot to compare against. */
    NO_BEFORE,
}

object PipVerifier {

    /**
     * Compare the screen before and after one action.
     *
     * A package change is checked first: on Android the most common way an
     * action "succeeds" without doing what was asked is that another app, a
     * permission sheet or the launcher took the screen, and claiming success
     * there is exactly the plausible-but-wrong result this port exists to stop.
     */
    fun verdict(before: PipScreen?, after: PipScreen): PipVerdict {
        if (before == null) return PipVerdict.NO_BEFORE
        if (before.packageName != null && after.packageName != null &&
            before.packageName != after.packageName
        ) {
            return PipVerdict.LEFT_APP
        }
        if (before.structureHash != after.structureHash || before.textDigest != after.textDigest) {
            return PipVerdict.VERIFIED
        }
        return PipVerdict.NO_CHANGE
    }

    /**
     * Whether the model should be told. A verified action says nothing: the
     * screen is already in the next observation. The two failures are worth a
     * line, because the model otherwise assumes its action worked.
     */
    fun note(verdict: PipVerdict, after: PipScreen, tool: String): String? = when (verdict) {
        PipVerdict.LEFT_APP ->
            "CHECK: after this action the screen belongs to ${after.packageName ?: "another app"}, " +
                "not the app you were working in. Treat the result as unverified until you " +
                "can see it again; if you cannot, tell the user to check it."
        PipVerdict.NO_CHANGE ->
            if (tool == "wait" || tool == "set_plan" || tool == "mark_milestone") null
            else "CHECK: the screen did not change after this action. Do not assume it worked."
        PipVerdict.VERIFIED, PipVerdict.NO_BEFORE -> null
    }
}
