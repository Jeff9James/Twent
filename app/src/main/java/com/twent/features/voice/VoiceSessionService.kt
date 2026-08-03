package com.twent.features.voice

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.twent.features.AppGraph
import com.twent.features.overlay.DynamicIslandWindow
import com.twent.features.overlay.OverlayAgentViewModel
import com.twent.features.overlay.OverlayUiState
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
 * twice-to-dismiss gestures. Speech (STT/TTS) comes from Twent's own services.
 */
class VoiceSessionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var viewModel: OverlayAgentViewModel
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

        viewModel = OverlayAgentViewModel(this, AppGraph.orchestrator)
        islandWindow = DynamicIslandWindow(this, viewModel)
        interceptor = TapToStopInterceptor(this)
        viewModel.attachTapInterceptor { interceptor.disable() }

        observeState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        pendingTask = intent?.getStringExtra(EXTRA_TASK)
        viewModel.start(pendingTask)
        return START_NOT_STICKY
    }

    /** Re-activation while already running (e.g. another long-press). */
    private fun onNewTask(task: String?) {
        pendingTask = task
        if (::viewModel.isInitialized) {
            viewModel.start(task)
        }
    }

    private fun observeState() {
        scope.launch {
            viewModel.state.collect { state ->
                when (state) {
                    is OverlayUiState.Working -> {
                        interceptor.enable { viewModel.tapToStop() }
                        islandWindow.hide()
                    }
                    is OverlayUiState.Hidden -> {
                        interceptor.disable()
                        islandWindow.hide()
                    }
                    else -> {
                        interceptor.disable()
                        islandWindow.show()
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        interceptor.disable()
        islandWindow.hide()
        viewModel.shutdown()
        scope.cancel()
        if (instance === this) {
            instance = null
        }
        isRunning = false
        super.onDestroy()
    }

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Twent Assistant",
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = "Lets Twent hear your voice and work on your phone" },
        )
    }

    private fun startAsForeground() {
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Twent Assistant")
            .setContentText("Listening…")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        private const val CHANNEL_ID = "twent_voice_session"
        private const val NOTIFICATION_ID = 0x2E4
        private const val EXTRA_TASK = "EXTRA_TASK"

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

        /** VoiceInteractionSession entry (kept for the assist wiring). */
        fun startVoiceSession(activity: Activity, task: String? = null) = start(activity, task)

        fun stop() {
            instance?.stopSelf()
            appContext?.let { ctx ->
                runCatching { ctx.stopService(Intent(ctx, VoiceSessionService::class.java)) }
            }
        }
    }
}