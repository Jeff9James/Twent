package com.ai.assistance.llama

object LlamaNative {

    init {
        LlamaLibraryLoader.loadLibraries()
    }

    @JvmStatic external fun nativeIsAvailable(): Boolean

    @JvmStatic external fun nativeGetUnavailableReason(): String

    @JvmStatic external fun nativeCreateSession(pathModel: String, nThreads: Int, nCtx: Int): Long

    // Phase 1: extended engine knobs — mirrors
    // Java_com_ai_assistance_llama_LlamaNative_nativeCreateSessionEx
    //   (pathModel, pathDraftModel, nThreads, nCtx, nGpuLayers, useMmap, useMlock)
    @JvmStatic external fun nativeCreateSessionEx(
        pathModel: String,
        pathDraftModel: String?,
        nThreads: Int,
        nCtx: Int,
        nGpuLayers: Int,
        useMmap: Boolean,
        useMlock: Boolean
    ): Long

    @JvmStatic external fun nativeReleaseSession(sessionPtr: Long)

    @JvmStatic external fun nativeCancel(sessionPtr: Long)

    @JvmStatic external fun nativeCountTokens(sessionPtr: Long, text: String): Int

    @JvmStatic
    external fun nativeSetSamplingParams(
        sessionPtr: Long,
        temperature: Float,
        topP: Float,
        topK: Int,
        repetitionPenalty: Float,
        frequencyPenalty: Float,
        presencePenalty: Float,
        penaltyLastN: Int
    ): Boolean

    @JvmStatic
    external fun nativeApplyChatTemplate(
        sessionPtr: Long,
        roles: Array<String>,
        contents: Array<String>,
        addAssistant: Boolean
    ): String?

    @JvmStatic
    external fun nativeGenerateStream(
        sessionPtr: Long,
        prompt: String,
        maxTokens: Int,
        callback: GenerationCallback
    ): Boolean

    // Phase 1: engine-knob helpers
    @JvmStatic external fun nativeSetContextShift(sessionPtr: Long, enabled: Boolean): Boolean

    @JvmStatic external fun nativeExtractThinking(text: String): String?

    @JvmStatic external fun nativeGetBackendInfo(): String

    interface GenerationCallback {
        fun onToken(token: String): Boolean
    }
}
