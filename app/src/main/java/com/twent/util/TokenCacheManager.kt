package com.twent.util

import com.twent.util.AppLogger
import com.twent.util.ChatUtils

/**
 */
class TokenCacheManager {
    private var previousChatHistory: List<Pair<String, String>> = emptyList()
    private var previousHistoryTokenCount = 0
    
    private var _cachedInputTokenCount = 0
    
    private var _currentInputTokenCount = 0
    
    private var _outputTokenCount = 0
    
    /**
     */
    val cachedInputTokenCount: Int
        get() = _cachedInputTokenCount
    
    /**
     */
    val currentInputTokenCount: Int
        get() = _currentInputTokenCount
    
    /**
     */
    val totalInputTokenCount: Int
        get() = _cachedInputTokenCount + _currentInputTokenCount
    
    /**
     */
    val outputTokenCount: Int
        get() = _outputTokenCount
    
    /**
     */
    fun resetTokenCounts() {
        previousChatHistory = emptyList()
        previousHistoryTokenCount = 0
        _cachedInputTokenCount = 0
        _currentInputTokenCount = 0
        _outputTokenCount = 0
    }
    
    /**
     */
    fun addOutputTokens(tokens: Int) {
        _outputTokenCount += tokens
    }
    
    /**
     * 
     */
    fun updateActualTokens(actualInput: Int, cachedInput: Int) {
        _currentInputTokenCount = actualInput
        _cachedInputTokenCount = cachedInput
    }
    
    /**
     * 
     * @param message currentusermessage
     */
    fun calculateInputTokens(
        message: String,
        chatHistory: List<Pair<String, String>>,
        toolsJson: String? = null
    ): Int {
        val isMessageInHistory = chatHistory.isNotEmpty() && chatHistory.last().second == message
        
        val effectiveHistory = if (isMessageInHistory) {
            chatHistory.dropLast(1)
        } else {
            chatHistory
        }

        val historyWithTools = if (!toolsJson.isNullOrEmpty()) {
            val mutableHistory = effectiveHistory.toMutableList()
            val systemIndex = mutableHistory.indexOfFirst { it.first == "system" }
            
            if (systemIndex != -1) {
                val originalSystem = mutableHistory[systemIndex]
                mutableHistory[systemIndex] = originalSystem.copy(second = toolsJson + "\n" + originalSystem.second)
            } else {
                mutableHistory.add(0, "system" to toolsJson)
            }
            mutableHistory.toList()
        } else {
            effectiveHistory
        }

        val commonPrefixLength = findCommonPrefixLength(historyWithTools, previousChatHistory)
        
        AppLogger.d("TokenCacheManager", "chathistory: current=${historyWithTools.size}, before=${previousChatHistory.size}, front=${commonPrefixLength}")
        
        if (commonPrefixLength > 0) {
            val cachedTokens = if (commonPrefixLength == previousChatHistory.size) {
                previousHistoryTokenCount
            } else {
                val commonPrefix = historyWithTools.take(commonPrefixLength)
                calculateTokensForHistory(commonPrefix)
            }
            
            val newPart = historyWithTools.drop(commonPrefixLength)
            val newPartTokens = calculateTokensForHistory(newPart)
            val messageTokens = ChatUtils.estimateTokenCount(message)
            val newTokens = newPartTokens + messageTokens
            
            _cachedInputTokenCount = cachedTokens
            _currentInputTokenCount = newTokens
            
            previousHistoryTokenCount = cachedTokens + newTokens
            
            AppLogger.d("TokenCacheManager", "usingtokencache: cache=${_cachedInputTokenCount}, new=${_currentInputTokenCount}")
        } else {
            val historyTokens = calculateTokensForHistory(historyWithTools)
            val messageTokens = ChatUtils.estimateTokenCount(message)
            
            _cachedInputTokenCount = 0
            _currentInputTokenCount = historyTokens + messageTokens
            
            previousHistoryTokenCount = historyTokens + messageTokens
            
            AppLogger.d("TokenCacheManager", "newtokens: ${_currentInputTokenCount}")
        }
        
        if (message.isNotEmpty()) {
            val newHistory = historyWithTools.toMutableList()
            newHistory.add("user" to message)
            previousChatHistory = newHistory
        }
        
        return totalInputTokenCount
    }
    
    /**
     */
    private fun findCommonPrefixLength(
        current: List<Pair<String, String>>,
        previous: List<Pair<String, String>>
    ): Int {
        val minLength = minOf(current.size, previous.size)
        var commonLength = 0
        
        for (i in 0 until minLength) {
            if (current[i] == previous[i]) {
                commonLength++
            } else {
                break
            }
        }
        
        return commonLength
    }
    
    /**
     */
    private fun calculateTokensForHistory(history: List<Pair<String, String>>): Int {
        return history.sumOf { (_, content) -> ChatUtils.estimateTokenCount(content) }
    }
} 