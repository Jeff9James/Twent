package com.twent.features.agent

/**
 * Lightweight checkpoint-revert, ported from Artemis's Checker rollback
 * (`task_plan.md` snapshot commit/rollback) down to what an on-device single
 * loop can afford: no plan file, no extra LLM calls.
 *
 * A checkpoint pins (step, structure hash, foreground package, message count).
 * Reverting truncates the LLM conversation back to the pinned message count
 * and re-observes, which un-sticks runs where the model has talked itself
 * into a dead end against an unchanged screen.
 *
 * Both profiles checkpoint; they differ only in cadence and revert budget
 * (see AgentLoop: Flash = every 5 steps / 1 revert, Pro = every 3 steps /
 * up to 3 reverts walking back the chain).
 */
data class RunCheckpoint(
    val step: Int,
    val structureHash: Int,
    val packageName: String?,
    val messageCount: Int,
    val note: String,
)

class CheckpointStore(private val maxSize: Int = 6) {

    private val deque = ArrayDeque<RunCheckpoint>()

    fun take(cp: RunCheckpoint) {
        deque.addLast(cp)
        while (deque.size > maxSize) deque.removeFirst()
    }

    fun popLatest(): RunCheckpoint? =
        if (deque.isEmpty()) null else deque.removeLast()

    fun size(): Int = deque.size

    fun clear() {
        deque.clear()
    }
}
