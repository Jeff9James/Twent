package com.twent.api.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.twent.R
import com.twent.data.preferences.SpeechServicesPreferences
import com.twent.util.AppLogger
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 *
 */
class HttpVoiceProvider(
    private val context: Context
) : VoiceService {

    private var httpConfig: SpeechServicesPreferences.TtsHttpConfig = SpeechServicesPreferences.DEFAULT_HTTP_TTS_PRESET

    companion object {
        private const val TAG = "HttpVoiceProvider"
        private const val DEFAULT_TIMEOUT = 10 // 10timeout
    }

    // OkHttpClientinstance
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(DEFAULT_TIMEOUT.toLong(), TimeUnit.SECONDS)
            .readTimeout(DEFAULT_TIMEOUT.toLong(), TimeUnit.SECONDS)
            .writeTimeout(DEFAULT_TIMEOUT.toLong(), TimeUnit.SECONDS)
            .build()
    }

    // initializestate
    private val _isInitialized = MutableStateFlow(false)
    override val isInitialized: Boolean
        get() = _isInitialized.value

    private val _isSpeaking = MutableStateFlow(false)
    override val isSpeaking: Boolean
        get() = _isSpeaking.value

    override val speakingStateFlow: Flow<Boolean> = _isSpeaking.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null

    private val speakScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val speakQueue = Channel<SpeakRequest>(Channel.UNLIMITED)

    private val audioCache = ConcurrentHashMap<String, File>()

    private var currentRate: Float = 1.0f
    private var currentPitch: Float = 1.0f
    private var currentVoiceId: String? = null

    // temporaryfiledirectory
    private val cacheDir by lazy { context.cacheDir }

    private data class SpeakRequest(
        val text: String,
        val interrupt: Boolean,
        val rate: Float?,
        val pitch: Float?,
        val extraParams: Map<String, String>,
        val completion: CompletableDeferred<Boolean>
    )

    init {
        speakScope.launch {
            for (request in speakQueue) {
                try {
                    val result = performSpeak(request)
                    request.completion.complete(result)
                } catch (e: Exception) {
                    request.completion.completeExceptionally(e)
                }
            }
        }
    }

    /**
     * @param config TTS HTTPconfiguration
     */
    fun setConfiguration(config: SpeechServicesPreferences.TtsHttpConfig) {
        this.httpConfig = config
        this._isInitialized.value = false // newinitialize
    }

    override suspend fun initialize(): Boolean = withContext(Dispatchers.IO) {
        if (_isInitialized.value) {
            return@withContext true
        }
        try {
            if (httpConfig.urlTemplate.isBlank()) {
                throw TtsException(context.getString(R.string.http_tts_url_template_not_set))
            }

            val isPost = httpConfig.httpMethod.uppercase() == "POST"
            val hasTextPlaceholder = if (isPost) {
                httpConfig.requestBody.contains("{text}", ignoreCase = true)
            } else {
                httpConfig.urlTemplate.contains("{text}", ignoreCase = true)
            }

            if (!hasTextPlaceholder) {
                val errorMessage = if (isPost) {
                    context.getString(R.string.http_tts_post_body_missing_placeholder)
                } else {
                    context.getString(R.string.http_tts_get_url_missing_placeholder)
                }
                throw TtsException(errorMessage)
            }

            if (!httpConfig.urlTemplate.startsWith("http://") && !httpConfig.urlTemplate.startsWith("https://")) {
                throw TtsException(context.getString(R.string.http_tts_url_invalid_scheme))
            }

            _isInitialized.value = true
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to initialize HTTP TTS provider due to invalid configuration", e)
            _isInitialized.value = false
            if (e is TtsException) throw e
            else throw TtsException(context.getString(R.string.http_tts_init_failed), cause = e)
        }

        return@withContext _isInitialized.value
    }

    /**
     *
     */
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
            completion = completion
        )
        speakQueue.send(request)
        completion.await()
    }

    private suspend fun performSpeak(request: SpeakRequest): Boolean {
        // checkinitializestate
        if (!isInitialized) {
            val initResult = initialize()
            if (!initResult) {
                return false
            }
        }

        if (request.interrupt && isSpeaking) {
            stopPlaybackOnly()
        }

        val prefs = SpeechServicesPreferences(context.applicationContext)
        val effectiveRate = request.rate ?: prefs.ttsSpeechRateFlow.first()
        val effectivePitch = request.pitch ?: prefs.ttsPitchFlow.first()

        try {
            val cacheKey = generateCacheKey(
                request.text,
                effectiveRate,
                effectivePitch,
                currentVoiceId,
                request.extraParams
            )
            var audioFile = audioCache[cacheKey]

            if (audioFile == null || !audioFile.exists()) {
                audioFile = fetchAudioFromServer(
                    request.text,
                    effectiveRate,
                    effectivePitch,
                    currentVoiceId,
                    request.extraParams
                )
                if (audioFile != null) {
                    audioCache[cacheKey] = audioFile
                } else {
                    return false
                }
            }

            playAudioFile(audioFile)
            return true
        } catch (e: Exception) {
            AppLogger.e(TAG, "HTTP TTSfailed", e)
            throw e
        }
    }

    private fun clearPendingRequests() {
        while (true) {
            val request = speakQueue.tryReceive().getOrNull() ?: break
            request.completion.complete(false)
        }
    }

    private fun stopPlaybackOnly(): Boolean {
        return try {
            mediaPlayer?.let {
                if (it.isPlaying) {
                    it.stop()
                }
                it.reset()
                _isSpeaking.value = false
                true
            } ?: false
        } catch (e: Exception) {
            AppLogger.e(TAG, "stopHTTP TTSfailed", e)
            false
        }
    }

    override suspend fun stop(): Boolean = withContext(Dispatchers.IO) {
        clearPendingRequests()
        if (!isInitialized) return@withContext false
        stopPlaybackOnly()
    }

    override suspend fun pause(): Boolean = withContext(Dispatchers.IO) {
        if (!isInitialized) return@withContext false

        try {
            mediaPlayer?.let {
                if (it.isPlaying) {
                    it.pause()
                    _isSpeaking.value = false
                    return@withContext true
                }
            }
            return@withContext false
        } catch (e: Exception) {
            AppLogger.e(TAG, "pauseHTTP TTSfailed", e)
            return@withContext false
        }
    }

    override suspend fun resume(): Boolean = withContext(Dispatchers.IO) {
        if (!isInitialized) return@withContext false

        try {
            mediaPlayer?.let {
                if (!it.isPlaying) {
                    it.start()
                    _isSpeaking.value = true
                    return@withContext true
                }
            }
            return@withContext false
        } catch (e: Exception) {
            AppLogger.e(TAG, "resumeHTTP TTSfailed", e)
            return@withContext false
        }
    }

    override suspend fun shutdown() {
        try {
            speakScope.cancel()
            speakQueue.close()
            mediaPlayer?.let {
                try {
                    if (it.isPlaying) {
                        it.stop()
                    }
                    it.release()
                } catch (e: Exception) {
                    AppLogger.e(TAG, "releaseMediaPlayerfailed", e)
                } finally {
                    mediaPlayer = null
                    _isInitialized.value = false
                    _isSpeaking.value = false
                }
            }

            clearCache()
        } catch (e: Exception) {
            AppLogger.e(TAG, "offHTTP TTSfailed", e)
        }
    }

    override suspend fun getAvailableVoices(): List<VoiceService.Voice> {
        AppLogger.w(TAG, "Listing available voices via HTTP is not supported by this generic provider. Returning an empty list. Set voice directly using setVoice().")
        return emptyList()
    }

    override suspend fun setVoice(voiceId: String): Boolean = withContext(Dispatchers.IO) {
        currentVoiceId = voiceId
        return@withContext true
    }

    /**
     *
     */
    private suspend fun fetchAudioFromServer(
        text: String,
        rate: Float,
        pitch: Float,
        voiceId: String?,
        extraParams: Map<String, String>
    ): File? = withContext(Dispatchers.IO) {
        if (httpConfig.urlTemplate.isBlank()) {
            AppLogger.e(TAG, "HTTP TTS URL template is not configured.")
            return@withContext null
        }

        try {
            // URL-encode parameters before replacing
            val encodedText = URLEncoder.encode(text, "UTF-8")
            val encodedRate = rate.toString()
            val encodedPitch = pitch.toString()
            val encodedVoiceId = voiceId?.let { URLEncoder.encode(it, "UTF-8") } ?: ""

            val requestBuilder = Request.Builder()

            if (httpConfig.httpMethod.uppercase() == "POST") {
                // For POST requests, use the URL as base and put parameters in body
                val baseUrl = httpConfig.urlTemplate
                val httpUrl = baseUrl.toHttpUrlOrNull()
                if (httpUrl == null) {
                    AppLogger.e(TAG, "Base URL is invalid: $baseUrl")
                    return@withContext null
                }

                // Replace placeholders in the request body template
                var requestBody = httpConfig.requestBody
                    .replace("{text}", text, ignoreCase = true) // Don't encode for JSON body
                    .replace("{rate}", encodedRate, ignoreCase = true)
                    .replace("{pitch}", encodedPitch, ignoreCase = true)

                if (voiceId != null) {
                    requestBody = requestBody.replace("{voice}", voiceId, ignoreCase = true)
                }

                // Replace any extra parameters
                extraParams.forEach { (key, value) ->
                    requestBody = requestBody.replace("{$key}", value, ignoreCase = true)
                }

                val mediaType = httpConfig.contentType.toMediaType()
                val body = requestBody.toRequestBody(mediaType)

                requestBuilder
                    .url(httpUrl)
                    .post(body)
                    .addHeader("Content-Type", httpConfig.contentType)
            } else {
                // For GET requests, use the existing logic with URL parameters
                var finalUrl = httpConfig.urlTemplate
                    .replace("{text}", encodedText, ignoreCase = true)
                    .replace("{rate}", encodedRate, ignoreCase = true)
                    .replace("{pitch}", encodedPitch, ignoreCase = true)

                if (voiceId != null) {
                    finalUrl = finalUrl.replace("{voice}", encodedVoiceId, ignoreCase = true)
                }

                // Replace any extra parameters
                extraParams.forEach { (key, value) ->
                    finalUrl = finalUrl.replace("{$key}", URLEncoder.encode(value, "UTF-8"), ignoreCase = true)
                }

                val httpUrl = finalUrl.toHttpUrlOrNull()
                if (httpUrl == null) {
                    AppLogger.e(TAG, "Constructed URL is invalid: $finalUrl")
                    return@withContext null
                }

                requestBuilder
                    .url(httpUrl)
                    .get()
            }

            // Add API key if present
            if (httpConfig.apiKey.isNotBlank()) {
                requestBuilder.addHeader("Authorization", "Bearer ${httpConfig.apiKey}")
            }

            // Add custom headers
            httpConfig.headers.forEach { (key, value) ->
                requestBuilder.addHeader(key, value)
            }

            val request = requestBuilder.build()

            AppLogger.i(TAG, "Executing TTS Request: ${request.method} ${request.url}")
            AppLogger.i(TAG, "Request Headers:\n${request.headers}")

            val response = suspendCoroutine<Response> { continuation ->
                httpClient.newCall(request).enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        continuation.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        continuation.resume(response)
                    }
                })
            }

            if (response.isSuccessful) {
                // createtemporaryfile
                val tempFile = File(cacheDir, "tts_${UUID.randomUUID()}.mp3")

                response.body?.let { responseBody ->
                    FileOutputStream(tempFile).use { output ->
                        responseBody.byteStream().use { input ->
                            input.copyTo(output)
                        }
                    }

                    return@withContext tempFile
                }
                // Should not happen if response is successful and body is present
                return@withContext null
            } else {
                val errorBody = response.body?.string()
                AppLogger.e(TAG, "HTTP TTS request failed. Code: ${response.code}, Body: $errorBody")
                response.close()
                throw TtsException(
                    message = "HTTP TTS request failed with code ${response.code}",
                    httpStatusCode = response.code,
                    errorBody = errorBody
                )
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "getHTTP TTSaudiofailed", e)
            if (e is TtsException) throw e
            throw TtsException(context.getString(R.string.http_tts_fetch_failed), cause = e)
        }
    }

    /**
     *
     */
    private suspend fun playAudioFile(audioFile: File) {
        if (!audioFile.exists() || audioFile.length() == 0L) {
            AppLogger.e(TAG, "Audio file is invalid: ${audioFile.absolutePath}")
            return
        }

        try {
            withContext(Dispatchers.IO) {
                FileInputStream(audioFile).use { fis ->
                    val mp = MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .build()
                        )
                        setDataSource(fis.fd)
                        prepare() // Synchronous preparation
                        start()
                    }

                    this@HttpVoiceProvider.mediaPlayer?.release()
                    this@HttpVoiceProvider.mediaPlayer = mp
                    _isSpeaking.value = true
                }
            }

            // Wait for playback to complete
            this@HttpVoiceProvider.mediaPlayer?.let {
                while (it.isPlaying) {
                    delay(100)
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "HTTP TTSaudiofailed", e)
        } finally {
            _isSpeaking.value = false
            this@HttpVoiceProvider.mediaPlayer?.apply {
                try {
                    if (isPlaying) {
                        stop()
                    }
                } catch (_: Exception) {
                }
                try {
                    release()
                } catch (_: Exception) {
                }
            }
            this@HttpVoiceProvider.mediaPlayer = null
        }
    }

    /**
     *
     * @param text textcontent
     * @return cachekey
     */
    private fun generateCacheKey(
        text: String,
        rate: Float,
        pitch: Float,
        voiceId: String?,
        extraParams: Map<String, String>
    ): String {
        val paramsString = extraParams.entries.sortedBy { it.key }.joinToString()
        return "${text.hashCode()}_${rate}_${pitch}_${voiceId ?: "default"}_$paramsString"
    }
    
    /**
     */
    private fun clearCache() {
        try {
            for (file in audioCache.values) {
                if (file.exists()) {
                    file.delete()
                }
            }
            audioCache.clear()
        } catch (e: Exception) {
            AppLogger.e(TAG, "clearHTTP TTScachefailed", e)
        }
    }
} 