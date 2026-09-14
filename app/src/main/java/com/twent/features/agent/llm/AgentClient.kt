package com.twent.features.agent.llm

import android.content.Context
import com.twent.api.chat.llmprovider.AIService
import com.twent.api.chat.llmprovider.AIServiceFactory
import com.twent.data.model.ToolParameterSchema
import com.twent.data.model.ToolPrompt
import com.twent.data.preferences.ApiPreferences
import com.twent.data.preferences.ModelConfigManager
import com.twent.features.settings.AgentSettings
import com.twent.util.AppLogger
import com.twent.util.ImagePoolManager
import com.twent.util.decodeHtmlEntities
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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
 *
 * Screenshots are registered in [ImagePoolManager] and emitted as
 * `<link type="image" id="...">` tags — Twent's native image convention that
 * every provider resolves into a real image attachment — so the model actually
 * SEES the screen instead of a dead base64 blob. Screenshots nested inside
 * tool results are emitted after the `</tool_result>` wrapper so they end up in
 * a `role: "user"` message: some vision models (e.g. mimo-v2.5-free via OpenCode
 * Zen) reject `image_url` parts inside `role: "tool"` messages.
 */
class AgentClient(private val context: Context) {

    private val manager = ModelConfigManager(context.applicationContext)

    @Volatile
    private var aiService: AIService? = null

    @Volatile
    private var lastNonFatalError: String? = null

    /** Image-pool ids registered for the current send; removed when the request finishes. */
    private val pendingImageIds = mutableSetOf<String>()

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
        if (config == null || !AgentSettings.isUsable(config)) {
            return AgentCallResult.Error(
                "No model configured. Open Twent → Settings → Models & Parameters, pick a model and enter your API key, then try again.",
                retryable = false,
            )
        }

        // The agent engine is vision-first by design (its prompt promises the
        // model a screenshot of the live screen), so force direct image
        // processing regardless of the "Enable direct image processing" toggle
        // in the model settings. Models that reject images are handled by the
        // retry-without-images fallback below.
        val service = aiService ?: AIServiceFactory.createService(
            config = config.copy(enableDirectImageProcessing = true),
            customHeadersJson = ApiPreferences.getInstance(context.applicationContext).getCustomHeaders(),
            modelConfigManager = manager,
            context = context.applicationContext,
        ).also { aiService = it }

        val systemText = system
            ?.filter { it.type == "text" }
            ?.mapNotNull { it.text }
            ?.joinToString("\n\n") { it.trim() }
            ?.takeIf { it.isNotBlank() }
        val toolPrompts = tools?.map { it.toToolPrompt() }
        val hasImages = messages.any { msg ->
            msg.content.any { block ->
                block.type == "image" || block.content?.any { it.type == "image" } == true
            }
        }

