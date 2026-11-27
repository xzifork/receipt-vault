package com.receiptvault.app.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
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
        ReceiptRow(3, Instant.parse("2026-11-27T22:41:00Z").toEpochMilli(), 1, File("receipt-a.jpg")),
        ReceiptRow(2, Instant.parse("2026-11-26T17:05:00Z").toEpochMilli(), 3, File("receipt-b.jpg")),
        ReceiptRow(1, Instant.parse("2026-11-19T03:12:00Z").toEpochMilli(), 2, File("receipt-c.jpg")),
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

    private fun home(receipts: List<ReceiptRow>, isSaving: Boolean = false, showScanHint: Boolean = false) =
        setScreen {
            HomeScreen(
                receipts = receipts,
                isSaving = isSaving,
                showScanHint = showScanHint,
                onScanClick = {},
                onScanHintConfirm = {},
                onScanHintDismiss = {},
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

    /** A white paper receipt with grey text lines, standing in for a scanned page. */
    private fun fakeReceiptBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(240, 320, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.rgb(250, 249, 245))
        val paint = Paint().apply { color = android.graphics.Color.rgb(120, 120, 120) }
        canvas.drawRect(70f, 24f, 170f, 40f, paint)
        var y = 70f
        while (y < 290f) {
            canvas.drawRect(24f, y, 140f, y + 8f, paint)
            canvas.drawRect(180f, y, 216f, y + 8f, paint)
            y += 22f
        }
        return bitmap
    }
}
