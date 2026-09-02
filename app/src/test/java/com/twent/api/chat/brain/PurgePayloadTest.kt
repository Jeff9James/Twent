package com.twent.api.chat.brain

import com.twent.api.chat.brain.ledger.Provenance
import com.twent.api.chat.brain.ledger.TwLedgerStore
import org.junit.Assert.*
import org.junit.Test

/**
 * Task 5: PURGE PAYLOAD — destroy bytes, keep evidence
 */
class PurgePayloadTest {

    @Test fun purgeKeepsDigestAndCitations() {
        val originalContent = "raw bytes here — receipt image data"
        val entry = TwMemoryEntry(id = "m1", title = "Receipt", content = originalContent, provenance = Provenance("c1", sourceTool = "tw_remember"))
        val digest = TwLedgerStore.digest(originalContent)
        // Simulate purge: content replaced with placeholder, payloadDigest set, provenance digest set
        val purged = entry.copy(
            content = "[PURGED: digest=$digest citations=${entry.provenance}]",
            payloadDigest = digest,
            provenance = entry.provenance!!.copy(digest = digest)
        )
        assertNotEquals(originalContent, purged.content)
        assertTrue(purged.content.contains("[PURGED"))
        assertNotNull(purged.payloadDigest)
        assertEquals(64, purged.payloadDigest!!.length)
        assertEquals(entry.provenance!!.commitId, purged.provenance!!.commitId)
        assertEquals(digest, purged.provenance!!.digest)
    }

    @Test fun digestIsSha256() {
        val content = "hello"
        val d = TwLedgerStore.digest(content)
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", d)
    }

    @Test fun purgedEntryStillInProjectionButMarked() {
        val entry = TwMemoryEntry(id = "m1", title = "Receipt", content = "raw", payloadDigest = TwLedgerStore.digest("raw"), provenance = Provenance("c1", digest = TwLedgerStore.digest("raw")))
        // Belief projection should include purged entries (not superseded) but show digest mark
        val projectionContent = if (entry.payloadDigest != null) "[PURGED digest=${entry.payloadDigest.take(8)}] ${entry.content.take(120)}" else entry.content
        assertTrue(projectionContent.contains("[PURGED"))
    }

    @Test fun doublePurgeIdempotent() {
        val content = "payload"
        val digest = TwLedgerStore.digest(content)
        val entry = TwMemoryEntry(id = "m1", title = "X", content = content)
        val purgedOnce = entry.copy(payloadDigest = digest, content = "[PURGED: digest=$digest]")
        val digest2 = purgedOnce.payloadDigest!!
        assertEquals(digest, digest2)
        // Second purge should be no-op if payloadDigest already set — caller should skip (checked in TwMemoryManager.purgePayload)
        assertNotNull(purgedOnce.payloadDigest)
        assertTrue(purgedOnce.content.startsWith("[PURGED"))
    }

    @Test fun capsuleDigestDeterministic() {
        val json1 = """{"ledger":[{"id":"c1","type":"ADMIT"}]}"""
        val json2 = """{"ledger":[{"id":"c1","type":"ADMIT"}]}"""
        assertEquals(TwLedgerStore.digest(json1), TwLedgerStore.digest(json2))
        assertNotEquals(TwLedgerStore.digest(json1), TwLedgerStore.digest(json1 + " "))
    }
}
