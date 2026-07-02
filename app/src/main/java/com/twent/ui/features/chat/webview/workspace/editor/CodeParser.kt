package com.twent.ui.features.chat.webview.workspace.editor

import android.graphics.Color
import com.twent.util.AppLogger
import com.twent.ui.features.chat.webview.workspace.editor.language.LanguageFactory
import com.twent.ui.features.chat.webview.workspace.editor.language.LanguageSupport
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 */
class CodeParser(private val codeText: ColorsText) : Runnable {
    companion object {
        private val parserThreadPool: ExecutorService = Executors.newSingleThreadExecutor()
        private const val TAG = "CodeParser"
        
        val KEYWORD_COLOR = LanguageSupport.KEYWORD_COLOR
        val STRING_COLOR = LanguageSupport.STRING_COLOR
        val COMMENT_COLOR = LanguageSupport.COMMENT_COLOR
        val NUMBER_COLOR = LanguageSupport.NUMBER_COLOR
        val FUNCTION_COLOR = LanguageSupport.FUNCTION_COLOR
        val TYPE_COLOR = LanguageSupport.TYPE_COLOR
        val VARIABLE_COLOR = LanguageSupport.VARIABLE_COLOR
        val DEFAULT_COLOR = LanguageSupport.DEFAULT_COLOR
        val OPERATOR_COLOR = LanguageSupport.OPERATOR_COLOR
    }

    private var language = "javascript"
    @Volatile
    private var running = false
    @Volatile
    private var reparse = false
    @Volatile
    private var forceFullParse = false
    
    private var languageSupport = LanguageFactory.getLanguageSupport(language)
    
    private var start = 0
    private var before = 0
    private var count = 0
    
    private var lastCodeLength = 0

    /**
     * parsecode
     */
    fun parse(start: Int, before: Int, count: Int) {
        if (running) {
            reparse = true
            forceFullParse = true
            return
        }
        running = true
        this.start = start
        this.before = before
        this.count = count
        parserThreadPool.execute(this)
    }

    /**
     */
    fun setLanguage(lang: String) {
        this.language = lang.lowercase()
        languageSupport = LanguageFactory.getLanguageSupport(language)
        
        if (languageSupport == null) {
            AppLogger.w(TAG, "nottosupport: $language，usingdefaultJavaScript")
            this.language = "javascript"
            languageSupport = LanguageFactory.getLanguageSupport("javascript")
        }
        
        forceFullParse = true
        parse(0, 0, codeText.length())
    }

    override fun run() {
        try {
            val codeColors = codeText.getCodeColors()
            val text = codeText.text?.toString() ?: ""
            
            val currentLength = text.length
            val colorArrayLength = codeColors.size
            
            if (forceFullParse || Math.abs(lastCodeLength - currentLength) > 100 || lastCodeLength == 0) {
                parseFullText(text, codeColors)
                forceFullParse = false
            } else {
                handleIncrementalParse(text, codeColors)
            }
            
            lastCodeLength = currentLength
            
            if (running) {
                codeText.postInvalidate()
            }
            
        } catch (e: Exception) {
            AppLogger.e(TAG, "parsecodewhenoutwrong", e)
        }
        
        running = false
        
        if (reparse) {
            reparse = false
            parse(start, before, count)
        }
    }
    
