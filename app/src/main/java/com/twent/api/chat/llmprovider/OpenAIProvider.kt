package com.twent.api.chat.llmprovider

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.twent.R
import com.twent.data.model.ApiProviderType
import com.twent.data.model.ModelOption
import com.twent.data.model.ModelParameter
import com.twent.data.model.ToolPrompt
import com.twent.api.chat.llmprovider.EndpointCompleter
import com.twent.util.AppLogger
import com.twent.util.ChatMarkupRegex
import com.twent.util.ChatUtils
import com.twent.util.LocaleUtils
import com.twent.util.StreamingJsonXmlConverter
import com.twent.util.TokenCacheManager
import com.twent.util.exceptions.UserCancellationException
import com.twent.util.stream.SharedStream
import com.twent.util.stream.Stream
import com.twent.util.stream.StreamCollector
import com.twent.util.stream.stream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import com.twent.api.chat.llmprovider.MediaLinkParser

/**
 *
 * ## enableToolCall parametersdescription
 *
 *
 *
 *
 *    - `<tool name="xxx"><param name="yyy">value</param></tool>`
 *    - → `{"tool_calls": [{"function": {"name": "xxx", "arguments": "{\"yyy\": \"value\"}"}}]}`
 *
 *
 *
 * - **Usermessage**：XML `tool_result` → OpenAI `role: "tool"` message
 *
 *
 *
 *
 *
 * @param enableToolCall yesnoenableTool Call APIformatconvert（defaultfalse）
 */
