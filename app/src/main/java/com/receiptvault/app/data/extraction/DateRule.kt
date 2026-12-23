package com.receiptvault.app.data.extraction

import java.time.DateTimeException
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Finds the date of the purchase. A date beside a time or the word "Date" comes before others, and a return, expiry or
 * due date is taken only when the paper shows no other. A date after the day of the scan or photo is none.
 */
internal object DateRule {

    /** The dates in order of preference, the found one first, then its other reading (03/04); and whether it may be wrong. */
    class Result(val dates: List<Candidate>, val unsure: Boolean)

    /**
     * @param capturedOn the day of the scan or photo.
     * @param dayFirst whether 03/04 is the third of April where the phone's region is.
     * @param foreignCurrency whether the paper shows another currency than the region's.
     */
    fun find(rows: List<String>, capturedOn: LocalDate, dayFirst: Boolean, foreignCurrency: Boolean): Result {
        val dates = rows.flatMapIndexed { i, row -> datesOf(row, i, capturedOn, dayFirst) }
            .sortedWith(compareBy({ it.isLater }, { !it.isBesideTimeOrLabel }, { it.isBeforeAmount }))
        val found = dates.firstOrNull() ?: return Result(emptyList(), false)
        val candidates = dates.flatMap { date -> listOfNotNull(date.date, date.other).map { Candidate(it.toString(), date.row) } }
        return Result(candidates.distinctBy { it.value }, found.isContradicted(capturedOn, foreignCurrency))
    }

    private class PrintedDate(
        val row: Int,
        val date: LocalDate,
        /** Another reading of the same digits (03/04, 26-12-05), when that is a day up to the scan as well. */
        val other: LocalDate?,
        /** [date] is not read in the region's order, as that gives a day after the scan or an unlikely one. */
        val isReordered: Boolean,
        val isLater: Boolean,
        val isBesideTimeOrLabel: Boolean,
        val isBeforeAmount: Boolean,
    ) {
        fun isContradicted(capturedOn: LocalDate, foreignCurrency: Boolean): Boolean {
            if (isReordered) return true
            if (other == null || other == date) return false
            return foreignCurrency || isLikelier(other, date, capturedOn)
        }
    }

    /** Whether [other] lies only days before the scan and [date] months. */
    private fun isLikelier(other: LocalDate, date: LocalDate, capturedOn: LocalDate): Boolean =
        ChronoUnit.DAYS.between(other, capturedOn) <= RECENT_DAYS && ChronoUnit.DAYS.between(date, capturedOn) > OLD_DAYS

    private fun datesOf(printed: String, index: Int, capturedOn: LocalDate, dayFirst: Boolean): List<PrintedDate> {
        val row = JUL.replace(OCT.replace(printed, "OCT"), "JUL")
        val used = mutableListOf<IntRange>()
        val dates = mutableListOf<PrintedDate>()
        fun add(match: MatchResult, reading: LocalDate?, other: LocalDate?, yearFirst: LocalDate?) {
            val fits = reading?.takeIf { it in FIRST_DAY..capturedOn }
            val otherFits = other?.takeIf { it in FIRST_DAY..capturedOn }
            val inOrder = fits ?: otherFits
            val reordered = yearFirst?.takeIf { it <= capturedOn && isLikelier(it, inOrder ?: FIRST_DAY, capturedOn) }
            val date = reordered ?: inOrder ?: return
            used += match.range
            dates += PrintedDate(
                row = index,
                date = date,
                other = if (reordered != null) inOrder else otherFits.takeIf { fits != null },
                isReordered = reordered != null || fits == null && reading != null,
                isLater = LATER.containsMatchIn(row.substring(0, match.range.first).takeLast(LABEL_LENGTH)),
                isBesideTimeOrLabel = TIME_OR_LABEL.containsMatchIn(row),
                isBeforeAmount = AMOUNT_AT_END.containsMatchIn(row),
            )
        }
        fun each(pattern: Regex, reading: (List<String>) -> List<LocalDate?>) = pattern.findAll(row).forEach { match ->
            if (used.any { it.first <= match.range.last && match.range.first <= it.last }) return@forEach
            val readings = reading(match.groupValues)
            add(match, readings[0], readings.getOrNull(1), readings.getOrNull(2))
        }
        MONTH_FIRST.forEach { pattern -> each(pattern) { (_, month, day, year) -> listOf(dateOf(year, monthOf(month), day)) } }
        each(DAY_FIRST) { (_, day, month, year) -> listOf(dateOf(year, monthOf(month), day)) }
        each(YEAR_FIRST) { (_, year, _, month, day) -> listOf(dateOf(year, month.toInt(), day)) }
        each(NUMBERS) { (_, a, _, b, year) ->
            val monthDay = dateOf(year, a.toInt(), b)
            val dayMonth = dateOf(year, b.toInt(), a)
            // 26-12-05, the year first.
            val yearFirst = if (a.length == 2 && year.length == 2) dateOf(a, b.toInt(), year) else null
            if (dayFirst) listOf(dayMonth, monthDay, yearFirst) else listOf(monthDay, dayMonth, yearFirst)
        }
        return dates
    }