    /**
     */
    private fun parseFullText(text: String, codeColors: IntArray) {
        for (i in codeColors.indices) {
            if (i < text.length) {
                codeColors[i] = DEFAULT_COLOR
            }
        }
        
        if (languageSupport == null) {
            simpleHighlight(text, codeColors)
            return
        }
        
        var i = 0
        while (i < text.length && running) {
            if (reparse) break
            
            val commentStartMarkers = languageSupport?.getCommentStart() ?: listOf("//", "/*")
            var handled = false
            
            for (commentMarker in commentStartMarkers) {
                if (text.startsWith(commentMarker, i)) {
                    if (commentMarker == "//" || commentMarker.length == 1) {
                        val end = text.indexOf('\n', i)
                        val commentEnd = if (end == -1) text.length else end
                        for (j in i until commentEnd) {
                            if (j < codeColors.size) codeColors[j] = COMMENT_COLOR
                        }
                        i = commentEnd
                    } else {
                        val commentEnd = languageSupport?.getMultiLineCommentEnd() ?: "*/"
                        val end = text.indexOf(commentEnd, i + commentMarker.length)
                        val endPos = if (end == -1) text.length else end + commentEnd.length
                        for (j in i until endPos) {
                            if (j < codeColors.size) codeColors[j] = COMMENT_COLOR
                        }
                        i = endPos
                    }
                    handled = true
                    break
                }
            }
            
            if (handled) continue
            
            // processstring
            if (languageSupport?.isStringDelimiter(text[i]) == true) {
                val quote = text[i]
                val escapeChar = languageSupport?.getStringEscapeChar() ?: '\\'
                
                if (i < codeColors.size) codeColors[i] = STRING_COLOR
                i++
                
                while (i < text.length && text[i] != quote) {
                    if (text[i] == escapeChar && i + 1 < text.length) {
                        if (i < codeColors.size) codeColors[i] = STRING_COLOR
                        if (i + 1 < codeColors.size) codeColors[i + 1] = STRING_COLOR
                        i += 2
                    } else {
                        if (i < codeColors.size) codeColors[i] = STRING_COLOR
                        i++
                    }
                }
                
                if (i < text.length) {
                    if (i < codeColors.size) codeColors[i] = STRING_COLOR
                    i++
                }
                
                continue
            }
            
            if (Character.isDigit(text[i]) || (text[i] == '0' && i + 1 < text.length && (text[i + 1] == 'x' || text[i + 1] == 'X' || text[i + 1] == 'b' || text[i + 1] == 'B'))) {
                val startPos = i
                
                if (text[i] == '0' && i + 1 < text.length) {
                    when (text[i + 1]) {
                        'x', 'X' -> {
                            i += 2
                            while (i < text.length && (Character.isDigit(text[i]) || text[i] in 'a'..'f' || text[i] in 'A'..'F')) {
                                i++
                            }
                        }
                        'b', 'B' -> {
                            i += 2
                            while (i < text.length && (text[i] == '0' || text[i] == '1')) {
                                i++
                            }
                        }
                        else -> {
                            while (i < text.length && (Character.isDigit(text[i]) || text[i] == '.' || text[i] == 'e' || text[i] == 'E' || text[i] == '-' || text[i] == '+')) {
                                i++
                            }
                        }
                    }
                } else {
                    while (i < text.length && (Character.isDigit(text[i]) || text[i] == '.' || text[i] == 'e' || text[i] == 'E' || text[i] == '-' || text[i] == '+')) {
                        i++
                    }
                }
                
                if (i < text.length && (text[i] == 'L' || text[i] == 'l' || text[i] == 'F' || text[i] == 'f' || text[i] == 'D' || text[i] == 'd')) {
                    i++
                }
                
                for (j in startPos until i) {
                    if (j < codeColors.size) codeColors[j] = NUMBER_COLOR
                }
                continue
            }
            
            if (Character.isJavaIdentifierStart(text[i])) {
                val startPos = i
                while (i < text.length && Character.isJavaIdentifierPart(text[i])) {
                    i++
                }
                
                if (i <= text.length) {
                    val word = text.substring(startPos, i)
                    
                    var nextCharIdx = i
                    while (nextCharIdx < text.length && (text[nextCharIdx] == ' ' || text[nextCharIdx] == '\t')) {
                        nextCharIdx++
                    }
                    
                    val nextChar = if (nextCharIdx < text.length) text[nextCharIdx] else ' '
                    
                    val isCapitalized = word.isNotEmpty() && word[0].isUpperCase()
                    
                    val color = when {
                        languageSupport?.getKeywords()?.contains(word) == true -> KEYWORD_COLOR
                        // built-intype
                        languageSupport?.getBuiltInTypes()?.contains(word) == true -> TYPE_COLOR
                        // built-invariables
                        languageSupport?.getBuiltInVariables()?.contains(word) == true -> VARIABLE_COLOR
                        // built-infunction
                        languageSupport?.getBuiltInFunctions()?.contains(word) == true -> FUNCTION_COLOR
                        nextChar == '(' -> FUNCTION_COLOR
                        isCapitalized -> TYPE_COLOR
                        else -> VARIABLE_COLOR
                    }
                    
                    for (j in startPos until i) {
                        if (j < codeColors.size) codeColors[j] = color
                    }
                }
                
                continue
            }
            
            if ("+-*/%=&|<>!~^?:;,(){}[].".contains(text[i])) {
                if (i + 1 < text.length) {
                    val twoChar = text.substring(i, i + 2)
                    if (twoChar in listOf("==", "!=", "<=", ">=", "&&", "||", "++", "--", "+=", "-=", "*=", "/=", "=>", "->", "::")) {
                        if (i < codeColors.size) codeColors[i] = OPERATOR_COLOR
                        if (i + 1 < codeColors.size) codeColors[i + 1] = OPERATOR_COLOR
                        i += 2
                        continue
                    }
                }
                if (i < codeColors.size) codeColors[i] = OPERATOR_COLOR
            } else {
                if (i < codeColors.size) codeColors[i] = DEFAULT_COLOR
            }
            
            i++
        }
    }
    
    /**
     */
    private fun handleIncrementalParse(text: String, codeColors: IntArray) {
        if (count < before) {
            val offset = before - count
            for (i in start until codeColors.size - offset) {
                if (reparse) break
                if (i + offset < codeColors.size) {
                    codeColors[i] = codeColors[i + offset]
                }
            }
            
            val contextStart = (start - 100).coerceAtLeast(0)
            val contextEnd = (start + 100).coerceAtMost(text.length)
            parseRegion(text, codeColors, contextStart, contextEnd)
        } 
        else if (count > before) {
            val offset = count - before
            for (i in codeColors.size - 1 downTo start + offset) {
                if (reparse) break
                if (i - offset >= 0) {
                    codeColors[i] = codeColors[i - offset]
                }
            }
            
            val contextStart = (start - 100).coerceAtLeast(0)
            val contextEnd = (start + count + 100).coerceAtMost(text.length)
            parseRegion(text, codeColors, contextStart, contextEnd)
        }
        else {
            val contextStart = (start - 100).coerceAtLeast(0)
            val contextEnd = (start + count + 100).coerceAtMost(text.length)
            parseRegion(text, codeColors, contextStart, contextEnd)
        }
    }
    
