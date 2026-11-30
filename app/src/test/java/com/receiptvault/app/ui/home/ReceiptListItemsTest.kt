package com.receiptvault.app.ui.home

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

/** The list's month headers and day stubs (docs/plans/step-4b-ui-polish.md, sections 2.3 and 6.3). */
class ReceiptListItemsTest {

    private val berlin = ZoneId.of("Europe/Berlin")

    private fun row(id: Long, instant: String) =
        ReceiptRow(id = id, uuid = "uuid-$id", capturedAtMillis = Instant.parse(instant).toEpochMilli(), pageCount = 1, thumbnail = null)

    /** A compact picture of the items: "M:2026-11" for a header, "R<id>:<F|C><day>" for a row. */
    private fun shape(items: List<HomeListItem>): List<String> = items.map { item ->
        when (item) {
            is HomeListItem.MonthHeader -> "M:${item.yearMonth}"
            is HomeListItem.Receipt -> "R${item.row.id}:${if (item.dayStub == DayStub.FIRST) "F" else "C"}${item.dayOfMonth}"
        }
    }

    @Test
    fun monthHeaders_firstAndContinuationDays_inAFixedZone() {
        val rows = listOf(
            row(6, "2026-11-28T17:42:00Z"),
            row(5, "2026-11-26T11:05:00Z"),
            row(4, "2026-11-26T07:17:00Z"),
            row(3, "2026-11-21T13:02:00Z"),
            row(2, "2026-10-17T09:20:00Z"),
            row(1, "2026-10-17T06:00:00Z"),
        )
        assertEquals(
            listOf("M:2026-11", "R6:F28", "R5:F26", "R4:C26", "R3:F21", "M:2026-10", "R2:F17", "R1:C17"),
            shape(receiptListItems(rows, berlin)),
        )
    }

    @Test
    fun aYearBoundary_startsANewMonth_andANewDay() {
        val rows = listOf(row(2, "2027-01-01T10:00:00Z"), row(1, "2026-12-31T10:00:00Z"))
        val items = receiptListItems(rows, berlin)
        assertEquals(listOf("M:2027-01", "R2:F1", "M:2026-12", "R1:F31"), shape(items))
    }

    @Test
    fun theSameDayInAnotherYear_isANewDay() {
        // Never adjacent in a real list (another month lies between), but the day is compared with its year.
        val rows = listOf(row(2, "2027-11-26T10:00:00Z"), row(1, "2026-11-26T10:00:00Z"))
        assertEquals(listOf("M:2027-11", "R2:F26", "M:2026-11", "R1:F26"), shape(receiptListItems(rows, berlin)))
    }

    @Test
    fun oneRow_andNoRows() {
        assertEquals(listOf("M:2026-11", "R1:F28"), shape(receiptListItems(listOf(row(1, "2026-11-28T10:00:00Z")), berlin)))
        assertEquals(emptyList<HomeListItem>(), receiptListItems(emptyList(), berlin))
    }

    @Test
    fun theSameInstantsInAnotherZone_regroup() {
        // 23:30 UTC on 31 October is already 1 November in Berlin (UTC+1) but still 31 October in New York.
        val rows = listOf(row(3, "2026-11-01T12:00:00Z"), row(2, "2026-10-31T23:30:00Z"), row(1, "2026-10-31T20:00:00Z"))
        assertEquals(
            listOf("M:2026-11", "R3:F1", "R2:C1", "M:2026-10", "R1:F31"),
            shape(receiptListItems(rows, berlin)),
        )
        assertEquals(
            listOf("M:2026-11", "R3:F1", "M:2026-10", "R2:F31", "R1:C31"),
            shape(receiptListItems(rows, ZoneId.of("America/New_York"))),
        )
    }

    @Test
    fun theOrderIsUnchanged_andEveryRowIsKeptAsItIs() {
        val rows = listOf(
            row(3, "2026-11-28T10:00:00Z").copy(note = "a", isNew = true),
            row(9, "2026-11-28T09:00:00Z"),
            row(1, "2026-09-01T09:00:00Z"),
        )
        val items = receiptListItems(rows, berlin)
        assertEquals(rows, items.filterIsInstance<HomeListItem.Receipt>().map { it.row })
        // Keys are unique, so the lazy list can use them.
        assertEquals(items.size, items.map { it.key }.toSet().size)
    }

    @Test
    fun aMonthHeadersLabelInstant_liesInItsMonth_inTheGroupingZone() {
        val header = receiptListItems(listOf(row(1, "2026-11-30T23:30:00Z")), berlin).first() as HomeListItem.MonthHeader
        assertEquals(YearMonth.of(2026, 12), header.yearMonth)
        val labelled = ZonedDateTime.ofInstant(Instant.ofEpochMilli(header.labelMillis), berlin)
        assertEquals(YearMonth.of(2026, 12), YearMonth.from(labelled))
    }
}
