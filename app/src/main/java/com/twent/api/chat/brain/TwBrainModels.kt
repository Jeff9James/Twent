package com.twent.api.chat.brain

import java.util.Date
import java.util.UUID

/**
 * Core brain models for the Twent AI Agent.
 * Mirrors hermes-agent's brain concepts adapted for Android.
 */

// ─── PERSONA (SOUL.md equivalent) ────────────────────────────────────────────

/**
 * Represents an agent persona/voice loaded from SOUL.md.
 * hermes-agent's /personality equivalent.
 */
data class TwPersona(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String,
    val systemPromptAddition: String, // Extra instructions injected into system prompt
    val createdAt: Date = Date()
)

// ─── SLASH COMMAND RESULT ──────────────────────────────────────────────────────

/**
 * Result of processing a slash command (e.g. /android-development).
 * Returned to the caller so it can show feedback and decide whether
 * to still send the message to the AI.
 *
 * hermes-agent's skill loading + built-in command system equivalent.
 */
data class TwSlashResult(
    val wasSlashCommand: Boolean,
    val skillLoaded: String? = null,
    val displayMessage: String? = null,
    /**
     * The cleaned input — if a slash command was found, this is the arguments part.
     * If no slash command was found, this is the original input.
     */
    val cleanedInput: String? = null
)

// ─── MEMORY ───────────────────────────────────────────────────────────────────

/**
 * Memory scopes — Instinct's 3-level memory: task level, preference level, user level.
 * - task: episodic task state ("retention offer promised within 48h"), decays fast, tied to a run via scopeId
 * - preference: durable likes/constraints/habits ("hates morning calls"), normal decay
 * - user: identity facts (name, insurance, home airport), slowest decay, never auto-purged
 */
object MemoryScopes {
    const val TASK = "task"
    const val PREFERENCE = "preference"
    const val USER = "user"

    fun normalize(raw: String?): String = when (raw?.trim()?.lowercase()) {
        TASK -> TASK
        USER -> USER
        else -> PREFERENCE
    }

    /** Injection rank: user identity first, then preferences, then live task state. */
    fun rank(scope: String): Int = when (normalize(scope)) {
        USER -> 0
        PREFERENCE -> 1
        else -> 2
    }

    /** Decay half-life in days per scope — task state rots fast, identity barely rots. */
    fun halfLifeDays(scope: String): Float = when (normalize(scope)) {
        TASK -> 3f
        USER -> 180f
        else -> 14f
    }
}

/**
 * A single memory entry — analogous to hermes-agent's MEMORY.md entries.
 * Stored as text in MEMORY.md but also kept in a lightweight indexed map.
 */
data class TwMemoryEntry(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val content: String,
    val category: String = "general",
    val importance: Int = 5, // 1–10 Likert scale (LoCoMo-compatible)
    val source: String = "chat",
    val tags: List<String> = emptyList(),
    // Temporal fields for LoCoMo reasoning
    val createdAt: Long = System.currentTimeMillis(), // epoch millis
    val lastAccessedAt: Long = System.currentTimeMillis(), // epoch millis
    val decayScore: Float = 1.0f, // 0.0–1.0 — degrades over time via computeDecayScore()
    val entities: List<String> = emptyList(), // extracted names/projects for multi-hop graph
    val accessCount: Int = 0,
    var supersededBy: String? = null, // ID of newer memory when superseded (conflict resolution)
    // ── Memory scope (Instinct 3-level: task|preference|user) ─────────
    val scope: String = MemoryScopes.PREFERENCE,
    val scopeId: String = "", // task/run id for task-scope entries
    // ── KIP provenance & purge ────────────────────────────────────────
    val provenance: com.twent.api.chat.brain.ledger.Provenance? = null,
    val payloadDigest: String? = null, // set after PURGE PAYLOAD — content then holds placeholder
    val supersededAt: Long? = null,
)
/**
 * Full brain memory state — serializable to MEMORY.md format.
 */
data class TwBrainMemory(
    val version: Int = 1,
    val personaId: String? = null, // Currently active persona ID
    val memories: MutableList<TwMemoryEntry> = mutableListOf(),
    val insights: TwBrainInsights = TwBrainInsights()
)

/**
 * Cross-session analytics — hermes-agent's /insights equivalent.
 */
data class TwBrainInsights(
    var totalSessions: Int = 0,
    var totalTokens: Long = 0,
    var totalToolCalls: Int = 0,
    val toolCallCounts: MutableMap<String, Int> = mutableMapOf(), // toolName -> count
    val providerUsage: MutableMap<String, Int> = mutableMapOf(), // provider -> count
    var lastSessionAt: Date? = null,
    val sessionDates: MutableList<Date> = mutableListOf(),
    var stalledCount: Int = 0, // times agent got stuck
    var successfulTasks: Int = 0
) {

    fun trackToolCall(toolName: String) {
        totalToolCalls++
        toolCallCounts[toolName] = (toolCallCounts[toolName] ?: 0) + 1
    }
}

