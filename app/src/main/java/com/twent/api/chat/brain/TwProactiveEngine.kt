package com.twent.api.chat.brain

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.twent.api.chat.brain.ledger.GateDecision
import com.twent.api.chat.brain.ledger.TwLedgerStore
import com.twent.ui.main.MainActivity
import com.twent.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Proactive engine — now watch-native with auditable action gate.
 *
 * Evaluation order:
 *  1. Watches via TwWatchManager.evaluate(ledger.readAll()) — includes silence watches.
 *  2. For each fire, ActionGate decides ACT/ASK/DEFER/SILENCE; every decision is appended to ledger gate_history.
 *  3. Only ACT/ASK produce notifications; DEFER/SILENCE are auditable ledger commits (the elegant silence).
 *  4. Fallback: legacy TwFollowUpManager memoryUpcoming for non-migrated installs.
 */
object TwProactiveEngine {

    private const val TAG = "TwProactiveEngine"
    private const val CHANNEL_ID = "twent_proactive"
    private const val NOTIF_ID = 9101
    private const val MAX_NOTIFY_PER_EVALUATION = 1
    private const val STAGED_SUMMARY_COOLDOWN_MS = 6 * 60 * 60 * 1000L
    @Volatile private var lastStagedSummaryMs: Long = 0L

    suspend fun evaluateContextual(context: Context) {
        val prefs = com.twent.data.preferences.DisplayPreferencesManager.getInstance(context)
        val notificationsEnabled = runCatching { prefs.enableReplyNotification.first() }.getOrDefault(false)
        val appInForeground = com.twent.core.application.ActivityLifecycleManager.getCurrentActivity() != null
        // Notify only when the user can actually see it: toggle on, app backgrounded,
        // OS-level notifications allowed. Evaluation + staging ALWAYS run so watches
        // observably fire (gate history, staged runs, Bots & Tasks) even mid-chat.
        val osNotifyEnabled = try {
            NotificationManagerCompat.from(context.applicationContext).areNotificationsEnabled()
        } catch (_: Exception) { false }
        val notifyAllowed = notificationsEnabled && !appInForeground && osNotifyEnabled
        if (!notifyAllowed) {
            AppLogger.d(TAG, "Proactive notify suppressed: enabled=$notificationsEnabled foreground=$appInForeground os=$osNotifyEnabled (evaluate+stage continue)")
        }

        val ledger = TwLedgerStore.getInstance(context)
        val watchManager = TwWatchManager.getInstance(context)
        val ledgerCommits = withContext(Dispatchers.IO) { ledger.readAll() }
        val fires = withContext(Dispatchers.IO) { watchManager.evaluate(ledgerCommits) }

        if (fires.isNotEmpty()) {
            // Evaluate gate for each firing watch; only ACT/ASK notify, but all are logged
            for (fire in fires.take(MAX_NOTIFY_PER_EVALUATION)) {
                val watch = withContext(Dispatchers.IO) { watchManager.getById(fire.watchId) } ?: continue
                val gateDecision = ActionGate.evaluateForWatch(watch, fire.triggeringCommitId ?: watch.id)
                // Auditable gate write — SILENCE is evidence, not a silent drop
                withContext(Dispatchers.IO) {
                    try { ledger.appendGateDecision(gateDecision) } catch (e: Exception) {
                        AppLogger.w(TAG, "Gate append failed: ${e.message}")
                    }
                }
                when (gateDecision.decision) {
                    GateDecision.ACT, GateDecision.ASK -> {
                        val notificationManager = NotificationManagerCompat.from(context.applicationContext)
                        try { ensureChannel(context) } catch (_: Exception) {}
                        try {
                            // Background decides, foreground does: stage the operator run so a tap
                            // opens the agent with the task pre-loaded (idempotent per watch).
                            val stagedId = try {
                                TwStagedRunStore.getInstance(context).stage(
                                    title = watch.title,
                                    description = watch.description,
                                    watchId = watch.id,
                                    extra = mapOf("silence" to fire.isSilenceFire.toString(), "ask" to (gateDecision.decision == GateDecision.ASK).toString())
                                ).id
                            } catch (_: Exception) { null }
                            if (notifyAllowed) {
                                sendWatchNotification(context, notificationManager, watch, fire.isSilenceFire, gateDecision.decision == GateDecision.ASK, stagedId)
                                watchManager.markNotified(watch.id)
                            } else {
                                // Staged but NOT marked notified — a later background tick delivers the ping.
                                AppLogger.d(TAG, "Watch '${watch.title}' fired+staged (${stagedId?.take(8)}), notify deferred (toggle/foreground/OS)")
                            }
                        } catch (e: Exception) {
                            AppLogger.e(TAG, "Failed to send watch notif", e)
                        }
                        if (notifyAllowed) return // only one notification per evaluation
                    }
                    GateDecision.DEFER -> {
                        AppLogger.d(TAG, "Watch ${watch.title} DEFERRED: ${gateDecision.reason}")
                    }
                    GateDecision.SILENCE -> {
                        AppLogger.d(TAG, "Watch ${watch.title} SILENCE (auditable): ${gateDecision.reason}")
                        // Do not notify; silence IS the evidence — recorded in gate_history
                    }
                }
            }
            if (fires.isNotEmpty()) return // all fires were DEFER/SILENCE — auditable, no fallback
        }

        // Fallback: legacy follow-up manager for non-migrated data (notify only if allowed)
        val manager = TwFollowUpManager.getInstance(context)
        val due = withContext(Dispatchers.IO) { manager.getDueNow(topK = MAX_NOTIFY_PER_EVALUATION) }
        if (due.isNotEmpty() && notifyAllowed) {
            val fu = due.first()
            val notificationManager = NotificationManagerCompat.from(context.applicationContext)
            try { ensureChannel(context) } catch (_: Exception) {}
            try {
                sendFollowUpNotification(context, notificationManager, fu)
                manager.markNotified(fu.id)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to send proactive notif", e)
            }
            return
        }

        val upcoming = withContext(Dispatchers.IO) { memoryUpcoming(context) }
        if (upcoming.isNotEmpty() && notifyAllowed) {
            val item = upcoming.first()
            val notificationManager = NotificationManagerCompat.from(context.applicationContext)
            try { ensureChannel(context) } catch (_: Exception) {}
            try {
                sendMemoryNotification(context, notificationManager, item)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to send proactive memory notif", e)
            }
            return
        }

        // Staged-run drain before declaring silence: surface pending operator runs (6h cooldown, notify only if allowed).
        if (notifyAllowed) drainStagedSummary(context)

        AppLogger.d(TAG, "Proactive scan: nothing due (watches=${fires.size}, ledger=${ledgerCommits.size})")
    }

