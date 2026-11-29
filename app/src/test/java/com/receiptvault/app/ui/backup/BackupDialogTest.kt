package com.receiptvault.app.ui.backup

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertCountEquals
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.archive.RestoreRefusal
import com.receiptvault.app.data.archive.RestoreSummary
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The stateless [BackupDialog]: each state's texts and buttons, its callbacks, and when it keeps the screen on. */
@RunWith(AndroidJUnit4::class)
class BackupDialogTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var cancels = 0
    private var restores = 0
    private var dismissals = 0
    private var oks = 0

    private var state: BackupDialogState? by mutableStateOf(null)

    private fun show(initial: BackupDialogState?) {
        state = initial
        composeRule.setContent {
            ReceiptVaultTheme {
                state?.let {
                    BackupDialog(
                        state = it,
                        onCancel = { cancels++ },
                        onRestore = { restores++ },
                        onDismissQuestion = {
                            dismissals++
                            state = null
                        },
                        onOk = { oks++ },
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun assertText(text: String) = composeRule.onNode(hasText(text, substring = true)).assertIsDisplayed()

    /** Whether any view of the activity keeps the screen on. */
    private fun screenKeptOn(): Boolean {
        fun any(view: View): Boolean =
            view.keepScreenOn || (view is ViewGroup && (0 until view.childCount).any { any(view.getChildAt(it)) })
        return any(composeRule.activity.window.decorView)
    }

    private val exportProgress = BackupDialogState.Progress(
        restore = false,
        phase = BackupPhase.WRITING,
        fraction = 0.5f,
        sizeDone = "120 MB",
        sizeTotal = "1.2 GB",
    )

    @Test
    fun progress_showsThePhaseTheSizesAndKeepOpen_andCancelCallsBack() {
        show(exportProgress)

        assertText("Exporting backup")
        composeRule.onNodeWithTag(BackupTestTags.PHASE).assertTextEquals("Saving the backup file…")
        composeRule.onNodeWithTag(BackupTestTags.SIZE).assertTextEquals("120 MB of 1.2 GB")
        assertText("Keep the app open until it is done.")
        composeRule.onNodeWithTag(BackupTestTags.CANCEL).performClick()
        assertEquals(1, cancels)
    }

    @Test
    fun progress_cannotBeDismissedByBack_andKeepsTheScreenOnOnlyWhileItShows() {
        show(exportProgress)
        assertTrue(screenKeptOn())

        Espresso.pressBackUnconditionally()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(BackupTestTags.DIALOG).assertIsDisplayed()

        // A finished job: the result dialog no longer keeps the screen on.
        state = BackupDialogState.ExportSaved(3, 0, 4, "2 MB", 0, 0)
        composeRule.waitForIdle()
        assertFalse(screenKeptOn())
        state = null
        composeRule.waitForIdle()
        assertFalse(screenKeptOn())
    }

    @Test
    fun progress_whileCancelling_disablesCancel() {
        show(exportProgress.copy(cancelling = true))

        composeRule.onNodeWithTag(BackupTestTags.CANCEL).assertIsNotEnabled()
        composeRule.onNodeWithText("Cancelling…").assertIsDisplayed()
    }

    @Test
    fun progress_addingCountsReceipts() {
        show(BackupDialogState.Progress(true, BackupPhase.ADDING, 0.4f, done = 2, total = 5))

        assertText("Restoring backup")
        composeRule.onNodeWithTag(BackupTestTags.PHASE).assertTextEquals("Adding receipts… 2 of 5")
        composeRule.onAllNodesWithTag(BackupTestTags.SIZE).assertCountEquals(0)
    }

    @Test
    fun readingTheBackup_isIndeterminate() {
        show(BackupDialogState.Progress(true, BackupPhase.READING_BACKUP, fraction = null))

        composeRule.onNodeWithTag(BackupTestTags.PHASE).assertTextEquals("Reading backup…")
        composeRule.onNodeWithTag(BackupTestTags.PROGRESS).assertIsDisplayed()
    }

    @Test
    fun theRestoreQuestion_showsThePreview_andItsButtonsCallBack() {
        show(BackupDialogState.RestoreQuestion("Dec 2, 2026, 2:03 PM", 120, 3, 4, "12 MB", "3.4 GB"))

        assertText("Restore from this backup?")
        assertText("Backup from Dec 2, 2026, 2:03 PM · 120 receipts.")
        assertText("3 receipts are not on this phone and will be added. This can include receipts deleted after this backup was made.")
        assertText("4 receipts on this phone differ from the backup; the phone's version will be kept.")
        assertText("only missing or damaged pages are repaired from the backup. Nothing is deleted.")
        assertText("Needs 12 MB of storage; 3.4 GB is free.")
        assertFalse(screenKeptOn())
        composeRule.onNodeWithTag(BackupTestTags.RESTORE).performClick()
        assertEquals(1, restores)
        composeRule.onNodeWithTag(BackupTestTags.CANCEL).performClick()
        assertEquals(1, dismissals)
    }

    @Test
    fun theRestoreQuestion_withNothingToAdd_andBackCancelsIt() {
        show(BackupDialogState.RestoreQuestion("Dec 2, 2026, 2:03 PM", 1, 0, 0, "0 B", "3.4 GB"))

        assertText("Backup from Dec 2, 2026, 2:03 PM · 1 receipt.")
        assertText("Every receipt in this backup is already on this phone. Nothing will be added.")
        composeRule.onAllNodesWithTag(BackupTestTags.DIALOG).assertCountEquals(1)
        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals(1, dismissals)
    }

    @Test
    fun exportSaved_withEveryLine_andOk() {
        show(BackupDialogState.ExportSaved(120, 3, 300, "1.2 GB", unreadablePages = 1, skippedReceipts = 2))

        assertText("Backup saved")
        assertText("120 receipts (3 in the trash), 300 pages, 1.2 GB. The saved file was read back and checked.")
        assertText("1 page could not be read and is not in the backup.")
        assertText("2 receipts could not be read and are not in the backup.")
        assertText("Keep a copy somewhere other than this phone, such as a computer.")
        assertText("The backup is not encrypted: anyone with the file can see every receipt and note.")
        Espresso.pressBackUnconditionally()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(BackupTestTags.DIALOG).assertIsDisplayed()
        composeRule.onNodeWithTag(BackupTestTags.OK).performClick()
        assertEquals(1, oks)
    }

    @Test
    fun exportSaved_oneReceiptWithoutTrash() {
        show(BackupDialogState.ExportSaved(1, 0, 1, "1 MB", 0, 0))

        assertText("1 receipt, 1 page, 1 MB. The saved file was read back and checked.")
        composeRule.onAllNodesWithText("could not be read", substring = true).assertCountEquals(0)
    }

    @Test
    fun exportNotSaved_variants() {
        show(BackupDialogState.ExportNotSaved(cancelled = false, code = "export-verify", fileDeleted = true, fileName = null))
        assertText("Backup not saved")
        assertText("Export again. Nothing on this phone was changed.")
        assertText("The unfinished file was deleted.")
        assertText("Code: export-verify")

        state = BackupDialogState.ExportNotSaved(false, "export-write", fileDeleted = false, fileName = "backup.zip")
        composeRule.waitForIdle()
        assertText("An unfinished file named backup.zip may be left where you saved it. Delete it: it is not a complete backup.")

        state = BackupDialogState.ExportNotSaved(cancelled = true, code = null, fileDeleted = false, fileName = null)
        composeRule.waitForIdle()
        assertText("The backup was cancelled. Nothing on this phone was changed.")
        assertText("If an unfinished file is left where you saved it, delete it: it is not a complete backup.")
        composeRule.onAllNodesWithText("Code:", substring = true).assertCountEquals(0)

        // Stopped before anything was written: the chosen file (perhaps an earlier backup) is as it was.
        state = BackupDialogState.ExportNotSaved(cancelled = true, code = null, fileDeleted = false, fileName = null, fileUntouched = true)
        composeRule.waitForIdle()
        assertText("The file you chose was not changed.")
        composeRule.onAllNodesWithText("delete it", substring = true).assertCountEquals(0)
    }

    @Test
    fun restoreDone_everyCount() {
        show(
            BackupDialogState.RestoreDone(
                RestoreSummary(
                    RestoreSummary.Outcome.FINISHED,
                    added = 3,
                    addedToTrash = 1,
                    present = 117,
                    repairedPages = 2,
                    differing = 4,
                    expired = 1,
                    failed = 2,
                    planned = 3,
                ),
            ),
        )

        assertText("Restore finished")
        assertText("3 receipts added (1 of them to the trash).")
        assertText("117 already on this phone.")
        assertText("2 pages repaired from the backup.")
        assertText("4 receipts differ from the backup; the phone's version was kept.")
        assertText("1 not restored: deleted by the 30-day trash rule.")
        assertText("2 could not be restored (damaged in the backup, or could not be saved). Restore the same backup again to try them once more.")
    }

    @Test
    fun restoreDone_stoppedAndCancelled() {
        show(BackupDialogState.RestoreDone(RestoreSummary(RestoreSummary.Outcome.STOPPED, added = 40, present = 3, planned = 117)))
        assertText("Restore stopped")
        assertText("40 of 117 receipts were added.")
        assertText("Restore the same backup again to add the rest.")

        state = BackupDialogState.RestoreDone(RestoreSummary(RestoreSummary.Outcome.CANCELLED))
        composeRule.waitForIdle()
        assertText("Restore cancelled")
        assertText("Nothing on this phone was changed.")

        // Nothing was to be added (only repairs): no "0 of 0" line.
        state = BackupDialogState.RestoreDone(
            RestoreSummary(RestoreSummary.Outcome.STOPPED, present = 1, repairedPages = 1, planned = 0),
        )
        composeRule.waitForIdle()
        assertText("Restore stopped")
        composeRule.onAllNodesWithText("of 0", substring = true).assertCountEquals(0)
        assertText("1 page repaired from the backup.")
        assertText("Restore the same backup again to repair the rest.")
    }

    @Test
    fun restoreError_everyReason() {
        val expected = mapOf(
            RestoreRefusal.NOT_BACKUP to "This file is not a Receipt Vault backup.",
            RestoreRefusal.NEWER to "This backup was made by a newer version of Receipt Vault. Install the newest version, then restore it again.",
            RestoreRefusal.DAMAGED to "This backup is damaged and cannot be restored.",
            RestoreRefusal.UNREADABLE to "The file could not be read. If it is stored online, make sure it is available, then try again.",
            RestoreRefusal.NO_SPACE to "There is not enough free storage. Free up at least 250 MB, then try again.",
            RestoreRefusal.OTHER to "Something went wrong while reading this file.",
        )
        show(null)
        expected.forEach { (reason, text) ->
            state = BackupDialogState.RestoreError(reason, if (reason == RestoreRefusal.NO_SPACE) "250 MB" else null)
            composeRule.waitForIdle()
            assertText("Can't restore this file")
            assertText(text)
            assertText("Nothing on this phone was changed.")
            assertText("Code: ${reason.code}")
        }
        composeRule.onNodeWithTag(BackupTestTags.OK).performClick()
        assertEquals(1, oks)
    }
}