// ─── MID-SESSION NOTES (ephemeral context) ────────────────────────────────────

/**
 * Ephemeral note injected for the current session only.
 * hermes-agent's /btw and /steer equivalent.
 * NOT persisted across sessions.
 */
data class TwMidSessionNote(
    val content: String,
    val type: NoteType,
    val createdAt: Date = Date()
)

enum class NoteType {
    /** Quick side question — hermes-agent's /btw */
    EPHEMERAL_BTW,
    /** Mid-flight steering directive — hermes-agent's /steer */
    STEER_DIRECTIVE,
    /** Model/mode toggle */
    MODE_TOGGLE,
    /** Queued next-turn instruction */
    QUEUED_TURN
}

// ─── SESSION BRANCH ───────────────────────────────────────────────────────────

/**
 * A branched session state — hermes-agent's /branch equivalent.
 * Stores a snapshot of the conversation + memory at a point in time.
 */
data class TwSessionBranch(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val conversationSnapshot: List<Pair<String, String>>, // role -> content
    val memorySnapshot: TwBrainMemory,
    val createdAt: Date = Date(),
    val parentBranchId: String? = null
)

// ─── MODE FLAGS ───────────────────────────────────────────────────────────────

/**
 * Runtime mode flags for the agent — hermes-agent's /yolo, /fast, /reasoning.
 */
data class TwAgentMode(
    val yoloMode: Boolean = false,        // Skip dangerous-command approvals
    val fastMode: Boolean = false,        // Use faster/cheaper model for grunt work
    val highEffortReasoning: Boolean = false // Use max reasoning effort
)

// ─── AUXILIARY MODEL ROUTING ────────────────────────────────────────────────

/**
 * Task types that can be routed to different models.
 * hermes-agent's auxiliary model routing equivalent.
 */
enum class TwAuxiliaryTaskType {
    /** Main conversation brain — reasoning, tool calls */
    MAIN_BRAIN,
    /** Context compression — summarizing old messages to fit context window */
    COMPRESSION,
    /** Session summarization — generating session titles and summaries */
    SUMMARIZATION,
    /** Vision — image analysis and understanding */
    VISION,
    /** Memory — extracting and storing structured memories from chat */
    MEMORY_EXTRACTION,
    /** Title generation — generating chat/session titles */
    TITLE_GENERATION
}

/**
 * Configuration for routing specific task types to different models.
 * hermes-agent: Opus 4.7 for main brain, Haiku 4.5 for compression, tiny model for titles.
 */
data class TwModelRouter(
    /** Provider name for main brain (e.g. "anthropic", "openai", "openrouter") */
    val mainProvider: String = "",
    /** Model ID for main brain (e.g. "claude-opus-4-7") */
    val mainModel: String = "",
    /** Provider for compression tasks (falls back to main if empty) */
    val compressionProvider: String = "",
    /** Model for compression tasks */
    val compressionModel: String = "",
    /** Provider for summarization */
    val summarizationProvider: String = "",
    /** Model for summarization */
    val summarizationModel: String = "",
    /** Provider for vision tasks */
    val visionProvider: String = "",
    /** Model for vision tasks */
    val visionModel: String = "",
    /** Provider for memory extraction */
    val memoryProvider: String = "",
    /** Model for memory extraction */
    val memoryModel: String = "",
    /** Provider for title generation */
    val titleProvider: String = "",
    /** Model for title generation */
    val titleModel: String = ""
) {
    /**
     * Get the effective provider for a task type.
     */
    fun getProvider(taskType: TwAuxiliaryTaskType): String = when (taskType) {
        TwAuxiliaryTaskType.MAIN_BRAIN -> mainProvider
        TwAuxiliaryTaskType.COMPRESSION -> compressionProvider.ifEmpty { mainProvider }
        TwAuxiliaryTaskType.SUMMARIZATION -> summarizationProvider.ifEmpty { mainProvider }
        TwAuxiliaryTaskType.VISION -> visionProvider.ifEmpty { mainProvider }
        TwAuxiliaryTaskType.MEMORY_EXTRACTION -> memoryProvider.ifEmpty { mainProvider }
        TwAuxiliaryTaskType.TITLE_GENERATION -> titleProvider.ifEmpty { mainProvider }
    }

    /**
     * Get the effective model for a task type.
     */
    fun getModel(taskType: TwAuxiliaryTaskType): String = when (taskType) {
        TwAuxiliaryTaskType.MAIN_BRAIN -> mainModel
        TwAuxiliaryTaskType.COMPRESSION -> compressionModel.ifEmpty { mainModel }
        TwAuxiliaryTaskType.SUMMARIZATION -> summarizationModel.ifEmpty { mainModel }
        TwAuxiliaryTaskType.VISION -> visionModel.ifEmpty { mainModel }
        TwAuxiliaryTaskType.MEMORY_EXTRACTION -> memoryModel.ifEmpty { mainModel }
        TwAuxiliaryTaskType.TITLE_GENERATION -> titleModel.ifEmpty { mainModel }
    }
}

