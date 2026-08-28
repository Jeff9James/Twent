package com.twent.features.agent

import android.util.Log

/**
 * Detects agent runs that are looping instead of progressing.
 *
 * Port of heybro's [LoopDetection] concept (exact / semantic / stall tiers via a
 * screen hash + action parameters) onto Twent's single-step-per-observation
 * loop. Twent already had a blunt guard — [AgentLoop] stopped only when the
 * full screen text was unchanged for STUCK_LIMIT steps. This adds finer-grained
 * detection and, crucially, a *recovery hint* the model can act on instead of a
 * silent hard stop.
 *
 * Three tiers:
 *  - EXACT:   identical (action name + normalized params) AND identical
 *            structure hash, repeated [EXACT_LIMIT] times. The agent is doing
 *            the literal same thing to the literal same screen.
 *  - SEMANTIC: action name repeats [SEMANTIC_LIMIT] times (params may differ,
 *            e.g. tapping different elements that all fail / no-op). The agent
 *            is hammering one verb against a screen that won't yield.
 *  - STALL:   structure hash unchanged for [STALL_LIMIT] steps regardless of
 *            action variety — the screen simply isn't progressing.
 */
class LoopDetector {

    data class ActionRecord(
        val action: String,
        /** Normalized parameter signature, e.g. "tap:idx=5" or "type:idx=3". */
        val paramSig: String,
        val structureHash: Int,
    )

    sealed interface Result {
        /** No loop detected. */
        object None : Result

        /** Loop detected. [tier] and [suggestion] tell the model how to recover. */
        data class Loop(
            val tier: Tier,
            val suggestion: String,
        ) : Result
    }

    enum class Tier { EXACT, SEMANTIC, STALL }

    private val history = ArrayDeque<ActionRecord>()

    /** Call once per executed action, AFTER the post-action observation. */
    fun record(action: String, paramSig: String, structureHash: Int) {
        history.addLast(ActionRecord(action, paramSig, structureHash))
        while (history.size > MAX_HISTORY) history.removeFirst()
    }

    fun analyze(): Result {
        if (history.isEmpty()) return Result.None
        val last = history.last()

        // EXACT: same action + same params + same screen, repeated.
        val exactStreak = countTailStreak { it.action == last.action && it.paramSig == last.paramSig && it.structureHash == last.structureHash }
        if (exactStreak >= EXACT_LIMIT) {
            return Result.Loop(
                Tier.EXACT,
                "You have repeated the exact action '$actionLabel(last)' on an unchanged " +
                    "screen $exactStreak times. Stop doing it. Change strategy: pick a different " +
                    "element, scroll to reveal hidden content, press back to leave this screen, " +
                    "or use open_url / open_app to reach the target directly.",
            )
        }

        // SEMANTIC: same action verb repeated (screen may differ), params vary.
        val verbStreak = countTailStreak { it.action == last.action }
        if (verbStreak >= SEMANTIC_LIMIT) {
            return Result.Loop(
                Tier.SEMANTIC,
                "You have used '$actionLabel(last)' $verbStreak times in a row without progress. " +
                    "The screen is not responding to this verb. Try a different approach: if " +
                    "tapping keeps failing, scroll or back out; if typing fails, the field may " +
                    "need a different element or a deep link.",
            )
        }

        // STALL: screen structure unchanged across many steps of any kind.
        val stallStreak = countTailStreak { it.structureHash == last.structureHash }
        if (stallStreak >= STALL_LIMIT) {
            return Result.Loop(
                Tier.STALL,
                "The screen has not changed in $stallStreak consecutive actions. The task may " +
                    "be impossible from here, or the UI needs an action you haven't tried " +
                    "(back, home, scroll, or a different app via open_app). Reassess and try " +
                    "something that changes the state.",
            )
        }

        return Result.None
    }

    fun reset() = history.clear()

    private fun countTailStreak(pred: (ActionRecord) -> Boolean): Int {
        var streak = 0
        for (i in history.size - 1 downTo 0) {
            if (pred(history[i])) streak++ else break
        }
        return streak
    }

    private fun actionLabel(rec: ActionRecord): String =
        if (rec.paramSig.isBlank()) rec.action else "${rec.action} (${rec.paramSig})"

    companion object {
        private const val TAG = "LoopDetector"
        private const val MAX_HISTORY = 40
        // Thresholds. Intentionally looser than a hard stop so a healthy run
        // (which naturally repeats a verb while the screen changes) never trips.
        private const val EXACT_LIMIT = 3
        private const val SEMANTIC_LIMIT = 6
        private const val STALL_LIMIT = 10
    }
}
