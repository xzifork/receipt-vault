package com.receiptvault.app.testutil

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** A fixed clock that tests move by hand (forward, or backward like a phone whose clock was wrong). */
class MutableClock(
    @Volatile var now: Instant,
    private val zone: ZoneId = ZoneOffset.UTC,
) : Clock() {
    override fun getZone(): ZoneId = zone
    override fun withZone(zone: ZoneId): Clock = MutableClock(now, zone)
    override fun instant(): Instant = now

    fun advance(duration: Duration) {
        now = now.plus(duration)
    }

    fun millis(value: Long = 0) = now.toEpochMilli() + value
}
