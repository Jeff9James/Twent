package com.twent.api.chat.llmprovider

import android.content.Context
import android.os.Environment
import android.util.Base64
import com.twent.R
import com.twent.util.AppLogger
import com.twent.util.FFmpegUtil
import com.twent.util.ImagePoolManager
import com.twent.util.MediaPoolManager
import com.ai.assistance.mnn.MNNLlmSession
import com.twent.data.model.ApiProviderType
import com.twent.data.model.ModelOption
import com.twent.data.model.ModelParameter
import com.twent.data.model.ParameterValueType
import com.twent.data.model.ToolPrompt
import com.twent.util.stream.Stream
import com.twent.util.stream.stream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 */
class MNNProvider(
    private val context: Context,
    private val modelName: String,  // modelfilename（e.g. "Qwen2-1.5B-Instruct-MNN"）
    private val forwardType: Int,
    private val threadCount: Int,
    private val providerType: ApiProviderType = ApiProviderType.MNN,
    private val enableToolCall: Boolean = false, // yesnoenableTool Callinterface（localnotactuallynow）
    private val supportsVision: Boolean = false,
    private val supportsAudio: Boolean = false,
    private val supportsVideo: Boolean = false
) : AIService {

    companion object {
        private const val TAG = "MNNProvider"
        
        /**
         * according tomodelnamegetmodeldirectorypath
         */
        fun getModelDir(_context: Context, modelName: String): String {
            val modelsDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "Operit/models/mnn"
            )
            return File(modelsDir, modelName).absolutePath
        }
    }

    // MNN LLM Session instance
    private var llmSession: MNNLlmSession? = null

    private var cachedModelMaxAllTokens: Int? = null
    private var cachedModelIsVisual: Boolean? = null
    private var cachedModelIsAudio: Boolean? = null

    private var _inputTokenCount = 0
    private var _outputTokenCount = 0
    private var _cachedInputTokenCount = 0

    @Volatile
    private var isCancelled = false

    override val inputTokenCount: Int
        get() = _inputTokenCount

    override val outputTokenCount: Int
        get() = _outputTokenCount

    override val cachedInputTokenCount: Int
        get() = _cachedInputTokenCount

    override val providerModel: String
        get() = "${providerType.name}:$modelName"

    override fun resetTokenCounts() {
        _inputTokenCount = 0
        _outputTokenCount = 0
        _cachedInputTokenCount = 0
    }

    override fun cancelStreaming() {
        isCancelled = true
        
        llmSession?.cancel()
        
        AppLogger.d(TAG, "cancelledMNN（alreadynotifylevelinterrupt）")
    }

    /**
     * initialize MNN LLM model
     */
    private suspend fun initModel(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (llmSession == null) {
                AppLogger.d(TAG, "initializeMNN LLMmodel: $modelName")
                
                // getmodeldirectory
                val modelDir = getModelDir(context, modelName)
                AppLogger.d(TAG, "modeldirectory: $modelDir")
                
                val modelDirFile = File(modelDir)
                if (!modelDirFile.exists() || !modelDirFile.isDirectory) {
                    return@withContext Result.failure(
                        Exception(context.getString(R.string.mnn_model_dir_not_exist, modelDir))
                    )
                }

                val configFile = File(modelDir, "llm_config.json")
                if (!configFile.exists()) {
                    return@withContext Result.failure(
                        Exception(context.getString(R.string.mnn_config_not_exist, configFile.absolutePath))
                    )
                }

                val backendType = when (forwardType) {
                    0 -> "cpu"
                    3 -> "opencl"
                    4 -> "auto"
                    6 -> "opengl"
                    7 -> "vulkan"
                    else -> {
                        AppLogger.w(TAG, "unknown forwardType: $forwardType，usingdefault CPU")
                        "cpu"
                    }
                }
                
                AppLogger.d(TAG, "createMNN LLMsession，back: $backendType, thread: $threadCount")
                
                val memoryMode = if (backendType in listOf("vulkan", "opencl", "opengl")) {
                    "normal"
                } else {
                    "low"
                }
                
                AppLogger.d(TAG, "memorymode: $memoryMode (back: $backendType)")
                
                val cacheDir = File(context.cacheDir, "mnn_cache")
                if (!cacheDir.exists()) {
                    val created = cacheDir.mkdirs()
                    AppLogger.d(TAG, "createMNNcachedirectory: $created")
                }
                AppLogger.d(TAG, "MNNcachedirectory: ${cacheDir.absolutePath}")
                AppLogger.d(TAG, "cachedirectoryin: ${cacheDir.exists()}, can: ${cacheDir.canWrite()}")
                
                llmSession = MNNLlmSession.create(
                    modelDir = modelDir,
                    backendType = backendType,
                    threadNum = threadCount,
                    precision = "low",      // usinglowwithcan
                    memory = memoryMode,    // according tobackselectmemorymode
                    tmpPath = cacheDir.absolutePath  // cachedirectory
                )
                
                if (llmSession == null) {
                    return@withContext Result.failure(
                        Exception(context.getString(R.string.mnn_cannot_create_session))
                    )
                }

                AppLogger.i(TAG, "MNN LLMmodelinitializesuccess，back: $backendType")
            }
            Result.success(Unit)
        } catch (e: Exception) {
            AppLogger.e(TAG, "initializeMNN LLMmodelfailed", e)
            Result.failure(e)
        }
    }

    /**
     */
    private suspend fun countTokens(text: String): Int = withContext(Dispatchers.IO) {
        try {
            val session = llmSession ?: return@withContext estimateTokens(text)
            session.countTokens(text)
        } catch (e: Exception) {
            AppLogger.w(TAG, "Tokenfailed，using", e)
            estimateTokens(text)
        }
    }

    private fun readModelMaxAllTokens(modelDir: String): Int {
        return try {
            val configFile = File(modelDir, "llm_config.json")
            if (!configFile.exists()) {
                2048
            } else {
                val json = JSONObject(configFile.readText())
                json.optInt("max_all_tokens", 2048)
            }
        } catch (_: Exception) {
            2048
        }
    }

    private data class ModelCapabilities(
        val isVisual: Boolean,
        val isAudio: Boolean
    )

    private fun readModelCapabilities(modelDir: String): ModelCapabilities {
        val cachedVisual = cachedModelIsVisual
        val cachedAudio = cachedModelIsAudio
        if (cachedVisual != null && cachedAudio != null) {
            return ModelCapabilities(isVisual = cachedVisual, isAudio = cachedAudio)
        }

        val caps = try {
            val configFile = File(modelDir, "llm_config.json")
            if (!configFile.exists()) {
                ModelCapabilities(isVisual = false, isAudio = false)
            } else {
                val json = JSONObject(configFile.readText())
                ModelCapabilities(
                    isVisual = json.optBoolean("is_visual", false),
                    isAudio = json.optBoolean("is_audio", false)
                )
            }
        } catch (_: Exception) {
            ModelCapabilities(isVisual = false, isAudio = false)
        }

        cachedModelIsVisual = caps.isVisual
        cachedModelIsAudio = caps.isAudio
        return caps
    }

    private data class MultimodalPreprocessResult(
        val text: String,
        val tempFiles: List<File>
    )

    private fun ensureMultimodalWorkDir(): File {
        val dir = File(context.cacheDir, "mnn_multimodal")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    private fun extForMimeType(mimeType: String): String {
        val mt = mimeType.lowercase().substringBefore(';')
        return when (mt) {
            "image/png" -> "png"
            "image/jpeg", "image/jpg" -> "jpg"
            "image/webp" -> "webp"
            "image/gif" -> "gif"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/wav", "audio/x-wav" -> "wav"
            "audio/ogg", "audio/opus" -> "ogg"
            "audio/webm" -> "webm"
            "video/mp4" -> "mp4"
            "video/webm" -> "webm"
            "video/ogg" -> "ogv"
            else -> mt.substringAfter('/', "bin").ifBlank { "bin" }
        }
    }

    private fun writeBase64ToTempFile(base64: String, mimeType: String, prefix: String): File? {
        if (base64.isBlank()) return null
        val dir = ensureMultimodalWorkDir()
        val ext = extForMimeType(mimeType)
        val out = File(dir, "${prefix}_${System.currentTimeMillis()}_${kotlin.random.Random.nextInt(0, Int.MAX_VALUE)}.$ext")
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            FileOutputStream(out).use { it.write(bytes) }
            out
        } catch (e: Exception) {
            AppLogger.e(TAG, "manytemporaryfilefailed: mimeType=$mimeType", e)
            runCatching { out.delete() }
            null
        }
    }

    private fun transcodeToWav16kMono(input: File): File? {
        val dir = ensureMultimodalWorkDir()
        val out = File(dir, "audio_${System.currentTimeMillis()}_${kotlin.random.Random.nextInt(0, Int.MAX_VALUE)}.wav")
        val inPath = "\"" + input.absolutePath.replace("\"", "\\\"") + "\""
        val outPath = "\"" + out.absolutePath.replace("\"", "\\\"") + "\""
        val ok = FFmpegUtil.executeCommand("-y -i $inPath -vn -ac 1 -ar 16000 -f wav $outPath")
        if (!ok || !out.exists() || out.length() <= 0) {
            runCatching { out.delete() }
            return null
        }
        return out
    }

    private fun extractVideoFrame(input: File): File? {
        val dir = ensureMultimodalWorkDir()
        val out = File(dir, "frame_${System.currentTimeMillis()}_${kotlin.random.Random.nextInt(0, Int.MAX_VALUE)}.jpg")
        val inPath = "\"" + input.absolutePath.replace("\"", "\\\"") + "\""
        val outPath = "\"" + out.absolutePath.replace("\"", "\\\"") + "\""
        val ok = FFmpegUtil.executeCommand("-y -i $inPath -frames:v 1 -vf scale='min(640,iw)':-2 $outPath")
        if (!ok || !out.exists() || out.length() <= 0) {
            runCatching { out.delete() }
            return null
        }
        return out
    }

    private fun preprocessMultimodalText(
        raw: String,
        modelDir: String
    ): MultimodalPreprocessResult {
        if (raw.isBlank()) return MultimodalPreprocessResult(raw, emptyList())

        val caps = readModelCapabilities(modelDir)
        val allowVision = supportsVision && caps.isVisual
        val allowAudio = supportsAudio && caps.isAudio
        val allowVideo = supportsVideo && (caps.isAudio || caps.isVisual)

        val tempFiles = mutableListOf<File>()
        val imageCache = mutableMapOf<String, String>()
        val mediaCache = mutableMapOf<String, String>()

        fun imagePathFor(id: String): String? {
            if (id == "error") return null
            imageCache[id]?.let { return it }
            val data = ImagePoolManager.getImage(id) ?: return null
            val file = writeBase64ToTempFile(data.base64, data.mimeType, "img") ?: return null
            tempFiles.add(file)
            val path = file.absolutePath
            imageCache[id] = path
            return path
        }

        fun mediaPathFor(id: String): Pair<String, String>? {
            if (id == "error") return null
            mediaCache[id]?.let { return it to "" }
            val data = MediaPoolManager.getMedia(id) ?: return null
            val file = writeBase64ToTempFile(data.base64, data.mimeType, "media") ?: return null
            tempFiles.add(file)
            mediaCache[id] = file.absolutePath
            return file.absolutePath to data.mimeType
        }

        var text = raw

        text = MediaLinkParser.replaceImageLinks(text) { id ->
            if (!allowVision) {
                ""
            } else {
                val path = imagePathFor(id)
                if (path == null) "" else "<img>$path</img>"
            }
        }

        text = MediaLinkParser.replaceMediaLinks(text) { type, id ->
            if (type == "audio") {
                if (!allowAudio) return@replaceMediaLinks ""
                val (path, _) = mediaPathFor(id) ?: return@replaceMediaLinks ""
                val file = File(path)
                val wav = transcodeToWav16kMono(file)
                if (wav != null) {
                    tempFiles.add(wav)
                    "<audio>${wav.absolutePath}</audio>"
                } else {
                    "<audio>$path</audio>"
                }
            } else {
                if (!allowVideo) return@replaceMediaLinks ""
                val (path, _) = mediaPathFor(id) ?: return@replaceMediaLinks ""
                val file = File(path)
                val parts = mutableListOf<String>()
                if (caps.isVisual && allowVision) {
                    val frame = extractVideoFrame(file)
                    if (frame != null) {
                        tempFiles.add(frame)
                        parts.add("<img>${frame.absolutePath}</img>")
                    }
                }
                if (caps.isAudio && allowAudio) {
                    val wav = transcodeToWav16kMono(file)
                    if (wav != null) {
                        tempFiles.add(wav)
                        parts.add("<audio>${wav.absolutePath}</audio>")
                    }
                }
                parts.joinToString("")
            }
        }

        return MultimodalPreprocessResult(text = text, tempFiles = tempFiles)
    }

    private fun trimHistoryToTokenBudget(
        session: MNNLlmSession,
        history: List<Pair<String, String>>,
        maxPromptTokens: Int
    ): List<Pair<String, String>> {
        if (history.isEmpty()) return history

        val systemPrefixCount = if (history.first().first == "system") 1 else 0

        val fullTokens = kotlin.runCatching { session.countTokensWithHistory(history) }.getOrDefault(Int.MAX_VALUE)
        if (fullTokens <= maxPromptTokens) return history

        if (history.size <= systemPrefixCount + 1) {
            if (systemPrefixCount == 1) {
                val withoutSystem = history.drop(1)
                val withoutSystemTokens = kotlin.runCatching { session.countTokensWithHistory(withoutSystem) }.getOrDefault(Int.MAX_VALUE)
                if (withoutSystemTokens <= maxPromptTokens) {
                    return withoutSystem
                }
            }
            return history
        }

        var low = systemPrefixCount
        var high = history.size - 1
        while (low < high) {
            val mid = (low + high) / 2
            val candidate = ArrayList<Pair<String, String>>(history.size - (mid - systemPrefixCount))
            if (systemPrefixCount == 1) {
                candidate.add(history[0])
            }
            for (i in mid until history.size) {
                candidate.add(history[i])
            }

            val tokens = kotlin.runCatching { session.countTokensWithHistory(candidate) }.getOrDefault(Int.MAX_VALUE)
            if (tokens > maxPromptTokens) {
                low = mid + 1
            } else {
                high = mid
            }
        }

        val trimmed = ArrayList<Pair<String, String>>(history.size - (low - systemPrefixCount))
        if (systemPrefixCount == 1) {
            trimmed.add(history[0])
        }
        for (i in low until history.size) {
            trimmed.add(history[i])
        }

        if (systemPrefixCount == 1) {
            val trimmedTokens = kotlin.runCatching { session.countTokensWithHistory(trimmed) }.getOrDefault(Int.MAX_VALUE)
            if (trimmedTokens > maxPromptTokens) {
                val withoutSystem = trimmed.drop(1)
                val withoutSystemTokens = kotlin.runCatching { session.countTokensWithHistory(withoutSystem) }.getOrDefault(Int.MAX_VALUE)
                if (withoutSystemTokens <= maxPromptTokens) {
                    return withoutSystem
                }
            }
        }

        return trimmed
    }

    /**
     */
    private fun estimateTokens(text: String): Int {
        return (text.length / 4).coerceAtLeast(1)
    }

    /**
     */
    private fun buildPrompt(
        message: String,
        chatHistory: List<Pair<String, String>>
    ): String {
        val promptBuilder = StringBuilder()
        
        for ((role, content) in chatHistory) {
            when (role.lowercase()) {
                "user" -> promptBuilder.append(context.getString(R.string.mnn_user_prompt, content))
                "assistant" -> promptBuilder.append(context.getString(R.string.mnn_assistant_prompt, content))
                "system" -> promptBuilder.append(context.getString(R.string.mnn_system_prompt, content))
                else -> promptBuilder.append("$role: $content\n")
            }
        }

        // addcurrentmessage
        promptBuilder.append(context.getString(R.string.mnn_message_format, message))
        promptBuilder.append(context.getString(R.string.mnn_assistant))
        
        return promptBuilder.toString()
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

        val requestTempFiles = mutableListOf<File>()

        try {
            // initializemodel
            val initResult = initModel()
            if (initResult.isFailure) {
                emit(context.getString(R.string.mnn_generic_error, initResult.exceptionOrNull()?.message ?: ""))
                return@stream
            }

            val session = llmSession ?: run {
                emit(context.getString(R.string.mnn_session_not_initialized))
                return@stream
            }

            try {
                session.setThinkingMode(enableThinking)
                AppLogger.d(TAG, "Thinking mode set to: $enableThinking")
            } catch (e: Exception) {
                AppLogger.w(TAG, "Failed to set thinking mode (model may not support it): ${e.message}")
            }

            applyModelParameters(session, modelParameters)

            if (message.isBlank()) {
                AppLogger.d(TAG, "messagefornull，skipprocess")
                return@stream
            }

            val fullHistory = chatHistory.toMutableList().apply { add("user" to message) }

            val modelDir = getModelDir(context, modelName)
            val maxAllTokens = cachedModelMaxAllTokens ?: readModelMaxAllTokens(modelDir).also { cachedModelMaxAllTokens = it }

            val multimodalHistory = fullHistory.map { (role, content) ->
                val processed = preprocessMultimodalText(content, modelDir)
                requestTempFiles.addAll(processed.tempFiles)
                role to processed.text
            }

            val requestedMaxNewTokens = modelParameters
                .find { it.name == "max_tokens" }
                ?.let { (it.currentValue as? Number)?.toInt() }
                ?: -1
            val effectiveMaxNewTokens = (if (requestedMaxNewTokens > 0) requestedMaxNewTokens else 512).coerceAtMost(8192)
            val maxPromptTokens = (maxAllTokens - effectiveMaxNewTokens).coerceAtLeast(128)

            val safeHistory = trimHistoryToTokenBudget(session, multimodalHistory, maxPromptTokens)

            _inputTokenCount = kotlin.runCatching { session.countTokensWithHistory(safeHistory) }
                .getOrElse { countTokens(buildPrompt(message, chatHistory)) }
            onTokensUpdated(_inputTokenCount, 0, 0)

            AppLogger.d(TAG, "startMNN LLM，historymessage: ${multimodalHistory.size}, thinkingmode: $enableThinking")

            var outputTokenCount = 0
            val success = session.generateStream(safeHistory, requestedMaxNewTokens) { token ->
                if (isCancelled) {
                    false  // stopdone
                } else {
                    outputTokenCount += 1
                    _outputTokenCount = outputTokenCount
                    
                    // send token
                    runBlocking { emit(token) }
                    
                    kotlin.runCatching {
                        kotlinx.coroutines.runBlocking {
                            onTokensUpdated(_inputTokenCount, 0, _outputTokenCount)
                        }
                    }
                    
                    true  // continuedone
                }
            }

            if (!success && !isCancelled) {
                emit(context.getString(R.string.mnn_reasoning_error))
            }

            AppLogger.i(TAG, "MNN LLMdone，outputtoken: $_outputTokenCount")

        } catch (e: Exception) {
            AppLogger.e(TAG, "sendmessagewhenoutwrong", e)
            emit(context.getString(R.string.mnn_generic_error, e.message ?: ""))
        } finally {
            requestTempFiles.forEach { file ->
                runCatching { file.delete() }
            }
        }
    }

    override suspend fun testConnection(context: Context): Result<String> = withContext(Dispatchers.IO) {
        try {
            // checkmodelname
            if (modelName.isEmpty()) {
                return@withContext Result.failure(Exception(context.getString(R.string.mnn_model_not_configured)))
            }

            // getmodeldirectory
            val modelDir = getModelDir(context, modelName)
            val modelDirFile = File(modelDir)

            if (!modelDirFile.exists() || !modelDirFile.isDirectory) {
                return@withContext Result.failure(
                    Exception(context.getString(R.string.mnn_model_dir_missing, modelDir))
                )
            }

            val totalSize = modelDirFile.listFiles()?.sumOf { it.length() } ?: 0L

            val modelFile = File(modelDir, "llm.mnn")
            val weightFile = File(modelDir, "llm.mnn.weight")
            val configFile = File(modelDir, "llm_config.json")
            val tokenizerFile = File(modelDir, "tokenizer.txt")

            val fileStatus = buildString {
                appendLine(context.getString(R.string.mnn_file_status))
                appendLine("- llm.mnn: ${if (modelFile.exists()) "✓" else "✗"}")
                appendLine("- llm.mnn.weight: ${if (weightFile.exists()) "✓" else "✗"}")
                appendLine("- llm_config.json: ${if (configFile.exists()) "✓" else "✗"}")
                appendLine("- tokenizer.txt: ${if (tokenizerFile.exists()) "✓" else "✗"}")
            }

            val initResult = initModel()
            if (initResult.isFailure) {
                return@withContext Result.failure(
                    initResult.exceptionOrNull() ?: Exception(context.getString(R.string.mnn_init_failed))
                )
            }

            Result.success(context.getString(R.string.mnn_connection_success, modelName, modelDir, formatFileSize(totalSize), fileStatus))
        } catch (e: Exception) {
            AppLogger.e(TAG, "testfailed", e)
            Result.failure(e)
        }
    }
    
    /**
     * 
     * parametersmapdescription：
     */
    private fun applyModelParameters(session: MNNLlmSession, parameters: List<ModelParameter<*>>) {
        try {
            val configMap = mutableMapOf<String, Any>()
            
            parameters.filter { it.isEnabled }.forEach { param ->
                when (param.apiName.lowercase()) {
                    "temperature" -> {
                        (param.currentValue as? Number)?.toFloat()?.let { 
                            configMap["temperature"] = it
                        }
                    }
                    "top_p", "topp" -> {
                        (param.currentValue as? Number)?.toFloat()?.let { 
                            configMap["topP"] = it  // MNN using topP notyes top_p
                        }
                    }
                    "top_k", "topk" -> {
                        (param.currentValue as? Number)?.toInt()?.let { 
                            configMap["topK"] = it  // MNN using topK notyes top_k
                        }
                    }
                    "min_p", "minp" -> {
                        (param.currentValue as? Number)?.toFloat()?.let { 
                            configMap["minP"] = it
                        }
                    }
                    "presence_penalty", "frequency_penalty", "repetition_penalty" -> {
                        (param.currentValue as? Number)?.toFloat()?.let { 
                            configMap["penalty"] = it
                        }
                    }
                    "max_tokens", "max_new_tokens" -> {
                        (param.currentValue as? Number)?.toInt()?.let { 
                            configMap["max_new_tokens"] = it
                        }
                    }
                    "tfsz", "tfs_z" -> {
                        (param.currentValue as? Number)?.toFloat()?.let { 
                            configMap["tfsZ"] = it
                        }
                    }
                    "typical" -> {
                        (param.currentValue as? Number)?.toFloat()?.let { 
                            configMap["typical"] = it
                        }
                    }
                    "n_gram", "ngram" -> {
                        (param.currentValue as? Number)?.toInt()?.let { 
                            configMap["n_gram"] = it
                        }
                    }
                    "ngram_factor" -> {
                        (param.currentValue as? Number)?.toFloat()?.let { 
                            configMap["ngram_factor"] = it
                        }
                    }
                    else -> {
                        if (param.isCustom) {
                            when (param.valueType) {
                                ParameterValueType.INT -> {
                                    (param.currentValue as? Number)?.toInt()?.let {
                                        configMap[param.apiName] = it
                                    }
                                }
                                ParameterValueType.FLOAT -> {
                                    (param.currentValue as? Number)?.toFloat()?.let {
                                        configMap[param.apiName] = it
                                    }
                                }
                                ParameterValueType.BOOLEAN -> {
                                    (param.currentValue as? Boolean)?.let {
                                        configMap[param.apiName] = it
                                    }
                                }
                                ParameterValueType.STRING -> {
                                    configMap[param.apiName] = param.currentValue.toString()
                                }
                                ParameterValueType.OBJECT -> {
                                    val raw = param.currentValue.toString().trim()
                                    val parsed: Any? = try {
                                        when {
                                            raw.startsWith("{") -> JSONObject(raw)
                                            raw.startsWith("[") -> JSONArray(raw)
                                            else -> null
                                        }
                                    } catch (e: Exception) {
                                        AppLogger.w(TAG, "customOBJECTparametersparsefailed: ${param.apiName}", e)
                                        null
                                    }
                                    if (parsed != null) {
                                        configMap[param.apiName] = parsed
                                    } else {
                                        configMap[param.apiName] = raw
                                    }
                                }
                            }
                        }
                    }
                }
            }
            
            if (configMap.isNotEmpty()) {
                val configJson = buildString {
                    append("{")
                    configMap.entries.forEachIndexed { index, entry ->
                        if (index > 0) append(",")
                        append("\"${entry.key}\":")
                        when (val value = entry.value) {
                            is JSONObject -> append(value.toString())
                            is JSONArray -> append(value.toString())
                            is String -> append("\"$value\"")
                            is Number -> append(value)
                            is Boolean -> append(value)
                            else -> append("\"$value\"")
                        }
                    }
                    append("}")
                }
                
                AppLogger.d(TAG, "appmodelparameters: $configJson")
                val success = session.setConfig(configJson)
                if (!success) {
                    AppLogger.w(TAG, "partialmodelparameterssettingsfailed")
                }
            } else {
                AppLogger.d(TAG, "enablemodelparametersneedwantapp")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "appmodelparameterswhenoutwrong", e)
        }
    }
    
    /**
     * 
     * forwardType map:
     * - 0 -> "cpu"
     * - 3 -> "opencl" 
     * - 4 -> "auto"
     * - 6 -> "opengl"
     * - 7 -> "vulkan"
     */
    
    /**
     * formatfilelargesmall
     */
    private fun formatFileSize(sizeBytes: Long): String {
        return when {
            sizeBytes < 1024 -> "$sizeBytes B"
            sizeBytes < 1024 * 1024 -> String.format("%.2f KB", sizeBytes / 1024.0)
            sizeBytes < 1024 * 1024 * 1024 -> String.format("%.2f MB", sizeBytes / (1024.0 * 1024.0))
            else -> String.format("%.2f GB", sizeBytes / (1024.0 * 1024.0 * 1024.0))
        }
    }

    override suspend fun calculateInputTokens(
        message: String,
        chatHistory: List<Pair<String, String>>,
        availableTools: List<ToolPrompt>?
    ): Int {
        val initResult = initModel()
        if (initResult.isFailure) {
            val prompt = buildPrompt(message, chatHistory)
            return countTokens(prompt)
        }

        val session = llmSession ?: run {
            val prompt = buildPrompt(message, chatHistory)
            return countTokens(prompt)
        }

        val modelDir = getModelDir(context, modelName)
        val maxAllTokens = cachedModelMaxAllTokens ?: readModelMaxAllTokens(modelDir).also { cachedModelMaxAllTokens = it }

        val fullHistory = chatHistory.toMutableList().apply {
            if (message.isNotBlank()) {
                add("user" to message)
            }
        }

        val maxPromptTokens = (maxAllTokens - 512).coerceAtLeast(128)
        val safeHistory = trimHistoryToTokenBudget(session, fullHistory, maxPromptTokens)
        return kotlin.runCatching { session.countTokensWithHistory(safeHistory) }
            .getOrElse {
                val prompt = buildPrompt(message, chatHistory)
                countTokens(prompt)
            }
    }

    override suspend fun getModelsList(context: Context): Result<List<ModelOption>> {
        return ModelListFetcher.getMnnLocalModels(context)
    }

    /**
     */
    override fun release() {
        try {
            llmSession?.release()
            llmSession = null
            AppLogger.d(TAG, "MNN LLMalreadyrelease")
        } catch (e: Exception) {
            AppLogger.e(TAG, "releasewhenoutwrong", e)
        }
    }
}

