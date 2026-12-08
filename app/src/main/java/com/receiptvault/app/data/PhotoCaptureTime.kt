package com.receiptvault.app.data

import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** A receipt's capture time as stored: the instant (`captured_at`) and the UTC offset at it (`captured_utc_offset_min`). */
data class CaptureTime(val instant: Instant, val utcOffsetMinutes: Int) {
    companion object {
        /** [instant] with [zone]'s UTC offset at that instant. */
        fun at(instant: Instant, zone: ZoneId): CaptureTime =
            CaptureTime(instant, zone.rules.getOffset(instant).totalSeconds / 60)
    }
}

/**
 * Interprets an imported photo's EXIF capture time. Pure Kotlin (plain JUnit); the tag strings come from
 * androidx.exifinterface.
 *
 * ExifInterface's own getDateTimeOriginal() is not used, because without an offset it silently treats the local
 * time as UTC.
 */
object PhotoCaptureTime {
    /** Times before this are a camera with an unset clock. */
    private val EARLIEST_PLAUSIBLE: Instant = Instant.parse("2000-01-01T00:00:00Z")

    /** Times later than the import plus this are implausible; it also covers any time-zone mismatch. */
    private val LATEST_AFTER_IMPORT: Duration = Duration.ofHours(48)

    /** The EXIF form `yyyy:MM:dd HH:mm:ss`, or `yyyy-MM-dd HH:mm:ss` (written by some apps and editors). */
    private val DATE_TIME = Regex("""(\d{4})([:-])(\d{2})\2(\d{2}) (\d{2}):(\d{2}):(\d{2})""")

    /** `+HH:MM` or `-HH:MM`. */
    private val OFFSET = Regex("""([+-])(\d{2}):(\d{2})""")

    /** At most ±14:00, the largest real UTC offsets. */
    private const val MAX_OFFSET_MINUTES = 14 * 60

    /**
     * The capture time of one photo from its `DateTimeOriginal` and `OffsetTimeOriginal` tags, or null when there
     * is no usable time (missing, blank, all-zero, malformed, or implausible).
     *
     * - With a valid offset, the local time is taken at that offset.
     * - Without one (or with an invalid one), it is taken in [zone], the phone's time zone at import, with that
     *   zone's rules for that date: a time in a daylight-saving gap moves forward by the gap, an ambiguous time
     *   takes the earlier offset.
     * - Before 2000-01-01, or later than [importTime] plus 48 hours: null.
     *
     * Sub-seconds are ignored.
     */
    fun parse(dateTimeOriginal: String?, offsetTimeOriginal: String?, zone: ZoneId, importTime: Instant): CaptureTime? {
        val local = parseLocalDateTime(dateTimeOriginal) ?: return null
        val offset = parseOffset(offsetTimeOriginal)
        val zoned = if (offset != null) local.atOffset(offset).toZonedDateTime() else ZonedDateTime.of(local, zone)
        val instant = zoned.toInstant()
        if (instant < EARLIEST_PLAUSIBLE || instant > importTime + LATEST_AFTER_IMPORT) return null
        return CaptureTime(instant, zoned.offset.totalSeconds / 60)
    }

    /**
     * A receipt's capture time from its pages' photo times (in page order; null for a page without one): the
     * earliest valid one, with that page's offset. When no page has one, the import time with the phone's current
     * offset, so `captured_at == added_at` ("no photo time was found").
     */
    fun forReceipt(pageTimes: List<CaptureTime?>, importTime: Instant, zone: ZoneId): CaptureTime =
        pageTimes.filterNotNull().minByOrNull { it.instant }
            ?: CaptureTime.at(importTime, zone)

    private fun parseLocalDateTime(value: String?): LocalDateTime? {
        // EXIF strings may carry trailing NULs or spaces.
        val text = value?.trim { it.isWhitespace() || it == '\u0000' } ?: return null
        val match = DATE_TIME.matchEntire(text) ?: return null
        val (year, _, month, day, hour, minute, second) = match.destructured
        return try {
            LocalDateTime.of(year.toInt(), month.toInt(), day.toInt(), hour.toInt(), minute.toInt(), second.toInt())
        } catch (e: DateTimeException) {
            // For example the all-zero "0000:00:00 00:00:00", month 13 or 31 November.
            null
        }
    }

    private fun parseOffset(value: String?): ZoneOffset? {
        val text = value?.trim { it.isWhitespace() || it == '\u0000' } ?: return null
        val match = OFFSET.matchEntire(text) ?: return null
        val (sign, hours, minutes) = match.destructured
        if (minutes.toInt() > 59) return null
        val total = hours.toInt() * 60 + minutes.toInt()
        if (total > MAX_OFFSET_MINUTES) return null
        return ZoneOffset.ofTotalSeconds((if (sign == "-") -total else total) * 60)
    }
}
