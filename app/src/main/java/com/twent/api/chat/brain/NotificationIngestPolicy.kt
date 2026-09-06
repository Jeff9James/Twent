package com.twent.api.chat.brain

/**
 * Pure policy for notification → ledger ingestion.
 *
 * Notifications are third-party content (phishing-guard: ingested as untrusted)
 * and high-churn (music progress, downloads, nav). This gate keeps the signal
 * high before anything touches the ledger:
 * - skip Twent's own notifications (feedback loop)
 * - skip ongoing notifications (progress bars, players)
 * - skip blank/short text
 * - dedupe identical package+text within [DEDUPE_WINDOW_MS]
 *
 * Pure Kotlin — unit-tested in NotificationIngestPolicyTest.
 */
object NotificationIngestPolicy {

    const val MIN_TEXT_LEN = 8
    const val MAX_TEXT_CHARS = 500
    const val DEDUPE_WINDOW_MS = 5 * 60 * 1000L
    const val EVAL_THROTTLE_MS = 5 * 60 * 1000L

    fun ingestKey(packageName: String, text: String): String {
        val norm = text.trim().lowercase().hashCode().toString(16)
        return "$packageName:$norm"
    }

    /**
     * @param packageName posting app's package
     * @param text merged notification text
     * @param isOngoing ongoing (progress/player) notification
     * @param ownPackage Twent's own package — never ingest (feedback loop)
     * @param nowMs current time millis
     * @param lastSeenByKey ingestKey → last ingest time (caller-owned, prune occasionally)
     */
    fun shouldIngest(
        packageName: String,
        text: String,
        isOngoing: Boolean,
        ownPackage: String,
        nowMs: Long,
        lastSeenByKey: Map<String, Long>
    ): Boolean {
        if (packageName.isBlank()) return false
        if (packageName == ownPackage) return false
        if (isOngoing) return false
        if (text.trim().length < MIN_TEXT_LEN) return false
        val key = ingestKey(packageName, text)
        val last = lastSeenByKey[key] ?: return true
        return nowMs - last >= DEDUPE_WINDOW_MS
    }

    fun shouldEvaluate(nowMs: Long, lastEvalMs: Long): Boolean =
        nowMs - lastEvalMs >= EVAL_THROTTLE_MS
}