        var attempt = 0
        var emptyResponseRetries = 0
        while (true) {
            attempt++
            // Empty-response retries do NOT advance `attempt` (which drives
            // the screenshot-drop escalation) — an empty body is not a
            // transport failure, so the model keeps its eyes on retry.
            val dropImages = attempt > 1 && emptyResponseRetries == 0
            val (history, message) = try {
                flatten(messages, dropImages = dropImages)
            } catch (t: Throwable) {
                // Never leave image-pool entries behind, even on flatten failure.
                cleanupPendingImages()
                throw t
            }

            lastNonFatalError = null
            val full = StringBuilder()
            var sendError: String? = null
            try {
                // Hard LLM-call timeout (Artemis hard_timeout=180 equivalent):
                // a hung provider must fail the attempt instead of stalling
                // the run forever. TimeoutCancellationException is caught
                // BEFORE CancellationException below so a timeout retries as
                // a normal error while tap-to-stop cancellation still aborts.
                withTimeout(LLM_HARD_TIMEOUT_MS) {
                    service.sendMessage(
                        context = context.applicationContext,
                        message = message,
                        chatHistory = buildList {
                            if (!systemText.isNullOrBlank()) add("system" to systemText)
                            addAll(history)
                        },
                        modelParameters = listOf(
                            // max_tokens MUST be on the wire: with no budget,
                            // reasoning-capable models (stepfun/step-3.7-flash)
                            // burn the provider default on hidden reasoning and
                            // hit finish_reason=length with EMPTY content — no
                            // tool call, so the loop stalls/retries. 4096 covers
                            // the measured ~1000-1600 reasoning burn plus the
                            // tool call and summary. maxTokens param above is
                            // honored here (was previously accepted-then-ignored).
                            com.twent.data.model.ModelParameter(
                                id = "agent_max_tokens",
                                name = "Max tokens (agent)",
                                apiName = "max_tokens",
                                defaultValue = maxTokens,
                                currentValue = maxTokens,
                                isEnabled = true,
                                valueType = com.twent.data.model.ParameterValueType.INT,
                            ),
                        ),
                        enableThinking = false,
                        stream = true,
                        availableTools = toolPrompts?.takeIf { it.isNotEmpty() },
                        // Reasoning-mode OpenAI-compatible endpoints (DeepSeek-style) stream
                        // <think>...</think> inside the content and REQUIRE that reasoning
                        // to be sent back as reasoning_content on every subsequent turn
                        // ("The reasoning_content in the thinking mode must be passed back
                        // to the API" 400 otherwise). Non-reasoning OpenAI-compatible
                        // servers simply ignore the extra field. Scoped to OpenAI-family
                        // providers only — Claude/Gemini handle their own thinking format.
                        preserveThinkInHistory = service is com.twent.api.chat.llmprovider.OpenAIProvider,
                        onTokensUpdated = { _, _, _ -> },
                        onNonFatalError = { error -> lastNonFatalError = error },
                    ).collect { chunk -> full.append(chunk) }
                }
            } catch (t: TimeoutCancellationException) {
                AppLogger.w(TAG, "LLM request timed out after ${LLM_HARD_TIMEOUT_MS}ms")
                sendError = "LLM request timed out (no response in ${LLM_HARD_TIMEOUT_MS / 1000}s)."
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                sendError = lastNonFatalError?.takeIf { it.isNotBlank() }
                    ?: (e.message ?: "LLM request failed.")
            } finally {
                cleanupPendingImages()
            }

            if (sendError != null) {
                // Rate limiting (HTTP 429): wait and retry the SAME attempt shape
                // instead of failing the run or burning the image-retry. Free /
                // flash-tier endpoints throttle aggressively, and Twent's own
                // screenshot-retry doubles request rate right when the server is
                // telling us to slow down.
                if (sendError.contains("429") && attempt <= 5) {
                    val backoffMs = 2000L * (1 shl (attempt - 1)) // 2s, 4s, 8s, 16s, 32s
                    AppLogger.w(TAG, "Rate limited (429); backing off ${backoffMs}ms before retry $attempt/5")
                    try {
                        kotlinx.coroutines.delay(backoffMs)
                    } catch (c: CancellationException) {
                        throw c
                    }
                    // Don't count the 429 backoff as an image-dropping attempt:
                    // re-run with the same payload by decrementing the counter.
                    attempt--
                    continue
                }
                // Some compact/free models reject image inputs outright — OpenCode
                // Zen's mimo-v2.5-free famously dies with "Upstream request failed:
                // [400]" the moment a screenshot is attached, and the error can
                // surface as a 4xx, a 5xx from the provider's gateway, or a body
                // with no recognizable keywords. Rather than guess at the message,
                // ANY failure of the first image-bearing attempt retries once
                // without screenshots, so runs degrade gracefully (text-only
                // observations) instead of terminating at the screenshot step.
                if (attempt == 1 && hasImages) {
                    AppLogger.w(TAG, "Image-bearing request failed ($sendError); retrying without screenshots")
                    continue
                }
                return AgentCallResult.Error(
                    if (attempt > 1 && hasImages) {
                        "The model rejected the request even without screenshots: $sendError"
                    } else {
                        sendError
                    },
                    retryable = true,
                )
            }

            val raw = full.toString()
            val (blocks, stopReason) = parseResponse(raw)
            if (blocks.isEmpty()) {
                val err = lastNonFatalError?.takeIf { it.isNotBlank() }
                return if (err != null) {
                    AgentCallResult.Error(err, retryable = true)
                } else if (emptyResponseRetries < MAX_EMPTY_RESPONSE_ATTEMPTS) {
                    // Reasoning-heavy models (stepfun/step-3.7-flash measured)
                    // can burn the ENTIRE max_tokens budget on hidden thinking
                    // and emit no content at all (finish_reason=length, empty
                    // body). That is NOT success — previously this returned an
                    // empty Success and AgentLoop exited the run as "Done."
                    // after ONE step ("no steps happen at all after the first
                    // gesture"). Retry the call instead; the send loop reuses
                    // the same messages, so the model gets another shot at
                    // emitting its tool call.
                    emptyResponseRetries++
                    AppLogger.w(
                        TAG,
                        "Empty model response (budget burned on hidden reasoning?); retrying ($emptyResponseRetries/$MAX_EMPTY_RESPONSE_ATTEMPTS)",
                    )
                    continue
                } else {
                    AgentCallResult.Error(
                        "The model returned an empty response ${MAX_EMPTY_RESPONSE_ATTEMPTS}x in a row " +
                            "(it is likely spending its entire output budget on hidden reasoning — " +
                            "try a higher max_tokens or a different model).",
                        retryable = true,
                    )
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
     * image-pool `<link>` tags so the provider attaches them visually.
     *
     * @param dropImages when true, screenshots are replaced with a placeholder
     *        instead of being attached (used by the image-rejection retry).
     */
    private fun flatten(
        messages: List<ApiMessage>,
        dropImages: Boolean = false,
    ): Pair<List<Pair<String, String>>, String> {
        if (messages.isEmpty()) return emptyList<Pair<String, String>>() to ""
        val history = mutableListOf<Pair<String, String>>()
        for (msg in messages.dropLast(1)) {
            history.add(msg.role to renderMessage(msg, embedImages = false, dropImages = dropImages))
        }
        val last = messages.last()
        return if (last.role == "user") {
            history to renderMessage(last, embedImages = true, dropImages = dropImages)
        } else {
            history.add(last.role to renderMessage(last, embedImages = false, dropImages = dropImages))
            history to ""
        }
    }

    private fun renderMessage(msg: ApiMessage, embedImages: Boolean, dropImages: Boolean = false): String {
        val sb = StringBuilder()
        for (block in msg.content) {
            when (block.type) {
                "text" -> block.text?.takeIf { it.isNotBlank() }?.let { sb.append(it).append('\n') }
                "image" -> {
                    val source = block.source ?: continue
                    if (embedImages && !dropImages) {
                        appendImageLink(sb, source.mediaType, source.data)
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
                    // Screenshots inside a tool result are emitted AFTER the
                    // </tool_result> wrapper: the provider extracts the wrapper
                    // into a role:"tool" message (which some vision models
                    // reject images in), while the trailing <link> tag stays in
                    // the role:"user" message where image attachments work.
                    val trailing = StringBuilder()
                    block.content?.forEach { child ->
                        when (child.type) {
                            "text" -> child.text?.let { inner.append(escapeXml(it)).append('\n') }
                            "image" -> {
                                val source = child.source
                                if (source != null) {
                                    if (embedImages && !dropImages) {
                                        appendImageLink(trailing, source.mediaType, source.data)
                                    } else {
                                        trailing.append("[screenshot attached]\n")
                                    }
                                }
                            }
                        }
                    }
                    sb.append("<tool_result tool_use_id=\"")
                        .append(block.toolUseId ?: "call_result").append("\"><content>")
                        .append(inner).append("</content></tool_result>\n")
                    if (trailing.isNotEmpty()) sb.append(trailing)
                }
            }
        }
        return sb.toString().trim()
    }

    /** Registers a screenshot in the image pool and appends its `<link>` tag. */
    private fun appendImageLink(sb: StringBuilder, mediaType: String, data: String) {
        val id = ImagePoolManager.addImageFromBase64(data, mediaType)
        if (id != "error") {
            pendingImageIds.add(id)
            sb.append("<link type=\"image\" id=\"").append(id).append("\"></link>\n")
        } else {
            sb.append("[screenshot failed to register]\n")
        }
    }

    /** Removes the image-pool entries registered for the latest send. */
    private fun cleanupPendingImages() {
        if (pendingImageIds.isEmpty()) return
        pendingImageIds.forEach { id -> runCatching { ImagePoolManager.removeImage(id) } }
        pendingImageIds.clear()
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
            // Providers escape streamed content as XML; undo the escapes so the
            // plain reply the model wrote (&quot;, &amp;, …) reaches the UI and
            // TTS as real characters.
            blocks.add(0, ContentBlock.text(text.decodeHtmlEntities()))
        }

        val stopReason = if (blocks.any { it.type == "tool_use" }) "tool_use" else "end_turn"
        return blocks to stopReason
    }

    /** Parses a tool body that is either JSON or `<param name="k">v</param>` tags. */
    private fun parseToolBody(body: String): JsonObject {
        val trimmed = body.trim()
        if (trimmed.startsWith("{")) {
            return runCatching { Json.parseToJsonElement(trimmed).jsonObject }
                // The provider XML-escapes the JSON payload; decode the string
                // leaves so &quot; / &amp; inside tool arguments (e.g. the
                // task_complete summary) arrive as real characters.
                .map { decodeJsonEntities(it) as JsonObject }
                .getOrElse { JsonObject(emptyMap()) }
        }
        return buildJsonObject {
            for (m in PARAM_TAG_REGEX.findAll(trimmed)) {
                val value = coercePrimitive(m.groupValues[2].trim())
                put(
                    m.groupValues[1].trim(),
                    // Decode only string values — numbers/booleans are untouched.
                    if (value.isString) JsonPrimitive(value.content.decodeHtmlEntities()) else value,
                )
            }
        }
    }

    /** Recursively decodes HTML references in every string leaf of a JSON tree. */
    private fun decodeJsonEntities(value: JsonElement): JsonElement = when (value) {
        is JsonPrimitive -> if (value.isString) JsonPrimitive(value.content.decodeHtmlEntities()) else value
        is JsonObject -> JsonObject(value.mapValues { decodeJsonEntities(it.value) })
        is JsonArray -> JsonArray(value.map { decodeJsonEntities(it) })
        else -> value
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

        private const val TAG = "AgentClient"

        /** Hard per-attempt LLM timeout (Artemis hard_timeout=180 equivalent). */
        private const val LLM_HARD_TIMEOUT_MS = 180_000L

        /**
         * Retries for a response whose body is entirely empty (all output
         * budget spent on hidden reasoning — measured on stepfun/step-3.7-flash:
         * finish_reason=length, zero content, zero tool calls).
         */
        private const val MAX_EMPTY_RESPONSE_ATTEMPTS = 3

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
