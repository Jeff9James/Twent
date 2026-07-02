package com.twent.api.chat.library

import android.content.Context
import com.twent.R
import com.twent.util.AppLogger
import com.twent.data.model.Memory
import com.twent.data.repository.MemoryRepository
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PROBLEM_LIBRARY_TOOL_TAG = "ProblemLibraryTool_Reg"

/**
 * @Deprecated This tool is part of a legacy system for simple problem-solution storage.
 * The new system uses ProblemLibrary to directly analyze conversations and build a knowledge graph
 * in MemoryRepository. This class is maintained for backward compatibility only.
 */
@Deprecated(
    "Use ProblemLibrary for knowledge graph creation instead.",
    ReplaceWith("MemoryRepository", "com.twent.data.repository.MemoryRepository")
)
class ProblemLibraryTool private constructor(private val context: Context) {
    companion object {
        private const val TAG = "ProblemLibraryTool"

        @Volatile private var INSTANCE: ProblemLibraryTool? = null

        @Deprecated("This tool is part of a legacy system.")
        fun getInstance(context: Context): ProblemLibraryTool {
            return INSTANCE
                    ?: synchronized(this) {
                        INSTANCE
                                ?: ProblemLibraryTool(context.applicationContext).also {
                                    INSTANCE = it
                                    AppLogger.d(TAG, "ProblemLibraryTool (Legacy) simpleinstancealreadycreate")
                                }
                    }
        }
    }

    @Deprecated("ProblemRecord is a legacy data structure. Use Memory objects directly.")
    data class ProblemRecord(
            val uuid: String,
            val query: String,
            val solution: String,
            val tools: List<String>,
            val summary: String = "",
            val timestamp: Long = System.currentTimeMillis()
    )

    private val memoryRepository = MemoryRepository(context, "default")

    private fun convertToMemory(record: ProblemRecord): Memory {
        return Memory(
                uuid = record.uuid,
                title = record.summary.ifEmpty { record.query.take(50) },
                content = context.getString(R.string.problem_library_question, record.query, record.solution),
                contentType = "text/plain",
                source = "problem_library_legacy", // Mark as legacy
                importance = 0.5f, // Lower importance for legacy data
                createdAt = Date(record.timestamp),
                updatedAt = Date(record.timestamp)
        )
    }

    private fun convertToProblemRecord(memory: Memory): ProblemRecord {
        val contentParts = memory.content.split("\n\n")
        val questionLabel = context.getString(R.string.problem_library_question_label)
        val solutionLabel = context.getString(R.string.problem_library_solution_label)

        val query =
                if (contentParts.isNotEmpty() && contentParts[0].startsWith(questionLabel)) {
                    contentParts[0].substringAfter(questionLabel).trim()
                } else {
                    memory.title
                }

        val solution =
                if (contentParts.size > 1 && contentParts[1].startsWith(solutionLabel)) {
                    contentParts[1].substringAfter(solutionLabel).trim()
                } else {
                    memory.content
                }

        val tools =
                memory.tags.filter { it.name.startsWith("tool:") }.map {
                    it.name.substringAfter("tool:")
                }

        return ProblemRecord(
                uuid = memory.uuid,
                query = query,
                solution = solution,
                tools = tools,
                summary = memory.title,
                timestamp = memory.createdAt.time
        )
    }

    @Deprecated("This method saves to a legacy data structure.")
    fun saveProblemRecord(record: ProblemRecord) {
        AppLogger.d(TAG, "[Legacy] startsaveissue, UUID: ${record.uuid}")
        kotlinx.coroutines.runBlocking {
            try {
                val memory = convertToMemory(record)
                AppLogger.d(TAG, "[Legacy] alreadywillProblemRecordconvertforMemoryobject")

                // saveMemory
                memoryRepository.saveMemory(memory)

                // addrelatedtag
                memoryRepository.addTagToMemory(memory, "ProblemLibrary_Legacy")
                AppLogger.d(TAG, "[Legacy] alreadyadd 'ProblemLibrary_Legacy' tag")

                record.tools.forEach { tool ->
                    memoryRepository.addTagToMemory(memory, "tool:$tool")
                }
                AppLogger.d(TAG, "[Legacy] alreadyfortooladdtag: ${record.tools.joinToString()}")

                AppLogger.d(TAG, "[Legacy] issuealreadysuccesssavetoMemorysystem: ${record.uuid}")
            } catch (e: Exception) {
                AppLogger.e(TAG, "[Legacy] saveissuefailed: ${e.message}", e)
            }
        }
    }

