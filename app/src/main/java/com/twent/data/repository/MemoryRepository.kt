package com.twent.data.repository

import android.content.Context
import androidx.compose.ui.graphics.Color
import com.twent.ui.theme.SteelPrimary
import com.twent.ui.theme.SteelLight
import com.twent.R
import com.twent.data.db.ObjectBoxManager
import com.twent.data.model.Memory
import com.twent.data.model.MemoryLink
import com.twent.data.model.MemoryTag
import com.twent.data.model.MemoryTag_
import com.twent.data.model.Memory_
import com.twent.data.model.DocumentChunk
import com.twent.data.model.DocumentChunk_
import com.twent.data.model.Embedding
import com.twent.data.model.ChunkReference
import com.twent.services.OnnxEmbeddingService
import com.twent.ui.features.memory.screens.graph.model.Edge
import com.twent.ui.features.memory.screens.graph.model.Graph
import com.twent.ui.features.memory.screens.graph.model.Node
import com.twent.util.vector.IndexItem
import com.twent.util.vector.VectorIndexManager
import io.objectbox.Box
import io.objectbox.kotlin.boxFor
import io.objectbox.kotlin.query
import io.objectbox.query.QueryBuilder
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.objectbox.query.QueryCondition
import java.io.IOException
import java.util.UUID
import java.util.Date
import com.twent.data.model.MemoryExportData
import com.twent.data.model.SerializableMemory
import com.twent.data.model.SerializableLink
import com.twent.data.model.ImportStrategy
import com.twent.data.model.MemoryImportResult
import com.twent.util.OperitPaths
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

/**
 * Repository for handling Memory data operations. It abstracts the data source (ObjectBox) from the
 * rest of the application.
 */
class MemoryRepository(private val context: Context, profileId: String) {

    companion object {
        /** Represents a strong link, e.g., "A is a B". */
        const val STRONG_LINK = 1.0f

        /** Represents a medium-strength link, e.g., "A is related to B". */
        const val MEDIUM_LINK = 0.7f

        /** Represents a weak link, e.g., "A is sometimes associated with B". */
        const val WEAK_LINK = 0.3f

        fun normalizeFolderPath(folderPath: String?): String? {
            val raw = folderPath?.trim() ?: return null
            if (raw.isBlank()) return null

            val parts = raw.replace('\\', '/')
                .split('/')
                .map { it.trim() }
                .filter { it.isNotBlank() }

            return parts.takeIf { it.isNotEmpty() }?.joinToString("/")
        }
    }

    private val store = ObjectBoxManager.get(context, profileId)
    private val memoryBox: Box<Memory> = store.boxFor()
    private val tagBox = store.boxFor<MemoryTag>()
    private val linkBox = store.boxFor<MemoryLink>()
    private val chunkBox = store.boxFor<DocumentChunk>()
    
    private val vectorIndexManager: VectorIndexManager<IndexItem<Memory>, String> by lazy {
        val indexFile = File(OperitPaths.vectorIndexDir(context), "memory_hnsw_${profileId}.idx")
        
        val hasOldEmbeddings = memoryBox.all.any { it.embedding != null && it.embedding!!.vector.size == 100 }
        if (hasOldEmbeddings && indexFile.exists()) {
            com.twent.util.AppLogger.w("MemoryRepo", "Detected old 100-dim embeddings, deleting old index file")
            indexFile.delete()
        }
        
        val manager =
                VectorIndexManager<IndexItem<Memory>, String>(
                        dimensions = 384, // ONNXmodelembeddingfor384
                        maxElements = 100_000,
                        indexFile = indexFile
                )
        manager.initIndex()
        memoryBox.all.filter { it.embedding != null && it.embedding!!.vector.size == 384 }.forEach { memory ->
            manager.addItem(IndexItem(memory.uuid, memory.embedding!!.vector, memory))
        }
        manager
    }
    
    /**
     */
    suspend fun createMemoryFromDocument(documentName: String, originalPath: String, text: String, folderPath: String = ""): Memory = withContext(Dispatchers.IO) {
        val documentEmbedding = OnnxEmbeddingService.generateEmbedding(documentName)?.vector ?: FloatArray(384)

        val documentMemory = Memory(
            title = documentName,
            content = context.getString(R.string.memory_repository_document_node_content, documentName),
            uuid = UUID.randomUUID().toString()
        ).apply {
            this.embedding = Embedding(documentEmbedding)
            this.isDocumentNode = true
            this.documentPath = originalPath
            this.folderPath = normalizeFolderPath(folderPath)
        }
        memoryBox.put(documentMemory)

        val indexFile = File(OperitPaths.vectorIndexDir(context), "doc_index_${documentMemory.id}.hnsw")
        if (indexFile.exists()) {
            indexFile.delete()
        }
        documentMemory.chunkIndexFilePath = indexFile.absolutePath
        val chunkIndexManager = VectorIndexManager<IndexItem<ChunkReference>, String>(
            dimensions = 384, // ONNXmodelembedding
            maxElements = 20000,
            indexFile = indexFile
        )

        val chunks = text.split(Regex("(\\r?\\n[\\t ]*){2,}"))
            .mapNotNull { chunkText ->
                val cleanedText = chunkText.replace(Regex("(?m)^[\\*\\-=_]{3,}\\s*$"), "").trim()
                if (cleanedText.isNotBlank()) {
                    DocumentChunk(content = cleanedText, chunkIndex = 0) // chunkIndex will be set later
                } else {
                    null
                }
            }.mapIndexed { index, chunk ->
                chunk.apply { this.chunkIndex = index }
            }

        if (chunks.isNotEmpty()) {
            chunks.forEach { it.memory.target = documentMemory }
            chunkBox.put(chunks)

            val embeddings = chunks.map { OnnxEmbeddingService.generateEmbedding(it.content) }

            chunks.forEachIndexed { index, chunk ->
                if (index < embeddings.size) {
                    val embedding = embeddings[index]
                    if (embedding != null) {
                        chunk.embedding = embedding
                        val reference = ChunkReference(chunk.id)
                        chunkIndexManager.addItem(IndexItem("chunk_${chunk.id}", embedding.vector, reference))
                    }
                }
            }
            chunkBox.put(chunks)
        }

        chunkIndexManager.save()
        com.twent.util.AppLogger.d("MemoryRepo", "Chunk index saved to: ${indexFile.absolutePath}. File exists: ${indexFile.exists()}")

        com.twent.util.AppLogger.d("MemoryRepo", "Saving memory ${documentMemory.id} with chunkIndexFilePath: ${documentMemory.chunkIndexFilePath}")
        memoryBox.put(documentMemory)
        documentMemory
    }

    /**
     */
    private fun generateTextForEmbedding(memory: Memory): String {
        return memory.content
    }

