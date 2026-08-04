package com.twent.api.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.twent.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * [SpeechService] backed by the Android platform speech recognizer
 * ([SpeechRecognizer]). Used as the fallback so the assistant's mic works out
 * of the box even when Twent's on-device STT model isn't bundled in the APK.
 *
 * It mirrors the [SherpaSpeechProvider] contract exactly: live partials stream
 * into [recognitionResultFlow], a final result is emitted when the recognizer
 * settles, RMS level drives [volumeLevelFlow] (the island's voice bars), and
 * errors surface on [recognitionErrorFlow]. [SpeechRecognizer] only produces
 * one utterance per `startListening`, so continuous mode re-arms it after each
 * final result.
 */
class SystemSpeechRecognizerProvider(private val context: Context) : SpeechService {

    // SpeechRecognizer is bound to the main thread (its callbacks arrive there).
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var recognizer: SpeechRecognizer? = null
    private var restartJob: Job? = null

    private var continuous = false
    private var partialsEnabled = true
    private var language = "en-US"

    private val _recognitionState = MutableStateFlow(SpeechService.RecognitionState.UNINITIALIZED)
    override val currentState: SpeechService.RecognitionState get() = _recognitionState.value
    override val recognitionStateFlow: StateFlow<SpeechService.RecognitionState> =
        _recognitionState.asStateFlow()

    private val _recognitionResult = MutableStateFlow(SpeechService.RecognitionResult(""))
    override val recognitionResultFlow: StateFlow<SpeechService.RecognitionResult> =
        _recognitionResult.asStateFlow()

    private val _recognitionError = MutableStateFlow(SpeechService.RecognitionError(0, ""))
    override val recognitionErrorFlow: StateFlow<SpeechService.RecognitionError> =
        _recognitionError.asStateFlow()

    private val _isInitialized = MutableStateFlow(false)
    override val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    private val _volumeLevelFlow = MutableStateFlow(0f)
    override val volumeLevelFlow: StateFlow<Float> = _volumeLevelFlow.asStateFlow()

    override val isRecognizing: Boolean
        get() = _recognitionState.value == SpeechService.RecognitionState.RECOGNIZING

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {
            // rmsdB is loosely a decibel scale; normalize so speech reads as
            // visible bars. Purely cosmetic — conservative bounds.
            _volumeLevelFlow.value = ((rmsdB + 10f) / 30f).coerceIn(0f, 1f)
        }

        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onPartialResults(partialResults: Bundle?) {
            if (!partialsEnabled) return
            val text = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (text.isNotEmpty()) {
                _recognitionResult.value = SpeechService.RecognitionResult(text, isFinal = false)
            }
        }

        override fun onResults(results: Bundle?) {
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (text.isNotEmpty()) {
                _recognitionResult.value = SpeechService.RecognitionResult(text, isFinal = true)
            }
            // Each utterance ends after onResults — re-arm only in continuous mode.
            if (continuous) {
                scheduleRestart()
            } else {
                _recognitionState.value = SpeechService.RecognitionState.IDLE
            }
        }

        override fun onError(error: Int) {
            val message = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH -> "No speech heard"
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Speech timeout"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Recognizer busy"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mic permission missing"
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                    "Network/recognizer error"
                else -> "Recognition error $error"
            }
            _recognitionError.value = SpeechService.RecognitionError(error, message)
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                -> if (continuous) scheduleRestart()
                else _recognitionState.value = SpeechService.RecognitionState.ERROR
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    override suspend fun initialize(): Boolean = withContext(Dispatchers.Main) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            AppLogger.e("SystemSTT", "No speech recognition service on this device")
            _recognitionState.value = SpeechService.RecognitionState.ERROR
            _recognitionError.value =
                SpeechService.RecognitionError(-1, "No speech recognition service")
            return@withContext false
        }
        _isInitialized.value = true
        _recognitionState.value = SpeechService.RecognitionState.IDLE
        true
    }

    override suspend fun startRecognition(
        languageCode: String,
        continuousMode: Boolean,
        partialResults: Boolean,
    ): Boolean = withContext(Dispatchers.Main) {
        if (!_isInitialized.value && !initialize()) return@withContext false
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return@withContext false

        continuous = continuousMode
        partialsEnabled = partialResults
        language = languageCode.ifBlank { "en-US" }

        restartJob?.cancel()
        restartJob = null

        val sr = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { sr ->
            sr.setRecognitionListener(listener)
            recognizer = sr
        }

        _recognitionState.value = SpeechService.RecognitionState.RECOGNIZING
        _recognitionResult.value = SpeechService.RecognitionResult("")
        _recognitionError.value = SpeechService.RecognitionError(0, "")
        try {
            sr.startListening(buildIntent())
            true
        } catch (e: Exception) {
            AppLogger.e("SystemSTT", "startListening failed", e)
            _recognitionState.value = SpeechService.RecognitionState.ERROR
            _recognitionError.value =
                SpeechService.RecognitionError(-2, e.message ?: "Recognition start failed")
            false
        }
    }

    override suspend fun stopRecognition(): Boolean = withContext(Dispatchers.Main) {
        restartJob?.cancel()
        restartJob = null
        if (_recognitionState.value == SpeechService.RecognitionState.RECOGNIZING) {
            _recognitionState.value = SpeechService.RecognitionState.IDLE
            // cancel() discards buffered audio (no trailing final result).
            runCatching { recognizer?.cancel() }
        }
        _volumeLevelFlow.value = 0f
        true
    }

    override suspend fun cancelRecognition() {
        stopRecognition()
    }

    override fun shutdown() {
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    override suspend fun getSupportedLanguages(): List<String> = withContext(Dispatchers.Main) {
        runCatching { SpeechRecognizer.getSupportedLanguages(context)?.toList() }
            .getOrDefault(emptyList())
            .ifEmpty { listOf("en-US") }
    }

    override suspend fun recognize(audioData: FloatArray) {
        // Not used by the assistant — the platform recognizer owns the mic.
    }

    private fun buildIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, partialsEnabled)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
    }

    private fun scheduleRestart() {
        restartJob?.cancel()
        restartJob = scope.launch {
            delay(200)
            val sr = recognizer ?: return@launch
            if (_recognitionState.value != SpeechService.RecognitionState.RECOGNIZING) return@launch
            runCatching { sr.startListening(buildIntent()) }
        }
    }
}