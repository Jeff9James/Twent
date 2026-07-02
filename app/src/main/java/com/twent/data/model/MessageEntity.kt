package com.twent.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
        tableName = "messages",
        foreignKeys =
                [
                        ForeignKey(
                                entity = ChatEntity::class,
                                parentColumns = ["id"],
                                childColumns = ["chatId"],
                                onDelete = ForeignKey.CASCADE
                        )],
        indices = [Index("chatId")]
)
data class MessageEntity(
        @PrimaryKey(autoGenerate = true) val messageId: Long = 0,
        val chatId: String,
        val sender: String,
        val content: String,
        val timestamp: Long = System.currentTimeMillis(),
        val orderIndex: Int, // message
        val roleName: String = "", // rolefield
        val provider: String = "", // 
        val modelName: String = "" // modelname
) {
    fun toChatMessage(): ChatMessage {
        return ChatMessage(
            sender = sender, 
            content = content, 
            timestamp = timestamp,
            roleName = roleName,
            provider = provider,
            modelName = modelName
        )
    }

    companion object {
        /** fromChatMessagecreateMessageEntity */
        fun fromChatMessage(chatId: String, message: ChatMessage, orderIndex: Int): MessageEntity {
            return MessageEntity(
                    chatId = chatId,
                    sender = message.sender,
                    content = message.content,
                    timestamp = message.timestamp,
                    orderIndex = orderIndex,
                    roleName = message.roleName,
                    provider = message.provider,
                    modelName = message.modelName
            )
        }
    }
}