    private fun dateOf(year: String, month: Int, day: String): LocalDate? = try {
        LocalDate.of(year.toInt().let { if (it < 100) 2000 + it else it }, month, day.toInt())
    } catch (e: DateTimeException) {
        null
    }

    private fun monthOf(name: String): Int = MONTHS.indexOf(name.take(3).uppercase()) + 1

    /** The date is unsure when its other reading is at most this many days before the scan … */
    private const val RECENT_DAYS = 14L

    /** … and the date itself more than this many. */
    private const val OLD_DAYS = 31L
    private const val LABEL_LENGTH = 22
    private val FIRST_DAY = LocalDate.of(1990, 1, 1)

    private val MONTHS = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
    private const val NAME = "(JAN(?:UARY)?|FEB(?:RUARY)?|MAR(?:CH)?|APR(?:IL)?|MAY|JUNE?|JULY?|AUG(?:UST)?|SEPT?(?:EMBER)?|" +
        "OCT(?:OBER)?|NOV(?:EMBER)?|DEC(?:EMBER)?)"

    /** A year of four digits, also with a time glued on, or of two that are not the start of a time. */
    private const val YEAR = "(20[0-9]{2}(?![0-9])|20[0-9]{2}(?=[0-9]{1,2}:)|[0-9]{2}(?![0-9]|:[0-9]{2}))"
    private const val DAY = "([0-9]{1,2})(?:ST|ND|RD|TH)?"

    private fun pattern(text: String) = Regex(text, RegexOption.IGNORE_CASE)

    private val MONTH_FIRST = listOf(
        // Dec 21, 2013; Dec.21'13; Dec-21-13
        pattern("(?<![A-Z])$NAME\\.?[\\s/-]{0,2}$DAY(?:\\s?['’`]\\s?|\\s?,\\s?|[./-]\\s?)$YEAR"),
        // Dec 21 2013
        pattern("(?<![A-Z])$NAME\\.?[\\s/-]{0,2}$DAY\\s+(20[0-9]{2})(?![0-9])"),
        // Jun 24 20:49:53 2018
        pattern("(?<![A-Z])$NAME\\.?\\s?([0-9]{1,2})\\s+[0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?\\s*(?:[AP]M)?\\s*(?:[A-Z]{3}\\s)?(20[0-9]{2})"),
    )
    private val DAY_FIRST = pattern("(?<![0-9])$DAY[\\s.,/-]{0,2}$NAME[\\s.,/'’-]{0,3}$YEAR")
    private val YEAR_FIRST = Regex("(?<![0-9.,$/])(20[0-9]{2})([/.-])([0-9]{1,2})\\2([0-9]{1,2})(?![0-9])")
    private val NUMBERS = Regex(
        "(?<![0-9.,$/-])([0-9]{1,2})\\s?([/.-])\\2?\\s?([0-9]{1,2})\\s?\\2{1,2}\\s?(20[0-9]{2}|[0-9]{2})(?=[^0-9]|$|[0-9]{1,2}:)",
    )

    // Misread by the OCR: "0ct", "Ju1".
    private val OCT = pattern("(?<![A-Z])[0D]CT(?![A-Z])")
    private val JUL = pattern("(?<![A-Z])JU[1I](?![A-Z0-9])")

    private val LATER = pattern(
        "EXPIR|RETURN|VALID|UNTIL|THRU|THROUGH|\\bBY\\b|DUE|BIRTH|DOB|SINCE|WARRANT|EFFECTIVE",
    )
    private val TIME_OR_LABEL = pattern("[0-9]:[0-9]{2}|DATE")
    private val AMOUNT_AT_END = Regex("[0-9][.,][0-9]{2}\\s*$")
}
