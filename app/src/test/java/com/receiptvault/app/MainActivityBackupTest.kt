package com.receiptvault.app

import android.app.Activity
import android.content.Intent
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.archive.ArchiveJobState
import com.receiptvault.app.testutil.BackupTestApp
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.noisyJpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.ui.backup.BackupTestTags
import com.receiptvault.app.ui.backup.RESTORE_MIME_TYPES
import com.receiptvault.app.ui.home.HomeTestTags
import java.io.FilterOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The backup flows in the real app (docs/plans/step-4-zip-export-restore.md, section 11): Backup → Back up → the save
 * screen's document → progress → "Backup saved" → OK; Backup → Restore → the open screen's document → the question
 * → Restore → the summary → the receipts in the list; a rotation during each dialog keeps it; a foreign file shows the
 * error dialog. Android's save and open screens do not exist under Robolectric, so their results are delivered to the
 * activity, as the photo picker's are in MainActivityTest.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = BackupTestApp::class)
class MainActivityBackupTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val app get() = composeRule.activity.application as BackupTestApp
    private val container get() = app.container
    private val release = CountDownLatch(1)

    @After
    fun tearDown() {
        release.countDown()
        app.docs.cleanUp()
    }

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun awaitHome() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        runBlocking { withTimeout(10_000) { container.databaseStatus.first { it == DatabaseStatus.READY } } }
    }

    private fun saveReceipt(vararg pages: ByteArray): String = runBlocking {
        val uris = pages.mapIndexed { i, bytes -> scannerOutputFile(composeRule.activity, "backup_flow_${System.nanoTime()}_$i.jpg", bytes) }
        container.receiptRepository.createReceipt(uris, ReceiptSource.SCAN)
    }

    /** Opens the list's Backup panel and taps its item [tag] ("Back up" or "Restore"). */
    private fun menu(tag: String): Intent {
        composeRule.onNodeWithTag(HomeTestTags.BACKUP).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(tag), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(tag).performClick()
        composeRule.waitForIdle()
        val started = shadowOf(composeRule.activity).nextStartedActivityForResult
        assertNotNull("A system screen must be started", started)
        return started.intent
    }

    private fun deliver(intent: Intent, name: String) {
        composeRule.runOnUiThread {
            shadowOf(composeRule.activity).receiveResult(intent, Activity.RESULT_OK, Intent().setData(app.docs.uri(name)))
        }
    }

    private fun awaitText(text: String) {
        composeRule.waitUntilExactlyOneExists(hasText(text, substring = true), timeoutMillis = 20_000)
    }

    private fun recreate() {
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()
    }

    @Test
    fun export_saveScreen_progress_saved_ok_andARotationKeepsEachDialog() {
        awaitHome()
        saveReceipt(noisyJpegBytes(), noisyJpegBytes())
        // Hold the export in its write step so its progress dialog can be seen.
        app.docs.wrapOutput = { out ->
            object : FilterOutputStream(out) {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    release.await(20, TimeUnit.SECONDS)
                    out.write(b, off, len)
                }
            }
        }

        val intent = menu(HomeTestTags.BACKUP_PANEL_BACK_UP)

        assertEquals(Intent.ACTION_CREATE_DOCUMENT, intent.action)
        assertEquals("application/zip", intent.type)
        val title = intent.getStringExtra(Intent.EXTRA_TITLE)!!
        assertTrue(title, Regex("receipt-vault-backup-\\d{4}-\\d{2}-\\d{2}-\\d{4}\\.zip").matches(title))
        deliver(intent, "backup.zip")

        composeRule.waitUntilExactlyOneExists(hasTestTag(BackupTestTags.PROGRESS), timeoutMillis = 10_000)
        awaitText(string(R.string.export_title))
        recreate()
        composeRule.waitUntilExactlyOneExists(hasTestTag(BackupTestTags.PROGRESS), timeoutMillis = 10_000)

        release.countDown()
        awaitText(string(R.string.export_done_title))
        awaitText("1 receipt, 2 pages")
        recreate()
        awaitText(string(R.string.export_done_title))
        composeRule.onNodeWithTag(BackupTestTags.OK).performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(BackupTestTags.DIALOG).fetchSemanticsNodes().isEmpty()
        }
        assertEquals(ArchiveJobState.Idle, container.archiveJobs.state.value)
        assertTrue(app.docs.file(app.docs.uri("backup.zip")).length() > 0)
    }

    @Test
    fun restore_openScreen_question_restore_summary_andTheReceiptsAreInTheList() {
        awaitHome()
        val kept = saveReceipt(jpegBytes(width = 40))
        val deleted = saveReceipt(jpegBytes(width = 41), jpegBytes(width = 42))
        val deletedBytes = runBlocking {
            val row = container.receiptRepository.observeReceiptList().first().single { it.uuid == deleted }
            container.database.receiptDao().observeReceiptWithPages(row.id).first()!!.pages.sortedBy { it.pageIndex }
                .map { container.receiptFiles.pageFile(deleted, it.fileName).readBytes() }
        }
        assertTrue(container.archiveJobs.startExport(app.docs.uri("backup.zip")))
        runBlocking { withTimeout(20_000) { container.archiveJobs.state.first { it is ArchiveJobState.ExportFinished } } }
        composeRule.onNodeWithTag(BackupTestTags.OK).performClick()
        // Delete one receipt permanently.
        runBlocking {
            val repo = container.receiptRepository
            val row = repo.observeReceiptList().first().single { it.uuid == deleted }
            repo.moveToTrash(row.id)
            val trashed = repo.observeTrash().first().single()
            repo.deletePermanently(listOf(com.receiptvault.app.data.TrashedRef(trashed.id, trashed.deletedAt)))
        }
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW).fetchSemanticsNodes().size == 1
        }

        val intent = menu(HomeTestTags.BACKUP_PANEL_RESTORE)

        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertArrayEquals(RESTORE_MIME_TYPES, intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES))
        deliver(intent, "backup.zip")

        awaitText(string(R.string.restore_confirm_title))
        awaitText("1 receipt is not on this phone and will be added.")
        recreate()
        awaitText(string(R.string.restore_confirm_title))
        composeRule.onNodeWithTag(BackupTestTags.RESTORE).performClick()

        awaitText(string(R.string.restore_done_title))
        awaitText("1 receipt added.")
        awaitText("1 already on this phone.")
        recreate()
        awaitText(string(R.string.restore_done_title))
        composeRule.onNodeWithTag(BackupTestTags.OK).performClick()

        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW).fetchSemanticsNodes().size == 2
        }
        composeRule.onAllNodesWithTag(BackupTestTags.DIALOG).assertCountEquals(0)
        val restored = runBlocking { container.receiptRepository.observeReceiptList().first() }
        assertEquals(setOf(kept, deleted), restored.map { it.uuid }.toSet())
        val row = restored.single { it.uuid == deleted }
        assertEquals(2, row.pageCount)
        val restoredBytes = runBlocking {
            container.database.receiptDao().observeReceiptWithPages(row.id).first()!!.pages.sortedBy { it.pageIndex }
                .map { container.receiptFiles.pageFile(deleted, it.fileName).readBytes() }
        }
        deletedBytes.zip(restoredBytes).forEach { (before, after) -> assertArrayEquals(before, after) }
    }

    @Test
    fun aForeignFile_showsTheErrorDialog_andNothingChanges() {
        awaitHome()
        saveReceipt(jpegBytes())
        app.docs.file(app.docs.uri("photos.zip")).writeBytes(ByteArray(500) { it.toByte() })

        val intent = menu(HomeTestTags.BACKUP_PANEL_RESTORE)
        deliver(intent, "photos.zip")

        awaitText(string(R.string.restore_error_title))
        awaitText(string(R.string.restore_error_not_backup))
        recreate()
        awaitText(string(R.string.restore_error_not_backup))
        composeRule.onNodeWithTag(BackupTestTags.OK).performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(BackupTestTags.DIALOG).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW).assertCountEquals(1)
    }

    @Test
    fun noAppToSaveOrOpenFiles_showsAMessage() {
        awaitHome()
        // Strict like a real phone: an intent that no app resolves throws ActivityNotFoundException.
        shadowOf(composeRule.activity.application).checkActivities(true)

        composeRule.onNodeWithTag(HomeTestTags.BACKUP).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.BACKUP_PANEL_BACK_UP), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(HomeTestTags.BACKUP_PANEL_BACK_UP).performClick()
        awaitText(string(R.string.export_picker_unavailable))
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(BackupTestTags.DIALOG).fetchSemanticsNodes().isEmpty()
        }
    }
}
