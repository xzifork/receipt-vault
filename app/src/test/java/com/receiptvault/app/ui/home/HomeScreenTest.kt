package com.receiptvault.app.ui.home

import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Interaction tests for the stateless [HomeScreen]. */
@RunWith(AndroidJUnit4::class)
class HomeScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun setHome(
        receipts: List<ReceiptRow>? = emptyList(),
        isSaving: Boolean = false,
        showScanHint: Boolean = false,
        onScanClick: () -> Unit = {},
        onScanHintConfirm: () -> Unit = {},
        onScanHintDismiss: () -> Unit = {},
    ) {
        composeRule.setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    receipts = receipts,
                    isSaving = isSaving,
                    showScanHint = showScanHint,
                    onScanClick = onScanClick,
                    onScanHintConfirm = onScanHintConfirm,
                    onScanHintDismiss = onScanHintDismiss,
                )
            }
        }
    }

    @Test
    fun emptyState_showsTitleEmptyTextAndScanButton() {
        setHome()
        composeRule.onNodeWithText(string(R.string.home_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.home_empty)).assertIsDisplayed()
        // The button is labelled for TalkBack, and its text is visible.
        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB)
            .assertIsDisplayed()
            .assertContentDescriptionEquals(string(R.string.home_scan))
        composeRule.onNodeWithText(string(R.string.home_scan), useUnmergedTree = true).assertIsDisplayed()
        composeRule.onAllNodesWithTag(HomeTestTags.SAVING).assertCountEquals(0)
    }

    @Test
    fun loading_showsNeitherEmptyTextNorList() {
        setHome(receipts = null)
        composeRule.onAllNodesWithTag(HomeTestTags.EMPTY).assertCountEquals(0)
        composeRule.onAllNodesWithTag(HomeTestTags.LIST).assertCountEquals(0)
        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).assertIsDisplayed()
    }

    @Test
    fun list_showsCaptureDateTimeAndPageCount() {
        val newer = 1_795_771_500_000L
        val older = 1_795_600_000_000L
        setHome(
            receipts = listOf(
                ReceiptRow(id = 2, capturedAtMillis = newer, pageCount = 1, thumbnail = null),
                ReceiptRow(id = 1, capturedAtMillis = older, pageCount = 3, thumbnail = null),
            ),
        )
        val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or
            DateUtils.FORMAT_SHOW_TIME
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW).assertCountEquals(2)
        composeRule.onNodeWithText(DateUtils.formatDateTime(composeRule.activity, newer, flags)).assertIsDisplayed()
        composeRule.onNodeWithText(DateUtils.formatDateTime(composeRule.activity, older, flags)).assertIsDisplayed()
        composeRule.onNodeWithText("1 page").assertIsDisplayed()
        composeRule.onNodeWithText("3 pages").assertIsDisplayed()
        composeRule.onAllNodesWithTag(HomeTestTags.EMPTY).assertCountEquals(0)
    }

    @Test
    fun list_showsTheNoteOnlyForRowsThatHaveOne() {
        setHome(
            receipts = listOf(
                ReceiptRow(id = 2, capturedAtMillis = 1_795_771_500_000L, pageCount = 1, thumbnail = null, note = "Lunch"),
                ReceiptRow(id = 1, capturedAtMillis = 1_795_600_000_000L, pageCount = 3, thumbnail = null),
            ),
        )
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_NOTE, useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNodeWithText("Lunch").assertIsDisplayed()
    }

    @Test
    fun aMultiLineNote_isShownOnOneLine() {
        setHome(
            receipts = listOf(
                ReceiptRow(id = 1, capturedAtMillis = 1_795_771_500_000L, pageCount = 1, thumbnail = null, note = "Warranty\n until 2028"),
            ),
        )
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_NOTE, useUnmergedTree = true).assertTextEquals("Warranty until 2028")
        assertEquals("a b c", " a \n\n b\r\nc ".asOneLine())
    }

    @Test
    fun tappingARow_opensThatReceipt() {
        val opened = mutableListOf<Long>()
        composeRule.setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    receipts = listOf(
                        ReceiptRow(id = 7, capturedAtMillis = 1_795_771_500_000L, pageCount = 1, thumbnail = null),
                        ReceiptRow(id = 3, capturedAtMillis = 1_795_600_000_000L, pageCount = 2, thumbnail = null),
                    ),
                    isSaving = false,
                    showScanHint = false,
                    onScanClick = {},
                    onScanHintConfirm = {},
                    onScanHintDismiss = {},
                    onReceiptClick = { opened += it },
                )
            }
        }
        composeRule.onNodeWithText("2 pages").performClick()
        composeRule.onNodeWithText("1 page").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(3L, 7L), opened)
    }

    @Test
    fun saving_showsProgressBar() {
        setHome(isSaving = true)
        composeRule.onNodeWithTag(HomeTestTags.SAVING).assertIsDisplayed()
    }

    @Test
    fun scanButton_callsCallback() {
        var clicks = 0
        setHome(onScanClick = { clicks++ })
        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).performClick()
        composeRule.waitForIdle()
        assertEquals(1, clicks)
    }

    @Test
    fun scanHint_okContinues() {
        var confirmed = 0
        var showHint by mutableStateOf(true)
        composeRule.setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    receipts = emptyList(),
                    isSaving = false,
                    showScanHint = showHint,
                    onScanClick = {},
                    onScanHintConfirm = {
                        confirmed++
                        showHint = false
                    },
                    onScanHintDismiss = {},
                )
            }
        }
        composeRule.onNodeWithText(string(R.string.scan_hint_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.scan_hint_message)).assertIsDisplayed()

        composeRule.onNodeWithTag(HomeTestTags.SCAN_HINT_OK).performClick()
        composeRule.waitForIdle()

        assertEquals(1, confirmed)
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_HINT).assertCountEquals(0)
    }
}
