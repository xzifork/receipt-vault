package com.receiptvault.app.data.extraction

import java.time.DateTimeException
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Finds the date of the purchase. A date beside a time or the word "Date" comes before others, and so does one with the
 * month's name at the top of the paper (a ride's, above the card's charge). A return, expiry or due date is taken only when
 * the paper shows no other. Of a stay or rental it is the departure, or else the latest date (the last night, the payment).
 * A date after the day of the scan or photo is none.
 */
internal object DateRule {

    /** The dates in order of preference, the found one first, then the other readings (03/04); and whether it may be wrong. */
    class Result(val dates: List<Candidate>, val unsure: Boolean)

    /**
     * @param capturedOn the day of the scan or photo.
     * @param dayFirst whether 03/04 is the third of April where the phone's region is.
     * @param isForeign whether the paper shows another currency than the region's, or comes from a day-first country.
     */
    fun find(rows: List<String>, capturedOn: LocalDate, dayFirst: Boolean, isForeign: Boolean): Result {
        val printed = rows.flatMapIndexed { i, row -> datesOf(row, i, capturedOn, dayFirst, isForeign) }
        val misread = rows.takeIf { printed.all { it.isLater || it.isOld } }.orEmpty()
            .flatMapIndexed { i, row -> misreadDatesOf(row, i, capturedOn, dayFirst) }
        val damaged = rows.takeIf { (printed + misread).all { it.isOld } }.orEmpty()
            .flatMapIndexed { i, row -> damagedDatesOf(row, i, capturedOn, dayFirst) }
        val isStay = rows.any(STAY::containsMatchIn) || printed.any { it.isDeparture }
        val order: Comparator<PrintedDate> = if (isStay) {
            compareBy<PrintedDate>({ it.isOld }, { !it.isDeparture }, { it.isLater }).thenByDescending { it.date }
        } else {
            compareBy({ it.isOld }, { it.isLater }, { !it.comesFirst }, { it.isBeforeAmount })
        }
        val dates = (printed + misread + damaged).sortedWith(order)
        val found = dates.firstOrNull() ?: return Result(emptyList(), false)
        val candidates = dates.flatMap { date -> (listOf(date.date) + date.others).map { it to date.row } }
            // 12/05/26 can also be a day in 2012: offered after the other dates on the paper.
            .sortedBy { (date) -> isYearsOlder(date, found.date) }
            .map { (date, row) -> Candidate(date.toString(), row) }
        val isOnlyRepaired = dates.none { it.date == found.date && !it.isRepaired }
        val isOneOfAStay = found.isDeparture || isStay && dates.any { it.date != found.date }
        return Result(
            candidates.distinctBy { it.value },
            found.isUnsure || found.isOld || found.hasLaterLabel || isOnlyRepaired || isOneOfAStay ||
                dates.any { !it.isLater && isMisread(it.date, found.date) },
        )
    }

    /** Whether two dates are the same but for a digit missing in the day or month: "10/17/26" and "1/17/26". */
    private fun isMisread(a: LocalDate, b: LocalDate): Boolean {
        fun isPart(x: Int, y: Int) = x != y && ("$x" in "$y" || "$y" in "$x")
        return a.year == b.year &&
            (a.dayOfMonth == b.dayOfMonth && isPart(a.monthValue, b.monthValue) || a.month == b.month && isPart(a.dayOfMonth, b.dayOfMonth))
    }

    private class PrintedDate(
        val row: Int,
        val date: LocalDate,
        /** The other readings of the same digits (03/04, 26-12-05) that are days up to the scan as well. */
        val others: List<LocalDate>,
        val isUnsure: Boolean,
        /** Whether it was not printed as it was read here ([readable], [withZeros]). */
        val isRepaired: Boolean,
        /** Whether its label is one for a later day than the purchase ("Expires", also a departure after the scan). */
        val hasLaterLabel: Boolean,
        /** Whether it stands right behind "Check out", "Departure" or "Exit", and is no later than the scan as it is printed. */
        val isDeparture: Boolean,
        /** Whether it is a year-first reading of digits that can also be a day after the scan ("01/09/27"). */
        val isAfterScan: Boolean,
        /** Whether it stands beside a time or the word "Date", or at the top with the month's name. */
        val comesFirst: Boolean,
        val isBeforeAmount: Boolean,
    ) {
        /** Whether it comes after the paper's other dates. */
        val isLater: Boolean get() = hasLaterLabel || isAfterScan

        /** Whether its two digits are read as a year of the 1990s: rare, so any other date comes first. */
        val isOld: Boolean get() = date.year < 2000
    }