// ─── USER PROFILE (USER.md equivalent) ───────────────────────────────────────

/**
 * What the agent knows about the user.
 * Persisted to USER.md and injected into system prompt.
 */
data class TwUserProfile(
    val name: String = "",
    val bio: String = "",
    val preferences: MutableMap<String, String> = mutableMapOf(), // key -> value
    val ongoingProjects: MutableList<String> = mutableListOf(),
    val toolsUserLikes: MutableList<String> = mutableListOf(),
    val communicationStyle: String = "friendly",
    val notes: String = "" // Free-form notes about the user
)

// ─── FOLLOW-UPS (proactive assistant tasks) ──────────────────────────────────

/**
 * A proactive follow-up the agent can surface later: dropped thread, reminder,
 * action to arrange, etc. Persisted in follow_up_data.json and evaluated by
 * TwProactiveEngine / ProactiveFollowUpWorker.
 */
enum class FollowUpStatus { OPEN, SNOOZED, DONE, CANCELLED }

data class TwFollowUp(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val description: String,
    val status: FollowUpStatus = FollowUpStatus.OPEN,
    val priority: Int = 5,
    val dueAt: Long? = null,
    val snoozedUntil: Long? = null,
    val source: String = "chat",
    val entities: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val lastNotifiedAt: Long? = null,
    val extra: Map<String, String> = emptyMap()
)

// ─── FILE SNAPSHOT (filesystem rollback) ─────────────────────────────────────

/**
 * Filesystem checkpoint for rollback — hermes-agent's /rollback equivalent.
 */
data class TwFileSnapshot(
    val id: String = UUID.randomUUID().toString(),
    val filePath: String,
    val content: String,
    val createdAt: Date = Date()
)

// ─── BRAIN STATE ─────────────────────────────────────────────────────────────

/**
 * The complete brain state for a single chat session.
 * This is the object that gets passed around the brain system.
 */
