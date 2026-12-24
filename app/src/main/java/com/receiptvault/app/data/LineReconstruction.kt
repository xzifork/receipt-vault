package com.receiptvault.app.data

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/**
 * Rebuilds a page's recognized words into its printed rows: the words of one row become one line, the text on the left
 * and whatever stands at the far right (usually the amount) after a tab. Lines are in reading order, top to bottom.
 * A change that can change a page's rows raises [PageRecognition.READING_VERSION].
 *
 * Built for receipts photographed or scanned at an angle: the whole page may be tilted (about ±15°), the tilt may differ
 * across the page (perspective), and text in the background beside the receipt is kept out of its rows.
 *
 * 1. The page is turned by the words' median angle, so the receipt's rows run roughly level.
 * 2. Words of one size close together on one level become a group (a run of words separated by at most a few spaces).
 * 3. Groups form columns: groups whose horizontal extents touch. The column at the middle of the photo is the
 *    receipt's (the receipt is what the photo is taken of).
 * 4. The receipt's groups are joined into rows, left to right, each continuing its row along the local slope of the
 *    text (taken from the nearest long groups, so rows bent by perspective still join across the gap to the amount).
 * 5. Every other column (nearest first) belongs to the receipt only when it is printed in the receipt's size, runs at
 *    the receipt's angle, and its groups continue the receipt's rows exactly (a column of amounts does; text on
 *    another paper beside the receipt rarely does); otherwise it is dropped. Text on another paper of the same print,
 *    at the same angle and with rows that line up with the receipt's cannot be told apart and is kept. A column that is
 *    mostly amounts, beside a receipt that has fewer of them, may differ more in size and angle and needs to line up less
 *    exactly, because the total is among them (receipts sent by e-mail often print it larger); of several such columns
 *    only the one that lines up best.
 *
 * Pure Kotlin, no Android classes, so it is tested with plain JUnit.
 */
object LineReconstruction {

    /**
     * One recognized word: its text and its four corners in image pixels (y pointing down), in reading order: top-left,
     * top-right, bottom-right, bottom-left, as `[x0, y0, x1, y1, x2, y2, x3, y3]`. [confidence] says how sure the
     * recognizer is of it, from 0 to 1; 0 when it does not say.
     */
    class Word(val text: String, val corners: FloatArray, val confidence: Float = 0f) {
        init {
            require(corners.size == 8) { "A word has four corners" }
        }
    }

    /**
     * A page's rows.
     *
     * @param text one line per row, `left` or `left\tright`; empty when there are no words.
     * @param confidences how sure the recognizer is of each row, in percent and separated by spaces: the mean of its
     * words, by their letters and digits. Null when it says so for no word.
     */
    class PageRows(val text: String, val confidences: String?)

    /** The page's rows. [imageWidth] and [imageHeight] are the size of the image the words' corners refer to. */
    fun rebuild(words: List<Word>, imageWidth: Int, imageHeight: Int): PageRows {
        val usable = words.filter { word -> word.text.isNotBlank() && word.corners.all { it.isFinite() } }
        if (usable.isEmpty()) return PageRows("", null)
        val angle = pageAngle(usable)
        val boxes = usable.map { Box.of(it, angle) }
        val pageUnit = median(boxes.map { it.height }).takeIf { it > 0.0 } ?: 1.0

        val columns = columns(groupWords(boxes, pageUnit), pageUnit)
        // The photo's middle in the level frame.
        val middleX = imageWidth / 2.0 * cos(angle) + imageHeight / 2.0 * sin(angle)
        val main = columns.minWith(
            compareBy<List<Group>> { column -> max(0.0, max(column.minOf { it.left } - middleX, middleX - column.maxOf { it.right })) }
                .thenByDescending { column -> column.sumOf { group -> group.textLength } },
        )
        // From here on, sizes are measured in the receipt's own word height.
        val unit = wordHeight(main).takeIf { it > 0.0 } ?: pageUnit
        val receipt = main.toMutableList()
        var slopes = SlopeField(receipt, unit)
        val rows = mutableListOf<Row>()
        fun addToRows(groups: List<Group>) = groups.sortedBy { it.left }.forEach { group ->
            attach(group, rows, slopes, unit, ROW_TOLERANCE) ?: rows.add(Row(group))
        }
        addToRows(main)
        val amounts = amountsColumn(columns.filter { it !== main }, main, rows, slopes, unit)
        columns.filter { it !== main }
            .sortedBy { column -> distance(column, receipt) }
            .forEach { column ->
                val isAmounts = column === amounts
                if (!isAmounts && !sameKindOfText(column, slopes, unit, SAME_SIZE, SAME_SLOPE)) return@forEach
                val tolerance = if (isAmounts) ROW_TOLERANCE else ALIGNED_TOLERANCE
                val share = if (isAmounts) ALIGNED_AMOUNTS_SHARE else ALIGNED_SHARE
                val trial = SlopeField(receipt + column, unit)
                val aligned = column.count { group -> attach(group, rows, trial, unit, tolerance, dryRun = true) != null }
                if (aligned < share * min(column.size, rows.size)) return@forEach
                receipt += column
                slopes = trial
                addToRows(column)
            }

        val left = receipt.minOf { it.left }
        val right = receipt.maxOf { it.right }
        val middle = (left + right) / 2
        val sorted = rows.sortedBy { row -> row.yAt(middle, slopes) }
        return PageRows(
            text = sorted.joinToString("\n") { row -> row.text(middle) },
            confidences = sorted.map { it.confidence }.takeIf { all -> all.any { it > 0 } }?.joinToString(" "),
        )
    }

