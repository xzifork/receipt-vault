package com.receiptvault.app.ui.home

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.testutil.ScreenshotSamples
import com.receiptvault.app.testutil.captureNotBlank
import com.receiptvault.app.testutil.fakeReceiptBitmap
import com.receiptvault.app.ui.error.DatabaseErrorScreen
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
 * Roborazzi screenshots of every list state and the database-error screen, in light and dark mode. Output goes to
 * app/build/outputs/roborazzi/ and CI uploads it.
 *
 * Locale and time zone are fixed so the dates are deterministic. Thumbnails come from Coil's preview handler (a drawn
 * receipt), so no image loading races the capture.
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
        TimeZone.setDefault(TimeZone.getTimeZone(SAMPLE_ZONE))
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

    private fun capture(name: String) = captureNotBlank(name) { composeRule.onRoot().captureRoboImage(it) }

    /** Captures every window, so dialogs and sheets are included. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureScreen(name: String) = captureNotBlank(name) { captureScreenRoboImage(it) }

    private fun suffix(night: Boolean) = if (night) "_dark" else "_light"

    // --- The list ---

    private fun list(night: Boolean) {
        homeScreen(ScreenshotSamples.homeRows)
        capture("home_list" + suffix(night))
    }

    /** "Last added" with two new rows, two months, a day with two receipts, a missing name, no date, one not readable. */
    @Test
    fun home_list_light() = list(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun home_list_dark() = list(night = true)

    private fun saving(night: Boolean) {
        // The saving line moves: the clock is paused and advanced so its segment is part-way along the bar.
        composeRule.mainClock.autoAdvance = false
        homeScreen(ScreenshotSamples.homeRows, isSaving = true)
        composeRule.mainClock.advanceTimeBy(700)
        capture("home_saving" + suffix(night))
    }

    @Test
    fun home_saving_light() = saving(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun home_saving_dark() = saving(night = true)

    /** Right after "2 receipts" with one failure: the two new rows on top, and the partial-import message with its ✕. */
    private fun newMarks(night: Boolean) {
        val snackbarHostState = SnackbarHostState()
        val message = HomeMessage.ImportedSome(imported = 2, total = 3)
        val resources = composeRule.activity.resources
        composeRule.mainClock.autoAdvance = false
        setScreen {
            HomeScreen(
                items = receiptListItems(ScreenshotSamples.homeRows, ScreenshotSamples.lastAdded, ZoneId.of(SAMPLE_ZONE)),
                isSaving = false,
                showScanHint = false,
                onScanClick = {},
                onImportClick = {},
                onScanHintConfirm = {},
                onScanHintDismiss = {},
                snackbarHostState = snackbarHostState,
            )
            // As HomeRoute shows it: it stays until its ✕ is tapped.
            LaunchedEffect(Unit) { snackbarHostState.showHomeMessage(message, resources) }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
        capture("home_new_marks" + suffix(night))
    }

    @Test
    fun home_new_marks_light() = newMarks(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun home_new_marks_dark() = newMarks(night = true)

    /** Every "?" and every missing value. */
    private fun marks(night: Boolean) {
        homeScreen(ScreenshotSamples.markedRows)
        capture("home_marks" + suffix(night))
    }

    @Test
    fun home_marks_light() = marks(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun home_marks_dark() = marks(night = true)

    /** Nothing can be read: the notice above the list, and what each receipt says. */
    private fun waiting(night: Boolean, notice: ReadingState, name: String) {
        homeScreen(ScreenshotSamples.waitingRows, readingNotice = notice, lastAdded = listOf("uuid-32"))
        capture(name + suffix(night))
    }

    @Test
    fun home_waiting_for_internet_light() = waiting(night = false, ReadingState.NEEDS_INTERNET, "home_waiting_for_internet")

    @Test
    @Config(qualifiers = "+night")
    fun home_waiting_for_internet_dark() = waiting(night = true, ReadingState.NEEDS_INTERNET, "home_waiting_for_internet")

    @Test
    fun home_play_services_outdated_light() = waiting(night = false, ReadingState.PLAY_SERVICES_OUTDATED, "home_play_services_outdated")

    @Test
    @Config(qualifiers = "+night")
    fun home_play_services_outdated_dark() = waiting(night = true, ReadingState.PLAY_SERVICES_OUTDATED, "home_play_services_outdated")

    /** Scrolled partway: November's header is pinned over the rows, and the first row is cut by it. */
    private fun scrolled(night: Boolean) {
        homeScreen(ScreenshotSamples.homeRows, listState = LazyListState(firstVisibleItemIndex = 5, firstVisibleItemScrollOffset = 60))
        capture("home_list_scrolled" + suffix(night))
    }

    @Test
    fun home_list_scrolled_light() = scrolled(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun home_list_scrolled_dark() = scrolled(night = true)

    private fun empty(night: Boolean) {
        homeScreen(emptyList())
        capture("home_empty" + suffix(night))
    }

    /** "No receipts yet" with its one hint line. */
    @Test
    fun home_empty_light() = empty(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun home_empty_dark() = empty(night = true)

    // --- Sheets and dialogs ---

    /** The ⋮ menu: Export, Import, Trash. */
    private fun menu(night: Boolean) {
        homeScreen(ScreenshotSamples.homeRows, menuOpen = true)
        captureScreen("home_menu" + suffix(night))
    }

    @Test
    fun home_menu_light() = menu(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun home_menu_dark() = menu(night = true)

    private fun scanHint(night: Boolean) {
        homeScreen(emptyList(), showScanHint = true)
        captureScreen("home_scan_hint" + suffix(night))
    }

    @Test
    fun home_scan_hint_light() = scanHint(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun home_scan_hint_dark() = scanHint(night = true)

    /** "5 photos picked": one receipt with 5 pages, or 5 receipts. */
    private fun importChoice(night: Boolean) {
        homeScreen(ScreenshotSamples.homeRows, importChoiceCount = 5)
        captureScreen("home_import_choice" + suffix(night))
    }

    @Test
    fun home_import_choice_light() = importChoice(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun home_import_choice_dark() = importChoice(night = true)

    private fun scannerUnavailable(night: Boolean) {
        homeScreen(ScreenshotSamples.homeRows, blockingProblem = HomeBlockingProblem.SCANNER_UNAVAILABLE)
        captureScreen("home_scanner_unavailable" + suffix(night))
    }

    @Test
    fun home_scanner_unavailable_light() = scannerUnavailable(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun home_scanner_unavailable_dark() = scannerUnavailable(night = true)

    private fun scannerNoPlayServices(night: Boolean) {
        homeScreen(ScreenshotSamples.homeRows, blockingProblem = HomeBlockingProblem.SCANNER_NO_PLAY_SERVICES)
        captureScreen("home_scanner_no_play_services" + suffix(night))
    }

    @Test
    fun home_scanner_no_play_services_light() = scannerNoPlayServices(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun home_scanner_no_play_services_dark() = scannerNoPlayServices(night = true)

    private fun scannerOutdated(night: Boolean) {
        homeScreen(ScreenshotSamples.homeRows, blockingProblem = HomeBlockingProblem.SCANNER_OUTDATED)
        captureScreen("home_scanner_outdated" + suffix(night))
    }

    @Test
    fun home_scanner_outdated_light() = scannerOutdated(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun home_scanner_outdated_dark() = scannerOutdated(night = true)

    private fun pickerUnavailable(night: Boolean) {
        homeScreen(ScreenshotSamples.homeRows, blockingProblem = HomeBlockingProblem.PICKER_UNAVAILABLE)
        captureScreen("home_picker_unavailable" + suffix(night))
    }

    @Test
    fun home_picker_unavailable_light() = pickerUnavailable(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun home_picker_unavailable_dark() = pickerUnavailable(night = true)

    /** "Moved to trash", without an action button (no Undo), above the capture bar. */
    private fun movedToTrashMessage(night: Boolean) {
        val snackbarHostState = SnackbarHostState()
        val text = composeRule.activity.getString(R.string.moved_to_trash)
        // The clock is paused, so the message is captured after its fade-in and before its 4 seconds are over.
        composeRule.mainClock.autoAdvance = false
        setScreen {
            HomeScreen(
                items = receiptListItems(ScreenshotSamples.homeRows, emptyList(), ZoneId.of(SAMPLE_ZONE)),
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
        capture("home_moved_to_trash_message" + suffix(night))
    }

    @Test
    fun home_moved_to_trash_message_light() = movedToTrashMessage(night = false)

    @Test
    @Config(qualifiers = "+night")
    fun home_moved_to_trash_message_dark() = movedToTrashMessage(night = true)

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

    private fun homeScreen(
        receipts: List<ReceiptRow>,
        isSaving: Boolean = false,
        showScanHint: Boolean = false,
        importChoiceCount: Int? = null,
        menuOpen: Boolean = false,
        blockingProblem: HomeBlockingProblem? = null,
        listState: LazyListState? = null,
        readingNotice: ReadingState? = null,
        lastAdded: List<String> = ScreenshotSamples.lastAdded,
    ) = setScreen {
        HomeScreen(
            items = receiptListItems(receipts, lastAdded, ZoneId.of(SAMPLE_ZONE)),
            isSaving = isSaving,
            showScanHint = showScanHint,
            onScanClick = {},
            onImportClick = {},
            onScanHintConfirm = {},
            onScanHintDismiss = {},
            importChoiceCount = importChoiceCount,
            blockingProblem = blockingProblem,
            initialMenuOpen = menuOpen,
            readingNotice = readingNotice,
            listState = remember { listState ?: LazyListState() },
        )
    }

    companion object {
        /** The zone the sample times are written for, also set as the phone's zone. */
        const val SAMPLE_ZONE = "America/Los_Angeles"
    }
}
