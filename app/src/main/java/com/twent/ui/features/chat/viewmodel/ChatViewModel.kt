package com.twent.ui.features.chat.viewmodel

import android.Manifest
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.twent.util.AppLogger
import androidx.activity.result.ActivityResultLauncher
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TextFieldValue.Companion
import androidx.core.content.FileProvider
import com.twent.ui.features.chat.components.ChatStyle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.twent.api.chat.EnhancedAIService
import com.twent.core.chat.AIMessageManager
import com.twent.core.tools.AIToolHandler
import com.twent.data.model.ApiProviderType
import com.twent.data.model.AttachmentInfo
import com.twent.data.model.ChatHistory
import com.twent.data.model.ChatMessage
import com.twent.data.model.FunctionType
import com.twent.data.preferences.ApiPreferences
import com.twent.data.preferences.ModelConfigManager
import com.twent.data.model.PromptFunctionType
import com.twent.R
import com.twent.ui.features.chat.webview.LocalWebServer
import com.twent.ui.floating.FloatingMode
import com.twent.ui.permissions.PermissionLevel
import com.twent.ui.permissions.ToolPermissionSystem
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
// AvatarEmotionManager removed - using simple regex for tag stripping
import com.twent.api.voice.VoiceService
import com.twent.api.voice.VoiceServiceFactory
import com.twent.data.preferences.SpeechServicesPreferences
import com.twent.data.preferences.CharacterCardManager
import com.twent.util.WaifuMessageProcessor
import com.twent.ui.features.chat.webview.workspace.WorkspaceBackupManager
import com.twent.ui.features.chat.webview.workspace.CommandConfig
import com.twent.core.tools.system.Terminal
import com.twent.util.TtsCleaner
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.File
import com.twent.services.core.MessageProcessingDelegate
import com.twent.services.core.ChatHistoryDelegate
import com.twent.services.core.ApiConfigDelegate
import com.twent.services.core.TokenStatisticsDelegate
import com.twent.services.core.AttachmentDelegate
import com.twent.services.core.MessageCoordinationDelegate
import com.twent.data.model.InputProcessingState
import com.twent.ui.features.chat.util.MessageImageGenerator
import com.twent.core.agent.UIAgentModeManager

enum class ChatHistoryDisplayMode {
    BY_CHARACTER_CARD,
    BY_FOLDER,
    CURRENT_CHARACTER_ONLY
}

class ChatViewModel(private val context: Context) : ViewModel() {

    companion object {
        private const val TAG = "ChatViewModel"
    }

    private var voiceService: VoiceService? = null
    private val speechServicesPreferences = SpeechServicesPreferences(context)
    private val characterCardManager = CharacterCardManager.getInstance(context)

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    val isAutoReadEnabled: StateFlow<Boolean> by lazy { apiConfigDelegate.enableAutoRead }

    private val _replyToMessage = MutableStateFlow<ChatMessage?>(null)
    val replyToMessage: StateFlow<ChatMessage?> = _replyToMessage.asStateFlow()

    // APIservice
    private var enhancedAiService: EnhancedAIService? = null

    // toolhandler
    private val toolHandler = AIToolHandler.getInstance(context)

    // toolpermissionsystem
    private val toolPermissionSystem = ToolPermissionSystem.getInstance(context)

