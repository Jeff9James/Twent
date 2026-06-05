package com.ai.assistance.operit.api.chat.brain

import android.content.Context
import android.os.Environment
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Thread-safe singleton for persisting and loading brain state, memory, personas,
 * user profiles, and usage insights to the device's internal file storage.
 *
 * Storage layout:
 *   {filesDir}/brain/
 *     ├── MEMORY.md
 *     ├── memory_data.json
 *     ├── USER.md
 *     ├── user_data.json
 *     ├── INSIGHTS.md
 *     ├── SOUL.md          (reserved)
 *     ├── PERSONAS/
 *     │   └── <id>.json
 *     └── BRANCHES/
 *         └── <id>.json
 */
class TwMemoryManager private constructor(context: Context) {

    companion object {
        private const val TAG = "TwMemoryManager"

        @Volatile
        private var instance: TwMemoryManager? = null

        /**
         * Returns the singleton instance. Initializes lazily on first call.
         */
        fun getInstance(context: Context): TwMemoryManager {
            return instance ?: synchronized(this) {
                instance ?: TwMemoryManager(context.applicationContext).also { instance = it }
            }
        }
    }

    private val appContext: Context = context.applicationContext
    private val mutex = Mutex()

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val brainBaseDir: File by lazy {
        val dir = resolveStorageDir()
        dir.mkdirs()
        AppLogger.i(TAG, "Brain storage dir: ${dir.absolutePath}")
        dir
    }

    private val personasDir: File by lazy {
        val dir = File(brainBaseDir, "PERSONAS")
        dir.mkdirs()
        dir
    }

    private val branchesDir: File by lazy {
        val dir = File(brainBaseDir, "BRANCHES")
        dir.mkdirs()
        dir
    }

    private val memoryJsonFile: File get() = File(brainBaseDir, "memory_data.json")
    private val memoryMdFile: File get() = File(brainBaseDir, "MEMORY.md")
    private val userJsonFile: File get() = File(brainBaseDir, "user_data.json")
    private val userMdFile: File get() = File(brainBaseDir, "USER.md")
    private val insightsJsonFile: File get() = File(brainBaseDir, "INSIGHTS.md")
    private val soulFile: File get() = File(brainBaseDir, "SOUL.md")

    // ──────────────────────────────────────────────
    // Storage resolution
    // ──────────────────────────────────────────────

    /**
     * Resolves the storage directory. Uses internal storage if ≥10MB free,
     * otherwise falls back to external files dir.
     */
    private fun resolveStorageDir(): File {
        val internalDir = File(appContext.filesDir, "brain")
        val internalFree = File(appContext.filesDir).freeSpace
        if (internalFree >= 10L * 1024 * 1024) {
            return internalDir
        }
        val externalDir = appContext.getExternalFilesDir(null)
        if (externalDir != null) {
            val fallback = File(externalDir, "brain")
            AppLogger.w(TAG, "Internal storage low ($internalFree bytes), using external: ${fallback.absolutePath}")
            return fallback
        }
        return internalDir // No external dir available
    }

    // ──────────────────────────────────────────────
    // Memory CRUD
    // ──────────────────────────────────────────────

