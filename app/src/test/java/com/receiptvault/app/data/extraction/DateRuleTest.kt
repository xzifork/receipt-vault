package com.receiptvault.app.data.extraction

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** [DateRule] and [Region] on invented receipts (with Android's own regional data). */
@RunWith(AndroidJUnit4::class)
class DateRuleTest {

    private val dayFirst = Region(isDayFirst = true, currency = "GBP", currencySign = "£")

    private fun date(paper: String, region: Region = US, capturedOn: LocalDate = SCANNED): String? {
        val reading = readPaper(paper, region = region, capturedOn = capturedOn)
        return reading.date?.let { if (reading.isDateUnsure) "$it?" else it }
    }

    @Test
    fun theRegionDecidesTheOrder() {
        assertEquals("2026-11-03", date("11/03/2026"))
        assertEquals("2026-03-11", date("11/03/2026", dayFirst))
        // Only one reading is a day.
        assertEquals("2026-10-25", date("25/10/2026"))
        assertEquals("2026-10-25", date("10/25/2026", dayFirst))
        assertTrue(Region.of(Locale.UK).isDayFirst)
        assertFalse(Region.of(Locale.US).isDayFirst)
        assertFalse(Region.of(Locale.JAPAN).isDayFirst)
    }

    @Test
    fun aContradiction_marksTheDate() {
        // The region's reading lies after the scan: the other one is taken.
        assertEquals("2026-11-12?", date("12/11/2026"))
        // Another currency than the region's is printed.
        assertEquals("2026-11-03?", date("11/03/2026\nTOTAL 5.00 €"))
        assertEquals("2026-11-03", date("11/03/2026\nTOTAL $5.00"))
        assertEquals("2026-11-03", date("11/03/2026\nTOTAL US$5.00"))
        // The other reading is days old, this one months.
        assertEquals("2026-06-11?", date("06/11/2026", capturedOn = LocalDate.of(2026, 11, 8)))
        assertEquals("2026-06-11", date("06/11/2026", capturedOn = LocalDate.of(2026, 11, 28)))
        // Both readings are offered.
        assertEquals(listOf("2026-11-03", "2026-03-11"), readPaper("11/03/2026").dates.map { it.value })
        // One reading alone cannot be contradicted.
        assertEquals("2026-10-25", date("25/10/2026\nTOTAL 5.00 €"))
        assertEquals("2026-05-05", date("05/05/2026\nTOTAL 5.00 €"))
    }

    @Test
    fun datesAfterTheScan_areNone() {
        assertNull(date("11/29/2026"))
        assertEquals("2026-11-28", date("11/28/2026"))
        assertNull(date("31/02/2026"))
        assertNull(date("Batch 01/01/1985"))
    }

    @Test
    fun monthNames() {
        assertEquals("2013-12-21", date("Dec.21'13"))
        assertEquals("2018-06-24", date("Jun 24 20:49:53 2018"))
        assertEquals("2018-10-05", date("0ct 5, 2018"))
        assertEquals("2018-07-05", date("Ju1 5, 2018"))
        assertEquals("2018-10-05", date("5 October 2018"))
        assertEquals("2018-10-05", date("05-OCT-18"))
        assertEquals("2018-10-05", date("Fri, October 5th, 2018"))
        // Month names leave nothing to doubt.
        assertEquals("2018-10-05", date("Oct 5, 2018\nTOTAL 5.00 €"))
    }

    @Test
    fun separatorsAndGluedTimes() {
        for (printed in listOf("10-25-2026", "10.25.2026", "10–25–2026", "10/25/26", "10/25/202614:26", "2026-10-25", "2026/10/25", "10 / 25 / 2026")) {
            assertEquals(printed, "2026-10-25", date(printed))
        }
        // Two kinds of separators are no date.
        assertNull(date("10/25-2026"))
    }

    @Test
    fun rowsThatOnlyLookLikeADate_areNone() {
        for (row in listOf("Unit 02-12/13", "Ref 4021-10-25-2026-88", "1234567890", "555-0188-20", "$10.25.26", "Table 10/25", "3.50 4.20 7.70")) {
            assertNull(row, date(row))
        }
    }

    @Test
    fun aDateBesideATimeOrTheWordDate_comesFirst_andReturnDatesLast() {
        assertEquals("2026-11-20", date("Since 10/01/2020\n11/20/2026 14:26"))
        assertEquals("2026-11-20", date("Lot 10/01/2026\nDate: 11/20/2026"))
        assertEquals("2026-11-20", date("Return by 11/25/2026\nExpires 11/26/2026 09:00\n11/20/2026"))
        assertEquals("2026-11-20", date("Card valid thru 11/25/2026\nPaid 11/20/2026"))
        // A date before an amount is an item's.
        assertEquals("2026-11-20", date("Paper of 11/19/2026 3.50\n11/20/2026"))
        // The only one is taken all the same.
        assertEquals("2026-11-25", date("Return by 11/25/2026"))
    }

    @Test
    fun aRegionWithoutACurrencyOfItsOwn_hasNone() {
        assertEquals(Region(isDayFirst = false, currency = "USD", currencySign = "$"), Region.of(Locale.US))
        assertEquals("CAD", Region.of(Locale.CANADA).currency)
        val none = Region.of(Locale.ENGLISH)
        assertNull(none.currency)
        assertFalse(none.isForeign("€"))
        // Three decimals cannot be stored.
        assertNull(Region.of(Locale.forLanguageTag("ar-KW")).currency)
        assertTrue(US.isForeign("€"))
        assertFalse(US.isForeign("US$"))
        assertFalse(US.isForeign("USD"))
        assertTrue(US.isForeign("CA$"))
    }
}
