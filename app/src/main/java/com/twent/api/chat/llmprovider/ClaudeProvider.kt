package com.twent.api.chat.llmprovider

import android.content.Context
import com.twent.util.AppLogger
import com.twent.R
import com.twent.data.model.ApiProviderType
import com.twent.data.model.ModelOption
import com.twent.data.model.ModelParameter
import com.twent.data.model.ToolPrompt
import com.twent.api.chat.llmprovider.EndpointCompleter
import com.twent.util.ChatUtils
import com.twent.util.StreamingJsonXmlConverter
import com.twent.util.ChatMarkupRegex
import com.twent.util.TokenCacheManager
import com.twent.util.exceptions.UserCancellationException
import com.twent.util.stream.SharedStream
import com.twent.util.stream.Stream
import com.twent.util.stream.StreamCollector
import com.twent.util.stream.stream
import com.twent.api.chat.llmprovider.MediaLinkParser
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

class ClaudeProvider(
    private val apiEndpoint: String,
    private val apiKeyProvider: ApiKeyProvider,
    private val modelName: String,
    private val client: OkHttpClient,
    private val customHeaders: Map<String, String> = emptyMap(),
    private val providerType: ApiProviderType = ApiProviderType.ANTHROPIC,
    private val enableToolCall: Boolean = false // yesnoenableTool Callinterface（，Claudetoolsupport）
) : AIService {
    // private val client: OkHttpClient = HttpClientFactory.instance

    private val JSON = "application/json".toMediaType()
    private val ANTHROPIC_VERSION = "2023-06-01" // Claude APIversion

     private val DEFAULT_MAX_TOKENS = 4096

    private var activeCall: Call? = null
    private var activeResponse: Response? = null
    @Volatile private var isManuallyCancelled = false

    /**
     */
    class NonRetriableException(message: String, cause: Throwable? = null) : IOException(message, cause)

    private val tokenCacheManager = TokenCacheManager()

    override val inputTokenCount: Int
        get() = tokenCacheManager.totalInputTokenCount
    override val cachedInputTokenCount: Int
        get() = tokenCacheManager.cachedInputTokenCount
    override val outputTokenCount: Int
        get() = tokenCacheManager.outputTokenCount

    override val providerModel: String
        get() = "${providerType.name}:$modelName"

    override fun resetTokenCounts() {
        tokenCacheManager.resetTokenCounts()
    }

    override fun cancelStreaming() {
        isManuallyCancelled = true

        activeResponse?.let {
            try {
                it.close()
                AppLogger.d("AIService", "alreadyoffResponsestream")
            } catch (e: Exception) {
                AppLogger.w("AIService", "offResponsewhenoutwrong: ${e.message}")
            }
        }
        activeResponse = null

        // 2. cancel Call
        activeCall?.let {
            if (!it.isCanceled()) {
                it.cancel()
                AppLogger.d("AIService", "cancelledcurrentstream，Callalreadyinterrupt")
            }
        }
        activeCall = null

        AppLogger.d("AIService", "cancelalreadysettings，streamwilli.e.byinterrupt")
    }

     private fun headersForLog(headers: Headers): String {
         return buildString {
             headers.names().forEach { name ->
                 val value = when {
                     name.equals("x-api-key", ignoreCase = true) -> "[REDACTED]"
                     name.equals("authorization", ignoreCase = true) -> "[REDACTED]"
                     else -> headers[name] ?: ""
                 }
                 append(name)
                 append(": ")
                 append(value)
                 append('\n')
             }
         }.trimEnd()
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
        return if (out.isEmpty()) "toolu" else out
    }

    private fun stableIdHashPart(raw: String): String {
        val hash = raw.hashCode()
        val positive = if (hash == Int.MIN_VALUE) 0 else kotlin.math.abs(hash)
        var base = positive.toString(36)
        base = base.filter { it.isLetterOrDigit() }.lowercase()
        return if (base.isEmpty()) "0" else base
    }

    /**
     * @return Pair<textcontent, tool_usearray>
     */
    private fun parseXmlToolCalls(content: String): Pair<String, JSONArray?> {
        if (!enableToolCall) return Pair(content, null)

        val matches = ChatMarkupRegex.toolCallPattern.findAll(content)

        if (!matches.any()) {
            return Pair(content, null)
        }

        val toolUses = JSONArray()
        var textContent = content
        var callIndex = 0

        matches.forEach { match ->
            val toolName = match.groupValues[1]
            val toolBody = match.groupValues[2]

            // parseparameters
            val input = JSONObject()

            ChatMarkupRegex.toolParamPattern.findAll(toolBody).forEach { paramMatch ->
                val paramName = paramMatch.groupValues[1]
                val paramValue = XmlEscaper.unescape(paramMatch.groupValues[2].trim())
                input.put(paramName, paramValue)
            }

            // buildtool_useobject（Claudeformat）
            val toolNamePart = sanitizeToolCallId(toolName)
            val hashPart = stableIdHashPart("${toolName}:${input}")
            val callId = sanitizeToolCallId("toolu_${toolNamePart}_${hashPart}_$callIndex")
            toolUses.put(JSONObject().apply {
                put("type", "tool_use")
                put("id", callId)
                put("name", toolName)
                put("input", input)
            })

            callIndex++
            AppLogger.d("AIService", "XML→ClaudeToolUse: $toolName -> ID: $callId")

            textContent = textContent.replace(match.value, "")
        }
        
        return Pair(textContent.trim(), toolUses)
    }
    
    /**
     * @return Pair<textcontent, tool_resultarray>
     */
    private fun parseXmlToolResults(content: String): Pair<String, List<Pair<String, String>>?> {
        if (!enableToolCall) return Pair(content, null)
        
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
            
            results.add(Pair("toolu_result_${resultIndex}", resultContent))
            textContent = textContent.replace(match.value, "").trim()
            
            AppLogger.d("AIService", "parseClaude tool_result #$resultIndex, content length=${resultContent.length}")
            resultIndex++
        }
        
        return Pair(textContent.trim(), results)
    }
    
    /**
     */
    private fun buildToolDefinitionsForClaude(toolPrompts: List<ToolPrompt>): JSONArray {
        val tools = JSONArray()
        
        for (tool in toolPrompts) {
            tools.put(JSONObject().apply {
                put("name", tool.name)
                val fullDescription = if (tool.details.isNotEmpty()) {
                    "${tool.description}\n${tool.details}"
                } else {
                    tool.description
                }
                put("description", fullDescription)
                
                val inputSchema = buildSchemaFromStructured(tool.parametersStructured ?: emptyList())
                put("input_schema", inputSchema)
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
     */
    private fun buildContentArray(text: String): JSONArray {
        val contentArray = JSONArray()

        val textAfterMediaRemoval = if (MediaLinkParser.hasMediaLinks(text)) {
            AppLogger.w("AIService", "tovideolink，Claudeformatcurrentonlysupportimage，manylinkwillby")
            MediaLinkParser.removeMediaLinks(text).trim()
        } else {
            text
        }
        
        // checkyesnoincludingimagelink
        if (MediaLinkParser.hasImageLinks(textAfterMediaRemoval)) {
            val imageLinks = MediaLinkParser.extractImageLinks(textAfterMediaRemoval)
            val textWithoutLinks = MediaLinkParser.removeImageLinks(textAfterMediaRemoval).trim()
            
            // addimage
            imageLinks.forEach { link ->
                contentArray.put(JSONObject().apply {
                    put("type", "image")
                    put("source", JSONObject().apply {
                        put("type", "base64")
                        put("media_type", link.mimeType)
                        put("data", link.base64Data)
                    })
                })
            }
            
            if (textWithoutLinks.isNotEmpty()) {
                contentArray.put(JSONObject().apply {
                    put("type", "text")
                    put("text", textWithoutLinks)
                })
            }
        } else {
            contentArray.put(JSONObject().apply {
                put("type", "text")
                put("text", textAfterMediaRemoval)
            })
        }
        
        return contentArray
    }

    /**
     */
    private fun buildMessagesAndCountTokens(
            message: String,
            chatHistory: List<Pair<String, String>>,
            preserveThinkInHistory: Boolean
    ): Triple<JSONArray, String?, Int> {
        val messagesArray = JSONArray()

        val tokenCount = tokenCacheManager.calculateInputTokens(message, chatHistory)

        val isMessageInHistory = chatHistory.isNotEmpty() && chatHistory.last().second == message
        
        val effectiveHistory = if (isMessageInHistory) {
            chatHistory
        } else {
            chatHistory + ("user" to message)
        }

        val systemMessages = effectiveHistory.filter { it.first.equals("system", ignoreCase = true) }
        var systemPrompt: String? = null

        if (systemMessages.isNotEmpty()) {
            systemPrompt = systemMessages.joinToString("\n\n") { it.second }
        }

        val historyWithoutSystem =
                ChatUtils.mapChatHistoryToStandardRoles(effectiveHistory, extractThinking = preserveThinkInHistory).filter {
                    it.first != "system"
                }
        
        val mergedHistory = mutableListOf<Pair<String, String>>()
        for ((role, content) in historyWithoutSystem) {
            if (mergedHistory.isNotEmpty() && mergedHistory.last().first == role) {
                val lastMessage = mergedHistory.last()
                mergedHistory[mergedHistory.size - 1] =
                    Pair(role, lastMessage.second + "\n" + content)
            } else {
                mergedHistory.add(Pair(role, content))
            }
        }

        val lastToolUseIds = mutableListOf<String>()
        
        // addhistorymessage
        for ((role, content) in mergedHistory) {
            val claudeRole = if (role == "assistant") "assistant" else "user"
            
            if (enableToolCall) {
                if (role == "assistant") {
                    val (textContent, toolUses) = parseXmlToolCalls(content)
                    
                    val contentArray = JSONArray()
                    if (textContent.isNotEmpty()) {
                        contentArray.put(JSONObject().apply {
                            put("type", "text")
                            put("text", textContent)
                        })
                    }
                    if (toolUses != null && toolUses.length() > 0) {
                        for (i in 0 until toolUses.length()) {
                            contentArray.put(toolUses.getJSONObject(i))
                        }
                        lastToolUseIds.clear()
                        for (i in 0 until toolUses.length()) {
                            lastToolUseIds.add(toolUses.getJSONObject(i).getString("id"))
                        }
                    }
                    
                    val messageObject = JSONObject()
                    messageObject.put("role", claudeRole)
                    messageObject.put("content", contentArray)
                    messagesArray.put(messageObject)
                } else if (role == "user") {
                    val (textContent, toolResults) = parseXmlToolResults(content)
                    
                    val contentArray = JSONArray()
                    if (toolResults != null && toolResults.isNotEmpty() && lastToolUseIds.isNotEmpty()) {
                        val validCount = minOf(toolResults.size, lastToolUseIds.size)
                        
                        for (index in 0 until validCount) {
                            val (_, resultContent) = toolResults[index]
                            contentArray.put(JSONObject().apply {
                                put("type", "tool_result")
                                put("tool_use_id", lastToolUseIds[index])
                                put("content", resultContent)
                            })
                            AppLogger.d("AIService", "historyXML→ClaudeToolResult: ID=${lastToolUseIds[index]}, content length=${resultContent.length}")
                        }
                        
                        if (toolResults.size > validCount) {
                            AppLogger.w("AIService", "nowmanytool_result: ${toolResults.size} results vs ${lastToolUseIds.size} tool_uses，ignoremany${toolResults.size - validCount}")
                        }
                        
                        lastToolUseIds.clear()
                    }
                    if (textContent.isNotEmpty()) {
                        contentArray.put(JSONObject().apply {
                            put("type", "text")
                            put("text", textContent)
                        })
                    } else if (contentArray.length() == 0) {
                        contentArray.put(JSONObject().apply {
                            put("type", "text")
                            put("text", content)
                        })
                    }
                    
                    val messageObject = JSONObject()
                    messageObject.put("role", claudeRole)
                    messageObject.put("content", contentArray)
                    messagesArray.put(messageObject)
                } else {
                    val messageObject = JSONObject()
                    messageObject.put("role", claudeRole)
                    messageObject.put("content", buildContentArray(content))
                    messagesArray.put(messageObject)
                }
            } else {
                val messageObject = JSONObject()
                messageObject.put("role", claudeRole)
                messageObject.put("content", buildContentArray(content))
                messagesArray.put(messageObject)
            }
        }

        return Triple(messagesArray, systemPrompt, tokenCount)
    }


    override suspend fun calculateInputTokens(
            message: String,
            chatHistory: List<Pair<String, String>>,
            availableTools: List<ToolPrompt>?
    ): Int {
        val toolsJson = if (enableToolCall && availableTools != null && availableTools.isNotEmpty()) {
            val tools = buildToolDefinitionsForClaude(availableTools)
            if (tools.length() > 0) tools.toString() else null
        } else {
            null
        }
        return tokenCacheManager.calculateInputTokens(message, chatHistory, toolsJson)
    }

    private fun createRequestBody(
            message: String,
            chatHistory: List<Pair<String, String>>,
            modelParameters: List<ModelParameter<*>> = emptyList(),
            enableThinking: Boolean,
            stream: Boolean = true,
            availableTools: List<ToolPrompt>? = null,
            preserveThinkInHistory: Boolean = false
    ): RequestBody {
        val jsonObject = JSONObject()
        jsonObject.put("model", modelName)
        jsonObject.put("stream", stream)

        addParameters(jsonObject, modelParameters)

         val maxTokensFromParams = modelParameters
             .firstOrNull { it.apiName == "max_tokens" }
             ?.currentValue
         val maxTokensValue = (maxTokensFromParams as? Number)?.toInt()?.takeIf { it > 0 }
             ?: jsonObject.optInt("max_tokens", 0).takeIf { it > 0 }
             ?: DEFAULT_MAX_TOKENS
         jsonObject.put("max_tokens", maxTokensValue)

        var toolsJson: String? = null
        if (enableToolCall && availableTools != null && availableTools.isNotEmpty()) {
            val tools = buildToolDefinitionsForClaude(availableTools)
            if (tools.length() > 0) {
                jsonObject.put("tools", tools)
                toolsJson = tools.toString() // savetoolused fortoken
                AppLogger.d("AIService", "alreadyadd ${tools.length()}  Claude Tool Definitions")
            }
        }

        tokenCacheManager.calculateInputTokens(message, chatHistory, toolsJson)
        val (messagesArray, systemPrompt, _) = buildMessagesAndCountTokens(message, chatHistory, preserveThinkInHistory)

        jsonObject.put("messages", messagesArray)

        if (systemPrompt != null) {
            jsonObject.put("system", systemPrompt)
        }

        // addextended thinkingsupport
        if (enableThinking) {
            val thinkingObject = JSONObject()
            thinkingObject.put("type", "enabled")

             val budgetTokensFromParams = modelParameters
                 .firstOrNull { it.apiName == "budget_tokens" }
                 ?.currentValue
             val budgetTokensValue = (budgetTokensFromParams as? Number)?.toInt()?.takeIf { it > 0 }
                 ?: minOf(1024, maxTokensValue)
             thinkingObject.put("budget_tokens", budgetTokensValue)

            jsonObject.put("thinking", thinkingObject)
            AppLogger.d("AIService", "enableClaudeextended thinkingfeature")
        }

        val logJson = JSONObject(jsonObject.toString())
        if (logJson.has("tools")) {
            val toolsArray = logJson.getJSONArray("tools")
            logJson.put("tools", "[${toolsArray.length()} tools omitted for brevity]")
        }
        AppLogger.d("AIService", "Clauderequest: ${logJson.toString(4)}")
        return jsonObject.toString().toRequestBody(JSON)
    }

    // addmodelparameters
    private fun addParameters(jsonObject: JSONObject, modelParameters: List<ModelParameter<*>>) {
        for (param in modelParameters) {
            if (param.isEnabled) {
                when (param.apiName) {
                    "temperature" ->
                            jsonObject.put("temperature", (param.currentValue as Number).toFloat())
                    "top_p" -> jsonObject.put("top_p", (param.currentValue as Number).toFloat())
                    "top_k" -> jsonObject.put("top_k", (param.currentValue as Number).toInt())
                    "max_tokens" ->
                            jsonObject.put("max_tokens", (param.currentValue as Number).toInt())
                    "max_tokens_to_sample" ->
                            jsonObject.put(
                                    "max_tokens_to_sample",
                                    (param.currentValue as Number).toInt()
                            )
                    "stop_sequences" -> {
                        val stopSequences = param.currentValue as? List<*>
                        if (stopSequences != null) {
                            val stopArray = JSONArray()
                            stopSequences.forEach { stopArray.put(it.toString()) }
                            jsonObject.put("stop_sequences", stopArray)
                        }
                    }
                    "thinking",
                    "budget_tokens" -> {
                    }
                    else -> {
                        when (param.valueType) {
                            com.twent.data.model.ParameterValueType.INT ->
                                    jsonObject.put(param.apiName, param.currentValue as Int)
                            com.twent.data.model.ParameterValueType.FLOAT ->
                                    jsonObject.put(param.apiName, param.currentValue as Float)
                            com.twent.data.model.ParameterValueType.STRING ->
                                    jsonObject.put(param.apiName, param.currentValue as String)
                            com.twent.data.model.ParameterValueType.BOOLEAN ->
                                    jsonObject.put(param.apiName, param.currentValue as Boolean)
                            com.twent.data.model.ParameterValueType.OBJECT -> {
                                val raw = param.currentValue.toString().trim()
                                val parsed: Any? = try {
                                    when {
                                        raw.startsWith("{") -> JSONObject(raw)
                                        raw.startsWith("[") -> JSONArray(raw)
                                        else -> null
                                    }
                                } catch (e: Exception) {
                                    AppLogger.w("AIService", "Claude OBJECTparametersparsefailed: ${param.apiName}", e)
                                    null
                                }
                                if (parsed != null) {
                                    jsonObject.put(param.apiName, parsed)
                                } else {
                                    jsonObject.put(param.apiName, raw)
                                }
                            }
                        }
                    }
                }
                AppLogger.d("AIService", "addClaudeparameters ${param.apiName} = ${param.currentValue}")
            }
        }
    }

    // createrequest
    private suspend fun createRequest(requestBody: RequestBody): Request {
        val currentApiKey = apiKeyProvider.getApiKey()
        val completedEndpoint = EndpointCompleter.completeEndpoint(apiEndpoint, providerType)
        val builder =
                Request.Builder()
                        .url(completedEndpoint)
                        .post(requestBody)
                        .addHeader("x-api-key", currentApiKey)
                        .addHeader("anthropic-version", ANTHROPIC_VERSION)
                        .addHeader("Content-Type", "application/json")

        customHeaders.forEach { (key, value) ->
            builder.addHeader(key, value)
        }

        val request = builder.build()
        AppLogger.d("AIService", "ClauderequestURL: ${request.url}")
        AppLogger.d("AIService", "Clauderequest: \n${headersForLog(request.headers)}")
        return request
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
        resetTokenCounts()

        val maxRetries = 3
        var retryCount = 0
        var lastException: Exception? = null
        val receivedContent = StringBuilder()

        fun parseAnthropicNonStreaming(jsonResponse: JSONObject): String {
            val content = jsonResponse.optJSONArray("content") ?: return ""
            if (content.length() <= 0) return ""
            val fullText = StringBuilder()
            for (i in 0 until content.length()) {
                val block = content.optJSONObject(i) ?: continue
                when (block.optString("type")) {
                    "text" -> {
                        val text = block.optString("text", "")
                        if (text.isNotEmpty()) fullText.append(text)
                    }
                    "thinking" -> {
                        val thinking = block.optString("thinking", "")
                        if (thinking.isNotEmpty()) {
                            fullText.append("\n<think>")
                            fullText.append(thinking)
                            fullText.append("</think>\n")
                        }
                    }
                    "redacted_thinking" -> {
                    }
                    "tool_use" -> {
                        if (enableToolCall) {
                            val toolName = block.optString("name", "")
                            if (toolName.isNotEmpty()) {
                                fullText.append("\n<tool name=\"$toolName\">")
                                val input = block.optJSONObject("input")
                                if (input != null) {
                                    val converter = StreamingJsonXmlConverter()
                                    val events = converter.feed(input.toString())
                                    events.forEach { event ->
                                        when (event) {
                                            is StreamingJsonXmlConverter.Event.Tag -> fullText.append(event.text)
                                            is StreamingJsonXmlConverter.Event.Content -> fullText.append(event.text)
                                        }
                                    }
                                    val flushEvents = converter.flush()
                                    flushEvents.forEach { event ->
                                        when (event) {
                                            is StreamingJsonXmlConverter.Event.Tag -> fullText.append(event.text)
                                            is StreamingJsonXmlConverter.Event.Content -> fullText.append(event.text)
                                        }
                                    }
                                }
                                fullText.append("\n</tool>\n")
                            }
                        }
                    }
                }
            }
            return fullText.toString()
        }

        fun parseOpenAiNonStreaming(jsonResponse: JSONObject): String {
            val choices = jsonResponse.optJSONArray("choices") ?: return ""
            if (choices.length() <= 0) return ""
            val first = choices.optJSONObject(0) ?: return ""
            val messageObj = first.optJSONObject("message")
            return messageObj?.optString("content", "") ?: ""
        }

        AppLogger.d("AIService", "toClaude AIservice...")
        while (retryCount < maxRetries) {
            if (isManuallyCancelled) {
                AppLogger.d("AIService", "【Claude】requestbyusercancel，stopretry。")
                throw UserCancellationException(context.getString(R.string.openai_error_request_cancelled))
            }

            val call = try {
                val currentMessage: String
                val currentHistory: List<Pair<String, String>>
                if (retryCount > 0 && receivedContent.isNotEmpty()) {
                    AppLogger.d("AIService", "【Claude retry】request，alreadycontent: ${receivedContent.length}")
                    currentMessage = message + "\n\n[SYSTEM NOTE] The previous response was cut off by a network error. You MUST continue from the exact point of interruption. Do not repeat any content. If you were in the middle of a code block or XML tag, complete it. Just output the text that would have come next."
                    val resumeHistory = chatHistory.toMutableList()
                    resumeHistory.add("assistant" to receivedContent.toString())
                    currentHistory = resumeHistory
                } else {
                    currentMessage = message
                    currentHistory = chatHistory
                }

                val requestBody = createRequestBody(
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
                client.newCall(request)
            } catch (e: Exception) {
                throw e
            }

            activeCall = call
            try {
                AppLogger.d("AIService", "currently...")
                withContext(Dispatchers.IO) {
                    val response = call.execute()
                    activeResponse = response
                    try {
                        if (!response.isSuccessful) {
                            val errorBody = response.body?.string() ?: context.getString(R.string.openai_error_no_error_details)
                            if (response.code in 400..499) {
                                throw NonRetriableException(context.getString(R.string.openai_error_api_request_failed_with_status, response.code, errorBody))
                            }
                            throw IOException(context.getString(R.string.openai_error_api_request_failed_with_status, response.code, errorBody))
                        }

                        AppLogger.d("AIService", "success，waitresponse...")
                        val responseBody = response.body ?: throw IOException(context.getString(R.string.provider_error_response_empty))

                        val contentType = response.header("Content-Type") ?: ""
                        AppLogger.d(
                            "AIService",
                            "Clauderesponsestate: code=${response.code}, contentType=$contentType"
                        )

                        val preview = runCatching { response.peekBody(4096).string() }.getOrNull().orEmpty()
                        val previewTrim = preview.trimStart()
                        val looksLikeJson = previewTrim.startsWith("{") || previewTrim.startsWith("[")
                        val looksLikeSse = previewTrim.startsWith("data:") || preview.contains("\ndata:")
                        val isEventStream = contentType.contains("event-stream", ignoreCase = true)
                        AppLogger.d(
                            "AIService",
                            "Clauderesponseformat: looksLikeJson=$looksLikeJson, looksLikeSse=$looksLikeSse, isEventStream=$isEventStream"
                        )

                        if (stream && !looksLikeSse && looksLikeJson) {
                            val responseText = responseBody.string().trim()
                            val json = JSONObject(responseText)
                            val resultText = parseAnthropicNonStreaming(json).ifBlank { parseOpenAiNonStreaming(json) }
                            if (resultText.isNotBlank()) {
                                emit(resultText)
                                receivedContent.append(resultText)
                                tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(resultText))
                                onTokensUpdated(
                                    tokenCacheManager.totalInputTokenCount,
                                    tokenCacheManager.cachedInputTokenCount,
                                    tokenCacheManager.outputTokenCount
                                )
                            } else {
                                throw IOException(context.getString(R.string.provider_error_parsing_failed))
                            }
                            return@withContext
                        }

                        if (!stream) {
                            val responseText = responseBody.string().trim()
                            val json = JSONObject(responseText)
                            val resultText = parseAnthropicNonStreaming(json).ifBlank { parseOpenAiNonStreaming(json) }
                            if (resultText.isNotBlank()) {
                                emit(resultText)
                                receivedContent.append(resultText)
                                tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(resultText))
                                onTokensUpdated(
                                    tokenCacheManager.totalInputTokenCount,
                                    tokenCacheManager.cachedInputTokenCount,
                                    tokenCacheManager.outputTokenCount
                                )
                            }
                            return@withContext
                        }

                        val reader = responseBody.charStream().buffered()
                        var currentToolParser: StreamingJsonXmlConverter? = null
                        var isInToolCall = false
                        var isInThinkingBlock = false
                        var emittedAny = false
                        val nonSseJsonLinesBuffer = StringBuilder()

                        while (true) {
                            val rawLine = reader.readLine() ?: break
                            val line = rawLine.trim()
                            if (activeCall?.isCanceled() == true) {
                                AppLogger.d("AIService", "streamalreadybycancel，frontexitprocess")
                                break
                            }
                            if (!line.startsWith("data:")) {
                                if ((line.startsWith("{") || line.startsWith("[")) &&
                                    nonSseJsonLinesBuffer.length < 2_000_000
                                ) {
                                    nonSseJsonLinesBuffer.append(line).append('\n')
                                }
                                continue
                            }
                            val data = line.substringAfter("data:").trimStart()
                            if (data == "[DONE]") break
                            if (data.isBlank()) continue

                            val jsonResponse = runCatching { JSONObject(data) }.getOrNull() ?: continue
                            val type = jsonResponse.optString("type", "")

                            // OpenAI-style chunk (no `type`)
                            if (type.isBlank()) {
                                val choices = jsonResponse.optJSONArray("choices")
                                val first = choices?.optJSONObject(0)
                                val delta = first?.optJSONObject("delta")
                                val content = delta?.optString("content", "").orEmpty()
                                if (content.isNotEmpty()) {
                                    emittedAny = true
                                    tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(content))
                                    onTokensUpdated(
                                        tokenCacheManager.totalInputTokenCount,
                                        tokenCacheManager.cachedInputTokenCount,
                                        tokenCacheManager.outputTokenCount
                                    )
                                    emit(content)
                                    receivedContent.append(content)
                                }
                                continue
                            }

                            when (type) {
                                "ping" -> {
                                }
                                "content_block_start" -> {
                                    val contentBlock = jsonResponse.optJSONObject("content_block")
                                    if (contentBlock != null) {
                                        when (contentBlock.optString("type")) {
                                            "tool_use" -> {
                                                if (enableToolCall) {
                                                    val toolName = contentBlock.optString("name", "")
                                                    if (toolName.isNotEmpty()) {
                                                        val toolStartTag = "\n<tool name=\"$toolName\">"
                                                        emittedAny = true
                                                        emit(toolStartTag)
                                                        receivedContent.append(toolStartTag)

                                                        currentToolParser = StreamingJsonXmlConverter()
                                                        isInToolCall = true

                                                        val input = contentBlock.optJSONObject("input")
                                                        if (input != null) {
                                                            val events = currentToolParser!!.feed(input.toString())
                                                            events.forEach { event ->
                                                                when (event) {
                                                                    is StreamingJsonXmlConverter.Event.Tag -> {
                                                                        emit(event.text)
                                                                        receivedContent.append(event.text)
                                                                    }
                                                                    is StreamingJsonXmlConverter.Event.Content -> {
                                                                        emit(event.text)
                                                                        receivedContent.append(event.text)
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                            "thinking" -> {
                                                val thinkingStartTag = "\n<think>"
                                                emittedAny = true
                                                emit(thinkingStartTag)
                                                receivedContent.append(thinkingStartTag)
                                                isInThinkingBlock = true

                                                val initialThinking = contentBlock.optString("thinking", "")
                                                if (initialThinking.isNotEmpty()) {
                                                    tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(initialThinking))
                                                    onTokensUpdated(
                                                        tokenCacheManager.totalInputTokenCount,
                                                        tokenCacheManager.cachedInputTokenCount,
                                                        tokenCacheManager.outputTokenCount
                                                    )
                                                    emit(initialThinking)
                                                    receivedContent.append(initialThinking)
                                                }
                                            }
                                            "redacted_thinking" -> {
                                            }
                                        }
                                    }
                                }
                                "content_block_delta" -> {
                                    val delta = jsonResponse.optJSONObject("delta")
                                    if (delta != null) {
                                        val deltaType = delta.optString("type", "")
                                        if (deltaType == "text_delta" || delta.has("text")) {
                                            val content = delta.optString("text", "")
                                            if (content.isNotEmpty()) {
                                                emittedAny = true
                                                tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(content))
                                                onTokensUpdated(
                                                    tokenCacheManager.totalInputTokenCount,
                                                    tokenCacheManager.cachedInputTokenCount,
                                                    tokenCacheManager.outputTokenCount
                                                )
                                                emit(content)
                                                receivedContent.append(content)
                                            }
                                        } else if (isInThinkingBlock && (deltaType == "thinking_delta" || delta.has("thinking"))) {
                                            val thinking = delta.optString("thinking", "")
                                            if (thinking.isNotEmpty()) {
                                                emittedAny = true
                                                tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(thinking))
                                                onTokensUpdated(
                                                    tokenCacheManager.totalInputTokenCount,
                                                    tokenCacheManager.cachedInputTokenCount,
                                                    tokenCacheManager.outputTokenCount
                                                )
                                                emit(thinking)
                                                receivedContent.append(thinking)
                                            }
                                        } else if (enableToolCall && isInToolCall && currentToolParser != null && deltaType == "input_json_delta") {
                                            val partialJson = delta.optString("partial_json", "")
                                            if (partialJson.isNotEmpty()) {
                                                val events = currentToolParser!!.feed(partialJson)
                                                events.forEach { event ->
                                                    when (event) {
                                                        is StreamingJsonXmlConverter.Event.Tag -> {
                                                            emit(event.text)
                                                            receivedContent.append(event.text)
                                                        }
                                                        is StreamingJsonXmlConverter.Event.Content -> {
                                                            emit(event.text)
                                                            receivedContent.append(event.text)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                "content_block_stop" -> {
                                    if (isInToolCall && currentToolParser != null) {
                                        val events = currentToolParser!!.flush()
                                        events.forEach { event ->
                                            when (event) {
                                                is StreamingJsonXmlConverter.Event.Tag -> {
                                                    emit(event.text)
                                                    receivedContent.append(event.text)
                                                }
                                                is StreamingJsonXmlConverter.Event.Content -> {
                                                    emit(event.text)
                                                    receivedContent.append(event.text)
                                                }
                                            }
                                        }
                                        val toolEndTag = "\n</tool>\n"
                                        emit(toolEndTag)
                                        receivedContent.append(toolEndTag)

                                        isInToolCall = false
                                        currentToolParser = null
                                    } else if (isInThinkingBlock) {
                                        val thinkingEndTag = "</think>\n"
                                        emit(thinkingEndTag)
                                        receivedContent.append(thinkingEndTag)
                                        isInThinkingBlock = false
                                    }
                                }
                                "message_delta" -> {
                                }
                                "message_stop" -> {
                                    if (isInToolCall && currentToolParser != null) {
                                        val events = currentToolParser!!.flush()
                                        events.forEach { event ->
                                            when (event) {
                                                is StreamingJsonXmlConverter.Event.Tag -> {
                                                    emit(event.text)
                                                    receivedContent.append(event.text)
                                                }
                                                is StreamingJsonXmlConverter.Event.Content -> {
                                                    emit(event.text)
                                                    receivedContent.append(event.text)
                                                }
                                            }
                                        }
                                        val toolEndTag = "\n</tool>\n"
                                        emit(toolEndTag)
                                        receivedContent.append(toolEndTag)
                                        isInToolCall = false
                                        currentToolParser = null
                                    }
                                    if (isInThinkingBlock) {
                                        val thinkingEndTag = "</think>\n"
                                        emit(thinkingEndTag)
                                        receivedContent.append(thinkingEndTag)
                                        isInThinkingBlock = false
                                    }
                                    break
                                }
                            }
                        }

                        if (!emittedAny && nonSseJsonLinesBuffer.isNotBlank()) {
                            val buffered = nonSseJsonLinesBuffer.toString().trim()
                            AppLogger.w(
                                "AIService",
                                "ClaudestreambackJSON/JSONL(nonedata:front)，timeparse。preview=${buffered.take(200)}"
                            )

                            val wholeJson = runCatching { JSONObject(buffered) }.getOrNull()
                            if (wholeJson != null) {
                                val resultText = parseAnthropicNonStreaming(wholeJson)
                                    .ifBlank { parseOpenAiNonStreaming(wholeJson) }
                                if (resultText.isNotBlank()) {
                                    emittedAny = true
                                    emit(resultText)
                                    receivedContent.append(resultText)
                                    tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(resultText))
                                    onTokensUpdated(
                                        tokenCacheManager.totalInputTokenCount,
                                        tokenCacheManager.cachedInputTokenCount,
                                        tokenCacheManager.outputTokenCount
                                    )
                                }
                            } else {
                                buffered.lineSequence().forEach { jsonLine ->
                                    val t = jsonLine.trim()
                                    if (!t.startsWith("{")) return@forEach
                                    val obj = runCatching { JSONObject(t) }.getOrNull() ?: return@forEach
                                    val choices = obj.optJSONArray("choices") ?: return@forEach
                                    val first = choices.optJSONObject(0) ?: return@forEach
                                    val delta = first.optJSONObject("delta") ?: return@forEach
                                    val content = delta.optString("content", "")
                                    if (content.isNotBlank()) {
                                        emittedAny = true
                                        tokenCacheManager.addOutputTokens(ChatUtils.estimateTokenCount(content))
                                        onTokensUpdated(
                                            tokenCacheManager.totalInputTokenCount,
                                            tokenCacheManager.cachedInputTokenCount,
                                            tokenCacheManager.outputTokenCount
                                        )
                                        emit(content)
                                        receivedContent.append(content)
                                    }
                                }
                            }
                        }

                        if (!emittedAny && previewTrim.isNotEmpty() && looksLikeJson) {
                            AppLogger.w("AIService", "Claudestreamresponsenotparsetocontent，cancannotyesSSE，preview=${previewTrim.take(200)}")
                        }
                    } finally {
                        response.close()
                        AppLogger.d("AIService", "【Claude】offresponse")
                    }
                }

                AppLogger.d("AIService", "【Claude】requestsuccessdone")
                return@stream
            } catch (e: NonRetriableException) {
                AppLogger.e("AIService", "【Claude】notcanretryerror", e)
                throw e
            } catch (e: SocketTimeoutException) {
                if (isManuallyCancelled) {
                    AppLogger.d("AIService", "【Claude】requestbyusercancel，stopretry。")
                    throw UserCancellationException(context.getString(R.string.openai_error_request_cancelled), e)
                }
                lastException = e
                retryCount++
                if (retryCount >= maxRetries) {
                    AppLogger.e("AIService", "【Claude】timeouttomostlargeretrynext", e)
                    throw IOException(context.getString(R.string.openai_error_timeout_max_retries, e.message ?: ""))
                }
                AppLogger.w("AIService", "【Claude】timeout，currentlyinto $retryCount nextretry...", e)
                onNonFatalError(context.getString(R.string.provider_error_retry_message, context.getString(R.string.provider_error_timeout), retryCount))
                delay(1000L * (1 shl (retryCount - 1)))
            } catch (e: UnknownHostException) {
                if (isManuallyCancelled) {
                    AppLogger.d("AIService", "【Claude】requestbyusercancel，stopretry。")
                    throw UserCancellationException(context.getString(R.string.openai_error_request_cancelled), e)
                }
                lastException = e
                retryCount++
                if (retryCount >= maxRetries) {
                    AppLogger.e("AIService", "【Claude】noneparsetomostlargeretrynext", e)
                    throw IOException(context.getString(R.string.openai_error_cannot_connect))
                }
                AppLogger.w("AIService", "【Claude】noneparse，currentlyinto $retryCount nextretry...", e)
                onNonFatalError(context.getString(R.string.provider_error_retry_message, context.getString(R.string.provider_error_unknown_host), retryCount))
                delay(1000L * (1 shl (retryCount - 1)))
            } catch (e: IOException) {
                if (isManuallyCancelled) {
                    AppLogger.d("AIService", "【Claude】requestbyusercancel，stopretry。")
                    throw UserCancellationException(context.getString(R.string.openai_error_request_cancelled), e)
                }
                lastException = e
                retryCount++
                if (retryCount >= maxRetries) {
                    AppLogger.e("AIService", "【Claude】tomostlargeretrynext", e)
                    throw IOException(context.getString(R.string.openai_error_max_retries, e.message ?: ""))
                }
                AppLogger.w("AIService", "【Claude】interrupt，currentlyinto $retryCount nextretry...", e)
                onNonFatalError(context.getString(R.string.provider_error_retry_message, context.getString(R.string.provider_error_network_interrupted), retryCount))
                delay(1000L * (1 shl (retryCount - 1)))
            } catch (e: Exception) {
                if (isManuallyCancelled) {
                    AppLogger.d("AIService", "【Claude】requestbyusercancel，stopretry。")
                    throw UserCancellationException(context.getString(R.string.openai_error_request_cancelled), e)
                }
                AppLogger.e("AIService", "【Claude】unknownexception，stopretry", e)
                throw IOException(context.getString(R.string.openai_error_response_failed, e.message ?: ""), e)
            } finally {
                activeCall = null
                activeResponse = null
            }
        }

        lastException?.let { ex ->
            AppLogger.e("AIService", "【Claude】retryfailed，check", ex)
        } ?: AppLogger.e("AIService", "【Claude】retryfailed，check")
        throw IOException(context.getString(R.string.openai_error_connection_timeout, maxRetries, lastException?.message ?: ""))
    }

    /**
     * @return modellistresult
     */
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
            val stream = sendMessage(context, "Hi", testHistory, emptyList(), false, onTokensUpdated = { _, _, _ -> }, onNonFatalError = {})

            stream.collect { _ -> }

            Result.success(context.getString(R.string.openai_connection_success))
        } catch (e: Exception) {
            AppLogger.e("AIService", "testfailed", e)
            Result.failure(IOException(context.getString(R.string.openai_connection_test_failed, e.message ?: ""), e))
        }
    }
}
