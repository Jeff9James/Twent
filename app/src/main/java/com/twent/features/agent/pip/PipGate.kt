package com.twent.features.agent.pip

/*
 * Pip interaction model, ported from Freedive (github.com/LarryWg/freedive),
 * MIT License, Copyright (c) 2026 Larry Wang.
 *
 * Freedive previews one action, waits for "Allow once" when the step changes
 * something, and expires a review that nobody answered. This file holds those
 * rules with no Android or coroutine dependencies, so they can be tested
 * directly and so the caller only has to supply a clock and a signature.
 */

/** What happened to one previewed action. */
enum class PipApproval {
    /** Approved (or a quick action under quick navigation) — send it. */
    ALLOWED,

    /** The user pressed skip. */
    SKIPPED,

    /** Nobody answered within [PipGate.LIFETIME_MS]. */
    EXPIRED,

    /** The screen or the target moved while the review was open. */
    CHANGED,

    /** Purchase, send, delete, login, permission — the user's decision, not the agent's. */
    USER_ONLY,

    /** The caller asked for a decision it never got. */
    NOT_APPROVED,
}

object PipGate {

    /**
     * Freedive expires a review after 25 seconds. Long enough to read a line and
     * decide, short enough that a forgotten phone does not stay armed.
     */
    const val LIFETIME_MS = 25_000L

    /**
     * Whether this action has to stop for a person.
     *
     * Quick navigation is the reason a run is usable: an ordinary tap does not
     * need a confirmation per step. Turn it off and every action is reviewed,
     * which is Freedive's behaviour with quick navigation off.
     */
    fun needsUser(preview: PipPreview, quickNavigation: Boolean): Boolean =
        when (preview.risk) {
            PipRisk.USER_ONLY, PipRisk.REVIEW -> true
            PipRisk.QUICK -> !quickNavigation
        }

    /**
     * Resolve one reviewed action.
     *
     * Order matters. A user-only action is refused before any approval is
     * considered, so a tap the user approved a second ago cannot be reused for
     * a purchase. A changed signature voids an approval, which is Freedive's
     * rule that a changed target invalidates it.
     */
    fun resolve(
        preview: PipPreview,
        approved: Boolean,
        skipped: Boolean,
        startedAt: Long,
        now: Long,
        signatureNow: String,
        lifetimeMs: Long = LIFETIME_MS,
    ): PipApproval {
        if (preview.risk == PipRisk.USER_ONLY) return PipApproval.USER_ONLY
        if (skipped) return PipApproval.SKIPPED
        if (now - startedAt >= lifetimeMs) return PipApproval.EXPIRED
        if (signatureNow != preview.signature) return PipApproval.CHANGED
        if (!approved) return PipApproval.NOT_APPROVED
        return PipApproval.ALLOWED
    }

    /**
     * What the model is told when an action did not run. The wording is the
     * point: a model that reads "nothing was sent" stops trying, and a model
     * that reads an error message invents a workaround.
     */
    fun note(preview: PipPreview, result: PipApproval): String? = when (result) {
        PipApproval.ALLOWED -> null
        PipApproval.USER_ONLY ->
            "STOPPED: “${preview.title}” is a step only the user may take " +
                "(sending, paying, deleting, signing in or granting access). Nothing was sent. " +
                "Tell the user in one line what you were about to do and stop. " +
                "Do not look for another way to do it."
        PipApproval.SKIPPED ->
            "NOT SENT: the user skipped “${preview.title}”. Nothing was sent. " +
                "Do not retry it — take a different route or ask what they want."
        PipApproval.EXPIRED ->
            "NOT SENT: the review of “${preview.title}” expired after " +
                "${LIFETIME_MS / 1000} seconds with no answer, so nothing was sent. " +
                "Ask the user before trying it again."
        PipApproval.CHANGED ->
            "NOT SENT: the screen changed while “${preview.title}” was waiting for approval, " +
                "so the approval no longer applied and nothing was sent. Re-read the screen."
        PipApproval.NOT_APPROVED ->
            "NOT SENT: “${preview.title}” was not approved, so nothing was sent."
    }
}
