package com.receiptvault.app.data.extraction

import com.receiptvault.app.data.StoredValues
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Currency
import java.util.Locale

/**
 * One printed row of the paper.
 *
 * @param confidence how sure the recognizer is of it, in percent; null when that is not known.
 */
data class PaperRow(val text: String, val confidence: Int? = null)

/**
 * One value a rule read from the paper.
 *
 * @param value its stored form ([StoredValues]).
 * @param row the row it stands on: an index into the paper's rows ([ReceiptRules.rows]).
 */
data class Candidate(val value: String, val row: Int)

/**
 * What the rules read from a receipt's text. Every list starts with the likeliest value; the ones after it are offered
 * in the editor.
 */
class Reading(
    val merchants: List<Candidate>,
    val dates: List<Candidate>,
    val isDateUnsure: Boolean,
    val totals: List<Candidate>,
    val isTotalUnsure: Boolean,
    /** The currency sign printed beside the total, else beside the paper's other amounts; null when there is none. */
    val sign: String?,
    /** Whether the first of [totals] is the total; false when the paper only has amounts that are not called one. */
    private val isTotalFound: Boolean,
) {
    val merchant: String? get() = merchants.firstOrNull()?.value
    val date: String? get() = dates.firstOrNull()?.value
    val total: String? get() = totals.firstOrNull()?.value?.takeIf { isTotalFound }
}

/**
 * What the rules take from the phone's region.
 *
 * @param isDayFirst whether 03/04 is the third of April there.
 * @param currency the region's currency code, or null when it has none (or one with three decimals).
 * @param currencySign how that currency is written there ("$").
 */
data class Region(val isDayFirst: Boolean, val currency: String?, val currencySign: String?) {

    /** Whether [sign] on a receipt is another currency than this region's. */
    fun isForeign(sign: String): Boolean {
        if (currency == null) return false
        fun isOwn(sign: String) = sign == currencySign || currency in LOCAL_SIGNS[sign].orEmpty()
        // "US$" is the region's own dollar in the US.
        val letters = sign.takeWhile { it.isLetter() }
        return !(sign == currency || isOwn(sign) || currency.startsWith(letters) && isOwn(sign.removePrefix(letters)))
    }

    companion object {
        /** Signs as shops print them, and the currencies each is the usual sign of at home; the phone may show others ("MX$"). */
        private val LOCAL_SIGNS: Map<String, Set<String>> = mapOf(
            "$" to setOf("USD", "CAD", "AUD", "NZD", "MXN", "HKD", "TWD", "SGD", "ARS", "CLP", "COP", "UYU"),
            "NT$" to setOf("TWD"),
            "¥" to setOf("JPY", "CNY"),
            "\uFFE5" to setOf("JPY", "CNY"),
            "Rs" to setOf("INR", "PKR", "LKR", "NPR", "MUR"),
            "kr" to setOf("SEK", "NOK", "DKK", "ISK"),
            "RM" to setOf("MYR"),
            "Rp" to setOf("IDR"),
            "zł" to setOf("PLN"),
            "Kč" to setOf("CZK"),
            "Ft" to setOf("HUF"),
        )

        /** The phone's region now. */
        fun current(): Region = of(Locale.getDefault(Locale.Category.FORMAT))

        fun of(locale: Locale): Region {
            val pattern = (DateFormat.getDateInstance(DateFormat.SHORT, locale) as? SimpleDateFormat)?.toPattern().orEmpty()
            val currency = try {
                Currency.getInstance(locale)
            } catch (e: IllegalArgumentException) {
                null // A locale without a country.
            }?.takeIf { it.defaultFractionDigits in 0..2 && StoredValues.isCurrency(it.currencyCode) }
            return Region(
                isDayFirst = pattern.indexOf('d') < pattern.indexOf('M'),
                currency = currency?.currencyCode,
                currencySign = currency?.getSymbol(locale),
            )
        }
    }
}

/**
 * The rules that find a receipt's shop name, date and total in its recognized text. Pure functions; every value they
 * return is in its stored form.
 */
object ReceiptRules {

    /**
     * The version of the rules. Raise it with every change that can change a result: every receipt is then read again
     * from its stored text, and the user's own values stay.
     */
    const val VERSION = 5

    /**
     * The rows of one page, top to bottom: its stored text and confidences ([com.receiptvault.app.data.LineReconstruction]
     * made them). A confidence belongs to the row in its place, so they count only when there is one for every row.
     */
    fun rows(text: String, confidences: String? = null): List<PaperRow> {
        val rows = text.split('\n').map { row -> DASHES.replace(row.replace('\t', ' '), "-").trim().take(MAX_ROW_LENGTH) }
        val percents = confidences?.split(' ')?.map { it.toIntOrNull() }?.takeIf { it.size == rows.size }
        return rows.mapIndexed { i, row -> PaperRow(row, percents?.get(i)) }
    }

    /**
     * @param paper the rows of all its pages ([rows]), in page order.
     * @param isComplete whether every page was read; otherwise the total is unsure, as it may be on the missing page.
     * @param capturedOn the day of the scan or photo.
     */
    fun read(paper: List<PaperRow>, isComplete: Boolean, capturedOn: LocalDate, region: Region): Reading {
        val rows = paper.map { it.text }
        val labelled = rows.map(Misreadings::withLabels)
        val repaired = labelled.map(Misreadings::withAmounts)
        val totals = TotalRule.find(repaired, rows.indices.filter { repaired[it] != labelled[it] }.toSet())
        val totalSign = totals.amounts.firstOrNull()?.let { Amounts.signBeside(repaired[it.row], it.value) }
        val signs = repaired.flatMap(Amounts::signs)
        val isForeign = (signs + listOfNotNull(totalSign)).any(region::isForeign) ||
            !region.isDayFirst && rows.any(DAY_FIRST_COUNTRY::containsMatchIn)
        val dates = DateRule.find(rows, capturedOn, region.isDayFirst, isForeign)
        val guessed = paper.indices.filter { i -> paper[i].confidence?.let { it < MIN_CONFIDENCE } == true }.toSet()
        return Reading(
            merchants = MerchantRule.find(rows, guessed).map { Candidate(StoredValues.merchant(it.value), it.row) },
            dates = dates.dates,
            isDateUnsure = dates.unsure,
            totals = totals.amounts,
            isTotalFound = totals.isFound,
            isTotalUnsure = totals.unsure || !isComplete,
            sign = totalSign ?: signs.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key,
        )
    }

    /** Below it a row's letters are mostly guessed. */
    private const val MIN_CONFIDENCE = 45

    /** Longer than any printed row; keeps the rules fast on a page that is no receipt. */
    private const val MAX_ROW_LENGTH = 200

    /** What only countries that write the day first print. */
    private val DAY_FIRST_COUNTRY = Regex("\\b(?:VAT|ABN|GBP|EUR|AUD)\\b|[£€]", RegexOption.IGNORE_CASE)
    private val DASHES = Regex("[‐‑‒–—−]")
}
