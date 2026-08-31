package com.twent.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class ApiProviderType {
        OPENAI, // OpenAI (GPT)
        OPENAI_RESPONSES, // OpenAI Responses API
        OPENAI_GENERIC, // OpenAIuniversal（customendpoint）
        ANTHROPIC, // Anthropic (Claude)
        ANTHROPIC_GENERIC, // Anthropicuniversal（customendpoint）
        GOOGLE, // Google (Gemini)
        GEMINI_GENERIC, // Geminiuniversal（customendpoint）
        BAIDU, //  ()
        ALIYUN, // inside (through)
        XUNFEI, //  (recognizeknow)
        ZHIPU, // AI (ChatGLM)
        BAICHUAN, // largemodel
        MOONSHOT, // monthdarklargemodel
        DEEPSEEK, // Deepseeklargemodel
        MISTRAL, // Mistral AI (Codestraletc.)
        SILICONFLOW, // stream
        OPENROUTER, // OpenRouter (manymodel)
        INFINIAI, // none
        ALIPAY_BAILING, // largemodel
        DOUBAO, // （model）
        LMSTUDIO, // LM Studiolocalmodelservice
        MNN, // MNNlocal
        LLAMA_CPP, // llama.cpp local
        PPINFRA, //
        KILO_GATEWAY, // Kilo AI Gateway (OpenAI)
        OPENCODE_ZEN, // OpenCode Zen API (OpenAI-compatible)
        OPENCODE_GO, // OpenCode GO alternative catalog (OpenAI-compatible)
        NVIDIA_NIMS_GATEWAY, // NVIDIA NIMS Gateway (OpenAI)
        NOUS, // Nous Research Inference API (OpenAI-compatible)
        OTHER // other（customendpoint）
}

object ModelConfigDefaults {
        const val DEFAULT_CONTEXT_LENGTH = 48.0f
        const val DEFAULT_MAX_CONTEXT_LENGTH = 128.0f
        const val DEFAULT_ENABLE_MAX_CONTEXT_MODE = false
        const val DEFAULT_SUMMARY_TOKEN_THRESHOLD = 0.70f
        const val DEFAULT_ENABLE_SUMMARY = true
        const val DEFAULT_ENABLE_SUMMARY_BY_MESSAGE_COUNT = true
        const val DEFAULT_SUMMARY_MESSAGE_COUNT_THRESHOLD = 16
}

@Serializable
data class ModelConfigData(
        val id: String,
        val name: String,

        // APIsettings
        val apiKey: String = "",
        val apiEndpoint: String = "",
        val modelName: String = "",
        val apiProviderType: ApiProviderType = ApiProviderType.OPENCODE_ZEN,

        val useMultipleApiKeys: Boolean = false, // yesnoenablemanyAPI Keymode
        val apiKeyPool: List<ApiKeyInfo> = emptyList(), // API Key
        val currentKeyIndex: Int = 0, // currentusingKey
        val keyRotationMode: String = "ROUND_ROBIN", // mode: ROUND_ROBIN / RANDOM

        // yesnoincludingcustomparameters
        val hasCustomParameters: Boolean = false,

        val maxTokensEnabled: Boolean = false,
        val temperatureEnabled: Boolean = false,
        val topPEnabled: Boolean = false,
        val topKEnabled: Boolean = false,
        val presencePenaltyEnabled: Boolean = false,
        val frequencyPenaltyEnabled: Boolean = false,
        val repetitionPenaltyEnabled: Boolean = false,

        // modelparametersvalue
        val maxTokens: Int = 4096,
        val temperature: Float = 1.0f,
        val topP: Float = 1.0f,
        val topK: Int = 0,
        val presencePenalty: Float = 0.0f,
        val frequencyPenalty: Float = 0.0f,
        val repetitionPenalty: Float = 1.0f,

        // customparametersJSONstring
        val customParameters: String = "[]",

        val contextLength: Float = ModelConfigDefaults.DEFAULT_CONTEXT_LENGTH,
        val maxContextLength: Float = ModelConfigDefaults.DEFAULT_MAX_CONTEXT_LENGTH,
        val enableMaxContextMode: Boolean = ModelConfigDefaults.DEFAULT_ENABLE_MAX_CONTEXT_MODE,
        val summaryTokenThreshold: Float = ModelConfigDefaults.DEFAULT_SUMMARY_TOKEN_THRESHOLD,
        val enableSummary: Boolean = ModelConfigDefaults.DEFAULT_ENABLE_SUMMARY,
        val enableSummaryByMessageCount: Boolean =
                ModelConfigDefaults.DEFAULT_ENABLE_SUMMARY_BY_MESSAGE_COUNT,
        val summaryMessageCountThreshold: Int =
                ModelConfigDefaults.DEFAULT_SUMMARY_MESSAGE_COUNT_THRESHOLD,

        val mnnForwardType: Int = 0, // fronttype (CPU/GPUetc.)
        val mnnThreadCount: Int = 4, // thread

        val llamaThreadCount: Int = 4, // thread
        val llamaContextSize: Int = 4096, // n_ctx
        val llamaGpuLayers: Int = 0, // 0=CPU, 99=all (n_gpu_layers)
        val llamaUseMmap: Boolean = true,
        val llamaUseMlock: Boolean = false,
        val llamaContextShift: Boolean = false,
        val llamaDraftModel: String = "", // repoId/filename or local GGUF path for speculative decoding
        val hfToken: String = "", // optional gated-model token

        // imageprocessconfiguration
        val enableDirectImageProcessing: Boolean = false, // yesnoenableimageprocess

        // audio/videoprocessconfiguration
        val enableDirectAudioProcessing: Boolean = false, // yesnoenableaudioprocess
        val enableDirectVideoProcessing: Boolean = false, // yesnoenablevideoprocess

        val enableGoogleSearch: Boolean = false, // yesnoenableGoogle Search Grounding (onlyGeminisupport)

        // Tool Callconfiguration
        val enableToolCall: Boolean = true // yesnoenableTool Callinterfacetool（usingmodeltoolXMLformat）
)

@Serializable
data class ModelConfigSummary(
        val id: String,
        val name: String,
        val modelName: String = "",
        val apiEndpoint: String = "",
        val apiProviderType: ApiProviderType = ApiProviderType.OPENCODE_ZEN,
        val modelIndex: Int = 0 // whenmodelNameincludingmanymodel（）when，selectmodel（from0start）
)

fun getModelByIndex(modelName: String, index: Int): String {
    if (modelName.isEmpty()) return ""
    val models = modelName.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    return if (index >= 0 && index < models.size) models[index] else models.getOrNull(0) ?: ""
}

/** getmodellist */
fun getModelList(modelName: String): List<String> {
    if (modelName.isEmpty()) return emptyList()
    return modelName.split(",").map { it.trim() }.filter { it.isNotEmpty() }
}

/**
 */
fun getValidModelIndex(modelName: String, requestedIndex: Int): Int {
    val modelList = getModelList(modelName)
    return if (requestedIndex >= 0 && requestedIndex < modelList.size) {
        requestedIndex
    } else {
        0 // morewhenusing
    }
}