    /**
     */
    private suspend fun ensureEmbeddingUpToDate(memory: Memory): Boolean = withContext(Dispatchers.IO) {
        val embedding = memory.embedding
        if (embedding != null && embedding.vector.size == 100) {
            com.twent.util.AppLogger.d("MemoryRepo", "Upgrading embedding for '${memory.title}' from 100 to 384 dimensions")
            val textForEmbedding = generateTextForEmbedding(memory)
            val newEmbedding = OnnxEmbeddingService.generateEmbedding(textForEmbedding)
            if (newEmbedding != null) {
                memory.embedding = newEmbedding
                memoryBox.put(memory)
                addMemoryToIndex(memory)
                return@withContext true
            }
        }
        return@withContext false
    }

    // --- Memory CRUD Operations ---

    /**
     * Creates or updates a memory, automatically generating its embedding.
     * @param memory The memory object to be saved.
     * @return The ID of the saved memory.
     */
    suspend fun saveMemory(memory: Memory): Long = withContext(Dispatchers.IO){
        // Generate embedding before saving
        memory.folderPath = normalizeFolderPath(memory.folderPath)
        if (memory.content.isNotBlank()) {
            val textForEmbedding = generateTextForEmbedding(memory)
            memory.embedding = OnnxEmbeddingService.generateEmbedding(textForEmbedding)
        }
        val id = memoryBox.put(memory)
        // After saving to DB, ensure it's also added to the live vector index
        addMemoryToIndex(memory)
        id
    }

    /**
     * Finds a memory by its ID.
     * @param id The ID of the memory to find.
     * @return The found Memory object, or null if not found.
     */
    suspend fun findMemoryById(id: Long): Memory? = withContext(Dispatchers.IO) {
        memoryBox.get(id)
    }

    /**
     * Finds a memory by its UUID.
     * @param uuid The UUID of the memory to find.
     * @return The found Memory object, or null if not found.
     */
    suspend fun findMemoryByUuid(uuid: String): Memory? = withContext(Dispatchers.IO) {
        memoryBox.query(Memory_.uuid.equal(uuid)).build().findFirst()
    }

    /**
     * Finds a memory by its exact title.
     * @param title The title of the memory to find.
     * @return The found Memory object, or null if not found.
     */
    suspend fun findMemoryByTitle(title: String): Memory? = withContext(Dispatchers.IO) {
        memoryBox.query(Memory_.title.equal(title)).build().findFirst()
    }

    /**
     * Returns the total count of memories (excluding document nodes).
     */
    fun getMemoryCount(): Long {
        return memoryBox.query(Memory_.isDocumentNode.equal(false)).build().count()
    }

    /**
     * Finds all memories with the exact title (case-sensitive).
     * @param title The title of the memories to find.
     * @return A list of found Memory objects.
     */
    suspend fun findMemoriesByTitle(title: String): List<Memory> = withContext(Dispatchers.IO) {
        memoryBox.query(Memory_.title.equal(title)).build().find()
    }

    /**
     * Deletes a memory and all its links. This is a critical operation and should be handled with
     * care.
     * @param memoryId The ID of the memory to delete.
     * @return True if deletion was successful, false otherwise.
     */
    suspend fun deleteMemory(memoryId: Long): Boolean = withContext(Dispatchers.IO) {
        val memory = findMemoryById(memoryId) ?: return@withContext false

        if (memory.isDocumentNode) {
            if (memory.chunkIndexFilePath != null) {
                try {
                    val indexFile = File(memory.chunkIndexFilePath!!)
                    if (indexFile.exists()) {
                        if (indexFile.delete()) {
                            com.twent.util.AppLogger.d("MemoryRepo", "Deleted chunk index file: ${indexFile.path}")
                        } else {
                            com.twent.util.AppLogger.w("MemoryRepo", "Failed to delete chunk index file: ${indexFile.path}")
                        }
                    }
                } catch (e: Exception) {
                    com.twent.util.AppLogger.e("MemoryRepo", "Error deleting chunk index file for memory ID $memoryId", e)
                }
            }
            val chunkIds = memory.documentChunks.map { it.id }
            if (chunkIds.isNotEmpty()) {
                chunkBox.removeByIds(chunkIds)
                com.twent.util.AppLogger.d("MemoryRepo", "Deleted ${chunkIds.size} associated chunks for document.")
            }
        }

        // Before deleting the memory, we must clean up its links.
        // This prevents dangling references.
        memory.links.forEach { linkBox.remove(it) }
        memory.backlinks.forEach { linkBox.remove(it) }
        memoryBox.remove(memory)
    }

    // --- Link CRUD Operations ---
    suspend fun findLinkById(linkId: Long): MemoryLink? = withContext(Dispatchers.IO) {
        linkBox.get(linkId)
    }

    suspend fun updateLink(linkId: Long, type: String, weight: Float, description: String): MemoryLink? = withContext(Dispatchers.IO) {
        val link = findLinkById(linkId) ?: return@withContext null
        val sourceMemory = link.source.target

        link.type = type
        link.weight = weight
        link.description = description
        linkBox.put(link)

        if (sourceMemory != null) {
            memoryBox.put(sourceMemory)
        }

        link
    }

    suspend fun deleteLink(linkId: Long): Boolean = withContext(Dispatchers.IO) {
        val link = findLinkById(linkId)
        val sourceMemory = link?.source?.target

        val wasRemoved = linkBox.remove(linkId)

        if (wasRemoved && sourceMemory != null) {
            memoryBox.put(sourceMemory)
        }
        wasRemoved
    }

    // --- Tagging Operations ---

    /**
     * Adds a tag to a memory.
     * @param memory The memory to tag.
     * @param tagName The name of the tag.
     * @return The MemoryTag object.
     */
    suspend fun addTagToMemory(memory: Memory, tagName: String): MemoryTag = withContext(Dispatchers.IO) {
        // Find existing tag or create a new one
        val tag =
                tagBox.query()
                        .equal(MemoryTag_.name, tagName, QueryBuilder.StringOrder.CASE_SENSITIVE)
                        .build()
                        .findFirst()
                        ?: MemoryTag(name = tagName).also { tagBox.put(it) }

        if (!memory.tags.any { it.id == tag.id }) {
            memory.tags.add(tag)
            memoryBox.put(memory)
        }
        tag
    }

    // --- Linking Operations ---

    /**
     * Creates a link between two memories.
     * @param source The source memory.
     * @param target The target memory.
     * @param type The type of the link (e.g., "causes", "explains").
     * @param weight The strength of the link, ideally between 0.0 and 1.0.
     *               It's recommended to use the predefined constants like [STRONG_LINK],
     *               [MEDIUM_LINK], or [WEAK_LINK] for consistency. The value will be
     *               automatically clamped to the [0.0, 1.0] range.
     * @param description A description of the link.
     */
    suspend fun linkMemories(
            source: Memory,
            target: Memory,
            type: String,
            weight: Float = MEDIUM_LINK,
            description: String = ""
    ) = withContext(Dispatchers.IO) {
        val existingLink = source.links.find { link ->
            link.target.target?.id == target.id && 
            link.type == type
        }
        
        if (existingLink != null) {
            com.twent.util.AppLogger.d("MemoryRepo", "Link already exists from memory ${source.id} to ${target.id} with type $type")
            return@withContext
        }
        
        // Coerce the weight to be within the valid range [0.0, 1.0] to ensure data integrity.
        val sanitizedWeight = weight.coerceIn(0.0f, 1.0f)
        val link = MemoryLink(type = type, weight = sanitizedWeight, description = description)
        link.source.target = source
        link.target.target = target

        source.links.add(link)
        memoryBox.put(source)
    }

