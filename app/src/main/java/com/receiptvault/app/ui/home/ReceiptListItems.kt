package com.receiptvault.app.ui.home

import androidx.compose.runtime.Immutable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

/** Whether a row is the first receipt of its day (big day number and weekday) or a later one (the day number, light). */
enum class DayStub { FIRST, CONTINUATION }

/** One item of the receipt list: a month header or a receipt row (docs/plans/step-4b-ui-polish.md, section 2.3). */
@Immutable
sealed interface HomeListItem {
    /** A stable key for the lazy list. */
    val key: String

    /**
     * The header before the first receipt of [yearMonth]. [labelMillis] is an instant inside that month in the zone the
     * list was grouped in (noon of its 15th), for the phone's own month-and-year format.
     */
    data class MonthHeader(val yearMonth: YearMonth, val labelMillis: Long) : HomeListItem {
        override val key: String get() = "month-$yearMonth"
    }

    /** A receipt; [dayOfMonth] is its capture day in the zone the list was grouped in. */
    data class Receipt(val row: ReceiptRow, val dayStub: DayStub, val dayOfMonth: Int) : HomeListItem {
        override val key: String get() = "receipt-${row.id}"
    }
}

/**
 * The list's items for [rows] (already in display order, newest `captured_at` first, which this keeps): a
 * [HomeListItem.MonthHeader] before the first row of each month, and each row marked as the first or a later row of
 * its day. Months and days come from `captured_at` in [zone] (the phone's current time zone, as the dates are shown).
 */
fun receiptListItems(rows: List<ReceiptRow>, zone: ZoneId): List<HomeListItem> {
    val items = ArrayList<HomeListItem>(rows.size + rows.size / 4 + 1)
    var month: YearMonth? = null
    var day: LocalDate? = null
    for (row in rows) {
        val date = Instant.ofEpochMilli(row.capturedAtMillis).atZone(zone).toLocalDate()
        val rowMonth = YearMonth.from(date)
        if (rowMonth != month) {
            month = rowMonth
            val label = rowMonth.atDay(MONTH_LABEL_DAY).atTime(LocalTime.NOON).atZone(zone).toInstant().toEpochMilli()
            items += HomeListItem.MonthHeader(rowMonth, label)
        }
        val stub = if (date == day) DayStub.CONTINUATION else DayStub.FIRST
        day = date
        items += HomeListItem.Receipt(row, stub, date.dayOfMonth)
    }
    return items
}

private const val MONTH_LABEL_DAY = 15
