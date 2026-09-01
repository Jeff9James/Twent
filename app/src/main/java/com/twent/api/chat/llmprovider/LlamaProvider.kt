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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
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

        val testSession = LlamaSession.create(
            pathModel = modelFile.absolutePath,
            nThreads = threadCount,
            nCtx = contextSize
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

        val prompt = withContext(Dispatchers.IO) {
            s.applyChatTemplate(roles, contents, true)
        }
        if (prompt.isNullOrBlank()) {
            emit(context.getString(R.string.llama_error_chat_template_failed))
            return@stream
        }

        val temperature = modelParameters
            .firstOrNull { it.id == "temperature" && it.isEnabled }
            ?.let { (it.currentValue as? Number)?.toFloat() }
            ?: 1.0f
        val topP = modelParameters
            .firstOrNull { it.id == "top_p" && it.isEnabled }
            ?.let { (it.currentValue as? Number)?.toFloat() }
            ?: 1.0f
        val topK = modelParameters
            .firstOrNull { it.id == "top_k" && it.isEnabled }
            ?.let { (it.currentValue as? Number)?.toInt() }
            ?: 0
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

        _inputTokenCount = kotlin.runCatching { s.countTokens(prompt) }.getOrElse { 0 }
        _outputTokenCount = 0
        onTokensUpdated(_inputTokenCount, 0, 0)

        val requestedMaxNewTokens = modelParameters
            .find { it.name == "max_tokens" }
            ?.let { (it.currentValue as? Number)?.toInt() }
            ?: -1

        AppLogger.d(TAG, "startllama.cpp，history=${chatHistory.size}, threads=$threadCount, n_ctx=$contextSize")

        var outputTokenCount = 0
        // Bridge native blocking callback (IO thread) -> Stream collector thread
        // without deadlock: emit via runBlocking on a separate Unconfined dispatcher
        // and fire onTokensUpdated asynchronously. The native thread must not
        // hold the Stream lock while invoking suspend emit.
        val success = withContext(Dispatchers.IO) {
            try {
                s.generateStream(prompt, requestedMaxNewTokens) { token ->
                    if (isCancelled) return@generateStream false
                    outputTokenCount += 1
                    _outputTokenCount = outputTokenCount
                    // Best-effort emit: wrap to catch downstream cancellation without crashing native.
                    try {
                        kotlinx.coroutines.runBlocking { emit(token) }
                    } catch (e: Exception) {
                        AppLogger.w(TAG, "emit failed: ${e.message}")
                        return@generateStream false
                    }
                    // onTokensUpdated is UI-bound and may suspend; don't block generation on it.
                    kotlin.runCatching { kotlinx.coroutines.runBlocking { onTokensUpdated(_inputTokenCount, 0, _outputTokenCount) } }
                    true
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "generateStream threw: ${e.message}", e)
                false
            }
        }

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
            val created = LlamaSession.create(
                pathModel = modelFile.absolutePath,
                nThreads = threadCount,
                nCtx = contextSize
            )
            if (created == null) {
                AppLogger.w(TAG, "LlamaSession.create returned null for ${modelFile.absolutePath}")
                return null
            }
            session = created
            return created
        }
    }

}