    /** Gets all outgoing links from a memory. */
    suspend fun getOutgoingLinks(memoryId: Long): List<MemoryLink> = withContext(Dispatchers.IO) {
        val memory = findMemoryById(memoryId)
        memory?.links ?: emptyList()
    }

    /** Gets all incoming links to a memory. */
    suspend fun getIncomingLinks(memoryId: Long): List<MemoryLink> = withContext(Dispatchers.IO) {
        val memory = findMemoryById(memoryId)
        memory?.backlinks ?: emptyList()
    }

    // --- Complex Queries ---

    /**
     * Searches memories using semantic search if a query is provided, otherwise returns all
     * memories.
     * @param query The search query string. Keywords can be separated by '|' or spaces.
     * @param folderPath Optional path to a folder to limit the search.
     * @param semanticThreshold The minimum semantic similarity threshold (0.0-1.0). Lower values return more results.
     * @return A list of matching Memory objects, sorted by relevance.
     */
    suspend fun searchMemories(
        query: String,
        folderPath: String? = null,
        semanticThreshold: Float = 0.6f,
        createdAtStartMs: Long? = null,
        createdAtEndMs: Long? = null
    ): List<Memory> = withContext(Dispatchers.IO) {
        val normalizedFolderPath = normalizeFolderPath(folderPath)

        val memoriesInScope = if (normalizedFolderPath == null) {
            if (folderPath == context.getString(R.string.memory_uncategorized)) {
                memoryBox.all.filter { normalizeFolderPath(it.folderPath) == null }
            } else {
                memoryBox.all
            }
        } else {
            getMemoriesByFolderPath(normalizedFolderPath)
        }

        val timeFilteredMemoriesInScope = if (createdAtStartMs == null && createdAtEndMs == null) {
            memoriesInScope
        } else {
            memoriesInScope.filter { memory ->
                val createdAtMs = memory.createdAt.time
                (createdAtStartMs == null || createdAtMs >= createdAtStartMs) &&
                    (createdAtEndMs == null || createdAtMs <= createdAtEndMs)
            }
        }

        if (query.trim() == "*") {
            return@withContext timeFilteredMemoriesInScope
        }
        
        if (query.isBlank()) {
            return@withContext timeFilteredMemoriesInScope
        }

        val keywords = if (query.contains('|')) {
            query.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        } else {
            query.split(Regex("\\s+")).map { it.trim() }.filter { it.isNotEmpty() }
        }
        if (keywords.isEmpty()) {
            return@withContext emptyList()
        }

        val scores = mutableMapOf<Long, Double>()
        val k = 60.0 // RRF constant for result fusion

        // --- PRE-FILTERING BY FOLDER ---
        // If a folder path is provided, all subsequent searches will be performed on this subset.
        // Otherwise, search all memories.
        val memoriesToSearch = timeFilteredMemoriesInScope

        if (memoriesToSearch.isEmpty()) {
            com.twent.util.AppLogger.d("MemoryRepo", "No memories found in folder '$folderPath' to search.")
            return@withContext emptyList()
        }


        // 1. Keyword-based search (Memory title/content contains query)
        val keywordResults = memoriesToSearch.filter { memory ->
            keywords.any { keyword ->
                memory.title.contains(keyword, ignoreCase = true) || memory.content.contains(keyword, ignoreCase = true)
            }
        }

        if (keywordResults.isNotEmpty()) {
            com.twent.util.AppLogger.d("MemoryRepo", "Keyword search: ${keywordResults.size} matches")
        }
        keywordResults.forEachIndexed { index, memory ->
            val rank = index + 1
            val baseScore = 1.0 / (k + rank)
            val keywordWeight = 10.0 // Boost keyword search importance
            val weightedScore = baseScore * memory.importance * keywordWeight
            scores[memory.id] = scores.getOrDefault(memory.id, 0.0) + weightedScore
        }

        // 2. Reverse Containment Search (Query contains Memory Title)
        val reverseContainmentResults =
                memoriesToSearch.filter { memory -> query.contains(memory.title, ignoreCase = true) }
        
        if (reverseContainmentResults.isNotEmpty()) {
            com.twent.util.AppLogger.d("MemoryRepo", "Reverse containment: ${reverseContainmentResults.size} matches")
        }
        reverseContainmentResults.forEachIndexed { index, memory ->
            val rank = index + 1
            // Use the same RRF formula to add to the score
            val baseScore = 1.0 / (k + rank)
            val revContainWeight = 10.0 // Also boost this signal
            val weightedScore = baseScore * memory.importance * revContainWeight
            scores[memory.id] = scores.getOrDefault(memory.id, 0.0) + weightedScore
        }

        // 3. Semantic search (for conceptual matches)
        memoriesToSearch.forEach { memory ->
            if (memory.embedding != null && memory.embedding!!.vector.size == 100) {
                ensureEmbeddingUpToDate(memory)
            }
        }
        
        val allMemoriesWithEmbedding = memoriesToSearch.filter { it.embedding != null }
        val minSimilarityThreshold = semanticThreshold // value（canconfiguration）

        com.twent.util.AppLogger.d("MemoryRepo", "--- Starting Semantic Search for ${keywords.size} keywords ---")
        keywords.forEachIndexed { keywordIndex, keyword ->
            val queryEmbedding = OnnxEmbeddingService.generateEmbedding(keyword)
            if (queryEmbedding != null) {
                // Calculate ALL similarities for this keyword
                val allSimilarities = allMemoriesWithEmbedding
                    .map { memory ->
                        memory.embedding?.let { memoryEmbedding ->
                            val similarity = OnnxEmbeddingService.cosineSimilarity(
                                queryEmbedding,
                                memoryEmbedding
                            )
                            Triple(memory, similarity, similarity >= minSimilarityThreshold)
                        } ?: Triple(memory, 0f, false)
                    }
                    .sortedByDescending { it.second }
                
                val semanticResultsWithScores = allSimilarities
                    .filter { it.third }
                    .map { Pair(it.first, it.second) }

                if (semanticResultsWithScores.isNotEmpty()) {
                    com.twent.util.AppLogger.d("MemoryRepo", "Keyword '${keyword}': ${semanticResultsWithScores.size} matches (top: ${String.format("%.2f", allSimilarities.firstOrNull()?.second ?: 0f)})")
                }

                semanticResultsWithScores.forEachIndexed { index, (memory, similarity) ->
                    val rank = index + 1
                    
                    // RRF score (retains ranking information but has low impact)
                    val rankScore = 1.0 / (k + rank)
                    
                    // Raw similarity score (high impact, directly reflects semantic relevance)
                    val semanticWeight = 0.5f 
                    val similarityScore = similarity * semanticWeight

                    // Combine them. Importance should only affect the rank score, not the raw similarity.
                    val weightedScore = (rankScore * Math.sqrt(memory.importance.toDouble())) + similarityScore
                    scores[memory.id] = scores.getOrDefault(memory.id, 0.0) + weightedScore
                }
            } else {
                com.twent.util.AppLogger.w("MemoryRepo", "Failed to generate embedding for: '$keyword'")
            }
        }
        com.twent.util.AppLogger.d("MemoryRepo", "--- Semantic Search Completed ---")

        // 4. Graph-based expansion: Boost scores of connected memories based on edge weights
        // Take top-scoring memories as "seed nodes" and propagate scores through edges
        val topMemoriesForExpansion = scores.entries.sortedByDescending { it.value }.take(10)

        var edgesTraversed = 0
        val graphPropagationWeight = 0.4 // Increased from 0.1
        val basePropagationScore = 0.03 // Give a minimum score boost for any connection

        topMemoriesForExpansion.forEach { (sourceId, sourceScore) ->
            val sourceMemory = memoriesToSearch.find { it.id == sourceId } ?: return@forEach
            val sourceScore = scores[sourceId] ?: 0.0
            
            sourceMemory.links.reset()
            sourceMemory.backlinks.reset()
            
            // Propagate score through outgoing links
            sourceMemory.links.forEach { link ->
                val targetMemory = link.target.target
                if (targetMemory != null) {
                    val propagatedScore = (sourceScore * link.weight * graphPropagationWeight) + basePropagationScore
                    scores[targetMemory.id] = scores.getOrDefault(targetMemory.id, 0.0) + propagatedScore
                    edgesTraversed++
                }
            }
            
            // Propagate score through incoming links (backlinks)
            sourceMemory.backlinks.forEach { link ->
                val targetMemory = link.source.target
                if (targetMemory != null) {
                    val propagatedScore = (sourceScore * link.weight * graphPropagationWeight) + basePropagationScore
                    scores[targetMemory.id] = scores.getOrDefault(targetMemory.id, 0.0) + propagatedScore
                    edgesTraversed++
                }
            }
        }
        if (edgesTraversed > 0) {
            com.twent.util.AppLogger.d("MemoryRepo", "Graph expansion: ${edgesTraversed} edges traversed")
        }

        // 5. Fuse results using RRF and return sorted list
        if (scores.isEmpty()) {
            return@withContext emptyList()
        }
        
        val minScoreThreshold = 0.025 // mostlowvalue，canaccording toactually
        val filteredScores = scores.entries.filter { it.value >= minScoreThreshold }
        
        com.twent.util.AppLogger.d("MemoryRepo", "Final results: ${filteredScores.size}/${scores.size} above threshold")
        
        val sortedScoresForLogging = scores.entries.sortedByDescending { it.value }
        sortedScoresForLogging.take(3).forEach { (id, score) ->
            val memory = memoriesToSearch.find { it.id == id }
            if (memory != null) {
                com.twent.util.AppLogger.d("MemoryRepo", "  Top: [${memory.title}] = ${String.format("%.4f", score)}")
            }
        }

        if (filteredScores.isEmpty()) {
            com.twent.util.AppLogger.d("MemoryRepo", "No memories above relevance threshold")
            return@withContext emptyList()
        }
        
        val sortedMemoryIds = filteredScores.sortedByDescending { it.value }.map { it.key }

        // Fetch the sorted entities from the database
        val sortedMemories = memoryBox.get(sortedMemoryIds).filterNotNull()

        // 7. Semantic Deduplication
        // deduplicateBySemantics(sortedMemories)
        sortedMemories
    }