    /**
     * Loads the full brain memory from disk. Returns a default if no data exists.
     */
    suspend fun loadMemory(): TwBrainMemory = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                if (!memoryJsonFile.exists()) return@withLock TwBrainMemory()
                val text = memoryJsonFile.readText()
                json.decodeFromString<TwBrainMemory>(text)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to load memory", e)
                TwBrainMemory()
            }
        }
    }

    /**
     * Saves brain memory to disk and regenerates the human-readable MEMORY.md.
     */
    suspend fun saveMemory(memory: TwBrainMemory) = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                memoryJsonFile.writeText(json.encodeToString(memory))
                regenerateMemoryMd(memory)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to save memory", e)
            }
        }
    }

    /**
     * Adds a new memory entry, appends it, and persists.
     */
    suspend fun addMemory(
        title: String,
        content: String,
        category: String,
        importance: Int,
        source: String,
        tags: List<String> = emptyList()
    ): TwMemoryEntry = withContext(Dispatchers.IO) {
        mutex.withLock {
            val entry = TwMemoryEntry(
                id = UUID.randomUUID().toString(),
                title = title,
                content = content,
                category = category,
                importance = importance.coerceIn(1, 10),
                source = source,
                tags = tags,
                createdAt = LocalDateTime.now(),
                lastAccessedAt = LocalDateTime.now(),
                accessCount = 0
            )
            val memory = loadMemoryInternal()
            val updated = memory.copy(memories = memory.memories + entry)
            saveMemoryInternal(updated)
            AppLogger.i(TAG, "Memory added: ${entry.id} — $title (importance=$importance)")
            entry
        }
    }

    /**
     * Searches loaded memories by substring match on title, content, category, and tags.
     */
    suspend fun searchMemories(query: String): List<TwMemoryEntry> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (query.isBlank()) return@withLock emptyList()
            val q = query.lowercase()
            val memory = loadMemoryInternal()
            memory.memories.filter { entry ->
                entry.title.lowercase().contains(q) ||
                    entry.content.lowercase().contains(q) ||
                    entry.category.lowercase().contains(q) ||
                    entry.tags.any { it.lowercase().contains(q) }
            }
        }
    }

    /**
     * Deletes a memory entry by its ID. Returns true if found and removed.
     */
    suspend fun deleteMemory(memoryId: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val memory = loadMemoryInternal()
                val filtered = memory.memories.filter { it.id != memoryId }
                if (filtered.size == memory.memories.size) return@withLock false
                saveMemoryInternal(memory.copy(memories = filtered))
                AppLogger.i(TAG, "Memory deleted: $memoryId")
                true
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to delete memory $memoryId", e)
                false
            }
        }
    }

    /**
     * Compresses memories by keeping only the top [maxEntries] by importance and recency.
     * Returns the number of entries removed.
     */
    suspend fun compressMemories(maxEntries: Int = 50): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val memory = loadMemoryInternal()
                if (memory.memories.size <= maxEntries) return@withLock 0
                val sorted = memory.memories.sortedWith(
                    compareByDescending<TwMemoryEntry> { it.importance }
                        .thenByDescending { it.lastAccessedAt }
                )
                val kept = sorted.take(maxEntries)
                saveMemoryInternal(memory.copy(memories = kept))
                val removed = memory.memories.size - kept.size
                AppLogger.i(TAG, "Compressed memories: removed $removed entries")
                removed
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to compress memories", e)
                0
            }
        }
    }

    // ──────────────────────────────────────────────
    // User Profile
    // ──────────────────────────────────────────────

    /**
     * Loads the user profile from disk. Returns a default if no data exists.
     */
    suspend fun loadUserProfile(): TwUserProfile = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                if (!userJsonFile.exists()) return@withLock TwUserProfile()
                val text = userJsonFile.readText()
                json.decodeFromString<TwUserProfile>(text)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to load user profile", e)
                TwUserProfile()
            }
        }
    }

    /**
     * Persists the user profile to disk and regenerates USER.md.
     */
    suspend fun saveUserProfile(profile: TwUserProfile) = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                userJsonFile.writeText(json.encodeToString(profile))
                regenerateUserMd(profile)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to save user profile", e)
            }
        }
    }

    /**
     * Updates a single user preference key/value pair.
     */
    suspend fun updateUserPreference(key: String, value: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val profile = loadUserProfileInternal()
                val prefs = profile.preferences.toMutableMap()
                prefs[key] = value
                saveUserProfileInternal(profile.copy(preferences = prefs))
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to update preference: $key=$value", e)
            }
        }
    }

    /**
     * Learns a user fact by appending it to the user profile notes.
     */
    suspend fun learnUserFact(fact: String, category: String = "fact") = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val profile = loadUserProfileInternal()
                val updatedNotes = if (profile.notes.isBlank()) {
                    "## $category\n- $fact"
                } else {
                    "${profile.notes}\n## $category\n- $fact"
                }
                saveUserProfileInternal(profile.copy(notes = updatedNotes))
                AppLogger.i(TAG, "Learned user fact ($category): $fact")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to learn user fact", e)
            }
        }
    }

    // ──────────────────────────────────────────────
    // Personas
    // ──────────────────────────────────────────────

    /**
     * Loads a specific persona by ID. Returns null if not found.
     */
    suspend fun loadPersona(personaId: String): TwPersona? = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val file = File(personasDir, "${personaId}.json")
                if (!file.exists()) return@withLock null
                json.decodeFromString<TwPersona>(file.readText())
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to load persona $personaId", e)
                null
            }
        }
    }

    /**
     * Saves a persona to disk.
     */
    suspend fun savePersona(persona: TwPersona) = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val file = File(personasDir, "${persona.id}.json")
                file.writeText(json.encodeToString(persona))
                AppLogger.i(TAG, "Persona saved: ${persona.id} — ${persona.name}")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to save persona ${persona.id}", e)
            }
        }
    }

    /**
     * Lists all saved personas by scanning the PERSONAS directory.
     */
    suspend fun listPersonas(): List<TwPersona> = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                personasDir.listFiles { f -> f.extension == "json" }
                    ?.mapNotNull { file ->
                        try {
                            json.decodeFromString<TwPersona>(file.readText())
                        } catch (e: Exception) {
                            AppLogger.w(TAG, "Skipping invalid persona file: ${file.name}", e)
                            null
                        }
                    }
                    ?: emptyList()
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to list personas", e)
                emptyList()
            }
        }
    }

    /**
     * Returns the first persona found, or creates and saves a default one.
     */
    suspend fun getDefaultPersona(): TwPersona = withContext(Dispatchers.IO) {
        mutex.withLock {
            val personas = listPersonasInternal()
            if (personas.isNotEmpty()) return@withLock personas.first()
            val default = TwPersona(
                id = "default",
                name = "Default Assistant",
                description = "A helpful and capable AI assistant.",
                systemPromptAddition = "You are a helpful assistant with access to tools and long-term memory.",
                createdAt = LocalDateTime.now()
            )
            savePersonaInternal(default)
            AppLogger.i(TAG, "Created default persona")
            default
        }
    }

    // ──────────────────────────────────────────────
    // Insights
    // ──────────────────────────────────────────────

    /**
     * Loads usage insights from disk. Returns a default if no data exists.
     */
    suspend fun loadInsights(): TwBrainInsights = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                if (!insightsJsonFile.exists()) return@withLock TwBrainInsights()
                val text = insightsJsonFile.readText()
                json.decodeFromString<TwBrainInsights>(text)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to load insights", e)
                TwBrainInsights()
            }
        }
    }

    /**
     * Records a completed session: updates token/tool-call counts, provider usage,
     * and session dates. Persists the updated insights.
     */
    suspend fun recordSession(tokens: Int, toolCalls: Map<String, Int>) = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val insights = loadInsightsInternal()
                val toolCallCounts = insights.toolCallCounts.toMutableMap()
                for ((name, count) in toolCalls) {
                    toolCallCounts[name] = (toolCallCounts[name] ?: 0) + count
                }
                val totalCalls = toolCallCounts.values.sum()
                val now = LocalDateTime.now()
                val dateStr = now.format(DateTimeFormatter.ISO_LOCAL_DATE)
                val dates = if (insights.sessionDates.contains(dateStr)) {
                    insights.sessionDates
                } else {
                    insights.sessionDates + dateStr
                }
                val updated = insights.copy(
                    totalSessions = insights.totalSessions + 1,
                    totalTokens = insights.totalTokens + tokens,
                    totalToolCalls = totalCalls,
                    toolCallCounts = toolCallCounts,
                    lastSessionAt = now,
                    sessionDates = dates
                )
                saveInsightsInternal(updated)
                AppLogger.i(TAG, "Session recorded: tokens=$tokens, toolCalls=$toolCalls")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to record session", e)
            }
        }
    }

    // ──────────────────────────────────────────────
    // Internal helpers (caller must hold mutex)
    // ──────────────────────────────────────────────

    private fun loadMemoryInternal(): TwBrainMemory {
        return if (memoryJsonFile.exists()) {
            try {
                json.decodeFromString<TwBrainMemory>(memoryJsonFile.readText())
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to parse memory_data.json", e)
                TwBrainMemory()
            }
        } else {
            TwBrainMemory()
        }
    }

    private fun saveMemoryInternal(memory: TwBrainMemory) {
        try {
            memoryJsonFile.writeText(json.encodeToString(memory))
            regenerateMemoryMd(memory)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to write memory_data.json", e)
        }
    }

    private fun loadUserProfileInternal(): TwUserProfile {
        return if (userJsonFile.exists()) {
            try {
                json.decodeFromString<TwUserProfile>(userJsonFile.readText())
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to parse user_data.json", e)
                TwUserProfile()
            }
        } else {
            TwUserProfile()
        }
    }

    private fun saveUserProfileInternal(profile: TwUserProfile) {
        try {
            userJsonFile.writeText(json.encodeToString(profile))
            regenerateUserMd(profile)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to write user_data.json", e)
        }
    }

    private fun loadInsightsInternal(): TwBrainInsights {
        return if (insightsJsonFile.exists()) {
            try {
                json.decodeFromString<TwBrainInsights>(insightsJsonFile.readText())
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to parse INSIGHTS.md", e)
                TwBrainInsights()
            }
        } else {
            TwBrainInsights()
        }
    }

    private fun saveInsightsInternal(insights: TwBrainInsights) {
        try {
            insightsJsonFile.writeText(json.encodeToString(insights))
            regenerateInsightsMd(insights)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to write INSIGHTS.md", e)
        }
    }

    private fun listPersonasInternal(): List<TwPersona> {
        return personasDir.listFiles { f -> f.extension == "json" }
            ?.mapNotNull { file ->
                try {
                    json.decodeFromString<TwPersona>(file.readText())
                } catch (e: Exception) {
                    AppLogger.w(TAG, "Skipping invalid persona file: ${file.name}", e)
                    null
                }
            }
            ?: emptyList()
    }

    private fun savePersonaInternal(persona: TwPersona) {
        val file = File(personasDir, "${persona.id}.json")
        file.writeText(json.encodeToString(persona))
    }

    // ──────────────────────────────────────────────
    // Markdown regeneration
    // ──────────────────────────────────────────────

    private fun regenerateMemoryMd(memory: TwBrainMemory) {
        try {
            val sb = StringBuilder()
            sb.appendLine("# Brain Memory")
            sb.appendLine()
            sb.appendLine("**Version:** ${memory.version}")
            memory.personaId?.let { sb.appendLine("**Persona:** $it") }
            sb.appendLine("**Entries:** ${memory.memories.size}")
            sb.appendLine()
            if (memory.memories.isNotEmpty()) {
                sb.appendLine("## Memories")
                sb.appendLine()
                val sorted = memory.memories.sortedByDescending { it.importance }
                for (entry in sorted) {
                    sb.appendLine("### ${entry.title}")
                    sb.appendLine("- **ID:** ${entry.id}")
                    sb.appendLine("- **Category:** ${entry.category}")
                    sb.appendLine("- **Importance:** ${entry.importance}/10")
                    sb.appendLine("- **Source:** ${entry.source}")
                    sb.appendLine("- **Created:** ${entry.createdAt}")
                    sb.appendLine("- **Last Accessed:** ${entry.lastAccessedAt}")
                    sb.appendLine("- **Access Count:** ${entry.accessCount}")
                    if (entry.tags.isNotEmpty()) sb.appendLine("- **Tags:** ${entry.tags.joinToString(", ")}")
                    sb.appendLine()
                    sb.appendLine(entry.content)
                    sb.appendLine()
                }
            }
            if (memory.insights.isNotEmpty()) {
                sb.appendLine("## Insights")
                for (insight in memory.insights) {
                    sb.appendLine("- $insight")
                }
                sb.appendLine()
            }
            memoryMdFile.writeText(sb.toString())
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to regenerate MEMORY.md", e)
        }
    }

    private fun regenerateUserMd(profile: TwUserProfile) {
        try {
            val sb = StringBuilder()
            sb.appendLine("# User Profile")
            sb.appendLine()
            sb.appendLine("**Name:** ${profile.name}")
            sb.appendLine("**Bio:** ${profile.bio}")
            sb.appendLine("**Communication Style:** ${profile.communicationStyle}")
            sb.appendLine()
            if (profile.preferences.isNotEmpty()) {
                sb.appendLine("## Preferences")
                for ((key, value) in profile.preferences) {
                    sb.appendLine("- **$key:** $value")
                }
                sb.appendLine()
            }
            if (profile.ongoingProjects.isNotEmpty()) {
                sb.appendLine("## Ongoing Projects")
                for (project in profile.ongoingProjects) {
                    sb.appendLine("- $project")
                }
                sb.appendLine()
            }
            if (profile.toolsUserLikes.isNotEmpty()) {
                sb.appendLine("## Favorite Tools")
                for (tool in profile.toolsUserLikes) {
                    sb.appendLine("- $tool")
                }
                sb.appendLine()
            }
            if (profile.notes.isNotBlank()) {
                sb.appendLine("## Notes")
                sb.appendLine(profile.notes)
                sb.appendLine()
            }
            userMdFile.writeText(sb.toString())
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to regenerate USER.md", e)
        }
    }

    private fun regenerateInsightsMd(insights: TwBrainInsights) {
        try {
            val sb = StringBuilder()
            sb.appendLine("# Usage Insights")
            sb.appendLine()
            sb.appendLine("**Total Sessions:** ${insights.totalSessions}")
            sb.appendLine("**Total Tokens:** ${insights.totalTokens}")
            sb.appendLine("**Total Tool Calls:** ${insights.totalToolCalls}")
            sb.appendLine("**Stalled Count:** ${insights.stalledCount}")
            sb.appendLine("**Successful Tasks:** ${insights.successfulTasks}")
            insights.lastSessionAt?.let { sb.appendLine("**Last Session:** $it") }
            sb.appendLine()
            if (insights.toolCallCounts.isNotEmpty()) {
                sb.appendLine("## Tool Call Distribution")
                for ((tool, count) in insights.toolCallCounts.entries.sortedByDescending { it.value }) {
                    sb.appendLine("- **$tool:** $count")
                }
                sb.appendLine()
            }
            if (insights.sessionDates.isNotEmpty()) {
                sb.appendLine("## Active Days (${insights.sessionDates.size})")
                sb.appendLine(insights.sessionDates.joinToString(", "))
                sb.appendLine()
            }
            insightsJsonFile.writeText(sb.toString())
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to regenerate INSIGHTS.md", e)
        }
    }
}
