package com.twent.services.core

import android.content.Context
import com.twent.util.AppLogger
import com.twent.R
import com.twent.api.chat.EnhancedAIService
import com.twent.data.model.ChatHistory
import com.twent.data.model.ChatMessage
import com.twent.data.repository.ChatHistoryManager
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.twent.data.preferences.CharacterCardManager
import kotlinx.coroutines.withTimeoutOrNull

class ChatHistoryDelegate(
        private val context: Context,
        private val coroutineScope: CoroutineScope,
        private val onTokenStatisticsLoaded: (chatId: String, inputTokens: Int, outputTokens: Int, windowSize: Int) -> Unit,
        private val getEnhancedAiService: () -> EnhancedAIService?,
        private val ensureAiServiceAvailable: () -> Unit = {}, // correctAIserviceavailablecallback
        private val getChatStatistics: () -> Triple<Int, Int, Int> = { Triple(0, 0, 0) }, // get（inputtoken, outputtoken, largesmall）
        private val onScrollToBottom: () -> Unit = {} // toeventcallback
) {
    companion object {
        private const val TAG = "ChatHistoryDelegate"
        // This constant is now in AIMessageManager
        // private const val SUMMARY_CHUNK_SIZE = 8
    }

    private val chatHistoryManager = ChatHistoryManager.getInstance(context)
    private val characterCardManager = CharacterCardManager.getInstance(context) // new
    private val isInitialized = AtomicBoolean(false)
    private val historyUpdateMutex = Mutex()
    private val allowAddMessage = AtomicBoolean(true) // yesnoaddmessage，chatwhenforfalse

    // Guard against concurrent reloads that cause UI vanishing
    private val isReloading = AtomicBoolean(false)

    // Track chatId of current reload for logging
    private val currentReloadChatId = AtomicReference<String?>(null)

    private var pendingPersistChatOrderJob: Job? = null

    // This is no longer needed here as summary logic is moved.
    // private val apiPreferences = ApiPreferences(context)

    // State flows
    private val _chatHistory = MutableStateFlow<List<ChatMessage>>(emptyList())
    val chatHistory: StateFlow<List<ChatMessage>> = _chatHistory.asStateFlow()

    /**
     * Reload messages from Room for the given [chatId] and push to the StateFlow.
     * Called externally by AgentRunExecutor after each streaming chunk so the UI
     * reactively shows the updated bot response in real-time.
     */
    fun notifyMessagesChanged(chatId: String) {
        coroutineScope.launch {
            val messages = chatHistoryManager.loadChatMessages(chatId)
            _chatHistory.value = messages
        }
    }

    suspend fun getChatHistory(chatId: String): List<ChatMessage> {
        return if (chatId == _currentChatId.value) {
            _chatHistory.value
        } else {
            chatHistoryManager.loadChatMessages(chatId)
        }
    }

    private val _showChatHistorySelector = MutableStateFlow(false)
    val showChatHistorySelector: StateFlow<Boolean> = _showChatHistorySelector.asStateFlow()

    private val _chatHistories = MutableStateFlow<List<ChatHistory>>(emptyList())
    val chatHistories: StateFlow<List<ChatHistory>> = _chatHistories.asStateFlow()

    private val _currentChatId = MutableStateFlow<String?>(null)
    val currentChatId: StateFlow<String?> = _currentChatId.asStateFlow()

    // This is no longer the responsibility of this delegate
    // private var summarizationPerformed = false

    init {
        initialize()
    }

    private fun initialize() {
        if (!isInitialized.compareAndSet(false, true)) {
            return
        }

        coroutineScope.launch {
            chatHistoryManager.chatHistoriesFlow.collect { histories ->
                _chatHistories.value = histories
            }
        }

        coroutineScope.launch {
            chatHistoryManager.currentChatIdFlow.collect { chatId ->
                if (chatId != null && chatId != _currentChatId.value) {
                    AppLogger.d(TAG, "tochatID: ${_currentChatId.value} -> $chatId")
                    _currentChatId.value = chatId
                    loadChatMessages(chatId)
                } else if (chatId == null && _currentChatId.value == null) {
                    AppLogger.d(TAG, "nextinitialize，currentchat")
                }
            }
        }

        coroutineScope.launch {
            chatHistoryManager.chatUpdateEvents.collect {
                val currentChatId = _currentChatId.value
                if (currentChatId != null) {
                    loadChatMessages(currentChatId)
                }
            }
        }

        coroutineScope.launch {
            characterCardManager.activeCharacterCardFlow.collect { _ ->
                val chatId = _currentChatId.value ?: return@collect
                syncOpeningStatementIfNoUserMessage(chatId)
            }
        }
    }

    private suspend fun loadChatMessages(chatId: String) {
        try {
            val messages = chatHistoryManager.loadChatMessages(chatId)
            AppLogger.d(TAG, "chat $chatId message：${messages.size} item")

            _chatHistory.value = messages

            val selectedChat = _chatHistories.value.find { it.id == chatId }
            if (selectedChat != null) {
                onTokenStatisticsLoaded(chatId, selectedChat.inputTokens, selectedChat.outputTokens, selectedChat.currentWindowSize)


            }

            syncOpeningStatementIfNoUserMessage(chatId)
            
            allowAddMessage.set(true)
            AppLogger.d(TAG, "chat $chatId done，alreadyaddmessage")
        } catch (e: Exception) {
            AppLogger.e(TAG, "chatmessagefailed", e)
        }
    }

    /**
     * 
     * @param chatId chatID
     */
    suspend fun reloadChatMessagesSmart(chatId: String) {
        // Guard against concurrent reloads that cause UI vanishing
        if (!isReloading.compareAndSet(false, true)) {
            AppLogger.d(TAG, "Reload already in progress for chatId=$chatId (current: ${currentReloadChatId.get()}), skipping duplicate call")
            return
        }
        currentReloadChatId.set(chatId)
        try {
            historyUpdateMutex.withLock {
                try {
                    val newMessages = chatHistoryManager.loadChatMessages(chatId)
                    val currentMessages = _chatHistory.value

                    AppLogger.d(TAG, "cannewchat $chatId: current ${currentMessages.size} item，database ${newMessages.size} item")

                    val currentMessageMap = currentMessages.associateBy { it.timestamp }

                    // FIX: Preserve in-memory streaming messages — DB version is stale during active streaming.
                    // The in-memory message has the latest content being written, while DB hasn't caught up.
                    val mergedMessages = newMessages.map { newMsg ->
                        val existingMsg = currentMessageMap[newMsg.timestamp]
                        if (existingMsg != null) {
                            // Keep in-memory if it has an active stream (always more current than DB)
                            if (existingMsg.contentStream != null) {
                                // Merge: update content from DB if it's LONGER (DB has completed final content)
                                // but only if in-memory stream is null (streaming finished)
                                if (newMsg.content.length > existingMsg.content.length && existingMsg.content.isNotEmpty()) {
                                    existingMsg.copy(content = newMsg.content, roleName = newMsg.roleName)
                                } else {
                                    existingMsg // Keep in-memory (has stream = most current)
                                }
                            } else {
                                // No stream in memory — use DB version if longer, otherwise keep memory
                                if (newMsg.content.length > existingMsg.content.length) {
                                    existingMsg.copy(content = newMsg.content, roleName = newMsg.roleName)
                                } else {
                                    existingMsg
                                }
                            }
                        } else {
                            newMsg
                        }
                    }

                    // updatechathistory
                    _chatHistory.value = mergedMessages

                    allowAddMessage.set(true)
                    AppLogger.d(TAG, "canmergedone: ${mergedMessages.size} itemmessage，alreadyaddmessage")
                } catch (e: Exception) {
                    AppLogger.e(TAG, "cannewchatmessagefailed", e)
                }
            }
        } finally {
            isReloading.set(false)
            currentReloadChatId.set(null)
        }
    }

    private suspend fun syncOpeningStatementIfNoUserMessage(chatId: String) {
        AppLogger.d(TAG, "startsynchronousonwhite，chatID: $chatId")
        
        historyUpdateMutex.withLock {
            val dbMessages = chatHistoryManager.loadChatMessages(chatId)
            val hasUserMessage = dbMessages.any { it.sender == "user" }
            
            AppLogger.d(TAG, "fromdatabasecheckmessage - databasemessage: ${dbMessages.size}, memorymessage: ${_chatHistory.value.size}, yesnousermessage: $hasUserMessage")
            
            if (hasUserMessage) {
                AppLogger.d(TAG, "chat $chatId alreadyinusermessage，skiponwhitesynchronous")
                if (_chatHistory.value.size != dbMessages.size) {
                    AppLogger.d(TAG, "synchronousmemorymessagelist，from ${_chatHistory.value.size} itemupdatefor ${dbMessages.size} item")
                    _chatHistory.value = dbMessages
                }
                return@withLock
            }

            val boundCardName = _chatHistories.value.firstOrNull { it.id == chatId }?.characterCardName
            val boundCard = boundCardName?.let { characterCardManager.findCharacterCardByName(it) }
            val activeCard = characterCardManager.activeCharacterCardFlow.first()
            val effectiveCard = boundCard ?: activeCard
            val opening = effectiveCard.openingStatement
            val roleName = effectiveCard.name
            if (boundCard == null && boundCardName != null) {
                AppLogger.w(TAG, "rolenotto，timeusingcurrentrole: $boundCardName")
            }
            AppLogger.d(TAG, "getroleinformation - name: $roleName, onwhitelong: ${opening.length}, yesnofornull: ${opening.isBlank()}, role: $boundCardName")

            val currentMessages = if (_chatHistory.value.isNotEmpty() && _chatHistory.value.size >= dbMessages.size) {
                _chatHistory.value.toMutableList()
            } else {
                dbMessages.toMutableList()
            }
            val existingIndex = currentMessages.indexOfFirst { it.sender == "ai" }
            AppLogger.d(TAG, "currentmessage: ${currentMessages.size}, nowAImessage: $existingIndex")

            if (existingIndex >= 0) {
                val existing = currentMessages[existingIndex]
                val isOpeningMessage = existing.provider.isBlank() && existing.modelName.isBlank()
                if (opening.isNotBlank()) {
                    if (isOpeningMessage) {
                        if (existing.content != opening || existing.roleName != roleName) {
                            AppLogger.d(TAG, "updatenowonwhitemessage - contentlong: ${existing.content.length}, newcontentlong: ${opening.length}, role: ${existing.roleName}, newrole: $roleName")
                            val updated = existing.copy(content = opening, roleName = roleName)
                            currentMessages[existingIndex] = updated
                            _chatHistory.value = currentMessages
                            chatHistoryManager.updateMessage(chatId, updated)
                            AppLogger.d(TAG, "onwhitemessageupdatedone")
                        } else {
                            AppLogger.d(TAG, "onwhitecontentnot，noneneedupdate")
                        }
                    } else {
                        AppLogger.d(TAG, "alreadyAImessageonwhite，skipsynchronous")
                    }
                } else {
                    if (isOpeningMessage) {
                        AppLogger.d(TAG, "onwhitefornull，deletenowAIonwhitemessage，whenbetween: ${existing.timestamp}")
                        currentMessages.removeAt(existingIndex)
                        _chatHistory.value = currentMessages
                        chatHistoryManager.deleteMessage(chatId, existing.timestamp)
                        AppLogger.d(TAG, "AImessagedeletedone")
                    } else {
                        AppLogger.d(TAG, "onwhitefornullnowAImessageonwhite，skipdelete")
                    }
                }
            } else if (opening.isNotBlank()) {
                val openingMessage = ChatMessage(
                    sender = "ai",
                    content = opening,
                    timestamp = System.currentTimeMillis(),
                    roleName = roleName,
                    provider = "", // onwhitenotyesAIdone，usingnullvalue
                    modelName = "" // onwhitenotyesAIdone，usingnullvalue
                )
                AppLogger.d(TAG, "addnewonwhitemessage - whenbetween: ${openingMessage.timestamp}, role: $roleName, contentlong: ${opening.length}")
                currentMessages.add(openingMessage)
                _chatHistory.value = currentMessages
                chatHistoryManager.addMessage(chatId, openingMessage)
                AppLogger.d(TAG, "onwhitemessageadddone，currentmessage: ${currentMessages.size}")
            } else {
                AppLogger.d(TAG, "nonenowAImessageonwhitefornull，noneneed")
            }
        }
        
        AppLogger.d(TAG, "onwhitesynchronousdone，chatID: $chatId")
    }

    fun checkIfShouldCreateNewChat(): Boolean {
        if (!isInitialized.get() || _currentChatId.value == null) {
            return false
        }
        return true
    }

    fun createNewChat(
        characterCardName: String? = null,
        group: String? = null,
        inheritGroupFromCurrent: Boolean = true,
        setAsCurrentChat: Boolean = true,
        characterCardId: String? = null
    ) {
        coroutineScope.launch {
            val (inputTokens, outputTokens, windowSize) = getChatStatistics()
            saveCurrentChat(inputTokens, outputTokens, windowSize) // usinggettocompletedata

            val currentChatId = _currentChatId.value
            val inheritGroupFromChatId = if (inheritGroupFromCurrent) currentChatId else null
            
            val activeCard = characterCardManager.activeCharacterCardFlow.first()
            val resolvedCard =
                characterCardId
                    ?.takeIf { it.isNotBlank() }
                    ?.let { characterCardManager.getCharacterCard(it) }
                    ?: activeCard
            
            val effectiveCharacterCardName = characterCardName ?: resolvedCard.name
            
            val newChat = chatHistoryManager.createNewChat(
                group = group,
                inheritGroupFromChatId = inheritGroupFromChatId,
                characterCardName = effectiveCharacterCardName,
                setAsCurrentChat = setAsCurrentChat
            )
            
            if (characterCardName == null && resolvedCard.openingStatement.isNotBlank()) {
                val openingMessage = ChatMessage(
                    sender = "ai",
                    content = resolvedCard.openingStatement,
                    timestamp = System.currentTimeMillis(),
                    roleName = resolvedCard.name, // usingrolename
                    provider = "", // onwhitenotyesAIdone，usingnullvalue
                    modelName = "" // onwhitenotyesAIdone，usingnullvalue
                )
                chatHistoryManager.addMessage(newChat.id, openingMessage)
            }
            
            withTimeoutOrNull(500) {
                _chatHistories.first { histories ->
                    histories.any { it.id == newChat.id }
                }
            }
            
            if (setAsCurrentChat) {
                chatHistoryManager.setCurrentChatId(newChat.id)
                // _currentChatId.value will be updated by the collector
                // loadChatMessages will also be called by the collector

                onTokenStatisticsLoaded(newChat.id, 0, 0, 0)
            }
        }
    }

    fun switchChat(chatId: String, syncToGlobal: Boolean = true) {
        coroutineScope.launch {
            allowAddMessage.set(false)
            AppLogger.d(TAG, "chatto $chatId (syncToGlobal=$syncToGlobal)，alreadyaddmessage")

            val (inputTokens, outputTokens, windowSize) = getChatStatistics()
            saveCurrentChat(inputTokens, outputTokens, windowSize) // frontusingcorrectlargesmallsave

            if (syncToGlobal) {
                chatHistoryManager.setCurrentChatId(chatId)
                // _currentChatId.value will be updated by the collector, no need to set it here.
                // loadChatMessages(chatId) is also called by the collector.

                withTimeoutOrNull(500) {
                    _currentChatId.first { it == chatId }
                }
            } else {
                _currentChatId.value = chatId
                loadChatMessages(chatId)
            }

            onScrollToBottom()
        }
    }

    /** createchatbranch */
    fun createBranch(upToMessageTimestamp: Long? = null) {
        coroutineScope.launch {
            val (inputTokens, outputTokens, windowSize) = getChatStatistics()
            saveCurrentChat(inputTokens, outputTokens, windowSize) // savecurrentchat

            val currentChatId = _currentChatId.value
            if (currentChatId != null) {
                // createbranch
                val branchChat = chatHistoryManager.createBranch(currentChatId, upToMessageTimestamp)
                _currentChatId.value = branchChat.id
                
                _chatHistory.value = branchChat.messages
                
                onTokenStatisticsLoaded(
                    branchChat.id,
                    branchChat.inputTokens,
                    branchChat.outputTokens,
                    branchChat.currentWindowSize
                )
                
                delay(200)
                onScrollToBottom()
            }
        }
    }

    /** deletechathistory */
    fun deleteChatHistory(chatId: String, onResult: (Boolean) -> Unit = {}) {
        coroutineScope.launch {
            val deleted =
                if (chatId == _currentChatId.value) {
                    val ok = chatHistoryManager.deleteChatHistory(chatId)
                    if (ok) {
                        createNewChat()
                    }
                    ok
                } else {
                    chatHistoryManager.deleteChatHistory(chatId)
                }
            onResult(deleted)
        }
    }

    fun deleteMessage(index: Int) {
        coroutineScope.launch {
            historyUpdateMutex.withLock {
                _currentChatId.value?.let { chatId ->
                    val currentMessages = _chatHistory.value.toMutableList()
                    if (index >= 0 && index < currentMessages.size) {
                        val messageToDelete = currentMessages[index]

                        // fromdatabasedelete
                        chatHistoryManager.deleteMessage(chatId, messageToDelete.timestamp)

                        // frommemorymediumdelete
                        currentMessages.removeAt(index)
                        _chatHistory.value = currentMessages
                    }
                }
            }
        }
    }

    fun deleteMessageByTimestamp(chatId: String, timestamp: Long) {
        coroutineScope.launch {
            historyUpdateMutex.withLock {
                chatHistoryManager.deleteMessage(chatId, timestamp)

                if (_currentChatId.value == chatId) {
                    val currentMessages = _chatHistory.value
                    val newMessages = currentMessages.filterNot { it.timestamp == timestamp }
                    if (newMessages.size != currentMessages.size) {
                        _chatHistory.value = newMessages
                    }
                }
            }
        }
    }

    suspend fun deleteMessagesFrom(index: Int) {
        historyUpdateMutex.withLock {
            _currentChatId.value?.let { chatId ->
                val currentMessages = _chatHistory.value
                if (index >= 0 && index < currentMessages.size) {
                    val messageToStartDeletingFrom = currentMessages[index]
                    val newHistory = currentMessages.subList(0, index)

                    chatHistoryManager.deleteMessagesFrom(chatId, messageToStartDeletingFrom.timestamp)
                    _chatHistory.value = newHistory
                }
            }
        }
    }

    fun clearCurrentChat(onResult: (Boolean) -> Unit = {}) {
        coroutineScope.launch {
            val chatId = _currentChatId.value
            if (chatId == null) {
                createNewChat()
                onResult(false)
                return@launch
            }

            val deleted = chatHistoryManager.deleteChatHistory(chatId)
            if (deleted) {
                createNewChat()
            }
            onResult(deleted)
        }
    }

    fun saveCurrentChat(
        inputTokens: Int = 0,
        outputTokens: Int = 0,
        actualContextWindowSize: Int = 0,
        chatIdOverride: String? = null
    ) {
        coroutineScope.launch {
            val chatId = chatIdOverride ?: _currentChatId.value
            chatId?.let {
                if (
                    _chatHistory.value.isNotEmpty() ||
                        inputTokens != 0 ||
                        outputTokens != 0 ||
                        actualContextWindowSize != 0
                ) {
                    chatHistoryManager.updateChatTokenCounts(
                        it,
                        inputTokens,
                        outputTokens,
                        actualContextWindowSize
                    )
                }
            }
        }
    }

    fun bindChatToWorkspace(chatId: String, workspace: String, workspaceEnv: String?) {
        coroutineScope.launch {
            // 1. Update the database
            chatHistoryManager.updateChatWorkspace(chatId, workspace, workspaceEnv)

            // 2. Manually update the UI state to reflect the change immediately
            val updatedHistories = _chatHistories.value.map {
                if (it.id == chatId) {
                    it.copy(workspace = workspace, workspaceEnv = workspaceEnv, updatedAt = LocalDateTime.now())
                } else {
                    it
                }
            }
            _chatHistories.value = updatedHistories
        }
    }

    fun updateChatCharacterCard(chatId: String, characterCardName: String?) {
        coroutineScope.launch {
            chatHistoryManager.updateChatCharacterCardName(chatId, characterCardName)

            val updatedHistories = _chatHistories.value.map {
                if (it.id == chatId) {
                    it.copy(characterCardName = characterCardName, updatedAt = LocalDateTime.now())
                } else {
                    it
                }
            }
            _chatHistories.value = updatedHistories
        }
    }

    fun unbindChatFromWorkspace(chatId: String) {
        coroutineScope.launch {
            // 1. Update the database (set workspace to null)
            chatHistoryManager.updateChatWorkspace(chatId, null, null)

            // 2. Manually update the UI state to reflect the change immediately
            val updatedHistories = _chatHistories.value.map {
                if (it.id == chatId) {
                    it.copy(workspace = null, workspaceEnv = null, updatedAt = LocalDateTime.now())
                } else {
                    it
                }
            }
            _chatHistories.value = updatedHistories
        }
    }

    /** updatechattitle */
    fun updateChatTitle(chatId: String, title: String) {
        coroutineScope.launch {
            // updatedatabase
            chatHistoryManager.updateChatTitle(chatId, title)

            // updateUIstate
            val updatedHistories =
                    _chatHistories.value.map {
                        if (it.id == chatId) {
                            it.copy(title = title, updatedAt = LocalDateTime.now())
                        } else {
                            it
                        }
                    }
            _chatHistories.value = updatedHistories
        }
    }

    private fun generateChatTitle(): String {
        val firstUserMessage = _chatHistory.value.firstOrNull { it.sender == "user" }?.content
        return if (firstUserMessage != null) {
            if (firstUserMessage.length > 20) {
                "${firstUserMessage.take(20)}..."
            } else {
                firstUserMessage
            }
        } else {
            context.getString(R.string.new_conversation)
        }
    }
    
    /**
     *
     *
     */
    suspend fun addMessageToChat(message: ChatMessage, chatIdOverride: String? = null) {
        historyUpdateMutex.withLock {
            val targetChatId = chatIdOverride ?: _currentChatId.value ?: return@withLock

            val isCurrentChat = (targetChatId == _currentChatId.value)

            if (isCurrentChat && !allowAddMessage.get()) {
                AppLogger.d(TAG, "currentnotaddmessage（currentlychat），ignoremessage: timestamp=${message.timestamp}")
                return@withLock
            }

            if (!isCurrentChat) {
                chatHistoryManager.updateMessage(targetChatId, message)
                return@withLock
            }

            val currentMessages = _chatHistory.value
            val existingIndex = currentMessages.indexOfFirst { it.timestamp == message.timestamp }
            if (existingIndex >= 0) {
                // FIX: Prevent tool result from being replaced by the AI response that follows.
                // Tool results have contentStream=null (complete, non-streaming).
                // AI response after tool call has contentStream!=null (in-progress streaming).
                // We must NEVER replace a complete message with an in-progress one.
                val existingMsg = currentMessages[existingIndex]
                val existingIsComplete = existingMsg.contentStream == null
                val incomingIsStreaming = message.contentStream != null
                // If existing is complete and incoming is still streaming, skip replacement
                if (existingIsComplete && incomingIsStreaming) {
                    // Just update in DB, keep existing message in UI
                    chatHistoryManager.updateMessage(targetChatId, message)
                } else {
                    val shouldReplace = message.contentStream == null
                            || existingMsg.contentStream == null
                            || message.content != existingMsg.content
                    if (shouldReplace) {
                        val updatedMessages = currentMessages.mapIndexed { index, _ ->
                            if (index == existingIndex) message else currentMessages[index]
                        }
                        _chatHistory.value = updatedMessages
                    }
                    chatHistoryManager.updateMessage(targetChatId, message)
                }
            } else {
                AppLogger.d(
                    TAG,
                    "addnewmessagetochat $targetChatId, isCurrent=$isCurrentChat, stream is null: ${message.contentStream == null}, ts: ${message.timestamp}"
                )
                val updated = currentMessages + message
                _chatHistory.value = updated
                chatHistoryManager.addMessage(targetChatId, message)
            }
        }
    }

    /**
     */
    fun addMessageToChatAsync(message: ChatMessage, chatIdOverride: String? = null) {
        coroutineScope.launch {
            addMessageToChat(message, chatIdOverride)
        }
    }

    /**
     *
     */
    suspend fun truncateChatHistory(newHistory: List<ChatMessage>, timestampOfFirstDeletedMessage: Long?) {
        historyUpdateMutex.withLock {
            _currentChatId.value?.let { chatId ->
                if (timestampOfFirstDeletedMessage != null) {
                    chatHistoryManager.deleteMessagesFrom(
                            chatId,
                            timestampOfFirstDeletedMessage
                    )
                } else {
                    chatHistoryManager.clearChatMessages(chatId)
                }

                _chatHistory.value = newHistory
            }
        }
    }

    fun updateChatHistory(newHistory: List<ChatMessage>) {
        _chatHistory.value = newHistory.toList()
    }

    /**
     */
    fun updateChatOrderAndGroup(
        reorderedHistories: List<ChatHistory>,
        movedItem: ChatHistory,
        targetGroup: String?
    ) {
        coroutineScope.launch {
            try {
                // The list is already reordered. We just need to update displayOrder and group.
                val updatedList = reorderedHistories.mapIndexed { index, history ->
                    var newGroup = history.group
                    if (history.id == movedItem.id && targetGroup != null) {
                        newGroup = targetGroup
                    }
                    history.copy(displayOrder = index.toLong(), group = newGroup)
                }

                // Update UI immediately
                _chatHistories.value = updatedList

                // Persist changes (debounced) to avoid emitting intermediate ordering states.
                // Drag-and-drop reordering can trigger many moves; persisting each move causes
                // Room Flow to emit multiple intermediate lists, leading to visible jumping.
                pendingPersistChatOrderJob?.cancel()
                pendingPersistChatOrderJob = coroutineScope.launch {
                    delay(350)
                    chatHistoryManager.updateChatOrderAndGroup(updatedList)
                }

            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to update chat order and group", e)
                // Optionally revert UI changes or show an error
            }
        }
    }

    fun updateGroupName(oldName: String, newName: String, characterCardName: String?) {
        coroutineScope.launch {
            chatHistoryManager.updateGroupName(oldName, newName, characterCardName)
        }
    }

    fun deleteGroup(groupName: String, deleteChats: Boolean, characterCardName: String?) {
        coroutineScope.launch {
            chatHistoryManager.deleteGroup(groupName, deleteChats, characterCardName)
        }
    }

    fun createGroup(groupName: String, characterCardName: String?) {
        coroutineScope.launch {
            val (inputTokens, outputTokens, windowSize) = getChatStatistics()
            saveCurrentChat(inputTokens, outputTokens, windowSize)

            val newChat = chatHistoryManager.createNewChat(
                group = groupName,
                characterCardName = characterCardName
            )
            _currentChatId.value = newChat.id
            _chatHistory.value = newChat.messages

            onTokenStatisticsLoaded(newChat.id, 0, 0, 0)
        }
    }

    /**
     *
     */
    suspend fun addSummaryMessage(summaryMessage: ChatMessage, insertPosition: Int) {
        historyUpdateMutex.withLock {
            val chatId = _currentChatId.value ?: return@withLock
            val currentMessages = _chatHistory.value.toMutableList()

            if (insertPosition < 0 || insertPosition > currentMessages.size) {
                AppLogger.e(TAG, "endmore: insertPosition=$insertPosition, size=${currentMessages.size}，cancel")
                return@withLock
            }

            if (insertPosition > 0 && currentMessages[insertPosition - 1].sender == "summary") {
                AppLogger.e(TAG, "upmessagealreadyyesendmessage，cancelwithrepeat")
                return@withLock
            }

            if (insertPosition < currentMessages.size && currentMessages[insertPosition].sender == "summary") {
                AppLogger.e(TAG, "downmessagealreadyyesendmessage，cancelwithrepeat")
                return@withLock
            }

            currentMessages.add(insertPosition, summaryMessage)
            AppLogger.d(TAG, "in $insertPosition placeaddendmessage，updatebackmessage: ${currentMessages.size}")

            // updatemessagelist
            _chatHistory.value = currentMessages

            chatHistoryManager.addMessage(chatId, summaryMessage, insertPosition)
        }
    }

    // This function is moved to AIMessageManager
    /*
    fun shouldGenerateSummary(
        messages: List<ChatMessage>,
        currentTokens: Int,
        maxTokens: Int
    ): Boolean { ... }
    */

    // This function is moved to AIMessageManager
    /*
    suspend fun summarizeMemory(messages: List<ChatMessage>) { ... }
    */
    
    /**
     */
    fun findProperSummaryPosition(messages: List<ChatMessage>): Int {
        val lastAiMessageIndex = messages.indexOfLast { it.sender == "ai" }

        return lastAiMessageIndex + 1
    }

    fun toggleChatHistorySelector() {
        _showChatHistorySelector.value = !_showChatHistorySelector.value
    }

    fun showChatHistorySelector(show: Boolean) {
        _showChatHistorySelector.value = show
    }

    // This function is moved to AIMessageManager and renamed to getMemoryFromMessages
    /*
    fun getMemory(includePlanInfo: Boolean = true): List<Pair<String, String>> { ... }
    */

    /** getEnhancedAIServiceinstance */
    private fun getEnhancedAiService(): EnhancedAIService? {
        return getEnhancedAiService.invoke()
    }

    private fun getCurrentTokenCounts(): Pair<Int, Int> {
        val stats = getChatStatistics()
        return Pair(stats.first, stats.second)
    }
}
