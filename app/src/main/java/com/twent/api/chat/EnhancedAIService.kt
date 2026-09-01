package com.twent.api.chat

import android.content.Context
import android.content.Intent
import android.os.Build
import com.twent.util.AppLogger
import com.twent.api.chat.enhance.ConversationMarkupManager
import com.twent.api.chat.enhance.ConversationRoundManager
import com.twent.api.chat.enhance.ConversationService
import com.twent.api.chat.enhance.FileBindingService
import com.twent.api.chat.enhance.InputProcessor
import com.twent.api.chat.enhance.MultiServiceManager
import com.twent.api.chat.enhance.ToolExecutionManager
import com.twent.api.chat.llmprovider.AIService
import com.twent.core.application.ActivityLifecycleManager
import com.twent.core.tools.AIToolHandler
import com.twent.core.tools.StringResultData
import com.twent.core.tools.packTool.PackageManager
import com.twent.data.model.FunctionType
import com.twent.data.model.InputProcessingState
import com.twent.data.model.PromptFunctionType
import com.twent.data.model.ToolInvocation
import com.twent.data.model.ToolResult
import com.twent.data.model.ModelConfigData
import com.twent.data.preferences.ApiPreferences
import com.twent.util.stream.Stream
import com.twent.util.stream.StreamCollector
import com.twent.util.stream.plugins.StreamXmlPlugin
import com.twent.util.stream.splitBy
import com.twent.util.stream.stream
import com.twent.R
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import com.twent.data.repository.CustomEmojiRepository
import com.twent.data.preferences.CharacterCardManager
import com.twent.data.preferences.UserPreferencesManager
import com.twent.core.config.SystemToolPrompts
import com.twent.data.model.ToolPrompt
import com.twent.util.LocaleUtils
import com.twent.api.chat.library.BackgroundMemoryUpdater

/**
 * Enhanced AI service that provides advanced conversational capabilities by integrating various
 * components like tool execution, conversation management, user preferences, and problem library.
 */
class EnhancedAIService private constructor(private val context: Context) {
    companion object {
        private const val TAG = "EnhancedAIService"

        @Volatile private var INSTANCE: EnhancedAIService? = null

        private val CHAT_INSTANCES = ConcurrentHashMap<String, EnhancedAIService>()

        private val FOREGROUND_REF_COUNT = AtomicInteger(0)

        /**
         * getEnhancedAIServiceinstance
         * @param context appcontext
         */
        fun getInstance(context: Context): EnhancedAIService {
            return INSTANCE
                    ?: synchronized(this) {
                        INSTANCE
                                ?: EnhancedAIService(context.applicationContext).also {
                                    INSTANCE = it
                                }
                    }
        }

        fun getChatInstance(context: Context, chatId: String): EnhancedAIService {
            val appContext = context.applicationContext
            return CHAT_INSTANCES[chatId]
                ?: synchronized(CHAT_INSTANCES) {
                    CHAT_INSTANCES[chatId]
                        ?: EnhancedAIService(appContext).also { CHAT_INSTANCES[chatId] = it }
                }
        }

        fun releaseChatInstance(chatId: String) {
            val instance = CHAT_INSTANCES.remove(chatId) ?: return
            runCatching {
                instance.cancelConversation()
            }.onFailure { e ->
                AppLogger.e(TAG, "releasechatinstancefailed: chatId=$chatId", e)
            }
        }

        /**
         * @param context appcontext
         * @param functionType featuretype
         * @return AIService instance
         */
        suspend fun getAIServiceForFunction(
                context: Context,
                functionType: FunctionType
        ): AIService {
            return getInstance(context).multiServiceManager.getServiceForFunction(functionType)
        }

        /**
         * Max consecutive auto-resumes after a truncated tool call within one turn.
         * Prevents infinite resume loops if the provider keeps cutting off.
         */
        private const val MAX_TRUNCATION_RESUMES = 5

        /**
         * Heuristic: does [content] end inside an unterminated tool/tool_call block?
         * True only when the LAST opening tag of either kind is never closed — i.e. the
         * response was cut mid-tool-call (typical when max_tokens truncates the output).
         */
        fun looksLikeTruncatedToolCall(content: String): Boolean {
            if (!content.contains("<tool")) return false
            val lastOpen = maxOf(content.lastIndexOf("<tool"), content.lastIndexOf("<tool_call"))
            if (lastOpen < 0) return false
            val closeTool = content.indexOf("</tool>", lastOpen)
            val closeAlt = content.indexOf("</tool_call>", lastOpen)
            return closeTool < 0 && closeAlt < 0
        }

        suspend fun getModelConfigForFunction(
            context: Context,
            functionType: FunctionType
        ): ModelConfigData {
            return getInstance(context).multiServiceManager.getModelConfigForFunction(functionType)
        }

        /**
         * @param context appcontext
         * @param functionType featuretype
         */
        suspend fun refreshServiceForFunction(context: Context, functionType: FunctionType) {
            val allInstances = buildList {
                add(getInstance(context))
                addAll(CHAT_INSTANCES.values)
            }.distinct()
            allInstances.forEach { it.multiServiceManager.refreshServiceForFunction(functionType) }
        }

        /**
         * @param context appcontext
         */
        suspend fun refreshAllServices(context: Context) {
            val allInstances = buildList {
                add(getInstance(context))
                addAll(CHAT_INSTANCES.values)
            }.distinct()
            allInstances.forEach { it.multiServiceManager.refreshAllServices() }
        }

        /**
         * @param context appcontext
         * @param functionType featuretype
         */
        suspend fun getCurrentInputTokenCountForFunction(
                context: Context,
                functionType: FunctionType
        ): Int {
            return getInstance(context)
                    .multiServiceManager
                    .getServiceForFunction(functionType)
                    .inputTokenCount
        }

        /**
         * @param context appcontext
         * @param functionType featuretype
         */
        suspend fun getCurrentOutputTokenCountForFunction(
                context: Context,
                functionType: FunctionType
        ): Int {
            return getInstance(context)
                    .multiServiceManager
                    .getServiceForFunction(functionType)
                    .outputTokenCount
        }

        /**
         * @param context appcontext
         */
        suspend fun resetTokenCountersForFunction(
                context: Context,
                functionType: FunctionType? = null
        ) {
            val allInstances = buildList {
                add(getInstance(context))
                addAll(CHAT_INSTANCES.values)
            }.distinct()
            allInstances.forEach {
                if (functionType == null) {
                    it.multiServiceManager.resetAllTokenCounters()
                } else {
                    it.multiServiceManager.resetTokenCountersForFunction(functionType)
                }
            }
        }

        fun resetTokenCounters(context: Context) {
            val appContext = context.applicationContext
            val allInstances = buildList {
                add(getInstance(appContext))
                addAll(CHAT_INSTANCES.values)
            }.distinct()

            allInstances.forEach { instance ->
                instance.initScope.launch {
                    runCatching {
                        instance.multiServiceManager.resetAllTokenCounters()
                    }.onFailure { e ->
                        AppLogger.e(TAG, "tokenfailed", e)
                    }
                }
            }
        }

        /**
         * @param context appcontext
         * @param originalContent originalfilecontent
         */
        suspend fun applyFileBinding(
                context: Context,
                originalContent: String,
                aiGeneratedCode: String,
                onProgress: ((Float, String) -> Unit)? = null
        ): Pair<String, String> {
            // getEnhancedAIServiceinstance
            val instance = getInstance(context)

            return instance.fileBindingService.processFileBinding(
                    originalContent,
                    aiGeneratedCode,
                    onProgress
            )
        }

        suspend fun applyFileBindingOperations(
            context: Context,
            originalContent: String,
            operations: List<FileBindingService.StructuredEditOperation>,
            onProgress: ((Float, String) -> Unit)? = null
        ): Pair<String, String> {
            val instance = getInstance(context)
            return instance.fileBindingService.processFileBindingOperations(
                originalContent = originalContent,
                operations = operations,
                onProgress = onProgress
            )
        }

        /**
         * @param context appcontext
         * @param toolDescriptions tooldescriptionlist
         */
        suspend fun generatePackageDescription(
            context: Context,
            pluginName: String,
            toolDescriptions: List<String>
        ): String {
            return getInstance(context).generatePackageDescription(pluginName, toolDescriptions)
        }
    }

