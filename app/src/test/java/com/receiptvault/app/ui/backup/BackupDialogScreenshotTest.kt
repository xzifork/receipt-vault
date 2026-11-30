package com.receiptvault.app.ui.backup

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.receiptvault.app.data.archive.RestoreRefusal
import com.receiptvault.app.data.archive.RestoreSummary
import com.receiptvault.app.testutil.fakeReceiptBitmap
import com.receiptvault.app.ui.home.HomeScreen
import com.receiptvault.app.ui.home.receiptListItems
import com.receiptvault.app.ui.home.ReceiptRow
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.io.File
import java.time.ZoneId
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
 * Roborazzi screenshots of every backup dialog over the receipt list, in light and dark mode
 * (docs/plans/step-4-zip-export-restore.md, section 11). Output goes to app/build/outputs/roborazzi/.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7)
class BackupDialogScreenshotTest {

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

    private val receipts = listOf(
        ReceiptRow(3, "uuid-3", Instant.parse("2026-11-27T22:41:00Z").toEpochMilli(), 1, File("a.jpg"), "Hardware store"),
        ReceiptRow(2, "uuid-2", Instant.parse("2026-11-26T17:05:00Z").toEpochMilli(), 3, File("b.jpg")),
        ReceiptRow(1, "uuid-1", Instant.parse("2026-11-19T03:12:00Z").toEpochMilli(), 2, File("c.jpg")),
    )

    @OptIn(ExperimentalCoilApi::class, ExperimentalRoborazziApi::class)
    private fun capture(name: String, state: BackupDialogState) {
        val receiptImage = fakeReceiptBitmap().asImage()
        composeRule.setContent {
            CompositionLocalProvider(
                LocalInspectionMode provides true,
                LocalAsyncImagePreviewHandler provides AsyncImagePreviewHandler { receiptImage },
            ) {
                ReceiptVaultTheme {
                    HomeScreen(
                        items = receiptListItems(receipts, ZoneId.systemDefault()),
                        isSaving = false,
                        showScanHint = false,
                        onScanClick = {},
                        onImportClick = {},
                        onScanHintConfirm = {},
                        onScanHintDismiss = {},
                    )
                    BackupDialog(state = state, onCancel = {}, onRestore = {}, onDismissQuestion = {}, onOk = {})
                }
            }
        }
        composeRule.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
    }

    // Sizes as the phone's formatter gives them in the app: with a no-break space.
    private val exportProgress = BackupDialogState.Progress(
        restore = false,
        phase = BackupPhase.WRITING,
        fraction = 0.45f,
        sizeDone = "120\u00A0MB",
        sizeTotal = "1.2\u00A0GB",
    )
    private val exportDone = BackupDialogState.ExportSaved(120, 3, 300, "1.2\u00A0GB", unreadablePages = 1, skippedReceipts = 1)
    private val exportFailed = BackupDialogState.ExportNotSaved(
        cancelled = false,
        code = "export-verify",
        fileDeleted = false,
        fileName = "receipt-vault-backup-2026-12-02-1403.zip",
    )
    private val restoreReading = BackupDialogState.Progress(restore = true, phase = BackupPhase.READING_BACKUP, fraction = null)
    private val restoreConfirm = BackupDialogState.RestoreQuestion("Dec 2, 2026, 2:03 PM", 120, 3, 4, "12\u00A0MB", "3.4\u00A0GB")
    private val restoreProgress = BackupDialogState.Progress(restore = true, phase = BackupPhase.ADDING, fraction = 0.6f, done = 72, total = 120)
    private val restoreDone = BackupDialogState.RestoreDone(
        RestoreSummary(
            RestoreSummary.Outcome.FINISHED,
            added = 3,
            addedToTrash = 1,
            present = 117,
            repairedPages = 2,
            differing = 4,
            expired = 1,
            failed = 2,
            planned = 3,
        ),
    )
    private val errorNewer = BackupDialogState.RestoreError(RestoreRefusal.NEWER, null)
    private val errorNoSpace = BackupDialogState.RestoreError(RestoreRefusal.NO_SPACE, "250\u00A0MB")

    @Test fun backup_export_progress_light() = capture("backup_export_progress_light", exportProgress)

    @Test @Config(qualifiers = "+night")
    fun backup_export_progress_dark() = capture("backup_export_progress_dark", exportProgress)

    @Test fun backup_export_done_light() = capture("backup_export_done_light", exportDone)

    @Test @Config(qualifiers = "+night")
    fun backup_export_done_dark() = capture("backup_export_done_dark", exportDone)

    @Test fun backup_export_failed_light() = capture("backup_export_failed_light", exportFailed)

    @Test @Config(qualifiers = "+night")
    fun backup_export_failed_dark() = capture("backup_export_failed_dark", exportFailed)

    @Test fun backup_restore_reading_light() = capture("backup_restore_reading_light", restoreReading)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_reading_dark() = capture("backup_restore_reading_dark", restoreReading)

    @Test fun backup_restore_confirm_light() = capture("backup_restore_confirm_light", restoreConfirm)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_confirm_dark() = capture("backup_restore_confirm_dark", restoreConfirm)

    @Test fun backup_restore_progress_light() = capture("backup_restore_progress_light", restoreProgress)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_progress_dark() = capture("backup_restore_progress_dark", restoreProgress)

    @Test fun backup_restore_done_light() = capture("backup_restore_done_light", restoreDone)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_done_dark() = capture("backup_restore_done_dark", restoreDone)

    @Test fun backup_restore_error_newer_light() = capture("backup_restore_error_newer_light", errorNewer)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_error_newer_dark() = capture("backup_restore_error_newer_dark", errorNewer)

    @Test fun backup_restore_error_no_space_light() = capture("backup_restore_error_no_space_light", errorNoSpace)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_error_no_space_dark() = capture("backup_restore_error_no_space_dark", errorNoSpace)
}
