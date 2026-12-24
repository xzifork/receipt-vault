package com.receiptvault.app

import android.app.Activity
import android.app.Application
import android.net.Uri
import android.os.Bundle
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.lifecycle.ViewModelProvider
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.testutil.tapMenuEntry
import com.receiptvault.app.ui.HomeKey
import com.receiptvault.app.ui.ReceiptDetailKey
import com.receiptvault.app.ui.TrashKey
import com.receiptvault.app.ui.TrashedReceiptKey
import com.receiptvault.app.ui.close
import com.receiptvault.app.ui.detail.EditorTab
import com.receiptvault.app.ui.detail.ReceiptDetailTestTags
import com.receiptvault.app.ui.home.HomeTestTags
import com.receiptvault.app.ui.home.HomeViewModel
import com.receiptvault.app.ui.openReceipt
import com.receiptvault.app.ui.openTrash
import com.receiptvault.app.ui.openTrashedReceipt
import com.receiptvault.app.ui.trash.TrashTestTags
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * Navigation in the real app: list → receipt → back, the list's trash icon → trash → a receipt in the trash, the
 * double-tap guards, what survives activity recreation (rotation), the messages after moving to the trash and
 * restoring, that the list keeps the activity-scoped HomeViewModel, and the "New" marks across all of it.
 */
