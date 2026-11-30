package com.receiptvault.app

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performTouchInput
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
import com.receiptvault.app.ui.components.DialogTestTags
import com.receiptvault.app.ui.components.StatRowsTestTags
import com.receiptvault.app.ui.detail.ReceiptDetailTestTags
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The backup flows in the real app (docs/plans/step-4-zip-export-restore.md, section 11; docs/plans/step-4b-ui-polish.md,
 * sections 2.1 and 6.2): Backup → Back up → the save screen's document → progress → "Backup saved and checked" → Done;
 * Backup → Restore → the open screen's document → the question → Restore → the result → the receipts in the list; a
 * rotation keeps each state of the job surface; a foreign file shows the error. The job surface covers the app: touches
 * and TalkBack do not reach the screens beneath, and Back, dispatched through the activity's real
 * OnBackPressedDispatcher (as Navigation 3 receives it), neither leaves the app from the list nor pops a receipt
 * screen; on the question it cancels. F3: no app to save or open files is a dialog with OK that survives recreation.
 * Android's save and open screens do not exist under Robolectric, so their results are delivered to the activity, as
 * the photo picker's are in MainActivityTest.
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

    /** Waits for the result row "[label] … [value]" of the job surface. */
    private fun awaitRow(label: String, value: String) {
        composeRule.waitUntilExactlyOneExists(
            hasTestTag(StatRowsTestTags.ROW) and hasText(label) and hasText(value),
            timeoutMillis = 20_000,
        )
    }

    private fun awaitSurfaceGone() {
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(BackupTestTags.SURFACE).fetchSemanticsNodes().isEmpty()
        }
    }

    /** Back as Navigation 3 receives it: through the activity's real OnBackPressedDispatcher. */
    private fun dispatchBack() {
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    private fun assertStillInTheApp() {
        assertFalse("Back finished the activity", composeRule.activity.isFinishing)
        assertFalse("Back moved the task to the background", shadowOf(composeRule.activity).isTaskMovedToBack)
    }

    /** Whether any view of the activity keeps the screen on. */
    private fun screenKeptOn(): Boolean {
        fun any(view: View): Boolean =
            view.keepScreenOn || (view is ViewGroup && (0 until view.childCount).any { any(view.getChildAt(it)) })
        return any(composeRule.activity.window.decorView)
    }

    /** Holds every export in its write step until [release]. */
    private fun holdExports() {
        app.docs.wrapOutput = { out ->
            object : FilterOutputStream(out) {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    release.await(20, TimeUnit.SECONDS)
                    out.write(b, off, len)
                }
            }
        }
    }

    /** Starts a held export directly and waits until the surface shows its progress. */
    private fun startHeldExport() {
        holdExports()
        assertTrue(container.archiveJobs.startExport(app.docs.uri("backup.zip")))
        composeRule.waitUntilExactlyOneExists(hasTestTag(BackupTestTags.PROGRESS), timeoutMillis = 10_000)
    }

    /** Lets the held export finish and waits for its result. */
    private fun finishHeldExport() {
        release.countDown()
        awaitText(string(R.string.export_done_title))
    }

    private fun boundsOf(tag: String): Rect = composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    /**
     * A point inside [target] that lies outside [avoid] (the surface's own button there), so a click on it can only
     * reach the list beneath, never an action of the surface.
     */
    private fun pointInside(target: Rect, avoid: Rect): Offset {
        val inset = 2f
        val candidates = listOf(
            target.center,
            Offset(target.right - inset, target.center.y),
            Offset(target.left + inset, target.center.y),
            Offset(target.center.x, target.bottom - inset),
            Offset(target.right - inset, target.bottom - inset),
            Offset(target.center.x, target.top + inset),
        )
        return checkNotNull(candidates.firstOrNull { !avoid.contains(it) }) { "No point of $target outside $avoid" }
    }

    @Test
    fun export_saveScreen_progress_saved_done_andARotationKeepsEachState() {
        awaitHome()
        saveReceipt(noisyJpegBytes(), noisyJpegBytes())
        // Hold the export in its write step so its progress can be seen.
        holdExports()

        val intent = menu(HomeTestTags.BACKUP_PANEL_BACK_UP)

        assertEquals(Intent.ACTION_CREATE_DOCUMENT, intent.action)
        assertEquals("application/zip", intent.type)
        val title = intent.getStringExtra(Intent.EXTRA_TITLE)!!
        assertTrue(title, Regex("receipt-vault-backup-\\d{4}-\\d{2}-\\d{2}-\\d{4}\\.zip").matches(title))
        deliver(intent, "backup.zip")

        composeRule.waitUntilExactlyOneExists(hasTestTag(BackupTestTags.PROGRESS), timeoutMillis = 10_000)
        awaitText(string(R.string.export_title))
        assertTrue("The screen is kept on while the export runs", screenKeptOn())
        recreate()
        composeRule.waitUntilExactlyOneExists(hasTestTag(BackupTestTags.PROGRESS), timeoutMillis = 10_000)
        assertTrue(screenKeptOn())

        release.countDown()
        awaitText(string(R.string.export_done_title))
        awaitRow(string(R.string.stat_receipts), "1")
        awaitRow(string(R.string.stat_pages), "2")
        assertFalse("A result does not keep the screen on", screenKeptOn())
        recreate()
        awaitText(string(R.string.export_done_title))
        composeRule.onNodeWithTag(BackupTestTags.OK).assertTextEquals(string(R.string.backup_done)).performClick()
        awaitSurfaceGone()
        assertEquals(ArchiveJobState.Idle, container.archiveJobs.state.value)
        assertTrue(app.docs.file(app.docs.uri("backup.zip")).length() > 0)
        assertFalse(screenKeptOn())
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
        awaitSurfaceGone()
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
        // F4: 1 to add + 1 already here = the backup's 2.
        awaitRow(string(R.string.stat_in_backup), "2")
        awaitRow(string(R.string.stat_to_add), "1")
        awaitRow(string(R.string.stat_present), "1")
        recreate()
        awaitText(string(R.string.restore_confirm_title))
        awaitRow(string(R.string.stat_to_add), "1")
        composeRule.onNodeWithTag(BackupTestTags.RESTORE).performClick()

        awaitText(string(R.string.restore_done_title))
        awaitRow(string(R.string.stat_added), "1")
        awaitRow(string(R.string.stat_present), "1")
        recreate()
        awaitText(string(R.string.restore_done_title))
        composeRule.onNodeWithTag(BackupTestTags.OK).performClick()

        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW).fetchSemanticsNodes().size == 2
        }
        composeRule.onAllNodesWithTag(BackupTestTags.SURFACE).assertCountEquals(0)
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
        composeRule.onNodeWithTag(BackupTestTags.PROBLEM_CODE).assertTextEquals("Problem code restore-not-backup")
        composeRule.onNodeWithTag(BackupTestTags.OK).performClick()
        awaitSurfaceGone()
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW).assertCountEquals(1)
    }

    @Test
    fun noAppToSaveOrOpenFiles_isADialogWithOk_thatSurvivesRecreation() {
        awaitHome()
        // Strict like a real phone: an intent that no app resolves throws ActivityNotFoundException.
        shadowOf(composeRule.activity.application).checkActivities(true)

        composeRule.onNodeWithTag(HomeTestTags.BACKUP).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.BACKUP_PANEL_BACK_UP), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(HomeTestTags.BACKUP_PANEL_BACK_UP).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(BackupTestTags.SAVE_PICKER_UNAVAILABLE), timeoutMillis = 10_000)
        awaitText(string(R.string.export_picker_unavailable_title))
        awaitText(string(R.string.export_picker_unavailable_message))
        composeRule.onAllNodesWithTag(BackupTestTags.SURFACE).assertCountEquals(0)
        recreate()
        composeRule.waitUntilExactlyOneExists(hasTestTag(BackupTestTags.SAVE_PICKER_UNAVAILABLE), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(DialogTestTags.OK).performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(BackupTestTags.SAVE_PICKER_UNAVAILABLE).fetchSemanticsNodes().isEmpty()
        }
        // No short message either: the dialog was the only report.
        composeRule.onAllNodesWithText(string(R.string.export_picker_unavailable_title)).assertCountEquals(0)

        composeRule.onNodeWithTag(HomeTestTags.BACKUP).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.BACKUP_PANEL_RESTORE), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(HomeTestTags.BACKUP_PANEL_RESTORE).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(BackupTestTags.OPEN_PICKER_UNAVAILABLE), timeoutMillis = 10_000)
        awaitText(string(R.string.restore_picker_unavailable_title))
        recreate()
        composeRule.waitUntilExactlyOneExists(hasTestTag(BackupTestTags.OPEN_PICKER_UNAVAILABLE), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(DialogTestTags.OK).performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(BackupTestTags.OPEN_PICKER_UNAVAILABLE).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onAllNodesWithText(string(R.string.restore_picker_unavailable_title)).assertCountEquals(0)
    }

    @Test
    fun whileAJobRuns_touchesAndTalkBackDoNotReachTheList_andBackStaysInTheApp() {
        awaitHome()
        saveReceipt(jpegBytes())
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        val scan = boundsOf(HomeTestTags.SCAN_FAB)
        val row = boundsOf(HomeTestTags.RECEIPT_ROW).center
        val backup = boundsOf(HomeTestTags.BACKUP).center

        startHeldExport()
        // Scan lies under the surface's full-width Cancel: tap the part of Scan that Cancel does not cover.
        val scanPoint = pointInside(scan, avoid = boundsOf(BackupTestTags.CANCEL))

        // Taps where Scan, a receipt row and Backup are, and a swipe over the list, do nothing: no scan hint (this is
        // the first scan), no scanner, no receipt screen, no Backup panel, and the job runs on.
        composeRule.onRoot().performTouchInput {
            click(scanPoint)
            click(row)
            click(backup)
            swipeUp()
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_HINT).assertCountEquals(0)
        composeRule.onAllNodesWithTag(HomeTestTags.BACKUP_PANEL).assertCountEquals(0)
        assertNull(shadowOf(composeRule.activity).nextStartedActivityForResult)
        assertTrue(container.archiveJobs.state.value is ArchiveJobState.Exporting)
        // The list is not in the accessibility tree while the surface covers it (the merged tree, like TalkBack's,
        // leaves out what clearAndSetSemantics replaced).
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_FAB).assertCountEquals(0)
        composeRule.onAllNodesWithTag(HomeTestTags.IMPORT).assertCountEquals(0)
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW).assertCountEquals(0)
        composeRule.onAllNodesWithTag(HomeTestTags.BACKUP).assertCountEquals(0)

        // Back on the list (a back stack of one entry) while running: the app stays, the job runs on.
        dispatchBack()
        assertStillInTheApp()
        composeRule.onNodeWithTag(BackupTestTags.SURFACE).assertIsDisplayed()
        assertTrue(container.archiveJobs.state.value is ArchiveJobState.Exporting)

        // And on its result.
        finishHeldExport()
        dispatchBack()
        assertStillInTheApp()
        composeRule.onNodeWithTag(BackupTestTags.OK).assertIsDisplayed().performClick()
        awaitSurfaceGone()

        // The list is back, nothing opened meanwhile, and the same tap now reaches Scan (the point was on it).
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_ROW).assertIsDisplayed()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SCREEN).assertCountEquals(0)
        composeRule.onRoot().performTouchInput { click(scanPoint) }
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_HINT), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(HomeTestTags.SCAN_HINT_NOT_NOW).performClick()
        composeRule.waitUntil(10_000) { composeRule.onAllNodesWithTag(HomeTestTags.SCAN_HINT).fetchSemanticsNodes().isEmpty() }

        // Without the surface, the same Back leaves the list (so the checks above can tell).
        dispatchBack()
        assertTrue(composeRule.activity.isFinishing || shadowOf(composeRule.activity).isTaskMovedToBack)
    }

    @Test
    fun backOnTheRestoreQuestion_cancelsIt_andStaysInTheApp() {
        awaitHome()
        saveReceipt(jpegBytes())
        assertTrue(container.archiveJobs.startExport(app.docs.uri("backup.zip")))
        awaitText(string(R.string.export_done_title))
        composeRule.onNodeWithTag(BackupTestTags.OK).performClick()
        awaitSurfaceGone()
        assertTrue(container.archiveJobs.checkRestore(app.docs.uri("backup.zip")))
        awaitText(string(R.string.restore_confirm_title))
        awaitRow(string(R.string.stat_present), "1")

        dispatchBack()

        assertStillInTheApp()
        awaitSurfaceGone()
        assertEquals(ArchiveJobState.Idle, container.archiveJobs.state.value)
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_ROW).assertIsDisplayed()
    }

    @Test
    fun overAReceiptScreen_backDoesNotPopIt() {
        awaitHome()
        saveReceipt(jpegBytes())
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_ROW).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SCREEN), timeoutMillis = 10_000)

        startHeldExport()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SCREEN).assertCountEquals(0)
        dispatchBack()
        dispatchBack()
        assertStillInTheApp()
        finishHeldExport()
        composeRule.onNodeWithTag(BackupTestTags.OK).performClick()
        awaitSurfaceGone()

        // Still on the receipt; Back now closes it as usual.
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SCREEN).assertIsDisplayed()
        dispatchBack()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SCREEN).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_ROW).assertIsDisplayed()
        assertStillInTheApp()
    }

    @Test
    fun aDoubleTapOnDone_neverReachesTheCaptureBarBeneathIt() {
        awaitHome()
        saveReceipt(jpegBytes())
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        val captureBar = listOf(boundsOf(HomeTestTags.SCAN_FAB), boundsOf(HomeTestTags.IMPORT))
        startHeldExport()
        finishHeldExport()
        val done = boundsOf(BackupTestTags.OK)
        // Where Done and Scan or Import overlap: the second tap lands on the capture bar once the surface is gone.
        val point = captureBar.map { it.intersect(done) }.first { !it.isEmpty }.center

        composeRule.mainClock.autoAdvance = false
        composeRule.onRoot().performTouchInput { click(point) }
        repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
        composeRule.onAllNodesWithTag(BackupTestTags.SURFACE).assertCountEquals(0)
        composeRule.onRoot().performTouchInput { click(point) }
        repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()

        assertEquals(ArchiveJobState.Idle, container.archiveJobs.state.value)
        // Neither the scan hint (this is the first scan), nor the scanner, nor the photo picker.
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_HINT).assertCountEquals(0)
        assertNull(shadowOf(composeRule.activity).nextStartedActivityForResult)

        // A deliberate tap a moment later reaches the capture bar as usual.
        composeRule.onRoot().performTouchInput { click(point) }
        composeRule.waitForIdle()
        val reached = composeRule.onAllNodesWithTag(HomeTestTags.SCAN_HINT).fetchSemanticsNodes().isNotEmpty() ||
            shadowOf(composeRule.activity).nextStartedActivityForResult != null
        assertTrue("The tap reached Scan or Import", reached)
    }
}
