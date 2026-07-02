package com.twent.api.chat.plan

import com.twent.R
import com.twent.core.application.OperitApplication
import com.twent.util.AppLogger
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import java.util.*

/**
 */
object PlanParser {
    private const val TAG = "PlanParser"
    private val gson = Gson()
    
    /**
     */
    fun parseExecutionGraph(jsonString: String): ExecutionGraph? {
        return try {
            val cleanedJson = extractJsonFromResponse(jsonString)
            AppLogger.d(TAG, "parsegraph: $cleanedJson")
            gson.fromJson(cleanedJson, ExecutionGraph::class.java)
        } catch (e: JsonSyntaxException) {
            AppLogger.e(TAG, "parsegraphfailed: JSON error", e)
            null
        } catch (e: Exception) {
            AppLogger.e(TAG, "parsegraphfailed: unknownerror", e)
            null
        }
    }
    
    /**
     */
    private fun extractJsonFromResponse(response: String): String {
        val firstBrace = response.indexOf('{')
        val lastBrace = response.lastIndexOf('}')
        
        return if (firstBrace != -1 && lastBrace != -1 && firstBrace < lastBrace) {
            response.substring(firstBrace, lastBrace + 1)
        } else {
            response
        }
    }
    
    /**
     */
    fun topologicalSort(graph: ExecutionGraph): List<TaskNode> {
        val tasks = graph.tasks
        val taskMap = tasks.associateBy { it.id }
        val inDegree = mutableMapOf<String, Int>()
        val adjList = mutableMapOf<String, MutableList<String>>()
        
        // initialize
        tasks.forEach { task ->
            inDegree[task.id] = 0
            adjList[task.id] = mutableListOf()
        }
        
        tasks.forEach { task ->
            task.dependencies.forEach { depId ->
                if (taskMap.containsKey(depId)) {
                    adjList[depId]?.add(task.id)
                    inDegree[task.id] = inDegree[task.id]!! + 1
                } else {
                    AppLogger.w(TAG, OperitApplication.instance.getString(R.string.plan_task_dependency_not_exist, task.id, depId))
                }
            }
        }
        
        val queue: Queue<String> = LinkedList()
        val result = mutableListOf<TaskNode>()
        
        inDegree.forEach { (taskId, degree) ->
            if (degree == 0) {
                queue.offer(taskId)
            }
        }
        
        while (queue.isNotEmpty()) {
            val currentId = queue.poll() ?: break
            val currentTask = taskMap[currentId]
            if (currentTask != null) {
                result.add(currentTask)
                
                adjList[currentId]?.forEach { neighborId ->
                    inDegree[neighborId] = inDegree[neighborId]!! - 1
                    if (inDegree[neighborId] == 0) {
                        queue.offer(neighborId)
                    }
                }
            }
        }
        
        if (result.size != tasks.size) {
            AppLogger.e(TAG, OperitApplication.instance.getString(R.string.plan_circular_dependency) + "，noneinto")
            return emptyList()
        }
        
        AppLogger.d(TAG, "done，: ${result.map { it.id }}")
        return result
    }
    
    /**
     */
    fun validateExecutionGraph(graph: ExecutionGraph): Pair<Boolean, String> {
        val taskIds = graph.tasks.map { it.id }
        if (taskIds.size != taskIds.toSet().size) {
            return false to OperitApplication.instance.getString(R.string.plan_task_id_not_unique)
        }
        
        val validTaskIds = taskIds.toSet()
        graph.tasks.forEach { task ->
            task.dependencies.forEach { depId ->
                if (!validTaskIds.contains(depId)) {
                    return false to OperitApplication.instance.getString(R.string.plan_task_dependency_not_exist, task.id, depId)
                }
            }
        }
        
        val sortedTasks = topologicalSort(graph)
        if (sortedTasks.isEmpty() && graph.tasks.isNotEmpty()) {
            return false to OperitApplication.instance.getString(R.string.plan_circular_dependency)
        }
        
        return true to OperitApplication.instance.getString(R.string.plan_execution_graph_valid)
    }
} 