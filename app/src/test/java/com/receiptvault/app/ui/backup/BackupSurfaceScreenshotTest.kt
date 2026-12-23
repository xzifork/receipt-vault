package com.receiptvault.app.ui.backup

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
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
import com.receiptvault.app.testutil.ScreenshotSamples
import com.receiptvault.app.testutil.captureNotBlank
import com.receiptvault.app.testutil.fakeReceiptBitmap
import com.receiptvault.app.ui.home.HomeScreen
import com.receiptvault.app.ui.home.HomeScreenScreenshotTest
import com.receiptvault.app.ui.home.receiptListItems
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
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
 * Roborazzi screenshots of every state of the export's and import's job surface (with the import's preview), drawn over
 * the list as AppContent draws it, and the two blocking-problem dialogs over the list, in light and dark mode. Output
 * goes to app/build/outputs/roborazzi/.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7)
class BackupSurfaceScreenshotTest {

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

    @OptIn(ExperimentalCoilApi::class)
    private fun overList(overlay: @Composable () -> Unit) {
        val receiptImage = fakeReceiptBitmap().asImage()
        // An indeterminate segment moves: the clock is paused and advanced, so every image is the same.
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            CompositionLocalProvider(
                LocalInspectionMode provides true,
                LocalAsyncImagePreviewHandler provides AsyncImagePreviewHandler { receiptImage },
            ) {
                ReceiptVaultTheme {
                    Box {
                        HomeScreen(
                            items = receiptListItems(ScreenshotSamples.homeRows, ScreenshotSamples.lastAdded, ZoneId.of(HomeScreenScreenshotTest.SAMPLE_ZONE)),
                            isSaving = false,
                            showScanHint = false,
                            onScanClick = {},
                            onImportClick = {},
                            onScanHintConfirm = {},
                            onScanHintDismiss = {},
                        )
                        overlay()
                    }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(700)
        composeRule.waitForIdle()
    }

    private fun capture(name: String, state: BackupDialogState) {
        overList { BackupSurface(state = state, onCancel = {}, onDone = {}) }
        captureNotBlank(name) { composeRule.onRoot().captureRoboImage(it) }
    }

    /** The blocking-problem dialogs are their own windows: every window is captured. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureDialog(name: String, problem: BackupBlockingProblem) {
        overList { BackupBlockingDialog(problem, onOk = {}) }
        captureNotBlank(name) { captureScreenRoboImage(it) }
    }

    @Test fun backup_export_reading_light() = capture("backup_export_reading_light", BackupSamples.exportReading)

    @Test @Config(qualifiers = "+night")
    fun backup_export_reading_dark() = capture("backup_export_reading_dark", BackupSamples.exportReading)

    @Test fun backup_export_progress_light() = capture("backup_export_progress_light", BackupSamples.exportProgress)

    @Test @Config(qualifiers = "+night")
    fun backup_export_progress_dark() = capture("backup_export_progress_dark", BackupSamples.exportProgress)

    @Test fun backup_export_cancelling_light() = capture("backup_export_cancelling_light", BackupSamples.exportCancelling)

    @Test @Config(qualifiers = "+night")
    fun backup_export_cancelling_dark() = capture("backup_export_cancelling_dark", BackupSamples.exportCancelling)

    @Test fun backup_export_done_light() = capture("backup_export_done_light", BackupSamples.exportDone)

    @Test @Config(qualifiers = "+night")
    fun backup_export_done_dark() = capture("backup_export_done_dark", BackupSamples.exportDone)

    @Test fun backup_export_failed_light() = capture("backup_export_failed_light", BackupSamples.exportFailed)

    @Test @Config(qualifiers = "+night")
    fun backup_export_failed_dark() = capture("backup_export_failed_dark", BackupSamples.exportFailed)

    @Test fun backup_export_failed_recognition_stuck_light() =
        capture("backup_export_failed_recognition_stuck_light", BackupSamples.exportRecognitionStuck)

    @Test @Config(qualifiers = "+night")
    fun backup_export_failed_recognition_stuck_dark() =
        capture("backup_export_failed_recognition_stuck_dark", BackupSamples.exportRecognitionStuck)

    @Test fun backup_save_picker_unavailable_light() =
        captureDialog("backup_save_picker_unavailable_light", BackupBlockingProblem.SAVE_PICKER_UNAVAILABLE)

    @Test @Config(qualifiers = "+night")
    fun backup_save_picker_unavailable_dark() =
        captureDialog("backup_save_picker_unavailable_dark", BackupBlockingProblem.SAVE_PICKER_UNAVAILABLE)

    @Test fun backup_open_picker_unavailable_light() =
        captureDialog("backup_open_picker_unavailable_light", BackupBlockingProblem.OPEN_PICKER_UNAVAILABLE)

    @Test @Config(qualifiers = "+night")
    fun backup_open_picker_unavailable_dark() =
        captureDialog("backup_open_picker_unavailable_dark", BackupBlockingProblem.OPEN_PICKER_UNAVAILABLE)

    @Test fun backup_restore_starting_light() = capture("backup_restore_starting_light", BackupSamples.restoreStarting)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_starting_dark() = capture("backup_restore_starting_dark", BackupSamples.restoreStarting)

    @Test fun backup_restore_checking_light() = capture("backup_restore_checking_light", BackupSamples.restoreChecking)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_checking_dark() = capture("backup_restore_checking_dark", BackupSamples.restoreChecking)

    @Test fun backup_restore_progress_light() = capture("backup_restore_progress_light", BackupSamples.restoreProgress)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_progress_dark() = capture("backup_restore_progress_dark", BackupSamples.restoreProgress)

    @Test fun backup_restore_done_light() = capture("backup_restore_done_light", BackupSamples.restoreDone)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_done_dark() = capture("backup_restore_done_dark", BackupSamples.restoreDone)

    @Test fun backup_restore_done_nothing_light() =
        capture("backup_restore_done_nothing_light", BackupSamples.restoreDoneNothing)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_done_nothing_dark() = capture("backup_restore_done_nothing_dark", BackupSamples.restoreDoneNothing)

    @Test fun backup_restore_error_newer_light() = capture("backup_restore_error_newer_light", BackupSamples.errorNewer)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_error_newer_dark() = capture("backup_restore_error_newer_dark", BackupSamples.errorNewer)

    @Test fun backup_restore_error_no_space_light() = capture("backup_restore_error_no_space_light", BackupSamples.errorNoSpace)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_error_no_space_dark() = capture("backup_restore_error_no_space_dark", BackupSamples.errorNoSpace)

    @Test fun backup_restore_error_recognition_stuck_light() =
        capture("backup_restore_error_recognition_stuck_light", BackupSamples.errorRecognitionStuck)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_error_recognition_stuck_dark() =
        capture("backup_restore_error_recognition_stuck_dark", BackupSamples.errorRecognitionStuck)

    @Test fun backup_export_cancelled_light() = capture("backup_export_cancelled_light", BackupSamples.exportCancelled)

    @Test @Config(qualifiers = "+night")
    fun backup_export_cancelled_dark() = capture("backup_export_cancelled_dark", BackupSamples.exportCancelled)

    /** "Reading the file…" is a dialog: every window is captured. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureReading(name: String) {
        overList { BackupSurface(state = BackupSamples.restoreReading, onCancel = {}, onDone = {}) }
        captureNotBlank(name) { captureScreenRoboImage(it) }
    }

    @Test fun backup_restore_reading_light() = captureReading("backup_restore_reading_light")

    @Test @Config(qualifiers = "+night")
    fun backup_restore_reading_dark() = captureReading("backup_restore_reading_dark")

    @Test fun backup_restore_preview_light() = capture("backup_restore_preview_light", BackupSamples.restorePreview)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_preview_dark() = capture("backup_restore_preview_dark", BackupSamples.restorePreview)

    @Test fun backup_restore_preview_nothing_light() = capture("backup_restore_preview_nothing_light", BackupSamples.restorePreviewNothing)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_preview_nothing_dark() = capture("backup_restore_preview_nothing_dark", BackupSamples.restorePreviewNothing)

    @Test fun backup_restore_cancelled_light() = capture("backup_restore_cancelled_light", BackupSamples.restoreCancelled)

    @Test @Config(qualifiers = "+night")
    fun backup_restore_cancelled_dark() = capture("backup_restore_cancelled_dark", BackupSamples.restoreCancelled)
}
