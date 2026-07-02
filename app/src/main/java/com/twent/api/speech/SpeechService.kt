package com.twent.api.speech

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface SpeechService {
    enum class RecognitionState {
        UNINITIALIZED,
        /** idlemedium */
        IDLE,
        PREPARING,
        RECOGNIZING,
        /** waitfinalresult */
        PROCESSING,
        ERROR
    }

    /**
     * @param isFinal yesnoyesfinalresult
     */
    data class RecognitionResult(
            val text: String,
            val isFinal: Boolean = false,
            val confidence: Float = 0f
    )

    data class RecognitionError(val code: Int, val message: String)

    val isInitialized: StateFlow<Boolean>

    val isRecognizing: Boolean

    val currentState: RecognitionState

    val recognitionStateFlow: StateFlow<RecognitionState>

    val recognitionResultFlow: StateFlow<RecognitionResult>

    val recognitionErrorFlow: StateFlow<RecognitionError>
    
    val volumeLevelFlow: StateFlow<Float>

    /**
     *
     * @return initializeyesnosuccess
     */
    suspend fun initialize(): Boolean

    /**
     *
     */
    suspend fun startRecognition(
            languageCode: String = "zh-CN",
            continuousMode: Boolean = false,
            partialResults: Boolean = true
    ): Boolean

    /**
     *
     */
    suspend fun stopRecognition(): Boolean

    suspend fun cancelRecognition()

    fun shutdown()

    /**
     *
     */
    suspend fun getSupportedLanguages(): List<String>

    /**
     * 
     */
    suspend fun recognize(audioData: FloatArray)
}
