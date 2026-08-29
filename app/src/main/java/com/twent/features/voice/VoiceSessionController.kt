package com.twent.features.voice

import android.content.Context
import android.os.SystemClock
import java.io.File
import com.twent.api.speech.SherpaSpeechProvider
import com.twent.api.speech.SpeechService
import com.twent.api.speech.SpeechServiceFactory
import com.twent.api.speech.SystemSpeechRecognizerProvider
import com.twent.features.agent.AgentAccessibilityService
import com.twent.features.agent.AgentLog
import com.twent.features.agent.AgentOrchestrator
import com.twent.features.agent.AgentReply
import com.twent.features.agent.llm.AgentClient
import com.twent.features.data.ChatRepository
import com.twent.features.data.MessageStatus
import com.twent.features.guide.GuideOutcome
import com.twent.features.guide.GuideSession
import com.twent.features.settings.AgentSettings
import com.twent.features.voice.VoiceState.Companion.HINT_FOLLOW_UP
import com.twent.features.voice.VoiceState.Companion.HINT_WAKE
import com.twent.features.AppGraph
import com.twent.util.decodeHtmlEntities
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * The conversational assistant behind the dynamic island, wired Tappy-style:
 * one process-wide instance ([com.twent.features.AppGraph]), a [voiceState]
 * flow the overlay renders, and STT/TTS/LLM all from Twent's own services.
 *
 * Lifecycle (per the island spec):
 *  - start: island appears (grey "Wanna get something done?" hint) and the mic
 *    opens immediately — partials stream into the field in real time.
 *  - typing/focusing the field stops the listening.
 *  - a final result or 2s of silence after speech submits the prompt.
 *  - send → the island is replaced by a small "working" pill while the agent
 *    runs; tapping the pill cancels the run (+ background LLM calls) and
 *    brings the island back with the "Ask Follow Up" hint; a second tap
 *    outside dismisses it entirely.
 *  - The pill (not a full-screen layer) is deliberate: the agent drives the
 *    screen with injected gestures, and a full-screen touch layer would
 *    swallow every one of them (see TapToStopInterceptor).
 *  - after a reply, the island returns in follow-up mode.
 *
 * Routing (Tappy's): a parked ask_user question gets the reply first; otherwise
 * the utterance goes to the screen-aware [GuideSession] tutor, which delegates
 * to the [AgentOrchestrator] when the user wants it DONE.
 */
class VoiceSessionController(
    internal val context: Context,
    private val repository: ChatRepository,
    private val settings: AgentSettings,
    private val orchestrator: AgentOrchestrator,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _voiceState = MutableStateFlow<VoiceState>(VoiceState.Idle)
    val voiceState: StateFlow<VoiceState> = _voiceState.asStateFlow()

    private val _voiceLevel = MutableStateFlow(0f)
    val voiceLevel: StateFlow<Float> = _voiceLevel.asStateFlow()

    private var sessionJob: Job? = null
    private var listenJob: Job? = null
    private var silenceJob: Job? = null
    private var runJob: Job? = null

    private var speech: SpeechService? = null
    private var systemSpeech: SpeechService? = null
    private var activeSpeech: SpeechService? = null
    private var tts: TtsClient? = null
    private var guide: GuideSession? = null

    /** True once the configured STT fails; the platform recognizer takes over. */
    private var configuredSttBroken = false

    @Volatile
    private var interceptorStop: (() -> Unit)? = null

    @Volatile
    private var delegatedStopRequested = false

    @Volatile
    private var userOverlaySession: Boolean? = null

    @Volatile
    private var overlayProgressLines: MutableList<String>? = null

    val isActive: Boolean get() = sessionJob?.isActive == true

    /** [VoiceSessionService] wires the tap-to-stop interceptor teardown here. */
    fun attachTapInterceptor(stop: () -> Unit) {
        interceptorStop = stop
    }

    /**
     * Starts a session: island + auto-listen (or a prefilled prompt if [task]
     * was passed by the assist entry point). Returns false when the model key
     * is missing (the caller should open the app).
     */
    fun start(systemWide: Boolean, task: String? = null, onSessionEnd: () -> Unit = {}): Boolean {
        if (isActive) return true
        if (!runBlocking(Dispatchers.IO) { settings.isConfigured() }) {
            scope.launch {
                repository.addAgentMessage(
                    "No model configured. Open Twent → Settings → Models & Parameters, " +
                        "pick a model and enter your API key.",
                    status = MessageStatus.ERROR,
                )
            }
            return false
        }

        orchestrator.bringChatForwardOnFinish = !systemWide
        guide = null // fresh tutor context (and current keys/accessibility) per session
        // A fresh session starts a fresh agent conversation too. Follow-ups
        // typed into the island within the SAME session (no new start()) keep
        // the previous task's context via the orchestrator's retained loop.
        orchestrator.resetConversation()

        sessionJob = scope.launch {
            try {
                val text = task.orEmpty()
                configuredSttBroken = false
                _voiceState.value = VoiceState.Input(hint = HINT_WAKE, text = text)
                if (text.isBlank()) beginListening() else stopListening()
                // The session lives until stop()/dismiss(); everything else is event-driven.
                while (isActive) delay(SESSION_TICK_MS)
            } finally {
                teardown()
            }
        }
        return true
    }

    /** The user edits the field (typing) — stop listening per the spec. */
    fun onTextChanged(text: String) {
        stopListening()
        val s = _voiceState.value
        if (s is VoiceState.Input) {
            _voiceState.value = s.copy(text = text, listening = false)
        }
    }

    /** The user focuses the field — that's a typing intent, stop listening. */
    fun onTextFocused() {
        stopListening()
        val s = _voiceState.value
        if (s is VoiceState.Input && s.listening) {
            _voiceState.value = s.copy(listening = false)
        }
    }

    /** User hits send (or the STT final / 2s-silence fired). */
    fun send(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        stopListening()
        userOverlaySession = true
        beginRun(trimmed)
    }

    /** Tap the working pill — stop the task, show "Ask Follow Up". */
    fun tapToStop() {
        // Remember a user stop so a delegated OVERLAY run (which runs inline in
        // the caller's coroutine, not in runJob) can report "task stopped by
        // user" back to the delegating chat agent.
        delegatedStopRequested = true
        stopRunningTask()
        _voiceState.value = VoiceState.Input(hint = HINT_FOLLOW_UP, listening = false)
    }

    /** Fully dismiss the assistant (tap outside / second tap / tile off). */
    fun stop() {
        sessionJob?.cancel()
        sessionJob = null
    }

    // ---- voice (Twent SpeechService, with platform-recognizer fallback) -------

    /**
     * Picks the STT provider: the user's configured Twent STT when it can work
     * (on-device sherpa needs the bundled model; HTTP STT needs its endpoint),
     * otherwise the Android platform recognizer.
     */
    private fun pickSpeech(): SpeechService {
        if (configuredSttBroken) return pickSystemSpeech()
        val primary = speech ?: runCatching {
            SpeechServiceFactory.createSpeechService(context)
        }.getOrNull()
        if (primary == null) {
            AgentLog.log("VOICE_STT", "configured STT unavailable — using platform recognizer")
            configuredSttBroken = true
            return pickSystemSpeech()
        }
        speech = primary
        if (primary is SherpaSpeechProvider && !sherpaModelPresent()) {
            AgentLog.log("VOICE_STT", "on-device sherpa STT model not bundled — using platform recognizer")
            return pickSystemSpeech()
        }
        return primary
    }

    private fun pickSystemSpeech(): SpeechService {
        systemSpeech?.let { return it }
        return SystemSpeechRecognizerProvider(context).also { systemSpeech = it }
    }

    /** Cheap check for the sherpa-ncnn model the on-device STT needs in assets. */
    private fun sherpaModelPresent(): Boolean = runCatching {
        !context.assets
            .list("models/sherpa-ncnn-streaming-zipformer-bilingual-zh-en-2023-02-13")
            .isNullOrEmpty()
    }.getOrDefault(false)

    private suspend fun tryStart(service: SpeechService): Boolean {
        val initialized = runCatching {
            if (!service.isInitialized.value) service.initialize() else true
        }.getOrDefault(false)
        if (!initialized) return false
        return runCatching {
            service.startRecognition(
                languageCode = defaultLanguage(),
                continuousMode = true,
                partialResults = true,
            )
        }.getOrDefault(false)
    }

    private fun beginListening() {
        stopListening()
        listenJob = scope.launch {
            var service = pickSpeech()
            var started = tryStart(service)
            if (!started && service !== systemSpeech) {
                configuredSttBroken = true
                service = pickSystemSpeech()
                started = tryStart(service)
            }
            if (!started) {
                // Never a silent no-op: tell the user the mic isn't available.
                AgentLog.log("VOICE_STT", "no usable speech recognizer")
                _voiceState.value =
                    VoiceState.Input(hint = "Mic unavailable — tap & type", listening = false)
                return@launch
            }
            activeSpeech = service
            val active = service
            launch {
                active.volumeLevelFlow.collect { level ->
                    _voiceLevel.value = level.coerceIn(0f, 1f)
                }
            }
            launch {
                // Only a CHANGED partial re-arms the 2s-silence submit: the
                // recognizer re-streams the same partial across continuous
                // restarts, which would otherwise starve the timer forever and
                // the message would never be sent.
                var lastPartial = ""
                active.recognitionResultFlow.collect { result ->
                    val text = result.text.trim()
                    if (text.isEmpty()) return@collect
                    val s = _voiceState.value
                    if (s !is VoiceState.Input || !s.listening) return@collect
                    _voiceState.value = s.copy(text = text)
                    if (result.isFinal) {
                        AgentLog.log("VOICE_STT", "final: $text")
                        send(text)
                    } else if (text != lastPartial) {
                        lastPartial = text
                        resetSilenceTimer(text)
                    }
                }
            }
            launch {
                active.recognitionErrorFlow.collect { err ->
                    AgentLog.log("VOICE_STT", "error ${err.code}: ${err.message}")
                    if (active !== systemSpeech) {
                        // Configured STT broke mid-session — swap to the platform
                        // recognizer once, then keep listening.
                        configuredSttBroken = true
                        listenJob?.cancel()
                        beginListening()
                    }
                }
            }
        }
    }

    private fun stopListening() {
        silenceJob?.cancel()
        silenceJob = null
        listenJob?.cancel()
        listenJob = null
        activeSpeech?.let { s -> scope.launch { runCatching { s.stopRecognition() } } }
        activeSpeech = null
    }

    /** Re-arm the 2s-silence auto-submit on each new partial result. */
    private fun resetSilenceTimer(current: String) {
        silenceJob?.cancel()
        silenceJob = scope.launch {
            delay(SILENCE_TIMEOUT_MS)
            val s = _voiceState.value
            if (s is VoiceState.Input && s.listening) {
                send(current)
            }
        }
    }

    // ---- agent run (Twent's LLM via the Tappy routing) ---------------------

    private fun beginRun(task: String) {
        stopListening()
        guide?.clearOverlay()
        _voiceState.value = VoiceState.Working(task)

        val userSession = userOverlaySession == true
        if (userSession) {
            overlayProgressLines = mutableListOf()
            orchestrator.progressCollector = overlayProgressLines
        } else {
            overlayProgressLines = null
            orchestrator.progressCollector = null
        }

        runJob = scope.launch {
            try {
                val reply = handleUtterance(task).summary.decodeHtmlEntities()
                guide?.clearOverlay()
                stopTapInterceptor()
                _voiceState.value = VoiceState.Result(reply)
                speak(reply)
                delay(RESULT_SHOW_MS)
                if (_voiceState.value is VoiceState.Result) {
                    _voiceState.value = VoiceState.Input(hint = HINT_FOLLOW_UP, listening = false)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                stopTapInterceptor()
                AgentLog.log("VOICE", "run error: ${e.message}")
                _voiceState.value =
                    VoiceState.Result("Something went wrong: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                if (userSession) {
                    val reply = (_voiceState.value as? VoiceState.Result)?.text.orEmpty()
                    AppGraph.saveOverlayChatHistory(
                        task = task,
                        reply = reply,
                        progressLines = overlayProgressLines.orEmpty(),
                    )
                    userOverlaySession = null
                    overlayProgressLines = null
                    orchestrator.progressCollector = null
                }
            }
        }
    }

    private suspend fun handleUtterance(task: String): AgentReply {
        // A parked agent question gets the user's reply before anything else.
        // A finished run keeps its conversation: the "Ask Follow Up" box must
        // continue the SAME loop so the model remembers the previous task
        // (completed, failed, or stopped) and the user's earlier messages.
        if (orchestrator.isAwaitingUser || orchestrator.hasConversation) {
            return orchestrator.handleVoice(task)
        }
        // App-tagged prompts go straight to the agent: the @mention means "open
        // this app" (the orchestrator launches it and drives the task there).
        if (MENTION_REGEX.containsMatchIn(task)) {
            return orchestrator.handleVoice(task)
        }
        // Clear action requests go straight to the phone-operating agent. This
        // avoids an extra guide screenshot + guide-model turn before automation
        // starts. Only genuinely explanatory/tutorial questions use GuideSession.
        if (isDirectActionRequest(task)) {
            return orchestrator.handleVoice(task)
        }

        // Screen-aware tutor; falls back to the plain agent when accessibility is off.
        val guideSession = ensureGuide()
            ?: return orchestrator.handleVoice(task)
        return when (val outcome = guideSession.handle(task)) {
            is GuideOutcome.Spoken -> AgentReply(outcome.text)
            is GuideOutcome.Delegate -> {
                val reply = orchestrator.handleVoice(outcome.task)
                guideSession.recordAgentResult(reply.summary)
                reply
            }
        }
    }

    /**
     * Runs a DELEGATED task on the overlay AI agent — the EXACT same agent the
     * user drives via the home/power long-press. Used by bot/subagent runs of
     * [com.twent.core.bots.AgentType.OVERLAY] (see AgentRunExecutor).
     *
     * The user sees the identical experience as a long-press run: the dynamic
     * island appears (or is reused) with the task, the working pill + purple
     * progress toast show while the agent drives the screen, the guide's cursor
     * pointer + shape highlighter explain screens for "what is on screen"
     * questions, and the final reply is shown on the island AND spoken by TTS.
     *
     * Isolation: the orchestrator's retained conversation is reset so a
     * delegated run never inherits (or corrupts) the user's session context.
     *
     * Report-back: two-part generation. The agent writes a SHORT user-facing
     * summary (shown/spoken on the island) AND a DETAILED report of everything
     * it did as separate task_complete fields. The returned
     * [DelegatedOverlayOutcome] carries the short summary as [reply] and the
     * full report as [stepReport] (falling back to a compact step trace parsed
     * from the agent's run log when the agent produced no report), so the
     * parent chat agent knows exactly what the subagent did. The ISLAND
     * shows/speaks only the agent's own short summary — never a truncated
     * version of the report. The full report is returned to the caller only —
     * it is meant for the delegating parent agent and the SubagentCard, not
     * the user's ears. Even on tap-to-stop the report carries what was
     * completed up to the stop (partial reply text + steps logged so far).
     *
     * Redirect: when [bringToForegroundOnFinish] is true (every delegated
     * overlay execution — bot OR subagent; never for user long-press
     * sessions), the Twent chat activity is brought to the foreground on EVERY
     * terminal outcome — completion, failure, and tap-to-stop — so the user
     * lands on the report instead of missing it. On tap-to-stop the reply is
     * "task stopped by user" but the partial report still accompanies it.
     *
     * Never throws, except [CancellationException] which propagates so the
     * caller can mark the run CANCELLED.
     */
    suspend fun runDelegatedOverlayTask(
        task: String,
        bringToForegroundOnFinish: Boolean = false,
    ): DelegatedOverlayOutcome {
        if (!ensureDelegatedSession(task)) {
            return DelegatedOverlayOutcome(
                reply = "$DELEGATED_FAILURE_PREFIX: the voice session could not start " +
                    "(is the accessibility service enabled and RECORD_AUDIO granted?)",
            )
        }
        // A session is up. If a user run was in flight, stop it and take over.
        if (runJob != null) stopRunningTask()
        stopListening()
        delegatedStopRequested = false
        guide?.clearOverlay()
        orchestrator.resetConversation()
        _voiceState.value = VoiceState.Working(task)
        val logFileAtStart = AgentLog.currentRunFile

        return try {
            // Two-part generation: the agent writes a SHORT user-facing summary
            // (island/TTS) and a DETAILED report (parent) as separate texts.
            val runResult = handleUtterance(task)
            val reply = runResult.summary.decodeHtmlEntities()
            val agentReport = runResult.report.decodeHtmlEntities()
            val stopped = delegatedStopRequested
            guide?.clearOverlay()
            stopTapInterceptor()
            if (stopped) {
                // tapToStop() already parked the island in follow-up mode. The
                // run still reports what it completed UP TO THE STOP (partial
                // reply text + action steps from the run log) and, for subagent
                // runs, still redirects to the Twent chat so the user sees it.
                _voiceState.value = VoiceState.Input(hint = HINT_FOLLOW_UP, listening = false)
                if (bringToForegroundOnFinish) orchestrator.bringChatToForeground(force = true)
                DelegatedOverlayOutcome(
                    reply = STOPPED_REPLY,
                    stepReport = buildStepReport(logFileAtStart, partialReply = reply),
                    success = false,
                    stoppedByUser = true,
                )
            } else {
                // The ISLAND shows/speaks the agent's SHORT user-facing summary —
                // never a truncated version of the report. The detailed report
                // goes to the parent agent that delegated the run (the parent +
                // SubagentCard read the full text), not the user's ears.
                _voiceState.value = VoiceState.Result(reply)
                speak(reply)
                if (bringToForegroundOnFinish) orchestrator.bringChatToForeground(force = true)
                delay(RESULT_SHOW_MS)
                if (_voiceState.value is VoiceState.Result) {
                    _voiceState.value = VoiceState.Input(hint = HINT_FOLLOW_UP, listening = false)
                }
                // success=false here means the agent itself ended the run via
                // task_complete(success=false) — e.g. it genuinely could not
                // finish. Surface that so the delegating chat agent does not
                // treat an incomplete result as a win and re-delegate.
                DelegatedOverlayOutcome(
                    reply = reply,
                    stepReport = agentReport.ifBlank { buildStepReport(logFileAtStart) },
                    success = runResult.success,
                )
            }
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            stopTapInterceptor()
            AgentLog.log("VOICE", "delegated overlay run error: ${e.message}")
            _voiceState.value =
                VoiceState.Result("Something went wrong: ${e.message ?: e.javaClass.simpleName}")
            if (bringToForegroundOnFinish) orchestrator.bringChatToForeground(force = true)
            DelegatedOverlayOutcome(
                reply = "$DELEGATED_FAILURE_PREFIX: ${e.message ?: e.javaClass.simpleName}",
                stepReport = buildStepReport(logFileAtStart),
            )
        }
    }

    /**
     * Compiles a compact "what the overlay agent did" trace from the agent's
     * run log (AgentLog writes one file per run): every TOOL_USE step becomes
     * "Step N: tool(human-readable args)" and the RUN_END line becomes the
     * outcome. When the run never started a loop (guide-only explanation, agent
     * service off — detected by the run file not having changed since
     * [logFileAtStart]), falls back to [partialReply] (the reply text produced
     * up to that point) so a stopped run still reports what it completed.
     */
    private fun buildStepReport(logFileAtStart: File?, partialReply: String = ""): String {
        val file = AgentLog.currentRunFile
        // A run happened iff a NEW run file was created during the run, or the
        // pre-existing file was appended to. Guide-only explanations and early
        // failures never touch the run log — for those the [partialReply] text
        // (e.g. the guide's explanation) stands in as what was produced so far.
        var text = ""
        if (file != null) {
            val ran = file !== logFileAtStart ||
                (logFileAtStart != null && file.lastModified() != logFileAtStart.lastModified())
            if (ran) text = runCatching { file.readText() }.getOrNull() ?: ""
        }

        val actions = mutableListOf<String>()
        var outcome = ""
        if (text.isNotBlank()) {
            val lines = text.lines()
            var i = 0
            while (i < lines.size) {
                val line = lines[i].trim()
                when {
                    TOOL_USE_HEADER.matches(line) -> {
                        var j = i + 1
                        while (j < lines.size && lines[j].isBlank()) j++
                        if (j < lines.size) actions.add(formatToolAction(lines[j].trim()))
                        i = j
                    }
                    RUN_END_HEADER.matches(line) -> {
                        var j = i + 1
                        while (j < lines.size && lines[j].isBlank()) j++
                        if (j < lines.size) outcome = lines[j].trim()
                        i = j
                    }
                    else -> i++
                }
            }
        }

        val sb = StringBuilder()
        if (actions.isEmpty() && outcome.isBlank()) {
            // No tool trail (guide-only narration, or the loop never started):
            // report the reply text produced up to the stop.
            val partial = partialReply.trim()
            if (partial.isNotBlank() && partial != STOPPED_REPLY) {
                sb.append(partial.take(MAX_REPORT_TEXT))
            }
        } else {
            actions.takeLast(MAX_REPORT_STEPS).forEachIndexed { idx, action ->
                sb.append("Step ${idx + 1}: ").append(action).append('\n')
            }
            if (outcome.isNotBlank()) sb.append("Outcome: ").append(outcome)
            else sb.append("Outcome: did not complete — progress above.")
        }
        return sb.toString().trim()
    }

    /** "tap {"text":"Search"}" → "tap(Search)". Falls back to the bare tool name. */
    private fun formatToolAction(detail: String): String {
        val brace = detail.indexOfAny(charArrayOf('{', '['))
        val tool = if (brace > 0) detail.substring(0, brace).trim()
            else detail.take(24).trim().ifEmpty { "action" }
        val args = REPORT_ARG_KEYS.mapNotNull { key ->
            Regex("\"$key\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
                .find(detail)
                ?.groupValues
                ?.get(1)
                ?.replace("\\\"", "\"")
                ?.replace("\\n", " ")
                ?.take(48)
                ?.takeIf { it.isNotBlank() }
        }.distinct()
        return if (args.isEmpty()) tool else "$tool(${args.joinToString(", ")})"
    }

    /**
     * Makes sure a voice session (and thus the dynamic island) is up for a
     * delegated run: starts [VoiceSessionService] if nothing is running and
     * waits (bounded) for the service's own start() to bring the session up.
     * A user session that is already active counts as ready.
     */
    private suspend fun ensureDelegatedSession(task: String): Boolean {
        return try {
            if (isActive) return true
            VoiceSessionService.start(context, task)
            val deadline = SystemClock.uptimeMillis() + SESSION_START_WAIT_MS
            while (!isActive && SystemClock.uptimeMillis() < deadline) {
                delay(SESSION_START_POLL_MS)
            }
            isActive
        } catch (t: Throwable) {
            AgentLog.log("VOICE", "delegated session start failed: ${t.message}")
            false
        }
    }

    private fun stopRunningTask() {
        stopTapInterceptor()
        runJob?.cancel()
        runJob = null
        guide?.clearOverlay()
        orchestrator.cancelCurrentRun()
        stopTts()
    }

    /** Stops any in-flight TTS (guide narration or the finished-run reply). The
     *  TTS engine queues utterances and plays on regardless of coroutine
     *  cancellation, so tap-to-stop must stop it explicitly. */
    private fun stopTts() {
        val client = tts ?: return
        scope.launch { runCatching { client.stop() } }
    }

    /**
     * (Re)creates the guide when the accessibility service (and thus screen
     * visibility) is available. One guide persists across utterances so
     * follow-up questions keep their context.
     */
    private fun ensureGuide(): GuideSession? {
        val service = AgentAccessibilityService.instance ?: run {
            guide = null
            return null
        }
        guide?.let { return it }
        val ttsClient = tts ?: TtsClient(context).also { tts = it }
        return GuideSession(
            client = AgentClient(context),
            service = service,
            tts = ttsClient,
            // The island is hidden while the guide speaks; the reply itself is
            // shown via the Result state when the run finishes.
            onSpeaking = {},
        ).also { guide = it }
    }

    // ---- TTS (Twent VoiceService via TtsClient) -----------------------------

    private suspend fun speak(text: String) {
        if (text.isBlank()) return
        runCatching {
            val client = tts ?: TtsClient(context).also { tts = it }
            client.speak(text)
        }.onFailure { AgentLog.log("VOICE_TTS", "speak error: ${it.message}") }
    }

    // ---- teardown ----------------------------------------------------------

    private fun teardown() {
        stopListening()
        stopRunningTask()
        guide?.clearOverlay()
        runCatching { speech?.shutdown() }
        speech = null
        runCatching { systemSpeech?.shutdown() }
        systemSpeech = null
        _voiceState.value = VoiceState.Idle
        _voiceLevel.value = 0f
        orchestrator.bringChatForwardOnFinish = true
        onSessionEnd()
    }

    @Volatile
    private var onSessionEnd: () -> Unit = {}

    @Volatile
    private var onOverlayProgress: ((String) -> Unit)? = null

    private fun stopTapInterceptor() {
        interceptorStop?.invoke()
    }

    /**
     * Keeps the visual tutor for questions such as "what is on my screen?" while
     * routing explicit phone actions directly to AgentOrchestrator. This is
     * intentionally conservative: ambiguous requests remain guide-mediated.
     */
    private fun isDirectActionRequest(task: String): Boolean {
        val text = task.trim()
        if (text.isEmpty()) return false
        if (MENTION_REGEX.containsMatchIn(text) || URL_REGEX.containsMatchIn(text)) return true

        val lower = text.lowercase(Locale.ROOT)
        if (EXPLANATION_PREFIX_REGEX.containsMatchIn(lower) ||
            SCREEN_READING_EXPLANATION_REGEX.containsMatchIn(lower)
        ) return false
        return DIRECT_ACTION_PREFIX_REGEX.containsMatchIn(lower) ||
            DIRECT_ACTION_PHRASE_REGEX.containsMatchIn(lower) ||
            DIRECT_ACTION_NEEDS_REGEX.containsMatchIn(lower)
    }

    private fun defaultLanguage(): String = try {
        Locale.getDefault().toLanguageTag()
    } catch (_: Exception) {
        "en-US"
    }

    companion object {
        /** An @mention anywhere in the prompt means "open that app" — matches AgentOrchestrator. */
        private val MENTION_REGEX = Regex("""@([\w.]+)""")
        private val URL_REGEX = Regex("""(?:https?://|www\.|[\w-]+\.(?:com|org|net|io|co|ly)\b)""", RegexOption.IGNORE_CASE)
        private val EXPLANATION_PREFIX_REGEX = Regex(
            """^(?:what|why|how|where|when|who|which|explain|describe|tell me about|tell me what|show me how|teach me)\b""",
        )
        private val SCREEN_READING_EXPLANATION_REGEX = Regex(
            """^(?:show me|tell me|read|describe)\s+(?:what(?:'s| is)\s+)?(?:on|about)\s+(?:my|the)\s+screen\b""",
            RegexOption.IGNORE_CASE,
        )
        private val DIRECT_ACTION_PREFIX_REGEX = Regex(
            """^(?:(?:please|can you|could you|would you)\s+)?(?:open|launch|start|play|pause|stop|check|read|look up|find|search|navigate|go to|scroll|swipe|tap|click|type|enter|send|post|message|call|dial|book|order|buy|install|download|turn|set|enable|disable|delete|clear|close|switch|show)\b""",
        )
        private val DIRECT_ACTION_PHRASE_REGEX = Regex(
            """^(?:i want you to|do it for me|take me to|get me|help me (?:open|find|check|read|play|send|book|order))\b""",
        )
        private val DIRECT_ACTION_NEEDS_REGEX = Regex(
            """^(?:i need you to|i'd like you to|i would like you to)\s+(?:open|launch|start|play|check|read|find|search|send|book|order|call|navigate)\b""",
        )

        /** 2s of silence after speech = end of the user's message. */
        private const val SILENCE_TIMEOUT_MS = 2_000L

        /** How long a delegated run waits for the voice session to come up. */
        private const val SESSION_START_WAIT_MS = 5_000L

        /** Poll interval while waiting for the delegated voice session. */
        private const val SESSION_START_POLL_MS = 50L

        /** How long the reply stays on the island before follow-up mode. */
        private const val RESULT_SHOW_MS = 5_000L

        /** Session keep-alive tick (the session is cancelled, not timed out). */
        private const val SESSION_TICK_MS = 86_400_000L

        /** Reply returned by a delegated run when the user taps the working pill. */
        const val STOPPED_REPLY = "task stopped by user"

        /** Prefix of failure replies returned by [runDelegatedOverlayTask]. */
        const val DELEGATED_FAILURE_PREFIX = "Delegated overlay run failed"

        /** Max length of the [buildStepReport] partial-reply fallback. */
        private const val MAX_REPORT_TEXT = 4_000

        /** [AgentLog] TOOL_USE header: "[HH:mm:ss.SSS] TOOL_USE step=N". */
        private val TOOL_USE_HEADER = Regex("""\[\d{2}:\d{2}:\d{2}\.\d{3}\] TOOL_USE step=\d+""")

        /** [AgentLog] RUN_END header: "[HH:mm:ss.SSS] RUN_END". */
        private val RUN_END_HEADER = Regex("""\[\d{2}:\d{2}:\d{2}\.\d{3}\] RUN_END""")

        /** JSON arg keys pulled into the step report for human-readable actions. */
        private val REPORT_ARG_KEYS =
            listOf("text", "label", "element_text", "description", "app", "package", "url", "query", "value", "message")

        /** Max steps kept in a step report. */
        private const val MAX_REPORT_STEPS = 30
    }
}

/**
 * Result of a delegated overlay run: the [reply] is the SHORT user-facing
 * summary the agent generated (spoken/shown on the island — also the marker
 * string for stopped/failed runs); [stepReport] is the DETAILED report the
 * agent wrote for the delegating parent (falling back to a compact "what the
 * agent did" trace compiled from the run log when the agent produced no
 * report). The two texts are generated separately by the agent; the reply is
 * never a truncated version of the report. The final chat message shows the
 * reply followed by the report so the parent agent and the user both see the
 * full account of the run.
 *
 * [success] / [stoppedByUser] carry the run's terminal status so the caller
 * ([AgentRunExecutor]) can classify the run correctly. A genuine task FAILURE
 * (the agent returned success=false — e.g. it hit a stall) must be reported as
 * a failure, NOT as a successful (but empty) result, otherwise the delegating
 * chat agent re-delegates the same task. [stoppedByUser] distinguishes a user
 * tap-to-stop from an autonomous failure so the latter still marks the run
 * FAILED while a user stop is reported as CANCELLED.
 */
data class DelegatedOverlayOutcome(
    val reply: String,
    val stepReport: String = "",
    val success: Boolean = true,
    val stoppedByUser: Boolean = false,
)