    /**
     */
    suspend fun getChunksForMemory(memoryId: Long): List<DocumentChunk> = withContext(Dispatchers.IO) {
        val memory = findMemoryById(memoryId)
        memory?.documentChunks?.sortedBy { it.chunkIndex } ?: emptyList()
    }

    /**
     */
    suspend fun getChunkByIndex(memoryId: Long, chunkIndex: Int): DocumentChunk? = withContext(Dispatchers.IO) {
        val chunks = getChunksForMemory(memoryId)
        chunks.firstOrNull { it.chunkIndex == chunkIndex }
    }

    /**
     */
    suspend fun getChunksByRange(memoryId: Long, startIndex: Int, endIndex: Int): List<DocumentChunk> = withContext(Dispatchers.IO) {
        val chunks = getChunksForMemory(memoryId)
        chunks.filter { it.chunkIndex in startIndex..endIndex }
    }

    /**
     */
    suspend fun getTotalChunkCount(memoryId: Long): Int = withContext(Dispatchers.IO) {
        getChunksForMemory(memoryId).size
    }

    /**
     */
    suspend fun searchChunksInDocument(memoryId: Long, query: String): List<DocumentChunk> = withContext(Dispatchers.IO) {
        com.twent.util.AppLogger.d("MemoryRepo", "--- Starting search in document (Memory ID: $memoryId) for query: '$query' ---")
        val memory = findMemoryById(memoryId) ?: return@withContext emptyList<DocumentChunk>().also {
            com.twent.util.AppLogger.w("MemoryRepo", "Document with ID $memoryId not found.")
        }

        if (query.isBlank()) {
            com.twent.util.AppLogger.d("MemoryRepo", "Query is blank, returning all chunks sorted by index.")
            return@withContext getChunksForMemory(memoryId) // backallblock
        }

        val keywords = query.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        if (keywords.isEmpty()) {
            return@withContext getChunksForMemory(memoryId)
        }

        val keywordResults = getChunksForMemory(memoryId)
            .filter { chunk -> keywords.any { keyword -> chunk.content.contains(keyword, ignoreCase = true) } }
            .toMutableList()

        val semanticResults = mutableListOf<DocumentChunk>()
        val documentMemory = memoryBox.get(memoryId)
        if (documentMemory?.chunkIndexFilePath != null && File(documentMemory.chunkIndexFilePath!!).exists()) {
            val queryEmbedding = OnnxEmbeddingService.generateEmbedding(query)?.vector
            if (queryEmbedding != null) {
                com.twent.util.AppLogger.d("MemoryRepo", "Generated query embedding successfully. Starting semantic search.")
                try {
                    val chunkIndexManager = VectorIndexManager<IndexItem<ChunkReference>, String>(
                        dimensions = 384,
                        maxElements = 20000,
                        indexFile = File(documentMemory.chunkIndexFilePath!!)
                    )
                    val searchResults = chunkIndexManager.findNearest(queryEmbedding, 20)
                    val chunkIds = searchResults.map { it.value.chunkId }
                    semanticResults.addAll(chunkBox.get(chunkIds))

                    com.twent.util.AppLogger.d("MemoryRepo", "Semantic search found ${semanticResults.size} results (similarity > 0.82).")
                } catch (e: Exception) {
                    com.twent.util.AppLogger.e("MemoryRepo", "Error during semantic search in document", e)
                }
            }
        } else {
            com.twent.util.AppLogger.w("MemoryRepo", "Chunk index file not found or path is null for document ID $memoryId. Skipping semantic search.")
        }

        val combinedResults = (keywordResults + semanticResults).distinctBy { it.id }
        com.twent.util.AppLogger.d("MemoryRepo", "Combined and deduplicated results count: ${combinedResults.size}. Results are now ordered by relevance.")
        com.twent.util.AppLogger.d("MemoryRepo", "--- Search in document finished ---")

        combinedResults
    }

