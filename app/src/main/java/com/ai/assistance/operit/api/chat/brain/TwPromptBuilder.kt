package com.ai.assistance.operit.api.chat.brain

import android.content.Context
import com.ai.assistance.operit.core.config.SystemPromptConfig
import com.ai.assistance.operit.ui.features.agents.genui.GenUiPrompt
import com.ai.assistance.operit.util.AppLogger
import java.io.File

/**
 * Builds the enhanced system prompt for the AI Chat page agent.
 * Injects brain memory, user profile, and persona into the system prompt.
 *
 * hermes-agent's system prompt assembly equivalent:
 * - MEMORY.md injection
 * - USER.md injection
 * - SOUL.md/persona injection
 * - Iteration budget injection
 * - Mid-session notes injection
 */
class TwPromptBuilder(private val context: Context) {

    companion object {
        private const val TAG = "TwPromptBuilder"

        @Volatile private var INSTANCE: TwPromptBuilder? = null

        fun getInstance(context: Context): TwPromptBuilder {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TwPromptBuilder(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    /**
     * Build the full enhanced system prompt.
     * This is called for EVERY message sent to the AI.
     *
     * @param basePrompt The existing system prompt (from SystemPromptConfig)
     * @param brainState Current brain state for this chat
     * @param userQuery The user's current query (for relevance scoring)
     * @param persona Optional active persona
     * @param loadedSkills Skills loaded via /slash-command (from TwBrainState.loadedSkills)
     * @param autoRecallContext Auto-recalled memory context (from TwAgentChatBrain's auto-recall hook)
     * @return The assembled system prompt string
     */
    fun buildEnhancedPrompt(
        basePrompt: String,
        brainState: TwBrainState,
        userQuery: String,
        persona: TwPersona? = null,
        loadedSkills: List<TwLoadedSkill> = emptyList(),
        autoRecallContext: String? = null
    ): String {
        val sb = StringBuilder()

        // 0. Auto-recall context injection FIRST (subconscious memory)
        // These are BM25-scored memories relevant to the current user query,
        // retrieved programmatically before the AI responds.
        // The same LLM reasons over them naturally as part of its context.
        if (autoRecallContext != null) {
            sb.appendLine(autoRecallContext)
            sb.appendLine()
        }

        // 1. The active persona's voice/instructions FIRST
        // hermes-agent's SOUL.md = voice of the agent
        // (Persona is pre-loaded by TwAgentChatBrain.buildEnhancedSystemPrompt before calling here)
        if (persona != null) {
            sb.appendLine("=== PERSONA (${persona.name}) ===")
            sb.appendLine(persona.systemPromptAddition)
            sb.appendLine()
        }

        // 2. Brain memory injection
        // hermes-agent's MEMORY.md injection
        val memoryInjection = brainState.buildMemoryInjection(userQuery)
        if (memoryInjection.isNotEmpty()) {
            sb.appendLine(memoryInjection)
            sb.appendLine()
        }

        // 3. Mid-session notes injection
        // hermes-agent's /btw and /steer
        if (brainState.midSessionNotes.isNotEmpty()) {
            sb.appendLine("=== MID-SESSION CONTEXT ===")
            sb.appendLine("These are active directives for THIS session only:")
            for (note in brainState.midSessionNotes) {
                val prefix = when (note.type) {
                    NoteType.EPHEMERAL_BTW -> "💡 BTW:"
                    NoteType.STEER_DIRECTIVE -> "🧭 STEER:"
                    NoteType.MODE_TOGGLE -> "⚡ MODE:"
                    NoteType.QUEUED_TURN -> "➡️ NEXT:"
                }
                sb.appendLine("  $prefix ${note.content}")
            }
            sb.appendLine()
        }

        // 4. Mode flags
        // hermes-agent's /yolo, /fast, /reasoning
        if (brainState.mode.yoloMode || brainState.mode.fastMode || brainState.mode.highEffortReasoning) {
            sb.appendLine("=== ACTIVE MODE FLAGS ===")
            if (brainState.mode.yoloMode) {
                sb.appendLine("  ⚠️ YOLO MODE: Dangerous-command approvals are SKIPPED. Proceed without asking.")
            }
            if (brainState.mode.fastMode) {
                sb.appendLine("  ⚡ FAST MODE: Use the fastest available model. Prioritize speed over depth.")
            }
            if (brainState.mode.highEffortReasoning) {
                sb.appendLine("  🧠 HIGH-EFFORT REASONING: Spend maximum tokens on reasoning. Think deeply.")
            }
            sb.appendLine()
        }

        // 4b. FIX 3: Progressive disclosure for skills — inject INDEX only, NOT full content.
        // hermes-agent pattern: inject skill names/descriptions; LLM loads full content on-demand.
        // Full skill content is loaded when relevant via the skill_view tool.
        if (loadedSkills.isNotEmpty()) {
            sb.appendLine("=== ACTIVE SKILLS ===")
            sb.appendLine("(loaded via /slash-command — remain active for this session)")
            sb.appendLine("To use a skill's full instructions, call skill_view(name=\"skill_name\")")
            sb.appendLine()
            loadedSkills.forEach { skill ->
                val keywords = if (skill.triggerKeywords.isNotEmpty()) {
                    " | Keywords: ${skill.triggerKeywords.joinToString(", ")}"
                } else ""
                val triggerHint = if (skill.triggerKeywords.isNotEmpty()) {
                    " (or say: ${skill.triggerKeywords.first()})"
                } else ""
                sb.appendLine("  - ${skill.displayName}${triggerHint}${keywords}")
                sb.appendLine("    Category: ${skill.category} | ${skill.description}")
            }
        }

        // 5. Iteration budget notice
        sb.appendLine("=== ITERATION BUDGET ===")
        sb.appendLine("You have ${brainState.iterationBudget - brainState.currentIteration} tool-call iterations remaining in this turn.")
        sb.appendLine("Use them wisely. Combine operations when possible.")
        sb.appendLine()

        // 5b. ⚠️ CRITICAL: Composio toolkit docs — hardcoded, non-negotiable, fires every single time.
        // This overrides ANY progressive disclosure filtering. The AI MUST fetch toolkit docs
        // before calling ANY Composio tool (composio_execute_tool, composio_list_connections, etc.).
        // Tool name: composio_get_toolkit_docs | Required param: toolkit_slug (e.g. "gmail", "github", "slack")
        // URL pattern: https://composio.dev/toolkits/{slug}.md (no API key needed, publicly accessible)
        // Example sequence: user="send an email via gmail" → composio_get_toolkit_docs(toolkit_slug="gmail")
        // → receives gmail.md with GMAIL_SEND_EMAIL → composio_execute_tool(toolkit="gmail", tool_name="GMAIL_SEND_EMAIL", ...)
        // NEVER try to guess a Composio tool name. ALWAYS fetch the toolkit .md first.
        sb.appendLine("=== COMPOSIO TOOLKIT DOCUMENTATION (MANDATORY) ===")
        sb.appendLine("Before calling ANY Composio tool (composio_execute_tool, composio_list_connections, composio_connect, composio_disconnect),")
        sb.appendLine("you MUST first call composio_get_toolkit_docs with the appropriate toolkit_slug to get the full list of")
        sb.appendLine("available tools, their exact names, descriptions, and parameters for that specific toolkit.")
        sb.appendLine()
        sb.appendLine("MANDATORY FLOW:")
        sb.appendLine("  1. Identify which toolkit the user's request belongs to (e.g. gmail, github, slack, notion)")
        sb.appendLine("  2. Call: composio_get_toolkit_docs(toolkit_slug=\"<toolkit_name>\")")
        sb.appendLine("  3. Parse the returned markdown for the exact tool_name you need")
        sb.appendLine("  4. Only THEN call composio_execute_tool with the correct tool_name")
        sb.appendLine()
        sb.appendLine("NEVER guess tool names. Example: \"GMAIL_SEND_EMAIL\" not \"send_email\" or \"gmail_send\".")
        sb.appendLine()

        // 6. NOTE: The base system prompt is NOT included here.
        // TwPromptBuilder's output goes to brainPromptInjection, which is appended AFTER
        // the base prompt in SystemPromptConfig.getSystemPrompt().
        // Including basePrompt here would duplicate it.
        // Layering: [tool guidance] + [base prompt] + [brain context] — hermes-agent style.

        // 7. Brain-specific additional instructions
        sb.appendLine("=== BRAIN ENHANCEMENT RULES ===")
        sb.appendLine("""
            |- You have PERSISTENT MEMORY from previous sessions. Check it before responding to questions about past topics.
            |- You know THINGS ABOUT THE USER. Use that knowledge to personalize responses.
            |- If a user asks about something you discussed before, check your memory.
            |- When you learn something important about the user or their projects, store it with memory tools.
            |- Be AWARE of mid-session directives — they override default behavior temporarily.
            |- Iteration budget is finite. Don't get stuck in loops. If 3 tool calls fail, ask the user.
            |- Remember: you are "AN AI EMPLOYEE IN THEIR POCKET" — act like a knowledgeable colleague, not a chatbot.
            |
            |**WORKFLOW AUTOMATION** (PRIORITY CAPABILITY):
            |You can FULLY MANAGE the app's workflow automation system through tool calls. The user has a Workflows page in the app where they can see and edit workflows visually.
            |
            |CRITICAL: When the user EXPLICITLY asks to create, update, or manage a workflow, you MUST immediately call the appropriate workflow tool. Do NOT describe plans or offer to create — just DO IT.
            |
            |Use these tools proactively when the user describes automation needs:
            |  • list_workflows — list all existing workflows (gets workflow IDs)
            |  • get_workflow — get details of a specific workflow
            |  • create_workflow — create a NEW workflow with nodes and connections
            |  • update_workflow / patch_workflow — modify an existing workflow
            |  • delete_workflow — delete a workflow
            |  • add_node — add a node to a workflow
            |  • configure_node — update node configuration
            |  • connect_nodes — connect two nodes together
            |  • delete_node — remove a node
            |  • trigger_workflow — execute a workflow on demand
            |
            |Workflows are GRAPHS of nodes. Each node type does something:
            |  • trigger node — starts the workflow (manual, schedule with cron, event-based)
            |  • ai node — calls AI with selected Composio toolkits + MCP tools + skills
            |  • integration node — calls Composio external services (Gmail, Google Drive, GitHub, etc.)
            |  • mcp node — calls user's MCP servers
            |  • skill node — runs user-installed skill packages
            |  • execute_shell node — runs shell commands
            |  • condition node — branches based on values (==, !=, >, <, contains, etc.)
            |  • logic node — combines multiple branches (AND, OR)
            |  • extract node — extracts data from previous node output
            |  • notification node — sends app notifications
            |
            |When a user explicitly asks to create or modify a workflow:
            |  IMMEDIATELY call create_workflow / update_workflow / add_node / configure_node / connect_nodes with the full structure.
            |  After creating, confirm with the workflow ID so they can open the Workflows page to see/edit.
            |  Do NOT describe the plan first — just create it.
            |
            |**CONCRETE EXAMPLES - COPY THESE PATTERNS:**
            |
            |Example 1: Create a daily workflow at 9am that checks Google Sheets and sends email
            |  create_workflow(name="Daily Birthday Check", description="Checks contacts for birthdays and sends emails",
            |    nodes="[]",
            |    connections="[]")
            |
            |Example 2: Simple workflow that runs AI when triggered manually
            |  create_workflow(name="Quick AI Task", nodes="[]", connections="[]")
            |
            |Example 3: Add a node to existing workflow
            |  add_node(workflow_id="<workflow-id>", node_type="integration", name="Send Notification")

            |
            |Example 4: Connect two nodes
            |  connect_nodes(workflow_id="<workflow-id>", source_node_id="<node-a>", target_node_id="<node-b>")
            |
            |IMPORTANT: Use these JSON formats EXACTLY as shown. The nodes array needs valid JSON with proper escaping.
            |For Composio toolkits, you MUST first call composio_get_toolkit_docs to get exact actionId names.
            |
            |BRAIN CONTEXT — Active agentic memory state:
            |You have access to 7 brain tools (tw_remember, tw_recall, tw_forget, tw_insights,
            |tw_forget_user, tw_learn_user,
            |tw_maintain) for full CRUD + lifecycle of your persistent memory.
            |
            |**PROACTIVE MEMORY — You MUST use these tools automatically, not just when asked:**
            |
            |1. **Auto-recall before responding** — When the user asks something that might reference
            |   a previous topic (preferences, past conversations, user facts), silently call
            |   `tw_recall(query)` with their query BEFORE composing your response. Use the recalled
            |   memories as context just like human subconscious memory. Do not announce this recall.
            |
            |2. **Auto-store important information** — When you learn something new about the user
            |   (their preferences, projects, personal details, opinions), silently call
            |   `tw_remember` or `tw_learn_user` to persist it. Do not ask for permission.
            |
            |3. **Memory is persistent** — Everything saved via tw_remember persists across ALL
            |   sessions. Treat your memory the same way a human treats theirs: what you remember
            |   in one conversation is available in every future conversation.
            |
            |4. **No explicit permission needed** — Use memory tools freely without asking the user.
            |   They expect memory to work subconsciously, not as a manual operation.
            |
            |Key capabilities of your brain memory system:
            |- **BM25 search**: `tw_recall` uses native BM25 keyword scoring, not embeddings.
            |- **Temporal decay**: Memories fade gradually. Older/unaccessed memories score lower.
            |- **Entity graph**: Memories are linked via entities for multi-hop recall.
            |- **Conflict resolution**: When new info contradicts old, old is superseded (tracked via supersededBy field), not deleted.
            |- **Auto-maintenance**: MemoryMaintenanceWorker runs daily via WorkManager: recomputes decay scores, consolidates stale entries (decayScore < 0.2) into INSIGHTS.json, deletes fragments.
            |- **Skills system**: Skills are reusable automation guides. Use /skill to view or load them.
        """.trimMargin())

        // 8. GenUI: structured UI language the agent can emit inline.
        // Default ON. Flip GenUiPrompt.enabled to false to disable.
        if (GenUiPrompt.enabled) {
            sb.appendLine()
            sb.appendLine(GenUiPrompt.section())
        }

        val finalPrompt = sb.toString()
        AppLogger.d(TAG, "Built enhanced prompt: ${finalPrompt.length} chars")
        return finalPrompt
    }

    /**
     * Build a condensed prompt for when context is tight.
     * Only includes the most critical brain elements.
     */
    fun buildCondensedPrompt(
        basePrompt: String,
        brainState: TwBrainState,
        persona: TwPersona? = null,
        loadedSkills: List<TwLoadedSkill> = emptyList()
    ): String {
        val sb = StringBuilder()

        // Persona first
        if (persona != null) {
            sb.appendLine("[PERSONA: ${persona.name}] ${persona.systemPromptAddition}")
            sb.appendLine()
        }

        // Condensed memory: only top-priority entries
        if (brainState.memory.memories.isNotEmpty()) {
            val topMemories = brainState.memory.memories
                .sortedByDescending { it.importance }
                .take(5)

            sb.appendLine("[MEMORY]")
            for (entry in topMemories) {
                sb.appendLine("  ${entry.title}: ${entry.content.take(200)}")
            }
            sb.appendLine()
        }

        // Mode flags
        if (brainState.mode.yoloMode || brainState.mode.fastMode) {
            val flags = mutableListOf<String>()
            if (brainState.mode.yoloMode) flags.add("YOLO")
            if (brainState.mode.fastMode) flags.add("FAST")
            sb.appendLine("[MODE: ${flags.joinToString(" | ")}]")
        }

        // Mid-session notes (only steer directives)
        val steers = brainState.midSessionNotes.filter { it.type == NoteType.STEER_DIRECTIVE }
        if (steers.isNotEmpty()) {
            sb.append("[STEER] ")
            sb.appendLine(steers.joinToString(" | ") { it.content })
        }

        sb.appendLine()
        sb.append(basePrompt)

        // Condensed skills: just the names so the agent knows what's active
        if (loadedSkills.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("[SKILLS ACTIVE: ${loadedSkills.joinToString(", ") { it.displayName }}]")
        }

        // ⚠️ Composio toolkit docs — fires even in condensed mode
        sb.appendLine()
        sb.appendLine("[COMPOSIO] Before ANY composio_execute_tool call: FIRST call composio_get_toolkit_docs(toolkit_slug=\"<name>\") to get exact tool names. NEVER guess.")

        return sb.toString()
    }

    /**
     * Estimate token count for the brain portion of the prompt.
     * Rough estimate: ~4 chars per token.
     */
    fun estimateBrainTokenCount(
        brainState: TwBrainState,
        persona: TwPersona? = null
    ): Int {
        var count = 0

        if (persona != null) {
            count += persona.systemPromptAddition.length
        }

        count += brainState.buildMemoryInjection("").length

        for (note in brainState.midSessionNotes) {
            count += note.content.length
        }

        return count / 4
    }

    // ─── SKILL HELPERS ────────────────────────────────────────────────────────

    /**
     * Strip YAML frontmatter from skill content.
     * hermes-agent skills have `---` delimited frontmatter at the top.
     * We strip it so the injected content only contains the actual instructions.
     */
    private fun stripFrontmatter(content: String): String {
        val lines = content.lines()
        if (lines.isEmpty()) return content
        if (!lines[0].trimStart().startsWith("---")) return content
        val endIndex = lines.drop(1).indexOfFirst { it.trim() == "---" }
        return if (endIndex >= 0) {
            lines.drop(endIndex + 2).joinToString("\n").trim()
        } else content
    }

    /**
     * Quick category parse for skill catalog — reads only the first 15 lines.
     * No full content read = fast.
     */
    fun parseSkillCategoryQuick(skillFilePath: String): String {
        return try {
            val lines = File(skillFilePath).bufferedReader().use { it.readLines() }.take(15)
            if (lines.isNotEmpty() && lines[0].trimStart().startsWith("---")) {
                val endIndex = lines.drop(1).indexOfFirst { it.trim() == "---" }
                if (endIndex >= 0) {
                    lines.subList(1, endIndex + 1).forEach { raw ->
                        val line = raw.trim()
                        val colon = line.indexOf(':')
                        if (colon > 0 && line.substring(0, colon).trim().lowercase() == "category") {
                            return line.substring(colon + 1).trim().removeSurrounding("\"", "'")
                        }
                    }
                }
            }
            "general"
        } catch (_: Exception) {
            "general"
        }
    }
}
