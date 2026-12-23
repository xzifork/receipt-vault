package com.receiptvault.app.ui

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import com.receiptvault.app.data.DatabaseBackupFailure
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.testutil.ScreenshotSamples
import com.receiptvault.app.testutil.captureNotBlank
import com.receiptvault.app.testutil.fakeReceiptBitmap
import com.receiptvault.app.ui.backup.BackupDialogState
import com.receiptvault.app.ui.backup.BackupSamples
import com.receiptvault.app.ui.backup.BackupSurface
import com.receiptvault.app.ui.detail.DetailSamples
import com.receiptvault.app.ui.detail.DetailStatus
import com.receiptvault.app.ui.detail.EditorActions
import com.receiptvault.app.ui.detail.EditorTab
import com.receiptvault.app.ui.detail.EditorUi
import com.receiptvault.app.ui.detail.ReceiptDetail
import com.receiptvault.app.ui.detail.ReceiptDetailScreen
import com.receiptvault.app.ui.detail.SaveQuestion
import com.receiptvault.app.ui.error.DatabaseErrorScreen
import com.receiptvault.app.ui.home.HomeMessage
import com.receiptvault.app.ui.home.HomeScreen
import com.receiptvault.app.ui.home.HomeScreenScreenshotTest
import com.receiptvault.app.ui.home.ReceiptRow
import com.receiptvault.app.ui.home.receiptListItems
import com.receiptvault.app.ui.home.showHomeMessage
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import com.receiptvault.app.ui.trash.TrashScreen
import java.time.ZoneId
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
 * The 200 % font set, in light mode (the list also in dark). Every screen follows the "when it does not fit" rules, not
 * a fixed font scale: on this 411 dp phone some things still fit side by side at font scale 2, and that is correct. The
 * font scale is set through the configuration (`@Config(fontScale = 2f)`), not inside the composition, so dialogs and
 * sheets, which are separate windows, are scaled too.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7, fontScale = 2f)
class FontScaleScreenshotTest {

    private companion object {
        /**
         * A narrow phone (the same 320 dp width as the narrow tests in HomeScreenTest and ReceiptDetailScreenTest), at a
         * high density so the images stay sharp. At font scale 2 the "when it does not fit" fallbacks show here.
         */
        const val NARROW_PHONE = "en-rUS-w320dp-h640dp-xxhdpi"
        const val NARROW_PHONE_DARK = "en-rUS-w320dp-h640dp-night-xxhdpi"

        /** Narrower still: a small phone with Android's largest display size. */
        const val TINY_PHONE = "en-rUS-w260dp-h560dp-xxhdpi"
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var defaultTimeZone: TimeZone
    private lateinit var defaultLocale: Locale

    @Before
    fun setUp() {
        defaultTimeZone = TimeZone.getDefault()
        defaultLocale = Locale.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(HomeScreenScreenshotTest.SAMPLE_ZONE))
        Locale.setDefault(Locale.US)
        composeRule.activity.enableEdgeToEdge()
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(defaultTimeZone)
        Locale.setDefault(defaultLocale)
    }

    private fun capture(name: String) = captureNotBlank(name) { composeRule.onRoot().captureRoboImage(it) }

    /** Captures every window, so dialogs and sheets are included. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureScreen(name: String) = captureNotBlank(name) { captureScreenRoboImage(it) }

    @OptIn(ExperimentalCoilApi::class)
    private fun setScreen(content: @Composable () -> Unit) {
        val receiptImage = fakeReceiptBitmap().asImage()
        // The ring of "Reading…" turns forever, and only while the clock is paused.
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(
                LocalInspectionMode provides true,
                LocalAsyncImagePreviewHandler provides AsyncImagePreviewHandler { receiptImage },
            ) {
                ReceiptVaultTheme(content = content)
            }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
    }

    private fun home(receipts: List<ReceiptRow>, importChoiceCount: Int? = null, menuOpen: Boolean = false) =
        setScreen {
            HomeScreen(
                items = receiptListItems(receipts, ScreenshotSamples.lastAdded, ZoneId.of(HomeScreenScreenshotTest.SAMPLE_ZONE)),
                isSaving = false,
                showScanHint = false,
                onScanClick = {},
                onImportClick = {},
                onScanHintConfirm = {},
                onScanHintDismiss = {},
                importChoiceCount = importChoiceCount,
                initialMenuOpen = menuOpen,
            )
        }

    /**
     * Rows grow in height (the thumbnail keeps its width, the note keeps two lines, the stub widens). The app-bar title
     * and the capture bar follow the "when it does not fit" rules: on this 411 dp phone both may still fit.
     */
    @Test
    fun font200_home_list() {
        home(ScreenshotSamples.homeRows)
        capture("font200_home_list")
    }

