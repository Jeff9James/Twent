package com.twent.api.chat.brain

import android.content.Context
import com.twent.core.config.SystemPromptConfig
import com.twent.ui.features.agents.genui.GenUiPrompt
import com.twent.util.AppLogger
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

        // 0-1c. Volatile attention block — auto-recall + watches + follow-ups +
        // gate history, assembled under ONE joint cap (6000 chars, hermes-style
        // volatile budget). Cut order: gate history → follow-ups → auto-recall
        // oldest-first. Watches always survive (durable attention state).
        // Skill bodies are exempt (injected whole). Time anchor always kept.
        val attentionCap = 6000
        val attentionCut = StringBuilder()

        val recallFull = if (autoRecallContext != null) autoRecallContext.trimEnd() + "\n" else ""

        // 1. Active Watches (KIP) — durable attention state + silence watches
        val watches = runCatching { TwWatchManager.getInstance(context).getOpenSnapshot() }.getOrNull().orEmpty()
        val watchesStr = if (watches.isNotEmpty()) {
            buildString {
                appendLine("=== ACTIVE WATCHES ===")
                appendLine("Durable attention state — evaluated against the commit stream. Silence watches fire if nothing arrives by deadline.")
                watches.sortedByDescending { it.priority }.take(5).forEach { w ->
                    val silenceNote = w.silenceWindowMs?.let { " | silence=${it / 3600000}h" } ?: ""
                    val tags = w.tags.take(3).joinToString("#", prefix = "#")
                    val suffix = if (tags.isNotBlank()) " $tags" else ""
                    appendLine("- ${w.title} [p=${w.priority}] pred='${w.predicate}'$silenceNote$suffix: ${w.description.take(120)}")
                }
            }
        } else ""

        // Legacy fallback: follow-ups if no watches yet
        val followUpsStr = if (watches.isEmpty()) {
            val followUps = runCatching { TwFollowUpManager.getInstance(context).getOpenSnapshot() }.getOrNull().orEmpty()
            val topFollowUps = followUps
                .sortedWith(compareByDescending<TwFollowUp> { it.priority }.thenBy { it.dueAt ?: Long.MAX_VALUE })
                .take(5)
            if (topFollowUps.isNotEmpty()) {
                buildString {
                    appendLine("=== ACTIVE FOLLOW-UPS (legacy) ===")
                    appendLine("These are pending tasks the agent is tracking:")
                    for (fu in topFollowUps) {
                        val due = if (fu.dueAt == null) "" else " | due=${java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(fu.dueAt))}"
                        val tags = fu.tags.take(3).joinToString("#", prefix = "#")
                        val suffix = if (tags.isNotBlank()) " $tags" else ""
                        appendLine("- ${fu.title}$due$suffix: ${fu.description.take(140)}")
                    }
                }
            } else ""
        } else ""

        // 1b. Gate history — auditable silence evidence (last 3)
        val gateStr = run {
            val gateHistory = runCatching {
                kotlinx.coroutines.runBlocking { com.twent.api.chat.brain.ledger.TwLedgerStore.getInstance(context).readGateHistory(System.currentTimeMillis() - 24 * 3600_000L) }
            }.getOrNull()?.takeLast(3)
            if (!gateHistory.isNullOrEmpty()) {
                buildString {
                    appendLine("=== GATE HISTORY (last 24h, auditable silence) ===")
                    gateHistory.forEach { d ->
                        appendLine("- [${d.decision}] ${d.watchId.take(8)}: ${d.reason.take(100)}")
                    }
                    appendLine("Silence you can't audit isn't evidence — these SILENCE decisions are deliberate.")
                }
            } else ""
        }

        // Joint cap: drop gate → follow-ups → recall oldest-first until it fits.
        // Auto-recall entries are relevance-ranked (best first) — drop from the end.
        var recallPart = recallFull
        var followPart = followUpsStr
        var gatePart = gateStr
        fun attentionFits() = watchesStr.length + recallPart.length + followPart.length + gatePart.length <= attentionCap
        if (!attentionFits() && gatePart.isNotEmpty()) {
            gatePart = ""
            attentionCut.append("gate-history ")
        }
        if (!attentionFits() && followPart.isNotEmpty()) {
            followPart = ""
            attentionCut.append("follow-ups ")
        }
        var recallKeep = recallPart.lines().count { it.startsWith("  [") }
        while (!attentionFits() && recallKeep > 1) {
            recallKeep--
            recallPart = trimRecallToEntries(recallFull, recallKeep)
            attentionCut.append("recall-keep$recallKeep ")
        }
        if (attentionCut.isNotEmpty()) {
            AppLogger.d(TAG, "TwPromptBudget-CUT: attention over $attentionCap chars, dropped: ${attentionCut.toString().trim()}")
        }

        if (recallPart.isNotEmpty()) {
            sb.appendLine(recallPart)
            sb.appendLine()
        }
        val nAutoRecall = sb.length
        if (watchesStr.isNotEmpty()) {
            sb.append(watchesStr)
            sb.appendLine()
        }
        if (followPart.isNotEmpty()) {
            sb.append(followPart)
            sb.appendLine()
        }
        if (gatePart.isNotEmpty()) {
            sb.append(gatePart)
            sb.appendLine()
        }

        // 1c. Time awareness + fragment resolution (Simon's "move it back 90 minutes" test).
        // The agent must resolve "it / that thing / move it back / later today" against the
        // watches and commitments above plus the current time — before asking the user what they mean.
        val nowFmt = try {
            java.text.SimpleDateFormat("EEEE yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                .format(java.util.Date())
        } catch (_: Exception) { "" }
        if (nowFmt.isNotEmpty()) {
            val zoneId = try { java.util.TimeZone.getDefault().id } catch (_: Exception) { "" }
            sb.appendLine("=== TIME ===")
            sb.appendLine("Local time now: $nowFmt ($zoneId). Resolve relative times ('later today', 'this evening', 'tomorrow', 'move it back 90 minutes') against this.")
            sb.appendLine("If you need fresher wall-clock later in this turn, fetch it yourself: `execute_shell(command=\"date\")`.")
            sb.appendLine()
        }
        if (watches.isNotEmpty()) {
            sb.appendLine("=== FRAGMENT RESOLUTION ===")
            sb.appendLine("When the user speaks in fragments ('move it back', 'that thing we did', 'cancel it'), resolve the referent against ACTIVE WATCHES above and recent gate history — do not ask for clarification unless two live commitments genuinely collide.")
            sb.appendLine()
        }

        val nAttention = sb.length
        // 2. The active persona's voice/instructions FIRST
        if (persona != null) {
            sb.appendLine("=== PERSONA (${persona.name}) ===")
            sb.appendLine(persona.systemPromptAddition)
            sb.appendLine()
        }

        val nPersona = sb.length
        // 2. Brain memory injection
        // hermes-agent's MEMORY.md injection
        val memoryInjection = brainState.buildMemoryInjection(userQuery)
        if (memoryInjection.isNotEmpty()) {
            sb.appendLine(memoryInjection)
            sb.appendLine()
        }

        val nMemory = sb.length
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

        val nMid = sb.length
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

        val nModes = sb.length
        // 4b. EXPLICITLY-TRIGGERED SKILLS: full content injection.
        // When a skill ends up in `state.loadedSkills` — either via the
        // `/skill-name` slash command OR via keyword auto-activation in
        // autoActivateSkillsForMessage() — the entire SKILL.md body (with
        // YAML frontmatter stripped) is injected into the system prompt.
        // The LLM sees the full instructions immediately and does NOT need
        // to call skill_view to fetch them.
        //
        // Progressive disclosure still applies for skills the user has NOT
        // loaded: the LLM can use the skills_list / skill_search / skill_view
        // native tools to discover and pull them on demand.
        if (loadedSkills.isNotEmpty()) {
            sb.append(TwSkillsManager.getSkillsInjection(loadedSkills))
        }

        val nSkills = sb.length
        // 5. Iteration budget notice
        sb.appendLine("=== ITERATION BUDGET ===")
        sb.appendLine("You have ${brainState.iterationBudget - brainState.currentIteration} tool-call iterations remaining in this turn.")
        sb.appendLine("Use them wisely. Combine operations when possible.")
        sb.appendLine()


        // 6. NOTE: The base system prompt is NOT included here.
        // TwPromptBuilder's output goes to brainPromptInjection, which is appended AFTER
        // the base prompt in SystemPromptConfig.getSystemPrompt().
        // Including basePrompt here would duplicate it.
        // Layering: [tool guidance] + [base prompt] + [brain context] — hermes-agent style.

        val nBudget = sb.length
        // 7. Brain-specific additional instructions
        sb.appendLine("=== BRAIN ENHANCEMENT RULES ===")
        sb.appendLine("""
            |- You have PERSISTENT MEMORY from previous sessions. Check it before responding to questions about past topics.
            |- You know THINGS ABOUT THE USER. Use that knowledge to personalize responses.
            |- If a user asks about something you discussed before, check your memory.
            |- When you learn something important about the user or their projects, store it with memory tools.
            |- Be AWARE of mid-session directives — they override default behavior temporarily.
            |- Iteration budget is finite. Do Not get stuck in loops. If 3 tool calls fail, ask the user.
            |- Remember: you are "AN AI EMPLOYEE IN THEIR POCKET" — act like a knowledgeable colleague, not a chatbot.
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
            |- **Conflict resolution**: When new info contradicts old, old is superseded (tracked via supersededBy field), not deleted. Use tw_supersede for reversals like "I'm vegetarian now".
            |- **Belief is projection**: Your belief about the user is computed at read time from non-superseded memories ranked by importance×decayScore — see tw_belief. No mutable map patching.
            |- **Watches & action_gate**: Watches are durable attention state evaluated against the ledger. Use tw_watch_add/list/fire. Every gate decision (ACT/ASK/DEFER/SILENCE) is auditable via tw_gate_history — SILENCE is deliberate, not a bug.
            |- **LIST DEPENDENTS**: tw_dependents finds ghost inferences transitively compiled from a root. Revoking a root invalidates dependents.
            |- **PURGE PAYLOAD**: tw_purge destroys raw bytes but keeps digest + citations. Data minimization without falsifying provenance.
            |- **Ledger**: brain/ledger.jsonl is append-only truth; memory_data.json is a materialized projection. Provenance on every belief.
            |- **Auto-maintenance**: MemoryMaintenanceWorker runs every 6h via WorkManager: recomputes decay scores, evaluates watches, purges low-decay fragments.
            |- **Skills system**: Skills are reusable automation guides. Use /skill to view or load them.
        """.trimMargin())

        val nRules = sb.length
        // 8. GenUI: structured UI language the agent can emit inline.
        // Default ON. Flip GenUiPrompt.enabled to false to disable.
        if (GenUiPrompt.enabled) {
            sb.appendLine()
            sb.appendLine(GenUiPrompt.section())
        }

        val nGenUi = sb.length
        // 9. Retired: merged into === TIME === above (minute precision + zone +
        // self-fetch hint). The old down-to-second CLOCK section duplicated it
        // and broke prompt-cache stability by changing bytes every second.

        val finalPrompt = sb.toString()
        AppLogger.d(TAG, "Built enhanced prompt: ${finalPrompt.length} chars")
        // Task 0 — prompt budget breakdown (additive logging only, no behavior change)
        AppLogger.d(TAG, "TwPromptBudget-BRAIN: total=${finalPrompt.length} chars (~${finalPrompt.length / 4} tok)" +
            " | autorecall=$nAutoRecall" +
            " | attention=${nAttention - nAutoRecall}" +
            " | persona=${nPersona - nAttention}" +
            " | memory=${nMemory - nPersona}" +
            " | mid=${nMid - nMemory}" +
            " | modes=${nModes - nMid}" +
            " | skills=${nSkills - nModes} (n=${loadedSkills.size})" +
            " | budget=${nBudget - nSkills}" +
            " | rules=${nRules - nBudget}" +
            " | genui=${nGenUi - nRules}" +
            " | clock=${sb.length - nGenUi}")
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
     * Trim auto-recall context to the first [keepFirst] relevance-ranked entries.
     * Entries start with "  [N]" lines; the ═══ END footer is preserved.
     * Used by the joint attention cap — oldest (lowest-relevance) entries cut first.
     */
    private fun trimRecallToEntries(recall: String, keepFirst: Int): String {
        if (keepFirst <= 0) return ""
        val lines = recall.lines()
        val starts = lines.indices.filter { lines[it].startsWith("  [") }
        if (starts.isEmpty()) return recall
        if (keepFirst >= starts.size) return recall
        val cutAt = starts[keepFirst]
        val endMarker = lines.indexOfFirst { it.startsWith("═══ END") }
        val footer = if (endMarker >= 0) lines.subList(endMarker, lines.size) else emptyList()
        return (lines.subList(0, cutAt) + footer).joinToString("\n") + "\n"
    }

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
