package com.receiptvault.app.data

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Plain JUnit: an imported photo's capture time (docs/plans/step-3a-gallery-import.md, section 5.3). */
class PhotoCaptureTimeTest {

    private val importTime = Instant.parse("2026-11-27T14:03:00.123Z")
    private val paris = ZoneId.of("Europe/Paris")

    private fun parse(dateTime: String?, offset: String? = null, zone: ZoneId = paris, import: Instant = importTime) =
        PhotoCaptureTime.parse(dateTime, offset, zone, import)

    private fun time(instant: String, offsetMinutes: Int) = CaptureTime(Instant.parse(instant), offsetMinutes)

    @Test
    fun bothDateForms_giveTheSameResult() {
        val exifForm = parse("2026:11:03 18:22:05", "+09:00")
        val dashForm = parse("2026-11-03 18:22:05", "+09:00")
        assertEquals(time("2026-11-03T09:22:05Z", 540), exifForm)
        assertEquals(exifForm, dashForm)
        // Without an offset too.
        assertEquals(parse("2026:11:03 18:22:05"), parse("2026-11-03 18:22:05"))
    }

    @Test
    fun withOffset_theLocalTimeIsTakenAtThatOffset() {
        assertEquals(time("2026-11-03T09:22:05Z", 540), parse("2026:11:03 18:22:05", "+09:00"))
        assertEquals(time("2026-11-03T23:52:05Z", -330), parse("2026:11:03 18:22:05", "-05:30"))
        assertEquals(time("2026-11-03T18:22:05Z", 0), parse("2026:11:03 18:22:05", "+00:00"))
        assertEquals(time("2026-11-03T04:22:05Z", 840), parse("2026:11:03 18:22:05", "+14:00"))
        assertEquals(time("2026-11-04T06:22:05Z", -720), parse("2026:11:03 18:22:05", "-12:00"))
        // The offset wins over the phone's zone.
        assertEquals(time("2026-11-03T09:22:05Z", 540), parse("2026:11:03 18:22:05", "+09:00", ZoneId.of("America/New_York")))
    }

    @Test
    fun withoutOffset_theLocalTimeIsTakenInThePhonesZone() {
        // Paris in November is UTC+1; in July UTC+2 (that date's rules, not today's).
        assertEquals(time("2026-11-03T17:22:05Z", 60), parse("2026:11:03 18:22:05"))
        assertEquals(time("2026-07-03T16:22:05Z", 120), parse("2026:07:03 18:22:05"))
        assertEquals(time("2026-11-03T23:22:05Z", -300), parse("2026:11:03 18:22:05", zone = ZoneId.of("America/New_York")))
        // The stored local date and time equals the clock reading recorded in the photo.
        val stored = parse("2026:11:03 18:22:05")!!
        assertEquals(
            "2026-11-03T18:22:05",
            stored.instant.atOffset(java.time.ZoneOffset.ofTotalSeconds(stored.utcOffsetMinutes * 60))
                .toLocalDateTime().toString(),
        )
    }

    @Test
    fun withoutOffset_aTimeInTheDaylightSavingGap_movesForwardByTheGap() {
        // Paris skipped 02:00-03:00 on 2026-03-29: 02:30 does not exist and becomes 03:30 (UTC+2).
        assertEquals(time("2026-03-29T01:30:00Z", 120), parse("2026:03:29 02:30:00"))
    }

    @Test
    fun withoutOffset_anAmbiguousTime_takesTheEarlierOffset() {
        // Paris repeated 02:00-03:00 on 2026-10-25: 02:30 is taken at the earlier offset, summer time (UTC+2).
        assertEquals(time("2026-10-25T00:30:00Z", 120), parse("2026:10:25 02:30:00"))
    }

    @Test
    fun invalidOffset_isTreatedAsMissing() {
        val withoutOffset = parse("2026:11:03 18:22:05")
        for (offset in listOf("", " ", "+9:00", "09:00", "+09:60", "+14:30", "-15:00", "+0900", "Z", "+09:00:00", "abc")) {
            assertEquals("offset '$offset'", withoutOffset, parse("2026:11:03 18:22:05", offset))
        }
    }

    @Test
    fun blankZeroMalformedAndOutOfRangeDates_giveNoTime() {
        val invalid = listOf(
            null,
            "",
            "   ",
            "0000:00:00 00:00:00",
            "    :  :     :  :  ",
            "2026:11:03",
            "18:22:05",
            "2026:11:03T18:22:05",
            "2026/11/03 18:22:05",
            "2026:11-03 18:22:05",
            "2026:11:03 18:22",
            "26:11:03 18:22:05",
            "2026:13:03 18:22:05",
            "2026:11:31 18:22:05",
            "2026:02:29 18:22:05",
            "2026:11:03 24:00:00",
            "2026:11:03 18:60:05",
            "2026:11:03 18:22:60",
            "garbage",
        )
        for (value in invalid) {
            assertNull("'$value'", parse(value))
            assertNull("'$value' with offset", parse(value, "+09:00"))
        }
    }

    @Test
    fun trailingNulsAndSpaces_areIgnored() {
        assertEquals(parse("2026:11:03 18:22:05", "+09:00"), parse("2026:11:03 18:22:05\u0000", "+09:00\u0000 "))
    }

    @Test
    fun implausibleTimes_giveNoTime() {
        // Before 2000: a camera with an unset clock.
        assertNull(parse("1999:12:31 23:59:59", "+00:00"))
        assertNull(parse("1970:01:01 00:00:00"))
        assertEquals(time("2000-01-01T00:00:00Z", 0), parse("2000:01:01 00:00:00", "+00:00"))
        // Later than the import time plus 48 hours.
        assertEquals(time("2026-11-29T14:03:00Z", 0), parse("2026:11:29 14:03:00", "+00:00"))
        assertNull(parse("2026:11:29 14:03:01", "+00:00"))
        assertNull(parse("2030:01:01 00:00:00"))
    }

    @Test
    fun severalPages_theEarliestValidTimeWithItsOwnOffset() {
        val pages = listOf(
            null,
            time("2026-11-03T09:22:05Z", 540),
            time("2026-11-02T20:00:00Z", -300),
            time("2026-11-03T08:00:00Z", 60),
        )
        assertEquals(time("2026-11-02T20:00:00Z", -300), PhotoCaptureTime.forReceipt(pages, importTime, paris))
        // A single page.
        assertEquals(pages[1], PhotoCaptureTime.forReceipt(listOf(pages[1]), importTime, paris))
    }

    @Test
    fun noValidTime_theImportTimeWithTheCurrentOffset() {
        assertEquals(CaptureTime(importTime, 60), PhotoCaptureTime.forReceipt(listOf(null, null), importTime, paris))
        assertEquals(CaptureTime(importTime, 60), PhotoCaptureTime.forReceipt(emptyList(), importTime, paris))
        val kathmandu = ZoneId.of("Asia/Kathmandu")
        assertEquals(CaptureTime(importTime, 345), PhotoCaptureTime.forReceipt(listOf(null), importTime, kathmandu))
    }
}
