package com.ai.assistance.operit.core.agentrun

import android.content.Context
import android.os.Environment
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * CRUD persistence for [AgentRun] records.
 *
 * Storage layout, mirroring [com.ai.assistance.operit.core.bots.BotRepository]:
 *
 * ```
 *   /sdcard/Download/Twent/agent_runs/
 *     ├─ <run-uuid-1>.json
 *     ├─ <run-uuid-2>.json
 *     └─ ...
 * ```
 *
 * Why JSON files (consistent with the bot persistence decision):
 * - Human-inspectable for debugging the calendar timeline.
 * - Per-run records are append-mostly — completed runs are written once and rarely
 *   edited. JSON file per run is a natural fit.
 * - No schema migrations to manage while run records are still being shaped (calendar
 *   timeline UI is a follow-on iteration).
 *
 * Why a separate store from BotRepository:
 * - Bots are user-authored config; runs are execution artifacts. Different lifecycles,
 *   different access patterns (bots: read-heavy; runs: write-on-complete + read-by-calendar).
 * - Run volumes will be higher than bot volumes. Keeping them in separate directories makes
 *   backups / cleanups surgical ("clear my run history" vs "delete all my bots").
 *
 * What this is NOT:
 * - A transcript store. The full conversation transcript stays in the per-chatId
 *   [com.ai.assistance.operit.api.chat.EnhancedAIService]. This store only carries the
 *   durable summary (status, final message, duration, timestamps, parent link).
 * - A queue / scheduler. Trigger dispatchers (WorkManager, HTTP server, MCP events) call
 *   [createRun] when they fire a bot. The calendar page queries [listRuns] for display.
 */
class AgentRunRepository private constructor(private val context: Context) {

    companion object {
        private const val TAG = "AgentRunRepository"
        private const val RUNS_DIR = "Twent/agent_runs"
        private const val RUN_FILE_EXT = ".json"

        @Volatile
        private var INSTANCE: AgentRunRepository? = null

        fun getInstance(context: Context): AgentRunRepository =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: AgentRunRepository(context.applicationContext).also { INSTANCE = it }
            }
    }

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _runUpdateEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val runUpdateEvents: SharedFlow<Unit> = _runUpdateEvents.asSharedFlow()

    private fun runsDirectory(): File {
        val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val runsDir = File(downloadDir, RUNS_DIR)
        if (!runsDir.exists()) runsDir.mkdirs()
        return runsDir
    }

    private fun runFile(runId: String): File = File(runsDirectory(), "$runId$RUN_FILE_EXT")

    /**
     * Persist a new run record. Called by trigger dispatchers when a bot fires and by
     * [com.ai.assistance.operit.core.agents.SubagentTools] when a subagent is spawned.
     */
    suspend fun createRun(run: AgentRun): Result<AgentRun> = withContext(Dispatchers.IO) {
        try {
            val file = runFile(run.runId)
            if (file.exists()) {
                return@withContext Result.failure(IllegalStateException("Run ${run.runId} already exists"))
            }
            writeAtomically(file, json.encodeToString(run))
            _runUpdateEvents.tryEmit(Unit)
            AppLogger.d(TAG, "Run created: ${run.runId} (bot=${run.botId}, depth=${run.depth})")
            Result.success(run)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to create run ${run.runId}", e)
            Result.failure(e)
        }
    }

    /**
     * Update an existing run — used to mark completion, set final message, change status.
     * Atomically replaces the on-disk record.
     */
    suspend fun updateRun(run: AgentRun): Result<AgentRun> = withContext(Dispatchers.IO) {
        try {
            val file = runFile(run.runId)
            if (!file.exists()) {
                return@withContext Result.failure(NoSuchFileException(file, reason = "run does not exist"))
            }
            writeAtomically(file, json.encodeToString(run))
            _runUpdateEvents.tryEmit(Unit)
            Result.success(run)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to update run ${run.runId}", e)
            Result.failure(e)
        }
    }

    /** Fetch a single run by id, or null if not found. */
    suspend fun getRunById(runId: String): Result<AgentRun?> = withContext(Dispatchers.IO) {
        runCatching {
            val file = runFile(runId)
            if (!file.exists()) return@withContext Result.success(null)
            Result.success(json.decodeFromString<AgentRun>(file.readText()))
        }.recoverCatching { e ->
            AppLogger.w(TAG, "Failed to read run $runId: ${e.message}")
            Result.success(null)
        }
    }

    /**
     * List runs. Optionally filtered by [botId]. Sorted by [AgentRun.startedAt] descending
     * (most recent first — the natural order for the calendar timeline).
     */
    suspend fun listRuns(botId: String? = null, limit: Int = 200): Result<List<AgentRun>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = runsDirectory()
                dir.listFiles { f -> f.isFile && f.name.endsWith(RUN_FILE_EXT) }
                    ?.mapNotNull { file ->
                        try {
                            json.decodeFromString<AgentRun>(file.readText())
                        } catch (e: Exception) {
                            AppLogger.w(TAG, "Skipping unreadable run file ${file.name}: ${e.message}")
                            null
                        }
                    }
                    ?.let { all ->
                        if (botId == null) all else all.filter { it.botId == botId }
                    }
                    ?.sortedByDescending { it.startedAt }
                    ?.take(limit)
                    ?: emptyList()
            }
        }

    /** Delete a run record. Currently used by tests + future "clear run history" UI. */
    suspend fun deleteRun(runId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val file = runFile(runId)
            val deleted = file.exists() && file.delete()
            if (deleted) _runUpdateEvents.tryEmit(Unit)
            Result.success(deleted)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to delete run $runId", e)
            Result.failure(e)
        }
    }

    private fun writeAtomically(target: File, contents: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(contents)
        if (!tmp.renameTo(target)) {
            target.writeText(contents)
            tmp.delete()
        }
    }

    private class NoSuchFileException(file: File, reason: String) :
        IOException("$reason: ${file.absolutePath}")
}