    @RequiresApi(Build.VERSION_CODES.O)
    private val terminal: Terminal? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        Terminal.getInstance(context)
    } else {
        null
    }

    private val workspaceTerminalSessions = mutableMapOf<String, String>()

    private val attachmentDelegate = AttachmentDelegate(context, toolHandler)

    val uiStateDelegate = UiStateDelegate()
    private val tokenStatsDelegate =
            TokenStatisticsDelegate(
                    coroutineScope = viewModelScope,  //  coroutineScope parameters
                    getEnhancedAiService = { enhancedAiService }
            )
    private val apiConfigDelegate =
            ApiConfigDelegate(
                    context = context,
                    coroutineScope = viewModelScope,  //  coroutineScope parameters
                    onConfigChanged = { service ->
                        enhancedAiService = service
                        viewModelScope.launch {
                            AppLogger.d(TAG, "APIconfigurationmore，settings token ")
                            tokenStatsDelegate.setupCollectors()
                        }
                        // settingsinputprocessstatelisten
                        setupInputProcessingStateListener(service)
                    }
            )


    // Break circular dependency with lateinit
    private lateinit var chatHistoryDelegate: ChatHistoryDelegate
    private lateinit var messageProcessingDelegate: MessageProcessingDelegate
    private lateinit var floatingWindowDelegate: FloatingWindowDelegate
    private lateinit var messageCoordinationDelegate: MessageCoordinationDelegate

    // Use lazy initialization for exposed properties to avoid circular reference issues
    // APIconfigurationrelated
    val apiKey: StateFlow<String> by lazy { apiConfigDelegate.apiKey }
    val apiEndpoint: StateFlow<String> by lazy { apiConfigDelegate.apiEndpoint }
    val modelName: StateFlow<String> by lazy { apiConfigDelegate.modelName }
    val apiProviderType: StateFlow<ApiProviderType> by lazy { apiConfigDelegate.apiProviderType }
    val isConfigured: StateFlow<Boolean> by lazy { apiConfigDelegate.isConfigured }
    val isApiConfigInitialized: StateFlow<Boolean> by lazy { apiConfigDelegate.isInitialized }

    private val _shouldShowConfigDialog = MutableStateFlow(false)
    val shouldShowConfigDialog: StateFlow<Boolean> = _shouldShowConfigDialog.asStateFlow()

    fun onConfigDialogConfirmed() {
        _shouldShowConfigDialog.value = false
    }

    fun showConfigurationScreen() {
        _shouldShowConfigDialog.value = true
    }

    val enableAiPlanning: StateFlow<Boolean> by lazy { apiConfigDelegate.enableAiPlanning }
    val keepScreenOn: StateFlow<Boolean> by lazy { apiConfigDelegate.keepScreenOn }

    val enableThinkingMode: StateFlow<Boolean> by lazy { apiConfigDelegate.enableThinkingMode }
    val enableThinkingGuidance: StateFlow<Boolean> by lazy { apiConfigDelegate.enableThinkingGuidance }
    val thinkingQualityLevel: StateFlow<Int> by lazy { apiConfigDelegate.thinkingQualityLevel }
    val enableMemoryQuery: StateFlow<Boolean> by lazy { apiConfigDelegate.enableMemoryQuery }
    val enableTools: StateFlow<Boolean> by lazy { apiConfigDelegate.enableTools }
    val disableStreamOutput: StateFlow<Boolean> by lazy { apiConfigDelegate.disableStreamOutput }

    val summaryTokenThreshold: StateFlow<Float> by lazy { apiConfigDelegate.summaryTokenThreshold }
    val enableSummary: StateFlow<Boolean> by lazy { apiConfigDelegate.enableSummary }
    val enableSummaryByMessageCount: StateFlow<Boolean> by lazy { apiConfigDelegate.enableSummaryByMessageCount }
    val summaryMessageCountThreshold: StateFlow<Int> by lazy { apiConfigDelegate.summaryMessageCountThreshold }

    val maxWindowSizeInK: StateFlow<Float> by lazy { apiConfigDelegate.contextLength }
    val baseContextLengthInK: StateFlow<Float> by lazy { apiConfigDelegate.baseContextLength }
    val maxContextLengthInK: StateFlow<Float> by lazy { apiConfigDelegate.maxContextLengthSetting }
    val enableMaxContextMode: StateFlow<Boolean> by lazy { apiConfigDelegate.enableMaxContextMode }

    // chathistoryrelated
    val chatHistory: StateFlow<List<ChatMessage>> by lazy { chatHistoryDelegate.chatHistory }
    val showChatHistorySelector: StateFlow<Boolean> by lazy {
        chatHistoryDelegate.showChatHistorySelector
    }
    val chatHistories: StateFlow<List<ChatHistory>> by lazy { chatHistoryDelegate.chatHistories }
    val currentChatId: StateFlow<String?> by lazy { chatHistoryDelegate.currentChatId }

    // messageprocessrelated
    val userMessage: StateFlow<TextFieldValue> by lazy { messageProcessingDelegate.userMessage }
    val isLoading: StateFlow<Boolean> by lazy { messageProcessingDelegate.isLoading }

    val activeStreamingChatIds: StateFlow<Set<String>> by lazy { messageProcessingDelegate.activeStreamingChatIds }
    val currentChatIsLoading: StateFlow<Boolean> by lazy {
        kotlinx.coroutines.flow.combine(
            chatHistoryDelegate.currentChatId,
            messageProcessingDelegate.activeStreamingChatIds
        ) { currentId, activeIds ->
            currentId != null && activeIds.contains(currentId)
        }.stateIn(
            scope = viewModelScope,
            started = kotlinx.coroutines.flow.SharingStarted.Eagerly,
            initialValue = false
        )
    }
    val currentChatInputProcessingState: StateFlow<InputProcessingState> by lazy {
        kotlinx.coroutines.flow.combine(
            chatHistoryDelegate.currentChatId,
            messageProcessingDelegate.inputProcessingStateByChatId
        ) { currentId, stateMap ->
            if (currentId == null) return@combine InputProcessingState.Idle
            stateMap[currentId] ?: InputProcessingState.Idle
        }.stateIn(
            scope = viewModelScope,
            started = kotlinx.coroutines.flow.SharingStarted.Eagerly,
            initialValue = InputProcessingState.Idle
        )
    }

    val scrollToBottomEvent: SharedFlow<Unit> by lazy {
        messageProcessingDelegate.scrollToBottomEvent
    }

    // UIstaterelated
    val errorMessage: StateFlow<String?> by lazy { uiStateDelegate.errorMessage }
    val popupMessage: StateFlow<String?> by lazy { uiStateDelegate.popupMessage }
    val toastEvent: StateFlow<String?> by lazy { uiStateDelegate.toastEvent }
    val masterPermissionLevel: StateFlow<PermissionLevel> by lazy {
        uiStateDelegate.masterPermissionLevel
    }

    val currentWindowSize: StateFlow<Int> by lazy { tokenStatsDelegate.currentWindowSizeFlow }
    val inputTokenCount: StateFlow<Int> by lazy { tokenStatsDelegate.cumulativeInputTokensFlow }
    val outputTokenCount: StateFlow<Int> by lazy { tokenStatsDelegate.cumulativeOutputTokensFlow }
    val perRequestTokenCount: StateFlow<Pair<Int, Int>?> by lazy { tokenStatsDelegate.perRequestTokenCountFlow }



    // floating windowrelated
    val isFloatingMode: StateFlow<Boolean> by lazy { floatingWindowDelegate.isFloatingMode }

    val attachments: StateFlow<List<AttachmentInfo>> by lazy { attachmentDelegate.attachments }

    private val _chatHistorySearchQuery = MutableStateFlow("")
    val chatHistorySearchQuery: StateFlow<String> = _chatHistorySearchQuery.asStateFlow()

    fun onChatHistorySearchQueryChange(query: String) {
        _chatHistorySearchQuery.value = query
    }

    fun setHistoryDisplayMode(mode: ChatHistoryDisplayMode) {
        _historyDisplayMode.value = mode
    }

    fun setAutoSwitchCharacterCard(enabled: Boolean) {
        _autoSwitchCharacterCard.value = enabled
    }

    fun toggleAutoSwitchCharacterCard() {
        setAutoSwitchCharacterCard(!_autoSwitchCharacterCard.value)
    }

    private val _historyDisplayMode =
            MutableStateFlow(ChatHistoryDisplayMode.CURRENT_CHARACTER_ONLY)
    val historyDisplayMode: StateFlow<ChatHistoryDisplayMode> = _historyDisplayMode.asStateFlow()

    private val _autoSwitchCharacterCard = MutableStateFlow(false)
    val autoSwitchCharacterCard: StateFlow<Boolean> = _autoSwitchCharacterCard.asStateFlow()

    val isSummarizing: StateFlow<Boolean> by lazy {
        if (::messageCoordinationDelegate.isInitialized) {
            messageCoordinationDelegate.isSummarizing
        } else {
            MutableStateFlow(false)
        }
    }

    fun handleSharedLinks(urls: List<String>) {
        AppLogger.d(TAG, "handleSharedLinks called with ${urls.size} link(s)")
        urls.forEachIndexed { index, url ->
            AppLogger.d(TAG, "  [$index] URL: $url")
        }

        viewModelScope.launch {
            try {
                createNewChat()

                var waitCount = 0
                while (currentChatId.value == null && waitCount < 20) {
                    delay(50)
                    waitCount++
                }

                if (currentChatId.value == null) {
                    AppLogger.e(TAG, "Failed to create chat after waiting")
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_create_failed))
                    return@launch
                }

                val chatId = currentChatId.value
                if (chatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(
                        chatId,
                        InputProcessingState.Processing(context.getString(R.string.chat_processing_shared_files))
                    )
                }

                val now = System.currentTimeMillis()
                val attachmentsToAdd = urls
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .mapIndexed { index, url ->
                        val host = runCatching { Uri.parse(url).host }.getOrNull()
                        val fileName = if (!host.isNullOrBlank()) "${host}.url" else "link.url"
                        AttachmentInfo(
                            filePath = "link_${now}_$index",
                            fileName = fileName,
                            mimeType = "text/plain",
                            fileSize = url.length.toLong(),
                            content = url
                        )
                    }

                attachmentDelegate.addAttachments(attachmentsToAdd)

                messageProcessingDelegate.updateUserMessage(
                    TextFieldValue(context.getString(R.string.chat_prefill_check_file))
                )

                val chatIdForClear = currentChatId.value
                if (chatIdForClear != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(chatIdForClear, InputProcessingState.Idle)
                }

                uiStateDelegate.showToast(context.getString(R.string.chat_added_files_count, attachmentsToAdd.size))
            } catch (e: Exception) {
                AppLogger.e(TAG, "processlinkfailed", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_process_shared_files_failed, e.message ?: ""))
                val chatId = currentChatId.value
                if (chatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(chatId, InputProcessingState.Idle)
                }
            }
        }
    }

    private val _attachmentPanelState = MutableStateFlow(false)
    val attachmentPanelState: StateFlow<Boolean> = _attachmentPanelState

    private val _showWebView = MutableStateFlow(false)
    val showWebView: StateFlow<Boolean> = _showWebView

    val isWorkspaceOpen: StateFlow<Boolean> by lazy {
        combine(currentChatId, chatHistories) { id, histories ->
            histories.find { it.id == id }?.workspace?.isNotBlank() == true
        }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    }

    private val _showAiComputer = MutableStateFlow(false)
    val showAiComputer: StateFlow<Boolean> = _showAiComputer

    private val _webViewRefreshCounter = MutableStateFlow(0)
    val webViewRefreshCounter: StateFlow<Int> = _webViewRefreshCounter

    private val _showWorkspaceFileSelector = MutableStateFlow(false)
    val showWorkspaceFileSelector: StateFlow<Boolean> = _showWorkspaceFileSelector.asStateFlow()

    private val _workspaceFileSearchQuery = MutableStateFlow("")
    val workspaceFileSearchQuery: StateFlow<String> = _workspaceFileSearchQuery.asStateFlow()

    // fileselectrelatedcallback
    private var fileChooserCallback: ((Int, Intent?) -> Unit)? = null

    init {
        // Initialize delegates in correct order to avoid circular references
        initializeDelegates()

        // Setup additional components
        setupPermissionSystemCollection()
        setupAttachmentDelegateToastCollection()

        initializeVoiceService()

        viewModelScope.launch {
            isApiConfigInitialized.collect { initialized ->
                if (initialized) {
                    checkConfigAndShowDialog()
                }
            }
        }
    }

    private fun initializeDelegates() {
        // First initialize chat history delegate
        chatHistoryDelegate =
                ChatHistoryDelegate(
                        context = context,
                        coroutineScope = viewModelScope,
                        onTokenStatisticsLoaded = { chatId, inputTokens, outputTokens, windowSize ->
                            tokenStatsDelegate.setActiveChatId(chatId)
                            tokenStatsDelegate.setTokenCounts(chatId, inputTokens, outputTokens, windowSize)
                        },
                        getEnhancedAiService = { enhancedAiService },
                        ensureAiServiceAvailable = { ensureAiServiceAvailable() },
                        getChatStatistics = {
                            val (inputTokens, outputTokens) = tokenStatsDelegate.getCumulativeTokenCounts()
                            val windowSize = tokenStatsDelegate.getLastCurrentWindowSize()
                            Triple(inputTokens, outputTokens, windowSize)
                        },
                        onScrollToBottom = { messageProcessingDelegate.scrollToBottom() }
                )

        // Then initialize message processing delegate
        messageProcessingDelegate =
                MessageProcessingDelegate(
                        context = context,
                        coroutineScope = viewModelScope,  //  coroutineScope parameters
                        getEnhancedAiService = { enhancedAiService },
                        getChatHistory = { chatId -> chatHistoryDelegate.getChatHistory(chatId) },
                        addMessageToChat = { targetChatId, message ->
                            chatHistoryDelegate.addMessageToChat(message, targetChatId)
                        },
                        saveCurrentChat = {
                            val (inputTokens, outputTokens) =
                                    tokenStatsDelegate.getCumulativeTokenCounts()
                            val currentWindowSize =
                                    tokenStatsDelegate.getLastCurrentWindowSize()
                            chatHistoryDelegate.saveCurrentChat(
                                inputTokens,
                                outputTokens,
                                currentWindowSize
                            )
                            if (currentWindowSize > 0) {
                                // uiStateDelegate.updateCurrentWindowSize(currentWindowSize)
                            }
                        },
                        showErrorMessage = { message -> uiStateDelegate.showErrorMessage(message) },
                        updateChatTitle = { chatId, title ->
                            chatHistoryDelegate.updateChatTitle(chatId, title)
                        },
                        onTurnComplete = { chatId, service ->
                            tokenStatsDelegate.updateCumulativeStatistics(chatId, service)
                            val (inputTokens, outputTokens) =
                                tokenStatsDelegate.getCumulativeTokenCounts(chatId)
                            val windowSize = tokenStatsDelegate.getLastCurrentWindowSize(chatId)
                            chatHistoryDelegate.saveCurrentChat(inputTokens, outputTokens, windowSize, chatIdOverride = chatId)

                            if (isFloatingMode.value) {
                                viewModelScope.launch {
                                    floatingWindowDelegate.notifyFloatingServiceReload()
                                }
                            }
                        },
                        getIsAutoReadEnabled = { isAutoReadEnabled.value },
                        speakMessage = { text, interrupt -> speakMessage(text, interrupt) },
                        onTokenLimitExceeded = { chatId ->
                            messageCoordinationDelegate.handleTokenLimitExceeded(chatId)
                        }
                )

        // Initialize message coordination delegate
        messageCoordinationDelegate =
                MessageCoordinationDelegate(
                        context = context,
                        coroutineScope = viewModelScope,
                        chatHistoryDelegate = chatHistoryDelegate,
                        messageProcessingDelegate = messageProcessingDelegate,
                        tokenStatsDelegate = tokenStatsDelegate,
                        apiConfigDelegate = apiConfigDelegate,
                        attachmentDelegate = attachmentDelegate,
                        uiStateDelegate = uiStateDelegate,
                        getEnhancedAiService = { enhancedAiService },
                        updateWebServerForCurrentChat = ::updateWebServerForCurrentChat,
                        resetAttachmentPanelState = ::resetAttachmentPanelState,
                        clearReplyToMessage = ::clearReplyToMessage,
                        getReplyToMessage = { replyToMessage.value }
                )

        // Finally initialize floating window delegate
        floatingWindowDelegate =
                FloatingWindowDelegate(
                        context = context,
                        coroutineScope = viewModelScope,
                        inputProcessingState = this.currentChatInputProcessingState,
                        chatHistoryFlow = chatHistoryDelegate.chatHistory,
                        chatHistoryDelegate = chatHistoryDelegate,
                        onChatStatsUpdate = { chatId, inputTokens, outputTokens, windowSize ->
                            if (chatId != null) {
                                tokenStatsDelegate.setActiveChatId(chatId)
                                tokenStatsDelegate.setTokenCounts(chatId, inputTokens, outputTokens, windowSize)
                            }
                        }
                )

        viewModelScope.launch {
            chatHistoryDelegate.currentChatId.collect { chatId ->
                tokenStatsDelegate.setActiveChatId(chatId)
                if (chatId != null) {
                    tokenStatsDelegate.bindChatService(chatId, EnhancedAIService.getChatInstance(context, chatId))
                }
            }
        }
    }

    private fun setupPermissionSystemCollection() {
        viewModelScope.launch {
            toolPermissionSystem.masterSwitchFlow.collect { level ->
                uiStateDelegate.updateMasterPermissionLevel(level)
            }
        }
    }

    private fun setupAttachmentDelegateToastCollection() {
        viewModelScope.launch {
            attachmentDelegate.toastEvent.collect { message -> uiStateDelegate.showToast(message) }
        }
    }

    private fun checkIfShouldCreateNewChat() {
        viewModelScope.launch {
            if (chatHistoryDelegate.checkIfShouldCreateNewChat() && isConfigured.value) {
                chatHistoryDelegate.createNewChat()
            }
        }
    }

    /**
     * settingsinputprocessstatelisten
     */
    private fun setupInputProcessingStateListener(service: EnhancedAIService) {
        AppLogger.d(TAG, "EnhancedAIService alreadyjust，startlisteninputprocessstate")
        viewModelScope.launch {
            try {
                service.inputProcessingState.collect { state ->
                    if (::messageProcessingDelegate.isInitialized && messageProcessingDelegate.isLoading.value) {
                        return@collect
                    }
                    if (state is InputProcessingState.Completed &&
                        ::messageCoordinationDelegate.isInitialized &&
                        (messageCoordinationDelegate.isSummarizing.value ||
                         messageCoordinationDelegate.isSendTriggeredSummarizing.value)
                    ) {
                        val targetChatId =
                            if (messageCoordinationDelegate.isSummarizing.value) {
                                messageCoordinationDelegate.summarizingChatId.value
                            } else {
                                messageCoordinationDelegate.sendTriggeredSummarizingChatId.value
                            }

                        if (targetChatId != null) {
                            messageProcessingDelegate.setInputProcessingStateForChat(
                                targetChatId,
                                InputProcessingState.Summarizing(context.getString(R.string.chat_summarizing_memory))
                            )
                        }
                    } else if (::messageProcessingDelegate.isInitialized) {
                        val currentChatId = chatHistoryDelegate.currentChatId.value
                        if (currentChatId != null) {
                            messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, state)
                        }
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "inputprocessstateoutwrong: ${e.message}", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_input_processing_collect_failed, e.message ?: ""))
            }
        }
    }

    // APIconfigurationrelatedmethod
    fun updateApiKey(key: String) = apiConfigDelegate.updateApiKey(key)

    fun updateApiEndpoint(endpoint: String) = apiConfigDelegate.updateApiEndpoint(endpoint)

    fun updateModelName(modelName: String) = apiConfigDelegate.updateModelName(modelName)

    fun updateApiProviderType(providerType: ApiProviderType) = apiConfigDelegate.updateApiProviderType(providerType)
    fun saveApiSettings() = apiConfigDelegate.saveApiSettings()
    fun useDefaultConfig() {
        if (apiConfigDelegate.useDefaultConfig()) {
            uiStateDelegate.showToast(context.getString(R.string.chat_use_default_config_continue))
        } else {
            uiStateDelegate.showErrorMessage(context.getString(R.string.chat_default_config_incomplete))
        }
    }
    fun toggleAiPlanning() {
        apiConfigDelegate.toggleAiPlanning()
    }

    fun toggleThinkingMode() {
        apiConfigDelegate.toggleThinkingMode()
    }

    fun toggleThinkingGuidance() {
        apiConfigDelegate.toggleThinkingGuidance()
    }

    fun updateThinkingQualityLevel(level: Int) {
        apiConfigDelegate.updateThinkingQualityLevel(level)
    }

    fun toggleMemoryQuery() {
        apiConfigDelegate.toggleMemoryQuery()
    }

    fun updateContextLength(length: Float) {
        apiConfigDelegate.updateContextLength(length)
    }

    fun updateMaxContextLength(length: Float) {
        apiConfigDelegate.updateMaxContextLength(length)
    }

    fun toggleEnableMaxContextMode() {
        apiConfigDelegate.toggleEnableMaxContextMode()
    }

    fun updateSummaryTokenThreshold(threshold: Float) {
        apiConfigDelegate.updateSummaryTokenThreshold(threshold)
    }

    fun toggleEnableSummary() {
        apiConfigDelegate.toggleEnableSummary()
    }

    fun toggleEnableSummaryByMessageCount() {
        apiConfigDelegate.toggleEnableSummaryByMessageCount()
    }

    fun updateSummaryMessageCountThreshold(threshold: Int) {
        apiConfigDelegate.updateSummaryMessageCountThreshold(threshold)
    }

    fun toggleTools() {
        apiConfigDelegate.toggleTools()
    }

    fun toggleDisableStreamOutput() {
        apiConfigDelegate.toggleDisableStreamOutput()
    }

    // chathistoryrelatedmethod
    fun createNewChat(characterCardName: String? = null) {
        chatHistoryDelegate.createNewChat(characterCardName)
    }

    fun switchChat(chatId: String) {
        chatHistoryDelegate.switchChat(chatId)

        if (_showWebView.value) {
            updateWebServerForCurrentChat(chatId)
            viewModelScope.launch {
                refreshWebView()
            }
        }

        if (_autoSwitchCharacterCard.value) {
            viewModelScope.launch {
                autoSwitchCharacterCardForChat(chatId)
            }
        }
    }

    fun deleteChatHistory(chatId: String) {
        chatHistoryDelegate.deleteChatHistory(chatId) { deleted ->
            if (!deleted) {
                uiStateDelegate.showToast(context.getString(R.string.chat_locked_cannot_delete))
            }
        }
    }

    fun clearCurrentChat() {
        chatHistoryDelegate.clearCurrentChat { deleted ->
            if (deleted) {
                uiStateDelegate.showToast(context.getString(R.string.chat_cleared))
            } else {
                uiStateDelegate.showToast(context.getString(R.string.chat_locked_cannot_delete))
            }
        }
    }
    fun toggleChatHistorySelector() = chatHistoryDelegate.toggleChatHistorySelector()
    fun showChatHistorySelector(show: Boolean) {
        chatHistoryDelegate.showChatHistorySelector(show)
    }

    private suspend fun autoSwitchCharacterCardForChat(chatId: String) {
        val targetHistory = chatHistories.value.firstOrNull { it.id == chatId } ?: return
        val targetCardName = targetHistory.characterCardName ?: return

        runCatching {
            val targetCard = characterCardManager.findCharacterCardByName(targetCardName) ?: return
            val activeId = characterCardManager.activeCharacterCardIdFlow.first()
            if (activeId != targetCard.id) {
                characterCardManager.setActiveCharacterCard(targetCard.id)
            }
        }.onFailure { throwable ->
            AppLogger.w(TAG, "Auto switch character card failed: ${throwable.message}")
        }
    }

    /** createchatbranch */
    fun createBranch(upToMessageTimestamp: Long? = null) {
        chatHistoryDelegate.createBranch(upToMessageTimestamp)
        uiStateDelegate.showToast(context.getString(R.string.chat_branch_created))
    }

    fun insertSummary(index: Int, message: ChatMessage) {
        viewModelScope.launch {
            try {
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId == null) {
                    uiStateDelegate.showToast(context.getString(R.string.chat_no_active_conversation))
                    return@launch
                }

                messageProcessingDelegate.setInputProcessingStateForChat(
                    currentChatId,
                    InputProcessingState.Summarizing(context.getString(R.string.chat_summarizing_generating))
                )

                // getcurrentchathistory
                val currentHistory = chatHistoryDelegate.chatHistory.value

                val insertPosition = if (message.sender == "user") {
                    index
                } else {
                    index + 1
                }

                val historyForSummary = currentHistory.subList(0, insertPosition)

                val lastSummaryIndex = historyForSummary.indexOfLast { it.sender == "summary" }
                val messagesToSummarize = when {
                    lastSummaryIndex == -1 -> historyForSummary
                    else -> historyForSummary.subList(lastSummaryIndex + 1, historyForSummary.size)
                }.filter { it.sender == "user" || it.sender == "ai" }

                if (messagesToSummarize.isEmpty()) {
                    uiStateDelegate.showToast(context.getString(R.string.chat_no_messages_to_summarize))
                    messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
                    return@launch
                }

                uiStateDelegate.showToast(context.getString(R.string.chat_summarizing_generating))

                if (enhancedAiService == null) {
                    uiStateDelegate.showToast(context.getString(R.string.chat_ai_service_not_initialized))
                    messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
                    return@launch
                }

                val summaryMessage = AIMessageManager.summarizeMemory(
                    enhancedAiService!!,
                    historyForSummary,
                    autoContinue = false
                )

                if (summaryMessage != null) {
                    chatHistoryDelegate.addSummaryMessage(summaryMessage, insertPosition)

                    val newHistoryForTokens =
                        AIMessageManager.getMemoryFromMessages(chatHistoryDelegate.chatHistory.value)
                    val chatService = enhancedAiService!!.getAIServiceForFunction(FunctionType.CHAT)
                    val newWindowSize = chatService.calculateInputTokens("", newHistoryForTokens)
                    val (inputTokens, outputTokens) = tokenStatsDelegate.getCumulativeTokenCounts()
                    chatHistoryDelegate.saveCurrentChat(inputTokens, outputTokens, newWindowSize)
                    tokenStatsDelegate.setTokenCounts(inputTokens, outputTokens, newWindowSize)

                    uiStateDelegate.showToast(context.getString(R.string.chat_summary_inserted))
                } else {
                    uiStateDelegate.showToast(context.getString(R.string.chat_summary_generation_failed))
                }

                messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
            } catch (e: Exception) {
                AppLogger.e(TAG, "endwhenerror", e)
                uiStateDelegate.showToast(context.getString(R.string.chat_insert_summary_failed, e.message ?: ""))
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
                }
            }
        }
    }

    fun deleteMessage(index: Int) {
        AppLogger.d(TAG, "deletemessage，: $index")
        val chatIdSnapshot = chatHistoryDelegate.currentChatId.value
        val historySnapshot = chatHistoryDelegate.chatHistory.value
        val timestampSnapshot = historySnapshot.getOrNull(index)?.timestamp
        if (chatIdSnapshot != null && timestampSnapshot != null) {
            chatHistoryDelegate.deleteMessageByTimestamp(chatIdSnapshot, timestampSnapshot)
        } else {
            chatHistoryDelegate.deleteMessage(index)
        }
    }

    fun deleteMessagesFrom(index: Int) {
        viewModelScope.launch {
            AppLogger.d(TAG, "from $index startdeletebackmessage")
            chatHistoryDelegate.deleteMessagesFrom(index)
        }
    }

    fun deleteMessages(indices: Set<Int>) {
        viewModelScope.launch {
            AppLogger.d(TAG, "deletemessage，: $indices")
            val sortedIndices = indices.sortedDescending()
            sortedIndices.forEach { index ->
                chatHistoryDelegate.deleteMessage(index)
            }
            AppLogger.d(TAG, "deletedone")
        }
    }

    fun shareMessages(
        context: Context,
        messageIndices: Set<Int>,
        userMessageColor: Color,
        aiMessageColor: Color,
        userTextColor: Color,
        aiTextColor: Color,
        systemMessageColor: Color,
        systemTextColor: Color,
        thinkingBackgroundColor: Color,
        thinkingTextColor: Color,
        chatStyle: ChatStyle,
        onSuccess: (Uri) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                AppLogger.d(TAG, "startdoneimage，message: $messageIndices")

                // getcurrentchathistory
                val currentHistory = chatHistoryDelegate.chatHistory.value

                if (messageIndices.any { it < 0 || it >= currentHistory.size }) {
                    onError(context.getString(R.string.chat_invalid_message_index))
                    return@launch
                }

                val selectedMessages = messageIndices.sorted().map { currentHistory[it] }

                AppLogger.d(TAG, "doneimage，mediummessage: ${selectedMessages.size}")

                val imageFile = MessageImageGenerator
                    .generateMessageImage(
                        context = context,
                        messages = selectedMessages,
                        userMessageColor = userMessageColor,
                        aiMessageColor = aiMessageColor,
                        userTextColor = userTextColor,
                        aiTextColor = aiTextColor,
                        systemMessageColor = systemMessageColor,
                        systemTextColor = systemTextColor,
                        thinkingBackgroundColor = thinkingBackgroundColor,
                        thinkingTextColor = thinkingTextColor,
                        chatStyle = chatStyle
                    )

                AppLogger.d(TAG, "imagefiledonesuccess: ${imageFile.absolutePath}, largesmall: ${imageFile.length()} bytes")

                // using FileProvider get Uri
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    imageFile
                )

                AppLogger.d(TAG, "Uri getsuccess: $uri")

                onSuccess(uri)

            } catch (e: Exception) {
                AppLogger.e(TAG, "doneimagefailed", e)
                onError(context.getString(R.string.chat_generate_share_image_failed, e.message ?: ""))
            }
        }
    }

    fun saveCurrentChat() {
        val (inputTokens, outputTokens) = tokenStatsDelegate.getCumulativeTokenCounts()
        val currentWindowSize = tokenStatsDelegate.getLastCurrentWindowSize()
        chatHistoryDelegate.saveCurrentChat(inputTokens, outputTokens, currentWindowSize)
    }

    // addmessageeditmethod
    fun updateMessage(index: Int, editedMessage: ChatMessage) {
        viewModelScope.launch {
            try {
                // getcurrentchathistory
                val currentHistory = chatHistoryDelegate.chatHistory.value.toMutableList()

                if (index < 0 || index >= currentHistory.size) {
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_invalid_message_index))
                    return@launch
                }

                // updatemessage
                currentHistory[index] = editedMessage

                chatHistoryDelegate.updateChatHistory(currentHistory)

                chatHistoryDelegate.addMessageToChat(editedMessage)

                tokenStatsDelegate.updateCumulativeStatistics()
                val (inputTokens, outputTokens) = tokenStatsDelegate.getCumulativeTokenCounts()
                val currentWindowSize = tokenStatsDelegate.getLastCurrentWindowSize()
                chatHistoryDelegate.saveCurrentChat(
                    inputTokens,
                    outputTokens,
                    currentWindowSize
                )

                uiStateDelegate.showToast(context.getString(R.string.chat_message_updated))
            } catch (e: Exception) {
                AppLogger.e(TAG, "updatemessagefailed", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_update_message_failed, e.message ?: ""))
            }
        }
    }

    /**
     */
    fun rewindAndResendMessage(index: Int, editedContent: String) {
        viewModelScope.launch {
            try {
                // getcurrentchathistory
                val currentHistory = chatHistoryDelegate.chatHistory.value.toMutableList()

                if (index < 0 || index >= currentHistory.size) {
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_invalid_message_index))
                    return@launch
                }

                val targetMessage = currentHistory[index]

                if (targetMessage.sender != "user") {
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_only_user_message_allowed))
                    return@launch
                }

                val rewindTimestamp = if (index > 0) {
                    currentHistory[index - 1].timestamp
                } else {
                    0L
                }

                val chatId = currentChatId.value
                val currentChat = chatHistories.value.find { it.id == chatId }
                val workspacePath = currentChat?.workspace
                val workspaceEnv = currentChat?.workspaceEnv

                AppLogger.d(TAG, "[Rewind] Target message timestamp: ${targetMessage.timestamp}")
                if (index > 0) {
                    AppLogger.d(TAG, "[Rewind] Previous message timestamp: ${currentHistory[index - 1].timestamp}")
                } else {
                    AppLogger.d(TAG, "[Rewind] No previous message, target is the first message.")
                }
                AppLogger.d(TAG, "[Rewind] Timestamp passed to syncState: $rewindTimestamp")

                if (!workspacePath.isNullOrBlank()) {
                    AppLogger.d(TAG, "Rewinding workspace to timestamp: $rewindTimestamp")
                    withContext(Dispatchers.IO) {
                        WorkspaceBackupManager.getInstance(context)
                            .syncState(workspacePath, rewindTimestamp, workspaceEnv)
                    }
                    AppLogger.d(TAG, "Workspace rewind complete.")
                }

                val rewindHistory = currentHistory.subList(0, index)

                val timestampOfFirstDeletedMessage = currentHistory[index].timestamp

                chatHistoryDelegate.truncateChatHistory(
                        rewindHistory,
                        timestampOfFirstDeletedMessage
)

                uiStateDelegate.showToast(context.getString(R.string.chat_preparing_resend))

                messageProcessingDelegate.updateUserMessage(editedContent)
                sendUserMessage(isTwentAgent = true)
            } catch (e: Exception) {
                AppLogger.e(TAG, "timenewsendmessagefailed", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_rewind_failed, e.message ?: ""))
            }
        }
    }

    suspend fun previewWorkspaceChangesForMessage(index: Int): List<WorkspaceBackupManager.WorkspaceFileChange> {
        return withContext(Dispatchers.IO) {
            try {
                val currentHistory = chatHistoryDelegate.chatHistory.value.toMutableList()

                if (index < 0 || index >= currentHistory.size) {
                    emptyList()
                } else {
                    val rewindTimestamp = if (index > 0) {
                        currentHistory[index - 1].timestamp
                    } else {
                        0L
                    }

                    val chatId = currentChatId.value
                    val currentChat = chatHistories.value.find { it.id == chatId }
                    val workspacePath = currentChat?.workspace
                    val workspaceEnv = currentChat?.workspaceEnv

                    if (workspacePath.isNullOrBlank()) {
                        emptyList()
                    } else {
                        WorkspaceBackupManager.getInstance(context)
                            .previewChangesForRewind(workspacePath, workspaceEnv, rewindTimestamp)
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "morefailed", e)
                emptyList()
            }
        }
    }

    fun rollbackToMessage(index: Int) {
        viewModelScope.launch {
            try {
                val currentHistory = chatHistoryDelegate.chatHistory.value.toMutableList()

                if (index < 0 || index >= currentHistory.size) {
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_invalid_message_index))
                    return@launch
                }

                val targetMessage = currentHistory[index]

                if (targetMessage.sender != "user") {
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_only_user_message_allowed))
                    return@launch
                }

                val rewindTimestamp = if (index > 0) {
                    currentHistory[index - 1].timestamp
                } else {
                    0L
                }

                val chatId = currentChatId.value
                val currentChat = chatHistories.value.find { it.id == chatId }
                val workspacePath = currentChat?.workspace
                val workspaceEnv = currentChat?.workspaceEnv

                if (!workspacePath.isNullOrBlank()) {
                    AppLogger.d(TAG, "[Rollback] Rewinding workspace to timestamp: $rewindTimestamp")
                    withContext(Dispatchers.IO) {
                        WorkspaceBackupManager.getInstance(context)
                            .syncState(workspacePath, rewindTimestamp, workspaceEnv)
                    }
                    AppLogger.d(TAG, "[Rollback] Workspace rewind complete.")
                }

                val newHistory = currentHistory.subList(0, index)

                val timestampOfFirstDeletedMessage = currentHistory[index].timestamp
                chatHistoryDelegate.truncateChatHistory(
                    newHistory,
                    timestampOfFirstDeletedMessage
                )

                // Strip XML-like tags from message content
                val plainText = targetMessage.content.replace(Regex("<[^>]*>"), "").trim()
                updateUserMessage(TextFieldValue(plainText))

                uiStateDelegate.showToast(context.getString(R.string.chat_rolled_back_message_in_input))
            } catch (e: Exception) {
                AppLogger.e(TAG, "timetomessagefailed", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_rollback_failed, e.message ?: ""))
            }
        }
    }

    // messageprocessrelatedmethod
    fun updateUserMessage(value: TextFieldValue) {
        messageProcessingDelegate.updateUserMessage(value)
        val message = value.text
        val lastAt = message.lastIndexOf('@')
        if (isWorkspaceOpen.value && lastAt != -1) {
            val substringAfterAt = message.substring(lastAt + 1)
            if (substringAfterAt.contains(' ')) {
                _showWorkspaceFileSelector.value = false
                _workspaceFileSearchQuery.value = ""
            } else {
                _showWorkspaceFileSelector.value = true
                _workspaceFileSearchQuery.value = substringAfterAt
            }
        } else {
            _showWorkspaceFileSelector.value = false
            _workspaceFileSearchQuery.value = ""
        }
    }

