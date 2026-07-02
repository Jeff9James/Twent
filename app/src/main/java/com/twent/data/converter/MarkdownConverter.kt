package com.twent.data.converter

import android.content.Context
import com.twent.R
import com.twent.data.model.ChatHistory
import com.twent.data.model.ChatMessage
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.UUID

/**
 */
class MarkdownConverter(private val context: Context) : ChatFormatConverter {
    
    private val dateFormatters = listOf(
        DateTimeFormatter.ISO_LOCAL_DATE_TIME,
        DateTimeFormatter.ISO_DATE_TIME,
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")
    )
    
    override fun convert(content: String): List<ChatHistory> {
        return try {
            val conversations = splitConversations(content)
            conversations.mapNotNull { parseConversation(it) }
        } catch (e: Exception) {
            throw ConversionException(context.getString(R.string.markdown_parse_failed, e.message ?: ""), e)
        }
    }
    
    override fun getSupportedFormat(): ChatFormat = ChatFormat.MARKDOWN
    
    /**
     */
    private fun splitConversations(content: String): List<String> {
        return listOf(content)
    }
    
    /**
     */
    private fun parseConversation(content: String): ChatHistory? {
        val lines = content.lines()
        val messages = mutableListOf<ChatMessage>()
        
        var title = "Imported from Markdown"
        var createdAt = LocalDateTime.now()
        var currentRole: String? = null
        var currentContent = StringBuilder()
        var currentModel: String = "markdown"
        var currentTimestamp: Long = System.currentTimeMillis()
        var messageIndex = 0
        
        var justStartedMessage = false
        
        var i = 0
        
        // format: <!-- chat-info: title=xxx, created=xxx -->
        
        if (lines.firstOrNull()?.trim() == "---") {
            i = 1
            val metadata = mutableMapOf<String, String>()
            while (i < lines.size && lines[i].trim() != "---") {
                val line = lines[i].trim()
                if (line.contains(":")) {
                    val (key, value) = line.split(":", limit = 2)
                    metadata[key.trim()] = value.trim()
                }
                i++
            }
            i++ // skipendend ---
            metadata["title"]?.let { title = it }
            metadata["created"]?.let { createdAt = parseDate(it) ?: createdAt }
        }
        
        val baseTimestamp = System.currentTimeMillis()
        
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            
            // check chat-info
            if (trimmed.startsWith("<!-- chat-info:")) {
                val props = parseSimpleProperties(trimmed, "chat-info")
                props["title"]?.let { title = it }
                props["created"]?.let { createdAt = parseDate(it) ?: createdAt }
                i++
                continue
            }
            
            // format: <!-- msg: user --> or <!-- msg: role=user, model=gpt-4 -->
            if (trimmed.startsWith("<!-- msg:")) {
                if (currentRole != null && currentContent.isNotEmpty()) {
                    messages.add(createMessage(
                        currentRole!!, 
                        currentContent.toString(),
                        currentTimestamp,
                        currentModel
                    ))
                    currentContent.clear()
                }
                
                val props = parseSimpleProperties(trimmed, "msg")
                
                var role = props["role"]
                if (role == null) {
                    for ((key, value) in props) {
                        
                        val potentialRole = parseRole(key)
                        if (potentialRole != null) {
                            role = potentialRole
                            break
                        }
                    }
                }
                
                currentRole = role ?: "user" // defaults to user
                currentModel = props["model"] ?: "markdown"
                
                val tsStr = props["timestamp"]
                currentTimestamp = tsStr?.toLongOrNull() ?: (baseTimestamp + messageIndex * 100L)
                
                messageIndex++
                justStartedMessage = true
                i++
                continue
            }
            
            if (justStartedMessage && trimmed.startsWith("## ")) {
                val roleText = trimmed.substring(3).trim()
                val parsedRole = parseRole(roleText)
                if (parsedRole != null || currentRole != null) {
                    justStartedMessage = false
                    i++
                    continue
                }
            }
            
            if (justStartedMessage && trimmed.isEmpty()) {
                i++
                continue
            }
            
            justStartedMessage = false
            
            if (currentRole != null) {
                currentContent.append(line).append("\n")
            }
            
            i++
        }
        
        if (currentRole != null && currentContent.isNotEmpty()) {
            messages.add(createMessage(
                currentRole!!, 
                currentContent.toString(),
                currentTimestamp,
                currentModel
            ))
        }
        
        if (messages.isEmpty()) {
            return null
        }
        
        return ChatHistory(
            id = UUID.randomUUID().toString(),
            title = title,
            messages = messages,
            createdAt = createdAt,
            updatedAt = LocalDateTime.now(),
            group = context.getString(R.string.markdown_import_from)
        )
    }
    
    /**
     * format: key=value, key2=value2, simpleFlag
     */
    private fun parseSimpleProperties(comment: String, prefix: String): Map<String, String> {
        val content = comment.trim()
            .removePrefix("<!-- $prefix:")
            .removeSuffix("-->")
            .trim()
            
        if (content.isEmpty()) return emptyMap()
        
        val result = mutableMapOf<String, String>()
        val parts = content.split(Regex("[,;]"))
        
        for (part in parts) {
            val trimmed = part.trim()
            if (trimmed.isEmpty()) continue
            
            if (trimmed.contains("=")) {
                val (key, value) = trimmed.split("=", limit = 2)
                result[key.trim()] = value.trim()
            } else {
                result[trimmed] = ""
            }
        }
        return result
    }
    
    /**
     */
    private fun parseRole(roleText: String): String? {
        val lower = roleText.lowercase().trim()

        val cleanText = lower.replace(Regex("[^a-z0-9\u4e00-\u9fa5]"), "")

        val userText = context.getString(R.string.message_role_user)
        val assistantText = context.getString(R.string.role_assistant)
        val systemText = context.getString(R.string.role_system)
        val modelText = context.getString(R.string.role_model)

        return when {
            cleanText == "user" || cleanText == userText -> "user"
            cleanText == "assistant" || cleanText == "ai" || cleanText == assistantText -> "ai"
            cleanText == "system" || cleanText == systemText -> "user" // systemmessagemapforuser
            cleanText == "model" || cleanText == modelText -> "ai"
            else -> null // noneidentifywhennotdefaults to user，yesback null
        }
    }
    
    /**
     * createmessageobject
     */
    private fun createMessage(role: String, content: String, timestamp: Long, model: String): ChatMessage {
        return ChatMessage(
            sender = role,
            content = content.trim(),
            timestamp = timestamp,
            provider = "Imported",
            modelName = model
        )
    }
    
    /**
     */
    private fun parseDate(dateStr: String): LocalDateTime? {
        for (formatter in dateFormatters) {
            try {
                return LocalDateTime.parse(dateStr, formatter)
            } catch (_: DateTimeParseException) {
                continue
            }
        }
        return null
    }
}
