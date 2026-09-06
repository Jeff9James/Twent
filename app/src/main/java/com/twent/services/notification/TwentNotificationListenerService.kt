package com.twent.services.notification

import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.twent.core.tools.NotificationData
import com.twent.api.chat.brain.NotificationIngestPolicy
import com.twent.api.chat.brain.TwProactiveEngine
import com.twent.api.chat.brain.ledger.TwLedgerStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

object TwentNotificationStore {
    private data class Entry(
        val key: String,
        val packageName: String,
        val text: String,
        val timestamp: Long,
        val isOngoing: Boolean
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>()

    fun upsert(sbn: StatusBarNotification) {
        val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            sbn.key
        } else {
            "${sbn.packageName}:${sbn.id}:${sbn.tag ?: ""}"
        }

        val notification = sbn.notification
        val text = extractText(notification)
        val isOngoing = sbn.isOngoing || (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0

        val entry = Entry(
            key = key,
            packageName = sbn.packageName ?: "",
            text = text,
            timestamp = sbn.postTime,
            isOngoing = isOngoing
        )

        synchronized(lock) {
            entries[key] = entry
            if (entries.size > 200) {
                val toRemove = entries.entries.iterator().next().key
                entries.remove(toRemove)
            }
        }
    }

    /** Merged title+text for a posted notification without storing — feeds the brain ingest path. */
    fun peekText(sbn: StatusBarNotification): String = extractText(sbn.notification)

    fun remove(sbn: StatusBarNotification) {
        val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            sbn.key
        } else {
            "${sbn.packageName}:${sbn.id}:${sbn.tag ?: ""}"
        }

        synchronized(lock) {
            entries.remove(key)
        }
    }

    fun snapshot(limit: Int, includeOngoing: Boolean): List<NotificationData.Notification> {
        val safeLimit = limit.coerceAtLeast(0)

        synchronized(lock) {
            return entries.values
                .asSequence()
                .filter { includeOngoing || !it.isOngoing }
                .sortedByDescending { it.timestamp }
                .take(safeLimit)
                .map {
                    NotificationData.Notification(
                        packageName = it.packageName,
                        text = it.text,
                        timestamp = it.timestamp
                    )
                }
                .toList()
        }
    }

    private fun extractText(notification: Notification): String {
        val parts = ArrayList<String>(4)
        val extras = notification.extras

        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        if (title.isNotBlank()) parts.add(title)

        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (text.isNotBlank()) parts.add(text)

        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        if (bigText.isNotBlank()) parts.add(bigText)

        val lines = extras?.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        lines?.forEach { cs ->
            val line = cs?.toString()?.trim().orEmpty()
            if (line.isNotBlank()) parts.add(line)
        }

        val merged = parts.distinct().joinToString("\n").trim()
        if (merged.isNotBlank()) return merged

        val ticker = notification.tickerText?.toString()?.trim().orEmpty()
        return ticker
    }
}

class TwentNotificationListenerService : NotificationListenerService() {

    // Brain ingest path: notifications are third-party content (untrusted) and high-churn.
    // Never block the system binder thread — gate synchronously (cheap), ingest async (IO).
    private val brainScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ingestLock = Any()
    private val lastSeenByKey = LinkedHashMap<String, Long>()
    @Volatile private var lastEvalMs: Long = 0L

    override fun onListenerConnected() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                activeNotifications?.forEach { TwentNotificationStore.upsert(it) }
            } catch (_: Exception) {
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        TwentNotificationStore.upsert(sbn)
        onNotificationForBrain(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        TwentNotificationStore.remove(sbn)
    }

    override fun onDestroy() {
        try { brainScope.cancel() } catch (_: Exception) {}
        super.onDestroy()
    }

    /**
     * Notification → ledger wire: every qualifying post becomes an INGEST commit
     * (untrusted provenance — phishing guard), then a throttled proactive evaluation
     * lets watches/nudges react to the delta. Own + ongoing + duplicate posts are
     * dropped by [NotificationIngestPolicy] before any IO happens.
     */
    private fun onNotificationForBrain(sbn: StatusBarNotification) {
        val pkg = try { sbn.packageName } catch (_: Exception) { null } ?: return
        val isOngoing = try { sbn.isOngoing } catch (_: Exception) { false }
        val text = try { TwentNotificationStore.peekText(sbn) } catch (_: Exception) { "" } ?: ""
        val now = System.currentTimeMillis()
        val key: String
        val fireEval: Boolean
        synchronized(ingestLock) {
            if (!NotificationIngestPolicy.shouldIngest(pkg, text, isOngoing, packageName, now, lastSeenByKey)) return
            key = NotificationIngestPolicy.ingestKey(pkg, text)
            lastSeenByKey[key] = now
            if (lastSeenByKey.size > 300) {
                val oldest = lastSeenByKey.entries.minByOrNull { it.value }?.key
                if (oldest != null) lastSeenByKey.remove(oldest)
            }
            fireEval = NotificationIngestPolicy.shouldEvaluate(now, lastEvalMs)
            if (fireEval) lastEvalMs = now
        }
        val appCtx = applicationContext
        brainScope.launch {
            try {
                val ledger = TwLedgerStore.getInstance(appCtx)
                ledger.ensureCreated()
                ledger.appendIngest(text.take(NotificationIngestPolicy.MAX_TEXT_CHARS), "notification:$pkg", untrusted = true)
            } catch (_: Exception) {}
            if (fireEval) {
                try { TwProactiveEngine.evaluateContextual(appCtx) } catch (_: Exception) {}
            }
        }
    }
}
