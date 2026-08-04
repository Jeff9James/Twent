package com.twent.features.agent.llm

import android.content.Context
import com.twent.api.chat.llmprovider.AIService
import com.twent.api.chat.llmprovider.AIServiceFactory
import com.twent.data.model.ToolParameterSchema
import com.twent.data.model.ToolPrompt
import com.twent.data.preferences.ApiPreferences
import com.twent.data.preferences.ModelConfigManager
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

/**
 * LLM client for the agent engine, backed by Twent's own model configuration —
 * the model, API key, endpoint and provider the user picked on the
 * "Models & Parameters Configuration" page (default config).
 *
 * Implements the exact same [send] contract Tappy's original `ZenClient` had, so
 * [com.twent.features.agent.AgentLoop] and
 * [com.twent.features.guide.GuideSession] compile unchanged. The conversation
 * is flattened into Twent's text-pair history, native tool calling flows
 * through [AIService.sendMessage]'s `availableTools` (providers serialize tool
 * calls as `<tool name="...">...</tool>` tags in the stream), and responses are
 * parsed back into the internal Anthropic-style block model.
 */
class AgentClient(private val context: Context) {

    private val manager = ModelConfigManager(context.applicationContext)

    @Volatile
    private var aiService: AIService? = null

    @Volatile
    private var lastNonFatalError: String? = null

    suspend fun send(
        system: List<ContentBlock>?,
        tools: List<ToolDef>?,
        messages: List<ApiMessage>,
        maxTokens: Int = 1024,
    ): AgentCallResult {
        val config = manager.let {
            it.initializeIfNeeded()
            it.getModelConfig(ModelConfigManager.DEFAULT_CONFIG_ID)
        }
        if (config == null || config.apiKey.isBlank()) {
            return AgentCallResult.Error(
                "No model configured. Open Twent → Settings → Models & Parameters, pick a model and enter your API key, then try again.",
                retryable = false,
            )
        }

        val service = aiService ?: AIServiceFactory.createService(
            config = config,
            customHeadersJson = ApiPreferences.getInstance(context.applicationContext).getCustomHeaders(),
            modelConfigManager = manager,
            context = context.applicationContext,
        ).also { aiService = it }

        val systemText = system
            ?.filter { it.type == "text" }
            ?.mapNotNull { it.text }
            ?.joinToString("\n\n") { it.trim() }
            ?.takeIf { it.isNotBlank() }

        val (history, message) = flatten(messages)
        val toolPrompts = tools?.map { it.toToolPrompt() }

        lastNonFatalError = null
        val full = StringBuilder()
        try {
            service.sendMessage(
                context = context.applicationContext,
                message = message,
                chatHistory = buildList {
                    if (!systemText.isNullOrBlank()) add("system" to systemText)
                    addAll(history)
                },
                modelParameters = emptyList(),
                enableThinking = false,
                stream = true,
                availableTools = toolPrompts?.takeIf { it.isNotEmpty() },
                preserveThinkInHistory = false,
                onTokensUpdated = { _, _, _ -> },
                onNonFatalError = { error -> lastNonFatalError = error },
            ).collect { chunk -> full.append(chunk) }
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            return AgentCallResult.Error(
                lastNonFatalError ?: (e.message ?: "LLM request failed."),
                retryable = true,
            )
        }

        val raw = full.toString()
        val (blocks, stopReason) = parseResponse(raw)
        if (blocks.isEmpty()) {
            val err = lastNonFatalError?.takeIf { it.isNotBlank() }
            return if (err != null) {
                AgentCallResult.Error(err, retryable = true)
            } else {
                AgentCallResult.Success(MessagesResponse(content = emptyList(), stopReason = "end_turn"))
            }
        }

        return AgentCallResult.Success(
            MessagesResponse(
                role = "assistant",
                content = blocks,
                stopReason = stopReason,
                usage = Usage(
                    inputTokens = service.inputTokenCount,
                    outputTokens = service.outputTokenCount,
                    cacheReadInputTokens = service.cachedInputTokenCount,
                ),
            ),
        )
    }

