package com.receiptvault.app.data.extraction

/** Puts right what text recognition often misreads in the words and amounts around a total. */
internal object Misreadings {

    /** [row] with misread label words ("T0TAI") put right, unless it has one as it was read. */
    fun withLabels(row: String): String = if (LABEL.containsMatchIn(row)) row else WORD.replace(row) { labelWord(it.value) }

    /**
     * [row], its labels put right, with misread amounts ("5.O0", "1.234.56", "TOTAL 1, 234.56", "TOTAL 12 50") put right as
     * well; one that has an amount keeps its spaces, but in the thousands.
     */
    fun withAmounts(row: String): String {
        var text = LETTER_O.replace(row, "0")
        text = TWO_MARKS.replace(text, "$1,$3.$4")
        text = SPACED_THOUSANDS.replace(text, "$1")
        return if (Amounts.withDecimals(text).isEmpty()) SPACED.replace(text, "$1.$2") else text
    }

    /** [text] in capitals, with the letters its digits and bars can be ("T0TA|"). */
    fun withLetters(text: String): String = text.uppercase().map { LETTERS[it] ?: it }.joinToString("")

    /** How many letters are wrong, missing or extra in [read]; "#" in [text] is any digit. */
    fun differences(read: String, text: String): Int {
        var above = IntArray(text.length + 1) { it }
        read.forEachIndexed { i, letter ->
            val row = IntArray(text.length + 1)
            row[0] = i + 1
            for (j in text.indices) row[j + 1] = minOf(above[j + 1] + 1, row[j] + 1, above[j] + if (letter == text[j] || text[j] == '#' && letter in DIGITS) 0 else 1)
            above = row
        }
        return above.last()
    }

    /** The label word [word] was read from, with digits for letters or one letter wrong, missing or extra; else [word]. */
    private fun labelWord(word: String): String {
        val letters = withLetters(word)
        if (letters in OTHER_WORDS) return word
        return LABEL_WORDS.firstOrNull { differences(letters, it) <= 1 } ?: word
    }

    private fun pattern(text: String) = Regex(text, RegexOption.IGNORE_CASE)

    /** What a letter is read as. */
    private val LETTERS = mapOf('0' to 'O', '1' to 'L', '!' to 'L', '|' to 'L', '5' to 'S', '8' to 'B')

    /** The digits behind [withLetters]. */
    private const val DIGITS = "OL234S67B9"

    private val LABEL_WORDS =
        listOf("TOTAL", "SUBTOTAL", "BALANCE", "AMOUNT", "PAYMENT", "CHANGE", "CREDIT", "DEBIT", "MASTERCARD", "TENDERED")

    /** Words of their own, one letter from a label word: items ("TV MOUNT"), names ("CHANG"), and plurals that name no total. */
    private val OTHER_WORDS = setOf(
        "AMOUNTS", "BALANCED", "BALANCES", "CHANCE", "CHANG", "CHANGED", "CHANGER", "CHANGES", "CHARGE", "CREDITS", "DEBI", "DEBT", "DEBUT",
        "MOUNT", "PAYMENTS", "RENDERED", "TONAL", "TOTALS", "VALANCE",
    )

    /** A label word as it is printed, also with an amount glued on ("TOTAL8.50"); not a part of "SU8TOTAL". */
    private val LABEL = pattern("(?<![a-z0-9])(?:${LABEL_WORDS.joinToString("|")})(?![a-z])")

    /** Not a word with the start of an amount glued on. */
    private val WORD = pattern("(?<![a-z0-9])[a-z][a-z0158!|]{3,10}(?![a-z0-9]|[.,][0-9])")

    /** The letter O in the decimals ("5.O0", "5.OO") or beside a currency sign ("$O.50"). */
    private val LETTER_O = pattern("(?<=[0-9][.,][0-9o]?)o(?![a-np-z])|(?<=\\$ ?)o(?=[.,][0-9])")

    /** The same mark for the thousands and the decimals. */
    private val TWO_MARKS = Regex("(?<![0-9.,])([0-9]{1,2})([.,])([0-9]{3})\\2([0-9]{2})(?![0-9.,])")

    private const val TOTAL = "(?:SUB)?TOTAL|AMOUNT|A[MN]T|BALANCE"
    private const val SUM = "$TOTAL|TAX"

    /** A space behind the mark for the thousands, right after a word for the total: elsewhere it can be two numbers ("1. 150.00"). */
    private val SPACED_THOUSANDS = pattern(
        "(\\b(?:$TOTAL)\\b(?: DUE\\b)?[^a-z0-9]{0,4}[0-9]{1,3}" +
            "(?:,(?= [0-9]{3}\\.[0-9]{2}(?![0-9.,]))|\\.(?= [0-9]{3},[0-9]{2}(?![0-9.,])))) ",
    )

    /**
     * A space or dash for the point at the end of a label's row: right after a word for the total, its parts or the tax, or
     * after a currency sign ("$" is also read as an S). Not "VISA 12-27", "TAX ID 12-34" or a card's digits, and behind
     * "DUE" no dash: it can be a date's.
     */
    private val SPACED = pattern(
        "(\\b(?:$SUM)\\b(?:[^a-z0-9]{0,3}[0-9]{1,3}|.{0,40}\\bS ?[0-9]{1,4})|" +
            "\\b(?:$TOTAL) DUE\\b[^a-z0-9]{0,3}[0-9]{1,3}(?= )|" +
            "\\b(?:$SUM|VISA|MASTERCARD|CREDIT|DEBIT|CARD|CASH|CHANGE|TENDERED|PAID|DUE)\\b" +
            ".{0,40}\\p{Sc} ?[0-9]{1,4})[ -]([0-9]{2})$",
    )
}
