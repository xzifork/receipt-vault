package com.receiptvault.app.data.archive

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * The one place that formats and parses the backup archive's times (docs/plans/step-4-zip-export-restore.md, section
 * 3.4). Pure Kotlin (plain JUnit tests).
 *
 * Format: ISO-8601 with exactly three fraction digits and an offset, `2026-11-20T18:41:07.000-05:00`; offset zero is
 * written `Z`. Years 0001–9999. Every value round-trips to the same epoch milliseconds, so `captured_at == added_at`
 * (an import without a photo time) stays exactly true after a restore.
 */
object TimeCodec {

    /** A parsed time: its instant in epoch milliseconds and the offset it was written with, in whole minutes. */
    data class ParsedTime(val epochMillis: Long, val offsetMinutes: Int)

    /** The largest offset the format holds (as `java.time.ZoneOffset`): ±18:00. */
    const val MAX_OFFSET_MINUTES = 18 * 60

    private val FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSXXX")

    /**
     * Strict: four-digit year, two-digit month, day, hour, minute and second, an optional fraction of one to three
     * digits (never a sub-millisecond part), then `Z` or `±HH:MM` (never offset seconds).
     */
    private val PATTERN = Regex(
        """(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(?:\.(\d{1,3}))?(Z|[+-]\d{2}:\d{2})""",
    )

    /** Whether [epochMillis] written with [offsetMinutes] fits the format (offset within ±18:00, year 0001–9999). */
    fun canFormat(epochMillis: Long, offsetMinutes: Int): Boolean {
        if (offsetMinutes < -MAX_OFFSET_MINUTES || offsetMinutes > MAX_OFFSET_MINUTES) return false
        val year = try {
            LocalDateTime.ofEpochSecond(
                Math.floorDiv(epochMillis, 1000L),
                0,
                ZoneOffset.ofTotalSeconds(offsetMinutes * 60),
            ).year
        } catch (e: DateTimeException) {
            return false
        }
        return year in 1..9999
    }

    /** [epochMillis] in UTC (`…Z`): for instants the app records without an offset. */
    fun formatUtc(epochMillis: Long): String = format(epochMillis, 0)

    /** [epochMillis] as local time with [offsetMinutes] (for `captured_at`, its own recorded offset). */
    fun format(epochMillis: Long, offsetMinutes: Int): String {
        require(canFormat(epochMillis, offsetMinutes)) { "Time $epochMillis with offset $offsetMinutes cannot be written" }
        return OffsetDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneOffset.ofTotalSeconds(offsetMinutes * 60))
            .format(FORMATTER)
    }

    /**
     * Parses [text] strictly, or returns null when it is not a valid time of the format: no offset, more than three
     * fraction digits, offset seconds, an offset beyond ±18:00, a date or time that does not exist (30 February,
     * hour 24), or any other deviation.
     */
    fun parse(text: String): ParsedTime? {
        val match = PATTERN.matchEntire(text) ?: return null
        val (year, month, day, hour, minute, second) = match.destructured
        val fraction = match.groupValues[7]
        val offsetText = match.groupValues[8]
        val offsetMinutes = parseOffsetMinutes(offsetText) ?: return null
        return try {
            val local = LocalDateTime.of(
                year.toInt(),
                month.toInt(),
                day.toInt(),
                hour.toInt(),
                minute.toInt(),
                second.toInt(),
                if (fraction.isEmpty()) 0 else fraction.padEnd(3, '0').toInt() * 1_000_000,
            )
            if (local.year < 1) return null
            val instant = local.toInstant(ZoneOffset.ofTotalSeconds(offsetMinutes * 60))
            ParsedTime(instant.toEpochMilli(), offsetMinutes)
        } catch (e: DateTimeException) {
            null
        } catch (e: ArithmeticException) {
            null
        }
    }

    private fun parseOffsetMinutes(text: String): Int? {
        if (text == "Z") return 0
        val sign = if (text[0] == '-') -1 else 1
        val hours = text.substring(1, 3).toInt()
        val minutes = text.substring(4, 6).toInt()
        if (minutes > 59) return null
        val total = hours * 60 + minutes
        if (total > MAX_OFFSET_MINUTES) return null
        return sign * total
    }
}
