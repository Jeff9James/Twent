package com.twent.features.voice

import android.content.Context
import com.twent.api.speech.SpeechService
import com.twent.api.speech.SpeechServiceFactory
import com.twent.features.agent.AgentAccessibilityService
import com.twent.features.agent.AgentLog
import com.twent.features.agent.AgentOrchestrator
import com.twent.features.agent.llm.AgentClient
import com.twent.features.data.ChatRepository
import com.twent.features.data.MessageStatus
import com.twent.features.guide.GuideOutcome
import com.twent.features.guide.GuideSession
import com.twent.features.settings.AgentSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The conversational voice loop, extracted from the chat session so it can be
 * hosted from the system-wide foreground service. One instance (via
 * [com.twent.features.AppGraph]).
 *
 * Flow per utterance: listen (Twent's `SpeechService`) → route → respond
 * (Twent's `VoiceService` via [TtsClient]) → listen again. Routing:
 *  1. A parked agent ask_user question always gets the reply first.
 *  2. Otherwise the utterance goes to the [GuideSession] tutor, which can see
 *     the screen, talk, and point via the annotation overlay.
 *  3. If the guide decides the user wants it DONE, it delegates and the task
 *     runs through [AgentOrchestrator.handleVoice]; the result is spoken and
 *     fed back into the guide conversation.
 *
 * STT/TTS come from Twent's own services; the LLM comes from Twent's
 * "Models & Parameters" configuration (model + API key) via [AgentClient].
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

    private var sessionJob: Job? = null
    private var guide: GuideSession? = null

    val isActive: Boolean get() = sessionJob?.isActive == true

    /**
     * Starts a session. [systemWide] sessions don't pull the chat screen to
     * the foreground when a run finishes — the user stays in the app they're in.
     * Callers must hold RECORD_AUDIO. Returns false if the model key is missing.
     */
    fun start(systemWide: Boolean, onSessionEnd: () -> Unit = {}): Boolean {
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

        val stt: SpeechService = SpeechServiceFactory.createSpeechService(context)
        val tts: TtsClient = TtsClient(context)
        AgentLog.log("VOICE", "provider: Twent SpeechService + VoiceService")

        orchestrator.bringChatForwardOnFinish = !systemWide
        guide = null // fresh tutor context (and current keys/accessibility) per session

        sessionJob = scope.launch {
            try {
                while (isActive) {
                    guide?.clearOverlay()
                    _voiceState.value = VoiceState.Listening("")
                    val utterance = withTimeoutOrNull(LISTEN_TIMEOUT_MS) {
                        transcribeUtterance(stt) { interim ->
                            _voiceState.value = VoiceState.Listening(interim)
                        }
                    }?.trim()

                    // Nothing said within the window — dismiss like Siri does.
                    if (utterance == null) break
                    if (utterance.isEmpty()) continue

                    repository.addUserMessage(utterance)
                    _voiceState.value = VoiceState.Working(utterance)
                    handleUtterance(utterance, tts)
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                AgentLog.log("VOICE", "session error: ${e.message}")
                repository.addAgentMessage(
                    e.message ?: "Voice mode hit an error.",
                    status = MessageStatus.ERROR,
                )
            } finally {
                guide?.clearOverlay()
                runCatching { stt.shutdown() }
                _voiceState.value = VoiceState.Idle
                orchestrator.bringChatForwardOnFinish = true
                onSessionEnd()
            }
        }
        return true
    }

    fun stop() {
        sessionJob?.cancel()
        sessionJob = null
        _voiceState.value = VoiceState.Idle
    }

    /**
     * Listens for a single utterance through Twent's [SpeechService]: start
     * recognition, surface partials via [onInterim], return once a final result
     * lands or the listen window elapses (dismiss, like Siri).
     */
    private suspend fun transcribeUtterance(
        stt: SpeechService,
        onInterim: (String) -> Unit,
    ): String? {
        if (!stt.isInitialized.value) {
            if (!runCatching { stt.initialize() }.getOrDefault(false)) return null
        }
        if (!runCatching { stt.startRecognition(languageCode = "en-US", partialResults = true) }
                .getOrDefault(false)
        ) {
            return null
        }
        return try {
            withTimeoutOrNull(LISTEN_TIMEOUT_MS) {
                stt.recognitionResultFlow
                    .dropWhile { it.isFinal } // skip a stale final from the previous utterance
                    .first { result ->
                        if (result.isFinal) {
                            true
                        } else {
                            onInterim(result.text)
                            false
                        }
                    }
            }?.text?.trim()
        } finally {
            runCatching { stt.stopRecognition() }
        }
    }

    private suspend fun handleUtterance(utterance: String, tts: TtsClient) {
        // A parked agent question gets the user's reply before anything else.
        if (orchestrator.isAwaitingUser) {
            val reply = orchestrator.handleVoice(utterance)
            _voiceState.value = VoiceState.Speaking(reply)
            speak(tts, reply)
            return
        }

        val guideSession = ensureGuide(tts)
        if (guideSession == null) {
            // No accessibility service: the guide can't see the screen. Fall back
            // to the plain agent path, which posts its own setup-error message.
            val reply = orchestrator.handleVoice(utterance)
            _voiceState.value = VoiceState.Speaking(reply)
            speak(tts, reply)
            return
        }

        when (val outcome = guideSession.handle(utterance)) {
            is GuideOutcome.Spoken -> {
                // The guide already spoke segment-by-segment; log it to chat.
                repository.addAgentMessage(outcome.text)
            }

            is GuideOutcome.Delegate -> {
                _voiceState.value = VoiceState.Working(outcome.task)
                val reply = orchestrator.handleVoice(outcome.task)
                guideSession.recordAgentResult(reply)
                _voiceState.value = VoiceState.Speaking(reply)
                speak(tts, reply)
            }
        }
    }

    /**
     * (Re)creates the guide when the service or key becomes available. One guide
     * persists across utterances so follow-up questions keep their context.
     */
    private fun ensureGuide(tts: TtsClient): GuideSession? {
        val service = AgentAccessibilityService.instance ?: run {
            guide = null
            return null
        }
        guide?.let { return it }
        return GuideSession(
            client = AgentClient(context),
            service = service,
            tts = tts,
            onSpeaking = { text -> _voiceState.value = VoiceState.Speaking(text) },
        ).also { guide = it }
    }

    private suspend fun speak(tts: TtsClient, text: String) {
        runCatching { tts.speak(text) }
            .onFailure { AgentLog.log("VOICE_TTS", "speak error: ${it.message}") }
    }

    companion object {
        /** How long the mic stays open waiting for one utterance before dismissing. */
        private const val LISTEN_TIMEOUT_MS = 30_000L
    }
}