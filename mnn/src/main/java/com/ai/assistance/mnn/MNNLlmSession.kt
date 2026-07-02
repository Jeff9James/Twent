package com.ai.assistance.mnn

import android.util.Log
import java.io.File

/**
 */
class MNNLlmSession private constructor(
    private var llmPtr: Long,
    private val modelPath: String
) {
    companion object {
        private const val TAG = "MNNLlmSession"
        
        /**
         * frommodeldirectorycreate LLM session
         * @param modelDir modeldirectory（including llm_config.json）
         * @param memory memorymode（"low", "normal", "high"）
         * @param tmpPath temporaryfiledirectory（used forcachefile），defaults tomodeldirectory
         * @return MNNLlmSession instance，failedback null
         */
        @JvmStatic
        fun create(
            modelDir: String,
            backendType: String = "cpu",
            threadNum: Int = 4,
            precision: String = "low",
            memory: String = "low",
            tmpPath: String? = null
        ): MNNLlmSession? {
            val configFile = File(modelDir, "llm_config.json")
            
            if (!configFile.exists()) {
                Log.e(TAG, "Config file not found: ${configFile.absolutePath}")
                return null
            }
            
            Log.d(TAG, "Creating LLM session from: ${configFile.absolutePath}")
            Log.d(TAG, "Backend: $backendType, Threads: $threadNum, Precision: $precision, Memory: $memory")
            Log.d(TAG, "Cache path: ${tmpPath ?: modelDir}")
            
            val llmPtr = MNNLlmNative.nativeCreateLlm(configFile.absolutePath)
            if (llmPtr == 0L) {
                Log.e(TAG, "Failed to create LLM native instance")
                return null
            }
            
            val cachePath = tmpPath ?: modelDir
            val configs = listOf(
                """{"tmp_path":"$cachePath"}""",
                """{"async":false}""",
                """{"precision":"$precision"}""",
                """{"memory":"$memory"}""",
                """{"backend_type":"$backendType"}""",
                """{"thread_num":$threadNum}"""
            )
            
            for (config in configs) {
                if (!MNNLlmNative.nativeSetConfig(llmPtr, config)) {
                    Log.e(TAG, "Failed to set config: $config")
                    MNNLlmNative.nativeReleaseLlm(llmPtr)
                    return null
                }
                Log.d(TAG, "Config set: $config")
            }
            
            if (!MNNLlmNative.nativeLoadLlm(llmPtr)) {
                Log.e(TAG, "Failed to load LLM model")
                MNNLlmNative.nativeReleaseLlm(llmPtr)
                return null
            }
            
            Log.i(TAG, "LLM session created and loaded successfully")
            return MNNLlmSession(llmPtr, modelDir)
        }
    }
    
    @Volatile
    private var released = false

    private val lock = Any()

    private var activeCalls = 0

    private inline fun <T> withActiveCall(block: (Long) -> T): T {
        val ptr: Long
        synchronized(lock) {
            checkValid()
            activeCalls += 1
            ptr = llmPtr
        }

        try {
            return block(ptr)
        } finally {
            synchronized(lock) {
                activeCalls -= 1
                (lock as java.lang.Object).notifyAll()
            }
        }
    }
    
    /**
     * checksessionyesnovalid
     */
    private fun checkValid() {
        if (released || llmPtr == 0L) {
            throw RuntimeException("LLM session has been released")
        }
    }
    
    /**
     */
    fun tokenize(text: String): IntArray {
        return withActiveCall { ptr ->
            MNNLlmNative.nativeTokenize(ptr, text)
                ?: throw RuntimeException("Tokenization failed")
        }
    }
    
    /**
     */
    fun detokenize(token: Int): String {
        return withActiveCall { ptr ->
            MNNLlmNative.nativeDetokenize(ptr, token)
                ?: throw RuntimeException("Detokenization failed")
        }
    }

    fun countTokens(text: String): Int {
        return withActiveCall { ptr ->
            MNNLlmNative.nativeCountTokens(ptr, text)
        }
    }

    fun countTokensWithHistory(history: List<Pair<String, String>>): Int {
        return withActiveCall { ptr ->
            MNNLlmNative.nativeCountTokensWithHistory(ptr, history)
        }
    }
    
    /**
     * appchattemplate
     */
    fun applyChatTemplate(userContent: String): String {
        return withActiveCall { ptr ->
            MNNLlmNative.nativeApplyChatTemplate(ptr, userContent)
                ?: userContent
        }
    }
    
    /**
     */
    fun generate(prompt: String, maxTokens: Int = -1): String {
        return withActiveCall { ptr ->
            MNNLlmNative.nativeGenerate(ptr, prompt, maxTokens, null)
                ?: throw RuntimeException("Generation failed")
        }
    }
    
    /**
     * @param history chathistory (Pair<role, content>)
     * @return yesnosuccess
     */
    fun generateStream(
        history: List<Pair<String, String>>,
        maxTokens: Int = -1,
        onToken: (String) -> Boolean
    ): Boolean {
        val callback = object : MNNLlmNative.GenerationCallback {
            override fun onToken(token: String): Boolean {
                return try {
                    onToken(token)
                } catch (e: Exception) {
                    Log.e(TAG, "Error in token callback", e)
                    false
                }
            }
        }

        return withActiveCall { ptr ->
            MNNLlmNative.nativeGenerateStream(ptr, history, maxTokens, callback)
        }
    }
    
    /**
     * @param userContent userinput
     * @return yesnosuccess
     */
    fun chat(
        userContent: String,
        maxTokens: Int = -1,
        onToken: (String) -> Boolean
    ): Boolean {
        val history = listOf("user" to userContent)
        return generateStream(history, maxTokens, onToken)
    }
    
    /**
     */
    fun reset() {
        withActiveCall { ptr ->
            MNNLlmNative.nativeReset(ptr)
            Log.d(TAG, "Session reset")
        }
    }
    
    /**
     */
    fun cancel() {
        val ptr = synchronized(lock) {
            if (released || llmPtr == 0L) {
                return
            }
            llmPtr
        }
        MNNLlmNative.nativeCancel(ptr)
        Log.d(TAG, "Session cancelled")
    }
    
    /**
     * settings LLM configuration
     * @return yesnosettingssuccess
     */
    fun setConfig(configJson: String): Boolean {
        return withActiveCall { ptr ->
            val success = MNNLlmNative.nativeSetConfig(ptr, configJson)
            if (success) {
                Log.d(TAG, "Config set successfully: $configJson")
            } else {
                Log.e(TAG, "Failed to set config: $configJson")
            }
            success
        }
    }
    
    /**
     * @param enabled yesnoenable thinking mode
     * @return yesnosettingssuccess
     */
    fun setThinkingMode(enabled: Boolean): Boolean {
        val configJson = """
        {
            "jinja": {
                "context": {
                    "enable_thinking": $enabled
                }
            }
        }
        """.trimIndent()
        return setConfig(configJson)
    }
    
    /**
     * releasesession
     */
    fun release() {
        val ptr = synchronized(lock) {
            if (released || llmPtr == 0L) {
                return
            }
            released = true
            val old = llmPtr
            llmPtr = 0L
            old
        }

        MNNLlmNative.nativeCancel(ptr)

        synchronized(lock) {
            while (activeCalls > 0) {
                try {
                    (lock as java.lang.Object).wait()
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        }

        MNNLlmNative.nativeReleaseLlm(ptr)
        Log.d(TAG, "Session released")
    }
    
    /**
     * getmodelpath
     */
    fun getModelPath(): String = modelPath
    
    /**
     * checksessionyesnoalreadyrelease
     */
    fun isReleased(): Boolean = released
    
    protected fun finalize() {
        release()
    }
}

