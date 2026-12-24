package com.receiptvault.app.data

import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Line reconstruction on synthetic pages: words laid out like a printed receipt (a monospace font, item text on the left,
 * amounts right-aligned), then turned, bent by perspective, given small corner noise like OCR's, and shuffled.
 */
class LineReconstructionTest {

    /** A receipt's rows: left text and right text (either may be empty). */
    private val receipt = listOf(
        "FRESH MARKET" to "",
        "12 Station Road" to "",
        "Milk 1L" to "1.29",
        "Bread" to "2.49",
        "Apples 1kg" to "3.10",
        "" to "0.50",
        "Cheese" to "4.75",
        "Coffee beans" to "8.99",
        "Eggs x10" to "2.80",
        "TOTAL" to "23.92",
        "Card" to "23.92",
        "Thank you" to "",
    )

    private val expected = receipt.joinToString("\n") { (left, right) ->
        when {
            right.isEmpty() -> left
            else -> "$left\t$right"
        }
    }

    /** Word height in pixels; a character is 0.6 of it wide and rows are 1.5 apart, like a receipt printer's. */
    private val h = 20.0
    private val charWidth = 0.6 * h
    private val pitch = 1.5 * h

    /** One word as an axis-aligned box: (text, left, top, right, bottom). */
    private data class Placed(val text: String, val left: Double, val top: Double, val right: Double, val bottom: Double)

    /** The photo: 1000 × 700 pixels, the receipt in its middle. */
    private val imageWidth = 1000
    private val imageHeight = 700
    private val cx = imageWidth / 2.0
    private val cy = imageHeight / 2.0

    /** Lays out [rows] on a 32-character receipt whose top-left corner is at ([x0], [y0]). */
    private fun layout(
        rows: List<Pair<String, String>>,
        x0: Double = cx - 16 * charWidth,
        y0: Double = cy - 6 * pitch,
        widthChars: Int = 32,
        rowPitch: Double = pitch,
        height: Double = h,
    ): List<Placed> = rows.flatMapIndexed { index, (left, right) ->
        val top = y0 + index * rowPitch
        val cw = 0.6 * height
        fun words(text: String, startChar: Int): List<Placed> {
            val placed = mutableListOf<Placed>()
            var char = startChar
            text.split(" ").filter { it.isNotEmpty() }.forEach { word ->
                placed += Placed(word, x0 + char * cw, top, x0 + (char + word.length) * cw, top + height)
                char += word.length + 1
            }
            return placed
        }
        // A centered heading when there is no amount and the text is a title; else left-aligned.
        val leftStart = if (right.isEmpty() && left == left.uppercase() && left.any { it.isLetter() }) {
            (widthChars - left.length) / 2
        } else {
            0
        }
        words(left, leftStart) + words(right, widthChars - right.length)
    }

    /** Maps a point of the flat page to the photo. */
    private fun interface Transform {
        fun map(x: Double, y: Double): Pair<Double, Double>
    }

    private fun rotation(degrees: Double, cx: Double = this.cx, cy: Double = this.cy) = Transform { x, y ->
        val a = Math.toRadians(degrees)
        val dx = x - cx
        val dy = y - cy
        (cx + dx * cos(a) - dy * sin(a)) to (cy + dx * sin(a) + dy * cos(a))
    }

    /**
     * A camera looking at the page from below and from the side: a projective map, so rows that are parallel on paper
     * converge and each row's tilt differs from the next one's.
     */
    private fun perspective(degrees: Double) = Transform { x, y ->
        // Homography around the photo's middle: x' = (x + 0.05 y) / w, y' = (0.03 x + y) / w, w = 1 + g x + h y.
        val dx = x - cx
        val dy = y - cy
        val w = 1 + 0.00035 * dx + 0.00025 * dy
        rotation(degrees).map(cx + (dx + 0.05 * dy) / w, cy + (0.03 * dx + dy) / w)
    }

    private fun words(
        placed: List<Placed>,
        transform: Transform,
        noise: Double = 0.04 * h,
        seed: Int = 1,
    ): List<LineReconstruction.Word> {
        val random = Random(seed)
        return placed.map { p ->
            val corners = listOf(p.left to p.top, p.right to p.top, p.right to p.bottom, p.left to p.bottom)
                .flatMap { (x, y) ->
                    val (tx, ty) = transform.map(x, y)
                    listOf((tx + random.nextDouble(-noise, noise)).toFloat(), (ty + random.nextDouble(-noise, noise)).toFloat())
                }
            LineReconstruction.Word(p.text, corners.toFloatArray())
        }.shuffled(random)
    }

    private fun identity() = Transform { x, y -> x to y }

    private fun rebuild(placed: List<Placed>, transform: Transform = identity()) =
        rebuild(words(placed, transform))

    private fun rebuild(words: List<LineReconstruction.Word>) = LineReconstruction.rebuild(words, imageWidth, imageHeight).text

    private fun Transform.then(next: Transform) = Transform { x, y -> map(x, y).let { (a, b) -> next.map(a, b) } }

