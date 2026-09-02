package com.twent.api.chat.brain

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.twent.util.AppLogger
import java.util.concurrent.TimeUnit

/**
 * Schedules [WatchEvaluatorWorker] every 15 min via WorkManager PeriodicWorkRequest.
 *
 * Why 15 min, not 30 or 60? WorkManager's minimum periodic interval is 15 min.
 * Combined with [ProactiveFollowUpWorker]'s 10-min chained one-shot, this gives
 * two layers:
 * - Chained 10-min ticker — low latency while app is alive
 * - Periodic 15-min ticker — survives kills/reboots (WorkManager persists it)
 *
 * Either ticker alone is idempotent (gate_history + 1h silence cooldown).
 * Together they guarantee Proactive's "the waiting is the hard part" — a
 * `If silent by Thursday, escalate` fires within ~10-15 min of deadline,
 * never up to 6h via [MemoryMaintenanceWorker].
 *
 * Call from [TwentApplication.onCreate] and after BOOT_COMPLETED.
 */
object WatchEvaluatorScheduler {

    private const val UNIQUE_PERIODIC_WORK_NAME = "watch_evaluator_periodic"
    private const val TAG = "WatchEvaluatorScheduler"

    fun ensureScheduled(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiresStorageNotLow(true)
            .setRequiresBatteryNotLow(false)
            .build()

        // Minimum 15 min — the periodic guarantee. 10-min chain provides the tighter bound while alive.
        val request = PeriodicWorkRequestBuilder<WatchEvaluatorWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .addTag("watch-evaluator")
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP, // don't reset backoff on every cold start
                request
            )

        AppLogger.d(TAG, "Watch evaluator scheduled (15 min periodic + 10 min chained)")
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(UNIQUE_PERIODIC_WORK_NAME)
        AppLogger.d(TAG, "Watch evaluator cancelled")
    }
}
