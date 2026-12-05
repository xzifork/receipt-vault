package com.receiptvault.app.ui.backup

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.archive.RestoreRefusal
import com.receiptvault.app.data.archive.RestoreSummary
import com.receiptvault.app.ui.components.DialogTestTags
import com.receiptvault.app.ui.components.StatRowsTestTags
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The stateless job surface [BackupSurface] (docs/plans/step-4b-ui-polish.md, sections 2.1, 2.5 and 6.2): each state's
 * texts and rows (only the non-zero ones), its callbacks, Back (nothing, and never the screen beneath), touches that
 * never reach the screen beneath, and keeping the screen on only while a job runs.
 * Also F3's two dialogs. Every behaviour step ④'s BackupDialogTest proved is kept here.
 */
@RunWith(AndroidJUnit4::class)
class BackupSurfaceTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var cancels = 0
    private var oks = 0

    /** Back and pointer events that reached the "screen beneath" (a stand-in for NavDisplay and its list). */
    private var backsBeneath = 0
    private var touchesBeneath = 0

    private var state: BackupDialogState? by mutableStateOf(null)

    private fun show(initial: BackupDialogState?) {
        state = initial
        composeRule.setContent {
            ReceiptVaultTheme {
                // Composed first, like NavDisplay's own Back handling and the list's touch targets.
                BackHandler { backsBeneath++ }
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent()
                                    touchesBeneath++
                                }
                            }
                        },
                )
                state?.let {
                    BackupSurface(
                        state = it,
                        onCancel = { cancels++ },
                        onDone = { oks++ },
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun update(next: BackupDialogState?) {
        state = next
        composeRule.waitForIdle()
    }

    private fun assertText(text: String) = composeRule.onNode(hasText(text, substring = true)).assertIsDisplayed()

    private fun assertNoText(text: String) = composeRule.onAllNodesWithText(text, substring = true).assertCountEquals(0)

    /** The result rows as "label value" (the value left out when it is empty), in order. */
    private fun rows(): List<String> = composeRule.onAllNodesWithTag(StatRowsTestTags.ROW).fetchSemanticsNodes().map { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }.filter { it.isNotEmpty() }.joinToString(" ")
    }

    private fun title(): SemanticsNodeInteraction =
        composeRule.onNodeWithTag(com.receiptvault.app.ui.components.JobSurfaceTestTags.TITLE)

    /** Whether any view of the activity keeps the screen on. */
    private fun screenKeptOn(): Boolean {
        fun any(view: View): Boolean =
            view.keepScreenOn || (view is ViewGroup && (0 until view.childCount).any { any(view.getChildAt(it)) })
        return any(composeRule.activity.window.decorView)
    }

    /** Back as the system sends it: the surface takes it, never the screen beneath, and the activity stays. */
    private fun pressBack() {
        Espresso.pressBackUnconditionally()
        composeRule.waitForIdle()
        assertFalse(composeRule.activity.isFinishing)
    }

    private val exportProgress = BackupDialogState.Progress(
        restore = false,
        phase = BackupPhase.WRITING,
        fraction = 0.5f,
        sizeDone = "120 MB",
        sizeTotal = "1.2 GB",
    )

    @Test
    fun exportProgress_showsTheStagesTheAmountAndKeepOpen_andCancelCallsBack() {
        show(exportProgress)

        title().assertTextEquals("Exporting")
        assertText("Reading receipts")
        assertText("Checking the saved file")
        composeRule.onNodeWithTag(BackupTestTags.PHASE)
            .assertTextContains("Saving the file")
            .assertTextContains("120 MB of 1.2 GB")
        composeRule.onNodeWithTag(BackupTestTags.PROGRESS).assertIsDisplayed()
        assertText("Keep the app open. Leaving may stop it.")
        composeRule.onNodeWithTag(BackupTestTags.CANCEL).assertTextEquals("Cancel").assertIsEnabled().performClick()
        assertEquals(1, cancels)
    }

    @Test
    fun exportProgress_beforeItsFirstReport_isTheFirstStage_withoutAnAmount() {
        show(BackupDialogState.Progress(restore = false, phase = BackupPhase.READING_RECEIPTS, fraction = null))

        composeRule.onNodeWithTag(BackupTestTags.PHASE).assertTextContains("Reading receipts")
        assertNoText(" of ")
        composeRule.onNodeWithTag(BackupTestTags.PROGRESS).assertIsDisplayed()
    }

    @Test
    fun progress_backDoesNothing_andTheScreenIsKeptOnOnlyWhileRunning() {
        show(exportProgress)
        assertTrue(screenKeptOn())

        pressBack()
        assertEquals(0, backsBeneath)
        assertEquals(0, cancels)
        composeRule.onNodeWithTag(BackupTestTags.SURFACE).assertIsDisplayed()

        // A finished job: its result no longer keeps the screen on, and Back still does nothing.
        update(BackupDialogState.ExportSaved(3, 0, 4, "2 MB", 0, 0))
        assertFalse(screenKeptOn())
        pressBack()
        assertEquals(0, backsBeneath)
        assertEquals(0, oks)
        composeRule.onNodeWithTag(BackupTestTags.SURFACE).assertIsDisplayed()

        // An import runs: on again.
        update(BackupDialogState.Progress(true, BackupPhase.CHECKING, fraction = null))
        assertTrue(screenKeptOn())
        update(null)
        assertFalse(screenKeptOn())

        // Without the surface, Back reaches the screen beneath again (the stand-in works).
        pressBack()
        assertEquals(1, backsBeneath)
    }

    @Test
    fun touches_neverReachTheScreenBeneath() {
        show(exportProgress)

        composeRule.onRoot().performTouchInput { click(center) }
        composeRule.onRoot().performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        assertEquals(0, touchesBeneath)

        // Without the surface the same touch reaches it (the stand-in works).
        update(null)
        composeRule.onRoot().performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertTrue(touchesBeneath > 0)
    }

    @Test
    fun progress_whileCancelling_disablesCancel() {
        show(exportProgress.copy(cancelling = true))

        composeRule.onNodeWithTag(BackupTestTags.CANCEL).assertIsNotEnabled()
        composeRule.onNodeWithText("Cancelling…").assertIsDisplayed()
    }

    @Test
    fun restoreProgress_addingCountsReceipts_afterTheCheckingStage() {
        show(BackupDialogState.Progress(true, BackupPhase.ADDING, 0.27f, done = 57, total = 214))

        title().assertTextEquals("Importing")
        assertText("Checking the file")
        composeRule.onNodeWithTag(BackupTestTags.PHASE)
            .assertTextContains("Adding receipts")
            .assertTextContains("Checked 57 of 214 receipts")
        assertNoText(" MB")
    }

    @Test
    fun restoreProgress_checkingShowsTheSizes() {
        show(BackupDialogState.Progress(true, BackupPhase.CHECKING, 0.5f, sizeDone = "205 MB", sizeTotal = "409 MB"))

        composeRule.onNodeWithTag(BackupTestTags.PHASE)
            .assertTextContains("Checking the file")
            .assertTextContains("205 MB of 409 MB")
        assertText("Adding receipts")
    }

    @Test
    fun anImportBeforeItsFirstReport_isTheCheckingStage_withoutAnAmount_andBackDoesNothing() {
        // Picking the file starts the import at once (docs/plans/step-4f-simplify.md, B1): no reading stage, no question.
        show(BackupDialogState.Progress(true, BackupPhase.CHECKING, fraction = null))

        title().assertTextEquals("Importing")
        composeRule.onNodeWithTag(BackupTestTags.PHASE).assertTextContains("Checking the file")
        assertText("Adding receipts")
        assertNoText(" of ")
        composeRule.onNodeWithTag(BackupTestTags.PROGRESS).assertIsDisplayed()
        pressBack()
        assertEquals(0, backsBeneath + cancels)
        composeRule.onNodeWithTag(BackupTestTags.SURFACE).assertIsDisplayed()
        composeRule.onNodeWithTag(BackupTestTags.CANCEL).performClick()
        assertEquals(1, cancels)
    }

    @Test
    fun exportSaved_withEveryRow_backDoesNothing_andDone() {
        show(BackupDialogState.ExportSaved(120, 3, 300, "1.2 GB", unreadablePages = 1, skippedReceipts = 2))

        title().assertTextEquals("Export saved and checked")
        assertEquals(
            listOf(
                "Receipts 120",
                "In the trash 3",
                "Pages 300",
                "Pages left out, unreadable 1",
                "Receipts left out, unreadable 2",
                "File size 1.2 GB",
            ),
            rows(),
        )
        assertText("The file isn't encrypted. Anyone with it can see every receipt.")
        // Owner decision: no "Keep a copy off this phone".
        assertNoText("Keep a copy")
        pressBack()
        assertEquals(0, oks + backsBeneath)
        composeRule.onNodeWithTag(BackupTestTags.SURFACE).assertIsDisplayed()
        composeRule.onNodeWithTag(BackupTestTags.OK).assertTextEquals("Done").performClick()
        assertEquals(1, oks)
    }

    @Test
    fun exportSaved_oneReceiptWithoutTrash_hasNoLeftOutRows() {
        show(BackupDialogState.ExportSaved(1, 0, 1, "1 MB", 0, 0))

        assertEquals(listOf("Receipts 1", "Pages 1", "File size 1 MB"), rows())
        assertNoText("unreadable")
    }

    @Test
    fun exportNotSaved_showsExportAgain_andTheCode_only() {
        show(BackupDialogState.ExportNotSaved("export-verify"))

        title().assertTextEquals("Export not saved")
        assertText("Export again.")
        composeRule.onNodeWithTag(BackupTestTags.PROBLEM_CODE).assertTextEquals("Problem code export-verify")
        // No line about the file (docs/plans/step-4f-simplify.md, B2) and no rows.
        assertNoText("file")
        assertNoText("Delete")
        composeRule.onAllNodesWithTag(StatRowsTestTags.CARD).assertCountEquals(0)
        pressBack()
        assertEquals(0, oks + backsBeneath)

        update(BackupDialogState.ExportNotSaved("export-write"))
        composeRule.onNodeWithTag(BackupTestTags.PROBLEM_CODE).assertTextEquals("Problem code export-write")
        composeRule.onNodeWithTag(BackupTestTags.OK).assertTextEquals("OK").performClick()
        assertEquals(1, oks)
    }

    @Test
    fun importDone_everyRow_noHintLine_andDone() {
        show(BackupDialogState.RestoreDone(RestoreSummary(added = 3, present = 117, failed = 2)))

        title().assertTextEquals("Import finished")
        assertEquals(listOf("Added 3", "Already on this phone 117", "Couldn't add 2"), rows())
        // Only the title and the counts (docs/plans/step-4f-simplify.md, A1): no retry or reassurance line.
        assertNoText("again")
        assertNoText("Nothing on this phone")
        pressBack()
        assertEquals(0, oks + backsBeneath)
        composeRule.onNodeWithTag(BackupTestTags.OK).assertTextEquals("Done").performClick()
        assertEquals(1, oks)
    }

    @Test
    fun importDone_theSameFileAgain_alwaysSaysAdded() {
        show(BackupDialogState.RestoreDone(RestoreSummary(present = 2)))

        title().assertTextEquals("Import finished")
        assertEquals(listOf("Added 0", "Already on this phone 2"), rows())

        // Cancelled before any receipt was walked: the same screen with "Added 0".
        update(BackupDialogState.RestoreDone(RestoreSummary()))
        title().assertTextEquals("Import finished")
        assertEquals(listOf("Added 0"), rows())
    }

    @Test
    fun restoreError_everyReason_withItsProblemCode() {
        val expected = mapOf(
            RestoreRefusal.NOT_BACKUP to "This isn't a file exported by Receipt Vault.",
            RestoreRefusal.NEWER to "It was made by a newer version. Install the newest version, then import again.",
            RestoreRefusal.DAMAGED to "The file is damaged.",
            RestoreRefusal.UNREADABLE to "The file couldn't be read. If it's stored online, make it available and try again.",
            RestoreRefusal.NO_SPACE to "Free 250 MB and try again.",
            RestoreRefusal.OTHER to "Something went wrong reading it.",
        )
        show(null)
        expected.forEach { (reason, text) ->
            update(BackupDialogState.RestoreError(reason, if (reason == RestoreRefusal.NO_SPACE) "250 MB" else null))
            title().assertTextEquals(if (reason == RestoreRefusal.NO_SPACE) "Not enough space" else "Can't import this file")
            assertText(text)
            composeRule.onNodeWithTag(BackupTestTags.PROBLEM_CODE).assertTextEquals("Problem code ${reason.code}")
            assertNoText("Nothing on this phone was changed.")
        }
        pressBack()
        assertEquals(0, oks + backsBeneath)
        composeRule.onNodeWithTag(BackupTestTags.OK).assertTextEquals("OK").performClick()
        assertEquals(1, oks)
    }

    @Test
    fun blockingDialogs_sayWhatIsMissing_andOkCallsBack() {
        var acknowledged = 0
        var problem: BackupBlockingProblem? by mutableStateOf(BackupBlockingProblem.SAVE_PICKER_UNAVAILABLE)
        composeRule.setContent {
            ReceiptVaultTheme {
                problem?.let { BackupBlockingDialog(it, onOk = { acknowledged++ }) }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(BackupTestTags.SAVE_PICKER_UNAVAILABLE).assertIsDisplayed()
        assertText("No app can save files")
        assertText("Install a file manager, then try again.")
        composeRule.onNodeWithTag(DialogTestTags.OK).assertTextEquals("OK").performClick()
        assertEquals(1, acknowledged)

        problem = BackupBlockingProblem.OPEN_PICKER_UNAVAILABLE
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(BackupTestTags.OPEN_PICKER_UNAVAILABLE).assertIsDisplayed()
        assertText("No app can open files")
        assertText("Install a file manager, then try again.")
        composeRule.onNodeWithTag(DialogTestTags.OK).performClick()
        assertEquals(2, acknowledged)
    }
}