    private val multiServiceManager = MultiServiceManager(context)

    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val initMutex = Mutex()
    @Volatile private var isServiceManagerInitialized = false

    // addConversationServiceinstance
    private val conversationService = ConversationService(context, CustomEmojiRepository.getInstance(context))

    // addFileBindingServiceinstance
    private val fileBindingService = FileBindingService(context)

    // Tool handler for executing tools
    private val toolHandler = AIToolHandler.getInstance(context)

    private suspend fun ensureInitialized() {
        if (isServiceManagerInitialized) return
        initMutex.withLock {
            if (isServiceManagerInitialized) return
            withContext(Dispatchers.IO) {
                multiServiceManager.initialize()
            }
            isServiceManagerInitialized = true
        }
    }

    // State flows for UI updates
    private val _inputProcessingState =
            MutableStateFlow<InputProcessingState>(InputProcessingState.Idle)
    val inputProcessingState = _inputProcessingState.asStateFlow()

    /**
     * Allow subTask runs (bots, subagents) to update the main service's processing state,
     * so the chat UI shows progress even for background bot runs.
     */
    fun updateProcessingState(state: InputProcessingState) {
        _inputProcessingState.value = state
    }

    /**
     */
    fun setInputProcessingState(newState: com.twent.data.model.InputProcessingState) {
        _inputProcessingState.value = newState
    }

    // Per-request token counts
    private val _perRequestTokenCounts = MutableStateFlow<Pair<Int, Int>?>(null)
    val perRequestTokenCounts: StateFlow<Pair<Int, Int>?> = _perRequestTokenCounts.asStateFlow()

    // Conversation management
    // private val streamBuffer = StringBuilder() // Moved to MessageExecutionContext
    // private val roundManager = ConversationRoundManager() // Moved to MessageExecutionContext
    // private val isConversationActive = AtomicBoolean(false) // Moved to MessageExecutionContext

    // Api Preferences for settings
    private val apiPreferences = ApiPreferences.getInstance(context)

    // Execution context for a single sendMessage call to achieve concurrency
    private data class MessageExecutionContext(
        val streamBuffer: StringBuilder = StringBuilder(),
        val roundManager: ConversationRoundManager = ConversationRoundManager(),
        val isConversationActive: AtomicBoolean = AtomicBoolean(true),
        val conversationHistory: MutableList<Pair<String, String>>,
        /** Consecutive times this turn has been auto-resumed after an output truncation. */
        var consecutiveTruncationResumes: Int = 0,
    )

    /** Consecutive auto-resume cap + truncation detector live in the class companion object below. */


    // Coroutine management
    private val toolProcessingScope = CoroutineScope(Dispatchers.IO)
    private val toolExecutionJobs = ConcurrentHashMap<String, Job>()
    // private val conversationHistory = mutableListOf<Pair<String, String>>() // Moved to MessageExecutionContext
    // private val conversationMutex = Mutex() // Moved to MessageExecutionContext

    private var accumulatedInputTokenCount = 0
    private var accumulatedOutputTokenCount = 0

    // Callbacks
    private var currentResponseCallback: ((content: String, thinking: String?) -> Unit)? = null
    private var currentCompleteCallback: (() -> Unit)? = null

    // Package manager for handling tool packages
    private val packageManager = PackageManager.getInstance(context, toolHandler)

    private var lastReplyContent: String? = null

    init {
        com.twent.api.chat.library.ProblemLibrary.initialize(context)
        initScope.launch {
            runCatching {
                ensureInitialized()
            }.onFailure { e ->
                AppLogger.e(TAG, "MultiServiceManagerinitializefailed", e)
            }
        }
        initScope.launch {
            runCatching {
                toolHandler.registerDefaultTools()
            }.onFailure { e ->
                AppLogger.e(TAG, "registerdefaulttoolfailed", e)
            }
        }
    }

    /**
     * @param functionType featuretype
     * @return AIService instance
     */
    suspend fun getAIServiceForFunction(functionType: FunctionType): AIService {
        ensureInitialized()
        return multiServiceManager.getServiceForFunction(functionType)
    }

    /**
     * @param functionType featuretype
     * @return Pair<provider, modelName>，e.g. Pair("DEEPSEEK", "deepseek-chat")
     */
    suspend fun getProviderAndModelForFunction(functionType: FunctionType): Pair<String, String> {
        val service = getAIServiceForFunction(functionType)
        val providerModel = service.providerModel
        val colonIndex = providerModel.indexOf(":")
        return if (colonIndex > 0) {
            val provider = providerModel.substring(0, colonIndex)
            val modelName = providerModel.substring(colonIndex + 1)
            Pair(provider, modelName)
        } else {
            Pair(providerModel, "")
        }
    }

    /**
     * @param functionType featuretype
     */
    suspend fun refreshServiceForFunction(functionType: FunctionType) {
        ensureInitialized()
        multiServiceManager.refreshServiceForFunction(functionType)
    }

    suspend fun refreshAllServices() {
        ensureInitialized()
        multiServiceManager.refreshAllServices()
    }

    /** Process user input with a delay for UI feedback */
    suspend fun processUserInput(input: String): String {
        _inputProcessingState.value = InputProcessingState.Processing(context.getString(R.string.enhanced_processing_input))
        return InputProcessor.processUserInput(input)
    }

