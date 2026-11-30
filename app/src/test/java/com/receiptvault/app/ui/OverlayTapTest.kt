package com.receiptvault.app.ui

import android.os.SystemClock
import android.text.format.DateUtils
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.ui.components.AppSnackbarTestTags
import com.receiptvault.app.ui.home.HomeScreen
import com.receiptvault.app.ui.home.HomeTestTags
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import com.receiptvault.app.ui.trash.TrashRow
import com.receiptvault.app.ui.trash.TrashScreen
import com.receiptvault.app.ui.trash.TrashTestTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * What you see is what you tap, for what is drawn over a screen: a tap on a message never presses what is beneath it,
 * a sheet that is sliding away no longer reacts, the second tap of the double tap that opened a sheet or a dialog
 * neither closes it again nor presses one of its buttons (while Back closes either at once), and a drag on a list goes
 * on when the list's rows change under it.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class OverlayTapTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val calls = mutableListOf<String>()

    private fun frames(n: Int) = repeat(n) { composeRule.mainClock.advanceTimeByFrame() }

    /** The window (the app's own, a sheet's) whose content holds [tag]. */
    private fun windowOf(tag: String): SemanticsNodeInteraction =
        composeRule.onNode(isRoot() and hasAnyDescendant(hasTestTag(tag)))

    // --- Messages ---

    private val trashRows = (1L..8L).map { id ->
        TrashRow(id, 1_795_000_000_000 - id * 86_400_000, 1, null, null, 1_795_800_000_000 - id, 20, "uuid-$id")
    }

    private fun showTrashWithMessage(message: String, withDismissAction: Boolean) {
        composeRule.setContent {
            val host = remember { SnackbarHostState() }
            LaunchedEffect(Unit) {
                host.showSnackbar(message, withDismissAction = withDismissAction, duration = SnackbarDuration.Indefinite)
            }
            ReceiptVaultTheme {
                TrashScreen(
                    rows = trashRows,
                    restoringIds = emptySet(),
                    isEmptying = false,
                    showEmptyTrashDialog = false,
                    onBack = { calls += "back" },
                    onRowClick = { calls += "open:$it" },
                    onRestore = { calls += "restore:$it" },
                    onEmptyTrashClick = { calls += "empty" },
                    onEmptyTrashConfirm = {},
                    onEmptyTrashDismiss = {},
                    snackbarHostState = host,
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun aTapOnAMessage_neverReachesTheRowBeneathIt() {
        showTrashWithMessage("Receipt restored", withDismissAction = false)
        val text = composeRule.onNode(hasText("Receipt restored")).fetchSemanticsNode().boundsInRoot
        val rowsBeneath = composeRule.onAllNodesWithTag(TrashTestTags.ROW).fetchSemanticsNodes()
            .map { it.boundsInRoot }.filter { !it.intersect(text).isEmpty }
        assertTrue("A row lies beneath the message", rowsBeneath.isNotEmpty())

        // On its text, and on its body's free space at the end.
        composeRule.onRoot().performTouchInput {
            click(text.center)
            click(Offset(text.right + 8f, text.center.y))
        }
        composeRule.waitForIdle()

        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun aMessagesCloseButton_stillDismissesIt() {
        showTrashWithMessage("Couldn't restore the receipt. Try again.", withDismissAction = true)
        composeRule.onNodeWithTag(AppSnackbarTestTags.DISMISS).performClick()
        composeRule.waitForIdle()

        composeRule.onAllNodesWithTag(AppSnackbarTestTags.DISMISS).fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        assertEquals(emptyList<String>(), calls)
    }

    // --- Dialogs ---

    private var emptyTrashDialog by mutableStateOf(false)

    /** The trash, whose "Empty trash" asks first; the question's buttons and its dismissal are recorded. */
    private fun showTrashThatAsksToEmpty() {
        composeRule.setContent {
            ReceiptVaultTheme {
                TrashScreen(
                    rows = trashRows,
                    restoringIds = emptySet(),
                    isEmptying = false,
                    showEmptyTrashDialog = emptyTrashDialog,
                    onBack = { calls += "back" },
                    onRowClick = { calls += "open:$it" },
                    onRestore = { calls += "restore:$it" },
                    onEmptyTrashClick = {
                        calls += "empty"
                        emptyTrashDialog = true
                    },
                    onEmptyTrashConfirm = { calls += "confirm" },
                    onEmptyTrashDismiss = {
                        calls += "dismiss"
                        emptyTrashDialog = false
                    },
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun emptyTrashButton() = composeRule.onNodeWithTag(TrashTestTags.EMPTY_TRASH).fetchSemanticsNode().boundsInRoot.center

    private fun dialogShown() = composeRule.onAllNodesWithTag(TrashTestTags.EMPTY_DIALOG).fetchSemanticsNodes().size == 1

    @Test
    fun aDoubleTapOnEmptyTrash_leavesTheQuestionOpen() {
        showTrashThatAsksToEmpty()
        val point = emptyTrashButton()
        composeRule.mainClock.autoAdvance = false

        composeRule.onRoot().performTouchInput { click(point) }
        frames(6)
        assertTrue(dialogShown())
        // The second tap lands outside the question (above it, where Empty trash is).
        tapOutsideTheLatestDialog()
        frames(2)

        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(listOf("empty"), calls)
        assertTrue(dialogShown())
    }

    @Test
    fun aTapOutsideTheQuestionAMomentAfterItOpened_closesIt() {
        showTrashThatAsksToEmpty()
        val point = emptyTrashButton()
        composeRule.onRoot().performTouchInput { click(point) }
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        composeRule.mainClock.advanceTimeBy(400)

        tapOutsideTheLatestDialog()

        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(listOf("empty", "dismiss"), calls)
        assertFalse(dialogShown())
    }

    @Test
    fun aTapOnTheQuestionsButtonsRightAfterItOpened_doesNothing_andOneAMomentLaterWorks() {
        showTrashThatAsksToEmpty()
        composeRule.mainClock.autoAdvance = false
        composeRule.onRoot().performTouchInput { click(emptyTrashButton()) }
        frames(8)

        composeRule.onNodeWithTag(TrashTestTags.EMPTY_DIALOG_CONFIRM).performTouchInput { click() }
        frames(2)
        composeRule.onNodeWithTag(TrashTestTags.EMPTY_DIALOG_CANCEL).performTouchInput { click() }
        frames(2)
        assertEquals(listOf("empty"), calls)

        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag(TrashTestTags.EMPTY_DIALOG_CONFIRM).performTouchInput { click() }
        frames(2)
        assertEquals(listOf("empty", "confirm"), calls)
    }

    @Test
    fun backRightAfterTheQuestionOpened_closesIt() {
        showTrashThatAsksToEmpty()
        composeRule.mainClock.autoAdvance = false
        composeRule.onRoot().performTouchInput { click(emptyTrashButton()) }
        frames(3)

        latestDialogBack()
        frames(2)

        assertEquals(listOf("empty", "dismiss"), calls)
    }

    /**
     * A tap above and left of the newest dialog's window, as the system delivers a touch outside a dialog to it (the
     * question's window is not the whole screen).
     */
    private fun tapOutsideTheLatestDialog() {
        val dialog = checkNotNull(ShadowDialog.getLatestDialog()) { "No dialog is showing" }
        composeRule.runOnUiThread {
            val time = SystemClock.uptimeMillis()
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
                val event = MotionEvent.obtain(time, time, action, -10f, -10f, 0)
                dialog.dispatchTouchEvent(event)
                event.recycle()
            }
        }
    }

    /** Back, as the system sends it to the newest dialog or sheet window (which has its own Back dispatcher). */
    private fun latestDialogBack() {
        val dialog = checkNotNull(ShadowDialog.getLatestDialog() as? ComponentDialog) { "No dialog is showing" }
        composeRule.runOnUiThread { dialog.onBackPressedDispatcher.onBackPressed() }
    }

    // --- Lists ---

    @Test
    fun aDragOnTheTrashList_goesOnWhenARowDisappearsUnderIt() {
        var rows by mutableStateOf((1L..20L).map { id ->
            TrashRow(id, 1_795_000_000_000 - id * 86_400_000, 1, null, null, 1_795_800_000_000 - id, 20, "uuid-$id")
        })
        composeRule.setContent {
            ReceiptVaultTheme {
                TrashScreen(
                    rows = rows,
                    restoringIds = emptySet(),
                    isEmptying = false,
                    showEmptyTrashDialog = false,
                    onBack = {}, onRowClick = { calls += "open:$it" }, onRestore = { calls += "restore:$it" },
                    onEmptyTrashClick = {}, onEmptyTrashConfirm = {}, onEmptyTrashDismiss = {},
                )
            }
        }
        composeRule.waitForIdle()
        // Where the fifth row is (found by its Restore, which names the receipt's date), whether on screen or not.
        val fifthRowsDate = DateUtils.formatDateTime(
            composeRule.activity,
            rows[4].capturedAtMillis,
            DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or
                DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH,
        )
        fun fifthRowTop() =
            composeRule.onNode(hasContentDescription(fifthRowsDate, substring = true)).fetchSemanticsNode().positionInRoot.y
        val before = fifthRowTop()
        val step = Offset(0f, -60f)
        composeRule.mainClock.autoAdvance = false

        composeRule.onNodeWithTag(TrashTestTags.LIST).performTouchInput { down(center); moveBy(step); moveBy(step) }
        frames(2)
        // Another receipt leaves the trash (restored elsewhere, or deleted for good) while the finger is still down.
        composeRule.runOnUiThread {
            rows = rows.dropLast(1)
            Snapshot.sendApplyNotifications()
        }
        frames(2)
        composeRule.onNodeWithTag(TrashTestTags.LIST).performTouchInput { repeat(5) { moveBy(step) }; up() }

        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        // The list followed the whole drag (7 × 60 px, less the touch slop, then its fling), not only its part before
        // the change: the fifth row has moved far up, or out of the list's view.
        val after = composeRule.onAllNodes(hasContentDescription(fifthRowsDate, substring = true)).fetchSemanticsNodes()
            .singleOrNull()?.positionInRoot?.y
        assertTrue("Scrolled by ${after?.let { before - it }} px", after == null || before - after > 300f)
        assertEquals(emptyList<String>(), calls)
    }

    // --- Sheets ---

    private var scanHint by mutableStateOf(false)

    private fun showHome() {
        composeRule.setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    items = emptyList(),
                    isSaving = false,
                    showScanHint = scanHint,
                    onScanClick = {
                        calls += "scan"
                        scanHint = true
                    },
                    onImportClick = { calls += "import" },
                    onScanHintConfirm = { calls += "hintConfirm" },
                    onScanHintDismiss = {
                        calls += "hintDismiss"
                        scanHint = false
                    },
                    onExportClick = { calls += "export" },
                    onRestoreClick = { calls += "restore" },
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun openTheBackupPanel() {
        composeRule.onNodeWithTag(HomeTestTags.BACKUP).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HomeTestTags.BACKUP_PANEL_BACK_UP).fetchSemanticsNode()
    }

    @Test
    fun aBackupPanelClosedByATapOnTheScrim_neverStartsABackupWhileItSlidesAway() {
        showHome()
        openTheBackupPanel()
        composeRule.mainClock.autoAdvance = false

        // The scrim, near the top of the sheet's window; then "Back up" while the panel slides away.
        windowOf(HomeTestTags.BACKUP_PANEL).performTouchInput { click(Offset(centerX, 40f)) }
        frames(2)
        // Near each item's top edge, which is still on the screen while the panel slides down.
        composeRule.onNodeWithTag(HomeTestTags.BACKUP_PANEL_BACK_UP).performTouchInput { click(Offset(centerX, 8f)) }
        frames(2)
        composeRule.onNodeWithTag(HomeTestTags.BACKUP_PANEL_RESTORE).performTouchInput { click(Offset(centerX, 8f)) }
        frames(2)

        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), calls)
        assertEquals(0, composeRule.onAllNodesWithTag(HomeTestTags.BACKUP_PANEL).fetchSemanticsNodes().size)
    }

    @Test
    fun aDoubleTapOnBackup_leavesThePanelOpen() {
        showHome()
        val backup = composeRule.onNodeWithTag(HomeTestTags.BACKUP).fetchSemanticsNode().boundsInRoot.center
        composeRule.mainClock.autoAdvance = false

        composeRule.onRoot().performTouchInput { click(backup) }
        frames(4)
        // The second tap lands on the panel's scrim, where Backup is.
        windowOf(HomeTestTags.BACKUP_PANEL).performTouchInput { click(backup) }
        frames(2)

        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HomeTestTags.BACKUP_PANEL_BACK_UP).fetchSemanticsNode()
        assertEquals(emptyList<String>(), calls)
    }

    /**
     * Opens the Backup panel, presses Back [framesLater] frames later (well within the tap guard), and asserts that the
     * panel closed.
     */
    private fun assertBackClosesThePanel(framesLater: Int) {
        showHome()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(HomeTestTags.BACKUP).performClick()
        frames(framesLater)
        assertEquals(1, composeRule.onAllNodesWithTag(HomeTestTags.BACKUP_PANEL).fetchSemanticsNodes().size)

        latestDialogBack()
        // It slides away and is gone.
        frames(25)

        assertEquals(0, composeRule.onAllNodesWithTag(HomeTestTags.BACKUP_PANEL).fetchSemanticsNodes().size)
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun backOnThePanelsFirstFrame_closesIt() = assertBackClosesThePanel(framesLater = 1)

    @Test
    fun backWhileThePanelIsStillNew_closesIt() = assertBackClosesThePanel(framesLater = 8)

    @Test
    fun aTapOnTheScrimAMomentAfterThePanelOpened_closesIt() {
        showHome()
        openTheBackupPanel()
        composeRule.mainClock.autoAdvance = false
        composeRule.mainClock.advanceTimeBy(400)

        windowOf(HomeTestTags.BACKUP_PANEL).performTouchInput { click(Offset(centerX, 40f)) }

        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithTag(HomeTestTags.BACKUP_PANEL).fetchSemanticsNodes().size)
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun aDoubleTapOnScanTheFirstTime_neverPressesTheHintsButtons() {
        showHome()
        val scan = composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).fetchSemanticsNode().boundsInRoot.center
        composeRule.mainClock.autoAdvance = false

        composeRule.onRoot().performTouchInput { click(scan) }
        frames(4)
        // Wherever the hint has come to by now, the second tap lands on one of its buttons.
        val buttons = listOf(HomeTestTags.SCAN_HINT_OK, HomeTestTags.SCAN_HINT_NOT_NOW)
        for (tag in buttons) {
            composeRule.onNodeWithTag(tag).performTouchInput { click() }
        }
        frames(2)

        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(listOf("scan"), calls)
        composeRule.onNodeWithTag(HomeTestTags.SCAN_HINT_OK).fetchSemanticsNode()
    }
}
