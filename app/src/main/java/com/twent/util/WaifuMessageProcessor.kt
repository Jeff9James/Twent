package com.twent.util

import android.content.Context
import com.twent.data.repository.CustomEmojiRepository
import com.twent.util.markdown.MarkdownProcessorType
import com.twent.util.markdown.NestedMarkdownProcessor
import com.twent.util.stream.splitBy as streamSplitBy
import com.twent.util.stream.stream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Waifumodemessagehandler
 */
object WaifuMessageProcessor {
    
    private var context: Context? = null
    private var customEmojiRepository: CustomEmojiRepository? = null
    
    /**
     */
    fun initialize(appContext: Context) {
        context = appContext.applicationContext
        customEmojiRepository = CustomEmojiRepository.getInstance(appContext)
    }
    
    /**
     */
    fun splitMessageBySentences(content: String, removePunctuation: Boolean = false): List<String> {
        if (content.isBlank()) return emptyList()

        val markdownEntityRegex = Regex("""!?\[[^\]]*?\]\([^)]*?\)""")
        val entities = mutableListOf<String>()
        val placeholderPrefix = "{MDENTITY:"
        val placeholderSuffix = "}"

        var entityIndex = 0
        val contentWithPlaceholders = markdownEntityRegex.replace(content) {
            val placeholder = "$placeholderPrefix${entityIndex++}$placeholderSuffix"
            entities.add(it.value)
            placeholder
        }
        
        val segments = splitIntoSegments(contentWithPlaceholders)

        val resultWithPlaceholders = mutableListOf<String>()

        for (segment in segments) {
            if (segment.isProtected) {
                val block = segment.content.trim('\n', '\r')
                if (block.isNotBlank()) {
                    resultWithPlaceholders.add(block)
                }
                continue
            }

            val separatedContent = separateEmotionAndText(segment.content)

            for (item in separatedContent) {
                if (item.startsWith("![")) {
                    resultWithPlaceholders.add(item)
                    continue
                }

                val cleanedContent = cleanContentForWaifu(item)

                if (cleanedContent.isBlank()) continue

                val splitRegex =
                    Regex("(?<=[。！？~～])|(?<=[.!?]{1}(?![.]))|(?<=\\.{3})|(?<=[…](?![…]))")

                com.twent.util.AppLogger.d(
                    "WaifuMessageProcessor",
                    "correct: $splitRegex"
                )
                com.twent.util.AppLogger.d(
                    "WaifuMessageProcessor",
                    "content: '$cleanedContent'"
                )

                var sentences =
                    cleanedContent.split(splitRegex)
                        .filter { it.isNotBlank() }
                        .map { it.trim() }

                if (removePunctuation) {
                    sentences =
                        sentences
                            .map { sentence ->
                                if (sentence.endsWith("...")) {
                                    sentence.trim()
                                } else {
                                    sentence.replace(Regex("[。！？.!?]+$"), "").trim()
                                }
                            }
                            .filter { it.isNotBlank() }
                }

                resultWithPlaceholders.addAll(sentences)
            }
        }
        
        val mergedResultWithPlaceholders = mutableListOf<String>()
        if (resultWithPlaceholders.isNotEmpty()) {
            mergedResultWithPlaceholders.add(resultWithPlaceholders[0])
            for (i in 1 until resultWithPlaceholders.size) {
                val currentSentence = resultWithPlaceholders[i]
                val trimmedSentence = currentSentence.trim()
                if (trimmedSentence.isNotEmpty() && trimmedSentence.matches(Regex("^[。！？~～.!?…]+$"))) {
                    val lastIndex = mergedResultWithPlaceholders.size - 1
                    val lastSentence = mergedResultWithPlaceholders[lastIndex]
                    if (!lastSentence.contains('\n') && !lastSentence.contains('\r')) {
                        mergedResultWithPlaceholders[lastIndex] = lastSentence + currentSentence
                    } else {
                        mergedResultWithPlaceholders.add(currentSentence)
                    }
                } else {
                    mergedResultWithPlaceholders.add(currentSentence)
                }
            }
        }
        
        val finalResult = mergedResultWithPlaceholders.map { sentence ->
            var currentSentence = sentence
            val placeholderRegex =
                Regex(
                    "${Regex.escape(placeholderPrefix)}(\\d+)${Regex.escape(placeholderSuffix)}"
                )
            
            while (placeholderRegex.containsMatchIn(currentSentence)) {
                currentSentence = placeholderRegex.replace(currentSentence) { matchResult ->
                    val index = matchResult.groupValues[1].toInt()
                    
                    if (index < entities.size) {
                        entities[index]
                    } else {
                        matchResult.value // upnotwill，forsafetime
                    }
                }
            }
            currentSentence
        }

        com.twent.util.AppLogger.d("WaifuMessageProcessor", "out${finalResult.size}result")
        
        return finalResult
    }
    
