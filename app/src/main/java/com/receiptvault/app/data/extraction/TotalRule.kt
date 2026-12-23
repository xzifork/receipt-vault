package com.receiptvault.app.data.extraction

import kotlin.math.abs

/**
 * Finds the total: the amount paid, a printed tip included. Every amount on the paper gets points for the words on its
 * row (or on the row above, when label and amount stand on separate rows) and for fitting the other amounts: subtotal
 * plus tax, cash minus change, the payment, a total before the tip plus the tip. The amount with the most points is the
 * total; it is sure only when something else on the paper confirms it.
 *
 * Amounts are compared without their minus, in cents.
 */
internal object TotalRule {

    /**
     * @param amounts every amount on the paper, the likeliest total first.
     * @param isFound whether the first one is filled in as the total.
     * @param unsure whether that one may be wrong.
     */
    class Result(val amounts: List<Candidate>, val isFound: Boolean, val unsure: Boolean)

    fun find(rows: List<String>): Result {
        val exact = Paper(rows, rows.map(Amounts::withDecimals))
        if (exact.hasLabelledTotal) return exact.result()
        // No amount with two decimals stands beside a total word: "¥1200", "1,234" and "12.5" count there as well.
        // Whole numbers on other rows are not taken as amounts, but the total is then not the only one.
        val whole = Paper(
            rows,
            rows.mapIndexed { i, row ->
                val belowTotal = i > 0 && isTotal(rows[i - 1]) && !WORD.containsMatchIn(row) && Amounts.any(rows[i - 1]).isEmpty()
                if (isTotal(row) || belowTotal) Amounts.any(row) else Amounts.withDecimals(row)
            },
            otherNumbers = rows.flatMap(Amounts::wholeAtEnd),
        )
        return if (whole.hasLabelledTotal) whole.result() else exact.result()
    }

    /** @param otherNumbers numbers that are no amounts of the paper, but could be. */
    private class Paper(val rows: List<String>, val amounts: List<List<Amount>>, val otherNumbers: List<Long> = emptyList()) {
        private val cents = amounts.map { row -> row.map { it.cents } }
        private val scores = mutableMapOf<Long, Double>()
        private val count = mutableMapOf<Long, Int>()

        /** The rows that name a payment. */
        private val paymentRows = rowsWith { PAID.containsMatchIn(it) && !CHANGE.containsMatchIn(it) }

        /**
         * The rows that name a total. "TOTAL INCL TAX 6.00" is the tax itself beside a total of more than four times that;
         * with more it can be the total after a discount.
         */
        private val totalRows: Set<Int> = run {
            val named = rowsWith(::isTotal)
            val most = named.flatMap(::near).maxOrNull() ?: 0
            fun isTax(row: Int) = INCLUDED.containsMatchIn(rows[row]) && TAX.containsMatchIn(rows[row]) &&
                near(row).let { it.isNotEmpty() && it.max() * 4 < most }
            named.filterNot(::isTax).toSet()
        }

        /** The rows of the change given back: below the first total or payment, or with nothing else on them; not "OIL CHANGE". */
        private val changeRows = run {
            val first = rows.indices.firstOrNull { (it in totalRows || it in paymentRows) && near(it).isNotEmpty() } ?: rows.size
            rowsWith { CHANGE.containsMatchIn(it) }
                .filter { it > first || cents[it].isNotEmpty() && ONLY_CHANGE.matches(Amounts.withoutAmounts(rows[it])) }
        }
        private val tips = lastAmounts { TIP.containsMatchIn(it) && !TOTAL.containsMatchIn(it) && '%' !in it }.filter { it != 0L }

        /** The row an amount got its points on. */
        private val bestRow = mutableMapOf<Long, Int>()

        init {
            score()
        }

        val hasLabelledTotal: Boolean get() = scores.values.any { it >= LABELLED }

        fun result(): Result {
            val ranked = scores.keys.sortedWith(
                compareByDescending<Long> { scores.getValue(it) }
                    .thenByDescending { if (scores.getValue(it) >= LABELLED) it else 0 }
                    .thenByDescending { count.getValue(it) }
                    .thenByDescending { it },
            )
            val total = ranked.firstOrNull() ?: return Result(emptyList(), isFound = false, unsure = false)
            val rivals = ranked.drop(1).filter { scores.getValue(it) >= LABELLED }
            // Without any total word the likeliest amount is still filled in, marked; but not one labelled "DUE" alone.
            val isGuess = scores.getValue(total) <= 0.0
            return Result(
                amounts = ranked.map { value ->
                    val row = bestRow.getValue(value)
                    Candidate(amounts[row].first { it.cents == value }.text, row)
                },
                isFound = !isGuess || rows.indices.none { total in cents[it] && DUE.containsMatchIn(rows[it]) },
                unsure = !isSure(evidence(total), rivals.isNotEmpty()),
            )
        }