    @Deprecated("This method retrieves legacy data.")
    fun getAllProblemRecords(): List<ProblemRecord> {
        return kotlinx.coroutines.runBlocking {
            try {
                val memories = memoryRepository.searchMemories("ProblemLibrary_Legacy")
                memories.map { convertToProblemRecord(it) }
            } catch (e: Exception) {
                AppLogger.e(TAG, "get Legacy issuefailed: ${e.message}", e)
                emptyList()
            }
        }
    }

    @Deprecated("This search method uses a legacy data structure.")
    suspend fun searchProblemLibrary(query: String): List<ProblemRecord> =
            withContext(Dispatchers.IO) {
                try {
                    if (query.isBlank()) {
                        val memories = memoryRepository.searchMemories("ProblemLibrary_Legacy")
                        return@withContext memories.map { convertToProblemRecord(it) }
                    }

                    val memories = memoryRepository.searchMemories(query)

                    val filteredMemories =
                            memories.filter { memory ->
                                memory.tags.any { it.name == "ProblemLibrary_Legacy" }
                            }

                    return@withContext filteredMemories.map { convertToProblemRecord(it) }
                } catch (e: Exception) {
                    AppLogger.e(TAG, " Legacy issuefailed: ${e.message}", e)
                    emptyList()
                }
            }

    @Deprecated("This method deletes legacy data.")
    fun deleteProblemRecord(uuid: String): Boolean {
        return kotlinx.coroutines.runBlocking {
            try {
                val memory = memoryRepository.findMemoryByUuid(uuid)
                if (memory != null && memory.tags.any { it.name == "ProblemLibrary_Legacy" }) {
                    // deleteMemory
                    memoryRepository.deleteMemory(memory.id)
                    AppLogger.d(TAG, "Legacy issuealreadydelete: $uuid")
                    true
                } else {
                    AppLogger.w(TAG, "nottowantdelete Legacy issue: $uuid")
                    false
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "delete Legacy issuefailed: ${e.message}", e)
                false
            }
        }
    }

    @Deprecated("This query method is for a legacy tool.")
    suspend fun queryProblemLibrary(query: String): String =
            withContext(Dispatchers.IO) {
                try {
                    val searchResults = searchProblemLibrary(query).take(5) // mostmanyback5item

                    if (searchResults.isEmpty()) {
                        return@withContext context.getString(R.string.problem_library_no_legacy_found)
                    }

                    return@withContext formatProblemLibraryResults(searchResults)
                } catch (e: Exception) {
                    AppLogger.e(TAG, " Legacy issuefailed: ${e.message}", e)
                    context.getString(R.string.problem_library_query_error, e.message ?: "")
                }
            }

    private fun formatProblemLibraryResults(records: List<ProblemRecord>): String {
        val result = StringBuilder()
        result.appendLine(context.getString(R.string.problem_library_found_records, records.size))

        records.forEach { record ->
            result.appendLine("\nUUID: ${record.uuid}")

            if (record.summary.isNotEmpty()) {
                result.appendLine(context.getString(R.string.problem_library_summary, record.summary))
            } else {
                result.appendLine(context.getString(R.string.problem_library_query, record.query))
            }

            result.appendLine(
                context.getString(
                    R.string.problem_library_using_tool,
                    record.tools.joinToString(", ")
                )
            )

            result.appendLine(
                context.getString(
                    R.string.problem_library_time,
                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(Date(record.timestamp))
                )
            )
        }

        return result.toString()
    }
}
