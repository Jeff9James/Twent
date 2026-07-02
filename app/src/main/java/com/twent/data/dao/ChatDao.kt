package com.twent.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.twent.data.model.ChatEntity
import com.twent.data.model.CharacterCardChatStats
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Query("SELECT * FROM chats ORDER BY displayOrder ASC")
    fun getAllChats(): Flow<List<ChatEntity>>

    @Query("SELECT COUNT(*) FROM chats")
    suspend fun getTotalChatCount(): Int

    @Query("SELECT * FROM chats ORDER BY displayOrder ASC")
    suspend fun getAllChatsDirectly(): List<ChatEntity>

    @Query("SELECT * FROM chats WHERE id = :chatId")
    suspend fun getChatById(chatId: String): ChatEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertChat(chat: ChatEntity)

    /** deletechat */
    @Query("DELETE FROM chats WHERE id = :chatId") suspend fun deleteChat(chatId: String)

    @Query(
            "UPDATE chats SET updatedAt = :timestamp, title = :title, inputTokens = :inputTokens, outputTokens = :outputTokens, currentWindowSize = :currentWindowSize WHERE id = :chatId"
    )
    suspend fun updateChatMetadata(
            chatId: String,
            title: String,
            timestamp: Long,
            inputTokens: Int,
            outputTokens: Int,
            currentWindowSize: Int
    )

    /** updatechattitle */
    @Query("UPDATE chats SET title = :title, updatedAt = :timestamp WHERE id = :chatId")
    suspend fun updateChatTitle(chatId: String, title: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE chats SET `workspace` = :workspace, `workspaceEnv` = :workspaceEnv, updatedAt = :timestamp WHERE id = :chatId")
    suspend fun updateChatWorkspace(chatId: String, workspace: String?, workspaceEnv: String?, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE chats SET `group` = :group, updatedAt = :timestamp WHERE id = :chatId")
    suspend fun updateChatGroup(chatId: String, group: String?, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE chats SET characterCardName = :characterCardName, updatedAt = :timestamp WHERE id = :chatId")
    suspend fun updateChatCharacterCardName(chatId: String, characterCardName: String?, timestamp: Long = System.currentTimeMillis())

    /** updatechatlockstate */
    @Query("UPDATE chats SET locked = :locked, updatedAt = :timestamp WHERE id = :chatId")
    suspend fun updateChatLocked(chatId: String, locked: Boolean, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE chats SET displayOrder = :displayOrder, `group` = :group, updatedAt = :timestamp WHERE id = :chatId")
    suspend fun updateChatOrderAndGroup(chatId: String, displayOrder: Long, group: String?, timestamp: Long = System.currentTimeMillis())

    @Update
    suspend fun updateChats(chats: List<ChatEntity>)

    @Query("UPDATE chats SET `group` = :newName WHERE `group` = :oldName")
    suspend fun updateGroupName(oldName: String, newName: String)
    
    @Query("UPDATE chats SET `group` = :newName WHERE `group` = :oldName AND characterCardName = :characterCardName")
    suspend fun updateGroupNameForCharacter(oldName: String, newName: String, characterCardName: String)

    @Query("DELETE FROM chats WHERE `group` = :groupName AND locked = 0")
    suspend fun deleteChatsInGroup(groupName: String)
    
    @Query("DELETE FROM chats WHERE `group` = :groupName AND characterCardName = :characterCardName AND locked = 0")
    suspend fun deleteChatsInGroupForCharacter(groupName: String, characterCardName: String)

    @Query("UPDATE chats SET `group` = NULL, updatedAt = :timestamp WHERE `group` = :groupName")
    suspend fun removeGroupFromChats(groupName: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE chats SET `group` = NULL, updatedAt = :timestamp WHERE `group` = :groupName AND locked = 1")
    suspend fun removeGroupFromLockedChats(groupName: String, timestamp: Long = System.currentTimeMillis())
    
    @Query("UPDATE chats SET `group` = NULL, updatedAt = :timestamp WHERE `group` = :groupName AND characterCardName = :characterCardName")
    suspend fun removeGroupFromChatsForCharacter(groupName: String, characterCardName: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE chats SET `group` = NULL, updatedAt = :timestamp WHERE `group` = :groupName AND characterCardName = :characterCardName AND locked = 1")
    suspend fun removeGroupFromLockedChatsForCharacter(groupName: String, characterCardName: String, timestamp: Long = System.currentTimeMillis())

    @Query("SELECT * FROM chats WHERE parentChatId = :parentChatId ORDER BY displayOrder ASC")
    suspend fun getBranchesByParentId(parentChatId: String): List<ChatEntity>

    @Query("SELECT * FROM chats WHERE parentChatId = :parentChatId ORDER BY displayOrder ASC")
    fun getBranchesByParentIdFlow(parentChatId: String): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats WHERE parentChatId IS NULL ORDER BY displayOrder ASC")
    suspend fun getMainChats(): List<ChatEntity>

    @Query("SELECT * FROM chats WHERE parentChatId IS NULL ORDER BY displayOrder ASC")
    fun getMainChatsFlow(): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats WHERE characterCardName = :characterCardName ORDER BY displayOrder ASC")
    fun getChatsByCharacterCard(characterCardName: String): Flow<List<ChatEntity>>

    @Query("SELECT * FROM chats WHERE characterCardName = :characterCardName OR characterCardName IS NULL ORDER BY displayOrder ASC")
    fun getChatsByCharacterCardOrNull(characterCardName: String): Flow<List<ChatEntity>>

    @Query("UPDATE chats SET characterCardName = NULL, updatedAt = :timestamp WHERE characterCardName = :characterCardName")
    suspend fun clearCharacterCardBinding(characterCardName: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE chats SET characterCardName = :newName, updatedAt = :timestamp WHERE characterCardName = :oldName")
    suspend fun renameCharacterCardBinding(
            oldName: String,
            newName: String,
            timestamp: Long = System.currentTimeMillis()
    ): Int

    @Query("UPDATE chats SET characterCardName = :newName, updatedAt = :timestamp WHERE characterCardName IS NULL")
    suspend fun assignCharacterCardToUnbound(
            newName: String,
            timestamp: Long = System.currentTimeMillis()
    ): Int

    @Query("UPDATE chats SET characterCardName = :newName, updatedAt = :timestamp WHERE id IN (:chatIds)")
    suspend fun updateCharacterCardForChats(
        chatIds: List<String>,
        newName: String?,
        timestamp: Long = System.currentTimeMillis()
    ): Int

    @Query("UPDATE chats SET `group` = :groupName, updatedAt = :timestamp WHERE id IN (:chatIds)")
    suspend fun updateGroupForChats(
        chatIds: List<String>,
        groupName: String?,
        timestamp: Long = System.currentTimeMillis()
    ): Int

    @Query(
        """
        SELECT 
            c.characterCardName AS characterCardName,
            COUNT(c.id) AS chatCount,
            IFNULL(SUM(mc.messageCount), 0) AS messageCount
        FROM chats c
        LEFT JOIN (
            SELECT chatId, COUNT(*) AS messageCount
            FROM messages
            GROUP BY chatId
        ) mc ON c.id = mc.chatId
        GROUP BY c.characterCardName
        """
    )
    fun getCharacterCardChatStats(): Flow<List<CharacterCardChatStats>>
}