    /** Rows that continue within this share of a word's height join; columns must align within the stricter one. */
    private const val ROW_TOLERANCE = 0.5
    private const val ALIGNED_TOLERANCE = 0.25

    /**
     * A column other than the receipt's joins it when this share of its groups, or of the receipt's rows when there are
     * fewer, continues a receipt row (a column of texts joining a column of amounts has rows without an amount).
     */
    private const val ALIGNED_SHARE = 0.75

    /** The same for a column of amounts beside a receipt with fewer of them. */
    private const val ALIGNED_AMOUNTS_SHARE = 0.5
    private val AMOUNT = Regex("[0-9][.,][0-9]{2}(?![0-9])")

    private fun isAmount(group: Group): Boolean = AMOUNT.containsMatchIn(group.text)

    /**
     * The column that holds the amounts of a receipt with none, or few, in its [main] column: mostly amounts, of a size and
     * angle that can still be the receipt's, and of several such columns the one that continues its [rows] best (the others
     * are those of a receipt lying beside it); not one that continues only half as many rows as another, or fewer, such as
     * a single number that happens to stand in line.
     */
    private fun amountsColumn(
        others: List<List<Group>>,
        main: List<Group>,
        rows: List<Row>,
        slopes: SlopeField,
        unit: Double,
    ): List<Group>? {
        // How far each group of a column is from its row, in word heights; one far from any row counts as one.
        val distances = others
            .filter { column ->
                val amounts = column.count(::isAmount)
                amounts * 2 > column.size && amounts > main.count(::isAmount) &&
                    sameKindOfText(column, slopes, unit, AMOUNTS_SIZE, AMOUNTS_SLOPE)
            }
            .associateWith { column ->
                val trial = SlopeField(main + column, unit)
                column.map { group ->
                    nearestRow(group, rows, trial, unit)?.let { min(it.second / max(unit, group.height), 1.0) } ?: 1.0
                }
            }
        fun continued(distances: List<Double>) = distances.count { it <= ROW_TOLERANCE }
        val most = distances.values.maxOfOrNull(::continued) ?: return null
        return distances.filterValues { continued(it) * 2 > most }.minByOrNull { it.value.average() }?.key
    }

    /** A column whose median word height relative to the receipt's is outside this range is printed in another size. */
    private val SAME_SIZE = 0.8..1.25

    /** A column whose long groups run at more than this slope (about 3°) to the receipt's rows lies on another paper. */
    private const val SAME_SLOPE = 0.05

    /** The same two for the receipt's column of amounts. */
    private val AMOUNTS_SIZE = 0.6..1.8
    private const val AMOUNTS_SLOPE = 0.1

    private fun wordHeight(groups: List<Group>): Double = median(groups.flatMap { group -> group.words.map { it.height } })

    /**
     * False for text that cannot be the receipt's: printed in another size, or running at another angle than the
     * receipt's rows at the same height (another paper lying beside it).
     */
    private fun sameKindOfText(
        column: List<Group>,
        slopes: SlopeField,
        unit: Double,
        sizes: ClosedRange<Double>,
        maxSlope: Double,
    ): Boolean {
        if (wordHeight(column) / unit !in sizes) return false
        val long = column.filter { it.isLong(unit) }
        return long.isEmpty() || median(long.map { abs(it.slope - slopes.at(it.centerY)) }) <= maxSlope
    }

    /** Words at most this many word heights apart (about three spaces) on one level form a group. */
    private const val GROUP_GAP = 1.5

    /** Groups whose horizontal extents are at most this many word heights apart are in one column. */
    private const val COLUMN_GAP = 0.6

    /** A group at least this many word heights long gives the local slope of the text. */
    private const val LONG_GROUP = 3.0

