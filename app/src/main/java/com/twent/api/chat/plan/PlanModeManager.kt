package com.twent.api.chat.plan

import android.content.Context
import com.twent.util.AppLogger
import com.twent.api.chat.EnhancedAIService
import com.twent.R
import com.twent.data.model.FunctionType
import com.twent.data.model.PromptFunctionType
import com.twent.data.model.InputProcessingState
import com.twent.util.ChatUtils
import com.twent.util.stream.Stream
import com.twent.util.stream.stream
import com.google.gson.Gson
import java.util.concurrent.atomic.AtomicBoolean

/**
 */
class PlanModeManager(
    private val context: Context,
    private val enhancedAIService: EnhancedAIService
) {
    private val isCancelled = AtomicBoolean(false)

    companion object {
        private const val TAG = "PlanModeManager"

        private const val PLAN_GENERATION_PROMPT = """
youyestask。userwillyoudescriptioncomplexcomplextaskorissue，youneedwantwillitsunderstandformanycanwithconcurrencyortask。

perwithdownJSONformatback：

```json
{
  "tasks": [
    {
      "id": "task_1",
      "name": "taskdescription",
      "instruction": "concrete，willbysendAI",
      "dependencies": [],
      "type": "chat"
    },
    {
      "id": "task_2",
      "name": "taskdescription",
      "instruction": "concrete",
      "dependencies": ["task_1"],
      "type": "chat"
    }
  ],
  "final_summary_instruction": "according totaskresult，finalcompletetime"
}
```

：
1. willcomplexcomplextaskunderstandfor3-6pairindependenttask
2. correcteachtaskalllightcorrect
3. settingstaskbetweendependentoff，supportconcurrency
4. tasktypeallfor"chat"
5. eachinstructionthisyescomplete、canwithindependent
6. finalthiscantaskresult

userrequestdone。
        """
    }
    
    private val taskExecutor = TaskExecutor(context, enhancedAIService)
    
    /**
     * @param userMessage usermessage
     * @param chatHistory chathistory
     */
    suspend fun executeDeepSearchMode(
        userMessage: String,
        chatHistory: List<Pair<String, String>>,
        workspacePath: String?,
        maxTokens: Int,
        tokenUsageThreshold: Double,
        onNonFatalError: suspend (error: String) -> Unit
    ): Stream<String> = stream {
        
        isCancelled.set(false) // cancelstate
        try {
            enhancedAIService.setInputProcessingState(
                InputProcessingState.Processing(context.getString(R.string.plan_mode_executing_deep_search))
            )

            emit("<log>🧠 ${context.getString(R.string.plan_mode_starting)}</log>\n")
            emit("<log>📊 ${context.getString(R.string.plan_mode_analyzing_request)}</log>\n")

            enhancedAIService.setInputProcessingState(
                InputProcessingState.Processing(context.getString(R.string.plan_mode_generating_plan))
            )
            
            val executionGraph = generateExecutionPlan(
                userMessage, 
                chatHistory, 
                workspacePath, 
                maxTokens, 
                tokenUsageThreshold, 
                onNonFatalError
            )
            
            if (isCancelled.get()) {
                emit("<log>🟡 ${context.getString(R.string.plan_mode_task_cancelled)}</log>\n")
                return@stream
            }

            if (executionGraph == null) {
                emit("<error>❌ ${context.getString(R.string.plan_mode_failed_to_generate_plan)}</error>\n")
                enhancedAIService.setInputProcessingState(
                    InputProcessingState.Idle
                )
                return@stream
            }
            
            emit("<plan>\n")
            
            val gson = Gson()
            val planJson = gson.toJson(executionGraph)
            emit("<graph><![CDATA[$planJson]]></graph>\n")

            // emit("\n" + "=".repeat(50) + "\n")
            
            enhancedAIService.setInputProcessingState(
                InputProcessingState.Processing(context.getString(R.string.plan_mode_executing_subtasks))
            )
            
            val executionStream = taskExecutor.executeSubtasks(
                executionGraph,
                userMessage,
                chatHistory,
                workspacePath,
                maxTokens,
                tokenUsageThreshold,
                onNonFatalError
            )
            
            executionStream.collect { message ->
                emit(message)
            }

            if (isCancelled.get()) {
                emit("<log>🟡 ${context.getString(R.string.plan_mode_cancelling)}</log>\n")
                emit("</plan>\n")
                return@stream
            }

            emit("<log>🎯 ${context.getString(R.string.plan_mode_all_tasks_completed)}</log>\n")

            emit("</plan>\n")

            enhancedAIService.setInputProcessingState(
                InputProcessingState.Processing(context.getString(R.string.plan_mode_summarizing_results))
            )
            
            val summaryStream = taskExecutor.summarize(
                executionGraph,
                userMessage,
                chatHistory,
                workspacePath,
                maxTokens,
                tokenUsageThreshold,
                onNonFatalError
            )

            summaryStream.collect { message ->
                emit(message)
            }
            
            enhancedAIService.setInputProcessingState(
                InputProcessingState.Completed
            )
            
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException || isCancelled.get()) {
                AppLogger.d(TAG, "deepmodebycancel")
                emit("<log>🟡 ${context.getString(R.string.plan_mode_cancelled)}</log>\n")
            } else {
                AppLogger.e(TAG, "deepmodefailed", e)
                emit("<error>❌ ${context.getString(R.string.plan_mode_execution_failed)}: ${e.message}</error>\n")
            }
            enhancedAIService.setInputProcessingState(
                InputProcessingState.Idle
            )
        } finally {
            isCancelled.set(false) // correctinexitwhenstate
        }
    }
    
    /**
     */
    private suspend fun generateExecutionPlan(
        userMessage: String,
        chatHistory: List<Pair<String, String>>,
        workspacePath: String?,
        maxTokens: Int,
        tokenUsageThreshold: Double,
        onNonFatalError: suspend (error: String) -> Unit
    ): ExecutionGraph? {
        try {
            val planningRequest = buildPlanningRequest(userMessage)
            
            val planningService = enhancedAIService.getAIServiceForFunction(FunctionType.CHAT)

            val planningHistory = listOf(Pair("system", planningRequest))

            val planningStream = planningService.sendMessage(
                context = context,
                message = context.getString(R.string.plan_generate_detailed_plan),
                chatHistory = planningHistory, // includingsystemhistory
                modelParameters = emptyList(), // correcttypefor List
                enableThinking = false,
                stream = true, // lightcorrectenablestream
                onTokensUpdated = { _, _, _ -> }, // null token updatecallback
                onNonFatalError = onNonFatalError
            )
            val planBuilder = StringBuilder()
            planningStream.collect { chunk ->
                if (isCancelled.get()) {
                    planningService.cancelStreaming()
                    throw kotlinx.coroutines.CancellationException("plan generation cancelled")
                }
                planBuilder.append(chunk)
            }

            if (isCancelled.get()) {
                return null
            }
            
            val planResponse = ChatUtils.removeThinkingContent(planBuilder.toString().trim())
            AppLogger.d(TAG, "AIdone: $planResponse")
            
            val executionGraph = PlanParser.parseExecutionGraph(planResponse)
            if (executionGraph == null) {
                AppLogger.e(TAG, "parsefailed")
                return null
            }
            
            val (isValid, errorMessage) = PlanParser.validateExecutionGraph(executionGraph)
            if (!isValid) {
                AppLogger.e(TAG, "verifyfailed: $errorMessage")
                return null
            }
            
            AppLogger.d(TAG, "doneverifysuccess，including ${executionGraph.tasks.size} task")
            return executionGraph
            
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) {
                AppLogger.d(TAG, "donebycancel")
            } else {
                AppLogger.e(TAG, "donewhenerror", e)
            }
            return null
        }
    }
    
    /**
     */
    private fun buildPlanningRequest(userMessage: String): String {
        return """
$PLAN_GENERATION_PROMPT

user request：
$userMessage
        """.trim()
    }
    
    /**
     */
    fun cancel() {
        isCancelled.set(true)
        taskExecutor.cancelAllTasks()
        AppLogger.d(TAG, "PlanModeManager cancel called")
    }
    
    /**
     */
    fun shouldUseDeepSearchMode(message: String): Boolean {
        val messageLength = message.length
        val complexityIndicators = listOf(
            context.getString(R.string.plan_complexity_analyze),
            context.getString(R.string.plan_complexity_compare),
            context.getString(R.string.plan_complexity_research),
            context.getString(R.string.plan_complexity_investigate),
            context.getString(R.string.plan_complexity_summarize),
            context.getString(R.string.plan_complexity_evaluate),
            context.getString(R.string.plan_complexity_plan),
            context.getString(R.string.plan_complexity_design),
            context.getString(R.string.plan_complexity_develop),
            context.getString(R.string.plan_complexity_detailed),
            context.getString(R.string.plan_complexity_comprehensive),
            context.getString(R.string.plan_complexity_in_depth),
            context.getString(R.string.plan_complexity_systematic),
            context.getString(R.string.plan_complexity_comprehensive_synthetic),
            context.getString(R.string.plan_complexity_multi_angle),
            context.getString(R.string.plan_complexity_steps),
            context.getString(R.string.plan_complexity_solution),
            context.getString(R.string.plan_complexity_several),
            context.getString(R.string.plan_complexity_multiple_aspects),
            context.getString(R.string.plan_complexity_detailed_explain),
            context.getString(R.string.plan_complexity_specific_analysis),
            context.getString(R.string.plan_complexity_how_to_implement),
            context.getString(R.string.plan_complexity_implementation_plan)
        )
        
        val hasComplexityIndicators = complexityIndicators.any { indicator ->
            message.contains(indicator, ignoreCase = true)
        }
        
        return messageLength > 50 || hasComplexityIndicators
    }
} 