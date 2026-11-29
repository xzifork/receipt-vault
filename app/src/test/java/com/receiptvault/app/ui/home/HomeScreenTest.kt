package com.receiptvault.app.ui.home

import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        onImportClick: () -> Unit = {},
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
                    onImportClick = onImportClick,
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
                ReceiptRow(id = 2, uuid = "uuid-2", capturedAtMillis = newer, pageCount = 1, thumbnail = null),
                ReceiptRow(id = 1, uuid = "uuid-1", capturedAtMillis = older, pageCount = 3, thumbnail = null),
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
                ReceiptRow(id = 2, uuid = "uuid-2", capturedAtMillis = 1_795_771_500_000L, pageCount = 1, thumbnail = null, note = "Lunch"),
                ReceiptRow(id = 1, uuid = "uuid-1", capturedAtMillis = 1_795_600_000_000L, pageCount = 3, thumbnail = null),
            ),
        )
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_NOTE, useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNodeWithText("Lunch").assertIsDisplayed()
    }

    @Test
    fun aMultiLineNote_isShownOnOneLine() {
        setHome(
            receipts = listOf(
                ReceiptRow(id = 1, uuid = "uuid-1", capturedAtMillis = 1_795_771_500_000L, pageCount = 1, thumbnail = null, note = "Warranty\n until 2028"),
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
                        ReceiptRow(id = 7, uuid = "uuid-7", capturedAtMillis = 1_795_771_500_000L, pageCount = 1, thumbnail = null),
                        ReceiptRow(id = 3, uuid = "uuid-3", capturedAtMillis = 1_795_600_000_000L, pageCount = 2, thumbnail = null),
                    ),
                    isSaving = false,
                    showScanHint = false,
                    onScanClick = {},
                    onImportClick = {},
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
                    onImportClick = {},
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

    // --- The ⋮ menu and the trash (step 3c) ---

    @Test
    fun moreOptions_opensAMenuWithTrash_whichCallsOnTrashClick() {
        var trashClicks = 0
        composeRule.setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    receipts = emptyList(),
                    isSaving = false,
                    showScanHint = false,
                    onScanClick = {},
                    onImportClick = {},
                    onScanHintConfirm = {},
                    onScanHintDismiss = {},
                    onTrashClick = { trashClicks++ },
                )
            }
        }
        composeRule.onAllNodesWithTag(HomeTestTags.MENU_TRASH).assertCountEquals(0)
        composeRule.onNodeWithTag(HomeTestTags.MORE)
            .assertContentDescriptionEquals(string(R.string.home_more_options))
            .performClick()
        composeRule.onNodeWithText(string(R.string.home_menu_trash)).assertIsDisplayed()

        composeRule.onNodeWithTag(HomeTestTags.MENU_TRASH).performClick()
        composeRule.waitForIdle()

        assertEquals(1, trashClicks)
        composeRule.onAllNodesWithTag(HomeTestTags.MENU_TRASH).assertCountEquals(0)
    }

    // --- Export and restore in the ⋮ menu (step 4) ---

    @Test
    fun moreOptions_exportBackupAndRestoreFromBackup_callBack() {
        var exports = 0
        var restores = 0
        var trashClicks = 0
        composeRule.setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    receipts = emptyList(),
                    isSaving = false,
                    showScanHint = false,
                    onScanClick = {},
                    onImportClick = {},
                    onScanHintConfirm = {},
                    onScanHintDismiss = {},
                    onTrashClick = { trashClicks++ },
                    onExportClick = { exports++ },
                    onRestoreClick = { restores++ },
                )
            }
        }
        composeRule.onNodeWithTag(HomeTestTags.MORE).performClick()
        composeRule.onNodeWithText(string(R.string.home_menu_export)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.home_menu_restore)).assertIsDisplayed()
        composeRule.onNodeWithTag(HomeTestTags.MENU_EXPORT).performClick()
        composeRule.waitForIdle()
        assertEquals(1, exports)
        // The menu closed.
        composeRule.onAllNodesWithTag(HomeTestTags.MENU_RESTORE).assertCountEquals(0)

        composeRule.onNodeWithTag(HomeTestTags.MORE).performClick()
        composeRule.onNodeWithTag(HomeTestTags.MENU_RESTORE).performClick()
        composeRule.waitForIdle()

        assertEquals(1, restores)
        assertEquals(0, trashClicks)
        assertEquals(1, exports)
    }

    @Test
    fun theMovedToTrashMessage_hasNoActionButton() {
        val snackbarHostState = SnackbarHostState()
        composeRule.setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    receipts = emptyList(),
                    isSaving = false,
                    showScanHint = false,
                    onScanClick = {},
                    onImportClick = {},
                    onScanHintConfirm = {},
                    onScanHintDismiss = {},
                    snackbarHostState = snackbarHostState,
                )
            }
        }
        val text = HomeMessage.MovedToTrash.text(composeRule.activity.resources)
        composeRule.runOnUiThread { MainScope().launch { snackbarHostState.showSnackbar(text) } }

        composeRule.onNodeWithText(string(R.string.moved_to_trash)).assertIsDisplayed()
        assertNull(snackbarHostState.currentSnackbarData?.visuals?.actionLabel)
        composeRule.onAllNodesWithText("Undo").assertCountEquals(0)
    }

    // --- Gallery import (step 3a) ---

    @Test
    fun importAction_isInTheTopBar_andCallsItsCallback() {
        var imports = 0
        var scans = 0
        setHome(onImportClick = { imports++ }, onScanClick = { scans++ })
        composeRule.onNodeWithTag(HomeTestTags.IMPORT).assertIsDisplayed().assertHasClickAction()
        composeRule.onNodeWithText(string(R.string.home_import), useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag(HomeTestTags.IMPORT).performClick()
        composeRule.waitForIdle()

        assertEquals(1, imports)
        assertEquals(0, scans)
        // Scan stays bottom-right.
        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).assertIsDisplayed()
    }

    private val choiceCalls = mutableListOf<String>()

    private fun setHomeWithQuestion(count: Int) {
        var shownCount by mutableStateOf<Int?>(count)
        composeRule.setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    receipts = emptyList(),
                    isSaving = false,
                    showScanHint = false,
                    onScanClick = {},
                    onImportClick = {},
                    onScanHintConfirm = {},
                    onScanHintDismiss = {},
                    importChoiceCount = shownCount,
                    onCombine = { choiceCalls += "combine" },
                    onImportSeparately = { choiceCalls += "separately" },
                    onImportChoiceDismiss = {
                        choiceCalls += "dismiss"
                        shownCount = null
                    },
                )
            }
        }
    }

    @Test
    fun importQuestion_showsTheCount_andItsButtonsCallTheirCallbacks() {
        setHomeWithQuestion(count = 3)
        composeRule.onNodeWithTag(HomeTestTags.IMPORT_CHOICE).assertIsDisplayed()
        composeRule.onNodeWithText("Import 3 images").assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.import_choice_combine)).assertIsDisplayed()
        composeRule.onNodeWithText("Import as 3 receipts").assertIsDisplayed()

        composeRule.onNodeWithTag(HomeTestTags.IMPORT_COMBINE).performClick()
        composeRule.onNodeWithTag(HomeTestTags.IMPORT_SEPARATELY).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("combine", "separately"), choiceCalls)

        composeRule.onNodeWithTag(HomeTestTags.IMPORT_CANCEL).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("combine", "separately", "dismiss"), choiceCalls)
        composeRule.onAllNodesWithTag(HomeTestTags.IMPORT_CHOICE).assertCountEquals(0)
    }

    @Test
    fun importQuestion_backDismissesIt() {
        setHomeWithQuestion(count = 2)
        composeRule.onNodeWithText("Import as 2 receipts").assertIsDisplayed()

        Espresso.pressBack()
        composeRule.waitForIdle()

        assertEquals(listOf("dismiss"), choiceCalls)
        composeRule.onAllNodesWithTag(HomeTestTags.IMPORT_CHOICE).assertCountEquals(0)
    }

    /** No node with exactly [text] is on screen (scrolled away nodes may not exist at all). */
    private fun assertNotOnScreen(text: String) {
        val nodes = composeRule.onAllNodesWithText(text)
        repeat(nodes.fetchSemanticsNodes().size) { nodes[it].assertIsNotDisplayed() }
    }

    /** Enough rows that the last ones are far below the screen. */
    private val manyRows = (1..40).map { i ->
        ReceiptRow(
            id = i.toLong(),
            uuid = "uuid-$i",
            capturedAtMillis = 1_795_771_500_000L - i * 86_400_000L,
            pageCount = 1,
            thumbnail = null,
            note = "Receipt number $i",
        )
    }

    @Test
    fun theListScrollsToTheNamedReceipt_thenReportsIt() {
        val scrolledTo = mutableListOf<String>()
        composeRule.setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    receipts = manyRows,
                    isSaving = false,
                    showScanHint = false,
                    onScanClick = {},
                    onImportClick = {},
                    onScanHintConfirm = {},
                    onScanHintDismiss = {},
                    scrollToReceiptUuid = "uuid-35",
                    onScrolledToReceipt = { scrolledTo += it },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Receipt number 35").assertIsDisplayed()
        assertNotOnScreen("Receipt number 1")
        assertEquals(listOf("uuid-35"), scrolledTo)
    }

    @Test
    fun aTargetNotInTheListYet_scrollsNothing_untilALaterListUpdateContainsIt() {
        val scrolledTo = mutableListOf<String>()
        var receipts by mutableStateOf(manyRows.filter { it.uuid != "uuid-30" })
        composeRule.setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    receipts = receipts,
                    isSaving = false,
                    showScanHint = false,
                    onScanClick = {},
                    onImportClick = {},
                    onScanHintConfirm = {},
                    onScanHintDismiss = {},
                    scrollToReceiptUuid = "uuid-30",
                    onScrolledToReceipt = { scrolledTo += it },
                )
            }
        }
        composeRule.waitForIdle()

        // Room's update with the new row has not arrived yet: nothing scrolls, nothing is reported.
        composeRule.onNodeWithText("Receipt number 1").assertIsDisplayed()
        assertEquals(emptyList<String>(), scrolledTo)

        // An update without the row changes nothing either.
        receipts = manyRows.filter { it.uuid != "uuid-30" && it.uuid != "uuid-40" }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Receipt number 1").assertIsDisplayed()
        assertEquals(emptyList<String>(), scrolledTo)

        receipts = manyRows
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Receipt number 30").assertIsDisplayed()
        assertNotOnScreen("Receipt number 1")
        assertEquals(listOf("uuid-30"), scrolledTo)
    }
}
