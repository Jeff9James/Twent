package com.twent.api.chat.brain

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.twent.core.tools.AIToolHandler
import com.twent.core.tools.StringResultData
import com.twent.data.model.ToolResult
import com.twent.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Twent Brain Conversation Loop.
 * Wraps the AI agent's tool execution loop and intercepts brain-specific commands.
 *
 * hermes-agent's conversation loop equivalent:
 * - Tool interception (tw_remember, tw_recall, tw_forget, etc.)
 * - Memory auto-save after conversations
 * - Iteration budget enforcement
 * - Mid-session note injection
 * - Session branching support
 *
 * HOW IT INTEGRATES WITH EnhancedAIService:
 * EnhancedAIService.sendMessage() already has the full tool-calling loop internally.
 * We Do Not replace that loop — we INTERCEPT brain-specific tool calls and handle them
 * ourselves, returning ToolResultData for those tools, so EnhancedAIService can
 * continue normally for all other tools.
 *
 * Architecture:
 *   User input
 *       ↓
 *   TwAgentChatBrain.interceptOrPass()  ← called by ChatViewModel
 *       ↓
 *   Is it a brain tool? ─YES→ TwConversationLoop.handleBrainTool()
 *       ↓ NO
 *   EnhancedAIService.sendMessage() ← normal path, brain state updated afterwards
 *       ↓
 *   TwConversationLoop.afterToolCall() ← track tool calls, check budget
 *       ↓
 *   Update TwBrainState, save memory
 */
class TwConversationLoop(private val context: Context) {

    companion object {
        private const val TAG = "TwConversationLoop"

        @Volatile private var INSTANCE: TwConversationLoop? = null

        fun getInstance(context: Context): TwConversationLoop {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TwConversationLoop(context.applicationContext).also { INSTANCE = it }
            }
        }

        // Brain tool names that this loop intercepts
        val BRAIN_TOOL_NAMES = setOf(
            "tw_remember",
            "tw_recall",
            "tw_forget",
            "tw_insights",
            "tw_forget_user",
            "tw_learn_user",
            "tw_maintain",
            "tw_dependents",
            "tw_belief",
            "tw_purge",
            "tw_watch_add",
            "tw_watch_list",
            "tw_watch_fire",
            "tw_gate_history",
            "tw_supersede"
        )

        // Default iteration budget
        const val DEFAULT_ITERATION_BUDGET = 20

