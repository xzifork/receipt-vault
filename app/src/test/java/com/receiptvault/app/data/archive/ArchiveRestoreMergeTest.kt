package com.receiptvault.app.data.archive

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.TrashedRef
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.archiveItems
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pngBytes
import com.receiptvault.app.testutil.testArchiveReceipt
import com.receiptvault.app.testutil.zipBytes
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.runBlocking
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
 * Merge by uuid, the phone wins (docs/plans/step-4-zip-export-restore.md, section 5.4): restoring twice adds nothing the
 * second time; a receipt on the phone keeps every value and its trash state and counts as differing when it differs; a
 * receipt deleted permanently after the backup is added again; times in the future are restored as they are.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ArchiveRestoreMergeTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = MutableClock(Instant.parse("2026-11-01T10:00:00Z"))
    private val vault = ArchiveTestVault(context, clock)
    private val backup get() = vault.docs.uri("backup.zip")

    @After
    fun tearDown() {
        vault.close()
    }

    private fun threeReceipts(): List<String> {
        val a = vault.scan(jpegBytes(width = 31), note = "First")
        clock.advance(Duration.ofMinutes(1))
        val b = vault.scan(jpegBytes(width = 32), jpegBytes(width = 33))
        clock.advance(Duration.ofMinutes(1))
        val c = vault.import(pngBytes(width = 34))
        clock.advance(Duration.ofMinutes(1))
        vault.moveToTrash(c)
        clock.advance(Duration.ofMinutes(1))
        return listOf(a, b, c)
    }

    @Test
    fun restoringOntoThePhoneItCameFrom_changesNothing() {
        threeReceipts()
        vault.export()
        val rows = vault.snapshot()
        val listing = vault.fileListing()

        val summary = vault.restore(backup)

        assertEquals(RestoreSummary(RestoreSummary.Outcome.FINISHED, present = 3), summary)
        assertEquals(rows, vault.snapshot())
        assertEquals(listing, vault.fileListing())
    }

    @Test
    fun restoreTwice_theSecondAddsNothing() {
        threeReceipts()
        vault.export()
        vault.wipe()

        val first = vault.restore(backup)
        assertEquals(3, first.added)
        val rows = vault.snapshot()
        val listing = vault.fileListing()

        val second = vault.restore(backup)

        assertEquals(RestoreSummary(RestoreSummary.Outcome.FINISHED, present = 3), second)
        assertEquals(rows, vault.snapshot())
        assertEquals(listing, vault.fileListing())
        // The question already knew: nothing to add, nothing differs.
        val preview = vault.check(backup)
        assertEquals(0, preview.toAdd)
        assertEquals(0, preview.differing)
        assertEquals(0, preview.bytesNeeded)
    }

    @Test
    fun aDifferentNote_aMoveToTheTrash_andADeleteMarker_areKept_theFirstTwoCountAsDiffering() {
        val (a, b, c) = threeReceipts()
        vault.export()
        clock.advance(Duration.ofHours(1))
        vault.note(a, "Changed on the phone")
        vault.moveToTrash(b)
        // A delete marker next to an intact row (an interrupted delete that never reached the row).
        vault.files.writeDeleteMarker(c)
        val rows = vault.snapshot()
        val listing = vault.fileListing()

        val preview = vault.check(backup)
        assertEquals(0, preview.toAdd)
        assertEquals(2, preview.differing)

        val summary = vault.restore(backup)

        assertEquals(RestoreSummary(RestoreSummary.Outcome.FINISHED, present = 3, differing = 2), summary)
        // No column, no trash state, no file and no marker changed.
        assertEquals(rows, vault.snapshot())
        assertEquals(listing, vault.fileListing())
        assertTrue(vault.files.deleteMarker(c).isFile)
        assertEquals("Changed on the phone", vault.row(a).note)
        assertTrue(vault.row(b).deletedAt != null)
    }

    @Test
    fun aReceiptRestoredFromTheTrashOnThePhone_keepsItsPhoneState() {
        val (_, _, c) = threeReceipts()
        vault.export()
        runBlocking { vault.repository.restoreFromTrash(vault.row(c).id) }
        val rows = vault.snapshot()

        val summary = vault.restore(backup)

        assertEquals(1, summary.differing)
        assertEquals(rows, vault.snapshot())
        assertNull(vault.row(c).deletedAt)
    }

    @Test
    fun aReceiptDeletedPermanentlyAfterTheExport_isAddedAgainWithAllItsFiles() {
        val (_, b, _) = threeReceipts()
        val before = vault.snapshot()
        val bytes = vault.pageFiles(b).map { it.readBytes() }
        vault.export()
        vault.deletePermanently(b)
        assertFalse(vault.files.receiptDir(b).exists())

        val preview = vault.check(backup)
        assertEquals(1, preview.toAdd)
        assertEquals(bytes.sumOf { it.size.toLong() }, preview.bytesNeeded)

        val summary = vault.restore(backup)

        assertEquals(RestoreSummary(RestoreSummary.Outcome.FINISHED, added = 1, present = 2, planned = 1), summary)
        // The same values (it was added again, so its local row id is new and it comes last by id).
        assertEquals(before.sortedBy { it.entity.uuid }, vault.snapshot().sortedBy { it.entity.uuid })
        vault.pageFiles(b).map { it.readBytes() }.zip(bytes).forEach { (x, y) -> assertArrayEquals(y, x) }
    }

    @Test
    fun timesInTheFuture_areRestoredAsTheyAre_andTheTrashFloorFollowsThem() {
        val future = clock.millis() + Duration.ofDays(10).toMillis()
        val inTrash = testArchiveReceipt(
            listOf("jpg" to jpegBytes(width = 21)),
            capturedAtMillis = future,
            addedAtMillis = future + 1,
            updatedAtMillis = future + 2,
            deletedAtMillis = future + 3,
        )
        val active = testArchiveReceipt(
            listOf("png" to pngBytes(width = 22)),
            capturedAtMillis = future,
            addedAtMillis = future + 4,
            updatedAtMillis = future + 5,
        )
        val uri = vault.document("future.zip", zipBytes(archiveItems(listOf(inTrash, active))))

        val summary = vault.restore(uri)

        assertEquals(2, summary.added)
        assertEquals(1, summary.addedToTrash)
        val trashedRow = vault.row(inTrash.receipt.uuid)
        assertEquals(future, trashedRow.capturedAt)
        assertEquals(future + 1, trashedRow.addedAt)
        assertEquals(future + 2, trashedRow.updatedAt)
        assertEquals(future + 3, trashedRow.deletedAt)
        assertEquals(future + 5, vault.row(active.receipt.uuid).updatedAt)

        // A receipt moved to the trash afterwards gets at least the newest recorded time (the floor) ...
        val later = vault.scan(jpegBytes(width = 23))
        vault.moveToTrash(later)
        val laterDeletedAt = vault.row(later).deletedAt!!
        assertTrue(laterDeletedAt >= future + 5)
        // ... and "Delete permanently" works for it and for the restored one.
        runBlocking {
            val result = vault.repository.deletePermanently(
                listOf(TrashedRef(vault.row(later).id, laterDeletedAt), TrashedRef(trashedRow.id, future + 3)),
            )
            assertEquals(2, result.deleted)
        }
        assertFalse(vault.files.receiptDir(later).exists())
        assertFalse(vault.files.receiptDir(inTrash.receipt.uuid).exists())
    }
}
