package com.twent.features.agent.pip

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.twent.features.agent.ActionExecutor
import com.twent.features.agent.AgentAccessibilityService
import com.twent.features.agent.AgentLog
import com.twent.features.agent.ScreenObserver
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/*
 * Pip interaction model, ported from Freedive (github.com/LarryWg/freedive),
 * MIT License, Copyright (c) 2026 Larry Wang.
 *
 * This is the part that sits between the agent loop and a dispatched action:
 * show what is about to happen, ask when it changes something, recheck the
 * target afterwards, and say so when the result cannot be verified.
 *
 * Freedive keeps this in its ControlRunner around a single-shot plan. Here it
 * wraps Twent's per-step loop, so every tool call in a long run goes through the
 * same three questions: what will this do, may I, and did it work.
 */
/**
 * What the loop may do with one previewed action. [note] is written for the
 * model and is null only when the action was allowed.
 */
data class PipDecision(val approval: PipApproval, val note: String?) {
    val allowed: Boolean get() = approval == PipApproval.ALLOWED
}

class PipSession(
    private val service: AgentAccessibilityService,
    private val quickNavigation: Boolean = true,
) {

    private val cursor = PipCursorOverlay(service)
    private val card = PipReviewCard(service)
    private val main = Handler(Looper.getMainLooper())

    /** Snapshot taken before the action that is currently running. */
    private var before: PipScreen? = null

    /**
     * Preview, and stop for the user when the step needs it.
     *
     * Returns [PipApproval.ALLOWED] when the caller may dispatch. Anything else
     * must not be sent: the caller turns it into the action's result so the
     * model reads why nothing happened instead of assuming it did.
     */
    suspend fun beforeAction(
        executor: ActionExecutor,
        tool: String,
        input: JsonObject,
    ): PipDecision {
        if (PipActions.isSilent(tool)) {
            // Planning, a wait, a screenshot or the end of the run is not a
            // gesture: no cursor, no approval, nothing to verify.
            before = null
            return PipDecision(PipApproval.ALLOWED, null)
        }
        // Right-app check, before anything else: the model chose an index from
        // a snapshot of one app. If a different app owns the screen now, that
        // index may land on a control the user never saw, so nothing is sent.
        // This is the failure a single-shot agent hits most often — the plan is
        // fine, the app underneath it changed.
        val observedPkg = executor.observation.packageName
        val livePkg = runCatching { service.driver.currentPackage }.getOrNull()
        if (observedPkg != null && livePkg != null && observedPkg != livePkg &&
            PipActions.targetsElement(tool)
        ) {
            before = null
            AgentLog.log("PIP", "stale app: snapshot=$observedPkg live=$livePkg tool=$tool")
            return PipDecision(
                PipApproval.CHANGED,
                "NOT SENT: the screen belongs to $livePkg now, not $observedPkg, so the " +
                    "element list this $tool came from is stale. Re-read the screen and " +
                    "choose again.",
            )
        }
        val preview = preview(executor, tool, input)
        before = PipScreen.of(
            executor.observation.packageName,
            executor.observation.structureHash,
            executor.observation.text,
        )
        cursor.point(preview.target, indicate = preview.risk != PipRisk.QUICK)
        AgentLog.log("PIP", "preview ${preview.title} risk=${preview.risk}")

        if (preview.risk == PipRisk.USER_ONLY) {
            cursor.clear()
            AgentLog.log("PIP", "refused user-only step: ${preview.title}")
            return decision(preview, PipApproval.USER_ONLY)
        }
        if (!PipGate.needsUser(preview, quickNavigation)) {
            // A short dwell, not a wait: the point of quick navigation is that
            // the user sees the step and can stop the run, not that they answer
            // every tap.
            delay(QUICK_PREVIEW_MS)
            return PipDecision(PipApproval.ALLOWED, null)
        }
        val startedAt = SystemClock.uptimeMillis()
        val result = awaitReview(executor, preview, startedAt)
        cursor.clear()
        AgentLog.log("PIP", "review ${preview.title} -> $result")
        return decision(preview, result)
    }

    private fun decision(preview: PipPreview, approval: PipApproval): PipDecision =
        PipDecision(approval, PipGate.note(preview, approval))

    /**
     * Check what changed after [tool] ran. The caller appends the note, if any,
     * to the tool result the model reads next.
     */
    fun afterAction(tool: String, observation: ScreenObserver.Observation): String? {
        val start = before ?: return null
        before = null
        val after = PipScreen.of(observation.packageName, observation.structureHash, observation.text)
        val verdict = PipVerifier.verdict(start, after)
        AgentLog.log("PIP", "verify tool=$tool verdict=$verdict")
        return PipVerifier.note(verdict, after, tool)
    }

    fun stop() {
        card.hide()
        cursor.clear()
        before = null
    }

    private suspend fun awaitReview(
        executor: ActionExecutor,
        preview: PipPreview,
        startedAt: Long,
    ): PipApproval = suspendCancellableCoroutine { continuation ->
        val answered = AtomicBoolean(false)
        var ticker: Runnable? = null

        fun settle(approved: Boolean, skipped: Boolean) {
            if (!answered.compareAndSet(false, true)) return
            ticker?.let { main.removeCallbacks(it) }
            card.hide()
            val outcome = PipGate.resolve(
                preview = preview,
                approved = approved,
                skipped = skipped,
                startedAt = startedAt,
                now = SystemClock.uptimeMillis(),
                signatureNow = signatureNow(executor, preview),
            )
            if (continuation.isActive) continuation.resume(outcome)
        }

        card.show(
            preview,
            onAllow = { settle(true, false) },
            onSkip = { settle(false, true) },
        )

        // A review is only valid while the screen it was built for is still
        // there. Freedive re-reads the tree and discards the review when it
        // changed; polling is enough here because a review is a still moment.
        val poll = object : Runnable {
            override fun run() {
                if (answered.get()) return
                if (SystemClock.uptimeMillis() - startedAt >= PipGate.LIFETIME_MS) {
                    settle(false, false)
                    return
                }
                if (signatureNow(executor, preview) != preview.signature) {
                    settle(false, false)
                    return
                }
                main.postDelayed(this, POLL_MS)
            }
        }
        ticker = poll
        main.postDelayed(poll, POLL_MS)

        continuation.invokeOnCancellation {
            answered.set(true)
            ticker?.let { main.removeCallbacks(it) }
            card.hide()
        }
    }

    /**
     * The signature of the target right now, or a marker that says why it is no
     * longer the target the preview described.
     */
    private fun signatureNow(executor: ActionExecutor, preview: PipPreview): String {
        val observed = executor.observation
        val current = runCatching { service.driver.currentPackage }.getOrNull()
        if (current != null && observed.packageName != null && current != observed.packageName) {
            return "left:$current"
        }
        val index = preview.index ?: return preview.signature
        val element = observed.elements[index] ?: return "gone"
        val refreshed = runCatching { element.node.refresh() }.getOrDefault(false)
        if (!refreshed) return "gone"
        val bounds = Rect().also { runCatching { element.node.getBoundsInScreen(it) } }
        val now = PipBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
        val expected = preview.target
        return if (expected != null && now != expected) {
            "moved:${now.left},${now.top},${now.right},${now.bottom}"
        } else {
            preview.signature
        }
    }

    private fun preview(executor: ActionExecutor, tool: String, input: JsonObject): PipPreview {
        val observation = executor.observation
        val index = intArg(input, "index")
        val element = index?.let { observation.elements[it] }
        var bounds = element?.bounds?.let { PipBounds(it.left, it.top, it.right, it.bottom) }
        if (bounds == null && tool == "tap_coordinates") {
            val x = intArg(input, "x")
            val y = intArg(input, "y")
            if (x != null && y != null) bounds = PipBounds(x - 8, y - 8, x + 8, y + 8)
        }
        val label = element?.let(::labelOf) ?: when (tool) {
            "open_app" -> strArg(input, "package")?.substringAfterLast('.')
            "open_url" -> strArg(input, "uri")
            else -> null
        }
        return PipActions.preview(
            tool = tool,
            index = index,
            label = label,
            text = strArg(input, "text"),
            direction = strArg(input, "direction"),
            app = observation.packageName?.substringAfterLast('.'),
            bounds = bounds,
            submit = boolArg(input, "press_enter") == true,
        )
    }

    private fun labelOf(element: ScreenObserver.Element): String? = runCatching {
        element.node.text?.toString()?.takeIf { it.isNotBlank() }
            ?: element.node.contentDescription?.toString()?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun intArg(input: JsonObject, key: String): Int? =
        (input[key] as? JsonPrimitive)?.content?.toIntOrNull()

    private fun boolArg(input: JsonObject, key: String): Boolean? =
        (input[key] as? JsonPrimitive)?.content?.toBooleanStrictOrNull()

    private fun strArg(input: JsonObject, key: String): String? =
        (input[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private companion object {
        /** How long the cursor sits on a quick action before it is dispatched. */
        const val QUICK_PREVIEW_MS = 180L

        /** How often a waiting review rechecks its target. */
        const val POLL_MS = 350L
    }
}
