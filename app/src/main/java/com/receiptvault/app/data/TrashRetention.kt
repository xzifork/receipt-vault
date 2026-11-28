package com.receiptvault.app.data

import java.time.Duration

/**
 * How long a receipt stays in the trash (owner decision: 30 days), in one place for the purge and both screens
 * (docs/plans/step-3c-trash.md, section 5.4). All times are UTC epoch milliseconds, so time zones and daylight saving
 * time do not matter: the 30 days are 30 × 24 hours from `deleted_at`, not calendar days.
 */
object TrashRetention {
    /** A receipt is deleted permanently once it has been in the trash this long. */
    val PERIOD: Duration = Duration.ofDays(30)

    private val periodMillis = PERIOD.toMillis()
    private val dayMillis = Duration.ofDays(1).toMillis()

    /** The newest `deleted_at` that is expired at [nowMillis]: [nowMillis] minus [PERIOD]. */
    fun cutoff(nowMillis: Long): Long = nowMillis - periodMillis

    /** Whether a receipt moved to the trash at [deletedAtMillis] is due for deletion at [nowMillis]. */
    fun isExpired(deletedAtMillis: Long, nowMillis: Long): Boolean = deletedAtMillis <= cutoff(nowMillis)

    /**
     * The days left until a receipt moved to the trash at [deletedAtMillis] is deleted: the remaining time rounded up
     * to whole days, clamped to 0…30. Just moved: 30. Half a day left: 1. Expired: 0 ("deleted permanently soon").
     * A `deleted_at` in the future (a clock that was ahead) still shows at most 30.
     */
    fun daysLeft(deletedAtMillis: Long, nowMillis: Long): Int {
        val remaining = deletedAtMillis + periodMillis - nowMillis
        if (remaining <= 0) return 0
        val days = (remaining - 1) / dayMillis + 1
        return days.coerceAtMost(PERIOD.toDays()).toInt()
    }
}
