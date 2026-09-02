package com.twent.api.chat.brain

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.twent.util.AppLogger

/**
 * Autonomous Instinct nudge — runs WITHOUT a user prompt.
 *
 * Thesis: "Memory provides the substrate, but genuine proactivity emerges from
 * the full stack: stateful memory + continuous event observation + explicit
 * commitment tracking + a risk-aware action policy. It requires a dynamic
 * sense of state differentials. So, while you're asleep if an email arrives,
 * the background engine digests it and notices a delta."
 *
 * This worker IS that background engine. Scheduled 60m periodic via
 * TwProactiveNudgeScheduler, it reads the consolidated state (projection +
 * ledger delta + watches + gate_history) and asks the LLM "what deserves
 * interruption right now?" At most 1 notification per tick; empty is
 * recorded as auditable SILENCE, not a silent drop.
 */
class TwProactiveNudgeWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object { private const val TAG = "TwProactiveNudgeWorker" }

    override suspend fun doWork(): Result {
        return try {
            AppLogger.d(TAG, "Instinct tick — autonomous delta evaluation")
            val count = TwProactiveNudgeEngine.evaluate(applicationContext)
            AppLogger.d(TAG, "Instinct tick done: nudges_notified=$count")
            Result.success()
        } catch (e: Throwable) {
            AppLogger.e(TAG, "Instinct tick failed", e)
            Result.retry()
        }
    }
}
