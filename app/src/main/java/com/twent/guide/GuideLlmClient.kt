package com.twent.guide

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Thin OkHttp wrapper around the Anthropic Messages API for the guide session.
 * Handles auth headers, (de)serialization, one automatic retry for transient
 * failures, and returns typed results so the guide loop never has to guess
 * from a raw exception.
 */
class GuideLlmClient(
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
    ): GuideLlmResult = withContext(Dispatchers.IO) {
        val request = MessagesRequest(
            model = model,
            maxTokens = maxTokens,
            system = system,
            tools = tools,
            messages = messages,
        )
        val body = json.encodeToString(MessagesRequest.serializer(), request)

        var attempt = 0
        while (true) {
            attempt++
            val result = executeOnce(body)
            if (result is GuideLlmResult.Error && result.retryable && attempt <= MAX_ATTEMPTS) {
                Log.w(TAG, "Transient failure (${result.message}); retry $attempt")
                delay(BACKOFF_MS * attempt)
                continue
            }
            return@withContext result
        }
        @Suppress("UNREACHABLE_CODE")
        GuideLlmResult.Error("Unreachable", retryable = false)
    }

    private fun executeOnce(body: String): GuideLlmResult {
        val httpRequest = Request.Builder()
            .url(ENDPOINT)
            .addHeader("x-api-key", apiKey)
            .addHeader("anthropic-version", ANTHROPIC_VERSION)
            .addHeader("content-type", "application/json")
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        return try {
            http.newCall(httpRequest).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                when {
                    response.isSuccessful -> {
                        val parsed = json.decodeFromString(MessagesResponse.serializer(), raw)
                        parsed.usage?.let {
                            Log.d(
                                TAG,
                                "usage in=${it.inputTokens} out=${it.outputTokens} " +
                                    "cacheWrite=${it.cacheCreationInputTokens} " +
                                    "cacheRead=${it.cacheReadInputTokens}",
                            )
                        }
                        GuideLlmResult.Success(parsed)
                    }

                    response.code == 401 -> GuideLlmResult.Error(
                        "Your Anthropic API key was rejected. Open settings and paste a valid key.",
                        retryable = false,
                    )

                    response.code == 429 -> GuideLlmResult.Error(
                        "Anthropic rate limit hit. Try again in a moment.",
                        retryable = true,
                    )

                    response.code in 500..599 -> GuideLlmResult.Error(
                        apiMessage(raw) ?: "Anthropic service error (${response.code}).",
                        retryable = true,
                    )

                    else -> GuideLlmResult.Error(
                        apiMessage(raw) ?: "Anthropic request failed (${response.code}).",
                        retryable = false,
                    )
                }
            }
        } catch (e: IOException) {
            GuideLlmResult.Error(
                "Network error reaching Anthropic: ${e.message ?: "unknown"}.",
                retryable = true,
            )
        } catch (e: Exception) {
            GuideLlmResult.Error(
                "Couldn't parse Anthropic response: ${e.message ?: e.javaClass.simpleName}.",
                retryable = false,
            )
        }
    }

    private fun apiMessage(raw: String): String? =
        runCatching {
            json.decodeFromString(ApiErrorEnvelope.serializer(), raw).error?.message
        }.getOrNull()

    companion object {
        private const val TAG = "GuideLlmClient"
        private const val ENDPOINT = "https://api.anthropic.com/v1/messages"
        private const val ANTHROPIC_VERSION = "2023-06-01"
        private const val MAX_ATTEMPTS = 2
        private const val BACKOFF_MS = 1_200L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

sealed interface GuideLlmResult {
    data class Success(val response: MessagesResponse) : GuideLlmResult
    data class Error(val message: String, val retryable: Boolean) : GuideLlmResult
}

// ---- Serializable models for the Anthropic Messages API ----

@Serializable
data class CacheControl(val type: String = "ephemeral")

@Serializable
data class ImageSource(
    val type: String = "base64",
    @SerialName("media_type") val mediaType: String,
    val data: String,
)

@Serializable
data class ContentBlock(
    val type: String,
    // text
    val text: String? = null,
    // image
    val source: ImageSource? = null,
    // tool_use (assistant) — the model's chosen action
    val id: String? = null,
    val name: String? = null,
    val input: JsonObject? = null,
    // tool_result (user) — our reply to a tool_use
    @SerialName("tool_use_id") val toolUseId: String? = null,
    val content: List<ContentBlock>? = null,
    @SerialName("is_error") val isError: Boolean? = null,
    // caching breakpoint
    @SerialName("cache_control") val cacheControl: CacheControl? = null,
) {
    companion object {
        fun text(value: String, cache: Boolean = false): ContentBlock =
            ContentBlock(
                type = "text",
                text = value,
                cacheControl = if (cache) CacheControl() else null,
            )

        fun image(base64: String, mediaType: String = "image/jpeg"): ContentBlock =
            ContentBlock(
                type = "image",
                source = ImageSource(mediaType = mediaType, data = base64),
            )

        fun toolResult(
            toolUseId: String,
            blocks: List<ContentBlock>,
            isError: Boolean = false,
        ): ContentBlock =
            ContentBlock(
                type = "tool_result",
                toolUseId = toolUseId,
                content = blocks,
                isError = if (isError) true else null,
            )
    }
}

@Serializable
data class ToolDef(
    val name: String,
    val description: String,
    @SerialName("input_schema") val inputSchema: JsonObject,
    @SerialName("cache_control") val cacheControl: CacheControl? = null,
)

@Serializable
data class ApiMessage(
    val role: String,
    val content: List<ContentBlock>,
)

@Serializable
data class MessagesRequest(
    val model: String,
    @SerialName("max_tokens") val maxTokens: Int,
    val system: List<ContentBlock>? = null,
    val tools: List<ToolDef>? = null,
    val messages: List<ApiMessage>,
)

@Serializable
data class Usage(
    @SerialName("input_tokens") val inputTokens: Int = 0,
    @SerialName("output_tokens") val outputTokens: Int = 0,
    @SerialName("cache_creation_input_tokens") val cacheCreationInputTokens: Int = 0,
    @SerialName("cache_read_input_tokens") val cacheReadInputTokens: Int = 0,
)

@Serializable
data class MessagesResponse(
    val id: String? = null,
    val role: String? = null,
    val content: List<ContentBlock> = emptyList(),
    @SerialName("stop_reason") val stopReason: String? = null,
    val usage: Usage? = null,
)

@Serializable
data class ApiErrorEnvelope(
    val type: String? = null,
    val error: ApiErrorDetail? = null,
)

@Serializable
data class ApiErrorDetail(
    val type: String? = null,
    val message: String? = null,
)