    /** Send a message to the AI service */
    suspend fun sendMessage(
        message: String,
        chatId: String? = null,
        chatHistory: List<Pair<String, String>> = emptyList(),
        workspacePath: String? = null,
        workspaceEnv: String? = null,
        functionType: FunctionType = FunctionType.CHAT,
        promptFunctionType: PromptFunctionType = PromptFunctionType.CHAT,
        enableThinking: Boolean = false,
        thinkingGuidance: Boolean = false,
        enableMemoryQuery: Boolean = true,
        maxTokens: Int,
        tokenUsageThreshold: Double,
        onNonFatalError: suspend (error: String) -> Unit = {},
        onTokenLimitExceeded: (suspend () -> Unit)? = null,
        customSystemPromptTemplate: String? = null,
        isSubTask: Boolean = false,
        characterName: String? = null,
        avatarUri: String? = null,
        roleCardId: String? = null,
        proxySenderName: String? = null,
        onToolInvocation: (suspend (String) -> Unit)? = null,
        stream: Boolean = true,
        brainSystemPrompt: String? = null,
        /**
         * Called once with the complete conversation history (system prompt + every user,
         * assistant, and tool message in order) after the stream completes — success OR
         * failure. Lets callers (e.g. AgentRunExecutor) persist the full transcript for
         * later inspection without intercepting internal events.
         */
        onConversationUpdate: (suspend (List<Pair<String, String>>) -> Unit)? = null,
    ): Stream<String> {
        AppLogger.d(
                TAG,
                "sendMessagestart: featuretype=$functionType, type=$promptFunctionType, =$thinkingGuidance"
        )
        accumulatedInputTokenCount = 0
        accumulatedOutputTokenCount = 0

        return stream {
            val execContext = MessageExecutionContext(conversationHistory = chatHistory.toMutableList())
            var hadFatalError = false
            try {
                withContext(Dispatchers.IO) {
                    if (!isSubTask) {
                        startAiService(characterName, avatarUri)
                    }

                    // Process the input message for any conversation markup (e.g., for AI planning)
                    val startTime = System.currentTimeMillis()
                    val processedInput = InputProcessor.processUserInput(message)
                    val tAfterProcessInput = System.currentTimeMillis()
                    AppLogger.d(TAG, "sendMessagelocalwhen: processUserInput=${tAfterProcessInput - startTime}ms")


                    // Update state to show we're processing
                    if (!isSubTask) {
                    withContext(Dispatchers.Main) {
                        _inputProcessingState.value = InputProcessingState.Processing(context.getString(R.string.enhanced_processing_message))
                        }
                    }

                    // Prepare conversation history with system prompt
                    val preparedHistory =
                            prepareConversationHistory(
                                    execContext.conversationHistory, // startusinginternalhistory
                                    processedInput,
                                    workspacePath,
                                    workspaceEnv,
                                    promptFunctionType,
                                    thinkingGuidance,
                                    customSystemPromptTemplate,
                                    enableMemoryQuery,
                                    roleCardId,
                                    proxySenderName,
                                    isSubTask,
                                    functionType
                            )
                    val tAfterPrepareHistory = System.currentTimeMillis()
                    AppLogger.d(TAG, "sendMessagelocalwhen: prepareConversationHistory=${tAfterPrepareHistory - tAfterProcessInput}ms")

                    // Inject brain system prompt as a system message if provided
                    // (Twent AI Agent Brain enhanced prompt with memory, persona, bios, toggles)
                    val finalHistory = if (brainSystemPrompt != null) {
                        mutableListOf("system" to brainSystemPrompt).apply {
                            addAll(preparedHistory)
                        }
                    } else {
                        preparedHistory
                    }

                    execContext.conversationHistory.clear()
                    execContext.conversationHistory.addAll(finalHistory)

                    // Update UI state to connecting
                    if (!isSubTask) {
                    withContext(Dispatchers.Main) {
                        _inputProcessingState.value = InputProcessingState.Connecting(context.getString(R.string.enhanced_connecting_service))
                    }
                    }

                    // Get all model parameters from preferences (with enabled state)
                    val modelParameters = multiServiceManager.getModelParametersForFunction(functionType)
                    val tAfterModelParams = System.currentTimeMillis()
                    AppLogger.d(TAG, "sendMessagelocalwhen: getModelParametersForFunction=${tAfterModelParams - tAfterPrepareHistory}ms")

                    val serviceForFunction = getAIServiceForFunction(functionType)
                    val tAfterGetService = System.currentTimeMillis()
                    AppLogger.d(TAG, "sendMessagelocalwhen: getAIServiceForFunction=${tAfterGetService - tAfterModelParams}ms")

                    _perRequestTokenCounts.value = null

                    // gettoollist（ifenableTool Call）
                    val availableTools = getAvailableToolsForFunction(functionType)
                    val tAfterGetTools = System.currentTimeMillis()
                    AppLogger.d(TAG, "sendMessagelocalwhen: getAvailableToolsForFunction=${tAfterGetTools - tAfterGetService}ms")

                    AppLogger.d(TAG, "AIservice，processwhenbetween: ${tAfterGetTools - startTime}ms, streamoutput: $stream")
                    val responseStream =
                            serviceForFunction.sendMessage(
                                    context = this@EnhancedAIService.context,
                                    message = processedInput,
                                    chatHistory = if (brainSystemPrompt != null) finalHistory else preparedHistory,
                                    modelParameters = modelParameters,
                                    enableThinking = enableThinking,
                                    stream = stream,
                                    availableTools = availableTools,
                                    onTokensUpdated = { input, cachedInput, output ->
                                        _perRequestTokenCounts.value = Pair(input, output)
                                    },
                                    onNonFatalError = onNonFatalError
                            )

                    var isFirstChunk = true

                    execContext.roundManager.startNewRound()
                    execContext.streamBuffer.clear()

                    var chunkCount = 0
                    var totalChars = 0

                    val streamStartTime = System.currentTimeMillis()

                    responseStream.collect { content ->
                        if (isFirstChunk) {
                            if (!isSubTask) {
                            withContext(Dispatchers.Main) {
                                _inputProcessingState.value =
                                    InputProcessingState.Receiving(
                                        context.getString(R.string.enhanced_receiving_response)
                                    )
                            }
                            }
                            isFirstChunk = false
                            AppLogger.d(TAG, "nextresponsewhen: ${System.currentTimeMillis() - streamStartTime}ms")
                        }

                        chunkCount++
                        totalChars += content.length

                        // Periodic logging removed for performance (bloat)

                        execContext.streamBuffer.append(content)

                        execContext.roundManager.updateContent(execContext.streamBuffer.toString())

                        emit(content)
                    }

                    execContext.conversationHistory.add(Pair("user", processedInput))

                    // Update accumulated token counts and persist them
                    val inputTokens = serviceForFunction.inputTokenCount
                    val cachedInputTokens = serviceForFunction.cachedInputTokenCount
                    val outputTokens = serviceForFunction.outputTokenCount
                    accumulatedInputTokenCount += inputTokens
                    accumulatedOutputTokenCount += outputTokens
                    apiPreferences.updateTokensForProviderModel(serviceForFunction.providerModel, inputTokens, outputTokens, cachedInputTokens)

                    // Record timestamped usage for dashboard analytics
                    apiPreferences.recordTokenUsage(serviceForFunction.providerModel, inputTokens, outputTokens, cachedInputTokens)

                    // Update request count
                    apiPreferences.incrementRequestCountForProviderModel(serviceForFunction.providerModel)

                    AppLogger.d(
                            TAG,
                            "Token count updated for $functionType. Input: $inputTokens, Output: $outputTokens. Turn Accumulated: $accumulatedInputTokenCount, $accumulatedOutputTokenCount"
                    )
                    AppLogger.d(
                            TAG,
                            "streamdone， $totalChars ，when: ${System.currentTimeMillis() - streamStartTime}ms"
                    )
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) {
                    AppLogger.d(TAG, "sendMessagestreambycancel")
                    throw e
                }

                if (e.message?.contains("Socket closed", ignoreCase = true) == true) {
                    AppLogger.d(TAG, "Stream was cancelled by the user (Socket closed).")
                } else {
                    hadFatalError = true
                    // Handle any exceptions
                    AppLogger.e(TAG, "sendmessagewhenerror: ${e.message}", e)
                    withContext(Dispatchers.Main) {
                        _inputProcessingState.value =
                                InputProcessingState.Error(message = context.getString(R.string.enhanced_error_with_message, e.message ?: ""))
                    }
                }

                if (e.message?.contains("Socket closed", ignoreCase = true) != true) {
                    if (!isSubTask) stopAiService()
                }
            } finally {
                if (!hadFatalError) {
                    val collector = this
                    withContext(Dispatchers.IO) {
                        processStreamCompletion(
                            execContext,
                            functionType,
                            collector,
                            enableThinking,
                            enableMemoryQuery,
                            onNonFatalError,
                            onTokenLimitExceeded,
                            maxTokens,
                            tokenUsageThreshold,
                            isSubTask,
                            characterName,
                            avatarUri,
                            roleCardId,
                            chatId,
                            onToolInvocation,
                            stream
                        )
                    }
                }

                // After the stream is fully done (success or failure), notify the
                // caller with the complete conversation history. This is the load-bearing
                // hook for AgentRunExecutor's transcript capture — it lets the run record
                // persist the full multi-turn conversation, not just the final assistant
                // response. We invoke on EVERY termination path (success, failure, cancel)
                // so the persisted record reflects the actual state at the time of the
                // last emission. Errors in the callback are logged but not rethrown — a
                // failure to capture the transcript must not abort the run.
                if (onConversationUpdate != null) {
                    try {
                        onConversationUpdate(execContext.conversationHistory.toList())
                    } catch (e: Throwable) {
                        AppLogger.w(TAG, "onConversationUpdate callback failed: ${e.message}", e)
                    }
                }
            }
        }
    }

