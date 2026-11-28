package com.receiptvault.app.ui.home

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
import com.receiptvault.app.testutil.fakeReceiptBitmap
import com.receiptvault.app.ui.error.DatabaseErrorScreen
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
 * Roborazzi screenshots of every home-screen state and the database-error screen, in light and dark mode.
 * Output goes to app/build/outputs/roborazzi/ and CI uploads it.
 *
 * Locale and time zone are fixed so the dates are deterministic. Thumbnails come from Coil's preview handler
 * (a drawn receipt), so no image loading races the capture.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7)
class HomeScreenScreenshotTest {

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

    private val sampleReceipts = listOf(
        ReceiptRow(3, "uuid-3", Instant.parse("2026-11-27T22:41:00Z").toEpochMilli(), 1, File("receipt-a.jpg")),
        ReceiptRow(2, "uuid-2", Instant.parse("2026-11-26T17:05:00Z").toEpochMilli(), 3, File("receipt-b.jpg")),
        ReceiptRow(1, "uuid-1", Instant.parse("2026-11-19T03:12:00Z").toEpochMilli(), 2, File("receipt-c.jpg")),
    )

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

    private fun home(
        receipts: List<ReceiptRow>,
        isSaving: Boolean = false,
        showScanHint: Boolean = false,
        importChoiceCount: Int? = null,
        menuOpen: Boolean = false,
        snackbarHostState: SnackbarHostState = SnackbarHostState(),
    ) = setScreen {
        HomeScreen(
            receipts = receipts,
            isSaving = isSaving,
            showScanHint = showScanHint,
            onScanClick = {},
            onImportClick = {},
            onScanHintConfirm = {},
            onScanHintDismiss = {},
            importChoiceCount = importChoiceCount,
            snackbarHostState = snackbarHostState,
            initialMenuOpen = menuOpen,
        )
    }

    private fun capture(name: String) =
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    /** Captures every window, so dialogs are included. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureScreen(name: String) = captureScreenRoboImage("build/outputs/roborazzi/$name.png")

    @Test
    fun home_empty_light() {
        home(emptyList())
        capture("home_empty_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun home_empty_dark() {
        home(emptyList())
        capture("home_empty_dark")
    }

    @Test
    fun home_list_light() {
        home(sampleReceipts)
        capture("home_list_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun home_list_dark() {
        home(sampleReceipts)
        capture("home_list_dark")
    }

    /** A long note cut off with an ellipsis, a short one, and a row without a note. */
    private val receiptsWithNotes = listOf(
        ReceiptRow(
            3,
            "uuid-3",
            Instant.parse("2026-11-27T22:41:00Z").toEpochMilli(),
            1,
            File("receipt-a.jpg"),
            note = "Team lunch after the quarterly planning meeting, paid with the shared card",
        ),
        ReceiptRow(2, "uuid-2", Instant.parse("2026-11-26T17:05:00Z").toEpochMilli(), 3, File("receipt-b.jpg")),
        ReceiptRow(1, "uuid-1", Instant.parse("2026-11-19T03:12:00Z").toEpochMilli(), 2, File("receipt-c.jpg"), note = "Warranty\nuntil 2028"),
    )

    @Test
    fun home_list_notes_light() {
        home(receiptsWithNotes)
        capture("home_list_notes_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun home_list_notes_dark() {
        home(receiptsWithNotes)
        capture("home_list_notes_dark")
    }

    @Test
    fun home_saving_light() {
        home(sampleReceipts, isSaving = true)
        capture("home_saving_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun home_saving_dark() {
        home(sampleReceipts, isSaving = true)
        capture("home_saving_dark")
    }

    @Test
    fun home_scan_hint_light() {
        home(emptyList(), showScanHint = true)
        captureScreen("home_scan_hint_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun home_scan_hint_dark() {
        home(emptyList(), showScanHint = true)
        captureScreen("home_scan_hint_dark")
    }

    /** The "Combine / Import as N" question for 3 picked images (step 3a). */
    @Test
    fun home_import_choice_light() {
        home(sampleReceipts, importChoiceCount = 3)
        captureScreen("home_import_choice_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun home_import_choice_dark() {
        home(sampleReceipts, importChoiceCount = 3)
        captureScreen("home_import_choice_dark")
    }

    /** The ⋮ menu with "Trash" (step 3c). */
    @Test
    fun home_menu_open_light() {
        home(sampleReceipts, menuOpen = true)
        captureScreen("home_menu_open_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun home_menu_open_dark() {
        home(sampleReceipts, menuOpen = true)
        captureScreen("home_menu_open_dark")
    }

    /** "Moved to trash", without an action button (no Undo), shown as the list shows it after a move. */
    private fun movedToTrashMessage(name: String) {
        val snackbarHostState = SnackbarHostState()
        val text = composeRule.activity.getString(R.string.moved_to_trash)
        // The clock is paused, so the message is captured after its fade-in and before its 4 seconds are over.
        composeRule.mainClock.autoAdvance = false
        setScreen {
            HomeScreen(
                receipts = sampleReceipts.drop(1),
                isSaving = false,
                showScanHint = false,
                onScanClick = {},
                onImportClick = {},
                onScanHintConfirm = {},
                onScanHintDismiss = {},
                snackbarHostState = snackbarHostState,
            )
            LaunchedEffect(Unit) { snackbarHostState.showSnackbar(text) }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        capture(name)
    }

    @Test
    fun home_moved_to_trash_message_light() = movedToTrashMessage("home_moved_to_trash_message_light")

    @Test
    @Config(qualifiers = "+night")
    fun home_moved_to_trash_message_dark() = movedToTrashMessage("home_moved_to_trash_message_dark")

    @Test
    fun database_error_light() {
        setScreen { DatabaseErrorScreen() }
        capture("database_error_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun database_error_dark() {
        setScreen { DatabaseErrorScreen() }
        capture("database_error_dark")
    }
}
