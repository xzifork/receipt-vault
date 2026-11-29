package com.receiptvault.app.data.archive

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The archive's times (docs/plans/step-4-zip-export-restore.md, section 3.4): exact round trips, strict parsing. */
class TimeCodecTest {

    private fun millis(text: String) = Instant.parse(text).toEpochMilli()

    private fun assertRoundTrip(epochMillis: Long, offsetMinutes: Int, expected: String) {
        val text = TimeCodec.format(epochMillis, offsetMinutes)
        assertEquals(expected, text)
        assertEquals(TimeCodec.ParsedTime(epochMillis, offsetMinutes), TimeCodec.parse(text))
    }

    @Test
    fun roundTripsWithEveryKindOfOffset() {
        assertRoundTrip(millis("2026-11-20T23:41:07.123Z"), -300, "2026-11-20T18:41:07.123-05:00")
        assertRoundTrip(millis("2026-11-20T12:56:07.001Z"), 345, "2026-11-20T18:41:07.001+05:45")
        assertRoundTrip(millis("2026-11-20T04:41:07.999Z"), 840, "2026-11-20T18:41:07.999+14:00")
        assertRoundTrip(millis("2026-11-20T18:41:07.500Z"), 0, "2026-11-20T18:41:07.500Z")
        // Whole seconds keep their three fraction digits.
        assertRoundTrip(millis("2026-11-20T18:41:07Z"), 0, "2026-11-20T18:41:07.000Z")
        assertRoundTrip(millis("2026-11-20T18:41:07Z"), -720, "2026-11-20T06:41:07.000-12:00")
    }

    @Test
    fun roundTripsTheFirstAndLastYears() {
        assertRoundTrip(millis("0001-01-01T00:00:00Z"), 0, "0001-01-01T00:00:00.000Z")
        assertRoundTrip(millis("9999-12-31T23:59:59.999Z"), 0, "9999-12-31T23:59:59.999Z")
    }

    @Test
    fun formatUtcWritesZ() {
        assertEquals("2026-11-28T13:03:12.345Z", TimeCodec.formatUtc(millis("2026-11-28T13:03:12.345Z")))
    }

    @Test
    fun capturedAtGivesBackBothColumns() {
        // captured_at with its recorded offset carries captured_at and captured_utc_offset_min.
        val parsed = TimeCodec.parse("2026-11-03T18:22:05.000+09:00")!!
        assertEquals(millis("2026-11-03T09:22:05Z"), parsed.epochMillis)
        assertEquals(540, parsed.offsetMinutes)
    }

    @Test
    fun anImportWithoutPhotoTimeStaysEqual() {
        // captured_at == added_at to the millisecond (no photo time found) survives the round trip.
        val instant = millis("2026-11-28T13:03:12.345Z")
        val captured = TimeCodec.parse(TimeCodec.format(instant, 60))!!
        val added = TimeCodec.parse(TimeCodec.formatUtc(instant))!!
        assertEquals(captured.epochMillis, added.epochMillis)
    }

    @Test
    fun acceptsFewerFractionDigitsAndPlusZero() {
        assertEquals(millis("2026-11-20T18:41:07.100Z"), TimeCodec.parse("2026-11-20T18:41:07.1Z")!!.epochMillis)
        assertEquals(millis("2026-11-20T18:41:07.120Z"), TimeCodec.parse("2026-11-20T18:41:07.12Z")!!.epochMillis)
        assertEquals(millis("2026-11-20T18:41:07Z"), TimeCodec.parse("2026-11-20T18:41:07Z")!!.epochMillis)
        assertEquals(TimeCodec.ParsedTime(millis("2026-11-20T18:41:07Z"), 0), TimeCodec.parse("2026-11-20T18:41:07.000+00:00"))
        assertEquals(1080, TimeCodec.parse("2026-11-20T18:41:07.000+18:00")!!.offsetMinutes)
        assertEquals(-1080, TimeCodec.parse("2026-11-20T18:41:07.000-18:00")!!.offsetMinutes)
    }

    @Test
    fun rejectsEverythingElse() {
        listOf(
            "2026-11-20T18:41:07.000", // no offset
            "2026-11-20T18:41:07", // no offset
            "2026-11-20T18:41:07.0000Z", // four fraction digits (sub-millisecond)
            "2026-11-20T18:41:07.123456789Z",
            "2026-11-20T18:41:07.000+05:45:30", // offset seconds
            "2026-11-20T18:41:07.000+18:01", // beyond ±18:00
            "2026-11-20T18:41:07.000-19:00",
            "2026-11-20T18:41:07.000+05:60",
            "2026-11-20T18:41:07.000+0545", // offset without colon
            "2026-11-20T18:41:07.000+05", // short offset
            "2026-02-30T18:41:07.000Z", // a day that does not exist
            "2026-13-01T18:41:07.000Z",
            "2026-11-20T24:00:00.000Z",
            "2026-11-20T18:60:00.000Z",
            "2026-11-20T18:41:60.000Z", // no leap seconds
            "0000-01-01T00:00:00.000Z", // year 0
            "+12026-11-20T18:41:07.000Z",
            "26-11-20T18:41:07.000Z",
            "2026-11-20 18:41:07.000Z", // space instead of T
            "2026-11-20t18:41:07.000Z",
            "2026-11-20T18:41:07.000z",
            "2026-11-20T18:41:07.Z",
            " 2026-11-20T18:41:07.000Z",
            "2026-11-20T18:41:07.000Z ",
            "",
            "yesterday",
        ).forEach { assertNull(it, TimeCodec.parse(it)) }
    }

    @Test
    fun canFormatOnlyWhatTheFormatHolds() {
        assertTrue(TimeCodec.canFormat(millis("2026-11-20T18:41:07Z"), 840))
        assertTrue(TimeCodec.canFormat(millis("2026-11-20T18:41:07Z"), -1080))
        assertFalse(TimeCodec.canFormat(millis("2026-11-20T18:41:07Z"), 1081))
        assertFalse(TimeCodec.canFormat(millis("2026-11-20T18:41:07Z"), -1081))
        // Year 0 and year 10000 do not fit four digits.
        assertFalse(TimeCodec.canFormat(millis("0001-01-01T00:00:00Z") - 1, 0))
        assertFalse(TimeCodec.canFormat(millis("9999-12-31T23:59:59.999Z") + 1, 0))
        assertFalse(TimeCodec.canFormat(Long.MAX_VALUE, 0))
        assertFalse(TimeCodec.canFormat(Long.MIN_VALUE, 0))
        // The offset decides the local year: 9999-12-31T23:00Z is already year 10000 at +01:00.
        assertFalse(TimeCodec.canFormat(millis("9999-12-31T23:00:00Z"), 60))
    }
}
