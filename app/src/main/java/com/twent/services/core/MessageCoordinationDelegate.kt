package com.twent.services.core

import android.content.Context
import com.twent.R
import com.twent.util.AppLogger
import com.twent.api.chat.EnhancedAIService
import com.twent.core.chat.AIMessageManager
import com.twent.data.model.FunctionType
import com.twent.data.model.PromptFunctionType
import com.twent.data.model.ChatMessage
import com.twent.data.model.InputProcessingState
import com.twent.ui.features.chat.viewmodel.UiStateDelegate
import com.twent.data.preferences.CharacterCardManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException

/**
 */
class MessageCoordinationDelegate(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
    private val chatHistoryDelegate: ChatHistoryDelegate,
    private val messageProcessingDelegate: MessageProcessingDelegate,
    private val tokenStatsDelegate: TokenStatisticsDelegate,
    private val apiConfigDelegate: ApiConfigDelegate,
    private val attachmentDelegate: AttachmentDelegate,
    private val uiStateDelegate: UiStateDelegate,
    private val getEnhancedAiService: () -> EnhancedAIService?,
    private val updateWebServerForCurrentChat: (String) -> Unit,
    private val resetAttachmentPanelState: () -> Unit,
    private val clearReplyToMessage: () -> Unit,
    private val getReplyToMessage: () -> ChatMessage?
) {
    companion object {
        private const val TAG = "MessageCoordinationDelegate"
    }

    private val _isSummarizing = MutableStateFlow(false)
    val isSummarizing: StateFlow<Boolean> = _isSummarizing.asStateFlow()

    private val _summarizingChatId = MutableStateFlow<String?>(null)
    val summarizingChatId: StateFlow<String?> = _summarizingChatId.asStateFlow()

    private val _isSendTriggeredSummarizing = MutableStateFlow(false)
    val isSendTriggeredSummarizing: StateFlow<Boolean> = _isSendTriggeredSummarizing.asStateFlow()

    private val _sendTriggeredSummarizingChatId = MutableStateFlow<String?>(null)
    val sendTriggeredSummarizingChatId: StateFlow<String?> = _sendTriggeredSummarizingChatId.asStateFlow()

    private var summaryJob: Job? = null

    private var currentPromptFunctionType: PromptFunctionType = PromptFunctionType.CHAT

    private var nonFatalErrorCollectorJob: Job? = null
    private val characterCardManager = CharacterCardManager.getInstance(context)

    init {
        ensureNonFatalErrorCollectorStarted()
    }

    private fun ensureNonFatalErrorCollectorStarted() {
        if (nonFatalErrorCollectorJob?.isActive == true) return
        nonFatalErrorCollectorJob = coroutineScope.launch {
            messageProcessingDelegate.nonFatalErrorEvent.collect { errorMessage ->
                uiStateDelegate.showToast(errorMessage)
            }
        }
    }

    /**
     * sendusermessage
     */
    fun sendUserMessage(
        promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT,
        roleCardIdOverride: String? = null,
        chatIdOverride: String? = null,
        messageTextOverride: String? = null,
        proxySenderNameOverride: String? = null,
        isTwentAgent: Boolean = false // enables Twent AI Agent Brain for this call
    ) {
        if (chatIdOverride.isNullOrBlank() && chatHistoryDelegate.currentChatId.value == null) {
            AppLogger.d(TAG, "currentchat，autocreatenewchat")

            // using coroutineScope startcoroutine
            coroutineScope.launch {
                chatHistoryDelegate.createNewChat()

                // waitchatIDupdate
                var waitCount = 0
                while (chatHistoryDelegate.currentChatId.value == null && waitCount < 10) {
                    delay(100) // shortwaitchatcreatedone
                    waitCount++
                }

                if (chatHistoryDelegate.currentChatId.value == null) {
                    AppLogger.e(TAG, "createnewchattimeout，nonesendmessage")
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_cannot_create_new))
                    return@launch
                }

                AppLogger.d(
                    TAG,
                    "newchatcreatedone，ID: ${chatHistoryDelegate.currentChatId.value}，nowinsendmessage"
                )

                // chatcreatedoneback，sendmessage
                sendMessageInternal(
                    promptFunctionType,
                    roleCardIdOverride = roleCardIdOverride,
                    chatIdOverride = chatIdOverride,
                    messageTextOverride = messageTextOverride,
                    proxySenderNameOverride = proxySenderNameOverride,
                    isTwentAgent = isTwentAgent
                )
            }
        } else {
            sendMessageInternal(
                promptFunctionType,
                roleCardIdOverride = roleCardIdOverride,
                chatIdOverride = chatIdOverride,
                messageTextOverride = messageTextOverride,
                proxySenderNameOverride = proxySenderNameOverride,
                isTwentAgent = isTwentAgent
            )
        }
    }

    /**
     */
    private fun sendMessageInternal(
        promptFunctionType: PromptFunctionType,
        isContinuation: Boolean = false,
        skipSummaryCheck: Boolean = false,
        isAutoContinuation: Boolean = false,
        roleCardIdOverride: String? = null,
        chatIdOverride: String? = null,
        messageTextOverride: String? = null,
        proxySenderNameOverride: String? = null,
        isTwentAgent: Boolean = false
    ) {
        if (!isAutoContinuation) {
            currentPromptFunctionType = promptFunctionType
        }
        val isBackgroundSend = !chatIdOverride.isNullOrBlank()
        val chatId = chatIdOverride ?: chatHistoryDelegate.currentChatId.value
        if (chatId == null) {
            uiStateDelegate.showErrorMessage(context.getString(R.string.chat_no_active_conversation))
            return
        }
        val currentChat = chatHistoryDelegate.chatHistories.value.find { it.id == chatId }
        val workspacePath = currentChat?.workspace
        val workspaceEnv = currentChat?.workspaceEnv

        if (!isBackgroundSend) {
            updateWebServerForCurrentChat(chatId)
        }

        val currentAttachments = if (isBackgroundSend) emptyList() else attachmentDelegate.attachments.value

        var tokenUsageThresholdForSend = apiConfigDelegate.summaryTokenThreshold.value.toDouble()

        if (!isBackgroundSend && !isContinuation && !skipSummaryCheck) {
            val currentMessages = chatHistoryDelegate.chatHistory.value
            val currentTokens = tokenStatsDelegate.currentWindowSizeFlow.value
            val maxTokens = (apiConfigDelegate.contextLength.value * 1024).toInt()

            val isShouldGenerateSummary = AIMessageManager.shouldGenerateSummary(
                messages = currentMessages,
                currentTokens = currentTokens,
                maxTokens = maxTokens,
                tokenUsageThreshold = tokenUsageThresholdForSend,
                enableSummary = apiConfigDelegate.enableSummary.value,
                enableSummaryByMessageCount = apiConfigDelegate.enableSummaryByMessageCount.value,
                summaryMessageCountThreshold = apiConfigDelegate.summaryMessageCountThreshold.value
            )

            if (isShouldGenerateSummary) {
                val snapshotMessages = currentMessages.toList()
                val insertPosition = chatHistoryDelegate.findProperSummaryPosition(snapshotMessages)

                launchAsyncSummaryForSend(snapshotMessages, insertPosition, chatId)

                tokenUsageThresholdForSend += 0.5
            }
        }

        val proxySenderName = proxySenderNameOverride?.takeIf { it.isNotBlank() }

        val hasMemoryFolder = currentAttachments.any {
            it.fileName == "memory_context.xml" && it.mimeType == "application/xml"
        }

        val shouldEnableMemoryQuery = if (proxySenderName.isNullOrBlank()) {
            apiConfigDelegate.enableMemoryQuery.value || hasMemoryFolder
        } else {
            false
        }

        val roleCardId = roleCardIdOverride?.takeIf { it.isNotBlank() }
            ?: runBlocking { characterCardManager.activeCharacterCardIdFlow.first() }

        messageProcessingDelegate.sendUserMessage(
            attachments = currentAttachments,
            chatId = chatId,
            messageTextOverride = messageTextOverride,
            proxySenderNameOverride = proxySenderName,
            workspacePath = workspacePath,
            workspaceEnv = workspaceEnv,
            promptFunctionType = promptFunctionType,
            roleCardId = roleCardId,
            // Safety: thinking guidance and thinking mode are mutually exclusive.
            // When guidance is enabled, we avoid enabling provider-level thinking simultaneously.
            enableThinking = apiConfigDelegate.enableThinkingMode.value && !apiConfigDelegate.enableThinkingGuidance.value,
            thinkingGuidance = apiConfigDelegate.enableThinkingGuidance.value,
            enableMemoryQuery = shouldEnableMemoryQuery,
            enableWorkspaceAttachment = !workspacePath.isNullOrBlank(),
            maxTokens = (apiConfigDelegate.contextLength.value * 1024).toInt(),
            tokenUsageThreshold = tokenUsageThresholdForSend,
            replyToMessage = if (isBackgroundSend) null else getReplyToMessage(),
            isAutoContinuation = isAutoContinuation,
            enableSummary = if (isBackgroundSend) false else apiConfigDelegate.enableSummary.value,
            isTwentAgent = isTwentAgent
        )

        if (!isBackgroundSend && !isContinuation) {
            if (currentAttachments.isNotEmpty()) {
                attachmentDelegate.clearAttachments()
            }
            resetAttachmentPanelState()
            clearReplyToMessage()
        }
    }

    /**
     */
    fun manuallyUpdateMemory() {
        coroutineScope.launch {
            val enhancedAiService = getEnhancedAiService()
            if (enhancedAiService == null) {
                uiStateDelegate.showToast(context.getString(R.string.chat_ai_service_unavailable_memory))
                return@launch
            }
            if (chatHistoryDelegate.chatHistory.value.isEmpty()) {
                uiStateDelegate.showToast(context.getString(R.string.chat_history_empty_no_update))
                return@launch
            }

            try {
                // Convert ChatMessage list to List<Pair<String, String>>
                val history = chatHistoryDelegate.chatHistory.value.map { it.sender to it.content }
                // Get the last message content
                val lastMessageContent =
                    chatHistoryDelegate.chatHistory.value.lastOrNull()?.content ?: ""

                enhancedAiService.saveConversationToMemory(
                    history,
                    lastMessageContent
                )
                uiStateDelegate.showToast(context.getString(R.string.chat_memory_manually_updated))
            } catch (e: Exception) {
                AppLogger.e(TAG, "manualupdatefailed", e)
                uiStateDelegate.showErrorMessage(
                    context.getString(
                        R.string.chat_manual_update_memory_failed,
                        e.message ?: ""
                    )
                )
            }
        }
    }

    /**
     */
    fun manuallySummarizeConversation() {
        if (_isSummarizing.value) {
            uiStateDelegate.showToast(context.getString(R.string.chat_summarizing_please_wait))
            return
        }
        coroutineScope.launch {
            val success = summarizeHistory(autoContinue = false)
            if (success) {
                uiStateDelegate.showToast(context.getString(R.string.chat_conversation_summary_generated))
            }
        }
    }

    /**
     */
    fun handleTokenLimitExceeded(chatId: String?) {
        AppLogger.d(TAG, "toToken，startendcontinue...")
        summaryJob = coroutineScope.launch {
            summarizeHistory(autoContinue = true, chatIdOverride = chatId)
            summaryJob = null
        }
    }

    /**
     */
    fun cancelSummary() {
        if (_isSummarizing.value) {
            AppLogger.d(TAG, "cancelcurrentlyintoend")
            val targetChatId = _summarizingChatId.value
            summaryJob?.cancel()
            summaryJob = null
            _isSummarizing.value = false
            _summarizingChatId.value = null
            messageProcessingDelegate.resetLoadingState()
            if (targetChatId != null) {
                messageProcessingDelegate.setSuppressIdleCompletedStateForChat(targetChatId, false)
                messageProcessingDelegate.setInputProcessingStateForChat(
                    targetChatId,
                    InputProcessingState.Idle
                )
            }
        }
    }

    private fun launchAsyncSummaryForSend(
        snapshotMessages: List<ChatMessage>,
        insertPosition: Int,
        originalChatId: String?
    ) {
        if (snapshotMessages.isEmpty() || originalChatId == null) {
            return
        }

        _isSendTriggeredSummarizing.value = true
        _sendTriggeredSummarizingChatId.value = originalChatId
        messageProcessingDelegate.setPendingAsyncSummaryUiForChat(originalChatId, true)
        messageProcessingDelegate.setSuppressIdleCompletedStateForChat(originalChatId, true)
        messageProcessingDelegate.setInputProcessingStateForChat(
            originalChatId,
            InputProcessingState.Summarizing(context.getString(R.string.chat_compressing_history))
        )

        coroutineScope.launch {
            try {
                val service = getEnhancedAiService() ?: return@launch

                val summaryMessage = AIMessageManager.summarizeMemory(
                    enhancedAiService = service,
                    messages = snapshotMessages,
                    autoContinue = false
                ) ?: return@launch

                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId != originalChatId) {
                    AppLogger.d(
                        TAG,
                        "Async summary skipped: chat switched from $originalChatId to $currentChatId"
                    )
                    return@launch
                }

                val currentMessages = chatHistoryDelegate.chatHistory.value
                if (insertPosition < 0 || insertPosition > currentMessages.size) {
                    AppLogger.w(
                        TAG,
                        "Async summary insert skipped: position out of bounds: $insertPosition, size=${currentMessages.size}"
                    )
                    return@launch
                }

                chatHistoryDelegate.addSummaryMessage(summaryMessage, insertPosition)

                val newHistoryForTokens =
                    AIMessageManager.getMemoryFromMessages(chatHistoryDelegate.chatHistory.value)
                val chatService = service.getAIServiceForFunction(FunctionType.CHAT)
                val newWindowSize = chatService.calculateInputTokens("", newHistoryForTokens)
                val chatServiceForStats = service.getAIServiceForFunction(FunctionType.CHAT)
                val (inputTokens, outputTokens) = tokenStatsDelegate.getCumulativeTokenCounts(
                    originalChatId
                )
                chatHistoryDelegate.saveCurrentChat(
                    inputTokens = inputTokens,
                    outputTokens = outputTokens,
                    actualContextWindowSize = newWindowSize,
                    chatIdOverride = originalChatId
                )
                withContext(Dispatchers.Main) {
                    tokenStatsDelegate.setTokenCounts(
                        originalChatId,
                        inputTokens,
                        outputTokens,
                        newWindowSize
                    )
                }
                AppLogger.d(TAG, "Async summary completed, updated window size: $newWindowSize")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "Async summary during send failed: ${e.message}", e)
            } finally {
                _isSendTriggeredSummarizing.value = false

                if (_sendTriggeredSummarizingChatId.value == originalChatId) {
                    _sendTriggeredSummarizingChatId.value = null
                }

                messageProcessingDelegate.setPendingAsyncSummaryUiForChat(originalChatId, false)
                messageProcessingDelegate.setSuppressIdleCompletedStateForChat(originalChatId, false)

                val currentState =
                    messageProcessingDelegate.inputProcessingStateByChatId.value[originalChatId]
                if (currentState is InputProcessingState.Summarizing) {
                    messageProcessingDelegate.setInputProcessingStateForChat(
                        originalChatId,
                        InputProcessingState.Idle
                    )
                }
            }
        }
    }

    /**
     */
    private suspend fun summarizeHistory(
        autoContinue: Boolean = true,
        promptFunctionType: PromptFunctionType? = null,
        chatIdOverride: String? = null
    ): Boolean {
        if (_isSummarizing.value) {
            AppLogger.d(TAG, "alreadyinendmedium，ignorenextrequest")
            return false
        }
        _isSummarizing.value = true
        val currentChatId = chatIdOverride ?: chatHistoryDelegate.currentChatId.value
        _summarizingChatId.value = currentChatId
        if (currentChatId != null) {
            messageProcessingDelegate.setSuppressIdleCompletedStateForChat(currentChatId, true)
            messageProcessingDelegate.setInputProcessingStateForChat(
                currentChatId,
                InputProcessingState.Summarizing(context.getString(R.string.chat_compressing_history))
            )
        }

        var summarySuccess = false
        try {
            val service = getEnhancedAiService()
            if (service == null) {
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_ai_service_unavailable_summarize))
                return false
            }

            val currentMessages = chatHistoryDelegate.chatHistory.value
            if (currentMessages.isEmpty()) {
                AppLogger.d(TAG, "historyfornull，noneneedend")
                return false
            }

            val insertPosition = chatHistoryDelegate.findProperSummaryPosition(currentMessages)
            val summaryMessage =
                AIMessageManager.summarizeMemory(service, currentMessages, autoContinue)

            if (summaryMessage != null) {
                chatHistoryDelegate.addSummaryMessage(summaryMessage, insertPosition)

                val newHistoryForTokens =
                    AIMessageManager.getMemoryFromMessages(chatHistoryDelegate.chatHistory.value)
                val chatService = service.getAIServiceForFunction(FunctionType.CHAT)
                val newWindowSize = chatService.calculateInputTokens("", newHistoryForTokens)
                val currentChatIdForStats = currentChatId
                val (inputTokens, outputTokens) = tokenStatsDelegate.getCumulativeTokenCounts(
                    currentChatIdForStats
                )
                chatHistoryDelegate.saveCurrentChat(
                    inputTokens = inputTokens,
                    outputTokens = outputTokens,
                    actualContextWindowSize = newWindowSize,
                    chatIdOverride = currentChatIdForStats
                )
                withContext(Dispatchers.Main) {
                    tokenStatsDelegate.setTokenCounts(
                        currentChatIdForStats,
                        inputTokens,
                        outputTokens,
                        newWindowSize
                    )
                }
                AppLogger.d(TAG, "enddone，updatelargesmallfor: $newWindowSize")
                summarySuccess = true
            } else {
                AppLogger.w(TAG, "endfailedornoneneedend")
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_summarize_failed_no_valid_summary))
            }
        } catch (e: CancellationException) {
            AppLogger.d(TAG, "endbycancel")
            throw e // newoutcancelexception，letcoroutinecorrectcancel
        } catch (e: Exception) {
            AppLogger.e(TAG, "doneendwhenoutwrong: ${e.message}", e)
            uiStateDelegate.showErrorMessage(
                context.getString(
                    R.string.chat_summarize_generation_failed,
                    e.message ?: ""
                )
            )
        } finally {
            _isSummarizing.value = false
            if (_summarizingChatId.value == currentChatId) {
                _summarizingChatId.value = null
            }
            val wasSummarizing =
                currentChatId != null &&
                    messageProcessingDelegate.inputProcessingStateByChatId.value[currentChatId] is InputProcessingState.Summarizing

            messageProcessingDelegate.resetLoadingState()

            if (currentChatId != null) {
                messageProcessingDelegate.setSuppressIdleCompletedStateForChat(currentChatId, false)
            }

            if (summarySuccess) {
                if (autoContinue) {
                    AppLogger.d(TAG, "endsuccess，autocontinuechat...")
                    val continuationPromptType = promptFunctionType ?: currentPromptFunctionType
                    sendMessageInternal(
                        promptFunctionType = continuationPromptType,
                        isContinuation = true,
                        isAutoContinuation = true
                    )
                } else if (wasSummarizing) {
                    if (currentChatId != null) {
                        messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
                    }
                }
            } else if (wasSummarizing) {
                if (currentChatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
                }
            }
        }
        return summarySuccess
    }
}