package com.twent.ui.features.chat.webview.workspace.editor.completion

import android.text.Editable

/**
 */
data class CompletionItem(
    val label: String,        // showtext
    val insertText: String,   // text
    val detail: String? = null, // detailedinformation
    val kind: CompletionItemKind = CompletionItemKind.TEXT // allitemtype
)

/**
 */
enum class CompletionItemKind {
    TEXT,
    KEYWORD,
    FUNCTION,
    VARIABLE,
    CLASS,
    PROPERTY,
    METHOD,
    SNIPPET
}

/**
 */
interface CompletionProvider {
    /**
     * @param text currenttext
     */
    fun getCompletionItems(text: CharSequence, position: Int): List<CompletionItem>
    
    /**
     */
    fun getCompletionItems(text: String, position: Int): List<CompletionItem> {
        return getCompletionItems(text as CharSequence, position)
    }
    
    /**
     */
    fun getTriggerCharacters(): Set<Char> = setOf('.', ':')
    
    /**
     * @param text currenttext
     */
    fun shouldShowCompletion(text: CharSequence, position: Int): Boolean {
        if (position <= 0 || position > text.length) return false
        val currentChar = text[position - 1]
        return currentChar.isLetterOrDigit() || currentChar in getTriggerCharacters()
    }
    
    /**
     */
    fun shouldShowCompletion(text: String, position: Int): Boolean {
        return shouldShowCompletion(text as CharSequence, position)
    }
    
    /**
     * @param text currenttext
     */
    fun getPrefix(text: CharSequence, position: Int): String {
        if (position <= 0) return ""
        
        var start = position - 1
        while (start >= 0 && (text[start].isLetterOrDigit() || text[start] == '_')) {
            start--
        }
        
        return if (start < position - 1) {
            text.subSequence(start + 1, position).toString()
        } else {
            ""
        }
    }
    
    /**
     */
    fun getPrefix(text: String, position: Int): String {
        return getPrefix(text as CharSequence, position)
    }
} 