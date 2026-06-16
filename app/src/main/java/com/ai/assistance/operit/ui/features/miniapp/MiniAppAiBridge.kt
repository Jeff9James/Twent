package com.ai.assistance.operit.ui.features.miniapp

import android.content.Context
import android.os.Build
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import com.ai.assistance.operit.api.chat.enhance.MultiServiceManager
import com.ai.assistance.operit.data.miniapp.MiniAppAiFeatures
import com.ai.assistance.operit.data.model.FunctionType
import com.ai.assistance.operit.data.preferences.ModelConfigManager
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/**
 * Native bridge that allows mini-apps to call the AI model configured by the user
 * (text-gen, vision) AND use built-in TTS / STT (no LLM config needed — the
 * platform's TextToSpeech and SpeechRecognizer do the work).
 *
 * ## Routing
 *
 * - Text-gen and vision auto-route to the user's configured LLM via
 *   [MultiServiceManager.getServiceForFunction] (CHAT and IMAGE_RECOGNITION
 *   function types respectively). The LLM/provider/API key are read at
 *   call-time — the mini-app does not configure them.
 * - TTS uses Android's built-in [TextToSpeech] engine (no LLM needed).
 * - STT uses Android's built-in [SpeechRecognizer] (no LLM needed).
 *
 * ## JS surface
 *
 * Mini-apps call into the bridge via `window.OperitMiniApp.ai.*`:
 * - `sendMessage(prompt, imagesJson?)` — text-gen, optionally with images
 * - `isVisionSupported()` — does the user's model support image input?
 * - `getModelName()` — name of the configured model
 * - `speak(text, languageCode?)` — TTS (requires `tts=true` in the mini-app's ai_features)
 * - `listen(languageCode?, maxDurationMs?)` — STT (requires `stt=true`)
 * - `isTtsSupported()` — does the device have a TTS engine?
 * - `isSttSupported()` — does the device have a STT engine?
 * - `capabilities()` — returns the [MiniAppAiFeatures] for this mini-app,
 *   with `vision` overridden to false if the user's model doesn't support images
 */
