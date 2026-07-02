package com.twent.util

import com.huaban.analysis.jieba.JiebaSegmenter
import com.huaban.analysis.jieba.WordDictionary
import java.io.File
import android.content.Context
import com.twent.util.AppLogger
import java.util.concurrent.ConcurrentHashMap
import java.nio.file.Path

/**
 */
object TextSegmenter {
    private const val TAG = "TextSegmenter"
    
    private val segmenter by lazy { JiebaSegmenter() }
    
    private val segmentCache = ConcurrentHashMap<String, List<String>>()
    
    private const val MAX_CACHE_SIZE = 1000
    
    /**
     * @param context appcontext
     */
    fun initialize(context: Context, customDictPath: String? = null) {
        try {

            customDictPath?.let {
                val dictFile = File(it)
                if (dictFile.exists()) {
                    WordDictionary.getInstance().loadUserDict(dictFile.toPath())
                    AppLogger.d(TAG, "alreadycustom: $it")
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "initializefailed", e)
        }
    }
    
    /**
     * @param useCached yesnousingcache
     */
    fun segment(text: String, useCached: Boolean = true): List<String> {
        if (text.isBlank()) return emptyList()
        
        if (useCached && segmentCache.containsKey(text)) {
            return segmentCache[text] ?: emptyList()
        }
        
        try {
            val result = segmenter.process(text, JiebaSegmenter.SegMode.SEARCH)
                .map { it.word }
                .filter { it.length > 1 } // throughsimple（throughmany）
            
            if (useCached) {
                if (segmentCache.size > MAX_CACHE_SIZE) {
                    val keysToRemove = segmentCache.keys.take(MAX_CACHE_SIZE / 2)
                    keysToRemove.forEach { segmentCache.remove(it) }
                }
                segmentCache[text] = result
            }
            
            return result
        } catch (e: Exception) {
            AppLogger.e(TAG, "failed: ${e.message}")
            return text.split(Regex("\\s+|,|，|\\.|。"))
                .filter { it.length > 1 }
        }
    }
    
    /**
     */
    fun clearCache() {
        segmentCache.clear()
    }
    
    /**
     */
    fun calculateRelevance(text: String, keywords: List<String>): Double {
        if (text.isBlank() || keywords.isEmpty()) return 0.0
        
        val maxLength = 5000
        val textToProcess = if (text.length > maxLength) text.substring(0, maxLength) else text
        val textLower = textToProcess.lowercase()
        
        val hasDirectMatch = keywords.any { keyword -> 
            textLower.contains(keyword.lowercase()) 
        }
        
        if (!hasDirectMatch) {
            return 0.0
        }
        
        val exactMatches = keywords.count { keyword -> 
            textLower.contains(keyword.lowercase()) 
        }
        
        if (exactMatches >= keywords.size / 2 || exactMatches >= 3) {
            val quickScore = (exactMatches * 2.0) / (keywords.size * 3.0)
            return quickScore.coerceIn(0.0, 1.0)
        }
        
        val textSegments = segment(textLower)
        
        val segmentMatches = keywords.count { keyword ->
            textSegments.any { segment -> segment.contains(keyword.lowercase()) }
        }
        
        val totalScore = (exactMatches * 2.0 + segmentMatches) / (keywords.size * 3.0)
        return totalScore.coerceIn(0.0, 1.0) // willin0-1inner
    }
} 