    /**
     * Staged-run drain: if operator runs are staged but nothing else fired, surface a
     * single summary at most every 6h. Background decides, foreground does — the tap
     * deep-links into the agent with the staged task ready.
     */
    private suspend fun drainStagedSummary(context: Context) {
        if (System.currentTimeMillis() - lastStagedSummaryMs < STAGED_SUMMARY_COOLDOWN_MS) return
        val staged = try {
            withContext(Dispatchers.IO) { TwStagedRunStore.getInstance(context).getOpen() }
        } catch (_: Exception) { return }
        if (staged.isEmpty()) return
        lastStagedSummaryMs = System.currentTimeMillis()
        val notificationManager = NotificationManagerCompat.from(context.applicationContext)
        try { ensureChannel(context) } catch (_: Exception) {}
        try {
            val first = staged.first()
            val text = if (staged.size == 1) first.title
            else "${staged.size} tasks waiting: " + staged.take(3).joinToString("; ") { it.title }
            val launchIntent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            launchIntent.putExtra("show_staged", true)
            launchIntent.putExtra("staged_run_id", first.id)
            launchIntent.putExtra("prefill", first.description.ifBlank { first.title })
            val pendingIntent = android.app.PendingIntent.getActivity(
                context,
                NOTIF_ID + 7700,
                launchIntent,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                    android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
                else android.app.PendingIntent.FLAG_UPDATE_CURRENT
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Twent — tasks ready to run")
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setOngoing(false)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()
            notificationManager.notify(NOTIF_ID + 7700, notification)
            AppLogger.d(TAG, "Sent staged summary: ${staged.size} open runs")
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to send staged summary", e)
        }
    }

    private fun memoryUpcoming(context: Context): List<ProactiveItem> {
        return try {
            val memory = runCatching { kotlinx.coroutines.runBlocking { TwMemoryManager.getInstance(context).loadMemory() } }.getOrNull()
                ?: return emptyList()
            val keywords = listOf("deadline", "due", "reminder", "upcoming", "tomorrow", "next week", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
            memory.memories
                .filter { it.supersededBy == null }
                .mapNotNull { entry ->
                    val text = "${entry.title} ${entry.content}".lowercase()
                    val hit = keywords.any { text.contains(it) }
                    if (hit) {
                        ProactiveItem(
                            id = "mem_${entry.id}",
                            title = entry.title,
                            description = entry.content.take(180),
                            priority = entry.importance,
                            dueAt = null,
                            tags = entry.tags
                        )
                    } else null
                }
                .sortedWith(compareByDescending<ProactiveItem> { it.priority }.thenBy { it.title })
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            // Watch fires must actually alert (heads-up), not whisper: DEFAULT importance.
            // Channels created by older builds stay LOW unless deleted + recreated.
            if (existing == null || existing.importance < NotificationManager.IMPORTANCE_DEFAULT) {
                if (existing != null) {
                    try { manager.deleteNotificationChannel(CHANNEL_ID) } catch (_: Exception) {}
                }
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Twent Proactive",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Follow-up reminders and proactive nudges"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun sendFollowUpNotification(
        context: Context,
        notificationManager: NotificationManagerCompat,
        fu: TwFollowUp
    ) {
        val text = buildFollowUpText(fu)
        val launchIntent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pendingIntent = android.app.PendingIntent.getActivity(
            context,
            fu.id.hashCode(),
            launchIntent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            else android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Twent")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        notificationManager.notify(NOTIF_ID + fu.id.hashCode(), notification)
        AppLogger.d(TAG, "Sent proactive notification: ${fu.title}")
    }

    private fun sendWatchNotification(
        context: Context,
        notificationManager: NotificationManagerCompat,
        watch: com.twent.api.chat.brain.ledger.WatchDefinition,
        isSilence: Boolean,
        needsAsk: Boolean,
        stagedRunId: String? = null
    ) {
        val text = buildWatchText(watch, isSilence, needsAsk)
        val launchIntent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Deep link: MainActivity can pre-load the staged run so the agent opens with the task ready.
        if (stagedRunId != null) {
            launchIntent.putExtra("staged_run_id", stagedRunId)
            launchIntent.putExtra("prefill", watch.description.ifBlank { watch.title })
        }
        val pendingIntent = android.app.PendingIntent.getActivity(
            context,
            watch.id.hashCode(),
            launchIntent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            else android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(if (isSilence) "Twent — silence watch fired" else "Twent")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        notificationManager.notify(NOTIF_ID + watch.id.hashCode(), notification)
        AppLogger.d(TAG, "Sent watch notification: ${watch.title} silence=$isSilence ask=$needsAsk")
    }

    private fun sendMemoryNotification(
        context: Context,
        notificationManager: NotificationManagerCompat,
        item: ProactiveItem
    ) {
        val text = buildMemoryText(item)
        val launchIntent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pendingIntent = android.app.PendingIntent.getActivity(
            context,
            item.id.hashCode(),
            launchIntent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            else android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Twent")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        notificationManager.notify(NOTIF_ID + item.id.hashCode(), notification)
        AppLogger.d(TAG, "Sent proactive memory notification: ${item.title}")
    }

    private fun buildFollowUpText(fu: TwFollowUp): String {
        val desc = fu.description.ifBlank { fu.title }
        val whenClause = if (fu.dueAt == null) "" else " due soon"
        val tags = fu.tags.take(3).joinToString("#", prefix = "#")
        val suffix = if (tags.isNotBlank()) " $tags" else ""
        return "$desc$whenClause$suffix"
    }

    private fun buildWatchText(watch: com.twent.api.chat.brain.ledger.WatchDefinition, isSilence: Boolean, needsAsk: Boolean): String {
        val desc = watch.description.ifBlank { watch.title }
        val suffix = if (isSilence) " (no update received — silence watch fired)" else ""
        val askSuffix = if (needsAsk) " [needs confirmation]" else ""
        val tags = watch.tags.take(3).joinToString("#", prefix = "#")
        val tagSuffix = if (tags.isNotBlank()) " $tags" else ""
        return "$desc$suffix$askSuffix$tagSuffix"
    }

    private fun buildMemoryText(item: ProactiveItem): String {
        val desc = item.description.ifBlank { item.title }
        val whenClause = if (item.dueAt == null) "" else " due soon"
        val tags = item.tags.take(3).joinToString("#", prefix = "#")
        val suffix = if (tags.isNotBlank()) " $tags" else ""
        return "$desc$whenClause$suffix"
    }

    /** Called by TwProactiveNudgeEngine for autonomous Proactive nudges (0-1 per tick, gated). */
    fun sendProactiveNotification(
        context: Context,
        title: String,
        description: String,
        reason: String,
        needsAsk: Boolean
    ) {
        val notificationManager = NotificationManagerCompat.from(context.applicationContext)
        try { ensureChannel(context) } catch (_: Exception) {}
        val text = if (reason.isNotBlank()) "$description — $reason" else description
        val styled = if (needsAsk) "$text [needs confirmation]" else text
        val launchIntent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pendingIntent = android.app.PendingIntent.getActivity(
            context, ("proactive:$title").hashCode(), launchIntent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            else android.app.PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(if (needsAsk) "Twent — suggestion" else "Twent")
            .setContentText(styled)
            .setStyle(NotificationCompat.BigTextStyle().bigText(styled))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        notificationManager.notify(NOTIF_ID + ("proactive:$title").hashCode(), notification)
        AppLogger.d(TAG, "Sent Proactive nudge: $title ask=$needsAsk")
    }

    private data class ProactiveItem(
        val id: String,
        val title: String,
        val description: String,
        val priority: Int,
        val dueAt: Long?,
        val tags: List<String>
    )
}
