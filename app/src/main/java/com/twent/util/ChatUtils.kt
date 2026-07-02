package com.twent.util

/** Utility functions for chat message handling */
object ChatUtils {
    fun removeThinkingContent(content: String): String {
        val thinkPattern = "<think(?:ing)?>.*?(</think(?:ing)?>|\\z)".toRegex(RegexOption.DOT_MATCHES_ALL)
        val searchPattern = "<search>.*?(</search>|\\z)".toRegex(RegexOption.DOT_MATCHES_ALL)
        return content.replace(thinkPattern, "").replace(searchPattern, "").trim()
    }

    /**
     */
    fun extractThinkingContent(content: String): Pair<String, String> {
        val thinkPattern = "<think(?:ing)?>([\\s\\S]*?)</think(?:ing)?>".toRegex(RegexOption.DOT_MATCHES_ALL)
        val thinkMatches = thinkPattern.findAll(content)
        
        val thinkingContent = thinkMatches.joinToString("\n") { it.groupValues[1].trim() }
        
        val contentWithoutThink = content
            .replace(thinkPattern, "")
            .replace("<search>.*?(</search>|\\z)".toRegex(RegexOption.DOT_MATCHES_ALL), "")
            .trim()
        
        return Pair(contentWithoutThink, thinkingContent)
    }

    /**
     */
    fun estimateTokenCount(text: String): Int {
        val chineseCharCount = text.count { it.code in 0x4E00..0x9FFF }
        val otherCharCount = text.length - chineseCharCount
        return (chineseCharCount * 1.5 + otherCharCount * 0.25).toInt()
    }

    /**
     * @param chatHistory originalchathistory
     */
    fun mapChatHistoryToStandardRoles(
            chatHistory: List<Pair<String, String>>,
            extractThinking: Boolean = false
    ): List<Pair<String, String>> {
        return chatHistory.map { (role, content) ->
            // Map role to standard format
            val standardRole = when (role) {
                "ai" -> "assistant"
                "tool" -> "user"
                "user" -> "user"
                "system" -> "system"
                "summary" -> "user"
                else -> role
            }
            
            val processedContent =
                    if (standardRole == "assistant" || role == "ai") {
                        if (extractThinking) {
                            content
                        } else {
                            removeThinkingContent(content)
                        }
                    } else {
                        content
                    }
            Pair(standardRole, processedContent)
        }
    }

    /**
     */
    fun extractJson(response: String): String {
        var text = response.trim()
        
        if (text.startsWith("```")) {
            val lines = text.lines()
            text = lines.drop(1).dropLast(1).joinToString("\n").trim()
        }
        
        val firstBrace = text.indexOf('{')
        val lastBrace = text.lastIndexOf('}')
        
        return if (firstBrace != -1 && lastBrace != -1 && firstBrace < lastBrace) {
            text.substring(firstBrace, lastBrace + 1)
        } else {
            text
        }
    }

    /**
     */
    fun extractJsonArray(response: String): String {
        var text = response.trim()
        
        if (text.startsWith("```")) {
            val lines = text.lines()
            text = lines.drop(1).dropLast(1).joinToString("\n").trim()
        }
        
        val firstBracket = text.indexOf('[')
        val lastBracket = text.lastIndexOf(']')
        
        return if (firstBracket != -1 && lastBracket != -1 && firstBracket < lastBracket) {
            text.substring(firstBracket, lastBracket + 1)
        } else {
            text
        }
    }
}
