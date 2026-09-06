package com.twent.api.chat.brain

import org.junit.Assert.*
import org.junit.Test

/**
 * Instinct-parity batch 2: notification → ledger ingest policy + staged runs.
 * Pure JVM — no Android dependencies.
 */
class NotificationIngestTest {

    private val now = 1_000_000_000L

    @Test fun skipsOwnPackage() {
        assertFalse(
            NotificationIngestPolicy.shouldIngest(
                packageName = "com.twent.app",
                text = "Your bill is due tomorrow, pay now please",
                isOngoing = false,
                ownPackage = "com.twent.app",
                nowMs = now,
                lastSeenByKey = emptyMap()
            )
        )
    }

    @Test fun skipsOngoing() {
        assertFalse(
            NotificationIngestPolicy.shouldIngest(
                packageName = "com.music",
                text = "Now playing: a very long song title here",
                isOngoing = true,
                ownPackage = "com.twent.app",
                nowMs = now,
                lastSeenByKey = emptyMap()
            )
        )
    }

    @Test fun skipsShortText() {
        assertFalse(
            NotificationIngestPolicy.shouldIngest(
                packageName = "com.bank",
                text = "Hi",
                isOngoing = false,
                ownPackage = "com.twent.app",
                nowMs = now,
                lastSeenByKey = emptyMap()
            )
        )
    }

    @Test fun acceptsRealNotification() {
        assertTrue(
            NotificationIngestPolicy.shouldIngest(
                packageName = "com.bank",
                text = "OTP 482913 for your login, valid 10 minutes",
                isOngoing = false,
                ownPackage = "com.twent.app",
                nowMs = now,
                lastSeenByKey = emptyMap()
            )
        )
    }

    @Test fun dedupesIdenticalWithinWindow() {
        val text = "Your package arrives today before noon sir"
        val key = NotificationIngestPolicy.ingestKey("com.shop", text)
        val seen = mapOf(key to now)
        // Same text 1 min later → drop
        assertFalse(
            NotificationIngestPolicy.shouldIngest(
                packageName = "com.shop", text = text, isOngoing = false,
                ownPackage = "com.twent.app", nowMs = now + 60_000L, lastSeenByKey = seen
            )
        )
        // Same text 6 min later → accept
        assertTrue(
            NotificationIngestPolicy.shouldIngest(
                packageName = "com.shop", text = text, isOngoing = false,
                ownPackage = "com.twent.app", nowMs = now + 6 * 60_000L, lastSeenByKey = seen
            )
        )
    }

    @Test fun evalThrottle() {
        assertTrue(NotificationIngestPolicy.shouldEvaluate(now, 0L))
        assertFalse(NotificationIngestPolicy.shouldEvaluate(now, now - 60_000L))
        assertTrue(NotificationIngestPolicy.shouldEvaluate(now, now - 6 * 60_000L))
    }

    @Test fun stagedRunDefaults() {
        val run = StagedRun(title = "Pay toll", description = "Toll notice photo")
        assertEquals(StagedRun.STAGED, run.status)
        assertEquals(0, run.attempts)
        assertTrue(run.id.isNotBlank())
        assertTrue(run.createdAt > 0L)
    }
}
