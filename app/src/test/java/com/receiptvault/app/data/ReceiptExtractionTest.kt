package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.extraction.PaperRow
import com.receiptvault.app.data.extraction.Reading
import com.receiptvault.app.data.extraction.ReceiptRules
import com.receiptvault.app.data.extraction.Region
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.ui.ReadStatus
import com.receiptvault.app.ui.readStatus
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * [ReceiptExtraction] inside real recognition runs ([PageRecognition]) on a real (in-memory) database: when the rules run,
 * what they write and what they never touch. The recognizer is faked; a page's text is written by the test.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReceiptExtractionTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = MutableClock(Instant.parse("2026-11-28T09:00:00Z"), ZoneId.of("America/New_York"))
    private val vault = ArchiveTestVault(context, clock)

    private val ready = AtomicBoolean(true)
    private var model = ReadingState.READING
    private var region = Region(isDayFirst = false, currency = "USD", currencySign = "$")
    private var recognize: suspend () -> List<LineReconstruction.Word> = { throw IllegalStateException("nothing to recognize") }

    @After
    fun tearDown() {
        vault.close()
    }

    private val paper = "CITY HARDWARE\n11/28/2026 14:26\nSUBTOTAL 39.35\nTAX 3.50\nTOTAL $42.85"

    private fun recognition(
        dao: ReceiptDao = vault.database.receiptDao(),
        read: (List<PaperRow>, Boolean, LocalDate, Region) -> Reading = ReceiptRules::read,
    ) = PageRecognition(
        dao = dao,
        files = vault.files,
        isDatabaseReady = ready::get,
        isArchiveJobActive = { false },
        ensureModel = { model },
        recognize = { _, _ -> recognize() },
        extract = ReceiptExtraction(dao, { region }, read)::extractAll,
    )

    private fun run(recognition: PageRecognition = recognition()) = runBlocking { withTimeout(30_000) { recognition.readPendingPages() } }

    private fun sql(text: String) = vault.database.openHelper.writableDatabase.execSQL(text)

    /** A receipt whose pages hold [texts]; null for one that could not be read. */
    private fun saved(vararg texts: String?): String {
        val uuid = vault.scan(*Array(texts.size) { jpegBytes(width = 40 + it) })
        texts.forEachIndexed { index, text -> setPage(uuid, index, text) }
        return uuid
    }

    private fun setPage(uuid: String, index: Int, text: String?) = vault.database.openHelper.writableDatabase.execSQL(
        "UPDATE receipt_pages SET ocr_status = ?, ocr_text = ?, ocr_attempts = 0, " +
            "ocr_version = ${PageRecognition.READING_VERSION} WHERE receipt_id = ? AND page_index = ?",
        arrayOf<Any?>(if (text == null) OcrStatus.FAILED else OcrStatus.DONE, text, vault.row(uuid).id, index),
    )

    private fun values(uuid: String) = vault.row(uuid).values

    private val found = ReceiptValues(
        extractedMerchant = "CITY HARDWARE",
        extractedDate = "2026-11-28",
        extractedTotal = "42.85",
        extractedSign = "$",
        extractionVersion = ReceiptRules.VERSION,
    )

    // --- When the rules run ---

    @Test
    fun aRunWithoutAPageToRead_runsTheRules_trashIncluded_andChangesNothingElse() {
        val shown = saved(paper)
        val trashed = saved(paper)
        vault.moveToTrash(trashed)
        val before = listOf(shown, trashed).associateWith(vault::row)
        clock.advance(Duration.ofHours(1))
        // Neither is needed for pages that are already read.
        model = ReadingState.NEEDS_INTERNET

        run()

        for ((uuid, row) in before) assertEquals(row.copy(values = found), vault.row(uuid))
    }

    @Test
    fun aReceipt_waitsForItsLastPage_andIsReadAgainWhenAPageChanges() {
        val uuid = saved("CITY HARDWARE\nPaint 42.85", null)
        sql("UPDATE receipt_pages SET ocr_status = 'pending', ocr_attempts = 0 WHERE page_index = 1")
        model = ReadingState.NEEDS_INTERNET
        run()
        assertEquals(ReceiptValues(), values(uuid))

        model = ReadingState.READING
        recognize = { listOf(LineReconstruction.Word("TOTAL", box(2f)), LineReconstruction.Word("42.85", box(24f))) }
        run()
        assertEquals("42.85", values(uuid).total)
        assertFalse(values(uuid).isTotalUnsure)
    }

    private fun box(left: Float) = floatArrayOf(left, 2f, left + 14f, 2f, left + 14f, 8f, left, 8f)

    @Test
    fun theRules_alsoRun_whenTheRecognizerFailed() {
        val uuid = saved(paper)
        // Two newer receipts whose pages the recognizer fails on.
        repeat(2) {
            clock.advance(Duration.ofMinutes(1))
            vault.scan(jpegBytes(width = 50 + it))
        }
        run()
        assertEquals(found, values(uuid))
    }

    @Test
    fun oneFailedPage_marksTheTotal_andTheReceiptSaysSo() {
        val uuid = saved(paper, null)
        run()
        assertEquals(found.copy(extractedTotalUnsure = true), values(uuid))
        assertEquals(ReadStatus.UNREADABLE, readStatus(values(uuid), pendingCount = 0, hasFailedPages = true, ReadingState.READING))
        // A receipt of which nothing could be read is done as well.
        val nothing = saved(null)
        run()
        assertEquals(ReceiptValues(extractionVersion = ReceiptRules.VERSION, assumedCurrency = "USD"), values(nothing).copy(extractedTotalUnsure = false))
    }

    // --- The user's values ---

    @Test
    fun theUsersValues_areNeverChanged_whileWhatIsFoundIsReplaced() {
        val uuid = saved(paper)
        vault.edit(uuid, ReceiptEdit("My shop", "", EditedTotal("40", ShownCurrency.Code("EUR")), note = "Note"))
        val before = vault.row(uuid)
        clock.advance(Duration.ofHours(1))
        run()
        setPage(uuid, 0, "BIGMART\nTOTAL 5.00")
        sql("UPDATE receipts SET extraction_version = 0")
        run()

        val after = vault.row(uuid)
        assertEquals(before, after.copy(values = exportedOnly(after.values)))
        assertEquals("BIGMART", after.values.extractedMerchant)
        assertNull(after.values.extractedDate)
        assertEquals("My shop" to "40", after.values.merchant to after.values.total)
        assertNull(after.values.date)
        assertEquals(ShownCurrency.Code("EUR"), after.values.currency)
    }

    /** The user's values alone (nothing is assumed yet in [before]). */
    private fun exportedOnly(values: ReceiptValues) = ReceiptValues(
        manualMerchant = values.manualMerchant,
        manualDate = values.manualDate,
        manualTotal = values.manualTotal,
        manualSign = values.manualSign,
        manualCurrency = values.manualCurrency,
    )

    @Test
    fun aRowTheRecognizerIsNotSureOf_isNoName() {
        val uuid = saved("Table 2", "CLTV HAROVARE\nHarbour Tools\nTOTAL 42.85")
        fun name(confidences: String?): String? {
            // Each page has its own; the first one has none.
            vault.database.openHelper.writableDatabase.execSQL("UPDATE receipt_pages SET ocr_confidences = ? WHERE page_index = 1", arrayOf(confidences))
            sql("UPDATE receipts SET extraction_version = 0")
            run()
            return values(uuid).extractedMerchant
        }
        assertEquals("CLTV HAROVARE", name(null))
        assertEquals("CLTV HAROVARE", name("45 90 90"))
        assertEquals("Harbour Tools", name("44 90 90"))
        assertNull(name("44 30 90"))
    }

    // --- Versions and regions ---

    @Test
    fun newRules_readEveryReceiptAgain_once() {
        val uuid = saved(paper)
        var runs = 0
        val counting: (List<PaperRow>, Boolean, LocalDate, Region) -> Reading = { rows, complete, day, region ->
            runs++
            ReceiptRules.read(rows, complete, day, region)
        }
        run(recognition(read = counting))
        run(recognition(read = counting))
        assertEquals(1, runs)
        // As an older version of the rules left it.
        sql("UPDATE receipts SET extraction_version = ${ReceiptRules.VERSION - 1}, extracted_merchant = 'Old reading'")
        run(recognition(read = counting))
        assertEquals(2, runs)
        assertEquals(found, values(uuid))
    }

    /** Every page as an older version of the reading left it, and every receipt as older rules did. */
    private fun readByAnOlderVersion() {
        sql("UPDATE receipt_pages SET ocr_version = ${PageRecognition.READING_VERSION - 1}")
        sql("UPDATE receipts SET extraction_version = ${ReceiptRules.VERSION - 1}")
    }

    /** How often the recognizer was asked; each page now shows "TOTAL 7.<number>0". */
    private fun countReadings(): () -> Int {
        var readings = 0
        recognize = {
            readings++
            listOf(LineReconstruction.Word("TOTAL", box(2f)), LineReconstruction.Word("7.${readings}0", box(24f)))
        }
        return { readings }
    }

    @Test
    fun newRulesAlone_readNoPageAgain() {
        val uuid = saved(paper)
        val readings = countReadings()
        sql("UPDATE receipts SET extraction_version = ${ReceiptRules.VERSION - 1}")
        run()
        assertEquals(0, readings())
        assertEquals(found, values(uuid))
    }

    @Test
    fun pagesStillToBeReadAgain_areNotForgotten_whenTheRulesRanAndTheAppWasClosed() {
        val uuid = saved(paper, "Page 2", "Page 3")
        val readings = countReadings()
        readByAnOlderVersion()
        fun texts() = vault.database.pagesOfReceipt(vault.row(uuid).id).map { it.ocrText!!.replace('\t', ' ').lines().first() }

        // The new rules run on the old text at once; no page can be read yet.
        model = ReadingState.NEEDS_INTERNET
        run()
        assertEquals(found, values(uuid))
        assertEquals(0, readings())

        // The next process reads one page, then the app is closed; the rules have run on what is there.
        model = ReadingState.READING
        val afterOnePage = object : DelegatingReceiptDao(vault.database.receiptDao()) {
            override suspend fun nextPageToRead(skipped: List<Long>): PageToRead? =
                if (readings() == 1) awaitCancellation() else super.nextPageToRead(skipped)
        }
        runBlocking {
            val job = launch(Dispatchers.Default) { recognition(afterOnePage).readPendingPages() }
            withTimeout(30_000) { while (values(uuid).extractedTotal != "7.10") delay(10) }
            job.cancelAndJoin()
        }
        assertEquals(listOf("TOTAL 7.10", "Page 2", "Page 3"), texts())
        assertTrue(values(uuid).isExtracted)

        // The one after it reads the other two, once.
        run()
        run()
        assertEquals(3, readings())
        assertEquals(listOf("TOTAL 7.10", "TOTAL 7.20", "TOTAL 7.30"), texts())
        assertTrue(values(uuid).isExtracted)
    }

    @Test
    fun readingAgain_replacesOnlyWhatWasFound_andTheReceiptNeverLooksUnread() {
        val uuid = saved(paper)
        vault.edit(uuid, ReceiptEdit("My shop", note = "Note"))
        run()
        val before = vault.row(uuid)
        readByAnOlderVersion()
        clock.advance(Duration.ofHours(1))
        recognize = {
            // While it is read again it shows what was found before.
            val item = vault.repository.observeReceiptList().first().single()
            assertEquals(0, item.pendingCount)
            assertEquals(found.copy(manualMerchant = "My shop", extractionVersion = ReceiptRules.VERSION - 1), item.values)
            listOf(LineReconstruction.Word("TOTAL", box(2f)), LineReconstruction.Word("7.50", box(24f)))
        }

        run()

        val after = vault.row(uuid)
        assertEquals(before, after.copy(values = before.values))
        assertEquals("My shop" to "7.50", after.values.merchant to after.values.total)
    }

    @Test
    fun aPageAnOlderVersionGaveUp_addsWhatItShows_andKeepsTheUsersValues() {
        val uuid = saved("CITY HARDWARE\n11/28/2026", null)
        sql("UPDATE receipts SET manual_merchant = 'My shop' WHERE uuid = '$uuid'")
        run()
        assertNull(values(uuid).extractedTotal)
        val readings = countReadings()
        // Only the page that failed is of the older version.
        sql("UPDATE receipt_pages SET ocr_version = ${PageRecognition.READING_VERSION - 1} WHERE ocr_status = 'failed'")
        val before = vault.row(uuid)

        run()

        assertEquals(1, readings())
        val after = vault.row(uuid)
        assertEquals(listOf("7.10", "2026-11-28", "My shop"), listOf(after.values.extractedTotal, after.values.extractedDate, after.values.manualMerchant))
        assertEquals(before.updatedAt, after.updatedAt)
    }

    @Test
    fun aBackupOfAnOlderVersion_isReadOnce_byThisOne() {
        val uuid = saved(paper)
        vault.edit(uuid, ReceiptEdit("My shop"))
        readByAnOlderVersion()
        vault.export()
        vault.wipe()
        vault.restore(vault.docs.uri("backup.zip"))
        val readings = countReadings()

        run()
        run()

        assertEquals(1, readings())
        assertEquals(PageRecognition.READING_VERSION, vault.database.pagesOfReceipt(vault.row(uuid).id).single().ocrVersion)
        assertEquals("My shop" to "7.10", values(uuid).merchant to values(uuid).total)
    }

    @Test
    fun theAssumedCurrency_isWrittenOnce_andOnlyWithoutAPrintedSign() {
        val noSign = saved("CITY HARDWARE\n04/03/2026\nTOTAL 42.85")
        val withSign = saved(paper)
        run()
        assertEquals("USD", values(noSign).assumedCurrency)
        assertNull(values(withSign).assumedCurrency)

        // The phone moves to the UK: new rules read the date the other way, the amount keeps its currency.
        region = Region(isDayFirst = true, currency = "GBP", currencySign = "£")
        sql("UPDATE receipts SET extraction_version = 0")
        run()
        assertEquals("USD", values(noSign).assumedCurrency)
        assertEquals("2026-03-04", values(noSign).extractedDate)
        assertNull(values(withSign).assumedCurrency)
    }

    @Test
    fun aRegionWithoutACurrency_assumesNone_untilOneIsKnown() {
        region = Region(isDayFirst = false, currency = null, currencySign = null)
        val uuid = saved("CITY HARDWARE\nTOTAL 42.85")
        run()
        assertEquals("42.85", values(uuid).total)
        assertNull(values(uuid).currency)
        region = Region(isDayFirst = false, currency = "USD", currencySign = "$")
        sql("UPDATE receipts SET extraction_version = 0")
        run()
        assertEquals(ShownCurrency.Code("USD"), values(uuid).currency)
    }

    // --- When something goes wrong ---

    @Test
    fun rulesThatFail_keepWhatWasFound_andNeverHoldUpTheOthers() {
        val older = saved(paper)
        val newer = saved("BROKEN")
        sql("UPDATE receipts SET extracted_merchant = 'Found before' WHERE uuid = '$newer'")
        val failing: (List<PaperRow>, Boolean, LocalDate, Region) -> Reading = { rows, complete, day, region ->
            if (rows.first().text == "BROKEN") throw StackOverflowError() else ReceiptRules.read(rows, complete, day, region)
        }
        run(recognition(read = failing))
        assertEquals(found, values(older))
        assertEquals(ReceiptValues(extractedMerchant = "Found before", extractionVersion = ReceiptRules.VERSION), values(newer))
    }

    @Test
    fun aRunStoppedDuringTheRules_storesNothing_andTheNextOneRepeatsThem() = runBlocking {
        val uuid = saved(paper)
        val inWrite = CompletableDeferred<Unit>()
        val stopping = object : DelegatingReceiptDao(vault.database.receiptDao()) {
            override suspend fun nextReceiptToExtract(version: Int): ReceiptWithPages? {
                inWrite.complete(Unit)
                awaitCancellation()
            }
        }
        val run = launch { recognition(stopping).readPendingPages() }
        inWrite.await()
        run.cancelAndJoin()
        assertEquals(ReceiptValues(), values(uuid))
        recognition().readPendingPages()
        assertEquals(found, values(uuid))
    }

    @Test
    fun aFailedWrite_storesNothing_andALaterRunRepeatsIt() {
        val uuid = saved(paper)
        val failing = object : DelegatingReceiptDao(vault.database.receiptDao()) {
            override suspend fun storeExtraction(
                id: Long,
                merchant: String?,
                date: String?,
                total: String?,
                sign: String?,
                dateUnsure: Boolean,
                totalUnsure: Boolean,
                assumedCurrency: String?,
                version: Int,
            ) = throw SQLiteException("forced failure")
        }
        assertThrows(SQLiteException::class.java) { run(recognition(failing)) }
        assertEquals(ReceiptValues(), values(uuid))
        run()
        assertEquals(found, values(uuid))
    }

    @Test
    fun withoutAReadyDatabase_nothingIsWritten() {
        val uuid = saved(paper)
        ready.set(false)
        run()
        assertEquals(ReceiptValues(), values(uuid))
        // It fails while the rules run.
        ready.set(true)
        run(recognition(read = { rows, complete, day, region -> ready.set(false); ReceiptRules.read(rows, complete, day, region) }))
        assertEquals(ReceiptValues(), values(uuid))
    }

    // --- "Read again" ---

    @Test
    fun readAgain_readsAFailedPageOnceMore_andKeepsTheUsersValues() {
        val uuid = saved(paper, null)
        vault.edit(uuid, ReceiptEdit(merchant = "My shop"))
        run()
        val id = vault.row(uuid).id
        val failedPage = vault.database.pagesOfReceipt(id)[1]

        runBlocking { vault.repository.readAgain(listOf(failedPage.id)) }
        assertEquals(setOf(failedPage.id), vault.repository.pagesReadAgain.value)
        assertEquals(OcrStatus.PENDING, vault.database.pagesOfReceipt(id)[1].ocrStatus)
        // Its one attempt fails: it is failed again at once, not three runs later.
        recognize = { throw IllegalStateException("cannot be read") }
        run()
        assertEquals(OcrStatus.FAILED, vault.database.pagesOfReceipt(id)[1].ocrStatus)
        assertTrue(values(uuid).isTotalUnsure)

        // A second time (after a restart), with success.
        runBlocking { vault.newRepository().readAgain(listOf(failedPage.id)) }
        recognize = { emptyList() }
        run()
        assertEquals(OcrStatus.DONE, vault.database.pagesOfReceipt(id)[1].ocrStatus)
        assertEquals(found.copy(manualMerchant = "My shop"), values(uuid))
    }

    @Test
    fun readAgain_leavesReadPages_theTrash_andAFailedDatabase_alone() {
        val uuid = saved(paper, null)
        val (read, failed) = vault.database.pagesOfReceipt(vault.row(uuid).id)
        runBlocking { vault.repository.readAgain(listOf(read.id)) }
        assertEquals(OcrStatus.DONE, vault.database.pagesOfReceipt(vault.row(uuid).id)[0].ocrStatus)
        assertTrue(vault.repository.pagesReadAgain.value.isEmpty())

        vault.failed.set(true)
        assertThrows(DatabaseFailedException::class.java) { runBlocking { vault.repository.readAgain(listOf(failed.id)) } }
        vault.failed.set(false)
        vault.moveToTrash(uuid)
        runBlocking { vault.repository.readAgain(listOf(failed.id)) }
        assertEquals(OcrStatus.FAILED, vault.database.pagesOfReceipt(vault.row(uuid).id)[1].ocrStatus)
    }

    @Test
    fun readAgainDuringTheRules_isNotLost() {
        val uuid = saved(paper, null)
        val failedPage = vault.database.pagesOfReceipt(vault.row(uuid).id)[1]
        var tapped = false
        run(
            recognition(read = { rows, complete, day, region ->
                if (!tapped) {
                    tapped = true
                    runBlocking { vault.repository.readAgain(listOf(failedPage.id)) }
                }
                ReceiptRules.read(rows, complete, day, region)
            }),
        )
        assertEquals(OcrStatus.PENDING, vault.database.pagesOfReceipt(vault.row(uuid).id)[1].ocrStatus)
        // The next run reads the page, and the rules run again on both.
        recognize = { emptyList() }
        run()
        assertEquals(found, values(uuid))
    }
}
