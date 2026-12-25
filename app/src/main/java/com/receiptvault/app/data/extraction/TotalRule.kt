package com.receiptvault.app.data.extraction

import com.receiptvault.app.data.StoredValues
import java.math.BigDecimal
import kotlin.math.abs

/**
 * Finds the total: the amount paid, a printed tip included. Every amount on the paper gets points for the words on its
 * row (or on the row above or below, when label and amount stand on separate rows) and for fitting the other amounts: subtotal
 * plus tax, cash minus change, the payment, a total before the tip plus the tip. The amount with the most points is the
 * total; it is sure only when something else on the paper confirms it. On a paper without any word for the total it is
 * the largest amount that is not known to be something else.
 *
 * Amounts are compared without their minus, in cents.
 */
internal object TotalRule {

    /**
     * @param rows the paper's rows as they were read here, a lost point put back.
     * @param amounts every amount on the paper, the likeliest total first.
     * @param isFound whether the first one is filled in as the total.
     * @param unsure whether that one may be wrong.
     */
    class Result(val rows: List<String>, val amounts: List<Candidate>, val isFound: Boolean, val unsure: Boolean)

    /** @param repaired the rows whose amounts were put right ([Misreadings.withAmounts]). */
    fun find(rows: List<String>, repaired: Set<Int>): Result {
        val result = read(rows, repaired)
        val amounts = rows.map(Amounts::withDecimals).filter { it.isNotEmpty() }
        if (!result.unsure || amounts.size < 2 || rows.any(WHOLE_CURRENCY::containsMatchIn)) return result
        val largest = amounts.flatten().maxOf { it.cents }
        val pointed = rows.map { withLostPoint(it, largest) }
        return if (pointed == rows) result else read(pointed, repaired + rows.indices.filter { pointed[it] != rows[it] })
    }

    /** [row] with the point put back in "TOTAL 2150" or "TAX 1.20 BAL 2150", when that is about as much as the [largest] amount. */
    private fun withLostPoint(row: String, largest: Long): String {
        // "AMOUNT DUE BY 15 OCT 2026" ends with a year.
        if (!isTotal(row) || isSentence(row) || MONTH.containsMatchIn(row) || Amounts.withDecimals(row).isNotEmpty() && !isBalance(row)) return row
        return POINTLESS.replace(row) {
            val number = it.value
            if (number.toLong() in largest / 10..largest * 10) "${number.dropLast(2)}.${number.takeLast(2)}" else number
        }
    }

    private fun read(rows: List<String>, repaired: Set<Int>): Result {
        val exact = Paper(rows, repaired, rows.map(Amounts::withDecimals))
        if (exact.hasLabelledTotal) return exact.result()
        // No amount with two decimals stands beside a total word: "¥1200", "1,234" and "12.5" count there as well.
        // Whole numbers on other rows are not taken as amounts, but the total is then not the only one.
        val whole = Paper(
            rows,
            repaired,
            rows.mapIndexed { i, row ->
                val belowTotal = i > 0 && isTotal(rows[i - 1]) && !Amounts.hasWords(row) && Amounts.any(rows[i - 1]).isEmpty()
                val decimals = Amounts.withDecimals(row)
                when {
                    !isTotal(row) && !belowTotal -> decimals
                    // "Please pay the total amount by 15 Oct 2026"
                    isSentence(row) -> decimals.ifEmpty { Amounts.any(row).filter { Amounts.signBeside(row, it.text) != null } }
                    else -> Amounts.any(row)
                }
            },
            otherNumbers = rows.flatMap(Amounts::wholeAtEnd),
        )
        return if (whole.hasLabelledTotal) whole.result() else exact.result()
    }