    /** Whether [other] lies only days before the scan and [date] months. */
    private fun isLikelier(other: LocalDate, date: LocalDate, capturedOn: LocalDate): Boolean =
        ChronoUnit.DAYS.between(other, capturedOn) <= RECENT_DAYS && ChronoUnit.DAYS.between(date, capturedOn) > OLD_DAYS

    private fun isYearsOlder(date: LocalDate, than: LocalDate): Boolean = date < than.minusYears(YEARS)

    private fun datesOf(printed: String, index: Int, capturedOn: LocalDate, dayFirst: Boolean, isForeign: Boolean): List<PrintedDate> {
        val row = readable(printed, capturedOn)
        val used = mutableListOf<IntRange>()
        val dates = mutableListOf<PrintedDate>()
        fun add(match: MatchResult, readings: List<LocalDate?>) {
            val (inOrder, otherOrder, anyYearFirst) = List(3) { i -> readings.getOrNull(i)?.takeIf { it in FIRST_DAY..capturedOn } }
            // Beside a day after the scan ("Return by 01/09/27") only a year of now is one.
            val isAfterScan = readings.take(2).any { it != null && it > capturedOn }
            val yearFirst = anyYearFirst?.takeIf { !isAfterScan || it.year >= capturedOn.year - 1 }
            val yearLast = inOrder ?: otherOrder
            val lastYear = capturedOn.minusYears(1)
            val isYearFirst = yearFirst != null && (
                yearLast == null || isLikelier(yearFirst, yearLast, capturedOn) ||
                    inOrder == null && yearFirst > lastYear && isYearsOlder(yearLast, yearFirst)
                )
            val mayBeYearFirst = yearFirst != null && yearLast != null && yearFirst > yearLast &&
                (yearFirst > lastYear || inOrder == null && isYearsOlder(yearLast, yearFirst))
            val date = (if (isYearFirst) yearFirst else yearLast) ?: return
            used += match.range
            val isDeparture = isDeparture(row, match)
            val isAhead = readings[0].let { it != null && it > capturedOn }
            dates += PrintedDate(
                row = index,
                date = date,
                others = listOfNotNull(inOrder, otherOrder, yearFirst) - date,
                // Read in the region's order it is a day after the scan, or another reading is as likely.
                isUnsure = readings[0] != null && inOrder == null || mayBeYearFirst ||
                    inOrder != null && otherOrder != null && otherOrder != inOrder &&
                    (isForeign || isLikelier(otherOrder, inOrder, capturedOn)),
                isRepaired = match.value !in printed,
                hasLaterLabel = hasLaterLabel(row, match) || isDeparture && isAhead,
                isDeparture = isDeparture && !isAhead,
                isAfterScan = isYearFirst && isAfterScan,
                comesFirst = TIME_OR_LABEL.containsMatchIn(row) || index < TOP_ROWS && match.value.any { it.isLetter() },
                isBeforeAmount = AMOUNT_AT_END.containsMatchIn(row),
            )
        }
        fun each(pattern: Regex, reading: (List<String>) -> List<LocalDate?>) = pattern.findAll(row).forEach { match ->
            if (used.any { it.first <= match.range.last && match.range.first <= it.last }) return@forEach
            add(match, reading(match.groupValues))
        }
        MONTH_FIRST.forEach { pattern -> each(pattern) { (_, month, day, year) -> listOf(dateOf(year, monthOf(month), day)) } }
        each(DAY_FIRST) { (_, day, month, year) -> listOf(dateOf(year, monthOf(month), day)) }
        each(YEAR_FIRST) { (_, year, _, month, day) -> listOf(dateOf(year, month.toInt(), day)) }
        each(NUMBERS) { (_, a, _, b, year) ->
            // 26-12-05, the year first; but the 9 of "96/06/24" is a misread 0.
            val yearFirst = if (a.length == 2 && year.length == 2 && a[0] != '9') dateOf(a, b.toInt(), year) else null
            bothOrders(a, b, year, dayFirst) + yearFirst
        }
        return dates
    }

