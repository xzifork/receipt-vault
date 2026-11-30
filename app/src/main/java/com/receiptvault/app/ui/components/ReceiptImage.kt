package com.receiptvault.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.io.File

object ReceiptImageTestTags {
    const val NO_IMAGE = "receipt_image_none"
}

/**
 * A receipt's page as a thumbnail (docs/plans/step-4b-ui-polish.md, section 2.3): cropped from the top, so the shop's
 * name shows, decoded by Coil from [file] into memory at the size it is drawn (Coil's disk cache is off, so no
 * derived file is written), on the paper colour with 2 dp corners and a 1 dp hairline, slightly dimmed in dark mode.
 * A missing [file] (no page), or one that cannot be decoded, draws the hatched "No image" tile instead; its label
 * shows only when the tile is at least 64 dp wide. The caller sets the size; decorative unless
 * [contentDescription] is given.
 */
@Composable
fun ReceiptImage(file: File?, modifier: Modifier = Modifier, contentDescription: String? = null) {
    val colors = ReceiptVaultTheme.colors
    var failed by remember(file) { mutableStateOf(false) }
    Box(
        modifier
            .clip(ReceiptVaultShapes.image)
            .background(colors.paper)
            .border(1.dp, colors.hairline, ReceiptVaultShapes.image),
    ) {
        if (file == null || failed) {
            NoImageTile(Modifier.fillMaxSize())
        } else {
            AsyncImage(
                model = file,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                colorFilter = ReceiptVaultTheme.imageColorFilter,
                onState = { state -> if (state is AsyncImagePainter.State.Error) failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** The hatched "No image" tile: diagonal stripes of tray and background, a broken-image icon and the label. */
@Composable
private fun NoImageTile(modifier: Modifier) {
    val colors = ReceiptVaultTheme.colors
    BoxWithConstraints(
        modifier
            .clipToBounds()
            .drawBehind { drawHatching(colors.bg, colors.tray) }
            .testTag(ReceiptImageTestTags.NO_IMAGE),
        contentAlignment = Alignment.Center,
    ) {
        val showLabel = maxWidth >= 64.dp
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(
                painter = painterResource(R.drawable.ic_broken_image),
                contentDescription = null,
                tint = colors.fadedInk,
                modifier = Modifier.size(18.dp),
            )
            if (showLabel) {
                Text(
                    text = stringResource(R.string.home_no_image),
                    style = ReceiptVaultTheme.type.smallLabel.copy(fontWeight = FontWeight.Medium),
                    color = colors.fadedInk,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

private fun DrawScope.drawHatching(background: Color, stripe: Color) {
    drawRect(background)
    // 135° stripes, 6 dp wide every 12 dp measured across them (the design's 5 px / 10 px); along the width that is
    // 12 dp × √2 ≈ 17 dp between lines.
    val period = 17.dp.toPx()
    val stroke = 6.dp.toPx()
    var x = -size.height
    while (x < size.width + size.height) {
        drawLine(
            color = stripe,
            start = Offset(x, size.height),
            end = Offset(x + size.height, 0f),
            strokeWidth = stroke,
        )
        x += period
    }
}
