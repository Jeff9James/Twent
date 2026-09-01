package com.twent.api.chat.enhance

import android.content.Context
import com.twent.util.AppLogger
import com.twent.core.config.SystemPromptConfig
import com.twent.R
import com.twent.core.tools.AIToolHandler
import com.twent.core.tools.packTool.PackageManager
import com.twent.data.model.AITool
import com.twent.data.model.FunctionType
import com.twent.data.model.PreferenceProfile
import com.twent.data.model.ToolParameter
import com.twent.core.tools.UIPageResultData
import com.twent.core.tools.SimplifiedUINode
import com.twent.core.config.FunctionalPrompts
import com.twent.data.preferences.ApiPreferences
import com.twent.data.preferences.DisplayPreferencesManager
import com.twent.data.preferences.WaifuPreferences
import com.twent.data.preferences.CharacterCardManager
import com.twent.data.model.PromptFunctionType
import com.twent.data.preferences.PromptTagManager
import com.twent.data.preferences.preferencesManager
import com.twent.util.ChatUtils
import com.twent.core.tools.ToolProgressBus
import com.twent.util.streamnative.NativeXmlSplitter
import com.github.difflib.DiffUtils
import com.github.difflib.UnifiedDiffUtils
import java.util.Calendar
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import com.twent.core.tools.ComputerDesktopActionResultData
import com.twent.util.LocaleUtils
import com.twent.api.chat.enhance.MultiServiceManager
import com.twent.data.repository.CustomEmojiRepository
import com.twent.api.chat.llmprovider.MediaLinkBuilder