    /** Cancels the in-flight model request (used by tap-to-stop). */
    fun cancel() {
        aiService?.cancelStreaming()
    }

    // ---- conversation flattening -------------------------------------------

    /**
     * Flattens the internal Anthropic-style conversation into Twent's
     * text-pair history. Assistant `tool_use` blocks become `<tool>` tags,
     * user `tool_result` blocks become `<tool_result>` tags — the exact XML
     * format Twent providers parse back into native tool calls. The newest
     * user turn becomes the current `message`; its screenshots are embedded as
     * data-URI image links so the provider attaches them visually.
     */
    private fun flatten(messages: List<ApiMessage>): Pair<List<Pair<String, String>>, String> {
        if (messages.isEmpty()) return emptyList<Pair<String, String>>() to ""
        val history = mutableListOf<Pair<String, String>>()
        for (msg in messages.dropLast(1)) {
            history.add(msg.role to renderMessage(msg, embedImages = false))
        }
        val last = messages.last()
        return if (last.role == "user") {
            history to renderMessage(last, embedImages = true)
        } else {
            history.add(last.role to renderMessage(last, embedImages = false))
            history to ""
        }
    }

    private fun renderMessage(msg: ApiMessage, embedImages: Boolean): String {
        val sb = StringBuilder()
        for (block in msg.content) {
            when (block.type) {
                "text" -> block.text?.takeIf { it.isNotBlank() }?.let { sb.append(it).append('\n') }
                "image" -> {
                    val source = block.source ?: continue
                    if (embedImages) {
                        sb.append("\n![screenshot](data:${source.mediaType};base64,${source.data})\n")
                    } else {
                        sb.append("[screenshot attached]\n")
                    }
                }
                "tool_use" -> {
                    val name = block.name ?: "unknown"
                    sb.append("<tool name=\"").append(name).append("\">")
                    block.input?.forEach { (key, value) ->
                        sb.append("<param name=\"").append(key).append("\">")
                            .append(escapeXml(value.toString())).append("</param>")
                    }
                    sb.append("</tool>\n")
                }
                "tool_result" -> {
                    val inner = StringBuilder()
                    block.content?.forEach { child ->
                        when (child.type) {
                            "text" -> child.text?.let { inner.append(it).append('\n') }
                            "image" -> {
                                val source = child.source
                                if (source != null) {
                                    if (embedImages) {
                                        inner.append("\n![screenshot](data:${source.mediaType};base64,${source.data})\n")
                                    } else {
                                        inner.append("[screenshot attached]\n")
                                    }
                                }
                            }
                        }
                    }
                    sb.append("<tool_result tool_use_id=\"")
                        .append(block.toolUseId ?: "call_result").append("\"><content>")
                        .append(escapeXml(inner.toString())).append("</content></tool_result>\n")
                }
            }
        }
        return sb.toString().trim()
    }

    // ---- response parsing ----------------------------------------------------

