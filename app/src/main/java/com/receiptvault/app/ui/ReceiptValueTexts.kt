package com.receiptvault.app.ui

import android.content.Context
import android.icu.util.Currency
import android.text.format.DateUtils
import androidx.compose.runtime.Immutable
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.data.ReceiptListItem
import com.receiptvault.app.data.ReceiptValues
import com.receiptvault.app.data.ShownCurrency
import com.receiptvault.app.data.StoredValues
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Date
import java.util.Formatter
import java.util.Locale

/** A receipt's shop name, date and total as every screen shows them. */
@Immutable
data class ShownValues(
    val merchant: String? = null,
    /** With its currency ("$42.85"). */
    val total: String? = null,
    val date: LocalDate? = null,
    /** The total may be wrong: lighter type and "?". */
    val isTotalUnsure: Boolean = false,
    /** The same for the date. */
    val isDateUnsure: Boolean = false,
) {
    val isEmpty: Boolean get() = merchant == null && total == null && date == null
}

fun ReceiptValues.shown(): ShownValues = ShownValues(
    merchant = merchant,
    total = total?.let { shownAmount(it, currency) },
    date = date,
    isTotalUnsure = isTotalUnsure,
    isDateUnsure = isDateUnsure,
)

/** What is shown while a receipt's values are missing or marked. */
enum class ReadStatus {
    /** Being read, or next in the queue. */
    READING,

    /** The pages wait for something ([ReadingState]). */
    WAITING,

    /** The standard build on a phone without Google Play services. */
    NEEDS_PLAY_SERVICES,

    /** A page could not be read, or nothing was found on them. */
    UNREADABLE,
}

/**
 * The status of a receipt with [values], or null when there is none to show: nothing is missing or marked, or its pages
 * were read and something was found.
 *
 * @param pendingCount how many of its pages are not read yet.
 * @param hasFailedPages whether a page could not be read.
 * @param reading what unread pages wait for.
 */
fun readStatus(values: ReceiptValues, pendingCount: Int, hasFailedPages: Boolean, reading: ReadingState): ReadStatus? {
    val dealtWith = (values.manualMerchant ?: values.extractedMerchant) != null &&
        (values.manualTotal ?: values.extractedTotal) != null && !values.isTotalUnsure &&
        (values.manualDate ?: values.extractedDate) != null && !values.isDateUnsure
    return when {
        dealtWith -> null
        pendingCount > 0 -> when (reading) {
            ReadingState.READING -> ReadStatus.READING
            ReadingState.PLAY_SERVICES_MISSING -> ReadStatus.NEEDS_PLAY_SERVICES
            ReadingState.NEEDS_INTERNET, ReadingState.PLAY_SERVICES_OUTDATED, ReadingState.STOPPED -> ReadStatus.WAITING
        }
        // The pages are read; the rules run next.
        !values.isExtracted -> ReadStatus.READING
        hasFailedPages || !values.isAnythingFound -> ReadStatus.UNREADABLE
        else -> null
    }
}

/** What a row of the list or the trash shows instead of its values: only while they are all empty ([shown]). */
fun ReceiptListItem.rowStatus(shown: ShownValues, reading: ReadingState): ReadStatus? =
    if (shown.isEmpty) readStatus(values, pendingCount, hasFailedPages = false, reading) else null

private val ReceiptValues.isAnythingFound: Boolean
    get() = extractedMerchant != null || extractedTotal != null || extractedDate != null

/**
 * [amount] (stored form) with [currency] before it: "$1,234.50", "−$12.90". A currency that ends in a letter is followed
 * by a space ("ALL 146.50").
 */
fun shownAmount(amount: String, currency: ShownCurrency?): String {
    val digits = amount.removePrefix("-")
    val whole = digits.substringBefore('.')
    val grouped = whole.reversed().chunked(3).joinToString(",").reversed() + digits.substring(whole.length)
    val sign = currency?.let(::shownSign).orEmpty()
    val space = if (sign.lastOrNull()?.isLetter() == true) " " else ""
    return (if (amount.startsWith("-")) MINUS else "") + sign + space + grouped
}

/** [amount] (stored form) as the editor's field shows it: without a currency or thousands separators. */
fun editableAmount(amount: String): String = amount.replace("-", MINUS)

private const val MINUS = "\u2212"

/** What stands before an amount: the printed sign, or a picked or assumed currency's short form ("CA$"), else its code. */
fun shownSign(currency: ShownCurrency): String = when (currency) {
    is ShownCurrency.Printed -> currency.sign
    is ShownCurrency.Code -> try {
        Currency.getInstance(currency.code).getSymbol(currencyLocale())
    } catch (e: IllegalArgumentException) {
        currency.code
    }
}

/** English names, as the app's text is English, with the signs of the phone's region ("$" is its own dollar). */
private fun currencyLocale(): Locale = Locale("en", Locale.getDefault(Locale.Category.FORMAT).country)

/** A currency the user can pick; [sign] is what will stand before the amount, or null when that is the [code]. */
@Immutable
data class CurrencyChoice(val code: String, val name: String, val sign: String?)

fun currencyChoice(code: String): CurrencyChoice = CurrencyChoice(
    code = code,
    name = try {
        Currency.getInstance(code).getDisplayName(currencyLocale())
    } catch (e: IllegalArgumentException) {
        code
    },
    sign = shownSign(ShownCurrency.Code(code)).takeIf { it != code },
)

/** Every currency in use today, by code. Those with three decimals are not supported ([StoredValues]). */
fun allCurrencies(today: Date = Date()): List<CurrencyChoice> = Currency.getAvailableCurrencies()
    .filter { it.defaultFractionDigits <= 2 && Currency.isAvailable(it.currencyCode, today, today) }
    .map { it.currencyCode }
    .filter(StoredValues::isCurrency)
    .sorted()
    .map(::currencyChoice)

/** [date] in the phone's own format for [flags] ([DateUtils]). */
fun formatDay(context: Context, date: LocalDate, flags: Int): String {
    val noon = date.atTime(LocalTime.NOON).toInstant(ZoneOffset.UTC).toEpochMilli()
    return DateUtils.formatDateRange(context, Formatter(StringBuilder(), Locale.getDefault()), noon, noon, flags, "UTC").toString()
}

/** The day [addedAtMillis] falls on in [zone]. */
fun dayAdded(addedAtMillis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
    Instant.ofEpochMilli(addedAtMillis).atZone(zone).toLocalDate()

/** "Sat, Nov 28, 2026", in the phone's own format. */
fun fullDay(context: Context, date: LocalDate): String = formatDay(context, date, SHORT_DAY or DateUtils.FORMAT_SHOW_YEAR)

/** "Sat, Nov 28", in the phone's own format. */
fun shortDay(context: Context, date: LocalDate): String = formatDay(context, date, SHORT_DAY or DateUtils.FORMAT_NO_YEAR)

private const val SHORT_DAY = DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
