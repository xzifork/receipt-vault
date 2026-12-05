package com.receiptvault.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.R
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.testutil.tapMenuEntry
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * What you see is what you tap, for double taps in the real app: the second tap of a double tap that opened a screen,
 * restored a receipt, moved one to the trash or closed the note editor never presses what has just appeared under the
 * finger (the trashed receipt's Restore, the receipt's info strip, the next row's Restore, another receipt of the list,
 * "Move to trash", Back).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class DoubleTapTest {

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
    private fun all(tag: String) = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().map { it.boundsInRoot }
    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().size
    private fun frames(n: Int) = repeat(n) { composeRule.mainClock.advanceTimeByFrame() }
    private fun tap(point: Offset) = composeRule.onRoot().performTouchInput { click(point) }
    private fun trashCount() = runBlocking { container.receiptRepository.observeTrash().first() }.size

    private fun back() {
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
    }

    /**
     * With the clock paused, lets one frame pass at a time (and the database's own threads a moment) until [done], at
     * most [maxFrames] frames (well within the tap guard).
     */
    private fun framesUntil(maxFrames: Int = 12, done: () -> Boolean) {
        var n = 0
        while (n < maxFrames && !done()) {
            Thread.sleep(20)
            frames(1)
            n++
        }
        check(done()) { "Not reached within $maxFrames frames" }
    }

    /**
     * The second tap of a quick double tap comes this many frames (16 ms each) after the first: about 160 ms, well
     * within the tap guard (350 ms), when a screen sliding in (250 ms) has already come over most of the screen.
     */
    private val secondTapFrames = 10

    /**
     * With the clock paused, right after the first tap opened a screen: lets [secondTapFrames] frames pass, or more
     * until the screen has loaded ([loaded]; normally a few frames), but never as many as the tap guard lasts.
     */
    private fun secondTapMomentAfterOpening(loaded: () -> Boolean) {
        var n = 0
        while (n < secondTapFrames || !loaded()) {
            check(n < 18) { "Not loaded within 18 frames" }
            Thread.sleep(20)
            frames(1)
            n++
        }
    }

    /** Lets everything settle with the clock running again, including writes on the database's threads. */
    private fun settle() {
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        Thread.sleep(300)
        composeRule.waitForIdle()
    }

    @Test
    fun aDoubleTapOnATrashRow_opensTheReceipt_andNeverRestoresIt() {
        awaitTheList()
        repeat(7) { saveReceipt("row$it", toTrash = true) }
        composeRule.tapMenuEntry(HomeTestTags.MENU_TRASH)
        composeRule.waitUntil(10_000) { count(TrashTestTags.ROW) >= 3 }
        composeRule.waitForIdle()
        val rows = all(TrashTestTags.ROW)
        // Where the trashed receipt screen's full-width Restore lies: open one, measure, go back.
        composeRule.onAllNodesWithTag(TrashTestTags.ROW)[0].performTouchInput { click(Offset(30f * density, centerY)) }
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.RESTORE), timeoutMillis = 10_000)
        composeRule.waitForIdle()
        val restore = bounds(ReceiptDetailTestTags.RESTORE)
        back()
        composeRule.waitUntil(10_000) { count(TrashTestTags.ROW) >= 3 }
        composeRule.waitForIdle()
        val rowRestores = all(TrashTestTags.RESTORE)
        // A point inside a row (outside its own Restore) and inside the receipt screen's Restore, towards its right
        // end, which the screen sliding in from the right covers first.
        val point = rows.reversed().flatMap { row ->
            val r = row.intersect(restore)
            if (r.isEmpty) emptyList() else listOf(r.right - 8f, r.right - 40f, r.center.x).map { Offset(it, r.center.y) }
        }.firstOrNull { p -> rowRestores.none { it.contains(p) } }
        assertNotNull("A row lies where the receipt screen's Restore is", point)
        val before = trashCount()

        composeRule.mainClock.autoAdvance = false
        tap(point!!)
        secondTapMomentAfterOpening { count(ReceiptDetailTestTags.RESTORE) == 1 }
        // The receipt screen has slid over the point: its Restore is under the finger now.
        assertTrue(bounds(ReceiptDetailTestTags.RESTORE).contains(point))
        tap(point)
        frames(3)
        settle()

        assertEquals(before, trashCount())
        assertEquals(1, count(ReceiptDetailTestTags.TRASH_BANNER))
    }

    @Test
    fun aDoubleTapOnAListRow_opensTheReceipt_andNeverTogglesItsInfoStrip() {
        awaitTheList()
        repeat(12) { saveReceipt("list$it", toTrash = false) }
        composeRule.waitUntil(10_000) { count(HomeTestTags.RECEIPT_ROW) >= 4 }
        composeRule.waitForIdle()
        val rows = all(HomeTestTags.RECEIPT_ROW)
        // Where the receipt screen's info strip lies (outside its "Add note"): open one, measure, go back.
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW)[0].performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.INFO_STRIP), timeoutMillis = 10_000)
        composeRule.waitForIdle()
        val strip = bounds(ReceiptDetailTestTags.INFO_STRIP)
        val stripButton = bounds(ReceiptDetailTestTags.EDIT_NOTE)
        assertEquals(showDetails, infoStripClickLabel())
        back()
        composeRule.waitUntil(10_000) { count(HomeTestTags.RECEIPT_ROW) >= 4 }
        composeRule.waitForIdle()
        // A point inside a row and inside the strip, outside its button, towards the right (covered first).
        val point = rows.flatMap { row ->
            val r = row.intersect(strip)
            if (r.isEmpty) emptyList() else listOf(r.right - 8f, r.right - 40f, r.center.x).map { Offset(it, r.center.y) }
        }.firstOrNull { p -> !stripButton.contains(p) }
        assertNotNull("A row lies where the receipt screen's info strip is", point)

        composeRule.mainClock.autoAdvance = false
        tap(point!!)
        secondTapMomentAfterOpening { count(ReceiptDetailTestTags.INFO_STRIP) == 1 }
        // The receipt screen has slid over the point: its info strip is under the finger now.
        assertTrue(bounds(ReceiptDetailTestTags.INFO_STRIP).contains(point))
        tap(point)
        frames(3)
        settle()

        assertEquals(1, count(ReceiptDetailTestTags.SCREEN))
        assertEquals(showDetails, infoStripClickLabel())
    }

    private val showDetails get() = composeRule.activity.getString(R.string.detail_show_details)

    /** What a tap on the info strip would do now: "Show details" while it is collapsed, "Show less" once expanded. */
    private fun infoStripClickLabel() = composeRule.onNodeWithTag(ReceiptDetailTestTags.INFO_STRIP)
        .fetchSemanticsNode().config.getOrNull(SemanticsActions.OnClick)?.label

    @Test
    fun aDoubleTapOnMoveToTrashsConfirm_neverOpensTheReceiptTheListShowsThere() {
        awaitTheList()
        repeat(8) { saveReceipt("trash$it", toTrash = false) }
        composeRule.waitUntil(10_000) { count(HomeTestTags.RECEIPT_ROW) >= 4 }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW)[0].performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.MOVE_TO_TRASH), timeoutMillis = 10_000)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).performClick()
        composeRule.waitUntilExactlyOneExists(
            hasTestTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CONFIRM),
            timeoutMillis = 10_000,
        )
        composeRule.waitForIdle()
        // The confirm button's centre, in the app window's coordinates (the question is a window of its own).
        val confirm = composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CONFIRM).fetchSemanticsNode()
        val appWindow = composeRule.onNode(isRoot() and hasAnyDescendant(hasTestTag(ReceiptDetailTestTags.SCREEN)))
            .fetchSemanticsNode().positionOnScreen
        val point = Offset(
            confirm.positionOnScreen.x - appWindow.x + confirm.size.width / 2f,
            confirm.positionOnScreen.y - appWindow.y + confirm.size.height / 2f,
        )
        val trashedBefore = trashCount()

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CONFIRM).performClick()
        // The receipt goes to the trash and its screen closes when Room reports it; then the screen slides away to
        // the right and, a moment later, the point is on the list again, on another receipt.
        framesUntil(maxFrames = 15) { count(HomeTestTags.SCAN_FAB) == 1 }
        frames(12)
        assertTrue(all(HomeTestTags.RECEIPT_ROW).any { it.contains(point) })
        tap(point)
        frames(3)
        settle()

        assertEquals(trashedBefore + 1, trashCount())
        assertEquals(0, count(ReceiptDetailTestTags.SCREEN))
        assertEquals(1, count(HomeTestTags.SCAN_FAB))
    }

    @Test
    fun aDoubleTapOnARowsRestore_restoresOnlyThatReceipt() {
        awaitTheList()
        repeat(4) { saveReceipt("restore$it", toTrash = true) }
        composeRule.tapMenuEntry(HomeTestTags.MENU_TRASH)
        composeRule.waitUntil(10_000) { count(TrashTestTags.RESTORE) >= 4 }
        composeRule.waitForIdle()
        val first = all(TrashTestTags.RESTORE).first().center
        val before = trashCount()

        composeRule.mainClock.autoAdvance = false
        tap(first)
        // The restored row goes, and the next row's Restore moves to where the finger is.
        framesUntil { count(TrashTestTags.ROW) == before - 1 }
        assertFalse(all(TrashTestTags.RESTORE).none { it.contains(first) })
        tap(first)
        frames(3)
        settle()

        assertEquals(before - 1, trashCount())
    }

    @Test
    fun aDeliberateTapOnTheNextRowsRestore_aMomentLater_restoresIt() {
        awaitTheList()
        repeat(3) { saveReceipt("again$it", toTrash = true) }
        composeRule.tapMenuEntry(HomeTestTags.MENU_TRASH)
        composeRule.waitUntil(10_000) { count(TrashTestTags.RESTORE) >= 3 }
        composeRule.waitForIdle()
        val first = all(TrashTestTags.RESTORE).first().center
        val before = trashCount()

        composeRule.mainClock.autoAdvance = false
        tap(first)
        framesUntil { count(TrashTestTags.ROW) == before - 1 }
        composeRule.mainClock.advanceTimeBy(400)
        tap(first)
        settle()

        assertEquals(before - 2, trashCount())
    }

    private fun openTheNoteEditor() {
        awaitTheList()
        saveReceipt("note", toTrash = false)
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_ROW).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.EDIT_NOTE), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.NOTE_FIELD), timeoutMillis = 10_000)
    }

    @Test
    fun aDoubleTapOnTheNotesSave_neverAsksToMoveTheReceiptToTheTrash() {
        openTheNoteEditor()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_FIELD).performTextInput("Lunch")
        composeRule.waitForIdle()
        val save = bounds(ReceiptDetailTestTags.NOTE_SAVE)
        // "Move to trash" lies under the editor's Save.
        val point = save.center

        composeRule.mainClock.autoAdvance = false
        tap(point)
        framesUntil(maxFrames = 15) { count(ReceiptDetailTestTags.NOTE_DIALOG) == 0 }
        assertFalse(all(ReceiptDetailTestTags.MOVE_TO_TRASH).none { it.contains(point) })
        tap(point)
        frames(3)
        settle()

        assertEquals(0, count(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG))
        assertEquals(1, count(ReceiptDetailTestTags.SCREEN))
    }

    @Test
    fun aDoubleTapOnTheNoteEditorsClose_neverLeavesTheReceipt() {
        openTheNoteEditor()
        val close = bounds(ReceiptDetailTestTags.NOTE_CANCEL).center

        composeRule.mainClock.autoAdvance = false
        tap(close)
        framesUntil { count(ReceiptDetailTestTags.NOTE_DIALOG) == 0 }
        tap(close)
        frames(3)
        settle()

        assertEquals(1, count(ReceiptDetailTestTags.SCREEN))
        assertEquals(0, count(HomeTestTags.SCAN_FAB))
    }
}
