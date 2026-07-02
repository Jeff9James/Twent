package com.twent.data.repository

import android.content.Context
import android.net.Uri
import com.twent.util.AppLogger
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.twent.R
import com.twent.data.backup.OperitBackupDirs
import com.twent.data.db.AppDatabase
import com.twent.data.model.ChatEntity
import com.twent.data.model.ChatHistory
import com.twent.data.model.ChatMessage
import com.twent.data.model.CharacterCardChatStats
import com.twent.data.model.MessageEntity
import com.twent.util.LocaleUtils
import com.twent.data.converter.*
import com.twent.data.exporter.*
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private val Context.currentChatIdDataStore by preferencesDataStore(name = "current_chat_id")

class ChatHistoryManager private constructor(private val context: Context) {
    companion object {
        private const val TAG = "ChatHistoryManager"

        @Volatile
        private var INSTANCE: ChatHistoryManager? = null

        fun getInstance(context: Context): ChatHistoryManager {
            return INSTANCE
                ?: synchronized(this) {
                    val instance = ChatHistoryManager(context.applicationContext)
                    INSTANCE = instance
                    instance
                }
        }
    }

    // usingRoomdatabase
    private val database = AppDatabase.getDatabase(context)
    private val chatDao = database.chatDao()
    private val messageDao = database.messageDao()

