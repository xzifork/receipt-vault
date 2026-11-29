package com.receiptvault.app.data.archive

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.TestArchiveReceipt
import com.receiptvault.app.testutil.archiveItems
import com.receiptvault.app.testutil.entryName
import com.receiptvault.app.testutil.filesBelow
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.noisyJpegBytes
import com.receiptvault.app.testutil.pngBytes
import com.receiptvault.app.testutil.randomUuid
import com.receiptvault.app.testutil.zipBytes
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Restore repairs a page of a receipt on the phone (same uuid and page id) whose file is missing or whose SHA-256 differs
 * from the backup's, with the backup's verified copy (owner decision; docs/plans/step-4-zip-export-restore.md, section
 * 5.6). Nothing else of the receipt changes; a page whose backup copy is damaged is not repaired; pages only one side has
 * are left alone.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ArchiveRestoreRepairTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = MutableClock(Instant.parse("2026-11-01T10:00:00Z"))
    private val vault = ArchiveTestVault(context, clock)
    private val backup get() = vault.docs.uri("backup.zip")

    @After
    fun tearDown() {
        vault.close()
    }

    /** A receipt with three pages, exported; returns its uuid and the original page bytes. */
    private fun exported(): Pair<String, List<ByteArray>> {
        val uuid = vault.scan(noisyJpegBytes(), jpegBytes(width = 51), jpegBytes(width = 52))
        val bytes = vault.pageFiles(uuid).map { it.readBytes() }
        vault.export()
        return uuid to bytes
    }

    private fun flipByte(file: File) {
        val bytes = file.readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 0x01).toByte()
        file.writeBytes(bytes)
    }

    private fun fileKey(file: File): Any? = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).fileKey()

    private fun assertRepaired(summary: RestoreSummary, pages: Int) {
        assertEquals(RestoreSummary(RestoreSummary.Outcome.FINISHED, present = 1, repairedPages = pages), summary)
    }

    @Test
    fun aMissingPageFile_isReplacedByteForByte() {
        val (uuid, bytes) = exported()
        val rows = vault.snapshot().map { it.entity }
        assertTrue(vault.pageFiles(uuid)[1].delete())

        assertRepaired(vault.restore(backup), pages = 1)

        assertArrayEquals(bytes[1], vault.pageFiles(uuid)[1].readBytes())
        assertEquals(rows, vault.snapshot().map { it.entity })
        assertTrue(vault.stagingIsEmpty())
    }

    @Test
    fun aPageFileWithOneFlippedByte_isReplaced() {
        val (uuid, bytes) = exported()
        flipByte(vault.pageFiles(uuid)[0])

        assertRepaired(vault.restore(backup), pages = 1)

        assertArrayEquals(bytes[0], vault.pageFiles(uuid)[0].readBytes())
    }

    @Test
    fun theWholeReceiptDirectoryMissing_isRecreatedAndRepaired() {
        val (uuid, bytes) = exported()
        assertTrue(vault.files.receiptDir(uuid).deleteRecursively())

        assertRepaired(vault.restore(backup), pages = 3)

        vault.pageFiles(uuid).forEachIndexed { i, file -> assertArrayEquals(bytes[i], file.readBytes()) }
        assertEquals(3, vault.files.receiptDir(uuid).list()!!.size)
    }

    @Test
    fun anIntactPage_isNotRewritten() {
        val (uuid, _) = exported()
        val files = vault.pageFiles(uuid)
        assertTrue(files[2].delete())
        val oldTime = 1_600_000_000_000L
        files[0].setLastModified(oldTime)
        val key = fileKey(files[0])

        assertRepaired(vault.restore(backup), pages = 1)

        // Same file (inode), never touched.
        assertEquals(oldTime, files[0].lastModified())
        assertEquals(key, fileKey(files[0]))
    }

    @Test
    fun aDamagedBackupCopy_leavesThePhonesFileUntouched_andCountsAsNotRestored() {
        val (uuid, bytes) = exported()
        val phoneFile = vault.pageFiles(uuid)[1]
        flipByte(phoneFile)
        val damagedOnPhone = phoneFile.readBytes()
        // The same backup, but its copy of page 2 is damaged too.
        val index = ArchiveReader().open(vault.docs.file(backup).inputStream()).use { it.index }
        val receipt = TestArchiveReceipt(index.receipts.single(), bytes)
        val items = archiveItems(listOf(receipt))
        val page2 = items.indexOfFirst { it.name == entryName(receipt.receipt, 1) }
        val copy = items[page2].bytes.copyOf().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 0x01).toByte() }
        items[page2] = com.receiptvault.app.testutil.ZipItem(items[page2].name, copy)
        val damaged = vault.document("damaged.zip", zipBytes(items))

        val summary = vault.restore(damaged)

        assertEquals(RestoreSummary(RestoreSummary.Outcome.FINISHED, present = 1, failed = 1), summary)
        assertArrayEquals(damagedOnPhone, phoneFile.readBytes())
        assertTrue(vault.stagingIsEmpty())
    }

    @Test
    fun aBackupCutOffInsideANeededRepair_countsItAsNotRestored_andLeavesNoPart() {
        val (uuid, _) = exported()
        val phoneFile = vault.pageFiles(uuid)[0]
        flipByte(phoneFile)
        val damagedOnPhone = phoneFile.readBytes()
        // Cut the backup inside page 1 (the large one), as an interrupted export leaves it.
        val bytes = vault.docs.file(backup).readBytes()
        val name = "receipts/$uuid/1.jpg"
        val cut = String(bytes, Charsets.ISO_8859_1).indexOf(name) + name.length + 5_000
        val truncated = vault.document("truncated.zip", bytes.copyOf(cut))

        val summary = vault.restore(truncated)

        assertEquals(RestoreSummary(RestoreSummary.Outcome.FINISHED, present = 1, failed = 1), summary)
        assertArrayEquals(damagedOnPhone, phoneFile.readBytes())
        assertTrue(vault.stagingIsEmpty())
    }

    @Test
    fun aPageOnlyOneSideHas_isLeftAlone() {
        val uuid = vault.scan(jpegBytes(width = 61), jpegBytes(width = 62))
        val phonePages = vault.pageFiles(uuid)
        // The backup lists page 1 (same id) and a page the phone does not have; not the phone's page 2.
        val newPage = pngBytes(width = 63)
        val receipt = com.receiptvault.app.testutil.testArchiveReceipt(
            listOf("jpg" to phonePages[0].readBytes(), "png" to newPage),
            uuid = uuid,
            pageIds = listOf(phonePages[0].name.substringBeforeLast('.'), randomUuid()),
        )
        flipByte(phonePages[1])
        val damagedPage2 = phonePages[1].readBytes()
        val listing = vault.fileListing()
        val uri = vault.document("other.zip", zipBytes(archiveItems(listOf(receipt))))

        val summary = vault.restore(uri)

        // The page lists differ, so the receipt differs; nothing is repaired or added.
        assertEquals(RestoreSummary(RestoreSummary.Outcome.FINISHED, present = 1, differing = 1), summary)
        assertEquals(listing, vault.fileListing())
        assertArrayEquals(damagedPage2, phonePages[1].readBytes())
    }

    @Test
    fun aReceiptInTheTrashOrWithADeleteMarker_isRepaired_andNothingElseChanges() {
        val (uuid, bytes) = exported()
        vault.moveToTrash(uuid)
        vault.files.writeDeleteMarker(uuid)
        val rows = vault.snapshot().map { it.entity }
        assertTrue(vault.pageFiles(uuid)[2].delete())

        // Moved to the trash after the backup was made: it differs, and its trash state is kept.
        assertEquals(
            RestoreSummary(RestoreSummary.Outcome.FINISHED, present = 1, repairedPages = 1, differing = 1),
            vault.restore(backup),
        )

        assertArrayEquals(bytes[2], vault.pageFiles(uuid)[2].readBytes())
        assertEquals(rows, vault.snapshot().map { it.entity })
        assertTrue(vault.files.deleteMarker(uuid).isFile)
    }

    @Test
    fun aReceiptDeletedPermanentlyBetweenPhaseAAndPhaseB_getsNothingWritten() {
        val (uuid, _) = exported()
        assertTrue(vault.pageFiles(uuid)[0].delete())
        vault.beforePhaseB = { vault.deletePermanently(uuid) }

        val summary = vault.restore(backup)

        assertEquals(RestoreSummary(RestoreSummary.Outcome.FINISHED, failed = 1), summary)
        assertFalse(vault.files.receiptDir(uuid).exists())
        assertTrue(vault.stagingIsEmpty())
        // Restoring again adds it.
        vault.beforePhaseB = {}
        assertEquals(1, vault.restore(backup).added)
    }

    @Test
    fun aFailureBetweenStagingAndTheRename_leavesThePhonesFileUnchanged_andStagingIsWipedAtTheNextStart() {
        val (uuid, _) = exported()
        val phoneFile = vault.pageFiles(uuid)[1]
        flipByte(phoneFile)
        val before = phoneFile.readBytes()
        vault.beforeReplacePage = { _, _ -> throw IllegalStateException("crash before the rename") }

        val summary = vault.restore(backup)

        assertEquals(RestoreSummary(RestoreSummary.Outcome.FINISHED, present = 1, failed = 1), summary)
        assertArrayEquals(before, phoneFile.readBytes())
        // The next start wipes staging (the restore itself already cleaned up).
        vault.files.wipeStaging()
        assertTrue(filesBelow(vault.files.stagingRoot).isEmpty())
    }

    @Test
    fun replacePageFile_renamesTheStagedFileOverTheOldOne() {
        val uuid = randomUuid()
        val name = "${randomUuid()}.jpg"
        val target = vault.files.pageFile(uuid, name).apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val staged = vault.files.stagingPageFile(uuid, name).apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(4, 5, 6, 7))
        }
        val stagedKey = fileKey(staged)
        val oldKey = fileKey(target)

        vault.files.replacePageFile(uuid, name)

        assertArrayEquals(byteArrayOf(4, 5, 6, 7), target.readBytes())
        assertFalse(staged.exists())
        // A rename (the staged file's inode is now the page), not a copy into the old file.
        assertEquals(stagedKey, fileKey(target))
        assertNotEquals(oldKey, fileKey(target))
    }
}
