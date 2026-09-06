package com.twent.api.chat.brain

import android.content.Context
import android.os.Environment
import com.twent.util.AppLogger
import com.twent.util.LocaleUtils
import com.twent.data.model.Memory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Twent Brain Memory Manager.
 * Implements hermes-agent's MEMORY.md and USER.md persistence system.
 *
 * File structure:
 *   {app_data}/brain/
 *     MEMORY.md       — human-readable + JSON-backed memory entries
 *     USER.md         — user profile data
 *     PERSONAS/       — available personas (SOUL.md equivalents)
 *     BRANCHES/       — session branches
 *     INSIGHTS.md     — cross-session analytics
 *     SOUL.md         — active persona (default)
 *
 * Storage location: app internal files dir (Context.getFilesDir())
 * or external if internal is too small.
 */
@Serializable
data class TwPersonaFile(
    val id: String,
    val name: String,
    val description: String,
    val systemPromptAddition: String,
    val createdAt: String
)

class TwMemoryManager(private val context: Context) {

    companion object {
        private const val TAG = "TwMemoryManager"
        private const val BRAIN_DIR = "brain"
        private const val MEMORY_FILE = "MEMORY.md"
        private const val USER_FILE = "USER.md"
        private const val INSIGHTS_FILE = "INSIGHTS.md"
        private const val SOUL_FILE = "SOUL.md"
        private const val MEMORY_JSON_FILE = "memory_data.json"
        private const val USER_JSON_FILE = "user_data.json"
        private const val PERSONAS_DIR = "PERSONAS"
        private const val BRANCHES_DIR = "BRANCHES"
        const val ADMISSION_THRESHOLD = 0.4f

        @Volatile private var INSTANCE: TwMemoryManager? = null

        fun getInstance(context: Context): TwMemoryManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TwMemoryManager(context.applicationContext).also { INSTANCE = it }
            }
        }

        internal val json = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    }

    private val brainDir: File by lazy {
        val internal = File(context.filesDir, BRAIN_DIR)
        if (internal.freeSpace > 10_000_000) {
            internal
        } else {
            // Fallback to external storage
            val external = File(context.getExternalFilesDir(null), BRAIN_DIR)
            external
        }
    }

    private val memoryFile: File get() = File(brainDir, MEMORY_FILE)
    private val memoryJsonFile: File get() = File(brainDir, MEMORY_JSON_FILE)
    private val userFile: File get() = File(brainDir, USER_FILE)
    private val userJsonFile: File get() = File(brainDir, USER_JSON_FILE)
    private val insightsFile: File get() = File(brainDir, INSIGHTS_FILE)
    private val soulFile: File get() = File(brainDir, SOUL_FILE)
    private val personasDir: File get() = File(brainDir, PERSONAS_DIR)
    private val branchesDir: File get() = File(brainDir, BRANCHES_DIR)

    private val mutex = Mutex()

    // ─── INIT ────────────────────────────────────────────────────────────────

    init {
        ensureDirectories()
    }

    private fun ensureDirectories() {
        listOf(brainDir, personasDir, branchesDir).forEach { dir ->
            if (!dir.exists()) {
                dir.mkdirs()
            }
        }
    }

    // ─── MEMORY.MD (read/write) ─────────────────────────────────────────────

    /**
     * Load brain memory from disk.
     */
    suspend fun loadMemory(): TwBrainMemory = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                if (memoryJsonFile.exists()) {
                    val content = memoryJsonFile.readText()
                    val data = json.decodeFromString<TwBrainMemoryData>(content)
                    val memory = data.toBrainMemory()
                    AppLogger.d(TAG, "Loaded ${memory.memories.size} memory entries from disk")
                    return@withContext memory
                }

                // Legacy: try MEMORY.md
                if (memoryFile.exists()) {
                    val entries = parseLegacyMemoryFile(memoryFile)
                    if (entries.isNotEmpty()) {
                        AppLogger.d(TAG, "Migrated ${entries.size} entries from legacy MEMORY.md")
                        // Migrate to JSON
                        saveMemoryJson(TwBrainMemoryData.fromBrainMemory(TwBrainMemory(memories = entries.toMutableList())))
                        return@withContext TwBrainMemory(memories = entries.toMutableList())
                    }
                }

                TwBrainMemory()
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to load memory", e)
                TwBrainMemory()
            }
        }
    }

    /**
     * Save brain memory to disk.
     */
    suspend fun saveMemory(memory: TwBrainMemory) = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                // Save JSON (primary)
                saveMemoryJson(TwBrainMemoryData.fromBrainMemory(memory))

                // Also update human-readable MEMORY.md
                val md = buildString {
                    appendLine("# Twent Brain Memory")
                    appendLine()
                    appendLine("Last updated: ${dateFormat.format(Date())}")
                    appendLine()

                    if (memory.personaId != null) {
                        appendLine("## Active Persona: ${memory.personaId}")
                        appendLine()
                    }

                    if (memory.memories.isNotEmpty()) {
                        appendLine("## Memories")
                        appendLine()
                        for (entry in memory.memories.sortedByDescending { it.createdAt }) {
                            appendLine("### ${entry.title}")
                            appendLine("Category: ${entry.category} | Importance: ${entry.importance} | Source: ${entry.source}")
                            appendLine("Tags: ${entry.tags.joinToString(", ")}")
                            appendLine("Created: ${dateFormat.format(Date(entry.createdAt))} | Accessed: ${dateFormat.format(Date(entry.lastAccessedAt))} (${entry.accessCount}x)")
                            appendLine()
                            appendLine(entry.content)
                            appendLine()
                            appendLine("---")
                            appendLine()
                        }
                    }

                    if (memory.insights.totalSessions > 0) {
                        appendLine("## Insights")
                        appendLine()
                        appendLine("- Sessions: ${memory.insights.totalSessions}")
                        appendLine("- Total tool calls: ${memory.insights.totalToolCalls}")
                        appendLine("- Top tools: ${memory.insights.toolCallCounts.entries.sortedByDescending { it.value }.take(5).joinToString { "${it.key}(${it.value})" }}")
                    }
                }
                memoryFile.writeText(md)
                AppLogger.d(TAG, "Saved ${memory.memories.size} memory entries")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to save memory", e)
            }
        }
    }

    /**
     * Add a new memory entry with entity extraction, conflict resolution, and decay initialization.
     */
    suspend fun addMemory(
        title: String,
        content: String,
        category: String = "general",
        importance: Int = 5,
        source: String = "chat",
        tags: List<String> = emptyList(),
        entities: List<String> = emptyList(),
        scope: String = MemoryScopes.PREFERENCE,
        scopeId: String = ""
    ): TwMemoryEntry {
        val memory = loadMemory()

        // ── Conflict Resolution ────────────────────────────────────────
        // If this memory strongly overlaps with an existing one, supersede it.
        // The new entry's id is minted first so supersededBy links to a real entry.
        val entryId = UUID.randomUUID().toString()
        val resolvedSupersede = resolveConflict(title, content, category, memory.memories, entryId)

        val entry = TwMemoryEntry(
            id = entryId,
            title = title,
            content = content,
            category = category,
            importance = importance,
            source = source,
            tags = tags,
            scope = MemoryScopes.normalize(scope),
            scopeId = scopeId,
            createdAt = System.currentTimeMillis(),
            lastAccessedAt = System.currentTimeMillis(),
            decayScore = 1.0f,
            supersededBy = resolvedSupersede,
            entities = entities.ifEmpty { extractEntities(title, content) }
        )
        memory.memories.add(entry)
        saveMemory(memory)
        AppLogger.d(TAG, "Added memory: $title")
        return entry
    }

    /**
     * Simple conflict detection via keyword overlap.
     * If a new memory has >60% word overlap with an existing one, mark the old as superseded.
     * Returns the new memory's ID so the old one points to it, or null if no conflict.
     */
    private fun resolveConflict(title: String, content: String, category: String, existing: MutableList<TwMemoryEntry>, newId: String): String? {
        val newWords = (title.lowercase().split("\\W+".toRegex()) + content.lowercase().split("\\W+".toRegex()))
            .filter { it.length > 3 }
            .toSet()
        if (newWords.isEmpty()) return null

        for (entry in existing) {
            if (entry.supersededBy != null) continue // already superseded
            val existingWords = (entry.title.lowercase().split("\\W+".toRegex()) +
                    entry.content.lowercase().split("\\W+".toRegex()))
                .filter { it.length > 3 }
                .toSet()
            if (existingWords.isEmpty()) continue
            val overlap = (newWords intersect existingWords).size.toFloat()
            val maxSize = maxOf(newWords.size, existingWords.size)
            if (maxSize > 0 && overlap / maxSize > 0.6f) {
                entry.supersededBy = newId
            }
        }
        // Revision backstop: explicit revision markers ("actually", "now I", "change to",
        // "correction", "instead") + same category + a single active candidate in that
        // category → the user is revising it, even with zero word overlap
        // ("I'm vegetarian" → "Actually I eat fish now").
        val combined = "$title $content".lowercase()
        val revised = listOf("actually", "correction", "change to", "instead", "now i ", "now i'm ").any { combined.contains(it) }
        if (revised) {
            val candidates = existing.filter { it.supersededBy == null && it.category == category }
            if (candidates.size == 1) {
                candidates.first().supersededBy = newId
            }
        }
        return null // the new entry itself is never superseded
    }

    /**
     * Naive entity extraction: grab capitalized multi-word phrases and known project names.
     */
    private fun extractEntities(title: String, content: String): List<String> {
        val text = "$title $content"
        // Match capitalized multi-word phrases (2–3 words)
        val pattern = "\\b[A-Z][a-z]+(?: [A-Z][a-z]+){1,2}\\b".toRegex()
        val matches = pattern.findAll(text).map { it.value }.toList()
        // Also look for @mentions
        val mentions = "@\\w+".toRegex().findAll(text).map { it.value.removePrefix("@") }.toList()
        return (matches + mentions).distinct().take(10)
    }

    /**
     * BM25-based memory search with multi-hop entity graph traversal.
     *
     * 1. Tokenizes the query and scores every non-superseded memory via BM25.
     * 2. Multiplies BM25 score by decayScore for temporal relevance.
     * 3. If a top result has entities, does a 1-hop graph walk: pulls in other
     *    memories that share those entities.
     * 4. Returns up to [topK] results, ranked.
     */
    suspend fun searchMemories(query: String, topK: Int = 5): List<TwMemoryEntry> {
        val memory = loadMemory()
        val active = memory.memories.filter { it.supersededBy == null }

        // ── BM25 scoring ────────────────────────────────────────────
        val scorer = BM25Scorer(active)
        val scored = scorer.score(query) // list of (entry, score) sorted descending

        val topEntries = scored.take(topK).map { it.first }

        // ── 1-hop multi-hop graph traversal ──────────────────────────
        // Collect all entities mentioned in the top-K results
        val topEntities = topEntries.flatMap { it.entities }.distinct()
        if (topEntities.isNotEmpty()) {
            // Find other active memories sharing those entities, not already in results
            val topIds = topEntries.map { it.id }.toSet()
            val related = active.filter { mem ->
                mem.id !in topIds && mem.entities.any { it in topEntities }
            }
            // Score related memories by entity overlap count (descending)
            val entityScored = related.map { mem ->
                val overlap = mem.entities.count { it in topEntities }
                mem to overlap.toFloat()
            }.filter { it.second > 0 }
                .sortedByDescending { it.second }
                .map { it.first }

            // Interleave: primary BM25 results first, then up to 3 related
            return (topEntries + related).distinct().take(topK + 3)
        }

        return topEntries
    }

    /**
     * Pure-Kotlin BM25 ranking function (no embeddings, no network).
     *
     * BM25(k₁=1.5, b=0.75) scores a document against a query as:
     *   ∑_{q∈Q} IDF(q) · TF(q,d) · (k₁+1) / (TF(q,d) + k₁·(1-b+b·|d|/avgdl))
     */
    private class BM25Scorer(
        private val documents: List<TwMemoryEntry>,
        private val k1: Float = 1.5f,
        private val b: Float = 0.75f
    ) {
        private val avgDocLen: Float
        private val idfCache: MutableMap<String, Float>

        init {
            val totalLen = documents.sumOf { docLen(it) }
            avgDocLen = if (documents.isNotEmpty()) totalLen.toFloat() / documents.size else 1f
            idfCache = mutableMapOf()
        }

        private fun docLen(entry: TwMemoryEntry): Int =
            entry.title.split("\\W+".toRegex()).size +
            entry.content.split("\\W+".toRegex()).size +
            entry.tags.sumOf { it.split("\\W+".toRegex()).size }

        private fun terms(text: String): List<String> =
            text.lowercase().split("\\W+".toRegex()).filter { it.length > 1 }

        private fun idf(term: String): Float {
            return idfCache.getOrPut(term) {
                val docsWithTerm = documents.count { doc ->
                    terms(doc.title).contains(term) ||
                    terms(doc.content).contains(term) ||
                    doc.tags.any { it.lowercase() == term }
                }
                if (docsWithTerm == 0) 0f
                else Math.log(((documents.size - docsWithTerm + 0.5) / (docsWithTerm + 0.5) + 1.0)).toFloat()
            }
        }

        private fun termFrequency(entry: TwMemoryEntry, term: String): Int {
            val all = terms(entry.title) + terms(entry.content) + entry.tags.map { it.lowercase() }
            return all.count { it == term }
        }

        /** Score all documents against [queryText] and return sorted (entry, score) pairs. */
        fun score(queryText: String, decayWeight: Float = 1.0f): List<Pair<TwMemoryEntry, Float>> {
            val queryTerms = terms(queryText).distinct()
            if (queryTerms.isEmpty()) return documents.map { it to 0f }

            val scored = documents.map { entry ->
                var score = 0f
                val dl = docLen(entry).toFloat()
                for (term in queryTerms) {
                    val tf = termFrequency(entry, term).toFloat()
                    if (tf > 0f) {
                        val idfVal = idf(term)
                        val tfWeighted = (tf * (k1 + 1f)) / (tf + k1 * (1f - b + b * dl / avgDocLen))
                        score += idfVal * tfWeighted
                    }
                }
                // Multiply by decayScore so stale memories rank lower
                score *= entry.decayScore * decayWeight
                entry to score
            }
            return scored.sortedByDescending { it.second }
        }
    }

    /**
     * Delete a memory entry by ID.
     */
    suspend fun deleteMemory(memoryId: String): Boolean {
        val memory = loadMemory()
        val removed = memory.memories.removeAll { it.id == memoryId }
        if (removed) saveMemory(memory)
        return removed
    }

    /**
     * Summarize older memories to save space.
     * hermes-agent's memory compression equivalent.
     */
    suspend fun compressMemories(maxEntries: Int = 50): Int {
        val memory = loadMemory()
        if (memory.memories.size <= maxEntries) return 0

        val oldOnes = memory.memories
            .sortedByDescending { it.lastAccessedAt }
            .drop(maxEntries)

        memory.memories.removeAll(oldOnes.toSet())
        saveMemory(memory)
        AppLogger.d(TAG, "Compressed: removed ${oldOnes.size} old memories")
        return oldOnes.size
    }

    /**
     * Recompute decayScore for all memories based on time since last access.
     * Exponential decay: score * 0.5^(daysSinceLastAccess / halfLifeDays).
     * Default half-life = 14 days (from second-brain algorithm).
     * Should be called before any recall session.
     */
    suspend fun computeDecayScores(halfLifeDays: Float = 14f, persist: Boolean = true) {
        val memory = loadMemory()
        val now = System.currentTimeMillis()
        var changed = false
        for ((i, entry) in memory.memories.withIndex()) {
            val ageMs = now - entry.lastAccessedAt
            val ageDays = ageMs / (86_400_000f)
            // Scope-differentiated decay: task state rots in days, identity barely rots.
            val scopeHalfLife = MemoryScopes.halfLifeDays(entry.scope)
            val newScore = Math.pow(0.5, (ageDays / scopeHalfLife).toDouble()).toFloat()
            if (entry.decayScore != newScore) {
                memory.memories[i] = entry.copy(decayScore = newScore, lastAccessedAt = now)
                changed = true
            }
        }
        if (changed && persist) saveMemory(memory)
    }

    // ─── KIP / Proactive: Ledger-backed compilation ──────────────────────────

    /**
     * Ephemeral ingestion layer — Proactive layer 1.
     * Raw payload is held only for semantic digestion, then discarded.
     * Writes an INGEST commit with digest; raw bytes are not persisted beyond this call.
     */
    suspend fun ingest(payload: String, source: String = "unknown"): com.twent.api.chat.brain.ledger.LedgerCommit {
        val ledger = com.twent.api.chat.brain.ledger.TwLedgerStore.getInstance(context)
        ledger.ensureCreated()
        val digest = com.twent.api.chat.brain.ledger.TwLedgerStore.digest(payload)
        val commit = com.twent.api.chat.brain.ledger.LedgerCommit(
            type = com.twent.api.chat.brain.ledger.CommitType.INGEST,
            payload = payload.take(4000),
            digest = digest,
            provenance = com.twent.api.chat.brain.ledger.Provenance(
                commitId = java.util.UUID.randomUUID().toString(),
                sourceTool = source,
                digest = digest
            ),
            metadata = mapOf("source" to source, "bytes" to payload.length.toString())
        )
        return ledger.append(commit)
    }

    /**
     * Admission utility gate — Proactive admission utility.
     * Returns null if utility below threshold (writes SUPPRESS commit), otherwise admits.
     */
    suspend fun admitWithUtility(
        title: String,
        content: String,
        category: String = "general",
        importance: Int = 5,
        source: String = "agent_memory",
        tags: List<String> = emptyList(),
        entities: List<String> = emptyList(),
        utilityScore: Float = 1.0f,
        parentIds: List<String> = emptyList(),
        scope: String = MemoryScopes.PREFERENCE,
        scopeId: String = ""
    ): TwMemoryEntry? {
        if (utilityScore < ADMISSION_THRESHOLD) {
            val ledger = com.twent.api.chat.brain.ledger.TwLedgerStore.getInstance(context)
            ledger.ensureCreated()
            ledger.append(
                com.twent.api.chat.brain.ledger.LedgerCommit(
                    type = com.twent.api.chat.brain.ledger.CommitType.SUPPRESS,
                    payload = "$title — suppressed (utility=$utilityScore)",
                    metadata = mapOf("title" to title, "utility" to utilityScore.toString(), "reason" to "below threshold $ADMISSION_THRESHOLD")
                )
            )
            AppLogger.d(TAG, "Suppressed low-utility memory: $title (utility=$utilityScore)")
            return null
        }
        val ledger = com.twent.api.chat.brain.ledger.TwLedgerStore.getInstance(context)
        ledger.ensureCreated()
        val ledgerCommit = ledger.append(
            com.twent.api.chat.brain.ledger.LedgerCommit(
                type = com.twent.api.chat.brain.ledger.CommitType.ADMIT,
                payload = "$title: ${content.take(500)}",
                digest = com.twent.api.chat.brain.ledger.TwLedgerStore.digest(content),
                parentIds = parentIds
            )
        )
        val provenance = com.twent.api.chat.brain.ledger.Provenance(
            commitId = ledgerCommit.id,
            parentIds = parentIds,
            sourceTool = source,
            sourceCommitId = ledgerCommit.id,
            digest = ledgerCommit.digest
        )
        return addMemory(
            title = title,
            content = content,
            category = category,
            importance = importance,
            source = source,
            tags = tags,
            entities = entities.ifEmpty { extractEntities(title, content) },
            scope = scope,
            scopeId = scopeId
        ).let { entry ->
            // Attach provenance — update the just-added entry
            val brain = loadMemory()
            val idx = brain.memories.indexOfFirst { it.id == entry.id }
            if (idx >= 0) {
                brain.memories[idx] = brain.memories[idx].copy(provenance = provenance)
                saveMemory(brain)
                brain.memories[idx]
            } else entry
        }
    }

    /**
     * LIST DEPENDENTS — KIP ghost-inference fix.
     * BFS over provenance parentIds + entity overlap. Returns transitive closure.
     */
    suspend fun listDependents(rootId: String): List<TwMemoryEntry> {
        val brain = loadMemory()
        val root = brain.memories.find { it.id == rootId } ?: return emptyList()
        val visited = mutableSetOf<String>()
        val result = mutableListOf<TwMemoryEntry>()
        val queue: ArrayDeque<String> = ArrayDeque()
        queue.add(rootId)
        visited.add(rootId)
        var depth = 0
        while (queue.isNotEmpty() && depth < 5 && result.size < 50) {
            val levelSize = queue.size
            repeat(levelSize) {
                val currentId = queue.removeFirst()
                val current = brain.memories.find { it.id == currentId } ?: return@repeat
                val dependents = brain.memories.filter { mem ->
                    mem.id !in visited &&
                    (mem.provenance?.parentIds?.contains(currentId) == true ||
                     mem.provenance?.sourceCommitId == currentId ||
                     (mem.entities.isNotEmpty() && current.entities.isNotEmpty() && mem.entities.any { e -> e in current.entities }) ||
                     mem.entities.contains(current.title) ||
                     mem.tags.any { t -> current.tags.contains(t) && t.length > 2 })
                }
                for (dep in dependents) {
                    if (dep.id !in visited) {
                        visited.add(dep.id)
                        result.add(dep)
                        queue.add(dep.id)
                    }
                }
            }
            depth++
        }
        return result
    }

    /**
     * Belief is a projection — KIP deviation from Proactive mutable map.
     * Computed at read time: filter supersededBy==null, score = importance * decayScore.
     */
    suspend fun buildBeliefProjection(topK: Int = 20): com.twent.api.chat.brain.ledger.BeliefProjection {
        val brain = loadMemory()
        val active = brain.memories.filter { it.supersededBy == null }
        val supersededCount = brain.memories.size - active.size
        val entries = active.map { e ->
            com.twent.api.chat.brain.ledger.BeliefEntry(
                id = e.id,
                title = e.title,
                content = e.content,
                category = e.category,
                importance = e.importance,
                decayScore = e.decayScore,
                score = e.importance * e.decayScore,
                provenance = e.provenance,
                payloadDigest = e.payloadDigest,
                scope = MemoryScopes.normalize(e.scope),
                createdAt = e.createdAt
            )
        }.sortedWith(compareByDescending<com.twent.api.chat.brain.ledger.BeliefEntry> { it.score }
            .thenByDescending { it.createdAt }).take(topK)
        return com.twent.api.chat.brain.ledger.BeliefProjection(
            entries = entries,
            computedAt = System.currentTimeMillis(),
            totalAdmitted = active.size,
            supersededCount = supersededCount
        )
    }

    /**
     * Supersede with provenance — handles "Actually I'm vegetarian now" without patching.
     * Creates new entry, marks old as superseded, walks dependents and marks them stale.
     */
    suspend fun supersedeWithProvenance(
        oldTitle: String,
        newTitle: String,
        newContent: String,
        category: String = "general",
        importance: Int = 7,
        tags: List<String> = emptyList()
    ): TwMemoryEntry? {
        val brain = loadMemory()
        val old = brain.memories.find { it.title.equals(oldTitle, ignoreCase = true) && it.supersededBy == null }
            ?: brain.memories.find { it.id == oldTitle && it.supersededBy == null }
            ?: return null
        val ledger = com.twent.api.chat.brain.ledger.TwLedgerStore.getInstance(context)
        ledger.ensureCreated()
        val ledgerCommit = ledger.append(
            com.twent.api.chat.brain.ledger.LedgerCommit(
                type = com.twent.api.chat.brain.ledger.CommitType.SUPERSEDE,
                payload = "Supersede '${old.title}' -> '$newTitle'",
                parentIds = listOf(old.id),
                metadata = mapOf("oldId" to old.id, "oldTitle" to old.title, "newTitle" to newTitle)
            )
        )
        val newProvenance = com.twent.api.chat.brain.ledger.Provenance(
            commitId = ledgerCommit.id,
            parentIds = listOf(old.id),
            sourceTool = "supersede",
            sourceCommitId = old.id,
            digest = com.twent.api.chat.brain.ledger.TwLedgerStore.digest(newContent)
        )
        val now = System.currentTimeMillis()
        // Mark old as superseded
        val oldIdx = brain.memories.indexOfFirst { it.id == old.id }
        val newId = java.util.UUID.randomUUID().toString()
        if (oldIdx >= 0) {
            brain.memories[oldIdx] = brain.memories[oldIdx].copy(supersededBy = newId, supersededAt = now)
        }
        // Create new entry
        val newEntry = TwMemoryEntry(
            id = newId,
            title = newTitle,
            content = newContent,
            category = category,
            importance = importance,
            scope = old.scope,
            scopeId = old.scopeId,
            source = "supersede",
            tags = tags,
            createdAt = now,
            lastAccessedAt = now,
            provenance = newProvenance
        )
        brain.memories.add(newEntry)
        // Walk dependents and mark ghost inferences stale
        val dependents = listDependents(old.id)
        for (dep in dependents) {
            val depIdx = brain.memories.indexOfFirst { it.id == dep.id }
            if (depIdx >= 0 && brain.memories[depIdx].supersededBy == null) {
                brain.memories[depIdx] = brain.memories[depIdx].copy(supersededBy = newId, supersededAt = now)
            }
        }
        saveMemory(brain)
        AppLogger.d(TAG, "Superseded '${old.title}' -> '$newTitle' + ${dependents.size} dependents")
        return newEntry
    }

    /**
     * PURGE PAYLOAD — KIP data minimization.
     * Destroy observed bytes, keep evidence record, digest and citations.
     */
    suspend fun purgePayload(memoryId: String): Boolean {
        val brain = loadMemory()
        val idx = brain.memories.indexOfFirst { it.id == memoryId }
        if (idx < 0) return false
        val entry = brain.memories[idx]
        if (entry.payloadDigest != null) return true // already purged
        val digest = com.twent.api.chat.brain.ledger.TwLedgerStore.digest(entry.content)
        val purged = entry.copy(
            content = "[PURGED: digest=$digest citations=${entry.provenance?.commitId ?: "none"}]",
            payloadDigest = digest,
            provenance = (entry.provenance ?: com.twent.api.chat.brain.ledger.Provenance(commitId = memoryId)).copy(digest = digest)
        )
        brain.memories[idx] = purged
        saveMemory(brain)
        val ledger = com.twent.api.chat.brain.ledger.TwLedgerStore.getInstance(context)
        ledger.ensureCreated()
        ledger.append(
            com.twent.api.chat.brain.ledger.LedgerCommit(
                type = com.twent.api.chat.brain.ledger.CommitType.PURGE,
                payload = "Purged ${entry.id.take(8)} digest=$digest",
                digest = digest,
                parentIds = listOf(entry.id),
                metadata = mapOf("memoryId" to entry.id, "digest" to digest)
            )
        )
        AppLogger.d(TAG, "Purged payload for ${entry.id.take(8)} digest=$digest")
        return true
    }

    // ─── USER.MD

    /**
     * Load user profile.
     */
    suspend fun loadUserProfile(): TwUserProfile = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                if (userJsonFile.exists()) {
                    val content = userJsonFile.readText()
                    return@withContext json.decodeFromString<TwUserProfile>(content)
                }
                TwUserProfile()
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to load user profile", e)
                TwUserProfile()
            }
        }
    }

    /**
     * Save user profile.
     */
    suspend fun saveUserProfile(profile: TwUserProfile) = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                userJsonFile.writeText(json.encodeToString(profile))

                // Also update human-readable USER.md
                val md = buildString {
                    appendLine("# User Profile")
                    appendLine()
                    if (profile.name.isNotEmpty()) {
                        appendLine("## ${profile.name}")
                        appendLine()
                    }
                    if (profile.bio.isNotEmpty()) {
                        appendLine(profile.bio)
                        appendLine()
                    }
                    if (profile.preferences.isNotEmpty()) {
                        appendLine("## Preferences")
                        appendLine()
                        profile.preferences.forEach { (k, v) ->
                            appendLine("- $k: $v")
                        }
                        appendLine()
                    }
                    if (profile.ongoingProjects.isNotEmpty()) {
                        appendLine("## Ongoing Projects")
                        appendLine()
                        profile.ongoingProjects.forEach { p ->
                            appendLine("- $p")
                        }
                        appendLine()
                    }
                    if (profile.notes.isNotEmpty()) {
                        appendLine("## Notes")
                        appendLine()
                        appendLine(profile.notes)
                    }
                }
                userFile.writeText(md)
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to save user profile", e)
            }
        }
    }

    /**
     * Update or add user preference.
     */
    suspend fun updateUserPreference(key: String, value: String) {
        val profile = loadUserProfile()
        profile.preferences[key] = value
        saveUserProfile(profile)
    }

    /**
     * Learn user fact from conversation.
     * Called by brain when user reveals something about themselves.
     */
    suspend fun learnUserFact(fact: String, category: String = "fact") {
        addMemory(
            title = "User: $category",
            content = fact,
            category = "user_knowledge",
            importance = 7,
            source = "conversation",
            tags = listOf("user", category),
            scope = MemoryScopes.USER
        )
    }

    // ─── PERSONAS (SOUL.md) ─────────────────────────────────────────────────

    /**
     * Load a persona by ID.
     */
    suspend fun loadPersona(personaId: String): TwPersona? = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val file = File(personasDir, "$personaId.json")
                if (file.exists()) {
                    val data = json.decodeFromString<TwPersonaFile>(file.readText())
                    return@withContext TwPersona(
                        id = data.id,
                        name = data.name,
                        description = data.description,
                        systemPromptAddition = data.systemPromptAddition
                    )
                }
                null
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to load persona $personaId", e)
                null
            }
        }
    }

    /**
     * Save a persona.
     */
    suspend fun savePersona(persona: TwPersona) = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                personasDir.mkdirs()
                val file = File(personasDir, "${persona.id}.json")
                val data = TwPersonaFile(
                    id = persona.id,
                    name = persona.name,
                    description = persona.description,
                    systemPromptAddition = persona.systemPromptAddition,
                    createdAt = dateFormat.format(persona.createdAt)
                )
                file.writeText(json.encodeToString(data))
                AppLogger.d(TAG, "Saved persona: ${persona.name}")
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to save persona", e)
            }
        }
    }

    /**
     * List all available personas.
     */
    suspend fun listPersonas(): List<TwPersona> = mutex.withLock {
        withContext(Dispatchers.IO) {
            personasDir.listFiles()
                ?.filter { it.extension == "json" }
                ?.mapNotNull { file ->
                    try {
                        val data = json.decodeFromString<TwPersonaFile>(file.readText())
                        TwPersona(
                            id = data.id,
                            name = data.name,
                            description = data.description,
                            systemPromptAddition = data.systemPromptAddition
                        )
                    } catch (e: Exception) {
                        null
                    }
                } ?: emptyList()
        }
    }

    /**
     * Get or create the default persona.
     */
    suspend fun getDefaultPersona(): TwPersona {
        val personas = listPersonas()
        if (personas.isNotEmpty()) return personas.first()

        // Create default "Assistant" persona
        val default = TwPersona(
            name = "Assistant",
            description = "Default AI assistant persona",
            systemPromptAddition = """
                You are a helpful, knowledgeable AI assistant. Be concise but thorough.
                Think step by step for complex problems. Use tools proactively.
                Remember context from earlier in this conversation.
            """.trimIndent()
        )
        savePersona(default)
        return default
    }

    // ─── INSIGHTS ───────────────────────────────────────────────────────────

    /**
     * Load insights.
     */
    suspend fun loadInsights(): TwBrainInsights = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                if (insightsFile.exists()) {
                    val lines = insightsFile.readLines()
                    // Simple key-value parse
                    val insights = TwBrainInsights()
                    for (line in lines) {
                        if (line.startsWith("- Sessions:")) {
                            insights.totalSessions = line.substringAfter(":").trim().toIntOrNull() ?: 0
                        }
                    }
                    return@withContext insights
                }
                TwBrainInsights()
            } catch (e: Exception) {
                AppLogger.e(TAG, "Failed to load insights", e)
                TwBrainInsights()
            }
        }
    }

    /**
     * Record session stats.
     */
    suspend fun recordSession(tokens: Long, toolCalls: Int) {
        val memory = loadMemory()
        memory.insights.totalSessions++
        memory.insights.totalTokens += tokens
        memory.insights.lastSessionAt = Date()
        saveMemory(memory)
    }

    // ─── HELPERS ────────────────────────────────────────────────────────────

    private fun saveMemoryJson(data: TwBrainMemoryData) {
        brainDir.mkdirs()
        memoryJsonFile.writeText(json.encodeToString(data))
    }

    private fun parseLegacyMemoryFile(file: File): List<TwMemoryEntry> {
        val entries = mutableListOf<TwMemoryEntry>()
        val lines = file.readLines()
        var currentTitle = ""
        var currentContent = StringBuilder()
        var inContent = false

        for (line in lines) {
            when {
                line.startsWith("### ") -> {
                    if (currentTitle.isNotEmpty() && currentContent.isNotEmpty()) {
                        entries.add(TwMemoryEntry(
                            title = currentTitle,
                            content = currentContent.toString().trim()
                        ))
                    }
                    currentTitle = line.removePrefix("### ")
                    currentContent = StringBuilder()
                    inContent = false
                }
                line.startsWith("Category:") || line.startsWith("Tags:") || line.startsWith("Created:") -> {
                    inContent = true
                }
                line == "---" || line.isEmpty() -> {
                    if (currentTitle.isNotEmpty() && !inContent && currentContent.isNotEmpty()) {
                        entries.add(TwMemoryEntry(
                            title = currentTitle,
                            content = currentContent.toString().trim()
                        ))
                        currentTitle = ""
                        currentContent = StringBuilder()
                    }
                    inContent = false
                }
                !inContent && line.isNotEmpty() && !line.startsWith("#") && !line.startsWith("Last") -> {
                    currentContent.appendLine(line)
                }
            }
        }

        return entries
    }

    // ─── AI's Memory Sync Bridge ───────────────────────────────────────
    // These methods let the AI's Memory (MemoryScreen) use TwBrain as its data
    // source, converting between TwMemoryEntry and the old Memory (ObjectBox) model.

    /**
     * Get ALL non-superseded TwBrain memory entries as old [Memory] model objects for the UI.
     */
    suspend fun getAllMemoriesAsUiModel(): List<Memory> {
        val brain = loadMemory()
        return brain.memories
            .filter { it.supersededBy == null }
            .sortedByDescending { it.createdAt }
            .map { it.toUiMemory() }
    }

    /**
     * Convert a [TwMemoryEntry] to the old [Memory] model for the AI's Memory UI.
     */
    private fun TwMemoryEntry.toUiMemory(): Memory {
        return Memory(
            id = id.hashCode().let { h -> if (h == Int.MIN_VALUE) 0L else kotlin.math.abs(h).toLong() },
            uuid = id,
            title = title,
            content = content,
            contentType = "text/plain",
            source = source,
            credibility = importance.coerceIn(1, 10).toFloat() / 10f,
            importance = importance.coerceIn(1, 10).toFloat() / 10f,
            documentPath = null,
            isDocumentNode = false,
            chunkIndexFilePath = null,
            folderPath = if (category == "general") null else category,
            createdAt = Date(createdAt),
            updatedAt = Date(lastAccessedAt),
            lastAccessedAt = Date(lastAccessedAt)
        ).also { it.userTagNames = tags }
    }

    /**
     * Create a memory in TwBrain from the AI's Memory UI.
     */
    suspend fun createMemoryFromUi(uiMemory: Memory): String {
        return addMemory(
            title = uiMemory.title,
            content = uiMemory.content,
            category = uiMemory.folderPath ?: "general",
            importance = (uiMemory.importance * 10).toInt().coerceIn(1, 10),
            source = uiMemory.source,
            tags = emptyList() // tags not passed through addMemory's param list easily
        ).id
    }

    /**
     * Update an existing memory in TwBrain from the AI's Memory UI.
     */
    suspend fun updateMemoryFromUi(uiMemory: Memory, newTitle: String, newContent: String,
                                    newImportance: Float, newFolderPath: String?): Boolean {
        val brain = loadMemory()
        val idx = brain.memories.indexOfFirst { it.id == uiMemory.uuid }
        if (idx < 0) return false
        val updated = brain.memories[idx].copy(
            title = newTitle,
            content = newContent,
            importance = (newImportance * 10).toInt().coerceIn(1, 10),
            category = newFolderPath ?: "general",
            lastAccessedAt = System.currentTimeMillis()
        )
        brain.memories[idx] = updated
        saveMemory(brain)
        return true
    }

    /**
     * Delete a memory from TwBrain by its UUID (= TwMemoryEntry.id).
     */
    suspend fun deleteMemoryFromUi(uuid: String): Boolean {
        return deleteMemory(uuid)
    }

    /**
     * Convert a single [TwMemoryEntry] to the old [Memory] model (public version).
     */
    suspend fun convertToUiMemory(entry: TwMemoryEntry): Memory {
        return entry.toUiMemory()
    }

    /**
     * Get all unique categories (folder paths) from TwBrain memories.
     */
    suspend fun getAllCategories(): List<String> {
        val brain = loadMemory()
        return brain.memories
            .filter { it.supersededBy == null && it.category != "general" }
            .map { it.category }
            .distinct()
            .sorted()
    }

    /**
     * Get ALL non-superseded TwMemoryEntry objects for bulk operations.
     */
    suspend fun getAllEntries(): List<TwMemoryEntry> {
        val brain = loadMemory()
        return brain.memories.filter { it.supersededBy == null }
    }

    /**
     * Update the category (folder path) of a specific memory.
     */
    suspend fun updateMemoryCategory(id: String, newCategory: String) {
        val brain = loadMemory()
        val idx = brain.memories.indexOfFirst { it.id == id }
        if (idx >= 0) {
            brain.memories[idx] = brain.memories[idx].copy(category = newCategory)
            saveMemory(brain)
        }
    }

    /**
     * Get a single memory by UUID as the old [Memory] model for the AI's Memory UI.
     */
    suspend fun getMemoryByUuidAsUiModel(uuid: String): Memory? {
        val brain = loadMemory()
        val entry = brain.memories.find { it.id == uuid && it.supersededBy == null }
            ?: return null
        return entry.toUiMemory()
    }
}

