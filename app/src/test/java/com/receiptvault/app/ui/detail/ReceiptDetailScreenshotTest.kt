package com.receiptvault.app.ui.detail

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.testutil.captureNotBlank
import com.receiptvault.app.testutil.fakeReceiptBitmap
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.io.File
import java.time.Instant
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi screenshots of the receipt screen (docs/plans/step-4b-ui-polish.md, section 6.1): the viewer, the info
 * strip collapsed and expanded (with "Edit note" and Share, step 4c), the note editor and its states, the
 * confirmations, Share's questions (docs/plans/step-4c-share-receipt.md, section 7) and the trashed mode, each in light
 * and dark mode. Output goes to app/build/outputs/roborazzi/ and CI uploads it.
 *
 * Locale and time zone are fixed so the dates are deterministic. Pages come from Coil's preview handler (a drawn
 * receipt), so no image loading races the capture.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7)
class ReceiptDetailScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var defaultTimeZone: TimeZone
    private lateinit var defaultLocale: Locale

    @Before
    fun setUp() {
        defaultTimeZone = TimeZone.getDefault()
        defaultLocale = Locale.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"))
        Locale.setDefault(Locale.US)
        composeRule.activity.enableEdgeToEdge()
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(defaultTimeZone)
        Locale.setDefault(defaultLocale)
    }

    @OptIn(ExperimentalCoilApi::class)
    private fun setScreen(content: @Composable () -> Unit) {
        val receiptImage = fakeReceiptBitmap(width = 900, height = 1600).asImage()
        composeRule.setContent {
            CompositionLocalProvider(
                LocalInspectionMode provides true,
                LocalAsyncImagePreviewHandler provides AsyncImagePreviewHandler { receiptImage },
            ) {
                ReceiptVaultTheme(content = content)
            }
        }
        composeRule.waitForIdle()
    }

    private fun detail(
        receipt: ReceiptDetail,
        expanded: Boolean = false,
        showMoveToTrashDialog: Boolean = false,
        noteEditor: NoteEditorState? = null,
        initialPage: Int = 0,
        trash: TrashedReceiptInfo? = null,
        showDeletePermanentlyDialog: Boolean = false,
        sharePartialQuestion: SharePartialQuestion? = null,
        showShareUnavailable: Boolean = false,
        isSavingToGallery: Boolean = false,
        saveQuestion: SaveQuestion? = null,
        noSpaceToFree: Long? = null,
        showSaveNoSpace: Boolean = false,
    ) = setScreen {
        ReceiptDetailScreen(
            receipt = receipt,
            isWriting = false,
            showMoveToTrashDialog = showMoveToTrashDialog,
            noteEditor = noteEditor,
            onBack = {},
            onMoveToTrashClick = {},
            onMoveToTrashConfirm = {},
            onMoveToTrashDismiss = {},
            onEditNoteClick = {},
            onNoteTextChange = {},
            onNoteSave = {},
            onNoteCancel = {},
            infoExpanded = expanded,
            trash = trash,
            showDeletePermanentlyDialog = showDeletePermanentlyDialog,
            initialPage = initialPage,
            sharePartialQuestion = sharePartialQuestion,
            showShareUnavailable = showShareUnavailable,
            isSavingToGallery = isSavingToGallery,
            saveQuestion = saveQuestion,
        )
        if (showSaveNoSpace) GallerySaveNoSpaceDialog(bytesToFree = noSpaceToFree, onOk = {})
    }

    private fun capture(name: String) =
        captureNotBlank(name) { composeRule.onRoot().captureRoboImage(it) }

    /** Captures every window, so dialogs are included. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureScreen(name: String) = captureNotBlank(name) { captureScreenRoboImage(it) }

    // --- Active mode ---

    @Test
    fun detail_scan_collapsed_light() {
        detail(DetailSamples.scanTwoPages)
        capture("detail_scan_collapsed_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_scan_collapsed_dark() {
        detail(DetailSamples.scanTwoPages)
        capture("detail_scan_collapsed_dark")
    }

    @Test
    fun detail_imported_expanded_light() {
        detail(DetailSamples.importedWithLongNote, expanded = true)
        capture("detail_imported_expanded_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_imported_expanded_dark() {
        detail(DetailSamples.importedWithLongNote, expanded = true)
        capture("detail_imported_expanded_dark")
    }

    @Test
    fun detail_single_page_light() {
        detail(DetailSamples.singlePage)
        capture("detail_single_page_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_single_page_dark() {
        detail(DetailSamples.singlePage)
        capture("detail_single_page_dark")
    }

    /** Page 2 of 3 cannot be shown; the others still can. */
    @Test
    fun detail_page_unavailable_light() {
        detail(DetailSamples.pageUnavailable, initialPage = 1)
        capture("detail_page_unavailable_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_page_unavailable_dark() {
        detail(DetailSamples.pageUnavailable, initialPage = 1)
        capture("detail_page_unavailable_dark")
    }

    /** A receipt without stored pages: one page that cannot be shown, no pill. */
    @Test
    fun detail_no_pages_light() {
        detail(DetailSamples.noPages)
        capture("detail_no_pages_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_no_pages_dark() {
        detail(DetailSamples.noPages)
        capture("detail_no_pages_dark")
    }

    // --- Note editor ---

    private val draft = NoteEditorState(
        text = "Kettle. Return by 12 Dec if it leaks.\nBox is in the hall cupboard",
        isSaving = false,
        showError = false,
    )

    @Test
    fun detail_note_editor_light() {
        detail(DetailSamples.scanTwoPages, noteEditor = draft)
        capture("detail_note_editor_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_note_editor_dark() {
        detail(DetailSamples.scanTwoPages, noteEditor = draft)
        capture("detail_note_editor_dark")
    }

    @Test
    fun detail_note_editor_saving_light() {
        detail(DetailSamples.scanTwoPages, noteEditor = draft.copy(isSaving = true))
        capture("detail_note_editor_saving_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_note_editor_saving_dark() {
        detail(DetailSamples.scanTwoPages, noteEditor = draft.copy(isSaving = true))
        capture("detail_note_editor_saving_dark")
    }

    @Test
    fun detail_note_editor_error_light() {
        detail(DetailSamples.scanTwoPages, noteEditor = draft.copy(showError = true))
        capture("detail_note_editor_error_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_note_editor_error_dark() {
        detail(DetailSamples.scanTwoPages, noteEditor = draft.copy(showError = true))
        capture("detail_note_editor_error_dark")
    }

    @Test
    fun detail_discard_dialog_light() {
        detail(DetailSamples.scanTwoPages, noteEditor = draft.copy(showDiscardQuestion = true))
        captureScreen("detail_discard_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_discard_dialog_dark() {
        detail(DetailSamples.scanTwoPages, noteEditor = draft.copy(showDiscardQuestion = true))
        captureScreen("detail_discard_dialog_dark")
    }

    // --- Confirmations ---

    @Test
    fun detail_move_to_trash_dialog_light() {
        detail(DetailSamples.scanTwoPages, showMoveToTrashDialog = true)
        captureScreen("detail_move_to_trash_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_move_to_trash_dialog_dark() {
        detail(DetailSamples.scanTwoPages, showMoveToTrashDialog = true)
        captureScreen("detail_move_to_trash_dialog_dark")
    }

    // --- Share (step 4c) ---

    /** Page 2 of 3 cannot be read: "Share 2 of 3 pages?", with page 1 as the thumbnail. */
    @Test
    fun detail_share_partial_dialog_light() {
        detail(DetailSamples.pageUnavailable, sharePartialQuestion = SharePartialQuestion(listOf(2), 3))
        captureScreen("detail_share_partial_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_share_partial_dialog_dark() {
        detail(DetailSamples.pageUnavailable, sharePartialQuestion = SharePartialQuestion(listOf(2), 3))
        captureScreen("detail_share_partial_dialog_dark")
    }

    /** Several unreadable pages: "Share 1 of 3 pages?" / "Pages 2 and 3 are missing." */
    @Test
    fun detail_share_partial_dialog_several_light() {
        detail(DetailSamples.pageUnavailable, sharePartialQuestion = SharePartialQuestion(listOf(2, 3), 3))
        captureScreen("detail_share_partial_dialog_several_light")
    }

    @Test
    fun detail_share_unavailable_dialog_light() {
        detail(DetailSamples.scanTwoPages, showShareUnavailable = true)
        captureScreen("detail_share_unavailable_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_share_unavailable_dialog_dark() {
        detail(DetailSamples.scanTwoPages, showShareUnavailable = true)
        captureScreen("detail_share_unavailable_dialog_dark")
    }

    // --- Save to gallery (step 4c, section 10) ---

    /** "To gallery" while it saves: a spinner, disabled. The spinner turns forever, so the clock is paused. */
    private fun saving(name: String) {
        composeRule.mainClock.autoAdvance = false
        detail(DetailSamples.scanTwoPages, isSavingToGallery = true)
        composeRule.mainClock.advanceTimeBy(1_000)
        capture(name)
    }

    @Test
    fun detail_saving_to_gallery_light() = saving("detail_saving_to_gallery_light")

    @Test
    @Config(qualifiers = "+night")
    fun detail_saving_to_gallery_dark() = saving("detail_saving_to_gallery_dark")

    @Test
    fun detail_save_question_dialog_light() {
        detail(DetailSamples.scanTwoPages, saveQuestion = SaveQuestion(emptyList(), 2))
        captureScreen("detail_save_question_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_save_question_dialog_dark() {
        detail(DetailSamples.scanTwoPages, saveQuestion = SaveQuestion(emptyList(), 2))
        captureScreen("detail_save_question_dialog_dark")
    }

    /** Page 2 of 3 cannot be read: "Save 2 of 3 pages to gallery?" with the missing-page line and the warning. */
    @Test
    fun detail_save_partial_dialog_light() {
        detail(DetailSamples.pageUnavailable, saveQuestion = SaveQuestion(listOf(2), 3))
        captureScreen("detail_save_partial_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_save_partial_dialog_dark() {
        detail(DetailSamples.pageUnavailable, saveQuestion = SaveQuestion(listOf(2), 3))
        captureScreen("detail_save_partial_dialog_dark")
    }

    /** "Not enough space" / "Free 12 MB, then try again." */
    @Test
    fun detail_save_no_space_dialog_light() {
        detail(DetailSamples.scanTwoPages, showSaveNoSpace = true, noSpaceToFree = 12_000_000)
        captureScreen("detail_save_no_space_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_save_no_space_dialog_dark() {
        detail(DetailSamples.scanTwoPages, showSaveNoSpace = true, noSpaceToFree = 12_000_000)
        captureScreen("detail_save_no_space_dialog_dark")
    }

    // --- Trashed mode ---

    @Test
    fun detail_trashed_collapsed_light() {
        detail(DetailSamples.trashed, trash = DetailSamples.inTrash)
        capture("detail_trashed_collapsed_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_trashed_collapsed_dark() {
        detail(DetailSamples.trashed, trash = DetailSamples.inTrash)
        capture("detail_trashed_collapsed_dark")
    }

    @Test
    fun detail_trashed_expanded_light() {
        detail(DetailSamples.trashed, trash = DetailSamples.inTrash, expanded = true)
        capture("detail_trashed_expanded_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_trashed_expanded_dark() {
        detail(DetailSamples.trashed, trash = DetailSamples.inTrash, expanded = true)
        capture("detail_trashed_expanded_dark")
    }

    @Test
    fun detail_trashed_deleting_soon_light() {
        detail(DetailSamples.trashed, trash = DetailSamples.inTrash.copy(daysLeft = 0))
        capture("detail_trashed_deleting_soon_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_trashed_deleting_soon_dark() {
        detail(DetailSamples.trashed, trash = DetailSamples.inTrash.copy(daysLeft = 0))
        capture("detail_trashed_deleting_soon_dark")
    }

    @Test
    fun detail_delete_permanently_dialog_light() {
        detail(DetailSamples.trashed, trash = DetailSamples.inTrash, showDeletePermanentlyDialog = true)
        captureScreen("detail_delete_permanently_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_delete_permanently_dialog_dark() {
        detail(DetailSamples.trashed, trash = DetailSamples.inTrash, showDeletePermanentlyDialog = true)
        captureScreen("detail_delete_permanently_dialog_dark")
    }
}

/**
 * Sample receipts for the receipt screen's screenshots, shared with the 200 % set. Times are meant for the
 * America/Los_Angeles time zone the tests set.
 */
internal object DetailSamples {
    private fun millis(text: String) = Instant.parse(text).toEpochMilli()

    private fun receipt(
        id: Long,
        source: String = ReceiptSource.SCAN,
        capturedAt: Long = millis("2026-11-29T02:42:00Z"),
        addedAt: Long = capturedAt,
        note: String? = null,
        pages: List<DetailPage>,
        storedPageCount: Int = pages.size,
    ) = ReceiptDetail(
        id = id,
        uuid = "uuid-$id",
        source = source,
        capturedAtMillis = capturedAt,
        addedAtMillis = addedAt,
        timeLines = receiptTimeLines(source, capturedAt, addedAt),
        note = note,
        pages = pages,
        storedPageCount = storedPageCount,
    )

    private fun files(count: Int) = (0 until count).map { DetailPage("$it", File("page-$it.jpg")) }

    /** A scan with two pages and a note longer than one line. */
    val scanTwoPages = receipt(id = 1, note = "Kettle. Return by 12 Dec if it leaks, with the box and the receipt", pages = files(2))

    /** An imported photo with its own capture time (two time lines) and a long note. */
    val importedWithLongNote = receipt(
        id = 2,
        source = ReceiptSource.IMPORT,
        capturedAt = millis("2026-11-21T22:02:00Z"),
        addedAt = millis("2026-11-22T18:15:00Z"),
        note = "Paint and brushes for the hallway. Two tins left over, return unopened within 28 days.\n" +
            "Colour code on the lid: 0502-Y. The shop also mixes the same colour again if the tins run out, as long " +
            "as the receipt is kept. Ask for the trade discount next time.",
        pages = files(1),
    )

    /** One page, no note: no pill, "Add note". */
    val singlePage = receipt(id = 3, pages = files(1))

    /** Three pages, the second cannot be shown. */
    val pageUnavailable = receipt(
        id = 4,
        capturedAt = millis("2026-11-26T20:05:00Z"),
        note = "Drill, 2-year warranty. Keep the box",
        pages = listOf(DetailPage("0", File("page-0.jpg")), DetailPage("1", null), DetailPage("2", File("page-2.jpg"))),
    )

    /** No stored pages: one placeholder page. */
    val noPages = receipt(id = 5, pages = listOf(DetailPage("no-pages", null)), storedPageCount = 0)

    /** In the trash: two pages and a note. */
    val trashed = receipt(id = 6, capturedAt = millis("2026-11-02T16:44:00Z"), note = "Duplicate scan", pages = files(2))

    /** Moved to the trash on 10 Nov 2026 at 21:30 (Los Angeles time), 12 days left. */
    val inTrash = TrashedReceiptInfo(movedAtMillis = millis("2026-11-11T05:30:00Z"), daysLeft = 12)

    /** A note long enough to fill the expanded strip at 200 % font. */
    val longNote = "Team lunch after the quarterly planning meeting. Paid with the shared card; the receipt is needed " +
        "for the expense report at the end of the month, together with the parking ticket and the taxi receipt from " +
        "the same day. Ask the office manager whether the tip counts as well."
}
