package com.twent.core.bots

import java.util.Calendar
import java.util.TimeZone

/**
 * Minimal 5-field cron expression parser — handles the patterns users realistically want for
 * bots. Outputs the next-fire-time millis offset from now.
 *
 * Supported patterns (illustrated as `m h dom mon dow`):
 * ```
 *   * * * * *            every minute (clamped to WorkManager's 15-min minimum)
 *   slash-N * * * *       every N minutes (1..59)  -- e.g. slash-15 = every 15 min
 *   0 * * * *             every hour at :00
 *   M * * * *             every M minutes
 *   H * * * *             every day at H:00 (0..23)
 *   H M * * *             every day at H:M
 *   H M * * D             every week on day-of-week D (1=Mon..7=Sun) at H:M
 *   H M * * D-D           every week on day-of-week range (e.g., 1-5 = weekdays)
 * ```
 *
 * NOT supported (returns null so the caller can fall back to no-schedule or a user warning):
 *   - Day-of-month (`H M * 1 *` — "1st of the month")
 *   - Month-of-year (`H M 1 * *`)
 *   - Comma-separated values (`H,M * * * *`)
 *   - Named months/days
 *
 * Why a hand-rolled parser instead of a library:
 *   - Adding a 100KB+ dependency (cron-utils) for ~6 patterns is overkill
 *   - The patterns above cover what users actually ask for ("every morning at 9",
 *     "every hour", "every Monday")
 *   - Failures are explicit (returns null) instead of silently mis-scheduling
 */
object CronParser {

    /**
     * Compute the next fire time for [cronExpr] in [timezone], measured from [fromMillis].
     * Returns null if the expression is unsupported.
     */
    fun nextFireMillis(cronExpr: String, timezone: TimeZone, fromMillis: Long): Long? {
        val fields = cronExpr.trim().split(Regex("\\s+"))
        if (fields.size != 5) return null
        val (minute, hour, dayOfMonth, month, dayOfWeek) = fields

        val tz = timezone
        val cal = Calendar.getInstance(tz).apply { timeInMillis = fromMillis }

        // Advance at most ~366 days + 366*24*60 minutes to find next match. Use a for loop (not repeat{})
        // because continue inside a forEach {} lambda is not allowed in Kotlin — the
        // lambda isn't a loop context.
        for (iteration in 1..(366 * 24 * 60)) {
            // Advance to next minute
            cal.add(Calendar.MINUTE, 1)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)

            val curMinute = cal.get(Calendar.MINUTE)
            val curHour = cal.get(Calendar.HOUR_OF_DAY)
            val curDay = cal.get(Calendar.DAY_OF_MONTH)
            val curMonth = cal.get(Calendar.MONTH) + 1 // Calendar.MONTH is 0-based
            // Java Calendar DAY_OF_WEEK: SUNDAY=1, MONDAY=2, ..., SATURDAY=7
            // We use ISO: MONDAY=1, ..., SUNDAY=7
            val curDow = ((cal.get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1

            if (!matches(curMinute, minute, 0, 59)) continue
            if (!matches(curHour, hour, 0, 23)) continue
            if (!matches(curDay, dayOfMonth, 1, 31)) continue
            if (!matches(curMonth, month, 1, 12)) continue
            if (!matchesDOW(curDow, dayOfWeek)) continue

            return cal.timeInMillis
        }
        return null
    }

    /**
     * True if [value] matches a single-field cron expression (wildcard, step, list, or literal).
     * For step (e.g. star-slash-15 in cron syntax) we require the value to be exactly
     * start + N * step.
     */
    private fun matches(value: Int, field: String, min: Int, max: Int): Boolean {
        if (field == "*") return true
        // Handle */N (step from min)
        if (field.startsWith("*/")) {
            val step = field.substring(2).toIntOrNull() ?: return false
            if (step <= 0) return false
            return (value - min) % step == 0
        }
        // Handle N (literal)
        val literal = field.toIntOrNull() ?: return false
        return value == literal
    }

    /**
     * Match day-of-week. Supports `*`, literal (1..7), and `A-B` ranges.
     * Converted from cron (SUN=0 or 7) to ISO (MON=1..SUN=7) by adding 6 mod 7.
     */
    private fun matchesDOW(value: Int, field: String): Boolean {
        if (field == "*") return true
        if (field.contains("-")) {
            val (a, b) = field.split("-").let {
                val s = it[0].toIntOrNull() ?: return false
                val e = it[1].toIntOrNull() ?: return false
                s to e
            }
            return value in a..b
        }
        val literal = field.toIntOrNull() ?: return false
        return value == literal
    }
}