    init {
        AppLogger.d(TAG, "ChatHistoryManagerinitialize，database")
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val chats = chatDao.getAllChats().first()
                AppLogger.d(TAG, "databasedone，nowchat：${chats.size}")
            } catch (e: Exception) {
                AppLogger.e(TAG, "databasefailed", e)
            }
        }
    }

    private val globalMutex = Mutex()
    private val chatMutexes = ConcurrentHashMap<String, Mutex>()

    /**
     * Emitted whenever a chat's messages are saved/updated via [saveChatHistory].
     * UI surfaces (the chat history delegate) collect this and reload their
     * StateFlow, enabling real-time streaming for bot run responses.
     */
    private val _chatUpdateEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val chatUpdateEvents: SharedFlow<Unit> = _chatUpdateEvents.asSharedFlow()

    private fun chatMutex(chatId: String): Mutex {
        return chatMutexes.getOrPut(chatId) { Mutex() }
    }

    // DataStorekey
    private object PreferencesKeys {
        val CURRENT_CHAT_ID = stringPreferencesKey("current_chat_id")
    }

    private fun ChatEntity.toChatHistory(): ChatHistory {
        val createdAt = Instant.ofEpochMilli(this.createdAt)
            .atZone(ZoneId.systemDefault())
            .toLocalDateTime()

        val updatedAt = Instant.ofEpochMilli(this.updatedAt)
            .atZone(ZoneId.systemDefault())
            .toLocalDateTime()

        return ChatHistory(
            id = this.id,
            title = this.title,
            messages = emptyList(), // offkey：notcompletemessage，withhighedgecan
            createdAt = createdAt,
            updatedAt = updatedAt,
            inputTokens = this.inputTokens,
            outputTokens = this.outputTokens,
            currentWindowSize = this.currentWindowSize,
            group = this.group, // mapgroupfield
            displayOrder = this.displayOrder,
            workspace = this.workspace, // mapworkspacefield
            workspaceEnv = this.workspaceEnv, // mapworkspaceEnvfield
            parentChatId = this.parentChatId, // mapparentChatIdfield
            characterCardName = this.characterCardName, // mapcharacterCardNamefield
            locked = this.locked,
            source = this.source
        )
    }

    private val _chatHistoriesFlow: Flow<List<ChatHistory>> =
        chatDao.getAllChats().map { chatEntities ->

            kotlinx.coroutines.withContext(Dispatchers.IO) {
                chatEntities.map { it.toChatHistory() }
            }
        }

    val chatHistoriesFlow =
        _chatHistoriesFlow.stateIn(
            CoroutineScope(Dispatchers.IO + SupervisorJob()),
            SharingStarted.Lazily,
            emptyList()
        )

    suspend fun getTotalChatCount(): Int {
        return withContext(Dispatchers.IO) { chatDao.getTotalChatCount() }
    }

    suspend fun getTotalMessageCount(): Int {
        return withContext(Dispatchers.IO) { messageDao.getTotalMessageCount() }
    }

    suspend fun getMessageCountsByChatId(): Map<String, Int> {
        return withContext(Dispatchers.IO) {
            try {
                messageDao.getMessageCountsByChatId().associate { it.chatId to it.count }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to get message counts by chatId", e)
                emptyMap()
            }
        }
    }

    val characterCardStatsFlow: Flow<List<CharacterCardChatStats>> =
        chatDao.getCharacterCardChatStats()

    /**
     */
    fun getChatHistoriesByCharacterCard(
        characterCardName: String,
        isDefault: Boolean
    ): Flow<List<ChatHistory>> {
        val sourceFlow = if (isDefault) {
            chatDao.getChatsByCharacterCardOrNull(characterCardName)
        } else {
            chatDao.getChatsByCharacterCard(characterCardName)
        }

        return sourceFlow.map { chatEntities ->
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                chatEntities.map { it.toChatHistory() }
            }
        }
    }

    // getcurrentchatID
    private val _currentChatIdFlow: Flow<String?> =
        context.currentChatIdDataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .map { preferences -> preferences[PreferencesKeys.CURRENT_CHAT_ID] }

    val currentChatIdFlow =
        _currentChatIdFlow.stateIn(
            CoroutineScope(Dispatchers.IO + SupervisorJob()),
            SharingStarted.Lazily,
            null
        )

    // savechathistory
    suspend fun saveChatHistory(history: ChatHistory) {
        chatMutex(history.id).withLock {
            try {
                val chatEntity = ChatEntity.fromChatHistory(history)

                chatDao.insertChat(chatEntity)

                messageDao.deleteAllMessagesForChat(chatEntity.id)

                val messageEntities =
                    history.messages.mapIndexed { index, message ->
                        MessageEntity.fromChatMessage(chatEntity.id, message, index)
                    }
                messageDao.insertMessages(messageEntities)
                // Notify UI observers that messages changed (for bot streaming)
                _chatUpdateEvents.tryEmit(Unit)
            } catch (e: Exception) {
                throw e
            }
        }
    }

    /** updatechatlockstate */
    suspend fun updateChatLocked(chatId: String, locked: Boolean) {
        chatMutex(chatId).withLock {
            try {
                chatDao.updateChatLocked(chatId, locked)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to update chat locked state for chat $chatId", e)
                throw e
            }
        }
    }

    suspend fun addMessage(chatId: String, message: ChatMessage, position: Int? = null) {
        chatMutex(chatId).withLock {
            try {
                val messageToPersist =
                    if (position != null) {
                        val messages =
                            messageDao.getMessagesForChat(
                                chatId
                            ) // Already ordered by timestamp
                        if (messages.isEmpty()) {
                            message
                        } else {
                            val validPosition = position.coerceIn(0, messages.size)
                            val newTimestamp =
                                when {
                                    validPosition == 0 -> messages.first().timestamp - 1
                                    validPosition >= messages.size ->
                                        messages.last().timestamp + 1

                                    else -> {
                                        val before = messages[validPosition - 1].timestamp
                                        val after = messages[validPosition].timestamp
                                        // Take the average to find a point in between.
                                        // This assumes timestamps have enough space.
                                        before + (after - before) / 2
                                    }
                                }
                            message.copy(timestamp = newTimestamp)
                        }
                    } else {
                        message
                    }

                // Create message entity, orderIndex is no longer used for ordering.
                val messageEntity =
                    MessageEntity.fromChatMessage(
                        chatId = chatId,
                        message = messageToPersist,
                        orderIndex = 0
                    )
                messageDao.insertMessage(messageEntity)

                // Update chat metadata
                chatDao.getChatById(chatId)?.let { chat ->
                    chatDao.updateChatMetadata(
                        chatId = chatId,
                        title = chat.title,
                        timestamp = System.currentTimeMillis(),
                        inputTokens = chat.inputTokens,
                        outputTokens = chat.outputTokens,
                        currentWindowSize = chat.currentWindowSize
                    )
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to add message for chat $chatId", e)
                throw e
            }
        }
    }

    /**
     */
    suspend fun updateChatOrderAndGroup(updatedHistories: List<ChatHistory>) {
        globalMutex.withLock {
            try {
                val timestamp = System.currentTimeMillis()
                val entitiesToUpdate = updatedHistories.map { history ->
                    // Find the original entity to keep other fields intact
                    val originalEntity = chatDao.getChatById(history.id)
                    originalEntity?.copy(
                        displayOrder = history.displayOrder,
                        group = history.group,
                        updatedAt = timestamp
                    ) ?: ChatEntity.fromChatHistory(history.copy(updatedAt = LocalDateTime.now()))
                }
                chatDao.updateChats(entitiesToUpdate)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to update chat order and group", e)
                throw e
            }
        }
    }

    /**
     */
    suspend fun updateGroupName(oldName: String, newName: String, characterCardName: String?) {
        globalMutex.withLock {
            try {
                if (characterCardName != null) {
                    chatDao.updateGroupNameForCharacter(oldName, newName, characterCardName)
                } else {
                    chatDao.updateGroupName(oldName, newName)
                }
            } catch (e: Exception) {
                AppLogger.e(
                    TAG,
                    "Failed to rename group from $oldName to $newName (character: $characterCardName)",
                    e
                )
                throw e
            }
        }
    }

    /**
     */
    suspend fun deleteGroup(groupName: String, deleteChats: Boolean, characterCardName: String?) {
        globalMutex.withLock {
            try {
                if (characterCardName != null) {
                    if (deleteChats) {
                        chatDao.deleteChatsInGroupForCharacter(groupName, characterCardName)
                        chatDao.removeGroupFromLockedChatsForCharacter(groupName, characterCardName)
                    } else {
                        chatDao.removeGroupFromChatsForCharacter(groupName, characterCardName)
                    }
                } else {
                    if (deleteChats) {
                        chatDao.deleteChatsInGroup(groupName)
                        chatDao.removeGroupFromLockedChats(groupName)
                    } else {
                        chatDao.removeGroupFromChats(groupName)
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(
                    TAG,
                    "Failed to delete group $groupName (deleteChats: $deleteChats, character: $characterCardName)",
                    e
                )
                throw e
            }
        }
    }

    /**
     * @param chatId chatID
     */
    suspend fun deleteMessage(chatId: String, timestamp: Long) {
        chatMutex(chatId).withLock {
            try {
                AppLogger.d(TAG, "currentlyfromdatabasedeletemessage. ChatId: $chatId, Timestamp: $timestamp")
                messageDao.deleteMessageByTimestamp(chatId, timestamp)
                AppLogger.d(TAG, "messagefromdatabasedeletesuccess.")

                // Update chat metadata
                chatDao.getChatById(chatId)?.let { chat ->
                    chatDao.updateChatMetadata(
                        chatId = chatId,
                        title = chat.title,
                        timestamp = System.currentTimeMillis(),
                        inputTokens = chat.inputTokens,
                        outputTokens = chat.outputTokens,
                        currentWindowSize = chat.currentWindowSize
                    )
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to delete message with timestamp $timestamp for chat $chatId", e)
                throw e
            }
        }
    }

    suspend fun updateMessage(chatId: String, message: ChatMessage) {
        chatMutex(chatId).withLock {
            try {
                val existingMessage = messageDao.getMessageByTimestamp(chatId, message.timestamp)

                if (existingMessage != null) {
                    val shouldUpdateChatMetadata =
                        message.contentStream == null ||
                            (existingMessage.content.isEmpty() && message.content.isNotEmpty())
                    messageDao.updateMessageContent(existingMessage.messageId, message.content)

                    if (shouldUpdateChatMetadata) {
                        val chat = chatDao.getChatById(chatId)
                        if (chat != null) {
                            chatDao.updateChatMetadata(
                                chatId = chatId,
                                title = chat.title,
                                timestamp = System.currentTimeMillis(),
                                inputTokens = chat.inputTokens,
                                outputTokens = chat.outputTokens,
                                currentWindowSize = chat.currentWindowSize
                            )
                        }
                    }
                } else {
                    val messageEntity = MessageEntity.fromChatMessage(
                        chatId = chatId,
                        message = message,
                        orderIndex = 0
                    )
                    messageDao.insertMessage(messageEntity)

                    val chat = chatDao.getChatById(chatId)
                    if (chat != null) {
                        chatDao.updateChatMetadata(
                            chatId = chatId,
                            title = chat.title,
                            timestamp = System.currentTimeMillis(),
                            inputTokens = chat.inputTokens,
                            outputTokens = chat.outputTokens,
                            currentWindowSize = chat.currentWindowSize
                        )
                    }
                }
            } catch (e: Exception) {
                throw e
            }
        }
    }

    /**
     *
     * ```
     * @Query("DELETE FROM messages WHERE chatId = :chatId AND timestamp >= :timestamp")
     * suspend fun deleteMessagesFrom(chatId: String, timestamp: Long)
     * ```
     */
    suspend fun deleteMessagesFrom(chatId: String, timestamp: Long) {
        chatMutex(chatId).withLock {
            try {
                AppLogger.d(TAG, "currentlyfromdatabasedeletemessage. ChatId: $chatId, Timestamp >=: $timestamp")
                messageDao.deleteMessagesFrom(chatId, timestamp)
                AppLogger.d(TAG, "backmessagefromdatabasedeletesuccess.")
                chatDao.getChatById(chatId)?.let { chat ->
                    chatDao.updateChatMetadata(
                        chatId = chatId,
                        title = chat.title,
                        timestamp = System.currentTimeMillis(),
                        inputTokens = chat.inputTokens,
                        outputTokens = chat.outputTokens,
                        currentWindowSize = chat.currentWindowSize
                    )
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "from $timestamp startforchat $chatId deletemessagefailed", e)
                throw e
            }
        }
    }

    /**
     *
     * ```
     * @Query("DELETE FROM messages WHERE chatId = :chatId")
     * suspend fun deleteAllMessagesForChat(chatId: String)
     * ```
     */
    suspend fun clearChatMessages(chatId: String) {
        chatMutex(chatId).withLock {
            try {
                messageDao.deleteAllMessagesForChat(chatId)
                chatDao.getChatById(chatId)?.let { chat ->
                    chatDao.updateChatMetadata(
                        chatId = chatId,
                        title = chat.title,
                        timestamp = System.currentTimeMillis(),
                        inputTokens = 0,
                        outputTokens = 0,
                        currentWindowSize = 0
                    )
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "forchat $chatId clearmessagefailed", e)
                throw e
            }
        }
    }

    suspend fun clearAllChatMessages() {
        chatMutex("all").withLock {
            try {
                messageDao.deleteAllMessagesForChat(candidateAllPrefix())
            } catch (e: Exception) {
                AppLogger.e(TAG, "clear all chat messages failed", e)
                throw e
            }
        }
    }

    private fun candidateAllPrefix(): String = "__all__"

    private suspend fun deleteMessagesByRole(characterCardName: String) {
        chatMutex("all").withLock {
            try {
                messageDao.deleteMessagesByRole(characterCardName)
            } catch (e: Exception) {
                AppLogger.e(TAG, "delete role chat messages failed", e)
                throw e
            }
        }
    }

    suspend fun updateChatTitle(chatId: String, title: String) {
        chatMutex(chatId).withLock {
            try {
                chatDao.updateChatTitle(chatId, title)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to update chat title for chat $chatId", e)
                throw e
            }
        }
    }

    suspend fun updateChatCharacterCardName(chatId: String, characterCardName: String?) {
        chatMutex(chatId).withLock {
            try {
                chatDao.updateChatCharacterCardName(chatId, characterCardName)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to update chat character card for chat $chatId", e)
                throw e
            }
        }
    }

    suspend fun updateChatTokenCounts(
        chatId: String,
        inputTokens: Int,
        outputTokens: Int,
        currentWindowSize: Int
    ) {
        chatMutex(chatId).withLock {
            try {
                val chat = chatDao.getChatById(chatId)
                if (chat != null) {
                    chatDao.updateChatMetadata(
                        chatId = chatId,
                        title = chat.title,
                        timestamp = System.currentTimeMillis(),
                        inputTokens = inputTokens,
                        outputTokens = outputTokens,
                        currentWindowSize = currentWindowSize
                    )
                }
            } catch (e: Exception) {
                throw e
            }
        }
    }

    // settingscurrentchatID
    suspend fun setCurrentChatId(chatId: String) {
        context.currentChatIdDataStore.edit { preferences ->
            preferences[PreferencesKeys.CURRENT_CHAT_ID] = chatId
        }
    }

    // deletechathistory
    suspend fun deleteChatHistory(chatId: String): Boolean {
        chatMutex(chatId).withLock {
            try {
                val chat = chatDao.getChatById(chatId)
                if (chat?.locked == true) {
                    AppLogger.w(TAG, "Chat $chatId is locked; skip deletion")
                    return false
                }
                if (chat == null) {
                    return false
                }
                chatDao.deleteChat(chatId)

                val currentChatId = currentChatIdFlow.first()
                if (currentChatId == chatId) {
                    context.currentChatIdDataStore.edit { preferences ->
                        preferences.remove(PreferencesKeys.CURRENT_CHAT_ID)
                    }
                }
                return true
            } catch (e: Exception) {
                throw e
            }
        }
    }

    // createnewchat
    suspend fun createNewChat(
        group: String? = null,
        inheritGroupFromChatId: String? = null,
        characterCardName: String? = null,
        setAsCurrentChat: Boolean = true
    ): ChatHistory {
        val dateTime = LocalDateTime.now()
        val formattedTime =
            "${dateTime.hour}:${
                dateTime.minute.toString().padStart(2, '0')
            }:${dateTime.second.toString().padStart(2, '0')}"

        val localizedContext = LocaleUtils.getLocalizedContext(context)

        val finalGroup = when {
            group != null -> group
            inheritGroupFromChatId != null -> {
                chatDao.getChatById(inheritGroupFromChatId)?.group
            }
            else -> null
        }

        val newHistory =
            ChatHistory(
                title = "${localizedContext.getString(R.string.new_conversation)} $formattedTime",
                messages = listOf<ChatMessage>(),
                inputTokens = 0,
                outputTokens = 0,
                group = finalGroup,
                characterCardName = characterCardName // usingrolename，iffornullnot
            )

        // savenewchat
        val chatEntity = ChatEntity.fromChatHistory(newHistory)
        chatDao.insertChat(chatEntity)

        if (setAsCurrentChat) {
            setCurrentChatId(newHistory.id)
        }

        return newHistory
    }

    suspend fun updateChatWorkspace(chatId: String, workspace: String?, workspaceEnv: String?) {
        chatMutex(chatId).withLock {
            try {
                chatDao.updateChatWorkspace(chatId, workspace, workspaceEnv)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to update chat workspace for chat $chatId", e)
                throw e
            }
        }
    }

    suspend fun updateChatGroup(chatId: String, group: String?) {
        chatMutex(chatId).withLock {
            try {
                chatDao.updateChatGroup(chatId, group)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to update chat group for chat $chatId", e)
                throw e
            }
        }
    }

    suspend fun getChatTitle(chatId: String): String? {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            try {
                chatDao.getChatById(chatId)?.title
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to get chat title for chat $chatId", e)
                null
            }
        }
    }

    suspend fun loadChatMessages(chatId: String): List<ChatMessage> {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            try {
                val messages = messageDao.getMessagesForChat(chatId)
                messages.map { it.toChatMessage() }
            } catch (e: Exception) {
                AppLogger.e(TAG, "chatmessagefailed", e)
                emptyList()
            }
        }
    }

    suspend fun loadChatMessages(
        chatId: String,
        order: String? = null,
        limit: Int? = null
    ): List<ChatMessage> {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            try {
                val normalizedOrder = order?.trim()?.lowercase()
                val effectiveLimit = limit?.coerceAtLeast(1)

                val messages = when (normalizedOrder) {
                    "desc" -> {
                        if (effectiveLimit != null) {
                            messageDao.getMessagesForChatDesc(chatId, effectiveLimit)
                        } else {
                            messageDao.getMessagesForChat(chatId).asReversed()
                        }
                    }

                    else -> {
                        if (effectiveLimit != null) {
                            messageDao.getMessagesForChatAsc(chatId, effectiveLimit)
                        } else {
                            messageDao.getMessagesForChat(chatId)
                        }
                    }
                }

                messages.map { it.toChatMessage() }
            } catch (e: Exception) {
                AppLogger.e(TAG, "chatmessagefailed", e)
                emptyList()
            }
        }
    }

    suspend fun searchChatIdsByContent(query: String): Set<String> {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            try {
                if (query.isBlank()) {
                    return@withContext emptySet()
                }
                val escapedQuery =
                    query
                        .trim()
                        .replace("\\", "\\\\")
                        .replace("%", "\\%")
                        .replace("_", "\\_")

                val chatIds = messageDao.searchChatIdsByContent(escapedQuery)
                chatIds.toSet()
            } catch (e: Exception) {
                AppLogger.e(TAG, "chatcontentfailed: $query", e)
                emptySet()
            }
        }
    }

    /**
     * createchatbranch
     */
    suspend fun createBranch(
        parentChatId: String,
        upToMessageTimestamp: Long? = null
    ): ChatHistory {
        return globalMutex.withLock {
            try {
                val parentChat = chatDao.getChatById(parentChatId)
                    ?: throw IllegalArgumentException(context.getString(R.string.chat_history_parent_not_exist, parentChatId))

                val parentMessages = messageDao.getMessagesForChat(parentChatId)
                    .map { it.toChatMessage() }
                    .sortedBy { it.timestamp }

                val messagesToCopy = if (upToMessageTimestamp != null) {
                    parentMessages.filter { it.timestamp <= upToMessageTimestamp }
                } else {
                    parentMessages
                }

                // createnewchat
                val branchHistory = ChatHistory(
                    title = parentChat.title,
                    messages = messagesToCopy,
                    inputTokens = parentChat.inputTokens, // chattoken
                    outputTokens = parentChat.outputTokens, // chattoken
                    currentWindowSize = parentChat.currentWindowSize, // chatlargesmall
                    group = parentChat.group,
                    workspace = parentChat.workspace,
                    parentChatId = parentChatId,
                    characterCardName = parentChat.characterCardName // branchchatrole
                )

                // savebranchchat
                val branchEntity = ChatEntity.fromChatHistory(branchHistory)
                chatDao.insertChat(branchEntity)

                // copymessage
                val messageEntities = messagesToCopy.mapIndexed { index, message ->
                    MessageEntity.fromChatMessage(branchEntity.id, message, index)
                }
                messageDao.insertMessages(messageEntities)

                setCurrentChatId(branchHistory.id)

                AppLogger.d(
                    TAG,
                    "createbranchchat: ${branchHistory.id}, chat: $parentChatId, message: ${messagesToCopy.size}"
                )
                branchHistory
            } catch (e: Exception) {
                AppLogger.e(TAG, "createbranchchatfailed", e)
                throw e
            }
        }
    }

    /**
     * @return branchchatlist
     */
    suspend fun getBranches(parentChatId: String): List<ChatHistory> {
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            try {
                val branchEntities = chatDao.getBranchesByParentId(parentChatId)
                branchEntities.map { entity ->
                    val createdAt = Instant.ofEpochMilli(entity.createdAt)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDateTime()
                    val updatedAt = Instant.ofEpochMilli(entity.updatedAt)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDateTime()

                    ChatHistory(
                        id = entity.id,
                        title = entity.title,
                        messages = emptyList(), // notmessagewithhighcan
                        createdAt = createdAt,
                        updatedAt = updatedAt,
                        inputTokens = entity.inputTokens,
                        outputTokens = entity.outputTokens,
                        currentWindowSize = entity.currentWindowSize,
                        group = entity.group,
                        displayOrder = entity.displayOrder,
                        workspace = entity.workspace,
                        parentChatId = entity.parentChatId,
                        characterCardName = entity.characterCardName,
                        locked = entity.locked
                    )
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "getbranchchatfailed: $parentChatId", e)
                emptyList()
            }
        }
    }

    /**
     * @return branchchatFlow
     */
    fun getBranchesFlow(parentChatId: String): Flow<List<ChatHistory>> {
        return chatDao.getBranchesByParentIdFlow(parentChatId).map { branchEntities ->
            branchEntities.map { entity ->
                val createdAt = Instant.ofEpochMilli(entity.createdAt)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDateTime()
                val updatedAt = Instant.ofEpochMilli(entity.updatedAt)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDateTime()

                ChatHistory(
                    id = entity.id,
                    title = entity.title,
                    messages = emptyList(), // notmessagewithhighcan
                    createdAt = createdAt,
                    updatedAt = updatedAt,
                    inputTokens = entity.inputTokens,
                    outputTokens = entity.outputTokens,
                    currentWindowSize = entity.currentWindowSize,
                    group = entity.group,
                    displayOrder = entity.displayOrder,
                    workspace = entity.workspace,
                    parentChatId = entity.parentChatId,
                    characterCardName = entity.characterCardName,
                    locked = entity.locked
                )
            }
        }
    }

    /**
     */
    suspend fun exportChatHistoriesToDownloads(): String? =
        exportChatHistoriesToDownloads(ExportFormat.JSON)

    /**
     * @param format exportformat
     */
    suspend fun exportChatHistoriesToDownloads(format: ExportFormat): String? =
        withContext(Dispatchers.IO) {
            try {
                val chatHistoriesBasic = chatHistoriesFlow.first()

                val completeHistories = mutableListOf<ChatHistory>()
                for (chatHistory in chatHistoriesBasic) {
                    val messages = loadChatMessages(chatHistory.id)
                    val completeHistory = chatHistory.copy(messages = messages)
                    completeHistories.add(completeHistory)
                }

                val exportDir = OperitBackupDirs.chatDir()

                val dateFormat = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault())
                val timestamp = dateFormat.format(Date())

                val exportFile = when (format) {
                    ExportFormat.MARKDOWN -> {
                        val zipFile = File(exportDir, "chat_backup_$timestamp.zip")
                        val usedNames = HashSet<String>()
                        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
                            for (history in completeHistories) {
                                val content = MarkdownExporter.exportSingle(context, history)
                                var safeTitle = history.title.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                                if (safeTitle.length > 50) {
                                    safeTitle = safeTitle.substring(0, 50)
                                }
                                safeTitle = safeTitle.trim()
                                
                                var baseName = "$safeTitle.md"
                                var counter = 1
                                while (usedNames.contains(baseName)) {
                                    baseName = "$safeTitle ($counter).md"
                                    counter++
                                }
                                usedNames.add(baseName)

                                zos.putNextEntry(ZipEntry(baseName))
                                zos.write(content.toByteArray())
                                zos.closeEntry()
                            }
                        }
                        zipFile
                    }

                    ExportFormat.JSON -> {
                        val file = File(exportDir, "chat_backup_$timestamp.json")
                        val json = Json {
                            prettyPrint = true
                            encodeDefaults = true
                        }
                        file.writeText(json.encodeToString(completeHistories))
                        file
                    }

                    ExportFormat.HTML -> {
                        val file = File(exportDir, "chat_backup_$timestamp.html")
                        file.writeText(HtmlExporter.exportMultiple(context, completeHistories))
                        file
                    }

                    ExportFormat.TXT -> {
                        val file = File(exportDir, "chat_backup_$timestamp.txt")
                        file.writeText(TextExporter.exportMultiple(context, completeHistories))
                        file
                    }

                    ExportFormat.CSV -> {
                        val file = File(exportDir, "chat_backup_$timestamp.json")
                        val json = Json {
                            prettyPrint = true
                            encodeDefaults = true
                        }
                        file.writeText(json.encodeToString(completeHistories))
                        file
                    }
                }

                exportFile.absolutePath
            } catch (e: Exception) {
                AppLogger.e(TAG, "exportchatfailed", e)
                null
            }
        }
    /**
     * @param uri backupfileURI
     */
    suspend fun importChatHistoriesFromUri(uri: Uri, format: ChatFormat): ChatImportResult =
        withContext(Dispatchers.IO) {
            try {
                val chatHistories = mutableListOf<ChatHistory>()
                var isZipProcessed = false

                if (format == ChatFormat.MARKDOWN) {
                    try {
                        context.contentResolver.openInputStream(uri)?.use { fis ->
                            ZipInputStream(fis).use { zipStream ->
                                var entry = zipStream.nextEntry
                                if (entry != null) {
                                    do {
                                        if (!entry.isDirectory && entry.name.lowercase().endsWith(".md")) {
                                            val buffer = ByteArrayOutputStream()
                                            val data = ByteArray(4096)
                                            var count: Int
                                            while (zipStream.read(data).also { count = it } != -1) {
                                                buffer.write(data, 0, count)
                                            }
                                            val content = buffer.toString("UTF-8")
                                            if (content.isNotBlank()) {
                                                chatHistories.addAll(convertToOperitFormat(content, ChatFormat.MARKDOWN))
                                            }
                                        }
                                        zipStream.closeEntry()
                                        entry = zipStream.nextEntry
                                    } while (entry != null)
                                    isZipProcessed = true
                                }
                            }
                        }
                    } catch (e: Exception) {
                        AppLogger.w(TAG, "parse Zip failed，willfornormalfile: ${e.message}")
                    }
                }

                if (!isZipProcessed) {
                    val inputStream = context.contentResolver.openInputStream(uri)
                        ?: return@withContext ChatImportResult(0, 0, 0)
                    val content = inputStream.bufferedReader().use { it.readText() }

                    if (content.isBlank()) {
                        throw Exception(context.getString(R.string.chat_history_imported_file_empty))
                    }

                    AppLogger.d(TAG, "usingformatimport: $format")
                    
                    chatHistories.addAll(convertToOperitFormat(content, format))
                }

                if (chatHistories.isEmpty()) {
                    return@withContext ChatImportResult(0, 0, 0)
                }

                val existingIds = chatHistoriesFlow.first().map { it.id }.toSet()

                var newCount = 0
                var updatedCount = 0
                var skippedCount = 0

                for (chatHistory in chatHistories) {
                    if (chatHistory.messages.isEmpty()) {
                        skippedCount++
                        continue
                    }

                    if (existingIds.contains(chatHistory.id)) {
                        updatedCount++
                    } else {
                        newCount++
                    }

                    saveChatHistory(chatHistory)
                }

                AppLogger.d(TAG, "importdone: new=$newCount, update=$updatedCount, skip=$skippedCount")
                ChatImportResult(newCount, updatedCount, skippedCount)
            } catch (e: Exception) {
                AppLogger.e(TAG, "importchatfailed", e)
                throw e
            }
        }
    
    /**
     */
    private fun convertToOperitFormat(content: String, format: ChatFormat): List<ChatHistory> {
        return try {
            when (format) {
                ChatFormat.OPERIT -> {
                    val json = Json {
                        ignoreUnknownKeys = true
                        isLenient = true
                        encodeDefaults = true
                    }
                    try {
                        json.decodeFromString<List<ChatHistory>>(content)
                    } catch (e: Exception) {
                        val gson = GsonBuilder()
                            .setDateFormat("yyyy-MM-dd'T'HH:mm:ss")
                            .create()
                        val type = object : TypeToken<List<ChatHistory>>() {}.type
                        gson.fromJson<List<ChatHistory>>(content, type)
                    }
                }
                
                ChatFormat.CHATGPT -> {
                    AppLogger.d(TAG, "using ChatGPT convert")
                    ChatGPTConverter().convert(content)
                }
                
                ChatFormat.CHATBOX -> {
                    AppLogger.d(TAG, "using ChatBox convert")
                    ChatBoxConverter(context).convert(content)
                }
                
                ChatFormat.MARKDOWN -> {
                    AppLogger.d(TAG, "using Markdown convert")
                    MarkdownConverter(context).convert(content)
                }
                
                ChatFormat.GENERIC_JSON -> {
                    AppLogger.d(TAG, "usinguniversal JSON convert")
                    GenericJsonConverter().convert(content)
                }
                
                ChatFormat.CLAUDE -> {
                    AppLogger.d(TAG, "Claude formattimetouniversal JSON convert")
                    GenericJsonConverter().convert(content)
                }
                
                else -> {
                    throw ConversionException(context.getString(R.string.chat_history_unsupported_format, format))
                }
            }
        } catch (e: ConversionException) {
            throw Exception(context.getString(R.string.chat_history_convert_format_failed, e.message ?: ""), e)
        } catch (e: Exception) {
            throw Exception(context.getString(R.string.chat_history_parse_backup_failed, e.message ?: ""), e)
        }
    }

    /**
     */
    suspend fun clearCharacterCardBinding(characterCardName: String) {
        try {
            withContext(Dispatchers.IO) {
                chatDao.clearCharacterCardBinding(characterCardName)
                AppLogger.d(TAG, "alreadycleanuprole '$characterCardName' chat")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "cleanuprolefailed: $characterCardName", e)
        }
    }

    /**
     */
    suspend fun reassignChatsToCharacterCard(
            sourceCharacterCardName: String?,
            targetCharacterCardName: String
    ): Int {
        return withContext(Dispatchers.IO) {
            try {
                val updated = if (sourceCharacterCardName == null) {
                    chatDao.assignCharacterCardToUnbound(targetCharacterCardName)
                } else {
                    chatDao.renameCharacterCardBinding(sourceCharacterCardName, targetCharacterCardName)
                }
                AppLogger.d(
                        TAG,
                        "rolechatassign: ${sourceCharacterCardName ?: "not"} -> $targetCharacterCardName, update $updated item"
                )
                updated
            } catch (e: Exception) {
                AppLogger.e(
                        TAG,
                        "rolefailed: ${sourceCharacterCardName ?: "not"} -> $targetCharacterCardName",
                        e
                )
                throw e
            }
        }
    }

    /**
     */
    suspend fun assignCharacterCardToChats(
        chatIds: List<String>,
        targetCharacterCardName: String?
    ): Int {
        if (chatIds.isEmpty()) {
            return 0
        }
        return withContext(Dispatchers.IO) {
            try {
                chatDao.updateCharacterCardForChats(chatIds, targetCharacterCardName)
            } catch (e: Exception) {
                AppLogger.e(TAG, "updatechatrolefailed: $targetCharacterCardName, chatIds=$chatIds", e)
                throw e
            }
        }
    }

    /**
     */
    suspend fun assignGroupToChats(
        chatIds: List<String>,
        groupName: String?
    ): Int {
        if (chatIds.isEmpty()) {
            return 0
        }
        return withContext(Dispatchers.IO) {
            try {
                chatDao.updateGroupForChats(chatIds, groupName)
            } catch (e: Exception) {
                AppLogger.e(TAG, "updatechatfailed: $groupName, chatIds=$chatIds", e)
                throw e
            }
        }
    }

    /**
     */
    suspend fun renameCharacterCardInChats(oldName: String, newName: String): Int {
        return withContext(Dispatchers.IO) {
            try {
                chatDao.renameCharacterCardBinding(oldName, newName)
            } catch (e: Exception) {
                AppLogger.e(TAG, "chatrolefailed: $oldName -> $newName", e)
                throw e
            }
        }
    }

    /**
     */
    suspend fun renameRoleNameInMessages(oldName: String, newName: String): Int {
        return withContext(Dispatchers.IO) {
            try {
                messageDao.renameRoleName(oldName, newName)
            } catch (e: Exception) {
                AppLogger.e(TAG, "messagemediumrolefailed: $oldName -> $newName", e)
                throw e
            }
        }
    }
}

data class ChatImportResult(
    val new: Int,
    val updated: Int,
    val skipped: Int
) {
    val total: Int
        get() = new + updated
}