    /**
     * The words' median direction in radians (0 = level, positive = turned clockwise on screen), taken around their
     * mean direction so it never wraps around ±π.
     */
    private fun pageAngle(words: List<Word>): Double {
        var sumX = 0.0
        var sumY = 0.0
        val angles = words.map { word ->
            val c = word.corners
            // The top and the bottom edge together, so a slanted box counts as its middle.
            val dx = (c[2] - c[0] + c[4] - c[6]).toDouble()
            val dy = (c[3] - c[1] + c[5] - c[7]).toDouble()
            sumX += dx
            sumY += dy
            atan2(dy, dx)
        }
        val mean = atan2(sumY, sumX)
        return mean + median(angles.map { wrap(it - mean) })
    }

    /** [angle] in (-π, π]. */
    private fun wrap(angle: Double): Double {
        var a = angle
        while (a <= -PI) a += 2 * PI
        while (a > PI) a -= 2 * PI
        return a
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2
    }

    /** A word in the page's level frame (turned by the page angle). */
    private class Box(
        val text: String,
        val left: Double,
        val right: Double,
        val centerX: Double,
        val centerY: Double,
        val height: Double,
        /** The word's own slope (dy/dx) in the level frame. */
        val slope: Double,
        val confidence: Float,
    ) {
        companion object {
            fun of(word: Word, pageAngle: Double): Box {
                val c = word.corners
                val cos = cos(pageAngle)
                val sin = sin(pageAngle)
                val xs = DoubleArray(4) { i -> c[2 * i] * cos + c[2 * i + 1] * sin }
                val ys = DoubleArray(4) { i -> -c[2 * i] * sin + c[2 * i + 1] * cos }
                // From the middle of the top edge to the middle of the bottom edge.
                val height = hypot((xs[3] + xs[2] - xs[0] - xs[1]) / 2, (ys[3] + ys[2] - ys[0] - ys[1]) / 2)
                val angle = atan2(ys[1] - ys[0] + ys[2] - ys[3], xs[1] - xs[0] + xs[2] - xs[3])
                return Box(
                    text = word.text.trim(),
                    left = xs.min(),
                    right = xs.max(),
                    centerX = xs.average(),
                    centerY = ys.average(),
                    height = height,
                    slope = tan(angle.coerceIn(-MAX_TILT, MAX_TILT)),
                    confidence = word.confidence,
                )
            }

            /** A word turned further than this from the page counts as turned this far. */
            private const val MAX_TILT = PI / 4
        }
    }

    /** Words on one level with small gaps: a run of text, such as an item's name or an amount. */
    private class Group(first: Box) {
        val words = mutableListOf(first)
        var left = first.left
            private set
        var right = first.right
            private set

        val height: Double get() = median(words.map { it.height })
        val text: String get() = words.joinToString(" ") { it.text }
        val textLength: Int get() = words.sumOf { it.text.length }
        val span: Double get() = right - left

        /** Long enough to give the local slope of the text ([LONG_GROUP]). */
        fun isLong(unit: Double): Boolean = span >= LONG_GROUP * unit && words.size >= 2

        /** Least-squares slope through the word centers once the group is long enough, else its words' mean slope. */
        var slope = first.slope
            private set
        private val last: Box get() = words.last()

        fun add(box: Box, unit: Double) {
            words += box
            left = min(left, box.left)
            right = max(right, box.right)
            slope = if (words.size >= 2 && span >= 2 * unit) fittedSlope() else words.map { it.slope }.average()
        }

        /** Where this group's level is at [x], continued along its own slope from its nearest end. */
        fun yAt(x: Double): Double {
            val from = if (x >= last.centerX) last else words.first()
            return from.centerY + slope * (x - from.centerX)
        }

        /** The vertical center of all its words. */
        val centerY: Double get() = words.map { it.centerY }.average()

        private fun fittedSlope(): Double {
            val mx = words.map { it.centerX }.average()
            val my = words.map { it.centerY }.average()
            var sxx = 0.0
            var sxy = 0.0
            words.forEach { w ->
                sxx += (w.centerX - mx) * (w.centerX - mx)
                sxy += (w.centerX - mx) * (w.centerY - my)
            }
            return if (sxx > 0) sxy / sxx else 0.0
        }
    }

    /** Joins words into groups, left to right: each word continues the group it fits best, or starts one. */
    private fun groupWords(boxes: List<Box>, unit: Double): List<Group> {
        val groups = mutableListOf<Group>()
        boxes.sortedBy { it.left }.forEach { box ->
            val best = groups
                .filter { group ->
                    // Gaps are measured in the smaller of the two heights: text printed in another size is not grouped.
                    val size = min(group.height, box.height)
                    box.left - group.right in -0.5 * size..GROUP_GAP * size && max(group.height, box.height) / size in SAME_SIZE
                }
                .map { group -> group to abs(box.centerY - group.yAt(box.centerX)) }
                .filter { (group, dy) -> dy <= 0.4 * max(group.height, box.height) }
                .minByOrNull { it.second }
                ?.first
            if (best != null) best.add(box, unit) else groups += Group(box)
        }
        return groups
    }

