package com.agentchat.agent.llm

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Thin OkHttp wrapper around the OpenCode Zen chat-completions API
 * (`POST https://opencode.ai/zen/v1/chat/completions`), which speaks the OpenAI
 * wire format. The app's internal conversation model stays Anthropic-style
 * ([ContentBlock], [ApiMessage], [ToolDef]) and is adapted to the OpenAI wire
 * format in [toWire]/[parseResponse], so the agent loops don't care which
 * provider sits behind this client.
 *
 * Handles Bearer auth, (de)serialization, one automatic retry for transient
 * failures, and turns everything else into a typed [ZenResult] so the loop never
 * has to guess from a raw exception.
 */
class ZenClient(
    private val apiKey: String,
    private val model: String,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    suspend fun send(
        system: List<ContentBlock>,
        tools: List<ToolDef>,
        messages: List<ApiMessage>,
        maxTokens: Int = 1024,
    ): ZenResult = withContext(Dispatchers.IO) {
        var wire = toWire(system, tools, messages, maxTokens)
        var body = json.encodeToString(OpenAiChatRequest.serializer(), wire.request)

        var attempt = 0
        while (true) {
            attempt++
            var result = executeOnce(body)
            // Some compact/free models don't accept image inputs. Retry once
            // without screenshots so runs degrade gracefully instead of failing.
            if (result is ZenResult.Error &&
                !result.retryable &&
                wire.hasImages &&
                attempt == 1 &&
                result.message.contains(IMAGE_REJECTION_REGEX)
            ) {
                Log.w(TAG, "Image-bearing request rejected (${result.message}); retrying without images")
                wire = toWire(system, tools, messages, maxTokens, dropImages = true)
                body = json.encodeToString(OpenAiChatRequest.serializer(), wire.request)
                result = executeOnce(body)
            }
            if (result is ZenResult.Error && result.retryable && attempt <= MAX_ATTEMPTS) {
                Log.w(TAG, "Transient failure (${result.message}); retry $attempt")
                delay(BACKOFF_MS * attempt)
                continue
            }
            return@withContext result
        }
        @Suppress("UNREACHABLE_CODE")
        ZenResult.Error("Unreachable", retryable = false)
    }

    private fun executeOnce(body: String): ZenResult {
        val httpRequest = Request.Builder()
            .url(ENDPOINT)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("content-type", "application/json")
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            http.newCall(httpRequest).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                when {
                    response.isSuccessful -> {
                        val parsed = parseResponse(raw)
                        parsed.usage?.let {
                            Log.d(TAG, "usage in=${it.inputTokens} out=${it.outputTokens}")
                        }
                        ZenResult.Success(parsed)
                    }

                    response.code == 401 -> ZenResult.Error(
                        "Your OpenCode Zen API key was rejected. Check OPENCODE_ZEN_API_KEY in .env.",
                        retryable = false,
                    )

                    response.code == 429 -> ZenResult.Error(
                        "OpenCode Zen rate limit hit. Try again in a moment.",
                        retryable = true,
                    )

                    response.code in 500..599 -> ZenResult.Error(
                        apiMessage(raw) ?: "OpenCode Zen service error (${response.code}).",
                        retryable = true,
                    )

                    else -> ZenResult.Error(
                        apiMessage(raw) ?: "OpenCode Zen request failed (${response.code}).",
                        retryable = false,
                    )
                }
            }
        } catch (e: IOException) {
            ZenResult.Error(
                "Network error reaching OpenCode Zen: ${e.message ?: "unknown"}.",
                retryable = true,
            )
        } catch (e: Exception) {
            ZenResult.Error(
                "Couldn't parse OpenCode Zen response: ${e.message ?: e.javaClass.simpleName}.",
                retryable = false,
            )
        }
    }

    private fun apiMessage(raw: String): String? =
        runCatching {
            json.decodeFromString(ApiErrorEnvelope.serializer(), raw).error?.message
        }.getOrNull()

    /**
     * Converts the app's internal conversation (Anthropic-style blocks) into the
     * OpenAI chat-completions wire format:
     * - system blocks → a single `role: "system"` message
     * - tool definitions → `tools: [{type: "function", function: {...}}]`
     * - assistant tool_use blocks → `tool_calls` on an assistant message
     * - user tool_result blocks → one `role: "tool"` message per tool_call_id
     * - text/image blocks → string content or `[{type: "text"|"image_url"}]` parts
     */
    private fun toWire(
        system: List<ContentBlock>,
        tools: List<ToolDef>,
        messages: List<ApiMessage>,
        maxTokens: Int,
        dropImages: Boolean = false,
    ): WireRequest {
        var hasImages = false
        val wireMessages = mutableListOf<OpenAiMessage>()

        val systemText = system.joinToString("\n\n") { it.text.orEmpty() }
        if (systemText.isNotBlank()) {
            wireMessages.add(OpenAiMessage(role = "system", content = JsonPrimitive(systemText)))
        }

        for (message in messages) {
            when (message.role) {
                "assistant" -> {
                    val text = message.content
                        .filter { it.type == "text" }
                        .joinToString("\n\n") { it.text.orEmpty() }
                        .takeIf { it.isNotBlank() }
                    val toolCalls = message.content
                        .filter { it.type == "tool_use" }
                        .mapIndexed { index, block ->
                            OpenAiToolCall(
                                id = block.id ?: "call_$index",
                                function = OpenAiFunctionCall(
                                    name = block.name ?: "",
                                    arguments = block.input?.toString() ?: "{}",
                                ),
                            )
                        }
                    wireMessages.add(
                        OpenAiMessage(
                            role = "assistant",
                            content = text?.let(::JsonPrimitive),
                            toolCalls = toolCalls.ifEmpty { null },
                        ),
                    )
                }

                "user" -> {
                    val toolResults = message.content.filter { it.type == "tool_result" }
                    val rest = message.content.filter { it.type != "tool_result" }

                    for (block in toolResults) {
                        val parts = blocksToParts(block.content.orEmpty(), dropImages)
                        if (parts.any { it.type == "image_url" }) hasImages = true
                        wireMessages.add(
                            OpenAiMessage(
                                role = "tool",
                                toolCallId = block.toolUseId ?: "",
                                content = contentElement(parts, fallback = "[content removed]"),
                            ),
                        )
                    }

                    if (rest.isNotEmpty()) {
                        val parts = blocksToParts(rest, dropImages)
                        if (parts.any { it.type == "image_url" }) hasImages = true
                        if (parts.isNotEmpty()) {
                            wireMessages.add(
                                OpenAiMessage(role = "user", content = contentElement(parts, fallback = "")),
                            )
                        }
                    }
                }

                else -> {
                    // Unknown roles shouldn't occur; forward text content if present.
                    val text = message.content.joinToString("\n\n") { it.text.orEmpty() }
                        .takeIf { it.isNotBlank() }
                    if (text != null) {
                        wireMessages.add(OpenAiMessage(role = message.role, content = JsonPrimitive(text)))
                    }
                }
            }
        }

        val wireTools = tools.map { tool ->
            OpenAiTool(
                function = OpenAiFunction(
                    name = tool.name,
                    description = tool.description,
                    parameters = tool.inputSchema,
                ),
            )
        }

        return WireRequest(
            request = OpenAiChatRequest(
                model = model,
                maxTokens = maxTokens,
                messages = wireMessages,
                tools = wireTools.ifEmpty { null },
            ),
            hasImages = hasImages,
        )
    }

    /** Converts text/image blocks into OpenAI content parts (dropping images on demand). */
    private fun blocksToParts(blocks: List<ContentBlock>, dropImages: Boolean): List<OpenAiContentPart> {
        val parts = mutableListOf<OpenAiContentPart>()
        for (block in blocks) {
            when (block.type) {
                "image" -> {
                    if (dropImages) continue
                    val source = block.source ?: continue
                    parts.add(
                        OpenAiContentPart(
                            type = "image_url",
                            imageUrl = OpenAiImageUrl("data:${source.mediaType};base64,${source.data}"),
                        ),
                    )
                }
                else -> block.text?.takeIf { it.isNotBlank() }?.let { text ->
                    parts.add(OpenAiContentPart(type = "text", text = text))
                }
            }
        }
        return parts
    }

    /** Collapses parts to a plain string when there's a single text part, else an array. */
    private fun contentElement(parts: List<OpenAiContentPart>, fallback: String): JsonElement =
        when {
            parts.isEmpty() -> JsonPrimitive(fallback)
            parts.size == 1 && parts[0].type == "text" -> JsonPrimitive(parts[0].text ?: fallback)
            else -> JsonArray(parts.map { json.encodeToJsonElement(OpenAiContentPart.serializer(), it) })
        }

    /** Parses an OpenAI chat-completions response back into the internal model. */
    private fun parseResponse(raw: String): MessagesResponse {
        val wire = json.decodeFromString(OpenAiChatResponse.serializer(), raw)
        val choice = wire.choices?.firstOrNull()
            ?: throw IllegalStateException("empty choices")
        val message = choice.message ?: throw IllegalStateException("missing message")

        val blocks = mutableListOf<ContentBlock>()
        message.content?.let { content ->
            val text = when (content) {
                is JsonPrimitive -> content.content
                is JsonArray -> content.joinToString("\n") { element ->
                    (element as? JsonObject)?.get("text")?.let { it as? JsonPrimitive }?.content.orEmpty()
                }
                else -> null
            }
            if (!text.isNullOrBlank()) blocks.add(ContentBlock.text(text))
        }

        message.toolCalls?.forEach { call ->
            val input = runCatching {
                json.parseToJsonElement(call.function.arguments).jsonObject
            }.getOrElse { JsonObject(emptyMap()) }
            blocks.add(
                ContentBlock(
                    type = "tool_use",
                    id = call.id,
                    name = call.function.name,
                    input = input,
                ),
            )
        }

        return MessagesResponse(
            id = wire.id,
            role = message.role ?: "assistant",
            content = blocks,
            stopReason = choice.finishReason?.let(::mapFinishReason),
            usage = wire.usage?.let {
                Usage(
                    inputTokens = it.promptTokens,
                    outputTokens = it.completionTokens,
                )
            },
        )
    }

    private fun mapFinishReason(reason: String): String = when (reason) {
        "tool_calls" -> "tool_use"
        "stop" -> "end_turn"
        "length" -> "max_tokens"
        else -> reason
    }

    companion object {
        private const val TAG = "ZenClient"
        private const val ENDPOINT = "https://opencode.ai/zen/v1/chat/completions"
        private const val MAX_ATTEMPTS = 2
        private const val BACKOFF_MS = 1_200L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val IMAGE_REJECTION_REGEX = Regex("(?i)image|vision|multimodal")

        const val DEFAULT_MODEL = "mimo-v2.5-free"
    }
}

