package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.TaskCompletionSource
import com.receiptvault.app.data.archive.ArchiveJobState
import com.receiptvault.app.data.archive.ArchiveJobs
import com.receiptvault.app.data.archive.ArchiveRefusedException
import com.receiptvault.app.data.archive.CancelSignal
import com.receiptvault.app.data.archive.ExportResult
import com.receiptvault.app.data.archive.RestoreRefusal
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.allPages
import com.receiptvault.app.testutil.allReceipts
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.withExif
import java.io.ByteArrayOutputStream
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Background text recognition against a real (in-memory) database and real page files, with a fake recognizer. Each
 * page's image has its own width, so the fake knows which page it was given.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class PageRecognitionTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val start = Instant.parse("2026-10-01T09:00:00Z")
    private val clock = MutableClock(start, ZoneId.of("Europe/Paris"))
    private val vault = ArchiveTestVault(context, clock)

    private val ready = AtomicBoolean(true)
    private val archiveJob = AtomicBoolean(false)
    private val modelPresent = AtomicBoolean(true)
    private val modelChecks = AtomicInteger()

    /** Stands in for [AppPreferences.recognitionStuck]. */
    private val stuckFlag = AtomicBoolean(false)

    /** The widths of the decoded pages given to the recognizer, in order, and their rotations. */
    private val recognized: MutableList<Int> = Collections.synchronizedList(mutableListOf())

    /** The sizes in which they were given to it. */
    private val sizes: MutableList<Pair<Int, Int>> = Collections.synchronizedList(mutableListOf())
    private val rotations: MutableList<Int> = Collections.synchronizedList(mutableListOf())

    /** What the recognizer does with the page of a width; by default it finds one word, "W<width>". */
    private val behaviour = mutableMapOf<Int, suspend () -> List<LineReconstruction.Word>>()

    /** How many recognitions run right now. */
    private val recognizing = AtomicInteger()

    /** The colour of each decoded page's left edge, in order (to see whether it was mirrored). */
    private val leftEdges: MutableList<Int> = Collections.synchronizedList(mutableListOf())

    /** While set and not complete, the recognizer's last task still runs (one that timed out keeps running). */
    @Volatile
    private var recognizerBusy: CompletableDeferred<Unit>? = null

    @After
    fun tearDown() {
        vault.close()
    }

    private fun recognition(
        dao: ReceiptDao = vault.database.receiptDao(),
        maxPixels: Long = PageRecognition.MAX_PIXELS,
        rebuildRows: (List<LineReconstruction.Word>, Int, Int) -> LineReconstruction.PageRows = LineReconstruction::rebuild,
        awaitRecognizerIdle: suspend () -> Unit = { recognizerBusy?.await() },
        idleWaitMs: Long = PageRecognition.IDLE_WAIT_MS,
    ) = PageRecognition(
        dao = dao,
        files = vault.files,
        isDatabaseReady = ready::get,
        isArchiveJobActive = archiveJob::get,
        ensureModel = {
            modelChecks.incrementAndGet()
            if (modelPresent.get()) ReadingState.READING else ReadingState.NEEDS_INTERNET
        },
        recognize = { bitmap, rotation ->
            // Pages are enlarged before they are read, except on their last attempt.
            val width = if (bitmap.width in 41..44) bitmap.width else bitmap.width / 2
            recognized += width
            sizes += bitmap.width to bitmap.height
            rotations += rotation
            leftEdges += bitmap.getPixel(0, bitmap.height / 2)
            recognizing.incrementAndGet()
            try {
                behaviour[width]?.invoke() ?: listOf(word("W$width"))
            } finally {
                recognizing.decrementAndGet()
            }
        },
        awaitRecognizerIdle = awaitRecognizerIdle,
        takeSkipFlag = { stuckFlag.getAndSet(false) },
        maxPixels = maxPixels,
        idleWaitMs = idleWaitMs,
        rebuildRows = rebuildRows,
    )

    private fun run(recognition: PageRecognition = recognition()) = runBlocking {
        withTimeout(30_000) { recognition.readPendingPages() }
    }

    private fun word(text: String, left: Float = 2f, top: Float = 2f, confidence: Float = 0f) =
        LineReconstruction.Word(text, floatArrayOf(left, top, left + 20f, top, left + 20f, top + 6f, left, top + 6f), confidence)

    private fun later(minutes: Long) {
        clock.now = start.plus(Duration.ofMinutes(minutes))
    }

    /** The page whose image is [width] pixels wide. */
    private fun page(width: Int): ReceiptPageEntity = vault.database.allPages().single { pageWidth(it) == width }

    private fun pageWidth(page: ReceiptPageEntity): Int {
        val uuid = vault.database.allReceipts().single { it.id == page.receiptId }.uuid
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(vault.files.pageFile(uuid, page.fileName).path, options)
        return options.outWidth
    }

    private fun setAttempts(width: Int, attempts: Int) {
        vault.database.openHelper.writableDatabase.execSQL(
            "UPDATE receipt_pages SET ocr_attempts = ? WHERE id = ?",
            arrayOf<Any>(attempts, page(width).id),
        )
    }

    private fun assertPage(width: Int, status: String, text: String?, attempts: Int) {
        val page = page(width)
        assertEquals("status of page $width", status, page.ocrStatus)
        assertEquals("text of page $width", text, page.ocrText)
        assertEquals("attempts of page $width", attempts, page.ocrAttempts)
        if (status != OcrStatus.PENDING) assertEquals("version of page $width", PageRecognition.READING_VERSION, page.ocrVersion)
    }

    // --- Reading ---

    @Test
    fun everyPendingPage_isRead_newestReceiptFirst_trashIncluded_andNothingElseChanges() {
        val older = vault.scan(jpegBytes(width = 41), jpegBytes(width = 42))
        later(1)
        val trashed = vault.scan(jpegBytes(width = 43))
        vault.moveToTrash(trashed)
        later(2)
        vault.import(jpegBytes(width = 44))
        val receiptsBefore = vault.database.allReceipts()
        val bytesBefore = listOf(older, trashed).flatMap { vault.pageFiles(it) }.map { it.readBytes() }
        behaviour[44] = { listOf(word("Milk"), word("2.50", left = 30f)) }

        run()

        assertEquals("Newest receipt first, its pages in order", listOf(44, 43, 41, 42), recognized)
        assertPage(41, OcrStatus.DONE, "W41", attempts = 0)
        assertPage(42, OcrStatus.DONE, "W42", attempts = 0)
        assertPage(43, OcrStatus.DONE, "W43", attempts = 0)
        assertPage(
            44,
            OcrStatus.DONE,
            LineReconstruction.rebuild(listOf(word("Milk"), word("2.50", left = 30f)), 44, 60).text,
            attempts = 0,
        )
        // Receipt rows, page order and image files are untouched.
        assertEquals(receiptsBefore, vault.database.allReceipts())
        assertEquals(listOf(0, 1), vault.database.pagesOfReceipt(vault.row(older).id).map { it.pageIndex })
        val bytesAfter = listOf(older, trashed).flatMap { vault.pageFiles(it) }.map { it.readBytes() }
        bytesBefore.zip(bytesAfter).forEach { (before, after) -> assertArrayEquals(before, after) }
        // A second run finds nothing left.
        recognized.clear()
        run()
        assertTrue(recognized.isEmpty())
    }

    @Test
    fun pageWithoutText_isDoneWithEmptyText() {
        vault.scan(jpegBytes(width = 41))
        behaviour[41] = { emptyList() }

        run()

        assertPage(41, OcrStatus.DONE, "", attempts = 0)
    }

    @Test
    fun missingImage_isFailedAtOnce_andOneWhoseHeaderCannotBeRead_usesItsAttempts() {
        val uuid = vault.scan(jpegBytes(width = 41), jpegBytes(width = 42))
        val (first, second) = vault.database.pagesOfReceipt(vault.row(uuid).id)
        vault.files.pageFile(uuid, first.fileName).delete()
        vault.files.pageFile(uuid, second.fileName).writeBytes(byteArrayOf(1, 2, 3))
        fun now(page: ReceiptPageEntity) = vault.database.allPages().single { it.id == page.id }

        run()

        assertTrue(recognized.isEmpty())
        assertEquals(OcrStatus.FAILED, now(first).ocrStatus)
        assertNull(now(first).ocrText)
        assertEquals(0, now(first).ocrAttempts)
        // The header may be unreadable only for now: the page is read again, up to its third attempt.
        assertEquals(OcrStatus.PENDING, now(second).ocrStatus)
        assertEquals(1, now(second).ocrAttempts)
        run()
        assertEquals(OcrStatus.PENDING, now(second).ocrStatus)
        run()
        assertEquals(OcrStatus.FAILED, now(second).ocrStatus)
        assertNull(now(second).ocrText)
        assertEquals(0, now(second).ocrAttempts)
        assertTrue(recognized.isEmpty())
        // Nothing is written to the files: the broken one stays as it was, the missing one stays missing.
        assertFalse(vault.files.pageFile(uuid, first.fileName).exists())
        assertArrayEquals(byteArrayOf(1, 2, 3), vault.files.pageFile(uuid, second.fileName).readBytes())
    }

    @Test
    fun pageDeletedWhileRead_isNotWrittenBack_andTheRunGoesOn() {
        val deleted = vault.scan(jpegBytes(width = 41))
        later(1)
        vault.scan(jpegBytes(width = 42))
        behaviour[42] = {
            vault.deletePermanently(vault.database.allReceipts().single { it.uuid != deleted }.uuid)
            listOf(word("Gone"))
        }

        run()

        assertEquals(listOf(42, 41), recognized)
        assertEquals(1, vault.database.allReceipts().size)
        assertEquals(1, vault.database.allPages().size)
        assertPage(41, OcrStatus.DONE, "W41", attempts = 0)
    }

    @Test
    fun pageSavedDuringARun_isReadInTheSameRun() {
        vault.scan(jpegBytes(width = 41))
        behaviour[41] = {
            later(1)
            vault.scan(jpegBytes(width = 42))
            listOf(word("W41"))
        }

        run()

        assertEquals(listOf(41, 42), recognized)
        assertPage(42, OcrStatus.DONE, "W42", attempts = 0)
    }

    // --- Crash marker ---

    @Test
    fun theAttempt_isCommittedBeforeThePageIsDecoded() {
        vault.scan(jpegBytes(width = 41))
        var seen: ReceiptPageEntity? = null
        behaviour[41] = {
            seen = vault.database.allPages().single()
            listOf(word("W41"))
        }

        run()

        assertEquals(OcrStatus.PENDING, seen!!.ocrStatus)
        assertEquals(1, seen!!.ocrAttempts)
    }

    @Test
    fun pageLeftPendingByCrashes_isReadAgainUpToThreeAttempts_thenFailedWithoutDecoding() {
        vault.scan(jpegBytes(width = 41))
        vault.scan(jpegBytes(width = 42))
        // The app died twice while reading page 41 and three times while reading page 42.
        setAttempts(41, 2)
        setAttempts(42, 3)

        run()

        assertEquals(listOf(41), recognized)
        assertPage(41, OcrStatus.DONE, "W41", attempts = 0)
        assertPage(42, OcrStatus.FAILED, null, attempts = 0)
    }

    // --- Model ---

    @Test
    fun missingModel_leavesEveryPagePending_withoutUsingAnAttempt() {
        vault.scan(jpegBytes(width = 41), jpegBytes(width = 42))
        modelPresent.set(false)

        run()

        assertTrue(recognized.isEmpty())
        assertEquals(1, modelChecks.get())
        assertPage(41, OcrStatus.PENDING, null, attempts = 0)
        assertPage(42, OcrStatus.PENDING, null, attempts = 0)
    }

    @Test
    fun neighbouringPagesThatCannotBeDecoded_neverStopTheRun_andFailAfterTheirAttempts() {
        vault.scan(jpegBytes(width = 41))
        later(1)
        val broken = vault.scan(jpegBytes(width = 42), jpegBytes(width = 43))
        val brokenPages = vault.database.pagesOfReceipt(vault.row(broken).id)
        brokenPages.forEach { vault.files.pageFile(broken, it.fileName).writeBytes(byteArrayOf(1, 2, 3)) }
        fun now(page: ReceiptPageEntity) = vault.database.allPages().single { it.id == page.id }

        run()

        // The two broken pages come first and fail one after the other; the run goes on to the older receipt.
        assertEquals(listOf(41), recognized)
        assertPage(41, OcrStatus.DONE, "W41", attempts = 0)
        brokenPages.forEach {
            assertEquals(OcrStatus.PENDING, now(it).ocrStatus)
            assertEquals(1, now(it).ocrAttempts)
        }
        run()
        run()
        brokenPages.forEach {
            assertEquals(OcrStatus.FAILED, now(it).ocrStatus)
            assertNull(now(it).ocrText)
            assertEquals(0, now(it).ocrAttempts)
        }
        assertEquals(listOf(41), recognized)
    }

    @Test
    fun theModel_isCheckedOnlyWhenThereIsAPageToRead() {
        run()
        assertEquals(0, modelChecks.get())

        vault.scan(jpegBytes(width = 41))
        run()
        assertEquals(1, modelChecks.get())
        run()
        assertEquals("Nothing left to read", 1, modelChecks.get())
    }

    @Test
    fun modelMissingWhileReading_givesTheAttemptBack_requestsTheModel_andStops() {
        vault.scan(jpegBytes(width = 41), jpegBytes(width = 42))
        behaviour[41] = { throw RecognitionModelMissingException() }

        run()

        assertEquals(listOf(41), recognized)
        assertEquals("Checked at the start and requested again", 2, modelChecks.get())
        assertPage(41, OcrStatus.PENDING, null, attempts = 0)
        assertPage(42, OcrStatus.PENDING, null, attempts = 0)
    }

    // --- Background start, database state, export and import ---

    @Test
    fun databaseNotReady_isNeverTouched() {
        vault.scan(jpegBytes(width = 41))
        val calls = AtomicInteger()
        val counting = object : DelegatingReceiptDao(vault.database.receiptDao()) {
            override suspend fun nextPageToRead(skipped: List<Long>): PageToRead? {
                calls.incrementAndGet()
                return real.nextPageToRead(skipped)
            }

            override suspend fun addOcrAttempts(pageId: Long, delta: Int): Int {
                calls.incrementAndGet()
                return real.addOcrAttempts(pageId, delta)
            }

            override suspend fun finishOcr(pageId: Long, status: String, text: String?, confidences: String?): Int {
                calls.incrementAndGet()
                return real.finishOcr(pageId, status, text, confidences)
            }
        }
        ready.set(false)

        run(recognition(dao = counting))

        assertEquals(0, calls.get())
        assertEquals(0, modelChecks.get())
        assertTrue(recognized.isEmpty())
        assertPage(41, OcrStatus.PENDING, null, attempts = 0)
    }

    @Test
    fun databaseNoLongerReadyDuringARun_nothingMoreIsWritten() {
        vault.scan(jpegBytes(width = 41))
        later(1)
        vault.scan(jpegBytes(width = 42))
        behaviour[42] = {
            ready.set(false)
            listOf(word("W42"))
        }

        run()

        assertEquals(listOf(42), recognized)
        assertPage(42, OcrStatus.PENDING, null, attempts = 1)
        assertPage(41, OcrStatus.PENDING, null, attempts = 0)
    }

    @Test
    fun noPageIsDecodedWhileAnExportOrImportRuns_andReadingResumesAfter() {
        vault.scan(jpegBytes(width = 41))
        later(1)
        vault.scan(jpegBytes(width = 42))

        // A job that runs when a run starts: nothing is read.
        archiveJob.set(true)
        run()
        assertTrue(recognized.isEmpty())
        assertPage(41, OcrStatus.PENDING, null, attempts = 0)
        assertPage(42, OcrStatus.PENDING, null, attempts = 0)
        archiveJob.set(false)

        // An export that starts while page 42 is read, over an earlier backup: it opens the document only once that page
        // is finished, and from then on until it ends no page is read.
        val backup = vault.document("backup.zip", byteArrayOf(7, 7, 7))
        val reading = CompletableDeferred<Unit>()
        val finishPage = CompletableDeferred<Unit>()
        behaviour[42] = {
            reading.complete(Unit)
            finishPage.await()
            listOf(word("W42"))
        }
        val recognizingAtOpen = AtomicInteger(-1)
        vault.docs.wrapOutput = { out ->
            recognizingAtOpen.set(recognizing.get())
            out
        }
        val recognition = recognition()
        runBlocking {
            val reader = async(Dispatchers.Default) { recognition.readPendingPages() }
            withTimeout(30_000) { reading.await() }
            // ArchiveJobs leaves Idle before the export starts.
            archiveJob.set(true)
            val export = async(Dispatchers.Default) {
                vault.exporter(awaitRecognitionIdle = recognition::awaitNoPageInFlight).export(backup, CancelSignal()) {}
            }
            delay(500)
            assertEquals("Not opened while page 42 is read", 0, vault.docs.outputOpens)
            assertArrayEquals(byteArrayOf(7, 7, 7), vault.docs.file(backup).readBytes())

            finishPage.complete(Unit)
            assertTrue(withTimeout(30_000) { export.await() } is ExportResult.Saved)
            withTimeout(30_000) { reader.await() }
        }
        assertEquals(1, vault.docs.outputOpens)
        assertEquals("No recognition runs when the export writes", 0, recognizingAtOpen.get())
        assertEquals(listOf(42), recognized)
        assertPage(42, OcrStatus.DONE, "W42", attempts = 0)
        assertPage(41, OcrStatus.PENDING, null, attempts = 0)

        archiveJob.set(false)
        run()
        assertEquals(listOf(42, 41), recognized)
        assertPage(41, OcrStatus.DONE, "W41", attempts = 0)
    }

    @Test
    fun anExport_waitsForARecognitionThatTimedOutAndStillRuns() {
        vault.scan(jpegBytes(width = 41))
        val backup = vault.document("backup.zip", byteArrayOf(7, 7, 7))
        val stillRunning = CompletableDeferred<Unit>()
        behaviour[41] = {
            recognizerBusy = stillRunning
            archiveJob.set(true)
            throw RecognitionTimeoutException()
        }
        val recognition = recognition()
        run(recognition)
        assertEquals(listOf(41), recognized)

        runBlocking {
            val export = async(Dispatchers.Default) {
                vault.exporter(awaitRecognitionIdle = recognition::awaitNoPageInFlight).export(backup, CancelSignal()) {}
            }
            delay(500)
            assertEquals("Not opened while the timed-out task runs", 0, vault.docs.outputOpens)

            stillRunning.complete(Unit)
            assertTrue(withTimeout(30_000) { export.await() } is ExportResult.Saved)
        }
    }

    @Test
    fun aRecognitionThatNeverEnds_failsTheExportAndTheImport_beforeAnythingIsWritten() {
        vault.scan(jpegBytes(width = 41))
        vault.export("full.zip")
        val full = vault.docs.uri("full.zip")
        val backup = vault.document("backup.zip", byteArrayOf(7, 7, 7))
        recognizerBusy = CompletableDeferred()
        val wait = recognition()::awaitNoPageInFlight
        val opensBefore = vault.docs.outputOpens

        val result = runBlocking {
            withTimeout(30_000) { vault.exporter(wait, recognitionWaitMs = 300).export(backup, CancelSignal()) {} }
        }

        assertTrue(result is ExportResult.Failed)
        result as ExportResult.Failed
        assertEquals(ExportResult.CODE_RECOGNITION_STUCK, result.code)
        assertFalse(result.cancelled)
        assertTrue(result.fileUntouched)
        assertEquals(opensBefore, vault.docs.outputOpens)
        assertArrayEquals(byteArrayOf(7, 7, 7), vault.docs.file(backup).readBytes())

        // Cancel while waiting ends the export at once, the earlier backup untouched.
        val cancel = CancelSignal().apply { cancel() }
        val cancelled = runBlocking { withTimeout(30_000) { vault.exporter(wait).export(backup, cancel) {} } }
        assertTrue(cancelled is ExportResult.Failed && cancelled.cancelled)
        assertArrayEquals(byteArrayOf(7, 7, 7), vault.docs.file(backup).readBytes())

        // An import is refused before it writes anything.
        vault.wipe()
        val refused = runCatching {
            runBlocking {
                withTimeout(30_000) {
                    vault.restorer(awaitRecognitionIdle = wait, recognitionWaitMs = 300).restore(full, CancelSignal()) {}
                }
            }
        }.exceptionOrNull()
        assertEquals(RestoreRefusal.RECOGNITION_STUCK, (refused as ArchiveRefusedException).reason)
        assertTrue(vault.database.allReceipts().isEmpty())
        assertTrue(vault.fileListing().isEmpty())
    }

    @Test
    fun anImport_writesNothingWhileAPageIsRead() {
        vault.scan(jpegBytes(width = 41))
        vault.export("full.zip")
        val full = vault.docs.uri("full.zip")
        vault.wipe()
        vault.scan(jpegBytes(width = 42))
        val reading = CompletableDeferred<Unit>()
        val finishPage = CompletableDeferred<Unit>()
        behaviour[42] = {
            reading.complete(Unit)
            finishPage.await()
            listOf(word("W42"))
        }
        val recognition = recognition()
        val filesBefore = vault.fileListing()
        runBlocking {
            val reader = async(Dispatchers.Default) { recognition.readPendingPages() }
            withTimeout(30_000) { reading.await() }
            archiveJob.set(true)
            val import = async(Dispatchers.Default) {
                vault.restorer(awaitRecognitionIdle = recognition::awaitNoPageInFlight).restore(full, CancelSignal()) {}
            }
            delay(500)
            assertEquals("Nothing staged or added while page 42 is read", filesBefore, vault.fileListing())
            assertEquals(1, vault.database.allReceipts().size)

            finishPage.complete(Unit)
            assertEquals(1, withTimeout(30_000) { import.await() }.added)
            withTimeout(30_000) { reader.await() }
        }
        assertEquals(listOf(42), recognized)
        assertEquals(2, vault.database.allReceipts().size)
    }

    // --- Errors ---

    @Test
    fun rowsThatCannotBeRebuilt_areThePagesOwnError_andAreRebuiltOutsideTheLock() {
        vault.scan(jpegBytes(width = 41))
        later(1)
        vault.scan(jpegBytes(width = 42), jpegBytes(width = 43))
        behaviour[42] = { listOf(word("broken")) }
        behaviour[43] = { listOf(word("too large")) }
        lateinit var recognition: PageRecognition
        val lockFreeWhileRebuilding = Collections.synchronizedList(mutableListOf<Boolean>())
        recognition = recognition(rebuildRows = { words, width, height ->
            // An export or import does not wait for the rows to be rebuilt.
            lockFreeWhileRebuilding += runBlocking { withTimeoutOrNull(5_000) { recognition.awaitNoPageInFlight() } } != null
            if (words.single().text == "broken") throw IllegalStateException("cannot rebuild")
            if (words.single().text == "too large") throw OutOfMemoryError("cannot rebuild")
            LineReconstruction.rebuild(words, width, height)
        })

        run(recognition)

        // Two neighbouring pages failing in a row is not the recognizer's fault: the run goes on.
        assertEquals(listOf(42, 43, 41), recognized)
        assertTrue(lockFreeWhileRebuilding.all { it })
        assertPage(41, OcrStatus.DONE, "W41", attempts = 0)
        assertPage(42, OcrStatus.PENDING, null, attempts = 1)
        assertPage(43, OcrStatus.PENDING, null, attempts = 1)
        run(recognition)
        run(recognition)
        assertPage(42, OcrStatus.FAILED, null, attempts = 0)
        assertPage(43, OcrStatus.FAILED, null, attempts = 0)
    }

    @Test
    fun aPageThatFailsOnItsOwn_staysPendingForALaterRun_untilItsThirdAttempt() {
        vault.scan(jpegBytes(width = 41))
        later(1)
        vault.scan(jpegBytes(width = 42))
        later(2)
        vault.scan(jpegBytes(width = 43))
        behaviour[42] = { throw IllegalStateException("cannot be read") }

        run()

        // The next page was read, so the error was page 42's own; it keeps its attempt. It was read enlarged and as it is.
        assertEquals(listOf(43, 42, 42, 41), recognized)
        assertPage(42, OcrStatus.PENDING, null, attempts = 1)
        assertPage(41, OcrStatus.DONE, "W41", attempts = 0)

        run()
        assertPage(42, OcrStatus.PENDING, null, attempts = 2)
        run()
        assertPage(42, OcrStatus.FAILED, null, attempts = 0)
        recognized.clear()
        run()
        assertTrue(recognized.isEmpty())
    }

    @Test
    fun threePagesFailingInARow_areTheRecognizersFault_allGetTheirAttemptBack_andTheRunStops() {
        for (width in 41..44) {
            later(width.toLong())
            vault.scan(jpegBytes(width = width))
            if (width > 41) behaviour[width] = { throw IllegalStateException("recognizer broken") }
        }

        repeat(5) { run() }

        assertEquals(List(5) { listOf(44, 44, 43, 43, 42, 42) }.flatten(), recognized)
        for (width in 41..44) assertPage(width, OcrStatus.PENDING, null, attempts = 0)
    }

    @Test
    fun twoNewPagesThatAlwaysFail_areGivenUp_andTheOneBehindThemIsRead() {
        for (width in 41..43) {
            later(width.toLong())
            vault.scan(jpegBytes(width = width))
            if (width > 41) behaviour[width] = { throw IllegalStateException("cannot be read") }
        }

        run()
        assertPage(41, OcrStatus.DONE, "W41", attempts = 0)
        repeat(2) { run() }

        for (width in listOf(42, 43)) assertPage(width, OcrStatus.FAILED, null, attempts = 0)
    }

    /** An app process whose recognizer never finishes the pages of the [hanging] widths. */
    private fun startApp(vararg hanging: Int): PageRecognition {
        val tasks = OneTaskAtATime(timeoutMs = 200)
        for (width in listOf(41, 42)) {
            val task = TaskCompletionSource<List<LineReconstruction.Word>>()
            if (width !in hanging) task.setResult(listOf(word("W$width")))
            behaviour[width] = { tasks.run { task.task } }
        }
        return recognition(awaitRecognizerIdle = tasks::awaitIdle, idleWaitMs = 200)
    }

    private fun exportWith(recognition: PageRecognition): ExportResult {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val jobs = ArchiveJobs(
            scope,
            vault.exporter(recognition::awaitNoPageInFlight, recognitionWaitMs = 300),
            vault.restorer(),
            onRecognitionStuck = { stuckFlag.set(true) },
        )
        assertTrue(jobs.startExport(vault.document("backup.zip", byteArrayOf(7, 7, 7))))
        val finished = runBlocking { withTimeout(30_000) { jobs.state.first { it is ArchiveJobState.ExportFinished } } }
        scope.cancel()
        return (finished as ArchiveJobState.ExportFinished).result
    }

    private fun assertExportWorksAfterOneRestart(vararg hanging: Int) {
        val stuck = startApp(*hanging)
        // The second run in the same process finds the recognizer still busy and charges no page.
        repeat(2) {
            run(stuck)
            assertPage(42, OcrStatus.PENDING, null, attempts = 1)
            assertPage(41, OcrStatus.PENDING, null, attempts = 0)
        }
        assertEquals(ExportResult.CODE_RECOGNITION_STUCK, (exportWith(stuck) as ExportResult.Failed).code)
        recognized.clear()

        val restarted = startApp(*hanging)
        run(restarted)
        assertTrue(exportWith(restarted) is ExportResult.Saved)
        run(restarted)
        assertTrue("This whole process reads no pages", recognized.isEmpty())
        assertPage(42, OcrStatus.PENDING, null, attempts = 1)
    }

    @Test
    fun onePageThatNeverFinishes_blocksExportsForOneRestartOnly_andFailsAfterItsAttempts() {
        vault.scan(jpegBytes(width = 41))
        later(1)
        vault.scan(jpegBytes(width = 42))

        assertExportWorksAfterOneRestart(42)

        // The processes after that read again: the page uses up its attempts, then the older one is read.
        run(startApp(42))
        assertPage(42, OcrStatus.PENDING, null, attempts = 2)
        run(startApp(42))
        assertPage(42, OcrStatus.FAILED, null, attempts = 0)
        assertPage(41, OcrStatus.PENDING, null, attempts = 0)
        val last = startApp(42)
        run(last)
        assertPage(41, OcrStatus.DONE, "W41", attempts = 0)
        assertTrue(exportWith(last) is ExportResult.Saved)
    }

    @Test
    fun aRecognizerThatNeverFinishesAnyPage_blocksExportsForOneRestartOnly() {
        vault.scan(jpegBytes(width = 41))
        later(1)
        vault.scan(jpegBytes(width = 42))

        assertExportWorksAfterOneRestart(41, 42)
    }

    @Test
    fun aHealthyPageAfterASlowOne_isNeverCharged() {
        vault.scan(jpegBytes(width = 41))
        later(1)
        vault.scan(jpegBytes(width = 42))
        val tasks = OneTaskAtATime(timeoutMs = 200)
        lateinit var slow: TaskCompletionSource<String>
        behaviour[42] = {
            slow = TaskCompletionSource()
            tasks.run { slow.task }
            emptyList()
        }
        behaviour[41] = {
            tasks.run { TaskCompletionSource<String>().apply { setResult("W41") }.task }
            listOf(word("W41"))
        }
        val recognition = recognition(awaitRecognizerIdle = tasks::awaitIdle, idleWaitMs = 10_000)

        for (attempts in 1..3) {
            run(recognition)
            if (attempts < 3) assertPage(42, OcrStatus.PENDING, null, attempts) else assertPage(42, OcrStatus.FAILED, null, attempts = 0)
            assertPage(41, OcrStatus.PENDING, null, attempts = 0)
            if (attempts < 3) slow.setResult("late")
        }
        runBlocking {
            val reader = async(Dispatchers.Default) { recognition.readPendingPages() }
            // Longer than a page may take: the wait for the slow page is not the healthy one's.
            delay(500)
            assertPage(41, OcrStatus.PENDING, null, attempts = 0)
            slow.setResult("late")
            withTimeout(30_000) { reader.await() }
        }
        assertPage(41, OcrStatus.DONE, "W41", attempts = 0)
    }

    @Test
    fun aRunStoppedWhileReading_givesThePageItsAttemptBack() = runBlocking {
        vault.scan(jpegBytes(width = 41))
        val reading = CompletableDeferred<Unit>()
        behaviour[41] = {
            reading.complete(Unit)
            awaitCancellation()
        }
        val recognition = recognition()

        val job = async(Dispatchers.Default) { recognition.readPendingPages() }
        withTimeout(30_000) { reading.await() }
        job.cancelAndJoin()

        assertPage(41, OcrStatus.PENDING, null, attempts = 0)
    }

    // --- Images ---

    @Test
    fun photoOrientation_isPassedOn_andRowsAreRebuiltInTheUprightImage() {
        vault.import(
            withExif(
                jpegBytes(width = 41, height = 60),
                "jpg",
                mapOf(ExifInterface.TAG_ORIENTATION to ExifInterface.ORIENTATION_ROTATE_90.toString()),
            ),
        )
        val words = listOf(word("Total"), word("9.99", left = 40f))
        behaviour[41] = { words }

        run()

        assertEquals(listOf(90), rotations)
        assertPage(41, OcrStatus.DONE, LineReconstruction.rebuild(words, 120, 82).text, attempts = 0)
    }

    @Test
    fun mirroredOrientations_areFlippedBeforeRecognition() {
        // Black on the left, white on the right.
        val halves = Bitmap.createBitmap(40, 60, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            Canvas(this).drawRect(0f, 0f, 20f, 60f, Paint().apply { color = Color.BLACK })
        }
        val jpeg = ByteArrayOutputStream().also { halves.compress(Bitmap.CompressFormat.JPEG, 100, it) }.toByteArray()
        val orientations = listOf(
            ExifInterface.ORIENTATION_NORMAL to 0,
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL to 0,
            ExifInterface.ORIENTATION_FLIP_VERTICAL to 180,
            ExifInterface.ORIENTATION_TRANSPOSE to 270,
            ExifInterface.ORIENTATION_TRANSVERSE to 90,
        )
        orientations.forEachIndexed { minutes, (orientation, _) ->
            later(minutes.toLong())
            vault.import(withExif(jpeg, "jpg", mapOf(ExifInterface.TAG_ORIENTATION to orientation.toString())))
        }

        run()

        // Newest first: the rotation is passed on, and every mirrored page is flipped (white now on its left edge).
        val expected = orientations.reversed()
        assertEquals(expected.map { it.second }, rotations)
        assertEquals(expected.map { it.first != ExifInterface.ORIENTATION_NORMAL }, leftEdges.map { Color.red(it) > 128 })
        assertTrue(vault.database.allPages().all { it.ocrStatus == OcrStatus.DONE })
    }

    @Test
    fun everyImage_isReadAtTwiceItsSize_withinTheLargestSize() {
        vault.scan(jpegBytes(width = 80, height = 60))

        run()
        assertEquals(listOf(160 to 120), sizes)
        sizes.clear()

        // 4,800 pixels, enlarged to 9,600 at most.
        vault.scan(jpegBytes(width = 80, height = 60))
        run(recognition(maxPixels = 9_600))
        assertEquals(listOf(113 to 85), sizes)
        sizes.clear()

        // With at most 1,000 it is decoded at a quarter of its size each way (20 × 15), and that enlarged.
        vault.scan(jpegBytes(width = 80, height = 60))
        run(recognition(maxPixels = 1_000))
        assertEquals(listOf(37 to 27), sizes)
        assertTrue(vault.database.allPages().all { it.ocrStatus == OcrStatus.DONE })
    }

    @Test
    fun anEnlargedImageTooLargeForTheMemory_isReadAsItIs_inTheSameAttempt() {
        vault.scan(jpegBytes(width = 41))
        behaviour[41] = {
            if (sizes.size == 1) throw OutOfMemoryError("enlarged")
            listOf(word("W41"))
        }

        run()

        assertEquals(listOf(82, 41), sizes.map { it.first })
        assertPage(41, OcrStatus.DONE, "W41", attempts = 0)
    }

    @Test
    fun enlargedPagesTheRecognizerFailsOn_areReadAsTheyAre_inTheSameAttempt() {
        listOf(41, 42, 43).forEach { width ->
            vault.scan(jpegBytes(width = width))
            later(1)
            behaviour[width] = {
                // Its own error for too little memory.
                if (sizes.last().first > 43) throw IllegalStateException("enlarged")
                listOf(word("W$width"))
            }
        }

        run()

        assertEquals(listOf(86, 43, 84, 42, 82, 41), sizes.map { it.first })
        for (width in 41..43) assertPage(width, OcrStatus.DONE, "W$width", attempts = 0)
    }

    @Test
    fun theLastAttempt_readsTheImageAsItIs() {
        vault.scan(jpegBytes(width = 41))
        // Enlarging it ended the app twice.
        setAttempts(41, 2)

        run()

        assertEquals(listOf(41), sizes.map { it.first })
        assertPage(41, OcrStatus.DONE, "W41", attempts = 0)
    }

    // --- Long pages ([readWords]; a page of 41 × 123 is read in three pieces) ---

    @Test
    fun aLongPage_isReadInPieces_andItsRowsAreRebuiltInOrder() {
        vault.scan(jpegBytes(width = 41, height = 123))
        // Near the top of each piece and, seen again on the next one, near the bottom.
        behaviour[41] = {
            listOf(word("P${recognized.size}", left = 2f, top = 40f, confidence = 0.9f), word("2.50", left = 60f, top = 40f, confidence = 0.7f))
        }

        run()

        assertEquals(listOf(82 to 124, 82 to 124, 82 to 124), sizes)
        val page = page(41)
        assertEquals("P1\t2.50\nP2\t2.50\nP3\t2.50", page.ocrText!!.replace(" 2.50", "\t2.50"))
        assertEquals(3, page.ocrConfidences!!.split(' ').size)
    }

    @Test
    fun oneFailingPiece_failsTheWholePage() {
        val failures = listOf(
            RecognitionTimeoutException() to 1,
            RecognitionModelMissingException() to 0,
            IllegalStateException("cannot be read") to 1,
        )
        for ((failure, attempts) in failures) {
            vault.wipe()
            recognized.clear()
            vault.scan(jpegBytes(width = 41, height = 123))
            behaviour[41] = {
                // Enlarged or not, the first piece can be read and the second cannot.
                if (recognized.size % 2 == 0) throw failure
                listOf(word("P1"))
            }
            run()
            assertPage(41, OcrStatus.PENDING, null, attempts)
        }
        // The last one was tried again as it is.
        assertEquals(4, recognized.size)
    }

    @Test
    fun aPieceTooLargeForTheMemory_startsThePageAgain_asItIs() {
        vault.scan(jpegBytes(width = 41, height = 123))
        behaviour[41] = {
            if (sizes.size == 2) throw OutOfMemoryError("enlarged")
            emptyList()
        }

        run()

        assertEquals(listOf(82, 82, 41, 41, 41), sizes.map { it.first })
        assertPage(41, OcrStatus.DONE, "", attempts = 0)
    }

    @Test
    fun aPageThatNeedsAnotherRecognition_waitsForAnExportThatStartedMeanwhile() {
        // A long page after its first piece, and one the recognizer fails on once enlarged.
        for ((height, fails) in listOf(123 to false, 60 to true)) {
            vault.wipe()
            recognized.clear()
            vault.scan(jpegBytes(width = 41, height = height))
            behaviour[41] = {
                archiveJob.set(true)
                if (fails) throw IllegalStateException("enlarged")
                listOf(word("W41"))
            }
            run()
            assertEquals(listOf(41), recognized)
            assertPage(41, OcrStatus.PENDING, null, attempts = 0)

            archiveJob.set(false)
            behaviour.clear()
            run()
            assertEquals(OcrStatus.DONE, page(41).ocrStatus)
        }
    }

    // --- Pages an older version of the reading read ---

    /** The page as the version before this one left it: read, with "Old <width>", or failed, without text. */
    private fun leftByAnOlderVersion(width: Int, status: String, text: String?) =
        vault.database.openHelper.writableDatabase.execSQL(
            "UPDATE receipt_pages SET ocr_status = ?, ocr_text = ?, ocr_attempts = 0, ocr_version = ? WHERE id = ?",
            arrayOf<Any?>(status, text, PageRecognition.READING_VERSION - 1, page(width).id),
        )

    private fun readByAnOlderVersion(vararg widths: Int) = widths.forEach { leftByAnOlderVersion(it, OcrStatus.DONE, "Old $it") }

    private fun failedInAnOlderVersion(vararg widths: Int) = widths.forEach { leftByAnOlderVersion(it, OcrStatus.FAILED, null) }

    /** The page still has its old text and waits to be read again. */
    private fun assertStillOld(width: Int, attempts: Int) = assertStill(width, OcrStatus.DONE, "Old $width", attempts)

    private fun assertStillFailed(width: Int, attempts: Int) = assertStill(width, OcrStatus.FAILED, null, attempts)

    private fun assertStill(width: Int, status: String, text: String?, attempts: Int) {
        val page = page(width)
        assertEquals(listOf(status, text), listOf(page.ocrStatus, page.ocrText))
        assertEquals(listOf(attempts, PageRecognition.READING_VERSION - 1), listOf(page.ocrAttempts, page.ocrVersion))
    }

    @Test
    fun pagesOfAnOlderVersion_areReadAgainOnce_afterThoseNeverRead_andKeepTheirTextMeanwhile() {
        vault.scan(jpegBytes(width = 41))
        later(1)
        vault.scan(jpegBytes(width = 42), jpegBytes(width = 43))
        later(2)
        vault.moveToTrash(vault.scan(jpegBytes(width = 44)))
        readByAnOlderVersion(42, 43, 44)
        behaviour[42] = {
            // Its attempt counts, and nothing looks unread.
            assertStillOld(42, attempts = 1)
            assertEquals(0, vault.database.receiptDao().countPendingPages())
            listOf(word("W42"))
        }

        run()

        assertEquals("Never read first, then the newest receipt, its pages in order", listOf(41, 44, 42, 43), recognized)
        for (width in 41..44) assertPage(width, OcrStatus.DONE, "W$width", attempts = 0)
        recognized.clear()
        run()
        assertTrue(recognized.isEmpty())
    }

    @Test
    fun aPageOfAnOlderVersion_keepsItsText_whenItsImageIsMissingOrShowsNoText() {
        val uuid = vault.scan(jpegBytes(width = 41), jpegBytes(width = 42))
        readByAnOlderVersion(41, 42)
        val missing = page(41)
        vault.files.pageFile(uuid, missing.fileName).delete()
        behaviour[42] = { emptyList() }

        run()

        val after = vault.database.allPages().single { it.id == missing.id }
        assertEquals(missing.copy(ocrVersion = PageRecognition.READING_VERSION), after)
        assertPage(42, OcrStatus.DONE, "Old 42", attempts = 0)
        recognized.clear()
        run()
        assertTrue(recognized.isEmpty())
    }

    @Test
    fun theConfidences_areStoredWithTheirText_andKeptWithIt() {
        vault.scan(jpegBytes(width = 41), jpegBytes(width = 42), jpegBytes(width = 43), jpegBytes(width = 44))
        fun stored() = (41..44).map { page(it).ocrText to page(it).ocrConfidences }
        for (width in 41..44) behaviour[width] = { listOf(word("Old", confidence = 0.4f), word("shop", top = 30f, confidence = 0.9f)) }
        run()
        assertEquals(List(4) { "Old\nshop" to "40 90" }, stored())

        vault.database.openHelper.writableDatabase.execSQL("UPDATE receipt_pages SET ocr_version = ${PageRecognition.READING_VERSION - 1}")
        setAttempts(44, 3)
        behaviour[41] = { listOf(word("New", confidence = 0.7f)) }
        // Read again by a model that gives none.
        behaviour[42] = { listOf(word("New")) }
        behaviour[43] = { emptyList() }
        run()
        assertEquals(listOf("New" to "70", "New" to null, "Old\nshop" to "40 90", "Old\nshop" to "40 90"), stored())
    }

    @Test
    fun aPageOfAnOlderVersion_keepsItsText_afterItsLastAttempt_whateverFails() {
        vault.scan(jpegBytes(width = 41), jpegBytes(width = 42))
        val broken = vault.scan(jpegBytes(width = 43))
        readByAnOlderVersion(41, 42, 43)
        val undecodable = page(43)
        vault.files.pageFile(broken, undecodable.fileName).writeBytes(byteArrayOf(1, 2, 3))
        fun now() = vault.database.allPages().single { it.id == undecodable.id }
        behaviour[41] = { throw IllegalStateException("cannot be read") }
        behaviour[42] = { listOf(word("too large")) }
        val recognition = recognition(rebuildRows = { _, _, _ -> throw OutOfMemoryError("cannot rebuild") })

        repeat(2) { run(recognition) }

        assertStillOld(41, attempts = 2)
        assertStillOld(42, attempts = 2)
        assertEquals(undecodable.copy(ocrAttempts = 2), now())
        run(recognition)
        assertPage(41, OcrStatus.DONE, "Old 41", attempts = 0)
        assertPage(42, OcrStatus.DONE, "Old 42", attempts = 0)
        assertEquals(undecodable.copy(ocrVersion = PageRecognition.READING_VERSION), now())
        recognized.clear()
        run()
        assertTrue(recognized.isEmpty())
    }

    @Test
    fun aPageOfAnOlderVersion_thatEndsTheAppOrNeverFinishes_keepsItsText_afterThreeAttempts() {
        vault.scan(jpegBytes(width = 41))
        later(1)
        vault.scan(jpegBytes(width = 42))
        readByAnOlderVersion(41, 42)
        // The app died three times while reading page 42 again.
        setAttempts(42, 3)
        behaviour[41] = { throw RecognitionTimeoutException() }

        run()

        assertEquals(listOf(41), recognized)
        assertPage(42, OcrStatus.DONE, "Old 42", attempts = 0)
        assertStillOld(41, attempts = 1)
        repeat(2) { run() }
        assertPage(41, OcrStatus.DONE, "Old 41", attempts = 0)
        recognized.clear()
        run()
        assertTrue(recognized.isEmpty())
    }

    @Test
    fun pagesOfAnOlderVersion_waitWithTheirText_whileNothingCanBeRead() {
        vault.scan(jpegBytes(width = 41), jpegBytes(width = 42))
        readByAnOlderVersion(41, 42)
        fun assertUntouched() = listOf(41, 42).forEach { assertStillOld(it, attempts = 0) }

        modelPresent.set(false)
        run()
        assertUntouched()
        modelPresent.set(true)

        archiveJob.set(true)
        val recognition = recognition()
        run(recognition)
        assertUntouched()
        // No receipt waits to be read for the first time, so nothing says that the reading stopped.
        assertEquals(ReadingState.READING, recognition.state.value)
        archiveJob.set(false)

        ready.set(false)
        run()
        assertUntouched()
        ready.set(true)
        assertTrue(recognized.isEmpty())

        // The recognizer fails on both: only their attempts count.
        listOf(41, 42).forEach { behaviour[it] = { throw IllegalStateException("recognizer broken") } }
        run()
        listOf(41, 42).forEach { assertStillOld(it, attempts = 1) }
    }

    @Test
    fun aReceiptOfAnOlderVersion_stoppedHalfway_goesOnWithTheNextPage() = runBlocking {
        vault.scan(jpegBytes(width = 41), jpegBytes(width = 42), jpegBytes(width = 43))
        readByAnOlderVersion(41, 42, 43)
        val reading = CompletableDeferred<Unit>()
        behaviour[42] = {
            reading.complete(Unit)
            awaitCancellation()
        }
        val recognition = recognition()
        val job = async(Dispatchers.Default) { recognition.readPendingPages() }
        withTimeout(30_000) { reading.await() }
        job.cancelAndJoin()

        assertPage(41, OcrStatus.DONE, "W41", attempts = 0)
        assertStillOld(42, attempts = 0)
        assertStillOld(43, attempts = 0)

        recognized.clear()
        behaviour.clear()
        withTimeout(30_000) { recognition().readPendingPages() }
        assertEquals(listOf(42, 43), recognized)
        for (width in 41..43) assertPage(width, OcrStatus.DONE, "W$width", attempts = 0)
    }

    // --- Pages an older version of the reading gave up ---

    @Test
    fun pagesAnOlderVersionGaveUp_areReadAgain_afterThoseNeverRead_trashIncluded() {
        vault.scan(jpegBytes(width = 41))
        later(1)
        vault.scan(jpegBytes(width = 42))
        later(2)
        vault.moveToTrash(vault.scan(jpegBytes(width = 43)))
        failedInAnOlderVersion(42, 43)
        behaviour[42] = {
            // Its attempt counts, and it does not look unread.
            assertStillFailed(42, attempts = 1)
            assertEquals(0, vault.database.receiptDao().countPendingPages())
            listOf(word("W42"))
        }

        run()

        assertEquals(listOf(41, 43, 42), recognized)
        for (width in 41..43) assertPage(width, OcrStatus.DONE, "W$width", attempts = 0)
    }

    @Test
    fun pagesAnOlderVersionGaveUp_thatFailAgain_areGivenUpForGood_withoutStoppingTheOthers() {
        val uuid = vault.scan(jpegBytes(width = 41), jpegBytes(width = 42), jpegBytes(width = 43), jpegBytes(width = 44))
        failedInAnOlderVersion(41, 42, 43, 44)
        // The app died three times while reading page 42 again; page 43 cannot be read, page 44 can.
        setAttempts(42, 3)
        behaviour[43] = { throw IllegalStateException("cannot be read") }
        val missing = page(41)
        vault.files.pageFile(uuid, missing.fileName).delete()

        run()

        assertEquals(missing.copy(ocrVersion = PageRecognition.READING_VERSION), vault.database.allPages().single { it.id == missing.id })
        assertPage(44, OcrStatus.DONE, "W44", attempts = 0)
        assertPage(42, OcrStatus.FAILED, null, attempts = 0)
        assertStillFailed(43, attempts = 1)
        repeat(2) { run() }
        assertPage(43, OcrStatus.FAILED, null, attempts = 0)
        recognized.clear()
        run()
        assertTrue(recognized.isEmpty())
    }

    @Test
    fun pagesReadAgain_thatAlwaysFail_areGivenUp_andTheOnesBehindThemGetTheirTurn() {
        for (width in 41..44) {
            later(width.toLong())
            vault.scan(jpegBytes(width = width))
            if (width > 41) behaviour[width] = { throw IllegalStateException("cannot be read") }
        }
        readByAnOlderVersion(41, 42, 43, 44)

        repeat(2) { run() }
        for (width in 42..44) assertStillOld(width, attempts = 2)
        assertStillOld(41, attempts = 0)
        repeat(2) { run() }
        for (width in 42..44) assertPage(width, OcrStatus.DONE, "Old $width", attempts = 0)
        assertPage(41, OcrStatus.DONE, "W41", attempts = 0)
    }

    @Test
    fun aNewPageThatAlwaysFails_isGivenUp_besidePagesThatAlwaysFailToo() {
        vault.scan(jpegBytes(width = 41), jpegBytes(width = 42), jpegBytes(width = 43))
        later(1)
        vault.scan(jpegBytes(width = 44))
        failedInAnOlderVersion(41, 42)
        readByAnOlderVersion(43)
        for (width in listOf(41, 42, 44)) behaviour[width] = { throw IllegalStateException("cannot be read") }

        run()
        // The pages an older version gave up neither stop the run nor give the new one its attempt back.
        assertPage(43, OcrStatus.DONE, "W43", attempts = 0)
        assertPage(44, OcrStatus.PENDING, null, attempts = 1)
        repeat(2) { run() }

        for (width in listOf(41, 42, 44)) assertPage(width, OcrStatus.FAILED, null, attempts = 0)
    }

    @Test
    fun aNewPageThatAlwaysFails_beforePagesReadBefore_isGivenUpAfterThem() {
        vault.scan(jpegBytes(width = 41), jpegBytes(width = 42))
        later(1)
        vault.scan(jpegBytes(width = 43))
        readByAnOlderVersion(41, 42)
        for (width in 41..43) behaviour[width] = { throw IllegalStateException("cannot be read") }

        repeat(3) { run() }
        for (width in listOf(41, 42)) assertPage(width, OcrStatus.DONE, "Old $width", attempts = 0)
        assertPage(43, OcrStatus.PENDING, null, attempts = 0)
        repeat(3) { run() }
        assertPage(43, OcrStatus.FAILED, null, attempts = 0)
    }

    @Test
    fun aPageAnOlderVersionGaveUp_waits_whileNothingCanBeRead() {
        vault.scan(jpegBytes(width = 41))
        failedInAnOlderVersion(41)
        for (blocked in listOf(modelPresent to false, archiveJob to true, ready to false)) {
            blocked.first.set(blocked.second)
            run()
            assertStillFailed(41, attempts = 0)
            blocked.first.set(!blocked.second)
        }
        assertTrue(recognized.isEmpty())
        run()
        assertPage(41, OcrStatus.DONE, "W41", attempts = 0)
    }
}
