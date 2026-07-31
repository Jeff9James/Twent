package com.twent.voice.v2

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import com.twent.R
import com.twent.services.automation.OperitAutomationService
import com.twent.voice.v2.engine.GestureEngine
import com.twent.voice.v2.engine.InputEngine
import com.twent.voice.v2.engine.UiTreeWalker
import com.twent.voice.v2.engine.ScreenshotEngine
import com.twent.overlay.OverlayDispatcher
import com.twent.voice.utilities.VisualFeedbackManager
import com.twent.overlay.OverlayManager
import com.twent.voice.v2.actions.ActionExecutor
import com.twent.voice.v2.fs.FileSystem
import com.twent.voice.v2.llm.AgentLlmAdapter
import com.twent.voice.v2.message_manager.MemoryManager
import com.twent.voice.v2.perception.Perception
import com.twent.core.agent.v2.perception.AppCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Queue
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * A Foreground Service responsible for hosting and running the AI Agent.
 *
 * This service manages the entire lifecycle of the agent, from initializing its components
 * to running its main loop in a background coroutine. It starts as a foreground service
 * to ensure the OS does not kill it while it's performing a long-running task.
 */
class AgentService : Service() {

    private val TAG = "AgentService"

    // A dedicated coroutine scope tied to the service's lifecycle.
    // Using a SupervisorJob ensures that if one child coroutine fails, it doesn't cancel the whole scope.
    private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val visualFeedbackManager by lazy { VisualFeedbackManager.getInstance(this) }

    // Declare agent and its dependencies. They will be initialized in onCreate.
    private val taskQueue: Queue<String> = ConcurrentLinkedQueue()
    private lateinit var agent: Agent
    private lateinit var settings: AgentSettings
    private lateinit var fileSystem: FileSystem
    private lateinit var memoryManager: MemoryManager
    private lateinit var perception: Perception
    private lateinit var llmAdapter: AgentLlmAdapter
    private lateinit var actionExecutor: ActionExecutor
    private lateinit var overlayManager: OverlayManager
    private lateinit var appCatalog: AppCatalog
    private var agentJob: kotlinx.coroutines.Job? = null

    companion object {
        private const val NOTIFICATION_CHANNEL_ID = "AgentServiceChannelV2"
        private const val NOTIFICATION_ID = 14
        private const val EXTRA_TASK = "com.twent.voice.v2.EXTRA_TASK"
        private const val EXTRA_MAX_STEPS = "com.twent.voice.v2.EXTRA_MAX_STEPS"
        private const val ACTION_STOP_SERVICE = "com.twent.voice.v2.ACTION_STOP_SERVICE"
        const val ACTION_START_OVERLAY_BOT = "com.twent.voice.v2.ACTION_START_OVERLAY_BOT"

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var isStarting: Boolean = false
            private set

        @Volatile
        var currentTask: String? = null
            private set

        // Task control flags
        @Volatile
        var isTaskPaused: Boolean = false
            private set

        @Volatile
        var shouldStopTask: Boolean = false
            private set

        @Volatile
        var isFollowUpShowing: Boolean = false
            private set

        /**
         * CompletableDeferred for synchronous delegation from the chat agent.
         * When the chat agent calls delegate_subagent with agent_type=OVERLAY,
         * it creates this deferred and waits on it. When the overlay task completes,
         * the agent's final text is completed into this deferred.
         *
         * Null value means the task completed but produced no text output.
         */
        var taskCompletionDeferred: kotlinx.coroutines.CompletableDeferred<String?>? = null
            set(value) {
                field = value
                Log.d("AgentService", "taskCompletionDeferred set: ${value != null}")
            }

        /** Max steps for the current delegated task (set by caller, default 150). */
        @Volatile
        var currentMaxSteps: Int = 150

        /**
         * A public method to request the service to stop from outside.
         */
        fun stop(context: Context) {
            Log.d("AgentService", "External stop request received.")
            shouldStopTask = true
            // Also cancel any running agent coroutine immediately
            val intent = Intent(context, AgentService::class.java).apply {
                action = ACTION_STOP_SERVICE
            }
            context.startService(intent)
        }

        /**
         * Pause the current task
         */
        fun pauseTask() {
            Log.d("AgentService", "Task pause requested.")
            isTaskPaused = true
        }

        /**
         * Resume the current task
         */
        fun resumeTask() {
            Log.d("AgentService", "Task resume requested.")
            isTaskPaused = false
        }

        fun start(context: Context, task: String, maxSteps: Int = 150) {
            Log.d("AgentService", "Starting service with task: $task, maxSteps: $maxSteps")
            isStarting = true
            val intent = Intent(context, AgentService::class.java).apply {
                putExtra(EXTRA_TASK, task)
                putExtra(EXTRA_MAX_STEPS, maxSteps)
            }
            context.startService(intent)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "onCreate: Service is being created.")
        overlayManager = OverlayManager.getInstance(this)
        OverlayDispatcher.clearAll()
        overlayManager.startObserving()

        visualFeedbackManager.showTtsWave()
        createNotificationChannel()

        settings = AgentSettings() // Use default settings for now
        fileSystem = FileSystem(this,)
        memoryManager = MemoryManager(this, "", fileSystem, settings)
        val service = OperitAutomationService.instance

        // Lazy initialization — engines are created when first accessed
        // so the accessibility service has time to connect
        val gestureEngine by lazy {
            val svc = OperitAutomationService.instance
            requireNotNull(svc) { "OperitAutomationService not connected" }
            GestureEngine(svc)
        }
        val inputEngine by lazy {
            val svc = OperitAutomationService.instance
            requireNotNull(svc) { "OperitAutomationService not connected" }
            InputEngine(svc)
        }
        val uiTreeWalker by lazy {
            val svc = OperitAutomationService.instance
            requireNotNull(svc) { "OperitAutomationService not connected" }
            UiTreeWalker(svc)
        }

        // Perception and ActionExecutor use lazy engines — safe to create early
        perception = Perception(lazy { uiTreeWalker })
        actionExecutor = ActionExecutor(
            gestureEngineProvider = lazy { gestureEngine },
            inputEngineProvider = lazy { inputEngine }
        )
        llmAdapter = AgentLlmAdapter(
            context = this,
            maxRetry = 10
        )
        appCatalog = AppCatalog(this)
        agent = Agent(
            settings,
            memoryManager,
            perception,
            llmAdapter,
            actionExecutor,
            this
        )
    }


