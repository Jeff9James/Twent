package com.twent.api.chat.brain

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.twent.util.AppLogger
import java.util.concurrent.TimeUnit

/**
 * Schedules [ProactiveFollowUpWorker] on a ~10-minute loop by chaining
 * one-time WorkRequests. WorkManager minimum periodic interval is 15m,
 * so we reschedule a 10m one-timer from inside the worker itself.
 *
 * App startup re-establishes the next tick if the chain was interrupted.
 */
object ProactiveFollowUpScheduler {

    private const val UNIQUE_WORK = "proactive_follow_up_chain"
    private const val TAG = "ProactiveFollowUpScheduler"
    private const val INTERVAL_MINUTES = 10L

    fun ensureScheduled(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiresStorageNotLow(true)
            .setRequiresBatteryNotLow(false)
            .build()

        val request = OneTimeWorkRequestBuilder<ProactiveFollowUpWorker>()
            .setInitialDelay(INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(
                UNIQUE_WORK,
                ExistingWorkPolicy.REPLACE,
                request
            )

        AppLogger.d(TAG, "Scheduled proactive evaluation in ${INTERVAL_MINUTES}m")
    }

    fun reschedule(context: Context) {
        ensureScheduled(context)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK)
        AppLogger.d(TAG, "Cancelled proactive evaluation")
    }
}