    /**
     */
    private fun parseRegion(text: String, codeColors: IntArray, start: Int, end: Int) {
        var regionStart = start
        var regionEnd = end
        
        while (regionStart > 0) {
            val c = text[regionStart - 1]
            if (c == '\n' || c == ' ' || c == '\t') {
                break
            }
            regionStart--
        }
        
        while (regionEnd < text.length) {
            val c = text[regionEnd]
            if (c == '\n' || c == ' ' || c == '\t') {
                break
            }
            regionEnd++
        }
        
        val regionText = text.substring(regionStart, regionEnd)
        val tempColors = IntArray(regionText.length)
        
        parseFullRegion(regionText, tempColors)
        
        for (i in tempColors.indices) {
            val pos = regionStart + i
            if (pos < codeColors.size) {
                codeColors[pos] = tempColors[i]
            }
        }
    }
    
    /**
     */
    private fun parseFullRegion(text: String, colors: IntArray) {
        if (languageSupport == null) {
            for (i in text.indices) {
                colors[i] = DEFAULT_COLOR
            }
            return
        }
        
        var i = 0
        while (i < text.length) {
            if (Character.isJavaIdentifierStart(text[i])) {
                val start = i
                while (i < text.length && Character.isJavaIdentifierPart(text[i])) {
                    i++
                }
                
                val word = text.substring(start, i)
                val color = when {
                    languageSupport?.getKeywords()?.contains(word) == true -> KEYWORD_COLOR
                    languageSupport?.getBuiltInTypes()?.contains(word) == true -> TYPE_COLOR
                    languageSupport?.getBuiltInVariables()?.contains(word) == true -> VARIABLE_COLOR
                    languageSupport?.getBuiltInFunctions()?.contains(word) == true -> FUNCTION_COLOR
                    i < text.length && text[i] == '(' -> FUNCTION_COLOR
                    else -> DEFAULT_COLOR
                }
                
                for (j in start until i) {
                    colors[j] = color
                }
                
                continue
            }
            
            if (Character.isDigit(text[i])) {
                val start = i
                while (i < text.length && (Character.isDigit(text[i]) || text[i] == '.')) {
                    colors[i] = NUMBER_COLOR
                    i++
                }
                continue
            }
            
            if ("+-*/%=&|<>!~^?:;,(){}[]".contains(text[i])) {
                colors[i] = OPERATOR_COLOR
            } else {
                colors[i] = DEFAULT_COLOR
            }
            
            i++
        }
    }
    
    /**
     */
    private fun simpleHighlight(text: String, codeColors: IntArray) {
        var i = 0
        while (i < text.length && running) {
            if (reparse) break
            
            when {
                text.startsWith("//", i) -> {
                    val end = text.indexOf('\n', i)
                    val commentEnd = if (end == -1) text.length else end
                    for (j in i until commentEnd) {
                        if (j < codeColors.size) codeColors[j] = COMMENT_COLOR
                    }
                    i = commentEnd
                }
                text.startsWith("/*", i) -> {
                    val end = text.indexOf("*/", i + 2)
                    val commentEnd = if (end == -1) text.length else end + 2
                    for (j in i until commentEnd) {
                        if (j < codeColors.size) codeColors[j] = COMMENT_COLOR
                    }
                    i = commentEnd
                }
                // string
                text[i] == '"' || text[i] == '\'' -> {
                    val quote = text[i]
                    if (i < codeColors.size) codeColors[i] = STRING_COLOR
                    i++
                    while (i < text.length && text[i] != quote) {
                        if (text[i] == '\\' && i + 1 < text.length) {
                            if (i < codeColors.size) codeColors[i] = STRING_COLOR
                            if (i + 1 < codeColors.size) codeColors[i + 1] = STRING_COLOR
                            i += 2
                        } else {
                            if (i < codeColors.size) codeColors[i] = STRING_COLOR
                            i++
                        }
                    }
                    if (i < text.length) {
                        if (i < codeColors.size) codeColors[i] = STRING_COLOR
                        i++
                    }
                }
                Character.isDigit(text[i]) -> {
                    val start = i
                    while (i < text.length && (Character.isDigit(text[i]) || text[i] == '.')) {
                        if (i < codeColors.size) codeColors[i] = NUMBER_COLOR
                        i++
                    }
                }
                else -> {
                    if (i < codeColors.size) codeColors[i] = DEFAULT_COLOR
                    i++
                }
            }
        }
    }
} 