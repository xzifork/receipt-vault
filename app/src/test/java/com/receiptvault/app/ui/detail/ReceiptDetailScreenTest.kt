package com.receiptvault.app.ui.detail

import android.os.SystemClock
import android.text.format.DateUtils
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.R
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowDialog

/** Interaction tests for the stateless [ReceiptDetailScreen] and its dialogs. */
@RunWith(AndroidJUnit4::class)
class ReceiptDetailScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun receipt(
        pages: Int = 3,
        note: String? = null,
        files: List<File?>? = null,
        source: String = ReceiptSource.SCAN,
        capturedAtMillis: Long = 1_795_771_500_000L,
        addedAtMillis: Long = capturedAtMillis,
    ) = ReceiptDetail(
        id = 1,
        source = source,
        capturedAtMillis = capturedAtMillis,
        addedAtMillis = addedAtMillis,
        timeLines = receiptTimeLines(source, capturedAtMillis, addedAtMillis),
        note = note,
        pages = (0 until pages).map { DetailPage(key = "$it", file = files?.get(it)) },
        storedPageCount = pages,
    )

    /** Records every callback, so tests can check which were (not) called. */
    private val calls = mutableListOf<String>()

    private fun setScreen(
        receipt: ReceiptDetail = receipt(),
        isWriting: Boolean = false,
        showMoveToTrashDialog: Boolean = false,
        noteDialog: NoteDialogState? = null,
        trash: TrashedReceiptInfo? = null,
        showDeletePermanentlyDialog: Boolean = false,
    ) {
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt,
                    isWriting = isWriting,
                    showMoveToTrashDialog = showMoveToTrashDialog,
                    noteDialog = noteDialog,
                    onBack = { calls += "back" },
                    onMoveToTrashClick = { calls += "moveToTrash" },
                    onMoveToTrashConfirm = { calls += "moveToTrashConfirm" },
                    onMoveToTrashDismiss = { calls += "moveToTrashDismiss" },
                    onEditNoteClick = { calls += "editNote" },
                    onNoteTextChange = { calls += "text:$it" },
                    onNoteSave = { calls += "save" },
                    onNoteCancel = { calls += "cancel" },
                    trash = trash,
                    showDeletePermanentlyDialog = showDeletePermanentlyDialog,
                    onRestoreClick = { calls += "restore" },
                    onDeletePermanentlyClick = { calls += "deletePermanently" },
                    onDeletePermanentlyConfirm = { calls += "deletePermanentlyConfirm" },
                    onDeletePermanentlyDismiss = { calls += "deletePermanentlyDismiss" },
                )
            }
        }
    }

    @Test
    fun pageLabel_followsASwipe() {
        setScreen(receipt(pages = 3))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertTextEquals("Page 1 of 3")

        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).performTouchInput { swipeLeft() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertTextEquals("Page 2 of 3")
    }

    @Test
    fun onePage_hasNoPageLabel() {
        setScreen(receipt(pages = 1))
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertCountEquals(0)
        composeRule.onNodeWithText(string(R.string.detail_title)).assertIsDisplayed()
    }

    @Test
    fun backAndNoteButtons_callTheirCallbacks() {
        setScreen(receipt(note = null))
        composeRule.onNodeWithText(string(R.string.detail_add_note)).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.BACK).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("editNote", "back"), calls)
    }

    @Test
    fun existingNote_isShown_withEditNote() {
        setScreen(receipt(note = "Lunch with the team"))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE).assertTextEquals("Lunch with the team")
        composeRule.onNodeWithText(string(R.string.detail_edit_note)).assertIsDisplayed()
    }

    @Test
    fun moveToTrashButton_isLabelledMoveToTrash_andDisabledWhileWriting() {
        setScreen(isWriting = true)
        composeRule.onNodeWithContentDescription(string(R.string.detail_move_to_trash)).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).assertIsNotEnabled()
    }

    @Test
    fun moveToTrashQuestion_asksFirst_cancelDoesNothing_moveToTrashConfirms() {
        var showDialog by mutableStateOf(false)
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(pages = 3),
                    isWriting = false,
                    showMoveToTrashDialog = showDialog,
                    noteDialog = null,
                    onBack = {},
                    onMoveToTrashClick = { calls += "moveToTrash"; showDialog = true },
                    onMoveToTrashConfirm = { calls += "moveToTrashConfirm"; showDialog = false },
                    onMoveToTrashDismiss = { calls += "moveToTrashDismiss"; showDialog = false },
                    onEditNoteClick = {},
                    onNoteTextChange = {},
                    onNoteSave = {},
                    onNoteCancel = {},
                )
            }
        }
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).assertIsEnabled().performClick()
        composeRule.onNodeWithText(string(R.string.move_to_trash_dialog_title)).assertIsDisplayed()
        composeRule.onNodeWithText(
            "You can restore this receipt from the trash for 30 days. After that it is deleted permanently.",
        ).assertIsDisplayed()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CANCEL).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG).assertCountEquals(0)
        assertEquals(listOf("moveToTrash", "moveToTrashDismiss"), calls)

        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CONFIRM)
            .assertTextEquals(string(R.string.move_to_trash_dialog_confirm))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("moveToTrash", "moveToTrashDismiss", "moveToTrash", "moveToTrashConfirm"), calls)
    }

    @Test
    fun activeMode_hasNoTrashBannerRestoreOrDeletePermanently() {
        setScreen(receipt(note = "Lunch"))
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.TRASH_BANNER).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.MOVED_TO_TRASH_LINE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.RESTORE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).assertIsDisplayed()
    }

    // --- Trashed mode (opened from the trash) ---

    private val movedAt = 1_795_800_000_000L

    @Test
    fun trashedMode_showsTheBannerTheMovedLineAndTheNoteReadOnly_withoutTheTrashCan() {
        setScreen(receipt(note = "Lunch with the team"), trash = TrashedReceiptInfo(movedAt, daysLeft = 12))

        composeRule.onNodeWithTag(ReceiptDetailTestTags.TRASH_BANNER, useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithText("In the trash · Deleted permanently in 12 days").assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVED_TO_TRASH_LINE)
            .assertTextEquals("Moved to trash ${formatted(movedAt)}")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE).assertTextEquals("Lunch with the team")
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.EDIT_NOTE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).assertCountEquals(0)
        composeRule.onNodeWithText(string(R.string.detail_title)).assertIsDisplayed()
    }

    @Test
    fun trashedMode_bannerSaysOneDay_orSoon() {
        var trash by mutableStateOf(TrashedReceiptInfo(movedAt, daysLeft = 1))
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(), isWriting = false, showMoveToTrashDialog = false, noteDialog = null,
                    onBack = {}, onMoveToTrashClick = {}, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {},
                    onEditNoteClick = {}, onNoteTextChange = {}, onNoteSave = {}, onNoteCancel = {}, trash = trash,
                )
            }
        }
        composeRule.onNodeWithText("In the trash · Deleted permanently in 1 day").assertIsDisplayed()
        trash = TrashedReceiptInfo(movedAt, daysLeft = 0)
        composeRule.onNodeWithText(string(R.string.trashed_banner_soon)).assertIsDisplayed()
    }

    @Test
    fun trashedMode_restoreAndDeletePermanently_callBack() {
        setScreen(trash = TrashedReceiptInfo(movedAt, daysLeft = 30))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.RESTORE).performScrollTo().performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("restore", "deletePermanently"), calls)
    }

    @Test
    fun trashedMode_buttonsAreDisabledWhileWriting() {
        setScreen(trash = TrashedReceiptInfo(movedAt, daysLeft = 30), isWriting = true)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.RESTORE).assertIsNotEnabled()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY).assertIsNotEnabled()
    }

    @Test
    fun deletePermanentlyQuestion_namesThePages_cancelAndConfirmCallBack() {
        setScreen(receipt(pages = 3), trash = TrashedReceiptInfo(movedAt, 30), showDeletePermanentlyDialog = true)
        composeRule.onNodeWithText(string(R.string.delete_permanently_dialog_title)).assertIsDisplayed()
        composeRule.onNodeWithText(
            "This receipt and its 3 pages will be removed from this phone. This cannot be undone.",
        ).assertIsDisplayed()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY_CANCEL).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY_CONFIRM)
            .assertTextEquals(string(R.string.delete_dialog_confirm))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("deletePermanentlyDismiss", "deletePermanentlyConfirm"), calls)
    }

    @Test
    fun deletePermanentlyQuestion_onePage_andNoPages() {
        setScreen(receipt(pages = 1), trash = TrashedReceiptInfo(movedAt, 30), showDeletePermanentlyDialog = true)
        composeRule.onNodeWithText(
            "This receipt and its page will be removed from this phone. This cannot be undone.",
        ).assertIsDisplayed()
    }

    @Test
    fun deletePermanentlyQuestion_receiptWithoutStoredPages_usesTheVariantWithoutACount() {
        setScreen(
            receipt(pages = 1).copy(storedPageCount = 0),
            trash = TrashedReceiptInfo(movedAt, 30),
            showDeletePermanentlyDialog = true,
        )
        composeRule.onNodeWithText(string(R.string.delete_dialog_message_no_pages)).assertIsDisplayed()
    }

    @Test
    fun trashedMode_neverShowsTheNoteOrMoveToTrashDialogs() {
        setScreen(
            trash = TrashedReceiptInfo(movedAt, 30),
            showMoveToTrashDialog = true,
            noteDialog = NoteDialogState("Typed", isSaving = false, showError = false),
        )
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.NOTE_DIALOG).assertCountEquals(0)
    }

    @Test
    fun noteDialog_savePassesTheTypedText_cancelDoesNotSave() {
        var text by mutableStateOf("")
        var open by mutableStateOf(true)
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(),
                    isWriting = false,
                    showMoveToTrashDialog = false,
                    noteDialog = if (open) NoteDialogState(text, isSaving = false, showError = false) else null,
                    onBack = {},
                    onMoveToTrashClick = {},
                    onMoveToTrashConfirm = {},
                    onMoveToTrashDismiss = {},
                    onEditNoteClick = { open = true },
                    onNoteTextChange = { text = it },
                    onNoteSave = { calls += "save:$text"; open = false },
                    onNoteCancel = { calls += "cancel"; open = false },
                )
            }
        }
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_FIELD).performTextInput("Lunch")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_SAVE).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("save:Lunch"), calls)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.NOTE_DIALOG).assertCountEquals(0)

        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_FIELD).performTextReplacement("Not saved")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_CANCEL).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("save:Lunch", "cancel"), calls)
    }

    /** A tap just above and left of the newest dialog's window, outside the dialog's content. */
    private fun tapOutsideTheDialog() {
        val dialog = checkNotNull(ShadowDialog.getLatestDialog()) { "No dialog is showing" }
        composeRule.runOnUiThread {
            val time = SystemClock.uptimeMillis()
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
                val event = MotionEvent.obtain(time, time, action, -10f, -10f, 0)
                dialog.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun aTapOutsideTheMoveToTrashQuestion_dismissesIt() {
        // Control for the next test: the same injected tap does reach the dialog's outside-tap handling.
        setScreen(showMoveToTrashDialog = true)
        tapOutsideTheDialog()
        assertEquals(listOf("moveToTrashDismiss"), calls)
    }

    @Test
    fun noteDialog_aTapOutsideDoesNotCloseIt_butBackCancels() {
        setScreen(noteDialog = NoteDialogState("Typed", isSaving = false, showError = false))
        tapOutsideTheDialog()
        assertEquals(emptyList<String>(), calls)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_DIALOG).assertIsDisplayed()

        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals(listOf("cancel"), calls)
    }

    @Test
    fun noteDialog_whileSaving_disablesSaveCancelAndBack() {
        setScreen(noteDialog = NoteDialogState("Typed", isSaving = true, showError = false))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_SAVE).assertIsNotEnabled()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_CANCEL).assertIsNotEnabled()

        Espresso.pressBackUnconditionally()
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun noteDialog_error_isShownWithTheTypedTextStillInTheField() {
        setScreen(noteDialog = NoteDialogState("Typed with care", isSaving = false, showError = true))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_ERROR).assertTextEquals(string(R.string.note_save_failed))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_FIELD).assert(hasText("Typed with care"))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_SAVE).assertIsEnabled()
    }

    @Test
    fun pageWithoutAFile_showsThePlaceholder() {
        setScreen(receipt(pages = 1))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_UNAVAILABLE).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.detail_page_unavailable)).assertIsDisplayed()
    }

    @Test
    fun pageWhoseFileIsMissing_showsThePlaceholder() {
        val missing = File(composeRule.activity.filesDir, "receipts/missing/page.jpg")
        setScreen(receipt(pages = 1, files = listOf(missing)))
        composeRule.waitUntilExactlyOneExists(
            hasTestTag(ReceiptDetailTestTags.PAGE_UNAVAILABLE),
            timeoutMillis = 10_000,
        )
    }

    // --- Time lines (step 3a) ---

    private val photoTakenAt = 1_794_000_000_000L
    private val importedAt = 1_795_771_500_000L

    private fun formatted(millis: Long) = DateUtils.formatDateTime(
        composeRule.activity,
        millis,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or
            DateUtils.FORMAT_SHOW_TIME,
    )

    private fun timeLineTexts(): List<String> =
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.TIME_LINE, useUnmergedTree = true)
            .fetchSemanticsNodes()
            .map { node -> node.config[SemanticsProperties.Text].joinToString("") { it.text } }

    @Test
    fun importWithAPhotoTime_showsPhotoTakenAndImported() {
        setScreen(receipt(pages = 1, source = ReceiptSource.IMPORT, capturedAtMillis = photoTakenAt, addedAtMillis = importedAt))
        assertEquals(
            listOf(
                composeRule.activity.getString(R.string.detail_photo_taken_at, formatted(photoTakenAt)),
                composeRule.activity.getString(R.string.detail_imported_at, formatted(importedAt)),
            ),
            timeLineTexts(),
        )
        composeRule.onNodeWithText("Photo taken ${formatted(photoTakenAt)}").assertIsDisplayed()
        composeRule.onNodeWithText("Imported ${formatted(importedAt)}").assertIsDisplayed()
    }

    @Test
    fun importWithoutAPhotoTime_showsOnlyImported() {
        setScreen(receipt(pages = 1, source = ReceiptSource.IMPORT, capturedAtMillis = importedAt, addedAtMillis = importedAt))
        assertEquals(listOf("Imported ${formatted(importedAt)}"), timeLineTexts())
    }

    @Test
    fun scan_showsScanned() {
        setScreen(receipt(pages = 2, source = ReceiptSource.SCAN, capturedAtMillis = importedAt))
        assertEquals(listOf("Scanned ${formatted(importedAt)}"), timeLineTexts())
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertTextEquals("Page 1 of 2")
    }
}
