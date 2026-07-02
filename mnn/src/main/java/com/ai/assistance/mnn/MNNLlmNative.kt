package com.ai.assistance.mnn

/**
 * MNN LLM Engine Native JNI interface
 */
object MNNLlmNative {
    
    init {
        MNNLibraryLoader.loadLibraries()
    }
    
    /**
     * @param configPath configurationfile path (llm_config.json)
     * @return LLM pointer，failedback 0
     */
    @JvmStatic
    external fun nativeCreateLlm(configPath: String): Long
    
    /**
     * @param llmPtr LLM pointer
     */
    @JvmStatic
    external fun nativeLoadLlm(llmPtr: Long): Boolean
    
    /**
     * release LLM instance
     * @param llmPtr LLM pointer
     */
    @JvmStatic
    external fun nativeReleaseLlm(llmPtr: Long)
    
    /**
     * @param llmPtr LLM pointer
     * @param text inputtext
     * @return token ID array
     */
    @JvmStatic
    external fun nativeTokenize(llmPtr: Long, text: String): IntArray?
    
    /**
     * @param llmPtr LLM pointer
     * @param token token ID
     */
    @JvmStatic
    external fun nativeDetokenize(llmPtr: Long, token: Int): String?

    @JvmStatic
    external fun nativeCountTokens(llmPtr: Long, text: String): Int
    
    /**
     * @param llmPtr LLM pointer
     */
    @JvmStatic
    external fun nativeGenerate(
        llmPtr: Long,
        prompt: String,
        maxTokens: Int,
        callback: GenerationCallback?
    ): String?
    
    /**
     * @param llmPtr LLM pointer
     * @param history chathistory (Pair<role, content>)
     * @param callback callbackinterface
     * @return yesnosuccess
     */
    @JvmStatic
    external fun nativeGenerateStream(
        llmPtr: Long,
        history: List<Pair<String, String>>,
        maxTokens: Int,
        callback: GenerationCallback
    ): Boolean

    @JvmStatic
    external fun nativeApplyChatTemplateWithHistory(
        llmPtr: Long,
        history: List<Pair<String, String>>
    ): String?
    @JvmStatic
    external fun nativeCountTokensWithHistory(
        llmPtr: Long,
        history: List<Pair<String, String>>
    ): Int
    
    /**
     * appchattemplate
     * @param llmPtr LLM pointer
     * @param userContent userinputcontent
     */
    @JvmStatic
    external fun nativeApplyChatTemplate(llmPtr: Long, userContent: String): String?
    
    /**
     * @param llmPtr LLM pointer
     */
    @JvmStatic
    external fun nativeReset(llmPtr: Long)
    
    /**
     * @param llmPtr LLM pointer
     * @return yesnosettingssuccess
     */
    @JvmStatic
    external fun nativeSetConfig(llmPtr: Long, configJson: String): Boolean
    
    /**
     * @param llmPtr LLM pointer
     */
    @JvmStatic
    external fun nativeCancel(llmPtr: Long)
    
    /**
     */
    interface GenerationCallback {
        /**
         */
        fun onToken(token: String): Boolean
    }
}

