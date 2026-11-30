package com.receiptvault.app.ui

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import com.receiptvault.app.testutil.ScreenshotSamples
import com.receiptvault.app.testutil.fakeReceiptBitmap
import com.receiptvault.app.ui.backup.BackupDialogState
import com.receiptvault.app.ui.backup.BackupSamples
import com.receiptvault.app.ui.backup.BackupSurface
import com.receiptvault.app.ui.detail.DetailSamples
import com.receiptvault.app.ui.detail.ReceiptDetail
import com.receiptvault.app.ui.detail.ReceiptDetailScreen
import com.receiptvault.app.ui.home.HomeScreen
import com.receiptvault.app.ui.home.HomeScreenScreenshotTest
import com.receiptvault.app.ui.home.ReceiptRow
import com.receiptvault.app.ui.home.receiptListItems
import com.receiptvault.app.ui.trash.TrashScreen
import java.time.ZoneId
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import com.receiptvault.app.data.DatabaseBackupFailure
import com.receiptvault.app.ui.error.DatabaseBackupFailedScreen
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The 200 % font set (docs/plans/step-4b-ui-polish.md, section 6.1), in light mode (the list also in dark). Every
 * screen follows the "when it does not fit" rules (sections 2.5 and 2.8), not a fixed font scale: on this 411 dp phone
 * some things still fit side by side at font scale 2, and that is correct. The font scale is set through the
 * configuration (`@Config(fontScale = 2f)`), not inside the composition, so dialogs and sheets, which are separate
 * windows, are scaled too.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7, fontScale = 2f)
class FontScaleScreenshotTest {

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

    private fun capture(name: String) = composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    /** Captures every window, so dialogs and sheets are included. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureScreen(name: String) = captureScreenRoboImage("build/outputs/roborazzi/$name.png")

    @OptIn(ExperimentalCoilApi::class)
    private fun setScreen(content: @Composable () -> Unit) {
        val receiptImage = fakeReceiptBitmap().asImage()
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

    private fun home(receipts: List<ReceiptRow>, importChoiceCount: Int? = null, backupPanelOpen: Boolean = false) =
        setScreen {
            HomeScreen(
                items = receiptListItems(receipts, ZoneId.of(HomeScreenScreenshotTest.SAMPLE_ZONE)),
                isSaving = false,
                showScanHint = false,
                onScanClick = {},
                onImportClick = {},
                onScanHintConfirm = {},
                onScanHintDismiss = {},
                importChoiceCount = importChoiceCount,
                initialBackupPanelOpen = backupPanelOpen,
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
    fun font200_backup_panel() {
        home(ScreenshotSamples.homeRows, backupPanelOpen = true)
        captureScreen("font200_backup_panel")
    }

    /** "Empty trash" keeps its label; the title "Trash" is left out only if it does not fit. */
    @Test
    fun font200_trash_list() {
        setScreen {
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
        capture("font200_trash_list")
    }

    private fun detail(
        receipt: ReceiptDetail,
        expanded: Boolean = false,
        showMoveToTrashDialog: Boolean = false,
    ) = setScreen {
        ReceiptDetailScreen(
            receipt = receipt,
            isWriting = false,
            showMoveToTrashDialog = showMoveToTrashDialog,
            noteEditor = null,
            onBack = {},
            onMoveToTrashClick = {},
            onMoveToTrashConfirm = {},
            onMoveToTrashDismiss = {},
            onEditNoteClick = {},
            onNoteTextChange = {},
            onNoteSave = {},
            onNoteCancel = {},
            infoExpanded = expanded,
        )
    }

    /** Collapsed: one time line, one note line and "Edit note"; "Move to trash" keeps its label. */
    @Test
    fun font200_detail_collapsed() {
        detail(DetailSamples.scanTwoPages)
        capture("font200_detail_collapsed")
    }

    /** Expanded with a long note: the strip takes at most 60 % of the screen and its text scrolls; "Edit note" stays. */
    @Test
    fun font200_detail_expanded() {
        detail(DetailSamples.importedWithLongNote.copy(note = DetailSamples.longNote), expanded = true)
        capture("font200_detail_expanded")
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

    private fun backupSurface(state: BackupDialogState) =
        setScreen { BackupSurface(state = state, onCancel = {}, onRestore = {}, onDismissQuestion = {}, onDone = {}) }

    /** Numbers that do not fit beside their labels wrap below them, never cut; Cancel and Restore stay at the bottom. */
    @Test
    fun font200_restore_question() {
        backupSurface(BackupSamples.restoreQuestion)
        capture("font200_restore_question")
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

    /** The content scrolls and "Close app" stays at the bottom. */
    @Test
    fun font200_database_backup_failed() {
        composeRule.setContent {
            ReceiptVaultTheme {
                DatabaseBackupFailedScreen(DatabaseBackupFailure(DatabaseBackupFailure.Reason.COPY_IO), onClose = {})
            }
        }
        composeRule.waitForIdle()
        capture("font200_database_backup_failed")
    }
}