    /**
     * The dates on a row that are no day of any month as they are printed: a 0 is often read as 8 or 9 ("88/14/2026").
     * Only for a paper without another date of the purchase, and as every date that is put right unsure.
     */
    private fun misreadDatesOf(printed: String, index: Int, capturedOn: LocalDate, dayFirst: Boolean): List<PrintedDate> {
        val row = readable(printed, capturedOn)
        return NUMBERS.findAll(row).mapNotNull { match ->
            val (_, a, _, b, year) = match.groupValues
            if (dateOf(year, a.toInt(), b) != null || dateOf(year, b.toInt(), a) != null) return@mapNotNull null
            val (month, day) = if (dayFirst) b to a else a to b
            val date = withZeros(month, 12).flatMap { m -> withZeros(day, 31).mapNotNull { d -> dateOf(year, m.toInt(), d) } }
                .filter { it in FIRST_DAY..capturedOn }.distinct().singleOrNull() ?: return@mapNotNull null
            repaired(row, index, match, listOf(date))
        }.toList()
    }

    /**
     * The dates on a row whose marks are misread or lost ("10 18:2026", "2026-10--18", "1018/2026", "1)--08-2026"): with a
     * year of four digits, or right beside a time or the word "Date". Only for a paper without any other date, and as every date
     * that is put right unsure.
     */
    private fun damagedDatesOf(printed: String, index: Int, capturedOn: LocalDate, dayFirst: Boolean): List<PrintedDate> {
        val row = BRACKET.replace(readable(printed, capturedOn), "1")
        fun isBesideTimeOrLabel(match: MatchResult) = TIME_OR_LABEL_BEFORE.containsMatchIn(row.substring(0, match.range.first)) ||
            TIME_BEHIND.containsMatchIn(row.substring(match.range.last + 1))
        // "Trans 1018 2026": with spaces alone it can be other numbers.
        val withYear = DAMAGED.findAll(row).filter { match -> match.value.any { it != ' ' && !it.isDigit() } || isBesideTimeOrLabel(match) }
        val short = DAMAGED_SHORT.findAll(row).filter(::isBesideTimeOrLabel)
        val readings = (withYear + short).map { match ->
            val (_, a, b, year) = match.groupValues
            match to bothOrders(a, b, year, dayFirst)
        } + DAMAGED_YEAR_FIRST.findAll(row).map { match ->
            val (_, year, month, day) = match.groupValues
            match to listOf(dateOf(year, month.toInt(), day))
        }
        return readings.mapNotNull { (match, days) ->
            val dates = days.filterNotNull().filter { it in FIRST_DAY..capturedOn }.distinct()
            if (dates.isEmpty()) null else repaired(row, index, match, dates)
        }.toList()
    }

    /** The first of [dates], the readings of [match], as one that is not printed so. */
    private fun repaired(row: String, index: Int, match: MatchResult, dates: List<LocalDate>) = PrintedDate(
        row = index,
        date = dates.first(),
        others = dates.drop(1),
        isUnsure = false,
        isRepaired = true,
        hasLaterLabel = hasLaterLabel(row, match),
        isDeparture = isDeparture(row, match),
        isAfterScan = false,
        comesFirst = TIME_OR_LABEL.containsMatchIn(row),
        isBeforeAmount = AMOUNT_AT_END.containsMatchIn(row),
    )

    /** [number], or when it is no day or month up to [last], what it can be with an 8 or 9 in it a misread 0. */
    private fun withZeros(number: String, last: Int): Set<String> = if (number.toInt() in 1..last) {
        setOf(number)
    } else {
        setOf(number.replaceFirst(EIGHT_OR_NINE, "0"), number.dropLast(1) + number.takeLast(1).replace(EIGHT_OR_NINE, "0"))
    }

    private fun hasLaterLabel(row: String, match: MatchResult): Boolean =
        row.substring(0, match.range.first).let { LATER.find(it, startIndex = maxOf(0, it.length - LABEL_LENGTH)) != null }

    private fun isDeparture(row: String, match: MatchResult): Boolean {
        val before = row.substring(0, match.range.first)
        // "Arrival/Departure: 10/12/2026 - 10/14/2026": the second one.
        val both = ARRIVAL_AND_DEPARTURE.find(before) ?: return DEPARTURE.containsMatchIn(before)
        return before.substring(both.range.last + 1).any(Char::isDigit)
    }

