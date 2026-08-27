package com.twent.api.chat.brain

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.twent.util.AppLogger

/**
 * Periodic proactive evaluation worker.
 *
 * This worker is intentionally a one-shot WorkRequest. After evaluating
 * follow-ups + contextual memory scan, it reschedules itself for another
 * run in 10 minutes via [ProactiveFollowUpScheduler.reschedule].
 *
 * App startup also calls [ProactiveFollowUpScheduler.ensureScheduled],
 * so the chain is re-established after reboot/upgrade/kill.
 */
class ProactiveFollowUpWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "ProactiveFollowUpWorker"
    }

    override suspend fun doWork(): Result {
        return try {
            TwProactiveEngine.evaluateContextual(applicationContext)
            ProactiveFollowUpScheduler.reschedule(applicationContext)
            Result.success()
        } catch (e: Throwable) {
            AppLogger.e(TAG, "Proactive evaluation failed", e)
            try {
                ProactiveFollowUpScheduler.reschedule(applicationContext)
            } catch (_: Throwable) {}
            Result.retry()
        }
    }
}