    @Test
    @Config(qualifiers = "+night")
    fun font200_home_list_dark() {
        home(ScreenshotSamples.homeRows)
        capture("font200_home_list_dark")
    }

    /** On a narrow phone the capture bar stacks (Import above, Scan at the bottom) and the title is left out. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_home_list() {
        home(ScreenshotSamples.homeRows)
        capture("font200_narrow_home_list")
    }

    /** "Couldn't save the receipt." stays until its ✕ is tapped; the ✕ keeps its 48 dp beside the wrapped text. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_home_save_failed() {
        val snackbarHostState = SnackbarHostState()
        val resources = composeRule.activity.resources
        // The message has no time limit, so the clock is paused instead of waiting for it to go.
        composeRule.mainClock.autoAdvance = false
        setScreen {
            HomeScreen(
                items = receiptListItems(
                    ScreenshotSamples.homeRows,
                    ScreenshotSamples.lastAdded,
                    ZoneId.of(HomeScreenScreenshotTest.SAMPLE_ZONE),
                ),
                isSaving = false,
                showScanHint = false,
                onScanClick = {},
                onImportClick = {},
                onScanHintConfirm = {},
                onScanHintDismiss = {},
                snackbarHostState = snackbarHostState,
            )
            LaunchedEffect(Unit) { snackbarHostState.showHomeMessage(HomeMessage.SaveFailed, resources) }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        capture("font200_narrow_home_save_failed")
    }

    /** Every "?" beside a day, and a missing total, at 200 %. */
    @Test
    fun font200_home_marks() {
        home(ScreenshotSamples.markedRowsOfOctober())
        capture("font200_home_marks")
    }

    @Test
    @Config(qualifiers = "+night")
    fun font200_home_marks_dark() {
        home(ScreenshotSamples.markedRowsOfOctober())
        capture("font200_home_marks_dark")
    }

    @Test
    fun font200_home_empty() {
        home(emptyList())
        capture("font200_home_empty")
    }

    @Test
    fun font200_home_import_choice() {
        home(ScreenshotSamples.homeRows, importChoiceCount = 5)
        captureScreen("font200_home_import_choice")
    }

    @Test
    fun font200_home_menu() {
        home(ScreenshotSamples.homeRows, menuOpen = true)
        captureScreen("font200_home_menu")
    }

    /** "Empty trash" keeps its label; the title "Trash" is left out only if it does not fit. */
    @Test
    fun font200_trash_list() {
        trash()
        capture("font200_trash_list")
    }

    private fun trash() = setScreen {
        TrashScreen(
            rows = ScreenshotSamples.trashRows,
            restoringIds = emptySet(),
            isEmptying = false,
            showEmptyTrashDialog = false,
            onBack = {},
            onRowClick = {},
            onRestore = {},
            onEmptyTrashClick = {},
            onEmptyTrashConfirm = {},
            onEmptyTrashDismiss = {},
        )
    }

