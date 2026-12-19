package com.twent.features.agent

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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
import java.util.UUID
import com.twent.features.agent.pip.PipSession

/**
 * Bridges chat/voice input to the universal agent loop. With an @-mention it
 * launches that app first; without one (voice commands) the agent starts from
 * the home screen with a catalog of installed apps and picks the right one via
 * open_app. Runs stream progress to the working bubble and overlay; when the
 * loop needs the user, it parks and the next message/utterance resumes it.
 * Every entry point returns the final reply text so voice mode can speak it.
 */
/**
 * Result of an agent run: the [summary] is the SHORT user-facing reply (what
 * the user sees and hears), and [report] is the DETAILED account of what the
 * agent did (read by the agent that delegated the task). The agent generates
 * both separately via task_complete.
 */
data class AgentReply(val summary: String, val report: String = "", val success: Boolean = true)

class AgentOrchestrator(
    private val context: Context,
    private val repository: ChatRepository,
    private val settings: AgentSettings,
    private val installedAppsProvider: () -> List<InstalledApp>,
) {
    private val mentionRegex = Regex("""@([\w.]+)""")

    /**
     * A website/URL tag: '@' followed by any scheme:// address (https, http,
     * ftp, custom…), or a dotted host with no spaces (google.com,
     * www.example.co.uk/path?q=1, 192.168.1.1:8080). Matched only AFTER app
     * resolution fails, so dot-containing package names (@com.whatsapp) still
     * open the app.
     */
    private val urlMentionRegex = Regex(
        """@((?:[a-zA-Z][a-zA-Z0-9+.-]*://[^\s@]+)|(?:[\w-]+\.)+[\w-]+[^\s@]*)(?=\s|$)""",
    )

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

    @Volatile
    var progressCollector: MutableList<String>? = null

    @Volatile
    private var userOverlaySession: Boolean? = null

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
            // Not an installed app — maybe an @-tagged website/URL (e.g.
            // @google.com, @https://example.com/x). Open it directly without
            // the LLM round-trip, same fast path as app tags.
            val url = extractUrlTag(message)
            if (url != null) {
                val cleanTask = message.replaceFirst(urlMentionRegex, "").trim()
                    .ifEmpty { "Open $url and help me." }
                startRun(cleanTask, null, mentionedUrl = url)
                return true
            }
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
     * the agent choose the app. Returns the SHORT user-facing reply plus the
     * DETAILED report (summary, question, or error).
     */
    suspend fun handleVoice(task: String): AgentReply {
        pendingLoop?.let { loop ->
            if (loop.isAwaitingUser) {
                return resumeRun(loop, task)
            }
            // A finished run keeps its conversation: the follow-up continues it.
            return continueRun(loop, task)
        }

        // A spoken "@spotify …"-style command still gets the fast path. Apps
        // resolve first; anything dotted that is NOT an app is a website tag
        // (@google.com, @https://example.com) and gets pre-opened in the browser.
        val token = mentionRegex.find(task)?.groupValues?.getOrNull(1)
        val app = token?.let { resolveApp(it) }
        val url = if (app == null) extractUrlTag(task) else null
        val cleanTask = when {
            app != null -> task.replaceFirst(mentionRegex, "").trim()
                .ifEmpty { "Open ${app.label} and help me." }
            url != null -> task.replaceFirst(urlMentionRegex, "").trim()
                .ifEmpty { "Open $url and help me." }
            else -> task
        }
        return startRun(cleanTask, app, mentionedUrl = url)
    }

    /** True only when THIS run's @-mentioned app was launched and verified in the foreground. Reset per run. */
    private var appLaunchVerified: Boolean = false

    private suspend fun startRun(
        task: String,
        app: InstalledApp?,
        mentionedUrl: String? = null,
    ): AgentReply = withContext(Dispatchers.Default) {
        appLaunchVerified = false
        val service = AgentAccessibilityService.instance
        if (service == null) {
            val msg = "The agent service is off. Open setup (top-right) and enable \"Tappy\"."
            repository.addAgentMessage(msg, status = MessageStatus.ERROR)
            return@withContext AgentReply(msg)
        }
        val label = app?.label ?: "your phone"

        val config = settings.loadConfig()
        if (config == null || !AgentSettings.isUsable(config)) {
            service.overlay.hide()
            val msg = "No model configured. Open Twent → Settings → Models & Parameters, pick a model and enter your API key, then try again."
            repository.addAgentMessage(msg, status = MessageStatus.ERROR)
            return@withContext AgentReply(msg)
        }
        val insert = statusScope.async {
            repository.addAgentMessage(
                when {
                    mentionedUrl != null -> "Opening $mentionedUrl…"
                    app != null -> "Opening ${app.label}…"
                    else -> "Working on it…"
                },
                status = MessageStatus.WORKING,
            )
        }
        workingStatus = WorkingStatus(insert)
        AgentLog.init(context)
        if (mentionedUrl != null) {
            // @-tagged website: open it in the default browser before the agent
            // starts, so the LLM never has to spend a step on open_url.
            val launched = service.driver.launchDeepLink(mentionedUrl)
            val browserPkg = defaultBrowserPackage()
            val foregrounded = browserPkg?.let {
                service.driver.awaitPackage(it, APP_LAUNCH_TIMEOUT_MS)
            } ?: false
            AgentLog.log(
                "LAUNCH",
                "url=$mentionedUrl launched=$launched browser=$browserPkg foregrounded=$foregrounded",
            )
            delay(APP_LAUNCH_SETTLE_MS)
        } else if (app != null) {
            val launched = service.driver.launchApp(app.packageName)
            // Wait for the app to actually own the foreground window instead of a
            // fixed sleep — cold starts (Swiggy, Flutter apps) can take seconds and
            // observing too early yields an empty tree / blank splash.
            val foregrounded = service.driver.awaitPackage(app.packageName, APP_LAUNCH_TIMEOUT_MS)
            // Surface the VERIFIED launch state to the loop so the intro can
            // state it as fact — "already opened for you if installed" hedging
            // invited the model to re-open/re-navigate the already-open app.
            appLaunchVerified = launched && foregrounded
            AgentLog.log(
                "LAUNCH",
                "package=${app.packageName} launched=$launched foregrounded=$foregrounded verified=$appLaunchVerified",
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
            initialProfile = AgentRouter.route(task),
            onProfileChange = { escalated ->
                AgentLog.log("PROFILE", "orchestrator notified: now $escalated")
                reportProgress(
                    if (escalated == AgentProfile.PRO) {
                        "This is getting complex — switching to Pro mode…"
                    } else {
                        "Switching profile: $escalated."
                    },
                )
            },
            // Pip's interaction model. Quick navigation on: ordinary taps run
            // after a short preview; edits wait for "Allow once"; purchases,
            // sends, deletes and sign-ins are left to the user.
            pip = PipSession(service),
        )
        pendingLoop = loop

        return@withContext runCatchingCancellation(label) {
            val result = loop.start(
                task = task,
                mentionedPackage = app?.packageName,
                mentionedUrl = mentionedUrl,
                appCatalog = if (app == null && mentionedUrl == null) appCatalog() else null,
                appLaunchConfirmed = appLaunchVerified,
            )
            finish(result)
        }
    }

    private suspend fun resumeRun(loop: AgentLoop, reply: String): AgentReply = withContext(Dispatchers.Default) {
        val service = AgentAccessibilityService.instance
        if (service == null) {
            pendingLoop = null
            val msg = "The agent service turned off, so I can't continue. Nothing was completed."
            repository.addAgentMessage(msg, status = MessageStatus.ERROR)
            return@withContext AgentReply(msg)
        }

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
    private suspend fun continueRun(loop: AgentLoop, task: String): AgentReply = withContext(Dispatchers.Default) {
        val service = AgentAccessibilityService.instance
        if (service == null) {
            pendingLoop = null
            val msg = "The agent service turned off, so I can't continue. Nothing was completed."
            repository.addAgentMessage(msg, status = MessageStatus.ERROR)
            return@withContext AgentReply(msg)
        }

        val token = mentionRegex.find(task)?.groupValues?.getOrNull(1)
        val app = token?.let { resolveApp(it) }
        val url = if (app == null) extractUrlTag(task) else null
        val cleanTask = when {
            app != null -> task.replaceFirst(mentionRegex, "").trim()
                .ifEmpty { "Open ${app.label} and help me." }
            url != null -> task.replaceFirst(urlMentionRegex, "").trim()
                .ifEmpty { "Open $url and help me." }
            else -> task
        }
        val label = app?.label ?: "your phone"

        val config = settings.loadConfig()
        if (config == null || !AgentSettings.isUsable(config)) {
            service.overlay.hide()
            val msg = "No model configured. Open Twent → Settings → Models & Parameters, pick a model and enter your API key, then try again."
            repository.addAgentMessage(msg, status = MessageStatus.ERROR)
            return@withContext AgentReply(msg)
        }
        val insert = statusScope.async {
            repository.addAgentMessage(
                when {
                    url != null -> "Opening $url…"
                    app != null -> "Opening ${app.label}…"
                    else -> "Continuing…"
                },
                status = MessageStatus.WORKING,
            )
        }
        workingStatus = WorkingStatus(insert)
        AgentLog.init(context)
        if (url != null) {
            val launched = service.driver.launchDeepLink(url)
            val browserPkg = defaultBrowserPackage()
            val foregrounded = browserPkg?.let {
                service.driver.awaitPackage(it, APP_LAUNCH_TIMEOUT_MS)
            } ?: false
            AgentLog.log(
                "LAUNCH",
                "url=$url launched=$launched browser=$browserPkg foregrounded=$foregrounded",
            )
            delay(APP_LAUNCH_SETTLE_MS)
        } else if (app != null) {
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
                mentionedUrl = url,
                appCatalog = if (app == null && url == null) appCatalog() else null,
            )
            finish(result)
        }
    }

    private suspend fun finish(result: LoopResult): AgentReply {
        val service = AgentAccessibilityService.instance
        return when (result) {
            is LoopResult.Success -> {
                updateMessage(result.summary, MessageStatus.DONE, awaitInsert = true)
                // Keep pendingLoop: the "Ask Follow Up" box must continue this
                // conversation (the loop holds the full task history).
                service?.overlay?.hide()
                bringChatToForeground()
                AgentReply(result.summary, result.report, success = true)
            }
            is LoopResult.Failure -> {
                updateMessage(result.message, MessageStatus.ERROR, awaitInsert = true)
                // Keep pendingLoop so a follow-up ("try X instead") still has
                // the failed attempt's full context.
                service?.overlay?.hide()
                bringChatToForeground()
                AgentReply(result.message, success = false)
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
                AgentReply(result.question, success = true)
            }
        }
    }

    private suspend fun runCatchingCancellation(
        appLabel: String,
        block: suspend () -> AgentReply,
    ): AgentReply {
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
            return AgentReply(msg)
        }
    }

    private suspend fun reportProgress(note: String) {
        // Progress persistence is best-effort and must never delay the next model
        // request or UI action. The visible overlay update remains immediate.
        updateMessage(note, MessageStatus.WORKING)
        AgentAccessibilityService.instance?.overlay?.show("Agent — " + note.trim())

        val collector = progressCollector
        if (collector != null) {
            val trimmed = note.trim()
            if (trimmed.isNotBlank()) collector.add(trimmed)
        }
    }

    /**
     * Extracts an @-tagged website/URL (e.g. @google.com, @https://example.com/x)
     * and normalizes it to a launchable http(s) address. Returns null when the
     * message has no URL tag. App resolution runs FIRST (handle/handleVoice/
     * continueRun), so dotted package names (@com.whatsapp) still open the app.
     */
    private fun extractUrlTag(message: String): String? {
        val match = urlMentionRegex.find(message) ?: return null
        val raw = match.groupValues[1].trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}')
        if (raw.isEmpty()) return null
        // Scheme-less hosts (google.com, www.example.co.uk) need https:// or
        // ACTION_VIEW can't resolve them (Uri.parse yields a null scheme).
        return if (raw.contains("://")) raw else "https://$raw"
    }

    /** The default browser package (resolves ACTION_VIEW for a plain http URL). */
    private fun defaultBrowserPackage(): String? = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
        context.packageManager
            .resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo
            ?.packageName
    }.getOrNull()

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

    /**
     * Brings the Twent chat activity to the foreground. [force] bypasses the
     * [bringChatForwardOnFinish] flag — used by delegated overlay SUBAGENT runs
     * (which execute inside a system-wide session where that flag is false) so
     * the user is redirected to the app and never misses the subagent's report.
     */
    fun bringChatToForeground(force: Boolean = false) {
        if (!force && !bringChatForwardOnFinish) return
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
