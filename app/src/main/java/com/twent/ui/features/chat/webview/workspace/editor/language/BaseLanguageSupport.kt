package com.twent.ui.features.chat.webview.workspace.editor.language

/**
 */
abstract class BaseLanguageSupport : LanguageSupport {
    /**
     */
    override fun getCommentStart(): List<String> = listOf("//", "/*")
    
    /**
     */
    override fun getMultiLineCommentEnd(): String? = "*/"
    
    /**
     */
    override fun isStringDelimiter(char: Char): Boolean = char == '"' || char == '\''
    
    /**
     */
    override fun getStringEscapeChar(): Char = '\\'
    
    /**
     */
    override fun checkSyntax(code: String): List<LanguageSupport.SyntaxError> = emptyList()
    
    /**
     */
    override fun getBuiltInFunctions(): Set<String> = emptySet()
    
    /**
     */
    override fun getBuiltInTypes(): Set<String> = emptySet()

    /**
     */
    override fun getBuiltInVariables(): Set<String> = emptySet()
} 