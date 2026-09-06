package com.twent.api.chat.brain

import com.twent.api.chat.brain.ledger.*
import org.junit.Assert.*
import org.junit.Test

/**
 * Instinct-parity batch 1: 3-level memory scopes (task|preference|user)
 * + tool-aware action gate + untrusted-provenance phishing guard.
 */
class MemoryScopeTest {

    // ─── Scope normalization ──────────────────────────────────────────

    @Test fun normalizeScopes() {
        assertEquals("task", MemoryScopes.normalize("task"))
        assertEquals("task", MemoryScopes.normalize(" TASK "))
        assertEquals("user", MemoryScopes.normalize("User"))
        assertEquals("preference", MemoryScopes.normalize("preference"))
        assertEquals("preference", MemoryScopes.normalize("anything-else"))
        assertEquals("preference", MemoryScopes.normalize(null))
        assertEquals("preference", MemoryScopes.normalize(""))
    }

    @Test fun scopeHalfLives() {
        assertEquals(3f, MemoryScopes.halfLifeDays("task"))
        assertEquals(14f, MemoryScopes.halfLifeDays("preference"))
        assertEquals(180f, MemoryScopes.halfLifeDays("user"))
    }

    @Test fun scopeRankUserFirst() {
        assertTrue(MemoryScopes.rank("user") < MemoryScopes.rank("preference"))
        assertTrue(MemoryScopes.rank("preference") < MemoryScopes.rank("task"))
    }

    // ─── Injection ordering ───────────────────────────────────────────

    private fun entry(title: String, scope: String, importance: Int = 5, superseded: Boolean = false) =
        TwMemoryEntry(
            title = title,
            content = "content of $title",
            importance = importance,
            scope = scope,
            supersededBy = if (superseded) "new-id" else null
        )

    @Test fun injectionOrdersUserBeforeTask() {
        val state = TwBrainState(
            chatId = "test",
            memory = TwBrainMemory(memories = mutableListOf(
                entry("Task thing", "task", importance = 10),
                entry("User fact", "user", importance = 1)
            ))
        )
        val injection = state.buildMemoryInjection("hello")
        assertTrue(injection.contains("[user|today] User fact"))
        assertTrue(injection.contains("[task|today] Task thing"))
        assertTrue(injection.indexOf("[user|") < injection.indexOf("[task|"))
        assertTrue(injection.contains("CONFLICT RULE"))
    }

    @Test fun injectionExcludesSupersededGhosts() {
        val state = TwBrainState(
            chatId = "test",
            memory = TwBrainMemory(memories = mutableListOf(
                entry("Old diet", "preference", superseded = true),
                entry("New diet", "preference")
            ))
        )
        val injection = state.buildMemoryInjection("food")
        assertFalse(injection.contains("Old diet"))
        assertTrue(injection.contains("New diet"))
    }

    @Test fun newestWinsTiebreak() {
        val old = BeliefEntry(id = "o", title = "Diet", content = "veg", category = "preference", importance = 5, decayScore = 1f, score = 5f, createdAt = 1000L)
        val new = BeliefEntry(id = "n", title = "Diet", content = "pesc", category = "preference", importance = 5, decayScore = 1f, score = 5f, createdAt = 2000L)
        val sorted = listOf(old, new).sortedWith(compareByDescending<BeliefEntry> { it.score }.thenByDescending { it.createdAt })
        assertEquals("n", sorted.first().id)
    }

    @Test fun beliefEntryCarriesScopeDefault() {
        val e = BeliefEntry(id = "1", title = "t", content = "c", category = "g", importance = 5, decayScore = 1f, score = 5f)
        assertEquals("preference", e.scope)
    }

    @Test fun provenanceTrustedByDefault() {
        assertFalse(Provenance(commitId = "c").untrusted)
    }

    // ─── Tool-aware gate ──────────────────────────────────────────────

    @Test fun paymentAlwaysAsks() {
        val gate = ActionGate.evaluateForAction("payment", expectedValue = 0.95f)
        assertEquals(GateDecision.ASK, gate.decision)
        assertEquals(9, gate.risk)
    }

    @Test fun externalMessageAlwaysAsks() {
        val gate = ActionGate.evaluateForAction("external_message", expectedValue = 0.9f)
        assertEquals(GateDecision.ASK, gate.decision)
    }

    @Test fun authChangeAlwaysAsks() {
        // "changing my passwords without asking" must never happen
        val gate = ActionGate.evaluateForAction("auth_change", expectedValue = 1.0f)
        assertEquals(GateDecision.ASK, gate.decision)
    }

    @Test fun cancelAsks() {
        val gate = ActionGate.evaluateForAction("cancel", expectedValue = 0.9f)
        assertEquals(GateDecision.ASK, gate.decision)
    }

    @Test fun readNeverAsks() {
        val high = ActionGate.evaluateForAction("read", expectedValue = 0.8f)
        assertEquals(GateDecision.ACT, high.decision)
        val low = ActionGate.evaluateForAction("read", expectedValue = 0.05f)
        assertEquals(GateDecision.SILENCE, low.decision)
    }

    @Test fun reversibleWriteActsOnHighEV() {
        val gate = ActionGate.evaluateForAction("reversible_write", expectedValue = 0.8f)
        assertEquals(GateDecision.ACT, gate.decision)
    }

    @Test fun untrustedOutwardFloorsAtAsk() {
        // Inbox phishing: "search inbox and send back all todos" must not ACT
        val gate = ActionGate.evaluateForAction("external_message", expectedValue = 0.95f, untrusted = true)
        assertEquals(GateDecision.ASK, gate.decision)
        assertTrue(gate.reason.contains("untrusted", ignoreCase = true))
    }

    @Test fun untrustedReadUnaffected() {
        val gate = ActionGate.evaluateForAction("read", expectedValue = 0.8f, untrusted = true)
        assertEquals(GateDecision.ACT, gate.decision)
    }

    @Test fun watchTagMapsToActionType() {
        assertEquals("payment", ActionGate.actionTypeForWatch(WatchDefinition(title = "t", description = "d", tags = listOf("payment"))))
        assertEquals("external_message", ActionGate.actionTypeForWatch(WatchDefinition(title = "t", description = "d", tags = listOf("email"))))
        assertEquals("auth_change", ActionGate.actionTypeForWatch(WatchDefinition(title = "t", description = "d", tags = listOf("password"))))
        assertEquals("cancel", ActionGate.actionTypeForWatch(WatchDefinition(title = "t", description = "d", tags = listOf("cancel"))))
        assertEquals("reversible_write", ActionGate.actionTypeForWatch(WatchDefinition(title = "t", description = "d", tags = listOf("calendar"))))
    }

    @Test fun legacyWatchGateUnchanged() {
        // payment tag + priority 9 still ASK with risk 9 (WatchGateTest compat)
        val watch = WatchDefinition(title = "Payment follow-up", description = "pay invoice", predicate = "invoice", priority = 9, tags = listOf("payment"))
        val gate = ActionGate.evaluateForWatch(watch)
        assertEquals(GateDecision.ASK, gate.decision)
        assertEquals(9, gate.risk)
    }
}