@RunWith(AndroidJUnit4::class)
class NavigationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val container get() = (composeRule.activity.application as ReceiptVaultApp).container

    private fun string(id: Int) = composeRule.activity.getString(id)

    /** Waits for the list, then saves a receipt with [pages] pages and waits for its row. */
    private fun listWithOneReceipt(pages: Int) {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        runBlocking {
            withTimeout(10_000) { container.databaseStatus.first { it == DatabaseStatus.READY } }
            val uris = (0 until pages).map { scannerOutputFile(composeRule.activity, "nav_$it.jpg", jpegBytes()) }
            container.receiptRepository.createReceipt(uris, ReceiptSource.SCAN)
        }
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
    }

    private fun openTheReceipt() {
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_ROW).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SCREEN), timeoutMillis = 10_000)
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(HomeTestTags.SCAN_FAB).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun assertOnTheList() {
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SCREEN).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).assertIsDisplayed()
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_ROW).assertIsDisplayed()
    }

    private fun recreate() {
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()
    }

    @Test
    fun tapARow_opensTheReceipt_andSystemBackReturnsToTheList() {
        listWithOneReceipt(pages = 2)

        openTheReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertTextEquals("1 / 2")

        Espresso.pressBack()
        assertOnTheList()
    }

    @Test
    fun theBackArrowReturnsToTheList() {
        listWithOneReceipt(pages = 1)
        openTheReceipt()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.BACK).performClick()

        assertOnTheList()
    }

    @Test
    fun aSecondTapWhileTheReceiptOpens_isIgnored() {
        listWithOneReceipt(pages = 1)

        // Two taps before any frame is drawn: the second one finds the receipt screen already on the back stack.
        composeRule.mainClock.autoAdvance = false
        val row = composeRule.onNodeWithTag(HomeTestTags.RECEIPT_ROW)
        row.performClick()
        row.performClick()
        composeRule.mainClock.autoAdvance = true
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SCREEN), timeoutMillis = 10_000)

        // One Back returns to the list, so only one receipt screen was stacked (back stack size 2).
        Espresso.pressBack()
        assertOnTheList()
    }

    @Test
    fun backStackHelpers_openOnlyFromTheList_andCloseOnlyTheTopScreen() {
        val backStack = NavBackStack<NavKey>(HomeKey)
        // openReceipt says whether it opened, so only an opened receipt loses its "New" mark.
        assertTrue(backStack.openReceipt(5))
        assertFalse(backStack.openReceipt(6))
        assertEquals(listOf(HomeKey, ReceiptDetailKey(5)), backStack.toList())

        // A stale close (the receipt screen is no longer on top) does nothing; the list is never closed.
        backStack.close(ReceiptDetailKey(6))
        assertEquals(listOf(HomeKey, ReceiptDetailKey(5)), backStack.toList())
        backStack.close(ReceiptDetailKey(5))
        backStack.close(ReceiptDetailKey(5))
        backStack.close(HomeKey)
        assertEquals(listOf<NavKey>(HomeKey), backStack.toList())

        // The trash opens only from the list, a trashed receipt only from the trash.
        backStack.openTrashedReceipt(7)
        backStack.openTrash()
        backStack.openTrash()
        backStack.openReceipt(5)
        assertEquals(listOf(HomeKey, TrashKey), backStack.toList())
        backStack.openTrashedReceipt(7)
        backStack.openTrashedReceipt(8)
        backStack.openTrash()
        assertEquals(listOf(HomeKey, TrashKey, TrashedReceiptKey(7)), backStack.toList())
        backStack.close(TrashKey)
        assertEquals(listOf(HomeKey, TrashKey, TrashedReceiptKey(7)), backStack.toList())
        backStack.close(TrashedReceiptKey(7))
        backStack.close(TrashKey)
        assertEquals(listOf<NavKey>(HomeKey), backStack.toList())
    }

    @Test
    fun recreation_keepsTheReceiptScreenAndItsCurrentPage() {
        listWithOneReceipt(pages = 3)
        openTheReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertTextEquals("2 / 3")

        recreate()

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SCREEN), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertTextEquals("2 / 3")
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_FAB).assertCountEquals(0)
    }

    @Test
    fun recreation_keepsAnOpenNoteDialogWithItsTypedDraft() {
        listWithOneReceipt(pages = 1)
        openTheReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.EDITOR), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.editorTab(EditorTab.NOTE)).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_FIELD).performTextInput("Typed before rotation")

        recreate()

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.EDITOR), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_FIELD).assert(hasText("Typed before rotation"))

        // Saving still works after the recreation, and the note shows in the list after going back.
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_SAVE).performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(ReceiptDetailTestTags.EDITOR).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE).assertTextEquals("Typed before rotation")
        Espresso.pressBack()
        assertOnTheList()
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_NOTE, useUnmergedTree = true)
            .assertTextEquals("Typed before rotation")
    }

    @Test
    fun systemBackInTheEditor_withAChange_asksDiscardChanges_andNeverLeavesTheReceipt() {
        listWithOneReceipt(pages = 1)
        openTheReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.EDITOR), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.editorTab(EditorTab.NOTE)).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_FIELD).performTextInput("Typed")

        Espresso.pressBack()

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.DISCARD_DIALOG), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DISCARD_KEEP).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_FIELD).assert(hasText("Typed"))

        Espresso.pressBack()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.DISCARD_DIALOG), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DISCARD_CONFIRM).performClick()
        composeRule.waitForIdle()
        // Discard closed the editor only: the receipt screen is still there, its note untouched.
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.EDITOR).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SCREEN).assertIsDisplayed()
        assertEquals(null, runBlocking { container.receiptRepository.observeReceiptList().first() }.single().note)

        // Without the editor, Back leaves the receipt as before.
        Espresso.pressBack()
        assertOnTheList()
    }

    // --- The info strip remembers whether it was expanded ---

    private fun stripSays(label: String) = SemanticsMatcher("strip click label \"$label\"") { node ->
        node.config.getOrNull(SemanticsActions.OnClick)?.label == label
    }

    private fun assertStrip(expanded: Boolean) {
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.INFO_STRIP), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.INFO_STRIP)
            .assert(stripSays(if (expanded) "Show less" else "Show details"))
    }

    private fun toggleTheStrip() {
        composeRule.onNodeWithTag(ReceiptDetailTestTags.INFO_STRIP).performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
    }

    @Test
    fun theExpandedStrip_carriesToTheNextReceipt_andAcrossRecreation() {
        listWithOneReceipt(pages = 1)
        saveReceipts(1, "second")
        composeRule.waitUntil(10_000) { composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW).fetchSemanticsNodes().size == 2 }

        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW)[0].performClick()
        assertStrip(expanded = false)
        toggleTheStrip()
        assertStrip(expanded = true)
        Espresso.pressBack()
        assertOnTheListWithRows()

        // Another receipt opens expanded.
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW)[1].performClick()
        assertStrip(expanded = true)

        recreate()
        assertStrip(expanded = true)
        recreateWithNewViewModels()
        assertStrip(expanded = true)

        // Collapsing is remembered too.
        toggleTheStrip()
        Espresso.pressBack()
        assertOnTheListWithRows()
        composeRule.waitUntil(10_000) { composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW).fetchSemanticsNodes().size == 2 }
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW)[0].performClick()
        assertStrip(expanded = false)
    }

    @Test
    fun aReceiptInTheTrash_opensCollapsed_evenWhenTheFlagIsExpanded_andExpandingItThereLeavesTheFlag() {
        listWithOneReceipt(pages = 1)
        receiptInTheTrash(pages = 1)

        // The list's flag: collapsed. Expanding a trashed receipt's strip does not change it.
        openTheTrash()
        openTheTrashedReceipt()
        assertStrip(expanded = false)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.RESTORE).assertIsDisplayed()
        toggleTheStrip()
        assertStrip(expanded = true)
        Espresso.pressBack()
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.SCREEN), timeoutMillis = 10_000)
        Espresso.pressBack()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        openTheReceipt()
        assertStrip(expanded = false)

        // The list's flag: expanded. A trashed receipt still opens collapsed, with its banner and Restore.
        toggleTheStrip()
        assertStrip(expanded = true)
        Espresso.pressBack()
        assertOnTheList()
        openTheTrash()
        openTheTrashedReceipt()
        assertStrip(expanded = false)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.TRASH_BANNER).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.RESTORE).assertIsDisplayed()
    }

    @Test
    fun recreation_keepsAnOpenMoveToTrashQuestion_andMovingThenReturnsToTheListWithTheMessage() {
        listWithOneReceipt(pages = 2)
        openTheReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG).assertIsDisplayed()

        recreate()

        composeRule.waitUntilExactlyOneExists(
            hasTestTag(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG),
            timeoutMillis = 10_000,
        )
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CONFIRM).performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.EMPTY), timeoutMillis = 10_000)
        composeRule.waitUntilExactlyOneExists(hasText(string(R.string.moved_to_trash)), timeoutMillis = 10_000)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SCREEN).assertCountEquals(0)
        // Moving to the trash deletes nothing: the files and the row are still there, in the trash.
        val trash = runBlocking { container.receiptRepository.observeTrash().first() }.single()
        assertEquals(2, trash.pageCount)
        assertEquals(1, container.receiptFiles.receiptsRoot.list().orEmpty().size)
        assertTrue(container.receiptFiles.receiptDir(trash.uuid).listFiles().orEmpty().size == 2)
        assertEquals(emptyList<String>(), container.receiptFiles.deleteMarkerNames())
    }

    @Test
    fun movingToTheTrash_showsExactlyOneMessage_alsoWithARecreationRightAfterTheMove() {
        listWithOneReceipt(pages = 1)
        openTheReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CONFIRM).performClick()

        val message = string(R.string.moved_to_trash)
        composeRule.waitUntilExactlyOneExists(hasText(message), timeoutMillis = 10_000)
        // No action button: there is no Undo.
        composeRule.onAllNodesWithText("Undo").assertCountEquals(0)

        // A recreation right after the move: the receipt screen is gone, so nothing can report the move again.
        recreate()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.EMPTY), timeoutMillis = 10_000)
        repeat(4) {
            composeRule.onAllNodesWithText(message).assertCountEquals(0)
            composeRule.mainClock.advanceTimeBy(500)
            composeRule.waitForIdle()
        }
    }

    @Test
    fun movingToTheTrash_withoutARecreation_showsTheMessageOnce() {
        listWithOneReceipt(pages = 1)
        openTheReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CONFIRM).performClick()

        val message = string(R.string.moved_to_trash)
        composeRule.waitUntilExactlyOneExists(hasText(message), timeoutMillis = 10_000)
        composeRule.waitUntil(15_000) { composeRule.onAllNodesWithText(message).fetchSemanticsNodes().isEmpty() }
        repeat(4) {
            composeRule.mainClock.advanceTimeBy(500)
            composeRule.waitForIdle()
            composeRule.onAllNodesWithText(message).assertCountEquals(0)
        }
    }

    // --- The trash ---

    /** Saves a receipt with [pages] pages and moves it to the trash; returns its uuid. */
    private fun receiptInTheTrash(pages: Int, name: String = "trash"): String = runBlocking {
        withTimeout(10_000) { container.databaseStatus.first { it == DatabaseStatus.READY } }
        val uris = (0 until pages).map { scannerOutputFile(composeRule.activity, "${name}_$it.jpg", jpegBytes()) }
        val uuid = container.receiptRepository.createReceipt(uris, ReceiptSource.SCAN)
        val id = container.receiptRepository.observeReceiptList().first().single { it.uuid == uuid }.id
        check(container.receiptRepository.moveToTrash(id))
        uuid
    }

    private fun openTheTrash() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        composeRule.tapMenuEntry(HomeTestTags.MENU_TRASH)
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.SCREEN), timeoutMillis = 10_000)
    }

    private fun openTheTrashedReceipt() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.ROW), timeoutMillis = 10_000)
        // A tap on the row's left part (its days left), away from its Restore button.
        composeRule.onNodeWithTag(TrashTestTags.ROW).performTouchInput { click(percentOffset(0.05f, 0.5f)) }
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.TRASH_BANNER), timeoutMillis = 10_000)
    }

    @Test
    fun aReceiptOpenedFromTheTrash_isRestored_andTheTrashSaysSo() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        val uuid = receiptInTheTrash(pages = 2)
        openTheTrash()
        composeRule.onNodeWithTag(TrashTestTags.COUNT).assertTextEquals("1 receipt. ${string(R.string.trash_info)}")
        openTheTrashedReceipt()
        composeRule.onNodeWithText("In the trash, 30 days left").assertIsDisplayed()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.RESTORE).performClick()

        composeRule.waitUntilExactlyOneExists(hasText(string(R.string.receipt_restored)), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(TrashTestTags.SCREEN).assertIsDisplayed()
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.EMPTY_STATE), timeoutMillis = 10_000)
        Espresso.pressBack()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        assertEquals(listOf(uuid), runBlocking { container.receiptRepository.observeReceiptList().first() }.map { it.uuid })
    }

    @Test
    fun aReceiptOpenedFromTheTrash_isDeletedPermanently_withEveryFile() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        val uuid = receiptInTheTrash(pages = 3)
        val dir = container.receiptFiles.receiptDir(uuid)
        assertTrue(dir.isDirectory)
        openTheTrash()
        openTheTrashedReceipt()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY).performClick()
        composeRule.onNodeWithText(
            "This receipt and its 3 pages will be removed. This can't be undone.",
        ).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY_CONFIRM).performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.EMPTY_STATE), timeoutMillis = 10_000)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SCREEN).assertCountEquals(0)
        // The row goes first (the screen closes on it), then the directory and the marker.
        composeRule.waitUntil(10_000) { !dir.exists() && container.receiptFiles.deleteMarkerNames().isEmpty() }
    }

    @Test
    fun emptyTrash_asksFirst_thenDeletesEveryReceiptShown() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        val first = receiptInTheTrash(pages = 1, name = "first")
        val second = receiptInTheTrash(pages = 2, name = "second")
        openTheTrash()
        composeRule.waitUntil(10_000) { composeRule.onAllNodesWithTag(TrashTestTags.ROW).fetchSemanticsNodes().size == 2 }

        composeRule.onNodeWithTag(TrashTestTags.EMPTY_TRASH).performClick()
        composeRule.onNodeWithText("All 2 receipts will be removed. This can't be undone.").assertIsDisplayed()
        composeRule.onNodeWithTag(TrashTestTags.EMPTY_DIALOG_CONFIRM).performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.EMPTY_STATE), timeoutMillis = 10_000)
        composeRule.onNodeWithText(string(R.string.trash_empty_title)).assertIsDisplayed()
        composeRule.onAllNodesWithTag(TrashTestTags.EMPTY_TRASH).assertCountEquals(0)
        composeRule.waitUntil(10_000) {
            !container.receiptFiles.receiptDir(first).exists() && !container.receiptFiles.receiptDir(second).exists()
        }
    }

    @Test
    fun recreation_keepsTheTrash_theTrashedReceipt_andTheirQuestions() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        val uuid = receiptInTheTrash(pages = 1)
        openTheTrash()
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.ROW), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(TrashTestTags.EMPTY_TRASH).performClick()
        composeRule.onNodeWithTag(TrashTestTags.EMPTY_DIALOG).assertIsDisplayed()

        recreate()

        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.EMPTY_DIALOG), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(TrashTestTags.EMPTY_DIALOG_CANCEL).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(TrashTestTags.SCREEN).assertIsDisplayed()

        openTheTrashedReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY_DIALOG).assertIsDisplayed()

        recreate()

        composeRule.waitUntilExactlyOneExists(
            hasTestTag(ReceiptDetailTestTags.DELETE_PERMANENTLY_DIALOG),
            timeoutMillis = 10_000,
        )
        composeRule.onNodeWithTag(ReceiptDetailTestTags.TRASH_BANNER).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY_CANCEL).performClick()
        composeRule.waitForIdle()
        // Cancel deleted nothing; Back returns to the trash, and Back again to the list.
        assertTrue(container.receiptFiles.receiptDir(uuid).isDirectory)
        Espresso.pressBack()
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.SCREEN), timeoutMillis = 10_000)
        Espresso.pressBack()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
    }

    @Test
    fun aSecondTapOnATrashRow_isIgnored() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        receiptInTheTrash(pages = 1)
        openTheTrash()
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.ROW), timeoutMillis = 10_000)

        composeRule.mainClock.autoAdvance = false
        val row = composeRule.onNodeWithTag(TrashTestTags.ROW)
        row.performTouchInput { click(percentOffset(0.05f, 0.5f)) }
        row.performTouchInput { click(percentOffset(0.05f, 0.5f)) }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.TRASH_BANNER), timeoutMillis = 10_000)

        // One Back returns to the trash, so only one receipt screen was stacked.
        Espresso.pressBack()
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.SCREEN), timeoutMillis = 10_000)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SCREEN).assertCountEquals(0)
    }

    @Test
    fun theListKeepsTheActivityScopedHomeViewModel() {
        listWithOneReceipt(pages = 1)
        openTheReceipt()
        Espresso.pressBack()
        assertOnTheList()

        // A scan result delivered to the activity's HomeViewModel (as the scanner's result launcher does), for a
        // page that blocks while it is read and then turns out unreadable.
        val activityViewModel = ViewModelProvider(
            composeRule.activity,
            HomeViewModel.factory(container),
        )[HomeViewModel::class.java]
        val page = Uri.parse("content://com.receiptvault.test/blocked/page.jpg")
        val release = CountDownLatch(1)
        // The repository reads through the application's ContentResolver.
        shadowOf(composeRule.activity.applicationContext.contentResolver).registerInputStreamSupplier(page) {
            release.await(10, TimeUnit.SECONDS)
            object : InputStream() {
                override fun read(): Int = throw IOException("unreadable test page")
            }
        }
        composeRule.runOnUiThread { activityViewModel.onScanFinished(listOf(page)) }

        // The list screen observes that same instance: it shows the progress bar, then the error message.
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SAVING), timeoutMillis = 10_000)
        release.countDown()
        composeRule.waitUntilExactlyOneExists(hasText(string(R.string.save_failed)), timeoutMillis = 10_000)
        composeRule.onAllNodesWithTag(HomeTestTags.SAVING).assertCountEquals(0)
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW).onFirst().assertIsDisplayed()
    }

    // --- "New" marks ---

    private val activityHomeViewModel: HomeViewModel
        get() = ViewModelProvider(composeRule.activity, HomeViewModel.factory(container))[HomeViewModel::class.java]

    /** A scan result delivered to the activity's HomeViewModel, as the scanner's result launcher does. */
    private fun scanThroughTheApp(name: String): String {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        val before = runBlocking { container.receiptRepository.observeReceiptList().first() }.map { it.uuid }.toSet()
        val page = scannerOutputFile(composeRule.activity, "$name.jpg", jpegBytes())
        val viewModel = activityHomeViewModel
        composeRule.runOnUiThread { viewModel.onScanFinished(listOf(page)) }
        var created: String? = null
        composeRule.waitUntil(10_000) {
            created = runBlocking { container.receiptRepository.observeReceiptList().first() }
                .map { it.uuid }.firstOrNull { it !in before }
            created != null
        }
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(HomeTestTags.SAVING, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
        return created!!
    }

    /** How many rows show "New" right now. */
    private fun markedRows(): Int {
        composeRule.waitForIdle()
        return composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_NEW, useUnmergedTree = true).fetchSemanticsNodes().size
    }

    private fun awaitMarkedRows(count: Int) {
        composeRule.waitUntil(10_000) { markedRows() == count }
    }

    @Test
    fun aScannedReceiptStaysMarked_throughTheTrashAndTheMenu_untilItIsOpened() {
        scanThroughTheApp("marked")
        awaitMarkedRows(1)

        // Opening the trash and going back keeps the mark.
        openTheTrash()
        Espresso.pressBack()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        assertEquals(1, markedRows())

        // Opening the ⋮ menu and closing it keeps the mark.
        composeRule.onNodeWithTag(HomeTestTags.MORE).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.MENU), timeoutMillis = 10_000)
        Espresso.pressBack()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(HomeTestTags.MENU).fetchSemanticsNodes().isEmpty()
        }
        assertEquals(1, markedRows())

        // Opening the receipt clears it.
        openTheReceipt()
        Espresso.pressBack()
        assertOnTheList()
        assertEquals(0, markedRows())
    }

    @Test
    fun aSecondTapOnAnotherRowWhileTheFirstOpens_doesNotClearItsMark() {
        // Two scans: only the newest (the list's first row) is marked, as the second arrival replaced the batch.
        scanThroughTheApp("first")
        val marked = scanThroughTheApp("second")
        awaitMarkedRows(1)
        assertEquals(marked, runBlocking { container.receiptRepository.observeReceiptList().first() }.first().uuid)

        // Two taps before any frame is drawn: the unmarked row opens, then the marked row's tap is ignored.
        composeRule.mainClock.autoAdvance = false
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW)[1].performClick()
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW)[0].performClick()
        composeRule.mainClock.autoAdvance = true
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SCREEN), timeoutMillis = 10_000)

        // The ignored tap on the marked row did not clear its mark.
        Espresso.pressBack()
        assertOnTheListWithRows()
        assertEquals(1, markedRows())
    }

    private fun assertOnTheListWithRows() {
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SCREEN).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).assertIsDisplayed()
    }

    /** [count] receipts saved directly (newest last), so the list is longer than the screen. */
    private fun saveReceipts(count: Int, name: String) = runBlocking {
        repeat(count) { i ->
            container.receiptRepository.createReceipt(
                listOf(scannerOutputFile(composeRule.activity, "${name}_$i.jpg", jpegBytes())),
                ReceiptSource.SCAN,
            )
        }
    }

    private fun rowOf(uuid: String) = runBlocking { container.receiptRepository.observeReceiptList().first() }
        .single { it.uuid == uuid }

    @Test
    fun aReceiptRestoredFromATrashRow_isMarkedInTheList_andTheListDoesNotScrollToIt() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        // The oldest receipt, so it is at the bottom of a list longer than the screen.
        val restored = receiptInTheTrash(pages = 1, name = "oldest")
        saveReceipts(12, "newer")
        openTheTrash()
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.RESTORE), timeoutMillis = 10_000)

        composeRule.onNodeWithTag(TrashTestTags.RESTORE).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.EMPTY_STATE), timeoutMillis = 10_000)
        Espresso.pressBack()

        composeRule.waitUntil(10_000) { composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW).fetchSemanticsNodes().isNotEmpty() }
        // Still at the top: the restored receipt (the oldest) is not scrolled into view.
        assertEquals(0, markedRows())
        val restoredRow = hasContentDescription(", new", substring = true)
        composeRule.onNodeWithTag(HomeTestTags.LIST).performScrollToNode(restoredRow)
        composeRule.onNode(restoredRow).assertIsDisplayed()
        assertEquals(1, markedRows())
        assertEquals(restored, rowOf(restored).uuid)
    }

    @Test
    fun aReceiptRestoredOnItsOwnScreen_isMarkedInTheList() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        receiptInTheTrash(pages = 1)
        openTheTrash()
        openTheTrashedReceipt()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.RESTORE).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.EMPTY_STATE), timeoutMillis = 10_000)
        Espresso.pressBack()

        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        awaitMarkedRows(1)
    }

    /** Recreates the activity as after process death: the saved state is restored, but every view model is new. */
    private fun recreateWithNewViewModels() {
        val app = composeRule.activity.application
        val clearOnDestroy = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityDestroyed(activity: Activity) {
                // The retained store is handed to the new activity: emptied here, it brings no view model along.
                if (activity is MainActivity) activity.viewModelStore.clear()
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        }
        val before = activityHomeViewModel
        app.registerActivityLifecycleCallbacks(clearOnDestroy)
        try {
            recreate()
        } finally {
            app.unregisterActivityLifecycleCallbacks(clearOnDestroy)
        }
        assertTrue("A new HomeViewModel after the restore", activityHomeViewModel !== before)
    }

    @Test
    fun marks_surviveARotation_andARestoreFromSavedStateWithNewViewModels() {
        scanThroughTheApp("survives")
        awaitMarkedRows(1)
        val viewModel = activityHomeViewModel

        recreate()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        assertTrue(activityHomeViewModel === viewModel)
        awaitMarkedRows(1)

        recreateWithNewViewModels()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        awaitMarkedRows(1)

        // And opening it still clears it.
        openTheReceipt()
        Espresso.pressBack()
        assertOnTheList()
        assertEquals(0, markedRows())
    }
}