    /**
     */
    suspend fun updateChunk(chunkId: Long, newContent: String) = withContext(Dispatchers.IO) {
        val chunk = chunkBox.get(chunkId) ?: return@withContext
        val memory = chunk.memory.target ?: return@withContext

        chunk.content = newContent
        val newEmbeddingVector = OnnxEmbeddingService.generateEmbedding(newContent)?.vector ?: return@withContext // newdonegetvector
        chunk.embedding = Embedding(newEmbeddingVector)
        chunkBox.put(chunk)

        val parentMemory = memory
        if (parentMemory?.chunkIndexFilePath != null) {
            val indexFile = File(parentMemory.chunkIndexFilePath!!)
            if (indexFile.exists()) {
                val chunkIndexManager = VectorIndexManager<IndexItem<ChunkReference>, String>(384, 20_000, indexFile)
                chunkIndexManager.initIndex() // 
                chunkIndexManager.addItem(IndexItem(chunk.id.toString(), newEmbeddingVector, ChunkReference(chunk.id)))
                chunkIndexManager.save() // savemore
                com.twent.util.AppLogger.d("MemoryRepo", "Updated chunk ${chunk.id} in index file: ${indexFile.path}")
            }
        }
    }

    suspend fun addMemoryToIndex(memory: Memory) = withContext(Dispatchers.IO) {
        if (memory.embedding != null) {
            if (memory.embedding!!.vector.size == 384) {
                vectorIndexManager.addItem(IndexItem(memory.uuid, memory.embedding!!.vector, memory))
            } else {
                com.twent.util.AppLogger.w("MemoryRepo", "Skipping adding memory '${memory.title}' to index: wrong dimension ${memory.embedding!!.vector.size}")
            }
        }
    }
    suspend fun removeMemoryFromIndex(memory: Memory) = withContext(Dispatchers.IO) {
        // vectorIndexManager.removeItem(memory.uuid)
    }

