package com.twent.api.chat.llmprovider

import android.content.Context
import com.twent.data.model.ModelParameter
import com.twent.data.model.ModelOption
import com.twent.data.model.ToolPrompt
import com.twent.util.stream.Stream

interface AIService {
    val inputTokenCount: Int

    val cachedInputTokenCount: Int

    val outputTokenCount: Int

    val providerModel: String

    fun resetTokenCounts()

    fun cancelStreaming()

    /**
     * getmodellist
     *
     * @param context Android Context
     * @return modellistresult，successbackmodellist，failedbackerrorinformation
     */
    suspend fun getModelsList(context: Context): Result<List<ModelOption>>

    /**
     *
     * @param context Android Context
     * @param message usermessagecontent
     * @param modelParameters modelparameterslist
     * @param onTokensUpdated Tokenupdatecallback
     */
    suspend fun sendMessage(
            context: Context,
            message: String,
            chatHistory: List<Pair<String, String>> = emptyList(),
            modelParameters: List<ModelParameter<*>> = emptyList(),
            enableThinking: Boolean = false,
            stream: Boolean = true,
            availableTools: List<ToolPrompt>? = null,
            preserveThinkInHistory: Boolean = false, // newparameters，yesnohistorymediumthinking process
            onTokensUpdated: suspend (input: Int, cachedInput: Int, output: Int) -> Unit = { _, _, _ -> },
            onNonFatalError: suspend (error: String) -> Unit = {}
    ): Stream<String>

    /**
     *
     * @param context Android Context
     */
    suspend fun testConnection(context: Context): Result<String>

    /**
     *
     * @param message usermessagecontent
     * @param availableTools availabletoollist（optional）
     */
    suspend fun calculateInputTokens(
            message: String,
            chatHistory: List<Pair<String, String>>,
            availableTools: List<ToolPrompt>? = null
    ): Int

    /**
     */
    fun release() {
    }
}