    @Test
    fun aLevelPage_givesOneLinePerRow_withTheAmountAfterATab() {
        assertEquals(expected, rebuild(layout(receipt)))
    }

    @Test
    fun aRowWithoutAmount_andAnAmountWithoutText() {
        val text = rebuild(layout(receipt)).lines()
        assertEquals("Thank you", text.last())
        assertEquals("FRESH MARKET", text.first())
        assertEquals("\t0.50", text[5])
    }

    @Test
    fun tiltedPages_upToFifteenDegreesEitherWay() {
        for (degrees in listOf(-15.0, -5.0, 5.0, 15.0)) {
            assertEquals("tilted $degrees°", expected, rebuild(layout(receipt), rotation(degrees)))
        }
    }

    @Test
    fun perspective_rowsTiltedDifferentlyAcrossThePage() {
        for (degrees in listOf(-12.0, 0.0, 12.0)) {
            assertEquals("perspective, turned $degrees°", expected, rebuild(layout(receipt), perspective(degrees)))
        }
    }

    @Test
    fun textInTheBackgroundBesideTheReceipt_isKeptOutOfItsRows() {
        val background = listOf(
            "Lorem ipsum dolor" to "",
            "sit amet consectetur" to "",
            "adipiscing elit sed" to "",
            "do eiusmod tempor" to "",
            "incididunt ut labore" to "",
            "et dolore magna" to "",
            "aliqua Ut enim" to "",
            "ad minim veniam" to "",
            "quis nostrud" to "",
            "exercitation" to "",
        )
        // Another paper to the right of the receipt: its own line spacing, a slightly larger font, a gap between.
        val right = layout(background, x0 = cx + 16 * charWidth + 4 * h, y0 = 160.0, rowPitch = 1.9 * h, height = 1.1 * h)
        // And to the left, turned differently (another object on the table).
        val left = layout(background.take(6), x0 = 20.0, y0 = 200.0, rowPitch = 1.2 * h, height = 0.9 * h)
        val twisted = rotation(-7.0, cx = 130.0, cy = 250.0)
        for (photo in listOf(identity(), rotation(10.0), perspective(-8.0))) {
            val page = words(layout(receipt) + right, photo) + words(left, twisted.then(photo), seed = 2)
            assertEquals(expected, rebuild(page.shuffled(Random(3))))
        }
    }

    @Test
    fun amountsInAColumnOfTheirOwn_nearestTheMiddleOfThePhoto_stillJoinTheirRows() {
        // The texts end by character 22 and the amounts start at 27: two columns; the photo's middle (character 25)
        // is nearer the amounts.
        val placed = layout(receipt, x0 = cx - 25 * charWidth)
        assertEquals(expected, rebuild(placed))
        assertEquals(expected, rebuild(placed, perspective(9.0)))
    }

    @Test
    fun largerAmountsFarFromTheirTexts_stillJoinTheirRows() {
        val rows = listOf("Harbour Rides" to "", "Fare" to "18.40", "Booking fee" to "2.10", "Tip" to "3.00", "Total" to "23.50")
        val texts = layout(rows.map { it.first to "" })
        // The amounts stand in another size, a little lower than their texts.
        val amounts = layout(rows.map { "" to it.second }, y0 = cy - 6 * pitch + 0.1 * h, rowPitch = pitch, height = 1.4 * h)
        assertEquals("Harbour Rides\nFare\t18.40\nBooking fee\t2.10\nTip\t3.00\nTotal\t23.50", rebuild(texts + amounts))
    }

    @Test
    fun theAmountsOfAnotherReceipt_areKeptOut() {
        // A receipt to the left, its amounts beside this one's texts and half a row lower.
        val other = layout(
            listOf("Soap" to "9.10", "Towels" to "9.20", "Paint" to "9.30", "Lamp" to "9.40", "Tape" to "9.50", "Hooks" to "9.60"),
            x0 = 20.0, y0 = cy - 6 * pitch + 0.4 * pitch, widthChars = 20,
        )
        assertEquals(expected, rebuild(layout(receipt, x0 = 20.0 + 24 * charWidth) + other))
    }

    @Test
    fun ofTwoColumnsOfAmounts_theOneThatLinesUpBest_joins() {
        val rows = listOf("Harbour Rides" to "", "Fare" to "18.40", "Booking fee" to "2.10", "Tip" to "3.00", "Total" to "23.50")
        val left = 20.0 + 24 * charWidth
        val top = cy - 6 * pitch
        val texts = layout(rows.map { it.first to "" }, x0 = left)
        val expected = listOf("Fare\t18.40", "Booking fee\t2.10", "Tip\t3.00", "Total\t23.50")
        for (offset in listOf(0.2, 0.3, 0.4)) {
            // Another receipt to the left, nearer than this one's larger amounts, and a part of a row lower.
            val other = layout(
                listOf("Soap" to "9.10", "Towels" to "9.20", "Paint" to "9.30", "Lamp" to "9.40", "Tape" to "9.50"),
                x0 = 20.0, y0 = top + offset * pitch, widthChars = 20,
            )
            for (height in listOf(1.0, 1.4)) {
                val amounts = layout(rows.map { "" to it.second }, x0 = left, y0 = top + 0.05 * h, rowPitch = pitch, height = height * h)
                val withAmounts = rebuild(texts + amounts + other).lines().filter { '.' in it }
                // The other's words can join (the same print, nearly in line), its amounts not.
                assertEquals(
                    "$offset of a row lower, amounts of $height", expected,
                    withAmounts.map { line -> expected.find(line::endsWith) ?: line },
                )
            }
        }
    }