    suspend fun searchMemoriesPrecise(query: String, similarityThreshold: Float = 0.95f): List<Memory> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val queryEmbedding = OnnxEmbeddingService.generateEmbedding(query) ?: return@withContext emptyList()
        val candidates = vectorIndexManager.findNearest(queryEmbedding.vector, 100)
        candidates.mapNotNull {
            val memory = it.value
            if (memory.embedding != null && OnnxEmbeddingService.cosineSimilarity(queryEmbedding, memory.embedding!!) >= similarityThreshold) {
                memory
            } else {
                null
            }
        }
    }

    /**
     * Builds a Graph object from a given list of memories. This is used to display a subset of the
     * entire memory graph, e.g., after a search.
     * @param memories The list of memories to include in the graph.
     * @return A Graph object.
     */
    suspend fun getGraphForMemories(memories: List<Memory>): Graph = withContext(Dispatchers.IO) {
        // Expand the initial list of memories to include direct neighbors
        val expandedMemories = mutableSetOf<Memory>()
        expandedMemories.addAll(memories)

        memories.forEach { memory ->
            memory.links.forEach { link -> link.target.target?.let { expandedMemories.add(it) } }
            memory.backlinks.forEach { backlink ->
                backlink.source.target?.let { expandedMemories.add(it) }
            }
        }

        com.twent.util.AppLogger.d(
                "MemoryRepo",
                "Initial memories: ${memories.size}, Expanded memories: ${expandedMemories.size}"
        )
        buildGraphFromMemories(expandedMemories.toList(), null)
    }

    /** Retrieves a single memory by its UUID. */
    suspend fun getMemoryByUuid(uuid: String): Memory? =
            withContext(Dispatchers.IO) {
                memoryBox.query(Memory_.uuid.equal(uuid)).build().findUnique()
            }

    /**
     */
    suspend fun getAllFolderPaths(): List<String> = withContext(Dispatchers.IO) {
        val allMemories = memoryBox.all
        com.twent.util.AppLogger.d("MemoryRepository", "getAllFolderPaths: Total memories: ${allMemories.size}")
        val folderPaths = allMemories
            .map { normalizeFolderPath(it.folderPath) ?: context.getString(R.string.memory_uncategorized) }
            .distinct()
            .sorted()
        com.twent.util.AppLogger.d("MemoryRepository", "getAllFolderPaths: Unique folders: $folderPaths")
        folderPaths
    }

    /**
     */
    suspend fun getMemoriesByFolderPath(folderPath: String): List<Memory> = withContext(Dispatchers.IO) {
        val normalizedTarget = normalizeFolderPath(folderPath)
        if (folderPath == context.getString(R.string.memory_uncategorized) || normalizedTarget == null) {
            memoryBox.all.filter { normalizeFolderPath(it.folderPath) == null }
        } else {
            memoryBox.all.filter { memory ->
                val path = normalizeFolderPath(memory.folderPath) ?: return@filter false
                path == normalizedTarget || path.startsWith("$normalizedTarget/")
            }
        }
    }

    /**
     */
    suspend fun getGraphForFolder(folderPath: String): Graph = withContext(Dispatchers.IO) {
        val memories = getMemoriesByFolderPath(folderPath)
        buildGraphFromMemories(memories, folderPath)
    }

    /**
     * @return yesnosuccess。
     */
    suspend fun renameFolder(oldPath: String, newPath: String): Boolean = withContext(Dispatchers.IO) {
        val normalizedOldPath = normalizeFolderPath(oldPath) ?: return@withContext false
        val normalizedNewPath = normalizeFolderPath(newPath) ?: return@withContext false
        if (normalizedOldPath == normalizedNewPath) return@withContext true
        
        try {
            val memories = memoryBox.all.filter { memory ->
                val path = normalizeFolderPath(memory.folderPath) ?: return@filter false
                path == normalizedOldPath || path.startsWith("$normalizedOldPath/")
            }
            
            memories.forEach { memory ->
                val currentPath = normalizeFolderPath(memory.folderPath) ?: return@forEach
                memory.folderPath = if (currentPath == normalizedOldPath) {
                    normalizedNewPath
                } else {
                    normalizedNewPath + currentPath.removePrefix(normalizedOldPath)
                }
            }
            
            memoryBox.put(memories)
            true
        } catch (e: Exception) {
            com.twent.util.AppLogger.e("MemoryRepo", "Failed to rename folder", e)
            false
        }
    }

    /**
     * @return yesnosuccess。
     */
    suspend fun moveMemoriesToFolder(memoryIds: List<Long>, targetFolderPath: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val normalizedTarget = if (targetFolderPath == context.getString(R.string.memory_uncategorized)) {
                null
            } else {
                normalizeFolderPath(targetFolderPath)
            }
            val memories = memoryIds.mapNotNull { findMemoryById(it) }
            memories.forEach { it.folderPath = normalizedTarget }
            memoryBox.put(memories)
            true
        } catch (e: Exception) {
            com.twent.util.AppLogger.e("MemoryRepo", "Failed to move memories", e)
            false
        }
    }

    /**
     * @return yesnosuccess。
     */
    suspend fun createFolder(folderPath: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val normalizedFolderPath = normalizeFolderPath(folderPath) ?: return@withContext false
            val exists = memoryBox.all.any { normalizeFolderPath(it.folderPath) == normalizedFolderPath }
            if (exists) return@withContext true
            
            val placeholder = Memory(
                title = context.getString(R.string.memory_repository_folder_description_title),
                content = context.getString(R.string.memory_repository_folder_description_content, normalizedFolderPath),
                uuid = UUID.randomUUID().toString(),
                folderPath = normalizedFolderPath
            )
            val embedding = try {
                OnnxEmbeddingService.generateEmbedding(placeholder.content)
            } catch (_: Exception) {
                null
            }
            if (embedding != null) placeholder.embedding = embedding
            memoryBox.put(placeholder)
            true
        } catch (e: Exception) {
            com.twent.util.AppLogger.e("MemoryRepo", "Failed to create folder", e)
            false
        }
            }

    /**
     */
    suspend fun createMemory(title: String, content: String, contentType: String = "text/plain", source: String = "user_input", folderPath: String = ""): Memory? = withContext(Dispatchers.IO) {
        val memory = Memory(
            title = title,
            content = content,
            contentType = contentType,
            source = source,
            folderPath = normalizeFolderPath(folderPath)
        )
        val textForEmbedding = generateTextForEmbedding(memory)
        memory.embedding = OnnxEmbeddingService.generateEmbedding(textForEmbedding) ?: return@withContext null
        saveMemory(memory)
        addMemoryToIndex(memory)
        memory
    }

    /**
     */
    suspend fun updateMemory(
        memory: Memory,
        newTitle: String,
        newContent: String,
        newContentType: String = memory.contentType,
        newSource: String = memory.source,
        newCredibility: Float = memory.credibility,
        newImportance: Float = memory.importance,
        newFolderPath: String? = memory.folderPath,
        newTags: List<String>? = null // optionalwantupdatetaglist
    ): Memory? = withContext(Dispatchers.IO) {
        val hasOldEmbedding = memory.embedding != null && memory.embedding!!.vector.size == 100
        
        val contentChanged = memory.content != newContent
        val credibilityChanged = memory.credibility != newCredibility
        val importanceChanged = memory.importance != newImportance

        val needsReEmbedding = contentChanged || credibilityChanged || importanceChanged || hasOldEmbedding

        memory.apply {
            title = newTitle
            content = newContent
            contentType = newContentType
            source = newSource
            credibility = newCredibility
            importance = newImportance
            folderPath = normalizeFolderPath(newFolderPath)
        }

        val newEmbedding = if (needsReEmbedding) {
            val textForEmbedding = generateTextForEmbedding(memory)
            OnnxEmbeddingService.generateEmbedding(textForEmbedding) ?: memory.embedding
        } else {
            memory.embedding
        }
        memory.embedding = newEmbedding

        // updatetag
        if (newTags != null) {
            memory.tags.clear() // clearoldtag
            newTags.forEach { tagName ->
                // Find existing tag or create a new one
                val tag = tagBox.query(MemoryTag_.name.equal(tagName, QueryBuilder.StringOrder.CASE_SENSITIVE))
                    .build().findFirst() ?: MemoryTag(name = tagName).also { tagBox.put(it) }
                memory.tags.add(tag)
            }
        }

        memory.apply {
            this.updatedAt = java.util.Date()
        }

        memoryBox.put(memory)

        if (needsReEmbedding) {
            addMemoryToIndex(memory)
        }
        memory
    }

    /**
     * Merges multiple source memories into a single new memory, redirecting all links.
     */
    suspend fun mergeMemories(
        sourceTitles: List<String>,
        newTitle: String,
        newContent: String,
        newTags: List<String>,
        folderPath: String
    ): Memory? = withContext(Dispatchers.IO) {
        // Step 1: Find all unique source memories from the given titles.
        // Using a Set ensures that we handle each memory object only once, even if titles are duplicated.
        val sourceMemories = mutableSetOf<Memory>()
        for (title in sourceTitles.distinct()) {
            sourceMemories.addAll(findMemoriesByTitle(title))
        }

        // After finding all memories, check if we have enough to merge.
        if (sourceMemories.size < 2) {
            com.twent.util.AppLogger.w("MemoryRepo", "Merge requires at least two unique source memories to be found. Found: ${sourceMemories.size} from titles: ${sourceTitles.joinToString()}.")
            return@withContext null
        }

        var newMemory: Memory? = null
        try {
            store.runInTx {
                // 2. Create the new merged memory (without embedding yet)
                val mergedMemory = Memory(
            title = newTitle,
            content = newContent,
                    folderPath = normalizeFolderPath(folderPath),
                    source = "merged_from_problem_library"
                )
                memoryBox.put(mergedMemory) // Save to get an ID

                // 3. Add tags to the new memory
                newTags.forEach { tagName ->
                    val tag = tagBox.query(MemoryTag_.name.equal(tagName, QueryBuilder.StringOrder.CASE_SENSITIVE))
                        .build().findFirst() ?: MemoryTag(name = tagName).also { tagBox.put(it) }
                    mergedMemory.tags.add(tag)
                }
                memoryBox.put(mergedMemory)

                // 4. Collect all unique links and redirect them
                val allLinksToProcess = mutableSetOf<MemoryLink>()
                val sourceIdsSet = sourceMemories.map { it.id }.toSet()

                sourceMemories.forEach {
                    it.links.reset()
                    it.backlinks.reset()
                    allLinksToProcess.addAll(it.links)
                    allLinksToProcess.addAll(it.backlinks)
                }

                allLinksToProcess.forEach { link ->
                    if (link.source.targetId in sourceIdsSet) {
                        link.source.target = mergedMemory
                    }
                    if (link.target.targetId in sourceIdsSet) {
                        link.target.target = mergedMemory
                    }
                }
                linkBox.put(allLinksToProcess.toList())

                // 5. Delete old source memories
                memoryBox.removeByIds(sourceIdsSet.toList())

                newMemory = mergedMemory
            }

            // After the transaction, handle non-transactional parts
            newMemory?.let { memory ->
                // Generate and save embedding for the new memory
                val textForEmbedding = generateTextForEmbedding(memory)
                memory.embedding = OnnxEmbeddingService.generateEmbedding(textForEmbedding)
                memoryBox.put(memory)

                // Update vector index
                addMemoryToIndex(memory)
                for (mem in sourceMemories) {
                    removeMemoryFromIndex(mem)
                }
            }
        } catch (e: Exception) {
            com.twent.util.AppLogger.e("MemoryRepo", "Error during memory merge transaction.", e)
            return@withContext null
        }

        newMemory
    }

    /**
     */
    suspend fun deleteMemoryAndIndex(memoryId: Long): Boolean = withContext(Dispatchers.IO) {
        val memory = findMemoryById(memoryId) ?: return@withContext false
        removeMemoryFromIndex(memory)
        deleteMemory(memoryId)
    }

    /**
     */
    suspend fun deleteMemoriesByUuids(uuids: Set<String>): Boolean = withContext(Dispatchers.IO) {
        com.twent.util.AppLogger.d("MemoryRepo", "Attempting to delete memories with UUIDs: $uuids")
        if (uuids.isEmpty()) {
            com.twent.util.AppLogger.d("MemoryRepo", "UUID set is empty, nothing to delete.")
            return@withContext true
        }

        val builder = memoryBox.query()
        if (uuids.isNotEmpty()) {
            var finalCondition: QueryCondition<Memory> = Memory_.uuid.equal(uuids.first())
            uuids.drop(1).forEach { uuid ->
                finalCondition = finalCondition.or(Memory_.uuid.equal(uuid))
            }
            builder.apply(finalCondition)
        }
        val memoriesToDelete = builder.build().find()

        com.twent.util.AppLogger.d("MemoryRepo", "Found ${memoriesToDelete.size} memories to delete.")
        if (memoriesToDelete.isEmpty()) {
            return@withContext true
        }

        try {
            store.runInTx {
                val linkIdsToDelete = mutableSetOf<Long>()
                val chunkIdsToDelete = mutableSetOf<Long>()
                for (memory in memoriesToDelete) {
                    memory.links.reset()
                    memory.backlinks.reset()
                    memory.links.forEach { link -> linkIdsToDelete.add(link.id) }
                    memory.backlinks.forEach { link -> linkIdsToDelete.add(link.id) }

                    if (memory.isDocumentNode) {
                        memory.documentChunks.reset()
                        memory.documentChunks.forEach { chunk -> chunkIdsToDelete.add(chunk.id) }
                    }
                }
                com.twent.util.AppLogger.d("MemoryRepo", "Found ${linkIdsToDelete.size} unique links and ${chunkIdsToDelete.size} chunks to delete.")

                if (linkIdsToDelete.isNotEmpty()) {
                    linkBox.removeByIds(linkIdsToDelete)
                    com.twent.util.AppLogger.d("MemoryRepo", "Bulk-deleted ${linkIdsToDelete.size} links.")
                }
                if (chunkIdsToDelete.isNotEmpty()) {
                    chunkBox.removeByIds(chunkIdsToDelete)
                    com.twent.util.AppLogger.d("MemoryRepo", "Bulk-deleted ${chunkIdsToDelete.size} chunks.")
                }

                val memoryIdsToDelete = memoriesToDelete.map { it.id }
                memoryBox.removeByIds(memoryIdsToDelete)
                com.twent.util.AppLogger.d("MemoryRepo", "Bulk-deleted ${memoriesToDelete.size} memories.")
            }
            com.twent.util.AppLogger.d("MemoryRepo", "Transaction completed successfully.")
        } catch (e: Exception) {
            com.twent.util.AppLogger.e("MemoryRepo", "Error during bulk delete transaction.", e)
            return@withContext false
        }

        for (memory in memoriesToDelete) {
            removeMemoryFromIndex(memory)
            if (memory.isDocumentNode && memory.chunkIndexFilePath != null) {
                try {
                    val indexFile = File(memory.chunkIndexFilePath!!)
                    if (indexFile.exists() && indexFile.delete()) {
                         com.twent.util.AppLogger.d("MemoryRepo", "Deleted chunk index file: ${indexFile.path}")
                    }
                } catch (e: Exception) {
                    com.twent.util.AppLogger.e("MemoryRepo", "Error deleting chunk index file for memory UUID ${memory.uuid}", e)
                }
            }
        }
        com.twent.util.AppLogger.d("MemoryRepo", "Removed memories from vector index and cleaned up chunk index files.")

        return@withContext true
    }

    // --- Graph Export ---

    /** Fetches all memories and their links, and converts them into a Graph data structure. */
    suspend fun getMemoryGraph(): Graph = withContext(Dispatchers.IO) {
        buildGraphFromMemories(memoryBox.all, null)
    }

    /**
     * Private helper to construct a graph from a specific list of memories. Ensures that edges are
     * only created if both source and target nodes are in the list.
     */
    private fun buildGraphFromMemories(memories: List<Memory>, currentFolderPath: String? = null): Graph {
        val memoryUuids = memories.map { it.uuid }.toSet()

        val nodes =
                memories.map { memory ->
                    Node(
                            id = memory.uuid,
                            label = memory.title,
                            color =
                                    if (memory.isDocumentNode) {
                                        Color(0xFF9575CD) // Purple for documents
                                    } else {
                                    when (memory.tags.firstOrNull()?.name) {
                                        "Person" -> Color(0xFF81C784) // Green
                                        "Concept" -> SteelLight // Blue
                                        else -> Color.LightGray
                                        }
                                    }
                    )
                }

        val edges = mutableListOf<Edge>()
        memories.forEach { memory ->
            memory.links.reset()
            memory.links.forEach { link ->
                val sourceMemory = link.source.target
                val targetMemory = link.target.target
                val sourceId = sourceMemory?.uuid
                val targetId = targetMemory?.uuid
                
                // Only add edges if both source and target are in the filtered list
                if (sourceId != null &&
                    targetId != null &&
                    sourceId in memoryUuids &&
                    targetId in memoryUuids
                ) {
                    val isCrossFolder = if (sourceMemory != null && targetMemory != null) {
                        val sourcePath = normalizeFolderPath(sourceMemory.folderPath) ?: context.getString(R.string.memory_uncategorized)
                        val targetPath = normalizeFolderPath(targetMemory.folderPath) ?: context.getString(R.string.memory_uncategorized)
                        sourcePath != targetPath
                    } else {
                        false
                    }
                    
                    edges.add(
                        Edge(
                            id = link.id,
                            sourceId = sourceId,
                            targetId = targetId,
                            label = link.type,
                            weight = link.weight,
                            isCrossFolderLink = isCrossFolder
                        )
                    )
                } else if (sourceId != null && targetId != null) {
                    // Log discarded edges for debugging
                    // com.twent.util.AppLogger.d("MemoryRepo", "Discarding edge: $sourceId -> $targetId
                    // (Not in filtered list)")
                }
            }
        }
        com.twent.util.AppLogger.d(
                "MemoryRepo",
                "Built graph with ${nodes.size} nodes and ${edges.distinct().size} edges."
        )
        return Graph(nodes = nodes, edges = edges.distinct())
    }

    /**
     */
    suspend fun deleteFolder(folderPath: String) {
        withContext(Dispatchers.IO) {
            val normalizedTarget = normalizeFolderPath(folderPath)
            val memories = if (normalizedTarget == null || folderPath == context.getString(R.string.memory_uncategorized)) {
                memoryBox.all.filter { normalizeFolderPath(it.folderPath) == null }
            } else {
                memoryBox.all.filter { normalizeFolderPath(it.folderPath) == normalizedTarget }
            }
            memories.forEach { memory ->
                memory.folderPath = null
                memoryBox.put(memory)
            }
            com.twent.util.AppLogger.d("MemoryRepo", "Deleted folder '$folderPath', moved ${memories.size} memories to uncategorized")
        }
    }

    /**
     */
    suspend fun exportMemoriesToJson(): String = withContext(Dispatchers.IO) {
        val memories = memoryBox.query(Memory_.isDocumentNode.equal(false)).build().find()
        
        val serializableMemories = memories.map { memory ->
            // gettagname
            memory.tags.reset()
            val tagNames = memory.tags.map { it.name }
            
            SerializableMemory(
                uuid = memory.uuid,
                title = memory.title,
                content = memory.content,
                contentType = memory.contentType,
                source = memory.source,
                credibility = memory.credibility,
                importance = memory.importance,
                folderPath = memory.folderPath,
                createdAt = memory.createdAt,
                updatedAt = memory.updatedAt,
                tagNames = tagNames
            )
        }
        
        val memoryUuids = memories.map { it.uuid }.toSet()
        val serializableLinks = mutableListOf<SerializableLink>()
        
        memories.forEach { memory ->
            memory.links.reset()
            memory.links.forEach { link ->
                val sourceUuid = link.source.target?.uuid
                val targetUuid = link.target.target?.uuid
                
                if (sourceUuid != null && targetUuid != null && 
                    sourceUuid in memoryUuids && targetUuid in memoryUuids) {
                    serializableLinks.add(
                        SerializableLink(
                            sourceUuid = sourceUuid,
                            targetUuid = targetUuid,
                            type = link.type,
                            weight = link.weight,
                            description = link.description
                        )
                    )
                }
            }
        }
        
        // createexportdata
        val exportData = MemoryExportData(
            memories = serializableMemories,
            links = serializableLinks.distinct(), // 
            exportDate = Date(),
            version = "1.0"
        )
        
        val json = Json { 
            prettyPrint = true
            ignoreUnknownKeys = true
        }
        json.encodeToString(exportData)
    }
    
    /**
     */
    suspend fun importMemoriesFromJson(
        jsonString: String,
        strategy: ImportStrategy = ImportStrategy.SKIP
    ): MemoryImportResult = withContext(Dispatchers.IO) {
        val json = Json { 
            ignoreUnknownKeys = true
        }
        
        try {
            val exportData = json.decodeFromString<MemoryExportData>(jsonString)
            
            var newCount = 0
            var updatedCount = 0
            var skippedCount = 0
            val uuidMap = mutableMapOf<String, Memory>() // oldUUID -> newMemoryobject
            
            exportData.memories.forEach { serializableMemory ->
                val existingMemory = memoryBox.query(Memory_.uuid.equal(serializableMemory.uuid))
                    .build().findFirst()
                
                when {
                    existingMemory != null && strategy == ImportStrategy.SKIP -> {
                        skippedCount++
                        uuidMap[serializableMemory.uuid] = existingMemory
                    }
                    
                    existingMemory != null && strategy == ImportStrategy.UPDATE -> {
                        existingMemory.apply {
                            title = serializableMemory.title
                            content = serializableMemory.content
                            contentType = serializableMemory.contentType
                            source = serializableMemory.source
                            credibility = serializableMemory.credibility
                            importance = serializableMemory.importance
                            folderPath = normalizeFolderPath(serializableMemory.folderPath)
                            updatedAt = Date()
                        }
                        memoryBox.put(existingMemory)
                        updatedCount++
                        uuidMap[serializableMemory.uuid] = existingMemory
                        
                        // updatetag
                        updateMemoryTags(existingMemory, serializableMemory.tagNames)
                    }
                    
                    else -> {
                        val newMemory = createMemoryFromSerializable(
                            serializableMemory,
                            strategy == ImportStrategy.CREATE_NEW
                        )
                        newCount++
                        uuidMap[serializableMemory.uuid] = newMemory
                    }
                }
            }
            
            var newLinksCount = 0
            exportData.links.forEach { serializableLink ->
                val sourceMemory = uuidMap[serializableLink.sourceUuid]
                val targetMemory = uuidMap[serializableLink.targetUuid]
                
                if (sourceMemory != null && targetMemory != null) {
                    val existingLink = sourceMemory.links.find { link ->
                        link.target.target?.id == targetMemory.id && 
                        link.type == serializableLink.type
                    }
                    
                    if (existingLink == null) {
                        val newLink = MemoryLink(
                            type = serializableLink.type,
                            weight = serializableLink.weight,
                            description = serializableLink.description
                        )
                        newLink.source.target = sourceMemory
                        newLink.target.target = targetMemory
                        sourceMemory.links.add(newLink)
                        memoryBox.put(sourceMemory)
                        newLinksCount++
                    }
                }
            }
            
            com.twent.util.AppLogger.d("MemoryRepo", "Import completed: $newCount new, $updatedCount updated, $skippedCount skipped, $newLinksCount links")
            
            MemoryImportResult(
                newMemories = newCount,
                updatedMemories = updatedCount,
                skippedMemories = skippedCount,
                newLinks = newLinksCount
            )
            
        } catch (e: Exception) {
            com.twent.util.AppLogger.e("MemoryRepo", "Failed to import memories", e)
            throw e
        }
    }
    
    /**
     */
    private fun createMemoryFromSerializable(
        serializable: SerializableMemory,
        forceNewUuid: Boolean
    ): Memory {
        val memory = Memory(
            uuid = if (forceNewUuid) UUID.randomUUID().toString() else serializable.uuid,
            title = serializable.title,
            content = serializable.content,
            contentType = serializable.contentType,
            source = serializable.source,
            credibility = serializable.credibility,
            importance = serializable.importance,
            folderPath = normalizeFolderPath(serializable.folderPath),
            createdAt = serializable.createdAt,
            updatedAt = serializable.updatedAt
        )
        
        memoryBox.put(memory)
        
        // addtag
        updateMemoryTags(memory, serializable.tagNames)
        
        return memory
    }
    
    /**
     * @param tagNames tagnamelist
     */
    private fun updateMemoryTags(memory: Memory, tagNames: List<String>) {
        memory.tags.clear()
        
        tagNames.forEach { tagName ->
            val tag = tagBox.query(MemoryTag_.name.equal(tagName)).build().findFirst()
                ?: MemoryTag(name = tagName).also { tagBox.put(it) }
            memory.tags.add(tag)
        }
        
        memoryBox.put(memory)
    }

}
