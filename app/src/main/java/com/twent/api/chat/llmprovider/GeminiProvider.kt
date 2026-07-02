package com.twent.api.chat.llmprovider

import com.twent.util.AppLogger
import com.twent.data.model.ApiProviderType
import com.twent.data.model.ModelOption
import com.twent.data.model.ModelParameter
import com.twent.data.model.ToolPrompt
import com.twent.data.model.ParameterCategory
import com.twent.util.ChatUtils
import com.twent.util.ChatMarkupRegex
import com.twent.util.StreamingJsonXmlConverter
import com.twent.util.TokenCacheManager
import com.twent.util.exceptions.UserCancellationException
import com.twent.util.stream.Stream
import com.twent.util.stream.StreamCollector
import com.twent.util.stream.stream
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.util.Base64
import com.twent.R
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import com.twent.api.chat.llmprovider.MediaLinkParser

class GeminiProvider(
    private val apiEndpoint: String,
    private val apiKeyProvider: ApiKeyProvider,
    private val modelName: String,
    private val client: OkHttpClient,
    private val customHeaders: Map<String, String> = emptyMap(),
    private val providerType: ApiProviderType = ApiProviderType.GOOGLE,
    private val enableGoogleSearch: Boolean = false,
    private val enableToolCall: Boolean = false // yesnoenableTool Callinterface（，Geminitoolsupport）
) : AIService {
    companion object {
        private const val TAG = "GeminiProvider"
        private const val DEBUG = true // ondebuglog
    }

    // private val client: OkHttpClient = HttpClientFactory.instance

    private val JSON = "application/json".toMediaType()

    private var activeCall: Call? = null
    private var activeResponse: Response? = null
    @Volatile private var isManuallyCancelled = false

    /**
     */
    class NonRetriableException(message: String, cause: Throwable? = null) : IOException(message, cause)

    private val tokenCacheManager = TokenCacheManager()

    private var isInThinkingMode = false

    override val inputTokenCount: Int
        get() = tokenCacheManager.totalInputTokenCount
    override val cachedInputTokenCount: Int
        get() = tokenCacheManager.cachedInputTokenCount
    override val outputTokenCount: Int
        get() = tokenCacheManager.outputTokenCount

    override val providerModel: String
        get() = "${providerType.name}:$modelName"

    override fun cancelStreaming() {
        isManuallyCancelled = true

        activeResponse?.let {
            try {
                it.close()
                AppLogger.d(TAG, "alreadyoffResponsestream")
            } catch (e: Exception) {
                AppLogger.w(TAG, "offResponsewhenoutwrong: ${e.message}")
            }
        }
        activeResponse = null

        // 2. cancel Call
        activeCall?.let {
            if (!it.isCanceled()) {
                it.cancel()
                AppLogger.d(TAG, "cancelledcurrentstream，Callalreadyinterrupt")
            }
        }
        activeCall = null

        AppLogger.d(TAG, "cancelalreadysettings，streamwilli.e.byinterrupt")
    }

    override fun resetTokenCounts() {
        tokenCacheManager.resetTokenCounts()
        isInThinkingMode = false
    }

    override suspend fun calculateInputTokens(
            message: String,
            chatHistory: List<Pair<String, String>>,
            availableTools: List<ToolPrompt>?
    ): Int {
        val toolsJson = buildToolsJson(availableTools)
        return tokenCacheManager.calculateInputTokens(message, chatHistory, toolsJson)
    }

    /**
     */
    private fun buildToolsJson(availableTools: List<ToolPrompt>?): String? {
        if (!enableToolCall || availableTools == null || availableTools.isEmpty()) {
            return if (enableGoogleSearch) {
                JSONArray().apply {
                    put(JSONObject().apply {
                        put("googleSearch", JSONObject())
                    })
                }.toString()
            } else {
                null
            }
        }

        val tools = JSONArray()

        // add Function Calling tool
        val functionDeclarations = buildToolDefinitionsForGemini(availableTools)
        if (functionDeclarations.length() > 0) {
            tools.put(JSONObject().apply {
                put("function_declarations", functionDeclarations)
            })
        }

        // add Google Search grounding tool（ifenable）
        if (enableGoogleSearch) {
            tools.put(JSONObject().apply {
                put("googleSearch", JSONObject())
            })
        }

        return if (tools.length() > 0) tools.toString() else null
    }

    // ==================== Tool Call support ====================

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

    /**
     * @return Pair<textcontent, functionCallobject>
     */
    private fun parseXmlToolCalls(content: String): Pair<String, JSONObject?> {
        if (!enableToolCall) return Pair(content, null)

        val match = ChatMarkupRegex.toolCallPattern.find(content) // Gemini nextonlycantool

        if (match == null) {
            return Pair(content, null)
        }

        val toolName = match.groupValues[1]
        val toolBody = match.groupValues[2]

        // parseparameters
        val args = JSONObject()

        ChatMarkupRegex.toolParamPattern.findAll(toolBody).forEach { paramMatch ->
            val paramName = paramMatch.groupValues[1]
            val paramValue = XmlEscaper.unescape(paramMatch.groupValues[2].trim())
            args.put(paramName, paramValue)
        }

        // buildfunctionCallobject（Geminiformat）
        val functionCall = JSONObject().apply {
            put("name", toolName)
            put("args", args)
        }

        AppLogger.d(TAG, "XML→GeminiFunctionCall: $toolName")

        val textContent = content.replace(match.value, "").trim()

        return Pair(textContent, functionCall)
    }

    /**
     * @return Pair<textcontent, functionResponseobjectlist>
     */
    private fun parseXmlToolResults(content: String): Pair<String, List<JSONObject>?> {
        if (!enableToolCall) return Pair(content, null)

        val matches = ChatMarkupRegex.toolResultWithNameAnyPattern.findAll(content)

        if (!matches.any()) {
            return Pair(content, null)
        }

        val functionResponses = mutableListOf<JSONObject>()
        var textContent = content

        matches.forEach { match ->
            val toolName = match.groupValues[1]
            val fullContent = match.groupValues[2].trim()
            val contentMatch = ChatMarkupRegex.contentTag.find(fullContent)
            val resultContent = if (contentMatch != null) {
                contentMatch.groupValues[1].trim()
            } else {
                fullContent
            }

            // buildfunctionResponseobject（Geminiformat）
            val functionResponse = JSONObject().apply {
                put("name", toolName)
                put("response", JSONObject().apply {
                    put("result", resultContent)
                })
            }

            functionResponses.add(functionResponse)
            AppLogger.d(TAG, "parseGemini functionResponse: $toolName, content length=${resultContent.length}")

            textContent = textContent.replace(match.value, "").trim()
        }

        return Pair(textContent, functionResponses)
    }

    /**
     */
    private fun buildToolDefinitionsForGemini(toolPrompts: List<ToolPrompt>): JSONArray {
        val functionDeclarations = JSONArray()

        for (tool in toolPrompts) {
            functionDeclarations.put(JSONObject().apply {
                put("name", tool.name)
                val fullDescription = if (tool.details.isNotEmpty()) {
                    "${tool.description}\n${tool.details}"
                } else {
                    tool.description
                }
                put("description", fullDescription)

                val parametersSchema = buildSchemaFromStructured(tool.parametersStructured ?: emptyList())
                put("parameters", parametersSchema)
            })
        }

        return functionDeclarations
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
     */
    private fun buildPartsArray(text: String): JSONArray {
        val partsArray = JSONArray()

        val hasImages = MediaLinkParser.hasImageLinks(text)
        val hasMedia = MediaLinkParser.hasMediaLinks(text)

        if (hasImages || hasMedia) {
            val imageLinks = if (hasImages) MediaLinkParser.extractImageLinks(text) else emptyList()
            val mediaLinks = if (hasMedia) MediaLinkParser.extractMediaLinks(text) else emptyList()

            var textWithoutLinks = text
            if (hasImages) {
                textWithoutLinks = MediaLinkParser.removeImageLinks(textWithoutLinks)
            }
            if (hasMedia) {
                textWithoutLinks = MediaLinkParser.removeMediaLinks(textWithoutLinks)
            }
            textWithoutLinks = textWithoutLinks.trim()

            mediaLinks.forEach { link ->
                partsArray.put(JSONObject().apply {
                    put("inline_data", JSONObject().apply {
                        put("mime_type", link.mimeType)
                        put("data", link.base64Data)
                    })
                })
            }

            // addimage
            imageLinks.forEach { link ->
                partsArray.put(JSONObject().apply {
                    put("inline_data", JSONObject().apply {
                        put("mime_type", link.mimeType)
                        put("data", link.base64Data)
                    })
                })
            }

            if (textWithoutLinks.isNotEmpty()) {
                partsArray.put(JSONObject().apply {
                    put("text", textWithoutLinks)
                })
            }
        } else {
            partsArray.put(JSONObject().apply {
                put("text", text)
            })
        }

        return partsArray
    }

    private fun buildContentsAndCountTokens(
            message: String,
            chatHistory: List<Pair<String, String>>,
            toolsJson: String? = null,
            preserveThinkInHistory: Boolean = false
    ): Pair<Pair<JSONArray, JSONObject?>, Int> {
        val contentsArray = JSONArray()
        var systemInstruction: JSONObject? = null

        val tokenCount = tokenCacheManager.calculateInputTokens(message, chatHistory, toolsJson)

        val isMessageInHistory = chatHistory.isNotEmpty() && chatHistory.last().second == message

        val effectiveHistory = if (isMessageInHistory) {
            chatHistory
        } else {
            chatHistory + ("user" to message)
        }

        val standardizedHistory = ChatUtils.mapChatHistoryToStandardRoles(effectiveHistory, extractThinking = preserveThinkInHistory)

        // Find and process system message first
        val systemMessage = standardizedHistory.find { it.first == "system" }
        if (systemMessage != null) {
            val systemContent = systemMessage.second
            logDebug("nowsystemmessage: ${systemContent.take(50)}...")

            systemInstruction = JSONObject().apply {
                put("parts", JSONArray().apply {
                    put(JSONObject().apply { put("text", systemContent) })
                })
            }
        }

        // Process the rest of the history
        val historyWithoutSystem = standardizedHistory.filter { it.first != "system" }
        val mergedHistory = mutableListOf<Pair<String, String>>()
        for ((role, content) in historyWithoutSystem) {
            if (mergedHistory.isNotEmpty() && mergedHistory.last().first == role) {
                val lastMessage = mergedHistory.last()
                mergedHistory[mergedHistory.size - 1] =
                    Pair(role, lastMessage.second + "\n" + content)
                logDebug("merge $role message")
            } else {
                mergedHistory.add(Pair(role, content))
            }
        }

        for ((role, content) in mergedHistory) {
            val geminiRole = if (role == "assistant") "model" else role

            if (enableToolCall) {
                if (role == "assistant") {
                    val (textContent, functionCall) = parseXmlToolCalls(content)

                    val partsArray = JSONArray()
                    if (textContent.isNotEmpty()) {
                        val messageParts = buildPartsArray(textContent)
                        for (i in 0 until messageParts.length()) {
                            partsArray.put(messageParts.getJSONObject(i))
                        }
                    }
                    if (functionCall != null) {
                        partsArray.put(JSONObject().apply {
                            put("functionCall", functionCall)
                        })
                        logDebug("historyXML→GeminiFunctionCall: ${functionCall.optString("name")}")
                    }

                    val contentObject = JSONObject().apply {
                        put("role", geminiRole)
                        put("parts", partsArray)
                    }
                    contentsArray.put(contentObject)
                } else if (role == "user") {
                    val (textContent, functionResponses) = parseXmlToolResults(content)

                    val partsArray = JSONArray()
                    if (functionResponses != null && functionResponses.isNotEmpty()) {
                        functionResponses.forEach { functionResponse ->
                            partsArray.put(JSONObject().apply {
                                put("functionResponse", functionResponse)
                            })
                            logDebug("historyXML→GeminiFunctionResponse: ${functionResponse.optString("name")}")
                        }
                    }
                    if (textContent.isNotEmpty()) {
                        val messageParts = buildPartsArray(textContent)
                        for (i in 0 until messageParts.length()) {
                            partsArray.put(messageParts.getJSONObject(i))
                        }
                    }

                    if (partsArray.length() == 0) {
                        partsArray.put(JSONObject().apply {
                            put("text", content)
                        })
                    }

                    val contentObject = JSONObject().apply {
                        put("role", geminiRole)
                        put("parts", partsArray)
                    }
                    contentsArray.put(contentObject)
                } else {
                    val contentObject = JSONObject().apply {
                        put("role", geminiRole)
                        put("parts", buildPartsArray(content))
                    }
                    contentsArray.put(contentObject)
                }
            } else {
                val contentObject = JSONObject().apply {
                    put("role", geminiRole)
                    put("parts", buildPartsArray(content))
                }
                contentsArray.put(contentObject)
            }
        }

        return Pair(Pair(contentsArray, systemInstruction), tokenCount)
    }

    private fun logLargeString(tag: String, message: String, prefix: String = "") {
        val maxLogSize = 3000

        if (message.length > maxLogSize) {
            val chunkCount = message.length / maxLogSize + 1

            for (i in 0 until chunkCount) {
                val start = i * maxLogSize
                val end = minOf((i + 1) * maxLogSize, message.length)
                val chunkMessage = message.substring(start, end)

                AppLogger.d(tag, "$prefix Part ${i+1}/$chunkCount: $chunkMessage")
            }
        } else {
            AppLogger.d(tag, "$prefix$message")
        }
    }

    private fun sanitizeImageDataForLogging(json: JSONObject): JSONObject {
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

            val maybeMimeType = obj.optString("mime_type", obj.optString("mimeType", ""))
            if (maybeMimeType.startsWith("image/", ignoreCase = true) && obj.has("data")) {
                val dataValue = obj.opt("data")
                if (dataValue is String) {
                    obj.put("data", "[image base64 omitted, length=${dataValue.length}]")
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
                        }
                    }
                }
            }
        }

        sanitizeObject(json)
        return json
    }

     private fun getOutputImagesDir(): File {
         val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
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
             logError("saveoutputimagefailed", e)
             null
         }
     }

    private fun logDebug(message: String) {
        if (DEBUG) {
            AppLogger.d(TAG, message)
        }
    }

    private fun logError(message: String, throwable: Throwable? = null) {
        if (throwable != null) {
            AppLogger.e(TAG, message, throwable)
        } else {
            AppLogger.e(TAG, message)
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
        val requestId = System.currentTimeMillis().toString()
        tokenCacheManager.addOutputTokens(-tokenCacheManager.outputTokenCount)
        isInThinkingMode = false

        onTokensUpdated(
                tokenCacheManager.totalInputTokenCount,
                tokenCacheManager.cachedInputTokenCount,
                tokenCacheManager.outputTokenCount
        )

        AppLogger.d(TAG, "sendmessagetoGemini API, model: $modelName")

        val maxRetries = 3
        var retryCount = 0
        var lastException: Exception? = null

        val receivedContent = StringBuilder()

        val streamCollector = this

        val emitConnectionStatus: (String) -> Unit = { status ->
            logDebug("state: $status")
        }

        emitConnectionStatus(context.getString(R.string.gemini_connecting))

        while (retryCount < maxRetries) {
            if (isManuallyCancelled) {
                logError("requestbyusercancel，stopretry。")
                throw UserCancellationException(context.getString(R.string.gemini_error_request_cancelled))
            }

            try {
                val currentMessage: String
                val currentHistory: List<Pair<String, String>>

                if (retryCount > 0 && receivedContent.isNotEmpty()) {
                    AppLogger.d(TAG, "【Gemini retry】request，alreadycontentlong: ${receivedContent.length}")
                    currentMessage = message + "\n\n[SYSTEM NOTE] The previous response was cut off by a network error. You MUST continue from the exact point of interruption. Do not repeat any content. If you were in the middle of a code block or XML tag, complete it. Just output the text that would have come next."
                    val resumeHistory = chatHistory.toMutableList()
                    resumeHistory.add("model" to receivedContent.toString()) // Gemini uses 'model' role for assistant
                    currentHistory = resumeHistory
                } else {
                    currentMessage = message
                    currentHistory = chatHistory
                }

                val requestBody = createRequestBody(context, currentMessage, currentHistory, modelParameters, enableThinking, availableTools, preserveThinkInHistory)
                onTokensUpdated(
                        tokenCacheManager.totalInputTokenCount,
                        tokenCacheManager.cachedInputTokenCount,
                        tokenCacheManager.outputTokenCount
                )
                val request = createRequest(context, requestBody, stream, requestId) // according tostreamparametersusingstreamalsoyesstream

                val call = client.newCall(request)
                activeCall = call

                emitConnectionStatus(context.getString(R.string.gemini_connecting))

                val startTime = System.currentTimeMillis()
                withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val response = call.execute()
                    activeResponse = response
                    try {
                        val duration = System.currentTimeMillis() - startTime
                        AppLogger.d(TAG, "tostartresponse, when: ${duration}ms, state: ${response.code}")

                        emitConnectionStatus(context.getString(R.string.gemini_connected_success))

                        if (!response.isSuccessful) {
                            val errorBody = response.body?.string() ?: context.getString(R.string.gemini_error_no_error_details)
                            logError("APIrequest failed: ${response.code}, $errorBody")
                            if (response.code in 400..499) {
                                throw NonRetriableException(context.getString(R.string.gemini_error_api_request_failed, response.code, errorBody))
                            }
                            throw IOException(context.getString(R.string.gemini_error_api_request_failed, response.code, errorBody))
                        }

                        // according tostreamparametersprocessresponse
                        if (stream) {
                            processStreamingResponse(context, response, streamCollector, requestId, onTokensUpdated, receivedContent)
                        } else {
                            processNonStreamingResponse(context, response, streamCollector, requestId, onTokensUpdated, receivedContent)
                        }
                    } finally {
                        response.close()
                        AppLogger.d(TAG, "offresponse")
                    }
                }

                activeCall = null
                activeResponse = null
                return@stream
            } catch (e: NonRetriableException) {
                logError("notcanretryerror", e)
                throw e // out，notretry
            } catch (e: SocketTimeoutException) {
                if (isManuallyCancelled) {
                    logError("requestbyusercancel，stopretry。")
                    throw UserCancellationException(context.getString(R.string.gemini_error_request_cancelled), e)
                }
                lastException = e
                retryCount++
                if (retryCount >= maxRetries) {
                    logError("timeouttomostlargeretrynext", e)
                    throw IOException(context.getString(R.string.gemini_error_timeout_max_retries, e.message ?: ""))
                }
                logError("timeout，retry $retryCount/$maxRetries", e)
                onNonFatalError(context.getString(R.string.gemini_network_timeout_retry, retryCount))
                delay(1000L * (1 shl (retryCount - 1)))
            } catch (e: UnknownHostException) {
                if (isManuallyCancelled) {
                    logError("requestbyusercancel，stopretry。")
                    throw UserCancellationException(context.getString(R.string.gemini_error_request_cancelled), e)
                }
                lastException = e
                retryCount++
                if (retryCount >= maxRetries) {
                    logError("noneparsetomostlargeretrynext", e)
                    throw IOException(context.getString(R.string.gemini_error_cannot_connect))
                }
                logError("noneparse，retry $retryCount/$maxRetries", e)
                onNonFatalError(context.getString(R.string.gemini_network_unstable_retry, retryCount))
                delay(1000L * (1 shl (retryCount - 1)))
            } catch (e: IOException) {
                if (isManuallyCancelled) {
                    logError("requestbyusercancel，stopretry。")
                    throw UserCancellationException(context.getString(R.string.gemini_error_request_cancelled), e)
                }
                lastException = e
                retryCount++
                if (retryCount >= maxRetries) {
                    logError("tomostlargeretrynextbackfailed", e)
                    throw IOException(context.getString(R.string.gemini_error_max_retries, e.message ?: ""))
                }
                logError("IOexception，retry $retryCount/$maxRetries", e)
                onNonFatalError(context.getString(R.string.gemini_network_interrupted_retry, retryCount))
                delay(1000L * (1 shl (retryCount - 1)))
            } catch (e: Exception) {
                if (isManuallyCancelled) {
                    logError("requestbyusercancel，stopretry。")
                    throw UserCancellationException(context.getString(R.string.gemini_error_request_cancelled), e)
                }
                lastException = e
                logError("sendmessagewhenunknownexception，notintoretry", e)
                throw IOException(context.getString(R.string.gemini_error_response_failed, e.message ?: ""), e)
            }
        }

        logError("retry${maxRetries}nextbackfailed", lastException)
        throw IOException(context.getString(R.string.gemini_error_connection_timeout, maxRetries, lastException?.message ?: ""))
    }

    private fun createRequestBody(
            context: Context,
            message: String,
            chatHistory: List<Pair<String, String>>,
            modelParameters: List<ModelParameter<*>>,
            enableThinking: Boolean,
            availableTools: List<ToolPrompt>? = null,
            preserveThinkInHistory: Boolean = false
    ): RequestBody {
        val json = JSONObject()

        val tools = JSONArray()

        if (enableToolCall && availableTools != null && availableTools.isNotEmpty()) {
            val functionDeclarations = buildToolDefinitionsForGemini(availableTools)
            if (functionDeclarations.length() > 0) {
                tools.put(JSONObject().apply {
                    put("function_declarations", functionDeclarations)
                })
                logDebug("alreadyadd ${functionDeclarations.length()}  Function Declarations")
            }
        }

        // add Google Search grounding tool（ifenable）
        if (enableGoogleSearch) {
            tools.put(JSONObject().apply {
                put("googleSearch", JSONObject())
            })
            logDebug("enabled Google Search Grounding")
        }

        val toolsJson = if (tools.length() > 0) {
            json.put("tools", tools)
            tools.toString()
        } else {
            null
        }

        val (contentsResult, _) = buildContentsAndCountTokens(message, chatHistory, toolsJson, preserveThinkInHistory)
        val (contentsArray, systemInstruction) = contentsResult

        if (systemInstruction != null) {
            json.put("systemInstruction", systemInstruction)
        }
        json.put("contents", contentsArray)

        val generationConfig = JSONObject()

        if (enableThinking) {
            val thinkingConfig = JSONObject()
            thinkingConfig.put("includeThoughts", true)
            generationConfig.put("thinkingConfig", thinkingConfig)
            logDebug("alreadyforGeminimodelenable“mode”。")
        }

        // addmodelparameters
        for (param in modelParameters) {
            if (param.isEnabled) {
                when (param.apiName) {
                    "temperature" ->
                            generationConfig.put(
                                    "temperature",
                                    (param.currentValue as Number).toFloat()
                            )
                    "top_p" ->
                            generationConfig.put("topP", (param.currentValue as Number).toFloat())
                    "top_k" -> generationConfig.put("topK", (param.currentValue as Number).toInt())
                    "max_tokens" ->
                            generationConfig.put(
                                    "maxOutputTokens",
                                    (param.currentValue as Number).toInt()
                            )
                    else -> {
                        when (param.valueType) {
                            com.twent.data.model.ParameterValueType.OBJECT -> {
                                val raw = param.currentValue.toString().trim()
                                val parsed: Any? = try {
                                    when {
                                        raw.startsWith("{") -> JSONObject(raw)
                                        raw.startsWith("[") -> JSONArray(raw)
                                        else -> null
                                    }
                                } catch (e: Exception) {
                                    logError("Gemini OBJECTparametersparsefailed: ${param.apiName}", e)
                                    null
                                }
                                if (param.category == ParameterCategory.OTHER) {
                                    if (parsed != null) {
                                        json.put(param.apiName, parsed)
                                    } else {
                                        json.put(param.apiName, raw)
                                    }
                                } else {
                                    if (parsed != null) {
                                        generationConfig.put(param.apiName, parsed)
                                    } else {
                                        generationConfig.put(param.apiName, raw)
                                    }
                                }
                            }
                            else -> generationConfig.put(param.apiName, param.currentValue)
                        }
                    }
                }
            }
        }

        json.put("generationConfig", generationConfig)

        val jsonString = json.toString()
        val logJson = JSONObject(jsonString)
        if (logJson.has("tools")) {
            val toolsArray = logJson.getJSONArray("tools")
            logJson.put("tools", "[${toolsArray.length()} tools omitted for brevity]")
        }
        sanitizeImageDataForLogging(logJson)
        logLargeString(TAG, logJson.toString(4), context.getString(R.string.gemini_request_body_json))

        return jsonString.toRequestBody(JSON)
    }

    /** createHTTPrequest */
    private suspend fun createRequest(
            context: Context,
            requestBody: RequestBody,
            isStreaming: Boolean,
            requestId: String
    ): Request {
        // confirmrequestURL
        val baseUrl = determineBaseUrl(apiEndpoint)
        val method = if (isStreaming) "streamGenerateContent" else "generateContent"
        val requestUrl = "$baseUrl/v1beta/models/$modelName:$method"

        AppLogger.d(TAG, "requestURL: $requestUrl")

        // createRequest Builder
        val builder = Request.Builder()

        customHeaders.forEach { (key, value) ->
            builder.addHeader(key, value)
        }

        // addAPIkey
        val currentApiKey = apiKeyProvider.getApiKey()
        val finalUrl =
                if (requestUrl.contains("?")) {
                    "$requestUrl&key=$currentApiKey"
                } else {
                    "$requestUrl?key=$currentApiKey"
                }

        val request = builder.url(finalUrl)
                .post(requestBody)
                .addHeader("Content-Type", "application/json")
                .build()

        logLargeString(TAG, context.getString(R.string.gemini_request_headers, request.headers.toString()))
        return request
    }

    private fun determineBaseUrl(endpoint: String): String {
        return try {
            val url = URL(endpoint)
            val port = if (url.port != -1) ":${url.port}" else ""
            "${url.protocol}://${url.host}${port}"
        } catch (e: Exception) {
            logError("parseAPIendpointfailed", e)
            "https://generativelanguage.googleapis.com"
        }
    }

    private suspend fun processStreamingResponse(
            context: Context,
            response: Response,
            streamCollector: StreamCollector<String>,
            requestId: String,
            onTokensUpdated: suspend (input: Int, cachedInput: Int, output: Int) -> Unit,
            receivedContent: StringBuilder
    ) {
        AppLogger.d(TAG, "startprocessresponsestream")
        val responseBody = response.body ?: throw IOException(context.getString(R.string.gemini_response_empty))
        val reader = responseBody.charStream().buffered()

        var lineCount = 0
        var dataCount = 0
        var jsonCount = 0
        var contentCount = 0

        val completeJsonBuilder = StringBuilder()
        var isCollectingJson = false
        var jsonDepth = 0
        var jsonStartSymbol = ' ' // JSONyeswith { alsoyes [ start

        try {
            reader.useLines { lines ->
                lines.forEach { line ->
                    lineCount++
                    // checkyesnocancelled
                    if (activeCall?.isCanceled() == true) {
                        return@forEach
                    }

                    // processSSEdata
                    if (line.startsWith("data: ")) {
                        val data = line.substring(6).trim()
                        dataCount++

                        if (data == "[DONE]") {
                            logDebug("tostreamendend [DONE]")
                            return@forEach
                        }

                        try {
                            val json = JSONObject(data)
                            jsonCount++

                            val content = extractContentFromJson(context, json, requestId, onTokensUpdated)
                            if (content.isNotEmpty()) {
                                contentCount++
                                logDebug("SSEcontent，long: ${content.length}")
                                receivedContent.append(content)

                                streamCollector.emit(content)
                            }
                        } catch (e: Exception) {
                            logError("parseSSEresponsedatafailed: ${e.message}", e)
                        }
                    } else if (line.trim().isNotEmpty()) {
                        val trimmedLine = line.trim()

                        if (!isCollectingJson &&
                                        (trimmedLine.startsWith("{") || trimmedLine.startsWith("["))
                        ) {
                            isCollectingJson = true
                            jsonDepth = 0
                            completeJsonBuilder.clear()
                            jsonStartSymbol = trimmedLine[0]
                            logDebug("startJSON，startstart: $jsonStartSymbol")
                        }

                        if (isCollectingJson) {
                            completeJsonBuilder.append(trimmedLine)

                            for (char in trimmedLine) {
                                if (char == '{' || char == '[') jsonDepth++
                                if (char == '}' || char == ']') jsonDepth--
                            }

                            val possibleComplete = completeJsonBuilder.toString()
                            try {
                                if (jsonDepth == 0) {
                                    logDebug("parsecompleteJSON: ${possibleComplete.take(50)}...")
                                    val jsonContent =
                                            if (jsonStartSymbol == '[') {
                                                JSONArray(possibleComplete)
                                            } else {
                                                JSONObject(possibleComplete)
                                            }

                                    // parsesuccess，processcontent
                                    logDebug("successparsecompleteJSON，long: ${possibleComplete.length}")

                                    when (jsonContent) {
                                        is JSONArray -> {
                                            // processJSONarray
                                            for (i in 0 until jsonContent.length()) {
                                                val jsonObject = jsonContent.optJSONObject(i)
                                                if (jsonObject != null) {
                                                    jsonCount++
                                                    val content =
                                                            extractContentFromJson(
                                                                    context,
                                                                    jsonObject,
                                                                    requestId,
                                                                    onTokensUpdated
                                                            )
                                                    if (content.isNotEmpty()) {
                                                        contentCount++
                                                        logDebug(
                                                                "fromJSONarray[$i]content，long: ${content.length}"
                                                        )
                                                        receivedContent.append(content)

                                                        streamCollector.emit(content)
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    isCollectingJson = false
                                    completeJsonBuilder.clear()
                                }
                            } catch (e: Exception) {
                                if (jsonDepth > 0) {
                                    logDebug("continueJSON，currentdeep: $jsonDepth")
                                } else {
                                    logError("JSONparsefailed: ${e.message}", e)
                                    isCollectingJson = false
                                    completeJsonBuilder.clear()
                                }
                            }
                        }
                    }
                }
            }

            AppLogger.d(TAG, "responseprocessdone: ${lineCount}, ${jsonCount}JSONblock, ${contentCount}contentblock")

            if (isCollectingJson && completeJsonBuilder.isNotEmpty()) {
                try {
                    val finalJson = completeJsonBuilder.toString()
                    AppLogger.d(TAG, "processfinalJSON，long: ${finalJson.length}")

                    val jsonContent =
                            if (jsonStartSymbol == '[') {
                                JSONArray(finalJson)
                            } else {
                                JSONObject(finalJson)
                            }
                    // processcontent
                    when (jsonContent) {
                        is JSONArray -> {
                            for (i in 0 until jsonContent.length()) {
                                val jsonObject = jsonContent.optJSONObject(i) ?: continue
                                jsonCount++
                                val content = extractContentFromJson(context, jsonObject, requestId, onTokensUpdated)
                                if (content.isNotEmpty()) {
                                    contentCount++
                                    logDebug("fromfinalJSONarray[$i]content，long: ${content.length}")
                                    receivedContent.append(content)
                                    streamCollector.emit(content)
                                }
                            }
                        }
                        is JSONObject -> {
                            jsonCount++
                            val content = extractContentFromJson(context, jsonContent, requestId, onTokensUpdated)
                            if (content.isNotEmpty()) {
                                contentCount++
                                logDebug("fromfinalJSONobjectcontent，long: ${content.length}")
                                receivedContent.append(content)
                                streamCollector.emit(content)
                            }
                        }
                    }
                } catch (e: Exception) {
                    logError("parsefinalJSONfailed: ${e.message}", e)
                }
            }

            if (isInThinkingMode) {
                logDebug("streamendendwheninmode，addendendtag")
                streamCollector.emit("</think>")
                isInThinkingMode = false
            }

            if (contentCount == 0) {
                logDebug("nottocontent，sendnull")
                streamCollector.emit(" ")
            }
        } catch (e: Exception) {
            logError("processresponsewhenexception: ${e.message}", e)
            throw e
        } finally {
            activeCall = null
        }
    }

    private suspend fun processNonStreamingResponse(
            context: Context,
            response: Response,
            streamCollector: StreamCollector<String>,
            requestId: String,
            onTokensUpdated: suspend (input: Int, cachedInput: Int, output: Int) -> Unit,
            receivedContent: StringBuilder
    ) {
        AppLogger.d(TAG, "startprocessstreamresponse")
        val responseBody = response.body ?: throw IOException(context.getString(R.string.gemini_response_empty))

        try {
            val responseText = responseBody.string()
            logDebug("tocompleteresponse，long: ${responseText.length}")

            // parseJSONresponse
            val json = JSONObject(responseText)

            val content = extractContentFromJson(context, json, requestId, onTokensUpdated)

            if (content.isNotEmpty()) {
                receivedContent.append(content)

                streamCollector.emit(content)

                logDebug("streamresponseprocessdone，long: ${content.length}")
            } else {
                logDebug("nottocontent，sendnull")
                streamCollector.emit(" ")
            }

            if (isInThinkingMode) {
                logDebug("streamresponseendendwheninmode，addendendtag")
                streamCollector.emit("</think>")
                isInThinkingMode = false
            }
        } catch (e: Exception) {
            logError("processstreamresponsewhenexception: ${e.message}", e)
            throw e
        } finally {
            activeCall = null
        }
    }

    private suspend fun extractContentFromJson(
        context: Context,
        json: JSONObject,
        requestId: String,
        onTokensUpdated: suspend (input: Int, cachedInput: Int, output: Int) -> Unit
    ): String {
        val contentBuilder = StringBuilder()
        val searchSourcesBuilder = StringBuilder()

        try {
            if (json.has("error")) {
                val error = json.getJSONObject("error")
                val errorMsg = error.optString("message", context.getString(R.string.gemini_unknown_error))
                logError("APIbackerror: $errorMsg")
                return "" // errorwhenbacknullstring
            }

            val candidates = json.optJSONArray("candidates")
            if (candidates == null || candidates.length() == 0) {
                logDebug("nottooptions")
                return ""
            }

            val candidate = candidates.getJSONObject(0)

            if (enableGoogleSearch) {
                val groundingMetadata = candidate.optJSONObject("groundingMetadata")
                if (groundingMetadata != null) {
                    val webSearchQueries = groundingMetadata.optJSONArray("webSearchQueries")
                    if (webSearchQueries != null && webSearchQueries.length() > 0) {
                        searchSourcesBuilder.append("\n<search>\n\n")
                        searchSourcesBuilder.append(context.getString(R.string.gemini_search_sources_title))

                        for (i in 0 until webSearchQueries.length()) {
                            val query = webSearchQueries.optString(i)
                            searchSourcesBuilder.append(context.getString(R.string.gemini_search_query, query))
                            logDebug(" [$i]: $query")
                        }

                        val groundingSupports = groundingMetadata.optJSONArray("groundingSupports")
                        if (groundingSupports != null && groundingSupports.length() > 0) {
                            searchSourcesBuilder.append(context.getString(R.string.gemini_reference_sources_title))

                            for (i in 0 until groundingSupports.length()) {
                                val support = groundingSupports.getJSONObject(i)
                                val segment = support.optJSONObject("segment")
                                val groundingChunkIndices = support.optJSONArray("groundingChunkIndices")

                                if (groundingChunkIndices != null) {
                                    for (j in 0 until groundingChunkIndices.length()) {
                                        val chunkIndex = groundingChunkIndices.getInt(j)
                                        val retrievalMetadata = groundingMetadata.optJSONObject("retrievalMetadata")
                                        if (retrievalMetadata != null) {
                                            val webDynamicRetrievalScore = retrievalMetadata.optDouble("webDynamicRetrievalScore", -1.0)
                                            if (webDynamicRetrievalScore > 0) {
                                                logDebug("dynamic: $webDynamicRetrievalScore")
                                            }
                                        }
                                    }
                                }
                            }

                            val groundingChunks = groundingMetadata.optJSONArray("groundingChunks")
                            if (groundingChunks != null && groundingChunks.length() > 0) {
                                for (i in 0 until groundingChunks.length()) {
                                    val chunk = groundingChunks.getJSONObject(i)
                                    val web = chunk.optJSONObject("web")
                                    if (web != null) {
                                        val uri = web.optString("uri", "")
                                        val title = web.optString("title", "")
                                        if (uri.isNotEmpty()) {
                                            if (title.isNotEmpty()) {
                                                searchSourcesBuilder.append("${i + 1}. [${title}](${uri})\n")
                                            } else {
                                                searchSourcesBuilder.append("${i + 1}. <${uri}>\n")
                                            }
                                            logDebug(" [$i]: $title - $uri")
                                        }
                                    }
                                }
                            }
                        }

                        searchSourcesBuilder.append("\n</search>\n\n")
                    }
                }
            }

            // checkfinish_reason
            val finishReason = candidate.optString("finishReason", "")
            if (finishReason.isNotEmpty() && finishReason != "STOP") {
                logDebug("todonebecause: $finishReason")
            }

            val content = candidate.optJSONObject("content")
            if (content == null) {
                logDebug("nottocontentobject")
                return ""
            }

            val parts = content.optJSONArray("parts")
            if (parts == null || parts.length() == 0) {
                logDebug("nottopartsarrayorfornull")
                return ""
            }

            for (i in 0 until parts.length()) {
                val part = parts.getJSONObject(i)
                val text = part.optString("text", "")
                val isThought = part.optBoolean("thought", false)
                val functionCall = part.optJSONObject("functionCall")

                 val inlineData = part.optJSONObject("inline_data") ?: part.optJSONObject("inlineData")
                 if (inlineData != null) {
                     val mimeType = inlineData.optString("mime_type", inlineData.optString("mimeType", ""))
                     val b64 = inlineData.optString("data", "")
                     if (mimeType.startsWith("image/", ignoreCase = true) && b64.isNotEmpty()) {
                         if (isInThinkingMode) {
                             contentBuilder.append("</think>")
                             isInThinkingMode = false
                         }
                         val bytes = try {
                             Base64.decode(b64, Base64.DEFAULT)
                         } catch (_: Exception) {
                             null
                         }
                         if (bytes != null && bytes.isNotEmpty()) {
                             val uri = writeOutputImage(bytes, mimeType, "gemini_image_$i")
                             if (uri != null) {
                                 contentBuilder.append("\n![gemini_image_$i](${uri})\n")
                             }
                         }
                         continue
                     }
                 }

                if (functionCall != null && enableToolCall) {
                    val toolName = functionCall.optString("name", "")
                    if (toolName.isNotEmpty()) {
                        if (isInThinkingMode) {
                            contentBuilder.append("</think>")
                            isInThinkingMode = false
                            logDebug("totool，frontendendmode")
                        }

                        // outputtoolstarttag
                        contentBuilder.append("\n<tool name=\"$toolName\">")

                        val args = functionCall.optJSONObject("args")
                        if (args != null) {
                            val converter = StreamingJsonXmlConverter()
                            val argsJson = args.toString()
                            val events = converter.feed(argsJson)
                            events.forEach { event ->
                                when (event) {
                                    is StreamingJsonXmlConverter.Event.Tag -> contentBuilder.append(event.text)
                                    is StreamingJsonXmlConverter.Event.Content -> contentBuilder.append(event.text)
                                }
                            }
                            val flushEvents = converter.flush()
                            flushEvents.forEach { event ->
                                when (event) {
                                    is StreamingJsonXmlConverter.Event.Tag -> contentBuilder.append(event.text)
                                    is StreamingJsonXmlConverter.Event.Content -> contentBuilder.append(event.text)
                                }
                            }
                        }

                        contentBuilder.append("\n</tool>\n")
                        logDebug("Gemini FunctionCallstreamXML: $toolName")
                    }
                }

                if (text.isNotEmpty()) {
                    if (isThought && !isInThinkingMode) {
                        contentBuilder.append("<think>")
                        isInThinkingMode = true
                        logDebug("startmode")
                    } else if (!isThought && isInThinkingMode) {
                        contentBuilder.append("</think>")
                        isInThinkingMode = false
                        logDebug("endendmode")
                    }

                    // addtextcontent
                    contentBuilder.append(text)

                    if (isThought) {
                        logDebug("content，long=${text.length}")
                    } else {
                        logDebug("text，long=${text.length}")
                    }

                    val tokens = ChatUtils.estimateTokenCount(text)
                    tokenCacheManager.addOutputTokens(tokens)
                    onTokensUpdated(
                            tokenCacheManager.totalInputTokenCount,
                            tokenCacheManager.cachedInputTokenCount,
                            tokenCacheManager.outputTokenCount
                    )
                }
            }

            val usageMetadata = json.optJSONObject("usageMetadata")
            if (usageMetadata != null) {
                val promptTokenCount = usageMetadata.optInt("promptTokenCount", 0)
                val cachedContentTokenCount = usageMetadata.optInt("cachedContentTokenCount", 0)
                val candidatesTokenCount = usageMetadata.optInt("candidatesTokenCount", 0)

                if (promptTokenCount > 0) {
                    val actualInputTokens = promptTokenCount - cachedContentTokenCount
                    tokenCacheManager.updateActualTokens(actualInputTokens, cachedContentTokenCount)

                    logDebug("APIactuallyTokenusing: input=$actualInputTokens, cache=$cachedContentTokenCount, output=$candidatesTokenCount")

                    onTokensUpdated(
                        promptTokenCount,
                        cachedContentTokenCount,
                        candidatesTokenCount
                    )
                }
            }

            val finalContent = if (searchSourcesBuilder.isNotEmpty()) {
                searchSourcesBuilder.toString() + contentBuilder.toString()
            } else {
                contentBuilder.toString()
            }

            return finalContent
        } catch (e: Exception) {
            logError("contentwhenerror: ${e.message}", e)
            return ""
        }
    }

    /** getmodellist */
    override suspend fun getModelsList(context: Context): Result<List<ModelOption>> {
        return ModelListFetcher.getModelsList(
            context = context,
            apiKey = apiKeyProvider.getApiKey(),
            apiEndpoint = apiEndpoint,
            apiProviderType = ApiProviderType.GOOGLE
        )
    }

    override suspend fun testConnection(context: Context): Result<String> {
        return try {
            val testHistory = listOf("system" to "You are a helpful assistant.")
            val stream = sendMessage(context, "Hi", testHistory, emptyList(), false, false, null, onTokensUpdated = { _, _, _ -> }, onNonFatalError = {})

            var hasReceivedData = false
            stream.collect {
                hasReceivedData = true
            }

            Result.success(context.getString(R.string.gemini_connection_success))
        } catch (e: Exception) {
            logError("testfailed", e)
            Result.failure(IOException(context.getString(R.string.gemini_connection_test_failed, e.message ?: ""), e))
        }
    }
}
