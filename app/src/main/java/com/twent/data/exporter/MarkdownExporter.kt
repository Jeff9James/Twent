package com.twent.data.exporter

import android.content.Context
import com.twent.R
import com.twent.data.model.ChatHistory
import com.twent.data.model.ChatMessage
import java.time.format.DateTimeFormatter

/**
 */
object MarkdownExporter {
    
    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    
    /**
     */
    fun exportSingle(context: Context, chatHistory: ChatHistory): String {
        val sb = StringBuilder()

        // format: key=value, key=value
        val metaParts = mutableListOf<String>()
        metaParts.add("id=${chatHistory.id}")
        metaParts.add("title=${chatHistory.title}")
        metaParts.add("created=${chatHistory.createdAt.format(dateFormatter)}")
        metaParts.add("updated=${chatHistory.updatedAt.format(dateFormatter)}")
        if (chatHistory.group != null) {
            metaParts.add("group=${chatHistory.group}")
        }
        sb.appendLine("<!-- chat-info: ${metaParts.joinToString(", ")} -->")

        sb.appendLine("---")
        sb.appendLine("title: ${chatHistory.title}")
        sb.appendLine("created: ${chatHistory.createdAt.format(dateFormatter)}")
        sb.appendLine("updated: ${chatHistory.updatedAt.format(dateFormatter)}")
        if (chatHistory.group != null) {
            sb.appendLine("group: ${chatHistory.group}")
        }
        sb.appendLine("messages: ${chatHistory.messages.size}")
        sb.appendLine("---")
        sb.appendLine()

        // title
        sb.appendLine("# ${chatHistory.title}")
        sb.appendLine()

        sb.appendLine(context.getString(R.string.markdown_export_created_time, chatHistory.createdAt.format(dateFormatter)))
        sb.appendLine(context.getString(R.string.markdown_export_updated_time, chatHistory.updatedAt.format(dateFormatter)))
        if (chatHistory.group != null) {
            sb.appendLine(context.getString(R.string.markdown_export_group, chatHistory.group))
        }
        sb.appendLine()
        sb.appendLine("---")
        sb.appendLine()

        // messagecontent
        for (message in chatHistory.messages) {
            appendMessage(sb, message)
        }

        return sb.toString()
    }
    
    /**
     */
    fun exportMultiple(context: Context, chatHistories: List<ChatHistory>): String {
        val sb = StringBuilder()

        sb.appendLine(context.getString(R.string.markdown_export_title))
        sb.appendLine()
        sb.appendLine(context.getString(R.string.markdown_export_export_time, java.time.LocalDateTime.now().format(dateFormatter)))
        sb.appendLine(context.getString(R.string.markdown_export_conversation_count, chatHistories.size))
        sb.appendLine(context.getString(R.string.markdown_export_total_messages, chatHistories.sumOf { it.messages.size }))
        sb.appendLine()
        sb.appendLine("---")
        sb.appendLine()

        for ((index, chatHistory) in chatHistories.withIndex()) {
            if (index > 0) {
                sb.appendLine()
                sb.appendLine("---")
                sb.appendLine()
            }

            sb.append(exportSingle(context, chatHistory))
        }

        return sb.toString()
    }
    
    /**
     */
    private fun appendMessage(sb: StringBuilder, message: ChatMessage) {
        val msgParts = mutableListOf<String>()
        
        val role = if (message.sender == "user") "user" else "ai"
        msgParts.add(role) // simple: <!-- msg: user -->
        
        if (message.modelName.isNotEmpty() && message.modelName != "markdown") {
            msgParts.add("model=${message.modelName}")
        }
        
        msgParts.add("timestamp=${message.timestamp}")
        
        sb.appendLine("<!-- msg: ${msgParts.joinToString(", ")} -->")
        
        val roleIcon = if (message.sender == "user") "👤" else "🤖"
        val roleText = if (message.sender == "user") "User" else "Assistant"
        sb.appendLine("## $roleIcon $roleText")
        sb.appendLine()
        
        if (message.modelName.isNotEmpty() && message.modelName != "markdown" && message.modelName != "unknown") {
            sb.appendLine("*Model: ${message.modelName}*")
            sb.appendLine()
        }
        
        // messagecontent
        sb.appendLine(message.content)
        sb.appendLine()
    }
}
