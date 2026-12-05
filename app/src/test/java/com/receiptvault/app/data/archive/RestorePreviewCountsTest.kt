package com.receiptvault.app.data.archive

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.archiveItems
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.testArchiveReceipt
import com.receiptvault.app.testutil.zipBytes
import java.time.Duration
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The import's preview (docs/plans/step-4f-simplify.md, B1): [ArchiveRestorer.check] counts the receipts the import will
 * add (also those going into the trash) and those already on this phone, exactly as the import's result later counts
 * them; receipts whose 30 days in the file's trash are over are in neither. It writes nothing: the database, every file
 * below filesDir and the picked document stay exactly as they were.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class RestorePreviewCountsTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = MutableClock(Instant.parse("2026-11-25T14:00:00Z"))
    private val vault = ArchiveTestVault(context, clock)

    @After
    fun tearDown() {
        vault.close()
    }

    private val fixture: ByteArray by lazy {
        checkNotNull(javaClass.classLoader!!.getResourceAsStream("archives/format-v1.zip")) { "Missing format-v1.zip" }
            .use { it.readBytes() }
    }

    /** Runs [ArchiveTestVault.check] and asserts that the database, filesDir and the document are unchanged. */
    private fun checkWritesNothing(uri: Uri): RestorePreview {
        val rows = vault.snapshot()
        val files = vault.fileListing()
        val document = vault.docs.file(uri).readBytes()
        val outputOpens = vault.docs.outputOpens

        val preview = vault.check(uri)

        assertEquals(rows, vault.snapshot())
        assertEquals(files, vault.fileListing())
        assertTrue(document.contentEquals(vault.docs.file(uri).readBytes()))
        assertEquals(outputOpens, vault.docs.outputOpens)
        assertTrue(vault.stagingIsEmpty())
        return preview
    }

    /** The import's result counts what the preview said. */
    private fun assertImportMatches(preview: RestorePreview, uri: Uri): RestoreSummary {
        val summary = vault.restore(uri)
        assertEquals(preview.toAdd, summary.added)
        assertEquals(preview.present, summary.present)
        assertEquals(0, summary.failed)
        return summary
    }

    @Test
    fun addsAndAlreadyHere_matchTheImport_andAnExpiredTrashReceiptIsNotCounted() {
        val unchanged = vault.scan(jpegBytes(width = 20), note = "Kept as it is")
        val edited = vault.scan(jpegBytes(width = 21))
        val deleted = vault.scan(jpegBytes(width = 22), jpegBytes(width = 23))
        val expired = vault.scan(jpegBytes(width = 24))
        vault.moveToTrash(expired)
        val backup = vault.docs.uri("backup.zip")
        val exported = vault.export()
        // After the export: one note edited, one receipt deleted permanently (to add again), the trashed one deleted
        // permanently too, and its 30 days in the file's trash run out.
        clock.advance(Duration.ofMinutes(5))
        vault.note(edited, "Changed after the export")
        vault.deletePermanently(deleted)
        vault.deletePermanently(expired)
        clock.advance(Duration.ofDays(31))
        assertEquals(setOf(unchanged, edited), vault.listUuids().toSet())

        val preview = checkWritesNothing(backup)

        assertEquals(RestorePreview(preview.exportedAt, toAdd = 1, present = 2), preview)
        assertEquals(4, exported.receiptCount)
        assertImportMatches(preview, backup)
    }

    @Test
    fun aReceiptInTheFilesTrash_isCountedAsAnAddition() {
        val trashed = vault.scan(jpegBytes(width = 25))
        vault.moveToTrash(trashed)
        vault.export()
        vault.wipe()

        val preview = checkWritesNothing(vault.docs.uri("backup.zip"))

        assertEquals(1, preview.toAdd)
        assertEquals(0, preview.present)
        assertEquals(1, assertImportMatches(preview, vault.docs.uri("backup.zip")).addedToTrash)
        assertEquals(listOf(trashed), vault.trashUuids())
    }

    @Test
    fun theVersion1Fixture_showsItsExportTime_andLaterItsTrashedReceiptIsNoLongerCounted() {
        val uri = vault.document("format-v1.zip", fixture)

        val fresh = checkWritesNothing(uri)
        assertEquals(TimeCodec.ParsedTime(Instant.parse("2026-11-20T16:00:00Z").toEpochMilli(), 345), fresh.exportedAt)
        assertEquals(5, fresh.toAdd)
        assertEquals(0, fresh.present)

        // 30 days after the fixture's trashed receipt was moved there, it is no longer added.
        clock.advance(Duration.ofDays(30))
        val later = checkWritesNothing(uri)
        assertEquals(4, later.toAdd)
        assertEquals(0, later.present)
        assertImportMatches(later, uri)
    }

    @Test
    fun theSameFileAgain_hasNothingToAdd() {
        val uri = vault.document("format-v1.zip", fixture)
        assertEquals(RestoreSummary(added = 5, addedToTrash = 1), vault.restore(uri))

        val preview = checkWritesNothing(uri)

        assertEquals(0, preview.toAdd)
        assertEquals(5, preview.present)
        assertImportMatches(preview, uri)
    }

    @Test
    fun aReceiptOnThePhone_isAlreadyHere_evenWhenItIsInTheTrashThere() {
        // On the phone, in its trash with its 30 days over (the purge has not run): already here, never expired.
        val onPhone = vault.scan(jpegBytes(width = 30))
        vault.moveToTrash(onPhone)
        val phoneRow = vault.row(onPhone)
        clock.advance(Duration.ofDays(40))
        val now = clock.instant().toEpochMilli()
        val receipts = listOf(
            testArchiveReceipt(
                listOf("jpg" to vault.pageFiles(onPhone).single().readBytes()),
                uuid = onPhone,
                capturedAtMillis = phoneRow.capturedAt,
                deletedAtMillis = phoneRow.deletedAt,
            ),
            testArchiveReceipt(listOf("jpg" to jpegBytes(width = 31)), deletedAtMillis = now - Duration.ofDays(31).toMillis()),
            testArchiveReceipt(listOf("jpg" to jpegBytes(width = 32)), deletedAtMillis = now - Duration.ofDays(29).toMillis()),
            testArchiveReceipt(listOf("jpg" to jpegBytes(width = 33))),
        )
        val uri = vault.document("hand-built.zip", zipBytes(archiveItems(receipts)))

        val preview = checkWritesNothing(uri)

        assertEquals(1, preview.present)
        assertEquals(2, preview.toAdd)
        assertImportMatches(preview, uri)
    }
}