    /**
     */
    fun cleanContentForWaifu(content: String): String {
        return content
            .replace(ChatMarkupRegex.statusTag, "")
            .replace(ChatMarkupRegex.statusSelfClosingTag, "")
            .replace(ChatMarkupRegex.thinkTag, "")
            .replace(ChatMarkupRegex.thinkSelfClosingTag, "")
            .replace(ChatMarkupRegex.searchTag, "")
            .replace(ChatMarkupRegex.searchSelfClosingTag, "")
            .replace(ChatMarkupRegex.toolTag, "")
            .replace(ChatMarkupRegex.toolSelfClosingTag, "")
            .replace(ChatMarkupRegex.toolResultTag, "")
            .replace(ChatMarkupRegex.toolResultSelfClosingTag, "")
            .replace(ChatMarkupRegex.emotionTag, "")
            
            .replace(Regex("!?\\[(.*?)\\]\\(.*?\\)"), "$1")
            .replace(Regex("^#+\\s*", RegexOption.MULTILINE), "")
            .replace(Regex("^>\\s*", RegexOption.MULTILINE), "")
            .replace(Regex("^[\\*\\-\\+]\\s+", RegexOption.MULTILINE), "")
            .replace(Regex("^\\d+\\.\\s+", RegexOption.MULTILINE), "")
            .replace(Regex("```[a-zA-Z]*\\n?|\\n?```"), "")
            .replace(Regex("(\\*\\*\\*|___)(.+?)\\1"), "$2") // 
            .replace(Regex("(\\*\\*|__(?!MD_ENTITY__))(.+?)\\1"), "$2") //  ()
            .replace(Regex("(\\*|_)(.+?)\\1"), "$2")        // 
            .replace(Regex("~~(.+?)~~"), "$1")              // delete
            .replace(Regex("`(.+?)`"), "$1")
            .replace(Regex("^[-_*]{3,}\\s*$", RegexOption.MULTILINE), "")
            
            .replace(ChatMarkupRegex.anyXmlTag, "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
    

    
    /**
     */
    fun calculateSentenceDelay(characterCount: Int, baseDelayMs: Long): Long {
        val baseDelay = characterCount * baseDelayMs
        
        
        val minDelay = 300L
        val maxDelay = 3000L
        
        val adjustedDelay = when {
            characterCount <= 5 -> minDelay
            baseDelay > maxDelay -> maxDelay
            else -> baseDelay
        }
        
        val variance = (adjustedDelay * 0.2).toLong()
        val randomAdjustment = (-variance..variance).random()
        
        return (adjustedDelay + randomAdjustment).coerceAtLeast(minDelay)
    }
    
    private data class Segment(val content: String, val isProtected: Boolean)

    private fun splitIntoSegments(content: String): List<Segment> {
        if (content.isEmpty()) return listOf(Segment(content = "", isProtected = false))

        val segments = mutableListOf<Segment>()

        runBlocking {
            content.stream()
                .streamSplitBy(NestedMarkdownProcessor.getBlockPlugins())
                .collect { blockGroup ->
                    val blockType = NestedMarkdownProcessor.getTypeForPlugin(blockGroup.tag)
                    val sb = StringBuilder()
                    blockGroup.stream.collect { sb.append(it) }
                    val block = sb.toString()
                    if (block.isEmpty()) return@collect

                    val isProtected =
                        when (blockType) {
                            MarkdownProcessorType.CODE_BLOCK,
                            MarkdownProcessorType.TABLE -> true
                            else -> false
                        }

                    segments.add(Segment(content = block, isProtected = isProtected))
                }
        }

        return segments
    }
    
    /**
     * @param content messagecontent
     */
    fun shouldSplitMessage(content: String): Boolean {
        if (content.isBlank()) return false

        val segments = splitIntoSegments(content)
        val protectedCount = segments.count { it.isProtected && it.content.isNotBlank() }
        if (protectedCount > 0) {
            val hasUnprotected = segments.any { !it.isProtected && it.content.isNotBlank() }
            if (protectedCount > 1 || hasUnprotected) return true
            return false
        }
        
        val hasEmotionTags = content.contains(Regex("<emotion[^>]*>.*?</emotion>"))
        
        // firstcleanupcontent
        val cleanedContent = cleanContentForWaifu(content)
        if (cleanedContent.isBlank()) return false
        
        val hasSentenceEnders = cleanedContent.contains(Regex("[。！？.!?~～…]|\\Q...\\E"))
        
        val isLongEnough = cleanedContent.length >= 10
        
        val sentences = splitMessageBySentences(content, removePunctuation = false) // insideoriginalcontent，becausesplitMessageBySentencesinternalwillcleanup
        val hasMultipleSentences = sentences.size > 1
        
        val shouldSplit = hasEmotionTags || (hasSentenceEnders && isLongEnough && hasMultipleSentences)
        
        // adddebuglog
        com.twent.util.AppLogger.d("WaifuMessageProcessor", 
            "shouldSplitMessage - including: $hasEmotionTags, : ${sentences.size}, result: $shouldSplit")
        
        return shouldSplit
    }
    
    /**
     */
    fun processEmotionTags(content: String): String {
        if (content.isBlank()) return content
        
        val emotionRegex = Regex("<emotion>([^<]+)</emotion>")
        
        return emotionRegex.replace(content) { matchResult ->
            val emotion = matchResult.groupValues[1].trim()
            val emojiPath = getRandomEmojiPath(emotion)
            
            if (emojiPath != null) {
                val imageUrl = if (emojiPath.startsWith("/")) {
                    val encodedPath = emojiPath.replace(" ", "%20").replace("(", "%28").replace(")", "%29")
                    "file://$encodedPath"
                } else {
                    val encodedPath = emojiPath.replace(" ", "%20").replace("(", "%28").replace(")", "%29")
                    "file:///android_asset/emoji/$encodedPath"
                }
                "![$emotion]($imageUrl)"
            } else {
                matchResult.value
            }
        }
    }
    
    /**
     */
    fun separateEmotionAndText(content: String): List<String> {
        if (content.isBlank()) return listOf(content)
        
        val result = mutableListOf<String>()
        val emotionRegex = Regex("<emotion>([^<]+)</emotion>")
        
        val matches = emotionRegex.findAll(content)
        var lastEnd = 0
        
        for (match in matches) {
            val beforeText = content.substring(lastEnd, match.range.first).trim()
            if (beforeText.isNotEmpty()) {
                result.add(beforeText)
            }
            
            // processemotiontag
            val emotion = match.groupValues[1].trim()
            val emojiPath = getRandomEmojiPath(emotion)
            
            if (emojiPath != null) {
                val imageUrl = if (emojiPath.startsWith("/")) {
                    val encodedPath = emojiPath.replace(" ", "%20").replace("(", "%28").replace(")", "%29")
                    "file://$encodedPath"
                } else {
                    val encodedPath = emojiPath.replace(" ", "%20").replace("(", "%28").replace(")", "%29")
                    "file:///android_asset/emoji/$encodedPath"
                }
                result.add("![$emotion]($imageUrl)")
            }
            
            lastEnd = match.range.last + 1
        }
        
        val afterText = content.substring(lastEnd).trim()
        if (afterText.isNotEmpty()) {
            result.add(afterText)
        }
        
        if (result.isEmpty()) {
            result.add(content)
        }
        
        com.twent.util.AppLogger.d("WaifuMessageProcessor", "andtext: ${result.size}")
        return result
    }
    
    /**
     */
    private fun getRandomEmojiPath(emotion: String): String? {
        try {
            val customEmoji = try {
                customEmojiRepository?.let { repo ->
                    runBlocking {
                        val emojis = repo.getEmojisForCategory(emotion).first()
                        if (emojis.isNotEmpty()) {
                            val randomEmoji = emojis.random()
                            val file = repo.getEmojiFile(randomEmoji)
                            if (file.exists()) {
                                com.twent.util.AppLogger.d("WaifuMessageProcessor", "usingcustom: ${file.absolutePath}")
                                return@runBlocking file.absolutePath
                            }
                        }
                        null
                    }
                }
            } catch (e: Exception) {
                com.twent.util.AppLogger.e("WaifuMessageProcessor", "customfailed", e)
                null
            }
            
            if (customEmoji != null) {
                return customEmoji
            }
            
            com.twent.util.AppLogger.w("WaifuMessageProcessor", "incustommediumnottopairat '$emotion' ")
            return null
            
        } catch (e: Exception) {
            com.twent.util.AppLogger.e("WaifuMessageProcessor", "getimagefailed: $emotion", e)
            return null
        }
    }
} 