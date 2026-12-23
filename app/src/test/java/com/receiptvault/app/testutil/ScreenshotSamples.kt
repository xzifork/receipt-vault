package com.receiptvault.app.testutil

import com.receiptvault.app.ui.ReadStatus
import com.receiptvault.app.ui.ShownValues
import com.receiptvault.app.ui.home.ReceiptRow
import com.receiptvault.app.ui.trash.TrashRow
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Sample rows for the list's and the trash's screenshots, shared by the light/dark tests and the 200 % set. Times are
 * meant for the America/Los_Angeles time zone the tests set.
 */
object ScreenshotSamples {

    private fun millis(text: String) = Instant.parse(text).toEpochMilli()

    private fun values(
        merchant: String?,
        total: String?,
        date: String?,
        isTotalUnsure: Boolean = false,
        isDateUnsure: Boolean = false,
    ) = ShownValues(merchant, total, date?.let(LocalDate::parse), isTotalUnsure, isDateUnsure)

    /** Stops a sample whose receipt date is later than its photo or the day it was added: such a receipt does not exist. */
    fun requireDateBefore(millis: Long, values: ShownValues) {
        val day = Instant.ofEpochMilli(millis).atZone(ZoneId.of("America/Los_Angeles")).toLocalDate()
        require(values.date == null || values.date <= day) { "$values is later than $day" }
    }

    private fun row(
        id: Long,
        added: String,
        values: ShownValues = ShownValues(),
        status: ReadStatus? = null,
        note: String? = null,
        pages: Int = 1,
        isNew: Boolean = false,
    ) = ReceiptRow(
        id = id,
        uuid = "uuid-$id",
        addedAtMillis = millis(added),
        pageCount = pages,
        thumbnail = if (pages == 0) null else File("receipt-$id.jpg"),
        values = values,
        status = status,
        isRead = status != ReadStatus.READING && status != ReadStatus.WAITING,
        note = note,
        isNew = isNew,
    ).also { requireDateBefore(it.addedAtMillis, values) }

    /** The receipts of the latest save, shown under "Last added". */
    val lastAdded = listOf("uuid-9", "uuid-8")

    /**
     * Two just added (one still being read), then two months: a day with two receipts, a missing name, an unsure total, a
     * receipt without a date, one that could not be read, notes and several pages.
     */
    val homeRows = listOf(
        row(9, "2026-11-29T18:24:05Z", status = ReadStatus.READING, isNew = true),
        row(8, "2026-11-29T18:24:00Z", values("SUNNY GARDEN", "$22.75", "2026-10-30"), isNew = true),
        row(7, "2026-11-28T18:00:00Z", values("FRESH MARKET", "$23.92", "2026-11-28")),
        row(6, "2026-11-28T17:00:00Z", values("CITY HARDWARE", "$42.85", "2026-11-28"), note = "Hallway paint, keep for warranty", pages = 2),
        row(5, "2026-11-24T18:00:00Z", values("Harbour Bakery", "$7.20", "2026-11-24")),
        row(4, "2026-11-21T18:00:00Z", values(null, "$6.00", "2026-11-21", isTotalUnsure = true), note = "Airport parking"),
        row(3, "2026-11-17T18:00:00Z", values("HILL STREET BOOKS", "$29.50", null)),
        row(2, "2026-10-12T18:00:00Z", status = ReadStatus.UNREADABLE),
        row(1, "2026-10-09T18:00:00Z", values("BIGMART", "$171.02", "2026-10-09", isTotalUnsure = true)),
    )

