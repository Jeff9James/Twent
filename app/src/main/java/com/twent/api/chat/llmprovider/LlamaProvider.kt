package com.twent.api.chat.llmprovider

import android.content.Context
import com.ai.assistance.llama.LlamaSession
import com.twent.R
import com.twent.data.model.ApiProviderType
import com.twent.data.model.ModelOption
import com.twent.data.model.ModelParameter
import com.twent.data.model.ToolPrompt
import com.twent.util.AppLogger
import com.twent.util.stream.Stream
import com.twent.util.stream.stream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class LlamaProvider(
    private val context: Context,
    private val modelName: String,
    private val threadCount: Int,
    private val contextSize: Int,
    private val providerType: ApiProviderType = ApiProviderType.LLAMA_CPP
) : AIService {

    companion object {
        private const val TAG = "LlamaProvider"

        fun getModelsDir(): File {
            return File(
                com.twent.util.TwentPaths.downloadsDir(),
                "models/llama"
            )
        }

        fun getModelFile(_context: Context, modelName: String): File {
            return File(getModelsDir(), modelName)
        }
    }

    private var _inputTokenCount: Int = 0
    private var _outputTokenCount: Int = 0
    private var _cachedInputTokenCount: Int = 0

    @Volatile
    private var isCancelled = false

    private val sessionLock = Any()
    private var session: LlamaSession? = null

    override val inputTokenCount: Int
        get() = _inputTokenCount

    override val cachedInputTokenCount: Int
        get() = _cachedInputTokenCount

    override val outputTokenCount: Int
        get() = _outputTokenCount

    override val providerModel: String
        get() = "${providerType.name}:$modelName"

    override fun resetTokenCounts() {
        _inputTokenCount = 0
        _outputTokenCount = 0
        _cachedInputTokenCount = 0
    }

    override fun cancelStreaming() {
        isCancelled = true
        synchronized(sessionLock) {
            session?.cancel()
        }
    }

    override fun release() {
        synchronized(sessionLock) {
            session?.release()
            session = null
        }
    }

    override suspend fun getModelsList(context: Context): Result<List<ModelOption>> {
        return ModelListFetcher.getLlamaLocalModels(context)
    }

    override suspend fun testConnection(context: Context): Result<String> = withContext(Dispatchers.IO) {
        if (!LlamaSession.isAvailable()) {
            return@withContext Result.failure(Exception(LlamaSession.getUnavailableReason()))
        }

        val modelFile = getModelFile(context, modelName)
        if (!modelFile.exists()) {
            return@withContext Result.failure(Exception(context.getString(R.string.llama_error_model_file_not_exist, modelFile.absolutePath)))
        }

        val testSession = LlamaSession.createOptimized(
            pathModel = modelFile.absolutePath,
            nThreads = threadCount.coerceAtLeast(1),
            nCtx = contextSize.coerceIn(512, 8192),
            nGpuLayers = 0,
            useMmap = true,
            useMlock = false
        ) ?: return@withContext Result.failure(Exception(context.getString(R.string.llama_error_create_session_failed)))

        testSession.release()
        Result.success("llama.cpp backend is available (native ready).")
    }

    override suspend fun calculateInputTokens(
        message: String,
        chatHistory: List<Pair<String, String>>,
        availableTools: List<ToolPrompt>?
    ): Int {
        return withContext(Dispatchers.IO) {
            kotlin.runCatching {
                val s = ensureSessionLocked()
                if (s == null) return@runCatching null

                val roles = ArrayList<String>(chatHistory.size + 1)
                val contents = ArrayList<String>(chatHistory.size + 1)
                for ((role, content) in chatHistory) {
                    roles.add(role)
                    contents.add(content)
                }
                roles.add("user")
                contents.add(message)

                val prompt = s.applyChatTemplate(roles, contents, true)
                    ?: return@runCatching null

                s.countTokens(prompt)
            }.getOrNull() ?: 0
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
        isCancelled = false

        if (!LlamaSession.isAvailable()) {
            emit("${context.getString(R.string.llama_error_prefix)}: ${LlamaSession.getUnavailableReason()}")
            return@stream
        }

        val modelFile = getModelFile(context, modelName)
        if (!modelFile.exists()) {
            emit("${context.getString(R.string.llama_error_prefix)}: ${context.getString(R.string.llama_error_model_file_not_exist, modelFile.absolutePath)}")
            return@stream
        }
        if (!isValidGgufHeader(modelFile)) {
            emit("${context.getString(R.string.llama_error_prefix)}: Invalid GGUF file (download corrupted or gated model HTML — delete and re-download). Path: ${modelFile.absolutePath}")
            return@stream
        }

        val s = withContext(Dispatchers.IO) {
            ensureSessionLocked()
        }
        if (s == null) {
            emit(context.getString(R.string.llama_error_session_create_failed))
            return@stream
        }

        val roles = ArrayList<String>(chatHistory.size + 1)
        val contents = ArrayList<String>(chatHistory.size + 1)
        for ((role, content) in chatHistory) {
            roles.add(role)
            contents.add(content)
        }
        roles.add("user")
        contents.add(message)

        var prompt: String? = withContext(Dispatchers.IO) {
            s.applyChatTemplate(roles, contents, true)
        }
        if (prompt.isNullOrBlank()) {
            // Gospel fallback (ToolNeuron gguf_lib + PocketPal MustacheRenderer): when GGUF has no chat template
            // llama_chat_apply_template returns null. PocketPal then uses raw concat / Jinja fallback.
            // We must not error on base models — use plain user message.
            AppLogger.w(TAG, "chat template missing -> raw prompt fallback for hi")
            prompt = message
        }
        val finalPrompt = prompt!!

        val temperature = modelParameters
            .firstOrNull { it.id == "temperature" && it.isEnabled }
            ?.let { (it.currentValue as? Number)?.toFloat() }
            ?: 0.7f
        val topP = modelParameters
            .firstOrNull { it.id == "top_p" && it.isEnabled }
            ?.let { (it.currentValue as? Number)?.toFloat() }
            ?: 0.95f
        val topK = modelParameters
            .firstOrNull { it.id == "top_k" && it.isEnabled }
            ?.let { (it.currentValue as? Number)?.toInt() }
            ?: 40
        val repetitionPenalty = modelParameters
            .firstOrNull { it.id == "repetition_penalty" && it.isEnabled }
            ?.let { (it.currentValue as? Number)?.toFloat() }
            ?: 1.0f
        val frequencyPenalty = modelParameters
            .firstOrNull { it.id == "frequency_penalty" && it.isEnabled }
            ?.let { (it.currentValue as? Number)?.toFloat() }
            ?: 0.0f
        val presencePenalty = modelParameters
            .firstOrNull { it.id == "presence_penalty" && it.isEnabled }
            ?.let { (it.currentValue as? Number)?.toFloat() }
            ?: 0.0f

        withContext(Dispatchers.IO) {
            kotlin.runCatching {
                s.setSamplingParams(
                    temperature = temperature,
                    topP = topP,
                    topK = topK,
                    repetitionPenalty = repetitionPenalty,
                    frequencyPenalty = frequencyPenalty,
                    presencePenalty = presencePenalty,
                    penaltyLastN = 64
                )
            }
        }

        _inputTokenCount = kotlin.runCatching { s.countTokens(finalPrompt) }.getOrElse { 0 }
        _outputTokenCount = 0
        onTokensUpdated(_inputTokenCount, 0, 0)

        val requestedMaxNewTokens = modelParameters
            .find { it.name == "max_tokens" }
            ?.let { (it.currentValue as? Number)?.toInt() }
            ?: 512
        val clampedMax = requestedMaxNewTokens.coerceIn(32, 1024)

        AppLogger.d(TAG, "start llama.cpp history=${chatHistory.size}, threads=$threadCount, n_ctx=$contextSize maxNew=$clampedMax")

        var outputTokenCount = 0
        val channel = Channel<String>(Channel.UNLIMITED)
        var nativeSuccess = true
        var ttftMs: Long = -1
        val startNs = System.nanoTime()
        // Structured concurrency: producer is child of stream coroutine, auto-cancelled on stream cancel.
        // Use Dispatchers.IO for native blocking call.
        val producer = kotlinx.coroutines.CoroutineScope(kotlin.coroutines.coroutineContext + Dispatchers.IO).launch {
            try {
                val ok = s.generateStream(finalPrompt, clampedMax) { token ->
                    if (isCancelled) return@generateStream false
                    val res = channel.trySend(token)
                    if (!res.isSuccess) AppLogger.w(TAG, "channel trySend failed: $res")
                    true
                }
                nativeSuccess = ok
            } catch (e: Exception) {
                AppLogger.e(TAG, "generateStream threw: ${e.message}", e)
                nativeSuccess = false
            } finally {
                channel.close()
            }
        }
        // TTFT watchdog: if first token not received within 30s, close channel and surface error
        // This prevents "forever spinner" seen in PocketPal/ToolNeuron when KV overflow or template stall.
        val watchdog = kotlinx.coroutines.CoroutineScope(kotlin.coroutines.coroutineContext).launch {
            kotlinx.coroutines.delay(30_000)
            if (outputTokenCount == 0) {
                AppLogger.w(TAG, "TTFT timeout 30s — no token yet for prompt len ${finalPrompt.length}, history=${chatHistory.size}")
                channel.close()
            }
        }
        for (token in channel) {
            if (ttftMs < 0) ttftMs = (System.nanoTime() - startNs) / 1_000_000
            if (isCancelled) break
            outputTokenCount += 1
            _outputTokenCount = outputTokenCount
            emit(token)
            kotlin.runCatching { onTokensUpdated(_inputTokenCount, 0, _outputTokenCount) }
        }
        watchdog.cancel()
        try { producer.join() } catch (_: Exception) {}
        if (ttftMs >= 0) AppLogger.d(TAG, "TTFT ${ttftMs}ms, tokens=$outputTokenCount")
        // If watchdog fired and no token, treat as failure so UI shows error not silent empty.
        val timedOut = outputTokenCount == 0 && ttftMs < 0
        val success = if (timedOut) false else (nativeSuccess && !isCancelled && outputTokenCount > 0 || nativeSuccess)

        if (!success && !isCancelled) {
            kotlin.runCatching {
                onNonFatalError(context.getString(R.string.llama_error_inference_failed))
            }
            emit("\n\n${context.getString(R.string.llama_error_inference_tag)}")
        }

        AppLogger.i(TAG, "llama.cppdone，outputtoken: $_outputTokenCount")
    }

    private fun isValidGgufHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 8) return false
        return try {
            file.inputStream().use { ins ->
                val hdr = ByteArray(4)
                if (ins.read(hdr) != 4) return false
                hdr[0] == 'G'.code.toByte() && hdr[1] == 'G'.code.toByte() && hdr[2] == 'U'.code.toByte() && hdr[3] == 'F'.code.toByte()
            }
        } catch (_: Exception) { false }
    }

    private fun ensureSessionLocked(): LlamaSession? {
        synchronized(sessionLock) {
            session?.let { return it }
            val modelFile = getModelFile(context, modelName)
            if (!isValidGgufHeader(modelFile)) {
                AppLogger.w(TAG, "GGUF header invalid: ${modelFile.absolutePath} size=${modelFile.length()}")
                return null
            }
            val created = LlamaSession.createOptimized(
                pathModel = modelFile.absolutePath,
                nThreads = threadCount.coerceAtLeast(1),
                nCtx = contextSize.coerceIn(512, 8192),
                nGpuLayers = 0,
                useMmap = true,
                useMlock = false
            )?.also { it.setContextShift(true) }
            if (created == null) {
                AppLogger.w(TAG, "LlamaSession.create returned null for ${modelFile.absolutePath}")
                return null
            }
            session = created
            return created
        }
    }

}
