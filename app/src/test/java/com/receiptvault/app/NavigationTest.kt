package com.receiptvault.app

import android.net.Uri
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import com.receiptvault.app.ui.HomeKey
import com.receiptvault.app.ui.ReceiptDetailKey
import com.receiptvault.app.ui.close
import com.receiptvault.app.ui.openReceipt
import com.receiptvault.app.ui.detail.ReceiptDetailTestTags
import com.receiptvault.app.ui.home.HomeTestTags
import com.receiptvault.app.ui.home.HomeViewModel
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * Navigation in the real app: list → receipt → back, the double-tap guard, what survives activity recreation
 * (rotation), and that the list keeps the activity-scoped HomeViewModel.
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
        composeRule.onNodeWithText(string(R.string.detail_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertTextEquals("Page 1 of 2")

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
        backStack.openReceipt(5)
        backStack.openReceipt(6)
        assertEquals(listOf(HomeKey, ReceiptDetailKey(5)), backStack.toList())

        // A stale close (the receipt screen is no longer on top) does nothing; the list is never closed.
        backStack.close(ReceiptDetailKey(6))
        assertEquals(listOf(HomeKey, ReceiptDetailKey(5)), backStack.toList())
        backStack.close(ReceiptDetailKey(5))
        backStack.close(ReceiptDetailKey(5))
        backStack.close(HomeKey)
        assertEquals(listOf<NavKey>(HomeKey), backStack.toList())
    }

    @Test
    fun recreation_keepsTheReceiptScreenAndItsCurrentPage() {
        listWithOneReceipt(pages = 3)
        openTheReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertTextEquals("Page 2 of 3")

        recreate()

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SCREEN), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertTextEquals("Page 2 of 3")
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_FAB).assertCountEquals(0)
    }

    @Test
    fun recreation_keepsAnOpenNoteDialogWithItsTypedDraft() {
        listWithOneReceipt(pages = 1)
        openTheReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_FIELD).performTextInput("Typed before rotation")

        recreate()

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.NOTE_DIALOG), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_FIELD).assert(hasText("Typed before rotation"))

        // Saving still works after the recreation, and the note shows in the list after going back.
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_SAVE).performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag(ReceiptDetailTestTags.NOTE_DIALOG).fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE).assertTextEquals("Typed before rotation")
        Espresso.pressBack()
        assertOnTheList()
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_NOTE, useUnmergedTree = true)
            .assertTextEquals("Typed before rotation")
    }

    @Test
    fun recreation_keepsAnOpenDeleteQuestion_andDeleteThenReturnsToAnEmptyList() {
        listWithOneReceipt(pages = 2)
        openTheReceipt()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_DIALOG).assertIsDisplayed()

        recreate()

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.DELETE_DIALOG), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_CONFIRM).performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.EMPTY), timeoutMillis = 10_000)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SCREEN).assertCountEquals(0)
        val receiptsRoot = container.receiptFiles.receiptsRoot
        assertEquals(emptyList<String>(), receiptsRoot.list().orEmpty().toList())
        assertEquals(emptyList<String>(), container.receiptFiles.deleteMarkerNames())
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
}
