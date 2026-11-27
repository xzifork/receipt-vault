package com.receiptvault.app

import android.app.Activity
import android.content.ClipData
import android.content.Intent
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
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.pngBytes
import com.receiptvault.app.testutil.registerContentUri
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.ui.home.HomeTestTags
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/**
 * The real app: database opened at start, home screen, first-scan hint, a saved receipt in the list, and gallery
 * import through the photo picker's activity result.
 */
@RunWith(AndroidJUnit4::class)
class MainActivityTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val container get() = (composeRule.activity.application as ReceiptVaultApp).container

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun awaitHome() {
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.SCAN_FAB), timeoutMillis = 10_000)
    }

    @Test
    fun opensDatabaseAndShowsEmptyHome() {
        awaitHome()
        assertEquals(DatabaseStatus.READY, container.databaseStatus.value)
        composeRule.onNodeWithText(string(R.string.home_title)).assertIsDisplayed()
        composeRule.waitUntilExactlyOneExists(hasText(string(R.string.home_empty)), timeoutMillis = 10_000)
    }

    @Test
    fun firstScanTap_showsHintOnce_thenTriesToStartTheScanner() {
        awaitHome()
        assertTrue(!container.preferences.scanHintShown)

        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).performClick()
        composeRule.onNodeWithText(string(R.string.scan_hint_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(HomeTestTags.SCAN_HINT_OK).performClick()
        composeRule.waitForIdle()

        assertTrue(container.preferences.scanHintShown)
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_HINT).assertCountEquals(0)
        // Robolectric has no Google Play services, so the scanner cannot start: a message instead of a crash.
        composeRule.waitUntilExactlyOneExists(hasText(string(R.string.scan_unavailable)), timeoutMillis = 10_000)

        // The hint is never shown again.
        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_HINT).assertCountEquals(0)
    }

    @Test
    fun savedReceiptAppearsInTheList() {
        awaitHome()
        val pages = listOf(
            scannerOutputFile(composeRule.activity, "p0.jpg", jpegBytes()),
            scannerOutputFile(composeRule.activity, "p1.jpg", jpegBytes()),
        )
        runBlocking { container.receiptRepository.createReceipt(pages, ReceiptSource.SCAN) }

        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        composeRule.onNodeWithText("2 pages").assertIsDisplayed()
        composeRule.onAllNodesWithTag(HomeTestTags.EMPTY).assertCountEquals(0)
    }

    // --- Gallery import (step 3a) ---

    @Test
    fun importTwoPhotos_theQuestionSurvivesRecreation_andCombineSavesOneReceiptWithBothPages() {
        awaitHome()
        val app = composeRule.activity.application
        val firstBytes = pngBytes(width = 41)
        val secondBytes = jpegBytes(width = 42)
        val first = registerContentUri(app, "main/first", firstBytes)
        val second = registerContentUri(app, "main/second", secondBytes)

        // Import tap: the photo picker is started (images only, numbered in tap order).
        composeRule.onNodeWithTag(HomeTestTags.IMPORT).performClick()
        composeRule.waitForIdle()
        val started = shadowOf(composeRule.activity).nextStartedActivityForResult
        assertNotNull("The photo picker must be started", started)
        assertEquals("android.provider.action.PICK_IMAGES", started.intent.action)
        assertEquals("image/*", started.intent.type)
        assertTrue(started.intent.getBooleanExtra("android.provider.extra.PICK_IMAGES_IN_ORDER", false))

        // The picker returns two photos in ClipData, in tap order.
        val result = Intent().apply {
            clipData = ClipData.newRawUri(null, first).apply { addItem(ClipData.Item(second)) }
        }
        composeRule.runOnUiThread {
            shadowOf(composeRule.activity).receiveResult(started.intent, Activity.RESULT_OK, result)
        }
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.IMPORT_CHOICE), timeoutMillis = 10_000)
        composeRule.onNodeWithText("Import 2 images").assertIsDisplayed()

        // Rotation: the question is still there.
        composeRule.activityRule.scenario.recreate()
        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.IMPORT_CHOICE), timeoutMillis = 10_000)
        composeRule.onNodeWithText("Import 2 images").assertIsDisplayed()

        composeRule.onNodeWithTag(HomeTestTags.IMPORT_COMBINE).performClick()

        composeRule.waitUntilExactlyOneExists(hasTestTag(HomeTestTags.RECEIPT_ROW), timeoutMillis = 10_000)
        composeRule.onNodeWithText("2 pages").assertIsDisplayed()
        composeRule.onAllNodesWithTag(HomeTestTags.IMPORT_CHOICE).assertCountEquals(0)
        val row = runBlocking { container.receiptRepository.observeReceiptList().first() }.single()
        assertEquals(ReceiptSource.IMPORT, row.source)
        val pages = container.database.pagesOfReceipt(row.id)
        assertArrayEquals(firstBytes, container.receiptFiles.pageFile(row.uuid, pages[0].fileName).readBytes())
        assertArrayEquals(secondBytes, container.receiptFiles.pageFile(row.uuid, pages[1].fileName).readBytes())
    }

    @Test
    fun noPickerApp_showsAMessage_andASecondTapTriesAgain() {
        awaitHome()
        // Strict like a real phone: an intent that no app resolves throws ActivityNotFoundException.
        shadowOf(composeRule.activity.application).checkActivities(true)
        val message = string(R.string.import_picker_unavailable)

        composeRule.onNodeWithTag(HomeTestTags.IMPORT).performClick()
        composeRule.waitUntilExactlyOneExists(hasText(message), timeoutMillis = 10_000)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            composeRule.onAllNodesWithText(message).fetchSemanticsNodes().isEmpty()
        }

        // The guard was reset, so the next tap tries again (and fails the same way).
        composeRule.onNodeWithTag(HomeTestTags.IMPORT).performClick()
        composeRule.waitUntilExactlyOneExists(hasText(message), timeoutMillis = 10_000)
        assertTrue(runBlocking { container.receiptRepository.observeReceiptList().first() }.isEmpty())
    }
}
