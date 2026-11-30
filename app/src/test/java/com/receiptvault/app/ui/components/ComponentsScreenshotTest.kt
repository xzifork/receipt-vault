package com.receiptvault.app.ui.components

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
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
import com.receiptvault.app.testutil.captureNotBlank
import com.receiptvault.app.testutil.fakeReceiptBitmap
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.io.File
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Screenshots of the shared components (docs/plans/step-4b-ui-polish.md, section 2.5) on their own, in light and dark
 * mode and at font scale 2, so the theme and the large-font rules (title left out, stacked buttons, wrapped numbers)
 * can be checked before the screens use them. The screens' own screenshots show them in place.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7)
class ComponentsScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setUp() {
        composeRule.activity.enableEdgeToEdge()
    }

    @OptIn(ExperimentalCoilApi::class)
    private fun setContent(content: @Composable () -> Unit) {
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

    private fun capture(name: String) = captureNotBlank(name) { composeRule.onRoot().captureRoboImage(it) }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureScreen(name: String) = captureNotBlank(name) { captureScreenRoboImage(it) }

    @Composable
    private fun Bars() {
        Column(
            Modifier
                .fillMaxSize()
                .background(ReceiptVaultTheme.colors.bg),
        ) {
            AppBar(title = "Receipt Vault", actions = {
                AppIconButton(icon = R.drawable.ic_trash, contentDescription = "Trash", onClick = {})
                AppButton("Backup", {}, style = AppButtonStyle.InkText, size = AppButtonSize.Small, icon = R.drawable.ic_backup)
            })
            AppBar(
                title = null,
                navigationIcon = { AppIconButton(icon = R.drawable.ic_back, contentDescription = "Back", onClick = {}) },
                actions = {
                    AppButton(
                        "Move to trash",
                        {},
                        style = AppButtonStyle.InkOutlined,
                        size = AppButtonSize.Small,
                        icon = R.drawable.ic_bin_in,
                    )
                },
            )
            AppBar(
                title = "Trash",
                navigationIcon = { AppIconButton(icon = R.drawable.ic_back, contentDescription = "Back", onClick = {}) },
                actions = { AppButton("Empty trash", {}, style = AppButtonStyle.RedText) },
            )
            FlowRow(
                Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AppButton("Restore", {}, icon = R.drawable.ic_restore)
                AppButton("Cancel", {}, style = AppButtonStyle.Tonal)
                AppButton("Move to trash", {}, style = AppButtonStyle.Ink)
                AppButton("Delete", {}, style = AppButtonStyle.Red)
                AppButton("Not now", {}, style = AppButtonStyle.AccentText)
                AppButton("Edit note", {}, style = AppButtonStyle.AccentText, size = AppButtonSize.Small, icon = R.drawable.ic_pen)
                AppButton("Cancelling…", {}, style = AppButtonStyle.Tonal, enabled = false)
            }
            Row(
                Modifier.padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                ReceiptImage(File("receipt.jpg"), Modifier.size(width = 80.dp, height = 106.dp))
                ReceiptImage(null, Modifier.size(width = 80.dp, height = 106.dp))
                ReceiptImage(null, Modifier.size(width = 48.dp, height = 64.dp))
            }
            AppSnackbar("3 of 5 photos imported. 2 couldn't be read or aren't JPEG, PNG, WebP or HEIC.")
            Box(Modifier.weight(1f))
            CaptureBar(isSaving = false, onImportClick = {}, onScanClick = {})
            Box(Modifier.size(1.dp, 8.dp))
            CaptureBar(isSaving = true, onImportClick = {}, onScanClick = {})
        }
    }

    private val stages = listOf(
        JobStage("Reading receipts", StageState.Done),
        JobStage("Saving the backup file", StageState.Current, detail = "165 MB of 412 MB", progress = 0.4f),
        JobStage("Checking the saved file", StageState.Upcoming),
    )

    private val rows = statRows(
        listOf(
            countLine("Added", 10, always = true, subRows = listOf(countLine("Of these, in the trash", 2))),
            countLine("Already on this phone", 202, subRows = listOf(countLine("Different, phone's kept", 2))),
            countLine("Pages repaired", 3),
            countLine("Skipped, expired in trash", 1),
            countLine("Couldn't be restored", 1, warning = true),
            valueLine("Space needed", "38 MB", subRows = listOf(valueLine("Free", "9.4 GB"))),
        ),
    )

    @Composable
    private fun Job() {
        JobSurface(
            title = "Backing up",
            icon = R.drawable.ic_up,
            bottomBar = {
                AppButton("Cancel", {}, style = AppButtonStyle.Tonal, modifier = Modifier.weight(1f))
                AppButton("Done", {}, modifier = Modifier.weight(1f))
            },
        ) {
            SegmentedProgressBar(stages)
            StageList(stages)
            NoticeCard(R.drawable.ic_phone, "Keep the app open. Leaving may stop it.")
            StatRows(rows)
            JobLine(R.drawable.ic_info, "Receipts already here stay as they are.")
            ProblemCodeChip("Problem code export-write", "export-write")
        }
    }

    @Composable
    private fun Confirm(moveToTrash: Boolean = false) {
        Box(
            Modifier
                .fillMaxSize()
                .background(ReceiptVaultTheme.colors.bg),
        )
        ConfirmDialog(
            title = if (moveToTrash) "Move to trash?" else "Delete permanently?",
            message = if (moveToTrash) "You can restore it for 30 days." else "This receipt and its 2 pages will be removed. This can't be undone.",
            confirmLabel = if (moveToTrash) "Move to trash" else "Delete",
            confirmStyle = if (moveToTrash) ConfirmStyle.Ink else ConfirmStyle.Red,
            dismissLabel = "Cancel",
            onConfirm = {},
            onDismiss = {},
            thumbnail = { ReceiptImage(File("receipt.jpg"), Modifier.fillMaxSize()) },
        )
    }

    @Composable
    private fun Blocking() {
        Box(
            Modifier
                .fillMaxSize()
                .background(ReceiptVaultTheme.colors.bg),
        )
        BlockingDialog(title = "Scanner not available", message = "Update Google Play services, then try again.", onOk = {})
    }

    @Composable
    private fun Sheet() {
        Box(
            Modifier
                .fillMaxSize()
                .background(ReceiptVaultTheme.colors.bg),
        )
        CaptureSheet(onDismissRequest = {}, dismissible = false) {
            SheetTitle("5 photos picked")
            ChoiceTile(R.drawable.ic_pages, "1 receipt, 5 pages", "In the order you picked them", onClick = {})
            ChoiceTile(R.drawable.ic_split, "5 receipts", "One per photo", onClick = {})
            SheetButtons { AppButton("Cancel", {}, style = AppButtonStyle.AccentText) }
        }
    }

    @Composable
    private fun Panel() {
        Box(
            Modifier
                .fillMaxSize()
                .background(ReceiptVaultTheme.colors.bg),
        )
        CaptureSheet(onDismissRequest = {}) {
            SheetTitle("Backup")
            SheetItem(
                R.drawable.ic_up,
                "Back up",
                "One ZIP file of every receipt, including the trash. It isn't encrypted.",
                onClick = {},
            )
            SheetItem(R.drawable.ic_down, "Restore", "Add receipts from a backup file.", onClick = {}, enabled = false)
        }
    }

    @Test
    fun components_bars_light() {
        setContent { Bars() }
        capture("components_bars_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun components_bars_dark() {
        setContent { Bars() }
        capture("components_bars_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun components_font200_bars() {
        setContent { Bars() }
        capture("components_font200_bars")
    }

    @Test
    fun components_job_light() {
        setContent { Job() }
        capture("components_job_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun components_job_dark() {
        setContent { Job() }
        capture("components_job_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun components_font200_job() {
        setContent { Job() }
        capture("components_font200_job")
    }

    @Test
    fun components_confirm_dialog_light() {
        setContent { Confirm() }
        captureScreen("components_confirm_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun components_confirm_dialog_dark() {
        setContent { Confirm() }
        captureScreen("components_confirm_dialog_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun components_font200_confirm_dialog() {
        setContent { Confirm(moveToTrash = true) }
        captureScreen("components_font200_confirm_dialog")
    }

    @Test
    fun components_blocking_dialog_light() {
        setContent { Blocking() }
        captureScreen("components_blocking_dialog_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun components_blocking_dialog_dark() {
        setContent { Blocking() }
        captureScreen("components_blocking_dialog_dark")
    }

    @Test
    fun components_sheet_light() {
        setContent { Sheet() }
        captureScreen("components_sheet_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun components_sheet_dark() {
        setContent { Sheet() }
        captureScreen("components_sheet_dark")
    }

    @Test
    fun components_panel_light() {
        setContent { Panel() }
        captureScreen("components_panel_light")
    }

    @Test
    @Config(qualifiers = "+night")
    fun components_panel_dark() {
        setContent { Panel() }
        captureScreen("components_panel_dark")
    }
}
