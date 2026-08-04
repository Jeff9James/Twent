package com.twent.features.overlay

import android.content.Context
import com.twent.api.speech.SpeechService
import com.twent.api.speech.SpeechServiceFactory
import com.twent.api.voice.VoiceService
import com.twent.api.voice.VoiceServiceFactory
import com.twent.features.agent.AgentOrchestrator
import com.twent.features.voice.VoiceSessionService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

/** The dynamic-island user-facing states. */
private const val HINT_WAKE = "Wanna get something done?"
private const val HINT_FOLLOW_UP = "Ask a follow-up"

sealed interface OverlayUiState {
    data object Hidden : OverlayUiState

    /** Island shown, ready for voice + text. `listening` = mic active. */
    data class Input(
        val hint: String = HINT_WAKE,
        val text: String = "",
        val listening: Boolean = true,
    ) : OverlayUiState

    /** Agent is executing — the island is fully hidden (nothing on screen). */
    data object Working : OverlayUiState

    /** Agent finished — summary shown briefly, then the island lets you follow up. */
    data class Result(val text: String) : OverlayUiState

    /** Tap-to-stop island: ask a follow-up or tap outside to dismiss. */
    data class FollowUp(val hint: String = HINT_FOLLOW_UP, val text: String = "") : OverlayUiState
}

/**
 * Controller for the dynamic-island assistant. Wires Twent's on-device speech
 * (STT via [SpeechService], TTS via [VoiceService]) to Twent's configured LLM
 * through the agent [AgentOrchestrator], and drives the whole
 * listen → transcribe → send → work → stop/follow-up lifecycle.
 */