        private fun score() {
            val paid = paymentRows.flatMap(::near)
            val change = changeRows.mapNotNull { near(it).lastOrNull() }
            rows.forEachIndexed { i, row ->
                cents[i].toSet().filter { it != 0L || TOTAL.containsMatchIn(row) }.forEach { value ->
                    count[value] = (count[value] ?: 0) + 1
                    val points = labelPoints(i)
                    if (value !in scores || points > scores.getValue(value)) {
                        scores[value] = points
                        bestRow[value] = i
                    }
                }
            }
            val subtotals = lastAmounts { SUBTOTAL_OR_NET.containsMatchIn(it) }.filter { it != 0L }
            val taxes = lastAmounts { TAX.containsMatchIn(it) && !TAX_INCLUDED.containsMatchIn(it) }.filter { it != 0L }
            val sums = subtotals.flatMap { a -> taxes.map { b -> a + b } }
            val roundings = rowsWith { ROUNDING.containsMatchIn(it) && !TOTAL.containsMatchIn(it) }
                .flatMap { cents[it] }.filter { it in 1L..4L }
            val differences = paid.flatMap { p -> change.map { c -> p - c } }.filter { it > 0 }.toSet()
            // "Balance due 0.00" beside a total: nothing is left to pay, and the total is the other amount.
            if (scores.any { (value, points) -> value != 0L && points >= LABELLED }) scores.remove(0L)
            scores.keys.toList().forEach { value ->
                var points = scores.getValue(value)
                if (sums.any { abs(value - it) <= 4 }) points += 3
                val rounded = value % 5 == 0L && roundings.any { r ->
                    listOf(value - r, value + r).any { (scores[it] ?: 0.0) >= 4 }
                }
                if (rounded) points += 3
                if (value in differences) points += 3
                if (value in paid) points += 1
                scores[value] = points
            }
            // Cash handed over, with change that leads to another amount on the paper, is not the total.
            scores.keys.filter { value -> value in paid && change.any { it > 0 && value - it in count } }
                .forEach { scores[it] = minOf(scores.getValue(it), HANDED_OVER) }
            addTips(paid)
        }

        /** The total before the tip, plus the tip, is the total when that amount was paid or stands beside a total word. */
        private fun addTips(paid: List<Long>) {
            scores.keys.toList().filter { scores.getValue(it) >= LABELLED }.forEach { value ->
                tips.map { value + it }.filter { it in scores }.forEach { withTip ->
                    val confirmed = withTip in paid ||
                        totalRows.any { cents[it].toSet() == setOf(withTip) }
                    if (confirmed) scores[withTip] = maxOf(scores.getValue(withTip), scores.getValue(value) + 3)
                }
            }
        }

        /** The points an amount on row [i] gets for the words beside, above or below it. */
        private fun labelPoints(i: Int): Double {
            val row = rows[i]
            val above = rows.getOrNull(i - 1)
            val severalAmounts = cents[i].toSet().size > 1
            return when {
                i in totalRows -> labelled(row, if (severalAmounts) 1.0 else 4.0)
                above != null && cents[i - 1].isEmpty() && i - 1 in totalRows -> labelled(above, if (severalAmounts) 1.0 else 3.0)
                i + 1 < rows.size && cents[i + 1].isEmpty() && i + 1 in totalRows -> 2.5
                TOTAL.containsMatchIn(row) -> 0.5
                else -> 0.0
            }
        }

        private fun labelled(label: String, points: Double): Double = when {
            points < LABELLED -> points
            FINAL.containsMatchIn(label) -> points + 4
            STRONG.containsMatchIn(label) -> points + 2
            else -> points
        }

        private fun rowsWith(test: (String) -> Boolean): List<Int> = rows.indices.filter { test(rows[it]) }

        private fun lastAmounts(test: (String) -> Boolean): List<Long> = rowsWith(test).mapNotNull { cents[it].lastOrNull() }

        /** The amounts of row [i], or of the row below it when row [i] has none and that one has no words. */
        private fun near(i: Int): List<Long> = cents[i].ifEmpty {
            if (i + 1 < rows.size && !WORD.containsMatchIn(Amounts.withoutAmounts(rows[i + 1]))) cents[i + 1] else emptyList()
        }

        private fun evidence(total: Long): Set<Evidence> = buildSet {
            val payments = paymentRows.flatMap { cents[it] }
            val change = changeRows.mapNotNull { cents[it].lastOrNull() }
            val all = cents.flatten()
            if (totalRows.any { total in cents[it] }) add(Evidence.WORD)
            if (total in payments) {
                add(Evidence.PAID)
                if (tips.any { total - it in all }) add(Evidence.TIP)
            }
            if ((all + otherNumbers).filter { it != 0L }.toSet().size == 1) add(Evidence.ONLY)
            if (payments.any { p -> change.any { it != 0L && p - it == total } }) add(Evidence.CASH_MINUS_CHANGE)
            val subtotals = lastAmounts { SUBTOTAL.containsMatchIn(it) }.filter { it != 0L }
            val taxes = lastAmounts { TAX_OR_TIP.containsMatchIn(it) && !SUBTOTAL.containsMatchIn(it) }.filter { it != 0L }
            if (subtotals.any { s -> (taxes + taxes.sum()).any { it != 0L && abs(s + it - total) <= 1 } }) add(Evidence.SUBTOTAL_PLUS_TAX)
            if (isSumOfItems(total)) add(Evidence.ITEMS)
            if (all.count { it == total } >= 2) add(Evidence.TWICE)
            if (Evidence.CASH_MINUS_CHANGE !in this) {
                val charged = rowsWith { PAYMENT.containsMatchIn(it) && !CHANGE.containsMatchIn(it) && !NOT_TOTAL.containsMatchIn(it) }
                    .flatMap { cents[it] }.filter { it != 0L }
                if (charged.isNotEmpty() && total !in charged && charged.max() > total) add(Evidence.AGAINST)
                if (total in charged && change.any { it > 0 }) add(Evidence.AGAINST)
            }
        }

