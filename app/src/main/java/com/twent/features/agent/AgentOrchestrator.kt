package com.twent.features.agent

import android.content.Context
import android.content.Intent
import com.twent.features.agent.llm.AgentClient
import com.twent.features.agent.apps.InstalledApp
import com.twent.features.data.ChatRepository
import com.twent.features.data.MessageStatus
import com.twent.features.settings.AgentSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Bridges chat/voice input to the universal agent loop. With an @-mention it
 * launches that app first; without one (voice commands) the agent starts from
 * the home screen with a catalog of installed apps and picks the right one via
 * open_app. Runs stream progress to the working bubble and overlay; when the
 * loop needs the user, it parks and the next message/utterance resumes it.
 * Every entry point returns the final reply text so voice mode can speak it.
 */
class AgentOrchestrator(
    private val context: Context,
    private val repository: ChatRepository,
    private val settings: AgentSettings,
    private val installedAppsProvider: () -> List<InstalledApp>,
) {
    private val mentionRegex = Regex("""@([\w.]+)""")

    private var pendingLoop: AgentLoop? = null

    /** Status persistence is cosmetic and must never gate automation startup/progress. */
    private val statusScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val statusMutex = Mutex()
    @Volatile
    private var workingStatus: WorkingStatus? = null

    private class WorkingStatus(
        val insert: Deferred<Long>,
    ) {
        @Volatile
        var terminal: Boolean = false
    }

    /**
     * System-wide voice sessions set this false so finishing a run doesn't yank
     * the user out of the app they're standing in; the chat UI path leaves it true.
     */
    @Volatile
    var bringChatForwardOnFinish: Boolean = true

    /** True when a parked loop is waiting on an ask_user reply. */
    val isAwaitingUser: Boolean get() = pendingLoop?.isAwaitingUser == true

    /** True when a run's conversation exists (parked, running, or finished). */
    val hasConversation: Boolean get() = pendingLoop != null

    /** Drops the retained conversation at a fresh voice-session boundary. A
     *  new long-press starts a new conversation; follow-ups typed into the
     *  island within the SAME session keep the previous task's context. */
    fun resetConversation() {
        pendingLoop = null
    }

    /** Returns true if the message was an agent command (handled here). */
    suspend fun handle(message: String): Boolean {
        pendingLoop?.let { loop ->
            if (loop.isAwaitingUser) {
                resumeRun(loop, message)
                return true
            }
        }

        val token = mentionRegex.find(message)?.groupValues?.getOrNull(1)
            ?: return false

        val app = resolveApp(token)
        if (app == null) {
            repository.addAgentMessage(
                "I couldn't find an installed app matching \"@$token\". " +
                    "Type @ to pick from your installed apps.",
                status = MessageStatus.ERROR,
            )
            return true
        }

        val task = message.replaceFirst(mentionRegex, "").trim()
            .ifEmpty { "Open ${app.label} and help me." }
        startRun(task, app)
        return true
    }

    /**
     * Voice path: no @mention required. Resumes a parked loop if one is waiting,
     * continues the SAME loop if a previous run finished (so the "Ask Follow Up"
     * box keeps the full task context), otherwise runs the task fresh, letting
     * the agent choose the app. Returns the reply to speak aloud (summary,
     * question, or error).
     */
    suspend fun handleVoice(task: String): String {
        pendingLoop?.let { loop ->
            if (loop.isAwaitingUser) {
                return resumeRun(loop, task)
            }
            // A finished run keeps its conversation: the follow-up continues it.
            return continueRun(loop, task)
        }

        // A spoken "@spotify …"-style command still gets the fast path.
        val token = mentionRegex.find(task)?.groupValues?.getOrNull(1)
        val app = token?.let { resolveApp(it) }
        val cleanTask = if (app != null) {
            task.replaceFirst(mentionRegex, "").trim().ifEmpty { "Open ${app.label} and help me." }
        } else {
            task
        }
        return startRun(cleanTask, app)
    }

    private suspend fun startRun(task: String, app: InstalledApp?): String = withContext(Dispatchers.Default) {
        val service = AgentAccessibilityService.instance
        if (service == null) {
            val msg = "The agent service is off. Open setup (top-right) and enable \"Tappy\"."
            repository.addAgentMessage(msg, status = MessageStatus.ERROR)
            return@withContext msg
        }
        val label = app?.label ?: "your phone"

        // Cosmetic feedback is deliberately first. The overlay posts to the main
        // thread and returns; configuration, Room, and app launch must not delay it.
        service.overlay.show("Agent working — $label")

        val config = settings.loadConfig()
        if (config == null || config.apiKey.isBlank()) {
            service.overlay.hide()
            val msg = "No model configured. Open Twent → Settings → Models & Parameters, pick a model and enter your API key, then try again."
            repository.addAgentMessage(msg, status = MessageStatus.ERROR)
            return@withContext msg
        }
        val insert = statusScope.async {
            repository.addAgentMessage(
                if (app != null) "Opening ${app.label}…" else "Working on it…",
                status = MessageStatus.WORKING,
            )
        }
        workingStatus = WorkingStatus(insert)
        AgentLog.init(context)
        if (app != null) {
            val launched = service.driver.launchApp(app.packageName)
            // Wait for the app to actually own the foreground window instead of a
            // fixed sleep — cold starts (Swiggy, Flutter apps) can take seconds and
            // observing too early yields an empty tree / blank splash.
            val foregrounded = service.driver.awaitPackage(app.packageName, APP_LAUNCH_TIMEOUT_MS)
            AgentLog.log(
                "LAUNCH",
                "package=${app.packageName} launched=$launched foregrounded=$foregrounded",
            )
            delay(APP_LAUNCH_SETTLE_MS)
        } else {
            // Clean start: the agent picks and opens an app itself via open_app.
            service.driver.pressHome()
            AgentLog.log("LAUNCH", "no mention — starting from home screen")
            delay(APP_LAUNCH_SETTLE_MS)
        }

        val loop = AgentLoop(
            client = AgentClient(context),
            observer = ScreenObserver(service),
            service = service,
            onProgress = ::reportProgress,
        )
        pendingLoop = loop

        return@withContext runCatchingCancellation(label) {
            val result = loop.start(
                task = task,
                mentionedPackage = app?.packageName,
                appCatalog = if (app == null) appCatalog() else null,
            )
            finish(result)
        }
    }

    private suspend fun resumeRun(loop: AgentLoop, reply: String): String = withContext(Dispatchers.Default) {
        val service = AgentAccessibilityService.instance
        if (service == null) {
            pendingLoop = null
            val msg = "The agent service turned off, so I can't continue. Nothing was completed."
            repository.addAgentMessage(msg, status = MessageStatus.ERROR)
            return@withContext msg
        }

        service.overlay.show("Agent working")
        val insert = statusScope.async {
            repository.addAgentMessage("Continuing…", status = MessageStatus.WORKING)
        }
        workingStatus = WorkingStatus(insert)
        return@withContext runCatchingCancellation("the app") {
            val result = loop.resume(reply)
            finish(result)
        }
    }

    /**
     * Follow-up path: reuses the finished loop (and its full conversation) for
     * a new task typed into the "Ask Follow Up" box. Unlike [startRun], it does
     * NOT press home — the follow-up refers to the current screen where the last
     * task left the phone. An @mention in the follow-up still launches that app.
     */
    private suspend fun continueRun(loop: AgentLoop, task: String): String = withContext(Dispatchers.Default) {
        val service = AgentAccessibilityService.instance
        if (service == null) {
            pendingLoop = null
            val msg = "The agent service turned off, so I can't continue. Nothing was completed."
            repository.addAgentMessage(msg, status = MessageStatus.ERROR)
            return@withContext msg
        }

        val token = mentionRegex.find(task)?.groupValues?.getOrNull(1)
        val app = token?.let { resolveApp(it) }
        val cleanTask = if (app != null) {
            task.replaceFirst(mentionRegex, "").trim().ifEmpty { "Open ${app.label} and help me." }
        } else {
            task
        }
        val label = app?.label ?: "your phone"

        // Cosmetic feedback first; never gate the run on it.
        service.overlay.show("Agent working — $label")

        val config = settings.loadConfig()
        if (config == null || config.apiKey.isBlank()) {
            service.overlay.hide()
            val msg = "No model configured. Open Twent → Settings → Models & Parameters, pick a model and enter your API key, then try again."
            repository.addAgentMessage(msg, status = MessageStatus.ERROR)
            return@withContext msg
        }
        val insert = statusScope.async {
            repository.addAgentMessage(
                if (app != null) "Opening ${app.label}…" else "Continuing…",
                status = MessageStatus.WORKING,
            )
        }
        workingStatus = WorkingStatus(insert)
        AgentLog.init(context)
        if (app != null) {
            val launched = service.driver.launchApp(app.packageName)
            val foregrounded = service.driver.awaitPackage(app.packageName, APP_LAUNCH_TIMEOUT_MS)
            AgentLog.log(
                "LAUNCH",
                "package=${app.packageName} launched=$launched foregrounded=$foregrounded",
            )
            delay(APP_LAUNCH_SETTLE_MS)
        }

        return@withContext runCatchingCancellation(label) {
            val result = loop.continueTask(
                task = cleanTask,
                mentionedPackage = app?.packageName,
                appCatalog = if (app == null) appCatalog() else null,
            )
            finish(result)
        }
    }

    private suspend fun finish(result: LoopResult): String {
        val service = AgentAccessibilityService.instance
        return when (result) {
            is LoopResult.Success -> {
                updateMessage(result.summary, MessageStatus.DONE, awaitInsert = true)
                // Keep pendingLoop: the "Ask Follow Up" box must continue this
                // conversation (the loop holds the full task history).
                service?.overlay?.hide()
                bringChatToForeground()
                result.summary
            }
            is LoopResult.Failure -> {
                updateMessage(result.message, MessageStatus.ERROR, awaitInsert = true)
                // Keep pendingLoop so a follow-up ("try X instead") still has
                // the failed attempt's full context.
                service?.overlay?.hide()
                bringChatToForeground()
                result.message
            }
            is LoopResult.NeedsInput -> {
                updateMessage(
                    result.question,
                    MessageStatus.AWAITING_CONFIRMATION,
                    awaitInsert = true,
                )
                // Keep pendingLoop so the next chat message resumes it.
                service?.overlay?.hide()
                bringChatToForeground()
                result.question
            }
        }
    }

    private suspend fun runCatchingCancellation(
        appLabel: String,
        block: suspend () -> String,
    ): String {
        try {
            return block()
        } catch (c: CancellationException) {
            withContext(NonCancellable) {
                updateMessage("Stopped.", MessageStatus.DONE, awaitInsert = true)
                // Keep pendingLoop: a user-stopped run still leaves a
                // conversation a follow-up can continue.
                AgentAccessibilityService.instance?.overlay?.hide()
                bringChatToForeground()
            }
            throw c
        } catch (e: Exception) {
            val msg = "Something went wrong driving $appLabel: ${e.message ?: e.javaClass.simpleName}"
            updateMessage(msg, MessageStatus.ERROR, awaitInsert = true)
            // Keep pendingLoop so the next utterance can pick up with context.
            AgentAccessibilityService.instance?.overlay?.hide()
            bringChatToForeground()
            return msg
        }
    }

    private suspend fun reportProgress(note: String) {
        // Progress persistence is best-effort and must never delay the next model
        // request or UI action. The visible overlay update remains immediate.
        updateMessage(note, MessageStatus.WORKING)
        // Show the FULL note on the purple progress pill — the old take(40) cap
        // sliced most notes (the "Agent — " prefix leaves only ~31 chars) right
        // after the first line, mid-word. The pill itself wraps long text
        // (OverlayController caps the height at 3 lines + ellipsis), so a short
        // model note is never cut off.
        AgentAccessibilityService.instance?.overlay?.update("Agent — " + note.trim())
    }

    private fun resolveApp(token: String): InstalledApp? {
        val apps = installedAppsProvider()
        val lower = token.lowercase()
        return apps.firstOrNull { it.packageName.equals(token, ignoreCase = true) }
            ?: apps.firstOrNull { it.mentionToken.equals(lower, ignoreCase = true) }
            ?: apps.firstOrNull { it.label.replace(" ", "").equals(lower, ignoreCase = true) }
            ?: apps.firstOrNull { it.label.contains(token, ignoreCase = true) }
    }

    /** Compact "label — package" list so the model can pick apps with open_app. */
    private fun appCatalog(): String =
        installedAppsProvider().joinToString("\n") { "${it.label} — ${it.packageName}" }

    /** Cancels the in-flight LLM request (tap-to-stop). The loop coroutine is
     *  cancelled by the caller; this unblocks the network call immediately. */
    fun cancelCurrentRun() {
        pendingLoop?.cancelLlm()
    }

    private suspend fun updateMessage(
        text: String,
        status: MessageStatus,
        awaitInsert: Boolean = false,
    ) {
        val working = workingStatus ?: return
        if (awaitInsert) {
            // Mark terminal before awaiting the insert so queued progress writes
            // cannot overwrite DONE/ERROR after the final update.
            working.terminal = true
            val id = runCatching { working.insert.await() }.getOrNull() ?: return
            statusMutex.withLock {
                if (workingStatus !== working) return@withLock
                val existing = repository.getMessage(id) ?: return@withLock
                repository.updateMessage(existing.copy(text = text, status = status))
            }
            return
        }

        statusScope.launch {
            runCatching {
                val id = working.insert.await()
                statusMutex.withLock {
                    if (workingStatus !== working || working.terminal) return@withLock
                    val existing = repository.getMessage(id) ?: return@withLock
                    repository.updateMessage(existing.copy(text = text, status = status))
                }
            }
        }
    }

    private fun bringChatToForeground() {
        if (!bringChatForwardOnFinish) return
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                )
            } ?: return
        runCatching { context.startActivity(intent) }
    }

    companion object {
        private const val APP_LAUNCH_TIMEOUT_MS = 10_000L
        private const val APP_LAUNCH_SETTLE_MS = 600L
    }
}
