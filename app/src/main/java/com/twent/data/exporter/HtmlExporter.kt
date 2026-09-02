package com.twent.data.exporter

import android.content.Context
import com.twent.R
import com.twent.data.model.ChatHistory
import com.twent.data.model.ChatMessage
import java.time.format.DateTimeFormatter

/**
 */
object HtmlExporter {

    private val dateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    /**
     */
    fun exportSingle(context: Context, chatHistory: ChatHistory): String {
        val sb = StringBuilder()

        appendHtmlHeader(sb, chatHistory.title)
        appendChatContent(context, sb, chatHistory)
        appendHtmlFooter(context, sb)

        return sb.toString()
    }

    /**
     */
    fun exportMultiple(context: Context, chatHistories: List<ChatHistory>): String {
        val sb = StringBuilder()

        appendHtmlHeader(sb, context.getString(R.string.html_export_title))

        sb.appendLine("<div class=\"export-info\">")
        sb.appendLine("  <h1>${context.getString(R.string.html_export_title)}</h1>")
        sb.appendLine("  <p><strong>${context.getString(R.string.html_export_time)}:</strong> ${java.time.LocalDateTime.now().format(dateFormatter)}</p>")
        sb.appendLine("  <p><strong>${context.getString(R.string.html_export_conversation_count)}:</strong> ${chatHistories.size}</p>")
        sb.appendLine("  <p><strong>${context.getString(R.string.html_export_total_messages)}:</strong> ${chatHistories.sumOf { it.messages.size }}</p>")
        sb.appendLine("</div>")
        sb.appendLine("<hr>")

        for ((index, chatHistory) in chatHistories.withIndex()) {
            if (index > 0) {
                sb.appendLine("<hr class=\"conversation-divider\">")
            }
            appendChatContent(context, sb, chatHistory)
        }

        appendHtmlFooter(context, sb)

        return sb.toString()
    }
    
    /**
     */
    private fun appendHtmlHeader(sb: StringBuilder, title: String) {
        sb.appendLine("<!DOCTYPE html>")
        sb.appendLine("<html lang=\"zh-CN\">")
        sb.appendLine("<head>")
        sb.appendLine("  <meta charset=\"UTF-8\">")
        sb.appendLine("  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, viewport-fit=cover\">")
        sb.appendLine("  <meta name=\"theme-color\" content=\"#f5f5f5\" media=\"(prefers-color-scheme: light)\">")
        sb.appendLine("  <meta name=\"theme-color\" content=\"#1e1f24\" media=\"(prefers-color-scheme: dark)\">")
        sb.appendLine("  <title>$title</title>")
        sb.appendLine("  <style>")
        sb.appendLine(getCss())
        sb.appendLine("  </style>")
        sb.appendLine("</head>")
        sb.appendLine("<body>")
        sb.appendLine("<div class=\"container\">")
    }
    
    /**
     * addchatcontent
     */
    private fun appendChatContent(context: Context, sb: StringBuilder, chatHistory: ChatHistory) {
        sb.appendLine("<div class=\"conversation\">")
        sb.appendLine("  <div class=\"conversation-header\">")
        sb.appendLine("    <h2>${escapeHtml(chatHistory.title)}</h2>")
        sb.appendLine("    <div class=\"metadata\">")
        sb.appendLine("      <span><strong>${context.getString(R.string.html_export_created)}:</strong> ${chatHistory.createdAt.format(dateFormatter)}</span>")
        sb.appendLine("      <span><strong>${context.getString(R.string.html_export_updated)}:</strong> ${chatHistory.updatedAt.format(dateFormatter)}</span>")
        if (chatHistory.group != null) {
            sb.appendLine("      <span><strong>${context.getString(R.string.html_export_group)}:</strong> ${escapeHtml(chatHistory.group)}</span>")
        }
        sb.appendLine("      <span><strong>${context.getString(R.string.html_export_message_count)}:</strong> ${chatHistory.messages.size}</span>")
        sb.appendLine("    </div>")
        sb.appendLine("  </div>")
        sb.appendLine("  <div class=\"messages\">")

        for (message in chatHistory.messages) {
            appendMessageHtml(sb, message)
        }

        sb.appendLine("  </div>")
        sb.appendLine("</div>")
    }
    
    /**
     */
    private fun appendMessageHtml(sb: StringBuilder, message: ChatMessage) {
        val messageClass = if (message.sender == "user") "user" else "assistant"
        val icon = if (message.sender == "user") "👤" else "🤖"
        val role = if (message.sender == "user") "User" else "Assistant"
        
        sb.appendLine("    <div class=\"message $messageClass\">")
        sb.appendLine("      <div class=\"message-header\">")
        sb.appendLine("        <span class=\"role\">$icon $role</span>")
        if (message.modelName.isNotEmpty() && message.modelName != "markdown" && message.modelName != "unknown") {
            sb.appendLine("        <span class=\"model\">${escapeHtml(message.modelName)}</span>")
        }
        sb.appendLine("      </div>")
        sb.appendLine("      <div class=\"message-content\">")
        sb.appendLine("        ${formatContent(message.content)}")
        sb.appendLine("      </div>")
        sb.appendLine("    </div>")
    }
    
