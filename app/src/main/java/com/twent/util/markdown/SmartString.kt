package com.twent.util.markdown

import androidx.compose.runtime.Stable

/**
 * 
 * feature：
 */
class SmartString(initialContent: String = "") {
    private val builder = StringBuilder(initialContent)
    private var cachedString: String? = if (initialContent.isEmpty()) "" else initialContent
    private var lastLength = initialContent.length
    
    /**
     */
    operator fun plus(content: String): SmartString {
        if (content.isNotEmpty()) {
            builder.append(content)
            cachedString = null // cache
        }
        return this
    }
    
    /**
     */
    operator fun plus(char: Char): SmartString {
        builder.append(char)
        cachedString = null // cache
        return this
    }
    
    /**
     */
    override fun toString(): String {
        val currentLength = builder.length
        
        if (currentLength == lastLength && cachedString != null) {
            return cachedString!!
        }
        
        lastLength = currentLength
        cachedString = builder.toString()
        return cachedString!!
    }
    
    /**
     */
    val length: Int
        get() = builder.length
    
    /**
     */
    fun isEmpty(): Boolean = builder.isEmpty()
    
    /**
     */
    fun isNotEmpty(): Boolean = builder.isNotEmpty()
    
    /**
     */
    fun clear() {
        builder.clear()
        cachedString = ""
        lastLength = 0
    }
    
    /**
     */
    fun take(n: Int): String {
        return if (n >= builder.length) {
            toString()
        } else {
            builder.substring(0, n)
        }
    }
    
    /**
     */
    fun append(content: String): SmartString {
        return this + content
    }
    
    /**
     */
    fun append(char: Char): SmartString {
        return this + char
    }
}

