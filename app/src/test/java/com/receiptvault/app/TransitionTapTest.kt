package com.receiptvault.app

import androidx.activity.BackEventCompat
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.ui.detail.ReceiptDetailTestTags
import com.receiptvault.app.ui.home.HomeTestTags
import com.receiptvault.app.ui.trash.TrashTestTags
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What you see is what you tap, also while one screen replaces another: a tap during a screen transition always
 * reaches the screen being shown, never the one that is leaving. The list's "Backup" and the trash's "Empty trash" sit
 * at the same place in the app bar, so a tap there right after leaving the trash must open the Backup panel and never
 * ask to empty the trash; and a tap right after opening a receipt never reaches the list beneath it.
 */
@RunWith(AndroidJUnit4::class)
class TransitionTapTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val container get() = (composeRule.activity.application as ReceiptVaultApp).container

    private fun awaitTheList() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        runBlocking { withTimeout(10_000) { container.databaseStatus.first { it == DatabaseStatus.READY } } }
    }

    private fun saveReceipt(name: String, toTrash: Boolean) = runBlocking {
        val uris = listOf(scannerOutputFile(composeRule.activity, "$name.jpg", jpegBytes()))
        val uuid = container.receiptRepository.createReceipt(uris, ReceiptSource.SCAN)
        if (toTrash) {
            val id = container.receiptRepository.observeReceiptList().first().single { it.uuid == uuid }.id
            check(container.receiptRepository.moveToTrash(id))
        }
    }

    private fun bounds(tag: String): Rect = composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    private fun trashCount() = runBlocking { container.receiptRepository.observeTrash().first() }.size

    /** Opens the trash (with receipts in it) and returns where the list's Backup and the trash's Empty trash overlap. */
    private fun openTheTrashOverTheBackupButton(): Offset {
        val backup = bounds(HomeTestTags.BACKUP)
        composeRule.onNodeWithTag(HomeTestTags.TRASH).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.EMPTY_TRASH), timeoutMillis = 10_000)
        composeRule.waitUntil(10_000) { count(HomeTestTags.SCAN_FAB) == 0 }
        val overlap = backup.intersect(bounds(TrashTestTags.EMPTY_TRASH))
        assertFalse("Backup and Empty trash share a place in the app bar", overlap.isEmpty)
        return overlap.center
    }

    private fun tapAt(point: Offset) = composeRule.onRoot().performTouchInput { click(point) }

    private fun advanceFrames(frames: Int) = repeat(frames) { composeRule.mainClock.advanceTimeByFrame() }

    /** Back, as the system sends it; waits for its handling but, with the clock paused, not for any frame. */
    private fun back() {
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    /** Lets the transition finish and then asserts that the tap opened the Backup panel and emptied nothing. */
    private fun assertTheTapOpenedTheBackupPanel(trashed: Int) {
        assertEquals(0, count(TrashTestTags.EMPTY_DIALOG))
        composeRule.mainClock.autoAdvance = true
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.BACKUP_PANEL), timeoutMillis = 10_000)
        composeRule.onAllNodesWithTag(TrashTestTags.EMPTY_DIALOG).assertCountEquals(0)
        composeRule.onAllNodesWithTag(TrashTestTags.SCREEN).assertCountEquals(0)
        assertEquals(trashed, trashCount())
    }

    @Test
    fun aTapRightAfterLeavingTheTrash_opensTheBackupPanel_andNeverAsksToEmptyTheTrash() {
        awaitTheList()
        saveReceipt("first", toTrash = true)
        saveReceipt("second", toTrash = true)
        val point = openTheTrashOverTheBackupButton()

        // Three frames (48 ms) into the list's 150 ms fade.
        composeRule.mainClock.autoAdvance = false
        back()
        advanceFrames(3)
        tapAt(point)
        advanceFrames(3)

        assertTheTapOpenedTheBackupPanel(trashed = 2)
    }

    @Test
    fun aTapOnTheFirstFrameAfterLeavingTheTrash_alsoReachesTheList() {
        awaitTheList()
        saveReceipt("only", toTrash = true)
        val point = openTheTrashOverTheBackupButton()

        composeRule.mainClock.autoAdvance = false
        back()
        advanceFrames(1)
        tapAt(point)
        advanceFrames(1)

        assertTheTapOpenedTheBackupPanel(trashed = 1)
    }

    @Test
    fun aTapRightAfterOpeningAReceipt_neverReachesTheListBeneathIt() {
        awaitTheList()
        saveReceipt("open", toTrash = false)
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        val backup = bounds(HomeTestTags.BACKUP).center

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_ROW).performClick()
        advanceFrames(3)
        // Mid-fade: the list is still there, beneath the receipt screen fading in on top of it.
        assertEquals(1, count(HomeTestTags.SCAN_FAB))
        tapAt(backup)
        advanceFrames(3)
        // The Backup panel opens neither now, in the list beneath, nor later, when the list is shown again.
        assertEquals(0, count(HomeTestTags.BACKUP_PANEL))
        composeRule.mainClock.autoAdvance = true

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SCREEN), timeoutMillis = 10_000)
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_FAB).assertCountEquals(0)
        back()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(HomeTestTags.BACKUP_PANEL).assertCountEquals(0)
    }

    // --- Predictive back: the gesture's preview, then commit or cancel ---

    private fun backStarted() = composeRule.runOnUiThread {
        composeRule.activity.onBackPressedDispatcher.dispatchOnBackStarted(
            BackEventCompat(0f, 500f, 0f, BackEventCompat.EDGE_LEFT),
        )
    }

    private fun backProgressed(progress: Float) = composeRule.runOnUiThread {
        composeRule.activity.onBackPressedDispatcher.dispatchOnBackProgressed(
            BackEventCompat(progress * 400f, 500f, progress, BackEventCompat.EDGE_LEFT),
        )
    }

    @Test
    fun aCancelledBackGesture_keepsTheTrash_andItsEmptyTrashStillWorks() {
        awaitTheList()
        saveReceipt("kept", toTrash = true)
        val point = openTheTrashOverTheBackupButton()

        backStarted()
        backProgressed(0.5f)
        composeRule.waitForIdle()
        // The gesture's preview: the list beneath, the trash still on top of it.
        assertEquals(1, count(HomeTestTags.SCAN_FAB))
        assertEquals(1, count(TrashTestTags.SCREEN))
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.dispatchOnBackCancelled() }
        composeRule.waitForIdle()

        // Still the trash: the same place is its Empty trash again, which asks first and deletes nothing yet.
        composeRule.onNodeWithTag(TrashTestTags.SCREEN).fetchSemanticsNode()
        assertEquals(0, count(HomeTestTags.SCAN_FAB))
        tapAt(point)
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.EMPTY_DIALOG), timeoutMillis = 10_000)
        assertEquals(0, count(HomeTestTags.BACKUP_PANEL))
        assertEquals(1, trashCount())
    }

    @Test
    fun aCompletedBackGesture_showsTheList_andATapRightAfterItOpensTheBackupPanel() {
        awaitTheList()
        saveReceipt("gesture", toTrash = true)
        val point = openTheTrashOverTheBackupButton()

        backStarted()
        backProgressed(0.5f)
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        back()
        advanceFrames(1)
        tapAt(point)
        advanceFrames(1)

        assertTheTapOpenedTheBackupPanel(trashed = 1)
        assertEquals(1, count(HomeTestTags.SCAN_FAB))
    }
}
