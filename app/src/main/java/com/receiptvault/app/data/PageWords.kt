package com.receiptvault.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The words found on a page's image, their corners in the upright image of [width] × [height]. */
internal class PageWords(val words: List<LineReconstruction.Word>, val width: Int, val height: Int)

/**
 * Reads the words of the image [file] with [recognize] (as in [PageRecognition]). It is decoded in memory, scaled down by
 * powers of two to at most [maxPixels]; with [enlarge] it is then read up to [ENLARGEMENT] times as large within them,
 * because small print is read better.
 *
 * Of an image [LONG_PAGE] times as long as it is wide, or longer, the recognizer finds almost nothing, so that is read in
 * pieces along its long side, one after another and each enlarged on its own. They overlap, so that every row stands whole
 * on one of them; what is found on two is kept once. An error on one piece is an error on the page.
 *
 * Null when the image is missing or cannot be decoded although its header was read. Throws when its header cannot be read,
 * the memory is too small, or [recognize] throws. Nothing is written.
 */
internal suspend fun readWords(
    file: File,
    enlarge: Boolean = true,
    maxPixels: Long = PageRecognition.MAX_PIXELS,
    recognize: suspend (bitmap: Bitmap, rotationDegrees: Int) -> List<LineReconstruction.Word>,
): PageWords? {
    val bitmap = decode(file, maxPixels) ?: return null
    val exif = try {
        ExifInterface(file)
    } catch (e: Exception) {
        null
    }
    val rotation = exif?.rotationDegrees ?: 0
    // A mirrored orientation (2, 4, 5, 7) is a horizontal flip followed by its rotation.
    val flip = if (exif?.isFlipped == true) -1f else 1f
    fun scale(width: Int, height: Int) =
        if (enlarge) min(ENLARGEMENT, sqrt(maxPixels.toFloat() / width / height)).coerceAtLeast(1f) else 1f

    if (max(bitmap.width, bitmap.height) < LONG_PAGE * min(bitmap.width, bitmap.height)) {
        val scale = scale(bitmap.width, bitmap.height)
        val page = bitmap.replacedBy(Matrix().apply { setScale(flip * scale, scale) })
        val isUpright = rotation % 180 == 0
        val words = recognize(page, rotation)
        return PageWords(words, if (isUpright) page.width else page.height, if (isUpright) page.height else page.width)
    }

    val page = bitmap.replacedBy(Matrix().apply { setScale(flip, 1f); postRotate(rotation.toFloat()) })
    val isVertical = page.height > page.width
    val length = max(page.width, page.height)
    val pieceLength = (PIECE * min(page.width, page.height)).roundToInt()
    val overlap = OVERLAP * pieceLength
    val last = ceil((length - overlap) / (pieceLength - overlap)).toInt() - 1
    fun start(piece: Int) = ((length - pieceLength).toLong() * piece / last).toInt()

    val words = mutableListOf<LineReconstruction.Word>()
    // The middle of the overlap with the piece before: what lies before it was read there, farther from the edge.
    var from = Float.NEGATIVE_INFINITY
    for (piece in 0..last) {
        val x = if (isVertical) 0 else start(piece)
        val y = if (isVertical) start(piece) else 0
        val width = if (isVertical) page.width else pieceLength
        val height = if (isVertical) pieceLength else page.height
        val scale = scale(width, height)
        val part = Bitmap.createBitmap(page, x, y, width, height, Matrix().apply { setScale(scale, scale) }, true)
        val found = recognize(part, 0).map { word ->
            val corners = FloatArray(word.corners.size) { word.corners[it] / scale + if (it % 2 == 0) x else y }
            LineReconstruction.Word(word.text, corners, word.confidence)
        }
        // Only now: a recognition that timed out still uses it.
        part.recycle()
        val to = if (piece == last) Float.POSITIVE_INFINITY else (start(piece) + pieceLength + start(piece + 1)) / 2f
        val before = words.toList()
        for (word in found) {
            val ends = word.corners.filterIndexed { index, _ -> index % 2 == if (isVertical) 1 else 0 }
            if (ends.average() >= to || ends.max() < from) continue
            // A word across the middle can lie more before it on one piece and more behind it on the other, and be cut off on one.
            val same = if (ends.min() >= from) emptyList() else before.filter { it.covers(word) || word.covers(it) }
            if (same.all { it.text.length < word.text.length }) {
                words -= same.toSet()
                words += word
            }
        }
        from = to
    }
    return PageWords(words, page.width, page.height)
}

private fun decode(file: File, maxPixels: Long): Bitmap? {
    if (!file.isFile) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Could not read the image header")
    var sample = 1
    while (bounds.outWidth.toLong() / sample * (bounds.outHeight.toLong() / sample) > maxPixels) sample *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
}

/** This bitmap changed by [matrix]; it is recycled itself when that is another one. */
private fun Bitmap.replacedBy(matrix: Matrix): Bitmap =
    Bitmap.createBitmap(this, 0, 0, width, height, matrix, true).also { if (it !== this) recycle() }

/** Whether the middle of [other] lies between this word's corners. */
private fun LineReconstruction.Word.covers(other: LineReconstruction.Word): Boolean {
    val x = (0..6 step 2).map { other.corners[it] }.average()
    val y = (1..7 step 2).map { other.corners[it] }.average()
    val sides = (0..6 step 2).map { i ->
        val (x0, y0) = corners[i] to corners[i + 1]
        val (x1, y1) = corners[(i + 2) % 8] to corners[(i + 3) % 8]
        (x1 - x0) * (y - y0) - (y1 - y0) * (x - x0)
    }
    return sides.any { it != 0.0 } && (sides.all { it >= 0 } || sides.all { it <= 0 })
}

/** How many times larger than it is an image is read. */
private const val ENLARGEMENT = 2f

/** An image this many times as long as it is wide, or longer, is read in pieces. */
private const val LONG_PAGE = 3

/** How long a piece is, in widths of the page. */
private const val PIECE = 1.5f

/** The least part of a piece that lies on the next one as well. */
private const val OVERLAP = 0.2f
