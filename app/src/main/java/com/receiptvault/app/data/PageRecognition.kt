package com.receiptvault.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
 *   neither); the run stops, and the app starts a new one when the job ends. Each page is read under one lock, from
 *   that check to its result; an export takes the lock before it opens its document and an import before its first
 *   write ([awaitNoPageInFlight]), so the page being read when the job started is finished first.
 * - Crash marker: before a page is decoded its `ocr_attempts` is raised and committed. A page still `'pending'` with
 *   [MAX_ATTEMPTS] attempts (the app died while reading it each time) becomes `'failed'` without being decoded again.
 * - A missing image, or one that cannot be decoded although its header was read, is `'failed'` at once. A missing
 *   model leaves every page `'pending'` without using an attempt and stops the run (the standard build requests the
 *   model; see [ensureModel]); the model is checked only once there is a page to read.
 * - An image that is there but cannot be decoded now (its header cannot be read, too little memory) is the page's own
 *   error: it keeps its attempt and is left for a later run, and is `'failed'` once it has used every attempt. It never
 *   stops the run, so broken pages cannot keep the pages after them from being read.
 * - A recognizer error (failing or timing out) may be the page's or the recognizer's. The page keeps its attempt and is
 *   left for a later run; when the next recognized page fails too, the recognizer is at fault: both get their attempt
 *   back and the run stops. When the next page is read, or no
 *   page is left after it, the error counts as the page's own, so a recognizer that keeps failing still uses up the
 *   attempts of a page that is the only one left to read (for example the only pending page).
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
    /**
     * Returns once the recognizer has finished its last task, also one that timed out and keeps running
     * ([OneTaskAtATime.awaitIdle]).
     */
    private val awaitRecognizerIdle: suspend () -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** A page is decoded at most this large; smaller only in tests. */
    private val maxPixels: Long = MAX_PIXELS,
) {
    /** Held while one page is read, from the export and import check to its result. */
    private val pageInFlight = Mutex()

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

    /**
     * Returns once no page is being read and the recognizer has finished its last task, however long that takes (the
     * caller bounds the wait). An export calls it before it opens its document and an import before its first write,
     * each once its job is no longer idle, so no page is decoded from then until the job ends.
     */
    suspend fun awaitNoPageInFlight() {
        pageInFlight.withLock {}
        awaitRecognizerIdle()
    }

    private enum class Step { NEXT, NONE_LEFT, MODEL_MISSING }

    private suspend fun readUntilDone() {
        checkReady()
        if (dao.nextPageToRead(emptyList()) == null) return
        if (!ensureModel()) throw StopRun("the text recognition model is not on the phone yet")
        // Pages that failed in this run and stay pending for a later one.
        val skipped = mutableListOf<Long>()
        // The last page whose error may have been the recognizer's rather than its own.
        var unconfirmed: PageToRead? = null
        while (true) {
            val step = pageInFlight.withLock {
                // Under the lock: a page that starts after an export or import took it sees the job.
                if (isArchiveJobActive()) throw StopRun("an export or import runs")
                checkReady()
                val page = dao.nextPageToRead(skipped) ?: return@withLock Step.NONE_LEFT
                if (page.ocrAttempts >= MAX_ATTEMPTS) {
                    Log.w(TAG, "Page ${page.id} was not read in $MAX_ATTEMPTS attempts; giving up")
                    write { dao.finishOcr(page.id, OcrStatus.FAILED, null) }
                    return@withLock Step.NEXT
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
                        return@withLock Step.MODEL_MISSING
                    }
                    Outcome.DecodeError -> {
                        skipped += page.id
                        failedOnItsOwn(page)
                    }
                    Outcome.RecognizerError -> {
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
                Step.NEXT
            }
            when (step) {
                Step.NEXT -> Unit
                Step.NONE_LEFT -> break
                Step.MODEL_MISSING -> {
                    // Outside the lock: asking Play services must not hold up an export or import.
                    ensureModel()
                    throw StopRun("the text recognition model is missing")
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
        data object DecodeError : Outcome
        data object RecognizerError : Outcome
    }

    private suspend fun read(page: PageToRead): Outcome {
        val decoded = try {
            decode(files.pageFile(page.receiptUuid, page.fileName))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // For example a header that cannot be read now, or too little memory for a very large image.
            Log.w(TAG, "Could not decode page ${page.id}", e)
            return Outcome.DecodeError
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
            Outcome.RecognizerError
        }
    }

    /** A page decoded in memory (already mirrored when its EXIF orientation is), and how far it must be turned. */
    private class DecodedPage(val bitmap: Bitmap, val rotationDegrees: Int) {
        val uprightWidth: Int get() = if (rotationDegrees % 180 == 0) bitmap.width else bitmap.height
        val uprightHeight: Int get() = if (rotationDegrees % 180 == 0) bitmap.height else bitmap.width
    }

    /**
     * Decodes [file] in memory, scaled down by powers of two to at most [maxPixels]; null when it is missing or cannot
     * be decoded although its header was read. Throws when its header cannot be read. Nothing is written.
     */
    private fun decode(file: File): DecodedPage? {
        if (!file.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Could not read the image header")
        var sample = 1
        while (bounds.outWidth.toLong() / sample * (bounds.outHeight.toLong() / sample) > maxPixels) sample *= 2
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val exif = try {
            ExifInterface(file)
        } catch (e: Exception) {
            null
        }
        // A mirrored orientation (2, 4, 5, 7) is a horizontal flip followed by its rotation.
        val flipped = if (exif?.isFlipped == true) mirrored(bitmap) else bitmap
        return DecodedPage(flipped, exif?.rotationDegrees ?: 0)
    }

    private fun mirrored(bitmap: Bitmap): Bitmap {
        val flip = Matrix().apply { preScale(-1f, 1f) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, flip, false)
            .also { if (it !== bitmap) bitmap.recycle() }
    }

    /** Ends a run early; the pages left stay `'pending'` for a later run. */
    private class StopRun(message: String) : Exception(message)

    companion object {
        private const val TAG = "PageRecognition"

        /** Reading a page starts at most this often; then it is `'failed'`. */
        const val MAX_ATTEMPTS = 3

        /** A page is decoded at most this large (12 megapixels, about 48 MB in memory). */
        const val MAX_PIXELS = 12_000_000L

        /**
         * How long an export or import waits for the page being read ([awaitNoPageInFlight]): longer than a page takes
         * (its recognition times out after 60 seconds). After that the job fails before it writes anything.
         */
        const val ARCHIVE_JOB_WAIT_MS = 90_000L
    }
}

/** Text recognition cannot run because its model is not on the phone (yet). */
class RecognitionModelMissingException(cause: Throwable? = null) : Exception("The text recognition model is missing", cause)
