package com.ai.assistance.operit.core.bots

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.ai.assistance.operit.util.AppLogger
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * WorkManager wiring for SCHEDULED bots.
 *
 * For each bot with `TriggerSpec.Schedule(cronExpression, timezone)`:
 *  1. Compute the next fire time via [CronParser.nextFireMillis].
 *  2. Enqueue a [BotWorker] OneTimeWorkRequest with `setInitialDelay` set to the wait.
 *  3. After each fire, the bot can be re-scheduled by re-calling [scheduleBot] (which
 *     overwrites with the new computed next-fire). The BotWorker itself does NOT
 *     re-schedule — that keeps the worker idempotent and lets the caller decide schedule
 *     cadence at orchestration time.
 *
 * Why OneTimeWorkRequest instead of PeriodicWorkRequest:
 *  - WorkManager PeriodicWorkRequest requires a fixed interval (min 15 min).
 *  - Cron expressions can fire at arbitrary offsets (e.g., "9am Monday").
 *  - OneTimeWorkRequest with setInitialDelay matches any cron pattern, and chaining
 *    [scheduleBot] after each fire gives us periodic behavior.
 *
 * Unique work naming: `bot-schedule-<botId>`. Uses [ExistingWorkPolicy.REPLACE] so calling
 * [scheduleBot] for the same botId with a different cron overwrites the previous schedule
 * (which is what we want when the user edits a bot).
 */
object BotScheduler {

    private const val TAG = "BotScheduler"
    private const val WORK_NAME_PREFIX = "bot-schedule-"

    /**
     * Compute the next fire time for [bot] and enqueue a [BotWorker] to fire then. Idempotent
     * for the same botId — re-calling REPLACES the previously scheduled work.
     *
     * Returns true if the work was scheduled, false if the cron was unparseable (the bot
     * will simply not auto-fire; the user can edit it to a parseable cron).
     */
    fun scheduleBot(context: Context, bot: Bot): Boolean {
        val schedule = bot.triggerSpec as? TriggerSpec.Schedule ?: return false
        val tz = parseTimezone(schedule.timezone) ?: TimeZone.getDefault()
        val nextFire = CronParser.nextFireMillis(schedule.cronExpression, tz, System.currentTimeMillis())
            ?: run {
                AppLogger.w(TAG, "Bot ${bot.id} cron '${schedule.cronExpression}' not parseable; bot will not auto-fire")
                return false
            }
        val delayMs = (nextFire - System.currentTimeMillis()).coerceAtLeast(0L)

        val request = OneTimeWorkRequestBuilder<BotWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(BotWorker.KEY_BOT_ID to bot.id))
            .addTag(WORK_NAME_PREFIX + bot.id)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            WORK_NAME_PREFIX + bot.id,
            ExistingWorkPolicy.REPLACE,
            request,
        )
        AppLogger.d(TAG, "Scheduled bot ${bot.id} (${bot.name}) — next fire in ${delayMs}ms")
        return true
    }

    /**
     * Cancel any pending scheduled run for the given botId. Called on bot deletion.
     */
    fun cancelBot(context: Context, botId: String) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(WORK_NAME_PREFIX + botId)
        AppLogger.d(TAG, "Cancelled scheduled bot $botId")
    }

    /**
     * Rehydrate schedules for every SCHEDULED bot. Called once on app startup (see
     * OperitApplication) so that device reboots / app upgrades re-establish the schedule.
     */
    suspend fun rehydrateAll(context: Context) {
        val repository = BotRepository.getInstance(context)
        val bots = repository.getAllBots().getOrNull().orEmpty()
        var scheduled = 0
        var skipped = 0
        bots.forEach { bot ->
            if (bot.triggerType == TriggerType.SCHEDULED) {
                if (scheduleBot(context, bot)) scheduled++ else skipped++
            }
        }
        AppLogger.d(TAG, "Rehydrated $scheduled scheduled bots ($skipped skipped due to unparseable cron)")
    }

    private fun parseTimezone(id: String): TimeZone? = runCatching { TimeZone.getTimeZone(id) }.getOrNull()
        ?.takeIf { it.id == id || it.rawOffset != 0 || id == "GMT" }
}
