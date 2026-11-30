package com.receiptvault.app.ui.detail

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.TransformableState
import androidx.compose.foundation.gestures.animateZoomBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.size.Precision
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import kotlinx.coroutines.launch

/**
 * The zoom of one page. Pinch zooms around the fingers, drag moves the page while zoomed, and a double tap toggles
 * between 1× and 2.5× at the tapped point. All clamping is in [ZoomMath].
 */
@Stable
internal class ZoomState {
    var zoom: Zoom by mutableStateOf(Zoom.NONE)
        private set

    /** Size of the page's container, in pixels. */
    var containerSize: Size by mutableStateOf(Size.Zero)

    /** The decoded image's own size, in pixels; unspecified until it is loaded. */
    var imageSize: Size by mutableStateOf(Size.Unspecified)

    private val contentSize: Size get() = ZoomMath.fittedSize(imageSize, containerSize)

    val transformableState = TransformableState { centroid, zoomChange, panChange, _ ->
        zoom = ZoomMath.transform(zoom, centroid, zoomChange, panChange, contentSize, containerSize)
    }

    suspend fun toggleAt(point: Offset) {
        transformableState.animateZoomBy(
            zoomFactor = ZoomMath.doubleTapZoomFactor(zoom.scale),
            animationSpec = tween(durationMillis = 250),
            centroid = point,
        )
    }

    fun reset() {
        zoom = Zoom.NONE
    }
}

/**
 * One page of the receipt screen: the image, fitted to the screen and zoomable.
 *
 * The image is decoded at its original size (Coil caps it at 4096 px on the longest side), so text stays sharp
 * when zoomed. Nothing is written to disk (Coil's disk cache is off). A page whose file is missing ([file] is
 * null) or cannot be decoded shows "This page can't be shown"; nothing is deleted or changed because of it.
 *
 * @param isCurrent whether this is the settled page; only it reacts to gestures, and it resets its zoom when it
 *   stops being the current page.
 * @param onZoomedChange called with whether the current page is zoomed in, so the pager can stop page swipes.
 */
@Composable
internal fun ZoomablePage(
    file: java.io.File?,
    contentDescription: String,
    isCurrent: Boolean,
    onZoomedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var failed by remember(file) { mutableStateOf(false) }
    if (file == null || failed) {
        LaunchedEffect(isCurrent) { if (isCurrent) onZoomedChange(false) }
        PageUnavailable(modifier)
        return
    }
    val zoomState = remember(file) { ZoomState() }
    val scope = rememberCoroutineScope()
    val currentOnZoomedChange by rememberUpdatedState(onZoomedChange)
    // Changing page resets the zoom.
    LaunchedEffect(zoomState, isCurrent) { if (!isCurrent) zoomState.reset() }
    val zoomed = zoomState.zoom.isZoomed
    LaunchedEffect(zoomState, isCurrent, zoomed) { if (isCurrent) currentOnZoomedChange(zoomed) }

    val context = LocalPlatformContext.current
    val request = remember(context, file) {
        ImageRequest.Builder(context)
            .data(file)
            // Full resolution (up to Coil's 4096 px cap) for zooming, instead of the view's size.
            .size(coil3.size.Size.ORIGINAL)
            .precision(Precision.INEXACT)
            .build()
    }
    Box(
        modifier = modifier
            .clipToBounds()
            .onSizeChanged { zoomState.containerSize = it.toSize() }
            .pointerInput(zoomState, isCurrent) {
                if (isCurrent) {
                    detectTapGestures(onDoubleTap = { point -> scope.launch { zoomState.toggleAt(point) } })
                }
            }
            // At 1× a one-finger drag is not consumed, so the pager can swipe; a pinch always zooms.
            .transformable(
                state = zoomState.transformableState,
                canPan = { zoomState.zoom.isZoomed },
                enabled = isCurrent,
            ),
    ) {
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            // About 90 % brightness in dark mode, as every receipt image (plan, risk R8).
            colorFilter = ReceiptVaultTheme.imageColorFilter,
            onSuccess = { state -> zoomState.imageSize = state.painter.intrinsicSize },
            onError = { failed = true },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val zoom = zoomState.zoom
                    scaleX = zoom.scale
                    scaleY = zoom.scale
                    translationX = zoom.offset.x
                    translationY = zoom.offset.y
                },
        )
    }
}

/**
 * "This page can't be shown." in a dashed frame on the screen background, centred on the desk (the design's
 * "unavailable" page), for a page whose file is missing or unreadable.
 */
@Composable
private fun PageUnavailable(modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    val shape = RoundedCornerShape(4.dp)
    Box(modifier = modifier.padding(16.dp), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(max = 220.dp)
                .heightIn(max = 300.dp)
                .fillMaxSize()
                .clip(shape)
                .background(colors.bg)
                .drawBehind {
                    val stroke = 1.5.dp.toPx()
                    val corner = 4.dp.toPx()
                    drawRoundRect(
                        color = colors.fadedInk,
                        topLeft = Offset(stroke / 2, stroke / 2),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = CornerRadius(corner, corner),
                        style = Stroke(
                            width = stroke,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
                        ),
                    )
                }
                .padding(16.dp)
                .testTag(ReceiptDetailTestTags.PAGE_UNAVAILABLE),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_broken_image),
                contentDescription = null,
                tint = colors.fadedInk,
                modifier = Modifier.size(32.dp),
            )
            Text(
                text = stringResource(R.string.detail_page_unavailable),
                style = ReceiptVaultTheme.type.body,
                color = colors.ink,
                textAlign = TextAlign.Center,
            )
        }
    }
}