data class TwBrainState(
    val chatId: String,
    var memory: TwBrainMemory = TwBrainMemory(),
    var userProfile: TwUserProfile = TwUserProfile(),
    val midSessionNotes: MutableList<TwMidSessionNote> = mutableListOf(),
    var mode: TwAgentMode = TwAgentMode(),
    val activeBranches: MutableList<TwSessionBranch> = mutableListOf(),
    val fileSnapshots: MutableMap<String, TwFileSnapshot> = mutableMapOf(), // path -> snapshot
    val iterationBudget: Int = 20, // Max tool-call iterations per turn
    var currentIteration: Int = 0,
    val maxContextTokens: Int = 160_000, // Conservative for mobile
    val sessionStartedAt: Date = Date(),
    /** hermes-agent-style: skills loaded via /slash-command. Persists for the session. */
    val loadedSkills: MutableList<TwLoadedSkill> = mutableListOf(),
    /** Recent conversation history (role -> content pairs) for snapshot/branch capture.
     *  Populated by ChatViewModel each turn so brain tools can snapshot it. */
    var conversationHistory: List<Pair<String, String>> = emptyList(),
    /** Auxiliary model routing config — route different task types to different models. */
    val modelRouter: TwModelRouter = TwModelRouter()
) {
    /**
     * Inject memory-relevant context for the current prompt.
     * Returns formatted string to prepend to system prompt.
     */
    /**
     * FIX 2: hermes-agent-style bounded memory injection.
     * Hard cap: ~2,200 chars total for entire memory block.
     * Simple key-value format, no metadata overhead.
     * Sorted by importance; fills until cap reached.
     */
    fun buildMemoryInjection(userQuery: String): String {
        val sb = StringBuilder()
        val MEMORY_CAP = 2000

        // MEMORY.md section (~2,200 char limit in hermes-agent)
        // Scope-ordered: user identity first, then durable preferences, then live task state.
        // Superseded entries excluded — ghost inferences must not bleed through (Ashwin prediction b).
        if (memory.memories.isNotEmpty()) {
            sb.appendLine("\n[MEMORY scope=user>preference>task]")
            sb.appendLine("  CONFLICT RULE: if two entries disagree, the NEWEST (see age tag) is current — answer from it and offer tw_supersede on the older.")
            val nowMs = System.currentTimeMillis()
            for (entry in memory.memories
                .filter { it.supersededBy == null }
                .sortedWith(compareBy<TwMemoryEntry> { MemoryScopes.rank(it.scope) }
                    .thenByDescending { it.importance })
                .take(15)
            ) {
                val ageDays = ((nowMs - entry.createdAt) / 86_400_000L).coerceAtLeast(0L)
                val age = when {
                    ageDays < 1 -> "today"
                    ageDays == 1L -> "1d ago"
                    else -> "${ageDays}d ago"
                }
                val line = "  [${MemoryScopes.normalize(entry.scope)}|$age] ${entry.title}: ${entry.content}"
                if (sb.length + line.length > MEMORY_CAP) break
                sb.appendLine(line)
            }
        }

        // USER.md section (~1,375 char limit in hermes-agent)
        if (userProfile.name.isNotEmpty()) {
            val profileLines = buildString {
                appendLine("  user_name: ${userProfile.name}")
                if (userProfile.bio.isNotEmpty()) appendLine("  user_bio: ${userProfile.bio}")
                if (userProfile.communicationStyle.isNotEmpty()) {
                    appendLine("  user_style: ${userProfile.communicationStyle}")
                }
                if (userProfile.ongoingProjects.isNotEmpty()) {
                    appendLine("  user_projects: ${userProfile.ongoingProjects.joinToString(", ")}")
                }
                // Flatten preferences
                for ((k, v) in userProfile.preferences) {
                    appendLine("  user_pref_${k}: $v")
                }
            }
            if (sb.length + profileLines.length <= MEMORY_CAP) {
                sb.appendLine("\n[USER]")
                sb.append(profileLines)
            }
        }

        // Mid-session steer directives (only directive-type notes, kept minimal)
        if (midSessionNotes.isNotEmpty()) {
            val steerLines = buildString {
                for (note in midSessionNotes.filter { it.type == NoteType.STEER_DIRECTIVE }) {
                    val line = "  steer: ${note.content.take(150)}"
                    if (sb.length + length + line.length > MEMORY_CAP) break
                    appendLine(line)
                }
            }
            if (steerLines.isNotEmpty() && sb.length + steerLines.length <= MEMORY_CAP) {
                sb.appendLine("\n[STEER]")
                sb.append(steerLines)
            }
        }

        // Queued next-turn instructions (/queue)
        val queuedNotes = midSessionNotes.filter { it.type == NoteType.QUEUED_TURN }
        if (queuedNotes.isNotEmpty()) {
            val queueLines = buildString {
                for (note in queuedNotes) {
                    val line = "  next: ${note.content.take(200)}"
                    if (sb.length + length + line.length > MEMORY_CAP) break
                    appendLine(line)
                }
            }
            if (queueLines.isNotEmpty() && sb.length + queueLines.length <= MEMORY_CAP) {
                sb.appendLine("\n[QUEUE]")
                sb.append(queueLines)
            }
        }

        return sb.toString()
    }

    /**
     * Consume the first queued turn and return its content.
     * Call this at the start of each user-message send to pop queued instructions.
     */
    fun consumeQueuedTurn(): String? {
        val idx = midSessionNotes.indexOfFirst { it.type == NoteType.QUEUED_TURN }
        if (idx < 0) return null
        val turn = midSessionNotes.removeAt(idx)
        return turn.content.removePrefix("QUEUED: ")
    }

    /**
     * Create a branch of the current session.
     */
    fun createBranch(name: String, conversation: List<Pair<String, String>>): TwSessionBranch {
        val branch = TwSessionBranch(
            name = name,
            conversationSnapshot = conversation.toList(),
            memorySnapshot = memory.copy(memories = memory.memories.toMutableList()),
            parentBranchId = null
        )
        activeBranches.add(branch)
        return branch
    }

    /**
     * Access a memory entry and update its access metadata.
     */
    fun touchMemory(memoryId: String) {
        val entry = memory.memories.find { it.id == memoryId } ?: return
        val index = memory.memories.indexOf(entry)
        memory.memories[index] = entry.copy(
            lastAccessedAt = System.currentTimeMillis(),
            accessCount = entry.accessCount + 1
        )
    }

    /**
     * Track a tool call for insights.
     * Delegates to TwBrainInsights.trackToolCall().
     */
    fun trackToolCall(toolName: String) {
        memory.insights.trackToolCall(toolName)
    }

    /**
     * Decrement iteration budget. Returns false if exhausted.
     */
    fun consumeIteration(): Boolean {
        currentIteration++
        return currentIteration < iterationBudget
    }

    fun resetIteration() {
        currentIteration = 0
    }
}