    /** Groups whose horizontal extents touch (within [COLUMN_GAP]), as columns. */
    private fun columns(groups: List<Group>, unit: Double): List<List<Group>> {
        val columns = mutableListOf<MutableList<Group>>()
        var right = Double.NEGATIVE_INFINITY
        groups.sortedBy { it.left }.forEach { group ->
            if (columns.isEmpty() || group.left > right + COLUMN_GAP * unit) columns += mutableListOf<Group>()
            columns.last() += group
            right = max(right, group.right)
        }
        return columns
    }

    private fun distance(a: List<Group>, b: List<Group>): Double {
        val gapRight = a.minOf { it.left } - b.maxOf { it.right }
        val gapLeft = b.minOf { it.left } - a.maxOf { it.right }
        return max(0.0, max(gapRight, gapLeft))
    }

    /**
     * The local slope of the text at a height: the length-weighted mean slope of the [NEAREST] long groups nearest to
     * it, so rows bent differently across the page (perspective) are each followed along their own slope, while the
     * small errors of single words average out. Without long groups, the groups' median slope.
     */
    private class SlopeField(groups: List<Group>, unit: Double) {
        /** The long groups by height, sorted once. */
        private val long = groups.filter { it.isLong(unit) }.sortedBy { it.centerY }
        private val centers = DoubleArray(long.size) { long[it].centerY }
        private val fallback = median(groups.map { it.slope })

        fun at(y: Double): Double {
            if (long.isEmpty()) return fallback
            // Widen a window around y in the sorted list, taking the nearer neighbour each time.
            val found = centers.binarySearch(y)
            var above = if (found >= 0) found else -found - 1
            var below = above - 1
            var weighted = 0.0
            var span = 0.0
            repeat(min(NEAREST, long.size)) {
                val takeBelow = below >= 0 && (above >= long.size || y - centers[below] <= centers[above] - y)
                val group = if (takeBelow) long[below--] else long[above++]
                weighted += group.slope * group.span
                span += group.span
            }
            return weighted / span
        }

        private companion object {
            const val NEAREST = 3
        }
    }

    /** One printed row: its groups, left to right. */
    private class Row(first: Group) {
        val groups = mutableListOf(first)

        val left: Double get() = groups.minOf { it.left }
        val right: Double get() = groups.maxOf { it.right }

        /** In percent; 0 for a row without letters and digits. */
        val confidence: Int
            get() {
                val words = groups.flatMap { it.words }
                fun weight(word: Box): Int = word.text.count(Char::isLetterOrDigit)
                return (100 * words.sumOf { it.confidence.toDouble() * weight(it) } / max(1, words.sumOf(::weight))).roundToInt()
            }

        /** The row's level at [x], continued from its nearest end along the local slope. */
        fun yAt(x: Double, slopes: SlopeField): Double {
            val last = groups.maxBy { it.right }
            val from = if (x >= last.left) last else groups.minBy { it.left }
            val anchorX = if (x >= from.right) from.right else if (x <= from.left) from.left else x
            val anchorY = from.yAt(anchorX)
            return anchorY + slopes.at(anchorY) * (x - anchorX)
        }

        /** `left` or `left\tright`; a lone group right of the receipt's middle is a right-hand part without text. */
        fun text(middle: Double): String {
            val sorted = groups.sortedBy { it.left }
            return when {
                sorted.size >= 2 -> sorted.dropLast(1).joinToString(" ") { it.text } + "\t" + sorted.last().text
                sorted.single().left > middle -> "\t" + sorted.single().text
                else -> sorted.single().text
            }
        }
    }

    /**
     * Adds [group] to the row it continues best: the group lies beside the row, left or right (overlapping it by at most
     * half a word height), and its level at its end nearest the row is within [tolerance] word heights of the row's
     * continued level there. Returns that row, or null when none fits. With [dryRun], only finds it.
     */
    private fun attach(
        group: Group,
        rows: List<Row>,
        slopes: SlopeField,
        unit: Double,
        tolerance: Double,
        dryRun: Boolean = false,
    ): Row? {
        val row = nearestRow(group, rows, slopes, unit)?.takeIf { it.second <= tolerance * max(unit, group.height) }?.first
        if (row != null && !dryRun) row.groups += group
        return row
    }

    /** The row [group] lies beside whose continued level is nearest its own, and how far that is. */
    private fun nearestRow(group: Group, rows: List<Row>, slopes: SlopeField, unit: Double): Pair<Row, Double>? = rows
        .mapNotNull { row ->
            val x = when {
                group.left >= row.right - 0.5 * unit -> group.left
                group.right <= row.left + 0.5 * unit -> group.right
                else -> return@mapNotNull null
            }
            row to abs(group.yAt(x) - row.yAt(x, slopes))
        }
        .minByOrNull { it.second }
}