sealed interface ZenResult {
    data class Success(val response: MessagesResponse) : ZenResult
    data class Error(val message: String, val retryable: Boolean) : ZenResult
}

// ---- OpenAI chat-completions wire format -----------------------------------

private data class WireRequest(
    val request: OpenAiChatRequest,
    val hasImages: Boolean,
)

@Serializable
private data class OpenAiChatRequest(
    val model: String,
    @SerialName("max_tokens") val maxTokens: Int,
    val messages: List<OpenAiMessage>,
    val tools: List<OpenAiTool>? = null,
)

@Serializable
private data class OpenAiMessage(
    val role: String,
    val content: JsonElement? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
    @SerialName("tool_calls") val toolCalls: List<OpenAiToolCall>? = null,
)

@Serializable
private data class OpenAiToolCall(
    val id: String,
    val type: String = "function",
    val function: OpenAiFunctionCall,
)

@Serializable
private data class OpenAiFunctionCall(
    val name: String,
    val arguments: String,
)

@Serializable
private data class OpenAiTool(
    val type: String = "function",
    val function: OpenAiFunction,
)

@Serializable
private data class OpenAiFunction(
    val name: String,
    val description: String,
    val parameters: JsonObject,
)

@Serializable
private data class OpenAiContentPart(
    val type: String,
    val text: String? = null,
    @SerialName("image_url") val imageUrl: OpenAiImageUrl? = null,
)

@Serializable
private data class OpenAiImageUrl(val url: String)

@Serializable
private data class OpenAiChatResponse(
    val id: String? = null,
    val choices: List<OpenAiChoice>? = null,
    val usage: OpenAiUsage? = null,
)

@Serializable
private data class OpenAiChoice(
    val message: OpenAiResponseMessage? = null,
    @SerialName("finish_reason") val finishReason: String? = null,
)

@Serializable
private data class OpenAiResponseMessage(
    val role: String? = null,
    val content: JsonElement? = null,
    @SerialName("tool_calls") val toolCalls: List<OpenAiToolCall>? = null,
)

@Serializable
private data class OpenAiUsage(
    @SerialName("prompt_tokens") val promptTokens: Int = 0,
    @SerialName("completion_tokens") val completionTokens: Int = 0,
)