    /** [row] with misread months ("0ct", "Ju1") and years split by a space put right. */
    private fun readable(row: String, capturedOn: LocalDate): String =
        SPLIT_YEAR.replace(JUL.replace(OCT.replace(row, "OCT"), "JUL")) { match ->
            val year = match.value.filter { it != ' ' }
            // "10/17/20 26" can also be a day in 2020 and another number: only a year of now is one.
            if (match.value.startsWith("20 ") && year.toInt() !in capturedOn.year - 1..capturedOn.year) match.value else year
        }

    /** The day that [a], [b] and [year] are in the region's order, then in the other one. */
    private fun bothOrders(a: String, b: String, year: String, dayFirst: Boolean): List<LocalDate?> {
        val monthDay = dateOf(year, a.toInt(), b)
        val dayMonth = dateOf(year, b.toInt(), a)
        return if (dayFirst) listOf(dayMonth, monthDay) else listOf(monthDay, dayMonth)
    }

    private fun dateOf(year: String, month: Int, day: String): LocalDate? = try {
        LocalDate.of(fullYear(year.toInt()), month, day.toInt())
    } catch (e: DateTimeException) {
        null
    }

    /** "97" is 1997, older ones are too rare. */
    private fun fullYear(year: Int): Int = if (year < 90) 2000 + year else if (year < 100) 1900 + year else year

    private fun monthOf(name: String): Int = MONTHS.indexOf(name.take(3).uppercase()) + 1

    /** A date is unsure when another reading is at most this many days before the scan … */
    private const val RECENT_DAYS = 14L

    /** … and the date itself more than this many. */
    private const val OLD_DAYS = 31L

    /** From this many years on, an older reading is the less likely one. */
    private const val YEARS = 2L
    private const val LABEL_LENGTH = 22
    private const val TOP_ROWS = 3
    private val FIRST_DAY = LocalDate.of(1990, 1, 1)

    private val MONTHS = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
    const val MONTH_NAME = "(JAN(?:UARY)?|FEB(?:RUARY)?|MAR(?:CH)?|APR(?:IL)?|MAY|JUNE?|JULY?|AUG(?:UST)?|SEPT?(?:EMBER)?|" +
        "OCT(?:OBER)?|NOV(?:EMBER)?|DEC(?:EMBER)?)"

    /** A year of four digits, also with a time glued on, or of two that are not the start of a time. */
    private const val YEAR = "(20[0-9]{2}(?![0-9])|20[0-9]{2}(?=[0-9]{1,2}:)|[0-9]{2}(?![0-9]|:[0-9]{2}))"
    private const val DAY = "([0-9]{1,2})(?:ST|ND|RD|TH)?"

    private fun pattern(text: String) = Regex(text, RegexOption.IGNORE_CASE)

    private val MONTH_FIRST = listOf(
        // Dec 21, 2013; Dec.21'13; Dec.21"13; Dec-21-13
        pattern("(?<![A-Z])$MONTH_NAME\\.?[\\s/-]{0,2}$DAY(?:\\s?['’`\"]\\s?|\\s?,\\s?|[./-]\\s?)$YEAR"),
        // Dec 21 2013
        pattern("(?<![A-Z])$MONTH_NAME\\.?[\\s/-]{0,2}$DAY\\s+(20[0-9]{2})(?![0-9])"),
        // Jun 24 20:49:53 2018
        pattern("(?<![A-Z])$MONTH_NAME\\.?\\s?([0-9]{1,2})\\s+[0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?\\s*(?:[AP]M)?\\s*(?:[A-Z]{3}\\s)?(20[0-9]{2})"),
    )
    private val DAY_FIRST = pattern("(?<![0-9])$DAY[\\s.,/-]{0,2}$MONTH_NAME[\\s.,/'’\"-]{0,3}$YEAR")
    private val YEAR_FIRST = Regex("(?<![0-9.,$/])(20[0-9]{2})([/.-])([0-9]{1,2})\\2([0-9]{1,2})(?![0-9])")
    private val NUMBERS = Regex(
        "(?<![0-9.,$/-])([0-9]{1,2})\\s?([/.-])\\2?\\s?([0-9]{1,2})\\s?\\2{1,2}\\s?(20[0-9]{2}|[0-9]{2})(?=[^0-9]|$|[0-9]{1,2}:)",
    )

    private const val MARKS = "[ /.,'\"-]"

    // "18.102026" and "1018/2026" have one mark left; "2025-2026" is no day. "10:2026" can end a date, "10:20" is a time.
    private val DAMAGED = Regex(
        "(?<![0-9-])(?!20[0-9]{2}(?![0-9]))([0-9]{2}(?=[0-9]{2}$MARKS)|[0-9]{1,2}(?=$MARKS))$MARKS{0,3}" +
            "([0-9]{1,2})(?::|$MARKS{0,3})(20[0-9]{2})(?![0-9-])",
    )

