package com.twent.data.converter

import com.twent.data.model.ChatHistory
import com.twent.data.model.ChatMessage
import com.twent.R
import com.twent.core.application.OperitApplication
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.time.LocalDateTime
import java.util.UUID

/**
 */
class GenericJsonConverter : ChatFormatConverter {
    
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
    
    override fun convert(content: String): List<ChatHistory> {
        return try {
            val element = json.parseToJsonElement(content)
            
            when (element) {
                is JsonArray -> parseArrayFormat(element)
                is JsonObject -> parseObjectFormat(element)
                else -> throw ConversionException(OperitApplication.instance.getString(R.string.generic_json_unsupported_format))
            }
        } catch (e: Exception) {
            throw ConversionException(OperitApplication.instance.getString(R.string.generic_json_parse_failed, e.message ?: ""), e)
        }
    }
    
    override fun getSupportedFormat(): ChatFormat = ChatFormat.GENERIC_JSON
    
    /**
     * parsearrayformat
     */
    private fun parseArrayFormat(array: JsonArray): List<ChatHistory> {
        if (array.isEmpty()) {
            return emptyList()
        }
        
        val firstElement = array.first()
        
        return if (firstElement is JsonObject) {
            if (isConversationObject(firstElement)) {
                // chatarray
                array.mapNotNull { 
                    if (it is JsonObject) parseConversationObject(it) else null 
                }
            } else if (isMessageObject(firstElement)) {
                val baseTimestamp = System.currentTimeMillis()
                val messages = array.mapIndexedNotNull { index, element ->
                    if (element is JsonObject) parseMessageObject(element, baseTimestamp, index) else null 
                }
                if (messages.isNotEmpty()) {
                    listOf(ChatHistory(
                        id = UUID.randomUUID().toString(),
                        title = "Imported Conversation",
                        messages = messages,
                        createdAt = LocalDateTime.now(),
                        updatedAt = LocalDateTime.now(),
                        group = OperitApplication.instance.getString(R.string.generic_json_import_from)
                    ))
                } else {
                    emptyList()
                }
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }
    }
    
    /**
     * parseobjectformat
     */
    private fun parseObjectFormat(obj: JsonObject): List<ChatHistory> {
        if (obj.containsKey("conversations")) {
            val conversations = obj["conversations"]
            if (conversations is JsonArray) {
                return parseArrayFormat(conversations)
            }
        }
        
        val history = parseConversationObject(obj)
        return if (history != null) listOf(history) else emptyList()
    }
    
    /**
     */
    private fun isConversationObject(obj: JsonObject): Boolean {
        return obj.containsKey("messages") || 
               obj.containsKey("title") ||
               (obj.containsKey("role") && obj.containsKey("content"))
    }
    
    /**
     */
    private fun isMessageObject(obj: JsonObject): Boolean {
        return obj.containsKey("role") && obj.containsKey("content")
    }
    
    /**
     * parsechatobject
     */
    private fun parseConversationObject(obj: JsonObject): ChatHistory? {
        try {
            val baseTimestamp = System.currentTimeMillis()
            
            val messages = when {
                obj.containsKey("messages") -> {
                    val messagesElement = obj["messages"]
                    if (messagesElement is JsonArray) {
                        messagesElement.mapIndexedNotNull { index, element ->
                            if (element is JsonObject) parseMessageObject(element, baseTimestamp, index) else null 
                        }
                    } else {
                        emptyList()
                    }
                }
                obj.containsKey("role") && obj.containsKey("content") -> {
                    val msg = parseMessageObject(obj, baseTimestamp, 0)
                    if (msg != null) listOf(msg) else emptyList()
                }
                else -> emptyList()
            }
            
            if (messages.isEmpty()) {
                return null
            }
            
            val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: "Imported Conversation"
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: UUID.randomUUID().toString()
            
            return ChatHistory(
                id = id,
                title = title,
                messages = messages,
                createdAt = LocalDateTime.now(),
                updatedAt = LocalDateTime.now(),
                group = OperitApplication.instance.getString(R.string.generic_json_import_from)
            )
        } catch (e: Exception) {
            return null
        }
    }
    
    /**
     * parsemessageobject
     */
    private fun parseMessageObject(obj: JsonObject, baseTimestamp: Long, index: Int): ChatMessage? {
        try {
            val role = obj["role"]?.jsonPrimitive?.contentOrNull ?: return null
            val content = obj["content"]?.jsonPrimitive?.contentOrNull ?: return null
            
            if (content.isBlank()) return null
            
            val sender = normalizeRole(role)
            val timestamp = obj["timestamp"]?.jsonPrimitive?.longOrNull 
                ?: (baseTimestamp + (index * 100L))
            
            val modelName = obj["model"]?.jsonPrimitive?.contentOrNull
                ?: obj["modelName"]?.jsonPrimitive?.contentOrNull
                ?: "unknown"
            
            val provider = obj["provider"]?.jsonPrimitive?.contentOrNull ?: "imported"
            
            return ChatMessage(
                sender = sender,
                content = content,
                timestamp = timestamp,
                modelName = modelName,
                provider = provider
            )
        } catch (e: Exception) {
            return null
        }
    }
    
    /**
     */
    private fun normalizeRole(role: String): String {
        return when (role.lowercase()) {
            "user", "human", "user" -> "user"
            "assistant", "ai", "bot", "model", "assistant" -> "ai"
            "system", "system" -> "user" // systemmessageforusermessage
            else -> "user"
        }
    }
}
