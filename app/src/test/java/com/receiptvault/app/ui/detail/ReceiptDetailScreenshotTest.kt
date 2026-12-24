package com.receiptvault.app.ui.detail

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.ReceiptValues
import com.receiptvault.app.testutil.ScreenshotSamples
import com.receiptvault.app.testutil.applyInsets
import com.receiptvault.app.testutil.captureNotBlank
import com.receiptvault.app.testutil.fakeReceiptBitmap
import com.receiptvault.app.ui.ReadStatus
import com.receiptvault.app.ui.ShownValues
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi screenshots of the receipt screen: the viewer, the panel collapsed and expanded with its
 * statuses, the editor and its states, the confirmations, Share's and Save to gallery's dialogs and the trashed
 * mode, each in light and dark mode. Output goes to app/build/outputs/roborazzi/ and CI uploads it.
 *
 * Locale and time zone are fixed so the dates are deterministic. Pages come from Coil's preview handler (a drawn
 * receipt), so no image loading races the capture.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7)
class ReceiptDetailScreenshotTest {

    private companion object {
        /** The height of a paper 900 wide that does not fit on the screen. */
        const val LONG_PAPER = 2600

        /** The narrow phone of the 200 % set. */
        const val NARROW_PHONE = "en-rUS-w320dp-h640dp-xxhdpi"
        const val NARROW_PHONE_DARK = "en-rUS-w320dp-h640dp-night-xxhdpi"

        const val SMALL_PHONE = "en-rUS-w360dp-h780dp-xxhdpi"
        const val SMALL_PHONE_DARK = "en-rUS-w360dp-h780dp-night-xxhdpi"
        const val SMALL_PHONE_ON_ITS_SIDE = "en-rUS-w780dp-h360dp-land-xxhdpi"
        const val SMALL_PHONE_ON_ITS_SIDE_DARK = "en-rUS-w780dp-h360dp-land-night-xxhdpi"
    }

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
    private fun setScreen(imageHeight: Int = 1600, content: @Composable () -> Unit) {
        val receiptImage = fakeReceiptBitmap(width = 900, height = imageHeight).asImage()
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
        editor: EditorUi? = null,
        imageHeight: Int = 1600,
        initialPage: Int = 0,
        trash: TrashedReceiptInfo? = null,
        showDeletePermanentlyDialog: Boolean = false,
        showShareUnavailable: Boolean = false,
        isSavingToGallery: Boolean = false,
        saveQuestion: SaveQuestion? = null,
        saveNoSpace: SaveNoSpace? = null,
    ) = setScreen(imageHeight) {
        ReceiptDetailScreen(
            receipt = receipt,
            isWriting = false,
            showMoveToTrashDialog = showMoveToTrashDialog,
            editor = editor,
            onBack = {},
            onMoveToTrashClick = {},
            onMoveToTrashConfirm = {},
            onMoveToTrashDismiss = {},
            onEditClick = {},
            editorActions = EditorActions(),
            infoExpanded = expanded,
            trash = trash,
            showDeletePermanentlyDialog = showDeletePermanentlyDialog,
            initialPage = initialPage,
            showShareUnavailable = showShareUnavailable,
            isSavingToGallery = isSavingToGallery,
            saveQuestion = saveQuestion,
            saveNoSpace = saveNoSpace,
        )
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

    /** The scroll bar of a long page stands clear of the next page's edge. */
    @Test
    fun detail_long_page_of_two_light() {
        detail(DetailSamples.scanTwoPages, imageHeight = LONG_PAPER)
        capture("detail_long_page_of_two_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_long_page_of_two_dark() {
        detail(DetailSamples.scanTwoPages, imageHeight = LONG_PAPER)
        capture("detail_long_page_of_two_dark")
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

    // --- The panel: marks and statuses ---

    /** A long receipt fills the width and scrolls; its total has a "?", so the link is "Check total". */
    @Test
    fun detail_check_total_light() {
        detail(DetailSamples.unsure, imageHeight = LONG_PAPER)
        capture("detail_check_total_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_check_total_dark() {
        detail(DetailSamples.unsure, imageHeight = LONG_PAPER)
        capture("detail_check_total_dark")
    }

    @Test
    fun detail_check_date_light() {
        detail(DetailSamples.unsureDate)
        capture("detail_check_date_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_check_date_dark() {
        detail(DetailSamples.unsureDate)
        capture("detail_check_date_dark")
    }

    /** The ring turns forever, so the clock is paused. */
    private fun reading(name: String) {
        composeRule.mainClock.autoAdvance = false
        detail(DetailSamples.unread(DetailStatus(ReadStatus.READING)))
        composeRule.mainClock.advanceTimeBy(1_000)
        capture(name)
    }

    @Test
    fun detail_reading_light() = reading("detail_reading_light")

    @Test
    @Config(qualifiers = "+night")
    fun detail_reading_dark() = reading("detail_reading_dark")

    @Test
    fun detail_waiting_for_internet_light() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.WAITING, ReadingState.NEEDS_INTERNET)))
        capture("detail_waiting_for_internet_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_waiting_for_internet_dark() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.WAITING, ReadingState.NEEDS_INTERNET)))
        capture("detail_waiting_for_internet_dark")
    }

    @Test
    fun detail_play_services_outdated_light() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.WAITING, ReadingState.PLAY_SERVICES_OUTDATED)))
        capture("detail_play_services_outdated_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_play_services_outdated_dark() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.WAITING, ReadingState.PLAY_SERVICES_OUTDATED)))
        capture("detail_play_services_outdated_dark")
    }

    @Test
    fun detail_needs_play_services_light() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.NEEDS_PLAY_SERVICES, ReadingState.PLAY_SERVICES_MISSING)))
        capture("detail_needs_play_services_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_needs_play_services_dark() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.NEEDS_PLAY_SERVICES, ReadingState.PLAY_SERVICES_MISSING)))
        capture("detail_needs_play_services_dark")
    }

    @Test
    fun detail_reading_stopped_light() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.WAITING, ReadingState.STOPPED)))
        capture("detail_reading_stopped_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_reading_stopped_dark() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.WAITING, ReadingState.STOPPED)))
        capture("detail_reading_stopped_dark")
    }

    @Test
    fun detail_unreadable_light() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.UNREADABLE, canReadAgain = true)))
        capture("detail_unreadable_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_unreadable_dark() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.UNREADABLE, canReadAgain = true)))
        capture("detail_unreadable_dark")
    }

    /** Page 2 could not be read: what page 1 says is shown below it, its total marked. */
    @Test
    fun detail_page_failed_light() {
        detail(DetailSamples.pageFailed)
        capture("detail_page_failed_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_page_failed_dark() {
        detail(DetailSamples.pageFailed)
        capture("detail_page_failed_dark")
    }

    // --- The editor ---

    @Test
    fun detail_edit_merchant_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.MERCHANT), imageHeight = LONG_PAPER)
        capture("detail_edit_merchant_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_merchant_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.MERCHANT), imageHeight = LONG_PAPER)
        capture("detail_edit_merchant_dark")
    }

    /** The receipt is scrolled to the total; the button of the value in the field is marked. */
    @Test
    fun detail_edit_total_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL), imageHeight = LONG_PAPER)
        capture("detail_edit_total_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_total_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL), imageHeight = LONG_PAPER)
        capture("detail_edit_total_dark")
    }

    @Test
    fun detail_edit_date_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE), imageHeight = LONG_PAPER)
        capture("detail_edit_date_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_date_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE), imageHeight = LONG_PAPER)
        capture("detail_edit_date_dark")
    }

    /** On a narrow phone the calendar is smaller, with all seven days. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun detail_edit_date_narrow_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE), imageHeight = LONG_PAPER)
        capture("detail_edit_date_narrow_light")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE_DARK)
    fun detail_edit_date_narrow_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE), imageHeight = LONG_PAPER)
        capture("detail_edit_date_narrow_dark")
    }

    /** Between the bars of a small phone, a month of five weeks fits. */
    private fun dateBetweenTheBars(name: String) {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE), imageHeight = LONG_PAPER)
        composeRule.applyInsets()
        val lastDay = composeRule.onNode(hasText("October 31, 2026", substring = true)).fetchSemanticsNode()
        val navigationBar = with(composeRule.density) { (780 - 48).dp.toPx() }
        assertTrue(lastDay.positionInRoot.y + lastDay.size.height <= navigationBar)
        capture(name)
    }

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun detail_edit_date_small_light() = dateBetweenTheBars("detail_edit_date_small_light")

    @Test
    @Config(qualifiers = SMALL_PHONE_DARK)
    fun detail_edit_date_small_dark() = dateBetweenTheBars("detail_edit_date_small_dark")

    /** On its side the calendar scrolls, and the receipt stays in view. */
    @Test
    @Config(qualifiers = "+land")
    fun detail_edit_date_landscape_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE), imageHeight = LONG_PAPER)
        capture("detail_edit_date_landscape_light")
    }

    @Test
    @Config(qualifiers = "+land-night")
    fun detail_edit_date_landscape_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE), imageHeight = LONG_PAPER)
        capture("detail_edit_date_landscape_dark")
    }

    @Test
    fun detail_edit_note_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE), imageHeight = LONG_PAPER)
        capture("detail_edit_note_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_note_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE), imageHeight = LONG_PAPER)
        capture("detail_edit_note_dark")
    }

    /** Changed tabs have a dot, and Save says "Save all"; the total lost its "?" with the tap on another button. */
    @Test
    fun detail_edit_changed_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)), imageHeight = LONG_PAPER)
        capture("detail_edit_changed_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_changed_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)), imageHeight = LONG_PAPER)
        capture("detail_edit_changed_dark")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun detail_edit_changed_narrow_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)), imageHeight = LONG_PAPER)
        capture("detail_edit_changed_narrow_light")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE_DARK)
    fun detail_edit_changed_narrow_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)), imageHeight = LONG_PAPER)
        capture("detail_edit_changed_narrow_dark")
    }

    @Test
    fun detail_edit_invalid_amount_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.invalidAmount, imageHeight = LONG_PAPER)
        capture("detail_edit_invalid_amount_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_invalid_amount_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.invalidAmount, imageHeight = LONG_PAPER)
        capture("detail_edit_invalid_amount_dark")
    }

    /** Where the editor is cut off it fades out: the outline of the field does not reach the keyboard. */
    @Test
    @Config(qualifiers = SMALL_PHONE_ON_ITS_SIDE)
    fun theEditor_fadesOut_whereItIsCutOff() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL))
        composeRule.applyInsets(keyboard = 200.dp)
        val image = composeRule.onNodeWithTag(ReceiptDetailTestTags.EDITOR).captureToImage()
        val pixels = image.toPixelMap()
        fun px(dp: Int) = with(composeRule.density) { dp.dp.roundToPx() }
        val end = image.height - px(200)
        val outline = pixels[px(17), end - px(24)]
        val atTheEnd = pixels[px(17), end - 2]
        val background = pixels[px(8), end - 2]
        assertNotEquals(outline, background)
        assertEquals(background.luminance(), atTheEnd.luminance(), 0.1f)
    }

    /** Above the keyboard of a phone on its side, the editor takes all the height for the error. */
    private fun errorAboveTheKeyboard(name: String) {
        detail(DetailSamples.unsure, editor = DetailSamples.invalidAmount, imageHeight = LONG_PAPER)
        composeRule.applyInsets(keyboard = 200.dp)
        capture(name)
    }

    @Test
    @Config(qualifiers = SMALL_PHONE_ON_ITS_SIDE)
    fun detail_edit_error_keyboard_landscape_light() = errorAboveTheKeyboard("detail_edit_error_keyboard_landscape_light")

    @Test
    @Config(qualifiers = SMALL_PHONE_ON_ITS_SIDE_DARK)
    fun detail_edit_error_keyboard_landscape_dark() = errorAboveTheKeyboard("detail_edit_error_keyboard_landscape_dark")

    /** The save error above the keyboard of a narrow phone. */
    private fun saveErrorAboveTheKeyboard(name: String) {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE).copy(showSaveError = true), imageHeight = LONG_PAPER)
        composeRule.applyInsets(keyboard = 300.dp)
        capture(name)
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun detail_edit_save_failed_keyboard_light() = saveErrorAboveTheKeyboard("detail_edit_save_failed_keyboard_light")

    @Test
    @Config(qualifiers = NARROW_PHONE_DARK)
    fun detail_edit_save_failed_keyboard_dark() = saveErrorAboveTheKeyboard("detail_edit_save_failed_keyboard_dark")

    @Test
    fun detail_edit_saving_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE).copy(isSaving = true))
        capture("detail_edit_saving_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_saving_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE).copy(isSaving = true))
        capture("detail_edit_saving_dark")
    }

    @Test
    fun detail_edit_save_failed_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE).copy(showSaveError = true))
        capture("detail_edit_save_failed_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_edit_save_failed_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE).copy(showSaveError = true))
        capture("detail_edit_save_failed_dark")
    }

    @Test
    fun detail_currency_menu_light() {
        currencyMenu()
        captureScreen("detail_currency_menu_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_currency_menu_dark() {
        currencyMenu()
        captureScreen("detail_currency_menu_dark")
    }

    @Test
    fun detail_currency_list_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL).copy(showCurrencyList = true))
        capture("detail_currency_list_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_currency_list_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL).copy(showCurrencyList = true))
        capture("detail_currency_list_dark")
    }

    @Test
    fun detail_discard_dialog_light() {
        detail(DetailSamples.scanTwoPages, editor = DetailSamples.editor(EditorTab.NOTE).copy(showDiscardQuestion = true))
        captureScreen("detail_discard_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_discard_dialog_dark() {
        detail(DetailSamples.scanTwoPages, editor = DetailSamples.editor(EditorTab.NOTE).copy(showDiscardQuestion = true))
        captureScreen("detail_discard_dialog_dark")
    }

    private fun currencyMenu() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL), imageHeight = LONG_PAPER)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.CURRENCY).performClick()
        composeRule.waitForIdle()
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

    // --- Share ---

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

    // --- Save to gallery ---

    /** "Saving…" with a spinner over the screen while the copies are written. The spinner turns forever, so the clock is paused. */
    private fun saving(name: String) {
        composeRule.mainClock.autoAdvance = false
        detail(DetailSamples.scanTwoPages, isSavingToGallery = true)
        composeRule.mainClock.advanceTimeBy(1_000)
        captureScreen(name)
    }

    @Test
    fun detail_saving_to_gallery_light() = saving("detail_saving_to_gallery_light")

    @Test
    @Config(qualifiers = "+night")
    fun detail_saving_to_gallery_dark() = saving("detail_saving_to_gallery_dark")

    @Test
    fun detail_save_question_dialog_light() {
        detail(DetailSamples.scanTwoPages, saveQuestion = SaveQuestion(2))
        captureScreen("detail_save_question_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_save_question_dialog_dark() {
        detail(DetailSamples.scanTwoPages, saveQuestion = SaveQuestion(2))
        captureScreen("detail_save_question_dialog_dark")
    }

    /** "Not enough space" / "Free 12 MB, then try again." */
    @Test
    fun detail_save_no_space_dialog_light() {
        detail(DetailSamples.scanTwoPages, saveNoSpace = SaveNoSpace(12_000_000))
        captureScreen("detail_save_no_space_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_save_no_space_dialog_dark() {
        detail(DetailSamples.scanTwoPages, saveNoSpace = SaveNoSpace(12_000_000))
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

    /** Nothing can be read again or updated for a receipt in the trash. */
    @Test
    fun detail_trashed_waiting_light() {
        detail(DetailSamples.trashedWaiting, trash = DetailSamples.inTrash)
        capture("detail_trashed_waiting_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_trashed_waiting_dark() {
        detail(DetailSamples.trashedWaiting, trash = DetailSamples.inTrash)
        capture("detail_trashed_waiting_dark")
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
        values: ShownValues = ShownValues("CITY HARDWARE", "$42.85", LocalDate.of(2026, 11, 28)),
        status: DetailStatus? = null,
        note: String? = null,
        pages: List<DetailPage>,
        storedPageCount: Int = pages.size,
    ): ReceiptDetail {
        ScreenshotSamples.requireDateBefore(capturedAt, values)
        return ReceiptDetail(
            id = id,
            uuid = "uuid-$id",
            source = source,
            capturedAtMillis = capturedAt,
            addedAtMillis = addedAt,
            timeLines = receiptTimeLines(source, capturedAt, addedAt),
            values = values,
            status = status,
            note = note,
            pages = pages,
            storedPageCount = storedPageCount,
        )
    }

    private fun files(count: Int) = (0 until count).map { DetailPage("$it", File("page-$it.jpg")) }

    /** A scan with two pages and a note longer than one line. */
    val scanTwoPages = receipt(id = 1, note = "Kettle. Return by 12 Dec if it leaks, with the box and the receipt", pages = files(2))

    /** An imported photo with its own capture time (two time lines) and a long note. */
    val importedWithLongNote = receipt(
        id = 2,
        source = ReceiptSource.IMPORT,
        capturedAt = millis("2026-11-21T22:02:00Z"),
        addedAt = millis("2026-11-22T18:15:00Z"),
        values = ShownValues("CITY HARDWARE", "$42.85", LocalDate.of(2026, 11, 21)),
        note = "Paint and brushes for the hallway. Two tins left over, return unopened within 28 days.\n" +
            "Colour code on the lid: 0502-Y. The shop also mixes the same colour again if the tins run out, as long " +
            "as the receipt is kept. Ask for the trade discount next time.",
        pages = files(1),
    )

    /** One page, no note: no pill, the link "Add note". */
    val singlePage = receipt(id = 3, pages = files(1))

    /** Three pages, the second cannot be shown. */
    val pageUnavailable = receipt(
        id = 4,
        capturedAt = millis("2026-11-26T20:05:00Z"),
        values = ShownValues("CITY HARDWARE", "$42.85", LocalDate.of(2026, 11, 26)),
        note = "Drill, 2-year warranty. Keep the box",
        pages = listOf(DetailPage("0", File("page-0.jpg")), DetailPage("1", null), DetailPage("2", File("page-2.jpg"))),
    )

    /** No stored pages: one placeholder page. */
    val noPages = receipt(id = 5, values = ShownValues(), status = DetailStatus(ReadStatus.UNREADABLE), pages = listOf(DetailPage("no-pages", null)), storedPageCount = 0)

    /** In the trash: two pages and a note. */
    val trashed = receipt(
        id = 6,
        capturedAt = millis("2026-11-02T16:44:00Z"),
        values = ShownValues("CITY HARDWARE", "$42.85", LocalDate.of(2026, 11, 2)),
        note = "Duplicate scan",
        pages = files(2),
    )

    /** In the trash, and no page of it could be read yet. */
    val trashedWaiting = receipt(
        id = 11,
        capturedAt = millis("2026-11-02T16:44:00Z"),
        values = ShownValues(),
        status = DetailStatus(ReadStatus.WAITING, ReadingState.PLAY_SERVICES_OUTDATED),
        pages = files(1),
    )

    /** Moved to the trash on 10 Nov 2026 at 21:30 (Los Angeles time), 12 days left. */
    val inTrash = TrashedReceiptInfo(movedAtMillis = millis("2026-11-11T05:30:00Z"), daysLeft = 12)

    /** A long receipt with a total that may be wrong, and no note. */
    val unsure = receipt(
        id = 7,
        values = ShownValues("BIGMART", "$171.02", LocalDate.of(2026, 10, 9), isTotalUnsure = true),
        pages = files(1),
    )

    /** Only the date may be wrong. */
    val unsureDate = receipt(
        id = 8,
        values = ShownValues("PIER CAFE", "$8.20", LocalDate.of(2026, 10, 11), isDateUnsure = true),
        note = "Breakfast",
        pages = files(1),
    )

    /** A receipt nothing is known of, with [status]. */
    fun unread(status: DetailStatus) = receipt(id = 9, values = ShownValues(), status = status, note = "Hallway paint, keep for warranty", pages = files(1))

    /** Two pages, the second could not be read. */
    val pageFailed = receipt(
        id = 10,
        values = ShownValues("CITY HARDWARE", "$42.85", LocalDate.of(2026, 11, 28), isTotalUnsure = true),
        status = DetailStatus(ReadStatus.UNREADABLE, failedPages = listOf(2), canReadAgain = true),
        note = "Hallway paint, keep for warranty",
        pages = files(2),
    )

    /** The editor on [unsure], open on [tab]. */
    fun editor(tab: EditorTab) = EditorUi(
        editor = ReceiptEditor.of(
            values = ReceiptValues(
                extractedMerchant = "BIGMART",
                extractedDate = "2026-10-09",
                extractedTotal = "171.02",
                extractedSign = "$",
                extractedTotalUnsure = true,
            ),
            note = "Party supplies. Return the unopened packs by the end of the month",
            suggestions = Suggestions(
                merchants = listOf(Suggestion("BIGMART", PaperPosition(0, 0.05f)), Suggestion("Everything for the home and the garden", PaperPosition(0, 0.08f))),
                totals = listOf("171.02", "182.64", "11.62").map { Suggestion(it, PaperPosition(0, 0.75f)) },
                dates = listOf("2026-10-09", "2026-09-10").map { Suggestion(it, PaperPosition(0, 0.6f)) },
            ),
            tab = tab,
        ),
        addedOn = LocalDate.of(2026, 10, 10),
        today = LocalDate.of(2026, 11, 29),
    )

    /** [ui] with another total tapped and the note and merchant typed over. */
    fun changed(ui: EditorUi): EditorUi {
        val typed = ui.editor.copy(tab = EditorTab.NOTE).typed("Party supplies")
            .copy(tab = EditorTab.MERCHANT).typed("Bigmart, Station Yard")
        return ui.copy(editor = typed.copy(tab = EditorTab.TOTAL).suggestionTapped("182.64"))
    }

    val invalidAmount = editor(EditorTab.TOTAL).let { it.copy(editor = it.editor.typed("171.0.2").copy(isAmountInvalid = true)) }

    /** A note long enough to fill the expanded strip at 200 % font. */
    val longNote = "Team lunch after the quarterly planning meeting. Paid with the shared card; the receipt is needed " +
        "for the expense report at the end of the month, together with the parking ticket and the taxi receipt from " +
        "the same day. Ask the office manager whether the tip counts as well."
}
