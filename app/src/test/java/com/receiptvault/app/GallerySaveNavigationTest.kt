package com.receiptvault.app

import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.testutil.FakeMediaStore
import com.receiptvault.app.testutil.GalleryTestApp
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.ui.detail.ReceiptDetailTestTags
import com.receiptvault.app.ui.home.HomeTestTags
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Save to gallery in the real app (docs/plans/step-4c-share-receipt.md, section 10; docs/plans/step-4f-simplify.md,
 * B6), against a fake gallery: while a save runs, "Saving…" blocks the receipt screen and Back does not leave it; the
 * result shows on the receipt screen.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = GalleryTestApp::class)
class GallerySaveNavigationTest {

    @get:Rule(order = 0)
    val folder = TemporaryFolder()

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val container get() = (composeRule.activity.application as ReceiptVaultApp).container
    private lateinit var media: FakeMediaStore
    private val entered = CountDownLatch(1)
    private val release = CountDownLatch(1)


    @Before
    fun setUp() {
        media = FakeMediaStore.install(folder.newFolder("media"))
        // The first insert waits, so the test can look at the receipt screen while the save runs.
        media.onInsert = { n ->
            if (n == 1) {
                entered.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }
    }

    private fun openAReceiptAndSaveIt(pages: Int) {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
        runBlocking {
            withTimeout(10_000) { container.databaseStatus.first { it == DatabaseStatus.READY } }
            val uris = (0 until pages).map { scannerOutputFile(composeRule.activity, "gallery_nav_$it.jpg", jpegBytes()) }
            container.receiptRepository.createReceipt(uris, ReceiptSource.SCAN)
        }
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_ROW).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SAVE_TO_GALLERY), timeoutMillis = 10_000)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SAVE_QUESTION_DIALOG), timeoutMillis = 10_000)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_CONFIRM).performClick()
        // Waits while letting the main thread run (the save starts from there after its files were checked).
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            entered.count == 0L
        }
    }

    private fun receiptScreenCount() = composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SCREEN).fetchSemanticsNodes().size

    @Test
    fun whileSaving_aProgressDialogBlocksTheScreen_andBackIsIgnored_thenTheResultShowsOnTheReceiptScreen() {
        openAReceiptAndSaveIt(pages = 2)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVING_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithText("Saving to gallery…").assertIsDisplayed()

        // Back, in the dialog's window and on the activity: the receipt screen stays.
        Espresso.pressBackUnconditionally()
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertEquals(1, receiptScreenCount())
        assertFalse(composeRule.activity.isFinishing)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVING_DIALOG).assertIsDisplayed()

        release.countDown()

        composeRule.waitUntilExactlyOneExists(hasText("Saved to the Receipt Vault Debug folder."), timeoutMillis = 10_000)
        assertEquals(1, receiptScreenCount())
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVING_DIALOG).assertCountEquals(0)
        val ours = media.items.filterValues { it.values.containsKey(android.provider.MediaStore.MediaColumns.RELATIVE_PATH) }
        assertEquals(2, ours.size)
        assertTrue("Every copy is published", ours.values.none { it.pending })

        // Back works again: it leaves the receipt.
        Espresso.pressBack()
        composeRule.waitUntil(10_000) { receiptScreenCount() == 0 }
        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).assertIsDisplayed()
    }

    @Test
    fun notEnoughSpace_isShownOnTheReceiptScreen() {
        media.openForWrite = { ParcelFileDescriptor.open(File("/dev/full"), ParcelFileDescriptor.MODE_WRITE_ONLY) }
        openAReceiptAndSaveIt(pages = 1)

        release.countDown()

        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SAVE_NO_SPACE_DIALOG), timeoutMillis = 10_000)
        assertEquals(1, receiptScreenCount())
        composeRule.onNodeWithText("Not enough space").assertIsDisplayed()
        // The free space is unknown in this app, so no amount: the title alone.
        composeRule.onAllNodesWithText("Free", substring = true).assertCountEquals(0)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_NO_SPACE_OK).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_NO_SPACE_DIALOG).assertCountEquals(0)
        assertTrue("Nothing of the attempt is left", media.items.values.none { it.pending })
    }
}
