package com.twent.ui.features.chat.webview.workspace.editor

/**
 */
class StringBuilderMemory {
    private val stringBuilder = StringBuilder()
    
    /**
     */
    fun clear() {
        stringBuilder.setLength(0)
    }
    
    /**
     */
    fun append(str: String) {
        stringBuilder.append(str)
    }
    
    /**
     */
    fun append(c: Char) {
        stringBuilder.append(c)
    }
    
    /**
     */
    fun length(): Int {
        return stringBuilder.length
    }
    
    /**
     */
    override fun toString(): String {
        return stringBuilder.toString()
    }
} 