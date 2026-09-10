package com.twent.features.agent

/**
 * Real milestone plan object (Artemis Planner/Checker plan-file equivalent,
 * shrunk to on-device size). The model owns the plan contents via the
 * `set_plan` / `mark_milestone` tools; this class owns validation,
 * monotonic-progress enforcement, and snapshot/rollback for the checker gate.
 *
 * Lives in [AgentLoop] (Pro profile); Flash never creates one.
 */
class TaskPlan {

    enum class Status { PENDING, ACTIVE, DONE, FAILED }

    data class Milestone(val text: String, var status: Status = Status.PENDING)

    private val milestones = mutableListOf<Milestone>()
    private var snapshot: List<Status>? = null

    fun isEmpty(): Boolean = milestones.isEmpty()

    fun size(): Int = milestones.size

    fun hasOpenMilestones(): Boolean = milestones.any { it.status == Status.PENDING || it.status == Status.ACTIVE }

    fun doneCount(): Int = milestones.count { it.status == Status.DONE }

    /**
     * Replaces the plan. Validates like Artemis planner validation: 2–8
     * non-blank milestones, no exact consecutive duplicates. Snapshots the
     * previous plan so the checker can roll back. Returns the ack (or the
     * rejection reason) fed back to the model.
     */
    fun replace(items: List<String>): String {
        val clean = items.map { it.trim().take(120) }.filter { it.isNotEmpty() }
            .fold(mutableListOf<String>()) { acc, s ->
                if (acc.lastOrNull() != s) acc.add(s)
                acc
            }
        if (clean.size < 2) {
            return "Plan rejected: need 2–8 concrete milestones, got ${clean.size}. " +
                "Break the task into observable steps (e.g. 'Open X', 'Find Y', 'Confirm Z')."
        }
        if (clean.size > 8) {
            return "Plan rejected: max 8 milestones, got ${clean.size}. Merge the small ones."
        }
        snapshot()
        milestones.clear()
        milestones.addAll(clean.map { Milestone(it) })
        AgentLog.log("PLAN", "set (${milestones.size}):\n" + summary())
        return "Plan recorded (${milestones.size} milestones). Work them one at a time " +
            "and mark each with mark_milestone as it visibly completes."
    }

    /** Marks milestone [index] (0-based). Monotonic: DONE/FAILED stick. */
    fun mark(index: Int, status: Status): String {
        if (index < 0 || index >= milestones.size) {
            return "No milestone $index (plan has ${milestones.size}). See current plan."
        }
        val m = milestones[index]
        if ((m.status == Status.DONE || m.status == Status.FAILED) && status == Status.PENDING) {
            return "Milestone $index is terminal (${m.status}); it cannot go back to pending."
        }
        m.status = status
        AgentLog.log("PLAN", "milestone $index → $status (${doneCount()}/${milestones.size} done)")
        return "Milestone $index (\"${m.text}\") → $status. ${summary()}"
    }

    fun summary(): String = milestones.mapIndexed { i, m -> "$i.[${m.status}] ${m.text}" }
        .joinToString("\n")

    /** Snapshot for the checker gate; [rollback] restores it. */
    fun snapshot() {
        snapshot = milestones.map { it.status }
    }

    fun rollback(): String {
        val snap = snapshot ?: return "Nothing to roll back to."
        if (snap.size != milestones.size) return "Plan shape changed; cannot roll back."
        snap.forEachIndexed { i, s -> milestones[i].status = s }
        AgentLog.log("PLAN", "rolled back to snapshot:\n" + summary())
        return "Plan rolled back to the last verified state:\n" + summary()
    }
}
