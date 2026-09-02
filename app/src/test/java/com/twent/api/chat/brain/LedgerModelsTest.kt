package com.twent.api.chat.brain

import com.twent.api.chat.brain.ledger.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest

/**
 * Task 1: Ledger & Provenance Foundation
 * Tests: ledger append/read round-trip, digest, provenance chain, gate SILENCE first-class.
 * Pure JVM — no Android Context.
 */
class LedgerModelsTest {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test fun ledgerCommitRoundTrip() {
        val c = LedgerCommit(type = CommitType.ADMIT, payload = "hello", parentIds = emptyList())
        val line = json.encodeToString(c)
        val decoded = json.decodeFromString<LedgerCommit>(line)
        assertEquals(c.id, decoded.id)
        assertEquals(CommitType.ADMIT, decoded.type)
        assertEquals("hello", decoded.payload)
    }

    @Test fun ingestAndAdmitTypesPersist() {
        val ingest = LedgerCommit(type = CommitType.INGEST, payload = "raw screen", digest = TwLedgerStore.digest("raw screen"))
        val admit = LedgerCommit(type = CommitType.ADMIT, payload = "compiled fact", provenance = Provenance(commitId = ingest.id, parentIds = listOf(ingest.id)))
        val line1 = json.encodeToString(ingest)
        val line2 = json.encodeToString(admit)
        val d1 = json.decodeFromString<LedgerCommit>(line1)
        val d2 = json.decodeFromString<LedgerCommit>(line2)
        assertEquals(CommitType.INGEST, d1.type)
        assertEquals(ingest.digest, d1.digest)
        assertEquals(CommitType.ADMIT, d2.type)
        assertNotNull(d2.provenance)
        assertEquals(ingest.id, d2.provenance!!.parentIds.first())
    }

    @Test fun digestDeterministic() {
        val a = TwLedgerStore.digest("hello")
        val b = TwLedgerStore.digest("hello".toByteArray())
        assertEquals(a, b)
        assertEquals(64, a.length) // sha256 hex
        val md = MessageDigest.getInstance("SHA-256").digest("hello".toByteArray()).joinToString("") { "%02x".format(it) }
        assertEquals(md, a)
    }

    @Test fun provenanceCarriesDigest() {
        val p = Provenance(commitId = "c1", parentIds = listOf("p1", "p2"), sourceTool = "tw_remember", digest = TwLedgerStore.digest("payload"))
        val line = json.encodeToString(p)
        val decoded = json.decodeFromString<Provenance>(line)
        assertEquals("c1", decoded.commitId)
        assertEquals(2, decoded.parentIds.size)
        assertEquals(64, decoded.digest!!.length)
    }

    @Test fun gateSilenceIsFirstClass() {
        val decision = ActionGateDecision(watchId = "w1", ledgerCommitId = "c1", decision = GateDecision.SILENCE, risk = 1, reversibility = "reversible", authority = "authorized", reason = "EV 0.05 -> SILENCE")
        val line = json.encodeToString(decision)
        val decoded = json.decodeFromString<ActionGateDecision>(line)
        assertEquals(GateDecision.SILENCE, decoded.decision)
        assertEquals("w1", decoded.watchId)
    }

    @Test fun watchDefinitionSerialization() {
        val w = WatchDefinition(title = "Callback", description = "If silent by Thu escalate", predicate = "callback", silenceWindowMs = 172800000L, priority = 7, tags = listOf("followup"))
        val line = json.encodeToString(w)
        val decoded = json.decodeFromString<WatchDefinition>(line)
        assertEquals("Callback", decoded.title)
        assertEquals(172800000L, decoded.silenceWindowMs)
        assertEquals(7, decoded.priority)
    }

    @Test fun beliefProjectionRoundTrip() {
        val entry = BeliefEntry(id = "m1", title = "User likes X", content = "prefers X", category = "general", importance = 7, decayScore = 0.9f, score = 6.3f, provenance = Provenance("c1"), payloadDigest = null)
        val proj = BeliefProjection(entries = listOf(entry), totalAdmitted = 1, supersededCount = 0)
        val line = json.encodeToString(proj)
        val decoded = json.decodeFromString<BeliefProjection>(line)
        assertEquals(1, decoded.entries.size)
        assertEquals("m1", decoded.entries.first().id)
        assertEquals(6.3f, decoded.entries.first().score, 0.01f)
    }
}
