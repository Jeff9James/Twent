package com.twent.core.chat

import android.annotation.SuppressLint
import android.content.Context
import com.twent.R
import com.twent.util.AppLogger
import com.twent.api.chat.EnhancedAIService
import com.twent.api.chat.plan.PlanModeManager
import com.twent.api.chat.brain.TwContextCompressor
import com.twent.api.chat.llmprovider.MediaLinkParser
import com.twent.api.chat.llmprovider.MediaLinkBuilder
import com.twent.core.tools.AIToolHandler
import com.twent.core.tools.MemoryQueryResultData
import com.twent.data.model.AITool
import com.twent.data.model.AttachmentInfo
import com.twent.data.model.ChatMessage
import com.twent.data.model.ToolParameter
import com.twent.data.model.FunctionType
import com.twent.data.model.PromptFunctionType
import com.twent.data.preferences.ApiPreferences
import com.twent.ui.features.chat.webview.workspace.process.WorkspaceAttachmentProcessor
import com.twent.util.ImagePoolManager
import com.twent.util.MediaPoolManager
import com.twent.util.ChatUtils
import com.twent.util.ChatMarkupRegex
import com.twent.data.model.InputProcessingState
import com.twent.util.stream.SharedStream
import com.twent.util.stream.share
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 *
 *
 */
@SuppressLint("StaticFieldLeak")
object AIMessageManager {
    private const val TAG = "AIMessageManager"
    // private const val SUMMARY_CHUNK_SIZE = 4

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private const val DEFAULT_CHAT_KEY = "__DEFAULT_CHAT__"

    private val activeEnhancedAiServiceByChatId = ConcurrentHashMap<String, EnhancedAIService>()
    private val activePlanModeManagerByChatId = ConcurrentHashMap<String, PlanModeManager>()
    // Task 5 — per-chat iterative compaction state (request-only, stored history untouched)
    private val compactionStateByChatId = ConcurrentHashMap<String, TwContextCompressor.TwCompactionState>()

    @Volatile private var lastActiveChatKey: String = DEFAULT_CHAT_KEY

    private lateinit var toolHandler: AIToolHandler
    private lateinit var context: Context
    private lateinit var apiPreferences: ApiPreferences

    fun initialize(context: Context) {
        this.context = context
        toolHandler = AIToolHandler.getInstance(context)
        apiPreferences = ApiPreferences.getInstance(context)
    }

