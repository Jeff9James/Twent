package com.twent.api.chat.brain

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.twent.util.AppLogger

/**
 * Dedicated Watch evaluator — 100% Proactive: continuous attention, not piggyback.
 *
 * PeriodicWorkRequest (15 min, minimum WorkManager interval) guarantees that
 * silence watches fire even if the 10-min chain [ProactiveFollowUpWorker] is
 * killed by the OS. Both workers call [TwProactiveEngine.evaluateContextual]
 * which is idempotent via gate_history + lastNotifiedAt cooldown.
 *
 * Survives reboot via [WatchEvaluatorScheduler.ensureScheduled] in [TwentApplication.onCreate].
 */
class WatchEvaluatorWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "WatchEvaluatorWorker"
    }

    override suspend fun doWork(): Result {
        return try {
            AppLogger.d(TAG, "Watch tick — evaluating ledger against watches")
            TwProactiveEngine.evaluateContextual(applicationContext)
            Result.success()
        } catch (e: Throwable) {
            AppLogger.e(TAG, "Watch evaluation failed", e)
            Result.retry()
        }
    }
}
