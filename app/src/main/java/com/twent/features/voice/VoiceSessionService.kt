package com.twent.features.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.twent.features.AppGraph
import com.twent.R
import com.twent.features.agent.AgentLog
import com.twent.features.overlay.DynamicIslandWindow
import com.twent.features.overlay.TapToStopInterceptor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * System-wide voice session host (the dynamic island). Started by:
 *  - home/power long-press when Twent is the default digital assistant
 *    ([com.twent.features.assist.AgentVoiceInteractionService] /
 *    [com.twent.features.assist.AssistActivity])
 *  - the quick-settings voice tile
 *
 * Runs as a microphone foreground service, shows the dynamic-island pill
 * (voice-first: auto-listen → real-time transcription → 2s-silence submit),
 * hides everything while the agent works, and catches the tap-to-stop / tap-
 * twice-to-dismiss gestures. Architecture follows Tappy: the island window and
 * tap interceptor are PLAIN views (no Compose — the ViewTreeLifecycleOwner
 * crash is impossible), driven by [AppGraph.voiceController]'s state flow;
 * STT/TTS come from Twent's own services, the LLM from Twent's Models &
 * Parameters configuration.
 */
class VoiceSessionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var islandWindow: DynamicIslandWindow
    private lateinit var interceptor: TapToStopInterceptor

    private var pendingTask: String? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        isRunning = true
        createChannel()
        startAsForeground()
        AppGraph.init(this)

        islandWindow = DynamicIslandWindow(this, AppGraph.voiceController) {
            // AppGraph's instance is created (and warmed) in AppGraph.init(this)
            // above, after the service is attached — never in the constructor.
            AppGraph.appsRepository.loadApps()
        }
        interceptor = TapToStopInterceptor(this)
        AppGraph.voiceController.attachTapInterceptor { scope.launch { interceptor.disable() } }

        observeState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            AppGraph.voiceController.stop()
            stopSelf()
            return START_NOT_STICKY
        }

        pendingTask = intent?.getStringExtra(EXTRA_TASK)

        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            // Can't record from a service without the permission; open the app once.
            AgentLog.log("VOICE_SVC", "RECORD_AUDIO not granted — opening the app")
            openApp()
            stopSelf()
            return START_NOT_STICKY
        }

        val started = AppGraph.voiceController.start(
            systemWide = true,
            task = pendingTask,
            onSessionEnd = { scope.launch { stopSelf() } },
        )
        if (!started) {
            // Missing model config — the controller posted the setup message.
            openApp()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    /** Re-activation while already running (e.g. another long-press). */
    private fun onNewTask(task: String?) {
        pendingTask = task
        if (::islandWindow.isInitialized) {
            AppGraph.voiceController.start(
                systemWide = true,
                task = task,
                onSessionEnd = { scope.launch { stopSelf() } },
            )
        }
    }

    private fun observeState() {
        scope.launch {
            AppGraph.voiceController.voiceState.collect { state ->
                when (state) {
                    is VoiceState.Working -> {
                        interceptor.enable(
                            { AppGraph.voiceController.tapToStop() },
                            state.task,
                        )
                        islandWindow.hide()
                    }
                    VoiceState.Idle -> {
                        interceptor.disable()
                        islandWindow.hide()
                    }
                    else -> {
                        interceptor.disable()
                        islandWindow.show()
                        islandWindow.update(state)
                    }
                }
            }
        }
        scope.launch {
            AppGraph.voiceController.voiceLevel.collect { level ->
                islandWindow.setVoiceLevel(level)
            }
        }
    }

    private fun openApp() {
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(it) }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        interceptor.disable()
        islandWindow.hide()
        AppGraph.voiceController.stop()
        scope.cancel()
        if (instance === this) {
            instance = null
        }
        isRunning = false
        super.onDestroy()
    }

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Twent voice",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply { description = "Shown while Twent is listening" },
            )
        }
    }

    private fun startAsForeground() {
        val stopIntent = PendingIntent.getService(
            this,
            0,
            Intent(this, VoiceSessionService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Listening — speak anytime")
            .setOngoing(true)
            .addAction(0, "Stop", stopIntent)
            .build()

        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                0
            },
        )
    }

    companion object {
        private const val CHANNEL_ID = "twent_voice_session"
        private const val NOTIFICATION_ID = 0x2E4
        private const val EXTRA_TASK = "EXTRA_TASK"
        const val ACTION_STOP = "com.twent.features.voice.STOP"

        @Volatile
        private var appContext: Context? = null

        @Volatile
        private var instance: VoiceSessionService? = null

        @Volatile
        var isRunning: Boolean = false
            private set

        /** Stores the app context for context-free [stop] (QS tile path). */
        fun attach(context: Context) {
            appContext = context.applicationContext
        }

        /** Starts a voice session; if one is already running, re-targets it. */
        fun start(context: Context, task: String? = null) {
            appContext = context.applicationContext
            instance?.let { existing ->
                existing.onNewTask(task)
                return
            }
            val intent = Intent(context, VoiceSessionService::class.java).apply {
                task?.let { putExtra(EXTRA_TASK, it) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop() {
            instance?.stopSelf()
            appContext?.let { ctx ->
                runCatching { ctx.stopService(Intent(ctx, VoiceSessionService::class.java)) }
            }
        }
    }
}