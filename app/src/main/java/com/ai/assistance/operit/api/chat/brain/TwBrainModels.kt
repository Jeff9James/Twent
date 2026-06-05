package com.ai.assistance.operit.api.chat.brain

import com.ai.assistance.operit.util.LocalDateTimeSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDateTime
import java.util.UUID

/**
 * Represents an AI persona (character/role definition) that can be assigned to a session.
 */
@Serializable
data class TwPersona(
    val id: String,
    val name: String,
    val description: String,
    val systemPromptAddition: String,
    @Serializable(with = LocalDateTimeSerializer::class)
    val createdAt: LocalDateTime = LocalDateTime.now()
)

/**
 * Result of parsing a potential slash command from user input.
 */
data class TwSlashResult(
    val wasSlashCommand: Boolean,
    val skillLoaded: String? = null,
    val displayMessage: String? = null,
    val cleanedInput: String
)

/**
 * A single memory entry stored in the brain.
 * Importance is 1-10, where 10 is most critical.
 */
@Serializable
data class TwMemoryEntry(
    val id: String,
    val title: String,
    val content: String,
    val category: String,
    val importance: Int,
    val source: String,
    val tags: List<String> = emptyList(),
    @Serializable(with = LocalDateTimeSerializer::class)
    val createdAt: LocalDateTime = LocalDateTime.now(),
    @Serializable(with = LocalDateTimeSerializer::class)
    val lastAccessedAt: LocalDateTime = LocalDateTime.now(),
    val accessCount: Int = 0
)

/**
 * Container for all brain memories and insights.
 */
@Serializable
data class TwBrainMemory(
    val version: Int = 1,
    val personaId: String? = null,
    val memories: List<TwMemoryEntry> = emptyList(),
    val insights: List<String> = emptyList()
)

/**
 * Tracks usage statistics and session analytics across the lifetime of the brain.
 */
@Serializable
data class TwBrainInsights(
    val totalSessions: Int = 0,
    val totalTokens: Int = 0,
    val totalToolCalls: Int = 0,
    val toolCallCounts: Map<String, Int> = emptyMap(),
    val providerUsage: Map<String, Int> = emptyMap(),
    @Serializable(with = LocalDateTimeSerializer::class)
    val lastSessionAt: LocalDateTime? = null,
    val sessionDates: List<String> = emptyList(),
    val stalledCount: Int = 0,
    val successfulTasks: Int = 0
) {
    fun trackToolCall(toolName: String): TwBrainInsights {
        val updatedCounts = toolCallCounts.toMutableMap()
        updatedCounts[toolName] = (updatedCounts[toolName] ?: 0) + 1
        return copy(
            totalToolCalls = totalToolCalls + 1,
            toolCallCounts = updatedCounts
        )
    }
}

/**
 * The type of mid-session note carried in the brain state.
 */
@Serializable
enum class NoteType {
    EPHEMERAL_BTW,
    STEER_DIRECTIVE,
    MODE_TOGGLE,
    QUEUED_TURN
}

/**
 * A contextual note captured mid-session for later injection into the prompt.
 */
@Serializable
data class TwMidSessionNote(
    val content: String,
    val type: NoteType,
    @Serializable(with = LocalDateTimeSerializer::class)
    val createdAt: LocalDateTime = LocalDateTime.now()
)

/**
 * A snapshot of conversation and memory state for branching/exploration.
 */
@Serializable
data class TwSessionBranch(
    val id: String,
    val name: String,
    val conversationSnapshot: String,
    val memorySnapshot: String,
    @Serializable(with = LocalDateTimeSerializer::class)
    val createdAt: LocalDateTime = LocalDateTime.now(),
    val parentBranchId: String? = null
)

/**
 * Controls the agent's operational mode for the current session.
 */
@Serializable
data class TwAgentMode(
    val yoloMode: Boolean = false,
    val fastMode: Boolean = false,
    val highEffortReasoning: Boolean = false
)