class MiniAppAiBridge(
    private val context: Context,
    private val aiFeatures: MiniAppAiFeatures = MiniAppAiFeatures.DEFAULT
) {

    companion object {
        private const val TAG = "MiniAppAiBridge"
    }

    private val modelConfigManager = ModelConfigManager(context)
    private val multiServiceManager = MultiServiceManager(context)

    @Volatile
    private var ttsEngine: TextToSpeech? = null

    @Volatile
    private var ttsReady: Boolean = false

    init {
        // Initialize the platform TTS engine eagerly so the first speak() call
        // is fast. Init happens on a background thread.
        try {
            ttsEngine = TextToSpeech(context.applicationContext) { status ->
                ttsReady = (status == TextToSpeech.SUCCESS)
                if (!ttsReady) {
                    AppLogger.w(TAG, "TextToSpeech init returned status=$status")
                }
            }
        } catch (e: Throwable) {
            AppLogger.e(TAG, "TextToSpeech init threw", e)
        }
    }

    /**
     * Result of an AI call.
     */
    data class AiResponse(
        val success: Boolean,
        val content: String,
        val error: String? = null,
        val requiresVision: Boolean = false
    )

    /**
     * Cleanly release native resources. Call from the host's onDestroy / WebView destroy.
     */
    fun shutdown() {
        try {
            ttsEngine?.stop()
            ttsEngine?.shutdown()
        } catch (e: Throwable) {
            AppLogger.w(TAG, "TTS shutdown threw", e)
        }
        ttsEngine = null
        ttsReady = false
    }

    /**
     * Check if the user's configured model supports vision (image input).
     */
    suspend fun isVisionSupported(): Boolean {
        return try {
            multiServiceManager.hasImageRecognitionConfigured()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to check vision capability", e)
            false
        }
    }

    /**
     * Get the name of the currently configured AI model.
     */
    suspend fun getModelName(): String {
        return try {
            val config = multiServiceManager.getModelConfigForFunction(FunctionType.CHAT)
            config.modelName.ifEmpty { "Unknown" }
        } catch (e: Exception) {
            "Unknown"
        }
    }

    /**
     * Send a message to the AI model.
     *
     * @param prompt The text prompt to send.
     * @param images Optional list of image data URIs (e.g. "data:image/png;base64,...").
     *               If provided, vision capability is checked first.
     * @return AiResponse with the AI's reply or an error.
     */
    suspend fun sendMessage(
        prompt: String,
        images: List<String> = emptyList()
    ): AiResponse {
        if (!aiFeatures.textGen) {
            return AiResponse(
                success = false,
                content = "",
                error = "text_gen is not enabled for this mini-app"
            )
        }
        return try {
            // If images are provided, check vision capability first
            if (images.isNotEmpty()) {
                if (!aiFeatures.vision || !isVisionSupported()) {
                    return AiResponse(
                        success = false,
                        content = "",
                        error = "VISION_REQUIRED",
                        requiresVision = true
                    )
                }
            }

            val config = multiServiceManager.getModelConfigForFunction(FunctionType.CHAT)
            val modelParameters = multiServiceManager.getModelParametersForFunction(FunctionType.CHAT)
            val aiService = multiServiceManager.getServiceForFunction(FunctionType.CHAT)

            // If no images, use the standard sendMessage
            if (images.isEmpty()) {
                val stream = aiService.sendMessage(
                    context = context,
                    message = prompt,
                    chatHistory = emptyList(),
                    modelParameters = modelParameters,
                    enableThinking = false,
                    stream = false
                )
                val sb = StringBuilder()
                stream.collect { chunk -> sb.append(chunk) }
                val content = sb.toString()
                AiResponse(success = true, content = content)
            } else {
                // With images, we need to build a message that includes them.
                // The AIService expects image links in the format:
                // <link type="image" id="...">base64data</link>
                // We build the message with inline image link tags.
                val imageLinks = images.mapIndexed { index, dataUri ->
                    val (mimeType, base64Data) = parseDataUri(dataUri)
                        ?: return AiResponse(success = false, content = "", error = "Invalid image data at index $index")
                    "<link type=\"image\" id=\"miniapp_img_$index\">$base64Data</link>"
                }.joinToString("\n")

                val messageWithImages = "$prompt\n$imageLinks"

                val stream = aiService.sendMessage(
                    context = context,
                    message = messageWithImages,
                    chatHistory = emptyList(),
                    modelParameters = modelParameters,
                    enableThinking = false,
                    stream = false
                )
                val sb = StringBuilder()
                stream.collect { chunk -> sb.append(chunk) }
                val content = sb.toString()
                AiResponse(success = true, content = content)
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "AI call failed", e)
            AiResponse(success = false, content = "", error = e.message ?: "Unknown error")
        }
    }

    /**
     * Speak the given text via the platform's TextToSpeech engine. Returns
     * an [AiResponse]-style result; `content` is the utterance id (a unique
     * number) on success.
     */
    suspend fun speak(text: String, languageCode: String? = null): AiResponse {
        if (!aiFeatures.tts) {
            return AiResponse(success = false, content = "", error = "TTS not enabled for this mini-app")
        }
        return withContext(Dispatchers.Main) {
            try {
                val engine = ttsEngine
                if (engine == null) {
                    return@withContext AiResponse(success = false, content = "", error = "TTS engine not initialized")
                }
                if (!ttsReady) {
                    return@withContext AiResponse(success = false, content = "", error = "TTS engine not ready")
                }
                if (languageCode != null) {
                    val locale = Locale.forLanguageTag(languageCode)
                    engine.language = locale
                }
                val utteranceId = "miniapp_${System.currentTimeMillis()}"
                val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
                if (result == TextToSpeech.SUCCESS) {
                    AiResponse(success = true, content = utteranceId)
                } else {
                    AiResponse(success = false, content = "", error = "TTS speak returned $result")
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "TTS speak failed", e)
                AiResponse(success = false, content = "", error = e.message ?: "TTS speak failed")
            }
        }
    }

    /**
     * Listen to the microphone and return the recognized text. Uses the
     * platform SpeechRecognizer with the given language code (BCP-47 / ISO 639-1)
     * and the default max duration of 10 seconds.
     */
    suspend fun listen(languageCode: String? = null, maxDurationMs: Long = 10_000L): AiResponse {
        if (!aiFeatures.stt) {
            return AiResponse(success = false, content = "", error = "STT not enabled for this mini-app")
        }
        return withContext(Dispatchers.Main) {
            try {
                if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                    return@withContext AiResponse(success = false, content = "", error = "SpeechRecognizer not available on this device")
                }
                val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
                val resultRef = AtomicReference<AiResponse>()
                val listener = object : RecognitionListener {
                    override fun onResults(results: android.os.Bundle?) {
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val text = matches?.firstOrNull().orEmpty()
                        resultRef.set(AiResponse(success = true, content = text))
                    }
                    override fun onError(error: Int) {
                        resultRef.set(AiResponse(success = false, content = "", error = "SpeechRecognizer error code=$error"))
                    }
                    // Unused callbacks — required by the interface
                    override fun onReadyForSpeech(params: android.os.Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onPartialResults(partialResults: android.os.Bundle?) {}
                    override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
                }
                recognizer.setRecognitionListener(listener)
                val intent = android.content.Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    if (languageCode != null) {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageCode)
                    }
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }
                recognizer.startListening(intent)
                // Suspend until we get a result or timeout
                val deadline = System.currentTimeMillis() + maxDurationMs
                while (resultRef.get() == null && System.currentTimeMillis() < deadline) {
                    kotlinx.coroutines.delay(50)
                }
                recognizer.stopListening()
                recognizer.destroy()
                resultRef.get()
                    ?: AiResponse(success = false, content = "", error = "SpeechRecognizer timed out after ${maxDurationMs}ms")
            } catch (e: Exception) {
                AppLogger.e(TAG, "STT listen failed", e)
                AiResponse(success = false, content = "", error = e.message ?: "STT listen failed")
            }
        }
    }

    /**
     * Returns the effective AI capabilities for this mini-app, taking both
     * the declared [aiFeatures] and the user's model configuration into
     * account. `vision` is downgraded to false if the user's model doesn't
     * support images.
     */
    suspend fun capabilities(): MiniAppAiFeatures {
        val visionActual = if (aiFeatures.vision) isVisionSupported() else false
        return aiFeatures.copy(vision = visionActual)
    }

    /**
     * Check if the device has a TTS engine installed and ready.
     */
    fun isTtsSupported(): Boolean = ttsEngine != null && ttsReady

    /**
     * Check if the device has a STT engine available.
     */
    fun isSttSupported(): Boolean = try {
        SpeechRecognizer.isRecognitionAvailable(context)
    } catch (_: Throwable) { false }

    /**
     * Build the JSON-serializable capabilities descriptor that the JS layer
     * can read via `OperitMiniApp.ai.capabilities()`. Includes a per-feature
     * "available" boolean so the JS code can avoid calling methods that
     * wouldn't work.
     */
    suspend fun capabilitiesJson(): String {
        val caps = capabilities()
        return buildString {
            append("{")
            append("\"text_gen\":${caps.textGen},")
            append("\"vision\":${caps.vision},")
            append("\"tts\":${caps.tts},")
            append("\"stt\":${caps.stt},")
            append("\"vision_available\":${isVisionSupported()},")
            append("\"tts_available\":${isTtsSupported()},")
            append("\"stt_available\":${isSttSupported()},")
            append("\"model\":\"${getModelName().replace("\"", "\\\"")}\"")
            append("}")
        }
    }

    /**
     * Parse a data URI into MIME type and base64 data.
     * Expected format: "data:image/png;base64,iVBORw0KGgo..."
     */
    private fun parseDataUri(dataUri: String): Pair<String, String>? {
        val prefix = "data:"
        if (!dataUri.startsWith(prefix)) return null

        val commaIndex = dataUri.indexOf(',')
        if (commaIndex == -1) return null

        val header = dataUri.substring(prefix.length, commaIndex)
        val data = dataUri.substring(commaIndex + 1)

        val semicolonIndex = header.indexOf(';')
        if (semicolonIndex == -1) return null

        val mimeType = header.substring(0, semicolonIndex)
        val encoding = header.substring(semicolonIndex + 1)

        // Only support base64 encoding
        if (!encoding.equals("base64", ignoreCase = true)) return null

        return mimeType to data
    }
}