    private fun parseResponse(raw: String): Pair<List<ContentBlock>, String?> {
        val blocks = mutableListOf<ContentBlock>()
        var text = raw

        // Primary: Twent provider stream format <tool name="X">...args...</tool>
        var index = 0
        for (m in TOOL_TAG_REGEX.findAll(raw)) {
            val name = m.groupValues[1].trim()
            if (name.isBlank()) continue
            blocks.add(
                ContentBlock(
                    type = "tool_use",
                    id = "call_${name}_${index++}",
                    name = name,
                    input = parseToolBody(m.groupValues[2]),
                ),
            )
            text = text.replace(m.value, "")
        }

        // Fallback: code-fence {"tool_call": {"name": ..., "arguments": {...}}}
        if (blocks.isEmpty()) {
            val fence = CODE_FENCE_REGEX.find(raw)
            if (fence != null) {
                runCatching {
                    val call = Json.parseToJsonElement(fence.groupValues[1]).jsonObject
                    val name = call["name"]?.let { (it as? JsonPrimitive)?.content } ?: ""
                    val args = call["arguments"] as? JsonObject ?: JsonObject(emptyMap())
                    if (name.isNotBlank()) {
                        blocks.add(
                            ContentBlock(
                                type = "tool_use",
                                id = "call_${name}_$index",
                                name = name,
                                input = args,
                            ),
                        )
                        text = text.replace(fence.value, "")
                    }
                }
            }
        }

        // Strip any reasoning blocks the provider may have wrapped in tags.
        text = text.replace(THINK_TAG_REGEX, "").trim()
        if (text.isNotBlank()) {
            blocks.add(0, ContentBlock.text(text))
        }

        val stopReason = if (blocks.any { it.type == "tool_use" }) "tool_use" else "end_turn"
        return blocks to stopReason
    }

    /** Parses a tool body that is either JSON or `<param name="k">v</param>` tags. */
    private fun parseToolBody(body: String): JsonObject {
        val trimmed = body.trim()
        if (trimmed.startsWith("{")) {
            return runCatching { Json.parseToJsonElement(trimmed).jsonObject }
                .getOrElse { JsonObject(emptyMap()) }
        }
        return buildJsonObject {
            for (m in PARAM_TAG_REGEX.findAll(trimmed)) {
                put(m.groupValues[1].trim(), coercePrimitive(m.groupValues[2].trim()))
            }
        }
    }

    private fun coercePrimitive(raw: String): JsonPrimitive {
        if (raw == "true") return JsonPrimitive(true)
        if (raw == "false") return JsonPrimitive(false)
        raw.toIntOrNull()?.let { return JsonPrimitive(it) }
        raw.toDoubleOrNull()?.let { return JsonPrimitive(it) }
        return JsonPrimitive(raw)
    }

    private fun escapeXml(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    companion object {
        const val DEFAULT_MODEL: String = ""

        private val TOOL_TAG_REGEX = Regex("<tool\\s+name=\"([^\"]+)\">([\\s\\S]*?)</tool>")
        private val PARAM_TAG_REGEX = Regex("<param\\s+name=\"([^\"]+)\">([\\s\\S]*?)</param>")
        private val CODE_FENCE_REGEX = Regex(
            "\\{\\s*\"tool_call\"\\s*:\\s*(\\{.*?\\})\\s*\\}",
            RegexOption.DOT_MATCHES_ALL,
        )
        private val THINK_TAG_REGEX = Regex("<(?:think|search)>[\\s\\S]*?</(?:think|search)>")
    }
}

sealed interface AgentCallResult {
    data class Success(val response: MessagesResponse) : AgentCallResult
    data class Error(val message: String, val retryable: Boolean) : AgentCallResult
}

/** Converts an internal tool definition into Twent's [ToolPrompt] schema. */
private fun ToolDef.toToolPrompt(): ToolPrompt {
    val properties = inputSchema["properties"] as? JsonObject ?: JsonObject(emptyMap())
    val required = (inputSchema["required"] as? kotlinx.serialization.json.JsonArray)
        ?.mapNotNull { (it as? JsonPrimitive)?.content }
        .orEmpty()
    val parameters = properties.mapNotNull { (key, value) ->
        val obj = value as? JsonObject ?: return@mapNotNull null
        ToolParameterSchema(
            name = key,
            type = (obj["type"] as? JsonPrimitive)?.content ?: "string",
            description = (obj["description"] as? JsonPrimitive)?.content ?: "",
            required = key in required,
            default = (obj["default"] as? JsonPrimitive)?.content,
        )
    }
    return ToolPrompt(
        name = name,
        description = description,
        parametersStructured = parameters.ifEmpty { null },
    )
}