    /**
     */
    private fun appendHtmlFooter(context: Context, sb: StringBuilder) {
        sb.appendLine("</div>")
        sb.appendLine("<footer>")
        sb.appendLine("  <p>${context.getString(R.string.html_export_footer)}</p>")
        sb.appendLine("</footer>")
        sb.appendLine("</body>")
        sb.appendLine("</html>")
    }
    
    /**
     */
    private fun getCss(): String {
        return """
        * {
            margin: 0;
            padding: 0;
            box-sizing: border-box;
            -webkit-tap-highlight-color: transparent;
        }
        html, body {
            overscroll-behavior: none;
            touch-action: manipulation;
        }
        html {
            --safe-top: env(safe-area-inset-top, 0px);
            --safe-right: env(safe-area-inset-right, 0px);
            --safe-bottom: env(safe-area-inset-bottom, 0px);
            --safe-left: env(safe-area-inset-left, 0px);
        }
        body {
            font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', 'Roboto', 'Helvetica', 'Arial', sans-serif;
            background: #f5f5f5;
            color: #333;
            line-height: 1.6;
            padding-top: var(--safe-top);
            padding-left: var(--safe-left);
            padding-right: var(--safe-right);
            padding-bottom: var(--safe-bottom);
        }
        .container {
            max-width: 900px;
            margin: 0 auto;
            padding: 20px;
            padding-bottom: calc(20px + var(--safe-bottom));
            background: white;
            min-height: 100vh;
            min-height: 100dvh;
        }
        .export-info {
            background: #f8f9fa;
            padding: 20px;
            border-radius: 8px;
            margin-bottom: 20px;
        }
        .export-info h1 {
            margin-bottom: 15px;
            color: #2c3e50;
        }
        .export-info p {
            margin: 5px 0;
        }
        .conversation {
            margin-bottom: 40px;
        }
        .conversation-header {
            background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
            color: white;
            padding: 20px;
            border-radius: 8px 8px 0 0;
        }
        .conversation-header h2 {
            margin-bottom: 10px;
        }
        .metadata {
            display: flex;
            flex-wrap: wrap;
            gap: 15px;
            font-size: 14px;
            opacity: 0.9;
        }
        .messages {
            background: #fafafa;
            padding: 20px;
            border-radius: 0 0 8px 8px;
        }
        .message {
            background: white;
            margin-bottom: 15px;
            padding: 15px;
            border-radius: 8px;
            box-shadow: 0 1px 3px rgba(0,0,0,0.1);
        }
        .message.user {
            border-left: 4px solid #667eea;
        }
        .message.assistant {
            border-left: 4px solid #764ba2;
        }
        .message-header {
            display: flex;
            justify-content: space-between;
            align-items: center;
            margin-bottom: 10px;
            padding-bottom: 8px;
            border-bottom: 1px solid #eee;
        }
        .role {
            font-weight: 600;
            font-size: 16px;
        }
        .model {
            font-size: 12px;
            color: #666;
            background: #f0f0f0;
            padding: 3px 8px;
            border-radius: 4px;
        }
        .message-content {
            white-space: pre-wrap;
            word-wrap: break-word;
        }
        .conversation-divider {
            border: none;
            border-top: 2px dashed #ddd;
            margin: 40px 0;
        }
        hr {
            border: none;
            border-top: 1px solid #eee;
            margin: 20px 0;
        }
        footer {
            text-align: center;
            padding: 20px;
            color: #666;
            font-size: 14px;
        }
        code {
            background: #f4f4f4;
            padding: 2px 6px;
            border-radius: 3px;
            font-family: 'Courier New', monospace;
        }
        pre {
            background: #f4f4f4;
            padding: 10px;
            border-radius: 5px;
            overflow-x: auto;
            touch-action: pan-x pan-y;
            overscroll-behavior: contain;
            margin: 10px 0;
        }
        /* --- mobile UX hardening --- */
        input, textarea, select { font-size: 16px; }
        button, a { touch-action: manipulation; -webkit-user-select: none; user-select: none; }
        @media (hover: hover) and (pointer: fine) {
            a:hover { text-decoration: underline; }
        }
        @media (hover: none) {
            a:hover { text-decoration: none; }
        }
        """.trimIndent()
    }
    
    /**
     */
    private fun escapeHtml(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }
    
    /**
     */
    private fun formatContent(content: String): String {
        val lines = content.lines()
        val sb = StringBuilder()
        var inCodeBlock = false
        
        for (line in lines) {
            when {
                line.trim().startsWith("```") -> {
                    if (inCodeBlock) {
                        sb.append("</code></pre>")
                        inCodeBlock = false
                    } else {
                        sb.append("<pre><code>")
                        inCodeBlock = true
                    }
                }
                inCodeBlock -> {
                    sb.append(escapeHtml(line)).append("\n")
                }
                else -> {
                    sb.append(escapeHtml(line)).append("<br>")
                }
            }
        }
        
        if (inCodeBlock) {
            sb.append("</code></pre>")
        }
        
        return sb.toString()
    }
}
