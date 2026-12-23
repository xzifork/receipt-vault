package com.receiptvault.app.ui.trash

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.percentOffset
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.R
import com.receiptvault.app.ui.ReadStatus
import com.receiptvault.app.ui.ShownValues
import com.receiptvault.app.ui.components.AppButtonTestTags
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Interaction tests for the stateless [TrashScreen] and its question. */
@RunWith(AndroidJUnit4::class)
class TrashScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int) = composeRule.activity.getString(id)

    private val calls = mutableListOf<String>()

    private val rows = listOf(
        row(3, ShownValues("Corner Cafe", "$12.40", LocalDate.of(2026, 11, 28)), daysLeft = 30, note = "Lunch\nwith the team"),
        row(2, ShownValues("Hill Street Books", "$29.50", isTotalUnsure = true), daysLeft = 1),
        row(1, ShownValues(), daysLeft = 0, status = ReadStatus.UNREADABLE),
    )

    /** Added on 27 November 2026 (UTC, Robolectric's time zone). */
    private fun row(id: Long, values: ShownValues, daysLeft: Int, note: String? = null, status: ReadStatus? = null) = TrashRow(
        id = id,
        addedAtMillis = 1_795_781_100_000,
        values = values,
        status = status,
        isRead = true,
        pageCount = 1,
        thumbnail = null,
        note = note,
        deletedAtMillis = 1_795_900_000_000,
        daysLeft = daysLeft,
        uuid = "uuid-$id",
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

    /** The distance from the first row's top to its Restore button's top. */
    private fun restoreOffsetInFirstRow() =
        composeRule.onAllNodesWithTag(TrashTestTags.RESTORE).onFirst().getUnclippedBoundsInRoot().top -
            composeRule.onAllNodesWithTag(TrashTestTags.ROW).onFirst().getUnclippedBoundsInRoot().top

    @Test
    fun restore_sitsUnderTheTotal_atNormalFontSize() {
        setTrash()
        // Inside the row's 6 dp top padding plus the 64 dp thumbnail.
        assertTrue(restoreOffsetInFirstRow() < 70.dp)
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp", fontScale = 2f)
    fun restore_goesBelowTheValues_withALargeFont_andStillRestores() {
        setTrash()
        assertTrue(restoreOffsetInFirstRow() >= 70.dp)
        composeRule.onAllNodesWithTag(TrashTestTags.RESTORE).onFirst().performClick()
        assertEquals(listOf("restore:3"), calls)
    }

    @Test
    fun rows_showTheValuesNoteAndDaysLeft_andTheHeaderShowsTheCountAndTheExplanation() {
        setTrash()

        composeRule.onNodeWithText(string(R.string.trash_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(TrashTestTags.COUNT, useUnmergedTree = true)
            .assertTextEquals("3 receipts. Each is deleted permanently 30 days after it was moved here.")
        composeRule.onNodeWithText("Corner Cafe").assertIsDisplayed()
        composeRule.onNodeWithText("$12.40").assertIsDisplayed()
        composeRule.onNodeWithText("Sat, Nov 28, 2026").assertIsDisplayed()
        composeRule.onNodeWithTag(TrashTestTags.ROW_NOTE, useUnmergedTree = true).assertTextEquals("Lunch with the team")
        val daysLeft = composeRule.onAllNodesWithTag(TrashTestTags.ROW_DAYS_LEFT, useUnmergedTree = true)
        daysLeft[0].assertContentDescriptionEquals("30 days left").assertIsDisplayed()
        composeRule.onNodeWithText("$29.50?").assertExists()
        composeRule.onNodeWithText(string(R.string.value_no_date)).assertExists()
        // The one without a date, and the one that could not be read.
        composeRule.onAllNodesWithText("Added Fri, Nov 27, 2026").assertCountEquals(2)
        composeRule.onNodeWithText(string(R.string.reading_failed)).assertExists()
        daysLeft[1].assertContentDescriptionEquals("1 day left")
        composeRule.onAllNodesWithTag(TrashTestTags.ROW_DELETING_SOON, useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNodeWithTag(TrashTestTags.LIST).performScrollToNode(hasText(string(R.string.trash_deleted_soon)))
        composeRule.onNodeWithText(string(R.string.trash_deleted_soon)).assertIsDisplayed()
        composeRule.onAllNodesWithTag(TrashTestTags.EMPTY_STATE).assertCountEquals(0)
    }

    @Test
    fun theDaysLeftStub_readsItsNumberOnly_theExpiredOneNothing_andTheThumbnailIsHidden() {
        setTrash()
        val daysLeft = composeRule.onAllNodesWithTag(TrashTestTags.ROW_DAYS_LEFT, useUnmergedTree = true)
        daysLeft[0].assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Text))
        composeRule.onNodeWithTag(TrashTestTags.LIST).performScrollToNode(hasText(string(R.string.trash_deleted_soon)))
        composeRule.onAllNodesWithTag(TrashTestTags.ROW_DAYS_LEFT, useUnmergedTree = true).onLast()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Text))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        // The row's merged label holds no "No image" text from the thumbnail.
        composeRule.onAllNodesWithText(string(R.string.home_no_image), substring = true).assertCountEquals(0)
    }

    @Test
    fun oneReceipt_isCountedInTheSingular() {
        setTrash(rows = rows.take(1))
        composeRule.onNodeWithTag(TrashTestTags.COUNT, useUnmergedTree = true)
            .assertTextEquals("1 receipt. ${string(R.string.trash_info)}")
    }

    @Test
    fun restore_callsBackWithTheRowsId_andARowTapOpensIt_andBackGoesBack() {
        setTrash()
        composeRule.onAllNodesWithTag(TrashTestTags.RESTORE).onFirst().performClick()
        // A tap on the row's left part (its days left), away from its Restore button.
        composeRule.onAllNodesWithTag(TrashTestTags.ROW)[1].performTouchInput { click(percentOffset(0.05f, 0.5f)) }
        composeRule.onNodeWithTag(TrashTestTags.BACK).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("restore:3", "open:2", "back"), calls)
    }

    @Test
    fun eachRestoreButton_namesItsReceiptForAccessibility() {
        setTrash()
        val buttons = composeRule.onAllNodesWithTag(TrashTestTags.RESTORE)
        buttons[0].assertContentDescriptionEquals("Restore Corner Cafe")
        buttons[1].assertContentDescriptionEquals("Restore Hill Street Books")
        buttons[2].assertContentDescriptionEquals("Restore Added Fri, Nov 27, 2026")
    }

    @Test
    fun restore_isDisabledForARowBeingRestored() {
        setTrash(restoringIds = setOf(3L))
        composeRule.onAllNodesWithTag(TrashTestTags.RESTORE).onFirst().assertIsNotEnabled()
    }

    /** A running restore shows a spinner in its button; TalkBack hears "Restoring…"; the other rows do not change. */
    @Test
    fun restore_showsThatItIsRunning_onlyOnItsOwnRow() {
        // The spinner turns forever; the clock is paused so the test does not wait on it.
        composeRule.mainClock.autoAdvance = false
        setTrash(restoringIds = setOf(3L))
        val restoring = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, string(R.string.trash_restoring))
        val buttons = composeRule.onAllNodesWithTag(TrashTestTags.RESTORE)
        buttons.onFirst().assert(restoring)
        buttons.onLast().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        composeRule.onAllNodesWithTag(AppButtonTestTags.BUSY, useUnmergedTree = true).assertCountEquals(1)
        // The spinner is inside the running row's button.
        val spinner = composeRule.onNodeWithTag(AppButtonTestTags.BUSY, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val button = buttons.onFirst().getUnclippedBoundsInRoot()
        assertTrue(spinner.top >= button.top && spinner.bottom <= button.bottom)
        assertTrue(spinner.left >= button.left && spinner.right <= button.right)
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
        composeRule.onNodeWithText("All 3 receipts will be removed. This can't be undone.").assertIsDisplayed()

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
        composeRule.onNodeWithText("This receipt will be removed. This can't be undone.").assertIsDisplayed()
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