    @RequiresApi(Build.VERSION_CODES.R)
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand received.")

        // Handle stop action
        if (intent?.action == ACTION_STOP_SERVICE) {
            Log.i(TAG, "Received stop action. Stopping service.")
            stopSelf() // onDestroy will handle cleanup
            return START_NOT_STICKY
        }

        // Add new task to the queue
        intent?.getStringExtra(EXTRA_TASK)?.let {
            if (it.isNotBlank()) {
                Log.d(TAG, "Adding task to queue: $it")
                taskQueue.add(it)
            }
        }

        // Read maxSteps from intent (for delegated tasks)
        intent?.getIntExtra(EXTRA_MAX_STEPS, 150)?.let { steps ->
            if (steps != 150) {
                currentMaxSteps = steps
                Log.d(TAG, "Setting maxSteps to $steps for delegated task")
            }
        }

        // If the agent is not already processing tasks, start the loop.
        if (!isRunning && taskQueue.isNotEmpty()) {
            Log.i(TAG, "Agent not running, starting processing loop.")
            serviceScope.launch {
                processTaskQueue()
            }
        } else {
            if(isRunning) Log.d(TAG, "Task added to queue. Processor is already running.")
            else Log.d(TAG, "Service started with no task, waiting for tasks.")
        }

        // Use START_STICKY to ensure the service stays running in the background
        // until we explicitly stop it. This is crucial for a queue-based system.
        return START_STICKY
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun processTaskQueue() {
        if (isRunning) {
            Log.d(TAG, "processTaskQueue called but already running.")
            return
        }
        isRunning = true
        isStarting = false
        shouldStopTask = false
        isTaskPaused = false
        isFollowUpShowing = false

        Log.i(TAG, "Starting task processing loop.")
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        startForeground(NOTIFICATION_ID, createNotification("Agent is starting..."))

        // --- Two-stage dismiss: 1st click stops task + shows input, 2nd click dismisses overlay ---
        val dismissAll: () -> Unit = {
            Log.i(TAG, "Dismissing all overlays and stopping service")
            shouldStopTask = true
            isTaskPaused = false
            isFollowUpShowing = false
            agentJob?.cancel()
            agentJob = null
            visualFeedbackManager.hideTopLeftTaskControls()
            visualFeedbackManager.hideTaskActiveGlow()
            visualFeedbackManager.hideInputBox()
            visualFeedbackManager.destroyFullScreenTapOverlay()
            visualFeedbackManager.hideThinkingIndicator()
            OverlayDispatcher.clearAll()
            stopSelf()
        }

        val stopTaskAndShowFollowUp: () -> Unit = {
            Log.i(TAG, "Stopping task and showing follow-up input")
            shouldStopTask = true
            isTaskPaused = false
            isFollowUpShowing = true
            // Immediately cancel the running agent coroutine so it stops
            // mid-operation (screenshot, LLM call, action execution)
            agentJob?.cancel()
            agentJob = null
            visualFeedbackManager.hideFullScreenTapOverlay()
            visualFeedbackManager.hideInputBox()
            visualFeedbackManager.hideThinkingIndicator()
            OverlayDispatcher.clearAll()
            visualFeedbackManager.showInputBox(
                placeholderText = "Ask Follow-up",
                onActivated = {},
                onSubmit = { submittedText ->
                    Log.i(TAG, "Follow-up message: $submittedText")
                    start(this@AgentService, submittedText)
                },
                onOutsideTap = {
                    Log.i(TAG, "Follow-up input outside tap - dismissing all")
                    dismissAll()
                }
            )
        }

        // Show full-screen tap overlay FIRST — it creates the FrameLayout container.
        // Buttons will be added as children of this container so they share a single
        // overlay window, letting Android's view-level touch dispatch handle z-order.
        visualFeedbackManager.showFullScreenTapToStopOverlay(
            onTap = {
                if (!isFollowUpShowing) {
                    // 1st tap: stop task, show follow-up input
                    Log.i(TAG, "Screen tap detected - stopping task, showing follow-up")
                    stopTaskAndShowFollowUp()
                } else {
                    // 2nd tap: dismiss everything
                    Log.i(TAG, "Screen tap detected again - dismissing all")
                    dismissAll()
                }
            }
        )

        // Show top-left task controls — buttons are added as children of the container above
        visualFeedbackManager.showTaskActiveGlow(
            onStopClicked = {
                if (!isFollowUpShowing) {
                    // 1st click: stop task, show follow-up input, overlay stays
                    Log.i(TAG, "Stop button clicked - stopping task, showing follow-up")
                    stopTaskAndShowFollowUp()
                } else {
                    // 2nd click: dismiss everything
                    Log.i(TAG, "Stop button clicked again - dismissing all")
                    dismissAll()
                }
            },
            onPauseClicked = {
                Log.i(TAG, "Pause button clicked")
                isTaskPaused = true
                visualFeedbackManager.updateTaskPauseButtonIcon(isPaused = true)
                // Show follow-up input while paused
                visualFeedbackManager.hideFullScreenTapOverlay()
                visualFeedbackManager.hideInputBox()
                visualFeedbackManager.showInputBox(
                    placeholderText = "Ask Follow-up",
                    onActivated = {},
                    onSubmit = { submittedText ->
                        Log.i(TAG, "Follow-up during pause: $submittedText")
                        isTaskPaused = false
                        visualFeedbackManager.updateTaskPauseButtonIcon(isPaused = false)
                        start(this@AgentService, submittedText)
                    },
                    onOutsideTap = {
                        Log.i(TAG, "Follow-up input outside tap during pause - hiding input only")
                        visualFeedbackManager.hideInputBox()
                        // Re-show full-screen overlay for continued execution
                        visualFeedbackManager.showFullScreenTapToStopOverlay(
                            onTap = {
                                if (!isFollowUpShowing) {
                                    stopTaskAndShowFollowUp()
                                } else {
                                    dismissAll()
                                }
                            }
                        )
                    }
                )
            },
            onResumeClicked = {
                Log.i(TAG, "Resume button clicked")
                isTaskPaused = false
                visualFeedbackManager.updateTaskPauseButtonIcon(isPaused = false)
                visualFeedbackManager.hideInputBox()
                // Re-show full-screen overlay for continued execution
                visualFeedbackManager.showFullScreenTapToStopOverlay(
                    onTap = {
                        if (!isFollowUpShowing) {
                            stopTaskAndShowFollowUp()
                        } else {
                            dismissAll()
                        }
                    }
                )
            }
        )

        while (taskQueue.isNotEmpty()) {
            // Check if stop was requested
            if (shouldStopTask) {
                Log.i(TAG, "Stop requested during task execution")
                break
            }

            val task = taskQueue.poll() ?: continue
            currentTask = task
            // Tappy-style @-mention pre-launch: scan task for @appName and launch it
            val mentions = appCatalog.extractMentions(task)
            if (mentions.isNotEmpty()) {
                for (mention in mentions) {
                    if (appCatalog.preLaunchApp(mention)) {
                        Log.i(TAG, "Pre-launched app: @$mention")
                        kotlinx.coroutines.delay(500) // Wait for app to start
                    }
                }
            }

            // Update notification for the new task
            notificationManager.notify(NOTIFICATION_ID, createNotification("Agent is running task: $task"))

            try {
                Log.i(TAG, "Executing task: $task (maxSteps=$currentMaxSteps)")
                agentJob = serviceScope.launch {
                    agent.run(task, maxSteps = currentMaxSteps)
                }
                agentJob?.join()
                Log.i(TAG, "Task completed successfully: $task")
            } catch (e: kotlinx.coroutines.CancellationException) {
                Log.i(TAG, "Task cancelled by user: $task")
            } catch (e: Exception) {
                Log.e(TAG, "Task failed with an exception: $task", e)
            }
        }

        Log.i(TAG, "Task queue empty or stop requested. Cleaning up.")
        currentTask = null
        isRunning = false

        // Complete the delegation deferred so the chat agent gets the result
        taskCompletionDeferred?.let { deferred ->
            if (!deferred.isCompleted) {
                // Build a comprehensive result from ALL action results across all steps
                val allResults = agent.history.history.flatMap { it.result }
                val extractedContents = allResults
                    .mapNotNull { it.extractedContent }
                    .filter { it.isNotBlank() }
                val longTermMemories = allResults
                    .mapNotNull { it.longTermMemory }
                    .filter { it.isNotBlank() }
                val errors = allResults
                    .mapNotNull { it.error }
                    .filter { it.isNotBlank() }

                val finalText = buildString {
                    if (extractedContents.isNotEmpty()) {
                        appendLine("=== RESULTS ===")
                        extractedContents.forEach { appendLine(it) }
                    }
                    if (longTermMemories.isNotEmpty()) {
                        appendLine("=== SUMMARY ===")
                        longTermMemories.forEach { appendLine(it) }
                    }
                    if (errors.isNotEmpty()) {
                        appendLine("=== ERRORS ===")
                        errors.forEach { appendLine(it) }
                    }
                    // Fallback if nothing was captured
                    if (isEmpty()) {
                        append(agent.state.lastModelOutput?.nextGoal
                            ?: "Overlay task completed.")
                    }
                }.trim()

                Log.i(TAG, "Completing taskCompletionDeferred with: ${finalText.take(200)}")
                deferred.complete(finalText)
            }
            taskCompletionDeferred = null
        }

        if (!isFollowUpShowing) {
            // Task completed naturally — hide controls and show follow-up input
            visualFeedbackManager.hideTopLeftTaskControls()
            visualFeedbackManager.hideTaskActiveGlow()
            visualFeedbackManager.hideFullScreenTapOverlay()
            visualFeedbackManager.hideThinkingIndicator()
            OverlayDispatcher.clearAll()

            visualFeedbackManager.showInputBox(
                placeholderText = "Ask Follow-up",
                onActivated = {},
                onSubmit = { submittedText ->
                    Log.i(TAG, "Follow-up message: $submittedText")
                    start(this@AgentService, submittedText)
                },
                onOutsideTap = {
                    Log.i(TAG, "Follow-up input outside tap - hiding input box and stopping service")
                    visualFeedbackManager.hideInputBox()
                    stopSelf()
                }
            )
        }
        // If isFollowUpShowing, the stop/follow-up handler already set up the input box and controls
    }

