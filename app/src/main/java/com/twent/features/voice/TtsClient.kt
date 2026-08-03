package com.twent.features.voice

import android.content.Context
import com.twent.api.voice.VoiceService
import com.twent.api.voice.VoiceServiceFactory

/**
 * Text-to-speech adapter for the guide overlay. Speaks through Twent's own
 * configured TTS (the same engine the rest of the app uses).
 */
class TtsClient(private val context: Context) {

    @Volatile
    private var voice: VoiceService? = null

    suspend fun speak(text: String, interrupt: Boolean = false) {
        runCatching {
            val service = voice ?: VoiceServiceFactory.createVoiceService(context.applicationContext)
                .also { voice = it }
            if (!service.isInitialized) {
                runCatching { service.initialize() }
            }
            service.speak(text, interrupt = interrupt)
        }
    }

    suspend fun stop() {
        voice?.let { runCatching { it.stop() } }
        voice = null
    }

    suspend fun shutdown() {
        voice?.let { runCatching { it.shutdown() } }
        voice = null
    }
}