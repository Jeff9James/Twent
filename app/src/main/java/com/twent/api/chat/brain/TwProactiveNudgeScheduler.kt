package com.twent.api.chat.brain

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.twent.util.AppLogger
import java.util.concurrent.TimeUnit

/**
 * Schedules TwProactiveNudgeWorker — the autonomous nudge loop.
 *
 * Periodic: 60 min. WorkManager minimum is 15 min; 60 min balances
 * proactivity vs token cost. Every tick is LLM-driven and gate-audited
 * (including SILENCE). Survives reboot via TwentApplication.onCreate.
 *
 * Also exposes enqueueImmediate() for testing — triggers one tick within
 * ~10s without waiting for the periodic slot. Use via:
 *   adb shell am broadcast ... or call TwProactiveNudgeScheduler.enqueueImmediate(context)
 */
object TwProactiveNudgeScheduler {

    private const val UNIQUE_PERIODIC = "proactive_nudge_periodic"
    private const val UNIQUE_IMMEDIATE = "proactive_nudge_immediate"
    private const val TAG = "TwProactiveNudgeScheduler"

    fun ensureScheduled(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiresStorageNotLow(true)
            .setRequiresBatteryNotLow(false)
            .build()
        val request = PeriodicWorkRequestBuilder<TwProactiveNudgeWorker>(60, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .addTag("proactive-nudge")
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniquePeriodicWork(UNIQUE_PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        AppLogger.d(TAG, "Proactive nudge scheduled (60m periodic)")
    }

    fun enqueueImmediate(context: Context) {
        val request = OneTimeWorkRequestBuilder<TwProactiveNudgeWorker>()
            .addTag("proactive-nudge-immediate")
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(UNIQUE_IMMEDIATE, ExistingWorkPolicy.REPLACE, request)
        AppLogger.d(TAG, "Proactive nudge enqueued immediately")
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_PERIODIC)
        AppLogger.d(TAG, "Proactive nudge cancelled")
    }
}
