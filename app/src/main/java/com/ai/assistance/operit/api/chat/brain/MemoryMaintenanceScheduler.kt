package com.ai.assistance.operit.api.chat.brain

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/**
 * Schedules periodic memory maintenance via WorkManager.
 * 
 * - Periodic: every 6 hours to recompute decay scores and compress stale entries.
 * - One-time: can be triggered on-demand from a brain tool (tw_maintain).
 * 
 * Uses [ExistingPeriodicWorkPolicy.UPDATE] so that re-scheduling applies
 * new constraints without duplicating workers.
 */
object MemoryMaintenanceScheduler {

    private const val UNIQUE_PERIODIC_WORK_NAME = "memory_maintenance_periodic"
    private const val UNIQUE_ONE_TIME_WORK_NAME = "memory_maintenance_manual"

    /**
     * Enqueue the 6-hour periodic maintenance worker.
     * Idempotent — calling multiple times updates the existing worker.
     * Should be called once from Application.onCreate().
     */
    fun ensureScheduled(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiresStorageNotLow(true)
            .setRequiresBatteryNotLow(false) // memory maintenance is lightweight
            .build()

        val request = PeriodicWorkRequestBuilder<MemoryMaintenanceWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
    }

    /**
     * Cancel the periodic maintenance worker.
     */
    fun cancelScheduled(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(UNIQUE_PERIODIC_WORK_NAME)
    }

    /**
     * Trigger a one-shot maintenance run immediately.
     * Used by the tw_maintain brain tool for manual invocation.
     */
    fun enqueueManualRun(context: Context, force: Boolean = false) {
        val request = OneTimeWorkRequestBuilder<MemoryMaintenanceWorker>()
            .setInputData(workDataOf(MemoryMaintenanceWorker.KEY_FORCE to force))
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                UNIQUE_ONE_TIME_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
    }
}
