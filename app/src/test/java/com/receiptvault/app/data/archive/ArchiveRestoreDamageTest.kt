package com.receiptvault.app.data.archive

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.TestArchiveReceipt
import com.receiptvault.app.testutil.ZipItem
import com.receiptvault.app.testutil.archiveItems
import com.receiptvault.app.testutil.entryName
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.noisyJpegBytes
import com.receiptvault.app.testutil.pngBytes
import com.receiptvault.app.testutil.pngSignatureWithGarbage
import com.receiptvault.app.testutil.testArchiveReceipt
import com.receiptvault.app.testutil.zipBytes
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A valid index with damaged, missing or cut-off images (owner decision Q2 a; docs/plans/step-4-zip-export-restore.md,
 * sections 5.3 and 5.9; docs/plans/step-4f-simplify.md, A1): every receipt to add whose pages all pass is added, the
 * others are counted as "Couldn't add" and their staging is deleted; nothing beyond the declared size is ever written.
 * A damaged copy of a receipt already on the phone changes nothing and is not counted as failed.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ArchiveRestoreDamageTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = MutableClock(Instant.parse("2026-11-01T10:00:00Z"))
    private val vault = ArchiveTestVault(context, clock)

    private val first = testArchiveReceipt(listOf("jpg" to jpegBytes(width = 81)))
    private val damaged = testArchiveReceipt(listOf("jpg" to noisyJpegBytes(), "png" to pngBytes(width = 82)))
    private val last = testArchiveReceipt(listOf("png" to pngBytes(width = 83), "jpg" to jpegBytes(width = 84)))
    private val receipts = listOf(first, damaged, last)

    @After
    fun tearDown() {
        vault.close()
    }

    private fun restoreItems(items: List<ZipItem>): RestoreSummary =
        vault.restore(vault.document("backup.zip", zipBytes(items)))

    private fun MutableList<ZipItem>.replaceEntry(receipt: TestArchiveReceipt, page: Int, bytes: ByteArray, stored: Boolean = true) {
        val i = indexOfFirst { it.name == entryName(receipt.receipt, page) }
        this[i] = ZipItem(this[i].name, bytes, stored)
    }

    private fun assertAdded(vararg added: TestArchiveReceipt) {
        added.forEach { r ->
            assertNotNull(vault.database.findReceiptByUuid(r.receipt.uuid))
            vault.pageFiles(r.receipt.uuid).forEachIndexed { i, file -> assertArrayEquals(r.images[i], file.readBytes()) }
        }
    }

    private fun assertNotAdded(vararg notAdded: TestArchiveReceipt) {
        notAdded.forEach { r ->
            assertNull(vault.database.findReceiptByUuid(r.receipt.uuid))
            assertFalse(vault.files.receiptDir(r.receipt.uuid).exists())
        }
        assertTrue(vault.stagingIsEmpty())
    }

    private fun assertSummary(added: Int, failed: Int, summary: RestoreSummary) {
        assertEquals(RestoreSummary(added = added, failed = failed), summary)
    }

    @Test
    fun aFlippedByteInOneImage() {
        val items = archiveItems(receipts)
        // STORED with a CRC-32 computed over the damaged bytes: only the SHA-256 can catch it.
        items.replaceEntry(damaged, 0, damaged.images[0].copyOf().also { it[500] = (it[500].toInt() xor 1).toByte() })

        assertSummary(added = 2, failed = 1, restoreItems(items))
        assertAdded(first, last)
        assertNotAdded(damaged)
    }

    @Test
    fun anImageWithABrokenZipCrc_isDamaged_andTheRestIsRead() {
        val bytes = zipBytes(archiveItems(receipts))
        // Flip one byte inside the STORED data of the damaged receipt's first image: its CRC-32 no longer matches.
        val name = entryName(damaged.receipt, 0)
        val header = String(bytes, Charsets.ISO_8859_1).indexOf(name)
        val data = header + name.length + 1000
        bytes[data] = (bytes[data].toInt() xor 0x55).toByte()

        assertSummary(added = 2, failed = 1, vault.restore(vault.document("backup.zip", bytes)))
        assertAdded(first, last)
        assertNotAdded(damaged)
    }

    @Test
    fun aDamagedOrMissingImageOfAReceiptAlreadyOnThePhone_changesNothing_andIsNotAFailure() {
        assertSummary(added = 3, failed = 0, restoreItems(archiveItems(receipts)))
        val rows = vault.snapshot()
        val listing = vault.fileListing()

        val flipped = archiveItems(receipts)
        flipped.replaceEntry(damaged, 0, damaged.images[0].copyOf().also { it[500] = (it[500].toInt() xor 1).toByte() })
        assertEquals(RestoreSummary(present = 3), restoreItems(flipped))

        val missing = archiveItems(receipts)
        missing.removeAt(missing.indexOfFirst { it.name == entryName(damaged.receipt, 1) })
        assertEquals(RestoreSummary(present = 3), restoreItems(missing))

        // A stream that breaks: the receipts after the break are on the phone too, so nothing failed.
        val longer = archiveItems(receipts)
        longer.replaceEntry(damaged, 0, damaged.images[0] + ByteArray(10_000) { 7 })
        assertEquals(RestoreSummary(present = 3), restoreItems(longer))

        assertEquals(rows, vault.snapshot())
        assertEquals(listing, vault.fileListing())
        assertTrue(vault.stagingIsEmpty())
    }

    @Test
    fun anImageShorterThanDeclared() {
        val items = archiveItems(receipts)
        items.replaceEntry(damaged, 1, damaged.images[1].copyOf(damaged.images[1].size - 1))

        assertSummary(added = 2, failed = 1, restoreItems(items))
        assertAdded(first, last)
        assertNotAdded(damaged)
    }

    @Test
    fun anImageLongerThanDeclared_stopsTheReadingAtOnce() {
        val items = archiveItems(receipts)
        items.replaceEntry(damaged, 0, damaged.images[0] + ByteArray(10_000) { 7 })

        // The reading stops inside the damaged receipt: the receipts before it are added, the ones after it are not.
        assertSummary(added = 1, failed = 2, restoreItems(items))
        assertAdded(first)
        assertNotAdded(damaged, last)
    }

    @Test
    fun anImageLongerThanDeclared_neverWritesMoreThanDeclared() {
        val items = archiveItems(listOf(damaged))
        items.replaceEntry(damaged, 0, damaged.images[0] + ByteArray(10_000) { 7 })
        val session = ArchiveReader().open(ByteArrayInputStream(zipBytes(items)))
        session.use {
            val entry = it.nextImage()!!
            val sink = ByteArrayOutputStream()
            assertThrows(ArchiveStreamBrokenException::class.java) { entry.read(sink) }
            assertEquals(damaged.images[0].size, sink.size())
            // Nothing more is read.
            assertNull(it.nextImage())
        }
    }

    @Test
    fun aMissingImageEntry() {
        val items = archiveItems(receipts)
        items.removeAt(items.indexOfFirst { it.name == entryName(damaged.receipt, 1) })

        assertSummary(added = 2, failed = 1, restoreItems(items))
        assertAdded(first, last)
        assertNotAdded(damaged)
    }

    @Test
    fun aDuplicateEntry() {
        val items = archiveItems(receipts)
        val name = entryName(damaged.receipt, 1)
        val i = items.indexOfFirst { it.name == name }
        // java.util.zip refuses to write a name twice: write a placeholder of the same length, then give its local
        // header (all a stream reader sees) the duplicate name.
        val placeholder = name.dropLast(1) + "X"
        items.add(i + 1, ZipItem(placeholder, items[i].bytes))
        val bytes = zipBytes(items)
        val at = String(bytes, Charsets.ISO_8859_1).indexOf(placeholder)
        name.toByteArray(Charsets.ISO_8859_1).copyInto(bytes, at)

        assertSummary(added = 2, failed = 1, vault.restore(vault.document("backup.zip", bytes)))
        assertAdded(first, last)
        assertNotAdded(damaged)
    }

    @Test
    fun pngBytesInAJpg() {
        val png = pngBytes(width = 85)
        val liar = testArchiveReceipt(listOf("jpg" to png))
        val items = archiveItems(listOf(first, liar, last))

        val summary = restoreItems(items)

        assertEquals(RestoreSummary(added = 2, failed = 1), summary)
        assertAdded(first, last)
        assertNotAdded(liar)
    }

    @Test
    fun aFileCutOffInTheImages_likeAnInterruptedExport() {
        val bytes = zipBytes(archiveItems(receipts))
        val name = entryName(damaged.receipt, 0)
        val cut = String(bytes, Charsets.ISO_8859_1).indexOf(name) + name.length + 2_000

        assertSummary(added = 1, failed = 2, vault.restore(vault.document("backup.zip", bytes.copyOf(cut))))
        assertAdded(first)
        assertNotAdded(damaged, last)
    }

    @Test
    fun pagesMayArriveInAnyOrder() {
        val items = archiveItems(receipts)
        // 1.jpg, then the other receipts, then 2.png of the damaged one: a re-zipped order.
        val page2 = items.removeAt(items.indexOfFirst { it.name == entryName(damaged.receipt, 1) })
        items.add(page2)

        assertEquals(3, restoreItems(items).added)
        assertAdded(first, damaged, last)
    }

    @Test
    fun aDeflatedImage_isAccepted() {
        val items = archiveItems(receipts)
        items.replaceEntry(damaged, 0, damaged.images[0], stored = false)

        assertEquals(3, restoreItems(items).added)
        assertAdded(first, damaged, last)
    }

    @Test
    fun aPageThisPhoneCannotReadTheHeaderOf_isRestoredAnyway() {
        // A valid PNG signature with garbage after it: the size, SHA-256 and format match, but the header check fails.
        val unreadable = pngSignatureWithGarbage()
        val kept = testArchiveReceipt(listOf("png" to unreadable))
        val summary = restoreItems(archiveItems(listOf(kept)))

        assertEquals(1, summary.added)
        val file = vault.pageFiles(kept.receipt.uuid).single()
        assertArrayEquals(unreadable, file.readBytes())
        // This phone cannot read its header, so the receipt screen shows "This page can't be shown" for it.
        assertFalse(ReceiptRepository.hasImageBounds(file))
    }

    @Test
    fun aReceiptWithoutPages_isAdded() {
        val empty = testArchiveReceipt(emptyList(), note = "Pages lost on the old phone")

        assertEquals(1, restoreItems(archiveItems(listOf(empty))).added)
        assertEquals("Pages lost on the old phone", vault.row(empty.receipt.uuid).note)
        assertTrue(vault.pageFiles(empty.receipt.uuid).isEmpty())
        assertTrue(vault.files.receiptDir(empty.receipt.uuid).isDirectory)
    }
}
