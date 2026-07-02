package com.twent.data.converter

import com.twent.data.model.ChatHistory

/**
 */
interface ChatFormatConverter {
    /**
     * @param content filecontent
     */
    fun convert(content: String): List<ChatHistory>
    
    /**
     */
    fun getSupportedFormat(): ChatFormat
}

/**
 * convertexception
 */
class ConversionException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * convertresult
 */
data class ConversionResult(
    val chatHistories: List<ChatHistory>,
    val format: ChatFormat,
    val totalMessages: Int,
    val warnings: List<String> = emptyList()
)
