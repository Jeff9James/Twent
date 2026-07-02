package com.twent.api.voice

import android.content.Context
import com.twent.data.preferences.SpeechServicesPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

object VoiceServiceFactory {
    enum class VoiceServiceType {
        SIMPLE_TTS,
        HTTP_TTS,
        SILICONFLOW_TTS,
        OPENAI_TTS,
    }

    /**
     *
     * @param context appcontext
     */
    fun createVoiceService(
        context: Context
    ): VoiceService {
        val prefs = SpeechServicesPreferences(context)
        return runBlocking {
            val type = prefs.ttsServiceTypeFlow.first()
            
            when (type) {
                VoiceServiceType.SIMPLE_TTS -> SimpleVoiceProvider(context)
                VoiceServiceType.HTTP_TTS -> {
                    val httpConfig = prefs.ttsHttpConfigFlow.first()
                    HttpVoiceProvider(context).apply {
                        setConfiguration(httpConfig)
                    }
                }
                VoiceServiceType.SILICONFLOW_TTS -> {
                    val httpConfig = prefs.ttsHttpConfigFlow.first()
                    SiliconFlowVoiceProvider(
                        context = context,
                        apiKey = httpConfig.apiKey,
                        initialVoiceId = httpConfig.voiceId,
                        initialModelName = httpConfig.modelName
                    )
                }
                VoiceServiceType.OPENAI_TTS -> {
                    val httpConfig = prefs.ttsHttpConfigFlow.first()
                    OpenAIVoiceProvider(
                        context = context,
                        endpointUrl = httpConfig.urlTemplate,
                        apiKey = httpConfig.apiKey,
                        model = httpConfig.modelName,
                        initialVoiceId = httpConfig.voiceId
                    )
                }
            }
        }
    }

    private var instance: VoiceService? = null
    private var currentType: VoiceServiceType? = null

    /**
     *
     * @param context appcontext
     * @return VoiceServiceinstance
     */
    fun getInstance(context: Context): VoiceService {
        val prefs = SpeechServicesPreferences(context)
        val selectedType = runBlocking { prefs.ttsServiceTypeFlow.first() }

        if (instance == null || selectedType != currentType) {
            runBlocking { instance?.shutdown() }
            instance = createVoiceService(context)
            currentType = selectedType
        }
        return instance!!
    }

    fun resetInstance() {
        runBlocking { instance?.shutdown() }
        instance = null
        currentType = null
    }
}