    /**
     * Ensures that the OperitAutomationService is connected and available.
     * Waits up to 5 seconds for the service to become available.
     */
    private suspend fun ensureAutomationServiceAvailable(): Boolean {
        var attempts = 0
        val maxAttempts = 50 // 5 seconds with 100ms delays

        while (attempts < maxAttempts) {
            if (com.twent.services.automation.OperitAutomationService.instance != null) {
                Log.d(TAG, "OperitAutomationService is connected and available.")
                return true
            }

            if (attempts == 0) {
                Log.w(TAG, "OperitAutomationService not connected yet. Waiting for connection...")
            }

            kotlinx.coroutines.delay(100)
            attempts++
        }

        Log.e(TAG, "OperitAutomationService failed to connect after ${maxAttempts * 100}ms")
        return false
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d(TAG, "onDestroy: Service is being destroyed.")
        agentJob?.cancel()
        agentJob = null
        OverlayDispatcher.clearAll()
        overlayManager.stopObserving()
        isRunning = false
        currentTask = null
        taskQueue.clear()
        serviceScope.cancel()
        visualFeedbackManager.hideTopLeftTaskControls()
        visualFeedbackManager.hideTaskActiveGlow()
        visualFeedbackManager.hideTtsWave()
        visualFeedbackManager.hideFullScreenTapOverlay()
        // Do NOT hide input box - it may be needed for follow-up messages
        Log.i(TAG, "Service destroyed and all resources cleaned up.")
    }

    /**
     * This service does not provide binding, so we return null.
     */
    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    /**
     * Creates the NotificationChannel for the foreground service.
     * This is required for Android 8.0 (API level 26) and higher.
     */
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Agent Service Channel",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(serviceChannel)
        }
    }

    /**
     * Creates the persistent notification for the foreground service.
     */
    private fun createNotification(contentText: String): Notification {

        val stopIntent = Intent(this, AgentService::class.java).apply {
            action = ACTION_STOP_SERVICE
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Operit Doing Task (Expand to stop)")
            .setContentText(contentText)
            .addAction(
                android.R.drawable.ic_media_pause,
                "Stop",
                stopPendingIntent
            )
            .setOngoing(true) // Makes notification persistent and harder to dismiss
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .build()
    }
}