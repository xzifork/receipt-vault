package com.receiptvault.app.data.extraction

import com.receiptvault.app.data.StoredValues
import java.math.BigDecimal

/** An amount as printed on a row: [cents] without its minus, and [text], its stored form with the minus. */
internal class Amount(val cents: Long, val text: String)

/** Finds the amounts and currency signs on a row. */
internal object Amounts {

    /** The amounts with two decimals. */
    fun withDecimals(row: String): List<Amount> = find(DECIMALS, row)

    /** Also whole amounts and amounts with one decimal ("1200", "1,234", "12.5"); for rows that name a total. */
    fun any(row: String): List<Amount> = find(ANY, row)

    /** The whole numbers on a row that could be an amount: at its end ("NOODLES 800") or beside a currency sign. */
    fun wholeAtEnd(row: String): List<Long> = ANY.findAll(row).filter { match ->
        val digits = match.groups[1]!!
        digits.value.isNotEmpty() && digits.value[0] != '0' &&
            (row.length - 1 - digits.range.last <= MAX_AFTER_AMOUNT || sign(row, match) != null)
    }.mapNotNull { amountOf(row, it)?.cents }.toList()

    fun withoutAmounts(row: String): String = DECIMALS.replace(row, "")

    /** Whether [row] holds a word or a percentage ("18% 9.00"), not only amounts with their currency. */
    fun hasWords(row: String): Boolean = '%' in row || WORD.containsMatchIn(CODE.replace(withoutAmounts(row), ""))

    /** The currency sign printed beside [amount] (its stored form) on [row], before or after it, or null. */
    fun signBeside(row: String, amount: String): String? =
        (DECIMALS.findAll(row) + ANY.findAll(row))
            .filter { amountOf(row, it)?.text == amount }
            .firstNotNullOfOrNull { sign(row, it) }

    /**
     * Every currency sign that stands beside an amount on [row]. Beside a whole number only a symbol counts: letters can
     * mean something else there ("RM 204", "6 Ft").
     */
    fun signs(row: String): List<String> {
        fun start(match: MatchResult) = match.groups[1]!!.range.first
        val decimals = DECIMALS.findAll(row).toList()
        val others = ANY.findAll(row).filter { match -> decimals.none { start(it) == start(match) } }
        return decimals.mapNotNull { sign(row, it) } + others.mapNotNull { sign(row, it) }.filterNot { it.last().isLetter() }
    }

    private fun sign(row: String, match: MatchResult): String? {
        val number = match.groups[1]!!.range
        return SIGN_BEFORE.find(row.substring(0, number.first))?.groupValues?.get(1)
            ?: SIGN_AFTER.find(row.substring(number.last + 1))?.groupValues?.get(1)
    }

    private fun find(pattern: Regex, row: String): List<Amount> = pattern.findAll(row).mapNotNull { amountOf(row, it) }.toList()

    private fun amountOf(row: String, match: MatchResult): Amount? {
        val number = match.groups[1]!!
        val stored = StoredValues.amount(number.value.filterNot { it.isWhitespace() }) ?: return null
        val negative = MINUS_BEFORE.containsMatchIn(row.substring(0, number.range.first)) ||
            MINUS_AFTER.containsMatchIn(row.substring(number.range.last + 1))
        val cents = BigDecimal(stored).movePointRight(2).toLong()
        return Amount(cents, if (negative && cents != 0L) "-$stored" else stored)
    }

    /** What may follow an amount at the end of its row: a tax letter, ".-". */
    private const val MAX_AFTER_AMOUNT = 3

    /** Not the cent sign: it says nothing about the receipt's currency. */
    private const val SYMBOL = "(?:(?<![A-Za-z])(?:US|CA|AU|NZ|HK|NT|MX|C|A|S|R))?(?![¢\uFFE0])\\p{Sc}"
    private const val LETTERS = "USD|EUR|GBP|CAD|AUD|NZD|JPY|CNY|KRW|INR|MYR|SGD|HKD|TWD|THB|IDR|PHP|VND|CHF|SEK|NOK|DKK|ISK|" +
        "PLN|CZK|HUF|RON|MXN|BRL|ARS|CLP|ZAR|AED|ILS|RM|Rs|Rp|kr|zł|Kč|Ft"
    private const val SIGN = "$SYMBOL|(?<![A-Za-z])(?:$LETTERS)"

    /** Not part of a longer number, a date, a time or a percentage. */
    private const val START = "(?:(?<![0-9.,/:-])|(?<=[A-Za-z]\\.))-?(?:RM|MYR|\\p{Sc})?\\s*"
    private const val GROUPED = "[0-9]{1,3}(?:,[0-9]{3})+\\.[0-9]{2}|[0-9]{1,3}(?:\\.[0-9]{3})+,[0-9]{2}"
    private const val END = "(?![0-9%/:]|[.,][0-9])"
    private val DECIMALS = Regex("$START($GROUPED|[0-9]+[.,]\\s?[0-9]{2})$END")
    private val ANY = Regex("$START($GROUPED|[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+[.,][0-9]{1,2}|[0-9]+)$END")
    private val CODE = Regex("(?<![A-Za-z])(?:$LETTERS)(?![A-Za-z])")
    private val WORD = Regex("[A-Za-z]{3}")
    private val SIGN_BEFORE = Regex("($SIGN)\\s?-?\\s?$")
    private val SIGN_AFTER = Regex("^\\s?($SIGN)(?![A-Za-z])")

    /** Attached to the amount or its sign, not a dash between a word and the amount. */
    private val MINUS_BEFORE = Regex("(?:^|[\\s:(]|\\p{Sc})-(?:(?:$SIGN)\\s?)?$")
    private val MINUS_AFTER = Regex("^-(?=\\s|$)")
}
