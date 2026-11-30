package com.receiptvault.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

/** Tags of the capture bar's parts; the names are the list's existing ones, so its tests keep finding them. */
object CaptureBarTestTags {
    const val SCAN = "home_scan_fab"
    const val IMPORT = "home_import"
    const val SAVING = "home_saving"
    const val BAR = "capture_bar"
}

/**
 * The capture bar at the bottom of the list (docs/plans/step-4b-ui-polish.md, section 2.5): in thumb reach, Import
 * (tonal) on the left and a wider accent Scan on the right, both 56 dp high with icon and label. It is drawn on the
 * surface colour with a 1 dp line on top, extends under the navigation bar and pads its buttons by that inset.
 *
 * While [isSaving], a 3 dp line runs along its top edge (still when the phone's animations are off) and "Saving
 * receipt…" shows above the buttons (TalkBack: "Saving a receipt", announced politely); Scan and Import keep working.
 * When the two buttons do not fit side by side (large font), they stack: Import above, Scan below, nearest the thumb.
 */
@Composable
fun CaptureBar(
    isSaving: Boolean,
    onImportClick: () -> Unit,
    onScanClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ReceiptVaultTheme.colors
    Box(
        modifier
            .fillMaxWidth()
            .background(colors.surface)
            .testTag(CaptureBarTestTags.BAR),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
        ) {
            if (isSaving) {
                val savingDescription = stringResource(R.string.home_saving_description)
                Text(
                    text = stringResource(R.string.home_saving),
                    style = ReceiptVaultTheme.type.meta.copy(fontWeight = FontWeight.Medium),
                    color = colors.fadedInk,
                    modifier = Modifier
                        .padding(start = 2.dp, end = 2.dp, bottom = 8.dp)
                        .testTag(CaptureBarTestTags.SAVING)
                        .clearAndSetSemantics {
                            contentDescription = savingDescription
                            liveRegion = LiveRegionMode.Polite
                        },
                )
            }
            CaptureButtonsLayout(
                importButton = {
                    AppButton(
                        text = stringResource(R.string.home_import),
                        onClick = onImportClick,
                        style = AppButtonStyle.Tonal,
                        size = AppButtonSize.Capture,
                        icon = R.drawable.ic_image,
                        modifier = Modifier.testTag(CaptureBarTestTags.IMPORT),
                    )
                },
                scanButton = {
                    AppButton(
                        text = stringResource(R.string.home_scan),
                        onClick = onScanClick,
                        style = AppButtonStyle.Accent,
                        size = AppButtonSize.Capture,
                        icon = R.drawable.ic_scan,
                        modifier = Modifier.testTag(CaptureBarTestTags.SCAN),
                    )
                },
            )
        }
        // The 1 dp line on top; while saving, the moving line covers it.
        if (isSaving) {
            IndeterminateLine(
                color = colors.accent,
                trackColor = colors.accentWash,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .align(Alignment.TopStart),
            )
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(colors.hairline)
                    .align(Alignment.TopStart),
            )
        }
    }
}

/**
 * Import and Scan side by side (Import at its own width, Scan taking the rest, at least as wide as Import), or
 * stacked full-width with Import above Scan when either label would not fit on one line beside the other.
 */
@Composable
private fun CaptureButtonsLayout(importButton: @Composable () -> Unit, scanButton: @Composable () -> Unit) {
    Layout(
        contents = listOf(importButton, scanButton),
        modifier = Modifier.fillMaxWidth(),
    ) { (importMeasurables, scanMeasurables), constraints ->
        val importMeasurable = importMeasurables.single()
        val scanMeasurable = scanMeasurables.single()
        val gap = 10.dp.roundToPx()
        val width = constraints.maxWidth
        val importWidth = importMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        val scanWidth = scanMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        val scanRoom = width - importWidth - gap
        val sideBySide = scanRoom >= scanWidth && scanRoom >= importWidth
        if (sideBySide) {
            val importPlaceable = importMeasurable.measure(Constraints.fixedWidth(importWidth))
            val scanPlaceable = scanMeasurable.measure(Constraints.fixedWidth(scanRoom))
            val height = maxOf(importPlaceable.height, scanPlaceable.height)
            layout(width, height) {
                importPlaceable.placeRelative(0, (height - importPlaceable.height) / 2)
                scanPlaceable.placeRelative(importWidth + gap, (height - scanPlaceable.height) / 2)
            }
        } else {
            val importPlaceable = importMeasurable.measure(Constraints.fixedWidth(width))
            val scanPlaceable = scanMeasurable.measure(Constraints.fixedWidth(width))
            val stackGap = 8.dp.roundToPx()
            layout(width, importPlaceable.height + stackGap + scanPlaceable.height) {
                importPlaceable.placeRelative(0, 0)
                scanPlaceable.placeRelative(0, importPlaceable.height + stackGap)
            }
        }
    }
}