    @Test
    fun aFewAmountsInLine_comeBeforeTheManyOfAnotherReceipt() {
        val rows = List(12) { "Item ${'a' + it}" to "" }
        val top = cy - 6 * pitch
        val left = 20.0 + 24 * charWidth
        val own = listOf("18.40", "2.10", "20.50")
        for (offset in listOf(0.2, 0.3)) for (height in listOf(1.0, 1.4)) {
            val texts = layout(rows, x0 = left)
            val amounts = layout(own.map { "" to it }, x0 = left, y0 = top - (height - 1) * h / 2, rowPitch = pitch, height = height * h)
            val other = layout(List(12) { "" to "9.%02d".format(it) }, x0 = 20.0, y0 = top + offset * pitch, widthChars = 20)
            val text = rebuild(texts + amounts + other)
            assertEquals("$offset, $height: $text", own, text.lines().filter { '.' in it }.map { it.substringAfter('\t') })
        }
    }

    @Test
    fun aStrayAmountInLineWithARow_doesNotTakeThePlaceOfTheAmounts() {
        val rows = listOf("Harbour Rides" to "", "Fare" to "18.40", "Booking fee" to "2.10", "Tip" to "3.00", "Total" to "23.50")
        val top = cy - 6 * pitch
        val texts = layout(rows.map { it.first to "" })
        val amounts = layout(rows.map { "" to it.second }, y0 = top + 0.1 * h, rowPitch = pitch, height = 1.4 * h)
        // Beyond the amounts and exactly on a row's level.
        val stray = layout(listOf("7.77" to ""), x0 = cx + 33 * charWidth, y0 = top + 2 * pitch)
        assertEquals("Harbour Rides\nFare\t18.40\nBooking fee\t2.10\nTip\t3.00\nTotal\t23.50", rebuild(texts + amounts + stray))
    }

    @Test
    fun amountsOfAMuchLargerPrint_orAtAnotherAngle_areAnotherPapers() {
        val rows = listOf("Harbour Rides", "Fare", "Booking fee", "Tip", "Total")
        val texts = layout(rows.map { it to "" })
        val amounts = listOf("", "18.40 18.40", "2.10 2.10", "3.00 3.00", "23.50 23.50")
        fun rebuild(amounts: List<Placed>, transform: Transform) = rebuild(words(texts, identity()) + words(amounts, transform))
        val top = cy - 6 * pitch
        val twice = layout(amounts.map { "" to it }, y0 = top - 0.5 * h, rowPitch = pitch, height = 2.0 * h)
        assertEquals(rows.joinToString("\n"), rebuild(twice, identity()))
        val sameSize = layout(amounts.map { "" to it }, x0 = cx - 4 * charWidth)
        assertEquals(rows.joinToString("\n"), rebuild(sameSize, rotation(8.0, cx = cx + 22 * charWidth, cy = top + 2.5 * pitch)))
    }

    @Test
    fun anEmptyPage_givesNoText() {
        assertEquals("", rebuild(emptyList<LineReconstruction.Word>()))
        assertEquals("", rebuild(listOf(LineReconstruction.Word("  ", FloatArray(8)))))
    }

    @Test
    fun wordsInRandomOrder_giveTheSameText() {
        val placed = layout(receipt)
        val results = (1..5).map { seed ->
            rebuild(words(placed, rotation(7.0), seed = seed))
        }
        results.forEach { assertEquals(expected, it) }
    }

    @Test
    fun aRowsConfidence_isTheMeanOfItsWords_byTheirLettersAndDigits() {
        fun confidences(vararg sure: Pair<String, Float>): String? {
            val rows = listOf("City ***" to "", "Paint" to "12.50", "---" to "")
            val words = words(layout(rows), rotation(7.0)).map { LineReconstruction.Word(it.text, it.corners, sure.toMap()[it.text] ?: 0f) }
            val page = LineReconstruction.rebuild(words, imageWidth, imageHeight)
            assertEquals("City ***\nPaint\t12.50\n---", page.text)
            return page.confidences
        }
        assertEquals("80 56 0", confidences("City" to 0.8f, "***" to 0.1f, "Paint" to 0.2f, "12.50" to 1f, "---" to 0.9f))
        // A recognizer that says it for no word.
        assertNull(confidences())
        assertNull(LineReconstruction.rebuild(emptyList(), imageWidth, imageHeight).confidences)
    }
}
