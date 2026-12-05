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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What you see is what you tap, also while one screen replaces another (screens slide horizontally): only the screen on
 * top takes input. After Back, the screen being left slides out to the right above the list; a tap on the part of it
 * still visible does nothing (it is inert), and a tap on the part of the list it has already uncovered reaches the
 * list. The list's ⋮ and the trash's "Empty trash" sit at the same place in the app bar, so a tap there while the
 * trash slides away never asks to empty the trash, and one after the slide opens the ⋮ menu. A screen being
 * opened slides in above the list, which takes no tap meanwhile, and ignores taps for a moment after it appears (the tap
 * guard); a screen returned to with Back has no such guard, also after a rotation.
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

    /** Opens the trash (with receipts in it) through ⋮ and returns where the list's ⋮ and the trash's Empty trash overlap. */
    private fun openTheTrashOverTheMoreButton(): Offset {
        val more = bounds(HomeTestTags.MORE)
        composeRule.onNodeWithTag(HomeTestTags.MORE).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.MENU_TRASH), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(HomeTestTags.MENU_TRASH).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.EMPTY_TRASH), timeoutMillis = 10_000)
        composeRule.waitUntil(10_000) { count(HomeTestTags.SCAN_FAB) == 0 }
        val overlap = more.intersect(bounds(TrashTestTags.EMPTY_TRASH))
        assertFalse("⋮ and Empty trash share a place in the app bar", overlap.isEmpty)
        return overlap.center
    }

    /** Frames in a 250 ms slide, and a few more. */
    private val slideFrames = 20

    private fun tapAt(point: Offset) = composeRule.onRoot().performTouchInput { click(point) }

    private fun advanceFrames(frames: Int) = repeat(frames) { composeRule.mainClock.advanceTimeByFrame() }

    /** Back, as the system sends it; waits for its handling but, with the clock paused, not for any frame. */
    private fun back() {
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    /**
     * With the clock paused, right after leaving the trash: the tap on the trash still sliding away did nothing (neither
     * its Empty trash nor the list's ⋮ beneath it); the same tap after the slide opens the ⋮ menu.
     */
    private fun assertTheTapDidNothing_andOneAfterTheSlideOpensTheMenu(point: Offset, trashed: Int) {
        assertEquals(0, count(TrashTestTags.EMPTY_DIALOG))
        assertEquals(0, count(HomeTestTags.MENU))
        advanceFrames(slideFrames)
        assertEquals(0, count(TrashTestTags.EMPTY_DIALOG))
        assertEquals(0, count(HomeTestTags.MENU))
        tapAt(point)
        advanceFrames(2)
        assertTheTapOpenedTheMenu(trashed)
    }

    /** Lets the transition finish and then asserts that the tap opened the ⋮ menu and emptied nothing. */
    private fun assertTheTapOpenedTheMenu(trashed: Int) {
        assertEquals(0, count(TrashTestTags.EMPTY_DIALOG))
        composeRule.mainClock.autoAdvance = true
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.MENU), timeoutMillis = 10_000)
        composeRule.onAllNodesWithTag(TrashTestTags.EMPTY_DIALOG).assertCountEquals(0)
        composeRule.onAllNodesWithTag(TrashTestTags.SCREEN).assertCountEquals(0)
        assertEquals(trashed, trashCount())
    }

    @Test
    fun aTapOnTheTrashSlidingAway_neverAsksToEmptyTheTrash_andOneAfterTheSlideOpensTheMenu() {
        awaitTheList()
        saveReceipt("first", toTrash = true)
        saveReceipt("second", toTrash = true)
        val point = openTheTrashOverTheMoreButton()

        // Three frames (48 ms) into the trash's 250 ms slide: Empty trash has hardly moved.
        composeRule.mainClock.autoAdvance = false
        back()
        advanceFrames(3)
        tapAt(point)
        advanceFrames(3)

        assertTheTapDidNothing_andOneAfterTheSlideOpensTheMenu(point, trashed = 2)
    }

    @Test
    fun aTapOnTheFirstFrameAfterLeavingTheTrash_neverReachesTheTrash() {
        awaitTheList()
        saveReceipt("only", toTrash = true)
        val point = openTheTrashOverTheMoreButton()

        composeRule.mainClock.autoAdvance = false
        back()
        advanceFrames(1)
        tapAt(point)
        advanceFrames(1)

        assertTheTapDidNothing_andOneAfterTheSlideOpensTheMenu(point, trashed = 1)
    }

    @Test
    fun aTapOnTheListWhereTheTrashHasSlidAway_reachesTheList() {
        awaitTheList()
        saveReceipt("kept", toTrash = false)
        saveReceipt("trashed", toTrash = true)
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        val row = bounds(HomeTestTags.RECEIPT_ROW)
        // The row's left edge, which the trash uncovers first.
        val point = Offset(row.left + 4f, row.center.y)
        openTheTrashOverTheMoreButton()

        composeRule.mainClock.autoAdvance = false
        back()
        // Half the slide: the trash has moved well past the left edge.
        advanceFrames(slideFrames / 2)
        tapAt(point)
        composeRule.mainClock.autoAdvance = true

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SCREEN), timeoutMillis = 10_000)
        assertEquals(1, trashCount())
    }

    @Test
    fun aTapRightAfterOpeningAReceipt_neverReachesTheListBeneathIt() {
        awaitTheList()
        saveReceipt("open", toTrash = false)
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        val backup = bounds(HomeTestTags.MORE).center

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_ROW).performClick()
        // About 160 ms later (a quick second tap, aimed at the list's ⋮): the receipt screen sliding in from the
        // right has come over the point, and its "Move to trash" is under the finger now.
        var n = 0
        while (n < 10 || count(ReceiptDetailTestTags.MOVE_TO_TRASH) == 0) {
            check(n < 18) { "Not loaded within 18 frames" }
            Thread.sleep(20)
            advanceFrames(1)
            n++
        }
        assertTrue(bounds(ReceiptDetailTestTags.MOVE_TO_TRASH).contains(backup))
        tapAt(backup)
        advanceFrames(3)
        // Neither the receipt screen just opened nor the list beneath it reacts: no question, no ⋮ menu.
        assertEquals(0, count(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG))
        assertEquals(0, count(HomeTestTags.MENU))
        composeRule.mainClock.autoAdvance = true

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SCREEN), timeoutMillis = 10_000)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG).assertCountEquals(0)
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_FAB).assertCountEquals(0)
        back()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(HomeTestTags.MENU).assertCountEquals(0)
    }

    @Test
    fun afterARotation_aTapOnTheListWhereTheTrashHasSlidAway_stillReachesTheList() {
        awaitTheList()
        saveReceipt("kept", toTrash = false)
        saveReceipt("trashed", toTrash = true)
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        val row = bounds(HomeTestTags.RECEIPT_ROW)
        val point = Offset(row.left + 4f, row.center.y)
        openTheTrashOverTheMoreButton()

        // A rotation recreates the activity; the list beneath the trash is still one the user has seen.
        composeRule.activityRule.scenario.recreate()
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.EMPTY_TRASH), timeoutMillis = 10_000)
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        back()
        advanceFrames(slideFrames / 2)
        tapAt(point)
        composeRule.mainClock.autoAdvance = true

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SCREEN), timeoutMillis = 10_000)
        assertEquals(1, trashCount())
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
        val point = openTheTrashOverTheMoreButton()

        backStarted()
        backProgressed(0.5f)
        composeRule.waitForIdle()
        // The gesture's preview: the trash on top of the list, the one screen that takes input (the list beneath is
        // inert and hidden from TalkBack).
        assertEquals(0, count(HomeTestTags.SCAN_FAB))
        assertEquals(1, count(TrashTestTags.SCREEN))
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.dispatchOnBackCancelled() }
        composeRule.waitForIdle()

        // Still the trash: the same place is its Empty trash again, which asks first and deletes nothing yet.
        composeRule.onNodeWithTag(TrashTestTags.SCREEN).fetchSemanticsNode()
        assertEquals(0, count(HomeTestTags.SCAN_FAB))
        tapAt(point)
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.EMPTY_DIALOG), timeoutMillis = 10_000)
        assertEquals(0, count(HomeTestTags.MENU))
        assertEquals(1, trashCount())
    }

    @Test
    fun aCompletedBackGesture_showsTheList_andATapOnTheTrashStillSlidingAwayDoesNothing() {
        awaitTheList()
        saveReceipt("gesture", toTrash = true)
        val point = openTheTrashOverTheMoreButton()

        backStarted()
        backProgressed(0.5f)
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        back()
        advanceFrames(1)
        tapAt(point)
        advanceFrames(1)

        assertTheTapDidNothing_andOneAfterTheSlideOpensTheMenu(point, trashed = 1)
        assertEquals(1, count(HomeTestTags.SCAN_FAB))
    }
}
