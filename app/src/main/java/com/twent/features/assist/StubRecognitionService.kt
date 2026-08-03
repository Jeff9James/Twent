package com.twent.features.assist

import android.content.Intent
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * The voice-interaction XML requires a recognitionService entry, but all our
 * speech recognition runs through the on-device SpeechRecognizer inside the
 * voice session — so this satisfies the contract by immediately reporting
 * "busy" to any caller.
 */
class StubRecognitionService : RecognitionService() {

    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        runCatching { listener?.error(SpeechRecognizer.ERROR_RECOGNIZER_BUSY) }
    }

    override fun onCancel(listener: Callback?) = Unit

    override fun onStopListening(listener: Callback?) = Unit
}