fun sendUserMessage(
    promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT,
    isTwentAgent: Boolean = false
) {
    // If this is a Twent agent chat, set conversation history on the brain
    // so snapshot/branch can capture the actual conversation
    if (isTwentAgent) {
        val brainChatId = chatHistoryDelegate.currentChatId.value
        if (brainChatId != null) {
            try {
                val handler = com.twent.core.tools.AIToolHandler.getInstance(context)
                val brain = com.twent.api.chat.brain.TwAgentChatBrain.getForChat(
                    context, handler, brainChatId
                )
                // Build conversation history from current chat messages
                val history = (chatHistoryDelegate.chatHistory.value).mapNotNull { msg ->
                    val role = when (msg.sender) {
                        "user", "me" -> "user"
                        else -> "assistant"
                    }
                    if (msg.content.isNotBlank()) role to msg.content else null
                }
                if (history.isNotEmpty()) {
                    brain.setConversationHistory(history)
                }
            } catch (_: Exception) { }
        }

        // Consume any queued turn (/queue) and prepend it to the message
        val queuedPrefix = try {
            val handler = com.twent.core.tools.AIToolHandler.getInstance(context)
            val qChatId = chatHistoryDelegate.currentChatId.value ?: ""
            val brain = com.twent.api.chat.brain.TwAgentChatBrain.getForChat(
                context, handler, qChatId
            )
            brain.consumeQueuedTurn()?.let { "[Queued: $it]\n" } ?: ""
        } catch (_: Exception) { "" }

        val currentText = queuedPrefix + userMessage.value.text.trim()
        if (currentText.startsWith("/")) {
            val chatId = brainChatId
            if (chatId != null) {
                try {
                    val handler = com.twent.core.tools.AIToolHandler.getInstance(context)
                    val brain = com.twent.api.chat.brain.TwAgentChatBrain.getForChat(
                        context, handler, chatId
                    )
                    val result = brain.processSlashCommand(currentText, chatId)
                    if (result.wasSlashCommand) {
                        val cleaned = result.cleanedInput
                        if (cleaned != null && cleaned.isNotBlank()) {
                            // Skill was loaded AND the user added a follow-up
                            // question. Keep the follow-up in the input and
                            // fall through to send it (with the loaded skill's
                            // content already in the system prompt).
                            messageProcessingDelegate.updateUserMessage(cleaned)
                        } else {
                            // Slash command only — clear input, nothing to send
                            messageProcessingDelegate.updateUserMessage("")
                            return
                        }
                    }
                    // wasSlashCommand = false: unknown command, send to AI normally
                    // If there's a displayMessage, show it as a hint
                    if (result.displayMessage?.isNotBlank() == true) {
                        android.util.Log.d("TwAgentChatBrain", "Slash not handled: $currentText - ${result.displayMessage}")
                    }
                } catch (e: Exception) {
                    android.util.Log.e("TwAgentChatBrain", "Error processing slash command", e)
                }
            }
        } else if (currentText.isNotBlank()) {
            // ─── KEYWORD-BASED SKILLS PRELOAD ──────────────────────────
            // Non-slash user message: scan for trigger keywords in installed
            // skills' YAML frontmatter, auto-load matching ones for the
            // session. hermes-agent progressive-disclosure pattern.
            val chatId = brainChatId
            if (chatId != null) {
                try {
                    val handler = com.twent.core.tools.AIToolHandler.getInstance(context)
                    val brain = com.twent.api.chat.brain.TwAgentChatBrain.getForChat(
                        context, handler, chatId
                    )
                    val auto = brain.autoActivateSkillsForMessage(currentText)
                    if (auto.hasNew) {
                        auto.summaryMessage?.let { msg ->
                            uiStateDelegate.showToast(msg)
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("TwAgentChatBrain", "Auto-activation failed", e)
                }
            }
        }
    }
    messageCoordinationDelegate.sendUserMessage(promptFunctionType, isTwentAgent = isTwentAgent)
}

    // ─── SLASH COMMAND AUTOCOMPLETE ──────────────────────────────────────────

    /**
     * Get slash command suggestions for autocomplete.
     * Called by AIChatScreen when user types "/".
     */
    fun getSlashCommandSuggestions(filter: String = ""): List<com.twent.api.chat.brain.TwAgentChatBrain.SlashSuggestion> {
        return try {
            val chatId = chatHistoryDelegate.currentChatId.value ?: return emptyList()
            val handler = com.twent.core.tools.AIToolHandler.getInstance(context)
            val brain = com.twent.api.chat.brain.TwAgentChatBrain.getForChat(context, handler, chatId)
            brain.getSlashSuggestions(filter)
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Error getting slash suggestions", e)
            emptyList()
        }
    }

    fun startUIAutomation(task: String) {
        viewModelScope.launch {
            val controller = com.twent.services.automation.AutomationController.getInstance(context)
            controller.runAutomationTask(
                task = task,
                maxSteps = 150,
                onStatusChange = { status ->
                    AppLogger.d(TAG, "UI Automation: $status")
                },
                onComplete = { success, message ->
                    AppLogger.d(TAG, "UI Automation complete: success=$success, message=$message")
                    // Disable UI Agent mode after completion
                    UIAgentModeManager.setEnabled(false)
                    UIAgentModeManager.setRunning(false)
                    // Notify completion
                    UIAgentModeManager.notifyComplete(success)
                }
            )
            // Mark as running
            UIAgentModeManager.setRunning(true)
        }
    }

    fun cancelCurrentMessage() {
        if (::messageCoordinationDelegate.isInitialized) {
            messageCoordinationDelegate.cancelSummary()
        }
        val chatId = chatHistoryDelegate.currentChatId.value
        if (chatId != null) {
            messageProcessingDelegate.cancelMessage(chatId)
        }
        uiStateDelegate.showToast(context.getString(R.string.chat_cancelled_current_conversation))
    }

    // UIstaterelatedmethod
    fun showErrorMessage(message: String) = uiStateDelegate.showErrorMessage(message)
    fun clearError() = uiStateDelegate.clearError()
    fun dismissErrorDialog() {
        uiStateDelegate.clearError()
        val chatId = chatHistoryDelegate.currentChatId.value
        if (chatId != null) {
            messageProcessingDelegate.setInputProcessingStateForChat(chatId, InputProcessingState.Idle)
            EnhancedAIService.getChatInstance(context, chatId)?.setInputProcessingState(InputProcessingState.Idle)
        }
    }
    fun popupMessage(message: String) = uiStateDelegate.showPopupMessage(message)
    fun clearPopupMessage() = uiStateDelegate.clearPopupMessage()
    fun showToast(message: String) = uiStateDelegate.showToast(message)
    fun clearToastEvent() = uiStateDelegate.clearToastEvent()

    // floating windowrelatedmethod
    fun onFloatingButtonClick(mode: FloatingMode, permissionLauncher: ActivityResultLauncher<String>, colorScheme: ColorScheme, typography: Typography) {
        viewModelScope.launch {
            if (isFloatingMode.value) {
                toggleFloatingMode()
                return@launch
            }

            when(mode) {
                FloatingMode.WINDOW -> launchFloatingWindowWithPermissionCheck(permissionLauncher) {
                    launchFloatingModeIn(FloatingMode.WINDOW, colorScheme, typography)
                }
                // FULLSCREEN voice-overlay mode has been removed — the in-app "purple-pink
                // overlay" AI agent it triggered was the buggy death-threat overlay the user
                // replaced with the system-level voice agent (voice/v2/Agent.kt, activated by
                // home/power long-press). Treat any straggler FULLSCREEN entry points as no-ops
                // so this overlay can never be reached again.
                FloatingMode.FULLSCREEN -> {
                    AppLogger.d(TAG, "FULLSCREEN voice overlay is disabled — use the system-level voice agent instead.")
                }
                FloatingMode.SCREEN_OCR -> launchFloatingWindowWithPermissionCheck(permissionLauncher) {
                    launchFloatingModeIn(FloatingMode.WINDOW, colorScheme, typography)
                }
                FloatingMode.BALL,
                FloatingMode.VOICE_BALL,
                FloatingMode.RESULT_DISPLAY,
                FloatingMode.DYNAMIC_ISLAND -> {
                    AppLogger.d(TAG, "notactuallynowfloating windowmode: $mode")
                }
            }
        }
    }


    fun toggleFloatingMode(colorScheme: ColorScheme? = null, typography: Typography? = null) {
        floatingWindowDelegate.toggleFloatingMode(colorScheme, typography)
    }

    // permissionrelatedmethod
    fun toggleMasterPermission() {
        viewModelScope.launch {
            val newLevel =
                    if (masterPermissionLevel.value == PermissionLevel.ASK) {
                        PermissionLevel.ALLOW
                    } else {
                        PermissionLevel.ASK
                    }
            toolPermissionSystem.saveMasterSwitch(newLevel)

        }
    }

    /** Handles a file or image attachment selected by the user */
    fun handleAttachment(filePath: String) {
        viewModelScope.launch {
            try {
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId == null) return@launch

                messageProcessingDelegate.setInputProcessingStateForChat(
                    currentChatId,
                    InputProcessingState.Processing(context.getString(R.string.chat_processing_attachment))
                )

                attachmentDelegate.handleAttachment(filePath)

                messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
            } catch (e: Exception) {
                AppLogger.e(TAG, "processitemfailed", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_attachment_processing_failed, e.message ?: ""))
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
                }
            }
        }
    }

    /** Removes an attachment by its file path */
    fun removeAttachment(filePath: String) {
        attachmentDelegate.removeAttachment(filePath)
    }

    /** Inserts a reference to an attachment at the current cursor position in the user's message */
    fun insertAttachmentReference(attachment: AttachmentInfo) {
        val currentMessage = userMessage.value
        val attachmentRef = attachmentDelegate.createAttachmentReference(attachment)

        // Insert at the end of the current message
        val currentText = currentMessage.text
        val newText = "$currentText $attachmentRef "
        updateUserMessage(TextFieldValue(newText, selection = TextRange(newText.length)))

        // Show a toast to confirm insertion
        uiStateDelegate.showToast(context.getString(R.string.chat_inserted_attachment_ref, attachment.fileName))
    }

    fun hideWorkspaceFileSelector() {
        _showWorkspaceFileSelector.value = false
    }

    /** Captures the current screen content and attaches it to the message */
    fun captureScreenContent() {
        viewModelScope.launch {
            try {
                messageProcessingDelegate.updateUserMessage(TextFieldValue(""))

                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId == null) return@launch

                messageProcessingDelegate.setInputProcessingStateForChat(
                    currentChatId,
                    InputProcessingState.Processing(context.getString(R.string.chat_fetching_screen_content))
                )
                uiStateDelegate.showToast(context.getString(R.string.chat_fetching_screen_content))

                attachmentDelegate.captureScreenContent()

                messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
            } catch (e: Exception) {
                AppLogger.e(TAG, "contentfailed", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_capture_screen_failed, e.message ?: ""))
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
                }
            }
        }
    }

    fun captureNotifications() {
        viewModelScope.launch {
            try {
                messageProcessingDelegate.updateUserMessage(TextFieldValue(""))

                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId == null) return@launch

                messageProcessingDelegate.setInputProcessingStateForChat(
                    currentChatId,
                    InputProcessingState.Processing(context.getString(R.string.chat_fetching_notifications))
                )
                uiStateDelegate.showToast(context.getString(R.string.chat_fetching_notifications))

                attachmentDelegate.captureNotifications()

                messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
            } catch (e: Exception) {
                AppLogger.e(TAG, "getnotifydatafailed", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_fetch_notifications_failed, e.message ?: ""))
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
                }
            }
        }
    }

    fun captureLocation() {
        viewModelScope.launch {
            try {
                messageProcessingDelegate.updateUserMessage(TextFieldValue(""))

                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId == null) return@launch

                messageProcessingDelegate.setInputProcessingStateForChat(
                    currentChatId,
                    InputProcessingState.Processing(context.getString(R.string.chat_fetching_location))
                )
                uiStateDelegate.showToast(context.getString(R.string.chat_fetching_location))

                attachmentDelegate.captureLocation()

                messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error capturing location", e)
                uiStateDelegate.showToast(context.getString(R.string.chat_fetch_location_failed, e.message ?: ""))
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
                }
            }
        }
    }

    /**
     */
    fun captureMemoryFolders(folderPaths: List<String>) {
        viewModelScope.launch {
            try {
                messageProcessingDelegate.updateUserMessage(TextFieldValue(""))
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId == null) return@launch
                messageProcessingDelegate.setInputProcessingStateForChat(
                    currentChatId,
                    InputProcessingState.Processing(context.getString(R.string.chat_attaching_memory_folders))
                )
                uiStateDelegate.showToast(context.getString(R.string.chat_attaching_memory_folders))

                attachmentDelegate.captureMemoryFolders(folderPaths)

                messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
            } catch (e: Exception) {
                AppLogger.e(TAG, "filefailed", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_attach_memory_folders_failed, e.message ?: ""))
                val currentChatId = chatHistoryDelegate.currentChatId.value
                if (currentChatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(currentChatId, InputProcessingState.Idle)
                }
            }
        }
    }

    /** Handles a photo taken by the camera */
    fun handleTakenPhoto(uri: Uri) {
        viewModelScope.launch {
            attachmentDelegate.handleTakenPhoto(uri)
        }
    }

    /**
     * Handles shared files from external apps
     * Creates a new chat, attaches files, and pre-fills message
     */
    fun handleSharedFiles(uris: List<Uri>) {
        AppLogger.d(TAG, "handleSharedFiles called with ${uris.size} file(s)")
        uris.forEachIndexed { index, uri ->
            AppLogger.d(TAG, "  [$index] URI: $uri")
        }

        viewModelScope.launch {
            try {
                AppLogger.d(TAG, "Creating new chat for shared files...")
                // Create a new chat for the shared file(s)
                createNewChat()

                // Wait for chat to be created
                var waitCount = 0
                while (currentChatId.value == null && waitCount < 20) {
                    delay(50)
                    waitCount++
                }

                if (currentChatId.value == null) {
                    AppLogger.e(TAG, "Failed to create chat after waiting")
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_create_failed))
                    return@launch
                }

                AppLogger.d(TAG, "Chat created successfully: ${currentChatId.value}")

                // Show processing state
                val chatId = currentChatId.value
                if (chatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(
                        chatId,
                        InputProcessingState.Processing(context.getString(R.string.chat_processing_shared_files))
                    )
                }

                // Attach each file
                AppLogger.d(TAG, "Starting to attach ${uris.size} file(s)...")
                uris.forEachIndexed { index, uri ->
                    val filePath = uri.toString()
                    AppLogger.d(TAG, "Attaching file [$index]: $filePath")
                    attachmentDelegate.handleAttachment(filePath)
                    delay(100) // Small delay between files
                }
                AppLogger.d(TAG, "All files attached successfully")

                // Set the pre-filled message
                AppLogger.d(TAG, "Setting pre-filled message")
                messageProcessingDelegate.updateUserMessage(TextFieldValue(context.getString(R.string.chat_prefill_check_file)))

                // Clear processing state
                val chatIdForClear = currentChatId.value
                if (chatIdForClear != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(chatIdForClear, InputProcessingState.Idle)
                }

                AppLogger.d(TAG, "Successfully processed shared files")
                uiStateDelegate.showToast(context.getString(R.string.chat_added_files_count, uris.size))
            } catch (e: Exception) {
                AppLogger.e(TAG, "processfilefailed", e)
                uiStateDelegate.showErrorMessage(context.getString(R.string.chat_process_shared_files_failed, e.message ?: ""))
                val chatId = currentChatId.value
                if (chatId != null) {
                    messageProcessingDelegate.setInputProcessingStateForChat(chatId, InputProcessingState.Idle)
                }
            }
        }
    }

    fun ensureAiServiceAvailable() {
        if (enhancedAiService == null) {
            viewModelScope.launch {
                try {
                    AppLogger.d(TAG, "createdefaultEnhancedAIServiceinstance")
                    apiConfigDelegate.useDefaultConfig()

                    // waitserviceinstancecreatedone
                    var retryCount = 0
                    while (enhancedAiService == null && retryCount < 3) {
                        kotlinx.coroutines.delay(500)
                        retryCount++
                    }

                    if (enhancedAiService == null) {
                        AppLogger.e(TAG, "nonecreateEnhancedAIServiceinstance")
                        uiStateDelegate.showErrorMessage(context.getString(R.string.chat_ai_service_init_network_hint))
                    } else {
                        AppLogger.d(TAG, "successcreateEnhancedAIServiceinstance")
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "createEnhancedAIServiceinstancewhenoutwrong", e)
                    uiStateDelegate.showErrorMessage(context.getString(R.string.chat_ai_service_init_failed, e.message ?: ""))
                }
            }
        }
    }

    fun resetAttachmentPanelState() {
        _attachmentPanelState.value = false
    }

    fun updateAttachmentPanelState(isExpanded: Boolean) {
        _attachmentPanelState.value = isExpanded
    }

    fun toggleWebView() {
        if (!_showWebView.value && _showAiComputer.value) {
            _showAiComputer.value = false
            AppLogger.d(TAG, "AIalreadyoff（byatopen）")
        }

        if (!_showWebView.value) {
            // Get the WORKSPACE server instance and ensure it's running
            val workspaceServer = LocalWebServer.getInstance(context, LocalWebServer.ServerType.WORKSPACE)
            if (!workspaceServer.isRunning()) {
                try {
                    workspaceServer.start()
                } catch (e: IOException) {
                    AppLogger.e(TAG, "Failed to start workspace web server", e)
                    showErrorMessage(context.getString(R.string.chat_start_workspace_server_failed))
                    return
                }
            }

            // getcurrentchatID
            val chatId = currentChatId.value
            if (chatId != null) {
                updateWebServerForCurrentChat(chatId)
            } else {
                viewModelScope.launch {
                    createNewChat()

                    // waitchatIDcreatedone
                    var waitCount = 0
                    while (currentChatId.value == null && waitCount < 10) {
                        delay(100)
                        waitCount++
                    }

                    currentChatId.value?.let { newChatId ->
                        updateWebServerForCurrentChat(newChatId)
                    }
                }
            }
        }

        val newShowState = !_showWebView.value
        _showWebView.value = newShowState

        if (_showWebView.value) {
            _webViewRefreshCounter.value += 1
        }
    }


    fun updateWebServerForCurrentChat(chatId: String) {
        try {
            // Find the chat and its workspace
            val chat = chatHistories.value.find { it.id == chatId }
            val workspacePath = chat?.workspace
            val workspaceEnv = chat?.workspaceEnv

            if (workspacePath == null) {
                AppLogger.w(TAG, "Chat $chatId has no workspace bound. Web server not updated.")
                return
            }

            val webServer = LocalWebServer.getInstance(context, LocalWebServer.ServerType.WORKSPACE)
            if (!webServer.isRunning()) {
                webServer.start()
            }
            webServer.updateChatWorkspace(workspacePath, workspaceEnv)
            AppLogger.d(TAG, "Webservicenullbetweenalreadyupdatefor: $workspacePath env=$workspaceEnv for chat $chatId")
        } catch (e: Exception) {
            AppLogger.e(TAG, "updateWebservicenullbetweenfailed", e)
            uiStateDelegate.showErrorMessage(context.getString(R.string.chat_update_workspace_server_failed, e.message ?: ""))
        }
    }

    fun refreshWebView() {
        _webViewRefreshCounter.value += 1
    }

    private suspend fun checkConfigAndShowDialog() {
        val modelConfigManager = ModelConfigManager(context)
        var hasDefaultKey = false

        withContext(Dispatchers.IO) {
            val configIds = modelConfigManager.configListFlow.first()

            for (id in configIds) {
                val config = modelConfigManager.getModelConfigFlow(id).first()
                if (config.apiKey== ApiPreferences.DEFAULT_API_KEY &&
                    config.apiProviderType != ApiProviderType.KILO_GATEWAY) {
                    hasDefaultKey = true
                    break
                }
            }
        }

        _shouldShowConfigDialog.value = hasDefaultKey
    }

    fun startFileChooserForResult(intent: Intent, callback: (Int, Intent?) -> Unit) {
        fileChooserCallback = callback
        uiStateDelegate.requestFileChooser(intent)
    }

    fun handleFileChooserResult(resultCode: Int, data: Intent?) {
        fileChooserCallback?.invoke(resultCode, data)
        fileChooserCallback = null
    }

    fun setPermissionSystemColorScheme(colorScheme: ColorScheme?) {
        toolPermissionSystem.setColorScheme(colorScheme)
    }

    fun launchFloatingModeIn(
            mode: FloatingMode,
            colorScheme: ColorScheme? = null,
            typography: Typography? = null
    ) {
        floatingWindowDelegate.launchInMode(mode, colorScheme, typography)
    }

    /**
     */
    fun launchFloatingWindowInMode(mode: FloatingMode) {
        launchFloatingModeIn(mode, null, null)
    }

    fun launchFloatingWindowWithPermissionCheck(
            launcher: ActivityResultLauncher<String>,
            onPermissionGranted: () -> Unit
    ) {
        val hasMicPermission =
                android.content.pm.PackageManager.PERMISSION_GRANTED ==
                        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
        val canDrawOverlays = Settings.canDrawOverlays(context)

        if (!hasMicPermission) {
            launcher.launch(Manifest.permission.RECORD_AUDIO)
        } else if (!canDrawOverlays) {
            val intent =
                    Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                    )
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            showToast(context.getString(R.string.chat_need_overlay_permission_start_voice_assistant))
        } else {
            onPermissionGranted()
        }
    }

    // launchFullscreenVoiceModeWithPermissionCheck was deleted along with the in-app
    // FULLSCREEN voice overlay. The system-level voice agent (voice/v2/Agent.kt,
    // activated by home/power long-press) is the only supported voice-overlay entry point.

    override fun onCleared() {
        super.onCleared()
        floatingWindowDelegate.cleanup()

        viewModelScope.launch {
            voiceService?.shutdown()
        }

        // ── AUTO-REMEMBER: trigger brain's onConversationEnd ──────────────
        // When the chat session ends (ViewModel destroyed), we call the brain
        // which makes a FRESH LLM API call (same model as CHAT config, but
        // a completely new context) to extract structured memories from the
        // conversation and save them to the agent's permanent memory.
        viewModelScope.launch {
            try {
                val chatId = chatHistoryDelegate.currentChatId.value
                if (chatId != null) {
                    val handler = com.twent.core.tools.AIToolHandler.getInstance(context)
                    val brain = com.twent.api.chat.brain.TwAgentChatBrain.getForChat(
                        context, handler, chatId
                    )
                    brain.onConversationEnd()
                }
            } catch (e: Exception) {
                com.twent.util.AppLogger.e("ChatViewModel", "Auto-remember on end failed", e)
            }
        }
    }

    fun updateChatTitle(chatId: String, newTitle: String) {
        chatHistoryDelegate.updateChatTitle(chatId, newTitle)
    }

    fun updateChatCharacterCardBinding(chatId: String, characterCardName: String?) {
        chatHistoryDelegate.updateChatCharacterCard(chatId, characterCardName)
    }

    fun bindChatToWorkspace(chatId: String, workspace: String, workspaceEnv: String? = null) {
        // 1. Persist the change
        chatHistoryDelegate.bindChatToWorkspace(chatId, workspace, workspaceEnv)

        // 2. Update the web server with the new path and refresh
        viewModelScope.launch {
            try {
                val webServer = LocalWebServer.getInstance(context, LocalWebServer.ServerType.WORKSPACE)
                if (!webServer.isRunning()) {
                    webServer.start()
                }
                webServer.updateChatWorkspace(workspace, workspaceEnv)
                AppLogger.d(TAG, "Web server workspace updated to: $workspace env=$workspaceEnv for chat $chatId")

                // 3. Trigger a refresh of the WebView
                refreshWebView()
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to update web server workspace after binding", e)
                uiStateDelegate.showErrorMessage(
                    context.getString(R.string.chat_update_workspace_server_failed, e.message ?: "")
                )
            }
        }
    }

    fun unbindChatFromWorkspace(chatId: String) {
        // 1. Persist the change
        chatHistoryDelegate.unbindChatFromWorkspace(chatId)

        // 2. Stop the web server or clear workspace
        viewModelScope.launch {
            try {
                val webServer = LocalWebServer.getInstance(context, LocalWebServer.ServerType.WORKSPACE)
                if (webServer.isRunning()) {
                    webServer.stop()
                }
                AppLogger.d(TAG, "Web server stopped after unbinding workspace for chat $chatId")

                // 3. Trigger a refresh of the WebView
                refreshWebView()
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to stop web server after unbinding", e)
                uiStateDelegate.showErrorMessage(
                    context.getString(R.string.chat_stop_workspace_server_failed, e.message ?: "")
                )
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    fun executeCommandInWorkspace(command: CommandConfig, workspacePath: String) {
        if (terminal == null) {
            uiStateDelegate.showErrorMessage(context.getString(R.string.chat_terminal_requires_android_8))
            return
        }

        if (_showWebView.value) {
            _showWebView.value = false
        }
        _showAiComputer.value = true

        viewModelScope.launch {
            try {
                AppLogger.d(TAG, "Executing workspace command: ${command.command} in $workspacePath")

                val sessionId: String
                val workspaceDir = File(workspacePath)

                if (command.usesDedicatedSession) {
                    val sessionTitle = command.sessionTitle ?: command.label
                    val dedicatedSessionId = terminal.createSessionAndWait(sessionTitle)
                    if (dedicatedSessionId == null) {
                        AppLogger.e(TAG, "Failed to create dedicated terminal session")
                        uiStateDelegate.showErrorMessage(
                            context.getString(R.string.chat_create_dedicated_terminal_session_failed)
                        )
                        return@launch
                    }

                    terminal.executeCommand(dedicatedSessionId, "cd \"${workspaceDir.absolutePath}\"")
                    sessionId = dedicatedSessionId

                    AppLogger.d(TAG, "Created dedicated terminal session $sessionId for command: ${command.label}")
                } else {
                    var sharedSessionId = workspaceTerminalSessions[workspacePath]

                    if (sharedSessionId == null || terminal.terminalState.value.sessions.none { it.id == sharedSessionId }) {
                        val workspaceName = workspaceDir.name.take(4) // onlyfront4

                        sharedSessionId = terminal.createSessionAndWait("Workspace: $workspaceName")
                        if (sharedSessionId == null) {
                            AppLogger.e(TAG, "Failed to create workspace terminal session")
                            uiStateDelegate.showErrorMessage(
                                context.getString(R.string.chat_create_workspace_terminal_session_failed)
                            )
                            return@launch
                        }

                        // savesession ID
                        workspaceTerminalSessions[workspacePath] = sharedSessionId

                        terminal.executeCommand(sharedSessionId, "cd \"${workspaceDir.absolutePath}\"")
                        AppLogger.d(TAG, "Created new workspace terminal session $sharedSessionId for $workspacePath")
                    }

                    sessionId = sharedSessionId
                }

                terminal.switchToSession(sessionId)

                terminal.executeCommand(sessionId, command.command)

                AppLogger.d(TAG, "Switched to computer view and executing command in session $sessionId")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to execute workspace command", e)
                uiStateDelegate.showErrorMessage(
                    context.getString(R.string.chat_execute_command_failed, e.message ?: "")
                )
            }
        }
    }

    fun updateChatOrderAndGroup(
        reorderedHistories: List<ChatHistory>,
        movedItem: ChatHistory,
        targetGroup: String?
    ) {
        chatHistoryDelegate.updateChatOrderAndGroup(reorderedHistories, movedItem, targetGroup)
    }

    fun createGroup(groupName: String, characterCardName: String?) {
        chatHistoryDelegate.createGroup(groupName, characterCardName)
    }

    fun updateGroupName(oldName: String, newName: String, characterCardName: String?) {
        chatHistoryDelegate.updateGroupName(oldName, newName, characterCardName)
    }

    fun deleteGroup(groupName: String, deleteChats: Boolean, characterCardName: String?) {
        chatHistoryDelegate.deleteGroup(groupName, deleteChats, characterCardName)
    }

    fun onWorkspaceButtonClick() {
        toggleWebView()
        refreshWebView()
    }

    fun onAiComputerButtonClick() {
        toggleAiComputer()
    }

    fun toggleAiComputer() {
        viewModelScope.launch {
            if (!_showAiComputer.value && _showWebView.value) {
                _showWebView.value = false
                AppLogger.d(TAG, "alreadyoff（byatopenAI）")
            }

            val newShowState = !_showAiComputer.value
            _showAiComputer.value = newShowState

            if (newShowState) {
                try {
                    AppLogger.d(TAG, "AIalreadystart")
                } catch (e: Exception) {
                    AppLogger.e(TAG, "startAIfailed", e)
                    _showAiComputer.value = false
                    uiStateDelegate.showErrorMessage(
                        context.getString(R.string.chat_start_ai_computer_failed, e.message ?: "")
                    )
                }
            } else {
                AppLogger.d(TAG, "AIalreadyoff")
            }
        }
    }



    private fun initializeVoiceService() {
        viewModelScope.launch {
            combine(
                speechServicesPreferences.ttsServiceTypeFlow,
                speechServicesPreferences.ttsHttpConfigFlow
            ) { type, config ->
                type to config
            }.collect { (type, config) ->
                try {
                    AppLogger.d(TAG, "TTSconfiguration，newinitializeservice: type=$type")

                    voiceService?.stop()

                    VoiceServiceFactory.resetInstance()

                    voiceService = VoiceServiceFactory.getInstance(context)
                    val initialized = voiceService?.initialize() ?: false
                    if (!initialized) {
                        AppLogger.w(TAG, "serviceinitializefailed")
                    } else {
                        AppLogger.i(TAG, "serviceinitializesuccess")

                        viewModelScope.launch {
                            voiceService?.speakingStateFlow?.collect { isSpeaking ->
                                _isPlaying.value = isSpeaking
                            }
                        }
                    }
                } catch (e: Exception) {
                    AppLogger.e(TAG, "initializeservicewhenoutwrong", e)
                }
            }
        }
    }

    fun speakMessage(message: String) {
        speakMessage(message, interrupt = true)
    }

    fun speakMessage(message: String, interrupt: Boolean) {
        viewModelScope.launch {
            try {
                if (voiceService == null) {
                    AppLogger.d(TAG, "servicenotinitialize，waitinitializedone...")
                    delay(1000)
                }

                if (voiceService == null) {
                    uiStateDelegate.showToast(context.getString(R.string.chat_voice_service_init_failed))
                    AppLogger.e(TAG, "serviceinitializetimeout")
                    return@launch
                }

                val cleanerRegexs = speechServicesPreferences.ttsCleanerRegexsFlow.first()
                val cleanedText = TtsCleaner.clean(message, cleanerRegexs)
                val cleanMessage = WaifuMessageProcessor.cleanContentForWaifu(cleanedText)

                if (cleanMessage.isBlank()) {
                    AppLogger.d(TAG, "contentfornull，skiprequest")
                    return@launch
                }

                val success = voiceService?.speak(
                    text = cleanMessage,
                    interrupt = interrupt,
                    rate = null,
                    pitch = null
                ) ?: false

                if (!success) {
                    uiStateDelegate.showToast(context.getString(R.string.chat_speak_failed))
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "messagefailed", e)
                uiStateDelegate.showToast(context.getString(R.string.chat_speak_message_failed, e.message ?: "Unknown error"))
            }
        }
    }

    fun stopSpeaking() {
        viewModelScope.launch {
            try {
                voiceService?.stop()
            } catch (e: Exception) {
                AppLogger.e(TAG, "stopfailed", e)
            }
        }
    }

    fun toggleAutoRead() {
        apiConfigDelegate.toggleAutoRead()
        // Stop speaking if auto-read is being turned off.
        // We check the new value directly from the delegate's state flow.
        viewModelScope.launch {
            // A small delay to allow the state flow to update, although it's often fast.
            delay(50)
            if (!isAutoReadEnabled.value) {
                stopSpeaking()
            }
        }
    }

    fun disableAutoRead() {
        if (isAutoReadEnabled.value) {
            apiConfigDelegate.toggleAutoRead() // This will set it to false
            stopSpeaking()
        }
    }

    fun enableAutoReadAndSpeak(content: String) {
        if (!isAutoReadEnabled.value) {
            apiConfigDelegate.toggleAutoRead() // This will set it to true
        }
        speakMessage(content)
    }

    fun setReplyToMessage(message: ChatMessage) {
        _replyToMessage.value = message
    }

    fun clearReplyToMessage() {
        _replyToMessage.value = null
    }

    fun manuallyUpdateMemory() {
        messageCoordinationDelegate.manuallyUpdateMemory()
    }

    fun manuallySummarizeConversation() {
        messageCoordinationDelegate.manuallySummarizeConversation()
    }

    // ── On-the-fly Composio auth ────────────────────────────────────────────

    /** Composio auth URL for the current NeedsAuth flow. Set by [startComposioAuthFlow]. */
    private val _composioAuthUrl = MutableStateFlow<String?>(null)
    val composioAuthUrl: StateFlow<String?> = _composioAuthUrl.asStateFlow()

    /** Toolkit slug being authenticated. Set by [startComposioAuthFlow]. */
    private val _composioAuthToolkit = MutableStateFlow<String?>(null)
    val composioAuthToolkit: StateFlow<String?> = _composioAuthToolkit.asStateFlow()

    /**
     * Generate a Composio Connect Link for the given toolkit.
     * The chat UI calls this when it detects a [InputProcessingState.NeedsAuth] state.
     * After generating the URL, the UI should open it in a browser/Custom Tab.
     */
    fun startComposioAuthFlow(toolkitSlug: String) {
        _composioAuthToolkit.value = toolkitSlug
        viewModelScope.launch {
            try {
                val composioApi = com.twent.data.integration.ComposioApiService.getInstance(context)
                val userId = com.twent.voice.utilities.UserIdManager(context).getOrCreateUserId()

                // Step 1: Get or create auth config
                val authConfigResult = composioApi.getOrCreateAuthConfig(toolkitSlug)
                val authConfigId = authConfigResult.getOrNull()
                if (authConfigId == null) {
                    val error = authConfigResult.exceptionOrNull()?.message ?: "Unknown error"
                    AppLogger.e(TAG, "startComposioAuthFlow: failed to get auth config for '$toolkitSlug': $error")
                    _composioAuthUrl.value = null
                    return@launch
                }

                // Step 2: Create Connect Link
                val authLinkResult = composioApi.createAuthLink(authConfigId, userId)
                authLinkResult.fold(
                    onSuccess = { authLink ->
                        if (authLink.redirectUrl.isNotBlank()) {
                            AppLogger.d(TAG, "startComposioAuthFlow: got Connect Link for '$toolkitSlug': ${authLink.redirectUrl}")
                            _composioAuthUrl.value = authLink.redirectUrl
                        } else {
                            AppLogger.e(TAG, "startComposioAuthFlow: empty redirect URL for '$toolkitSlug'")
                            _composioAuthUrl.value = null
                        }
                    },
                    onFailure = { error ->
                        AppLogger.e(TAG, "startComposioAuthFlow: failed to create auth link for '$toolkitSlug': ${error.message}")
                        _composioAuthUrl.value = null
                    }
                )
            } catch (e: Exception) {
                AppLogger.e(TAG, "startComposioAuthFlow: exception for '$toolkitSlug'", e)
                _composioAuthUrl.value = null
            }
        }
    }

    /**
     * Called after the user returns from browser auth.
     * Polls for the connection, then re-executes the pending tool and continues the AI loop.
     */
    fun completeComposioAuthFlow() {
        val toolkitSlug = _composioAuthToolkit.value ?: return
        val pendingRetry = com.twent.core.tools.composio.ComposioToolExecutor.pendingAuthRetry ?: return

        AppLogger.d(TAG, "completeComposioAuthFlow: polling for connection '$toolkitSlug'")
        _composioAuthUrl.value = null
        _composioAuthToolkit.value = null

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val composioApi = com.twent.data.integration.ComposioApiService.getInstance(context)
                // Poll for the connection (max 30 seconds, 1 second intervals)
                var connected = false
                repeat(30) {
                    delay(1000)
                    val connections = composioApi.listConnections().getOrNull().orEmpty()
                    val normalizedTarget = toolkitSlug.lowercase().removePrefix("composio_")
                    connected = connections.any { conn ->
                        val normalizedConn = conn.toolkit.lowercase().removePrefix("composio_")
                        normalizedConn == normalizedTarget && conn.status == "ACTIVE"
                    }
                    if (connected) return@repeat
                }

                if (!connected) {
                    AppLogger.w(TAG, "completeComposioAuthFlow: connection for '$toolkitSlug' not found after 30s")
                    withContext(Dispatchers.Main) {
                        uiStateDelegate.showErrorMessage(
                            context.getString(R.string.composio_auth_timeout, toolkitSlug)
                        )
                    }
                    com.twent.core.tools.composio.ComposioToolExecutor.clearPendingRetry()
                    return@launch
                }

                AppLogger.d(TAG, "completeComposioAuthFlow: connection for '$toolkitSlug' is ACTIVE, retrying tool")

                // Get the tool to re-execute, then clear the pending state
                val tool = pendingRetry.tool
                com.twent.core.tools.composio.ComposioToolExecutor.clearPendingRetry()

                // Re-execute the tool now that the account is connected
                val result = toolHandler.executeTool(tool)

                if (!result.success) {
                    AppLogger.w(TAG, "completeComposioAuthFlow: tool re-execution failed: ${result.error}")
                    withContext(Dispatchers.Main) {
                        uiStateDelegate.showErrorMessage(
                            context.getString(R.string.composio_tool_retry_failed, result.error ?: "Unknown error")
                        )
                    }
                    return@launch
                }

                // Tool succeeded — format result and send back to AI
                val toolResultMessage = com.twent.api.chat.enhance.ConversationMarkupManager.formatToolResultForMessage(result)
                AppLogger.d(TAG, "completeComposioAuthFlow: tool succeeded, sending result to AI")

                // Get the service and current chat context
                val service = enhancedAiService ?: run {
                    AppLogger.e(TAG, "completeComposioAuthFlow: enhancedAiService is null")
                    return@launch
                }
                val activeChatId = chatHistoryDelegate.currentChatId.value ?: run {
                    AppLogger.e(TAG, "completeComposioAuthFlow: no active chat")
                    return@launch
                }

                // Get current conversation history and add the tool result
                val chatHistory = chatHistoryDelegate.getChatHistory(activeChatId)
                val historyPairs = chatHistory.map { msg ->
                    msg.sender to msg.content
                }.toMutableList()
                historyPairs.add("tool" to toolResultMessage)

                // Send the tool result back to the AI to continue the conversation
                val roleCardId = try { characterCardManager.activeCharacterCardIdFlow.first() } catch (_: Exception) { "" }
                val stream = service.sendMessage(
                    message = toolResultMessage,
                    chatHistory = historyPairs,
                    chatId = activeChatId,
                    functionType = FunctionType.CHAT,
                    enableThinking = false,
                    enableMemoryQuery = true,
                    maxTokens = 4096,
                    tokenUsageThreshold = 0.8,
                    characterName = null,
                    avatarUri = null,
                    roleCardId = roleCardId,
                    stream = true
                )

                // Collect the AI response and forward it to the message processing delegate
                val responseBuilder = StringBuilder()
                stream.collect { chunk ->
                    responseBuilder.append(chunk)
                }

                AppLogger.d(TAG, "completeComposioAuthFlow: AI responded with ${responseBuilder.length} chars")
            } catch (e: Exception) {
                AppLogger.e(TAG, "completeComposioAuthFlow: exception", e)
                com.twent.core.tools.composio.ComposioToolExecutor.clearPendingRetry()
            }
        }
    }

    /**
     * Cancel the auth flow (e.g. user dismisses the dialog).
     */
    fun cancelComposioAuthFlow() {
        _composioAuthUrl.value = null
        _composioAuthToolkit.value = null
        com.twent.core.tools.composio.ComposioToolExecutor.clearPendingRetry()
    }
}