class OverlayAgentViewModel(
    private val context: Context,
    private val orchestrator: AgentOrchestrator,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow<OverlayUiState>(OverlayUiState.Hidden)
    val state: StateFlow<OverlayUiState> = _state.asStateFlow()

    private val _voiceLevel = MutableStateFlow(0f)
    val voiceLevel: StateFlow<Float> = _voiceLevel.asStateFlow()

    private var speech: SpeechService? = null
    private var voice: VoiceService? = null

    private var runJob: Job? = null
    private var silenceJob: Job? = null
    private var listenJob: Job? = null
    private var holdOpenJob: Job? = null

    // ---- external commands --------------------------------------------------

    /**
     * Called by [VoiceSessionService] when a session starts
     * (home/power long-press → DIGITAL ASSISTANT, ASSIST intent or QS tile).
     */
    fun start(task: String?) {
        // A second activation while working stops the current run first.
        stopRunningTask()
        val text = task.orEmpty()
        _state.value = OverlayUiState.Input(
            hint = HINT_WAKE,
            text = text,
            listening = text.isBlank(),
        )
        if (text.isBlank()) {
            beginListening()
        }
    }

    /** The user edits the field (typing) — stop listening per the spec. */
    fun onTextChanged(text: String) {
        stopListening()
        val s = _state.value
        if (s is OverlayUiState.Input) {
            _state.value = s.copy(text = text, listening = false)
        }
    }

    /** The user focuses the keyboard field — that's a typing intent, stop listening. */
    fun onTextFocused() {
        stopListening()
        val s = _state.value
        if (s is OverlayUiState.Input && s.listening) {
            _state.value = s.copy(listening = false)
        }
    }

    /** User hits send / 2s-silence fires. */
    fun send(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        stopListening()
        beginRun(trimmed)
    }

    /** One tap anywhere while working — stop the task, show "Ask Follow Up". */
    fun tapToStop() {
        stopRunningTask()
        _state.value = OverlayUiState.FollowUp()
        scheduleAutoDismiss()
    }

    /** Tap outside the island / back — fully dismiss the assistant. */
    fun dismiss() {
        holdOpenJob?.cancel()
        stopListening()
        stopRunningTask()
        _state.value = OverlayUiState.Hidden
        VoiceSessionService.stop()
    }

    // ---- voice (Twent SpeechService) ---------------------------------------

    private fun beginListening() {
        stopListening()
        val service = speech ?: SpeechServiceFactory.createSpeechService(context)
            .also { speech = it }
        listenJob = scope.launch {
            if (!service.isInitialized.value) {
                runCatching { service.initialize() }
            }
            if (!service.isRecognizing) {
                runCatching {
                    service.startRecognition(
                        languageCode = defaultLanguage(),
                        continuousMode = true,
                        partialResults = true,
                    )
                }
            }
            launch {
                service.volumeLevelFlow.collect { level ->
                    _voiceLevel.value = level.coerceIn(0f, 1f)
                }
            }
            launch {
                service.recognitionResultFlow.collect { result ->
                    val text = result.text.trim()
                    if (text.isEmpty()) return@collect
                    val s = _state.value
                    if (s !is OverlayUiState.Input || !s.listening) return@collect
                    _state.value = s.copy(text = text)
                    if (result.isFinal) {
                        send(text)
                    } else {
                        resetSilenceTimer(text)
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
        speech?.let { s -> scope.launch { runCatching { s.stopRecognition() } } }
    }

    /** Re-arm the 2s-silence auto-submit on each new partial result. */
    private fun resetSilenceTimer(current: String) {
        silenceJob?.cancel()
        silenceJob = scope.launch {
            delay(SILENCE_TIMEOUT_MS)
            val s = _state.value
            if (s is OverlayUiState.Input && s.listening) {
                send(current)
            }
        }
    }

    // ---- agent run (Twent's LLM via AgentOrchestrator) ---------------------

    private fun beginRun(task: String) {
        holdOpenJob?.cancel()
        stopListening()
        _state.value = OverlayUiState.Working

        runJob = scope.launch {
            try {
                val reply = orchestrator.handleVoice(task)
                stopTapInterceptor()
                _state.value = OverlayUiState.Result(reply)
                speakReply(reply)
                delay(RESULT_SHOW_MS)
                if (_state.value is OverlayUiState.Result) {
                    _state.value = OverlayUiState.FollowUp()
                    scheduleAutoDismiss()
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                stopTapInterceptor()
                _state.value = OverlayUiState.Result(
                    "Something went wrong: ${e.message ?: e.javaClass.simpleName}",
                )
            }
        }
    }

    private fun stopRunningTask() {
        stopTapInterceptor()
        runJob?.cancel()
        runJob = null
        orchestrator.cancelCurrentRun()
    }

    /** After showing "Ask Follow Up", dismiss the island if left untouched. */
    private fun scheduleAutoDismiss() {
        holdOpenJob?.cancel()
        holdOpenJob = scope.launch {
            delay(HOLD_OPEN_MS)
            if (_state.value is OverlayUiState.FollowUp) dismiss()
        }
    }

    // ---- TTS (Twent VoiceService) -------------------------------------------

    private suspend fun speakReply(text: String) {
        if (text.isBlank()) return
        runCatching {
            val service = voice ?: VoiceServiceFactory.createVoiceService(context).also { voice = it }
            if (!service.isInitialized) {
                runCatching { service.initialize() }
            }
            service.speak(text)
        }
    }

    fun shutdown() {
        stopListening()
        stopRunningTask()
        holdOpenJob?.cancel()
        runCatching { speech?.shutdown() }
        speech = null
        // VoiceService is shared Twent infra — leave it running for the rest of the app.
        voice = null
        scope.cancel()
    }

    // ---- tap-to-stop interceptor hook --------------------------------------

    @Volatile
    private var interceptorStop: (() -> Unit)? = null

    /** [VoiceSessionService] wires the tap-to-stop interceptor here. */
    fun attachTapInterceptor(stop: () -> Unit) {
        interceptorStop = stop
    }

    private fun stopTapInterceptor() {
        interceptorStop?.invoke()
    }

    private fun defaultLanguage(): String = try {
        Locale.getDefault().toLanguageTag()
    } catch (_: Exception) {
        "en-US"
    }

    companion object {
        const val HINT_WAKE = "Wanna get something done?"
        const val HINT_FOLLOW_UP = "Ask Follow Up"
        private const val SILENCE_TIMEOUT_MS = 2_000L
        private const val RESULT_SHOW_MS = 5_000L
        private const val HOLD_OPEN_MS = 4_000L
    }
}
