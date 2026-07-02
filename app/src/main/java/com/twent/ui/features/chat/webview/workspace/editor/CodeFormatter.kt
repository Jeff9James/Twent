package com.twent.ui.features.chat.webview.workspace.editor

import com.twent.util.AppLogger

/**
 */
object CodeFormatter {
    private const val TAG = "CodeFormatter"
    
    /**
     * @param code originalcode
     */
    fun format(code: String, language: String): String {
        return try {
            when (language.lowercase()) {
                "javascript", "js" -> formatJavaScript(code)
                "css" -> formatCSS(code)
                "html", "htm" -> formatHTML(code)
                else -> {
                    AppLogger.w(TAG, "notsupporttype: $language")
                    code
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "formatcodewhenoutwrong", e)
            code // outwrongwhenbackoriginalcode
        }
    }
    
    /**
     * format JavaScript code
     */
    private fun formatJavaScript(code: String): String {
        val result = StringBuilder()
        var indentLevel = 0
        var i = 0
        var inString = false
        var stringChar = ' '
        var inComment = false
        var inMultiLineComment = false
        
        while (i < code.length) {
            val char = code[i]
            
            if (!inString && i + 1 < code.length && code.substring(i, i + 2) == "/*") {
                inMultiLineComment = true
                result.append("/*")
                i += 2
                continue
            }
            
            if (inMultiLineComment) {
                result.append(char)
                if (i + 1 < code.length && code.substring(i, i + 2) == "*/") {
                    result.append('/')
                    inMultiLineComment = false
                    i += 2
                    continue
                }
                i++
                continue
            }
            
            if (!inString && i + 1 < code.length && code.substring(i, i + 2) == "//") {
                inComment = true
                result.append("//")
                i += 2
                continue
            }
            
            if (inComment) {
                result.append(char)
                if (char == '\n') {
                    inComment = false
                }
                i++
                continue
            }
            
            // processstring
            if (char == '"' || char == '\'' || char == '`') {
                if (!inString) {
                    inString = true
                    stringChar = char
                } else if (char == stringChar && (i == 0 || code[i - 1] != '\\')) {
                    inString = false
                }
                result.append(char)
                i++
                continue
            }
            
            if (inString) {
                result.append(char)
                i++
                continue
            }
            
            when (char) {
                '{', '[' -> {
                    result.append(char)
                    
                    var nextNonWhitespace = i + 1
                    while (nextNonWhitespace < code.length && code[nextNonWhitespace] in listOf(' ', '\t', '\n', '\r')) {
                        nextNonWhitespace++
                    }
                    
                    val isEmptyBracket = nextNonWhitespace < code.length && 
                        ((char == '{' && code[nextNonWhitespace] == '}') || 
                         (char == '[' && code[nextNonWhitespace] == ']'))
                    
                    if (!isEmptyBracket) {
                        indentLevel++
                        if (i + 1 < code.length && code[i + 1] != '\n') {
                            result.append('\n')
                        }
                    }
                }
                '}', ']' -> {
                    var lastNonWhitespace = result.length - 1
                    while (lastNonWhitespace >= 0 && result[lastNonWhitespace] in listOf(' ', '\t', '\n', '\r')) {
                        lastNonWhitespace--
                    }
                    
                    val isEmptyBracket = lastNonWhitespace >= 0 &&
                        ((char == '}' && result[lastNonWhitespace] == '{') ||
                         (char == ']' && result[lastNonWhitespace] == '['))
                    
                    if (!isEmptyBracket) {
                        indentLevel = maxOf(0, indentLevel - 1)
                        if (result.isNotEmpty() && result.last() != '\n') {
                            result.append('\n')
                        }
                        while (result.length > 1 && result[result.length - 2] == ' ') {
                            result.setLength(result.length - 1)
                            result.append('\n')
                        }
                        result.append("    ".repeat(indentLevel))
                    } else {
                        while (result.isNotEmpty() && result.last() in listOf(' ', '\t', '\n', '\r')) {
                            result.setLength(result.length - 1)
                        }
                    }
                    result.append(char)
                }
                ';' -> {
                    result.append(char)
                    if (i + 1 < code.length && code[i + 1] != '\n') {
                        result.append('\n')
                    }
                }
                '\n', '\r' -> {
                    if (result.isNotEmpty() && result.last() != '\n') {
                        result.append('\n')
                    }
                }
                ' ', '\t' -> {
                    if (result.isNotEmpty() && result.last() != ' ' && result.last() != '\n') {
                        result.append(' ')
                    }
                }
                else -> {
                    if (result.isNotEmpty() && result.last() == '\n') {
                        result.append("    ".repeat(indentLevel))
                    }
                    result.append(char)
                }
            }
            
            i++
        }
        
        return result.toString().trim()
    }
    
    /**
     * format CSS code
     */
    private fun formatCSS(code: String): String {
        val result = StringBuilder()
        var indentLevel = 0
        var i = 0
        var inComment = false
        
        while (i < code.length) {
            val char = code[i]
            
            if (!inComment && i + 1 < code.length && code.substring(i, i + 2) == "/*") {
                inComment = true
                result.append("/*")
                i += 2
                continue
            }
            
            if (inComment) {
                result.append(char)
                if (i + 1 < code.length && code.substring(i, i + 2) == "*/") {
                    result.append('/')
                    inComment = false
                    i += 2
                    continue
                }
                i++
                continue
            }
            
            when (char) {
                '{' -> {
                    result.append(" {")
                    indentLevel++
                    result.append('\n')
                    result.append("    ".repeat(indentLevel))
                }
                '}' -> {
                    indentLevel = maxOf(0, indentLevel - 1)
                    while (result.isNotEmpty() && (result.last() == ' ' || result.last() == '\t')) {
                        result.setLength(result.length - 1)
                    }
                    if (result.isNotEmpty() && result.last() != '\n') {
                        result.append('\n')
                    }
                    result.append("    ".repeat(indentLevel))
                    result.append('}')
                    result.append('\n')
                    result.append("    ".repeat(indentLevel))
                }
                ';' -> {
                    result.append(';')
                    result.append('\n')
                    result.append("    ".repeat(indentLevel))
                }
                ':' -> {
                    result.append(": ")
                }
                '\n', '\r' -> {
                }
                ' ', '\t' -> {
                    if (result.isNotEmpty() && result.last() != ' ' && result.last() != '\n' && result.last() != ':') {
                        result.append(' ')
                    }
                }
                else -> {
                    result.append(char)
                }
            }
            
            i++
        }
        
        return result.toString().trim()
    }
    
    /**
     * format HTML code
     */
    private fun formatHTML(code: String): String {
        val result = StringBuilder()
        var indentLevel = 0
        var i = 0
        var inTag = false
        var inComment = false
        var inScript = false
        var inStyle = false
        var inString = false
        var stringChar = ' '
        
        val selfClosingTags = setOf("br", "img", "input", "hr", "meta", "link", "area", "base", "col", "embed", "param", "source", "track", "wbr")
        val inlineTags = setOf("span", "a", "strong", "em", "b", "i", "u", "small", "code", "kbd", "var", "samp", "sub", "sup", "mark", "del", "ins", "abbr", "cite", "dfn", "q", "time")
        
        while (i < code.length) {
            val char = code[i]
            
            // processstring（intagpropertymedium）
            if (inTag && (char == '"' || char == '\'' || char == '`')) {
                if (!inString) {
                    inString = true
                    stringChar = char
                } else if (char == stringChar && (i == 0 || code[i - 1] != '\\')) {
                    inString = false
                }
                result.append(char)
                i++
                continue
            }
            
            if (inString) {
                result.append(char)
                i++
                continue
            }
            
            if (!inComment && !inScript && !inStyle && i + 3 < code.length && code.substring(i, i + 4) == "<!--") {
                inComment = true
                if (result.isNotEmpty() && result.last() != '\n') {
                    result.append('\n')
                }
                result.append("    ".repeat(indentLevel))
                result.append("<!--")
                i += 4
                continue
            }
            
            if (inComment) {
                result.append(char)
                if (i + 2 < code.length && code.substring(i, i + 3) == "-->") {
                    result.append("->")
                    inComment = false
                    i += 3
                    continue
                }
                i++
                continue
            }
            
            if (inScript) {
                result.append(char)
                if (char == '<' && i + 8 < code.length && code.substring(i, i + 9).lowercase() == "</script>") {
                    inScript = false
                }
                i++
                continue
            }
            
            if (inStyle) {
                result.append(char)
                if (char == '<' && i + 7 < code.length && code.substring(i, i + 8).lowercase() == "</style>") {
                    inStyle = false
                }
                i++
                continue
            }
            
            // processDOCTYPE
            if (!inTag && char == '<' && i + 8 < code.length && code.substring(i, i + 9).lowercase() == "<!doctype") {
                val endPos = code.indexOf('>', i)
                if (endPos != -1) {
                    result.append(code.substring(i, endPos + 1))
                    result.append('\n')
                    i = endPos + 1
                    continue
                }
            }
            
            // processtag
            if (char == '<') {
                inTag = true
                val isClosingTag = i + 1 < code.length && code[i + 1] == '/'
                
                var tagEnd = i + 1
                if (isClosingTag) tagEnd++
                while (tagEnd < code.length && code[tagEnd] != ' ' && code[tagEnd] != '>' && code[tagEnd] != '\n') {
                    tagEnd++
                }
                val tagName = code.substring(if (isClosingTag) i + 2 else i + 1, tagEnd).lowercase()
                
                if (isClosingTag && tagName !in inlineTags) {
                    indentLevel = maxOf(0, indentLevel - 1)
                }
                
                if (tagName !in inlineTags) {
                    if (result.isNotEmpty() && result.last() != '\n') {
                        result.append('\n')
                    }
                    result.append("    ".repeat(indentLevel))
                }
                result.append(char)
                
                if (!isClosingTag && tagName == "script") {
                    inScript = true
                } else if (!isClosingTag && tagName == "style") {
                    inStyle = true
                }
            } else if (char == '>') {
                result.append(char)
                
                val tagStart = result.lastIndexOf('<')
                if (tagStart != -1 && inTag) {
                    val tagContent = result.substring(tagStart + 1, result.length - 1).trim()
                    val isClosingTag = tagContent.startsWith('/')
                    val isSelfClosing = tagContent.endsWith('/') || result[result.length - 2] == '/'
                    
                    var tagNameEnd = 0
                    for (j in (if (isClosingTag) 1 else 0) until tagContent.length) {
                        if (tagContent[j] in listOf(' ', '/', '>')) {
                            tagNameEnd = j
                            break
                        }
                    }
                    if (tagNameEnd == 0) tagNameEnd = tagContent.length
                    val tagName = tagContent.substring(if (isClosingTag) 1 else 0, tagNameEnd).lowercase()
                    
                    if (!isClosingTag && !isSelfClosing && tagName !in selfClosingTags && tagName !in inlineTags) {
                        indentLevel++
                    }
                }
                
                inTag = false
            } else if (inTag) {
                result.append(char)
            } else {
                if (char !in listOf('\n', '\r', '\t')) {
                    if (char == ' ') {
                        if (result.isNotEmpty() && result.last() != ' ' && result.last() != '\n') {
                            result.append(char)
                        }
                    } else {
                        result.append(char)
                    }
                }
            }
            
            i++
        }
        
        return result.toString().trim()
    }
}
