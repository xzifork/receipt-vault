package com.receiptvault.app.ui.trash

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
import com.receiptvault.app.R
import com.receiptvault.app.testutil.ScreenshotSamples
import com.receiptvault.app.testutil.captureNotBlank
import com.receiptvault.app.testutil.fakeReceiptBitmap
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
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
 * Roborazzi screenshots of the trash (docs/plans/step-4b-ui-polish.md, section 6.1): with receipts, empty, the "Empty
 * trash" question for several and for one, a row whose Restore runs, and "Receipt restored", in light and dark mode.
 * Locale and time zone are fixed so the dates are deterministic; thumbnails come from Coil's preview handler.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7)
class TrashScreenshotTest {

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

    private val rows = ScreenshotSamples.trashRows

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

    private fun trash(
        rows: List<TrashRow>,
        showEmptyTrashDialog: Boolean = false,
        restoringIds: Set<Long> = emptySet(),
        snackbarHostState: SnackbarHostState = SnackbarHostState(),
    ) = setScreen {
        TrashScreen(
            rows = rows,
            restoringIds = restoringIds,
            isEmptying = false,
            showEmptyTrashDialog = showEmptyTrashDialog,
            onBack = {},
            onRowClick = {},
            onRestore = {},
            onEmptyTrashClick = {},
            onEmptyTrashConfirm = {},
            onEmptyTrashDismiss = {},
            snackbarHostState = snackbarHostState,
        )
    }

    private fun capture(name: String) = captureNotBlank(name) { composeRule.onRoot().captureRoboImage(it) }

    /** Captures every window, so dialogs are included. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureScreen(name: String) = captureNotBlank(name) { captureScreenRoboImage(it) }

    private fun lightAndDark(name: String, night: Boolean, screen: Boolean = false, show: () -> Unit) {
        show()
        val file = name + if (night) "_dark" else "_light"
        if (screen) captureScreen(file) else capture(file)
    }

    @Test
    fun trash_list_light() = lightAndDark("trash_list", night = false) { trash(rows) }

    @Test
    @Config(qualifiers = "+night")
    fun trash_list_dark() = lightAndDark("trash_list", night = true) { trash(rows) }

    @Test
    fun trash_empty_light() = lightAndDark("trash_empty", night = false) { trash(emptyList()) }

    @Test
    @Config(qualifiers = "+night")
    fun trash_empty_dark() = lightAndDark("trash_empty", night = true) { trash(emptyList()) }

    @Test
    fun trash_empty_dialog_light() = lightAndDark("trash_empty_dialog", night = false, screen = true) {
        trash(rows, showEmptyTrashDialog = true)
    }

    @Test
    @Config(qualifiers = "+night")
    fun trash_empty_dialog_dark() = lightAndDark("trash_empty_dialog", night = true, screen = true) {
        trash(rows, showEmptyTrashDialog = true)
    }

    @Test
    fun trash_empty_dialog_one_light() = lightAndDark("trash_empty_dialog_one", night = false, screen = true) {
        trash(rows.take(1), showEmptyTrashDialog = true)
    }

    @Test
    @Config(qualifiers = "+night")
    fun trash_empty_dialog_one_dark() = lightAndDark("trash_empty_dialog_one", night = true, screen = true) {
        trash(rows.take(1), showEmptyTrashDialog = true)
    }

    /** One row's Restore is running: its button is disabled and shows a spinner. */
    private fun restoring(night: Boolean) = lightAndDark("trash_row_restoring", night = night) {
        // The spinner turns forever: the clock is paused and advanced by a fixed time, so the image is the same in
        // every run.
        composeRule.mainClock.autoAdvance = false
        trash(rows, restoringIds = setOf(rows[1].id))
        composeRule.mainClock.advanceTimeBy(1_000)
    }

    @Test
    fun trash_row_restoring_light() = restoring(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun trash_row_restoring_dark() = restoring(night = true)

    /** "Receipt restored" after a row's Restore; the row has left the trash. */
    private fun restoredMessage(night: Boolean) {
        val snackbarHostState = SnackbarHostState()
        val text = composeRule.activity.getString(R.string.receipt_restored)
        // The clock is paused, so the message is captured after its fade-in and before its 4 seconds are over.
        composeRule.mainClock.autoAdvance = false
        setScreen {
            TrashScreen(
                rows = rows.drop(1),
                restoringIds = emptySet(),
                isEmptying = false,
                showEmptyTrashDialog = false,
                onBack = {},
                onRowClick = {},
                onRestore = {},
                onEmptyTrashClick = {},
                onEmptyTrashConfirm = {},
                onEmptyTrashDismiss = {},
                snackbarHostState = snackbarHostState,
            )
            LaunchedEffect(Unit) { snackbarHostState.showSnackbar(text) }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        capture("trash_restored_message_" + if (night) "dark" else "light")
    }

    @Test
    fun trash_restored_message_light() = restoredMessage(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun trash_restored_message_dark() = restoredMessage(night = true)
}
