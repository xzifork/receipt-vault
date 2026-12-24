package com.receiptvault.app.data

import android.graphics.Bitmap
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** What a page that is not read yet is waiting for; the screens show it. */
enum class ReadingState {
    /** It is being read, or next in the queue. */
    READING,

    /** The text recognition model is not on the phone; Google Play services downloads it with internet. */
    NEEDS_INTERNET,

    /** Google Play services are too old to provide the model. */
    PLAY_SERVICES_OUTDATED,

    /** Standard build on a phone without Google Play services. */
    PLAY_SERVICES_MISSING,

    /** The run ended without reading it; the next run tries again. */
    STOPPED,
}

/**
 * Reads the text of every `'pending'` page, one page after another, newest receipt first, and stores it rebuilt into
 * rows ([LineReconstruction]). After each page, and at the end of every run (also one that had no page to read or
 * stopped early), the rules find the shop name, date and total of every receipt whose pages are all read ([extract]).
 * Run by [RecognitionWorker]; a failure here never affects a save (docs/CONSTRAINTS.md, rule 18).
 *
 * A page whose text an older version of the reading made ([READING_VERSION]) is read again, after the pages that were never
 * read, and everything below holds for it too, except that it stays `'done'` with its text until the new one is stored:
 * wherever a page becomes `'failed'`, this one keeps its text and is not read again by this version. It keeps it as well
 * when the new reading finds no text at all. A page an older version gave up is read again in the same way, and stays
 * `'failed'` unless it can be read now.
 *
 * It writes only the OCR columns of a page that still exists, by page id, and with them its receipt's
 * `extraction_version`: never an image or a value of the user's, and no files (images are decoded in memory).
 *
 * - Background start (docs/CONSTRAINTS.md, rule 6): unless the database is READY in this process (opened there by the
 *   app's screen), it returns at once without touching the database. It checks again before every write and stops when
 *   the database is no longer READY (rule 10).
 * - Export and import: no page is decoded while one runs (a crash during an export over an earlier backup would leave
 *   neither); the run stops, and the app starts a new one when the job ends. Each page is decoded and recognized under
 *   one lock, together with that check; an export takes the lock before it opens its document and an import before its
 *   first write ([awaitNoPageInFlight]), so the recognition that ran when the job started is finished first. A page that
 *   needs another one (a long page is read in pieces, see [readWords]) gets its attempt back and is read after the job.
 * - Crash marker: before a page is decoded its `ocr_attempts` is raised and committed. A page still `'pending'` with
 *   [MAX_ATTEMPTS] attempts (the app died while reading it each time) becomes `'failed'` without being decoded again.
 * - A missing image, or one that cannot be decoded although its header was read, is `'failed'` at once. A missing
 *   model leaves every page `'pending'` without using an attempt and stops the run (the standard build requests the
 *   model; see [ensureModel]); the model is checked only once there is a page to read.
 * - An image that is there but cannot be decoded now (its header cannot be read, too little memory), or whose rows
 *   cannot be rebuilt, is the page's own error: it keeps its attempt and is left for a later run, and is `'failed'`
 *   once it has used every attempt. It never stops the run, so broken pages cannot keep the pages after them from being
 *   read.
 * - An image that is too large for the memory once enlarged, or on which the recognizer fails then, is read as it is in the
 *   same attempt, and so is every page on its last attempt.
 * - A recognizer error may be the page's or the recognizer's. The page keeps its attempt and is left for a later run;
 *   when the next two recognized pages fail too, the recognizer is at fault: all three get their attempt back and the run
 *   stops. When the recognizer reads one of them, or no page is left after it, the error counts as the page's own, so a
 *   recognizer that keeps failing still uses up the attempts of the pages when only one or two are left to read. A page
 *   that is read again keeps its attempt also when the recognizer is at fault, so that a few of them that always fail
 *   cannot keep the pages after them from being read; one that an older version gave up is not counted as the
 *   recognizer's failure at all.
 * - A page whose recognition times out keeps its attempt and the run stops, because the recognizer is still busy with it.
 *   Before every page the run waits until the recognizer is idle, and stops when that takes too long, so no page is
 *   charged for an earlier one.
 * - After an export or import failed because a recognition did not finish, the next process reads no pages, so
 *   restarting the app once is enough for it to work, whatever the recognizer hangs on ([takeSkipFlag]).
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
     * [ReadingState.READING] when the recognizer's model is on the phone, else what is missing. The standard build also
     * requests its download from Google Play services when it is missing, and starts a new run once it arrives.
     */
    private val ensureModel: suspend () -> ReadingState,
    /**
     * The words of one decoded page or piece of a page, their corners in it turned upright by the rotation. Throws
     * [RecognitionModelMissingException] when the model is missing, [RecognitionTimeoutException] when it takes too long.
     */
    private val recognize: suspend (bitmap: Bitmap, rotationDegrees: Int) -> List<LineReconstruction.Word>,
    /**
     * Returns once the recognizer has finished its last task, also one that timed out and keeps running
     * ([OneTaskAtATime.awaitIdle]).
     */
    private val awaitRecognizerIdle: suspend () -> Unit = {},
    /** Whether this process must read no pages; clears the stored flag, so it is asked only once per process. */
    private val takeSkipFlag: () -> Boolean = { false },
    /** Runs the rules on every receipt that needs it ([ReceiptExtraction.extractAll]). */
    private val extract: suspend (write: suspend (suspend () -> Unit) -> Unit) -> Unit = {},
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** A page is decoded at most this large; smaller only in tests. */
    private val maxPixels: Long = MAX_PIXELS,
    /** How long a run waits for [awaitRecognizerIdle] before it stops; lowered only by tests. */
    private val idleWaitMs: Long = IDLE_WAIT_MS,
    /** Rebuilds a page's rows ([LineReconstruction.rebuild]); replaceable only by tests. */
    private val rebuildRows: (List<LineReconstruction.Word>, width: Int, height: Int) -> LineReconstruction.PageRows =
        LineReconstruction::rebuild,
) {
    /**
     * Held while one page is decoded and recognized, from the export and import check on; released before its rows are
     * rebuilt and its result is written.
     */
    private val pageInFlight = Mutex()

    /** Held by a whole run, so a run that is still being stopped cannot start a recognition during the next one. */
    private val oneRun = Mutex()

    private val skipThisProcess: Boolean by lazy { takeSkipFlag() }

    private val _state = MutableStateFlow(ReadingState.READING)

    /**
     * What the pages that are not read yet are waiting for. A run sets it once it knows, so it does not flicker while the
     * next run starts.
     */
    val state: StateFlow<ReadingState> = _state.asStateFlow()

    /**
     * Reads every pending page and runs the rules on every receipt that needs it; returns when nothing is left, or when it
     * must stop (see the class description).
     */
    suspend fun readPendingPages(): Unit = withContext(ioDispatcher) {
        if (!isDatabaseReady()) {
            Log.i(TAG, "The database is not open in this process; nothing is read")
            return@withContext
        }
        oneRun.withLock {
            var failure: Exception? = null
            // Each part runs also when an earlier one stopped early or failed.
            listOf(::readUntilDone, suspend { extract(::write) }, ::noteIfStopped).forEach { part ->
                try {
                    part()
                } catch (e: StopRun) {
                    Log.i(TAG, "Text recognition stopped: ${e.message}")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (failure == null) failure = e else Log.w(TAG, "Another part of the run failed too", e)
                }
            }
            failure?.let { throw it }
        }
    }

    /** At the end of a run: pages that were never read wait for the next one, unless an export or import paused it. */
    private suspend fun noteIfStopped() {
        checkReady()
        if (_state.value == ReadingState.READING && !isArchiveJobActive() && dao.countPendingPages() > 0) {
            _state.value = ReadingState.STOPPED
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

    private suspend fun readUntilDone() {
        // Only once READY: a process Android started in the background must not use the flag up.
        checkReady()
        if (skipThisProcess) throw StopRun("a recognition did not finish in the previous process; none is started in this one")
        if (dao.nextPageToRead(emptyList()) == null) {
            _state.value = ReadingState.READING
            return
        }
        checkModel()
        // Pages that failed in this run and stay pending for a later one.
        val skipped = mutableListOf<Long>()
        // The last pages in a row whose error may have been the recognizer's rather than their own.
        val unconfirmed = mutableListOf<PageToRead>()
        while (true) {
            // Outside the lock, and before a page is picked and its attempt raised.
            withTimeoutOrNull(idleWaitMs) { awaitRecognizerIdle() } ?: throw StopRun("an earlier recognition still runs")
            // Only decoding and recognizing hold the lock; the rows are rebuilt and written after it.
            val (page, outcome) = pageInFlight.withLock {
                // Under the lock: a page that starts after an export or import took it sees the job.
                if (isArchiveJobActive()) throw StopRun("an export or import runs")
                checkReady()
                val page = dao.nextPageToRead(skipped) ?: return@withLock null
                if (page.ocrAttempts >= MAX_ATTEMPTS) {
                    Log.w(TAG, "Page ${page.id} was not read in $MAX_ATTEMPTS attempts; giving up")
                    return@withLock page to Outcome.Failed
                }
                write { dao.addOcrAttempts(page.id, 1) }
                try {
                    page to read(page)
                } catch (e: Exception) {
                    // Cancelled, or an export or import started.
                    withContext(NonCancellable) { giveBackAttempt(page) }
                    throw e
                }
            } ?: break
            when (outcome) {
                is Outcome.Recognized -> {
                    // The recognizer worked, so an earlier page's error was that page's own.
                    unconfirmed.forEach { failedOnItsOwn(it) }
                    unconfirmed.clear()
                    val rows = try {
                        rebuildRows(outcome.page.words, outcome.page.width, outcome.page.height)
                    } catch (e: Throwable) {
                        // For example too little memory.
                        Log.w(TAG, "Could not rebuild the rows of page ${page.id}", e)
                        null
                    }
                    if (rows != null) {
                        write { dao.finishOcr(page.id, OcrStatus.DONE, rows.text, rows.confidences) }
                    } else {
                        skipped += page.id
                        failedOnItsOwn(page)
                    }
                }
                Outcome.Failed -> write { dao.finishOcr(page.id, OcrStatus.FAILED, null) }
                Outcome.ModelMissing -> {
                    giveBackAttempt(page)
                    checkModel()
                    throw StopRun("the text recognition model is missing")
                }
                Outcome.DecodeError -> {
                    skipped += page.id
                    failedOnItsOwn(page)
                }
                Outcome.TimedOut -> {
                    failedOnItsOwn(page)
                    throw StopRun("the recognition of page ${page.id} timed out")
                }
                Outcome.RecognizerError -> {
                    skipped += page.id
                    // One an older version could not read either says nothing about the recognizer.
                    if (page.ocrStatus == OcrStatus.FAILED) failedOnItsOwn(page) else unconfirmed += page
                    if (unconfirmed.size == MAX_FAILURES_IN_A_ROW) {
                        unconfirmed.forEach { if (it.ocrStatus == OcrStatus.PENDING) giveBackAttempt(it) else failedOnItsOwn(it) }
                        throw StopRun("the recognizer failed on $MAX_FAILURES_IN_A_ROW pages in a row")
                    }
                }
            }
            extract(::write)
        }
        unconfirmed.forEach { failedOnItsOwn(it) }
    }

    /** Stops the run when the model is not on the phone, and says what is missing. */
    private suspend fun checkModel() {
        _state.value = ensureModel()
        if (_state.value != ReadingState.READING) throw StopRun("the text recognition model is not on the phone yet")
    }

    /** [page]'s error was its own: once it has used every attempt it is given up; before that it is left for a later run. */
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
        class Recognized(val page: PageWords) : Outcome

        /** `'failed'` without another attempt: the image is missing or cannot be decoded, or every attempt is used. */
        data object Failed : Outcome
        data object ModelMissing : Outcome
        data object DecodeError : Outcome
        data object TimedOut : Outcome
        data object RecognizerError : Outcome
    }

    private suspend fun read(page: PageToRead): Outcome {
        // The last attempt reads the image as it is: enlarging it may be what ended the app in the ones before.
        if (page.ocrAttempts < MAX_ATTEMPTS - 1) {
            try {
                // An error can be the recognizer's own word for too little memory.
                read(page, enlarge = true).let { if (it != Outcome.RecognizerError) return it }
            } catch (e: OutOfMemoryError) {
                Log.w(TAG, "Not enough memory to enlarge page ${page.id}; it is read as it is", e)
            }
        }
        return read(page, enlarge = false)
    }

    /** With [enlarge], too little memory is thrown; otherwise it is an [Outcome] like every other error. */
    private suspend fun read(page: PageToRead, enlarge: Boolean): Outcome = try {
        readWords(files.pageFile(page.receiptUuid, page.fileName), enlarge, maxPixels) { bitmap, rotationDegrees ->
            // A page can take several recognitions; an export or import waits only for the one that runs.
            if (isArchiveJobActive()) throw StopRun("an export or import runs")
            try {
                recognize(bitmap, rotationDegrees)
            } catch (e: Throwable) {
                val isKnown = e is CancellationException || e is RecognitionModelMissingException || e is RecognitionTimeoutException
                throw if (isKnown || enlarge && e is OutOfMemoryError) e else RecognizerException(e)
            }
        }?.let { Outcome.Recognized(it) } ?: Outcome.Failed
    } catch (e: CancellationException) {
        throw e
    } catch (e: StopRun) {
        throw e
    } catch (e: RecognitionModelMissingException) {
        Outcome.ModelMissing
    } catch (e: RecognitionTimeoutException) {
        Outcome.TimedOut
    } catch (e: RecognizerException) {
        Log.w(TAG, "Could not read page ${page.id}", e)
        Outcome.RecognizerError
    } catch (e: Throwable) {
        if (enlarge && e is OutOfMemoryError) throw e
        // For example a header that cannot be read now, or too little memory for a very large image.
        Log.w(TAG, "Could not decode page ${page.id}", e)
        Outcome.DecodeError
    }

    /** The recognizer failed, not the decoding of the page. */
    private class RecognizerException(cause: Throwable) : Exception(cause)

    /** Ends a run early; the pages left stay `'pending'` for a later run. */
    private class StopRun(message: String) : Exception(message)

    companion object {
        private const val TAG = "PageRecognition"

        /**
         * The version of the reading: how an image is prepared, the recognizer and how its words become rows. Raise it with
         * every change that can change a page's text: every page is then read again from its image. A change of the rules
         * raises only [com.receiptvault.app.data.extraction.ReceiptRules.VERSION].
         */
        const val READING_VERSION = 1

        /** Reading a page starts at most this often; then it is `'failed'`. */
        const val MAX_ATTEMPTS = 3

        /** After this many pages in a row the recognizer is at fault, not the pages: two in a row can be bad. */
        private const val MAX_FAILURES_IN_A_ROW = 3

        /** A page is decoded and enlarged to at most this large (12 megapixels, about 48 MB in memory). */
        const val MAX_PIXELS = 12_000_000L

        /** How long a run waits for a recognition that timed out earlier in this process to finish. */
        const val IDLE_WAIT_MS = 60_000L

        /**
         * How long an export or import waits for the page being read ([awaitNoPageInFlight]): longer than the one
         * recognition that may still run then (it times out after 60 seconds). After that the job fails before it writes
         * anything.
         */
        const val ARCHIVE_JOB_WAIT_MS = 90_000L
    }
}

/** Text recognition cannot run because its model is not on the phone (yet). */
class RecognitionModelMissingException(cause: Throwable? = null) : Exception("The text recognition model is missing", cause)
