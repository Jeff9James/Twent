package com.twent.api.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.twent.R
import com.twent.data.preferences.SpeechServicesPreferences
import com.twent.util.AppLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong

/**
 */
class SiliconFlowVoiceProvider(
    private val context: Context,
    private val apiKey: String,
    initialVoiceId: String,
    private val initialModelName: String = ""
) : VoiceService {
    companion object {
        private const val TAG = "SiliconFlowVoiceProvider"
        private const val API_URL = "https://api.siliconflow.cn/v1/audio/speech"
        private const val RESPONSE_FORMAT = "mp3"
        private const val SAMPLE_RATE = 32000
        private const val SPEED = 1.0
        private const val GAIN = 0

        fun getAvailableVoices(context: Context): List<VoiceService.Voice> = listOf(
            VoiceService.Voice("alex", context.getString(R.string.siliconflow_voice_alex), "zh-CN", "MALE"),
            VoiceService.Voice("benjamin", context.getString(R.string.siliconflow_voice_benjamin), "zh-CN", "MALE"),
            VoiceService.Voice("charles", context.getString(R.string.siliconflow_voice_charles), "zh-CN", "MALE"),
            VoiceService.Voice("david", context.getString(R.string.siliconflow_voice_david), "zh-CN", "MALE"),
            VoiceService.Voice("anna", context.getString(R.string.siliconflow_voice_anna), "zh-CN", "FEMALE"),
            VoiceService.Voice("bella", context.getString(R.string.siliconflow_voice_bella), "zh-CN", "FEMALE"),
            VoiceService.Voice("claire", context.getString(R.string.siliconflow_voice_claire), "zh-CN", "FEMALE"),
            VoiceService.Voice("diana", context.getString(R.string.siliconflow_voice_diana), "zh-CN", "FEMALE")
        )
        val DEFAULT_VOICE_ID = "charles"
    }

    private var voiceId: String = initialVoiceId.ifBlank { DEFAULT_VOICE_ID }


    private var mediaPlayer: MediaPlayer? = null
    private var currentPlaybackFile: File? = null

    private val speakScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val speakQueue = Channel<SpeakRequest>(Channel.UNLIMITED)
    private val playbackQueue = Channel<PreparedRequest>(Channel.UNLIMITED)
    private val stopGeneration = AtomicLong(0)

    // initializestate
    private val _isInitialized = MutableStateFlow(false)
    override val isInitialized: Boolean
        get() = _isInitialized.value

    private val _isSpeaking = MutableStateFlow(false)
    override val isSpeaking: Boolean
        get() = _isSpeaking.value

    override val speakingStateFlow: Flow<Boolean> = _isSpeaking.asStateFlow()

    private data class SpeakRequest(
        val text: String,
        val interrupt: Boolean,
        val rate: Float?,
        val pitch: Float?,
        val extraParams: Map<String, String>,
        val generation: Long,
        val completion: CompletableDeferred<Boolean>
    )

    private data class PreparedRequest(
        val request: SpeakRequest,
        val audioFile: File
    )

    init {
        speakScope.launch {
            for (request in speakQueue) {
                try {
                    val prepared = fetchAudioFile(request)
                    if (prepared == null) {
                        request.completion.complete(false)
                    } else {
                        playbackQueue.send(prepared)
                    }
                } catch (e: Exception) {
                    request.completion.completeExceptionally(e)
                }
            }
        }

        speakScope.launch {
            for (prepared in playbackQueue) {
                try {
                    val result = playPreparedRequest(prepared)
                    prepared.request.completion.complete(result)
                } catch (e: Exception) {
                    prepared.request.completion.completeExceptionally(e)
                }
            }
        }
    }

    override suspend fun initialize(): Boolean = withContext(Dispatchers.IO) {
        try {
            if (apiKey.isBlank()) {
                throw TtsException(context.getString(R.string.siliconflow_error_api_key_not_set))
            }
            if (voiceId.isBlank()) {
                throw TtsException(context.getString(R.string.siliconflow_error_voice_id_not_set))
            }

            _isInitialized.value = true
            AppLogger.i(TAG, "streamTTSinitializesuccess")
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "streamTTSinitializefailed", e)
            _isInitialized.value = false
            if (e is TtsException) throw e
            throw TtsException(context.getString(R.string.siliconflow_error_init_failed), cause = e)
        }
    }

    override suspend fun speak(
        text: String,
        interrupt: Boolean,
        rate: Float?,
        pitch: Float?,
        extraParams: Map<String, String>
    ): Boolean = withContext(Dispatchers.IO) {
        val completion = CompletableDeferred<Boolean>()
        val request = SpeakRequest(
            text = text,
            interrupt = interrupt,
            rate = rate,
            pitch = pitch,
            extraParams = extraParams,
            generation = stopGeneration.get(),
            completion = completion
        )
        speakQueue.send(request)
        completion.await()
    }

    private suspend fun fetchAudioFile(request: SpeakRequest): PreparedRequest? {
        if (!isInitialized) {
            AppLogger.e(TAG, "TTSnotinitialize")
            return null
        }

        try {
            if (request.interrupt && isSpeaking) {
                stopPlaybackOnly()
            }

            if (request.generation != stopGeneration.get()) {
                return null
            }

            val prefs = SpeechServicesPreferences(context.applicationContext)
            val effectiveRate = request.rate ?: prefs.ttsSpeechRateFlow.first()

            val strippedInput = request.text.replace(Regex("<[^>]+>"), "").trim()
            if (strippedInput.isBlank()) {
                AppLogger.w(TAG, "TTSinputfornull，skiprequest")
                return null
            }

            val customModel = request.extraParams["model"]
            val customVoice = request.extraParams["voice"]

            val (model, voice) = when {
                customModel != null && customVoice != null -> {
                    customModel to customVoice
                }
                customModel != null -> {
                    customModel to voiceId
                }
                customVoice != null -> {
                    val modelName = initialModelName.ifBlank { "FunAudioLLM/CosyVoice2-0.5B" }
                    modelName to customVoice
                }
                else -> {
                    val modelName = initialModelName.ifBlank { "FunAudioLLM/CosyVoice2-0.5B" }
                    modelName to voiceId
                }
            }

            val cleanVoice = voice.trim()

            val requestBody = buildString {
                append("{")
                append("\"model\":\"$model\",")
                append("\"input\":\"${strippedInput.replace("\"", "\\\"")}\",")

                val voiceValue = if (cleanVoice.startsWith("speech:")) {
                    cleanVoice
                } else {
                    if (cleanVoice.contains(":")) {
                        cleanVoice
                    } else {
                        "$model:$cleanVoice"
                    }
                }
                append("\"voice\":\"$voiceValue\",")

                append("\"response_format\":\"$RESPONSE_FORMAT\",")
                append("\"sample_rate\":$SAMPLE_RATE,")
                append("\"speed\":${effectiveRate.toDouble()},")
                append("\"gain\":$GAIN")
                append("}")
            }

            AppLogger.d(TAG, "TTSrequestparameters - model: $model, voice: $voice")
            AppLogger.d(TAG, "TTSrequest: $requestBody")

            // sendHTTPrequest
            val url = URL(API_URL)
            val connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.setRequestProperty("Authorization", "Bearer $apiKey")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.doOutput = true

            connection.outputStream.use { os ->
                os.write(requestBody.toByteArray())
            }

            val responseCode = connection.responseCode
            if (responseCode == HttpURLConnection.HTTP_OK) {
                val tempFile = File.createTempFile("siliconflow_tts", ".mp3", context.cacheDir)

                connection.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        input.copyTo(output)
                    }
                }

                if (request.generation != stopGeneration.get()) {
                    tempFile.delete()
                    return null
                }

                return PreparedRequest(request, tempFile)
            } else {
                val errorBody = connection.errorStream?.bufferedReader()?.readText()
                AppLogger.e(TAG, "TTSrequest failed，response: $responseCode, Body: $errorBody")
                throw TtsException(
                    message = "TTS request failed with code $responseCode",
                    httpStatusCode = responseCode,
                    errorBody = errorBody
                )
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "TTS speakfailed", e)
            if (e is TtsException) throw e
            throw TtsException("TTS speak failed", cause = e)
        }
    }

    private suspend fun playPreparedRequest(prepared: PreparedRequest): Boolean {
        if (prepared.request.generation != stopGeneration.get()) {
            prepared.audioFile.delete()
            return false
        }

        return playAudioFileAndAwait(prepared.audioFile)
    }

    private fun clearPendingRequests() {
        while (true) {
            val request = speakQueue.tryReceive().getOrNull() ?: break
            request.completion.complete(false)
        }
    }

    private fun clearPendingPlayback() {
        while (true) {
            val prepared = playbackQueue.tryReceive().getOrNull() ?: break
            prepared.audioFile.delete()
            prepared.request.completion.complete(false)
        }
    }

    private fun stopPlaybackOnly(): Boolean {
        return try {
            mediaPlayer?.apply {
                if (isPlaying) {
                    stop()
                }
                reset()
                release()
            }
            mediaPlayer = null
            _isSpeaking.value = false
            currentPlaybackFile?.delete()
            currentPlaybackFile = null
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "stopfailed", e)
            false
        }
    }

    private suspend fun playAudioFileAndAwait(file: File): Boolean {
        if (!file.exists() || file.length() == 0L) {
            AppLogger.e(TAG, "Audio file is invalid: ${file.absolutePath}")
            return false
        }

        currentPlaybackFile?.delete()
        currentPlaybackFile = file

        return try {
            withContext(Dispatchers.Main) {
                mediaPlayer?.release()
                mediaPlayer = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .setUsage(AudioAttributes.USAGE_ASSISTANT)
                            .build()
                    )
                    setDataSource(file.absolutePath)
                    setOnErrorListener { _, what, extra ->
                        AppLogger.e(TAG, "MediaPlayererror: what=$what, extra=$extra")
                        true
                    }
                    prepare()
                    start()
                }
            }

            _isSpeaking.value = true
            while (true) {
                val player = mediaPlayer ?: break
                if (!player.isPlaying) {
                    break
                }
                delay(100)
            }
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "audiofailed", e)
            false
        } finally {
            _isSpeaking.value = false
            withContext(Dispatchers.Main) {
                mediaPlayer?.release()
                mediaPlayer = null
            }
            currentPlaybackFile?.delete()
            currentPlaybackFile = null
        }
    }

    override suspend fun stop(): Boolean {
        stopGeneration.incrementAndGet()
        clearPendingRequests()
        clearPendingPlayback()
        return stopPlaybackOnly()
    }

    override suspend fun pause(): Boolean {
        return try {
            mediaPlayer?.pause()
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "pausefailed", e)
            false
        }
    }

    override suspend fun resume(): Boolean {
        return try {
            mediaPlayer?.start()
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "resumefailed", e)
            false
        }
    }

    override suspend fun shutdown() {
        stopGeneration.incrementAndGet()
        speakScope.cancel()
        clearPendingRequests()
        clearPendingPlayback()
        stopPlaybackOnly()
        speakQueue.close()
        playbackQueue.close()
        _isInitialized.value = false
    }

    override suspend fun getAvailableVoices(): List<VoiceService.Voice> {
        return getAvailableVoices(context)
    }

    override suspend fun setVoice(voiceId: String): Boolean {
        if (getAvailableVoices(context).any { it.id == voiceId } || voiceId.startsWith("speech:")) {
            this.voiceId = voiceId
            AppLogger.d(TAG, "settings: $voiceId")
            return true
        }
        AppLogger.w(TAG, "notsupportID: $voiceId")
        return false
    }
} 