package com.twent.data.converter

import kotlinx.serialization.json.*

/**
 */
object ChatFormatDetector {
    
    /**
     * @param content filecontentstring
     */
    fun detectFormat(content: String): ChatFormat {
        if (content.isBlank()) {
            return ChatFormat.UNKNOWN
        }
        
        val trimmedContent = content.trim()
        
        if (isMarkdownFormat(trimmedContent)) {
            return ChatFormat.MARKDOWN
        }
        
        if (isCsvFormat(trimmedContent)) {
            return ChatFormat.CSV
        }
        
        if (trimmedContent.startsWith("{") || trimmedContent.startsWith("[")) {
            return detectJsonFormat(trimmedContent)
        }
        
        return ChatFormat.PLAIN_TEXT
    }
    
    /**
     */
    private fun detectJsonFormat(content: String): ChatFormat {
        return try {
            val json = Json { ignoreUnknownKeys = true }
            val element = json.parseToJsonElement(content)
            
            when {
                element is JsonArray -> {
                    if (element.isEmpty()) {
                        return ChatFormat.GENERIC_JSON
                    }
                    
                    val firstItem = element.first()
                    if (firstItem is JsonObject) {
                        detectJsonObjectFormat(firstItem)
                    } else {
                        ChatFormat.GENERIC_JSON
                    }
                }
                element is JsonObject -> {
                    detectJsonObjectFormat(element)
                }
                else -> ChatFormat.UNKNOWN
            }
        } catch (e: Exception) {
            ChatFormat.UNKNOWN
        }
    }
    
    /**
     */
    private fun detectJsonObjectFormat(obj: JsonObject): ChatFormat {
        val keys = obj.keys
        
        if (keys.contains("mapping") && keys.contains("current_node")) {
            return ChatFormat.CHATGPT
        }
        
        if (keys.contains("id") && keys.contains("title") && 
            keys.contains("messages") && keys.contains("createdAt")) {
            return ChatFormat.OPERIT
        }
        
        if (keys.contains("uuid") || keys.contains("chat_messages")) {
            return ChatFormat.CLAUDE
        }
        
        if (keys.contains("role") && keys.contains("content")) {
            return ChatFormat.GENERIC_JSON
        }
        
        if (keys.contains("messages")) {
            val messages = obj["messages"]
            if (messages is JsonArray && messages.isNotEmpty()) {
                val firstMsg = messages.first()
                if (firstMsg is JsonObject && 
                    firstMsg.containsKey("role") && 
                    firstMsg.containsKey("content")) {
                    return ChatFormat.GENERIC_JSON
                }
            }
        }
        
        return ChatFormat.GENERIC_JSON
    }
    
    /**
     */
    private fun isMarkdownFormat(content: String): Boolean {
        val lines = content.lines()
        
        val hasCommentMarkers = lines.any {
            val trimmed = it.trim()
            trimmed.startsWith("<!-- chat-info:") || trimmed.startsWith("<!-- msg:")
        }
        
        if (hasCommentMarkers) {
            return true
        }
        
        val hasMarkdownHeaders = lines.any { 
            it.trim().startsWith("#") 
        }
        
        val hasDialogueMarkers = lines.any { line ->
            val trimmed = line.trim()
            trimmed.matches(Regex("^##\\s*(User|Assistant|AI|System|Model|user|assistant|system|model)[:：]?\\s*$", RegexOption.IGNORE_CASE))
        }
        
        return hasMarkdownHeaders && hasDialogueMarkers
    }
    
    /**
     */
    private fun isCsvFormat(content: String): Boolean {
        val lines = content.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return false
        
        val firstLine = lines.first().lowercase()
        val hasCsvHeaders = firstLine.contains("timestamp") || 
                           firstLine.contains("role") || 
                           firstLine.contains("content") ||
                           firstLine.contains("sender")
        
        val hasCommaSeparators = lines.count { it.contains(",") } > lines.size / 2
        
        return hasCsvHeaders && hasCommaSeparators
    }
    
    /**
     */
    fun detectFormatByExtension(fileName: String): ChatFormat? {
        return when (fileName.substringAfterLast('.').lowercase()) {
            "json" -> null // JSON needwantintostepcontent
            "md", "markdown" -> ChatFormat.MARKDOWN
            "csv" -> ChatFormat.CSV
            "txt" -> ChatFormat.PLAIN_TEXT
            "html", "htm" -> ChatFormat.UNKNOWN // HTML notsupportimport
            else -> null
        }
    }
}
