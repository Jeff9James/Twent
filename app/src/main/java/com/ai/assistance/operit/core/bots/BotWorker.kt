package com.ai.assistance.operit.core.bots

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ai.assistance.operit.core.agentrun.AgentRun
import com.ai.assistance.operit.core.agentrun.AgentRunExecutor
import com.ai.assistance.operit.core.agentrun.AgentRunStatus
import com.ai.assistance.operit.core.agentrun.AgentRunRepository
import com.ai.assistance.operit.util.AppLogger
import kotlinx.coroutines.flow.first

/**
 * WorkManager worker fired by [BotScheduler] when a SCHEDULED bot's cron expression matches
 * the current time. Loads the bot config from [BotRepository], spawns an [AgentRun], and
 * executes it via [AgentRunExecutor] (which persists start + completion to
 * [AgentRunRepository] so the Tasks page timeline reflects the run).
 *
 * If the bot was deleted between scheduling and firing, this worker is a no-op and succeeds.
 * If the bot's trigger type changed (e.g. to MANUAL), we skip the run and re-schedule
 * nothing — the [BotScheduler.rehydrateAll] call on the next app launch will reconcile.
 *
 * Key: [inputData] carries the botId. The worker is otherwise stateless — reloading config
 * fresh each fire means bot updates propagate immediately without needing WorkManager re-enqueue.
 */
class BotWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val botId = inputData.getString(KEY_BOT_ID)
        if (botId.isNullOrBlank()) {
            AppLogger.w(TAG, "BotWorker fired without botId in inputData")
            return Result.success()  // No retry — invalid input
        }

        val repository = BotRepository.getInstance(applicationContext)
        val bot = repository.getBotById(botId).getOrNull()
        if (bot == null) {
            AppLogger.d(TAG, "BotWorker: bot $botId no longer exists; skipping")
            return Result.success()
        }
        if (bot.triggerType != com.ai.assistance.operit.core.bots.TriggerType.SCHEDULED) {
            AppLogger.d(TAG, "BotWorker: bot $botId trigger changed to ${bot.triggerType}; skipping")
            return Result.success()
        }
        val schedule = bot.triggerSpec as? com.ai.assistance.operit.core.bots.TriggerSpec.Schedule
        if (schedule == null) {
            AppLogger.w(TAG, "BotWorker: bot $botId has SCHEDULED trigger but non-Schedule spec")
            return Result.success()
        }

        AppLogger.d(TAG, "BotWorker: firing bot ${bot.id} (${bot.name})")
        val run = AgentRun(
            botId = bot.id,
            initialMessage = bot.prompt,
            isSubTask = false,
        )
        val executor = AgentRunExecutor(applicationContext)
        return try {
            val result = executor.execute(run).first()
            AppLogger.d(TAG, "BotWorker: bot ${bot.id} completed in ${result.durationMs}ms")
            Result.success()
        } catch (e: Throwable) {
            AppLogger.e(TAG, "BotWorker: bot ${bot.id} failed", e)
            // Persist FAILED status (executor already does this in finally, but
            // ensure it even if execute() short-circuited).
            AgentRunRepository.getInstance(applicationContext).updateRun(
                run.copy(
                    status = AgentRunStatus.FAILED,
                    endedAt = System.currentTimeMillis(),
                ),
            )
            Result.retry()  // Will be re-attempted by WorkManager per its retry policy.
        }
    }

    companion object {
        private const val TAG = "BotWorker"
        const val KEY_BOT_ID = "bot_id"
    }
}
