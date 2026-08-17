package com.twent.api.chat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.IBinder
import com.twent.util.AppLogger
import androidx.core.app.NotificationCompat
import com.twent.R

import com.twent.core.chat.AIMessageManager
import com.twent.core.application.ActivityLifecycleManager
import com.twent.core.application.ForegroundServiceCompat
import com.twent.data.preferences.DisplayPreferencesManager
import com.twent.util.WaifuMessageProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.FileInputStream
import java.io.InputStream

/** \u524d\u53f0\u670d\u52a1\uff0c\u7528\u4e8e\u5728AI\u8fdb\u884c\u957f\u65f6\u95f4\u5904\u7406\u65f6\u4fdd\u6301\u5e94\u7528\u6d3b\u8dc3\uff0c\u9632\u6b62\u88ab\u7cfb\u7edf\u6740\u6b7b\u3002 \u8be5\u670d\u52a1\u4e0d\u6267\u884c\u5b9e\u9645\u5de5\u4f5c\uff0c\u4ec5\u901a\u8fc7\u663e\u793a\u4e00\u4e2a\u6301\u4e45\u901a\u77e5\u6765\u63d0\u5347\u5e94\u7528\u7684\u8fdb\u7a0b\u4f18\u5148\u7ea7\u3002 */
class AIForegroundService : Service() {

