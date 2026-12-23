package com.receiptvault.app.data

import com.receiptvault.app.data.archive.ArchiveJson
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * The stored forms of a receipt's shop name, date, total and currency. Found, typed and imported values all go through
 * these checks, so whatever is stored can always be shown, exported and imported again.
 */
object StoredValues {

    /**
     * An amount as stored: a whole number, or exactly two decimals after a point (`1200`, `-42.85`); null when [text] is
     * no amount. "12.5" is 12.50, a comma before exactly three digits separates thousands ("1,234" is 1234) unless a
     * zero stands before it, and an amount ending in a point and three digits ("1.234") is refused, because it can mean
     * either.
     */
    fun amount(text: String): String? {
        val trimmed = text.trim()
        val negative = trimmed.startsWith('-') || trimmed.startsWith('−')
        val digits = if (negative) trimmed.drop(1).trimStart() else trimmed
        val plain = when {
            PLAIN.matches(digits) -> digits.replace(',', '.')
            COMMA_THOUSANDS.matches(digits) -> digits.replace(",", "")
            POINT_THOUSANDS.matches(digits) -> digits.replace(".", "").replace(',', '.')
            else -> return null
        }
        if (plain.length > MAX_TYPED_LENGTH) return null
        val value = BigDecimal(plain).let { if (it.scale() > 0) it.setScale(2) else it }
        if (value > MAX_AMOUNT) return null
        return (if (negative && value.signum() != 0) value.negate() else value).toPlainString()
    }

    /** Whether [text] is an amount in its stored form. */
    fun isAmount(text: String): Boolean = STORED_AMOUNT.matches(text) && amount(text) == text

    /** The date [text] (`2026-11-28`) stands for, or null when it is no stored date. */
    fun date(text: String): LocalDate? {
        if (!STORED_DATE.matches(text)) return null
        return try {
            LocalDate.parse(text)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    /** Whether [text] is a currency sign as printed: 1 to 8 characters, without digits, spaces or control characters. */
    fun isSign(text: String): Boolean =
        text.length in 1..MAX_SIGN_LENGTH && ArchiveJson.isWellFormedUtf16(text) &&
            text.none { it.isDigit() || it.isWhitespace() || it.isISOControl() }

    /** Whether [text] has the form of a currency code (`USD`); the phone need not know it. */
    fun isCurrency(text: String): Boolean = CURRENCY.matches(text)

    /** [text] as a shop name is stored: one trimmed line of valid text; empty when nothing is left. */
    fun merchant(text: String): String =
        ArchiveJson.replaceLoneSurrogates(text).map { if (isLineBreak(it)) ' ' else it }.joinToString("").trim()

    private fun isLineBreak(char: Char): Boolean = char.isISOControl() || char == '\u2028' || char == '\u2029'

    private val MAX_AMOUNT = BigDecimal("999999999.99")
    private const val MAX_TYPED_LENGTH = 40
    private const val MAX_SIGN_LENGTH = 8
    private val PLAIN = Regex("[0-9]+(?:[.,][0-9]{1,2})?")
    private val COMMA_THOUSANDS = Regex("[1-9][0-9]{0,2}(?:,[0-9]{3})+(?:\\.[0-9]{1,2})?")
    private val POINT_THOUSANDS = Regex("[1-9][0-9]{0,2}(?:\\.[0-9]{3})+,[0-9]{1,2}")
    private val STORED_AMOUNT = Regex("-?[0-9]{1,9}(?:\\.[0-9]{2})?")
    private val STORED_DATE = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")
    private val CURRENCY = Regex("[A-Z]{3}")
}
