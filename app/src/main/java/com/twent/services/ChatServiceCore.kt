package com.twent.services

import android.content.Context
import com.twent.util.AppLogger
import androidx.compose.ui.text.input.TextFieldValue
import com.twent.api.chat.EnhancedAIService
import com.twent.data.model.AttachmentInfo
import com.twent.data.model.ChatMessage
import com.twent.data.model.InputProcessingState
import com.twent.data.model.PromptFunctionType
import com.twent.services.core.ApiConfigDelegate
import com.twent.services.core.AttachmentDelegate
import com.twent.services.core.ChatHistoryDelegate
import com.twent.services.core.MessageCoordinationDelegate
import com.twent.services.core.MessageProcessingDelegate
import com.twent.services.core.TokenStatisticsDelegate
import com.twent.core.tools.AIToolHandler
import com.twent.ui.features.chat.viewmodel.UiStateDelegate
import com.twent.util.stream.SharedStream
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 
 */
class ChatServiceCore(
    private val context: Context,
    private val coroutineScope: CoroutineScope
) {
    companion object {
        private const val TAG = "ChatServiceCore"
    }

    private var enhancedAiService: EnhancedAIService? = null

    private lateinit var messageProcessingDelegate: MessageProcessingDelegate
    private lateinit var chatHistoryDelegate: ChatHistoryDelegate
    private lateinit var apiConfigDelegate: ApiConfigDelegate
    private lateinit var tokenStatisticsDelegate: TokenStatisticsDelegate
    private lateinit var attachmentDelegate: AttachmentDelegate
    private lateinit var uiStateDelegate: UiStateDelegate
    private lateinit var messageCoordinationDelegate: MessageCoordinationDelegate

    // initializestate
    private var initialized = false

    init {
        AppLogger.d(TAG, "ChatServiceCore initialize")
        initializeDelegates()
    }

    private var onEnhancedAiServiceReady: ((EnhancedAIService) -> Unit)? = null
    
    private var additionalOnTurnComplete: ((String?, Int, Int, Int) -> Unit)? = null
    
    private fun initializeDelegates() {
        uiStateDelegate = UiStateDelegate()
        
        apiConfigDelegate = ApiConfigDelegate(
            context = context,
            coroutineScope = coroutineScope,
            onConfigChanged = { service ->
                enhancedAiService = service
                tokenStatisticsDelegate.setupCollectors()
                onEnhancedAiServiceReady?.invoke(service)
                AppLogger.d(TAG, "EnhancedAIService alreadyupdate")
            }
        )

        tokenStatisticsDelegate = TokenStatisticsDelegate(
            coroutineScope = coroutineScope,
            getEnhancedAiService = { enhancedAiService }
        )

        attachmentDelegate = AttachmentDelegate(
            context = context,
            toolHandler = AIToolHandler.getInstance(context)
        )

        chatHistoryDelegate = ChatHistoryDelegate(
            context = context,
            coroutineScope = coroutineScope,
            onTokenStatisticsLoaded = { chatId, inputTokens, outputTokens, windowSize ->
                tokenStatisticsDelegate.setActiveChatId(chatId)
                tokenStatisticsDelegate.setTokenCounts(chatId, inputTokens, outputTokens, windowSize)
            },
            getEnhancedAiService = { enhancedAiService },
            ensureAiServiceAvailable = {
                if (enhancedAiService == null) {
                    enhancedAiService = EnhancedAIService.getInstance(context)
                }
            },
            getChatStatistics = {
                val (inputTokens, outputTokens) = tokenStatisticsDelegate.getCumulativeTokenCounts()
                val windowSize = tokenStatisticsDelegate.getLastCurrentWindowSize()
                Triple(inputTokens, outputTokens, windowSize)
            },
            onScrollToBottom = {
                messageProcessingDelegate.scrollToBottom()
            }
        )

        coroutineScope.launch {
            chatHistoryDelegate.currentChatId.collect { chatId ->
                tokenStatisticsDelegate.setActiveChatId(chatId)
                if (chatId != null) {
                    tokenStatisticsDelegate.bindChatService(
                        chatId,
                        EnhancedAIService.getChatInstance(context, chatId)
                    )
                }
            }
        }

        messageProcessingDelegate = MessageProcessingDelegate(
            context = context,
            coroutineScope = coroutineScope,
            getEnhancedAiService = { enhancedAiService },
            getChatHistory = { chatId -> chatHistoryDelegate.getChatHistory(chatId) },
            addMessageToChat = { chatId, message ->
                chatHistoryDelegate.addMessageToChat(message, chatId)
            },
            saveCurrentChat = {
                val (inputTokens, outputTokens) = tokenStatisticsDelegate.getCumulativeTokenCounts()
                val windowSize = tokenStatisticsDelegate.getLastCurrentWindowSize()
                chatHistoryDelegate.saveCurrentChat(inputTokens, outputTokens, windowSize)
            },
            showErrorMessage = { error ->
                AppLogger.e(TAG, "error: $error")
            },
            updateChatTitle = { chatId, title ->
                chatHistoryDelegate.updateChatTitle(chatId, title)
            },
            onTurnComplete = { chatId, service ->
                tokenStatisticsDelegate.updateCumulativeStatistics(chatId, service)
                val (inputTokens, outputTokens) = tokenStatisticsDelegate.getCumulativeTokenCounts(chatId)
                val windowSize = tokenStatisticsDelegate.getLastCurrentWindowSize(chatId)
                chatHistoryDelegate.saveCurrentChat(inputTokens, outputTokens, windowSize, chatIdOverride = chatId)
                additionalOnTurnComplete?.invoke(chatId, inputTokens, outputTokens, windowSize)
            },
            getIsAutoReadEnabled = {
                apiConfigDelegate.enableAutoRead.value
            },
            speakMessage = { text, _ ->
                AppLogger.d(TAG, "message: $text")
            },
            onTokenLimitExceeded = { chatId ->
                messageCoordinationDelegate.handleTokenLimitExceeded(chatId)
            }
        )

        messageCoordinationDelegate = MessageCoordinationDelegate(
            context = context,
            coroutineScope = coroutineScope,
            chatHistoryDelegate = chatHistoryDelegate,
            messageProcessingDelegate = messageProcessingDelegate,
            tokenStatsDelegate = tokenStatisticsDelegate,
            apiConfigDelegate = apiConfigDelegate,
            attachmentDelegate = attachmentDelegate,
            uiStateDelegate = uiStateDelegate,
            getEnhancedAiService = { enhancedAiService },
            updateWebServerForCurrentChat = { _ -> }, // nullactuallynow
            resetAttachmentPanelState = { }, // nullactuallynow
            clearReplyToMessage = { }, // nullactuallynow
            getReplyToMessage = { null } // yesback null
        )

        initialized = true
        AppLogger.d(TAG, "alreadyinitialize")
    }

    // ========== messageprocessrelated ==========

    fun sendUserMessage(
        promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT,
        roleCardIdOverride: String? = null,
        chatIdOverride: String? = null,
        messageTextOverride: String? = null,
        proxySenderNameOverride: String? = null
    ) {
        messageCoordinationDelegate.sendUserMessage(
            promptFunctionType = promptFunctionType,
            roleCardIdOverride = roleCardIdOverride,
            chatIdOverride = chatIdOverride,
            messageTextOverride = messageTextOverride,
            proxySenderNameOverride = proxySenderNameOverride
        )
    }

    /** cancelcurrentmessage */
    fun cancelCurrentMessage() {
        messageCoordinationDelegate.cancelSummary()
        val chatId = chatHistoryDelegate.currentChatId.value
        if (chatId != null) {
            messageProcessingDelegate.cancelMessage(chatId)
        }
    }

    fun cancelMessage(chatId: String) {
        messageCoordinationDelegate.cancelSummary()
        messageProcessingDelegate.cancelMessage(chatId)
    }

    /** updateusermessage */
    fun updateUserMessage(message: String) {
        messageProcessingDelegate.updateUserMessage(message)
    }

    fun getResponseStream(chatId: String): SharedStream<String>? {
        return messageProcessingDelegate.getResponseStream(chatId)
    }

    // ========== chathistoryrelated ==========

    fun createNewChat(
        characterCardName: String? = null,
        group: String? = null,
        inheritGroupFromCurrent: Boolean = true,
        setAsCurrentChat: Boolean = true,
        characterCardId: String? = null
    ) {
        chatHistoryDelegate.createNewChat(
            characterCardName = characterCardName,
            group = group,
            inheritGroupFromCurrent = inheritGroupFromCurrent,
            setAsCurrentChat = setAsCurrentChat,
            characterCardId = characterCardId
        )
    }

    fun switchChat(chatId: String) {
        chatHistoryDelegate.switchChat(chatId)
    }

    /**
     */
    fun switchChatLocal(chatId: String) {
        chatHistoryDelegate.switchChat(chatId, syncToGlobal = false)
    }

    /**
     */
    fun syncCurrentChatIdToGlobal() {
        val chatId = chatHistoryDelegate.currentChatId.value ?: return
        chatHistoryDelegate.switchChat(chatId, syncToGlobal = true)
    }

    /** deletechathistory */
    fun deleteChatHistory(chatId: String) {
        chatHistoryDelegate.deleteChatHistory(chatId)
    }

    /** deletemessage */
    fun deleteMessage(index: Int) {
        chatHistoryDelegate.deleteMessage(index)
    }

    fun clearCurrentChat() {
        chatHistoryDelegate.clearCurrentChat()
    }

    /** updatechattitle */
    fun updateChatTitle(chatId: String, title: String) {
        chatHistoryDelegate.updateChatTitle(chatId, title)
    }


    fun resetTokenStatistics() {
        tokenStatisticsDelegate.resetTokenStatistics()
    }

    fun updateCumulativeStatistics() {
        tokenStatisticsDelegate.updateCumulativeStatistics()
    }


    /** get AttachmentDelegate instance */
    fun getAttachmentDelegate(): AttachmentDelegate = attachmentDelegate

    suspend fun handleAttachment(filePath: String) {
        attachmentDelegate.handleAttachment(filePath)
    }

    fun removeAttachment(filePath: String) {
        attachmentDelegate.removeAttachment(filePath)
    }

    fun clearAttachments() {
        attachmentDelegate.clearAttachments()
    }


    // messageprocessrelated
    val userMessage: StateFlow<TextFieldValue>
        get() = messageProcessingDelegate.userMessage

    val isLoading: StateFlow<Boolean>
        get() = messageProcessingDelegate.isLoading

    val activeStreamingChatIds: StateFlow<Set<String>>
        get() = messageProcessingDelegate.activeStreamingChatIds

    val inputProcessingStateByChatId: StateFlow<Map<String, InputProcessingState>>
        get() = messageProcessingDelegate.inputProcessingStateByChatId

    val scrollToBottomEvent: SharedFlow<Unit>
        get() = messageProcessingDelegate.scrollToBottomEvent

    val nonFatalErrorEvent: SharedFlow<String>
        get() = messageProcessingDelegate.nonFatalErrorEvent

    val isSummarizing: StateFlow<Boolean>
        get() = messageCoordinationDelegate.isSummarizing

    // chathistoryrelated
    val chatHistory: StateFlow<List<ChatMessage>>
        get() = chatHistoryDelegate.chatHistory

    val currentChatId: StateFlow<String?>
        get() = chatHistoryDelegate.currentChatId

    val chatHistories: StateFlow<List<com.twent.data.model.ChatHistory>>
        get() = chatHistoryDelegate.chatHistories

    val showChatHistorySelector: StateFlow<Boolean>
        get() = chatHistoryDelegate.showChatHistorySelector

    // API configurationrelated
    val enableThinkingMode: StateFlow<Boolean>
        get() = apiConfigDelegate.enableThinkingMode

    val enableThinkingGuidance: StateFlow<Boolean>
        get() = apiConfigDelegate.enableThinkingGuidance

    val enableMemoryQuery: StateFlow<Boolean>
        get() = apiConfigDelegate.enableMemoryQuery

    val enableAutoRead: StateFlow<Boolean>
        get() = apiConfigDelegate.enableAutoRead

    val contextLength: StateFlow<Float>
        get() = apiConfigDelegate.contextLength

    val summaryTokenThreshold: StateFlow<Float>
        get() = apiConfigDelegate.summaryTokenThreshold

    val enableSummary: StateFlow<Boolean>
        get() = apiConfigDelegate.enableSummary

    val enableTools: StateFlow<Boolean>
        get() = apiConfigDelegate.enableTools

    val cumulativeInputTokensFlow: StateFlow<Int>
        get() = tokenStatisticsDelegate.cumulativeInputTokensFlow

    val cumulativeOutputTokensFlow: StateFlow<Int>
        get() = tokenStatisticsDelegate.cumulativeOutputTokensFlow

    val currentWindowSizeFlow: StateFlow<Int>
        get() = tokenStatisticsDelegate.currentWindowSizeFlow

    val perRequestTokenCountFlow: StateFlow<Pair<Int, Int>?>
        get() = tokenStatisticsDelegate.perRequestTokenCountFlow

    val attachments: StateFlow<List<AttachmentInfo>>
        get() = attachmentDelegate.attachments

    val attachmentToastEvent: SharedFlow<String>
        get() = attachmentDelegate.toastEvent

    // ========== othermethod ==========

    /** get UiStateDelegate instance */
    fun getUiStateDelegate(): UiStateDelegate = uiStateDelegate

    /** get EnhancedAIService instance */
    fun getEnhancedAiService(): EnhancedAIService? = enhancedAiService

    /** checkyesnoalreadyinitialize */
    fun isInitialized(): Boolean = initialized
    
    fun setOnEnhancedAiServiceReady(callback: (EnhancedAIService) -> Unit) {
        onEnhancedAiServiceReady = callback
        enhancedAiService?.let { callback(it) }
    }
    
    fun setAdditionalOnTurnComplete(callback: ((chatId: String?, inputTokens: Int, outputTokens: Int, windowSize: Int) -> Unit)?) {
        additionalOnTurnComplete = callback
    }
    
    suspend fun reloadChatMessagesSmart(chatId: String) {
        chatHistoryDelegate.reloadChatMessagesSmart(chatId)
    }
}

