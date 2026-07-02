package com.twent.api.voice

import android.content.Context
import com.twent.R
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.twent.data.preferences.SpeechServicesPreferences
import com.twent.util.AppLogger
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 *
 */
class SimpleVoiceProvider(private val context: Context) : VoiceService {
    companion object {
        private const val TAG = "SimpleVoiceProvider"
    }

    private var tts: TextToSpeech? = null

    // initializestate
    private val _isInitialized = MutableStateFlow(false)
    override val isInitialized: Boolean
        get() = _isInitialized.value

    private val _isSpeaking = MutableStateFlow(false)
    override val isSpeaking: Boolean
        get() = _isSpeaking.value

    override val speakingStateFlow: Flow<Boolean> = _isSpeaking.asStateFlow()

    private var currentRate: Float = 1.0f
    private var currentPitch: Float = 1.0f
    private var currentVoiceId: String? = null

    override suspend fun initialize(): Boolean =
            withContext(Dispatchers.IO) {
                return@withContext suspendCancellableCoroutine { continuation ->
                    if (_isInitialized.value && tts != null) {
                        continuation.resume(true)
                        return@suspendCancellableCoroutine
                    }

                    tts =
                            TextToSpeech(context) { status ->
                                if (status == TextToSpeech.SUCCESS) {
                                    val locale = Locale.getDefault()
                                    val result = tts?.setLanguage(locale)

                                    if (result == TextToSpeech.LANG_MISSING_DATA ||
                                                    result == TextToSpeech.LANG_NOT_SUPPORTED
                                    ) {
                                        AppLogger.e(TAG, "notsupport: $locale")
                                        _isInitialized.value = false
                                        continuation.resumeWith(Result.failure(
                                            TtsException(context.getString(R.string.accessibility_tts_locale_not_supported, locale))
                                        ))
                                    } else {
                                        tts?.setSpeechRate(currentRate)
                                        tts?.setPitch(currentPitch)

                                        tts?.setOnUtteranceProgressListener(
                                                object : UtteranceProgressListener() {
                                                    override fun onStart(utteranceId: String) {
                                                        _isSpeaking.value = true
                                                    }

                                                    override fun onDone(utteranceId: String) {
                                                        _isSpeaking.value = false
                                                    }

                                                    @Deprecated("Deprecated in Java")
                                                    override fun onError(utteranceId: String) {
                                                        _isSpeaking.value = false
                                                    }

                                                    override fun onError(
                                                            utteranceId: String,
                                                            errorCode: Int
                                                    ) {
                                                        super.onError(utteranceId, errorCode)
                                                        _isSpeaking.value = false
                                                        AppLogger.e(
                                                                TAG,
                                                                "TTSerror: utteranceId=$utteranceId, errorCode=$errorCode"
                                                        )
                                                    }
                                                }
                                        )

                                        _isInitialized.value = true
                                        continuation.resume(true)
                                    }
                                } else {
                                    AppLogger.e(TAG, "TTSinitializefailed: $status")
                                    _isInitialized.value = false
                                    continuation.resumeWith(Result.failure(
                                        TtsException(context.getString(R.string.accessibility_tts_init_failed, status))
                                    ))
                                }
                            }

                    continuation.invokeOnCancellation {
                        CoroutineScope(Dispatchers.IO).launch {
                            shutdown()
                        }
                    }
                }
            }

