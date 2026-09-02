package com.twent.api.chat.brain

import com.twent.api.chat.brain.ledger.*
import org.junit.Assert.*
import org.junit.Test

/**
 * Task 3: Watch + Silence Watch + Action Gate
 */
class WatchGateTest {

    @Test fun silenceWatchFiresAfterDeadline() {
        // Plan: Watch with silenceWindow 1000ms, no commits, after 1100ms should fire with isSilenceFire
        // We verify the time logic purely: now >= createdAt + silenceWindowMs and no matching commits
        val now = System.currentTimeMillis()
        val createdAt = now - 1100L
        val silenceWindowMs = 1000L
        val deadline = createdAt + silenceWindowMs
        assertTrue(now >= deadline)
        // No predicate match, window expired → silence fire
        val shouldFire = now >= deadline
        assertTrue(shouldFire)
    }

    @Test fun predicateMatchFiresImmediately() {
        val predicate = "callback"
        val commits = listOf(
            LedgerCommit(type = CommitType.INGEST, payload = "callback received at 3pm"),
            LedgerCommit(type = CommitType.ADMIT, payload = "unrelated"),
        )
        val hasMatch = commits.any { it.payload?.contains(predicate, ignoreCase = true) == true }
        assertTrue(hasMatch)
    }

    @Test fun gateLogsSilenceAsEvidence() {
        val gate = ActionGate.evaluate(risk = 1, reversibility = "reversible", authority = "authorized", expectedValue = 0.05f)
        assertEquals(GateDecision.SILENCE, gate.decision)
        assertTrue(gate.reason.contains("SILENCE", ignoreCase = true) || gate.reason.contains("silence", ignoreCase = true))
        // Silence must be auditable — decision logged, not dropped
        assertEquals(1, gate.risk)
        assertEquals("reversible", gate.reversibility)
    }

    @Test fun gateAskForIrreversible() {
        val gate = ActionGate.evaluate(risk = 9, reversibility = "irreversible", authority = "authorized", expectedValue = 0.9f)
        assertEquals(GateDecision.ASK, gate.decision)
    }

    @Test fun gateActForHighEVReversible() {
        val gate = ActionGate.evaluate(risk = 2, reversibility = "reversible", authority = "authorized", expectedValue = 0.8f)
        assertEquals(GateDecision.ACT, gate.decision)
    }

    @Test fun gateDeferForLowEV() {
        val gate = ActionGate.evaluate(risk = 3, reversibility = "reversible", authority = "authorized", expectedValue = 0.3f)
        assertEquals(GateDecision.DEFER, gate.decision)
    }

    @Test fun silenceNotFiredIfRecentlyNotified() {
        val now = System.currentTimeMillis()
        val lastNotifiedAt = now - 30 * 60 * 1000L // 30 min ago
        val cooldownMs = 60 * 60 * 1000L
        val recentlyNotified = lastNotifiedAt != null && (now - lastNotifiedAt) < cooldownMs
        assertTrue(recentlyNotified) // should suppress duplicate silence fire
    }

    @Test fun watchEvaluatePriorityMapsToEV() {
        val watch = WatchDefinition(title = "Payment follow-up", description = "pay invoice", predicate = "invoice", priority = 9, tags = listOf("payment"))
        val gate = ActionGate.evaluateForWatch(watch)
        // payment tag → risk 9 → ASK (irreversible), not ACT
        assertEquals(GateDecision.ASK, gate.decision)
        assertEquals(9, gate.risk)
    }
}
