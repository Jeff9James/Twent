package com.twent.services.core

import android.content.Context
import com.twent.util.AppLogger
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.twent.R
import com.twent.api.chat.EnhancedAIService
import com.twent.core.chat.AIMessageManager
import com.twent.data.model.*
import com.twent.data.model.InputProcessingState as EnhancedInputProcessingState
import com.twent.data.model.PromptFunctionType
import com.twent.util.stream.SharedStream
import com.twent.util.stream.share
import com.twent.util.WaifuMessageProcessor
import com.twent.data.preferences.ApiPreferences
import com.twent.data.preferences.CharacterCardManager
import com.twent.data.preferences.WaifuPreferences
import com.twent.data.preferences.FunctionalConfigManager
import com.twent.data.preferences.ModelConfigManager
import com.twent.data.preferences.UserPreferencesManager
import com.twent.ui.features.chat.webview.workspace.WorkspaceBackupManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import com.twent.core.tools.ToolProgressBus
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class MessageProcessingDelegate(
        private val context: Context,
        private val coroutineScope: CoroutineScope,
        private val getEnhancedAiService: () -> EnhancedAIService?,
        private val getChatHistory: suspend (String) -> List<ChatMessage>,
        private val addMessageToChat: suspend (String, ChatMessage) -> Unit,
        private val saveCurrentChat: () -> Unit,
        private val showErrorMessage: (String) -> Unit,
        private val updateChatTitle: (chatId: String, title: String) -> Unit,
        private val onTurnComplete: (chatId: String?, service: EnhancedAIService) -> Unit,
        private val onTokenLimitExceeded: suspend (chatId: String?) -> Unit, // new：Tokencallback
        private val getIsAutoReadEnabled: () -> Boolean,
        private val speakMessage: (String, Boolean) -> Unit
) {
    companion object {
        private const val TAG = "MessageProcessingDelegate"
        private const val STREAM_SCROLL_THROTTLE_MS = 200L

        private val sharedIsLoading = MutableStateFlow(false)
        private val sharedActiveStreamingChatIds = MutableStateFlow<Set<String>>(emptySet())
        private val loadingByInstance = ConcurrentHashMap<String, Boolean>()
        private val activeChatIdsByInstance = ConcurrentHashMap<String, Set<String>>()
    }

    private val characterCardManager = CharacterCardManager.getInstance(context)

    // modelconfigurationmanager
    private val modelConfigManager = ModelConfigManager(context)

    private val functionalConfigManager = FunctionalConfigManager(context)

    private val _userMessage = MutableStateFlow(TextFieldValue(""))
    val userMessage: StateFlow<TextFieldValue> = _userMessage.asStateFlow()

    val isLoading: StateFlow<Boolean> = sharedIsLoading.asStateFlow()

    val activeStreamingChatIds: StateFlow<Set<String>> = sharedActiveStreamingChatIds.asStateFlow()

    private val _inputProcessingStateByChatId =
        MutableStateFlow<Map<String, EnhancedInputProcessingState>>(emptyMap())
    val inputProcessingStateByChatId: StateFlow<Map<String, EnhancedInputProcessingState>> =
        _inputProcessingStateByChatId.asStateFlow()

    private val _scrollToBottomEvent = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val scrollToBottomEvent = _scrollToBottomEvent.asSharedFlow()

    private val _nonFatalErrorEvent = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val nonFatalErrorEvent = _nonFatalErrorEvent.asSharedFlow()

    private data class ChatRuntime(
        var responseStream: SharedStream<String>? = null,
        var streamCollectionJob: Job? = null,
        var stateCollectionJob: Job? = null,
        var currentAiMessage: ChatMessage? = null, // Track the active aiMessage for the current turn
        val isLoading: MutableStateFlow<Boolean> = MutableStateFlow(false)
    )

    private val chatRuntimes = ConcurrentHashMap<String, ChatRuntime>()
    private val lastScrollEmitMsByChatKey = ConcurrentHashMap<String, AtomicLong>()
    private val suppressIdleCompletedStateByChatId = ConcurrentHashMap<String, Boolean>()
    private val pendingAsyncSummaryUiByChatId = ConcurrentHashMap<String, Boolean>()

    private val instanceKey = "MPD-${System.identityHashCode(this)}"

    private fun chatKey(chatId: String?): String = chatId ?: "__DEFAULT_CHAT__"

    private fun tryEmitScrollToBottomThrottled(chatId: String?) {
        val key = chatKey(chatId)
        val now = System.currentTimeMillis()
        val last = lastScrollEmitMsByChatKey.getOrPut(key) { AtomicLong(0L) }
        val prev = last.get()
        if (now - prev >= STREAM_SCROLL_THROTTLE_MS && last.compareAndSet(prev, now)) {
            _scrollToBottomEvent.tryEmit(Unit)
        }
    }

    private fun forceEmitScrollToBottom(chatId: String?) {
        val key = chatKey(chatId)
        lastScrollEmitMsByChatKey.getOrPut(key) { AtomicLong(0L) }.set(System.currentTimeMillis())
        _scrollToBottomEvent.tryEmit(Unit)
    }

    private fun runtimeFor(chatId: String?): ChatRuntime {
        val key = chatKey(chatId)
        return chatRuntimes[key] ?: ChatRuntime().also { chatRuntimes[key] = it }
    }

    private fun updateGlobalLoadingState() {
        val anyLoading = chatRuntimes.values.any { it.isLoading.value }
        val activeChatIds = chatRuntimes
            .filter { (_, runtime) -> runtime.isLoading.value }
            .keys
            .filter { it != "__DEFAULT_CHAT__" }
            .toSet()

        loadingByInstance[instanceKey] = anyLoading
        activeChatIdsByInstance[instanceKey] = activeChatIds

        sharedActiveStreamingChatIds.value = activeChatIdsByInstance.values
            .flatten()
            .toSet()
        sharedIsLoading.value = loadingByInstance.values.any { it }
    }

    private fun setChatInputProcessingState(chatId: String?, state: EnhancedInputProcessingState) {
        if (chatId != null && suppressIdleCompletedStateByChatId.containsKey(chatId)) {
            if (state is EnhancedInputProcessingState.Idle || state is EnhancedInputProcessingState.Completed) {
                return
            }
        }
        if (state !is EnhancedInputProcessingState.ExecutingTool &&
            state !is EnhancedInputProcessingState.Summarizing
        ) {
            ToolProgressBus.clear()
        }
        val key = chatKey(chatId)
        val map = _inputProcessingStateByChatId.value.toMutableMap()
        map[key] = state
        _inputProcessingStateByChatId.value = map
    }

    fun setSuppressIdleCompletedStateForChat(chatId: String, suppress: Boolean) {
        if (suppress) {
            suppressIdleCompletedStateByChatId[chatId] = true
        } else {
            suppressIdleCompletedStateByChatId.remove(chatId)
        }
    }

    fun setPendingAsyncSummaryUiForChat(chatId: String, pending: Boolean) {
        if (pending) {
            pendingAsyncSummaryUiByChatId[chatId] = true
        } else {
            pendingAsyncSummaryUiByChatId.remove(chatId)
        }
    }

    fun setInputProcessingStateForChat(chatId: String, state: EnhancedInputProcessingState) {
        setChatInputProcessingState(chatId, state)
    }

    fun getResponseStream(chatId: String): SharedStream<String>? {
        return chatRuntimes[chatKey(chatId)]?.responseStream
    }

    fun cancelMessage(chatId: String) {
        coroutineScope.launch {
            setChatInputProcessingState(chatId, EnhancedInputProcessingState.Idle)

            val chatRuntime = runtimeFor(chatId)
            chatRuntime.streamCollectionJob?.cancel()
            chatRuntime.streamCollectionJob = null
            chatRuntime.stateCollectionJob?.cancel()
            chatRuntime.stateCollectionJob = null
            chatRuntime.isLoading.value = false
            chatRuntime.responseStream = null
            updateGlobalLoadingState()

            withContext(Dispatchers.IO) {
                AIMessageManager.cancelOperation(chatId)
                saveCurrentChat()
            }
        }
    }

    init {
        AppLogger.d(TAG, "MessageProcessingDelegateinitialize: createeventstream")
    }

    fun updateUserMessage(message: String) {
        _userMessage.value = TextFieldValue(message)
    }

    fun updateUserMessage(value: TextFieldValue) {
        _userMessage.value = value
    }

    fun scrollToBottom() {
        _scrollToBottomEvent.tryEmit(Unit)
    }

    fun sendUserMessage(
            attachments: List<AttachmentInfo> = emptyList(),
            chatId: String,
            messageTextOverride: String? = null,
            proxySenderNameOverride: String? = null,
            workspacePath: String? = null,
            workspaceEnv: String? = null,
            promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT,
            roleCardId: String,
            enableThinking: Boolean = false,
            thinkingGuidance: Boolean = false,
            enableMemoryQuery: Boolean = true, // newparameters
            enableWorkspaceAttachment: Boolean = false, // newparameters
            maxTokens: Int,
            tokenUsageThreshold: Double,
replyToMessage: ChatMessage? = null, // newtimecomplexmessageparameters
            isAutoContinuation: Boolean = false, // identifyyesnoforauto
            enableSummary: Boolean = true,
            isTwentAgent: Boolean = false // identifyyesnoforTwent AI Chat agent（enablebrain）
    ) {
        val rawMessageText = messageTextOverride ?: _userMessage.value.text
        if (rawMessageText.isBlank() && attachments.isEmpty() && !isAutoContinuation) return
        val chatRuntime = runtimeFor(chatId)
        if (chatRuntime.isLoading.value) {
            return
        }

        val originalMessageText = rawMessageText.trim()
        var messageText = originalMessageText

        if (messageTextOverride == null) {
            _userMessage.value = TextFieldValue("")
        }
        chatRuntime.isLoading.value = true
        updateGlobalLoadingState()
        setChatInputProcessingState(chatId, EnhancedInputProcessingState.Processing(context.getString(R.string.message_processing)))

        coroutineScope.launch(Dispatchers.IO) {
            val isFirstMessage = getChatHistory(chatId).none { it.sender == "user" }
            if (isFirstMessage && chatId != null) {
                val newTitle =
                    when {
                        originalMessageText.isNotBlank() -> originalMessageText
                        attachments.isNotEmpty() -> attachments.first().fileName
                        else -> context.getString(R.string.new_conversation)
                    }
                updateChatTitle(chatId, newTitle)
            }

            AppLogger.d(TAG, "startprocessusermessage：item=${attachments.size}")

            // Determine function type based on agent mode
            val effectiveFunctionType = FunctionType.CHAT

            val configId = functionalConfigManager.getConfigIdForFunction(effectiveFunctionType)
            val currentModelConfig = modelConfigManager.getModelConfigFlow(configId).first()
            val enableDirectImageProcessing = currentModelConfig.enableDirectImageProcessing
            val enableDirectAudioProcessing = currentModelConfig.enableDirectAudioProcessing
            val enableDirectVideoProcessing = currentModelConfig.enableDirectVideoProcessing
            AppLogger.d(TAG, "imageprocessstate: $enableDirectImageProcessing (configurationID: $configId)")

            // 1. using AIMessageManager buildfinalmessage
            val finalMessageContent = AIMessageManager.buildUserMessageContent(
                messageText,
                proxySenderNameOverride,
                attachments,
                enableMemoryQuery,
                enableWorkspaceAttachment,
                workspacePath,
                workspaceEnv,
                replyToMessage,
                enableDirectImageProcessing,
                enableDirectAudioProcessing,
                enableDirectVideoProcessing
            )

            val shouldAddUserMessageToChat =
                !(isAutoContinuation &&
                        originalMessageText.isBlank() &&
                        attachments.isEmpty())
            var userMessageAdded = false
            val userMessage = ChatMessage(
                sender = "user",
                content = finalMessageContent,
                roleName = context.getString(R.string.message_role_user) // usermessagerolefor"user"
            )

            if (!workspacePath.isNullOrBlank()) {
                setChatInputProcessingState(
                    chatId,
                    EnhancedInputProcessingState.Processing(context.getString(R.string.message_workspace_backing_up))
                )
                try {
                    AppLogger.d(TAG, "Syncing workspace state for timestamp ${userMessage.timestamp}")
                    WorkspaceBackupManager.getInstance(context).syncState(workspacePath, userMessage.timestamp, workspaceEnv)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Workspace sync failed", e)
                    _nonFatalErrorEvent.emit(context.getString(R.string.message_workspace_sync_failed, e.message))
                } finally {
                    setChatInputProcessingState(
                        chatId,
                        EnhancedInputProcessingState.Processing(context.getString(R.string.message_processing))
                    )
                }
            }

            if (shouldAddUserMessageToChat && chatId != null) {
                addMessageToChat(chatId, userMessage)
                userMessageAdded = true
            }

            lateinit var aiMessage: ChatMessage
            val activeChatId = chatId
            var serviceForTurnComplete: EnhancedAIService? = null
            var shouldNotifyTurnComplete = false
            var isWaifuModeEnabled = false
            var didStreamAutoRead = false
            val effectiveRoleCardId = roleCardId
            try {
                // if (!NetworkUtils.isNetworkAvailable(context)) {
                //     _isLoading.value = false
                //     setChatInputProcessingState(activeChatId, EnhancedInputProcessingState.Idle)
                //     return@launch
                // }

                val service =
                    (EnhancedAIService.getChatInstance(context, activeChatId)
                        ?: getEnhancedAiService())
                        ?: run {
                            withContext(Dispatchers.Main) { showErrorMessage(context.getString(R.string.message_ai_service_not_initialized)) }
                            chatRuntime.isLoading.value = false
                            updateGlobalLoadingState()
                            setChatInputProcessingState(activeChatId, EnhancedInputProcessingState.Idle)
                            return@launch
                        }

                // Use CHAT function type
                val effectiveFunctionType = com.twent.data.model.FunctionType.CHAT
                serviceForTurnComplete = service

                serviceForTurnComplete?.setInputProcessingState(EnhancedInputProcessingState.Processing(context.getString(R.string.message_processing)))

                chatRuntime.stateCollectionJob?.cancel()
                chatRuntime.stateCollectionJob =
                    coroutineScope.launch {
                        var lastErrorMessage: String? = null
                        serviceForTurnComplete?.inputProcessingState?.collect { state ->
                            setChatInputProcessingState(activeChatId, state)

                            if (state is EnhancedInputProcessingState.Error) {
                                val msg = state.message
                                if (msg != lastErrorMessage) {
                                    lastErrorMessage = msg
                                    withContext(Dispatchers.Main) {
                                        showErrorMessage(msg)
                                    }
                                }
                            } else {
                                lastErrorMessage = null
                            }
                        }
                    }

                val startTime = System.currentTimeMillis()
                val deferred = CompletableDeferred<Unit>()

                val userPreferencesManager = UserPreferencesManager.getInstance(context)

                // getroleinformationused fornotify
                val (characterName, avatarUri) = try {
                    val roleCard = characterCardManager.getCharacterCardFlow(effectiveRoleCardId).first()
                    val avatar =
                        userPreferencesManager.getAiAvatarForCharacterCardFlow(roleCard.id).first()
                    Pair(roleCard.name, avatar)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "getroleinformationfailed: ${e.message}", e)
                    Pair(null, null)
                }

                val chatHistory = getChatHistory(activeChatId)

                val effectiveMaxTokens = if (enableSummary) maxTokens else 0
                val effectiveTokenUsageThreshold = if (enableSummary) tokenUsageThreshold else Double.POSITIVE_INFINITY
val effectiveOnTokenLimitExceeded = if (enableSummary) {
                    suspend { onTokenLimitExceeded(activeChatId) }
                } else {
                    null
                }

                // Twent AI Agent Brain: build enhanced system prompt if this is a Twent agent chat
                val brainSystemPrompt = if (isTwentAgent) {
                    try {
                        val handler = com.twent.core.tools.AIToolHandler.getInstance(context)
                        val brain = com.twent.api.chat.brain.TwAgentChatBrain.getForChat(
                            context, handler, activeChatId
                        )
                        // Initialise brain if needed (safe to call multiple times)
                        kotlinx.coroutines.runBlocking {
                            brain.initialize(activeChatId)
                        }
                        // Build enhanced prompt: pass the last user message as the query
                        val userQuery = chatHistory.lastOrNull { it.sender == "user" }?.content ?: activeChatId
                        // Use runBlocking since the sendMessage() context is non-suspend here
                        kotlinx.coroutines.runBlocking {
                            brain.buildEnhancedSystemPrompt(userQuery = userQuery, basePrompt = null)
                        }
                    } catch (e: Exception) {
                        com.twent.util.AppLogger.w("TwBrain", "Brain system prompt bridge failed", e)
                        null
                    }
                } else null

                // 2. using AIMessageManager sendmessage
                val responseStream = AIMessageManager.sendMessage(
                    enhancedAiService = serviceForTurnComplete ?: service,
                    chatId = activeChatId,
                    messageContent = finalMessageContent,
                    chatHistory = if (userMessageAdded && chatHistory.isNotEmpty()) {
                        chatHistory.subList(0, chatHistory.size - 1)
                    } else {
                        chatHistory
                    },
                    workspacePath = workspacePath,
                    functionType = effectiveFunctionType, // effectiveFunctionTypewithsupportUI Agentmode
                    promptFunctionType = promptFunctionType,
                    enableThinking = enableThinking,
                    thinkingGuidance = thinkingGuidance,
                    enableMemoryQuery = enableMemoryQuery, // Pass it here
                    maxTokens = effectiveMaxTokens,
                    tokenUsageThreshold = effectiveTokenUsageThreshold,
                    onNonFatalError = { error ->
                        _nonFatalErrorEvent.emit(error)
                    },
                    onTokenLimitExceeded = effectiveOnTokenLimitExceeded,
                    characterName = characterName,
                    avatarUri = avatarUri,
                    roleCardId = effectiveRoleCardId,
                    proxySenderName = proxySenderNameOverride,
                    brainSystemPrompt = brainSystemPrompt
                )

                val sharedCharStream =
                    responseStream.share(
                        scope = coroutineScope,
                        replay = Int.MAX_VALUE,
                        onComplete = {
                            deferred.complete(Unit)
                            AppLogger.d(
                                TAG,
                                "streamdone，when: ${System.currentTimeMillis() - startTime}ms"
                            )
                            chatRuntime.responseStream = null
                        }
                    )

                chatRuntime.responseStream = sharedCharStream

                val currentRoleName = try {
                    characterCardManager.getCharacterCardFlow(effectiveRoleCardId).first().name
                } catch (e: Exception) {
                    "Twent" // defaultrole
                }

                val (provider, modelName) = try {
                    service.getProviderAndModelForFunction(com.twent.data.model.FunctionType.CHAT)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "getproviderandmodelinformationfailed: ${e.message}", e)
                    Pair("", "")
                }

                aiMessage = ChatMessage(
                    sender = "ai",
                    contentStream = sharedCharStream,
                    timestamp = System.currentTimeMillis()+50,
                    roleName = currentRoleName,
                    provider = provider,
                    modelName = modelName
                )
                AppLogger.d(
                    TAG,
                    "createstreamAImessage, stream is null: ${aiMessage.contentStream == null}, timestamp: ${aiMessage.timestamp}"
                )

                val waifuPreferences = WaifuPreferences.getInstance(context)
                isWaifuModeEnabled = waifuPreferences.enableWaifuModeFlow.first()

                if (!isWaifuModeEnabled) {
                    withContext(Dispatchers.Main) {
                        if (chatId != null) {
                            addMessageToChat(chatId, aiMessage)
                        }
                    }
                }

                // CRITICAL FIX: Cancel the previous turn's stream collection job to prevent
                // race conditions where both jobs write to the same aiMessage.content.
                // This prevents response content from vanishing when tool calls complete
                // and trigger a new AI turn.
                chatRuntime.streamCollectionJob?.cancel()
                chatRuntime.currentAiMessage = aiMessage

                chatRuntime.streamCollectionJob =
                    coroutineScope.launch(Dispatchers.IO) {
                        val contentBuilder = StringBuilder()
                        val autoReadBuffer = StringBuilder()
                        var isFirstAutoReadSegment = true
                        val endChars = ".,!?;:，。！？；：\n"
                        val autoReadStream = sharedCharStream

                        fun flushAutoReadSegment(segment: String, interrupt: Boolean) {
                            val trimmed = segment.trim()
                            if (trimmed.isNotEmpty()) {
                                didStreamAutoRead = true
                                speakMessage(trimmed, interrupt)
                            }
                        }

                        fun findFirstEndCharIndex(text: CharSequence): Int {
                            for (i in 0 until text.length) {
                                val c = text[i]
                                if (endChars.indexOf(c) >= 0) return i
                            }
                            return -1
                        }

                        fun tryFlushAutoRead() {
                            if (!getIsAutoReadEnabled()) return
                            if (isWaifuModeEnabled) return
                            while (true) {
                                val endIdx = findFirstEndCharIndex(autoReadBuffer)
                                val shouldFlushByLen = endIdx < 0 && autoReadBuffer.length >= 50
                                if (endIdx < 0 && !shouldFlushByLen) return

                                val cutIdx = if (endIdx >= 0) endIdx + 1 else autoReadBuffer.length
                                val seg = autoReadBuffer.substring(0, cutIdx)
                                autoReadBuffer.delete(0, cutIdx)

                                flushAutoReadSegment(seg, interrupt = isFirstAutoReadSegment)
                                isFirstAutoReadSegment = false
                            }
                        }

                        val autoReadJob = launch {
                            autoReadStream.collect { char ->
                                autoReadBuffer.append(char)
                                tryFlushAutoRead()
                            }
                        }

                        sharedCharStream.collect { chunk ->
                            if (!currentCoroutineContext().isActive) return@collect // Skip if this job was cancelled (new turn started)
                            contentBuilder.append(chunk)
                            val content = contentBuilder.toString()
                            val updatedMessage = aiMessage.copy(content = content)
                            aiMessage.content = content

                            if (!isWaifuModeEnabled) {

                                if (chatId != null) {
                                    addMessageToChat(chatId, updatedMessage)
                                }
                                tryEmitScrollToBottomThrottled(chatId)
                            }
                        }
                        autoReadJob.join()

                        if (getIsAutoReadEnabled() && !isWaifuModeEnabled) {
                            val remaining = autoReadBuffer.toString()
                            autoReadBuffer.clear()
                            flushAutoReadSegment(remaining, interrupt = isFirstAutoReadSegment)
                        }
                    }

                deferred.await()

                val stateAfterStream =
                    _inputProcessingStateByChatId.value[chatKey(chatId)]
                if (stateAfterStream !is EnhancedInputProcessingState.Error) {
                    setChatInputProcessingState(chatId, EnhancedInputProcessingState.Completed)
                    shouldNotifyTurnComplete = true
                }

                if (pendingAsyncSummaryUiByChatId.containsKey(chatId)) {
                    setSuppressIdleCompletedStateForChat(chatId, true)
                    setChatInputProcessingState(
                        chatId,
                        EnhancedInputProcessingState.Summarizing(context.getString(R.string.message_summarizing))
                    )
                }

                AppLogger.d(TAG, "AIresponseprocessdone，when: ${System.currentTimeMillis() - startTime}ms")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) {
                    AppLogger.d(TAG, "messagesendbycancel")
                    setChatInputProcessingState(chatId, EnhancedInputProcessingState.Idle)
                    shouldNotifyTurnComplete = false
                    throw e
                }
                AppLogger.e(TAG, "sendmessagewhenoutwrong", e)
                setChatInputProcessingState(
                    chatId,
                    EnhancedInputProcessingState.Error(context.getString(R.string.message_send_failed, e.message))
                )
                withContext(Dispatchers.Main) { showErrorMessage(context.getString(R.string.message_send_failed, e.message)) }
            } finally {
                // CRITICAL FIX (vanishing content): the stream-collection job may still be
                // draining its last buffered chunks when the SharedStream signals onComplete.
                // If we persist the final message before the collector has appended those
                // chunks, aiMessage.content is missing the tail — and once the complete
                // (contentStream=null) message lands, ChatHistoryDelegate refuses later
                // streaming replacements, so the tail is lost permanently. Joining the
                // collector guarantees every chunk is applied before finalization.
                try {
                    chatRuntime.streamCollectionJob?.let { job ->
                        kotlinx.coroutines.withTimeoutOrNull(15_000L) { job.join() }
                    }
                } catch (e: Exception) {
                    AppLogger.w(TAG, "streamcollectorjoinduringfinalfailed: ${e.message}")
                }
                finalizeMessageAndNotify(
                    chatId = chatId,
                    activeChatId = activeChatId,
                    aiMessageProvider = { aiMessage },
                    shouldNotifyTurnComplete = shouldNotifyTurnComplete,
                    serviceForTurnComplete = serviceForTurnComplete,
                    skipFinalAutoRead = didStreamAutoRead && !isWaifuModeEnabled,
                    roleCardId = effectiveRoleCardId
                )
                cleanupRuntimeAfterSend(chatRuntime)
            }
        }
    }

    private suspend fun finalizeMessageAndNotify(
        chatId: String?,
        activeChatId: String?,
        aiMessageProvider: () -> ChatMessage,
        shouldNotifyTurnComplete: Boolean,
        serviceForTurnComplete: EnhancedAIService?,
        skipFinalAutoRead: Boolean,
        roleCardId: String
    ) {
        try {
            val aiMessage = aiMessageProvider()
            val finalContent = aiMessage.content

            var deferTurnCompleteToAsyncJob = false
            withContext(Dispatchers.IO) {
                val waifuPreferences = WaifuPreferences.getInstance(context)
                val isWaifuModeEnabled = waifuPreferences.enableWaifuModeFlow.first()

                if (isWaifuModeEnabled && WaifuMessageProcessor.shouldSplitMessage(finalContent)) {
                    deferTurnCompleteToAsyncJob = true
                    AppLogger.d(TAG, "Waifumodeenabled，startcreateindependentmessage，contentlong: ${finalContent.length}")

                    val charDelay = waifuPreferences.waifuCharDelayFlow.first().toLong()
                    val removePunctuation = waifuPreferences.waifuRemovePunctuationFlow.first()

                    val currentRoleName = try {
                        characterCardManager.getCharacterCardFlow(roleCardId).first().name
                    } catch (e: Exception) {
                        "Twent" // defaultrole
                    }

                    val (provider, modelName) = try {
                        getEnhancedAiService()?.getProviderAndModelForFunction(com.twent.data.model.FunctionType.CHAT)
                            ?: Pair("", "")
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "getproviderandmodelinformationfailed: ${e.message}", e)
                        Pair("", "")
                    }


                    coroutineScope.launch(Dispatchers.IO) {
                        AppLogger.d(
                            TAG,
                            "startWaifuindependentmessagecreate，: ${charDelay}ms/，: $removePunctuation"
                        )

                        val sentences =
                            WaifuMessageProcessor.splitMessageBySentences(finalContent, removePunctuation)
                        AppLogger.d(TAG, "out${sentences.size}")

                        for ((index, sentence) in sentences.withIndex()) {
                            val characterCount = sentence.length
                            val calculatedDelay =
                                WaifuMessageProcessor.calculateSentenceDelay(characterCount, charDelay)

                            if (index > 0) {
                                AppLogger.d(TAG, "current: $characterCount, : ${calculatedDelay}ms")
                                delay(calculatedDelay)
                            }

                            AppLogger.d(TAG, "create${index + 1}independentmessage: $sentence")

                            val sentenceMessage = ChatMessage(
                                sender = "ai",
                                content = sentence,
                                contentStream = null,
                                timestamp = System.currentTimeMillis() + index * 10,
                                roleName = currentRoleName,
                                provider = provider,
                                modelName = modelName
                            )

                            withContext(Dispatchers.Main) {
                                if (chatId != null) {
                                    addMessageToChat(chatId, sentenceMessage)
                                }
                                if (getIsAutoReadEnabled()) {
                                    speakMessage(sentence, true)
                                }
                                if (index == sentences.lastIndex) {
                                    forceEmitScrollToBottom(chatId)
                                } else {
                                    tryEmitScrollToBottomThrottled(chatId)
                                }
                            }
                        }

                        AppLogger.d(TAG, "Waifuindependentmessagecreatedone")

                        if (shouldNotifyTurnComplete) {
                            val service = serviceForTurnComplete
                            if (service != null) {
                                onTurnComplete(activeChatId, service)
                            }
                        }
                    }
                } else {
                    val finalMessage = aiMessage.copy(content = finalContent, contentStream = null)
                    withContext(Dispatchers.Main) {
                        if (chatId != null) {
                            addMessageToChat(chatId, finalMessage)
                        }
                        if (getIsAutoReadEnabled() && !skipFinalAutoRead) {
                            speakMessage(finalContent, true)
                        }
                        forceEmitScrollToBottom(chatId)
                    }
                }
            }

            if (shouldNotifyTurnComplete && !deferTurnCompleteToAsyncJob) {
                val service = serviceForTurnComplete
                if (service != null) {
                    onTurnComplete(activeChatId, service)
                }
            }
        } catch (e: UninitializedPropertyAccessException) {
            AppLogger.d(TAG, "AImessagenotinitialize，skipstreamcleanupstep")
        } catch (e: Exception) {
            AppLogger.e(TAG, "processwaifumodewhenoutwrong", e)
            try {
                val aiMessage = aiMessageProvider()
                val finalContent = aiMessage.content
                val finalMessage = aiMessage.copy(content = finalContent)
                withContext(Dispatchers.Main) {
                    if (chatId != null) {
                        addMessageToChat(chatId, finalMessage)
                    }
                }

                if (shouldNotifyTurnComplete) {
                    val service = serviceForTurnComplete
                    if (service != null) {
                        onTurnComplete(activeChatId, service)
                    }
                }
            } catch (ex: Exception) {
                AppLogger.e(TAG, "timetonormalmodealsofailed", ex)
            }
        }
    }

    private fun cleanupRuntimeAfterSend(chatRuntime: ChatRuntime) {
        chatRuntime.streamCollectionJob = null
        chatRuntime.stateCollectionJob?.cancel()
        chatRuntime.stateCollectionJob = null
        chatRuntime.isLoading.value = false

        updateGlobalLoadingState()
    }

    /**
     */
    fun resetLoadingState() {
        updateGlobalLoadingState()
    }
}
