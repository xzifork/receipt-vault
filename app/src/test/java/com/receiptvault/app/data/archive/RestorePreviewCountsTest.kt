package com.receiptvault.app.data.archive

import android.app.Application
import android.content.Context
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
 * F4 (docs/plans/step-4b-ui-polish.md, sections 3 and 6.2): the restore question's counts. [ArchiveRestorer.check]
 * counts every receipt of the backup exactly once as to add, already on the phone or expired in the trash, so
 * `toAdd + present + expired == receiptCount`, with `differing` a part of `present`; and it writes nothing: the
 * database, every file below filesDir and the picked document stay exactly as they were.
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

    private fun assertAddsUp(preview: RestorePreview) {
        assertEquals(preview.receiptCount, preview.toAdd + preview.present + preview.expired)
        assertTrue(preview.differing <= preview.present)
    }

    /** Runs [check] on [vault] and asserts that the database, filesDir and the document are unchanged. */
    private fun checkWritesNothing(uri: android.net.Uri): RestorePreview {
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

    @Test
    fun toAdd_present_differing_andExpired_addUpToTheBackup_andNothingIsWritten() {
        val unchanged = vault.scan(jpegBytes(width = 20), note = "Kept as it is")
        val edited = vault.scan(jpegBytes(width = 21))
        val deleted = vault.scan(jpegBytes(width = 22), jpegBytes(width = 23))
        val expired = vault.scan(jpegBytes(width = 24))
        vault.moveToTrash(expired)
        val backup = vault.docs.uri("backup.zip")
        vault.export()
        // After the backup: one note edited, one receipt deleted permanently (to add again), the trashed one deleted
        // permanently too, and its 30 days in the backup's trash run out.
        clock.advance(Duration.ofMinutes(5))
        vault.note(edited, "Changed after the backup")
        vault.deletePermanently(deleted)
        vault.deletePermanently(expired)
        clock.advance(Duration.ofDays(31))
        assertEquals(setOf(unchanged, edited), vault.listUuids().toSet())

        val preview = checkWritesNothing(backup)

        assertEquals(4, preview.receiptCount)
        assertEquals(1, preview.toAdd)
        assertEquals(2, preview.present)
        assertEquals(1, preview.differing)
        assertEquals(1, preview.expired)
        assertAddsUp(preview)
        assertEquals((jpegBytes(width = 22).size + jpegBytes(width = 23).size).toLong(), preview.bytesNeeded)
    }

    @Test
    fun theVersion1Fixture_onAnEmptyPhone_isAllToAdd_andLaterItsTrashedReceiptExpires() {
        val uri = vault.document("format-v1.zip", fixture)

        val fresh = checkWritesNothing(uri)
        assertEquals(5, fresh.receiptCount)
        assertEquals(5, fresh.toAdd)
        assertEquals(0, fresh.present)
        assertEquals(0, fresh.differing)
        assertEquals(0, fresh.expired)
        assertAddsUp(fresh)

        // 30 days after the fixture's trashed receipt was moved there, it is no longer restored.
        clock.advance(Duration.ofDays(30))
        val later = checkWritesNothing(uri)
        assertEquals(5, later.receiptCount)
        assertEquals(4, later.toAdd)
        assertEquals(0, later.present)
        assertEquals(1, later.expired)
        assertAddsUp(later)
    }

    @Test
    fun theVersion1Fixture_afterItWasRestored_isAllPresent() {
        val uri = vault.document("format-v1.zip", fixture)
        val summary = vault.restore(uri)
        assertEquals(RestoreSummary.Outcome.FINISHED, summary.outcome)

        val preview = checkWritesNothing(uri)

        assertEquals(5, preview.receiptCount)
        assertEquals(0, preview.toAdd)
        assertEquals(5, preview.present)
        assertEquals(0, preview.differing)
        assertEquals(0, preview.expired)
        assertEquals(0L, preview.bytesNeeded)
        assertAddsUp(preview)
    }

    @Test
    fun aHandBuiltBackup_countsAReceiptOnThePhoneAsPresent_evenWhenItIsInTheTrashThere() {
        // On the phone, in its trash with its 30 days over (the purge has not run): present, never expired.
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

        assertEquals(4, preview.receiptCount)
        assertEquals(1, preview.present)
        assertEquals(1, preview.differing)
        assertEquals(1, preview.expired)
        assertEquals(2, preview.toAdd)
        assertAddsUp(preview)
    }
}