    /** Every mark a row can carry: "?" on the total, on the date and on both, and each value missing. */
    val markedRows = listOf(
        row(20, "2026-11-28T18:00:00Z", values("FRESH MARKET", "$23.92", "2026-11-28")),
        row(19, "2026-11-28T17:00:00Z", values("Unit 7, Station Yard, beside the old ferry landing", "$42.85", "2026-11-28"), note = "Hallway paint, keep for warranty", pages = 2),
        row(18, "2026-11-28T16:00:00Z", values("MILL GARAGE", "$48.00", "2026-11-28", isTotalUnsure = true)),
        row(17, "2026-11-21T18:00:00Z", values(null, "$6.00", "2026-11-21", isTotalUnsure = true), note = "Airport parking"),
        row(16, "2026-11-17T18:00:00Z", values("HILL STREET BOOKS", "$29.50", null)),
    ) + markedRowsOfOctober()

    /** The rows of October alone, which show every "?" beside a day. */
    fun markedRowsOfOctober() = listOf(
        row(15, "2026-10-12T19:00:00Z", values("HARBOUR INN", "$18.50", "2026-10-12", isTotalUnsure = true, isDateUnsure = true)),
        row(14, "2026-10-12T18:00:00Z", status = ReadStatus.UNREADABLE),
        row(13, "2026-10-11T18:00:00Z", values("PIER CAFE", "$8.20", "2026-10-11", isDateUnsure = true)),
        row(12, "2026-10-09T18:00:00Z", values("QUICK CLEAN", null, "2026-10-09"), note = "Winter coat"),
        row(11, "2026-10-03T18:00:00Z", values("FRESH MARKET", "$51.36", "2026-10-03")),
    )

    /** Nothing can be read yet: every new receipt says so, and one without its image (0 pages). */
    val waitingRows = listOf(
        row(32, "2026-11-29T18:24:05Z", status = ReadStatus.WAITING, isNew = true),
        row(31, "2026-11-28T18:00:00Z", status = ReadStatus.WAITING, note = "Hallway paint, keep for warranty", pages = 2),
        row(30, "2026-11-28T17:00:00Z", status = ReadStatus.UNREADABLE, pages = 0),
        row(29, "2026-11-24T18:00:00Z", values("Harbour Bakery with a very long name that needs two rows", "$1,107.20", "2026-11-24")),
    )

    private fun trashRow(
        id: Long,
        added: String,
        daysLeft: Int,
        values: ShownValues = ShownValues(),
        status: ReadStatus? = null,
        note: String? = null,
        pages: Int = 1,
    ) = TrashRow(
        id = id,
        addedAtMillis = millis(added),
        values = values,
        status = status,
        isRead = status != ReadStatus.READING,
        pageCount = pages,
        thumbnail = if (pages == 0) null else File("receipt-t$id.jpg"),
        note = note,
        deletedAtMillis = millis("2026-11-27T09:00:00Z") - (27 - daysLeft) * 86_400_000L,
        daysLeft = daysLeft,
        uuid = "uuid-t$id",
    ).also {
        requireDateBefore(it.addedAtMillis, values)
        requireDateBefore(it.deletedAtMillis, values)
    }

    /** 27 to 2 days left, and one whose 30 days are over ("Deleting soon"); every kind of value. */
    val trashRows = listOf(
        trashRow(6, "2026-11-24T18:00:00Z", 27, values("Harbour Bakery", "$7.20", "2026-11-24")),
        trashRow(5, "2026-11-21T18:00:00Z", 24, values(null, "$6.00", "2026-11-21", isTotalUnsure = true), note = "Airport parking"),
        trashRow(4, "2026-11-17T18:00:00Z", 21, values("HILL STREET BOOKS", "$29.50", null)),
        trashRow(3, "2026-10-03T18:00:00Z", 12, values("FRESH MARKET", "$51.36", "2026-10-03", isDateUnsure = true), note = "Team lunch after the quarterly planning meeting, paid with the shared card", pages = 2),
        trashRow(2, "2026-10-12T18:00:00Z", 2, status = ReadStatus.UNREADABLE),
        trashRow(1, "2026-10-10T18:00:00Z", 0, status = ReadStatus.UNREADABLE, pages = 0),
    )
}
