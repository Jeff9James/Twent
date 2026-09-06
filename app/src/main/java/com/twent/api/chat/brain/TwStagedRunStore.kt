package com.twent.api.chat.brain

import android.content.Context
import com.twent.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Staged operator runs — the answer to "Android can't drive UI in the background".
 *
 * Background (screen off, WorkManager): think, never touch. Foreground: act.
 * When a watch fires with ACT/ASK but the device can't drive UI right now, the
 * run is STAGED here instead of dropped: pending UI steps recorded on the
 * commitment scratchpad, executed when the user taps the notification or the
 * device is next in use. Tapping the notification deep-links with the staged
 * run id so the agent opens with the task pre-loaded.
 *
 * Persists to brain/staged_runs.json (JSON array). Statuses:
 * STAGED → RUNNING → DONE, or STAGED → CANCELLED.
 */
@Serializable
data class StagedRun(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val description: String = "",
    val watchId: String? = null,
    val status: String = STAGED,
    val attempts: Int = 0,
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val extra: Map<String, String> = emptyMap()
) {
    companion object {
        const val STAGED = "STAGED"
        const val RUNNING = "RUNNING"
        const val DONE = "DONE"
        const val CANCELLED = "CANCELLED"
    }
}

class TwStagedRunStore(private val context: Context) {

    companion object {
        private const val TAG = "TwStagedRunStore"
        private const val FILE_NAME = "staged_runs.json"

        @Volatile private var INSTANCE: TwStagedRunStore? = null
        fun getInstance(ctx: Context): TwStagedRunStore =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: TwStagedRunStore(ctx.applicationContext).also { INSTANCE = it }
            }

        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    }

    private val file: File by lazy { File(File(context.filesDir, "brain"), FILE_NAME) }
    private val mutex = Mutex()

    /** Stage a run; idempotent per watch — returns the existing open run if any. */
    suspend fun stage(title: String, description: String = "", watchId: String? = null, extra: Map<String, String> = emptyMap()): StagedRun =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val list = loadLocked().toMutableList()
                if (watchId != null) {
                    list.find { it.watchId == watchId && it.status == StagedRun.STAGED }?.let { return@withLock it }
                }
                val run = StagedRun(title = title, description = description, watchId = watchId, extra = extra)
                list.add(run)
                saveLocked(list)
                AppLogger.d(TAG, "Staged run: $title")
                run
            }
        }

    suspend fun getOpen(): List<StagedRun> = withContext(Dispatchers.IO) {
        mutex.withLock { loadLocked().filter { it.status == StagedRun.STAGED } }
    }

    suspend fun getById(id: String): StagedRun? = withContext(Dispatchers.IO) {
        mutex.withLock { loadLocked().find { it.id == id } }
    }

    suspend fun markRunning(id: String): StagedRun? = updateStatus(id, StagedRun.RUNNING, attempts = 1)
    suspend fun markDone(id: String): StagedRun? = updateStatus(id, StagedRun.DONE)
    suspend fun markCancelled(id: String, error: String? = null): StagedRun? = updateStatus(id, StagedRun.CANCELLED, error = error)

    private suspend fun updateStatus(id: String, status: String, attempts: Int = 0, error: String? = null): StagedRun? =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val list = loadLocked().toMutableList()
                val idx = list.indexOfFirst { it.id == id }
                if (idx < 0) return@withLock null
                val cur = list[idx]
                val updated = cur.copy(
                    status = status,
                    attempts = cur.attempts + attempts,
                    lastError = error ?: cur.lastError,
                    updatedAt = System.currentTimeMillis()
                )
                list[idx] = updated
                saveLocked(list)
                updated
            }
        }

    private fun loadLocked(): List<StagedRun> {
        if (!file.exists()) return emptyList()
        return try {
            val text = file.readText()
            if (text.isBlank()) emptyList() else json.decodeFromString<List<StagedRun>>(text)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to load staged runs", e)
            emptyList()
        }
    }

    private fun saveLocked(list: List<StagedRun>) {
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(list))
    }
}