        /**
         * Register all brain tools with an AIToolHandler.
         * Called reflectively from ToolRegistration to avoid compile-time coupling.
         */
        @JvmStatic
        fun registerBrainTools(ctx: Context, handler: AIToolHandler) {
            val instance = getInstance(ctx)
            val toolNames = BRAIN_TOOL_NAMES
            val descriptionMap = mapOf(
                "tw_remember" to "Save a memory: title, content, optional category/importance/tags/scope(task|preference|user)/scope_id. Task=episodic run state, preference=durable like/constraint, user=identity fact. Memories persist across sessions.",
                "tw_recall" to "Search memories: query parameter. Returns relevant memories with access count and age.",
                "tw_forget" to "Delete a memory by title or id.",
                "tw_insights" to "Show conversation insights: memory count, topic frequency, key facts learned.",
                "tw_forget_user" to "Remove all knowledge about the user.",
                "tw_learn_user" to "Store information about the user.",
                "tw_maintain" to "Force-run memory maintenance: recompute decay and consolidate stale entries.",
                "tw_dependents" to "LIST DEPENDENTS: given a memory id or title, return all memories compiled from it (ghost-inference discovery).",
                "tw_belief" to "Show belief projection: computed view of all non-superseded memories ranked by importance*decayScore.",
                "tw_purge" to "PURGE PAYLOAD: destroy observed bytes for a memory, keep digest and citations (data minimization).",
                "tw_watch_add" to "Add a Watch: durable attention state that posts a real phone notification. Params: title, description, predicate, silence_after_ms, priority, tags. Contract: evaluated on background ticks (~10 min, app backgrounded, reply-notifications ON, OS notifications allowed); ACT/ASK fires post a Twent notification + stage the run for tap-to-execute; live state visible in Bots & Tasks > Watches (orange).", 
                "tw_watch_list" to "List all watches and their fire status evaluated against the ledger.",
                "tw_watch_fire" to "Evaluate watches now against the ledger stream and show fires.",
                "tw_gate_history" to "Show recent action-gate decisions (ACT/ASK/DEFER/SILENCE) — auditable silence evidence.",
                "tw_supersede" to "Supersede a belief: old_title, new_title, new_content — handles 'actually I'm vegetarian now' with dependent invalidation."
            )

            for (toolName in toolNames) {
                handler.registerTool(
                    name = toolName,
                    dangerCheck = { false },
                    descriptionGenerator = { descriptionMap[toolName] ?: "Brain tool: $toolName" },
                    executor = { tool ->
                        val params = tool.parameters.associate { it.name to (it.value ?: "").toString() }
                        runBlocking {
                            // Use a temporary TwBrainState for tool registration context (chatId is required)
                            val tempState = TwBrainState(chatId = "tool_registration")
                            instance.handleBrainToolSync(toolName, params, tempState)
                        }
                    }
                )
            }
        }
    }

    private val memoryManager = TwMemoryManager.getInstance(context)
    private val promptBuilder = TwPromptBuilder.getInstance(context)

    /**
     * Synchronous wrapper for handleBrainTool used during tool registration.
     * Creates a blocking bridge for the coroutine-based handler.
     */
    internal fun handleBrainToolSync(
        toolName: String,
        parameters: Map<String, String>,
        state: TwBrainState
    ): ToolResult {
        return runBlocking {
            handleBrainTool(toolName, parameters, state) ?: ToolResult(
                toolName = toolName,
                success = false,
                result = StringResultData(""),
                error = "Not a brain tool"
            )
        }
    }

    /**
     * Check if a tool call is a brain tool that should be intercepted.
     */
    fun isBrainTool(toolName: String): Boolean {
        return toolName in BRAIN_TOOL_NAMES ||
               toolName.startsWith("tw_")
    }

    /**
     * Handle a brain tool call and return the result.
     * Returns null if the tool is NOT a brain tool (caller should handle normally).
     *
     * hermes-agent's brain tool handlers equivalent.
     */
    internal suspend fun handleBrainTool(
        toolName: String,
        parameters: Map<String, String>,
        state: TwBrainState
    ): ToolResult? {
        if (!isBrainTool(toolName)) return null

        AppLogger.d(TAG, "Handling brain tool: $toolName with params: $parameters")

        return withContext(Dispatchers.IO) {
            try {
                val resultText = when (toolName) {
                    "tw_remember" -> handleRemember(parameters, state)
                    "tw_recall" -> handleRecall(parameters, state)
                    "tw_forget" -> handleForget(parameters, state)
                    "tw_insights" -> handleInsights(parameters, state)
                    "tw_snapshot" -> handleSnapshot(parameters, state)
                    "tw_rollback" -> handleRollback(parameters, state)
                    "tw_branch" -> handleBranch(parameters, state)
                    "tw_persona" -> handlePersona(parameters, state)
                    "tw_btw" -> handleBtw(parameters, state)
                    "tw_steer" -> handleSteer(parameters, state)
                    "tw_queue" -> handleQueue(parameters, state)
                    "tw_yolo" -> handleYolo(parameters, state)
                    "tw_fast" -> handleFast(parameters, state)
                    "tw_reasoning" -> handleReasoning(parameters, state)
                    "tw_forget_user" -> handleForgetUser(parameters, state)
                    "tw_learn_user" -> handleLearnUser(parameters, state)
                    "tw_export_soul" -> handleExportSoul(parameters, state)
                    "tw_import_soul" -> handleImportSoul(parameters, state)
                    "tw_maintain" -> handleMaintain(parameters, state)
                    "tw_followups" -> handleFollowUps(parameters, state)
                    "tw_followup_add" -> handleFollowUpAdd(parameters, state)
                    "tw_dependents" -> handleDependents(parameters, state)
                    "tw_belief" -> handleBelief(parameters, state)
                    "tw_purge" -> handlePurge(parameters, state)
                    "tw_watch_add" -> handleWatchAdd(parameters, state)
                    "tw_watch_list" -> handleWatchList(parameters, state)
                    "tw_watch_fire" -> handleWatchFire(parameters, state)
                    "tw_gate_history" -> handleGateHistory(parameters, state)
                    "tw_supersede" -> handleSupersede(parameters, state)
                    else -> "Error: Unknown brain tool: $toolName"
                }
                // Task 6: continuous observation — ledger ingest for every tool receipt (ephemeral → digest)
                try {
                    com.twent.api.chat.brain.TwIngestionService.getInstance(context).onToolReceipt(toolName, resultText.take(500))
                    // Auto-evaluate watches after each tool (gate logging)
                    try {
                        val ledger = com.twent.api.chat.brain.ledger.TwLedgerStore.getInstance(context)
                        val wm = com.twent.api.chat.brain.TwWatchManager.getInstance(context)
                        val fires = wm.evaluate(ledger.readAll())
                        for (f in fires) {
                            val w = wm.getById(f.watchId) ?: continue
                            val gate = com.twent.api.chat.brain.ActionGate.evaluateForWatch(w, f.triggeringCommitId ?: "")
                            ledger.appendGateDecision(gate)
                        }
                    } catch (_: Exception) {}
                } catch (_: Exception) {}
                ToolResult(
                    toolName = toolName,
                    success = !resultText.startsWith("Error:"),
                    result = StringResultData(resultText),
                    error = if (resultText.startsWith("Error:")) resultText else null
                )
            } catch (e: Exception) {
                AppLogger.e(TAG, "Error handling brain tool $toolName", e)
                ToolResult(
                    toolName = toolName,
                    success = false,
                    result = StringResultData(""),
                    error = "Brain tool error: ${e.message}"
                )
            }
        }
    }

    // ─── TOOL HANDLERS ─────────────────────────────────────────────────────

    private suspend fun handleRemember(params: Map<String, String>, state: TwBrainState): String {
        val title = params["title"] ?: return "Error: title parameter required"
        val content = params["content"] ?: return "Error: content parameter required"
        val category = params["category"] ?: "general"
        val importance = params["importance"]?.let { raw ->
            // Accept both float (0.0-1.0) and int (1-10) formats
            val asFloat = raw.toFloatOrNull()
            if (asFloat != null && asFloat <= 1.0f) (asFloat * 10).toInt().coerceIn(1, 10)
            else raw.toIntOrNull()?.coerceIn(1, 10) ?: 5
        } ?: 5
        val tags = params["tags"]?.split(",")?.map { it.trim() } ?: emptyList()
        val entities = params["entities"]?.split(",")?.map { it.trim() } ?: emptyList()
        val scope = MemoryScopes.normalize(params["scope"])
        val scopeId = params["scope_id"]?.trim().orEmpty()

        val entry = memoryManager.addMemory(
            title = title,
            content = content,
            category = category,
            importance = importance.coerceIn(1, 10),
            source = "agent_memory",
            tags = tags,
            entities = entities,
            scope = scope,
            scopeId = scopeId
        )

        state.memory.memories.add(entry)

        return "✅ Memory saved!\n\n" +
            "**${entry.title}**\n" +
            "Scope: ${entry.scope}${if (entry.scopeId.isNotEmpty()) "(${entry.scopeId})" else ""} | Category: ${entry.category} | Importance: ${entry.importance}/10 | Decay: ${"%.0f".format(entry.decayScore * 100)}%\n" +
            "Content: ${entry.content.take(100)}${if (entry.content.length > 100) "..." else ""}\n" +
            "Entities: ${entry.entities.joinToString(", ").ifEmpty { "none" }}\n\n" +
            "Memory ID: ${entry.id}\n" +
            "This will be available in all future sessions."
    }

    private suspend fun handleRecall(params: Map<String, String>, state: TwBrainState): String {
        val query = params["query"]
            ?: params["search"]
            ?: return "Error: query or search parameter required"

        // ── Recompute decay before recall ────────────────────────────
        memoryManager.computeDecayScores()

        // ── BM25 + multi-hop search ──────────────────────────────────
        val topK = params["limit"]?.toIntOrNull() ?: 5
        val results = memoryManager.searchMemories(query, topK)

        if (results.isEmpty()) {
            return "🔍 No memories found for: \"$query\"\n\n" +
                "No previous memories match this query. You haven't discussed this topic before."
        }

        results.forEach { state.touchMemory(it.id) }

        val summary = results.joinToString("\n\n") { entry ->
            val age = ageString(entry.createdAt)
            val decayPct = "%.0f%%".format(entry.decayScore * 100)
            val entities = if (entry.entities.isNotEmpty()) " [${entry.entities.joinToString(", ")}]" else ""
            "[${entry.category}] **${entry.title}** ($age, importance: ${entry.importance}/10, active: $decayPct)$entities\n" +
            "${entry.content.take(200)}${if (entry.content.length > 200) "..." else ""}"
        }

        return "🔍 Found ${results.size} memory/ies for: \"$query\"\n\n" +
            summary + "\n\n" +
            "Use `tw_remember` to add new memories. Use `tw_forget <title>` to remove them."
    }

    private suspend fun handleForget(params: Map<String, String>, state: TwBrainState): String {
        val title = params["title"]
        val id = params["id"]

        if (title == null && id == null) return "Error: title or id parameter required"

        val removed = if (id != null) {
            memoryManager.deleteMemory(id)
        } else {
            state.memory.memories.removeAll { it.title.equals(title, ignoreCase = true) }.also {
                memoryManager.saveMemory(state.memory)
            }
        }

        return if (removed) {
            "🗑️ Forgotten: \"${id ?: title}\"\n\nThis memory has been removed from persistent storage."
        } else {
            "⚠️ Memory not found: \"${id ?: title}\"\n\nNo matching memory to forget."
        }
    }

    private suspend fun handleInsights(params: Map<String, String>, state: TwBrainState): String {
        val insights = state.memory.insights

        val sb = StringBuilder()
        sb.appendLine("📊 Brain Insights")
        sb.appendLine()
        sb.appendLine("**Cross-Session Analytics**")
        sb.appendLine()
        sb.appendLine("- Total sessions: ${insights.totalSessions}")
        sb.appendLine("- Total tool calls: ${insights.totalToolCalls}")
        sb.appendLine("- Total tokens used: ${String.format("%,d", insights.totalTokens)}")
        sb.appendLine("- Stalled sessions: ${insights.stalledCount}")
        sb.appendLine("- Successful tasks: ${insights.successfulTasks}")
        sb.appendLine()

        if (insights.toolCallCounts.isNotEmpty()) {
            sb.appendLine("**Top Tools Used**")
            sb.appendLine()
            val topTools = insights.toolCallCounts.entries
                .sortedByDescending { it.value }
                .take(10)
            topTools.forEach { (tool, count) ->
                val bar = "█".repeat((count.toFloat() / (topTools.maxOfOrNull { it.value } ?: 1) * 20).toInt().coerceAtLeast(1))
                sb.appendLine("  $tool: $count $bar")
            }
            sb.appendLine()
        }

        if (insights.providerUsage.isNotEmpty()) {
            sb.appendLine("**Provider Usage**")
            sb.appendLine()
            insights.providerUsage.entries
                .sortedByDescending { it.value }
                .take(5)
                .forEach { (provider, count) ->
                    sb.appendLine("  $provider: $count uses")
                }
            sb.appendLine()
        }

        sb.appendLine("*Insights are aggregated across all sessions.*")
        return sb.toString()
    }

    private suspend fun handleSnapshot(params: Map<String, String>, state: TwBrainState): String {
        val name = params["name"] ?: "snapshot-${System.currentTimeMillis()}"

        // Build conversation snapshot from params or state
        val conversation: List<Pair<String, String>> = params["conversation"]?.let { raw ->
            raw.lines().mapNotNull { line ->
                val colon = line.indexOf(": ")
                if (colon > 0) line.substring(0, colon) to line.substring(colon + 2)
                else null
            }
        } ?: state.conversationHistory.ifEmpty { null } ?: emptyList()

        val snapshotId = UUID.randomUUID().toString().take(8)
        val branch = TwSessionBranch(
            id = snapshotId,
            name = name,
            conversationSnapshot = conversation,
            memorySnapshot = state.memory.copy(memories = state.memory.memories.toMutableList())
        )

        state.activeBranches.add(branch)

        return "📸 Snapshot created!\n\n" +
            "**Name:** $name\n" +
            "**ID:** $snapshotId\n\n" +
            "This conversation state is saved. Use `tw_rollback $snapshotId` to return to this point.\n" +
            "You now have ${state.activeBranches.size} saved snapshots."
    }

    private suspend fun handleRollback(params: Map<String, String>, state: TwBrainState): String {
        val snapshotId = params["id"]
            ?: params["snapshot_id"]
            ?: return "Error: id parameter required"

        val branch = state.activeBranches.find { it.id == snapshotId }
        if (branch == null) {
            return "⚠️ Snapshot not found: $snapshotId\n\n" +
                "Available snapshots: ${state.activeBranches.map { "${it.id} (${it.name})" }.joinToString(", ")}"
        }

        state.memory = branch.memorySnapshot.copy(memories = branch.memorySnapshot.memories.toMutableList())
        memoryManager.saveMemory(state.memory)

        return "⏪ Rolled back to snapshot: **${branch.name}** ($snapshotId)\n\n" +
            "Memory restored with ${branch.memorySnapshot.memories.size} entries.\n" +
            "Note: The conversation history in the UI needs to be updated separately."
    }

    private suspend fun handleBranch(params: Map<String, String>, state: TwBrainState): String {
        val name = params["name"]
            ?: "branch-${state.activeBranches.size + 1}"

        // Build conversation snapshot from params or state
        val conversation: List<Pair<String, String>> = params["conversation"]?.let { raw ->
            raw.lines().mapNotNull { line ->
                val colon = line.indexOf(": ")
                if (colon > 0) line.substring(0, colon) to line.substring(colon + 2)
                else null
            }
        } ?: state.conversationHistory.ifEmpty { null } ?: emptyList()

        val branch = state.createBranch(name, conversation)

        return "🔀 Branch created: **${branch.name}**\n\n" +
            "**Branch ID:** ${branch.id}\n" +
            "You now have ${state.activeBranches.size} branches.\n\n" +
            "Try a different approach in this branch without losing the original conversation.\n" +
            "Use `tw_rollback ${branch.id}` to return to this branch point."
    }

    private suspend fun handlePersona(params: Map<String, String>, state: TwBrainState): String {
        val action = params["action"] ?: params.getOrDefault("list", "")
        val personaId = params["id"]

        return when (action.lowercase()) {
            "list", "" -> {
                val personas = memoryManager.listPersonas()
                if (personas.isEmpty()) {
                    "No personas configured. The default assistant persona is active."
                } else {
                    val list = personas.joinToString("\n") { p ->
                        val active = if (p.id == state.memory.personaId) " ← ACTIVE" else ""
                        "- **${p.name}** (${p.id}): ${p.description}$active"
                    }
                    "🎭 Available Personas:\n\n$list\n\nUse `tw_persona action=switch id=<id>` to switch."
                }
            }
            "switch" -> {
                if (personaId == null) {
                    "Error: id parameter required for switch action"
                } else {
                    val persona = memoryManager.loadPersona(personaId)
                    if (persona != null) {
                        state.memory = state.memory.copy(personaId = personaId)
                        memoryManager.saveMemory(state.memory)
                        "✅ Persona switched to: **${persona.name}**\n\n" +
                            "${persona.description}\n\n" +
                            "New persona will be active from the next message."
                    } else {
                        "Error: Persona not found: $personaId"
                    }
                }
            }
            else -> "Error: Unknown persona action: $action. Use list, switch."
        }
    }

    private suspend fun handleBtw(params: Map<String, String>, state: TwBrainState): String {
        val note = params["note"]
            ?: params["text"]
            ?: params["content"]
            ?: return "Error: note parameter required"

        state.midSessionNotes.add(TwMidSessionNote(
            content = note,
            type = NoteType.EPHEMERAL_BTW
        ))

        return "💡 Note saved for this session.\n\n" +
            "\"$note\"\n\n" +
            "This will be visible to the agent for the rest of this session. Not saved to disk."
    }

    private suspend fun handleSteer(params: Map<String, String>, state: TwBrainState): String {
        val directive = params["directive"]
            ?: params["steer"]
            ?: params["content"]
            ?: params["text"]
            ?: return "Error: directive parameter required"

        state.midSessionNotes.add(TwMidSessionNote(
            content = directive,
            type = NoteType.STEER_DIRECTIVE
        ))

        return "🧭 Steering directive set for this session.\n\n" +
            "→ $directive\n\n" +
            "The agent will take this into account for the next tool call. " +
            "Not persisted across sessions."
    }

    private suspend fun handleQueue(params: Map<String, String>, state: TwBrainState): String {
        val turn = params["turn"]
            ?: params["next"]
            ?: params["content"]
            ?: return "Error: turn parameter required"

        state.midSessionNotes.add(TwMidSessionNote(
            content = "QUEUED: $turn",
            type = NoteType.QUEUED_TURN
        ))

        return "➡️ Next turn queued.\n\n" +
            "The queued instruction will be executed as the next user message."
    }

    private suspend fun handleYolo(params: Map<String, String>, state: TwBrainState): String {
        val enable = params["enable"]?.toBoolean() ?: !state.mode.yoloMode
        state.mode = state.mode.copy(yoloMode = enable)

        return if (enable) {
            "⚠️ YOLO MODE ENABLED\n\n" +
                "Dangerous command approvals are SKIPPED. The agent will proceed without asking.\n" +
                "Use with caution."
        } else {
            "✓ YOLO MODE DISABLED\n\n" +
                "Dangerous command approvals are back to normal."
        }
    }

    private suspend fun handleFast(params: Map<String, String>, state: TwBrainState): String {
        val enable = params["enable"]?.toBoolean() ?: !state.mode.fastMode
        state.mode = state.mode.copy(fastMode = enable)

        return if (enable) {
            "⚡ FAST MODE ENABLED\n\n" +
                "The agent will prioritize speed and use faster models where possible."
        } else {
            "✓ FAST MODE DISABLED\n\n" +
                "Normal model selection resumed."
        }
    }

    private suspend fun handleReasoning(params: Map<String, String>, state: TwBrainState): String {
        val enable = params["enable"]?.toBoolean() ?: !state.mode.highEffortReasoning
        state.mode = state.mode.copy(highEffortReasoning = enable)

        return if (enable) {
            "🧠 HIGH-EFFORT REASONING ENABLED\n\n" +
                "The agent will spend maximum tokens on reasoning for complex problems."
        } else {
            "✓ Normal reasoning mode resumed."
        }
    }

    private suspend fun handleForgetUser(params: Map<String, String>, state: TwBrainState): String {
        val key = params["key"]
            ?: params["fact"]
            ?: return "Error: key or fact parameter required"

        val profile = memoryManager.loadUserProfile()
        val removed = profile.preferences.remove(key) != null ||
                      profile.ongoingProjects.removeAll { it.equals(key, ignoreCase = true) }
        memoryManager.saveUserProfile(profile)

        return if (removed) "✓ Removed user knowledge: $key" else "⚠️ Not found: $key"
    }

    private suspend fun handleLearnUser(params: Map<String, String>, state: TwBrainState): String {
        val fact = params["fact"]
            ?: params["content"]
            ?: params["value"]
            ?: return "Error: fact parameter required"
        val category = params["category"] ?: "general"

        memoryManager.learnUserFact(fact, category)
        val profile = memoryManager.loadUserProfile()
        profile.preferences[category] = fact
        memoryManager.saveUserProfile(profile)

        return "✓ Learned about the user.\n\n" +
            "Category: $category\n" +
            "Fact: $fact\n\n" +
            "I'll remember this for future conversations."
    }

    // ─── AFTER TOOL CALL ──────────────────────────────────────────────────

    /**
     * Called after every tool execution (both brain tools AND regular tools).
     * Updates brain state, tracks metrics, checks iteration budget.
     */
    suspend fun afterToolCall(
        toolName: String,
        brainState: TwBrainState
    ) {
        // Track tool usage
        brainState.trackToolCall(toolName)

        // FIX 5: Log iteration budget usage periodically so user can monitor budget consumption
        val iterationsRemaining = brainState.iterationBudget - brainState.currentIteration - 1
        if (brainState.currentIteration > 0 && brainState.currentIteration % 5 == 0) {
            AppLogger.i(TAG, "FIX 5 — Iteration $brainState.currentIteration/$brainState.iterationBudget | " +
                    "Budget used: ${brainState.currentIteration}/${brainState.iterationBudget} | " +
                    "Remaining: $iterationsRemaining | " +
                    "Last tool: $toolName")
        }

        // Reset iteration if this was the last allowed tool call
        if (!brainState.consumeIteration()) {
            AppLogger.w(TAG, "Iteration budget EXHAUSTED after $toolName (was on iteration $brainState.currentIteration/$brainState.iterationBudget). " +
                    "Consider increasing budget for complex tasks or improving tool error messages.")
        }
    }

    // ─── FILESYSTEM ROLLBACK ───────────────────────────────────────────

    /**
     * Snapshot a file's content BEFORE the AI writes to it.
     * Only snapshots once per session (first write per path).
     * Call this from the ChatViewModel before file writes.
     *
     * hermes-agent equivalent: automatic file tracking before writes.
     */
    suspend fun snapshotFileBeforeWrite(
        filePath: String,
        currentContent: String,
        state: TwBrainState
    ) {
        // Only snapshot if we haven't already tracked this file
        if (filePath !in state.fileSnapshots) {
            state.fileSnapshots[filePath] = TwFileSnapshot(
                filePath = filePath,
                content = currentContent
            )
            AppLogger.d(TAG, "📁 Snapshot saved for: $filePath")
        }
    }

    /**
     * Restore a file from its latest snapshot.
     * Returns the original content if found, null if not found.
     *
     * hermes-agent equivalent: /rollback for filesystem.
     */
    suspend fun restoreFileFromSnapshot(
        filePath: String,
        state: TwBrainState
    ): String? {
        return state.fileSnapshots[filePath]?.content
    }

    /**
     * Restore all tracked files and return a summary.
     * Call this when the user requests a full rollback.
     */
    suspend fun rollbackAllFiles(
        state: TwBrainState
    ): List<Pair<String, String>> {
        return state.fileSnapshots.map { (path, snapshot) ->
            path to snapshot.content
        }
    }

    // ─── "FROM SLASH" WRAPPERS ─────────────────────────────────────────────
    // These are public wrappers that parse simple string args from slash commands
    // and call the corresponding private brain tool handlers.
    // Each mimics the Map<String,String> parameter that the private handler expects.

    /**
     * Handle /yolo from a slash command.
     */
    suspend fun handleYoloFromSlash(arg: String, state: TwBrainState): String {
        val params = mutableMapOf<String, String>()
        val trimmed = arg.trim().lowercase()
        if (trimmed.isNotBlank()) {
            when (trimmed) {
                "on", "true", "1", "enable" -> params["enable"] = "true"
                "off", "false", "0", "disable" -> params["enable"] = "false"
            }
        }
        return handleYolo(params, state)
    }

    /**
     * Handle /fast from a slash command.
     */
    suspend fun handleFastFromSlash(arg: String, state: TwBrainState): String {
        val params = mutableMapOf<String, String>()
        val trimmed = arg.trim().lowercase()
        if (trimmed.isNotBlank()) {
            when (trimmed) {
                "on", "true", "1", "enable" -> params["enable"] = "true"
                "off", "false", "0", "disable" -> params["enable"] = "false"
            }
        }
        return handleFast(params, state)
    }

    /**
     * Handle /reasoning from a slash command.
     */
    suspend fun handleReasoningFromSlash(arg: String, state: TwBrainState): String {
        val params = mutableMapOf<String, String>()
        val trimmed = arg.trim().lowercase()
        if (trimmed.isNotBlank()) {
            when (trimmed) {
                "on", "true", "1", "enable" -> params["enable"] = "true"
                "off", "false", "0", "disable" -> params["enable"] = "false"
            }
        }
        return handleReasoning(params, state)
    }

    /**
     * Handle /btw from a slash command.
     */
    suspend fun handleBtwFromSlash(note: String, state: TwBrainState): String {
        return handleBtw(mapOf("note" to note), state)
    }

    /**
     * Handle /steer from a slash command.
     */
    suspend fun handleSteerFromSlash(directive: String, state: TwBrainState): String {
        return handleSteer(mapOf("directive" to directive), state)
    }

    /**
     * Handle /queue from a slash command.
     */
    suspend fun handleQueueFromSlash(turn: String, state: TwBrainState): String {
        return handleQueue(mapOf("turn" to turn), state)
    }

    /**
     * Handle /snapshot from a slash command.
     */
    suspend fun handleSnapshotFromSlash(name: String, state: TwBrainState): String {
        val params = mutableMapOf("name" to name)
        if (state.conversationHistory.isNotEmpty()) {
            params["conversation"] = state.conversationHistory.joinToString("\n") { (r, c) -> "$r: $c" }
        }
        return handleSnapshot(params, state)
    }

    /**
     * Handle /rollback from a slash command.
     */
    suspend fun handleRollbackFromSlash(id: String, state: TwBrainState): String {
        return handleRollback(mapOf("id" to id), state)
    }

    /**
     * Handle /branch from a slash command.
     */
    suspend fun handleBranchFromSlash(name: String, state: TwBrainState): String {
        val params = mutableMapOf("name" to name)
        if (state.conversationHistory.isNotEmpty()) {
            params["conversation"] = state.conversationHistory.joinToString("\n") { (r, c) -> "$r: $c" }
        }
        return handleBranch(params, state)
    }

    /**
     * Handle /persona slash command.
     * Accepts: "list", "switch <id>", or just the persona id directly.
     */
    suspend fun handlePersonaFromSlash(arg: String, state: TwBrainState): String {
        val parts = arg.trim().split(Regex("\\s+"), limit = 2)
        val action = parts[0].lowercase()
        return when (action) {
            "", "list" -> handlePersona(mapOf("action" to "list"), state)
            "switch" -> {
                val id = parts.getOrNull(1) ?: return "Usage: /persona switch <id>"
                handlePersona(mapOf("action" to "switch", "id" to id), state)
            }
            else -> {
                // Try as a persona id directly
                handlePersona(mapOf("action" to "switch", "id" to action), state)
            }
        }
    }

    /**
     * Handle /remember from a slash command.
     */
    suspend fun handleRememberFromSlash(
        title: String, content: String, category: String, importance: Int,
        tags: List<String>, state: TwBrainState
    ): String {
        return handleRemember(mapOf(
            "title" to title, "content" to content,
            "category" to category, "importance" to importance.toString(),
            "tags" to tags.joinToString(",")
        ), state)
    }

    /**
     * Handle /recall from a slash command.
     */
    suspend fun handleRecallFromSlash(query: String, state: TwBrainState): String {
        return handleRecall(mapOf("query" to query), state)
    }

    /**
     * Handle /forget from a slash command.
     */
    suspend fun handleForgetFromSlash(title: String, state: TwBrainState): String {
        return handleForget(mapOf("title" to title), state)
    }

    /**
     * Handle /insights from a slash command.
     */
    suspend fun handleInsightsFromSlash(state: TwBrainState): String {
        return handleInsights(emptyMap(), state)
    }

    /**
     * Called after conversation ends. Auto-save session insights,
     * then run auto-remember to extract structured memories from the
     * conversation using a fresh LLM call with the same model config
     * as the CHAT function.
     */
    suspend fun onConversationEnd(
        brainState: TwBrainState,
        totalTokens: Long = 0
    ) {
        try {
            // ── 0. Ledger ingest: ephemeral conversation → INGEST commits (Task 6)
            try {
                val ingestion = TwIngestionService.getInstance(context)
                for ((role, content) in brainState.conversationHistory) {
                    if (content.isNotBlank()) ingestion.onConversationTurn(role, content.take(2000))
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "Ledger ingest failed: ${e.message}")
            }
            // ── 1. Record session ──────────────────────────────────────────
            memoryManager.recordSession(
                tokens = totalTokens,
                toolCalls = brainState.memory.insights.totalToolCalls
            )

            // Auto-save memory
            memoryManager.saveMemory(brainState.memory)

            // Save user profile
            memoryManager.saveUserProfile(brainState.userProfile)

            AppLogger.d(TAG, "Conversation end: saved ${brainState.memory.memories.size} memories")

            // ── 2. Run auto-remember (fresh LLM call) ──────────────────────
            // Uses the EXACT SAME underlying model the user configured for CHAT,
            // but makes a FRESH API call with no chat session context.
            // The conversation history is passed as data to analyze.
            val history = brainState.conversationHistory
            if (history.isNotEmpty()) {
                AppLogger.d(TAG, "Starting auto-remember with ${history.size} conversation entries...")
                val result = TwAutoRememberProcessor.process(
                    context = context,
                    conversationHistory = history,
                    memoryManager = memoryManager
                )
                if (result.created > 0 || result.updated > 0 || result.deleted > 0 || result.errors.isNotEmpty()) {
                    AppLogger.d(TAG, "Auto-remember: created=${result.created}, " +
                            "updated=${result.updated}, deleted=${result.deleted}, " +
                            "errors=${result.errors.size}")
                }
            } else {
                AppLogger.d(TAG, "Skipping auto-remember: no conversation history set")
            }

            // ── 3. Proactive follow-up extraction ───────────────────────────
            val historyForFollowUps = brainState.conversationHistory
            if (historyForFollowUps.isNotEmpty()) {
                try {
                    AppLogger.d(TAG, "Starting proactive follow-up extraction...")
                    ProactiveFollowUpExtractor.extractAndPersist(context, historyForFollowUps)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "Proactive follow-up extraction failed", e)
                }
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to save on conversation end", e)
        }
    }

    /**
     * Analyze conversation to auto-extract facts for memory.
     * Call this periodically to learn from conversation.
     */
    suspend fun analyzeForAutoMemory(
        conversationHistory: List<Pair<String, String>>,
        brainState: TwBrainState
    ): List<String> {
        val extractedFacts = mutableListOf<String>()

        // Look for user preferences mentioned in conversation
        for ((role, content) in conversationHistory) {
            if (role != "user") continue

            val lower = content.lowercase()

            // Simple pattern matching for user facts
            val patterns = mapOf(
                "project" to Regex("i(?:'m| am) working on (.+)"),
                "language" to Regex("i speak (.+)"),
                "interest" to Regex("i(?:'m| am) interested in (.+)"),
                "location" to Regex("i live in (.+)"),
            )

            for ((category, pattern) in patterns) {
                pattern.findAll(lower).forEach { match ->
                    val fact = match.groupValues[1].trim()
                    if (fact.length > 3 && fact.length < 200) {
                        extractedFacts.add(fact)
                        memoryManager.learnUserFact(fact, category)
                    }
                }
            }
        }

        if (extractedFacts.isNotEmpty()) {
            AppLogger.d(TAG, "Auto-extracted ${extractedFacts.size} facts from conversation")
        }

        return extractedFacts
    }

    /**
     * Export all brain memories + user profile as a portable .soul.zip file.
     * Uses Android FileProvider for sharing via Intent.
     * Serializes in-memory state (TwBrainMemory + TwUserProfile) via Gson.
     */
    private suspend fun handleExportSoul(params: Map<String, String>, state: TwBrainState): String {
        return withContext(Dispatchers.IO) {
            try {
                val context: Context = this@TwConversationLoop.context
                val brainDir = File(context.filesDir, "brain")
                brainDir.mkdirs()
                val soulFile = File(brainDir, "brain.soul.zip")
                soulFile.delete()

                val zip = ZipOutputStream(FileOutputStream(soulFile))
                val gson = com.google.gson.GsonBuilder().setPrettyPrinting().create()

                // Add MEMORY.json — serialize in-memory TwBrainMemory
                val memBytes = gson.toJson(state.memory).encodeToByteArray()
                zip.putNextEntry(ZipEntry("MEMORY.json"))
                zip.write(memBytes)
                zip.closeEntry()

                // Add USER.json — serialize in-memory TwUserProfile
                val userBytes = gson.toJson(state.userProfile).encodeToByteArray()
                zip.putNextEntry(ZipEntry("USER.json"))
                zip.write(userBytes)
                zip.closeEntry()

                zip.close()

                // Share via Android intent
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    soulFile
                )
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Export Brain Soul"))

                "💾 Brain exported as .soul.zip (${soulFile.length()} bytes)\n" +
                "Shared via Android share sheet. Keep this file safe — it contains all memories."
            } catch (e: Exception) {
                AppLogger.e(TAG, "Export failed", e)
                "Error: Export failed — ${e.message}"
            }
        }
    }

    /**
     * Import a .soul.zip file to restore memories and user profile.
     * Expects a content:// URI from the system file picker.
     * Deserializes via Gson into the in-memory state.
     */
    private suspend fun handleImportSoul(params: Map<String, String>, state: TwBrainState): String {
        return withContext(Dispatchers.IO) {
            try {
                val uriStr = params["uri"]
                    ?: params["path"]
                    ?: return@withContext "Error: uri or path parameter required"
                val context: Context = this@TwConversationLoop.context
                val uri = android.net.Uri.parse(uriStr)
                val inputStream = context.contentResolver.openInputStream(uri)
                    ?: return@withContext "Error: Cannot open file at $uriStr"

                val zip = ZipInputStream(inputStream)
                val gson = com.google.gson.GsonBuilder().create()
                var memBytes: ByteArray? = null
                var userBytes: ByteArray? = null

                var entry = zip.nextEntry
                while (entry != null) {
                    when (entry.name) {
                        "MEMORY.json" -> memBytes = zip.readBytes()
                        "USER.json" -> userBytes = zip.readBytes()
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
                zip.close()

                if (memBytes != null) {
                    val loadedMemory = gson.fromJson(memBytes.decodeToString(), TwBrainMemory::class.java)
                    state.memory = loadedMemory
                }
                if (userBytes != null) {
                    val loadedUser = gson.fromJson(userBytes.decodeToString(), TwUserProfile::class.java)
                    state.userProfile = loadedUser
                }

                "📦 Soul imported!\n" +
                "Memories: ${memBytes?.let { "restored" } ?: "not found"}\n" +
                "User profile: ${userBytes?.let { "restored" } ?: "not found"}"
            } catch (e: Exception) {
                AppLogger.e(TAG, "Import failed", e)
                "Error: Import failed — ${e.message}"
            }
        }
    }

    /**
     * Force-run memory maintenance: recompute decay scores and consolidate stale entries.
     */
    private suspend fun handleMaintain(params: Map<String, String>, state: TwBrainState): String {
        return withContext(Dispatchers.IO) {
            try {
                // 1. Recompute decay scores
                memoryManager.computeDecayScores(persist = true)

                // 2. Get low-decay entries for potential consolidation
                val allMemories = state.memory.memories
                val stale = allMemories.filter { it.decayScore < 0.2f && it.supersededBy == null }

                // 3. If LLM is available, offer consolidation hints
                val staleSummary = if (stale.isNotEmpty()) {
                    "Low decay entries (consolidation candidates): ${stale.size}\n" +
                    stale.joinToString("\n") { "  - ${it.title} (decay: ${"%.0f".format(it.decayScore * 100)}%)" }
                } else {
                    "All memories have healthy decay scores."
                }

                "🧠 Maintenance complete!\n\n" +
                "Total memories: ${allMemories.size}\n" +
                "Superseded (inactive): ${allMemories.count { it.supersededBy != null }}\n" +
                staleSummary
            } catch (e: Exception) {
                AppLogger.e(TAG, "Maintenance failed", e)
                "Error: Maintenance failed — ${e.message}"
            }
        }
    }

    // ─── FOLLOW-UPS ─────────────────────────────────────────────────────

    private suspend fun handleFollowUps(params: Map<String, String>, state: TwBrainState): String {
        return withContext(Dispatchers.IO) {
            val manager = TwFollowUpManager.getInstance(context)
            val list = manager.getOpenSnapshot().takeIf { it.isNotEmpty() }
                ?: manager.getDueNow(topK = 20)
            if (list.isEmpty()) {
                "No active follow-ups right now."
            } else {
                "Active follow-ups:\n" +
                list.sortedWith(compareByDescending<TwFollowUp> { it.priority }.thenBy { it.dueAt ?: Long.MAX_VALUE })
                    .joinToString("\n") { fu ->
                        val due = fu.dueAt?.let { "\n  Due: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(it))}" } ?: ""
                        val tags = fu.tags.take(3).joinToString("#", prefix = "#")
                        val suffix = if (tags.isNotBlank()) " $tags" else ""
                        "- ${fu.title}${due}${suffix}\n  ${fu.description.take(200)}"
                    }
            }
        }
    }

    private suspend fun handleFollowUpAdd(params: Map<String, String>, state: TwBrainState): String {
        val title = params["title"]?.trim().orEmpty()
        val description = params["description"]?.trim().orEmpty()
        if (title.isBlank() || description.isBlank()) {
            return "Error: title and description are required for tw_followup_add."
        }
        return withContext(Dispatchers.IO) {
            val priority = params["priority"]?.toIntOrNull()?.coerceIn(1, 10) ?: 5
            val dueAt = params["dueAt"]?.toLongOrNull()
            val tags = params["tags"]?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() } ?: emptyList()
            val fu = TwFollowUpManager.getInstance(context).add(
                title = title,
                description = description,
                priority = priority,
                dueAt = dueAt,
                source = "brain_tool",
                tags = tags,
                entities = emptyList()
            )
            "✅ Follow-up added.\n\n- ${fu.title}\n- Priority: ${fu.priority}/10\n${if (fu.dueAt != null) "- Due: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(fu.dueAt))}\n" else ""}${if (tags.isNotEmpty()) "- Tags: ${tags.joinToString("#", prefix = "#")}\n" else ""}- Description: ${fu.description.take(200)}"
        }
    }

    // ─── KIP: Watch / Gate / Belief / Purge / Dependents ─────────────────

    private suspend fun handleDependents(params: Map<String, String>, state: TwBrainState): String = withContext(Dispatchers.IO) {
        val idOrTitle = params["id"] ?: params["title"] ?: params["query"] ?: return@withContext "Error: id or title parameter required"
        val brain = memoryManager.loadMemory()
        val target = brain.memories.find { it.id == idOrTitle } ?: brain.memories.find { it.title.equals(idOrTitle, ignoreCase = true) }
            ?: return@withContext "⚠️ Memory not found: \"$idOrTitle\""
        val deps = memoryManager.listDependents(target.id)
        if (deps.isEmpty()) {
            "🔍 No dependents for \"${target.title}\" (${target.id.take(8)})\n\nNo other memories were compiled from this root. Ghost-inference check: clean."
        } else {
            buildString {
                appendLine("🔍 Dependents of \"${target.title}\" (${target.id.take(8)}) — ${deps.size} found:")
                appendLine("Revoke this root and these become stale (KIP LIST DEPENDENTS):")
                appendLine()
                deps.forEach { d ->
                    val stale = if (d.supersededBy != null) " [STALE → ${d.supersededBy?.take(8)}]" else ""
                    appendLine("- [${d.category}] ${d.title} (${d.id.take(8)})$stale")
                    appendLine("  ${d.content.take(120)}")
                }
            }
        }
    }

    private suspend fun handleBelief(params: Map<String, String>, state: TwBrainState): String = withContext(Dispatchers.IO) {
        val topK = params["topK"]?.toIntOrNull()?.coerceIn(1, 50) ?: 15
        val projection = memoryManager.buildBeliefProjection(topK)
        if (projection.entries.isEmpty()) {
            "🧠 Belief projection is empty — no admitted memories yet.\n\nTotal: ${projection.totalAdmitted} admitted, ${projection.supersededCount} superseded."
        } else {
            buildString {
                appendLine("🧠 Belief Projection (computed ${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(projection.computedAt))} — top $topK by importance×decay):")
                appendLine("Total: ${projection.totalAdmitted} admitted, ${projection.supersededCount} superseded")
                appendLine()
                projection.entries.forEachIndexed { i, e ->
                    val digestMark = if (e.payloadDigest != null) " [PURGED digest=${e.payloadDigest.take(8)}]" else ""
                    appendLine("${i+1}. [${e.category}] ${e.title} — score=${"%.2f".format(e.score)} (imp=${e.importance} decay=${"%.0f".format(e.decayScore*100)}%)$digestMark")
                    appendLine("   ${e.content.take(140)}")
                }
            }
        }
    }

    private suspend fun handlePurge(params: Map<String, String>, state: TwBrainState): String = withContext(Dispatchers.IO) {
        val idOrTitle = params["id"] ?: params["title"] ?: params["memoryId"] ?: return@withContext "Error: id or title parameter required"
        val brain = memoryManager.loadMemory()
        val target = brain.memories.find { it.id == idOrTitle } ?: brain.memories.find { it.title.equals(idOrTitle, ignoreCase = true) }
            ?: return@withContext "⚠️ Memory not found: \"$idOrTitle\""
        val ok = memoryManager.purgePayload(target.id)
        if (ok) "🗑️ Purged payload for \"${target.title}\" (${target.id.take(8)})\nDigest kept, citations preserved. Ledger PURGE commit appended. Data minimization without falsifying provenance."
        else "⚠️ Purge failed for \"$idOrTitle\""
    }

    private suspend fun handleWatchAdd(params: Map<String, String>, state: TwBrainState): String = withContext(Dispatchers.IO) {
        val title = params["title"]?.trim() ?: return@withContext "Error: title parameter required"
        val description = params["description"] ?: params["content"] ?: title
        val predicate = params["predicate"] ?: params["query"] ?: title
        val silenceMs = params["silence_after_ms"]?.toLongOrNull() ?: params["silenceWindowMs"]?.toLongOrNull()
        val priority = params["priority"]?.toIntOrNull()?.coerceIn(1,10) ?: 5
        val tags = params["tags"]?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() } ?: emptyList()
        val watch = com.twent.api.chat.brain.ledger.WatchDefinition(
            title = title, description = description, predicate = predicate,
            silenceWindowMs = silenceMs, priority = priority, tags = tags,
            extra = mapOf("origin" to "brain_tool")
        )
        val created = TwWatchManager.getInstance(context).addWatch(watch)
        val silenceNote = if (silenceMs != null) "\n- Silence watch: fires if no '$predicate' within ${silenceMs/1000}s" else ""
        "✅ Watch added: \"${created.title}\" (${created.id.take(8)})\n- Predicate: '${created.predicate}'\n- Priority: ${created.priority}/10$silenceNote\n- Status: ${created.status}"
    }

    private suspend fun handleWatchList(params: Map<String, String>, state: TwBrainState): String = withContext(Dispatchers.IO) {
        val watches = TwWatchManager.getInstance(context).getAll()
        if (watches.isEmpty()) "No watches — no durable attention state yet. Add one with tw_watch_add."
        else buildString {
            appendLine("👁️ Watches (${watches.size}):")
            watches.sortedByDescending { it.priority }.forEach { w ->
                val silence = w.silenceWindowMs?.let { " silence=${it/1000}s" } ?: ""
                appendLine("- [${w.status}] ${w.title} (${w.id.take(8)}) p=${w.priority} pred='${w.predicate}'$silence tags=${w.tags.joinToString(",")}")
                if (w.description.isNotBlank() && w.description != w.title) appendLine("  ${w.description.take(120)}")
            }
        }
    }

    private suspend fun handleWatchFire(params: Map<String, String>, state: TwBrainState): String = withContext(Dispatchers.IO) {
        val ledger = com.twent.api.chat.brain.ledger.TwLedgerStore.getInstance(context)
        val commits = ledger.readAll()
        val fires = TwWatchManager.getInstance(context).evaluate(commits)
        if (fires.isEmpty()) "No watch fires — all watches quiet. Silence is evidence; check tw_gate_history for auditable SILENCE decisions."
        else buildString {
            appendLine("🔥 Watch fires (${fires.size}):")
            fires.forEach { f ->
                val w = TwWatchManager.getInstance(context).getById(f.watchId)
                val title = w?.title ?: f.watchId.take(8)
                val kind = if (f.isSilenceFire) "SILENCE" else "MATCH"
                appendLine("- [$kind] $title (${f.watchId.take(8)}): ${f.reason}")
            }
        }
    }

    private suspend fun handleGateHistory(params: Map<String, String>, state: TwBrainState): String = withContext(Dispatchers.IO) {
        val hours = params["hours"]?.toIntOrNull()?.coerceIn(1, 720) ?: 24
        val since = System.currentTimeMillis() - hours * 3600_000L
        val history = com.twent.api.chat.brain.ledger.TwLedgerStore.getInstance(context).readGateHistory(since)
        if (history.isEmpty()) "No gate decisions in last ${hours}h. Proactive silence will appear here as auditable SILENCE evidence."
        else buildString {
            appendLine("🚦 Gate history (last ${hours}h, ${history.size} decisions):")
            history.takeLast(20).reversed().forEach { d ->
                appendLine("- [${d.decision}] watch=${d.watchId.take(8)} risk=${d.risk} rev=${d.reversibility} — ${d.reason}")
            }
            appendLine()
            appendLine("Silence you can't audit isn't evidence. ${history.count { it.decision == com.twent.api.chat.brain.ledger.GateDecision.SILENCE }} SILENCE decisions logged.")
        }
    }

    private suspend fun handleSupersede(params: Map<String, String>, state: TwBrainState): String = withContext(Dispatchers.IO) {
        val oldTitle = params["old_title"] ?: params["oldTitle"] ?: params["title"] ?: return@withContext "Error: old_title parameter required"
        val newTitle = params["new_title"] ?: params["newTitle"] ?: return@withContext "Error: new_title parameter required"
        val newContent = params["new_content"] ?: params["newContent"] ?: params["content"] ?: return@withContext "Error: new_content parameter required"
        val category = params["category"] ?: "general"
        val importance = params["importance"]?.toIntOrNull()?.coerceIn(1,10) ?: 7
        val tags = params["tags"]?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() } ?: emptyList()
        val result = memoryManager.supersedeWithProvenance(oldTitle, newTitle, newContent, category, importance, tags)
        if (result != null) "✅ Superseded \"$oldTitle\" → \"${result.title}\" (${result.id.take(8)})\nDependents invalidated via LIST DEPENDENTS. Belief projection recomputed — ghost inferences pruned."
        else "⚠️ Supersede failed: source \"$oldTitle\" not found"
    }

    // ─── HELPERS ─────────────────────────────────────────────────────────

    private fun ageString(timestamp: Long): String {
        val diff = System.currentTimeMillis() - timestamp
        val days = (diff / (1000 * 60 * 60 * 24)).toInt()
        return when {
            days == 0 -> "today"
            days == 1 -> "yesterday"
            days < 7 -> "$days days ago"
            days < 30 -> "${days / 7} weeks ago"
            days < 365 -> "${days / 30} months ago"
            else -> "${days / 365} years ago"
        }
    }
}