    /**
     *
     */
    suspend fun buildUserMessageContent(
        messageText: String,
        proxySenderName: String? = null,
        attachments: List<AttachmentInfo>,
        enableMemoryQuery: Boolean,
        enableWorkspaceAttachment: Boolean = false,
        workspacePath: String? = null,
        workspaceEnv: String? = null,
        replyToMessage: ChatMessage? = null,
        enableDirectImageProcessing: Boolean = false,
        enableDirectAudioProcessing: Boolean = false,
        enableDirectVideoProcessing: Boolean = false
    ): String {
        val proxySenderTag =
            if (!proxySenderName.isNullOrBlank() &&
                !messageText.contains("<proxy_sender", ignoreCase = true)
            ) {
                val safeProxySenderName = proxySenderName.replace("\"", "'")
                "<proxy_sender name=\"$safeProxySenderName\"/>"
            } else {
                ""
            }

        val replyTag = replyToMessage?.let { message ->
            val cleanContent = message.content
                .replace(Regex("<[^>]*>"), "") // XMLtag
                .trim()
                .let { if (it.length > 100) it.take(100) + "..." else it }

            val roleName = message.roleName ?: if (message.sender == "ai") "AI" else context.getString(R.string.ai_message_user)
            val instruction = context.getString(R.string.ai_message_replying_to_previous)
            "<reply_to sender=\"${roleName}\" timestamp=\"${message.timestamp}\">${instruction}\"${cleanContent}\"</reply_to>"
        } ?: ""

        val workspaceTag = if (enableWorkspaceAttachment && !workspacePath.isNullOrBlank() && !messageText.contains("<workspace_attachment>", ignoreCase = true)) {
            try {
                val workspaceContent = WorkspaceAttachmentProcessor.generateWorkspaceAttachment(
                    context = context,
                    workspacePath = workspacePath,
                    workspaceEnv = workspaceEnv
                )
                "<workspace_attachment>$workspaceContent</workspace_attachment>"
            } catch (e: Exception) {
                AppLogger.e(TAG, "donefailed", e)
                ""
            }
        } else ""

        val attachmentTags = if (attachments.isNotEmpty()) {
            attachments.joinToString(" ") { attachment ->
                if (enableDirectImageProcessing && attachment.mimeType.startsWith("image/", ignoreCase = true)) {
                    try {
                        val imageId = ImagePoolManager.addImage(attachment.filePath)
                        MediaLinkBuilder.image(context, imageId)
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "addimagetofailed: ${attachment.filePath}", e)
                        val attributes = buildString {
                            append("id=\"${attachment.filePath}\" ")
                            append("filename=\"${attachment.fileName}\" ")
                            append("type=\"${attachment.mimeType}\"")
                            if (attachment.fileSize > 0) {
                                append(" size=\"${attachment.fileSize}\"")
                            }
                        }
                        "<attachment $attributes>${attachment.content}</attachment>"
                    }
                } else if (enableDirectAudioProcessing && attachment.mimeType.startsWith("audio/", ignoreCase = true)) {
                    try {
                        val audioId = MediaPoolManager.addMedia(attachment.filePath, attachment.mimeType)
                        if (audioId == "error") {
                            throw IllegalStateException("addMedia returned error")
                        }
                        MediaLinkBuilder.audio(context, audioId)
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "addaudiotofailed: ${attachment.filePath}", e)
                        val attributes = buildString {
                            append("id=\"${attachment.filePath}\" ")
                            append("filename=\"${attachment.fileName}\" ")
                            append("type=\"${attachment.mimeType}\"")
                            if (attachment.fileSize > 0) {
                                append(" size=\"${attachment.fileSize}\"")
                            }
                        }
                        "<attachment $attributes>${attachment.content}</attachment>"
                    }
                } else if (enableDirectVideoProcessing && attachment.mimeType.startsWith("video/", ignoreCase = true)) {
                    try {
                        val videoId = MediaPoolManager.addMedia(attachment.filePath, attachment.mimeType)
                        if (videoId == "error") {
                            throw IllegalStateException("addMedia returned error")
                        }
                        MediaLinkBuilder.video(context, videoId)
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "addvideotofailed: ${attachment.filePath}", e)
                        val attributes = buildString {
                            append("id=\"${attachment.filePath}\" ")
                            append("filename=\"${attachment.fileName}\" ")
                            append("type=\"${attachment.mimeType}\"")
                            if (attachment.fileSize > 0) {
                                append(" size=\"${attachment.fileSize}\"")
                            }
                        }
                        "<attachment $attributes>${attachment.content}</attachment>"
                    }
                } else {
                    val attributes = buildString {
                        append("id=\"${attachment.filePath}\" ")
                        append("filename=\"${attachment.fileName}\" ")
                        append("type=\"${attachment.mimeType}\"")
                        if (attachment.fileSize > 0) {
                            append(" size=\"${attachment.fileSize}\"")
                        }
                    }
                    "<attachment $attributes>${attachment.content}</attachment>"
                }
            }
        } else ""

        return listOf(proxySenderTag, messageText, attachmentTags, workspaceTag, replyTag)
            .filter { it.isNotBlank() }
            .joinToString(" ")
    }

    /**
     *
     * @param enhancedAiService AIserviceinstance。
     * @param chatId chatID。
     * @param enableThinking yesnoenablethinking process。
     * @param characterName rolename，used fornotify。
     * @param avatarUri roleavatarURI，used fornotify。
     */
    suspend fun sendMessage(
        enhancedAiService: EnhancedAIService,
        chatId: String? = null,
        messageContent: String,
        chatHistory: List<ChatMessage>,
        workspacePath: String?,
        promptFunctionType: PromptFunctionType,
        functionType: FunctionType = FunctionType.CHAT, // addfunctionTypeparameterswithsupportUI Agentmode
        enableThinking: Boolean,
        thinkingGuidance: Boolean,
        enableMemoryQuery: Boolean,
        maxTokens: Int,
        tokenUsageThreshold: Double,
        onNonFatalError: suspend (error: String) -> Unit,
        onTokenLimitExceeded: (suspend () -> Unit)? = null,
        characterName: String? = null,
        avatarUri: String? = null,
        roleCardId: String,
        proxySenderName: String? = null,
        brainSystemPrompt: String? = null
    ): SharedStream<String> {
        val chatKey = chatId ?: DEFAULT_CHAT_KEY
        lastActiveChatKey = chatKey
        activeEnhancedAiServiceByChatId[chatKey] = enhancedAiService

        val memory = getMemoryFromMessages(chatHistory)

        val isDeepSearchEnabled = apiPreferences.enableAiPlanningFlow.first()

        return withContext(Dispatchers.IO) {
            val maxImageHistoryUserTurns = apiPreferences.maxImageHistoryUserTurnsFlow.first()
            val maxMediaHistoryUserTurns = apiPreferences.maxMediaHistoryUserTurnsFlow.first()

            val memoryAfterImageLimit = limitImageLinksInChatHistory(memory, maxImageHistoryUserTurns)
            val memoryForRequest = limitMediaLinksInChatHistory(memoryAfterImageLimit, maxMediaHistoryUserTurns)
            // Task 5 — phased context compaction (hermes select_context semantics:
            // request-only, stored history untouched). maxTokens==0 means the user
            // disabled summaries → prune-only, never summarize.
            val memoryCompacted = runCatching {
                val thresholdTokens = if (maxTokens > 0) {
                    (maxTokens * tokenUsageThreshold).toInt()
                } else {
                    Int.MAX_VALUE
                }
                TwContextCompressor.maybeCompact(
                    state = compactionStateByChatId.getOrPut(chatKey) {
                        TwContextCompressor.TwCompactionState()
                    },
                    messages = memoryForRequest,
                    thresholdTokens = thresholdTokens,
                    summarize = { middle -> enhancedAiService.summarizeMiddleTurns(middle) }
                ).messages
            }.getOrElse { memoryForRequest }
            val beforeImageLinkCount = memory.count { (_, content) -> MediaLinkParser.hasImageLinks(content) }
            val afterImageLinkCount = memoryForRequest.count { (_, content) -> MediaLinkParser.hasImageLinks(content) }
            if (beforeImageLinkCount != afterImageLinkCount) {
                AppLogger.d(
                    TAG,
                    "historyimage: limit=$maxImageHistoryUserTurns, before=$beforeImageLinkCount, after=$afterImageLinkCount"
                )
            }

            val beforeMediaLinkCount = memory.count { (_, content) -> MediaLinkParser.hasMediaLinks(content) }
            val afterMediaLinkCount = memoryForRequest.count { (_, content) -> MediaLinkParser.hasMediaLinks(content) }
            if (beforeMediaLinkCount != afterMediaLinkCount) {
                AppLogger.d(
                    TAG,
                    "historyvideo: limit=$maxMediaHistoryUserTurns, before=$beforeMediaLinkCount, after=$afterMediaLinkCount"
                )
            }

            if (isDeepSearchEnabled) {
                val planModeManager = PlanModeManager(context, enhancedAiService)

                val shouldUseDeepSearch = planModeManager.shouldUseDeepSearchMode(messageContent)

                if (shouldUseDeepSearch) {
                    activePlanModeManagerByChatId[chatKey] = planModeManager
                    AppLogger.d(TAG, "enabledeepmodeprocessmessage")

                    enhancedAiService.setInputProcessingState(
                        InputProcessingState.ExecutingPlan(context.getString(R.string.ai_message_executing_deep_search))
                    )

                    return@withContext planModeManager.executeDeepSearchMode(
                        userMessage = messageContent,
                        chatHistory = memoryCompacted,
                        workspacePath = workspacePath,
                        maxTokens = maxTokens,
                        tokenUsageThreshold = tokenUsageThreshold,
                        onNonFatalError = onNonFatalError
                    ).share(
                        scope = scope,
                        onComplete = {
                            activePlanModeManagerByChatId.remove(chatKey)
                            activeEnhancedAiServiceByChatId.remove(chatKey)
                        }
                    )
                } else {
                    activePlanModeManagerByChatId.remove(chatKey)
                    AppLogger.d(TAG, "messagenotdeepmode，usingnormalmode")
                }
            } else {
                activePlanModeManagerByChatId.remove(chatKey)
            }

            val disableStreamOutput = apiPreferences.disableStreamOutputFlow.first()
            val enableStream = !disableStreamOutput

            // usingnormalmode
            enhancedAiService.sendMessage(
                message = messageContent,
                chatId = chatId,
                chatHistory = memoryCompacted, // Compacted (request-only) history
                workspacePath = workspacePath,
                functionType = functionType, // functionTypeparameterswithsupportUI Agentmode
                promptFunctionType = promptFunctionType,
                enableThinking = enableThinking,
                thinkingGuidance = thinkingGuidance,
                enableMemoryQuery = enableMemoryQuery,
                maxTokens = maxTokens,
                tokenUsageThreshold = tokenUsageThreshold,
                onNonFatalError = onNonFatalError,
                onTokenLimitExceeded = onTokenLimitExceeded, // callback
                characterName = characterName,
                avatarUri = avatarUri,
                roleCardId = roleCardId,
                proxySenderName = proxySenderName,
                stream = enableStream,
                brainSystemPrompt = brainSystemPrompt
            ).share(
                scope = scope,
                onComplete = {
                    activePlanModeManagerByChatId.remove(chatKey)
                    activeEnhancedAiServiceByChatId.remove(chatKey)
                }
            )
        }
    }

    private fun limitMediaLinksInChatHistory(
        history: List<Pair<String, String>>,
        keepLastUserMediaTurns: Int
    ): List<Pair<String, String>> {
        val limit = keepLastUserMediaTurns.coerceAtLeast(0)
        val totalUserTurns = history.count { (role, _) -> role == "user" }
        val keepFromTurn = (totalUserTurns - limit).coerceAtLeast(0)

        var currentUserTurnIndex = -1
        return history.map { (role, content) ->
            if (role == "user") {
                currentUserTurnIndex += 1
            }

            val shouldKeepMedia = limit > 0 && currentUserTurnIndex >= keepFromTurn
            if (!shouldKeepMedia && MediaLinkParser.hasMediaLinks(content)) {
                val removed = MediaLinkParser.removeMediaLinks(content).trim()
                role to (removed.ifBlank { context.getString(R.string.ai_message_media_omitted) })
            } else {
                role to content
            }
        }
    }

    private fun limitImageLinksInChatHistory(
        history: List<Pair<String, String>>,
        keepLastUserImageTurns: Int
    ): List<Pair<String, String>> {
        val limit = keepLastUserImageTurns.coerceAtLeast(0)
        val totalUserTurns = history.count { (role, _) -> role == "user" }
        val keepFromTurn = (totalUserTurns - limit).coerceAtLeast(0)

        var currentUserTurnIndex = -1
        return history.map { (role, content) ->
            if (role == "user") {
                currentUserTurnIndex += 1
            }

            val shouldKeepImages = limit > 0 && currentUserTurnIndex >= keepFromTurn
            if (!shouldKeepImages && MediaLinkParser.hasImageLinks(content)) {
                val removed = MediaLinkParser.removeImageLinks(content).trim()
                role to (removed.ifBlank { context.getString(R.string.ai_message_image_omitted) })
            } else {
                role to content
            }
        }
    }

    /**
     */
    fun cancelCurrentOperation() {
        cancelOperation(lastActiveChatKey)
    }

    fun cancelOperation(chatId: String) {
        val chatKey = chatId.ifBlank { DEFAULT_CHAT_KEY }
        AppLogger.d(TAG, "requestcancelAI: chatId=$chatKey")

        activePlanModeManagerByChatId.remove(chatKey)?.let {
            AppLogger.d(TAG, "currentlycancelmode: chatId=$chatKey")
            it.cancel()
        }

        activeEnhancedAiServiceByChatId.remove(chatKey)?.let {
            AppLogger.d(TAG, "currentlycancel EnhancedAIService chat: chatId=$chatKey")
            it.cancelConversation()
        }

        AppLogger.d(TAG, "AIcancelrequestalreadysend: chatId=$chatKey")
    }

    fun cancelAllOperations() {
        AppLogger.d(TAG, "requestcancelAI...")
        val keys = (activeEnhancedAiServiceByChatId.keys + activePlanModeManagerByChatId.keys).toSet()
        keys.forEach { cancelOperation(it) }
        AppLogger.d(TAG, "AIcancelrequestalreadysend。")
    }

    /**
     *
     * @param enhancedAiService AIserviceinstance。
     */
    suspend fun summarizeMemory(
        enhancedAiService: EnhancedAIService,
        messages: List<ChatMessage>,
        autoContinue: Boolean = false
    ): ChatMessage? {
        val lastSummaryIndex = messages.indexOfLast { it.sender == "summary" }
        val previousSummary = if (lastSummaryIndex != -1) messages[lastSummaryIndex].content.trim() else null

        val messagesToSummarize = when {
            lastSummaryIndex == -1 -> messages.filter { it.sender == "user" || it.sender == "ai" }
            else -> messages.subList(lastSummaryIndex + 1, messages.size)
                .filter { it.sender == "user" || it.sender == "ai" }
        }

        if (messagesToSummarize.isEmpty()) {
            AppLogger.d(TAG, "newmessageneedwantend")
            return null
        }

        val memoryTagRegex = Regex("<memory>.*?</memory>", RegexOption.DOT_MATCHES_ALL)
        val conversationReviewEntries = mutableListOf<Pair<String, String>>()
        fun normalizeForReview(text: String): String {
            return text
                .replace("\r\n", "\n")
                .replace("\r", "\n")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        fun condenseHeadTail(text: String, headChars: Int, tailChars: Int): String {
            val normalized = normalizeForReview(text)
            val head = headChars.coerceAtLeast(0)
            val tail = tailChars.coerceAtLeast(0)
            val minTotal = head + tail
            if (normalized.length <= minTotal + 3) return normalized
            if (head == 0 && tail == 0) return "..."
            if (head == 0) return "..." + normalized.takeLast(tail)
            if (tail == 0) return normalized.take(head) + "..."
            return normalized.take(head) + "..." + normalized.takeLast(tail)
        }

        fun stripMediaLinksForAssistant(text: String): String {
            var cleaned = text
            val removedImages = MediaLinkParser.hasImageLinks(cleaned)
            if (removedImages) {
                cleaned = MediaLinkParser.removeImageLinks(cleaned)
            }
            val removedMedia = MediaLinkParser.hasMediaLinks(cleaned)
            if (removedMedia) {
                cleaned = MediaLinkParser.removeMediaLinks(cleaned)
            }
            cleaned = cleaned.trim()
            if (cleaned.isBlank()) {
                return when {
                    removedImages -> context.getString(R.string.ai_message_image_omitted)
                    removedMedia -> context.getString(R.string.ai_message_media_omitted)
                    else -> ""
                }
            }
            return cleaned
        }

        fun pruneUserMessageForReview(text: String): String {
            val removedLargeTags = text
                .replace(
                    Regex("<workspace_attachment>[\\s\\S]*?</workspace_attachment>", RegexOption.DOT_MATCHES_ALL),
                    context.getString(R.string.ai_message_workspace_omitted)
                )
                .replace(
                    Regex("<attachment[\\s\\S]*?</attachment>", RegexOption.DOT_MATCHES_ALL),
                    context.getString(R.string.ai_message_attachment_omitted)
                )
                .replace(
                    Regex("<reply_to[\\s\\S]*?</reply_to>", RegexOption.DOT_MATCHES_ALL),
                    context.getString(R.string.ai_message_reply_omitted)
                )

            return ChatMarkupRegex.toolResultTagWithAttrs.replace(removedLargeTags) { mr ->
                val attrs = mr.groupValues.getOrNull(1) ?: ""
                val name = ChatMarkupRegex.nameAttr
                    .find(attrs)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.ifBlank { null }
                if (name != null) {
                    context.getString(R.string.ai_message_tool_result_omitted, name)
                } else {
                    context.getString(R.string.ai_message_tool_result_omitted_short)
                }
            }
        }

        fun condenseUserForReview(text: String): String {
            val pruned = pruneUserMessageForReview(text)
            return condenseHeadTail(pruned, headChars = 60, tailChars = 20)
        }

        fun condenseAssistantForReview(text: String): String {
            val cleaned = ChatUtils.removeThinkingContent(text)
            val normalized = normalizeForReview(cleaned)
            if (normalized.isBlank()) return "[Empty]"

            data class Segment(
                val kind: String,
                val raw: String,
                val toolName: String? = null,
                val status: String? = null
            )

            val blockRegex = ChatMarkupRegex.toolOrToolResultBlock
            val nameAttrRegex = ChatMarkupRegex.nameAttr
            val statusAttrRegex = ChatMarkupRegex.statusAttr

            val segments = mutableListOf<Segment>()
            var lastEnd = 0
            for (m in blockRegex.findAll(normalized)) {
                val start = m.range.first
                val endExclusive = m.range.last + 1
                if (start > lastEnd) {
                    segments.add(Segment(kind = "text", raw = normalized.substring(lastEnd, start)))
                }

                val block = m.value
                if (block.trimStart().startsWith("<tool", ignoreCase = true)) {
                    val toolName = m.groupValues.getOrNull(2)?.ifBlank { null } ?: "tool"
                    segments.add(Segment(kind = "tool", raw = block, toolName = toolName))
                } else {
                    val attrs = m.groupValues.getOrNull(4) ?: ""
                    val toolName = nameAttrRegex.find(attrs)?.groupValues?.getOrNull(1)?.ifBlank { null } ?: "tool"
                    val status = statusAttrRegex.find(attrs)?.groupValues?.getOrNull(1)?.ifBlank { null }
                    segments.add(Segment(kind = "tool_result", raw = block, toolName = toolName, status = status))
                }

                lastEnd = endExclusive
            }
            if (lastEnd < normalized.length) {
                segments.add(Segment(kind = "text", raw = normalized.substring(lastEnd)))
            }

            val cleanedSegments = segments
                .mapNotNull { seg ->
                    when (seg.kind) {
                        "text" -> {
                            val stripped = seg.raw.replace(Regex("<[^>]*>"), " ").trim()
                            if (stripped.isBlank()) null else seg.copy(raw = stripped)
                        }
                        else -> seg
                    }
                }
                .toMutableList()

            val maxSegments = 13
            if (cleanedSegments.size > maxSegments) {
                val head = cleanedSegments.take(6)
                val tail = cleanedSegments.takeLast(5)
                val omitted = (cleanedSegments.size - head.size - tail.size).coerceAtLeast(0)
                cleanedSegments.clear()
                cleanedSegments.addAll(head)
                cleanedSegments.add(Segment(kind = "text", raw = context.getString(R.string.ai_message_omitted_segment, omitted) ) )
                cleanedSegments.addAll(tail)
            }

            val lastTextIndex = cleanedSegments.indexOfLast { it.kind == "text" }
            val parts = cleanedSegments.mapIndexedNotNull { index, seg ->
                when (seg.kind) {
                    "text" -> {
                        val headChars = if (index == lastTextIndex) 60 else 24
                        val tailChars = if (index == lastTextIndex) 24 else 12
                        condenseHeadTail(seg.raw, headChars = headChars, tailChars = tailChars).takeIf { it.isNotBlank() }
                    }
                    "tool" -> context.getString(R.string.ai_message_tool_start, seg.toolName ?: "tool")
                    "tool_result" -> {
                        val s = seg.status?.lowercase()
                        val statusText = when {
                            s == null -> ""
                            s == "success" -> context.getString(R.string.ai_message_success)
                            s == "error" -> context.getString(R.string.ai_message_failure)
                            else -> s
                        }
                        val name = seg.toolName ?: "tool"
                        if (statusText.isBlank()) {
                            context.getString(R.string.ai_message_result_omitted, name)
                        } else {
                            context.getString(R.string.ai_message_result_omitted_with_status, name, statusText)
                        }
                    }
                    else -> null
                }
            }

            val combined = parts.joinToString(" ").trim()
            return if (combined.isBlank()) "[Empty]" else combined
        }

        val conversationToSummarize = messagesToSummarize.mapIndexed { index, message ->
            val role = if (message.sender == "user") "user" else "assistant"
            val cleanedContent = if (role == "user") {
                message.content.replace(memoryTagRegex, "").trim()
            } else {
                stripMediaLinksForAssistant(message.content)
            }
            if (cleanedContent.isNotBlank()) {
                val displayContent =
                    if (role == "assistant") condenseAssistantForReview(cleanedContent) else condenseUserForReview(cleanedContent)
                conversationReviewEntries.add(role to displayContent)
            }
            Pair(role, "#${index + 1}: $cleanedContent")
        }

        return try {
            AppLogger.d(TAG, "startusingAIdonechatend：end ${messagesToSummarize.size} itemmessage")
            val summary = enhancedAiService.generateSummary(conversationToSummarize, previousSummary)
            AppLogger.d(TAG, "AIdoneenddone: ${summary.take(50)}...")

            if (summary.isBlank()) {
                AppLogger.e(TAG, "AIdoneendcontentfornull，nextend")
                null
            } else {
                val trimmedSummary = summary.trim()
                val summaryWithQuotes = buildString {
                    append(trimmedSummary)
                    if (conversationReviewEntries.isNotEmpty()) {
                        append(context.getString(R.string.ai_message_dialogue_review))
                        conversationReviewEntries.forEach { (role, content) ->
                            append("- ")
                            append(if (role == "user") context.getString(R.string.ai_message_user_label) else "AI")
                            append(": ")
                            append(content)
                            append("\n")
                        }
                    }
                }.trimEnd()

                val finalSummary = if (autoContinue) {
                    context.getString(R.string.ai_message_continue_task_if_complete, summaryWithQuotes)
                } else {
                    summaryWithQuotes
                }
                
                ChatMessage(
                    sender = "summary",
                    content = finalSummary,
                    timestamp = System.currentTimeMillis(),
                    roleName = "system" // endmessagerole
                )
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) {
                throw e
            }
            AppLogger.e(TAG, "AIdoneendthroughmediumexception", e)
            throw e
        }
    }

    /**
     *
     */
    fun shouldGenerateSummary(
        messages: List<ChatMessage>,
        currentTokens: Int,
        maxTokens: Int,
        tokenUsageThreshold: Double,
        enableSummary: Boolean,
        enableSummaryByMessageCount: Boolean,
        summaryMessageCountThreshold: Int
    ): Boolean {
        if (!enableSummary) {
            return false
        }

        if (maxTokens > 0) {
            val usageRatio = currentTokens.toDouble() / maxTokens.toDouble()
            if (usageRatio >= tokenUsageThreshold) {
                AppLogger.d(TAG, "Token usage ($usageRatio) exceeds threshold ($tokenUsageThreshold). Triggering summary.")
                return true
            }
        }

        if (enableSummaryByMessageCount) {
            val lastSummaryIndex = messages.indexOfLast { it.sender == "summary" }
            val relevantMessages = if (lastSummaryIndex != -1) {
                messages.subList(lastSummaryIndex + 1, messages.size)
            } else {
                messages
            }
            val userAiMessagesSinceLastSummary = relevantMessages.count { it.sender == "user"}

            if (userAiMessagesSinceLastSummary >= summaryMessageCountThreshold) {
                AppLogger.d(TAG, "upnextendbacknewmessagetovalue ($userAiMessagesSinceLastSummary)，doneend.")
                return true
            }
        }

        AppLogger.d(TAG, "nottodoneenditemitem. Tokenusing: ${if (maxTokens > 0) currentTokens.toDouble() / maxTokens else 0.0}")
        return false
    }

    /**
     *
     */
    fun getMemoryFromMessages(messages: List<ChatMessage>): List<Pair<String, String>> {
        val lastSummaryIndex = messages.indexOfLast { it.sender == "summary" }
        val relevantMessages = if (lastSummaryIndex != -1) {
            messages.subList(lastSummaryIndex, messages.size)
        } else {
            messages
        }
        return relevantMessages
            .filter { it.sender == "user" || it.sender == "ai" || it.sender == "summary" }
            .map {
                val role = if (it.sender == "ai") "assistant" else "user" // "summary" is treated as user-side context
                Pair(role, it.content)
            }
    }
} 