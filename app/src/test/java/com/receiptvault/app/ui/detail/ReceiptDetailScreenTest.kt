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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
        isDeleting: Boolean = false,
        showDeleteDialog: Boolean = false,
        noteDialog: NoteDialogState? = null,
    ) {
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt,
                    isDeleting = isDeleting,
                    showDeleteDialog = showDeleteDialog,
                    noteDialog = noteDialog,
                    onBack = { calls += "back" },
                    onDeleteClick = { calls += "delete" },
                    onDeleteConfirm = { calls += "deleteConfirm" },
                    onDeleteDismiss = { calls += "deleteDismiss" },
                    onEditNoteClick = { calls += "editNote" },
                    onNoteTextChange = { calls += "text:$it" },
                    onNoteSave = { calls += "save" },
                    onNoteCancel = { calls += "cancel" },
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
    fun deleteButton_isDisabledWhileDeleting() {
        setScreen(isDeleting = true)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE).assertIsNotEnabled()
    }

    @Test
    fun deleteDialog_asksFirst_cancelDoesNothing_deleteConfirms() {
        var showDialog by mutableStateOf(false)
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(pages = 3),
                    isDeleting = false,
                    showDeleteDialog = showDialog,
                    noteDialog = null,
                    onBack = {},
                    onDeleteClick = { calls += "delete"; showDialog = true },
                    onDeleteConfirm = { calls += "deleteConfirm"; showDialog = false },
                    onDeleteDismiss = { calls += "deleteDismiss"; showDialog = false },
                    onEditNoteClick = {},
                    onNoteTextChange = {},
                    onNoteSave = {},
                    onNoteCancel = {},
                )
            }
        }
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE).assertIsEnabled().performClick()
        composeRule.onNodeWithText(string(R.string.delete_dialog_title)).assertIsDisplayed()
        composeRule.onNodeWithText(
            "This receipt and its 3 pages will be removed from this phone. This cannot be undone.",
        ).assertIsDisplayed()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_CANCEL).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.DELETE_DIALOG).assertCountEquals(0)
        assertEquals(listOf("delete", "deleteDismiss"), calls)

        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_CONFIRM).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("delete", "deleteDismiss", "delete", "deleteConfirm"), calls)
    }

    @Test
    fun deleteDialog_onePage_andNoPages() {
        setScreen(receipt(pages = 1), showDeleteDialog = true)
        composeRule.onNodeWithText(
            "This receipt and its page will be removed from this phone. This cannot be undone.",
        ).assertIsDisplayed()
    }

    @Test
    fun deleteDialog_receiptWithoutStoredPages_usesTheVariantWithoutACount() {
        setScreen(receipt(pages = 1).copy(storedPageCount = 0), showDeleteDialog = true)
        composeRule.onNodeWithText(string(R.string.delete_dialog_message_no_pages)).assertIsDisplayed()
    }

    @Test
    fun noteDialog_savePassesTheTypedText_cancelDoesNotSave() {
        var text by mutableStateOf("")
        var open by mutableStateOf(true)
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(),
                    isDeleting = false,
                    showDeleteDialog = false,
                    noteDialog = if (open) NoteDialogState(text, isSaving = false, showError = false) else null,
                    onBack = {},
                    onDeleteClick = {},
                    onDeleteConfirm = {},
                    onDeleteDismiss = {},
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
    fun aTapOutsideTheDeleteQuestion_dismissesIt() {
        // Control for the next test: the same injected tap does reach the dialog's outside-tap handling.
        setScreen(showDeleteDialog = true)
        tapOutsideTheDialog()
        assertEquals(listOf("deleteDismiss"), calls)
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