    /** @param otherNumbers numbers that are no amounts of the paper, but could be. */
    private class Paper(
        val rows: List<String>,
        val repaired: Set<Int>,
        val amounts: List<List<Amount>>,
        val otherNumbers: List<Long> = emptyList(),
    ) {
        private val cents = amounts.map { row -> row.map { it.cents } }
        private val scores = mutableMapOf<Long, Double>()

        /** Whether a row holds a word that has an amount, but no amount. */
        private val isBareLabel = rows.mapIndexed { i, row ->
            cents[i].isEmpty() && (isTotal(row) || LABELS.any { it.containsMatchIn(row) })
        }

        /** The rows that name a payment. */
        private val paymentRows = rowsWith { PAID.containsMatchIn(it) && !CHANGE.containsMatchIn(it) && !OTHER_AMOUNT.containsMatchIn(it) }

        /**
         * For each row the one with its amounts: itself, or the row below or above when that holds only amounts and does not
         * belong to the label on its other side. Such amounts stand below their labels unless most of those with a label on
         * one side only stand above it; the last item's price below its name does not count.
         */
        private val amountRow: List<Int?> = run {
            fun isBareAmount(i: Int) = i in rows.indices && cents[i].isNotEmpty() && !Amounts.hasWords(rows[i])
            fun isLabel(i: Int) = isBareLabel.getOrElse(i) { false }
            val firstLabel = isBareLabel.indexOf(true)
            val bare = rows.indices.filter(::isBareAmount)
            val above = bare.count {
                // The last one belongs to the label below it, which has no other; but a card, a savings heading or a row
                // with a number of its own ("TAX ID 12-345") needs none.
                val below = rows.getOrElse(it + 1) { "" }
                val isLast = it == bare.last() && it + 1 !in paymentRows && !SAVINGS.containsMatchIn(below) && Amounts.any(below).isEmpty()
                val isItem = it < firstLabel && cents.getOrNull(it - 1)?.isEmpty() == true
                isLabel(it + 1) && (isLast || !isLabel(it - 1)) && !isItem
            }
            val side = if (above > bare.count { isLabel(it - 1) && !isLabel(it + 1) }) -1 else 1
            rows.indices.map { i ->
                when {
                    cents[i].isNotEmpty() -> i
                    // "TOTAL 12.5" has its own number, though it is no amount with two decimals.
                    isTotal(rows[i]) && Amounts.any(rows[i]).isNotEmpty() -> null
                    isBareAmount(i + side) -> i + side
                    isBareAmount(i - side) && !isLabel(i - 2 * side) && cents.getOrNull(i + side).isNullOrEmpty() -> i - side
                    else -> null
                }
            }
        }

        private val tipRows = rowsWith { TIP.containsMatchIn(it) && !TOTAL.containsMatchIn(it) && '%' !in it }
        private val taxRows = rowsWith { TAX.containsMatchIn(it) && !TAX_INCLUDED.containsMatchIn(it) }
        private val tips = tipRows.mapNotNull { near(it).lastOrNull() }.filter { it != 0L }

        /** The one tip that was given, not suggested; null when there are several, which can be a list to choose from. */
        private val givenTip = tipRows.filterNot { SUGGESTED.containsMatchIn(rows[it]) }.flatMap(::near).filter { it != 0L }
            .distinct().singleOrNull()
        private val taxes = taxRows.mapNotNull { near(it).lastOrNull() }.filter { it != 0L }

        /**
         * The rows that name a total. "TOTAL INCL TAX 6.00" is the tax itself beside a total of more than four times that;
         * with more it can be the total after a discount. "Balance 30.00" or "Balance due 30.00"
         * beside a larger total, or below any other total or a larger payment, is what is left, unless it is that total plus
         * the tip or tax. Of two balances without a payment between them, both can be the total; a row that repeats the first
         * one is its payment, also by another name.
         */
        private val totalRows: Set<Int> = run {
            val named = rowsWith(::isTotal)
            val most = named.flatMap(::near).maxOrNull() ?: 0
            fun isTax(row: Int) = INCLUDED.containsMatchIn(rows[row]) && TAX.containsMatchIn(rows[row]) &&
                near(row).let { it.isNotEmpty() && it.max() * 4 < most }
            val totals = named.filterNot { isTax(it) || isSavings(it) }
            fun isRepeated(row: Int, other: Int) = amountRow[row] != amountRow[other] && near(row).any { it != 0L && it in near(other) }
            // An earlier bill; its payment is not this one's.
            val earlier = rowsWith(EARLIER::containsMatchIn).flatMap(::near)
            // Nothing is charged below a payment: "Greeting card 6.00" above another item is one itself.
            fun isCharge(row: Int, payment: Int) = Amounts.hasWords(rows[row]) && near(row).any { it !in near(payment) } &&
                (LABELS + TIP + FEE_OR_CHECK).none { it.containsMatchIn(rows[row]) }
            fun isLeft(row: Int): Boolean {
                val left = near(row).maxOrNull() ?: return false
                val isBelowPayment = paymentRows.any { other ->
                    other < row && near(other).any { it > left && it !in earlier } && (other + 1 until row).none { isCharge(it, other) }
                }
                return isBelowPayment || totals.any { other ->
                    val isTotalWord = !isBalance(rows[other])
                    val isBelow = other < row && (isTotalWord || (other..row).any { it in paymentRows || it !in totals && isRepeated(it, other) })
                    near(other).any { (it != 0L && isBelow || it > left && isTotalWord) && left - it !in tips + taxes }
                }
            }
            totals.filterNot { isBalance(rows[it]) && isLeft(it) }.toSet()
        }

        /** Rows with a word that can mean the total; they count only on a paper without a better one. */
        private val weakRows = if (totalRows.flatMap(::near).any { it != 0L }) emptyList() else rowsWith(WEAK::containsMatchIn)

        /** The rows of the change given back: below the first total or payment, or with nothing else on them; not "OIL CHANGE". */
        private val changeRows = run {
            val first = rows.indices.firstOrNull { (it in totalRows || it in paymentRows) && near(it).isNotEmpty() } ?: rows.size
            rowsWith { CHANGE.containsMatchIn(it) }
                .filter { it > first || cents[it].isNotEmpty() && ONLY_CHANGE.matches(Amounts.withoutAmounts(rows[it])) }
        }

        /** The row an amount got its points on. */
        private val bestRow = mutableMapOf<Long, Int>()

        init {
            score()
        }

        val hasLabelledTotal: Boolean get() = scores.values.any { it >= LABELLED }

        fun result(): Result {
            val ranked = scores.keys.sortedWith(compareByDescending<Long> { scores.getValue(it) }.thenByDescending { it })
            val total = ranked.firstOrNull() ?: return Result(rows, emptyList(), isFound = false, unsure = false)
            // Without any total word the largest amount is still filled in, marked; but not one labelled "DUE" alone.
            val isGuess = scores.getValue(total) <= 0.0
            // An amount that was paid and is the subtotal plus tax or the cash minus change comes before a total without proof.
            // The items add up to a subtotal as well: their sum does not confirm a guess.
            val isConfirmed = evidence(total).any { it in if (isGuess) PROOFS else STRONG_EVIDENCE }
            val proven = if (isConfirmed) null else ranked.drop(1).filter(::isProven).maxOrNull()
            if (proven != null && (total < proven || !isPaidInParts(total))) {
                return Result(rows, (listOf(proven) + (ranked - proven)).map(::candidate), isFound = true, unsure = true)
            }
            val computed = if (isConfirmed) null else subtotalPlusExtras(total, isGuess)
            if (computed != null) {
                return Result(rows, listOf(computed) + ranked.map(::candidate).filter { it.value != computed.value }, isFound = true, unsure = true)
            }
            // The one card payment of a paper without any total word comes before a larger amount, but not before the same with
            // its first digits lost ("9.80" for 39.80).
            // "BALANCE DUE 10.00" below the payment: that was only a part.
            val isPartlyPaid = rowsWith(::isTotal).flatMap(::near).any { it != 0L }
            val charged = if (!isGuess || isConfirmed || isPartlyPaid) null else chargedCard(total)
            if (charged != null && !"$total".endsWith("$charged")) {
                // "VISA -45.00" is a payment; on a refund the other amounts have a minus as well.
                val isRefund = candidate(total).value.startsWith('-')
                val payment = candidate(charged).let { if (isRefund) it else it.copy(value = it.value.removePrefix("-")) }
                return Result(rows, listOf(payment) + (ranked - charged).map(::candidate), isFound = true, unsure = true)
            }
            val rivals = ranked.drop(1).filter { scores.getValue(it) >= LABELLED }
            return Result(
                rows,
                amounts = ranked.map(::candidate),
                isFound = !isGuess || rows.indices.any { total in cents[it] && !DUE.containsMatchIn(rows[it]) },
                unsure = !isSure(evidence(total), rivals.isNotEmpty()) || isOnlyRepaired(total),
            )
        }

        /** The amount charged to a card, when it is the only payment, and nothing printed (cash, a tip) is what is missing to [largest]. */
        private fun chargedCard(largest: Long): Long? {
            fun paid(rows: Collection<Int>) = rows.flatMap(::near).filter { it != 0L }.distinct().singleOrNull()
            val cardRows = rowsWith { CARD.containsMatchIn(it) || ONLY_CARD.matches(Amounts.withoutAmounts(it)) }
            return paid(cardRows)?.takeIf { charged -> charged == paid(cardRows union paymentRows) && largest - charged !in scores }
        }

        private fun candidate(value: Long): Candidate {
            val row = bestRow.getValue(value)
            return Candidate(amounts[row].first { it.cents == value }.text, row)
        }

        /**
         * What the total must be when [total] is less than the last subtotal, so misread, or a guess that is that
         * subtotal itself: the subtotal plus the taxes, tips and service charges below it. Null when there is none of these, or
         * when [total] can be right: something is taken off below the subtotal (a discount, a deposit), or [total] stands beside
         * two total words, or the subtotal is printed again below, as what was paid. The result stands on the subtotal's row
         * unless it is printed itself.
         */
        private fun subtotalPlusExtras(total: Long, isGuess: Boolean): Candidate? {
            fun isMinus(amount: Amount) = amount.text.startsWith('-')
            val row = rowsWith { SUBTOTAL.containsMatchIn(it) }.lastOrNull { (near(it).lastOrNull() ?: 0L) != 0L } ?: return null
            val subtotal = amounts[amountRow[row]!!].last()
            val below = row + 1 until rows.size
            val isReduced = below.any { DEDUCTION.containsMatchIn(rows[it]) || !isMinus(subtotal) && amounts[it].any(::isMinus) }
            val isSubtotal = isGuess && total == subtotal.cents
            val isPaid = isSubtotal && below.any { total in cents[it] && it !in taxRows }
            if (total >= subtotal.cents && !isSubtotal || isReduced || isPaid || isNamedTwice(total)) return null
            fun extras(named: Collection<Int>) =
                named.filter { it in below && !TOTAL.containsMatchIn(rows[it]) }.mapNotNull { near(it).lastOrNull() }
            val taxes = extras(taxRows)
            // "GST 0.90", "PST 0.54", "TAXES 1.44": the last one is their sum.
            val tax = if (taxes.size > 2 && taxes.any { it * 2 == taxes.sum() }) taxes.max() else taxes.sum()
            val extra = tax + extras(tipRows union rowsWith { SERVICE.containsMatchIn(it) } subtract taxRows).sum()
            val sum = subtotal.cents + extra
            // What is taken off can also have a name the rules do not know.
            if (extra == 0L || !isSubtotal && below.any { sum - total in cents[it] }) return null
            if (sum in scores) return candidate(sum)
            val text = StoredValues.amount(BigDecimal.valueOf(sum, 2).toPlainString()) ?: return null
            return Candidate(if (isMinus(subtotal)) "-$text" else text, row)
        }

        private fun isNamedTwice(total: Long): Boolean = totalRows.count { total in near(it) } > 1

        /**
         * Whether [total] was found only where the number was put right, and neither the subtotal plus tax, the cash minus
         * change, the items' sum nor a payment that was read as it is confirms it.
         */
        private fun isOnlyRepaired(total: Long): Boolean {
            fun isAsRead(row: Int) = total in near(row) && amountRow[row] !in repaired
            val named = totalRows.filter { total in near(it) }.ifEmpty { rows.indices }
            return named.none(::isAsRead) && paymentRows.none(::isAsRead) &&
                evidence(total).none { it in STRONG_EVIDENCE && it != Evidence.PAID }
        }

        /** Whether [total] can be a proven amount plus a tip, or is what several payments minus the change add up to. */
        private fun isPaidInParts(total: Long): Boolean {
            val paid = paymentRows.sumOf { near(it).lastOrNull() ?: 0 }
            val change = changeRows.maxOfOrNull { near(it).lastOrNull() ?: 0 } ?: 0
            return scores.getValue(total) >= LABELLED && (rows.any(TIP::containsMatchIn) || paid - change == total)
        }

        /** Whether at least two of a payment, the subtotal plus tax and the cash minus change give [value]. */
        private fun isProven(value: Long): Boolean = value != 0L && (evidence(value) intersect PROOFS).size >= 2

        private fun score() {
            val paid = (paymentRows + weakRows + rowsWith(PAYMENT_AMOUNT::containsMatchIn)).flatMap(::near)
            val change = changeRows.mapNotNull { near(it).lastOrNull() }
            rows.forEachIndexed { i, row ->
                cents[i].toSet().filter { it != 0L || TOTAL.containsMatchIn(row) }.forEach { value ->
                    val points = labelPoints(i, value)
                    if (value !in scores || points > scores.getValue(value)) {
                        scores[value] = points
                        bestRow[value] = i
                    }
                }
            }
            val subtotals = lastAmounts { SUBTOTAL_OR_NET.containsMatchIn(it) }.filter { it != 0L }
            val sums = subtotals.flatMap { a -> taxes.map { b -> a + b } }
            val roundings = rowsWith { ROUNDING.containsMatchIn(it) && !TOTAL.containsMatchIn(it) }
                .flatMap { cents[it] }.filter { it in 1L..4L }
            val differences = paid.flatMap { p -> change.map { c -> p - c } }.filter { it > 0 }.toSet()
            // "Balance due 0.00": nothing is left to pay, and the total is the other one, or else what was paid.
            val isNothingLeft = rowsWith(::isTotal).any { near(it).toSet() == setOf(0L) }
            if (isNothingLeft && scores.filterValues { it >= LABELLED }.keys.all { it == 0L }) {
                paymentRows.flatMap(::near).filter { it != 0L }.forEach { scores[it] = LABELLED }
            }
            if (scores.any { (value, points) -> value != 0L && points >= LABELLED }) scores.remove(0L)
            scores.keys.toList().forEach { value ->
                var points = scores.getValue(value)
                if (sums.any { abs(value - it) <= 4 }) points += 3
                val rounded = value % 5 == 0L && roundings.any { r ->
                    listOf(value - r, value + r).any { (scores[it] ?: 0.0) >= 4 }
                }
                if (rounded) points += 3
                if (value in differences) points += 3
                // Decides between amounts with a word or a sum; without them the largest amount was right as often.
                if (value in paid && points > 0) points += 1
                scores[value] = points
            }
            // Cash handed over is not the total, unless it stands beside a total word and its change leads to no other amount.
            scores.keys.filter { value ->
                value in paid && change.any { it > 0 && (value - it in scores || scores.getValue(value) < LABELLED) }
            }.forEach { scores[it] = OTHER }
            addTips(paid)
        }

        /** The total before the tip, plus the tip, is the total when that amount was paid or stands beside a total or weak word. */
        private fun addTips(paid: List<Long>) {
            val named = totalRows + rowsWith(WEAK::containsMatchIn)
            scores.keys.toList().filter { scores.getValue(it) >= LABELLED }.forEach { value ->
                tips.map { value + it }.filter { it in scores }.forEach { withTip ->
                    val confirmed = withTip in paid || named.any { near(it).toSet() == setOf(withTip) }
                    if (confirmed) scores[withTip] = maxOf(scores.getValue(withTip), scores.getValue(value) + 3)
                }
            }
        }

        /** The points [value] on row [i] gets for the words beside, above or below it. */
        private fun labelPoints(i: Int, value: Long): Double {
            val row = rows[i]
            // "TAX 0.80 BAL 10.80": the balance is the last one.
            val severalAmounts = cents[i].toSet().size > 1 && !(isBalance(row) && value == cents[i].last())
            val labels = listOf(i, i - 1, i + 1).filter { amountRow.getOrNull(it) == i }
            val label = labels.firstOrNull { it in totalRows } ?: (i - 1).takeIf { it in totalRows && amountRow[it] == null }
            return when {
                label != null -> labelled(rows[label], if (severalAmounts) 1.0 else if (label == i) 4.0 else 3.0)
                i + 1 in totalRows && cents[i + 1].isEmpty() -> 2.5
                labels.any { it in weakRows } -> 1.0
                labels.any { it in changeRows || OTHER_AMOUNT.containsMatchIn(rows[it]) } -> OTHER
                labels.any { SUBTOTAL.containsMatchIn(rows[it]) } && cents.drop(i + 1).any { below -> below.any { it > value } } -> OTHER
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

        private fun lastAmounts(test: (String) -> Boolean): List<Long> = rowsWith(test).mapNotNull { near(it).lastOrNull() }

        /** The amounts of row [i] ([amountRow]). */
        private fun near(i: Int): List<Long> = amountRow[i]?.let(cents::get).orEmpty()

        /**
         * Whether the total on row [i] is that of a savings section beside a larger total or payment: it is what the savings
         * rows right above it add up to. Not when that amount was paid (half price).
         */
        private fun isSavings(i: Int): Boolean {
            val value = near(i).maxOrNull()?.takeIf { it != 0L } ?: return false
            fun names(row: Int) = isTotal(rows[row]) || row in paymentRows
            val above = (i - 1 downTo 0).takeWhile { !names(it) && !CHANGE.containsMatchIn(rows[it]) }
            val saved = above.filter { SAVINGS.containsMatchIn(rows[it]) }.mapNotNull { near(it).lastOrNull() }
            val isLargest = rows.indices.none { row -> names(row) && near(row).any { it > value } }
            val change = rowsWith(CHANGE::containsMatchIn).mapNotNull { near(it).lastOrNull() } + 0L
            val isPaid = paymentRows.flatMap(::near).any { it - value in change }
            return !isPaid && !isLargest && (value == saved.firstOrNull() || value == saved.sum())
        }

        private fun evidence(total: Long): Set<Evidence> = buildSet {
            val payments = paymentRows.flatMap(::near)
            val change = changeRows.mapNotNull { near(it).lastOrNull() }
            val all = cents.flatten()
            if (total == 0L) add(Evidence.AGAINST)
            val hasWord = totalRows.any { total in near(it) }
            if (hasWord) add(Evidence.WORD)
            // "CARD TOTAL 23.80" does not confirm itself.
            if (paymentRows.any { it !in totalRows && total in near(it) }) {
                add(Evidence.PAID)
                if (tips.any { total - it in all }) add(Evidence.TIP)
            }
            if ((all + otherNumbers).filter { it != 0L }.toSet().size == 1) add(Evidence.ONLY)
            if (payments.any { p -> change.any { it != 0L && p - it == total } }) add(Evidence.CASH_MINUS_CHANGE)
            val subtotals = lastAmounts { SUBTOTAL.containsMatchIn(it) }.filter { it != 0L }
            val taxes = lastAmounts { TAX_OR_TIP.containsMatchIn(it) && !SUBTOTAL.containsMatchIn(it) }.filter { it != 0L }
            if (subtotals.any { s -> (taxes + taxes.sum()).any { it != 0L && abs(s + it - total) <= 1 } }) add(Evidence.SUBTOTAL_PLUS_TAX)
            // The bill's total and the tip make the card slip's.
            if (hasWord && givenTip != null && totalRows.any { total - givenTip in near(it) }) add(Evidence.SUBTOTAL_PLUS_TAX)
            if (isSumOfItems(total)) add(Evidence.ITEMS)
            // Not enough beside a larger total or subtotal, unless both stand beside a total word.
            val totals = rowsWith { TOTAL.containsMatchIn(it) && !SAVINGS.containsMatchIn(it) }.flatMap(::near)
            if (all.count { it == total } >= 2 && (isNamedTwice(total) || totals.none { it > total })) add(Evidence.TWICE)
            if (Evidence.CASH_MINUS_CHANGE !in this) {
                val charged = rowsWith { row ->
                    PAYMENT.containsMatchIn(row) && listOf(CHANGE, NOT_TOTAL, OTHER_AMOUNT).none { it.containsMatchIn(row) }
                }.flatMap(::near).filter { it != 0L }
                if (charged.isNotEmpty() && total !in charged && charged.max() > total) add(Evidence.AGAINST)
                // "TOTAL PAYMENT 20.00" with change is the cash handed over.
                val isPayment = total in charged || totalRows.any { total in near(it) && PAYMENT.containsMatchIn(rows[it]) }
                if (isPayment && change.any { it > 0 }) add(Evidence.AGAINST)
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

    private val PROOFS = setOf(Evidence.PAID, Evidence.CASH_MINUS_CHANGE, Evidence.SUBTOTAL_PLUS_TAX)
    private val STRONG_EVIDENCE = PROOFS + Evidence.ITEMS

    /** From this many points on, an amount stands beside a total word. */
    private const val LABELLED = 3.0

    /** The points of an amount that is known to be something else. */
    private const val OTHER = -1.0

    /** Whether [row] names a card or cash ("10/23/2026 VISA (0494) 152.30"), also with its amount lost; not a correction or the card's expiry. */
    fun isPayment(row: String): Boolean = listOf(CARD, CARD_OR_CASH).any { it.containsMatchIn(row) } && !NO_PAYMENT.containsMatchIn(row)

    private fun isTotal(row: String): Boolean = TOTAL.containsMatchIn(row) && !NOT_TOTAL.containsMatchIn(row) || isBalance(row)

    private fun isSentence(row: String): Boolean = row.split(' ').count { word -> word.any(Char::isLetter) } >= 6

    /** "*** BALANCE 31.15", "BALANCE DUE 31.15", "TAX 0.80 BAL 10.80" or "PAYMENT AMOUNT 31.15"; not with any other word. */
    private fun isBalance(row: String): Boolean = BALANCE.matches(Amounts.withoutAmounts(row))

    private fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)

    // OCR often reads O as 0.
    private val TOTAL = words(
        "BAL\\.? ?DUE|GROSS AMT|PAY (?:THIS )?AMOUNT|T[O0]TA?L|BILL ?AMOUNT|PLEASE ?PAY|AMOUNT DUE|^[^A-Z0-9]*DUE AMOUNT|" +
            "A[MN]T(?: |\\. ?)DUE|AMOUNT PAYABLE|\\bNETT?\\b|BALANCE DUE|PAYABLE|" +
            // Not in a sentence: "agree to pay for any part".
            "\\bTO ?PAY(?![A-Z])(?! (?:FOR|YOUR|US|BY|ANY|ALL)\\b)",
    )

    // The first star of "**** BALANCE" can be read as a letter.
    private val BALANCE = words("(?:[A-Z]\\*)?[^A-Z]*(?:(?:TAX[^A-Z]*)?BAL(?:ANCE)?(?:\\.? ?DUE)?|PAYMENT (?:AMOUNT|DUE))[^A-Z]*(?:USD[^A-Z]*)?")

    private val PAYMENT_AMOUNT = words("PAYMENT AMOUNT")

    /** A whole number at the end of its row, also before a tax letter; not behind another one ("10 15 2026"). */
    private val POINTLESS = words("(?<![0-9.,/:#-]|[0-9,] )[1-9][0-9]{2,5}(?=(?: ?[A-Z])?\\W*$)")
    private val MONTH = words("\\b${DateRule.MONTH_NAME}\\b")

    /** Currencies that are printed without decimals. */
    private val WHOLE_CURRENCY = words("[¥\uFFE5₩₫]|NT\\$|\\b(?:JPY|KRW|VND|ISK|CLP|IDR|HUF|TWD|RP)(?![A-Z])")
    private const val EARLIER_BILL = "PREVIOUS|\\b(?:LAST|PRIOR) (?:BILL|PAYMENT|BALANCE|STATEMENT|INVOICE)"
    private val EARLIER = words(EARLIER_BILL)

    /** Can also name something else, such as a part of the total or cash handed over. */
    private val WEAK = words(
        "^[^A-Z]*(?:AMOUNT|PAYMENT)[^A-Z]*$|FUEL (?:SALE|AMOUNT|TOTAL)|SALE AMOUNT|AMOUNT PAID|PAID AMOUNT|TOT(?:AL)? PAID|" +
            "[0-9] ITEMS? TOTAL|TOTAL FOR [0-9]+ ITEM|AUTH(?:ORIZED)? ?(?:AMOUNT|AMT)",
    )

    /** "Amount due after 03/14/2026": asked for once that day has passed; not "TOTAL AFTER MARKDOWN". */
    private const val LATE_AMOUNT = "\\bTHEREAFTER\\b|\\bAFTER:? +(?:[0-9]{1,2}(?:/|[.-][0-9]{1,2}[.-])[0-9]|${DateRule.MONTH_NAME}\\b)"
    private val NOT_TOTAL = words(
        "COUPON|NUMBER OF|S.{0,2}B ?T[O0]T|\\bS[^ ]{1,2}8 ?T[O0]T|SOUS|ZWISCHEN|FUEL|RECIPIENT|T[O0]TAL PAID|SUB|INCLUDES|" +
            "$EARLIER_BILL|$LATE_AMOUNT|REMAINING|(?:GST|VAT|TAX) *INCLUDED|FOOD|BEV|(?:GST|TAX|VAT) *PAYABLE|" +
            "(?<!(?:INCL?[. ]{1,3}|INCLUDING |AFTER |WITH )(?:(?:TAX|VAT|[GHPQ]ST)[^A-Z0-9]{1,3}(?:AND )?)?)(?:TAX|\\b[HPQ]ST)\\b(?! *INCL)|" +
            "TOTAL *(?:EFT|GST|TAX|VAT|DISC|SAV|QTY|ITEM|#)|EXC?L|DISC|QTY|ITEM|SAV(?:E|ING)|CHANGE|TENDER|POINT|TIP\\b|" +
            // A weight or count ("TOTAL 7 lb", "NET WT 2150 g") and payment terms ("NET 30").
            "^[^0-9]*[0-9]+(?:[.,][0-9]+)? ?(?:LBS?|KG|OZ|PCS)\\W*$|\\bNET +(?:7|10|14|15|20|30|45|60|90)(?: *DAYS?)?\\W*$|" +
            "\\bNETT? +W(?:EIGH)?T\\b",
    )
    private val STRONG = words("GRAND|ROUNDED|AFTER|INC?L")
    private val FINAL = words("DUE|PAYABLE|TO PAY")
    private val DUE = words("\\bDUE\\b")
    private const val PAYMENTS =
        "CASH(?!IER)|VISA|MASTER|CARD|PAID|DEBIT|CREDIT|AMEX|AMERICAN EXPRESS|\\b(?:DISCOVER|EFT(?:POS)?)\\b"

    /** Not "PAYMENT AMOUNT" or "TOTAL PAYMENT": they can name the total itself, which must not confirm itself. */
    private val PAID = words("$PAYMENTS|TENDER|\\b(?:EBT|SNAP)\\b|(?<!TOTAL )\\bPAYMENTS?\\b(?! AMOUNT)")
    private val PAYMENT = words("$PAYMENTS|PAYMENT|CHARGED|TEND")

    /**
     * These are words of their own as well ("MC DOUBLE", "Lions VS Bears"): they count only before a card's digits or stars
     * ([CARD]), or alone, also behind a date ([ONLY_CARD]).
     */
    private const val SHORT_CARDS = "(?:VS|VI|MC|AX)"
    private val CARD = words("\\b(?:VISA|MASTERCARD|AMEX)\\b(?! ?GIFT)|\\b$SHORT_CARDS\\b\\W*(?:[*X]|[0-9]{4}(?![0-9.,]))")
    private val ONLY_CARD = words("\\W*(?:[0-9]{1,2}[/-][0-9A-Z]{2,3}(?:[/-][0-9]{2,4})?\\W+)?(?:C?CARD\\W*)?$SHORT_CARDS\\W*")
    private val CARD_OR_CASH = words("VISA|MASTER ?CAR|AMEX|AMERICAN EXPRESS|\\b(?:DISCOVER|CASH)\\b")
    private val NO_PAYMENT = words("CORRECT|\\bADJ|\\bEXP(?!RESS)")
    private val CHANGE = words("(?<![A-Z])CHANGE(?:DUE)?(?![A-Z])")
    private val ONLY_CHANGE = words("\\W*CHANGE ?(?:DUE)?\\W*")

    /** HST, PST and QST as well, but not the time zones ("10:31 PST"). */
    private const val TAXES = "GST|(?<![0-9M] )\\b[HPQ]ST(?![A-Z])|TAX(?!ABLE)|VAT"
    private val TAX = words(TAXES)
    private val INCLUDED = words("\\bINC(?:L|\\b)")
    private val TAX_INCLUDED = words("INC?L|EXC?L|SUB")
    private val TAX_OR_TIP = words("$TAXES|TIP|GRAT|SERV")
    private val SERVICE = words("SERV")
    private val FEE_OR_CHECK = words("\\b(?:FEES?|CHECK|CHEQUE)\\b")
    private val SUBTOTAL = words("SUB")
    private const val SAVED = "SAV(?:E|IN)"
    private val SAVINGS = words(SAVED)
    private val DEDUCTION = words(
        "DISC(?!OVER|RETION)|COUPON|\\bOFF\\b|DEPOSIT|$SAVED|\\bREWARDS?\\b|\\bPROMO|VOUCHER|LOYALTY|STORE CREDIT",
    )
    private val OTHER_AMOUNT = words("$SAVED|\\bPOINTS?\\b|BALANCE|PAYMENT DUE|$LATE_AMOUNT")
    private val SUBTOTAL_OR_NET = words("SUB|EXC?L")
    private val ROUNDING = words("ROUND")
    private val TIP = words("\\bTIPS?\\b|GRATUITY")
    private val SUGGESTED = words("SUGGEST|RECOMMEND|GUIDE|OPTION")
    private val LABELS = listOf(PAID, CHANGE, TAX, SUBTOTAL, OTHER_AMOUNT, WEAK)
}