    /** On a narrow phone the title "Trash" does not fit beside "Empty trash": it is left out, the label is kept. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_trash_list() {
        trash()
        capture("font200_narrow_trash_list")
    }

    private fun detail(
        receipt: ReceiptDetail,
        expanded: Boolean = false,
        showMoveToTrashDialog: Boolean = false,
        editor: EditorUi? = null,
        saveQuestion: SaveQuestion? = null,
        isSavingToGallery: Boolean = false,
    ) = setScreen {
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
            saveQuestion = saveQuestion,
            isSavingToGallery = isSavingToGallery,
        )
    }

    /** Collapsed: the values, one note line, Edit and Share; "Move to trash" keeps its label. */
    @Test
    fun font200_detail_collapsed() {
        detail(DetailSamples.scanTwoPages)
        capture("font200_detail_collapsed")
    }

    /** Expanded with a long note: the strip takes at most 60 % of the screen and its text scrolls; Edit stays. */
    @Test
    fun font200_detail_expanded() {
        detail(DetailSamples.importedWithLongNote.copy(note = DetailSamples.longNote), expanded = true)
        capture("font200_detail_expanded")
    }

    /**
     * Where Edit, "To gallery" and Share do not fit on one row at font scale 2, they stack in the row's order,
     * all at the start.
     */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_detail_collapsed() {
        detail(DetailSamples.scanTwoPages)
        capture("font200_narrow_detail_collapsed")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_detail_expanded() {
        detail(DetailSamples.importedWithLongNote.copy(note = DetailSamples.longNote), expanded = true)
        capture("font200_narrow_detail_expanded")
    }

    /** Narrower still (260 dp, a small phone with Android's largest display size): the same stack, nothing clipped. */
    @Test
    @Config(qualifiers = TINY_PHONE)
    fun font200_tiny_detail_collapsed() {
        detail(DetailSamples.scanTwoPages)
        capture("font200_tiny_detail_collapsed")
    }

    /** The date's link wraps below it, as the total goes below the merchant where they do not fit side by side. */
    @Test
    fun font200_detail_check_total() {
        detail(DetailSamples.unsure)
        capture("font200_detail_check_total")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_detail_page_failed() {
        detail(DetailSamples.pageFailed)
        capture("font200_narrow_detail_page_failed")
    }

    @Test
    fun font200_detail_needs_play_services() {
        detail(DetailSamples.unread(DetailStatus(ReadStatus.NEEDS_PLAY_SERVICES, ReadingState.PLAY_SERVICES_MISSING)))
        capture("font200_detail_needs_play_services")
    }

    @Test
    fun font200_edit_total() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL))
        capture("font200_edit_total")
    }

    @Test
    fun font200_edit_date() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.DATE))
        capture("font200_edit_date")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_edit_total() {
        detail(DetailSamples.unsure, editor = DetailSamples.invalidAmount)
        capture("font200_narrow_edit_total")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_edit_note() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.NOTE).copy(showSaveError = true))
        capture("font200_narrow_edit_note")
    }

    @Test
    fun font200_edit_changed_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)))
        capture("font200_edit_changed_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun font200_edit_changed_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)))
        capture("font200_edit_changed_dark")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_edit_changed_light() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)))
        capture("font200_narrow_edit_changed_light")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE_DARK)
    fun font200_narrow_edit_changed_dark() {
        detail(DetailSamples.unsure, editor = DetailSamples.changed(DetailSamples.editor(EditorTab.TOTAL)))
        capture("font200_narrow_edit_changed_dark")
    }

    @Test
    fun font200_currency_list() {
        detail(DetailSamples.unsure, editor = DetailSamples.editor(EditorTab.TOTAL).copy(showCurrencyList = true))
        capture("font200_currency_list")
    }

    /** "Save 2 pages to gallery?" at 200 % on a narrow phone: the title wraps; the buttons stay reachable. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_save_question_dialog() {
        detail(DetailSamples.scanTwoPages, saveQuestion = SaveQuestion(2))
        captureScreen("font200_narrow_save_question_dialog")
    }

    /** "Saving…" with its spinner at 200 % on a narrow phone. The spinner turns forever, so the clock is paused. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_saving_dialog() {
        composeRule.mainClock.autoAdvance = false
        detail(DetailSamples.scanTwoPages, isSavingToGallery = true)
        composeRule.mainClock.advanceTimeBy(1_000)
        captureScreen("font200_narrow_saving_dialog")
    }

    /**
     * What the dialog's fit rule produces on this 411 dp phone ("Cancel" and "Move to trash" may still fit side by
     * side); the stacked case is proved on a narrow phone in ReceiptDetailScreenTest.
     */
    @Test
    fun font200_move_to_trash_dialog() {
        detail(DetailSamples.scanTwoPages, showMoveToTrashDialog = true)
        captureScreen("font200_move_to_trash_dialog")
    }

    /** On a narrow phone the buttons do not fit side by side: "Move to trash" on top, "Cancel" below it. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_move_to_trash_dialog() {
        detail(DetailSamples.scanTwoPages, showMoveToTrashDialog = true)
        captureScreen("font200_narrow_move_to_trash_dialog")
    }

    private fun backupSurface(state: BackupDialogState) =
        setScreen { BackupSurface(state = state, onCancel = {}, onDone = {}) }

    /** The import's stages and amount wrap, never cut; Cancel stays at the bottom. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_restore_progress() {
        backupSurface(BackupSamples.restoreProgress)
        capture("font200_narrow_restore_progress")
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_export_failed() {
        backupSurface(BackupSamples.exportFailed)
        capture("font200_narrow_export_failed")
    }

    @Test
    fun font200_export_done() {
        backupSurface(BackupSamples.exportDone)
        capture("font200_export_done")
    }

    @Test
    fun font200_restore_done() {
        backupSurface(BackupSamples.restoreDone)
        capture("font200_restore_done")
    }

    /** Every state of export and import at 200 %, so their corresponding states can be compared side by side. */
    @Test
    fun font200_export_reading() {
        backupSurface(BackupSamples.exportReading)
        capture("font200_export_reading")
    }

    @Test
    fun font200_export_progress() {
        backupSurface(BackupSamples.exportProgress)
        capture("font200_export_progress")
    }

    @Test
    fun font200_export_cancelled() {
        backupSurface(BackupSamples.exportCancelled)
        capture("font200_export_cancelled")
    }

    @Test
    fun font200_export_failed() {
        backupSurface(BackupSamples.exportFailed)
        capture("font200_export_failed")
    }

    @Test
    fun font200_restore_reading() {
        backupSurface(BackupSamples.restoreReading)
        captureScreen("font200_restore_reading")
    }

    @Test
    fun font200_restore_preview() {
        backupSurface(BackupSamples.restorePreview)
        capture("font200_restore_preview")
    }

    @Test
    fun font200_restore_preview_nothing() {
        backupSurface(BackupSamples.restorePreviewNothing)
        capture("font200_restore_preview_nothing")
    }

    @Test
    fun font200_restore_checking() {
        backupSurface(BackupSamples.restoreChecking)
        capture("font200_restore_checking")
    }

    @Test
    fun font200_restore_progress() {
        backupSurface(BackupSamples.restoreProgress)
        capture("font200_restore_progress")
    }

    @Test
    fun font200_restore_cancelled() {
        backupSurface(BackupSamples.restoreCancelled)
        capture("font200_restore_cancelled")
    }

    @Test
    fun font200_restore_error_newer() {
        backupSurface(BackupSamples.errorNewer)
        capture("font200_restore_error_newer")
    }

    @Test
    fun font200_restore_error_no_space() {
        backupSurface(BackupSamples.errorNoSpace)
        capture("font200_restore_error_no_space")
    }

    /** On a narrow phone at 200 % the preview's Cancel and Import still fit side by side, neither cut. */
    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun font200_narrow_restore_preview() {
        backupSurface(BackupSamples.restorePreview)
        capture("font200_narrow_restore_preview")
    }

    /** The content scrolls and "Close app" stays at the bottom. */
    @Test
    fun font200_database_backup_failed() {
        composeRule.setContent {
            ReceiptVaultTheme {
                DatabaseErrorScreen(failure = DatabaseBackupFailure(DatabaseBackupFailure.Reason.COPY_IO), onClose = {})
            }
        }
        composeRule.waitForIdle()
        capture("font200_database_backup_failed")
    }
}
