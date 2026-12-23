package com.receiptvault.app.ui.home

import com.receiptvault.app.ui.ReadStatus
import com.receiptvault.app.ui.ShownValues
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

/** The list's order, its headers and what stands before each row. */
class ReceiptListItemsTest {

    private val berlin = ZoneId.of("Europe/Berlin")

    private fun row(id: Long, added: String, date: String? = null, isDateUnsure: Boolean = false, isRead: Boolean = true) = ReceiptRow(
        id = id,
        uuid = "uuid-$id",
        addedAtMillis = Instant.parse(added).toEpochMilli(),
        pageCount = 1,
        thumbnail = null,
        values = ShownValues(merchant = "SHOP", date = date?.let(LocalDate::parse), isDateUnsure = isDateUnsure),
        status = if (isRead) null else ReadStatus.READING,
        isRead = isRead,
    )

    /**
     * A compact picture of the items: "L" for "Last added", "M:2026-11" for a month, and for a row its id, then its day
     * ("28", "28?" when unsure, "2026-11-28" with its month), "=" for the day above, "-" for "No date", "..." for none yet,
     * and "+17" for the day it was added.
     */
    private fun shape(rows: List<ReceiptRow>, lastAdded: List<String> = emptyList(), zone: ZoneId = berlin): List<String> =
        receiptListItems(rows, lastAdded, zone).map { item ->
            when (item) {
                HomeListItem.LastAddedHeader -> "L"
                is HomeListItem.MonthHeader -> "M:${item.yearMonth}"
                is HomeListItem.Receipt -> "R${item.row.id}:" + when (val stub = item.dayStub) {
                    is DayStub.Day -> (if (stub.withMonth) "${stub.date}" else "${stub.date.dayOfMonth}") + if (stub.isUnsure) "?" else ""
                    DayStub.SameDay -> "="
                    is DayStub.NoDate -> if (stub.isRead) "-" else "..."
                } + item.addedOn?.let { "+${it.dayOfMonth}" }.orEmpty()
            }
        }

    @Test
    fun ordersByTheReceiptsDate_andWithoutOneByTheDayItWasAdded() {
        val rows = listOf(
            row(6, "2026-11-28T17:42:00Z", date = "2026-10-17"),
            row(5, "2026-11-26T11:05:00Z", date = "2026-11-28"),
            row(4, "2026-11-26T07:17:00Z"),
            row(3, "2026-11-21T13:02:00Z", isRead = false),
            row(2, "2026-10-17T09:20:00Z", date = "2026-10-17"),
            row(1, "2026-10-17T06:00:00Z", date = "2026-11-28"),
        )
        assertEquals(
            // Receipts of one day: the one added last first; the day stands once.
            listOf("M:2026-11", "R5:28", "R1:=", "R4:-+26", "R3:...+21", "M:2026-10", "R6:17", "R2:="),
            shape(rows),
        )
    }

    @Test
    fun theLatestSave_standsAboveTheMonths_inItsOwnOrder_andOnlyThere() {
        val rows = listOf(
            row(4, "2026-11-28T10:00:03Z", isRead = false),
            row(3, "2026-11-28T10:00:02Z", date = "2026-10-30"),
            row(2, "2026-11-28T10:00:01Z", date = "2026-10-30", isDateUnsure = true),
            row(1, "2026-11-27T10:00:00Z", date = "2026-10-30"),
        )
        assertEquals(
            listOf("L", "R2:2026-10-30?", "R3:2026-10-30", "R4:...", "M:2026-10", "R1:30"),
            shape(rows, lastAdded = listOf("uuid-2", "uuid-3", "uuid-4")),
        )
        // One moved to the trash leaves; once none is left, the header goes too.
        assertEquals(listOf("L", "R3:2026-10-30", "M:2026-10", "R1:30"), shape(listOf(rows[1], rows[3]), listOf("uuid-2", "uuid-3")))
        assertEquals(listOf("M:2026-10", "R1:30"), shape(rows.takeLast(1), listOf("uuid-2", "uuid-3")))
    }

    @Test
    fun anUnsureDay_isAlwaysShown_andSoIsTheNextOne() {
        val rows = listOf(
            row(5, "2026-11-28T15:00:00Z", date = "2026-11-28"),
            row(4, "2026-11-28T14:00:00Z", date = "2026-11-28", isDateUnsure = true),
            row(3, "2026-11-28T13:00:00Z", date = "2026-11-28"),
            row(2, "2026-11-28T12:00:00Z"),
            row(1, "2026-11-28T11:00:00Z", date = "2026-11-28"),
        )
        assertEquals(listOf("M:2026-11", "R5:28", "R4:28?", "R3:28", "R2:-+28", "R1:28"), shape(rows))
    }

    @Test
    fun aYearBoundary_startsANewMonth_andTheSameDayInAnotherYearIsANewDay() {
        val rows = listOf(
            row(3, "2026-11-01T10:00:00Z", date = "2027-01-01"),
            row(2, "2026-11-01T10:00:00Z", date = "2026-12-31"),
            row(1, "2026-11-01T10:00:00Z", date = "2025-12-31"),
        )
        assertEquals(listOf("M:2027-01", "R3:1", "M:2026-12", "R2:31", "M:2025-12", "R1:31"), shape(rows))
    }

    @Test
    fun noRows() {
        assertEquals(emptyList<HomeListItem>(), receiptListItems(emptyList(), listOf("uuid-1"), berlin))
    }

    @Test
    fun anotherTimeZone_movesOnlyReceiptsWithoutADate() {
        // 23:30 UTC on 31 October is already 1 November in Berlin (UTC+1) but still 31 October in New York.
        val rows = listOf(row(2, "2026-10-31T23:30:00Z"), row(1, "2026-10-31T23:00:00Z", date = "2026-10-31"))
        assertEquals(listOf("M:2026-11", "R2:-+1", "M:2026-10", "R1:31"), shape(rows))
        assertEquals(listOf("M:2026-10", "R2:-+31", "R1:31"), shape(rows, zone = ZoneId.of("America/New_York")))
    }

    @Test
    fun everyRowIsKeptOnceAsItIs() {
        val rows = listOf(
            row(3, "2026-11-28T10:00:00Z").copy(note = "a", isNew = true),
            row(9, "2026-11-28T09:00:00Z"),
            row(1, "2026-09-01T09:00:00Z"),
        )
        val items = receiptListItems(rows, listOf("uuid-9"), berlin)
        assertEquals(rows.toSet(), items.filterIsInstance<HomeListItem.Receipt>().map { it.row }.toSet())
        // Keys are unique, so the lazy list can use them.
        assertEquals(items.size, items.map { it.key }.toSet().size)
    }

    @Test
    fun aMonthHeadersLabelInstant_liesInItsMonth_inTheGroupingZone() {
        val header = receiptListItems(listOf(row(1, "2026-11-30T23:30:00Z")), emptyList(), berlin).first() as HomeListItem.MonthHeader
        assertEquals(YearMonth.of(2026, 12), header.yearMonth)
        val labelled = ZonedDateTime.ofInstant(Instant.ofEpochMilli(header.labelMillis), berlin)
        assertEquals(YearMonth.of(2026, 12), YearMonth.from(labelled))
    }
}
