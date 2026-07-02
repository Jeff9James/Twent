package com.twent.ui.floating.voice

import android.content.Context
import android.content.Context.INPUT_METHOD_SERVICE
import com.twent.util.AppLogger
import com.twent.R
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.twent.api.chat.AIForegroundService
import com.twent.api.speech.SpeechServiceFactory
import com.twent.api.voice.VoiceServiceFactory
import com.twent.util.TtsCleaner
import com.twent.util.WaifuMessageProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "SpeechInteractionManager"

/**
 */
class SpeechInteractionManager(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
    private val onSpeechResult: (String, Boolean) -> Unit, // (text, isFinal)
    private val onStateChange: (String) -> Unit // updatestatetext
) {
    // ===== state =====
    var isRecording by mutableStateOf(false)
        private set
    var isProcessingSpeech by mutableStateOf(false)
        private set
    var hasFocus by mutableStateOf(false)
        private set

    var userMessage by mutableStateOf("")
        private set
    private var accumulatedText = ""
    private var latestPartialText = ""

    private var timeoutJob: Job? = null
    private var silenceTimeoutJob: Job? = null

    // ===== service =====
    val speechService = SpeechServiceFactory.getInstance(context)
    val voiceService = VoiceServiceFactory.getInstance(context)
    private val inputMethodManager = context.getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager

    val volumeLevelFlow get() = speechService.volumeLevelFlow
    val recognitionResultFlow get() = speechService.recognitionResultFlow

    suspend fun initialize() {
        resetState()
        try {
            speechService.initialize()
            voiceService.initialize()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to initialize speech services", e)
        }
    }

    fun cleanup() {
        stopListening(isCancel = true)
        coroutineScope.launch {
            speechService.cancelRecognition()
            voiceService.stop()
        }
        timeoutJob?.cancel()
        silenceTimeoutJob?.cancel()
    }

    private fun resetState() {
        isRecording = false
        isProcessingSpeech = false
        userMessage = ""
        accumulatedText = ""
        latestPartialText = ""
        timeoutJob?.cancel()
        silenceTimeoutJob?.cancel()
    }

    fun requestFocus(view: View?): Boolean {
        if (view == null) {
            hasFocus = false
            return false
        }
        view.requestFocus()
        inputMethodManager.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
        inputMethodManager.hideSoftInputFromWindow(view.windowToken, 0)
        hasFocus = true
        return true
    }

    fun releaseFocus(view: View?) {
        view?.let {
            inputMethodManager.hideSoftInputFromWindow(it.windowToken, 0)
        }
        hasFocus = false // uprelease，althoughupcancanalsoin
    }


    fun startListening(onStartFailure: ((String) -> Unit)? = null) {
        if (!hasFocus) {
            onStartFailure?.invoke(context.getString(R.string.floating_cannot_get_focus))
            return
        }

        coroutineScope.launch { voiceService.stop() }
        timeoutJob?.cancel()
        
        isRecording = true
        userMessage = ""
        accumulatedText = ""
        latestPartialText = ""
        onStateChange(context.getString(R.string.floating_listening))

        // startlisten
        coroutineScope.launch {
            try {
                try {
                    AIForegroundService.ensureMicrophoneForeground(context)
                } catch (e: Exception) {
                    AppLogger.w(TAG, "Failed to request microphone foreground", e)
                }

                var ok = false
                var attempt = 0
                while (!ok && attempt < 12) {
                    if (attempt > 0) {
                        delay(160)
                    }
                    ok = speechService.startRecognition(
                        languageCode = "zh-CN",
                        continuousMode = true,
                        partialResults = true
                    )
                    attempt++
                }

                if (!ok) {
                    isRecording = false
                    isProcessingSpeech = false
                    onStateChange(context.getString(R.string.floating_hold_microphone))
                    onStartFailure?.invoke(context.getString(R.string.floating_start_recording_failed))
                }
            } catch (e: Exception) {
                isRecording = false
                isProcessingSpeech = false
                onStateChange(context.getString(R.string.floating_hold_microphone))
                onStartFailure?.invoke(e.message ?: context.getString(R.string.floating_start_recording_failed))
            }
        }

    }

    fun stopListening(isCancel: Boolean) {
        if (!isRecording) return
        
        isRecording = false
        silenceTimeoutJob?.cancel()

        coroutineScope.launch {
            if (isCancel) {
                speechService.cancelRecognition()
                isProcessingSpeech = false
                resetState()
                onStateChange(context.getString(R.string.floating_hold_microphone))
            } else {
                isProcessingSpeech = true
                onStateChange(context.getString(R.string.floating_recognizing))
                speechService.stopRecognition()
                startFallbackTimeout()
            }
        }
    }

    fun handleRecognitionResult(resultText: String, isFinal: Boolean, autoSendSilence: Boolean = false) {
        val effectiveText = resultText
        if (isRecording) {
            if (effectiveText.isNotBlank()) {
                // Barge-in
                if (userMessage.isBlank()) coroutineScope.launch { voiceService.stop() }

                if (latestPartialText.isNotEmpty() && !effectiveText.startsWith(latestPartialText)) {
                    accumulatedText += (if (accumulatedText.isNotEmpty()) "。" else "") + latestPartialText
                }
                latestPartialText = effectiveText

                if (autoSendSilence) {
                    silenceTimeoutJob?.cancel()
                    silenceTimeoutJob = coroutineScope.launch {
                        delay(2000)
                        AppLogger.d(TAG, "Silence timeout, sending...")
                        finalizeSpeechInput(isTimeout = true)
                    }
                }
            }
            userMessage = accumulatedText + (if (accumulatedText.isNotEmpty() || latestPartialText.isNotEmpty()) latestPartialText else "")
            
        } else if (isProcessingSpeech && isFinal) {
            timeoutJob?.cancel()
            accumulatedText += (if (accumulatedText.isNotEmpty() && effectiveText.isNotBlank()) "。" else "") + effectiveText
            finalizeSpeechInput()
        }
    }

    private fun startFallbackTimeout() {
        timeoutJob = coroutineScope.launch {
            delay(3000)
            if (isProcessingSpeech) {
                AppLogger.w(TAG, "Fallback timeout")
                finalizeSpeechInput()
            }
        }
    }

    private fun finalizeSpeechInput(isTimeout: Boolean = false) {
        isProcessingSpeech = false
        val text = userMessage.ifBlank { accumulatedText }
        
        if (text.isNotBlank()) {
            onSpeechResult(text, true)
            onStateChange(context.getString(R.string.floating_thinking_2))
        } else {
            onStateChange(context.getString(R.string.floating_didnt_hear_clearly))
        }

        userMessage = ""
        accumulatedText = ""
        latestPartialText = ""
    }
    
    
    fun speak(text: String, interrupt: Boolean = true) {
        if (text.isBlank()) return
        coroutineScope.launch {
            try {
                voiceService.speak(text, interrupt)
            } catch (e: Exception) {
                AppLogger.e(TAG, "TTS Error", e)
            }
        }
    }
    
    fun cleanTextForTts(text: String, regexs: List<String>): String {
        return WaifuMessageProcessor.cleanContentForWaifu(TtsCleaner.clean(text, regexs))
    }
}
