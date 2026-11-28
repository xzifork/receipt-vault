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
 * Roborazzi screenshots of the receipt screen and its dialogs, in light and dark mode. Output goes to
 * app/build/outputs/roborazzi/ and CI uploads it.
 *
 * Locale and time zone are fixed so the date is deterministic. Pages come from Coil's preview handler (a drawn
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

    private val capturedAt = Instant.parse("2026-11-27T22:03:00Z").toEpochMilli()

    private val singlePage = ReceiptDetail(
        id = 1,
        source = ReceiptSource.SCAN,
        capturedAtMillis = capturedAt,
        addedAtMillis = capturedAt,
        timeLines = receiptTimeLines(ReceiptSource.SCAN, capturedAt, capturedAt),
        note = null,
        pages = listOf(DetailPage("0", File("page-a.jpg"))),
        storedPageCount = 1,
    )

    private val multiPageWithNote = ReceiptDetail(
        id = 2,
        source = ReceiptSource.SCAN,
        capturedAtMillis = capturedAt,
        addedAtMillis = capturedAt,
        timeLines = receiptTimeLines(ReceiptSource.SCAN, capturedAt, capturedAt),
        note = "Team lunch after the quarterly planning meeting. Paid with the shared card; the receipt is needed " +
            "for the expense report at the end of the month, together with the parking ticket and the taxi " +
            "receipt from the same day. Ask the office manager whether the tip counts as well.",
        pages = (0 until 3).map { DetailPage("$it", File("page-$it.jpg")) },
        storedPageCount = 3,
    )

    private val pageUnavailable = ReceiptDetail(
        id = 3,
        source = ReceiptSource.SCAN,
        capturedAtMillis = capturedAt,
        addedAtMillis = capturedAt,
        timeLines = receiptTimeLines(ReceiptSource.SCAN, capturedAt, capturedAt),
        note = "Warranty until 2028",
        pages = listOf(DetailPage("0", null), DetailPage("1", File("page-b.jpg"))),
        storedPageCount = 2,
    )

    /** An imported photo with its own capture time: both time lines, a portrait page (step 3a). */
    private val imported = ReceiptDetail(
        id = 4,
        source = ReceiptSource.IMPORT,
        capturedAtMillis = Instant.parse("2026-11-04T02:22:00Z").toEpochMilli(),
        addedAtMillis = capturedAt,
        timeLines = receiptTimeLines(
            ReceiptSource.IMPORT,
            Instant.parse("2026-11-04T02:22:00Z").toEpochMilli(),
            capturedAt,
        ),
        note = null,
        pages = listOf(DetailPage("0", File("page-a.jpg"))),
        storedPageCount = 1,
    )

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
        showMoveToTrashDialog: Boolean = false,
        noteDialog: NoteDialogState? = null,
        initialPage: Int = 0,
        trash: TrashedReceiptInfo? = null,
        showDeletePermanentlyDialog: Boolean = false,
    ) = setScreen {
        ReceiptDetailScreen(
            receipt = receipt,
            isWriting = false,
            showMoveToTrashDialog = showMoveToTrashDialog,
            noteDialog = noteDialog,
            onBack = {},
            onMoveToTrashClick = {},
            onMoveToTrashConfirm = {},
            onMoveToTrashDismiss = {},
            onEditNoteClick = {},
            onNoteTextChange = {},
            onNoteSave = {},
            onNoteCancel = {},
            trash = trash,
            showDeletePermanentlyDialog = showDeletePermanentlyDialog,
            initialPage = initialPage,
        )
    }

    /** Moved to the trash on 27 Nov 2026 at 14:03 (Los Angeles time), 12 days left. */
    private val inTrash = TrashedReceiptInfo(
        movedAtMillis = Instant.parse("2026-11-27T22:03:00Z").toEpochMilli(),
        daysLeft = 12,
    )

    private fun capture(name: String) =
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    /** Captures every window, so dialogs are included. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureScreen(name: String) = captureScreenRoboImage("build/outputs/roborazzi/$name.png")

    private val draft = NoteDialogState(
        text = "Lunch with the team\nPaid with the shared card",
        isSaving = false,
        showError = false,
    )

    @Test
    fun detail_single_page_light() {
        detail(singlePage)
        capture("detail_single_page_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_single_page_dark() {
        detail(singlePage)
        capture("detail_single_page_dark")
    }

    @Test
    fun detail_multi_page_with_note_light() {
        detail(multiPageWithNote, initialPage = 1)
        capture("detail_multi_page_with_note_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_multi_page_with_note_dark() {
        detail(multiPageWithNote, initialPage = 1)
        capture("detail_multi_page_with_note_dark")
    }

    @Test
    fun detail_page_unavailable_light() {
        detail(pageUnavailable)
        capture("detail_page_unavailable_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_page_unavailable_dark() {
        detail(pageUnavailable)
        capture("detail_page_unavailable_dark")
    }

    @Test
    fun detail_imported_light() {
        detail(imported)
        capture("detail_imported_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_imported_dark() {
        detail(imported)
        capture("detail_imported_dark")
    }

    @Test
    fun detail_move_to_trash_dialog_light() {
        detail(multiPageWithNote, showMoveToTrashDialog = true)
        captureScreen("detail_move_to_trash_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_move_to_trash_dialog_dark() {
        detail(multiPageWithNote, showMoveToTrashDialog = true)
        captureScreen("detail_move_to_trash_dialog_dark")
    }

    /** A receipt opened from the trash: banner, "Moved to trash" line, read-only note, Restore and Delete permanently. */
    @Test
    fun detail_trashed_light() {
        detail(multiPageWithNote, trash = inTrash)
        capture("detail_trashed_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_trashed_dark() {
        detail(multiPageWithNote, trash = inTrash)
        capture("detail_trashed_dark")
    }

    @Test
    fun detail_delete_permanently_dialog_light() {
        detail(multiPageWithNote, trash = inTrash, showDeletePermanentlyDialog = true)
        captureScreen("detail_delete_permanently_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_delete_permanently_dialog_dark() {
        detail(multiPageWithNote, trash = inTrash, showDeletePermanentlyDialog = true)
        captureScreen("detail_delete_permanently_dialog_dark")
    }

    @Test
    fun detail_note_dialog_light() {
        detail(singlePage, noteDialog = draft)
        captureScreen("detail_note_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_note_dialog_dark() {
        detail(singlePage, noteDialog = draft)
        captureScreen("detail_note_dialog_dark")
    }

    @Test
    fun detail_note_dialog_error_light() {
        detail(singlePage, noteDialog = draft.copy(showError = true))
        captureScreen("detail_note_dialog_error_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun detail_note_dialog_error_dark() {
        detail(singlePage, noteDialog = draft.copy(showError = true))
        captureScreen("detail_note_dialog_error_dark")
    }
}
