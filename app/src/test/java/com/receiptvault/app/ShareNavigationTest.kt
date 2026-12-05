package com.receiptvault.app

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.testutil.tapMenuEntry
import com.receiptvault.app.testutil.clearFileProviderRootCache
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.ui.detail.ReceiptDetailTestTags
import com.receiptvault.app.ui.home.HomeTestTags
import com.receiptvault.app.ui.trash.TrashTestTags
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * Share in the real app (docs/plans/step-4c-share-receipt.md, section 7): the share sheet's URIs reach the stored bytes
 * through the app's own provider, "Share 2 of 3 pages?" survives a rotation, and a receipt opened from the trash has
 * no Share.
 */
@RunWith(AndroidJUnit4::class)
class ShareNavigationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val container get() = (composeRule.activity.application as ReceiptVaultApp).container

    @Before
    fun setUp() {
        clearFileProviderRootCache()
    }

    /** Saves a receipt with [pages] pages, opens it from the list and returns its stored page files. */
    private fun openAReceipt(pages: Int): List<File> {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        val files = runBlocking {
            withTimeout(10_000) { container.databaseStatus.first { it == DatabaseStatus.READY } }
            val uris = (0 until pages).map { scannerOutputFile(composeRule.activity, "share_nav_$it.jpg", jpegBytes()) }
            val uuid = container.receiptRepository.createReceipt(uris, ReceiptSource.SCAN)
            val id = container.receiptRepository.observeReceiptList().first().single { it.uuid == uuid }.id
            container.database.pagesOfReceipt(id).map { container.receiptFiles.pageFile(uuid, it.fileName) }
        }
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_ROW).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SHARE), timeoutMillis = 10_000)
        composeRule.waitForIdle()
        return files
    }

    private fun startedSendIntent(): Intent {
        val shadow = shadowOf(composeRule.activity)
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            shadow.peekNextStartedActivity() != null
        }
        val chooser = shadow.nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertNull(shadow.nextStartedActivity)
        return chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
    }

    @Test
    fun share_opensTheShareSheet_whoseUrisReadTheStoredPages() {
        val pages = openAReceipt(pages = 2)

        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE).performClick()

        val send = startedSendIntent()
        val uris = send.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
        assertEquals(2, uris.size)
        uris.zip(pages).forEach { (uri, file) ->
            assertEquals("${composeRule.activity.packageName}.share", uri.authority)
            val read = composeRule.activity.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            assertArrayEquals(file.readBytes(), read)
        }
        assertTrue(uris.map { it.getQueryParameter("displayName")!! }.all { it.matches(Regex("receipt-.*-page-[12]-of-2\\.jpg")) })
    }

    /**
     * The share sheet covers the app; coming back resumes the activity, and only then does Share work again (a tap while
     * the share sheet opens starts nothing).
     */
    @Test
    fun afterReturningFromTheShareSheet_shareWorksAgain() {
        openAReceipt(pages = 1)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE).performClick()
        startedSendIntent()

        // Still in the app (the share sheet has not covered it yet): a second tap starts nothing.
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE).performClick()
        composeRule.waitForIdle()
        assertNull(shadowOf(composeRule.activity).nextStartedActivity)

        // The share sheet covers the activity, and the owner comes back.
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE).performClick()
        val second = startedSendIntent()
        assertEquals(Intent.ACTION_SEND, second.action)
    }

    @Test
    fun theShare2Of3Question_survivesARotation() {
        val pages = openAReceipt(pages = 3)
        assertTrue(pages[1].delete())

        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG), timeoutMillis = 10_000)
        composeRule.onNodeWithText("Share 2 of 3 pages?").assertIsDisplayed()

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG), timeoutMillis = 10_000)
        composeRule.onNodeWithText("Share 2 of 3 pages?").assertIsDisplayed()
        composeRule.onNodeWithText("Page 2 is missing.").assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_CONFIRM).performClick()

        val send = startedSendIntent()
        val names = send.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)!!.map { it.lastPathSegment }
        assertEquals(listOf(pages[0].name, pages[2].name), names)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG).assertCountEquals(0)
    }

    /** Save to gallery's question (step 4c, section 10) survives a rotation too; Cancel then saves nothing. */
    @Test
    fun theSaveToGalleryQuestion_survivesARotation() {
        val pages = openAReceipt(pages = 3)
        assertTrue(pages[1].delete())

        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SAVE_QUESTION_DIALOG), timeoutMillis = 10_000)
        composeRule.onNodeWithText("Save 2 of 3 pages to gallery?").assertIsDisplayed()

        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SAVE_QUESTION_DIALOG), timeoutMillis = 10_000)
        composeRule.onNodeWithText("Save 2 of 3 pages to gallery?").assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_CANCEL).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_QUESTION_DIALOG).assertCountEquals(0)
    }

    @Test
    fun aReceiptOpenedFromTheTrash_hasNoShare() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        runBlocking {
            withTimeout(10_000) { container.databaseStatus.first { it == DatabaseStatus.READY } }
            val uris = listOf(scannerOutputFile(composeRule.activity, "share_trash.jpg", jpegBytes()))
            val uuid = container.receiptRepository.createReceipt(uris, ReceiptSource.SCAN)
            val id = container.receiptRepository.observeReceiptList().first().single { it.uuid == uuid }.id
            check(container.receiptRepository.moveToTrash(id))
        }
        composeRule.tapMenuEntry(HomeTestTags.MENU_TRASH)
        composeRule.waitUntilExactlyOneExists(hasTestTag(TrashTestTags.ROW), timeoutMillis = 10_000)
        // A tap on the row's left part (its days left), away from its Restore button.
        composeRule.onNodeWithTag(TrashTestTags.ROW).performTouchInput { click(percentOffset(0.05f, 0.5f)) }
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.RESTORE), timeoutMillis = 10_000)

        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.EDIT_NOTE).assertCountEquals(0)
    }
}
