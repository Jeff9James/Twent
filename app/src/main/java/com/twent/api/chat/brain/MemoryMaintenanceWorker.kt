package com.twent.api.chat.brain

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.twent.util.AppLogger
/**
 * WorkManager Worker for periodic memory maintenance (Task 6 — ledger + watch + purge):
 * - Recompute decay scores for all memories
 * - Evaluate watches against ledger (auditable gate, including silence)
 * - Purge low-decay payloads (keep provenance/digest)
 * - Recompute belief projection
 * - Adaptive compression when memory count exceeds thresholds
 *
 * Scheduled via [MemoryMaintenanceScheduler] every 6 hours.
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
            val ledgerStore = com.twent.api.chat.brain.ledger.TwLedgerStore.getInstance(applicationContext)
            val watchManager = TwWatchManager.getInstance(applicationContext)

            memoryManager.computeDecayScores(persist = true)

            val brainMemory = memoryManager.loadMemory()
            val allMemories = brainMemory.memories
            val totalCount = allMemories.size
            val supersededCount = allMemories.count { it.supersededBy != null }
            val staleCount = allMemories.count { it.supersededBy == null && it.decayScore < 0.15f }

            try {
                val commits = ledgerStore.readAll()
                val fires = watchManager.evaluate(commits)
                if (fires.isNotEmpty()) {
                    AppLogger.i(TAG, "Watch fires: ${fires.size} (silence=${fires.count { it.isSilenceFire }})")
                }
            } catch (e: Exception) {
                AppLogger.w(TAG, "Watch evaluation failed: ${e.message}")
            }

            var purged = 0
            for (m in allMemories.filter { it.supersededBy == null && it.decayScore < 0.12f && it.payloadDigest == null && it.scope != MemoryScopes.USER }.take(10)) {
                if (memoryManager.purgePayload(m.id)) purged++
            }
            if (purged > 0) AppLogger.i(TAG, "Purged $purged low-decay payloads (digests retained)")

            try {
                val proj = memoryManager.buildBeliefProjection(topK = 8)
                AppLogger.d(TAG, "Belief projection: ${proj.entries.size} entries ranked")
            } catch (e: Exception) {
                AppLogger.w(TAG, "Belief projection failed: ${e.message}")
            }

            var compressed = 0
            if (totalCount > 200) {
                compressed = memoryManager.compressMemories(maxEntries = 150)
                AppLogger.i(TAG, "Auto-compression: removed $compressed old memories")
            } else if (totalCount > 100 && staleCount > 20) {
                compressed = memoryManager.compressMemories(maxEntries = 80)
                AppLogger.i(TAG, "Light compression: removed $compressed stale memories")
            }

            if (force || compressed > 0) {
                memoryManager.saveMemory(brainMemory)
            }

            AppLogger.i(TAG,
                "Maintenance complete: $totalCount memories " +
                "($supersededCount superseded, $staleCount stale, $compressed removed, $purged purged)"
            )

            Result.success()
        } catch (e: Exception) {
            AppLogger.e(TAG, "Memory maintenance failed", e)
            Result.failure()
        }
    }
}