    // With a slash, or as in 10.18."26; "10/2026" is a month.
    private val DAMAGED_SHORT = Regex(
        "(?<![0-9.,$/-])(?=[0-9]{2,4}/|[0-9]{2}[/.-][0-9]{2}[/.-])([0-9]{2})[/.-]?" +
            "(?!20[0-9]{2}(?![0-9]))([0-9]{2})[/.-]?\"?([0-9]{2})(?![0-9:-])",
    )
    private val DAMAGED_YEAR_FIRST = Regex(
        "(?<![0-9-])(?=[0-9 ]+[/-])(20[0-9]{2})[ /.-]{1,3}([0-9]{1,2})[ /.-]{1,3}([0-9]{1,2})(?![0-9:-])",
    )

    /** A 1 read as a bracket beside the rest of a date: "1)-08-2026". */
    private val BRACKET = Regex("(?<=[0-9/.-])[)\\]](?=[0-9/.-])")

    // Misread by the OCR: "0ct", "Ju1".
    private val OCT = pattern("(?<![A-Z])[0D]CT(?![A-Z])")
    private val JUL = pattern("(?<![A-Z])JU[1I](?![A-Z0-9])")

    /** "10/17/202 6", "10/17/2 026", or "10/17/20 26" with only a time behind it: "20" is a year of its own as well. */
    private val SPLIT_YEAR = Regex("(?<=[/.-] ?)(?:(?:20[0-9] [0-9]|2 0[0-9]{2})(?![0-9:/.])|20 [0-9]{2}(?=\\s*$| [0-9]{1,2}:[0-9]))")
    private val EIGHT_OR_NINE = Regex("[89]")

    private val LATER = pattern(
        "ARRIV|CHECK.?IN(?![A-Z])|PICK.?UP|DELIVER|EXPIR|RETURN|VALID|UNTIL|THRU|THROUGH|" +
            "(?<!\\b(?:SERVED|SOLD|PRINTED|ISSUED|PREPARED|PAID) )\\bBY\\b|DUE|BIRTH|DOB|SINCE|WARRANT|EFFECTIVE",
    )

    /** Words of a stay or rental; not "DEPARTMENT", "SELF CHECK OUT", "PICK-UP IN STORE", "Tea Room" or "Late Night". */
    private val STAY = pattern(
        "\\b(?:ARRIV|DEPART(?!MENT)|RETURN DATE|FOLIO|NIGHTS\\b|" +
            "(?:(?<!SELF[ -]?)CHECK.?(?:IN|OUT)|PICK.?UP)\\W*(?:DATE|TIME|LOCATION|RETURN|[0-9]{1,2}[/:.-]|$)|" +
            "ROOM\\W*(?:[0-9]|NO\\b|NUMBER|NAME|RATE|TYPE|CHARGE|TAX))|[0-9] NIGHT\\b",
    )

    private val DEPARTURE = pattern(
        "\\b(?:(?<!SELF[ -]?)CHECK(?:ED)?.?OUT|DEPART(?:URE|ED)?|EXIT(?:ED)?)(?:\\W*(?:DATE|TIME))*\\W*(?:(?:MON|TUE|WED|THU|FRI|SAT|SUN)[A-Z]*\\W*)?$",
    )

    private val ARRIVAL_AND_DEPARTURE = pattern(
        "\\b(?:ARRIV(?:AL|E|ED)?|CHECK.?IN)(?: DATE)?\\W{1,3}(?:(?:AND|TO) )?(?:DEPART(?:URE|ED)?|(?:CHECK.?)?OUT)\\b",
    )

    /** The minutes can be misread ("16:A2"). */
    private const val TIME = "(?:[0-9]:[0-9][0-9A-Z]|[0-9]{2}:[A-Z][0-9])"
    private val TIME_OR_LABEL = pattern("$TIME|DATE")
    private val TIME_OR_LABEL_BEFORE = pattern("(?:$TIME(?: ?[AP]M)?|DATE)\\W*$")
    private val TIME_BEHIND = pattern("^\\W*[0-9]{1,2}:[0-9]{2}")
    private val AMOUNT_AT_END = Regex("[0-9][.,][0-9]{2}\\s*$")
}
