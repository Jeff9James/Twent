package com.twent.api.chat.brain

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.twent.ui.main.MainActivity
import com.twent.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

object TwProactiveEngine {

    private const val TAG = "TwProactiveEngine"
    private const val CHANNEL_ID = "twent_proactive"
    private const val NOTIF_ID = 9101
    private const val MAX_NOTIFY_PER_EVALUATION = 1

    suspend fun evaluateContextual(context: Context) {
        val prefs = com.twent.data.preferences.DisplayPreferencesManager.getInstance(context)
        val notificationsEnabled = runCatching { prefs.enableReplyNotification.first() }.getOrDefault(false)
        val appInForeground = com.twent.core.application.ActivityLifecycleManager.getCurrentActivity() != null
        if (!notificationsEnabled || appInForeground) {
            AppLogger.d(TAG, "Proactive notify skipped: enabled=$notificationsEnabled foreground=$appInForeground")
            return
        }

        val manager = TwFollowUpManager.getInstance(context)
        val due = withContext(Dispatchers.IO) { manager.getDueNow(topK = MAX_NOTIFY_PER_EVALUATION) }
        if (due.isNotEmpty()) {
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
        if (upcoming.isNotEmpty()) {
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

        AppLogger.d(TAG, "Proactive scan: nothing due")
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
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Twent Proactive",
                    NotificationManager.IMPORTANCE_LOW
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

    private fun buildMemoryText(item: ProactiveItem): String {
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