    /**
     */
    private suspend fun enhanceToolDetection(content: String): String {
        // Quick check: if no tool tags, return as-is
        if (!content.contains("<tool") && !content.contains("</tool>")) {
            return content
        }

        // Simple normalization: fix whitespace in tool and param tags
        var result = content
        result = result.replace(Regex("<tool\\s+name\\s*="), "<tool name=")
        result = result.replace(Regex("<param\\s+name\\s*="), "<param name=")

        // If we made changes, log it (debug only)
        if (result != content) {
            AppLogger.d(TAG, "toolXMLalready")
        }

        return result
    }

    // normalizeToolXml removed - dead code after simplify enhanceToolDetection

    private suspend fun processStreamCompletion(
            context: MessageExecutionContext,
            functionType: FunctionType = FunctionType.CHAT,
            collector: StreamCollector<String>,
            enableThinking: Boolean = false,
            enableMemoryQuery: Boolean = true,
            onNonFatalError: suspend (error: String) -> Unit,
            onTokenLimitExceeded: (suspend () -> Unit)? = null,
            maxTokens: Int,
            tokenUsageThreshold: Double,
            isSubTask: Boolean,
            characterName: String? = null,
            avatarUri: String? = null,
            roleCardId: String? = null,
            chatId: String? = null,
            onToolInvocation: (suspend (String) -> Unit)? = null,
            stream: Boolean = true
    ) {
        try {
            val startTime = System.currentTimeMillis()
            // If conversation is no longer active, return immediately
            if (!context.isConversationActive.get()) {
                return
            }

            // Get response content
            val content = context.streamBuffer.toString().trim()

            // If content is empty, it means an error likely occurred or the model returned nothing.
            // We must still finalize the conversation to reset the state correctly.
            if (content.isEmpty()) {
                AppLogger.d(TAG, "Stream content is empty. Finalizing conversation state.")
                // We call handleTaskCompletion to properly set the conversation as inactive and update the UI state.
                // We pass enableMemoryQuery = false because there's no content to analyze or save.
                handleWaitForUserNeed(context, content, isSubTask)
                return
            }

            // If content is empty, finish immediately
            if (content.isEmpty()) {
                return
            }

            val enhancedContent = enhanceToolDetection(content)
            if (enhancedContent != content) {
                context.streamBuffer.setLength(0)
                context.streamBuffer.append(enhancedContent)
                context.roundManager.updateContent(enhancedContent)
            }

            val extractedToolInvocations = ToolExecutionManager.extractToolInvocations(enhancedContent)
            val hasTaskCompletion = ConversationMarkupManager.containsTaskCompletion(enhancedContent)

            if (hasTaskCompletion && extractedToolInvocations.isEmpty()) {
                handleTaskCompletion(context, enhancedContent, enableMemoryQuery, isSubTask, characterName, avatarUri)
                return
            }

            // ─── TRUNCATED-TOOL AUTO-CONTINUE (fix: agent stops after a few tool rounds) ───
            // When a long agent response hits the output-token limit, the model's
            // <tool name="..."> block arrives WITHOUT its closing </tool>. extractToolInvocations()
            // then finds zero invocations and the conversation silently ends, forcing the user
            // to manually send "continue". Detect an unterminated tool block and resume the
            // model so it finishes the call — up to a bounded number of consecutive resumes.
            if (extractedToolInvocations.isEmpty() && looksLikeTruncatedToolCall(enhancedContent)) {
                context.consecutiveTruncationResumes++
                if (context.isConversationActive.get()) {
                    if (context.consecutiveTruncationResumes <= MAX_TRUNCATION_RESUMES) {
                        AppLogger.w(TAG, "Response truncated mid-tool-call (no </tool>). Auto-resuming (${context.consecutiveTruncationResumes}/$MAX_TRUNCATION_RESUMES).")
                        resumeAfterTruncation(
                            context, functionType, collector, enableThinking,
                            onNonFatalError, maxTokens, tokenUsageThreshold, isSubTask,
                            characterName, avatarUri, roleCardId, chatId, onToolInvocation, stream
                        )
                        return
                    }
                    AppLogger.e(TAG, "Truncated tool-call resume limit ($MAX_TRUNCATION_RESUMES) hit; ending turn to avoid a loop.")
                    handleWaitForUserNeed(context, enhancedContent, isSubTask, characterName, avatarUri)
                    return
                }
            } else if (extractedToolInvocations.isNotEmpty()) {
                context.consecutiveTruncationResumes = 0
            }

            // Check again if conversation is active
            if (!context.isConversationActive.get()) {
                return
            }

            // Add current assistant message to conversation history
            try {
                context.conversationHistory.add(Pair("assistant", context.roundManager.getCurrentRoundContent()))
            } catch (e: Exception) {
                AppLogger.e(TAG, "addassistantmessagetohistoryfailed", e)
                return
            }

            // Check again if conversation is active
            if (!context.isConversationActive.get()) {
                return
            }

            // Main flow: Detect and process tool invocations
            if (extractedToolInvocations.isNotEmpty()) {
                if (hasTaskCompletion) {
                    val warning =
                            ConversationMarkupManager.createToolsSkippedByCompletionWarning(
                                    this@EnhancedAIService.context,
                                    extractedToolInvocations.map { it.tool.name }
                            )
                    context.roundManager.appendContent(warning)
                    collector.emit(warning)
                    try {
                        context.conversationHistory.add(Pair("tool", warning))
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "addtaskdoneskiptoolwarningtohistoryfailed", e)
                    }
                }

                // Handle wait for user need marker
                if (ConversationMarkupManager.containsWaitForUserNeed(enhancedContent)) {
                    val userNeedContent =
                            ConversationMarkupManager.createWarningStatus(
                                    this@EnhancedAIService.context.getString(R.string.enhanced_tool_warning),
                            )
                    context.roundManager.appendContent(userNeedContent)
                    collector.emit(userNeedContent)
                    try {
                        context.conversationHistory.add(Pair("tool", userNeedContent))
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "addtoolwarningtohistoryfailed", e)
                    }
                }

                // Add current assistant message to conversation history

                AppLogger.d(
                        TAG,
                        "to ${extractedToolInvocations.size} tool，processwhenbetween: ${System.currentTimeMillis() - startTime}ms"
                )
                handleToolInvocation(
                        extractedToolInvocations,
                        context,
                        functionType,
                        collector,
                        enableThinking,
                        enableMemoryQuery,
                        onNonFatalError,
                        onTokenLimitExceeded,
                        maxTokens,
                        tokenUsageThreshold,
                        isSubTask,
                        characterName,
                        avatarUri,
                        roleCardId,
                        chatId,
                        onToolInvocation,
                        stream = stream
                )
                return
            }


