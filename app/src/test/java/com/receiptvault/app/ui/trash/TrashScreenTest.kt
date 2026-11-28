package com.receiptvault.app.ui.trash

import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Interaction tests for the stateless [TrashScreen] and its question. */
@RunWith(AndroidJUnit4::class)
class TrashScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int) = composeRule.activity.getString(id)

    private val calls = mutableListOf<String>()

    private val rows = listOf(
        TrashRow(3, 1_795_771_500_000, 1, null, "Lunch\nwith the team", 1_795_900_000_000, 30),
        TrashRow(2, 1_795_000_000_000, 3, null, null, 1_795_800_000_000, 1),
        TrashRow(1, 1_794_000_000_000, 2, null, null, 1_793_000_000_000, 0),
    )

    private fun setTrash(
        rows: List<TrashRow>? = this.rows,
        restoringIds: Set<Long> = emptySet(),
        isEmptying: Boolean = false,
        showEmptyTrashDialog: Boolean = false,
    ) {
        composeRule.setContent {
            ReceiptVaultTheme {
                TrashScreen(
                    rows = rows,
                    restoringIds = restoringIds,
                    isEmptying = isEmptying,
                    showEmptyTrashDialog = showEmptyTrashDialog,
                    onBack = { calls += "back" },
                    onRowClick = { calls += "open:$it" },
                    onRestore = { calls += "restore:$it" },
                    onEmptyTrashClick = { calls += "empty" },
                    onEmptyTrashConfirm = { calls += "emptyConfirm" },
                    onEmptyTrashDismiss = { calls += "emptyDismiss" },
                )
            }
        }
    }

    private fun formatted(millis: Long) = DateUtils.formatDateTime(
        composeRule.activity,
        millis,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or
            DateUtils.FORMAT_SHOW_TIME,
    )

    @Test
    fun rows_showTheDatePagesNoteAndDaysLeft_andTheHeaderShowsTheExplanationAndCount() {
        setTrash()

        composeRule.onNodeWithText(string(R.string.trash_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.trash_info)).assertIsDisplayed()
        composeRule.onNodeWithTag(TrashTestTags.COUNT).assertTextEquals("3 receipts")
        composeRule.onNodeWithText(formatted(1_795_771_500_000)).assertIsDisplayed()
        composeRule.onNodeWithText("1 page").assertIsDisplayed()
        composeRule.onNodeWithTag(TrashTestTags.ROW_NOTE, useUnmergedTree = true).assertTextEquals("Lunch with the team")
        composeRule.onNodeWithText("Deleted permanently in 30 days").assertIsDisplayed()
        composeRule.onNodeWithText("3 pages").assertExists()
        composeRule.onNodeWithText("Deleted permanently in 1 day").assertExists()
        composeRule.onNodeWithTag(TrashTestTags.LIST).performScrollToNode(hasText(string(R.string.trash_deleted_soon)))
        composeRule.onNodeWithText(string(R.string.trash_deleted_soon)).assertIsDisplayed()
        composeRule.onAllNodesWithTag(TrashTestTags.EMPTY_STATE).assertCountEquals(0)
    }

    @Test
    fun oneReceipt_isCountedInTheSingular() {
        setTrash(rows = rows.take(1))
        composeRule.onNodeWithTag(TrashTestTags.COUNT).assertTextEquals("1 receipt")
    }

    @Test
    fun restore_callsBackWithTheRowsId_andARowTapOpensIt_andBackGoesBack() {
        setTrash()
        composeRule.onAllNodesWithTag(TrashTestTags.RESTORE).onFirst().performClick()
        composeRule.onAllNodesWithTag(TrashTestTags.ROW)[1].performClick()
        composeRule.onNodeWithTag(TrashTestTags.BACK).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("restore:3", "open:2", "back"), calls)
    }

    @Test
    fun eachRestoreButton_namesItsReceiptForAccessibility() {
        setTrash()
        composeRule.onAllNodesWithTag(TrashTestTags.RESTORE)[1]
            .assertContentDescriptionEquals("Restore the receipt from ${formatted(1_795_000_000_000)}")
    }

    @Test
    fun restore_isDisabledForARowBeingRestored() {
        setTrash(restoringIds = setOf(3L))
        composeRule.onAllNodesWithTag(TrashTestTags.RESTORE).onFirst().assertIsNotEnabled()
    }

    @Test
    fun whileEmptying_theActionAndEveryRestoreAreDisabled() {
        setTrash(isEmptying = true)
        composeRule.onNodeWithTag(TrashTestTags.EMPTY_TRASH).assertIsNotEnabled()
        composeRule.onAllNodesWithTag(TrashTestTags.RESTORE).fetchSemanticsNodes().indices.forEach { index ->
            composeRule.onAllNodesWithTag(TrashTestTags.RESTORE)[index].assertIsNotEnabled()
        }
    }

    @Test
    fun emptyTrash_opensTheQuestion_cancelDoesNothing_confirmCallsBack() {
        var showDialog by mutableStateOf(false)
        composeRule.setContent {
            ReceiptVaultTheme {
                TrashScreen(
                    rows = rows,
                    restoringIds = emptySet(),
                    isEmptying = false,
                    showEmptyTrashDialog = showDialog,
                    onBack = {},
                    onRowClick = {},
                    onRestore = {},
                    onEmptyTrashClick = { calls += "empty"; showDialog = true },
                    onEmptyTrashConfirm = { calls += "emptyConfirm"; showDialog = false },
                    onEmptyTrashDismiss = { calls += "emptyDismiss"; showDialog = false },
                )
            }
        }
        composeRule.onNodeWithTag(TrashTestTags.EMPTY_TRASH).assertTextEquals(string(R.string.trash_empty_action))
            .performClick()
        composeRule.onNodeWithText(string(R.string.empty_trash_dialog_title)).assertIsDisplayed()
        composeRule.onNodeWithText(
            "All 3 receipts in the trash will be removed from this phone. This cannot be undone.",
        ).assertIsDisplayed()

        composeRule.onNodeWithTag(TrashTestTags.EMPTY_DIALOG_CANCEL).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(TrashTestTags.EMPTY_DIALOG).assertCountEquals(0)
        assertEquals(listOf("empty", "emptyDismiss"), calls)

        composeRule.onNodeWithTag(TrashTestTags.EMPTY_TRASH).performClick()
        composeRule.onNodeWithTag(TrashTestTags.EMPTY_DIALOG_CONFIRM).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("empty", "emptyDismiss", "empty", "emptyConfirm"), calls)
    }

    @Test
    fun theQuestionForOneReceipt_usesTheSingular() {
        setTrash(rows = rows.take(1), showEmptyTrashDialog = true)
        composeRule.onNodeWithText(
            "The receipt in the trash will be removed from this phone. This cannot be undone.",
        ).assertIsDisplayed()
    }

    @Test
    fun emptyTrash_showsTheEmptyState_andHidesEmptyTrash() {
        setTrash(rows = emptyList())
        composeRule.onNodeWithTag(TrashTestTags.EMPTY_STATE).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.trash_empty_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.trash_empty_message)).assertIsDisplayed()
        composeRule.onAllNodesWithTag(TrashTestTags.EMPTY_TRASH).assertCountEquals(0)
        composeRule.onAllNodesWithTag(TrashTestTags.HEADER).assertCountEquals(0)
    }

    @Test
    fun loading_showsNeitherRowsNorTheEmptyState() {
        setTrash(rows = null)
        composeRule.onAllNodesWithTag(TrashTestTags.EMPTY_STATE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(TrashTestTags.LIST).assertCountEquals(0)
        composeRule.onAllNodesWithTag(TrashTestTags.EMPTY_TRASH).assertCountEquals(0)
    }
}
