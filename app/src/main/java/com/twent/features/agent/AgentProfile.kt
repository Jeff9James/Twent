package com.twent.features.agent

/**
 * Flash / Pro execution profiles, ported from Artemis's Execution Pipeline.
 *
 * - FLASH: the current reactive observe→act loop. One LLM call per step,
 *   best for short deterministic tasks (~25 steps). Default.
 * - PRO: same loop plus milestone planning, per-step validation with
 *   checkpoint revert, and checker reminders. For long-horizon or
 *   failure-prone tasks (100+ steps). Costs more LLM calls per step.
 *
 * The router is heuristic and provider-agnostic: it looks only at the task
 * text, never at which model is configured. [AgentLoop] can also escalate
 * mid-run via [shouldEscalateToPro] when the run proves harder than routed.
 */
enum class AgentProfile {
    FLASH,
    PRO,
}

object AgentRouter {

    private val COMPLEX_MARKERS = listOf(
        " then ", "book", "order", "schedule", "compare", "research",
        "across", "itinerary", "invoice", "report", "multi", "plan ",
        "reserve", "subscribe",
    )

    /** Route a fresh task to FLASH or PRO from its text alone. */
    fun route(task: String): AgentProfile {
        if (task.length > 220) return AgentProfile.PRO
        val padded = " ${task.lowercase()} "
        if (COMPLEX_MARKERS.any { padded.contains(it) }) return AgentProfile.PRO
        return AgentProfile.FLASH
    }

    /** Steps after which a FLASH run that hasn't finished is suspicious. */
    const val FLASH_STEP_BUDGET = 25

    /** Consecutive sparse observations that mean the tree isn't cooperating. */
    const val SPARSE_ESCALATE_STREAK = 3

    /**
     * Mid-run escalation: the run looked simple at route time but is proving
     * long or perceptually stuck. Cheap integer checks, no LLM call.
     */
    fun shouldEscalateToPro(steps: Int, sparseStreak: Int): Boolean =
        steps > FLASH_STEP_BUDGET || sparseStreak >= SPARSE_ESCALATE_STREAK
}
