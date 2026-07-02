package com.twent.api.voice

import kotlinx.coroutines.flow.Flow

interface VoiceService {
    val isInitialized: Boolean

    val isSpeaking: Boolean

    val speakingStateFlow: Flow<Boolean>

    /**
     *
     * @return initializeyesnosuccess
     */
    suspend fun initialize(): Boolean

    /**
     *
     */
    suspend fun speak(
            text: String,
            interrupt: Boolean = true,
            rate: Float? = null,
            pitch: Float? = null,
            extraParams: Map<String, String> = emptyMap()
    ): Boolean

    /**
     *
     */
    suspend fun stop(): Boolean

    /**
     *
     */
    suspend fun pause(): Boolean

    /**
     *
     */
    suspend fun resume(): Boolean

    suspend fun shutdown()

    /**
     *
     */
    suspend fun getAvailableVoices(): List<Voice>

    /**
     *
     * @return settingsyesnosuccess
     */
    suspend fun setVoice(voiceId: String): Boolean

    /**
     *
     */
    data class Voice(val id: String, val name: String, val locale: String, val gender: String)
}
