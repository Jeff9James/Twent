package com.twent.core.agents

import android.content.Context
import com.twent.core.agentrun.AgentRun
import com.twent.core.agentrun.AgentRunExecutor
import com.twent.core.bots.AgentType
import com.twent.core.media.MediaCategory
import com.twent.core.media.MediaGenTools
import com.twent.core.tools.StringResultData
import com.twent.data.model.AITool
import com.twent.data.model.ToolResult
import com.twent.util.AppLogger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Subagent delegation: the chat AI Agent's tool surface for spawning ephemeral child runs.
 *
 * Mirrors Hermes Agent's [delegate_task] pattern:
 *   1. The head (chat) agent decides a subtask warrants its own focused run.
 *   2. It calls `delegate_subagent(task_description, ...)` with the subtask as a string.
 *   3. A fresh [AgentRun] executes against the SAME EnhancedAIService, the SAME system
 *      prompts, the SAME tool set, the SAME LLM config — only the initial user message
 *      (the task description) differs.
 *   4. The run is marked [isSubTask] = true so it does NOT claim the foreground AI
 *      service notification slot — that slot stays with the head chat agent.
 *   5. The final assistant message is returned as the tool result. The head agent
 *      continues with that result in its own context.
 *
 * [agent_type] parameter selects which agent variant runs the subtask:
 * - `AI_CHAT` (default): runs through [AgentRunExecutor] — same as the existing behavior.
 * - `OVERLAY`: runs through the SHARED overlay agent (the exact same agent the user
 *   drives via the home/power long-press — same dynamic island, working pill, cursor
 *   pointer + shape highlighter, and TTS + text reply). Use it for subtasks that need
 *   UI automation or explaining what's on screen.
 *
 * Why a fresh run (not a continuation of the parent's chat history):
 *   - Subagents must not inherit the parent's conversation context — that would let one
 *     parent's polluted history corrupt every delegated subtask's reasoning.
 *   - Per the user's spec: "each subagent must have the exact same system prompt(s) and
 *     available tools as the AI Agent in the AI Chat page" — meaning the *capability*
 *     is identical, not the conversation state.
 *
 * Recursive delegation: a subagent can call `delegate_subagent` itself, bounded by a
 * configured max depth (default 6). The depth propagates via [AgentRun.depth] so a depth
 * check at the executor rejects runaway recursion.
 */
class SubagentTools(private val context: Context) {

    private val executor = AgentRunExecutor(context)

    /**
     * Tool executor: delegate_subagent.
     * result. The head agent sees only the final message in its own context (not the full
     * transcript) — matches the user's spec: "each subagent must have the exact same system
     * prompt(s) and available tools". The transcript lives in the per-chatId EnhancedAIService
     * for later inspection via the calendar page.
     *
     */
     fun delegateSubagent(tool: AITool): ToolResult {
         var taskDescription = tool.parameters.find { it.name == "task_description" }?.value ?: ""
         if (taskDescription.isBlank()) return failure(tool, "task_description is required")

         var agentTypeStr = tool.parameters.find { it.name == "agent_type" }?.value ?: "AI_CHAT"
         var agentType = runCatching { AgentType.valueOf(agentTypeStr.uppercase()) }
             .getOrNull()
             ?: return failure(tool, "agent_type must be one of ${AgentType.values().joinToString { it.name }}")

         // MEDIA GENERATION (user-configured generators): the parent agent only
         // picks the CATEGORY via media_type (and optionally names a preferred
         // generator via media_tool when the user asked for one explicitly); the
         // resolved tool is @-tagged HERE by code at the start of the task so the
         // overlay agent auto-opens it. Code-level tagging (never LLM copying)
         // keeps the URL/app exact and current.
         val mediaTypeStr = tool.parameters.find { it.name == "media_type" }?.value?.trim().orEmpty()
         if (mediaTypeStr.isNotBlank()) {
             val category = MediaCategory.fromString(mediaTypeStr)
                 ?: return failure(
                     tool,
                     "media_type must be one of: ${MediaCategory.entries.joinToString { it.key }}"
                 )
             // Media generation requires driving the configured app/website, which
             // only the OVERLAY agent can do — coerce AI_CHAT to OVERLAY deterministically.
             if (agentType != AgentType.OVERLAY) {
                 AppLogger.d(TAG, "delegate_subagent: media_type=$mediaTypeStr forces agent_type=OVERLAY (media generation needs UI automation)")
                 agentType = AgentType.OVERLAY
             }
             // Optional: the generator the USER explicitly named in chat. Code
             // resolves it against the configured list (exact → normalized →
             // substring) and falls back to the top enabled preference.
             val mediaToolStr = tool.parameters.find { it.name == "media_tool" }?.value?.trim().orEmpty()
             val resolved = runBlocking {
                 MediaGenTools.resolve(context, category, mediaToolStr.ifBlank { null })
             }
             if (resolved.isNullOrBlank()) {
                 return failure(
                     tool,
                     "Media generation for ${category.displayName} is not configured. " +
                         "Tell the user to add a generator for it in Settings -> Media Generators."
                 )
             }
             val tag = "@" + MediaGenTools.normalizeToolForPrompt(resolved)
             // Drop any leading @-tag the parent wrote itself (the resolved
             // default wins — avoids double-open) then prepend our tag.
             val withoutLeadingTag = taskDescription.trimStart()
                 .replaceFirst(Regex("""^@\S+\s*"""), "")
             taskDescription = "$tag ${withoutLeadingTag.trim()}"
             AppLogger.d(
                 TAG,
                 "delegate_subagent: media_type=$mediaTypeStr media_tool=${mediaToolStr.ifBlank { "(top preference)" }} auto-tagged task with $tag"
             )
         }

         // The run carries the agent type so AgentRunExecutor routes it to the
         // right agent (AI_CHAT chat runtime, or the shared OVERLAY agent).
         val parentDepth = tool.parameters.find { it.name == "parent_depth" }?.value?.toIntOrNull() ?: 1
         if (parentDepth >= MAX_DEPTH) {
             return failure(tool, "Maximum subagent delegation depth ($MAX_DEPTH) exceeded")
         }

         val run = AgentRun(
             parentRunId = null,  // populated by the parent run if available
             initialMessage = taskDescription,
             isSubTask = true,
             depth = parentDepth + 1,
             agentType = agentType,
         )
        AppLogger.d(TAG, "delegate_subagent: spawning depth-${run.depth} subagent, run=${run.runId} via $agentType")

        // Register with the UI tracker so SubagentCard shows a spinner
        SubagentRunTracker.register(
            runId = run.runId,
            chatId = run.chatId,
            taskDescription = taskDescription,
            depth = run.depth,
        )

        return runCatching {
            runBlocking { executor.execute(run).first() }
        }.fold(
            onSuccess = { result ->
                SubagentRunTracker.unregister(run.runId)
                AppLogger.d(TAG, "delegate_subagent: depth-${run.depth} completed in ${result.durationMs}ms")
                success(tool, result.finalMessage)
            },
            onFailure = { e ->
                SubagentRunTracker.unregister(run.runId)
                AppLogger.e(TAG, "delegate_subagent: depth-${run.depth} failed", e)
                failure(tool, "subagent failed: ${e.message ?: "unknown error"}")
            },
        )
    }

    private fun success(tool: AITool, message: String): ToolResult =
        ToolResult(toolName = tool.name, success = true, result = StringResultData(message))

    private fun failure(tool: AITool, error: String): ToolResult =
        ToolResult(toolName = tool.name, success = false, result = StringResultData(""), error = error)

    companion object {
        private const val TAG = "SubagentTools"
        /** Max recursive subagent depth. Bounded so runaway recursion fails fast. */
        const val MAX_DEPTH = 6
    }
}
