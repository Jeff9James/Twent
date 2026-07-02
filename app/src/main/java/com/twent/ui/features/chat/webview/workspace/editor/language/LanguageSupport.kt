package com.twent.ui.features.chat.webview.workspace.editor.language

import android.graphics.Color

/**
 */
interface LanguageSupport {
    /**
     */
    fun getName(): String
    
    /**
     */
    fun getKeywords(): Set<String>
    
    /**
     */
    fun getBuiltInFunctions(): Set<String> = emptySet()
    
    /**
     */
    fun getBuiltInTypes(): Set<String> = emptySet()

    /**
     */
    fun getBuiltInVariables(): Set<String> = emptySet()

    /**
     */
    fun getCommentStart(): List<String>
    
    /**
     */
    fun getMultiLineCommentEnd(): String?
    
    /**
     * checkyesnoyesstringstart
     */
    fun isStringDelimiter(char: Char): Boolean
    
    /**
     */
    fun getStringEscapeChar(): Char
    
    /**
     * @return errorinformationlist
     */
    fun checkSyntax(code: String): List<SyntaxError>
    
    /**
     */
    fun getFileExtensions(): List<String>
    
    /**
     */
    data class SyntaxError(
        val position: Int,
        val message: String,
        val line: Int,
        val column: Int
    )
    
    /**
     */
    companion object {
        // VSCode Dark+ Theme Colors - Professional and comfortable for long-term use
        val KEYWORD_COLOR = Color.parseColor("#569CD6")      // Blue for keywords (if, else, return, etc.)
        val FUNCTION_COLOR = Color.parseColor("#DCDCAA")     // Yellow for functions and methods
        val STRING_COLOR = Color.parseColor("#CE9178")       // Orange-brown for strings
        val NUMBER_COLOR = Color.parseColor("#B5CEA8")       // Light green for numbers
        val COMMENT_COLOR = Color.parseColor("#6A9955")      // Green for comments
        val TYPE_COLOR = Color.parseColor("#4EC9B0")         // Cyan for types, classes, interfaces
        val VARIABLE_COLOR = Color.parseColor("#9CDCFE")     // Light blue for variables and parameters
        val OPERATOR_COLOR = Color.parseColor("#D4D4D4")     // Light grey for operators
        val DEFAULT_COLOR = Color.parseColor("#D4D4D4")      // Light grey for default text
    }
} 