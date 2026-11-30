package com.receiptvault.app.ui.detail

import android.os.SystemClock
import android.text.format.DateUtils
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.topCenter
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import com.receiptvault.app.R
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.GallerySaveJobs
import com.receiptvault.app.data.GallerySaveResult
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.testutil.fakeReceiptBitmap
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.ui.components.AppBarTestTags
import com.receiptvault.app.ui.components.AppButtonTestTags
import com.receiptvault.app.ui.components.DialogTestTags
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.io.File
import java.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * Interaction tests for the stateless [ReceiptDetailScreen]: the viewer's pill, the info strip, the full-screen note
 * editor with "Discard changes?" (F2), the confirmations and the trashed mode (docs/plans/step-4b-ui-polish.md,
 * section 6.2).
 */
@RunWith(AndroidJUnit4::class)
class ReceiptDetailScreenTest {

    private companion object {
        const val NARROW_PHONE = "en-rUS-w320dp-h640dp"
    }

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
        uuid = "uuid-1",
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
        noteEditor: NoteEditorState? = null,
        trash: TrashedReceiptInfo? = null,
        showDeletePermanentlyDialog: Boolean = false,
        expanded: Boolean = false,
        sharePartialQuestion: SharePartialQuestion? = null,
        isShareRechecking: Boolean = false,
        showShareUnavailable: Boolean = false,
        isSavingToGallery: Boolean = false,
        saveQuestion: SaveQuestion? = null,
    ) {
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt,
                    isWriting = isWriting,
                    showMoveToTrashDialog = showMoveToTrashDialog,
                    noteEditor = noteEditor,
                    onBack = { calls += "back" },
                    onMoveToTrashClick = { calls += "moveToTrash" },
                    onMoveToTrashConfirm = { calls += "moveToTrashConfirm" },
                    onMoveToTrashDismiss = { calls += "moveToTrashDismiss" },
                    onEditNoteClick = { calls += "editNote" },
                    onNoteTextChange = { calls += "text:$it" },
                    onNoteSave = { calls += "save" },
                    onNoteCancel = { calls += "cancel" },
                    onDiscardKeepEditing = { calls += "keepEditing" },
                    onDiscardConfirm = { calls += "discard" },
                    infoExpanded = expanded,
                    onInfoExpandedChange = { calls += "expanded:$it" },
                    trash = trash,
                    showDeletePermanentlyDialog = showDeletePermanentlyDialog,
                    onRestoreClick = { calls += "restore" },
                    onDeletePermanentlyClick = { calls += "deletePermanently" },
                    onDeletePermanentlyConfirm = { calls += "deletePermanentlyConfirm" },
                    onDeletePermanentlyDismiss = { calls += "deletePermanentlyDismiss" },
                    onShareClick = { calls += "share" },
                    sharePartialQuestion = sharePartialQuestion,
                    isShareRechecking = isShareRechecking,
                    onSharePartialConfirm = { calls += "shareConfirm" },
                    onSharePartialDismiss = { calls += "shareDismiss" },
                    showShareUnavailable = showShareUnavailable,
                    onShareUnavailableOk = { calls += "shareUnavailableOk" },
                    onSaveToGalleryClick = { calls += "saveToGallery" },
                    isSavingToGallery = isSavingToGallery,
                    saveQuestion = saveQuestion,
                    onSaveConfirm = { calls += "saveConfirm" },
                    onSaveDismiss = { calls += "saveDismiss" },
                )
            }
        }
    }

    private fun hasClickLabel(label: String) = SemanticsMatcher("click label \"$label\"") { node ->
        node.config.getOrNull(SemanticsActions.OnClick)?.label == label
    }

    // --- Viewer ---

    @Test
    fun pill_followsASwipe_andIsAnnouncedAsPageNOfN() {
        setScreen(receipt(pages = 3))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL)
            .assertTextEquals("1 / 3")
            .assertContentDescriptionEquals("Page 1 of 3")

        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).performTouchInput { swipeLeft() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL)
            .assertTextEquals("2 / 3")
            .assertContentDescriptionEquals("Page 2 of 3")
    }

    @OptIn(ExperimentalCoilApi::class)
    @Test
    fun onePage_hasNoPill_butKeepsItsPageLabel_andTheBarHasNoTitle() {
        val image = fakeReceiptBitmap().asImage()
        composeRule.setContent {
            CompositionLocalProvider(
                LocalInspectionMode provides true,
                LocalAsyncImagePreviewHandler provides AsyncImagePreviewHandler { image },
            ) {
                ReceiptVaultTheme {
                    ReceiptDetailScreen(
                        receipt = receipt(pages = 1, files = listOf(File("page.jpg"))),
                        isWriting = false, showMoveToTrashDialog = false, noteEditor = null, onBack = {},
                        onMoveToTrashClick = {}, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {},
                        onEditNoteClick = {}, onNoteTextChange = {}, onNoteSave = {}, onNoteCancel = {},
                    )
                }
            }
        }
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertCountEquals(0)
        composeRule.onNodeWithContentDescription("Page 1 of 1").assertExists()
        composeRule.onAllNodesWithTag(AppBarTestTags.TITLE).assertCountEquals(0)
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

    // --- App bar ---

    @Test
    fun backAndAddNote_callTheirCallbacks() {
        setScreen(receipt(note = null))
        composeRule.onNodeWithText(string(R.string.detail_add_note)).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.BACK).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("editNote", "back"), calls)
    }

    @Test
    fun moveToTrash_isALabelledButton_disabledWhileWriting() {
        setScreen(isWriting = true)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH)
            .assertTextEquals(string(R.string.detail_move_to_trash))
            .assertIsDisplayed()
            .assertIsNotEnabled()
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

    // --- Info strip ---

    private val photoTakenAt = 1_794_000_000_000L
    private val importedAt = 1_795_771_500_000L

    private fun formatted(millis: Long) = DateUtils.formatDateTime(
        composeRule.activity,
        millis,
        DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or
            DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
    )

    /** Each time line as "label value" (one TalkBack item each). */
    private fun timeLineTexts(): List<String> =
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.TIME_LINE)
            .fetchSemanticsNodes()
            .map { node -> node.config[SemanticsProperties.Text].joinToString(" ") { it.text } }

    @Test
    fun collapsed_showsTheFirstTimeLine_theNotesFirstLine_andEditNote() {
        val note = "Lunch with the team\nPaid with the shared card"
        setScreen(receipt(pages = 1, note = note, source = ReceiptSource.IMPORT, capturedAtMillis = photoTakenAt, addedAtMillis = importedAt))
        assertEquals(listOf("Photo taken ${formatted(photoTakenAt)}"), timeLineTexts())
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE).assertTextEquals(note)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).assertTextEquals(string(R.string.detail_edit_note))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.INFO_STRIP).assert(hasClickLabel("Show details"))
    }

    @Test
    fun expanded_showsEveryTimeLine_andTheWholeNote_andSaysShowLess() {
        setScreen(
            receipt(pages = 1, note = "Lunch", source = ReceiptSource.IMPORT, capturedAtMillis = photoTakenAt, addedAtMillis = importedAt),
            expanded = true,
        )
        assertEquals(
            listOf("Photo taken ${formatted(photoTakenAt)}", "Imported ${formatted(importedAt)}"),
            timeLineTexts(),
        )
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE).assertTextEquals("Lunch")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.INFO_STRIP).assert(hasClickLabel("Show less"))
    }

    @Test
    fun importWithoutAPhotoTime_showsOnlyImported_andAScanShowsScanned() {
        var receipt by mutableStateOf(
            receipt(pages = 1, source = ReceiptSource.IMPORT, capturedAtMillis = importedAt, addedAtMillis = importedAt),
        )
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt, isWriting = false, showMoveToTrashDialog = false, noteEditor = null,
                    onBack = {}, onMoveToTrashClick = {}, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {},
                    onEditNoteClick = {}, onNoteTextChange = {}, onNoteSave = {}, onNoteCancel = {}, infoExpanded = true,
                )
            }
        }
        assertEquals(listOf("Imported ${formatted(importedAt)}"), timeLineTexts())
        receipt = receipt(pages = 2, source = ReceiptSource.SCAN, capturedAtMillis = importedAt)
        composeRule.waitForIdle()
        assertEquals(listOf("Scanned ${formatted(importedAt)}"), timeLineTexts())
    }

    @Test
    fun tappingTheStrip_togglesIt_bothByTouchAndByTalkBack() {
        var expanded by mutableStateOf(false)
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(pages = 1, note = "Lunch", source = ReceiptSource.IMPORT, capturedAtMillis = photoTakenAt, addedAtMillis = importedAt),
                    isWriting = false, showMoveToTrashDialog = false, noteEditor = null, onBack = {},
                    onMoveToTrashClick = {}, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {},
                    onEditNoteClick = { calls += "editNote" }, onNoteTextChange = {}, onNoteSave = {}, onNoteCancel = {},
                    infoExpanded = expanded,
                    onInfoExpandedChange = { expanded = it },
                )
            }
        }
        val strip = composeRule.onNodeWithTag(ReceiptDetailTestTags.INFO_STRIP)
        // A tap on the grab handle, away from the button.
        strip.performTouchInput { click(topCenter + androidx.compose.ui.geometry.Offset(0f, 8.dp.toPx())) }
        composeRule.waitForIdle()
        assertTrue(expanded)
        assertEquals(2, timeLineTexts().size)
        strip.assert(hasClickLabel("Show less"))

        strip.performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertFalse(expanded)
        assertEquals(1, timeLineTexts().size)
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun editNote_worksInOneTap_whileCollapsed_withoutTogglingTheStrip() {
        setScreen(receipt(note = "Lunch"))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("editNote"), calls)
    }

    // --- Move to trash ---

    @Test
    fun moveToTrashQuestion_asksFirst_withTheThumbnail_cancelDoesNothing_moveToTrashConfirms() {
        var showDialog by mutableStateOf(false)
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(pages = 3),
                    isWriting = false,
                    showMoveToTrashDialog = showDialog,
                    noteEditor = null,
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
        composeRule.onNodeWithText("You can restore it for 30 days.").assertIsDisplayed()
        composeRule.onNodeWithTag(DialogTestTags.THUMBNAIL).assertIsDisplayed()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CANCEL).assertTextEquals("Cancel").performClick()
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
        setScreen(showMoveToTrashDialog = true)
        tapOutsideTheDialog()
        assertEquals(listOf("moveToTrashDismiss"), calls)
    }

    @Test
    @Config(qualifiers = NARROW_PHONE, fontScale = 2f)
    fun moveToTrashQuestion_putsConfirmAboveCancel_whenTheyDoNotFit_atFontScale2() {
        setScreen(showMoveToTrashDialog = true)
        val confirm = composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CONFIRM).getUnclippedBoundsInRoot()
        val cancel = composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CANCEL).getUnclippedBoundsInRoot()
        assertTrue("Confirm is above Cancel", confirm.bottom <= cancel.top)
    }

    // --- Share (step 4c) ---

    private fun bounds(tag: String) = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    /** On a 411 dp phone: "Edit note" at the start, "To gallery" and Share together at the end of one row. */
    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp")
    fun editNote_toGallery_andShare_shareOneRow_inThatOrder_andEachTakesOneTap() {
        setScreen(receipt(note = "Lunch"))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE)
            .assertTextEquals(string(R.string.detail_share))
            .assertIsDisplayed()
            .assertIsEnabled()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).assertIsDisplayed().assertIsEnabled()
        val edit = bounds(ReceiptDetailTestTags.EDIT_NOTE)
        val gallery = bounds(ReceiptDetailTestTags.SAVE_TO_GALLERY)
        val share = bounds(ReceiptDetailTestTags.SHARE)
        assertTrue("To gallery is right of Edit note", gallery.left >= edit.right)
        assertTrue("Share is right of To gallery", share.left >= gallery.right)
        assertTrue("On one row", share.top < edit.bottom && edit.top < share.bottom && gallery.top < edit.bottom)
        assertTrue("Share ends inside the screen", share.right.value <= 411f)

        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).performClick()
        composeRule.waitForIdle()
        // One tap each; neither toggles the strip.
        assertEquals(listOf("share", "saveToGallery"), calls)
    }

    private fun assertStackedInTheRowsOrder(screenWidth: Float) {
        val edit = bounds(ReceiptDetailTestTags.EDIT_NOTE)
        val gallery = bounds(ReceiptDetailTestTags.SAVE_TO_GALLERY)
        val share = bounds(ReceiptDetailTestTags.SHARE)
        assertTrue("To gallery is below Edit note", gallery.top >= edit.bottom)
        assertTrue("Share is below To gallery", share.top >= gallery.bottom)
        assertEquals("All start at the same place", edit.left.value, gallery.left.value, 0.5f)
        assertEquals("All start at the same place", edit.left.value, share.left.value, 0.5f)
        // Nothing is clipped.
        listOf(edit, gallery, share).forEach { assertTrue(it.right.value <= screenWidth) }
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE).assertIsDisplayed()
    }

    private fun assertTwoRows(screenWidth: Float) {
        val edit = bounds(ReceiptDetailTestTags.EDIT_NOTE)
        val gallery = bounds(ReceiptDetailTestTags.SAVE_TO_GALLERY)
        val share = bounds(ReceiptDetailTestTags.SHARE)
        assertTrue("To gallery and Share are on the row below Edit note", gallery.top >= edit.bottom && share.top >= edit.bottom)
        assertTrue("To gallery and Share share their row", share.top < gallery.bottom && gallery.top < share.bottom)
        assertTrue("Share is right of To gallery", share.left >= gallery.right)
        // At the end, in thumb reach: Share ends where the one-row layout ends it, inside the screen.
        assertTrue(share.right.value <= screenWidth)
        assertTrue("Share is at the end", share.right.value > screenWidth - 24f)
        assertTrue("Edit note is at the start", edit.left.value < 16f)
    }

    /**
     * Where the row does not fit (font scale 2), "Edit note" stays alone at the start and "To gallery" and Share go to a
     * second row at the end.
     */
    @Test
    @Config(qualifiers = NARROW_PHONE, fontScale = 2f)
    fun toGalleryAndShare_moveToASecondRowAtTheEnd_whenTheRowDoesNotFit_atFontScale2() {
        setScreen(receipt(note = "Lunch"))
        assertTwoRows(320f)
    }

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp", fontScale = 2f)
    fun onA411dpPhone_atFontScale2_theButtonsTakeTwoRows() {
        setScreen(receipt(note = "Lunch"))
        assertTwoRows(411f)
    }

    /** Only where "To gallery" and Share do not fit side by side either (260 dp, font scale 2) do all three stack. */
    @Test
    @Config(qualifiers = "en-rUS-w260dp-h560dp", fontScale = 2f)
    fun theButtons_stackInTheRowsOrder_onA260dpScreen_atFontScale2() {
        setScreen(receipt(note = "Lunch"))
        assertStackedInTheRowsOrder(260f)
    }

    @Test
    fun aReceiptWithoutStoredPages_hasNoShareOrToGallery_butKeepsAddNote() {
        // As the view model shows it: one placeholder page, no stored pages.
        setScreen(receipt(pages = 1).copy(storedPageCount = 0))
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("editNote"), calls)
    }

    @Test
    fun share_andToGallery_areThereWhenExpanded_too() {
        setScreen(receipt(note = "Lunch"), expanded = true)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).assertIsDisplayed()
        composeRule.waitForIdle()
        assertEquals(listOf("share"), calls)
    }

    // --- Save to gallery (step 4c, section 10) ---

    @Test
    fun toGallery_isDisabled_andShowsProgress_whileSaving() {
        // The spinner turns forever; the clock is paused so the test does not wait on it.
        composeRule.mainClock.autoAdvance = false
        setScreen(isSavingToGallery = true)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY)
            .assertIsNotEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Saving…"))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Save to gallery")))
        composeRule.onAllNodesWithTag(AppButtonTestTags.BUSY, useUnmergedTree = true).assertCountEquals(1)
        // "Move to trash", Share and "Edit note" wait for the save.
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE).assertIsNotEnabled()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).assertIsNotEnabled()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).assertIsNotEnabled()
    }

    /** The spinner takes the icon's place and width, so a running save never changes the row or stack layout. */
    @Test
    @Config(qualifiers = NARROW_PHONE, fontScale = 2f)
    fun aRunningSave_keepsEveryButtonWhereItWas() {
        composeRule.mainClock.autoAdvance = false
        var saving by mutableStateOf(false)
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(note = "Lunch"),
                    isWriting = false, showMoveToTrashDialog = false, noteEditor = null, onBack = {},
                    onMoveToTrashClick = {}, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {},
                    onEditNoteClick = {}, onNoteTextChange = {}, onNoteSave = {}, onNoteCancel = {},
                    isSavingToGallery = saving,
                )
            }
        }
        composeRule.mainClock.advanceTimeBy(500)
        val tags = listOf(ReceiptDetailTestTags.EDIT_NOTE, ReceiptDetailTestTags.SAVE_TO_GALLERY, ReceiptDetailTestTags.SHARE)
        val before = tags.map { bounds(it) }
        saving = true
        composeRule.mainClock.advanceTimeBy(500)
        assertEquals(before, tags.map { bounds(it) })
    }

    @Test
    fun saveQuestion_allPages_textsButtonsAndThumbnail_cancelAndSaveCallBack() {
        setScreen(receipt(pages = 3), saveQuestion = SaveQuestion(emptyList(), 3))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_QUESTION_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithText("Save 3 pages to gallery?").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Other apps and photo backups can see the copies. Deleting the receipt won't delete them.",
        ).assertIsDisplayed()
        composeRule.onNodeWithTag(DialogTestTags.THUMBNAIL).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_CANCEL).assertTextEquals("Cancel")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_CONFIRM).assertTextEquals("Save").performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_CANCEL).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("saveConfirm", "saveDismiss"), calls)
    }

    @Test
    fun saveQuestion_onePage_andSeveralMissingPages() {
        setScreen(receipt(pages = 4), saveQuestion = SaveQuestion(listOf(2, 4), 4))
        composeRule.onNodeWithText("Save 2 of 4 pages to gallery?").assertIsDisplayed()
        composeRule.onNodeWithText(
            "Pages 2 and 4 are missing.\nOther apps and photo backups can see the copies. Deleting the receipt won't " +
                "delete them.",
        ).assertIsDisplayed()
    }

    @Test
    fun saveQuestion_forASinglePage_saysPage() {
        setScreen(receipt(pages = 1), saveQuestion = SaveQuestion(emptyList(), 1))
        composeRule.onNodeWithText("Save 1 page to gallery?").assertIsDisplayed()
    }

    @Test
    fun aTapOutsideTheSaveQuestion_cancelsIt() {
        setScreen(receipt(pages = 2), saveQuestion = SaveQuestion(emptyList(), 2))
        tapOutsideTheDialog()
        assertEquals(listOf("saveDismiss"), calls)
    }

    @Test
    fun notEnoughSpace_saysHowMuchToFree_orToFreeSomeSpace_andOkCallsBack() {
        var amount: Long? by mutableStateOf(12_000_000L)
        composeRule.setContent {
            ReceiptVaultTheme { GallerySaveNoSpaceDialog(bytesToFree = amount, onOk = { calls += "ok" }) }
        }
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_NO_SPACE_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithText("Not enough space").assertIsDisplayed()
        composeRule.onNodeWithText("Free 12 MB, then try again.").assertIsDisplayed()
        amount = null
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Free some space on your phone, then try again.").assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_NO_SPACE_OK).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("ok"), calls)
    }

    @Test
    fun sharePartialQuestion_textsButtonsAndThumbnail_cancelAndShareCallBack() {
        setScreen(receipt(pages = 3), sharePartialQuestion = SharePartialQuestion(listOf(2), 3))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithText("Share 2 of 3 pages?").assertIsDisplayed()
        composeRule.onNodeWithText("Page 2 is missing.").assertIsDisplayed()
        composeRule.onNodeWithTag(DialogTestTags.THUMBNAIL).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_CANCEL).assertTextEquals("Cancel")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_CONFIRM).assertTextEquals("Share").performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_CANCEL).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("shareConfirm", "shareDismiss"), calls)
    }

    @Test
    fun sharePartialQuestion_listsSeveralPages_andOnePageOfTwo() {
        setScreen(receipt(pages = 4), sharePartialQuestion = SharePartialQuestion(listOf(1, 3, 4), 4))
        composeRule.onNodeWithText("Share 1 of 4 pages?").assertIsDisplayed()
        composeRule.onNodeWithText("Pages 1, 3, and 4 are missing.").assertIsDisplayed()
    }

    @Test
    fun sharePartialQuestion_buttonsAreDisabledWhileTheFilesAreCheckedAgain() {
        setScreen(receipt(pages = 3), sharePartialQuestion = SharePartialQuestion(listOf(2), 3), isShareRechecking = true)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_CONFIRM).assertIsNotEnabled()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_CANCEL).assertIsNotEnabled()
    }

    @Test
    fun aTapOutsideTheShareQuestion_cancelsIt() {
        setScreen(receipt(pages = 3), sharePartialQuestion = SharePartialQuestion(listOf(2), 3))
        tapOutsideTheDialog()
        assertEquals(listOf("shareDismiss"), calls)
    }

    @Test
    fun cantShare_hasItsTextsAndOk() {
        setScreen(showShareUnavailable = true)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_UNAVAILABLE_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithText("Can't share").assertIsDisplayed()
        composeRule.onNodeWithText("No app on this phone can share images.").assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_UNAVAILABLE_OK).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("shareUnavailableOk"), calls)
    }

    @Test
    fun trashedMode_hasNoShare_andNoShareDialogs() {
        setScreen(
            receipt(pages = 3),
            trash = TrashedReceiptInfo(1_795_800_000_000L, daysLeft = 12),
            sharePartialQuestion = SharePartialQuestion(listOf(2), 3),
            showShareUnavailable = true,
            saveQuestion = SaveQuestion(emptyList(), 3),
        )
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_QUESTION_DIALOG).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE_UNAVAILABLE_DIALOG).assertCountEquals(0)
    }

    // --- Trashed mode (opened from the trash) ---

    private val movedAt = 1_795_800_000_000L

    @Test
    fun trashedMode_collapsed_showsTheBannerAndRestore_withoutTimesNoteOrEditing() {
        setScreen(receipt(note = "Lunch with the team"), trash = TrashedReceiptInfo(movedAt, daysLeft = 12))

        composeRule.onNodeWithTag(ReceiptDetailTestTags.TRASH_BANNER).assertIsDisplayed()
        composeRule.onNodeWithText("In the trash, 12 days left").assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVED_TO_TRASH_LINE)
            .assertTextEquals("Moved ${formatted(movedAt)}")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.RESTORE).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY)
            .assertTextEquals(string(R.string.delete_permanently))
            .assertIsDisplayed()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.TIME_LINE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.NOTE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.EDIT_NOTE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).assertCountEquals(0)
    }

    @Test
    fun trashedMode_expanded_alsoShowsTheTimesAndTheNote_readOnly() {
        setScreen(receipt(note = "Lunch with the team"), trash = TrashedReceiptInfo(movedAt, daysLeft = 12), expanded = true)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.TRASH_BANNER).assertIsDisplayed()
        assertEquals(1, timeLineTexts().size)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE).assertTextEquals("Lunch with the team")
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.EDIT_NOTE).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.RESTORE).assertIsDisplayed()
    }

    @Test
    fun trashedMode_bannerSaysOneDay_orDeletingSoon() {
        var trash by mutableStateOf(TrashedReceiptInfo(movedAt, daysLeft = 1))
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(), isWriting = false, showMoveToTrashDialog = false, noteEditor = null,
                    onBack = {}, onMoveToTrashClick = {}, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {},
                    onEditNoteClick = {}, onNoteTextChange = {}, onNoteSave = {}, onNoteCancel = {}, trash = trash,
                )
            }
        }
        composeRule.onNodeWithText("In the trash, 1 day left").assertIsDisplayed()
        trash = TrashedReceiptInfo(movedAt, daysLeft = 0)
        composeRule.onNodeWithText("In the trash. Deleting soon.").assertIsDisplayed()
    }

    @Test
    fun trashedMode_restoreAndDeletePermanently_callBack() {
        setScreen(trash = TrashedReceiptInfo(movedAt, daysLeft = 30))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.RESTORE).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY).performClick()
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
    fun deletePermanentlyQuestion_namesThePages_showsTheThumbnail_cancelAndConfirmCallBack() {
        setScreen(receipt(pages = 3), trash = TrashedReceiptInfo(movedAt, 30), showDeletePermanentlyDialog = true)
        composeRule.onNodeWithText(string(R.string.delete_permanently_dialog_title)).assertIsDisplayed()
        composeRule.onNodeWithText("This receipt and its 3 pages will be removed. This can't be undone.").assertIsDisplayed()
        composeRule.onNodeWithTag(DialogTestTags.THUMBNAIL).assertIsDisplayed()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY_CANCEL).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY_CONFIRM)
            .assertTextEquals("Delete")
            .performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("deletePermanentlyDismiss", "deletePermanentlyConfirm"), calls)
    }

    @Test
    fun deletePermanentlyQuestion_onePage() {
        setScreen(receipt(pages = 1), trash = TrashedReceiptInfo(movedAt, 30), showDeletePermanentlyDialog = true)
        composeRule.onNodeWithText("This receipt and its page will be removed. This can't be undone.").assertIsDisplayed()
    }

    @Test
    fun deletePermanentlyQuestion_receiptWithoutStoredPages_usesTheVariantWithoutACount_andStillAThumbnail() {
        setScreen(
            receipt(pages = 1).copy(storedPageCount = 0),
            trash = TrashedReceiptInfo(movedAt, 30),
            showDeletePermanentlyDialog = true,
        )
        composeRule.onNodeWithText("This receipt will be removed. This can't be undone.").assertIsDisplayed()
        composeRule.onNodeWithTag(DialogTestTags.THUMBNAIL).assertIsDisplayed()
    }

    @Test
    fun aTapOutsideTheDeletePermanentlyQuestion_dismissesIt() {
        setScreen(trash = TrashedReceiptInfo(movedAt, 30), showDeletePermanentlyDialog = true)
        tapOutsideTheDialog()
        assertEquals(listOf("deletePermanentlyDismiss"), calls)
    }

    @Test
    fun trashedMode_neverShowsTheNoteEditorOrTheMoveToTrashQuestion() {
        setScreen(
            trash = TrashedReceiptInfo(movedAt, 30),
            showMoveToTrashDialog = true,
            noteEditor = NoteEditorState("Typed", isSaving = false, showError = false, showDiscardQuestion = true),
        )
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.NOTE_DIALOG).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.DISCARD_DIALOG).assertCountEquals(0)
    }

    // --- Note editor ---

    @Test
    fun noteEditor_isFullScreen_savePassesTheTypedText_andXCancels() {
        var text by mutableStateOf("")
        var open by mutableStateOf(true)
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(),
                    isWriting = false,
                    showMoveToTrashDialog = false,
                    noteEditor = if (open) NoteEditorState(text, isSaving = false, showError = false) else null,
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
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.note_dialog_title)).assertIsDisplayed()
        // The screen beneath is hidden from TalkBack while the editor shows.
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_FIELD).performTextInput("Lunch")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_SAVE).assertTextEquals("Save").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("save:Lunch"), calls)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.NOTE_DIALOG).assertCountEquals(0)

        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_FIELD).performTextReplacement("Not saved")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_CANCEL)
            .assertContentDescriptionEquals(string(R.string.note_dialog_cancel))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("save:Lunch", "cancel"), calls)
    }

    @Test
    fun noteEditor_systemBackCancels() {
        setScreen(noteEditor = NoteEditorState("Typed", isSaving = false, showError = false))
        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals(listOf("cancel"), calls)
        assertFalse(composeRule.activity.isFinishing)
    }

    @Test
    fun noteEditor_whileSaving_saysSaving_andDisablesSaveXAndBack() {
        setScreen(noteEditor = NoteEditorState("Typed", isSaving = true, showError = false))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_SAVE).assertTextEquals("Saving…").assertIsNotEnabled()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_CANCEL).assertIsNotEnabled()

        Espresso.pressBackUnconditionally()
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), calls)
        // Back was taken by the editor: it neither left the screen nor the app.
        assertFalse(composeRule.activity.isFinishing)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_DIALOG).assertIsDisplayed()
    }

    @Test
    fun noteEditor_error_isShownWithTheTypedTextStillInTheField() {
        setScreen(noteEditor = NoteEditorState("Typed with care", isSaving = false, showError = true))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_ERROR).assertTextEquals("Couldn't save the note.")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_FIELD).assert(hasText("Typed with care"))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_SAVE).assertIsEnabled()
    }

    @Test
    fun theNoteEditor_ignoresATapRightAfterItOpened_andTakesOneAMomentLater() {
        var editor by mutableStateOf<NoteEditorState?>(null)
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(),
                    isWriting = false,
                    showMoveToTrashDialog = false,
                    noteEditor = editor,
                    onBack = { calls += "back" },
                    onMoveToTrashClick = { calls += "moveToTrash" },
                    onMoveToTrashConfirm = {},
                    onMoveToTrashDismiss = {},
                    onEditNoteClick = { calls += "editNote" },
                    onNoteTextChange = {},
                    onNoteSave = { calls += "save" },
                    onNoteCancel = { calls += "cancel" },
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false

        composeRule.runOnUiThread {
            editor = NoteEditorState(text = "Lunch", isSaving = false, showError = false)
            Snapshot.sendApplyNotifications()
        }
        repeat(8) { composeRule.mainClock.advanceTimeByFrame() }
        // Save lies where "Move to trash" was, ✕ where Back was: a tap aimed at those a moment ago does nothing.
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_SAVE).performTouchInput { click() }
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_CANCEL).performTouchInput { click() }
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        assertEquals(emptyList<String>(), calls)

        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_SAVE).performTouchInput { click() }
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        assertEquals(listOf("save"), calls)
    }

    // --- Discard changes? (F2) ---

    @Test
    fun discardQuestion_textsAndButtons_keepEditingAndDiscardCallBack() {
        setScreen(noteEditor = NoteEditorState("Typed", isSaving = false, showError = false, showDiscardQuestion = true))
        composeRule.onNodeWithText("Discard changes?").assertIsDisplayed()
        composeRule.onNodeWithText("Your edits to this note will be lost.").assertIsDisplayed()
        composeRule.onAllNodesWithTag(DialogTestTags.THUMBNAIL).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DISCARD_KEEP).assertTextEquals("Keep editing").performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DISCARD_CONFIRM).assertTextEquals("Discard").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("keepEditing", "discard"), calls)
    }

    @Test
    fun discardQuestion_aTapOutside_keepsEditing() {
        setScreen(noteEditor = NoteEditorState("Typed", isSaving = false, showError = false, showDiscardQuestion = true))
        tapOutsideTheDialog()
        assertEquals(listOf("keepEditing"), calls)
    }

    @Test
    fun discardQuestion_back_keepsEditing() {
        setScreen(noteEditor = NoteEditorState("Typed", isSaving = false, showError = false, showDiscardQuestion = true))
        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals(listOf("keepEditing"), calls)
    }

    // --- F2 with the real view model: the question, and the stored note untouched after Discard ---

    private fun withRealViewModel(note: String, test: (viewModel: ReceiptDetailViewModel, read: () -> String?) -> Unit) {
        val context = composeRule.activity.applicationContext
        val database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val files = ReceiptFiles(context.filesDir, context.cacheDir)
            val repository = ReceiptRepository(database.receiptDao(), files, context.contentResolver, Clock.systemUTC())
            val (id, uuid) = runBlocking {
                val uuid = repository.createReceipt(
                    listOf(scannerOutputFile(context, "f2.jpg", jpegBytes())),
                    ReceiptSource.SCAN,
                )
                val id = database.findReceiptByUuid(uuid)!!.id
                repository.updateNote(id, note)
                id to uuid
            }
            val viewModel = ReceiptDetailViewModel(
                receiptId = id,
                mode = DetailMode.ACTIVE,
                repository = repository,
                receiptFiles = files,
                clock = Clock.systemUTC(),
                savedStateHandle = SavedStateHandle(),
                writeScope = scope,
                onLoadFailed = {},
                galleryJobs = GallerySaveJobs(scope) { GallerySaveResult.Failed },
            )
            composeRule.setContent { ReceiptVaultTheme { ReceiptDetailRoute(viewModel = viewModel, onClose = { calls += "close" }) } }
            composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.EDIT_NOTE), timeoutMillis = 10_000)
            test(viewModel) { database.findReceiptByUuid(uuid)!!.note }
        } finally {
            scope.cancel()
            database.close()
        }
    }

    @Test
    fun withAChange_xAndSystemBackAsk_discardChanges_andDiscardLeavesTheStoredNote() = withRealViewModel("Old note") { _, storedNote ->
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_FIELD).assert(hasText("Old note"))

        // Unchanged: ✕ closes at once.
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_CANCEL).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.NOTE_DIALOG).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.DISCARD_DIALOG).assertCountEquals(0)

        // Changed: ✕ asks; Keep editing keeps the text.
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_FIELD).performTextReplacement("Old note, edited")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_CANCEL).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DISCARD_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DISCARD_KEEP).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.DISCARD_DIALOG).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_FIELD).assert(hasText("Old note, edited"))

        // System Back asks too; Discard closes the editor and the stored note is untouched.
        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DISCARD_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DISCARD_CONFIRM).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.NOTE_DIALOG).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE).assertTextEquals("Old note")
        assertEquals("Old note", storedNote())
        assertEquals(emptyList<String>(), calls)
        composeRule.onAllNodesWithText("Old note, edited").assertCountEquals(0)
    }
}