    override suspend fun speak(
            text: String,
            interrupt: Boolean,
            rate: Float?,
            pitch: Float?,
            extraParams: Map<String, String>
    ): Boolean =
            withContext(Dispatchers.IO) {
                // checkinitializestate
                if (!isInitialized) {
                    val initResult = initialize()
                    if (!initResult) {
                        return@withContext false
                    }
                }

                val prefs = SpeechServicesPreferences(context.applicationContext)
                val effectiveRate = rate ?: prefs.ttsSpeechRateFlow.first()
                val effectivePitch = pitch ?: prefs.ttsPitchFlow.first()

                return@withContext suspendCancellableCoroutine { continuation ->
                    tts?.let { textToSpeech ->
                        if (currentRate != effectiveRate) {
                            textToSpeech.setSpeechRate(effectiveRate)
                            currentRate = effectiveRate
                        }

                        if (currentPitch != effectivePitch) {
                            textToSpeech.setPitch(effectivePitch)
                            currentPitch = effectivePitch
                        }

                        val utteranceId = UUID.randomUUID().toString()

                        val params = HashMap<String, String>()
                        params[TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID] = utteranceId

                        if (interrupt && isSpeaking) {
                            textToSpeech.stop()
                        }

                        val result =
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                                    textToSpeech.speak(
                                            text,
                                            TextToSpeech.QUEUE_ADD,
                                            null,
                                            utteranceId
                                    )
                                } else {
                                    @Suppress("DEPRECATION")
                                    textToSpeech.speak(text, TextToSpeech.QUEUE_ADD, params)
                                }

                        // checkresult
                        val success = result == TextToSpeech.SUCCESS
                        if (!success) {
                            AppLogger.e(TAG, "TTSfailed: $result")
                        }

                        continuation.resume(success)
                    }
                            ?: run {
                                AppLogger.e(TAG, "TTSnotinitialize")
                                continuation.resume(false)
                            }
                }
            }

    override suspend fun stop(): Boolean =
            withContext(Dispatchers.IO) {
                if (!isInitialized) return@withContext false

                tts?.let {
                    val result = it.stop() == TextToSpeech.SUCCESS
                    if (result) {
                        _isSpeaking.value = false
                    }
                    return@withContext result
                }
                return@withContext false
            }

    override suspend fun pause(): Boolean =
            withContext(Dispatchers.IO) {
                if (!isInitialized) return@withContext false

                tts?.let {
                    val result = it.stop() == TextToSpeech.SUCCESS
                    if (result) {
                        _isSpeaking.value = false
                        AppLogger.d(TAG, "TTSpause (viastopmethodactuallynow)")
                    }
                    return@withContext result
                }
                return@withContext false
            }

    override suspend fun resume(): Boolean =
            withContext(Dispatchers.IO) {
                if (!isInitialized) return@withContext false

                AppLogger.w(TAG, "currentTTSnotsupportresumefeature")
                return@withContext false
            }

    override suspend fun shutdown() =
            withContext(Dispatchers.IO) {
                tts?.stop()
                tts?.shutdown()
                tts = null
                _isInitialized.value = false
                _isSpeaking.value = false
            }

    suspend fun applyCustomVoiceSettings(
        pitch: Float,
        rate: Float,
        voiceId: String?
    ) = withContext(Dispatchers.IO) {
        currentPitch = pitch
        currentRate = rate
        currentVoiceId = voiceId

        tts?.let { textToSpeech ->
            textToSpeech.setPitch(pitch)
            textToSpeech.setSpeechRate(rate)

            if (!voiceId.isNullOrEmpty()) {
                try {
                    val voices = textToSpeech.voices
                    val selectedVoice = voices?.find { it.name.contains(voiceId, ignoreCase = true) }
                    selectedVoice?.let {
                        textToSpeech.voice = it
                    }
                } catch (e: Exception) {
                    AppLogger.w(TAG, "nonesettings: ${e.message}")
                }
            }
        }
    }

    override suspend fun getAvailableVoices(): List<VoiceService.Voice> =
            withContext(Dispatchers.IO) {
                val result = mutableListOf<VoiceService.Voice>()

                // checkinitializestate
                if (!isInitialized) {
                    val initResult = initialize()
                    if (!initResult) {
                        return@withContext emptyList<VoiceService.Voice>()
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    tts?.let { textToSpeech ->
                        val voices = textToSpeech.voices
                        if (voices != null) {
                            for (voice in voices) {
                                val gender =
                                        when {
                                            voice.name.contains("female", ignoreCase = true) ->
                                                    "FEMALE"
                                            voice.name.contains("male", ignoreCase = true) -> "MALE"
                                            else -> "NEUTRAL"
                                        }

                                result.add(
                                        VoiceService.Voice(
                                                id = voice.name,
                                                name = voice.name,
                                                locale = voice.locale.toString(),
                                                gender = gender
                                        )
                                )
                            }
                        }
                    }
                } else {
                    AppLogger.w(TAG, "currentAndroidversionnotsupportgetTTSlist")
                }

                return@withContext result
            }

    override suspend fun setVoice(voiceId: String): Boolean =
            withContext(Dispatchers.IO) {
                // checkinitializestate
                if (!isInitialized) {
                    val initResult = initialize()
                    if (!initResult) {
                        return@withContext false
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    tts?.let { textToSpeech ->
                        val voices = textToSpeech.voices
                        if (voices != null) {
                            val voice = voices.find { it.name == voiceId }
                            if (voice != null) {
                                val result = textToSpeech.setVoice(voice) == TextToSpeech.SUCCESS
                                if (result) {
                                    currentVoiceId = voiceId
                                }
                                return@withContext result
                            } else {
                                AppLogger.e(TAG, "nottoIDfor'$voiceId'")
                                return@withContext false
                            }
                        }
                    }
                } else {
                    AppLogger.w(TAG, "currentAndroidversionnotsupportsettingsTTS")
                }

                return@withContext false
            }
}
