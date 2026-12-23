package com.receiptvault.app.data.archive

import android.app.Application
import android.content.Context
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.EditedTotal
import com.receiptvault.app.data.OcrStatus
import com.receiptvault.app.data.ReceiptEdit
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.ReceiptValues
import com.receiptvault.app.data.ShownCurrency
import com.receiptvault.app.data.TrashRetention
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.allPages
import com.receiptvault.app.testutil.fakeHeicBytes
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.noisyJpegBytes
import com.receiptvault.app.testutil.pngBytes
import com.receiptvault.app.testutil.webpBytes
import com.receiptvault.app.testutil.withExif
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Export, wipe, restore: every column of every restored receipt and page equals the original (only local row ids
 * differ), every page file is byte-identical and in the same order, `captured_at == added_at` stays exactly true where
 * it was, a receipt in the trash comes back into the trash with its days left, one whose 30 days are over is not
 * restored and is counted, and the list order is identical. Text recognition results are not exported: every restored
 * page is pending again, and the rules run again on it.
 *
 * Every schema change extends this test (docs/CONSTRAINTS.md, rule 13; ArchiveColumnCoverageTest).
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ArchiveRoundTripTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val start = Instant.parse("2026-10-01T09:00:00Z")
    private val clock = MutableClock(start, ZoneId.of("America/New_York"))
    private val vault = ArchiveTestVault(context, clock)

    @After
    fun tearDown() {
        vault.close()
    }

    private fun at(offset: Duration) {
        clock.now = start.plus(offset)
    }

    @Test
    fun exportWipeRestore_givesBackEveryColumnAndEveryByte() {
        // T0: a receipt that will be in the trash for more than 30 days at the export, and a one-page scan.
        val expired = vault.scan(jpegBytes(color = Color.DKGRAY))
        val onePage = vault.scan(noisyJpegBytes())
        // A three-page scan whose note is edited later (updated_at > added_at), with line breaks, non-ASCII and emoji.
        at(Duration.ofHours(1))
        val threePages = vault.scan(jpegBytes(width = 41), jpegBytes(width = 42), jpegBytes(width = 43))
        at(Duration.ofHours(2))
        vault.note(threePages, "Hardware store\nwarranty 2 years · Café Ünïcode 🧾")
        // An import with a photo time in a negative offset: captured_at != added_at.
        at(Duration.ofHours(3))
        val photoTime = vault.import(
            withExif(
                jpegBytes(width = 44),
                "jpg",
                mapOf(
                    ExifInterface.TAG_DATETIME_ORIGINAL to "2026:09:20 18:22:05",
                    ExifInterface.TAG_OFFSET_TIME_ORIGINAL to "-05:00",
                ),
            ),
        )
        // An import without a photo time: captured_at == added_at to the millisecond.
        clock.now = start.plus(Duration.ofHours(4)).plusMillis(123)
        val noPhotoTime = vault.import(webpBytes())
        // Three pages in HEIC, PNG and WebP, combined into one receipt; no note (NULL).
        at(Duration.ofHours(5))
        val formats = vault.import(fakeHeicBytes(), pngBytes(width = 45), webpBytes(width = 46))
        at(Duration.ofDays(1))
        vault.moveToTrash(expired)
        // A receipt in the trash for 5 days at the export.
        at(Duration.ofDays(35))
        val trashed = vault.scan(jpegBytes(width = 47), note = "  Trash me  ")
        vault.moveToTrash(trashed)
        at(Duration.ofDays(40))
        // Pages already read, one that failed and one still pending: text recognition results are not exported.
        vault.database.openHelper.writableDatabase.apply {
            execSQL("UPDATE receipt_pages SET ocr_status = 'done', ocr_text = 'Milk\t2.50', ocr_confidences = '90', ocr_attempts = 1 WHERE id % 2 = 0")
            execSQL("UPDATE receipt_pages SET ocr_status = 'failed', ocr_attempts = 3 WHERE id = 1")
        }

        // What the rules found, by a phone in Canada; the user's own values on top of it.
        vault.database.openHelper.writableDatabase.execSQL(
            "UPDATE receipts SET extracted_merchant = 'FOUND SHOP', extracted_date = '2026-09-30', extracted_total = '7.20', " +
                "extracted_total_unsure = 1, extraction_version = 1, assumed_currency = 'CAD'",
        )
        // Every value, the date after today; an amount with a minus and a sign.
        vault.edit(threePages, ReceiptEdit("Café \"Ünïcode\"", "2030-01-02", EditedTotal("-1234.50", ShownCurrency.Printed("kr"))))
        // Emptied values, and a currency without an amount that no phone knows.
        vault.edit(photoTime, ReceiptEdit(merchant = "", date = "", total = EditedTotal("", ShownCurrency.Code("QQQ"))))
        // Only a total, in the assumed currency.
        vault.edit(noPhotoTime, ReceiptEdit(total = EditedTotal("1200", ShownCurrency.Code("CAD"))))

        val original = vault.snapshot().map { it.copy(entity = it.entity.copy(values = exportedValues(it.entity.values))) }
        val originalList = vault.listUuids()
        val originalTrash = vault.trashUuids()
        val originalBytes = original.associate { it.entity.uuid to vault.pageFiles(it.entity.uuid).map { f -> f.readBytes() } }
        assertEquals(listOf(trashed, expired), originalTrash)
        val noPhotoRow = vault.row(noPhotoTime)
        assertEquals(noPhotoRow.addedAt, noPhotoRow.capturedAt)
        val photoRow = original.single { it.entity.uuid == photoTime }.entity
        assertNotEquals(photoRow.addedAt, photoRow.capturedAt)
        assertEquals(-300, photoRow.capturedUtcOffsetMin)
        assertEquals("Trash me", vault.row(trashed).note)

        val saved = vault.export()
        assertEquals(7, saved.receiptCount)
        assertEquals(2, saved.trashedCount)
        assertEquals(11, saved.pageCount)

        // The central directory is valid and the entries are in the writer's order.
        val file = vault.docs.file(vault.docs.uri("backup.zip"))
        ZipFile(file).use { zip ->
            val entries = zip.entries().toList()
            val expectedImages = original.flatMap { s ->
                s.pageFileNames.mapIndexed { i, name -> "receipts/${s.entity.uuid}/${i + 1}.${name.substringAfterLast('.')}" }
            }
            assertEquals(listOf("README.txt", "manifest.json", "receipts.json") + expectedImages, entries.map { it.name })
            assertTrue(entries.drop(3).all { it.method == ZipEntry.STORED })
            // The export is unchanged by text recognition: no OCR column, no recognized text.
            val receiptsJson = zip.getInputStream(zip.getEntry("receipts.json")).readBytes().decodeToString()
            assertFalse(receiptsJson, receiptsJson.contains("ocr"))
            assertFalse(receiptsJson.contains("Milk"))
            // Nor anything the rules found.
            assertFalse(receiptsJson, receiptsJson.contains("extract") || receiptsJson.contains("FOUND"))
        }

        vault.wipe()
        assertTrue(vault.snapshot().isEmpty())

        val summary = vault.restore(vault.docs.uri("backup.zip"))

        // The expired receipt is neither added nor counted.
        assertEquals(RestoreSummary(added = 6, addedToTrash = 1), summary)
        assertEquals(1, vault.trashUuids().size)

        // Every column of every receipt and page equals the original (page file names and order included), in the
        // same relative order; the expired receipt is not restored.
        val restored = vault.snapshot()
        assertEquals(original.filter { it.entity.uuid != expired }, restored)
        assertNull(vault.database.findReceiptByUuid(expired))
        restored.forEach { s ->
            val bytes = vault.pageFiles(s.entity.uuid).map { it.readBytes() }
            originalBytes.getValue(s.entity.uuid).zip(bytes).forEach { (a, b) -> assertArrayEquals(a, b) }
        }
        // captured_at == added_at exactly where it was, and a photo time stays different.
        assertEquals(vault.row(noPhotoTime).addedAt, vault.row(noPhotoTime).capturedAt)
        assertEquals(photoRow, vault.row(photoTime).copy(id = 0))
        // The user's values, spelled out.
        val typed = vault.row(threePages).values
        assertEquals("Café \"Ünïcode\"", typed.merchant)
        assertEquals(LocalDate.of(2030, 1, 2), typed.date)
        assertEquals("-1234.50" to ShownCurrency.Printed("kr"), typed.total to typed.currency)
        assertEquals(ReceiptValues(manualMerchant = "", manualDate = "", manualTotal = "", manualCurrency = "QQQ", assumedCurrency = "CAD"), photoRow.values)
        assertEquals(ReceiptValues(manualTotal = "1200", manualCurrency = "CAD", assumedCurrency = "CAD"), vault.row(noPhotoTime).values)
        // The trashed receipt is in the trash with its days left.
        val trashedRow = vault.row(trashed)
        assertEquals(25, TrashRetention.daysLeft(trashedRow.deletedAt!!, clock.millis()))
        // The list and the trash in the same order.
        assertEquals(originalList, vault.listUuids())
        assertEquals(listOf(trashed), vault.trashUuids())
        assertEquals(ReceiptSource.IMPORT, vault.row(formats).source)
        assertTrue(vault.stagingIsEmpty())
        // The receipt directories hold exactly the page files.
        restored.forEach { s ->
            assertEquals(s.pageFileNames.sorted(), vault.files.receiptDir(s.entity.uuid).list()!!.sorted())
        }
        assertEquals(onePage, restored[0].entity.uuid)
        // Every restored page is read again: pending, no text, no attempt used.
        vault.database.allPages().forEach { page ->
            assertEquals(OcrStatus.PENDING, page.ocrStatus)
            assertNull(page.ocrText)
            assertNull(page.ocrConfidences)
            assertEquals(0, page.ocrAttempts)
        }
    }
}
