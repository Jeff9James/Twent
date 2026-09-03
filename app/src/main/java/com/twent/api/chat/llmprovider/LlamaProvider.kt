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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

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
        if (android.os.Build.VERSION.SDK_INT < 29) {
            return@withContext Result.failure(Exception("Local Intelligence requires Android 9+ (API 29). Device is API ${android.os.Build.VERSION.SDK_INT}"))
        }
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
                val (roles, contents) = buildSanitizedHistory(chatHistory, message)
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

        if (android.os.Build.VERSION.SDK_INT < 29) {
            emit("${context.getString(R.string.llama_error_prefix)}: Local Intelligence requires Android 9+ (API 29) — this device is API ${android.os.Build.VERSION.SDK_INT}")
            return@stream
        }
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

        // ── DEFENSE-IN-DEPTH: sanitize history even if upstream fast-path was bypassed ──
        val (roles, contents) = buildSanitizedHistory(chatHistory, message)

        var prompt: String? = withContext(Dispatchers.IO) {
            s.applyChatTemplate(roles, contents, true)
        }
        if (prompt.isNullOrBlank()) {
            AppLogger.w(TAG, "chat template missing -> raw prompt fallback for hi")
            prompt = message
        }
        // Truncate prompt if token count would overflow n_ctx (PocketPal gospel: keep prompt < n_ctx * 0.75)
        val finalPrompt = withContext(Dispatchers.IO) {
            truncatePromptIfNeeded(s, prompt!!, contextSize)
        }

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

        AppLogger.d(TAG, "start llama.cpp history=${chatHistory.size} sanitized=${roles.size} threads=$threadCount, n_ctx=$contextSize maxNew=$clampedMax promptChars=${finalPrompt.length} tokens=$_inputTokenCount")

        val outputSeen = AtomicBoolean(false)
        val outputTokenCount = AtomicInteger(0)
        val channel = Channel<String>(Channel.UNLIMITED)
        var nativeSuccess = true
        var ttftMs: Long = -1
        val startNs = System.nanoTime()

        val producer = kotlinx.coroutines.CoroutineScope(kotlin.coroutines.coroutineContext + Dispatchers.IO).launch {
            try {
                val ok = s.generateStream(finalPrompt, clampedMax) { token ->
                    if (isCancelled) return@generateStream false
                    outputSeen.set(true)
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

        // TTFT watchdog: PocketPal-style 45s but ToolNeuron uses 30s. If no token in 30s, abort native.
        val watchdog = kotlinx.coroutines.CoroutineScope(kotlin.coroutines.coroutineContext).launch {
            kotlinx.coroutines.delay(30_000)
            if (!outputSeen.get() && !isCancelled) {
                AppLogger.w(TAG, "TTFT timeout 30s — no token yet promptChars=${finalPrompt.length} tokens=$_inputTokenCount history=${chatHistory.size}. Cancelling native.")
                isCancelled = false // don't mark user-cancel, but abort native to unblock
                synchronized(sessionLock) { session?.cancel() }
                // Also close channel so consumer can emit error (native may still be stuck, channel close unblocks for-loop)
                channel.close()
            }
        }

        for (token in channel) {
            if (ttftMs < 0) ttftMs = (System.nanoTime() - startNs) / 1_000_000
            if (isCancelled) break
            val c = outputTokenCount.incrementAndGet()
            _outputTokenCount = c
            emit(token)
            kotlin.runCatching { onTokensUpdated(_inputTokenCount, 0, _outputTokenCount) }
        }
        watchdog.cancel()

        // Don't block forever on native - give it 2s to finish after channel closed, else abandon (native thread will be interrupted via cancel flag)
        withTimeoutOrNull(2000) { producer.join() }
        if (producer.isActive) {
            AppLogger.w(TAG, "producer still active after 2s post-channel-close — abandoning (native may be decoding heavy prompt, cancel already sent)")
            producer.cancel()
        }

        if (ttftMs >= 0) AppLogger.d(TAG, "TTFT ${ttftMs}ms, tokens=${outputTokenCount.get()}")
        val timedOut = outputTokenCount.get() == 0 && ttftMs < 0
        val success = if (timedOut) false else nativeSuccess

        if (!success && !isCancelled) {
            val reason = if (timedOut) "TTFT timeout (model may be too large for device or prompt overflow). Try a smaller model or reduce context size."
            else LlamaSession.getUnavailableReason().ifBlank { context.getString(R.string.llama_error_inference_failed) }
            AppLogger.w(TAG, "inference failed timedOut=$timedOut nativeSuccess=$nativeSuccess tokens=${outputTokenCount.get()}")
            kotlin.runCatching { onNonFatalError(reason) }
            emit("\n\n${context.getString(R.string.llama_error_inference_tag)}")
        }

        AppLogger.i(TAG, "llama.cppdone, outputtoken: ${_outputTokenCount} nativeSuccess=$nativeSuccess timedOut=$timedOut")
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

    /** Build sanitized roles/contents: strip heavy system, clip long turns, cap history for local n_ctx */
    private fun buildSanitizedHistory(
        chatHistory: List<Pair<String, String>>,
        message: String
    ): Pair<List<String>, List<String>> {
        // Keep only meaningful turns, strip heavy system (>500 chars) -> replace with minimal
        val filtered = mutableListOf<Pair<String, String>>()
        for ((role, content) in chatHistory) {
            if (role == "system" && content.length > 500) continue
            val clipped = if (content.length > 4000) content.take(4000) else content
            filtered.add(role to clipped)
        }
        // If no system at all, inject minimal (PocketPal gospel) — but only if caller didn't already sanitize
        val hasSystem = filtered.any { it.first == "system" }
        val withSystem = if (!hasSystem) {
            mutableListOf("system" to "You are a helpful assistant.") .also { it.addAll(filtered) }
        } else filtered

        // Cap total turns to 16 recent non-system (keep system + last 16) to fit 4096 ctx even for 0.5B
        val capped = if (withSystem.size > 17) {
            val sys = withSystem.filter { it.first == "system" }.take(1)
            val nonSys = withSystem.filter { it.first != "system" }.takeLast(16)
            sys + nonSys
        } else withSystem

        val roles = ArrayList<String>(capped.size + 1)
        val contents = ArrayList<String>(capped.size + 1)
        for ((role, content) in capped) {
            roles.add(role)
            contents.add(content)
        }
        roles.add("user")
        contents.add(message)
        return roles to contents
    }

    /** Truncate prompt token-wise if it would overflow context (keep 75% of n_ctx for prompt, 25% for generation) */
    private fun truncatePromptIfNeeded(session: LlamaSession, prompt: String, nCtx: Int): String {
        val maxPromptTokens = (nCtx * 0.75).toInt().coerceAtLeast(512)
        return try {
            val tok = session.countTokens(prompt)
            if (tok <= maxPromptTokens) return prompt
            AppLogger.w(TAG, "prompt tokens $tok > $maxPromptTokens (n_ctx=$nCtx) — truncating (gospel: PocketPal context fitting)")
            // Binary search truncate by chars (approx 4 chars/token)
            var lo = 0
            var hi = prompt.length
            var best = prompt.take((maxPromptTokens * 3.5).toInt().coerceAtMost(prompt.length))
            // Fast path: iteratively trim head (keep tail which has user message) until it fits
            var candidate = prompt
            // Keep system head + tail: drop middle turns first
            // Simple: take last N chars that fit
            val approxChars = (maxPromptTokens * 3.5).toInt()
            if (prompt.length > approxChars) {
                candidate = prompt.takeLast(approxChars)
                // Ensure we keep from a turn boundary if possible
                val nl = candidate.indexOf("\n")
                if (nl in 1..500) candidate = candidate.substring(nl + 1)
            }
            // Verify token count
            var cTok = session.countTokens(candidate)
            var iter = 0
            while (cTok > maxPromptTokens && candidate.length > 200 && iter < 5) {
                candidate = candidate.takeLast((candidate.length * 0.85).toInt())
                cTok = session.countTokens(candidate)
                iter++
            }
            AppLogger.d(TAG, "truncated prompt $tok -> $cTok tokens, chars ${prompt.length} -> ${candidate.length}")
            candidate
        } catch (e: Exception) {
            AppLogger.w(TAG, "truncatePromptIfNeeded failed: ${e.message}")
            prompt
        }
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
