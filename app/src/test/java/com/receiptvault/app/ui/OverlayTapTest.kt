package com.receiptvault.app.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * What you see is what you tap, for what is drawn over a screen: a tap on a message never presses what is beneath it,
 * a sheet that is sliding away no longer reacts, and the second tap of the double tap that opened a sheet neither
 * closes it again nor presses one of its buttons.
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
        showTrashWithMessage("Couldn't restore the receipt.", withDismissAction = true)
        composeRule.onNodeWithTag(AppSnackbarTestTags.DISMISS).performClick()
        composeRule.waitForIdle()

        composeRule.onAllNodesWithTag(AppSnackbarTestTags.DISMISS).fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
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
