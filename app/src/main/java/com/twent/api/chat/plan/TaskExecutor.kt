package com.twent.api.chat.plan

import android.content.Context
import com.twent.util.AppLogger
import com.twent.api.chat.EnhancedAIService
import com.twent.R
import com.twent.data.model.FunctionType
import com.twent.data.model.PromptFunctionType
import com.twent.util.ChatMarkupRegex
import com.twent.util.ChatUtils
import com.twent.util.stream.Stream
import com.twent.util.stream.stream
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext

/**
 */
class TaskExecutor(
    private val context: Context,
    private val enhancedAIService: EnhancedAIService
) {
    companion object {
        private const val TAG = "TaskExecutor"
    }
    
    // taskresultstorage
    private val taskResults = ConcurrentHashMap<String, String>()
    private val taskMutex = Mutex()
    private val runningTasks = ConcurrentHashMap<String, Job>()
    
    /**
     * @param originalMessage originalusermessage
     * @param chatHistory chathistory
     */
    suspend fun executeSubtasks(
        graph: ExecutionGraph,
        originalMessage: String,
        chatHistory: List<Pair<String, String>>,
        workspacePath: String?,
        maxTokens: Int,
        tokenUsageThreshold: Double,
        onNonFatalError: suspend (error: String) -> Unit
    ): Stream<String> = stream {
        try {
            taskResults.clear()
            runningTasks.clear()

            val (isValid, errorMessage) = PlanParser.validateExecutionGraph(graph)
            if (!isValid) {
                emit("<error>❌ ${context.getString(R.string.plan_error_graph_validation_failed)}: $errorMessage</error>\n")
                return@stream
            }

            val sortedTasks = PlanParser.topologicalSort(graph)
            if (sortedTasks.isEmpty()) {
                emit("<error>❌ ${context.getString(R.string.plan_error_topological_sort_failed)}</error>\n")
                return@stream
            }

            emit("<log>📋 ${context.getString(R.string.plan_log_starting_execution, sortedTasks.size)}</log>\n")

            coroutineScope {
                val job = SupervisorJob()
                val scope = CoroutineScope(Dispatchers.IO + job)

                try {
                    executeTasksInOrder(scope, sortedTasks, originalMessage, chatHistory, workspacePath, maxTokens, tokenUsageThreshold, onNonFatalError) { message ->
                        emit(message)
                    }
                } finally {
                    job.cancel() // onlycancelandtaskrelated Job
                    runningTasks.clear()
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "taskwhenerror", e)
            emit("<error>❌ ${context.getString(R.string.plan_error_execution_failed)}: ${e.message}</error>\n")
        }
    }

    suspend fun summarize(
        graph: ExecutionGraph,
        originalMessage: String,
        chatHistory: List<Pair<String, String>>,
        workspacePath: String?,
        maxTokens: Int,
        tokenUsageThreshold: Double,
        onNonFatalError: suspend (error: String) -> Unit
    ): Stream<String> = stream {
        try {
            val summaryStream = executeFinalSummary(
                graph,
                originalMessage,
                chatHistory,
                workspacePath,
                maxTokens,
                tokenUsageThreshold,
                onNonFatalError
            )

            summaryStream.collect { chunk ->
                emit(chunk)
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "finalwhenerror", e)
        }
    }

    /**
     */
    private suspend fun executeTasksInOrder(
        scope: CoroutineScope,
        sortedTasks: List<TaskNode>,
        originalMessage: String,
        chatHistory: List<Pair<String, String>>,
        workspacePath: String?,
        maxTokens: Int,
        tokenUsageThreshold: Double,
        onNonFatalError: suspend (error: String) -> Unit,
        onMessage: suspend (String) -> Unit
    ) {
        val completedTasks = mutableSetOf<String>()
        val taskMap = sortedTasks.associateBy { it.id }
        
        val pendingTasks = sortedTasks.toMutableList()
        
        while (pendingTasks.isNotEmpty()) {
            val readyTasks = pendingTasks.filter { task ->
                task.dependencies.all { depId -> completedTasks.contains(depId) }
            }
            
            if (readyTasks.isEmpty()) {
                onMessage("<error>❌ ${context.getString(R.string.plan_error_no_executable_tasks)}</error>\n")
                break
            }
            
            val jobs = readyTasks.map { task ->
                scope.async {
                    executeTask(task, originalMessage, chatHistory, workspacePath, maxTokens, tokenUsageThreshold, onNonFatalError, onMessage)
                }
            }
            
            jobs.awaitAll()
            
            readyTasks.forEach { task ->
                completedTasks.add(task.id)
                pendingTasks.remove(task)
            }
        }
    }
    
    /**
     */
    private suspend fun executeTask(
        task: TaskNode,
        originalMessage: String,
        chatHistory: List<Pair<String, String>>,
        workspacePath: String?,
        maxTokens: Int,
        tokenUsageThreshold: Double,
        onNonFatalError: suspend (error: String) -> Unit,
        onMessage: suspend (String) -> Unit
    ) {
        val job = coroutineContext[Job]
        if (job == null) {
            onMessage("""<update id="${task.id}" status="FAILED" error="Task execution context error"/>""" + "\n")
            return
        }

        val toolCount = AtomicInteger(0)

        runningTasks[task.id] = job
        try {
            onMessage("""<update id="${task.id}" status="IN_PROGRESS" tool_count="0"/>""" + "\n")
            
            val contextInfo = buildTaskContext(task, originalMessage)
            
            val fullInstruction = buildFullInstruction(task, contextInfo)
            
            val resultBuilder = StringBuilder()
            
            val stream = enhancedAIService.sendMessage(
                message = fullInstruction,
                chatHistory = emptyList(), // tasknotchathistory，contextalreadyinmedium
                workspacePath = workspacePath,
                functionType = FunctionType.CHAT,
                promptFunctionType = PromptFunctionType.CHAT,
                enableThinking = false,
                thinkingGuidance = false,
                enableMemoryQuery = false,
                maxTokens = maxTokens,
                tokenUsageThreshold = tokenUsageThreshold,
                onNonFatalError = onNonFatalError,
                customSystemPromptTemplate = com.twent.core.config.SystemPromptConfig.SUBTASK_AGENT_PROMPT_TEMPLATE,
                isSubTask = true,
                onToolInvocation = { toolName ->
                    val count = toolCount.incrementAndGet()
                    onMessage("""<update id="${task.id}" status="IN_PROGRESS" tool_count="$count"/>""" + "\n")
                }
            )
            
            stream.collect { chunk ->
                resultBuilder.append(chunk)
                // onMessage(chunk)
            }
            
            val result = extractFinalNonToolAssistantContent(resultBuilder.toString())

            // storagetaskresult
            taskMutex.withLock {
                taskResults[task.id] = result
            }
            
            onMessage("""<update id="${task.id}" status="COMPLETED" tool_count="${toolCount.get()}"/>""" + "\n")
            
        } catch (e: Exception) {
            if (e is CancellationException) {
                AppLogger.d(TAG, "Task ${task.id} was cancelled.")
                onMessage("""<update id="${task.id}" status="FAILED" tool_count="${toolCount.get()}" error="${context.getString(R.string.plan_error_task_cancelled)}"/>""" + "\n")
            } else {
                AppLogger.e(TAG, "task ${task.id} whenerror", e)
                val errorMessage = e.message ?: "Unknown error"
                val escapedError = errorMessage.replace("\"", "&quot;")
                onMessage("""<update id="${task.id}" status="FAILED" tool_count="${toolCount.get()}" error="$escapedError"/>""" + "\n")

                taskMutex.withLock {
                    taskResults[task.id] = context.getString(R.string.task_error_execution_failed, e.message ?: "")
                }
            }
        } finally {
            runningTasks.remove(task.id)
        }
    }
    
    /**
     * buildtaskcontextinformation
     */
    private suspend fun buildTaskContext(task: TaskNode, originalMessage: String): String {
        val contextBuilder = StringBuilder()

        contextBuilder.appendLine(context.getString(R.string.task_context_original_request, originalMessage))
        contextBuilder.appendLine(context.getString(R.string.task_context_current_task, task.name))

        if (task.dependencies.isNotEmpty()) {
            contextBuilder.appendLine(context.getString(R.string.task_context_dependency_results))
            taskMutex.withLock {
                task.dependencies.forEach { depId ->
                    val depResult = taskResults[depId]
                    if (depResult != null) {
                        contextBuilder.appendLine(context.getString(R.string.task_context_task_result, depId, depResult))
                    }
                }
            }
        }

        return contextBuilder.toString()
    }
    
    /**
     */
    private fun buildFullInstruction(task: TaskNode, contextInfo: String): String {
        return context.getString(R.string.task_instruction_with_context, contextInfo, task.instruction).trim()
    }

    private fun extractFinalNonToolAssistantContent(raw: String): String {
        val noThinking = ChatUtils.removeThinkingContent(raw.trim())

        val lastToolLike = ChatMarkupRegex.toolOrToolResultBlock.findAll(noThinking).lastOrNull()
        val tail =
            if (lastToolLike != null) {
                noThinking.substring(lastToolLike.range.last + 1)
            } else {
                noThinking
            }

        fun stripMarkup(text: String): String {
            return text
                .replace(ChatMarkupRegex.toolTag, "")
                .replace(ChatMarkupRegex.toolSelfClosingTag, "")
                .replace(ChatMarkupRegex.toolResultTag, "")
                .replace(ChatMarkupRegex.toolResultSelfClosingTag, "")
                .replace(ChatMarkupRegex.statusTag, "")
                .replace(ChatMarkupRegex.statusSelfClosingTag, "")
                .trim()
        }

        val tailStripped = stripMarkup(tail)
        if (tailStripped.isNotBlank()) {
            return tailStripped
        }

        val fullStripped = stripMarkup(noThinking)
        if (fullStripped.isBlank()) {
            return ""
        }

        return fullStripped
            .split(Regex("\\n\\s*\\n+"))
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .lastOrNull()
            ?: fullStripped
    }
    
    /**
     */
    private suspend fun executeFinalSummary(
        graph: ExecutionGraph,
        originalMessage: String,
        chatHistory: List<Pair<String, String>>,
        workspacePath: String?,
        maxTokens: Int,
        tokenUsageThreshold: Double,
        onNonFatalError: suspend (error: String) -> Unit
    ): Stream<String> {
        try {
            val summaryContext = buildSummaryContext(originalMessage, graph)
            
            val fullSummaryInstruction = """
$summaryContext

according towithuptaskresult，donewithdowntask:
$graph.finalSummaryInstruction

complete、finaltime。
            """.trim()

            return enhancedAIService.sendMessage(
                message = fullSummaryInstruction,
                chatHistory = chatHistory,
                workspacePath = workspacePath,
                functionType = FunctionType.CHAT,
                promptFunctionType = PromptFunctionType.CHAT,
                enableThinking = false,
                thinkingGuidance = false,
                enableMemoryQuery = false,
                maxTokens = maxTokens,
                tokenUsageThreshold = tokenUsageThreshold,
                onNonFatalError = onNonFatalError,
                isSubTask = false // offkey：notyestask，letitsnormalstatestream
            )

        } catch (e: Exception) {
            AppLogger.e(TAG, "finalwhenerror", e)
            return stream { emit("${context.getString(R.string.plan_error_summary_failed)}: ${e.message}") }
        }
    }
    
    /**
     */
    private suspend fun buildSummaryContext(originalMessage: String, graph: ExecutionGraph): String {
        val contextBuilder = StringBuilder()

        contextBuilder.appendLine(context.getString(R.string.task_context_original_request, originalMessage))

        val allDependencyIds = graph.tasks.flatMap { it.dependencies }.toSet()
        val allTaskIds = graph.tasks.map { it.id }.toSet()
        val leafTaskIds = allTaskIds - allDependencyIds

        contextBuilder.appendLine(context.getString(R.string.task_summary_key_results))

        val taskIdsToSummarize = if (leafTaskIds.isNotEmpty()) leafTaskIds else allTaskIds

        taskMutex.withLock {
            taskIdsToSummarize.forEach { taskId ->
                taskResults[taskId]?.let { result ->
                    val taskName = graph.tasks.find { it.id == taskId }?.name ?: taskId
                    contextBuilder.appendLine("- $taskName: $result")
                contextBuilder.appendLine()
                }
            }
        }

        return contextBuilder.toString()
    }
    
    /**
     */
    fun cancelAllTasks() {
        runningTasks.values.forEach { job ->
            job.cancel()
        }
        runningTasks.clear()
        taskResults.clear()
    }
} 