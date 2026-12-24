package com.receiptvault.app.ui.home

import androidx.compose.runtime.Immutable
import com.receiptvault.app.ui.dayAdded
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

/** What stands before a row's thumbnail. */
@Immutable
sealed interface DayStub {
    /**
     * The receipt's day, with the weekday under it, or with its month and year ([withMonth]) where no month header says
     * them.
     */
    data class Day(val date: LocalDate, val isUnsure: Boolean, val withMonth: Boolean = false) : DayStub

    /** The same day as the row above, which shows it. */
    data object SameDay : DayStub

    /** "–": no date is known; with "No date" once the receipt was read. */
    data class NoDate(val isRead: Boolean) : DayStub
}

/** One item of the receipt list: a header or a receipt row. */
@Immutable
sealed interface HomeListItem {
    /** A stable key for the lazy list. */
    val key: String

    /** "Last added", above the receipts of the latest save. */
    data object LastAddedHeader : HomeListItem {
        override val key: String get() = "last-added"
    }

    /**
     * The header before the first receipt of [yearMonth]. [labelMillis] is an instant inside that month in the zone the
     * list was grouped in (noon of its 15th), for the phone's own month-and-year format.
     */
    data class MonthHeader(val yearMonth: YearMonth, val labelMillis: Long) : HomeListItem {
        override val key: String get() = "month-$yearMonth"
    }

    /** A receipt; [addedOn] is the day it was added, for a row that stands there because it has no date; else null. */
    data class Receipt(val row: ReceiptRow, val dayStub: DayStub, val addedOn: LocalDate? = null) : HomeListItem {
        override val key: String get() = "receipt-${row.id}"
    }
}

/**
 * The list's items for [rows] (the receipt added last first).
 *
 * - First the receipts of the latest save, [lastAdded] (uuids in their saved order), under "Last added", each with its own
 *   date; they are not repeated below.
 * - Then every other receipt under month headers, ordered by the receipt's date, the newest first, or without one by the
 *   day it was added in [zone] (the phone's current time zone). Receipts of one day keep the order of [rows]. A day
 *   stands once, at its first receipt; after a receipt without a date, or with an unsure one, it stands again.
 */
fun receiptListItems(rows: List<ReceiptRow>, lastAdded: List<String>, zone: ZoneId): List<HomeListItem> {
    val items = ArrayList<HomeListItem>(rows.size + rows.size / 4 + 2)
    val byUuid = rows.associateBy { it.uuid }
    val latest = lastAdded.mapNotNull(byUuid::get)
    if (latest.isNotEmpty()) items += HomeListItem.LastAddedHeader
    latest.forEach { row -> items += HomeListItem.Receipt(row, row.ownDay(withMonth = true)) }

    val latestUuids = latest.mapTo(HashSet()) { it.uuid }
    val days = rows.filter { it.uuid !in latestUuids }.map { row ->
        (row.values.date ?: dayAdded(row.addedAtMillis, zone)) to row
    }
    var month: YearMonth? = null
    var shownDay: LocalDate? = null
    // A stable sort: receipts of one day keep their order.
    for ((day, row) in days.sortedByDescending { it.first }) {
        val rowMonth = YearMonth.from(day)
        if (rowMonth != month) {
            month = rowMonth
            val label = rowMonth.atDay(MONTH_LABEL_DAY).atTime(LocalTime.NOON).atZone(zone).toInstant().toEpochMilli()
            items += HomeListItem.MonthHeader(rowMonth, label)
        }
        val date = row.values.date
        val isSure = date != null && !row.values.isDateUnsure
        val stub = if (isSure && date == shownDay) DayStub.SameDay else row.ownDay(withMonth = false)
        shownDay = date.takeIf { isSure }
        items += HomeListItem.Receipt(row, stub, addedOn = day.takeIf { date == null })
    }
    return items
}

private fun ReceiptRow.ownDay(withMonth: Boolean): DayStub =
    values.date?.let { DayStub.Day(it, values.isDateUnsure, withMonth) } ?: DayStub.NoDate(isRead)

private const val MONTH_LABEL_DAY = 15
