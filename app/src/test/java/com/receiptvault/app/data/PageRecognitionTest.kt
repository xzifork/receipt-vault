package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.allPages
import com.receiptvault.app.testutil.allReceipts
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.withExif
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

    /** The widths of the decoded pages given to the recognizer, in order, and their rotations. */
    private val recognized: MutableList<Int> = Collections.synchronizedList(mutableListOf())
    private val rotations: MutableList<Int> = Collections.synchronizedList(mutableListOf())

    /** What the recognizer does with the page of a width; by default it finds one word, "W<width>". */
    private val behaviour = mutableMapOf<Int, suspend () -> List<LineReconstruction.Word>>()

    @After
    fun tearDown() {
        vault.close()
    }

    private fun recognition(
        dao: ReceiptDao = vault.database.receiptDao(),
        maxPixels: Long = PageRecognition.MAX_PIXELS,
    ) = PageRecognition(
        dao = dao,
        files = vault.files,
        isDatabaseReady = ready::get,
        isArchiveJobActive = archiveJob::get,
        ensureModel = {
            modelChecks.incrementAndGet()
            modelPresent.get()
        },
        recognize = { bitmap, rotation ->
            recognized += bitmap.width
            rotations += rotation
            behaviour[bitmap.width]?.invoke() ?: listOf(word("W${bitmap.width}"))
        },
        maxPixels = maxPixels,
    )

    private fun run(recognition: PageRecognition = recognition()) = runBlocking {
        withTimeout(30_000) { recognition.readPendingPages() }
    }

    private fun word(text: String, left: Float = 2f, top: Float = 2f) =
        LineReconstruction.Word(text, floatArrayOf(left, top, left + 20f, top, left + 20f, top + 6f, left, top + 6f))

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
        assertPage(41, OcrStatus.DONE, "W41", attempts = 1)
        assertPage(42, OcrStatus.DONE, "W42", attempts = 1)
        assertPage(43, OcrStatus.DONE, "W43", attempts = 1)
        assertPage(
            44,
            OcrStatus.DONE,
            LineReconstruction.rebuild(listOf(word("Milk"), word("2.50", left = 30f)), 44, 60),
            attempts = 1,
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

        assertPage(41, OcrStatus.DONE, "", attempts = 1)
    }

    @Test
    fun missingOrBrokenImage_isFailed_withoutRecognition() {
        val uuid = vault.scan(jpegBytes(width = 41), jpegBytes(width = 42))
        val (first, second) = vault.database.pagesOfReceipt(vault.row(uuid).id)
        vault.files.pageFile(uuid, first.fileName).delete()
        vault.files.pageFile(uuid, second.fileName).writeBytes(byteArrayOf(1, 2, 3))

        run()

        assertTrue(recognized.isEmpty())
        vault.database.allPages().forEach { page ->
            assertEquals(OcrStatus.FAILED, page.ocrStatus)
            assertNull(page.ocrText)
            assertEquals(1, page.ocrAttempts)
        }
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
        assertPage(41, OcrStatus.DONE, "W41", attempts = 1)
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
        assertPage(42, OcrStatus.DONE, "W42", attempts = 1)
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
        assertPage(41, OcrStatus.DONE, "W41", attempts = 3)
        assertPage(42, OcrStatus.FAILED, null, attempts = 3)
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

            override suspend fun finishOcr(pageId: Long, status: String, text: String?): Int {
                calls.incrementAndGet()
                return real.finishOcr(pageId, status, text)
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
        archiveJob.set(true)

        run()

        assertTrue(recognized.isEmpty())
        assertPage(41, OcrStatus.PENDING, null, attempts = 0)
        assertPage(42, OcrStatus.PENDING, null, attempts = 0)

        // A job that starts during a run stops it after the page being read.
        archiveJob.set(false)
        behaviour[42] = {
            archiveJob.set(true)
            listOf(word("W42"))
        }
        run()
        assertEquals(listOf(42), recognized)
        assertPage(41, OcrStatus.PENDING, null, attempts = 0)

        archiveJob.set(false)
        run()
        assertEquals(listOf(42, 41), recognized)
        assertPage(41, OcrStatus.DONE, "W41", attempts = 1)
    }

    // --- Errors ---

    @Test
    fun aPageThatFailsOnItsOwn_staysPendingForALaterRun_untilItsThirdAttempt() {
        vault.scan(jpegBytes(width = 41))
        later(1)
        vault.scan(jpegBytes(width = 42))
        later(2)
        vault.scan(jpegBytes(width = 43))
        behaviour[42] = { throw RecognitionTimeoutException() }

        run()

        // The next page was read, so the error was page 42's own; it keeps its attempt.
        assertEquals(listOf(43, 42, 41), recognized)
        assertPage(42, OcrStatus.PENDING, null, attempts = 1)
        assertPage(41, OcrStatus.DONE, "W41", attempts = 1)

        run()
        assertPage(42, OcrStatus.PENDING, null, attempts = 2)
        run()
        assertPage(42, OcrStatus.FAILED, null, attempts = 3)
        recognized.clear()
        run()
        assertTrue(recognized.isEmpty())
    }

    @Test
    fun twoPagesFailingInARow_isTheRecognizersFault_bothGetTheirAttemptBack_andTheRunStops() {
        vault.scan(jpegBytes(width = 41))
        later(1)
        vault.scan(jpegBytes(width = 42))
        later(2)
        vault.scan(jpegBytes(width = 43))
        behaviour[43] = { throw IllegalStateException("recognizer broken") }
        behaviour[42] = { throw IllegalStateException("recognizer broken") }

        repeat(5) { run() }

        assertEquals(List(5) { listOf(43, 42) }.flatten(), recognized)
        assertPage(43, OcrStatus.PENDING, null, attempts = 0)
        assertPage(42, OcrStatus.PENDING, null, attempts = 0)
        assertPage(41, OcrStatus.PENDING, null, attempts = 0)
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
        assertPage(41, OcrStatus.DONE, LineReconstruction.rebuild(words, 60, 41), attempts = 1)
    }

    @Test
    fun aVeryLargeImage_isDecodedScaledDown() {
        vault.scan(jpegBytes(width = 80, height = 60))

        // 4,800 pixels with at most 1,000: a quarter of the size each way (20 × 15 = 300 pixels).
        run(recognition(maxPixels = 1_000))

        assertEquals(listOf(20), recognized)
        assertEquals(OcrStatus.DONE, vault.database.allPages().single().ocrStatus)
    }
}
