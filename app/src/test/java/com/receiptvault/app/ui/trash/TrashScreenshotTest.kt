package com.receiptvault.app.ui.trash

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
 * Roborazzi screenshots of the trash (with receipts, empty, and the "Empty trash" question), in light and dark mode.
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

    private fun millis(text: String) = Instant.parse(text).toEpochMilli()

    /** 30 days left with a long note; 1 day left with several pages; and one whose 30 days are over ("soon"). */
    private val rows = listOf(
        TrashRow(
            3, millis("2026-11-27T22:41:00Z"), 1, File("receipt-a.jpg"),
            "Team lunch after the quarterly planning meeting, paid with the shared card", millis("2026-11-28T09:00:00Z"), 30,
        ),
        TrashRow(2, millis("2026-11-01T17:05:00Z"), 3, File("receipt-b.jpg"), null, millis("2026-10-30T12:00:00Z"), 1),
        TrashRow(1, millis("2026-10-19T03:12:00Z"), 2, File("receipt-c.jpg"), "Warranty\nuntil 2028", millis("2026-10-28T08:00:00Z"), 0),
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

    private fun trash(rows: List<TrashRow>, showEmptyTrashDialog: Boolean = false) = setScreen {
        TrashScreen(
            rows = rows,
            restoringIds = emptySet(),
            isEmptying = false,
            showEmptyTrashDialog = showEmptyTrashDialog,
            onBack = {},
            onRowClick = {},
            onRestore = {},
            onEmptyTrashClick = {},
            onEmptyTrashConfirm = {},
            onEmptyTrashDismiss = {},
        )
    }

    private fun capture(name: String) = composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    /** Captures every window, so dialogs are included. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureScreen(name: String) = captureScreenRoboImage("build/outputs/roborazzi/$name.png")

    @Test
    fun trash_list_light() {
        trash(rows)
        capture("trash_list_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun trash_list_dark() {
        trash(rows)
        capture("trash_list_dark")
    }

    @Test
    fun trash_empty_light() {
        trash(emptyList())
        capture("trash_empty_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun trash_empty_dark() {
        trash(emptyList())
        capture("trash_empty_dark")
    }

    @Test
    fun trash_empty_dialog_light() {
        trash(rows, showEmptyTrashDialog = true)
        captureScreen("trash_empty_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun trash_empty_dialog_dark() {
        trash(rows, showEmptyTrashDialog = true)
        captureScreen("trash_empty_dialog_dark")
    }
}