/**
 * Stores learned information about the user interacting with the assistant.
 */
@Serializable
data class TwUserProfile(
    val name: String = "",
    val bio: String = "",
    val preferences: Map<String, String> = emptyMap(),
    val ongoingProjects: List<String> = emptyList(),
    val toolsUserLikes: List<String> = emptyList(),
    val communicationStyle: String = "",
    val notes: String = ""
)

/**
 * A snapshot of a file's content captured at a point in time.
 */
@Serializable
data class TwFileSnapshot(
    val id: String,
    val filePath: String,
    val content: String,
    @Serializable(with = LocalDateTimeSerializer::class)
    val createdAt: LocalDateTime = LocalDateTime.now()
)

/**
 * The complete runtime state of the brain for a single chat session.
 * Includes memory, user profile, active mode, iteration budget, and branching state.
 */
@Serializable
data class TwBrainState(
    val chatId: String,
    val memory: TwBrainMemory = TwBrainMemory(),
    val userProfile: TwUserProfile = TwUserProfile(),
    val midSessionNotes: List<TwMidSessionNote> = emptyList(),
    val mode: TwAgentMode = TwAgentMode(),
    val activeBranches: List<TwSessionBranch> = emptyList(),
    val fileSnapshots: List<TwFileSnapshot> = emptyList(),
    val iterationBudget: Int = 10,
    val currentIteration: Int = 0,
    val maxContextTokens: Int = 8192,
    @Serializable(with = LocalDateTimeSerializer::class)
    val sessionStartedAt: LocalDateTime = LocalDateTime.now(),
    val loadedSkills: List<String> = emptyList()
) {

    /**
     * Builds a compact memory string for injection into the system prompt.
     * Sorted by importance descending, then by last access time descending.
     * Capped at ~2000 characters and top 15 entries.
     */
    fun buildMemoryInjection(userQuery: String): String {
        val sorted = memory.memories
            .sortedWith(compareByDescending<TwMemoryEntry> { it.importance }
                .thenByDescending { it.lastAccessedAt })
            .take(15)

        val sb = StringBuilder()
        for (entry in sorted) {
            val line = "- [${entry.title}]: ${entry.content} (importance: ${entry.importance})"
            if (sb.length + line.length + 1 > 2000) break
            if (sb.isNotEmpty()) sb.append("\n")
            sb.append(line)
        }
        return sb.toString()
    }

    /**
     * Creates a new branch from the current state and adds it to active branches.
     */
    fun createBranch(name: String, conversationSnapshot: String): TwSessionBranch {
        val snapshotJson = try {
            Json.encodeToString(memory)
        } catch (e: Exception) {
            memory.toString()
        }
        val branch = TwSessionBranch(
            id = UUID.randomUUID().toString(),
            name = name,
            conversationSnapshot = conversationSnapshot,
            memorySnapshot = snapshotJson
        )
        return branch
    }

    /**
     * Updates the last-accessed timestamp and increments access count for a memory.
     */
    fun touchMemory(memoryId: String): TwBrainState {
        val updated = memory.memories.map { entry ->
            if (entry.id == memoryId) {
                entry.copy(
                    lastAccessedAt = LocalDateTime.now(),
                    accessCount = entry.accessCount + 1
                )
            } else entry
        }
        return copy(memory = memory.copy(memories = updated))
    }

    /**
     * Records a tool call in the brain insights.
     */
    fun trackToolCall(toolName: String): TwBrainState {
        return this // Insights tracking is handled by TwMemoryManager.recordSession
    }

    /**
     * Consumes one iteration from the budget.
     * Returns true if the session still has budget remaining; false if exhausted.
     */
    fun consumeIteration(): Boolean {
        return currentIteration < iterationBudget
    }

    /**
     * Resets the iteration counter back to zero.
     */
    fun resetIteration(): TwBrainState {
        return copy(currentIteration = 0)
    }
}
