package com.receiptvault.app.data

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.LineReconstruction.Word
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.withExif
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** How an image is cut, enlarged and put together again ([readWords]), with a fake recognizer that sees black bars. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class PageWordsTest {

    @get:Rule
    val folder = TemporaryFolder()

    /** The bitmaps given to the recognizer, and their rotations. */
    private val sizes = mutableListOf<Pair<Int, Int>>()
    private val rotations = mutableListOf<Int>()

    private fun file(bytes: ByteArray): File = folder.newFile().apply { writeBytes(bytes) }

    /** The words of [file]; the recognizer finds [found] on each piece, in its order. */
    private fun read(file: File, enlarge: Boolean = true, maxPixels: Long = 12_000_000, found: (Bitmap) -> List<Word> = { emptyList() }) =
        runBlocking {
            readWords(file, enlarge, maxPixels) { bitmap, rotation ->
                sizes += bitmap.width to bitmap.height
                rotations += rotation
                found(bitmap)
            }
        }

    /** A page of [length] × 40 with a bar of 4 pixels every 10, from 3 on; along its height, or its width when [isWide]. */
    private fun bars(length: Int, isWide: Boolean): ByteArray {
        val page = Bitmap.createBitmap(if (isWide) length else 40, if (isWide) 40 else length, Bitmap.Config.ARGB_8888)
        page.eraseColor(Color.WHITE)
        val black = Paint().apply { color = Color.BLACK }
        for (start in 3 until length step 10) {
            val end = start + 4f
            if (isWide) Canvas(page).drawRect(start.toFloat(), 0f, end, 40f, black) else Canvas(page).drawRect(0f, start.toFloat(), 40f, end, black)
        }
        return ByteArrayOutputStream().also { page.compress(Bitmap.CompressFormat.JPEG, 100, it) }.toByteArray()
    }

    /** The black bars across [bitmap], also those cut off at its ends; [isWide] when they follow each other along its width. */
    private fun barsOn(bitmap: Bitmap, isWide: Boolean): List<Word> {
        val length = if (isWide) bitmap.width else bitmap.height
        val across = if (isWide) bitmap.height else bitmap.width
        fun isBlack(i: Int) = i < length &&
            Color.red(if (isWide) bitmap.getPixel(i, across / 2) else bitmap.getPixel(across / 2, i)) < 128
        val starts = (0 until length).filter { isBlack(it) && (it == 0 || !isBlack(it - 1)) }
        return starts.map { start ->
            val end = (start..length).first { !isBlack(it) }
            if (isWide) word(start.toFloat(), 0f, end.toFloat(), across.toFloat()) else word(0f, start.toFloat(), across.toFloat(), end.toFloat())
        }
    }

    private fun word(left: Float, top: Float, right: Float, bottom: Float, text: String = "bar") =
        Word(text, floatArrayOf(left, top, right, top, right, bottom, left, bottom), confidence = 0.8f)

    @Test
    fun aLongPage_isReadInOverlappingPieces_andEveryRowIsFoundOnceWhereItStands() {
        val orientations = listOf(ExifInterface.ORIENTATION_NORMAL, ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_ROTATE_270)
        for (isWide in listOf(false, true)) for (orientation in orientations) for (enlarge in listOf(true, false)) {
            val name = "wide $isWide, orientation $orientation, enlarged $enlarge"
            sizes.clear()
            rotations.clear()
            val isTurned = orientation == ExifInterface.ORIENTATION_ROTATE_90 || orientation == ExifInterface.ORIENTATION_ROTATE_270
            val isWideUpright = isWide != isTurned
            val image = file(withExif(bars(length = 200, isWide), "jpg", mapOf(ExifInterface.TAG_ORIENTATION to "$orientation")))

            val page = read(image, enlarge) { barsOn(it, isWideUpright) }!!

            // Four pieces of 60; the page is turned upright first.
            val scale = if (enlarge) 2 else 1
            assertEquals(name, List(4) { if (isWideUpright) 60 * scale to 40 * scale else 40 * scale to 60 * scale }, sizes)
            assertEquals(name, List(4) { 0 }, rotations)
            assertEquals(name, if (isWideUpright) 200 to 40 else 40 to 200, page.width to page.height)
            // Turned by 90° (upright) or 180°, a bar's distance is counted from the other end.
            val isReversed = orientation == ExifInterface.ORIENTATION_ROTATE_180 ||
                orientation == if (isWide) ExifInterface.ORIENTATION_ROTATE_270 else ExifInterface.ORIENTATION_ROTATE_90
            val expected = (3 until 200 step 10).map { if (isReversed) 200 - it - 4 else it }.sorted()
            val starts = page.words.map { if (isWideUpright) it.corners[0] else it.corners[1] }
            assertEquals(name, expected.size, starts.size)
            assertTrue("$name: $starts", expected.zip(starts).all { (wanted, found) -> abs(wanted - found) <= 1f })
            assertTrue(name, page.words.all { it.confidence == 0.8f })
        }
    }

    @Test
    fun aMirroredLongPage_isFlippedFirst() {
        val halves = Bitmap.createBitmap(40, 120, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            Canvas(this).drawRect(0f, 0f, 20f, 120f, Paint().apply { color = Color.BLACK })
        }
        val jpeg = ByteArrayOutputStream().also { halves.compress(Bitmap.CompressFormat.JPEG, 100, it) }.toByteArray()
        val leftEdges = mutableListOf<Int>()
        read(file(withExif(jpeg, "jpg", mapOf(ExifInterface.TAG_ORIENTATION to "${ExifInterface.ORIENTATION_FLIP_HORIZONTAL}")))) {
            leftEdges += Color.red(it.getPixel(0, 10))
            emptyList()
        }
        assertEquals(3, leftEdges.size)
        assertTrue(leftEdges.all { it > 128 })
    }

    @Test
    fun aWordAcrossTheMiddleOfAnOverlap_isKeptOnce_howeverItsPlaceDiffers() {
        // Pieces of 60 from 0, 30 and 60: the first overlap's middle is at 45. The word stands a little higher or lower
        // on the second piece, so its middle is before 45 on both, on one or on none.
        for ((first, second) in listOf(44f to 44.6f, 44.6f to 45.4f, 45.4f to 44.6f, 45.4f to 46f)) {
            sizes.clear()
            val page = read(file(jpegBytes(width = 40, height = 120)), enlarge = false) {
                when (sizes.size) {
                    1 -> listOf(word(0f, first - 3, 20f, first + 3), word(25f, first - 3, 40f, first + 3, "9.99"))
                    2 -> listOf(word(0f, second - 33, 20f, second - 27), word(25f, second - 33, 40f, second - 27, "9.99"))
                    else -> emptyList()
                }
            }!!
            assertEquals("$first and $second", listOf("bar", "9.99"), page.words.map { it.text })
        }
    }

    @Test
    fun aWordCutOffAtTheEndOfAPiece_givesWayToTheWholeOne() {
        // On a wide page the first piece ends at 60, in the middle of a word whose half lies before the middle at 45.
        val page = read(file(jpegBytes(width = 120, height = 40)), enlarge = false) {
            when (sizes.size) {
                1 -> listOf(word(0f, 10f, 20f, 16f, "Total"), word(28f, 10f, 60f, 16f, "1,2"))
                2 -> listOf(word(0f, 10f, 48f, 16f, "1,234"))
                else -> emptyList()
            }
        }!!
        assertEquals(listOf("Total", "1,234"), page.words.map { it.text })
        // The other way round: the second piece begins in the middle of a word.
        sizes.clear()
        val cutAtTheStart = read(file(jpegBytes(width = 120, height = 40)), enlarge = false) {
            when (sizes.size) {
                1 -> listOf(word(20f, 10f, 56f, 16f, "1,234"))
                2 -> listOf(word(0f, 10f, 26f, 16f, "234"))
                else -> emptyList()
            }
        }!!
        assertEquals(listOf("1,234"), cutAtTheStart.words.map { it.text })
    }

    @Test
    fun aPageLessThanThreeTimesAsLongAsWide_isReadWhole() {
        read(file(jpegBytes(width = 40, height = 119)))
        read(file(jpegBytes(width = 119, height = 40)))
        assertEquals(listOf(80 to 238, 238 to 80), sizes)
        sizes.clear()
        read(file(jpegBytes(width = 40, height = 120)))
        assertEquals(List(3) { 80 to 120 }, sizes)
    }

    @Test
    fun aPiece_isEnlargedWithinTheLargestSize() {
        // The page has 4,800 pixels and a piece 2,400; enlarged, a piece may have 5,000.
        read(file(jpegBytes(width = 40, height = 120)), maxPixels = 5_000)
        assertEquals(3, sizes.size)
        assertTrue("$sizes", sizes.all { (width, height) -> width in 57..58 && height in 86..87 })
    }

    @Test
    fun aMissingImage_hasNoWords() {
        assertNull(read(File(folder.root, "missing.jpg")))
    }
}