    companion object {
        private const val TAG = "AIForegroundService"
        private const val NOTIFICATION_ID = 1
        private const val REPLY_NOTIFICATION_ID = 2001
        private const val CHANNEL_ID = "AI_SERVICE_CHANNEL"
        private const val REPLY_CHANNEL_ID = "AI_REPLY_CHANNEL"

        private const val ACTION_CANCEL_CURRENT_OPERATION = "com.twent.action.CANCEL_CURRENT_OPERATION"
        private const val REQUEST_CODE_CANCEL_CURRENT_OPERATION = 9002

        private const val ACTION_EXIT_APP = "com.twent.action.EXIT_APP"
        private const val REQUEST_CODE_EXIT_APP = 9003

        private const val ACTION_ENSURE_MICROPHONE_FOREGROUND =
            "com.twent.action.ENSURE_MICROPHONE_FOREGROUND"

        // \u9759\u6001\u6807\u5fd7\uff0c\u7528\u4e8e\u4ece\u5916\u90e8\u68c0\u67e5\u670d\u52a1\u662f\u5426\u6b63\u5728\u8fd0\u884c
        val isRunning = java.util.concurrent.atomic.AtomicBoolean(false)

        // Intent extras keys
        const val EXTRA_CHARACTER_NAME = "extra_character_name"
        const val EXTRA_REPLY_CONTENT = "extra_reply_content"
        const val EXTRA_AVATAR_URI = "extra_avatar_uri"
        const val EXTRA_STATE = "extra_state"
        const val STATE_RUNNING = "running"
        const val STATE_IDLE = "idle"

        fun ensureMicrophoneForeground(context: Context) {
            val intent = Intent(context, AIForegroundService::class.java).apply {
                action = ACTION_ENSURE_MICROPHONE_FOREGROUND
            }
            try {
                if (isRunning.get()) {
                    context.startService(intent)
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        context.startForegroundService(intent)
                    } else {
                        context.startService(intent)
                    }
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "Failed to request microphone foreground", e)
            }
        }
    }

    // \u5b58\u50a8\u901a\u77e5\u4fe1\u606f
    private var characterName: String? = null
    private var replyContent: String? = null
    private var avatarUri: String? = null
    private var isAiBusy: Boolean = false

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        isRunning.set(true)
        AppLogger.d(TAG, "AI \u524d\u53f0\u670d\u52a1\u521b\u5efa\u3002")
        createNotificationChannel()
        val notification = createNotification()
        try {
            ForegroundServiceCompat.startForeground(
                service = this,
                notificationId = NOTIFICATION_ID,
                notification = notification,
                types = ForegroundServiceCompat.buildTypes(dataSync = true)
            )
            AppLogger.d(TAG, "AI \u524d\u53f0\u670d\u52a1\u5df2\u542f\u52a8\u3002")
        } catch (e: android.app.ForegroundServiceStartNotAllowedException) {
            // Android 14+ enforces a 6-hour cumulative time limit for dataSync foreground services.
            // When exhausted, we cannot start as foreground — fall back to non-foreground start.
            AppLogger.w(TAG, "dataSync time limit exhausted, falling back to microphone-type foreground", e)
            var started = false
            try {
                ForegroundServiceCompat.startForeground(
                    service = this,
                    notificationId = NOTIFICATION_ID,
                    notification = notification,
                    types = ForegroundServiceCompat.buildTypes(dataSync = false, microphone = true)
                )
                AppLogger.d(TAG, "AI 前台服务以microphone类型启动（dataSync限额已用完）。")
            } catch (e2: Exception) {
                AppLogger.e(TAG, "fallback startForeground also failed, stopping service", e2)
                isRunning.set(false)
                stopSelf()
            }
        } catch (e: SecurityException) {
            AppLogger.e(TAG, "SecurityException starting foreground service", e)
            isRunning.set(false)
            stopSelf()
        }
    }

    private fun hasRecordAudioPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private suspend fun tryPromoteToMicrophoneForeground(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        if (!hasRecordAudioPermission()) return false

        var waitedMs = 0L
        while (waitedMs < 3500L && ActivityLifecycleManager.getCurrentActivity() == null) {
            kotlinx.coroutines.delay(150)
            waitedMs += 150
        }

        if (ActivityLifecycleManager.getCurrentActivity() == null) {
            AppLogger.w(TAG, "promote microphone foreground skipped: app not in foreground")
            return false
        }

        val types = ForegroundServiceCompat.buildTypes(dataSync = true, microphone = true)
        return try {
            ForegroundServiceCompat.startForeground(
                service = this,
                notificationId = NOTIFICATION_ID,
                notification = createNotification(),
                types = types
            )
            true
        } catch (e: SecurityException) {
            AppLogger.e(TAG, "promote microphone foreground failed: ${e.message}", e)
            false
        } catch (e: android.app.ForegroundServiceStartNotAllowedException) {
            AppLogger.e(TAG, "promote microphone foreground failed (time limit): ${e.message}", e)
            false
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_EXIT_APP) {
            isRunning.set(false)
            isAiBusy = false

            try {
                AIMessageManager.cancelCurrentOperation()
            } catch (e: Exception) {
                AppLogger.e(TAG, "\u9000\u51fa\u65f6\u53d6\u6d88\u5f53\u524dAI\u4efb\u52a1\u5931\u8d25: ${e.message}", e)
            }

            try {
                val activity = ActivityLifecycleManager.getCurrentActivity()
                activity?.runOnUiThread {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        activity.finishAndRemoveTask()
                    } else {
                        activity.finish()
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "\u9000\u51fa\u65f6\u5173\u95ed\u524d\u53f0\u754c\u9762\u5931\u8d25: ${e.message}", e)
            }

            try {
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                manager.cancel(NOTIFICATION_ID)
                manager.cancel(REPLY_NOTIFICATION_ID)
            } catch (e: Exception) {
                AppLogger.e(TAG, "\u9000\u51fa\u65f6\u53d6\u6d88\u901a\u77e5\u5931\u8d25: ${e.message}", e)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                @Suppress("DEPRECATION")
                stopForeground(Service.STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }

            stopSelf()
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_ENSURE_MICROPHONE_FOREGROUND) {
            serviceScope.launch {
                try {
                    tryPromoteToMicrophoneForeground()
                } catch (e: Exception) {
                    AppLogger.w(TAG, "ensure microphone foreground failed", e)
                }
            }
            return START_NOT_STICKY
        }

        if (intent?.action == ACTION_CANCEL_CURRENT_OPERATION) {
            try {
                AIMessageManager.cancelCurrentOperation()
                // \u7acb\u5373\u5237\u65b0\u901a\u77e5\u72b6\u6001\uff08\u771f\u6b63\u7684\u72b6\u6001\u91cd\u7f6e\u7531 EnhancedAIService.cancelConversation/stopAiService \u5b8c\u6210\uff09
                isAiBusy = false
            } catch (e: Exception) {
                AppLogger.e(TAG, "\u53d6\u6d88\u5f53\u524dAI\u4efb\u52a1\u5931\u8d25: ${e.message}", e)
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(NOTIFICATION_ID, createNotification())
            return START_NOT_STICKY
        }

        // \u4eceIntent\u4e2d\u63d0\u53d6\u901a\u77e5\u4fe1\u606f
        intent?.let {
            characterName = it.getStringExtra(EXTRA_CHARACTER_NAME)
            replyContent = it.getStringExtra(EXTRA_REPLY_CONTENT)
            avatarUri = it.getStringExtra(EXTRA_AVATAR_URI)
            AppLogger.d(TAG, "\u6536\u5230\u901a\u77e5\u6570\u636e - \u89d2\u8272: $characterName, \u5185\u5bb9\u957f\u5ea6: ${replyContent?.length}, \u5934\u50cf: $avatarUri")

            val state = it.getStringExtra(EXTRA_STATE)
            if (state != null) {
                isAiBusy = state == STATE_RUNNING
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                manager.notify(NOTIFICATION_ID, createNotification())
                if (!isAiBusy) {
                    sendReplyNotificationIfEnabled()
                }
            }
        }

        // \u8fd4\u56de START_NOT_STICKY \u8868\u793a\u5982\u679c\u670d\u52a1\u88ab\u6740\u6b7b\uff0c\u7cfb\u7edf\u4e0d\u9700\u8981\u5c1d\u8bd5\u91cd\u542f\u5b83\u3002
        // \u56e0\u4e3a\u670d\u52a1\u7684\u751f\u547d\u5468\u671f\u7531 EnhancedAIService \u7cbe\u786e\u63a7\u5236\u3002
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning.set(false)

        AppLogger.d(TAG, "AI 前台服务已销毁。")
    }

    /**
     * Android 15+ (targetSdk 35+): the system tracks a rolling 6-hour budget for
     * dataSync foreground services per app. When the budget is exhausted the system
     * calls this callback, demotes the service out of foreground state, and the app
     * MUST call stopSelf() within a few seconds — otherwise the system throws
     * RemoteServiceException$ForegroundServiceDidNotStopInTimeException and the
     * process is killed. Stop cleanly here; EnhancedAIService will restart the
     * service (as non-foreground if needed) when the next AI operation begins.
     */
    override fun onTimeout(startId: Int, type: Int) {
        super.onTimeout(startId, type)
        AppLogger.w(TAG, "dataSync FGS time limit exhausted (startId=$startId, type=$type) - stopping service")
        isRunning.set(false)
        isAiBusy = false
        try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.cancel(NOTIFICATION_ID)
            manager.cancel(REPLY_NOTIFICATION_ID)
        } catch (e: Exception) {
            AppLogger.e(TAG, "cancel notifications on FGS timeout failed: ${e.message}", e)
        }
        stopSelf()
    }

    override fun onBind(intent: Intent?): IBinder? {
        // \u8be5\u670d\u52a1\u662f\u542f\u52a8\u670d\u52a1\uff0c\u4e0d\u63d0\u4f9b\u7ed1\u5b9a\u529f\u80fd\u3002
        return null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channelName = getString(R.string.service_operit_running)
            val replyChannelName = getString(R.string.service_chat_complete_reminder)
            val serviceChannel =
                    NotificationChannel(
                            CHANNEL_ID,
                            channelName,
                            NotificationManager.IMPORTANCE_LOW // \u4f4e\u91cd\u8981\u6027\uff0c\u907f\u514d\u6253\u6270\u7528\u6237
                    )
                    .apply {
                        description = getString(R.string.service_keep_background)
                    }

            val replyChannel =
                    NotificationChannel(
                            REPLY_CHANNEL_ID,
                            replyChannelName,
                            NotificationManager.IMPORTANCE_HIGH
                    )
                    .apply {
                        description = getString(R.string.service_notify_when_complete)
                    }
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(serviceChannel)
            manager.createNotificationChannel(replyChannel)
        }
    }

    private fun createNotification(): Notification {
        // \u4e3a\u4e86\u7b80\u5355\u8d77\u89c1\uff0c\u4f7f\u7528\u4e00\u4e2a\u5b89\u5353\u5185\u7f6e\u56fe\u6807\u3002
        // \u5728\u5b9e\u9645\u9879\u76ee\u4e2d\uff0c\u5e94\u66ff\u6362\u4e3a\u5e94\u7528\u7684\u81ea\u5b9a\u4e49\u56fe\u6807\u3002
        val title =
            if (isAiBusy) {
                characterName ?: getString(R.string.service_operit_running)
            } else {
                getString(R.string.service_operit_running)
            }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(getString(R.string.service_operit_running))
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true) // \u4f7f\u901a\u77e5\u4e0d\u53ef\u88ab\u7528\u6237\u6e05\u9664

        val contentIntent = packageManager.getLaunchIntentForPackage(packageName)
        if (contentIntent != null) {
            val contentPendingIntent = PendingIntent.getActivity(
                this,
                0,
                contentIntent,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
            )
            builder.setContentIntent(contentPendingIntent)
        }

        val exitIntent = Intent(this, AIForegroundService::class.java).apply {
            action = ACTION_EXIT_APP
        }
        val exitPendingIntent = PendingIntent.getService(
            this,
            REQUEST_CODE_EXIT_APP,
            exitIntent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        )

        builder.addAction(
            android.R.drawable.ic_menu_close_clear_cancel,
            getString(R.string.service_exit),
            exitPendingIntent
        )

        if (isAiBusy) {
            val cancelIntent = Intent(this, AIForegroundService::class.java).apply {
                action = ACTION_CANCEL_CURRENT_OPERATION
            }
            val pendingIntent = PendingIntent.getService(
                this,
                REQUEST_CODE_CANCEL_CURRENT_OPERATION,
                cancelIntent,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
            )

            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.service_stop),
                pendingIntent
            )
        }

        return builder.build()
    }

    /**
     * \u5982\u679c\u7528\u6237\u542f\u7528\u4e86\u56de\u590d\u901a\u77e5\uff0c\u5219\u53d1\u9001AI\u56de\u590d\u5b8c\u6210\u901a\u77e5
     */
    private fun sendReplyNotificationIfEnabled() {
        try {
            AppLogger.d(TAG, "\u68c0\u67e5\u662f\u5426\u9700\u8981\u53d1\u9001\u56de\u590d\u901a\u77e5...")

            // \u68c0\u67e5\u5e94\u7528\u662f\u5426\u5728\u524d\u53f0
            val isAppInForeground = ActivityLifecycleManager.getCurrentActivity() != null
            if (isAppInForeground) {
                AppLogger.d(TAG, "\u5e94\u7528\u5728\u524d\u53f0\uff0c\u65e0\u9700\u53d1\u9001\u901a\u77e5")
                return
            }

            // \u68c0\u67e5\u7528\u6237\u662f\u5426\u542f\u7528\u4e86\u56de\u590d\u901a\u77e5
            val displayPreferences = DisplayPreferencesManager.getInstance(applicationContext)
            val enableReplyNotification = runBlocking {
                displayPreferences.enableReplyNotification.first()
            }

            if (!enableReplyNotification) {
                AppLogger.d(TAG, "\u56de\u590d\u901a\u77e5\u5df2\u7981\u7528\uff0c\u8df3\u8fc7\u53d1\u9001")
                return
            }

            val rawReplyContent = replyContent
            if (rawReplyContent.isNullOrBlank()) {
                AppLogger.d(TAG, "\u56de\u590d\u5185\u5bb9\u4e3a\u7a7a\uff0c\u8df3\u8fc7\u53d1\u9001\u56de\u590d\u901a\u77e5")
                return
            }

            AppLogger.d(TAG, "\u51c6\u5907\u53d1\u9001AI\u56de\u590d\u901a\u77e5...")

            // \u6e05\u7406\u56de\u590d\u5185\u5bb9\uff0c\u79fb\u9664\u601d\u8003\u5185\u5bb9\u7b49
            val cleanedReplyContent = WaifuMessageProcessor.cleanContentForWaifu(rawReplyContent)

            // \u521b\u5efa\u70b9\u51fb\u901a\u77e5\u540e\u6253\u5f00\u5e94\u7528\u7684Intent
            val intent = packageManager.getLaunchIntentForPackage(packageName)
            val pendingIntent = PendingIntent.getActivity(
                this,
                0,
                intent,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                } else {
                    PendingIntent.FLAG_UPDATE_CURRENT
                }
            )

            // \u6784\u5efa\u901a\u77e5
            val notificationBuilder = NotificationCompat.Builder(this, REPLY_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(characterName ?: getString(R.string.notification_ai_reply_title))
                .setContentText(cleanedReplyContent.take(100).ifEmpty { getString(R.string.notification_ai_reply_content) })
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(pendingIntent)
                .setAutoCancel(true) // \u70b9\u51fb\u540e\u81ea\u52a8\u6d88\u5931

            // \u5982\u679c\u6709\u5b8c\u6574\u5185\u5bb9\uff0c\u4f7f\u7528BigTextStyle\u663e\u793a\u66f4\u591a\u6587\u672c
            if (cleanedReplyContent.isNotEmpty()) {
                notificationBuilder.setStyle(
                    NotificationCompat.BigTextStyle()
                        .bigText(cleanedReplyContent)
                        .setBigContentTitle(characterName ?: getString(R.string.notification_ai_reply_title))
                )
            }

            // \u5982\u679c\u6709\u5934\u50cf\uff0c\u8bbe\u7f6e\u5927\u56fe\u6807
            val avatarUriString = avatarUri
            if (!avatarUriString.isNullOrEmpty()) {
                try {
                    val bitmap = loadBitmapFromUri(avatarUriString)
                    if (bitmap != null) {
                        notificationBuilder.setLargeIcon(bitmap)
                        AppLogger.d(TAG, "\u6210\u529f\u52a0\u8f7d\u5934\u50cf\u5230\u901a\u77e5")
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "\u52a0\u8f7d\u5934\u50cf\u5931\u8d25: ${e.message}", e)
                }
            }

            val notification = notificationBuilder.build()

            // \u53d1\u9001\u901a\u77e5
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.notify(REPLY_NOTIFICATION_ID, notification)
            AppLogger.d(TAG, "AI\u56de\u590d\u901a\u77e5\u5df2\u53d1\u9001 (ID: $REPLY_NOTIFICATION_ID)")
        } catch (e: Exception) {
            AppLogger.e(TAG, "\u53d1\u9001AI\u56de\u590d\u901a\u77e5\u5931\u8d25: ${e.message}", e)
        }
    }

    /**
     * \u4eceURI\u52a0\u8f7dBitmap
     */
    private fun loadBitmapFromUri(uriString: String): Bitmap? {
        return try {
            val uri = Uri.parse(uriString)
            val inputStream: InputStream? =
                when (uri.scheme) {
                    "file" -> {
                        val path = uri.path
                        if (path != null && path.startsWith("/android_asset/")) {
                            assets.open(path.removePrefix("/android_asset/"))
                        } else if (!path.isNullOrEmpty()) {
                            FileInputStream(path)
                        } else {
                            null
                        }
                    }
                    null -> {
                        if (uriString.startsWith("/android_asset/")) {
                            assets.open(uriString.removePrefix("/android_asset/"))
                        } else {
                            try {
                                FileInputStream(uriString)
                            } catch (_: Exception) {
                                contentResolver.openInputStream(uri)
                            }
                        }
                    }
                    else -> contentResolver.openInputStream(uri)
                }
            inputStream?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "\u4eceURI\u52a0\u8f7dBitmap\u5931\u8d25: ${e.message}", e)
            null
        }
    }
}
