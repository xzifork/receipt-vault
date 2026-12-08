package com.receiptvault.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Reads the text of every `'pending'` page, one page after another, newest receipt first, and stores it rebuilt into
 * rows ([LineReconstruction]). Run by [RecognitionWorker]; a failure here never affects a save (docs/CONSTRAINTS.md,
 * rule 18).
 *
 * It writes only the OCR columns of a page that still exists, by page id: never an image, a receipt row or a note, and
 * no files (images are decoded in memory).
 *
 * - Background start (docs/CONSTRAINTS.md, rule 6): unless the database is READY in this process (opened there by the
 *   app's screen), it returns at once without touching the database. It checks again before every write and stops when
 *   the database is no longer READY (rule 10).
 * - Export and import: no page is decoded while one runs (a crash during an export over an earlier backup would leave
 *   neither); the run stops, and the app starts a new one when the job ends.
 * - Crash marker: before a page is decoded its `ocr_attempts` is raised and committed. A page still `'pending'` with
 *   [MAX_ATTEMPTS] attempts (the app died while reading it each time) becomes `'failed'` without being decoded again.
 * - A missing or broken image is `'failed'` at once. A missing model leaves every page `'pending'` without using an
 *   attempt and stops the run (the standard build requests the model; see [ensureModel]).
 * - Any other error (the recognizer failing or timing out, too little memory) may be the page's or the recognizer's.
 *   The page keeps its attempt and is left for a later run; when the next page fails too, the recognizer is at fault:
 *   both get their attempt back and the run stops, so a recognizer that keeps failing never uses up every page's
 *   attempts across launches.
 * - A run stopped by WorkManager gives the page it was reading its attempt back.
 */
class PageRecognition(
    private val dao: ReceiptDao,
    private val files: ReceiptFiles,
    /** True while the database is READY in this process. */
    private val isDatabaseReady: () -> Boolean,
    /** True while an export or import runs (or shows its result). */
    private val isArchiveJobActive: () -> Boolean,
    /**
     * Whether the recognizer's model is on the phone. The standard build also requests its download from Google Play
     * services when it is missing, and starts a new run once it arrives.
     */
    private val ensureModel: suspend () -> Boolean,
    /**
     * The words of one decoded page, its corners in the upright image (turned by the rotation). Throws
     * [RecognitionModelMissingException] when the model is missing.
     */
    private val recognize: suspend (bitmap: Bitmap, rotationDegrees: Int) -> List<LineReconstruction.Word>,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** A page is decoded at most this large; smaller only in tests. */
    private val maxPixels: Long = MAX_PIXELS,
) {
    /** Reads every pending page; returns when none is left, or when it must stop (see the class description). */
    suspend fun readPendingPages(): Unit = withContext(ioDispatcher) {
        if (!isDatabaseReady()) {
            Log.i(TAG, "The database is not open in this process; nothing is read")
            return@withContext
        }
        try {
            readUntilDone()
        } catch (e: StopRun) {
            Log.i(TAG, "Text recognition stopped: ${e.message}")
        }
    }

    private suspend fun readUntilDone() {
        if (!ensureModel()) throw StopRun("the text recognition model is not on the phone yet")
        // Pages that failed in this run and stay pending for a later one.
        val skipped = mutableListOf<Long>()
        // The last page whose error may have been the recognizer's rather than its own.
        var unconfirmed: PageToRead? = null
        while (true) {
            if (isArchiveJobActive()) throw StopRun("an export or import runs")
            checkReady()
            val page = dao.nextPageToRead(skipped) ?: break
            if (page.ocrAttempts >= MAX_ATTEMPTS) {
                Log.w(TAG, "Page ${page.id} was not read in $MAX_ATTEMPTS attempts; giving up")
                write { dao.finishOcr(page.id, OcrStatus.FAILED, null) }
                continue
            }
            write { dao.addOcrAttempts(page.id, 1) }
            val outcome = try {
                read(page)
            } catch (e: CancellationException) {
                withContext(NonCancellable) { giveBackAttempt(page) }
                throw e
            }
            when (outcome) {
                is Outcome.Read -> {
                    write { dao.finishOcr(page.id, OcrStatus.DONE, outcome.text) }
                    unconfirmed?.let { failedOnItsOwn(it) }
                    unconfirmed = null
                }
                Outcome.Unreadable -> write { dao.finishOcr(page.id, OcrStatus.FAILED, null) }
                Outcome.ModelMissing -> {
                    giveBackAttempt(page)
                    ensureModel()
                    throw StopRun("the text recognition model is missing")
                }
                Outcome.Error -> {
                    val earlier = unconfirmed
                    if (earlier == null) {
                        unconfirmed = page
                        skipped += page.id
                    } else {
                        giveBackAttempt(page)
                        giveBackAttempt(earlier)
                        throw StopRun("the recognizer failed on two pages in a row")
                    }
                }
            }
        }
        unconfirmed?.let { failedOnItsOwn(it) }
    }

    /** [page]'s error was its own: once it has used every attempt it is `'failed'`; before that it stays pending. */
    private suspend fun failedOnItsOwn(page: PageToRead) {
        if (page.ocrAttempts + 1 >= MAX_ATTEMPTS) write { dao.finishOcr(page.id, OcrStatus.FAILED, null) }
    }

    private suspend fun giveBackAttempt(page: PageToRead) {
        if (isDatabaseReady()) dao.addOcrAttempts(page.id, -1)
    }

    private fun checkReady() {
        if (!isDatabaseReady()) throw StopRun("the database is no longer READY")
    }

    private suspend fun write(block: suspend () -> Unit) {
        checkReady()
        block()
    }

    private sealed interface Outcome {
        class Read(val text: String) : Outcome
        data object Unreadable : Outcome
        data object ModelMissing : Outcome
        data object Error : Outcome
    }

    private suspend fun read(page: PageToRead): Outcome {
        val decoded = try {
            decode(files.pageFile(page.receiptUuid, page.fileName))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // For example too little memory for a very large image.
            Log.w(TAG, "Could not decode page ${page.id}", e)
            return Outcome.Error
        } ?: return Outcome.Unreadable
        return try {
            val words = recognize(decoded.bitmap, decoded.rotationDegrees)
            Outcome.Read(LineReconstruction.rebuild(words, decoded.uprightWidth, decoded.uprightHeight))
        } catch (e: CancellationException) {
            throw e
        } catch (e: RecognitionModelMissingException) {
            Outcome.ModelMissing
        } catch (e: Throwable) {
            Log.w(TAG, "Could not read page ${page.id}", e)
            Outcome.Error
        }
    }

    /** A page decoded in memory, and how far it must be turned to stand upright (its EXIF orientation). */
    private class DecodedPage(val bitmap: Bitmap, val rotationDegrees: Int) {
        val uprightWidth: Int get() = if (rotationDegrees % 180 == 0) bitmap.width else bitmap.height
        val uprightHeight: Int get() = if (rotationDegrees % 180 == 0) bitmap.height else bitmap.width
    }

    /**
     * Decodes [file] in memory, scaled down by powers of two to at most [maxPixels]; null when it is missing or
     * cannot be decoded. Nothing is written.
     */
    private fun decode(file: File): DecodedPage? {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth.toLong() / sample * (bounds.outHeight.toLong() / sample) > maxPixels) sample *= 2
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val rotation = try {
            ExifInterface(file).rotationDegrees
        } catch (e: Exception) {
            0
        }
        return DecodedPage(bitmap, rotation)
    }

    /** Ends a run early; the pages left stay `'pending'` for a later run. */
    private class StopRun(message: String) : Exception(message)

    companion object {
        private const val TAG = "PageRecognition"

        /** Reading a page starts at most this often; then it is `'failed'`. */
        const val MAX_ATTEMPTS = 3

        /** A page is decoded at most this large (12 megapixels, about 48 MB in memory). */
        const val MAX_PIXELS = 12_000_000L
    }
}

/** Text recognition cannot run because its model is not on the phone (yet). */
class RecognitionModelMissingException(cause: Throwable? = null) : Exception("The text recognition model is missing", cause)