open class OpenAIProvider(
    private val apiEndpoint: String,
    private val apiKeyProvider: ApiKeyProvider,
    val modelName: String,
    private val client: OkHttpClient,
    private val customHeaders: Map<String, String> = emptyMap(),
    private val providerType: ApiProviderType = ApiProviderType.OPENAI,
    protected val supportsVision: Boolean = false, // yesnosupportimageprocess
    protected val supportsAudio: Boolean = false, // yesnosupportaudioinput
    protected val supportsVideo: Boolean = false, // yesnosupportvideoinput
    val enableToolCall: Boolean = false // yesnoenableTool Callinterface
) : AIService {
    // private val client: OkHttpClient = HttpClientFactory.instance

    protected val JSON = "application/json".toMediaType()

    private var activeCall: Call? = null

    private var activeResponse: Response? = null

    @Volatile
    private var isManuallyCancelled = false

    /**
     */
    class NonRetriableException(message: String, cause: Throwable? = null) :
        IOException(message, cause)

    // Tokencachemanager
    val tokenCacheManager = TokenCacheManager()

    protected open val useResponsesApi: Boolean = false

    override val inputTokenCount: Int
        get() = tokenCacheManager.totalInputTokenCount
    override val outputTokenCount: Int
        get() = tokenCacheManager.outputTokenCount
    override val cachedInputTokenCount: Int
        get() = tokenCacheManager.cachedInputTokenCount

    override val providerModel: String
        get() = "${providerType.name}:$modelName"

    private suspend fun applyUsageToCounters(
        usage: JSONObject?,
        onTokensUpdated: suspend (input: Int, cachedInput: Int, output: Int) -> Unit
    ) {
        val parsed = OpenAIResponsesPayloadAdapter.parseUsageCounts(usage) ?: return
        tokenCacheManager.updateActualTokens(parsed.inputTokens, parsed.cachedInputTokens)
        onTokensUpdated(parsed.inputTokens, parsed.cachedInputTokens, parsed.outputTokens)
    }

    override fun resetTokenCounts() {
        tokenCacheManager.resetTokenCounts()
    }

     override fun cancelStreaming() {
         isManuallyCancelled = true
         runCatching { activeResponse?.close() }
         activeResponse = null
         activeCall?.let {
             if (!it.isCanceled()) {
                 runCatching { it.cancel() }
             }
         }
         activeCall = null
     }

     override suspend fun getModelsList(context: Context): Result<List<ModelOption>> {
         return ModelListFetcher.getModelsList(
             context = context,
             apiKey = apiKeyProvider.getApiKey(),
             apiEndpoint = apiEndpoint,
             apiProviderType = providerType
         )
     }

     override suspend fun testConnection(context: Context): Result<String> {
         return try {
             val testHistory = listOf("system" to "You are a helpful assistant.")
             val stream =
                 sendMessage(
                     context,
                     "Hi",
                     testHistory,
                     emptyList(),
                     false,
                     onTokensUpdated = { _, _, _ -> },
                     onNonFatalError = {}
                 )

             stream.collect { _ -> }
             Result.success(context.getString(R.string.openai_connection_success))
         } catch (e: Exception) {
             AppLogger.e("AIService", "testfailed", e)
             Result.failure(IOException(context.getString(R.string.openai_connection_test_failed, e.message ?: ""), e))
         }
     }

    protected fun logLargeString(tag: String, message: String, prefix: String = "") {
        val maxLogSize = 3000

        if (message.length > maxLogSize) {
            val chunkCount = message.length / maxLogSize + 1

            for (i in 0 until chunkCount) {
                val start = i * maxLogSize
                val end = minOf((i + 1) * maxLogSize, message.length)
                val chunkMessage = message.substring(start, end)

                AppLogger.d(tag, "$prefix Part ${i + 1}/$chunkCount: $chunkMessage")
            }

        } else {
            AppLogger.d(tag, "$prefix$message")
        }
    }

     protected fun sanitizeImageDataForLogging(json: JSONObject): JSONObject {
         fun sanitizeObject(obj: JSONObject) {
             fun sanitizeArray(arr: JSONArray) {
                 for (i in 0 until arr.length()) {
                     val value = arr.get(i)
                     when (value) {
                         is JSONObject -> sanitizeObject(value)
                         is JSONArray -> sanitizeArray(value)
                         is String -> {
                             if (value.startsWith("data:") && value.contains(";base64,")) {
                                 arr.put(i, "[image base64 omitted, length=${value.length}]")
                             }
                         }
                     }
                 }
             }

             val keys = obj.keys()
             while (keys.hasNext()) {
                 val key = keys.next()
                 val value = obj.get(key)
                 when (value) {
                     is JSONObject -> sanitizeObject(value)
                     is JSONArray -> sanitizeArray(value)
                     is String -> {
                         if (value.startsWith("data:") && value.contains(";base64,")) {
                             obj.put(key, "[image base64 omitted, length=${value.length}]")
                         } else if (
                             key == "data" &&
                                 value.length > 256 &&
                                 value.all { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' || it == '\n' || it == '\r' }
                         ) {
                             obj.put(key, "[base64 omitted, length=${value.length}]")
                         }
                     }
                 }
             }
         }

         sanitizeObject(json)
         return json
     }

    private fun getOutputImagesDir(): File {
        val downloadsDir = com.twent.util.TwentPaths.downloadsDir()
        return File(downloadsDir, "Twent/output images")
    }

    private fun fileExtensionForImageMime(mimeType: String): String {
        return when (mimeType.lowercase().substringBefore(';')) {
            "image/png" -> "png"
            "image/jpeg", "image/jpg" -> "jpg"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            else -> "png"
        }
    }

    private fun outputMimeTypeFromFormat(format: String?): String {
        return when (format?.lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> "image/png"
        }
    }

    private fun writeOutputImage(bytes: ByteArray, mimeType: String, prefix: String): Uri? {
        return try {
            val dir = getOutputImagesDir()
            if (!dir.exists()) {
                dir.mkdirs()
            }
            val ext = fileExtensionForImageMime(mimeType)
            val fileName = "${prefix}_${System.currentTimeMillis()}.$ext"
            val outFile = File(dir, fileName)
            FileOutputStream(outFile).use { it.write(bytes) }
            Uri.fromFile(outFile)
        } catch (e: Exception) {
            AppLogger.e("AIService", "saveoutputimagefailed", e)
            null
        }
    }

    private suspend fun downloadBytes(url: String): ByteArray? {
        return try {
            val request = Request.Builder().url(url).get().build()
            val response = withContext(Dispatchers.IO) { client.newCall(request).execute() }
            response.use {
                if (!it.isSuccessful) return null
                val body = it.body ?: return null
                body.bytes()
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun emitImageMarkdown(emitter: StreamEmitter, imageUri: Uri, alt: String) {
        val safeAlt = alt.ifBlank { "image" }
        emitter.emitContent("\n![${safeAlt}](${imageUri})\n")
    }

    private data class ImageBufferState(
        val bytes: ByteArrayOutputStream = ByteArrayOutputStream(),
        var mimeType: String = "image/png"
    )

    private suspend fun flushImageBuffers(state: StreamingState, emitter: StreamEmitter) {
        if (state.imageBuffers.isEmpty()) return
        val pending = state.imageBuffers.toMap()
        state.imageBuffers.clear()
        pending.forEach { (index, bufferState) ->
            val bytes = bufferState.bytes.toByteArray()
            if (bytes.isNotEmpty()) {
                val uri = writeOutputImage(bytes, bufferState.mimeType, "openai_image_$index")
                if (uri != null) {
                    emitImageMarkdown(emitter, uri, "openai_image_$index")
                }
            }
        }
    }

    private suspend fun tryHandleOpenAiImageResponse(
        json: JSONObject,
        emitter: StreamEmitter,
        state: StreamingState?
    ): Boolean {
        val dataArr = json.optJSONArray("data")
        if (dataArr != null && dataArr.length() > 0) {
            for (i in 0 until dataArr.length()) {
                val obj = dataArr.optJSONObject(i) ?: continue
                val b64 = obj.optString("b64_json", "")
                val url = obj.optString("url", "")
                val mimeType = outputMimeTypeFromFormat(obj.optString("output_format", "").ifBlank { null })
                if (b64.isNotEmpty()) {
                    val bytes = try {
                        Base64.decode(b64, Base64.DEFAULT)
                    } catch (_: Exception) {
                        null
                    }
                    if (bytes != null && bytes.isNotEmpty()) {
                        val uri = writeOutputImage(bytes, mimeType, "openai_image_$i")
                        if (uri != null) {
                            emitImageMarkdown(emitter, uri, "openai_image_$i")
                        }
                    }
                } else if (url.isNotEmpty()) {
                    val bytes = downloadBytes(url)
                    if (bytes != null && bytes.isNotEmpty()) {
                        val uri = writeOutputImage(bytes, mimeType, "openai_image_$i")
                        if (uri != null) {
                            emitImageMarkdown(emitter, uri, "openai_image_$i")
                        }
                    }
                }
            }
            return true
        }

        val eventType = json.optString("type", "")
        if (eventType.startsWith("image_generation.")) {
            val b64 = json.optString("b64_json", "")
            val idx = json.optInt("partial_image_index", 0)
            val format = json.optString("output_format", "").ifBlank { null }
            val mimeType = outputMimeTypeFromFormat(format)
            if (state != null && b64.isNotEmpty()) {
                val decoded = try {
                    Base64.decode(b64, Base64.DEFAULT)
                } catch (_: Exception) {
                    null
                }
                if (decoded != null) {
                    val buf = state.imageBuffers.getOrPut(idx) { ImageBufferState() }
                    buf.mimeType = mimeType
                    buf.bytes.write(decoded)
                }
                if (eventType != "image_generation.partial_image") {
                    flushImageBuffers(state, emitter)
                }
            }
            return true
        }

        val outputArr = json.optJSONArray("output")
        if (outputArr != null && outputArr.length() > 0) {
            var handledAny = false
            for (i in 0 until outputArr.length()) {
                val item = outputArr.optJSONObject(i) ?: continue
                val contentArr = item.optJSONArray("content") ?: continue
                for (j in 0 until contentArr.length()) {
                    val part = contentArr.optJSONObject(j) ?: continue
                    val partType = part.optString("type", "")
                    if (partType == "output_text" || partType == "text") {
                        val text = part.optString("text", "")
                        if (text.isNotEmpty()) {
                            emitter.emitContent(text)
                            handledAny = true
                        }
                    }
                    val mimeType = part.optString("mime_type", part.optString("mimeType", "image/png"))
                    val b64 = part.optString("b64_json", part.optString("data", ""))
                    val imageUrlObj = part.optJSONObject("image_url")
                    val url = part.optString("url", imageUrlObj?.optString("url", "") ?: part.optString("image_url", ""))
                    val isImage = partType.contains("image") || mimeType.startsWith("image/")
                    if (isImage) {
                        if (b64.isNotEmpty()) {
                            val bytes = try {
                                Base64.decode(b64, Base64.DEFAULT)
                            } catch (_: Exception) {
                                null
                            }
                            if (bytes != null && bytes.isNotEmpty()) {
                                val uri = writeOutputImage(bytes, mimeType, "openai_image_${i}_$j")
                                if (uri != null) {
                                    emitImageMarkdown(emitter, uri, "openai_image_${i}_$j")
                                    handledAny = true
                                }
                            }
                        } else if (url.isNotEmpty()) {
                            val bytes = downloadBytes(url)
                            if (bytes != null && bytes.isNotEmpty()) {
                                val uri = writeOutputImage(bytes, mimeType, "openai_image_${i}_$j")
                                if (uri != null) {
                                    emitImageMarkdown(emitter, uri, "openai_image_${i}_$j")
                                    handledAny = true
                                }
                            }
                        }
                    }
                }
            }
            return handledAny
        }

        return false
    }

    /**
     */
    private fun parseResponse(content: String): String {
        return content
    }

    protected open fun createRequestBody(
        context: Context,
        message: String,
        chatHistory: List<Pair<String, String>>,
        modelParameters: List<ModelParameter<*>> = emptyList(),
        enableThinking: Boolean = false,
        stream: Boolean = true,
        availableTools: List<ToolPrompt>? = null,
        preserveThinkInHistory: Boolean = false
    ): RequestBody {
        // enableThinking is forwarded (was silently dropped): reasoning-capable
        // models burn the entire output budget on hidden thinking — with no
        // budget at all, stepfun/step-3.7-flash spent ~1000+ tokens reasoning
        // and hit finish_reason=length with EMPTY content (no tool call),
        // which the loop experienced as multi-retry slowness.
        val jsonString =
            createRequestBodyInternal(context, message, chatHistory, modelParameters, stream, availableTools, preserveThinkInHistory, enableThinking)
        return jsonString.toRequestBody(JSON)
    }

    /**
     */
    protected fun createRequestBodyInternal(
        context: Context,
        message: String,
        chatHistory: List<Pair<String, String>>,
        modelParameters: List<ModelParameter<*>> = emptyList(),
        stream: Boolean = true,
        availableTools: List<ToolPrompt>? = null,
        preserveThinkInHistory: Boolean = false,
        enableThinking: Boolean = false
    ): String {
        val jsonObject = JSONObject()
        jsonObject.put("model", modelName)
        jsonObject.put("stream", stream) // according to stream parameters settings

        // Reasoning budget note (chat-completions): reasoning-capable models
        // (stepfun/step-3.7-flash) ignore enableThinking here and burn hidden
        // reasoning tokens before emitting content — measured ~1000-1600 per
        // step. The agent loop therefore ships max_tokens=4096 (AgentClient),
        // which reliably leaves room for the tool call after the reasoning.
        // No enable_thinking/thinking switches: none of them suppressed
        // reasoning in testing, and strict servers reject unknown fields.

        // Nous Research Inference API requires a `tags` field with at least a `user=` entry.
        if (providerType == ApiProviderType.NOUS) {
            val tagsArray = JSONArray()
            tagsArray.put("user=twent")
            jsonObject.put("tags", tagsArray)
            AppLogger.d("AIService", "Nous Research API: added tags user=twent")
        }

        for (param in modelParameters) {
            if (param.isEnabled) {
                val mappedApiName =
                    if (useResponsesApi) {
                        OpenAIResponsesPayloadAdapter.mapParameterNameForResponses(param.apiName)
                    } else {
                        param.apiName
                    }
                when (param.valueType) {
                    com.twent.data.model.ParameterValueType.INT ->
                        jsonObject.put(mappedApiName, param.currentValue as Int)

                    com.twent.data.model.ParameterValueType.FLOAT ->
                        jsonObject.put(mappedApiName, param.currentValue as Float)

                    com.twent.data.model.ParameterValueType.STRING ->
                        jsonObject.put(mappedApiName, param.currentValue as String)

                    com.twent.data.model.ParameterValueType.BOOLEAN ->
                        jsonObject.put(mappedApiName, param.currentValue as Boolean)

                    com.twent.data.model.ParameterValueType.OBJECT -> {
                        val raw = param.currentValue.toString().trim()
                        val parsed: Any? = try {
                            when {
                                raw.startsWith("{") -> JSONObject(raw)
                                raw.startsWith("[") -> JSONArray(raw)
                                else -> null
                            }
                        } catch (e: Exception) {
                            AppLogger.w("AIService", "OBJECTparametersparsefailed: ${param.apiName}", e)
                            null
                        }
                        if (parsed != null) {
                            jsonObject.put(mappedApiName, parsed)
                        } else {
                            jsonObject.put(mappedApiName, raw)
                        }
                    }
                }
                AppLogger.d("AIService", "addparameters ${param.apiName} = ${param.currentValue}")
            }
        }

        val effectiveEnableToolCall =
            enableToolCall && availableTools != null && availableTools.isNotEmpty()

        var toolsJson: String? = null
        if (effectiveEnableToolCall) {
            val tools = buildToolDefinitions(availableTools!!)
            if (tools.length() > 0) {
                jsonObject.put("tools", tools)
                jsonObject.put("tool_choice", "auto") // letmodelautoyesnousingtool
                toolsJson = tools.toString() // savetoolused fortoken
                AppLogger.d("AIService", "Tool Callenabled，add ${tools.length()} tool")
            }
        }

        val (messagesArray, tokenCount) = buildMessagesAndCountTokens(
            context,
            message,
            chatHistory,
            effectiveEnableToolCall,
            toolsJson,
            preserveThinkInHistory
        )
        jsonObject.put("messages", messagesArray)

        val finalRequestObject =
            if (useResponsesApi) {
                OpenAIResponsesPayloadAdapter.toResponsesRequest(jsonObject)
            } else {
                jsonObject
            }

        val logJson = JSONObject(finalRequestObject.toString())
        if (logJson.has("tools")) {
            val toolsArray = logJson.getJSONArray("tools")
            logJson.put("tools", "[${toolsArray.length()} tools omitted for brevity]")
        }
        val sanitizedLogJson = sanitizeImageDataForLogging(logJson)
        logLargeString("AIService", sanitizedLogJson.toString(4), "Request body: ")
        return finalRequestObject.toString()
    }

    /**
     */
    fun buildContentField(context: Context, text: String): Any {
        val hasImages = MediaLinkParser.hasImageLinks(text)
        val hasMedia = MediaLinkParser.hasMediaLinks(text)

        val mediaLinks = if (hasMedia) MediaLinkParser.extractMediaLinks(text) else emptyList()
        val imageLinks = if (hasImages) MediaLinkParser.extractImageLinks(text) else emptyList()

        val audioLinks = mediaLinks.filter { it.type == "audio" }
        val videoLinks = mediaLinks.filter { it.type == "video" }

        val hasSupportedMedia =
            (supportsAudio && audioLinks.isNotEmpty()) || (supportsVideo && videoLinks.isNotEmpty())

        var textWithoutLinks = text
        if (hasMedia) {
            textWithoutLinks = MediaLinkParser.removeMediaLinks(textWithoutLinks)
        }
        if (hasImages) {
            textWithoutLinks = MediaLinkParser.removeImageLinks(textWithoutLinks)
        }
        textWithoutLinks = textWithoutLinks.trim()

        if (audioLinks.isNotEmpty() && !supportsAudio) {
            AppLogger.w("AIService", "toaudiolink，currentProvidernotsupportaudiomanyinput，alreadyaudio。originaltextlong: ${text.length}, processback: ${textWithoutLinks.length}")
        }
        if (videoLinks.isNotEmpty() && !supportsVideo) {
            AppLogger.w("AIService", "tovideolink，currentProvidernotsupportvideomanyinput，alreadyvideo。originaltextlong: ${text.length}, processback: ${textWithoutLinks.length}")
        }
        if (imageLinks.isNotEmpty() && !supportsVision) {
            AppLogger.w("AIService", "toimagelink，currentProvidernotsupportimageprocess，alreadyimage。originaltextlong: ${text.length}, processback: ${textWithoutLinks.length}")
        }

        val hasAnySupportedRichContent = hasSupportedMedia || (supportsVision && imageLinks.isNotEmpty())
        if (!hasAnySupportedRichContent) {
            if (textWithoutLinks.isNotEmpty()) return textWithoutLinks

            return when {
                audioLinks.isNotEmpty() || videoLinks.isNotEmpty() -> context.getString(R.string.openai_audio_video_omitted)
                imageLinks.isNotEmpty() -> context.getString(R.string.openai_image_omitted)
                else -> "[Empty]"
            }
        }

        val contentArray = JSONArray()

        fun audioFormatFromMime(mimeType: String): String {
            return when (mimeType.lowercase()) {
                "audio/wav", "audio/x-wav" -> "wav"
                "audio/mpeg", "audio/mp3" -> "mp3"
                "audio/ogg" -> "ogg"
                "audio/webm" -> "webm"
                else -> mimeType.substringAfter("/", "wav")
            }
        }

        if (supportsAudio) {
            audioLinks.forEach { link ->
                contentArray.put(JSONObject().apply {
                    put("type", "input_audio")
                    put(
                        "input_audio",
                        JSONObject().apply {
                            put("data", link.base64Data)
                            put("format", audioFormatFromMime(link.mimeType))
                        }
                    )
                })
            }
        }

        if (supportsVideo) {
            videoLinks.forEach { link ->
                contentArray.put(JSONObject().apply {
                    put("type", "video_url")
                    put(
                        "video_url",
                        JSONObject().apply {
                            put("url", "data:${link.mimeType};base64,${link.base64Data}")
                        }
                    )
                })
            }
        }

        if (supportsVision) {
            imageLinks.forEach { link ->
                contentArray.put(JSONObject().apply {
                    put("type", "image_url")
                    put("image_url", JSONObject().apply {
                        put("url", "data:${link.mimeType};base64,${link.base64Data}")
                    })
                })
            }
        }

        if (textWithoutLinks.isNotEmpty()) {
            contentArray.put(JSONObject().apply {
                put("type", "text")
                put("text", textWithoutLinks)
            })
        }

        return contentArray
    }

    /**
     * @param message usermessage
     * @param chatHistory chathistory
     */
    protected fun buildMessagesAndCountTokens(
        context: Context,
        message: String,
        chatHistory: List<Pair<String, String>>,
        useToolCall: Boolean = false,
        toolsJson: String? = null,
        preserveThinkInHistory: Boolean = false
    ): Pair<JSONArray, Int> {
        val messagesArray = JSONArray()

        val tokenCount = tokenCacheManager.calculateInputTokens(message, chatHistory, toolsJson)

        val isMessageInHistory = chatHistory.isNotEmpty() && chatHistory.last().second == message

        val effectiveHistory = if (isMessageInHistory) {
            chatHistory
        } else {
            chatHistory + ("user" to message)
        }

        val lastToolCallIds = mutableListOf<String>()

        if (effectiveHistory.isNotEmpty()) {
            val standardizedHistory = ChatUtils.mapChatHistoryToStandardRoles(effectiveHistory, extractThinking = preserveThinkInHistory)
            val mergedHistory = mutableListOf<Pair<String, String>>()

            for ((role, content) in standardizedHistory) {
                if (mergedHistory.isNotEmpty() &&
                    role == mergedHistory.last().first &&
                    role != "system"
                ) {
                    val lastMessage = mergedHistory.last()
                    mergedHistory[mergedHistory.size - 1] =
                        Pair(lastMessage.first, lastMessage.second + "\n" + content)
                    AppLogger.d("AIService", "merge $role message")
                } else {
                    mergedHistory.add(Pair(role, content))
                }
            }

            for ((role, content) in mergedHistory) {
                if (useToolCall) {
                    if (role == "assistant") {
                        // Thinking-mode endpoints (e.g. DeepSeek-style OpenAI-compatible APIs)
                        // require the assistant's reasoning_content to be passed back on
                        // subsequent turns; otherwise they reject the request with a 400
                        // "The reasoning_content in the thinking mode must be passed back".
                        val (thinkStrippedContent, reasoningContent) =
                            if (preserveThinkInHistory) ChatUtils.extractThinkingContent(content)
                            else Pair(content, "")
                        val (textContent, toolCalls) = parseXmlToolCalls(thinkStrippedContent)
                        val historyMessage = JSONObject()
                        historyMessage.put("role", role)
                        if (preserveThinkInHistory) {
                            historyMessage.put("reasoning_content", reasoningContent)
                        }

                        val effectiveContent = if (thinkStrippedContent.isBlank()) {
                            AppLogger.d("AIService", "nownullassistantmessage，for[nullmessage]")
                            "[Empty]"
                        } else if (textContent.isNotEmpty()) {
                            textContent
                        } else {
                            null
                        }

                        if (effectiveContent != null) {
                            historyMessage.put("content", buildContentField(context, effectiveContent))
                        } else {
                            historyMessage.put("content", null)
                        }
                        if (toolCalls != null && toolCalls.length() > 0) {
                            historyMessage.put("tool_calls", toolCalls)
                            lastToolCallIds.clear()
                            for (i in 0 until toolCalls.length()) {
                                lastToolCallIds.add(toolCalls.getJSONObject(i).getString("id"))
                            }
                        }
                        messagesArray.put(historyMessage)
                    } else if (role == "user") {
                        val (textContent, toolResults) = parseXmlToolResults(content)

                        var hasHandledToolCalls = false

                        if (lastToolCallIds.isNotEmpty()) {
                            val resultsList = toolResults ?: emptyList()
                            val resultCount = resultsList.size
                            val callCount = lastToolCallIds.size

                            for (i in 0 until callCount) {
                                val toolCallId = lastToolCallIds[i]
                                val toolMessage = JSONObject()
                                toolMessage.put("role", "tool")
                                toolMessage.put("tool_call_id", toolCallId)

                                if (i < resultCount) {
                                    val (_, resultContent) = resultsList[i]
                                    toolMessage.put("content", resultContent)
                                } else {
                                    toolMessage.put("content", "User cancelled")
                                }
                                messagesArray.put(toolMessage)
                            }

                            hasHandledToolCalls = true

                            if (resultCount > callCount) {
                                AppLogger.w(
                                    "AIService",
                                    "nowmanytool_result: $resultCount results vs $callCount tool_calls"
                                )
                            }

                            lastToolCallIds.clear()
                        }

                        if (textContent.isNotEmpty()) {
                            val historyMessage = JSONObject()
                            historyMessage.put("role", role)
                            historyMessage.put("content", buildContentField(context, textContent))
                            messagesArray.put(historyMessage)
                        } else if (!hasHandledToolCalls) {
                            val historyMessage = JSONObject()
                            historyMessage.put("role", role)
                            historyMessage.put("content", buildContentField(context, content))
                            messagesArray.put(historyMessage)
                        } else {
                        }
                    } else {
                        val historyMessage = JSONObject()
                        historyMessage.put("role", role)
                        historyMessage.put("content", buildContentField(context, content))
                        messagesArray.put(historyMessage)
                    }
                } else {
                    val historyMessage = JSONObject()
                    historyMessage.put("role", role)

                    var effectiveContent = if (role == "assistant" && content.isBlank()) {
                        AppLogger.d("AIService", "nownullassistantmessage，for[nullmessage]")
                        "[Empty]"
                    } else {
                        content
                    }

                    if (preserveThinkInHistory && role == "assistant") {
                        // Pass thinking back as reasoning_content for reasoning-mode endpoints.
                        val (thinkStrippedContent, reasoningContent) =
                            ChatUtils.extractThinkingContent(if (content.isBlank()) "[Empty]" else content)
                        if (reasoningContent.isNotEmpty()) {
                            historyMessage.put("reasoning_content", reasoningContent)
                        }
                        effectiveContent = thinkStrippedContent.ifBlank { "[Empty]" }
                    }

                    historyMessage.put("content", buildContentField(context, effectiveContent))
                    messagesArray.put(historyMessage)
                }
            }
        }

        return Pair(messagesArray, tokenCount)
    }

    override suspend fun calculateInputTokens(
        message: String,
        chatHistory: List<Pair<String, String>>,
        availableTools: List<ToolPrompt>?
    ): Int {
        val toolsJson =
            if (enableToolCall && availableTools != null && availableTools.isNotEmpty()) {
                val tools = buildToolDefinitions(availableTools)
                if (tools.length() > 0) tools.toString() else null
            } else {
                null
            }
        return tokenCacheManager.calculateInputTokens(message, chatHistory, toolsJson)
    }

    // ==================== Tool Call support ====================

    /**
     */
    fun buildToolDefinitions(toolPrompts: List<ToolPrompt>): JSONArray {
        val tools = JSONArray()

        for (tool in toolPrompts) {
            tools.put(JSONObject().apply {
                put("type", "function")
                put("function", JSONObject().apply {
                    put("name", tool.name)
                    val fullDescription = if (tool.details.isNotEmpty()) {
                        "${tool.description}\n${tool.details}"
                    } else {
                        tool.description
                    }
                    put("description", fullDescription)

                    val parametersSchema =
                        buildSchemaFromStructured(tool.parametersStructured ?: emptyList())
                    put("parameters", parametersSchema)
                })
            })
        }

        return tools
    }

    /**
     */
    private fun buildSchemaFromStructured(params: List<com.twent.data.model.ToolParameterSchema>): JSONObject {
        val schema = JSONObject().apply {
            put("type", "object")
        }

        val properties = JSONObject()
        val required = JSONArray()

        for (param in params) {
            properties.put(param.name, JSONObject().apply {
                put("type", param.type)
                put("description", param.description)
                if (param.default != null) {
                    put("default", param.default)
                }
            })

            if (param.required) {
                required.put(param.name)
            }
        }

        schema.put("properties", properties)
        if (required.length() > 0) {
            schema.put("required", required)
        }

        return schema
    }

    /**
     * @param toolCalls tool_calls JSONarray
     */
    private fun convertToolCallsToXml(toolCalls: JSONArray, _isStreaming: Boolean = false): String {
        val xml = StringBuilder()

        for (i in 0 until toolCalls.length()) {
            val toolCall = toolCalls.getJSONObject(i)
            val function = toolCall.optJSONObject("function") ?: continue

            val name = function.optString("name", "")
            if (name.isEmpty()) {
                continue
            }

            val argumentsJson = function.optString("arguments", "")

            // parseparametersJSON
            val params = if (argumentsJson.isNotEmpty()) {
                try {
                    JSONObject(argumentsJson)
                } catch (e: Exception) {
                    AppLogger.w("OpenAIProvider", "Failed to parse tool arguments: $argumentsJson", e)
                    JSONObject()
                }
            } else {
                JSONObject()
            }

            // buildXMLformat
            xml.append("<tool name=\"$name\">")

            val keys = params.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = params.get(key)
                val escapedValue = escapeXml(value.toString())
                xml.append("\n<param name=\"$key\">$escapedValue</param>")
            }

            xml.append("\n</tool>\n")
        }

        return xml.toString()
    }

    /**
     */
    private object XmlEscaper {
        fun escape(text: String): String {
            return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;")
        }

        fun unescape(text: String): String {
            return text.replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&amp;", "&")
        }
    }

    private fun sanitizeToolCallId(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            if ((ch in 'a'..'z') || (ch in 'A'..'Z') || (ch in '0'..'9') || ch == '_' || ch == '-') {
                sb.append(ch)
            } else {
                sb.append('_')
            }
        }
        var out = sb.toString().replace(Regex("_+"), "_")
        out = out.trim('_')
        return if (out.isEmpty()) "call" else out
    }

    private fun stableIdHashPart(raw: String): String {
        val hash = raw.hashCode()
        val positive = if (hash == Int.MIN_VALUE) 0 else kotlin.math.abs(hash)
        var base = positive.toString(36)
        base = base.filter { it.isLetterOrDigit() }.lowercase()
        return if (base.isEmpty()) "0" else base
    }

    private fun escapeXml(text: String) = XmlEscaper.escape(text)

    /**
     */
    private fun String.isNotNullOrEmpty() = this.isNotEmpty() && this != "null"

    /**
     */
    private data class ToolCallState(
        val emitted: MutableMap<Int, Boolean> = mutableMapOf(),
        val nameEmitted: MutableMap<Int, Boolean> = mutableMapOf(),
        val parser: MutableMap<Int, StreamingJsonXmlConverter> = mutableMapOf(),
        val closed: MutableMap<Int, Boolean> = mutableMapOf()
    ) {
        fun getParser(index: Int) = parser.getOrPut(index) { StreamingJsonXmlConverter() }

        fun clear() {
            emitted.clear()
            nameEmitted.clear()
            parser.clear()
            closed.clear()
        }
    }

    /**
     */
    private inner class StreamEmitter(
        private val receivedContent: StringBuilder,
        private val emit: suspend (String) -> Unit,
        private val onTokensUpdated: suspend (Int, Int, Int) -> Unit
    ) {
        suspend fun emitContent(content: String) {
            if (content.isNotNullOrEmpty()) {
                emit(content)
                receivedContent.append(content)
                tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(content))
                onTokensUpdated(
                    tokenCacheManager.totalInputTokenCount,
                    tokenCacheManager.cachedInputTokenCount,
                    tokenCacheManager.outputTokenCount
                )
            }
        }

        suspend fun emitThinkContent(thinkContent: String, tag: String = "think") {
            if (thinkContent.isNotNullOrEmpty()) {
                val wrapped = "<$tag>$thinkContent</$tag>"
                emit(wrapped)
                receivedContent.append(wrapped)
                tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(thinkContent))
                onTokensUpdated(
                    tokenCacheManager.totalInputTokenCount,
                    tokenCacheManager.cachedInputTokenCount,
                    tokenCacheManager.outputTokenCount
                )
            }
        }

        suspend fun emitTag(tag: String) {
            emit(tag)
            receivedContent.append(tag)
        }

        /**
         */
        suspend fun handleJsonEvents(events: List<StreamingJsonXmlConverter.Event>) {
            for (event in events) {
                when (event) {
                    is StreamingJsonXmlConverter.Event.Tag -> emitTag(event.text)
                    is StreamingJsonXmlConverter.Event.Content -> emitContent(event.text)
                }
            }
        }
    }

    /**
     */
    private fun createToolCallAccumulator(index: Int): JSONObject {
        return JSONObject().apply {
            put("index", index)
            put("id", "")
            put("type", "function")
            put("function", JSONObject().apply {
                put("name", "")
                put("arguments", "")
            })
        }
    }

    /**
     */
    private fun checkCancellation(context: Context, exception: Exception? = null) {
        if (isManuallyCancelled) {
            AppLogger.d("AIService", "requestbyusercancel，stopretry。")
            throw UserCancellationException(context.getString(R.string.openai_error_request_cancelled), exception)
        }
    }

    /**
     */
    private suspend fun handleRetryableError(
        context: Context,
        exception: Exception,
        retryCount: Int,
        maxRetries: Int,
        errorType: String,
        errorMessage: String,
        onNonFatalError: suspend (String) -> Unit
    ): Int {
        checkCancellation(context, exception)

        val newRetryCount = retryCount + 1
        if (newRetryCount >= maxRetries) {
            AppLogger.e("AIService", "【sendmessage】$errorType tomostlargeretrynext", exception)
            throw IOException(errorMessage)
        }

        AppLogger.w("AIService", "【sendmessage】$errorType，currentlyinto $newRetryCount nextretry...", exception)
        onNonFatalError("【${context.getString(R.string.openai_retry_with_count, errorType, newRetryCount)}】")
        delay(1000L * (1 shl (newRetryCount - 1)))

        return newRetryCount
    }

    /**
     * @return Pair<textcontent, tool_callsarray>
     */
    open fun parseXmlToolCalls(content: String): Pair<String, JSONArray?> {
        val matches = ChatMarkupRegex.toolCallPattern.findAll(content)

        if (!matches.any()) {
            return Pair(content, null)
        }

        val toolCalls = JSONArray()
        var textContent = content
        var callIndex = 0

        matches.forEach { match ->
            val toolName = match.groupValues[1]
            val toolBody = match.groupValues[2]

            // parseparameters
            val params = JSONObject()

            ChatMarkupRegex.toolParamPattern.findAll(toolBody).forEach { paramMatch ->
                val paramName = paramMatch.groupValues[1]
                val paramValue = XmlEscaper.unescape(paramMatch.groupValues[2].trim())
                params.put(paramName, paramValue)
            }

            // buildtool_callobject
            val toolNamePart = sanitizeToolCallId(toolName)
            val hashPart = stableIdHashPart("${toolName}:${params}")
            val callId = sanitizeToolCallId("call_${toolNamePart}_${hashPart}_$callIndex")
            toolCalls.put(JSONObject().apply {
                put("id", callId)
                put("type", "function")
                put("function", JSONObject().apply {
                    put("name", toolName)
                    put("arguments", params.toString())
                })
            })

            callIndex++

            textContent = textContent.replace(match.value, "")
        }

        return Pair(textContent.trim(), toolCalls)
    }

    /**
     * @return List<Pair<tool_call_id, result_content>>
     */
    fun parseXmlToolResults(content: String): Pair<String, List<Pair<String, String>>?> {
        val matches = ChatMarkupRegex.toolResultAnyPattern.findAll(content)

        if (!matches.any()) {
            return Pair(content, null)
        }

        val results = mutableListOf<Pair<String, String>>()
        var textContent = content
        var resultIndex = 0

        matches.forEach { match ->
            val fullContent = match.groupValues[1].trim()
            val contentMatch = ChatMarkupRegex.contentTag.find(fullContent)
            val resultContent = if (contentMatch != null) {
                contentMatch.groupValues[1].trim()
            } else {
                fullContent
            }

            results.add(Pair("call_result_${resultIndex}", resultContent))

            textContent = textContent.replace(match.value, "").trim()
            resultIndex++
        }

        return Pair(textContent.trim(), results)
    }

    // createrequest
    // Keyless note: with a blank key (OpenAI Generic pointed at a keyless relay
    // such as the OpenCode free tier) Authorization must be omitted entirely —
    // the relay 401s any unrecognized bearer, including an empty one.
    private val keylessSessionId: String by lazy { java.util.UUID.randomUUID().toString() }

    private suspend fun createRequest(requestBody: RequestBody): Request {
        val currentApiKey = apiKeyProvider.getApiKey()
        val builder = Request.Builder()
            .url(EndpointCompleter.completeEndpoint(apiEndpoint, providerType))
            .addHeader("Content-Type", "application/json")
        if (currentApiKey.isNotBlank()) {
            builder.addHeader("Authorization", "Bearer $currentApiKey")
        } else if (apiEndpoint.contains("opencode.ai", ignoreCase = true) &&
            customHeaders.keys.none { it.equals("x-opencode-session", ignoreCase = true) }) {
            // OpenCode free tier pins a conversation to one backend via this header;
            // without it the relay returns 400 MissingSessionID.
            builder.addHeader("x-opencode-session", keylessSessionId)
        }

        customHeaders.forEach { (key, value) ->
            builder.addHeader(key, value)
        }

        val request = builder.post(requestBody).build()
        logLargeString("AIService", "Request headers: \n${request.headers}")
        return request
    }

    /**
     */
    private data class StreamingState(
        var chunkCount: Int = 0,
        var lastLogTime: Long = System.currentTimeMillis(),
        var isInReasoningMode: Boolean = false,
        var hasEmittedThinkStart: Boolean = false,
        var isFirstResponse: Boolean = true,
        val accumulatedToolCalls: MutableMap<Int, JSONObject> = mutableMapOf(),
        val toolCallState: ToolCallState = ToolCallState(),
        var lastProcessedToolIndex: Int? = null,
        val imageBuffers: MutableMap<Int, ImageBufferState> = mutableMapOf()
    )

    /**
     */
    private suspend fun handleToolSwitch(
        prevIndex: Int,
        state: StreamingState,
        emitter: StreamEmitter
    ) {
        if (state.toolCallState.closed[prevIndex] != true &&
            state.toolCallState.nameEmitted[prevIndex] == true) {
            val events = state.toolCallState.getParser(prevIndex).flush()
            emitter.handleJsonEvents(events)
            emitter.emitTag("\n</tool>")
            state.toolCallState.closed[prevIndex] = true
            AppLogger.d("AIService", "totool，offfronttool index=$prevIndex")
        }
    }

    /**
     */
    private suspend fun processToolCallChunk(
        index: Int,
        deltaCall: JSONObject,
        state: StreamingState,
        emitter: StreamEmitter
    ) {
        val accumulated = state.accumulatedToolCalls.getOrPut(index) {
            createToolCallAccumulator(index)
        }

        deltaCall.optString("id", "").let {
            if (it.isNotEmpty()) accumulated.put("id", it)
        }
        deltaCall.optString("type", "").let {
            if (it.isNotEmpty()) accumulated.put("type", it)
        }

        // processfunctionfield
        val deltaFunction = deltaCall.optJSONObject("function") ?: return
        val accFunction = accumulated.getJSONObject("function")

        val name = deltaFunction.optString("name", "")
        if (name.isNotEmpty()) {
            accFunction.put("name", name)
            if (state.toolCallState.nameEmitted[index] != true) {
                val toolStartTag = if (state.toolCallState.emitted[index] != true) {
                    state.toolCallState.emitted[index] = true
                    "\n<tool name=\"$name\">"
                } else {
                    ""
                }
                if (toolStartTag.isNotEmpty()) {
                    emitter.emitTag(toolStartTag)
                }
                state.toolCallState.nameEmitted[index] = true
            }
        }

        // processparameters
        val args = deltaFunction.optString("arguments", "")
        if (args.isNotEmpty()) {
            val currentArgs = accFunction.optString("arguments", "")
            accFunction.put("arguments", currentArgs + args)
            val events = state.toolCallState.getParser(index).feed(args)
            emitter.handleJsonEvents(events)
        }
    }

    /**
     */
    private suspend fun processToolCallsDelta(
        toolCallsDeltas: JSONArray,
        state: StreamingState,
        emitter: StreamEmitter
    ) {
        if (state.isInReasoningMode) {
            state.isInReasoningMode = false
            emitter.emitTag("</think>")
            state.hasEmittedThinkStart = false
        }

        for (i in 0 until toolCallsDeltas.length()) {
            val deltaCall = toolCallsDeltas.getJSONObject(i)
            val index = deltaCall.optInt("index", -1)
            if (index < 0) continue

            if (state.lastProcessedToolIndex != null && state.lastProcessedToolIndex != index) {
                handleToolSwitch(state.lastProcessedToolIndex!!, state, emitter)
            }
            state.lastProcessedToolIndex = index

            processToolCallChunk(index, deltaCall, state, emitter)
        }
    }

    private suspend fun closeToolCallIfOpen(
        index: Int,
        state: StreamingState,
        emitter: StreamEmitter
    ) {
        if (state.toolCallState.closed[index] == true || state.toolCallState.nameEmitted[index] != true) {
            return
        }
        val events = state.toolCallState.getParser(index).flush()
        emitter.handleJsonEvents(events)
        emitter.emitTag("\n</tool>")
        state.toolCallState.closed[index] = true
    }

    private suspend fun processResponsesStreamingEvent(
        jsonResponse: JSONObject,
        state: StreamingState,
        emitter: StreamEmitter,
        onTokensUpdated: suspend (input: Int, cachedInput: Int, output: Int) -> Unit
    ) {
        val eventType = jsonResponse.optString("type", "")

        if (eventType.startsWith("response.image_generation_call.")) {
            val normalized = JSONObject(jsonResponse.toString())
            normalized.put(
                "type",
                eventType.removePrefix("response.").replace("image_generation_call.", "image_generation.")
            )
            if (tryHandleOpenAiImageResponse(normalized, emitter, state)) {
                return
            }
        }

        when (eventType) {
            "response.output_text.delta" -> {
                val delta = jsonResponse.optString("delta", "")
                if (delta.isNotEmpty()) {
                    processContentDelta("", delta, state, emitter)
                }
            }

            "response.reasoning_text.delta", "response.reasoning_summary_text.delta" -> {
                val delta = jsonResponse.optString("delta", "")
                if (delta.isNotEmpty()) {
                    processContentDelta(delta, "", state, emitter)
                }
            }

            "response.output_item.added", "response.output_item.done" -> {
                if (!enableToolCall) return
                val outputIndex = jsonResponse.optInt("output_index", -1)
                val item = jsonResponse.optJSONObject("item")
                if (outputIndex < 0 || item == null || item.optString("type", "") != "function_call") {
                    return
                }

                val functionObj = JSONObject().apply {
                    val name = item.optString("name", "")
                    if (name.isNotEmpty()) {
                        put("name", name)
                    }

                    val rawArguments = item.optString("arguments", "")
                    if (rawArguments.isNotEmpty()) {
                        val existingArguments =
                            state.accumulatedToolCalls[outputIndex]
                                ?.optJSONObject("function")
                                ?.optString("arguments", "")
                                ?: ""

                        val argumentsToAppend =
                            if (existingArguments.isEmpty()) {
                                rawArguments
                            } else if (rawArguments.startsWith(existingArguments)) {
                                rawArguments.removePrefix(existingArguments)
                            } else {
                                ""
                            }

                        if (argumentsToAppend.isNotEmpty()) {
                            put("arguments", argumentsToAppend)
                        }
                    }
                }

                val deltaCall = JSONObject().apply {
                    put("index", outputIndex)
                    val callId = item.optString("call_id", item.optString("id", ""))
                    if (callId.isNotEmpty()) {
                        put("id", callId)
                    }
                    put("type", "function")
                    put("function", functionObj)
                }

                processToolCallChunk(outputIndex, deltaCall, state, emitter)
                state.lastProcessedToolIndex = outputIndex

                if (eventType == "response.output_item.done") {
                    closeToolCallIfOpen(outputIndex, state, emitter)
                }
            }

            "response.function_call_arguments.delta" -> {
                if (!enableToolCall) return
                val outputIndex = jsonResponse.optInt("output_index", -1)
                if (outputIndex < 0) return

                val deltaCall = JSONObject().apply {
                    put("index", outputIndex)
                    put("type", "function")
                    put(
                        "function",
                        JSONObject().apply {
                            val name = jsonResponse.optString("name", "")
                            if (name.isNotEmpty()) {
                                put("name", name)
                            }
                            val delta = jsonResponse.optString("delta", "")
                            if (delta.isNotEmpty()) {
                                put("arguments", delta)
                            }
                        }
                    )
                }

                processToolCallChunk(outputIndex, deltaCall, state, emitter)
                state.lastProcessedToolIndex = outputIndex
            }

            "response.function_call_arguments.done" -> {
                if (!enableToolCall) return
                val outputIndex = jsonResponse.optInt("output_index", -1)
                if (outputIndex >= 0) {
                    closeToolCallIfOpen(outputIndex, state, emitter)
                    state.lastProcessedToolIndex = outputIndex
                }
            }

            "response.completed" -> {
                if (state.isInReasoningMode) {
                    state.isInReasoningMode = false
                    emitter.emitTag("</think>")
                    state.hasEmittedThinkStart = false
                }

                if (state.lastProcessedToolIndex != null) {
                    closeToolCallIfOpen(state.lastProcessedToolIndex!!, state, emitter)
                }

                val responseObj = jsonResponse.optJSONObject("response")
                applyUsageToCounters(responseObj?.optJSONObject("usage"), onTokensUpdated)
            }

            "response.failed", "response.error" -> {
                val error = jsonResponse.optJSONObject("error")
                if (error != null) {
                    AppLogger.w("AIService", "Responsesstreameventerror: ${error.optString("message", "")}")
                }
            }
        }
    }

    /**
     */
    private suspend fun handleFinishReason(
        finishReason: String,
        state: StreamingState,
        emitter: StreamEmitter,
        onTokensUpdated: suspend (input: Int, cachedInput: Int, output: Int) -> Unit
    ) {
        // "tool_calls" = normal end of a tool-calling turn.
        // "length"   = output-token truncation. The tool call may still be OPEN mid-JSON;
        //              closing it here lets EnhancedAIService detect the unterminated
        //              </tool> block and auto-resume instead of silently dropping it.
        if ((finishReason == "tool_calls" || finishReason == "length") && state.lastProcessedToolIndex != null) {
            val index = state.lastProcessedToolIndex!!
            if (state.toolCallState.closed[index] != true &&
                state.toolCallState.nameEmitted[index] == true) {
                val events = state.toolCallState.getParser(index).flush()
                emitter.handleJsonEvents(events)
                emitter.emitTag("\n</tool>")
                state.toolCallState.closed[index] = true
                AppLogger.d("AIService", "Tool Callstreamdone（finallytool index=$index）")
            }

            onTokensUpdated(
                tokenCacheManager.totalInputTokenCount,
                tokenCacheManager.cachedInputTokenCount,
                tokenCacheManager.outputTokenCount
            )

            state.accumulatedToolCalls.clear()
            state.lastProcessedToolIndex = null
        }
    }

    /**
     */
    private suspend fun processContentDelta(
        reasoningContent: String,
        regularContent: String,
        state: StreamingState,
        emitter: StreamEmitter
    ) {
        if (reasoningContent.isNotNullOrEmpty()) {
            if (!state.isInReasoningMode) {
                state.isInReasoningMode = true
                if (!state.hasEmittedThinkStart) {
                    emitter.emitTag("<think>")
                    state.hasEmittedThinkStart = true
                }
            }
            emitter.emitContent(reasoningContent)
        }
        else if (regularContent.isNotNullOrEmpty()) {
            if (state.isInReasoningMode) {
                state.isInReasoningMode = false
                emitter.emitTag("</think>")
                state.hasEmittedThinkStart = false
            }

            if (state.isFirstResponse) {
                state.isFirstResponse = false
                AppLogger.d("AIService", "【sendmessage】tovalidcontentsegment")
            }

            emitter.emitContent(regularContent)
        }
    }

    /**
     */
    private suspend fun processResponseChunk(
        jsonResponse: JSONObject,
        state: StreamingState,
        emitter: StreamEmitter,
        onTokensUpdated: suspend (input: Int, cachedInput: Int, output: Int) -> Unit
    ) {
        val choices = jsonResponse.getJSONArray("choices")
        if (choices.length() == 0) return

        val choice = choices.getJSONObject(0)

        val delta = choice.optJSONObject("delta")
        if (delta != null) {
            val toolCallsDeltas = delta.optJSONArray("tool_calls")
            if (toolCallsDeltas != null && toolCallsDeltas.length() > 0 && enableToolCall) {
                processToolCallsDelta(toolCallsDeltas, state, emitter)
            }

            val finishReason = choice.optString("finish_reason", "")
            if (finishReason.isNotEmpty()) {
                handleFinishReason(finishReason, state, emitter, onTokensUpdated)
            }

            // processcontent
            val reasoningContent = delta.optString("reasoning_content", "")
            val regularContent = delta.optString("content", "")
            processContentDelta(reasoningContent, regularContent, state, emitter)
        }
        else {
            val message = choice.optJSONObject("message")
            if (message != null) {
                val reasoningContent = message.optString("reasoning_content", "")
                val regularContent = message.optString("content", "")

                if (reasoningContent.isNotNullOrEmpty()) {
                    emitter.emitThinkContent(reasoningContent)
                }
                if (regularContent.isNotNullOrEmpty()) {
                    emitter.emitContent(regularContent)
                }
            }
        }
    }

    /**
     */
    private suspend fun processStreamingResponse(
        reader: java.io.BufferedReader,
        emitter: StreamEmitter,
        onTokensUpdated: suspend (input: Int, cachedInput: Int, output: Int) -> Unit,
        context: Context
    ) {
        val state = StreamingState()

        try {
            while (true) {
                val line = reader.readLine() ?: break

                if (!line.startsWith("data:")) {
                    continue
                }

                val data = line.substring(5).trim()
                if (data == "[DONE]") {
                    flushImageBuffers(state, emitter)
                    if (state.isInReasoningMode) {
                        state.isInReasoningMode = false
                        emitter.emitTag("</think>")
                    }
                    AppLogger.d("AIService", "【sendmessage】tostreamendend[DONE]")
                    break
                }

                state.chunkCount++
                val currentTime = System.currentTimeMillis()
                if (state.chunkCount % 10 == 0 || currentTime - state.lastLogTime > 500) {
                    state.lastLogTime = currentTime
                }

                try {
                    val jsonResponse = JSONObject(data)

                    if (useResponsesApi) {
                        processResponsesStreamingEvent(jsonResponse, state, emitter, onTokensUpdated)
                        continue
                    }

                    if (!jsonResponse.has("choices")) {
                        val handled = tryHandleOpenAiImageResponse(jsonResponse, emitter, state)
                        if (handled) {
                            continue
                        }
                    }
                    processResponseChunk(jsonResponse, state, emitter, onTokensUpdated)
                } catch (e: Exception) {
                    AppLogger.w("AIService", "【sendmessage】JSONparseerror: ${e.message}")
                    logLargeString("AIService", data, "[Send message] Original data when JSON parsing failed: ")
                }
            }

            AppLogger.d(
                "AIService",
                "【sendmessage】responsestreamprocessdone，block: ${state.chunkCount}，outputtoken: ${tokenCacheManager.outputTokenCount}"
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            AppLogger.d("AIService", "【sendmessage】coroutinecancelled")
            throw e
        } catch (e: IOException) {
            if (isManuallyCancelled) {
                AppLogger.d("AIService", "【sendmessage】streamalreadybyusercancel")
                throw UserCancellationException(context.getString(R.string.openai_error_request_cancelled), e)
            } else {
                AppLogger.e("AIService", "【sendmessage】streamwhenIOexception，retry", e)
                throw e
            }
        } finally {
            runCatching { flushImageBuffers(state, emitter) }
            try {
                reader.close()
            } catch (ignored: Exception) {
            }
        }
    }

    override suspend fun sendMessage(
        context: Context,
        message: String,
        chatHistory: List<Pair<String, String>>,
        modelParameters: List<ModelParameter<*>>,
        enableThinking: Boolean,
        stream: Boolean,
        availableTools: List<ToolPrompt>?,
        preserveThinkInHistory: Boolean,
        onTokensUpdated: suspend (input: Int, cachedInput: Int, output: Int) -> Unit,
        onNonFatalError: suspend (error: String) -> Unit
    ): Stream<String> = stream {
        isManuallyCancelled = false
        tokenCacheManager.addOutputTokens(-tokenCacheManager.outputTokenCount)
        onTokensUpdated(
            tokenCacheManager.totalInputTokenCount,
            tokenCacheManager.cachedInputTokenCount,
            tokenCacheManager.outputTokenCount
        )

        AppLogger.d(
            "AIService",
            "【sendmessage】startprocesssendMessagerequest，messagelong: ${message.length}，history: ${chatHistory.size}"
        )

        val maxRetries = 3
        var retryCount = 0
        var lastException: Exception? = null

        val receivedContent = StringBuilder()

        while (retryCount < maxRetries) {
            checkCancellation(context)

            try {
                val currentMessage: String
                val currentHistory: List<Pair<String, String>>

                if (retryCount > 0 && receivedContent.isNotEmpty()) {
                    AppLogger.d(
                        "AIService",
                        "【retry】request，alreadycontentlong: ${receivedContent.length}"
                    )
                    currentMessage =
                        message + "\n\n[SYSTEM NOTE] The previous response was cut off by a network error. You MUST continue from the exact point of interruption. Do not repeat any content. If you were in the middle of a code block or XML tag, complete it. Just output the text that would have come next."
                    val resumeHistory = chatHistory.toMutableList()
                    resumeHistory.add("assistant" to receivedContent.toString())
                    currentHistory = resumeHistory
                } else {
                    currentMessage = message
                    currentHistory = chatHistory
                }


                AppLogger.d(
                    "AIService",
                    "【sendmessage】buildrequest，modelparameters: ${modelParameters.size}，enabledparameters: ${modelParameters.count { it.isEnabled }}"
                )
                val requestBody = createRequestBody(
                    context,
                    currentMessage,
                    currentHistory,
                    modelParameters,
                    enableThinking,
                    stream,
                    availableTools,
                    preserveThinkInHistory
                )
                onTokensUpdated(
                    tokenCacheManager.totalInputTokenCount,
                    tokenCacheManager.cachedInputTokenCount,
                    tokenCacheManager.outputTokenCount
                )
                val request = createRequest(requestBody)
                AppLogger.d(
                    "AIService",
                    "【sendmessage】requestbuilddone，model: $modelName，APIendpoint: $apiEndpoint"
                )

                AppLogger.d("AIService", "【sendmessage】toAIservice...")

                val call = client.newCall(request)
                activeCall = call

                AppLogger.d("AIService", "【sendmessage】currentlytoservice...")

                AppLogger.d("AIService", "【sendmessage】toIOthreadrequest")
                val response = withContext(Dispatchers.IO) { call.execute() }

                activeResponse = response

                try {
                    if (!response.isSuccessful) {
                        val errorBody = response.body?.string() ?: context.getString(R.string.openai_error_no_error_details)
                        AppLogger.e(
                            "AIService",
                            "【sendmessage】APIrequest failed，state: ${response.code}，errorinformation: $errorBody"
                        )
                        if (response.code in 400..499) {
                            throw NonRetriableException(context.getString(R.string.openai_error_api_request_failed_with_status, response.code, errorBody))
                        }
                        throw IOException(context.getString(R.string.openai_error_api_request_failed_with_status, response.code, errorBody))
                    }

                    AppLogger.d(
                        "AIService",
                        "【sendmessage】success(state: ${response.code})，processresponse..."
                    )
                    val responseBody = response.body ?: throw IOException(context.getString(R.string.openai_error_response_empty))

                    // according tostreamparametersprocessresponse
                    if (stream) {
                        withContext(Dispatchers.IO) {
                            AppLogger.d("AIService", "【sendmessage】startstreamresponse")
                            val reader = responseBody.charStream().buffered()
                            processStreamingResponse(
                                reader,
                                StreamEmitter(receivedContent, ::emit, onTokensUpdated),
                                onTokensUpdated,
                                context
                            )
                        }
                    } else {
                        withContext(Dispatchers.IO) {
                            AppLogger.d("AIService", "【sendmessage】startstreamresponse")
                            val responseText = responseBody.string()
                            AppLogger.d("AIService", "tocompleteresponse，long: ${responseText.length}")

                            val emitter = StreamEmitter(receivedContent, ::emit, onTokensUpdated)

                            try {
                                val jsonResponse = JSONObject(responseText)
                                val handledImages = tryHandleOpenAiImageResponse(jsonResponse, emitter, null)

                                if (useResponsesApi) {
                                    val parsed = OpenAIResponsesPayloadAdapter.parseNonStreamingResponse(jsonResponse)

                                    if (!handledImages) {
                                        parsed.textChunks.forEach { textChunk ->
                                            if (textChunk.isNotEmpty()) {
                                                emitter.emitContent(textChunk)
                                            }
                                        }
                                    }

                                    parsed.reasoningChunks.forEach { reasoningChunk ->
                                        if (reasoningChunk.isNotEmpty()) {
                                            emitter.emitThinkContent(reasoningChunk)
                                        }
                                    }

                                    if (parsed.toolCalls.length() > 0 && enableToolCall) {
                                        val xmlToolCalls = convertToolCallsToXml(parsed.toolCalls)
                                        if (xmlToolCalls.isNotEmpty()) {
                                            emitter.emitContent("\n" + xmlToolCalls)
                                            AppLogger.d(
                                                "AIService",
                                                "Tool CallXML (Responsesstream): $xmlToolCalls"
                                            )
                                        }
                                    }
                                } else if (!handledImages) {
                                    val choices = jsonResponse.getJSONArray("choices")

                                    if (choices.length() > 0) {
                                        val choice = choices.getJSONObject(0)
                                        val messageObj = choice.optJSONObject("message")

                                        if (messageObj != null) {
                                            val toolCalls = messageObj.optJSONArray("tool_calls")
                                            if (toolCalls != null && toolCalls.length() > 0 && enableToolCall) {
                                                val xmlToolCalls = convertToolCallsToXml(toolCalls)
                                                if (xmlToolCalls.isNotEmpty()) {
                                                    emitter.emitContent("\n" + xmlToolCalls)
                                                    AppLogger.d(
                                                        "AIService",
                                                        "Tool CallXML (stream): $xmlToolCalls"
                                                    )
                                                }
                                            }

                                            val reasoningContent =
                                                messageObj.optString("reasoning_content", "")
                                            val regularContent = messageObj.optString("content", "")

                                            if (reasoningContent.isNotNullOrEmpty()) {
                                                emitter.emitThinkContent(reasoningContent)
                                            }

                                            if (regularContent.isNotNullOrEmpty()) {
                                                emitter.emitContent(regularContent)
                                            }
                                        }
                                    }
                                }

                                applyUsageToCounters(jsonResponse.optJSONObject("usage"), onTokensUpdated)

                                AppLogger.d("AIService", "【sendmessage】streamresponseprocessdone")
                            } catch (e: Exception) {
                                AppLogger.e("AIService", "【sendmessage】parsestreamresponsefailed", e)
                                throw IOException(context.getString(R.string.openai_error_parse_response_failed, e.message ?: ""), e)
                            }
                        }
                    }

                    activeCall = null
                    activeResponse = null
                    AppLogger.d("AIService", "【sendmessage】responseprocessdone，alreadycleanupreference")
                } finally {
                    response.close()
                    AppLogger.d("AIService", "【sendmessage】offresponse")
                }

                // successprocessbackback
                AppLogger.d(
                    "AIService",
                    "【sendmessage】requestsuccessdone，inputtoken: ${tokenCacheManager.totalInputTokenCount}(cache:${tokenCacheManager.cachedInputTokenCount})，outputtoken: ${tokenCacheManager.outputTokenCount}"
                )
                return@stream
            } catch (e: NonRetriableException) {
                AppLogger.e("AIService", "【sendmessage】notcanretryerror", e)
                throw e // out，notretry
            } catch (e: SocketTimeoutException) {
                lastException = e
                retryCount = handleRetryableError(
                    context, e, retryCount, maxRetries,
                    context.getString(R.string.openai_error_timeout),
                    context.getString(R.string.openai_error_timeout_max_retries, e.message ?: ""),
                    onNonFatalError
                )
            } catch (e: UnknownHostException) {
                lastException = e
                retryCount = handleRetryableError(
                    context, e, retryCount, maxRetries,
                    context.getString(R.string.openai_error_cannot_resolve_host),
                    context.getString(R.string.openai_error_cannot_connect),
                    onNonFatalError
                )
            } catch (e: IOException) {
                lastException = e
                retryCount = handleRetryableError(
                    context, e, retryCount, maxRetries,
                    context.getString(R.string.openai_error_network_interrupted),
                    context.getString(R.string.openai_error_max_retries, e.message ?: ""),
                    onNonFatalError
                )
            } catch (e: Exception) {
                checkCancellation(context, e)
                AppLogger.e("AIService", "【sendmessage】unknownexception，stopretry", e)
                throw IOException(context.getString(R.string.openai_error_response_failed, e.message ?: ""), e)
            }
        }

        lastException?.let { ex ->
            AppLogger.e(
                "AIService",
                "【sendmessage】retryfailed，check，mostlargeretrynext: $maxRetries",
                ex
            )
        } ?: AppLogger.e(
            "AIService",
            "【sendmessage】retryfailed，check，mostlargeretrynext: $maxRetries"
        )
        throw IOException(context.getString(R.string.openai_error_connection_timeout, maxRetries, lastException?.message ?: ""))
    }
}
