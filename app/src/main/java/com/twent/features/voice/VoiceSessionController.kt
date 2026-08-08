package com.twent.features.voice

import android.content.Context
import com.twent.api.speech.SherpaSpeechProvider
import com.twent.api.speech.SpeechService
import com.twent.api.speech.SpeechServiceFactory
import com.twent.api.speech.SystemSpeechRecognizerProvider
import com.twent.features.agent.AgentAccessibilityService
import com.twent.features.agent.AgentLog
import com.twent.features.agent.AgentOrchestrator
import com.twent.features.agent.llm.AgentClient
import com.twent.features.data.ChatRepository
import com.twent.features.data.MessageStatus
import com.twent.features.guide.GuideOutcome
import com.twent.features.guide.GuideSession
import com.twent.features.settings.AgentSettings
import com.twent.features.voice.VoiceState.Companion.HINT_FOLLOW_UP
import com.twent.features.voice.VoiceState.Companion.HINT_WAKE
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
    private val context: Context,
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
        beginRun(trimmed)
    }

    /** Tap the working pill — stop the task, show "Ask Follow Up". */
    fun tapToStop() {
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

        runJob = scope.launch {
            try {
                // Decode HTML/XML references (&quot;, &amp;, …) the model or the
                // guide may have left in the final reply before it is shown on
                // the island and read aloud by TTS.
                val reply = handleUtterance(task).decodeHtmlEntities()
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
            }
        }
    }

    private suspend fun handleUtterance(task: String): String {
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
            is GuideOutcome.Spoken -> outcome.text
            is GuideOutcome.Delegate -> {
                val reply = orchestrator.handleVoice(outcome.task)
                guideSession.recordAgentResult(reply)
                reply
            }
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

        /** How long the reply stays on the island before follow-up mode. */
        private const val RESULT_SHOW_MS = 5_000L

        /** Session keep-alive tick (the session is cancelled, not timed out). */
        private const val SESSION_TICK_MS = 86_400_000L
    }
}