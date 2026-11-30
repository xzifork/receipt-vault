package com.receiptvault.app.testutil

import com.receiptvault.app.ui.home.ReceiptRow
import com.receiptvault.app.ui.trash.TrashRow
import java.io.File
import java.time.Instant

/**
 * Sample rows for the list's and the trash's screenshots (docs/plans/step-4b-ui-polish.md, section 6.1), shared by
 * the light/dark tests and the 200 % set. Times are meant for the America/Los_Angeles time zone the tests set.
 */
object ScreenshotSamples {

    private fun millis(text: String) = Instant.parse(text).toEpochMilli()

    /**
     * Two months; a day with two receipts (first and continuation); a two-line note; a receipt whose first page is
     * missing ("No image", 0 pages).
     */
    val homeRows = listOf(
        ReceiptRow(9, "uuid-9", millis("2026-11-29T02:42:00Z"), 2, File("receipt-a.jpg"), note = "Kettle. Return by 12 Dec if it leaks"),
        ReceiptRow(8, "uuid-8", millis("2026-11-26T20:05:00Z"), 3, File("receipt-b.jpg"), note = "Drill, 2-year warranty. Keep the box, the receipt and the card that came with it"),
        ReceiptRow(7, "uuid-7", millis("2026-11-26T16:17:00Z"), 1, File("receipt-c.jpg")),
        ReceiptRow(6, "uuid-6", millis("2026-11-21T22:02:00Z"), 1, File("receipt-a.jpg")),
        ReceiptRow(5, "uuid-5", millis("2026-10-17T18:20:00Z"), 1, File("receipt-b.jpg")),
        ReceiptRow(4, "uuid-4", millis("2026-10-15T23:05:00Z"), 0, null),
        ReceiptRow(3, "uuid-3", millis("2026-10-13T15:57:00Z"), 1, File("receipt-c.jpg"), note = "Bike lights, keep for warranty"),
        ReceiptRow(2, "uuid-2", millis("2026-10-10T02:30:00Z"), 1, File("receipt-a.jpg")),
        ReceiptRow(1, "uuid-1", millis("2026-09-28T17:00:00Z"), 2, File("receipt-b.jpg")),
    )

    /** After "5 receipts" with two failures: the three October photos carry the "New" mark. */
    val homeRowsWithMarks = homeRows.map { row -> if (row.id in setOf(5L, 3L, 2L)) row.copy(isNew = true) else row }

    /** 27, 12 and 2 days left, and one whose 30 days are over ("Deleting soon"). */
    val trashRows = listOf(
        TrashRow(4, millis("2026-11-14T03:10:00Z"), 1, File("receipt-a.jpg"), null, millis("2026-11-27T09:00:00Z"), 27, "uuid-t4"),
        TrashRow(3, millis("2026-11-02T16:44:00Z"), 2, File("receipt-b.jpg"), "Duplicate scan", millis("2026-11-12T12:00:00Z"), 12, "uuid-t3"),
        TrashRow(2, millis("2026-10-30T19:12:00Z"), 1, File("receipt-c.jpg"), "Team lunch after the quarterly planning meeting, paid with the shared card", millis("2026-11-02T08:00:00Z"), 2, "uuid-t2"),
        TrashRow(1, millis("2026-10-10T19:31:00Z"), 0, null, null, millis("2026-10-28T08:00:00Z"), 0, "uuid-t1"),
    )
}