class ConversationService(
    private val context: Context,
    private val customEmojiRepository: CustomEmojiRepository
    ) {

    companion object {
        private const val TAG = "ConversationService"
    }

    private val apiPreferences = ApiPreferences.getInstance(context)
    private val displayPreferencesManager = DisplayPreferencesManager.getInstance(context)
    private val waifuPreferences = WaifuPreferences.getInstance(context)
    private val characterCardManager = CharacterCardManager.getInstance(context)
    private val userPreferencesManager = preferencesManager
    private val conversationMutex = Mutex()

    /**
     */
    suspend fun generateSummary(
            messages: List<Pair<String, String>>,
            multiServiceManager: MultiServiceManager
    ): String {
        return generateSummary(messages, null, multiServiceManager)
    }

    /**
     */
    suspend fun generateSummary(
            messages: List<Pair<String, String>>,
            previousSummary: String?,
            multiServiceManager: MultiServiceManager
    ): String {
        try {
            val useEnglish = LocaleUtils.getCurrentLanguage(context).lowercase().startsWith("en")
            val systemPrompt = FunctionalPrompts.buildSummarySystemPrompt(previousSummary, useEnglish)

            val finalMessages = listOf(Pair("system", systemPrompt)) + messages

            // Get all model parameters from preferences (with enabled state)
            val modelParameters = multiServiceManager.getModelParametersForFunction(FunctionType.SUMMARY)

            val summaryService = multiServiceManager.getServiceForFunction(FunctionType.SUMMARY)

            val contentBuilder = StringBuilder()

            ToolProgressBus.update(
                ToolProgressBus.SUMMARY_PROGRESS_TOOL_NAME,
                0.05f,
                context.getString(R.string.conversation_summary_preparing)
            )

            data class Stage(
                val matchers: List<(String) -> Boolean>,
                val progress: Float,
                val message: String
            )

            val stages = listOf(
                Stage(
                    matchers = listOf({ it.contains(FunctionalPrompts.SUMMARY_MARKER_EN) || it.contains(FunctionalPrompts.SUMMARY_MARKER_CN) }),
                    progress = 0.20f,
                    message = context.getString(R.string.conversation_summary_writing_title)
                ),
                Stage(
                    matchers = listOf({ it.contains(FunctionalPrompts.SUMMARY_SECTION_CORE_TASK_EN) || it.contains(FunctionalPrompts.SUMMARY_SECTION_CORE_TASK_CN) }),
                    progress = 0.40f,
                    message = context.getString(R.string.conversation_summary_core_task)
                ),
                Stage(
                    matchers = listOf({ it.contains(FunctionalPrompts.SUMMARY_SECTION_INTERACTION_EN) || it.contains(FunctionalPrompts.SUMMARY_SECTION_INTERACTION_CN) }),
                    progress = 0.55f,
                    message = context.getString(R.string.conversation_summary_interaction)
                ),
                Stage(
                    matchers = listOf({ it.contains(FunctionalPrompts.SUMMARY_SECTION_PROGRESS_EN) || it.contains(FunctionalPrompts.SUMMARY_SECTION_PROGRESS_CN) }),
                    progress = 0.70f,
                    message = context.getString(R.string.conversation_summary_progress)
                ),
                Stage(
                    matchers = listOf({ it.contains(FunctionalPrompts.SUMMARY_SECTION_KEY_INFO_EN) || it.contains(FunctionalPrompts.SUMMARY_SECTION_KEY_INFO_CN) }),
                    progress = 0.85f,
                    message = context.getString(R.string.conversation_summary_key_info)
                ),
                Stage(
                    matchers = listOf({ it.contains("=======================================") || it.contains("============================") }),
                    progress = 0.95f,
                    message = context.getString(R.string.conversation_summary_finishing)
                )
            )

            var lastStageIndex = -1
            fun updateStageIfNeeded() {
                if (lastStageIndex + 1 >= stages.size) return
                val snapshot = contentBuilder.toString()
                while (lastStageIndex + 1 < stages.size) {
                    val next = stages[lastStageIndex + 1]
                    val matched = next.matchers.any { it(snapshot) }
                    if (!matched) break
                    lastStageIndex += 1
                    ToolProgressBus.update(
                        ToolProgressBus.SUMMARY_PROGRESS_TOOL_NAME,
                        next.progress,
                        next.message
                    )
                }
            }

            val stream =
                    summaryService.sendMessage(
                            context = context,
                            message = FunctionalPrompts.summaryUserMessage(useEnglish),
                            chatHistory = finalMessages,
                            modelParameters = modelParameters
                    )

            stream.collect { content ->
                contentBuilder.append(content)
                updateStageIfNeeded()
            }

            ToolProgressBus.update(
                ToolProgressBus.SUMMARY_PROGRESS_TOOL_NAME,
                1f,
                context.getString(R.string.conversation_summary_completed)
            )

            val summaryContent = ChatUtils.removeThinkingContent(contentBuilder.toString().trim())

            if (summaryContent.isBlank()) {
                return "Conversation Summary: Unable to generate valid summary."
            }

            val inputTokens = summaryService.inputTokenCount
            val cachedInputTokens = summaryService.cachedInputTokenCount
            val outputTokens = summaryService.outputTokenCount

            try {
                AppLogger.d(TAG, "enddoneusinginputtoken: $inputTokens, cachetoken: $cachedInputTokens, outputtoken: $outputTokens")
                apiPreferences.updateTokensForProviderModel(summaryService.providerModel, inputTokens, outputTokens, cachedInputTokens)

                // Update request count for summary generation
                apiPreferences.incrementRequestCountForProviderModel(summaryService.providerModel)

                AppLogger.d(TAG, "alreadywillendtokenaddtousertokenmedium")
            } catch (e: Exception) {
                AppLogger.e(TAG, "updatetokenfailed", e)
            }

            return summaryContent
        } catch (e: Exception) {
            AppLogger.e(TAG, "doneendwhenoutwrong", e)
            throw e
        }
    }

    /**
     * @param chatHistory originalchathistory
     * @param enableMemoryQuery Whether the AI is allowed to query memories.
     * @param hasImageRecognition Whether a backend image recognition service is configured
     */
    suspend fun prepareConversationHistory(
            chatHistory: List<Pair<String, String>>,
            processedInput: String,
            workspacePath: String?,
            workspaceEnv: String? = null,
            packageManager: PackageManager,
            promptFunctionType: PromptFunctionType,
            thinkingGuidance: Boolean = false,
            customSystemPromptTemplate: String? = null,
            enableMemoryQuery: Boolean = true,
            roleCardId: String? = null,
            proxySenderName: String? = null,
            hasImageRecognition: Boolean = false,
            hasAudioRecognition: Boolean = false,
            hasVideoRecognition: Boolean = false,
            chatModelHasDirectAudio: Boolean = false,
            chatModelHasDirectVideo: Boolean = false,
            useToolCallApi: Boolean = false,
            chatModelHasDirectImage: Boolean = false,
            functionType: FunctionType = FunctionType.CHAT,
            isLocalProvider: Boolean = false,
            /**
             * Brain-level injection appended AFTER base prompt (hermes-agent layering).
             * DO NOT confuse with customSystemPromptTemplate which replaces the template.
             * brainPromptInjection always preserves tool guidance as the priority layer.
             */
            brainPromptInjection: String = ""
    ): List<Pair<String, String>> {
        // ── LOCAL FAST PATH (POCKETPAL / TOOLNEURON GOSPEL) ─────────────
        // For llama.cpp / MNN on-device models, skip the 10k-char agent system prompt
        // (tools, packages, SAF, waifu, preferences, etc.). Small 0.5-1B local models
        // cannot handle it — n_ctx 4096 overflows → 30s TTFT hang → timeout.
        // PocketPal uses a tiny "You are helpful" prompt; ToolNeuron uses gguf_lib's
        // minimal template. We mirror that: pass through user history only, with a
        // minimal system if none exists.
        if (isLocalProvider) {
            val out = mutableListOf<Pair<String, String>>()
            if (chatHistory.none { it.first == "system" }) {
                // Keep it tiny and English — small instruct models handle this instantly
                out.add("system" to "You are a helpful assistant.")
            }
            // Strip any heavy system that slipped in via chatHistory (e.g. resumed session)
            // Keep only last system if present, else the minimal one above.
            for ((role, content) in chatHistory) {
                if (role == "system") {
                    // Replace heavy system (>500 chars) with minimal
                    if (content.length > 500) continue
                    out.add(role to content)
                } else {
                    // Truncate absurdly large tool-result / attachment blobs for local
                    val clipped = if (content.length > 4000) content.take(4000) else content
                    out.add(role to clipped)
                }
            }
            // Ensure at most last 8 turns to fit n_ctx 4096 even for small models
            // Keep system + last 16 messages max (PocketPal keeps last 4-6 turns)
            if (out.size > 17) {
                val systemMsgs = out.filter { it.first == "system" }.take(1)
                val nonSystem = out.filter { it.first != "system" }
                val kept = nonSystem.takeLast(16)
                return systemMsgs + kept
            }
            return out
        }
        val preparedHistory = mutableListOf<Pair<String, String>>()
        conversationMutex.withLock {
            // Add system prompt if not already present
            // FIX: when switching from Local (minimal "You are a helpful assistant.") to Cloud,
            // stale minimal system would otherwise block full cloud system (with tools). Detect and replace.
            val existingSystem = chatHistory.find { it.first == "system" }
            val isStaleMinimalLocal = existingSystem != null &&
                    existingSystem.second.trim() == "You are a helpful assistant." &&
                    !isLocalProvider
            val needsSystem = !chatHistory.any { it.first == "system" } || isStaleMinimalLocal
            if (needsSystem) {
                val safeProxySenderName = proxySenderName?.takeIf { it.isNotBlank() }

                val preferencesText = if (safeProxySenderName == null) {
                    val activeProfile = preferencesManager.getUserPreferencesFlow().first()
                    buildPreferencesText(activeProfile)
                } else {
                    val proxyCard = characterCardManager.findCharacterCardByName(safeProxySenderName)
                    if (proxyCard == null) {
                        ""
                    } else {
                        characterCardManager.combinePrompts(proxyCard.id)
                    }
                }

                val effectiveRoleCardId = roleCardId?.takeIf { it.isNotBlank() }
                val activeCard = effectiveRoleCardId?.let {
                    characterCardManager.getCharacterCardFlow(it).first()
                }
                val systemTagId =
                        when (promptFunctionType) {
                            PromptFunctionType.VOICE -> PromptTagManager.SYSTEM_VOICE_TAG_ID
                            PromptFunctionType.DESKTOP_PET ->
                                    PromptTagManager.SYSTEM_DESKTOP_PET_TAG_ID
                            else -> PromptTagManager.SYSTEM_CHAT_TAG_ID
                        }

                val introPrompt = activeCard?.let {
                    characterCardManager.combinePrompts(
                        it.id,
                        listOf(systemTagId)
                    )
                }.orEmpty()

                // FIX 1: Brain injection → brainPromptInjection param (append), NOT customSystemPromptTemplate (replace)
                // customSystemPromptTemplate replaces the whole template (kills tool guidance)
                // brainPromptInjection is appended AFTER the base prompt (hermes-agent layering: tool first, context second)
                val finalBrainPromptInjection: String
                if (brainPromptInjection.isNotEmpty()) {
                    // Brain passed via dedicated param — use as injection, keep customSystemPromptTemplate separate
                    finalBrainPromptInjection = brainPromptInjection
                    // customSystemPromptTemplate from user settings is preserved separately below
                } else if (!customSystemPromptTemplate.isNullOrEmpty()) {
                    // Fallback: customSystemPromptTemplate passed as brainInjection to preserve it
                    // (avoids breaking existing callers that Do Not pass brainPromptInjection)
                    finalBrainPromptInjection = customSystemPromptTemplate
                } else {
                    finalBrainPromptInjection = apiPreferences.customSystemPromptTemplateFlow.first()
                }

                // gettoolenablestate
                val enableTools = apiPreferences.enableToolsFlow.first()

                val safBookmarkNames = runCatching {
                    apiPreferences.safBookmarksFlow.first().map { it.name }
                }.getOrElse { emptyList() }

                val useEnglish = LocaleUtils.getCurrentLanguage(context).lowercase().startsWith("en")

                val systemPrompt = SystemPromptConfig.getSystemPromptWithCustomPrompts(
                    packageManager = packageManager,
                    workspacePath = workspacePath,
                    workspaceEnv = workspaceEnv,
                    safBookmarkNames = safBookmarkNames,
                    customIntroPrompt = introPrompt,
                    useEnglish = useEnglish,
                    thinkingGuidance = thinkingGuidance,
                    customSystemPromptTemplate = "", // FIX 1: Do Not use customSystemPromptTemplate — brain goes to brainPromptInjection
                    enableTools = enableTools,
                    enableMemoryQuery = enableMemoryQuery,
                    hasImageRecognition = hasImageRecognition,
                    chatModelHasDirectImage = chatModelHasDirectImage,
                    hasAudioRecognition = hasAudioRecognition,
                    hasVideoRecognition = hasVideoRecognition,
                    chatModelHasDirectAudio = chatModelHasDirectAudio,
                    chatModelHasDirectVideo = chatModelHasDirectVideo,
                    useToolCallApi = useToolCallApi,
                    brainPromptInjection = finalBrainPromptInjection
                )

                val waifuRulesText = if(waifuPreferences.enableWaifuModeFlow.first()) buildWaifuRulesText() else ""
                val desktopPetRulesText = if (promptFunctionType == PromptFunctionType.DESKTOP_PET) buildDesktopPetMoodRulesText() else ""
                AppLogger.d("petRules", desktopPetRulesText)

                val finalSystemPrompt = buildString {
                    append(desktopPetRulesText)
                    append(systemPrompt)
                    append(waifuRulesText)
                    if (preferencesText.isNotEmpty()) {
                        append("\n\nUser preference description: ")
                        append(preferencesText)
                    }
                }

                val aiName = activeCard?.name ?: context.getString(R.string.app_name)
                val finalSystemPromptWithReplacements = replacePromptPlaceholders(
                    finalSystemPrompt,
                    aiName
                )
                preparedHistory.add(0, Pair("system", finalSystemPromptWithReplacements))
            }

            // Process each message in chat history
            chatHistory.forEachIndexed { index, message ->
                // FIX: skip stale minimal local system when rebuilding for cloud — we already generated full system above
                if (isStaleMinimalLocal && message.first == "system" && message.second.trim() == "You are a helpful assistant.") {
                    return@forEachIndexed
                }
                val role = message.first
                val content = message.second

                // If it's an assistant message, check for tool results
                if (role == "assistant") {
                    val xmlTags = splitXmlTag(content)
                    if (xmlTags.isNotEmpty()) {
                        // Process the message with tool results
                        processChatMessageWithTools(content, xmlTags, preparedHistory, index, chatHistory.size)
                    } else {
                        // Add the message as is
                        preparedHistory.add(message)
                    }
                } else {
                    // Add user or system messages as is
                    preparedHistory.add(message)
                }
            }
        }
        return preparedHistory
    }

    /**
     */
    fun splitXmlTag(content: String): List<List<String>> {
        return NativeXmlSplitter.splitXmlTag(content)
    }

    suspend fun processChatMessageWithTools(
            content: String,
            xmlTags: List<List<String>>,
            conversationHistory: MutableList<Pair<String, String>>,
            messageIndex: Int,
            totalMessages: Int
    ) {
        if (xmlTags.isEmpty()) {
            conversationHistory.add(Pair("assistant", content))
            return
        }

        val segments = mutableListOf<Pair<String, String>>() // role, content

        for (tag in xmlTags) {
            val tagName = tag[0]
            var tagContent = tag[1]

            if (tagName == "text") {
                if (tagContent.isNotBlank()) {
                    segments.add(Pair("assistant", tagContent))
                }
                continue
            }

            // according totagtypeassignrole
            when (tagName) {
                "think", "thinking" -> {
                    segments.add(Pair("assistant", tagContent))
                }
                "status" -> {
                    if (tagContent.contains("type=\"complete\"") ||
                                    tagContent.contains("type=\"wait_for_user_need\"")
                    ) {
                        segments.add(Pair("assistant", tagContent))
                    } else {
                        segments.add(Pair("user", tagContent))
                    }
                }
                "tool_result" -> {
                    segments.add(Pair("user", tagContent))
                }
                else -> {
                    segments.add(Pair("assistant", tagContent))
                }
            }
        }

        val mergedSegments = mutableListOf<Pair<String, String>>()
        var currentRole = ""
        var currentContent = StringBuilder()

        for (segment in segments) {
            if (segment.first == currentRole) {
                currentContent.append("\n").append(segment.second)
            } else {
                if (currentContent.isNotEmpty()) {
                    mergedSegments.add(Pair(currentRole, currentContent.toString().trim()))
                    currentContent.clear()
                }
                currentRole = segment.first
                currentContent.append(segment.second)
            }
        }

        if (currentContent.isNotEmpty()) {
            mergedSegments.add(Pair(currentRole, currentContent.toString().trim()))
        }

        conversationHistory.addAll(mergedSegments)
    }

    /** Build a formatted preferences text string from a PreferenceProfile */
    fun buildPreferencesText(profile: PreferenceProfile): String {
        val parts = mutableListOf<String>()

        if (profile.gender.isNotEmpty()) {
            parts.add("Gender: ${profile.gender}")
        }

        if (profile.birthDate > 0) {
            // Convert timestamp to age and format as text
            val today = Calendar.getInstance()
            val birthCal = Calendar.getInstance().apply { timeInMillis = profile.birthDate }
            var age = today.get(Calendar.YEAR) - birthCal.get(Calendar.YEAR)
            // Adjust age if birthday Has Not occurred yet this year
            if (today.get(Calendar.MONTH) < birthCal.get(Calendar.MONTH) ||
                            (today.get(Calendar.MONTH) == birthCal.get(Calendar.MONTH) &&
                                    today.get(Calendar.DAY_OF_MONTH) <
                                            birthCal.get(Calendar.DAY_OF_MONTH))
            ) {
                age--
            }
            parts.add("Age: $age")

            // Also add birth date for more precise information
            val dateFormat = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
            parts.add("Birth Date: ${dateFormat.format(java.util.Date(profile.birthDate))}")
        }

        if (profile.personality.isNotEmpty()) {
            parts.add("Personality: ${profile.personality}")
        }

        if (profile.identity.isNotEmpty()) {
            parts.add("Identity: ${profile.identity}")
        }

        if (profile.occupation.isNotEmpty()) {
            parts.add("Occupation: ${profile.occupation}")
        }

        if (profile.aiStyle.isNotEmpty()) {
            parts.add("Expected AI Style: ${profile.aiStyle}")
        }

        return parts.joinToString("; ")
    }

    /** Data class for search-replace operations, used for JSON deserialization. */
    private data class SearchReplaceOperation(val search: String, val replace: String)

    /**
     * Flattens the hierarchical UI node structure into a simple, flat list of key elements.
     * This provides a much cleaner context for the AI to make decisions.
     */
    private fun flattenUiInfo(pageInfo: UIPageResultData): String {
        val clickableElements = mutableListOf<String>()
        val screenTexts = mutableListOf<String>()

        fun traverse(node: SimplifiedUINode) {
            // If the node is clickable, treat it as an atomic unit. We'll gather all text from
            // its entire subtree to form a comprehensive description for the AI.
            if (node.isClickable) {
                val parts = mutableListOf<String>()

                // Start by collecting standard properties like resource ID, class, and bounds.
                node.resourceId?.takeIf { it.isNotBlank() }?.let { parts.add("id: $it") }

                // --- NEW: Recursively find all text and content descriptions in the subtree ---
                val descriptiveTexts = mutableListOf<String>()
                fun findTextsRecursively(n: SimplifiedUINode) {
                    n.text?.takeIf { it.isNotBlank() }?.let { descriptiveTexts.add(it) }
                    n.contentDesc?.takeIf { it.isNotBlank() }?.let { descriptiveTexts.add(it) }
                    n.children.forEach(::findTextsRecursively)
                }
                findTextsRecursively(node)

                // Combine all found texts into a single descriptive string. This is crucial for
                // elements where the text label is in a child node of the clickable area.
                val combinedText = descriptiveTexts.distinct().joinToString(" | ")
                if (combinedText.isNotBlank()) {
                    // Using "desc" to signify this is a constructed description. Increased length.
                    parts.add("desc: \"${combinedText.replace("\"", "'").take(80)}\"")
                }
                // --- END NEW ---

                node.className?.let { parts.add("class: ${it.substringAfterLast('.')}") }
                node.bounds?.let { parts.add("bounds: ${it.replace(' ', ',')}") }

                // Only add the element if it has some identifiable information.
                if (parts.isNotEmpty()) {
                    clickableElements.add("[${parts.joinToString(", ")}]")
                }
                // Once an element is identified as clickable, we Do Not process its children separately.
            } else {
                // If the node is not clickable, add its text for general context and continue traversal.
                node.text?.takeIf { it.isNotBlank() }?.let {
                    screenTexts.add("\"${it.replace("\"", "'").take(70)}\"")
                }
                node.children.forEach(::traverse)
            }
        }

        pageInfo.uiElements.forEach { traverse(it) }

        // Use distinct to remove duplicate text entries from non-clickable elements.
        val distinctScreenTexts = screenTexts.distinct()

        return """
        Package: ${pageInfo.packageName}
        Activity: ${pageInfo.activityName}
        Clickable Elements:
        ${clickableElements.joinToString("\n")}
        Screen Text (
        for context):
        ${distinctScreenTexts.joinToString("\n")}
        """.trimIndent()
    }

    private fun JSONObject.toMap(): Map<String, Any> {
        val map = mutableMapOf<String, Any>()
        val keysItr = this.keys()
        while (keysItr.hasNext()) {
            val key = keysItr.next()
            var value = this.get(key)
            if (value is JSONObject) {
                value = value.toMap()
            }
            if (value is JSONArray) {
                value = value.toList()
            }
            map[key] = value
        }
        return map
    }

    private fun JSONArray.toList(): List<Any> {
        val list = mutableListOf<Any>()
        for (i in 0 until this.length()) {
            var value = this.get(i)
            if (value is JSONObject) {
                value = value.toMap()
            }
            if (value is JSONArray) {
                value = value.toList()
            }
            list.add(value)
        }
        return list
    }

    private fun createToolFromJson(type: String, arg: Any): AITool {
        val parameters = mutableListOf<ToolParameter>()
        when (arg) {
            is Map<*, *> -> {
                arg.forEach { (key, value) ->
                    val stringValue = when (value) {
                        is Double -> {
                            // If the double has no fractional part, convert to Int string to avoid parse errors.
                            if (value % 1.0 == 0.0) {
                                value.toInt().toString()
                            } else {
                                value.toString()
                            }
                        }
                        else -> value.toString()
                    }
                    parameters.add(ToolParameter(key.toString(), stringValue))
                }
            }
            is String -> {
                 // Fallback for when the AI returns a raw string instead of a JSON object.
                 when (type) {
                     "press_key" -> parameters.add(ToolParameter("key_code", arg))
                     "set_input_text" -> parameters.add(ToolParameter("text", arg))
                     "start_app" -> parameters.add(ToolParameter("package_name", arg))
                 }
            }
        }
        return AITool(type, parameters)
    }

    /**
     */
    private suspend fun buildWaifuRulesText(): String {
        val waifuDisableActions = waifuPreferences.waifuDisableActionsFlow.first()
        val waifuEnableEmoticons = waifuPreferences.waifuEnableEmoticonsFlow.first()
        val waifuEnableSelfie = waifuPreferences.waifuEnableSelfieFlow.first()
        val waifuSelfiePrompt = waifuPreferences.waifuSelfiePromptFlow.first()
        val waifuRules = mutableListOf<String>()

        if (waifuDisableActions) {
            waifuRules.add(FunctionalPrompts.waifuDisableActionsRule())
        }

        if (waifuEnableEmoticons) {
            val availableCategories = try {
                customEmojiRepository.getAllCategories().first()
            } catch (e: Exception) {
                com.twent.util.AppLogger.e("ConversationService", "getfailed", e)
                emptyList()
            }

            if (availableCategories.isNotEmpty()) {
                val emotionListText = availableCategories.joinToString(", ")
                waifuRules.add(FunctionalPrompts.waifuEmotionRule(emotionListText))
            } else {
                waifuRules.add(FunctionalPrompts.waifuNoCustomEmojiRule())
            }
        }

        if (waifuEnableSelfie) {
            waifuRules.add(FunctionalPrompts.waifuSelfieRule(waifuSelfiePrompt))
        }

        return if (waifuRules.isNotEmpty()) {
            buildString {
                append("\n\n[Extra Rules]")
                waifuRules.forEach { rule ->
                    append("\n- $rule")
                }
            }
        } else ""
    }

    /**
     */
    private fun buildDesktopPetMoodRulesText(): String {
        return FunctionalPrompts.desktopPetMoodRulesText()
    }

    /**
     * Replaces placeholders in the system prompt with actual values.
     * This is necessary because the AI might return placeholders like {{user}} or {{char}}.
     *
     * @param prompt The system prompt containing placeholders.
     * @param aiName The actual AI name to replace {{char}}.
     * @return The prompt with placeholders replaced.
     */
    private suspend fun replacePromptPlaceholders(prompt: String, aiName: String): String {
        var finalPrompt = prompt

        // getglobalusername
        val globalUserName = displayPreferencesManager.globalUserName.first() ?: "User"

        finalPrompt = finalPrompt.replace("{{user}}", globalUserName)
        finalPrompt = finalPrompt.replace("{{char}}", aiName)

        return finalPrompt
    }

    /**
     */
    suspend fun translateText(text: String, multiServiceManager: MultiServiceManager): String {
        val currentLanguage = LocaleUtils.getCurrentLanguage(context)

        val targetLanguage = when (currentLanguage) {
            "zh" -> context.getString(R.string.conversation_language_chinese)
            "en" -> "English"
            else -> context.getString(R.string.conversation_language_chinese) // defaultforChinese
        }

        val translationPrompt = """
${FunctionalPrompts.translationUserPrompt(targetLanguage, text)}
        """.trim()

        val chatHistory = listOf(
            Pair("system", FunctionalPrompts.translationSystemPrompt())
        )

        val contentBuilder = StringBuilder()

        try {
            val translationService = multiServiceManager.getServiceForFunction(FunctionType.TRANSLATION)

            // getmodelparameters
            val modelParameters = multiServiceManager.getModelParametersForFunction(FunctionType.TRANSLATION)

            val stream = translationService.sendMessage(
                context = context,
                message = translationPrompt,
                chatHistory = chatHistory,
                modelParameters = modelParameters
            )

            stream.collect { content ->
                contentBuilder.append(content)
            }

            return contentBuilder.toString().trim()
        } catch (e: Exception) {
            throw e
        }
    }

    /**
     * @param toolDescriptions tooldescriptionlist
     */
    suspend fun generatePackageDescription(
        pluginName: String,
        toolDescriptions: List<String>,
        multiServiceManager: MultiServiceManager
    ): String {
        if (toolDescriptions.isEmpty()) {
            return ""
        }

        val toolList = toolDescriptions.joinToString("\n") { "- $it" }

        val useEnglish = LocaleUtils.getCurrentLanguage(context).lowercase().startsWith("en")
        val descriptionPrompt =
            FunctionalPrompts.packageDescriptionUserPrompt(
                pluginName = pluginName,
                toolList = toolList,
                useEnglish = useEnglish
            )

        val chatHistory =
            listOf(Pair("system", FunctionalPrompts.packageDescriptionSystemPrompt(useEnglish)))

        val contentBuilder = StringBuilder()

        try {
            val summaryService = multiServiceManager.getServiceForFunction(FunctionType.SUMMARY)

            // getmodelparameters
            val modelParameters = multiServiceManager.getModelParametersForFunction(FunctionType.SUMMARY)

            val stream = summaryService.sendMessage(
                context = context,
                message = descriptionPrompt,
                chatHistory = chatHistory,
                modelParameters = modelParameters
            )

            stream.collect { content ->
                contentBuilder.append(content)
            }

            val result = ChatUtils.removeThinkingContent(contentBuilder.toString().trim())

            return if (result.isBlank()) {
                ""
            } else {
                result
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "donetooldescriptionwhenoutwrong", e)
            return ""
        }
    }

    /**
     * @param imagePath imagepath
     */
    suspend fun analyzeImageWithIntent(
        imagePath: String,
        userIntent: String?,
        multiServiceManager: MultiServiceManager
    ): String {
        return try {
            val service = multiServiceManager.getServiceForFunction(FunctionType.IMAGE_RECOGNITION)

            val imageId = com.twent.util.ImagePoolManager.addImage(imagePath)
            if (imageId == "error") {
                return "Failed to load image: $imagePath"
            }

            val imageLink = MediaLinkBuilder.image(context, imageId)
            val prompt = if (userIntent.isNullOrBlank()) {
                "$imageLink\n${context.getString(R.string.conversation_analyze_image_prompt)}"
            } else {
                "$imageLink\n$userIntent"
            }

            // getmodelparameters
            val modelParameters = multiServiceManager.getModelParametersForFunction(FunctionType.IMAGE_RECOGNITION)

            val result = StringBuilder()
            service.sendMessage(
                context = context,
                message = prompt,
                chatHistory = emptyList(),
                modelParameters = modelParameters
            ).collect { chunk ->
                result.append(chunk)
            }

            // cleanupimagecache
            com.twent.util.ImagePoolManager.removeImage(imageId)

            result.toString()
        } catch (e: Exception) {
            AppLogger.e(TAG, "identifygraphfailed", e)
            "Image recognition failed: ${e.message}"
        }
    }

    suspend fun analyzeAudioWithIntent(
        audioPath: String,
        userIntent: String?,
        multiServiceManager: MultiServiceManager
    ): String {
        return try {
            val service = multiServiceManager.getServiceForFunction(FunctionType.AUDIO_RECOGNITION)

            val mimeType = android.webkit.MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(java.io.File(audioPath).extension.lowercase())
                ?: "audio/*"

            val mediaId = com.twent.util.MediaPoolManager.addMedia(audioPath, mimeType)
            if (mediaId == "error") {
                return "Failed to load audio: $audioPath"
            }

            val audioLink = MediaLinkBuilder.audio(context, mediaId)
            val prompt = if (userIntent.isNullOrBlank()) {
                "$audioLink\n${context.getString(R.string.conversation_analyze_audio_prompt)}"
            } else {
                "$audioLink\n$userIntent"
            }

            val modelParameters = multiServiceManager.getModelParametersForFunction(FunctionType.AUDIO_RECOGNITION)

            val result = StringBuilder()
            service.sendMessage(
                context = context,
                message = prompt,
                chatHistory = emptyList(),
                modelParameters = modelParameters
            ).collect { chunk ->
                result.append(chunk)
            }

            com.twent.util.MediaPoolManager.removeMedia(mediaId)
            result.toString()
        } catch (e: Exception) {
            AppLogger.e(TAG, "audioidentifyfailed", e)
            "Audio recognition failed: ${e.message}"
        }
    }

    suspend fun analyzeVideoWithIntent(
        videoPath: String,
        userIntent: String?,
        multiServiceManager: MultiServiceManager
    ): String {
        return try {
            val service = multiServiceManager.getServiceForFunction(FunctionType.VIDEO_RECOGNITION)

            val mimeType = android.webkit.MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(java.io.File(videoPath).extension.lowercase())
                ?: "video/*"

            val mediaId = com.twent.util.MediaPoolManager.addMedia(videoPath, mimeType)
            if (mediaId == "error") {
                return "Failed to load video: $videoPath"
            }

            val videoLink = MediaLinkBuilder.video(context, mediaId)
            val prompt = if (userIntent.isNullOrBlank()) {
                "$videoLink\n${context.getString(R.string.conversation_analyze_video_prompt)}"
            } else {
                "$videoLink\n$userIntent"
            }

            val modelParameters = multiServiceManager.getModelParametersForFunction(FunctionType.VIDEO_RECOGNITION)

            val result = StringBuilder()
            service.sendMessage(
                context = context,
                message = prompt,
                chatHistory = emptyList(),
                modelParameters = modelParameters
            ).collect { chunk ->
                result.append(chunk)
            }

            com.twent.util.MediaPoolManager.removeMedia(mediaId)
            result.toString()
        } catch (e: Exception) {
            AppLogger.e(TAG, "videoidentifyfailed", e)
            "Video recognition failed: ${e.message}"
        }
    }
}
