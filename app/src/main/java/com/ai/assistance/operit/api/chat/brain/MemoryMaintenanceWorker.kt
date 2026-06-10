package com.ai.assistance.operit.api.chat.brain

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ai.assistance.operit.util.AppLogger

/**
 * WorkManager Worker for periodic memory maintenance:
 * - Recompute decay scores for all memories
 * - Identify low-score entries for consolidation
 * - Apply adaptive compression when memory count exceeds thresholds
 *
 * Scheduled via [MemoryMaintenanceScheduler] every 6 hours.
 * Runs on [Dispatchers.IO] via CoroutineWorker.
 */
class MemoryMaintenanceWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "MemoryMaintenanceWorker"
        const val KEY_FORCE = "force"
    }

    override suspend fun doWork(): Result {
        val force = inputData.getBoolean(KEY_FORCE, false)
        AppLogger.d(TAG, "Starting memory maintenance (force=$force)")

        return try {
            val memoryManager = TwMemoryManager.getInstance(applicationContext)

            // 1. Recompute decay scores for all memories and persist
            memoryManager.computeDecayScores(persist = true)

            // 2. Get the current memory state
            val brainMemory = memoryManager.loadMemory()
            val allMemories = brainMemory.memories
            val totalCount = allMemories.size
            val supersededCount = allMemories.count { it.supersededBy != null }
            val staleCount = allMemories.count {
                it.supersededBy == null && it.decayScore < 0.15f
            }

            // 3. Auto-compress if memory count is high
            var compressed = 0
            if (totalCount > 200) {
                compressed = memoryManager.compressMemories(maxEntries = 150)
                AppLogger.i(TAG, "Auto-compression: removed $compressed old memories")
            } else if (totalCount > 100 && staleCount > 20) {
                compressed = memoryManager.compressMemories(maxEntries = 80)
                AppLogger.i(TAG, "Light compression: removed $compressed stale memories")
            }

            // 4. If force flag or we performed any action, persist again
            if (force || compressed > 0) {
                memoryManager.saveMemory(brainMemory)
            }

            AppLogger.i(TAG,
                "Maintenance complete: $totalCount memories " +
                "($supersededCount superseded, $staleCount stale, $compressed removed)"
            )

            Result.success()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Memory maintenance failed", e)
            Result.failure()
        }
    }
}