            val userNeedContent =
                    ConversationMarkupManager.createWaitForUserNeedContent(
                            context.roundManager.getDisplayContent()
                    )

            handleWaitForUserNeed(context, userNeedContent, isSubTask, characterName, avatarUri)
            AppLogger.d(TAG, "streamdoneprocesswhen: ${System.currentTimeMillis() - startTime}ms")
        } catch (e: Exception) {
            // Catch any exceptions in the processing flow
            AppLogger.e(TAG, "processstreamdonewhenerror", e)
            withContext(Dispatchers.Main) {
                _inputProcessingState.value = InputProcessingState.Idle
            }
        }
    }

    /** Handle task completion logic - simplified version without callbacks */
    private suspend fun handleTaskCompletion(context: MessageExecutionContext, content: String, enableMemoryQuery: Boolean, isSubTask: Boolean, characterName: String? = null, avatarUri: String? = null) {
        // Mark conversation as complete
        context.isConversationActive.set(false)

        // roundManager.clearContent()

        lastReplyContent = context.roundManager.getDisplayContent()

        // Ensure input processing state is updated to completed
        if (!isSubTask) {
        withContext(Dispatchers.Main) {
            _inputProcessingState.value = InputProcessingState.Completed
            }
        }

        // Trigger background memory update (non-blocking, fire-and-forget)
        if (enableMemoryQuery) {
            toolProcessingScope.launch {
                try {
                    val aiService = multiServiceManager.getServiceForFunction(FunctionType.CHAT)
                    BackgroundMemoryUpdater.triggerAfterResponse(
                        context = this@EnhancedAIService.context,
                        conversationHistory = context.conversationHistory,
                        aiResponse = content,
                        aiService = aiService
                    )
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Background memory update failed", e)
                }
            }
        }

        if (!isSubTask) {
        stopAiService(characterName, avatarUri)
        }
    }

    /** Handle wait for user need logic - simplified version without callbacks */
    private suspend fun handleWaitForUserNeed(context: MessageExecutionContext, content: String, isSubTask: Boolean, characterName: String? = null, avatarUri: String? = null) {
        // Mark conversation as complete
        context.isConversationActive.set(false)

        // roundManager.clearContent()

        lastReplyContent = context.roundManager.getDisplayContent()

        // Ensure input processing state is updated to completed
        if (!isSubTask) {
        withContext(Dispatchers.Main) {
            _inputProcessingState.value = InputProcessingState.Completed
            }
        }

        // Trigger background memory update if there's content
        if (content.isNotBlank()) {
            toolProcessingScope.launch {
                try {
                    val aiService = multiServiceManager.getServiceForFunction(FunctionType.CHAT)
                    BackgroundMemoryUpdater.triggerAfterResponse(
                        context = this@EnhancedAIService.context,
                        conversationHistory = context.conversationHistory,
                        aiResponse = content,
                        aiService = aiService
                    )
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Background memory update failed in waitForUserNeed", e)
                }
            }
        }
        if (!isSubTask) {
        stopAiService(characterName, avatarUri)
        }
    }

    /** Handle tool invocation processing - simplified version without callbacks */
    private suspend fun handleToolInvocation(
        toolInvocations: List<ToolInvocation>,
        context: MessageExecutionContext,
        functionType: FunctionType = FunctionType.CHAT,
        collector: StreamCollector<String>,
        enableThinking: Boolean = false,
        enableMemoryQuery: Boolean = true,
        onNonFatalError: suspend (error: String) -> Unit,
        onTokenLimitExceeded: (suspend () -> Unit)? = null,
        maxTokens: Int,
        tokenUsageThreshold: Double,
        isSubTask: Boolean,
        characterName: String? = null,
        avatarUri: String? = null,
        roleCardId: String? = null,
        chatId: String? = null,
        onToolInvocation: (suspend (String) -> Unit)? = null,
        stream: Boolean = true
    ) {
        val startTime = System.currentTimeMillis()

        toolInvocations.forEach { invocation ->
            onToolInvocation?.invoke(invocation.tool.name)
        }

        if (!isSubTask) {
            withContext(Dispatchers.Main) {
                val toolNames = toolInvocations.joinToString(", ") { it.tool.name }
                _inputProcessingState.value = InputProcessingState.ExecutingTool(toolNames)
            }
        }

        val processToolJob = toolProcessingScope.launch {
            val allToolResults = ToolExecutionManager.executeInvocations(
                invocations = toolInvocations,
                toolHandler = toolHandler,
                packageManager = packageManager,
                collector = collector,
                callerName = characterName,
                callerChatId = chatId,
                callerCardId = roleCardId
            )

            if (allToolResults.isNotEmpty()) {
                AppLogger.d(TAG, "toolresultfinish，finalprocess。")
                processToolResults(
                    allToolResults, context, functionType, collector, enableThinking,
                    enableMemoryQuery, onNonFatalError, onTokenLimitExceeded, maxTokens, tokenUsageThreshold, isSubTask,
                    characterName, avatarUri, roleCardId, chatId, onToolInvocation, stream
                )
            }
        }

        val invocationId = java.util.UUID.randomUUID().toString()
        toolExecutionJobs[invocationId] = processToolJob

        try {
            processToolJob.join()
        } finally {
            toolExecutionJobs.remove(invocationId)
        }
    }


    /** Process tool execution result - simplified version without callbacks */
    private suspend fun processToolResults(
            results: List<ToolResult>,
            context: MessageExecutionContext,
            functionType: FunctionType = FunctionType.CHAT,
            collector: StreamCollector<String>,
            enableThinking: Boolean = false,
            enableMemoryQuery: Boolean = true,
            onNonFatalError: suspend (error: String) -> Unit,
            onTokenLimitExceeded: (suspend () -> Unit)? = null,
            maxTokens: Int,
            tokenUsageThreshold: Double,
            isSubTask: Boolean,
            characterName: String? = null,
            avatarUri: String? = null,
            roleCardId: String? = null,
            chatId: String? = null,
            onToolInvocation: (suspend (String) -> Unit)? = null,
            stream: Boolean = true
    ) {
        val startTime = System.currentTimeMillis()
        val toolNames = results.joinToString(", ") { it.toolName }
        AppLogger.d(TAG, "startprocesstoolresult: $toolNames, success: ${results.all { it.success }}")


        // Add transition state
        if (!isSubTask) {
        withContext(Dispatchers.Main) {
            _inputProcessingState.value = InputProcessingState.ProcessingToolResult(toolNames)
            }
        }

        // Check if conversation is still active
        if (!context.isConversationActive.get()) {
            return
        }

        // Tool result processing and subsequent AI request
        val toolResultMessage = results.joinToString("\n") {
            ConversationMarkupManager.formatToolResultForMessage(it)
        }

        // Add tool result to conversation history
        context.conversationHistory.add(Pair("tool", toolResultMessage))

        // Get current conversation history is now just the context's history
        val currentChatHistory = context.conversationHistory

        // context.roundManager.appendContent(toolResultMessage)
        // try { collector.emit(toolResultMessage) } catch (_: Exception) {}

        // Start new round - ensure tool execution response will be shown in a new message
        context.roundManager.startNewRound()
        context.streamBuffer.clear() // Clear buffer to ensure a new message will be created

        // Clearly show we're preparing to send tool result to AI
        if (!isSubTask) {
        withContext(Dispatchers.Main) {
            _inputProcessingState.value = InputProcessingState.ProcessingToolResult(toolNames)
            }
        }

        // Add short delay to make state change more visible
        delay(300)

        // Get all model parameters from preferences (with enabled state)
        val modelParameters = multiServiceManager.getModelParametersForFunction(functionType)

        val serviceForFunction = getAIServiceForFunction(functionType)

        val availableTools = getAvailableToolsForFunction(functionType)

        // After a tool call, check if token usage exceeds the threshold
        if (maxTokens > 0) {
            val currentTokens = serviceForFunction.calculateInputTokens("", currentChatHistory, availableTools)
            val usageRatio = currentTokens.toDouble() / maxTokens.toDouble()

            if (usageRatio >= tokenUsageThreshold) {
                AppLogger.w(TAG, "Token usage ($usageRatio) exceeds threshold ($tokenUsageThreshold) after tool call. Triggering summary.")
                onTokenLimitExceeded?.invoke()
                context.isConversationActive.set(false)
                if (!isSubTask) {
                    stopAiService(characterName, avatarUri)
                }
                return
            }
        }

        _perRequestTokenCounts.value = null

        withContext(Dispatchers.IO) {
            try {
                val aiStartTime = System.currentTimeMillis()
                val responseStream =
                        serviceForFunction.sendMessage(
                                context = this@EnhancedAIService.context,
                                message = toolResultMessage,
                                chatHistory = currentChatHistory,
                                modelParameters = modelParameters,
                                enableThinking = enableThinking,
                                stream = stream,
                                availableTools = availableTools,
                                onTokensUpdated = { input, cachedInput, output ->
                                    _perRequestTokenCounts.value = Pair(input, output)
                                },
                                onNonFatalError = onNonFatalError
                        )

                if (!isSubTask) {
                withContext(Dispatchers.Main) {
                    _inputProcessingState.value =
                            InputProcessingState.Receiving(this@EnhancedAIService.context.getString(R.string.enhanced_receiving_tool_result))
                    }
                }

                // processstream
                var chunkCount = 0
                var totalChars = 0


                responseStream.collect { content ->
                    // updatestreamBuffer
                    context.streamBuffer.append(content)

                    context.roundManager.updateContent(context.streamBuffer.toString())

                    chunkCount++
                    totalChars += content.length



                    collector.emit(content)
                }

                // Update accumulated token counts and persist them
                val inputTokens = serviceForFunction.inputTokenCount
                val cachedInputTokens = serviceForFunction.cachedInputTokenCount
                val outputTokens = serviceForFunction.outputTokenCount
                accumulatedInputTokenCount += inputTokens
                accumulatedOutputTokenCount += outputTokens
                apiPreferences.updateTokensForProviderModel(serviceForFunction.providerModel, inputTokens, outputTokens, cachedInputTokens)

                // Record timestamped usage for dashboard analytics
                apiPreferences.recordTokenUsage(serviceForFunction.providerModel, inputTokens, outputTokens, cachedInputTokens)

                // Update request count
                apiPreferences.incrementRequestCountForProviderModel(serviceForFunction.providerModel)

                AppLogger.d(
                        TAG,
                        "Token count updated after tool result for $functionType. Input: $inputTokens, Output: $outputTokens."
                )

                val processingTime = System.currentTimeMillis() - aiStartTime
                AppLogger.d(TAG, "toolresultAIprocessdone，to $totalChars ，when: ${processingTime}ms")

                processStreamCompletion(
                    context,
                    functionType,
                    collector,
                    enableThinking,
                    enableMemoryQuery,
                    onNonFatalError,
                    onTokenLimitExceeded,
                    maxTokens,
                    tokenUsageThreshold,
                    isSubTask,
                    characterName,
                    avatarUri,
                    roleCardId,
                    chatId,
                    onToolInvocation,
                    stream
                )
            } catch (e: Exception) {
                AppLogger.e(TAG, "processtoolresultwhenoutwrong", e)
                withContext(Dispatchers.Main) {
                    _inputProcessingState.value =
                            InputProcessingState.Error(this@EnhancedAIService.context.getString(R.string.enhanced_process_tool_result_failed, e.message ?: ""))
                }
            }
        }
    }
    /**
     * Auto-continue after the model's response was cut off mid-tool-call (output-token
     * truncation). Re-sends the partial assistant output as an assistant message plus a
     * system-style instruction to continue EXACTLY from where it stopped, then feeds the
     * continuation back through processStreamCompletion so normal tool execution resumes.
     */
    private suspend fun resumeAfterTruncation(
        context: MessageExecutionContext,
        functionType: FunctionType,
        collector: StreamCollector<String>,
        enableThinking: Boolean,
        onNonFatalError: suspend (error: String) -> Unit,
        maxTokens: Int,
        tokenUsageThreshold: Double,
        isSubTask: Boolean,
        characterName: String?,
        avatarUri: String?,
        roleCardId: String?,
        chatId: String?,
        onToolInvocation: (suspend (String) -> Unit)?,
        stream: Boolean
    ) {
        val partial = context.streamBuffer.toString().trim()

        // Record the truncated assistant output in history so the model has its own
        // partial tool call as context for continuing seamlessly.
        try {
            context.conversationHistory.add(Pair("assistant", partial))
            context.conversationHistory.add(
                Pair(
                    "user",
                    "[SYSTEM] Your previous response was cut off by an output-length limit while you were emitting a tool call. Continue from the exact point of interruption: complete the unterminated <tool> block (including its closing </tool> tag) and any remaining parameters. Do NOT repeat any content already emitted and do NOT re-explain."
                )
            )
        } catch (e: Exception) {
            AppLogger.e(TAG, "resumeAfterTruncationhistoryaddfailed", e)
        }

        val modelParameters = multiServiceManager.getModelParametersForFunction(functionType)
        val serviceForFunction = getAIServiceForFunction(functionType)
        val availableTools = getAvailableToolsForFunction(functionType)

        _perRequestTokenCounts.value = null

        withContext(Dispatchers.IO) {
            try {
                // New round so continuation text streams into a fresh buffer segment.
                context.roundManager.startNewRound()
                context.streamBuffer.clear()
                // Seed the round with the partial content so the final display keeps it.
                context.roundManager.updateContent(partial)
                collector.emit("\n")

                if (!isSubTask) {
                    withContext(Dispatchers.Main) {
                        _inputProcessingState.value =
                            InputProcessingState.Receiving(this@EnhancedAIService.context.getString(R.string.enhanced_receiving_response))
                    }
                }

                val responseStream = serviceForFunction.sendMessage(
                    context = this@EnhancedAIService.context,
                    message = context.conversationHistory.lastOrNull()?.second ?: "",
                    chatHistory = context.conversationHistory.dropLast(1),
                    modelParameters = modelParameters,
                    enableThinking = enableThinking,
                    stream = stream,
                    availableTools = availableTools,
                    onTokensUpdated = { input, _, output ->
                        _perRequestTokenCounts.value = Pair(input, output)
                    },
                    onNonFatalError = onNonFatalError
                )

                responseStream.collect { content ->
                    context.streamBuffer.append(content)
                    context.roundManager.appendContent(content)
                    collector.emit(content)
                }

                processStreamCompletion(
                    context, functionType, collector, enableThinking, true,
                    onNonFatalError, null, maxTokens, tokenUsageThreshold, isSubTask,
                    characterName, avatarUri, roleCardId, chatId, onToolInvocation, stream
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, "resumeAfterTruncationfailed", e)
                withContext(Dispatchers.Main) {
                    _inputProcessingState.value = InputProcessingState.Error(
                        this@EnhancedAIService.context.getString(R.string.enhanced_process_tool_result_failed, e.message ?: "")
                    )
                }
            }
        }
    }

    /**
     * Get the current input token count from the last API call
     * @return The number of input tokens used in the most recent request
     */
    fun getCurrentInputTokenCount(): Int {
        return accumulatedInputTokenCount
    }

    /**
     * Get the current output token count from the last API call
     * @return The number of output tokens generated in the most recent response
     */
    fun getCurrentOutputTokenCount(): Int {
        return accumulatedOutputTokenCount
    }

    /** Reset token counters to zero Use this when starting a new conversation */
    fun resetTokenCounters() {
        Companion.resetTokenCounters(context)
    }

    /**
     */
    suspend fun resetTokenCountersForFunction(functionType: FunctionType? = null) {
        Companion.resetTokenCountersForFunction(context, functionType)
    }

    /**
     */
    suspend fun generateSummary(messages: List<Pair<String, String>>): String {
        return generateSummary(messages, null)
    }

    /**
     */
    suspend fun generateSummary(
            messages: List<Pair<String, String>>,
            previousSummary: String?
    ): String {
        return conversationService.generateSummary(messages, previousSummary, multiServiceManager)
    }

    /**
     * @param functionType featuretype
     */
    suspend fun getCurrentInputTokenCountForFunction(functionType: FunctionType): Int {
        return Companion.getCurrentInputTokenCountForFunction(context, functionType)
    }

    /**
     * @param functionType featuretype
     */
    suspend fun getCurrentOutputTokenCountForFunction(functionType: FunctionType): Int {
        return Companion.getCurrentOutputTokenCountForFunction(context, functionType)
    }

    /** Prepare the conversation history with system prompt */
    private suspend fun prepareConversationHistory(
            chatHistory: List<Pair<String, String>>,
            processedInput: String,
            workspacePath: String?,
            workspaceEnv: String?,
            promptFunctionType: PromptFunctionType,
            thinkingGuidance: Boolean,
            customSystemPromptTemplate: String? = null,
            enableMemoryQuery: Boolean,
            roleCardId: String?,
            proxySenderName: String? = null,
            isSubTask: Boolean = false,
            functionType: FunctionType = FunctionType.CHAT
    ): List<Pair<String, String>> {
        // Check if backend image recognition service is configured (for intent-based vision)
        // For subtasks, always disable backend image recognition (only support OCR)
        val hasImageRecognition = if (isSubTask) false else multiServiceManager.hasImageRecognitionConfigured()
        val hasAudioRecognition = if (isSubTask) false else multiServiceManager.hasAudioRecognitionConfigured()
        val hasVideoRecognition = if (isSubTask) false else multiServiceManager.hasVideoRecognitionConfigured()

        val config = multiServiceManager.getModelConfigForFunction(functionType)
        val useToolCallApi = config.enableToolCall
        val chatModelHasDirectImage = config.enableDirectImageProcessing
        val chatModelHasDirectAudio = config.enableDirectAudioProcessing
        val chatModelHasDirectVideo = config.enableDirectVideoProcessing
        // Gospel: ToolNeuron + PocketPal disable tools/memory for local gguf small models
        val isLocal = config.apiProviderType == com.twent.data.model.ApiProviderType.LLAMA_CPP
                || config.apiProviderType == com.twent.data.model.ApiProviderType.MNN

        return conversationService.prepareConversationHistory(
                chatHistory,
                processedInput,
                workspacePath,
                workspaceEnv,
                packageManager,
                promptFunctionType,
                thinkingGuidance,
                customSystemPromptTemplate,
                enableMemoryQuery,
                roleCardId,
                proxySenderName,
                hasImageRecognition,
                hasAudioRecognition,
                hasVideoRecognition,
                chatModelHasDirectAudio,
                chatModelHasDirectVideo,
                useToolCallApi,
                chatModelHasDirectImage,
                functionType,
                isLocalProvider = isLocal
        )
    }

    /** Cancel the current conversation */
    fun cancelConversation() {
        // Set conversation inactive
        // isConversationActive.set(false) // This is now per-context, can't set a global one

        // Cancel all underlying AIService streaming instances
        initScope.launch {
            runCatching {
                multiServiceManager.cancelAllStreaming()
            }.onFailure { e ->
                AppLogger.e(TAG, "cancelAIServicestreamoutputfailed", e)
            }
        }

        // Cancel all tool executions
        cancelAllToolExecutions()

        // Clean up current conversation content
        // roundManager.clearContent() // This is now per-context, can't clear a global one
        AppLogger.d(TAG, "Conversation canceled")

        // Reset input processing state
        _inputProcessingState.value = InputProcessingState.Idle

        // Reset per-request token counts
        _perRequestTokenCounts.value = null

        // Clear callback references
        currentResponseCallback = null
        currentCompleteCallback = null

        stopAiService()

        AppLogger.d(TAG, "Conversation cancellation complete")
    }

    /** Cancel all tool executions */
    private fun cancelAllToolExecutions() {
        toolProcessingScope.coroutineContext.cancelChildren()
    }

    /**
     * getavailabletoollist（used forTool Call API）
     */
    private suspend fun getAvailableToolsForFunction(functionType: FunctionType): List<ToolPrompt>? {
        return try {
            val config = multiServiceManager.getModelConfigForFunction(functionType)
            // Gospel: local gguf models are weak — ToolNeuron/PocketPal disable tools for local
            // Sending 80+ tool definitions to a 0.5B model overflows n_ctx and stalls TTFT.
            if (config.apiProviderType == com.twent.data.model.ApiProviderType.LLAMA_CPP
                || config.apiProviderType == com.twent.data.model.ApiProviderType.MNN) {
                AppLogger.d(TAG, "local provider ${config.apiProviderType} — suppressing tools (gospel: weak local model)")
                return null
            }
            val enableTools = apiPreferences.enableToolsFlow.first()
            val enableMemoryQuery = apiPreferences.enableMemoryQueryFlow.first()

            if (!enableTools && !enableMemoryQuery) {
                AppLogger.d(TAG, "globalsettingsdisabledtooland，nextnotTool Calltool")
                return null
            }

            // checkyesnoenableTool Call
            if (!config.enableToolCall) {
                return null
            }

            val isEnglish = LocaleUtils.getCurrentLanguage(context) == "en"

            val hasBackendImageRecognition = multiServiceManager.hasImageRecognitionConfigured()

            val hasBackendAudioRecognition = multiServiceManager.hasAudioRecognitionConfigured()
            val hasBackendVideoRecognition = multiServiceManager.hasVideoRecognitionConfigured()

            val safBookmarkNames = runCatching {
                apiPreferences.safBookmarksFlow.first().map { it.name }
            }.getOrElse { emptyList() }

            val chatModelHasDirectImage = config.enableDirectImageProcessing

            val chatModelHasDirectAudio = config.enableDirectAudioProcessing
            val chatModelHasDirectVideo = config.enableDirectVideoProcessing

            val categories = if (isEnglish) {
                SystemToolPrompts.getAIAllCategoriesEn(
                    hasBackendImageRecognition = hasBackendImageRecognition,
                    chatModelHasDirectImage = chatModelHasDirectImage,
                    hasBackendAudioRecognition = hasBackendAudioRecognition,
                    hasBackendVideoRecognition = hasBackendVideoRecognition,
                    chatModelHasDirectAudio = chatModelHasDirectAudio,
                    chatModelHasDirectVideo = chatModelHasDirectVideo,
                    safBookmarkNames = safBookmarkNames
                )
            } else {
                SystemToolPrompts.getAIAllCategoriesEn(
                    hasBackendImageRecognition = hasBackendImageRecognition,
                    chatModelHasDirectImage = chatModelHasDirectImage,
                    hasBackendAudioRecognition = hasBackendAudioRecognition,
                    hasBackendVideoRecognition = hasBackendVideoRecognition,
                    chatModelHasDirectAudio = chatModelHasDirectAudio,
                    chatModelHasDirectVideo = chatModelHasDirectVideo,
                    safBookmarkNames = safBookmarkNames
                )
            }

            val memoryCategoryName = context.getString(R.string.enhanced_memory_tools_category)

            val memoryTools = categories
                .firstOrNull { it.categoryName == memoryCategoryName }
                ?.tools
                ?: emptyList()

            val nonMemoryTools = categories
                .filter { it.categoryName != memoryCategoryName }
                .flatMap { it.tools }

            val selectedTools = mutableListOf<ToolPrompt>()
            if (enableTools) {
                selectedTools.addAll(nonMemoryTools)
            }
            if (enableMemoryQuery) {
                selectedTools.addAll(memoryTools)
            }

            if (selectedTools.isEmpty()) {
                AppLogger.d(TAG, "according tocurrenttool/onoff，notselectTool Calltool")
                return null
            }

            AppLogger.d(
                TAG,
                "Tool Callenabled， ${selectedTools.size} tool (enableTools=$enableTools, enableMemoryQuery=$enableMemoryQuery)"
            )
            selectedTools
        } catch (e: Exception) {
            AppLogger.e(TAG, "gettoollistfailed", e)
            null
        }
    }

    // --- Service Lifecycle Management ---

    private fun startAiService(characterName: String? = null, avatarUri: String? = null) {
        val refCount = FOREGROUND_REF_COUNT.incrementAndGet()
        try {
            val updateIntent = Intent(context, AIForegroundService::class.java).apply {
                putExtra(AIForegroundService.EXTRA_STATE, AIForegroundService.STATE_RUNNING)
                if (characterName != null) {
                    putExtra(AIForegroundService.EXTRA_CHARACTER_NAME, characterName)
                }
                if (avatarUri != null) {
                    putExtra(AIForegroundService.EXTRA_AVATAR_URI, avatarUri)
                }
            }
            context.startService(updateIntent)
        } catch (e: Exception) {
            AppLogger.e(TAG, "updateAIfrontserviceformediumstatefailed: ${e.message}", e)
        }

        if (refCount == 1) {
            ActivityLifecycleManager.checkAndApplyKeepScreenOn(true)
        }
    }

    private fun stopAiService(characterName: String? = null, avatarUri: String? = null) {
        val remaining = run {
            var remainingValue = -1
            while (true) {
                val current = FOREGROUND_REF_COUNT.get()
                if (current <= 0) {
                    remainingValue = -1
                    break
                }
                val next = current - 1
                if (FOREGROUND_REF_COUNT.compareAndSet(current, next)) {
                    remainingValue = next
                    break
                }
            }
            remainingValue
        }
        if (remaining < 0) return
        if (remaining > 0) return
         if (AIForegroundService.isRunning.get()) {
             AppLogger.d(TAG, "updateAIfrontserviceforstate...")

            try {
                val stopIntent = Intent(context, AIForegroundService::class.java).apply {
                    putExtra(AIForegroundService.EXTRA_CHARACTER_NAME, characterName)
                    putExtra(AIForegroundService.EXTRA_REPLY_CONTENT, lastReplyContent)
                    putExtra(AIForegroundService.EXTRA_AVATAR_URI, avatarUri)
                    putExtra(AIForegroundService.EXTRA_STATE, AIForegroundService.STATE_IDLE)
                }

                AppLogger.d(TAG, "notifydata(idle) - role: $characterName, contentlong: ${lastReplyContent?.length}, avatar: $avatarUri")

                context.startService(stopIntent)
            } catch (e: Exception) {
                AppLogger.e(TAG, "updateAIfrontserviceforstatefailed: ${e.message}", e)
            }
        } else {
            AppLogger.d(TAG, "AIfrontservicenotin，noneneedupdatestate。")
        }

        ActivityLifecycleManager.checkAndApplyKeepScreenOn(false)
    }

    /**
     * @param originalContent originalfilecontent
     */
    suspend fun applyFileBinding(
            originalContent: String,
            aiGeneratedCode: String
    ): Pair<String, String> {
        return fileBindingService.processFileBinding(
                originalContent,
                aiGeneratedCode
        )
    }

    /**
     */
    suspend fun translateText(text: String): String {
        return conversationService.translateText(text, multiServiceManager)
    }

    /**
     * @param toolDescriptions tooldescriptionlist
     */
    suspend fun generatePackageDescription(
        pluginName: String,
        toolDescriptions: List<String>
    ): String {
        return conversationService.generatePackageDescription(pluginName, toolDescriptions, multiServiceManager)
    }


    /**
     * Manually saves the current conversation to the problem library.
     * @param conversationHistory The history of the conversation to save.
     * @param lastContent The content of the last message in the conversation.
     */
    suspend fun saveConversationToMemory(
        conversationHistory: List<Pair<String, String>>,
        lastContent: String
    ) {
            AppLogger.d(TAG, "manualtriggerupdate...")
            withContext(Dispatchers.IO) { // Use withContext to wait for completion
                try {
                    com.twent.api.chat.library.ProblemLibrary.saveProblemAsync(
                        context,
                        toolHandler,
                        conversationHistory,
                        lastContent,
                        multiServiceManager.getServiceForFunction(FunctionType.PROBLEM_LIBRARY)
                    )
                    AppLogger.d(TAG, "manualupdatesuccess")
                } catch (e: Exception) {
                    AppLogger.e(TAG, "manualupdatefailed", e)
                    throw e
                }
        }
    }

    /**
     * @param imagePath imagepath
     */
    suspend fun analyzeImageWithIntent(imagePath: String, userIntent: String?): String {
        return conversationService.analyzeImageWithIntent(imagePath, userIntent, multiServiceManager)
    }

    suspend fun analyzeAudioWithIntent(audioPath: String, userIntent: String?): String {
        return conversationService.analyzeAudioWithIntent(audioPath, userIntent, multiServiceManager)
    }

    suspend fun analyzeVideoWithIntent(videoPath: String, userIntent: String?): String {
        return conversationService.analyzeVideoWithIntent(videoPath, userIntent, multiServiceManager)
    }

    suspend fun completions(prompt: String, imageUris: List<String>, toolInvocations: List<String>): String {
        return try {
            val result = sendMessage(
                message = prompt,
                maxTokens = 4096,
                tokenUsageThreshold = 0.8,
                stream = false
            )
            var fullResponse = ""
            result.collect { chunk ->
                fullResponse += chunk
            }
            fullResponse
        } catch (e: Exception) {
            ""
        }
    }

}
