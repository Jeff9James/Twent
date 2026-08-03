package com.agentchat.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.agentchat.agent.AgentLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * On-device speech-to-text via Android's built-in [SpeechRecognizer]
 * (Google's recognizer on most devices; no API key, works offline once the
 * language pack is downloaded).
 *
 * Unlike the cloud client it replaces, the platform recognizer captures the
 * microphone itself, so no audio stream is fed in here. Endpointing is handled
 * by the recognizer too: it detects the trailing silence, then [onResults]
 * delivers the final transcript.
 */
class AndroidSpeechRecognizer(private val context: Context) : SttClient {

    override suspend fun transcribeUtterance(
        onInterim: (String) -> Unit,
    ): String = withContext(Dispatchers.Main) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            throw IllegalStateException(
                "On-device speech recognition isn't available on this device.",
            )
        }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        try {
            suspendCancellableCoroutine { cont ->
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}

                    override fun onPartialResults(partialResults: Bundle?) {
                        val interim = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            .orEmpty()
                        if (interim.isNotBlank()) onInterim(interim)
                    }

                    override fun onResults(results: Bundle?) {
                        if (!cont.isActive) return
                        val text = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            .orEmpty()
                        cont.resume(text)
                    }

                    override fun onError(error: Int) {
                        if (!cont.isActive) return
                        if (error == SpeechRecognizer.ERROR_NO_MATCH ||
                            error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                        ) {
                            // Nothing intelligible was said: return empty so the
                            // caller keeps the session open for the next turn.
                            cont.resume("")
                        } else {
                            AgentLog.log("VOICE_STT", "recognizer error $error: ${describe(error)}")
                            cont.resumeWithException(
                                IllegalStateException("Speech recognition failed: ${describe(error)}"),
                            )
                        }
                    }
                })

                cont.invokeOnCancellation {
                    runCatching { recognizer.cancel() }
                }

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    // Shorten the trailing silence so turns feel as snappy as the
                    // old 250 ms cloud endpointing (Google's recognizer honors this).
                    putExtra(
                        RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                        800L,
                    )
                    putExtra(
                        RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
                        300L,
                    )
                }
                recognizer.startListening(intent)
            }
        } finally {
            // Must also run when the caller was cancelled (listen timeout, user
            // stop) so the recognizer doesn't keep the mic hot.
            runCatching { recognizer.destroy() }
        }
    }

    private fun describe(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO -> "audio capture failed"
        SpeechRecognizer.ERROR_CLIENT -> "recognition client error"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "RECORD_AUDIO permission missing"
        SpeechRecognizer.ERROR_NETWORK -> "network error"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network timeout"
        SpeechRecognizer.ERROR_NO_MATCH -> "no speech matched"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "recognizer busy"
        SpeechRecognizer.ERROR_SERVER -> "server error"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "speech timeout"
        else -> "error $error"
    }
}