// ─── SERIALIZABLE DATA CLASSES ────────────────────────────────────────────────

@Serializable
data class TwBrainMemoryData(
    val version: Int = 1,
    val personaId: String? = null,
    val memories: List<TwMemoryEntryData> = emptyList(),
    val insights: TwBrainInsightsData = TwBrainInsightsData()
) {
    fun toBrainMemory(): TwBrainMemory = TwBrainMemory(
        version = version,
        personaId = personaId,
        memories = memories.map { it.toEntry() }.toMutableList(),
        insights = insights.toInsights()
    )

    companion object {
        fun fromBrainMemory(m: TwBrainMemory): TwBrainMemoryData = TwBrainMemoryData(
            version = m.version,
            personaId = m.personaId,
            memories = m.memories.map { TwMemoryEntryData.fromEntry(it) },
            insights = TwBrainInsightsData.fromInsights(m.insights)
        )
    }
}

@Serializable
data class TwMemoryEntryData(
    val id: String,
    val title: String,
    val content: String,
    val category: String,
    val importance: Int,
    val source: String,
    val tags: List<String>,
    val createdAt: Long,
    val lastAccessedAt: Long,
    val decayScore: Float,
    val supersededBy: String? = null,
    val entities: List<String> = emptyList(),
    val accessCount: Int = 0,
    val provenance: com.twent.api.chat.brain.ledger.Provenance? = null,
    val payloadDigest: String? = null,
    val supersededAt: Long? = null,
    val scope: String = MemoryScopes.PREFERENCE,
    val scopeId: String = ""
) {
    fun toEntry(): TwMemoryEntry = TwMemoryEntry(
        id = id,
        title = title,
        content = content,
        category = category,
        importance = importance,
        source = source,
        tags = tags,
        createdAt = createdAt,
        lastAccessedAt = lastAccessedAt,
        decayScore = decayScore,
        supersededBy = supersededBy,
        entities = entities,
        accessCount = accessCount,
        provenance = provenance,
        payloadDigest = payloadDigest,
        supersededAt = supersededAt,
        scope = MemoryScopes.normalize(scope),
        scopeId = scopeId
    )

    companion object {
        fun fromEntry(e: TwMemoryEntry): TwMemoryEntryData = TwMemoryEntryData(
            id = e.id,
            title = e.title,
            content = e.content,
            category = e.category,
            importance = e.importance,
            source = e.source,
            tags = e.tags,
            createdAt = e.createdAt,
            lastAccessedAt = e.lastAccessedAt,
            decayScore = e.decayScore,
            supersededBy = e.supersededBy,
            entities = e.entities,
            accessCount = e.accessCount,
            provenance = e.provenance,
            payloadDigest = e.payloadDigest,
            supersededAt = e.supersededAt,
            scope = e.scope,
            scopeId = e.scopeId
        )
    }
}

@Serializable
data class TwBrainInsightsData(
    val totalSessions: Int = 0,
    val totalTokens: Long = 0,
    val totalToolCalls: Int = 0,
    val toolCallCounts: Map<String, Int> = emptyMap(),
    val providerUsage: Map<String, Int> = emptyMap(),
    val stalledCount: Int = 0,
    val successfulTasks: Int = 0
) {
    fun toInsights(): TwBrainInsights = TwBrainInsights(
        totalSessions = totalSessions,
        totalTokens = totalTokens,
        totalToolCalls = totalToolCalls,
        toolCallCounts = toolCallCounts.toMutableMap(),
        providerUsage = providerUsage.toMutableMap(),
        stalledCount = stalledCount,
        successfulTasks = successfulTasks
    )

    companion object {
        fun fromInsights(i: TwBrainInsights): TwBrainInsightsData = TwBrainInsightsData(
            totalSessions = i.totalSessions,
            totalTokens = i.totalTokens,
            totalToolCalls = i.totalToolCalls,
            toolCallCounts = i.toolCallCounts.toMap(),
            providerUsage = i.providerUsage.toMap(),
            stalledCount = i.stalledCount,
            successfulTasks = i.successfulTasks
        )
    }
}