        /** Whether the last amounts of at least two rows right above [total]'s first row add up to it. */
        private fun isSumOfItems(total: Long): Boolean {
            val first = cents.indexOfFirst { total in it }
            var sum = 0L
            for (i in first - 1 downTo 0) {
                cents[i].lastOrNull()?.let { sum += it }
                if (sum == total && i < first - 1) return true
            }
            return false
        }

        private fun isSure(evidence: Set<Evidence>, hasRival: Boolean): Boolean {
            if (Evidence.AGAINST in evidence) return false
            val strong = evidence intersect STRONG_EVIDENCE
            val computed = Evidence.CASH_MINUS_CHANGE in evidence || Evidence.SUBTOTAL_PLUS_TAX in evidence
            val hasWord = Evidence.WORD in evidence
            return strong.isNotEmpty() && (hasWord || strong.size > 1) && (!hasRival || computed) ||
                hasWord && !hasRival && evidence.size > 1
        }
    }

    private enum class Evidence { WORD, PAID, TIP, ONLY, CASH_MINUS_CHANGE, SUBTOTAL_PLUS_TAX, ITEMS, TWICE, AGAINST }

    private val STRONG_EVIDENCE = setOf(Evidence.PAID, Evidence.CASH_MINUS_CHANGE, Evidence.SUBTOTAL_PLUS_TAX, Evidence.ITEMS)

    /** From this many points on, an amount stands beside a total word. */
    private const val LABELLED = 3.0
    private const val HANDED_OVER = 0.4

    private fun isTotal(row: String): Boolean = TOTAL.containsMatchIn(row) && !NOT_TOTAL.containsMatchIn(row)

    private fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

    // OCR often reads O as 0.
    private val TOTAL = words(
        "BAL\\.? ?DUE|GROSS AMT|PAY (?:THIS )?AMOUNT|T[O0]TA?L|BILL ?AMOUNT|PLEASE ?PAY|AMOUNT DUE|AMT DUE|AMOUNT PAYABLE|" +
            "\\bNETT?\\b|BALANCE DUE|PAYABLE|TO ?PAY",
    )
    private val NOT_TOTAL = words(
        "COUPON|NUMBER OF|S.{0,2}B ?T[O0]T|SOUS|ZWISCHEN|FUEL|RECIPIENT|T[O0]TAL PAID|SUB|INCLUDES|(?:GST|VAT|TAX) *INCLUDED|" +
            "FOOD|BEV|(?:GST|TAX|VAT) *PAYABLE|(?<!INCL?[. ]{1,3}|INCLUDING |AFTER )TAX\\b(?! *INCL)|" +
            "TOTAL *(?:GST|TAX|VAT|DISC|SAV|QTY|ITEM|#|WINE)|EXC?L|DISC|QTY|ITEM|SAV(?:E|ING)|CHANGE|TENDER|POINT|TIP\\b",
    )
    private val STRONG = words("GRAND|ROUNDED|AFTER|INC?L")
    private val FINAL = words("DUE|PAYABLE|TO PAY")
    private val DUE = words("\\bDUE\\b")
    private val PAID = words("CASH|VISA|MASTER|CARD|TENDER|PAID|DEBIT|CREDIT|AMEX")
    private val PAYMENT = words("CASH|PAYMENT|VISA|MASTER|CARD|PAID|DEBIT|CREDIT|AMEX|CHARGED|TEND")
    private val CHANGE = words("(?<![A-Z])CHANGE(?:DUE)?(?![A-Z])")
    private val ONLY_CHANGE = words("\\W*CHANGE ?(?:DUE)?\\W*")
    private val TAX = words("GST|TAX|VAT")
    private val INCLUDED = words("\\bINC(?:L|\\b)")
    private val TAX_INCLUDED = words("INC?L|EXC?L|SUB")
    private val TAX_OR_TIP = words("GST|TAX|VAT|TIP|GRAT|SERV")
    private val SUBTOTAL = words("SUB")
    private val SUBTOTAL_OR_NET = words("SUB|EXC?L")
    private val ROUNDING = words("ROUND")
    private val TIP = words("\\bTIPS?\\b|GRATUITY")
    private val WORD = Regex("[A-Za-z]{3}")
}
