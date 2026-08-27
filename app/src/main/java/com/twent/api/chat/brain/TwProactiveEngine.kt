package com.twent.api.chat.brain

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.twent.R
import com.twent.data.preferences.DisplayPreferencesManager
import com.twent.ui.main.MainActivity
import com.twent.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Proactive engine: decides whether to notify the user from follow-ups.
 *
 * Constraints:
 * - Only uses existing notification permission + existing notification patterns.
 * - No new permission requests (location/calendar/etc.) are required.
 * - Respects existing notification toggle and foreground-app gating.
 */
object TwProactiveEngine {

    private const val TAG = "TwProactiveEngine"
    private const val CHANNEL_ID = "twent_proactive"
    private const val NOTIF_ID = 9101
    private const val MAX_NOTIFY_PER_EVALUATION = 1

    suspend fun evaluateContextual(context: Context) {
        val prefs = DisplayPreferencesManager.getInstance(context)
        val notificationsEnabled = runCatching { prefs.enableReplyNotification.first() }.getOrDefault(false)
        val appInForeground = com.twent.core.application.ActivityLifecycleManager.getCurrentActivity() != null
        if (!notificationsEnabled || appInForeground) {
            AppLogger.d(TAG, "Proactive notify skipped: enabled=$notificationsEnabled foreground=$appInForeground")
            return
        }

        val candidate = withContext(Dispatchers.IO) {
            val manager = TwFollowUpManager.getInstance(context)
            val due = manager.getDueNow(topK = MAX_NOTIFY_PER_EVALUATION)
            if (due.isNotEmpty()) {
                due.first()
            } else {
                val upcoming = memoryUpcoming(context)
                if (upcoming.isNotEmpty()) upcoming.first() else null
            }
        }

        if (candidate == null) {
            AppLogger.d(TAG, "Proactive scan: nothing due")
            return
        }

        val notificationManager = NotificationManagerCompat.from(context.applicationContext)
        try {
            ensureChannel(context)
        } catch (_: Exception) {}

        try {
            sendProactiveNotification(context, notificationManager, candidate)
            (candidate as? com.twent.api.chat.brain.TwFollowUp)?.let {
                com.twent.api.chat.brain.TwFollowUpManager.getInstance(context).markNotified(it.id)
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to send proactive notif", e)
        }
    }

    private fun memoryUpcoming(context: Context): List<ProactiveItem> {
        return try {
            val memory = runCatching { com.twent.api.chat.brain.TwMemoryManager.getInstance(context).loadMemory() }.getOrNull()
                ?: return emptyList()
            val keywords = listOf("deadline", "due", "reminder", "upcoming", "tomorrow", "next week", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")
            val items = memory.memories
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
            items.sortedWith(compareByDescending<ProactiveItem> { it.priority }.thenBy { it.title })
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(android.app.NotificationManager::class.java)
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = androidx.core.app.NotificationChannel(
                    CHANNEL_ID,
                    "Twent Proactive",
                    android.app.NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Follow-up reminders and proactive nudges"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun sendProactiveNotification(
        context: Context,
        notificationManager: NotificationManagerCompat,
        item: ProactiveItem
    ) {
        val launchIntent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pendingIntent = PendingIntent.getActivity(
            context,
            item.id.hashCode(),
            launchIntent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            else PendingIntent.FLAG_UPDATE_CURRENT
        )

        val text = buildProactiveText(item)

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
        AppLogger.d(TAG, "Sent proactive notification: ${item.title}")
    }

    private fun buildProactiveText(item: ProactiveItem): String {
        val desc = item.description.ifBlank { item.title }
        val whenClause = if (item.dueAt == null) "" else " due soon"
        val tags = item.tags.take(3).joinToString("#", prefix = "#")
        val suffix = if (tags.isNotBlank()) " $tags" else ""
        return "$desc$whenClause$suffix"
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
