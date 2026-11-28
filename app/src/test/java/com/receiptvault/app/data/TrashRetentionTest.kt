package com.receiptvault.app.data

import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 30-day rule in UTC time: expiry at exactly 30 × 24 hours, and the days left rounded up and clamped. */
class TrashRetentionTest {

    private val day = Duration.ofDays(1).toMillis()
    private val period = Duration.ofDays(30).toMillis()
    private val movedAt = 1_795_000_000_000L

    @Test
    fun expiresAtExactlyThirtyDays_notOneMillisecondEarlier() {
        assertTrue(TrashRetention.isExpired(movedAt, movedAt + period))
        assertTrue(TrashRetention.isExpired(movedAt, movedAt + period + 1))
        assertFalse(TrashRetention.isExpired(movedAt, movedAt + period - 1))
        assertFalse(TrashRetention.isExpired(movedAt, movedAt))
        assertEquals(movedAt, TrashRetention.cutoff(movedAt + period))
    }

    @Test
    fun daysLeft_isThirtyRightAfterTheMove_roundsUp_andIsZeroOnceExpired() {
        assertEquals(30, TrashRetention.daysLeft(movedAt, movedAt))
        assertEquals(30, TrashRetention.daysLeft(movedAt, movedAt + 1))
        // 29.2 days left: 30.
        assertEquals(30, TrashRetention.daysLeft(movedAt, movedAt + (0.8 * day).toLong()))
        assertEquals(29, TrashRetention.daysLeft(movedAt, movedAt + day))
        assertEquals(12, TrashRetention.daysLeft(movedAt, movedAt + 18 * day))
        // Half a day left: 1.
        assertEquals(1, TrashRetention.daysLeft(movedAt, movedAt + period - day / 2))
        assertEquals(1, TrashRetention.daysLeft(movedAt, movedAt + period - 1))
        assertEquals(0, TrashRetention.daysLeft(movedAt, movedAt + period))
        assertEquals(0, TrashRetention.daysLeft(movedAt, movedAt + period + 400 * day))
    }

    @Test
    fun aDeletedAtInTheFuture_showsAtMostThirtyDays_andIsNotExpired() {
        assertEquals(30, TrashRetention.daysLeft(movedAt + 90 * day, movedAt))
        assertFalse(TrashRetention.isExpired(movedAt + 90 * day, movedAt))
    }

    @Test
    fun timeZonesAndDaylightSavingDoNotMatter_only24HourPeriodsCount() {
        // Moved at noon in Berlin before daylight saving time ends (25 Oct 2026), checked from other zones.
        val moved = LocalDateTime.parse("2026-10-20T12:00:00").atZone(ZoneId.of("Europe/Berlin")).toInstant()
        val exactly30Days = moved.plus(Duration.ofDays(30))
        // In Berlin, 30 × 24 hours later is 11:00 on the wall clock, not 12:00.
        assertEquals(
            LocalDateTime.parse("2026-11-19T11:00:00"),
            exactly30Days.atZone(ZoneId.of("Europe/Berlin")).toLocalDateTime(),
        )
        for (zone in listOf("Europe/Berlin", "America/Los_Angeles", "Asia/Kathmandu", "UTC")) {
            val now = exactly30Days.atZone(ZoneId.of(zone)).toInstant().toEpochMilli()
            assertTrue(zone, TrashRetention.isExpired(moved.toEpochMilli(), now))
            assertFalse(zone, TrashRetention.isExpired(moved.toEpochMilli(), now - 1))
            assertEquals(zone, 1, TrashRetention.daysLeft(moved.toEpochMilli(), now - 1))
        }
        // Noon on the wall clock 30 calendar days later is an hour too late to count as "exactly 30 days".
        val wallClockNoon = LocalDateTime.parse("2026-11-19T12:00:00").atZone(ZoneId.of("Europe/Berlin")).toInstant()
        assertEquals(0, TrashRetention.daysLeft(moved.toEpochMilli(), wallClockNoon.toEpochMilli()))
    }
}
