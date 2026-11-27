package com.receiptvault.app

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.ui.home.HomeTestTags
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The real app: database opened at start, home screen, first-scan hint, and a saved receipt in the list. */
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
}
