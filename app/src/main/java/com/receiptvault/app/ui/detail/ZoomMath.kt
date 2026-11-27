package com.receiptvault.app.ui.detail

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import kotlin.math.max
import kotlin.math.min

/**
 * How a page is zoomed: the page is scaled by [scale] around the center of its container, then moved by [offset]
 * (in pixels).
 */
data class Zoom(val scale: Float, val offset: Offset) {
    /** True above 1×: drags then move the page instead of changing page. */
    val isZoomed: Boolean get() = scale > ZoomMath.MIN_SCALE

    companion object {
        /** 1×, centered: the page fitted to the screen. */
        val NONE = Zoom(ZoomMath.MIN_SCALE, Offset.Zero)
    }
}

/**
 * The clamping and double-tap math of the page zoom, as pure functions (tested with plain JUnit).
 *
 * Coordinates are in pixels relative to the container's top-left corner. "Content" is the page image as fitted
 * into the container at 1× (ContentScale.Fit).
 */
object ZoomMath {
    const val MIN_SCALE = 1f
    const val MAX_SCALE = 5f

    /** A double tap at 1× zooms to this scale at the tapped point. */
    const val DOUBLE_TAP_SCALE = 2.5f

    fun clampScale(scale: Float): Float = scale.coerceIn(MIN_SCALE, MAX_SCALE)

    /**
     * The size of content with [intrinsic] size fitted into [container] (ContentScale.Fit). An unknown or empty
     * intrinsic size (the image is still loading) counts as filling the container.
     */
    fun fittedSize(intrinsic: Size, container: Size): Size {
        if (!intrinsic.isSpecified || intrinsic.width <= 0f || intrinsic.height <= 0f) return container
        if (container.width <= 0f || container.height <= 0f) return container
        val factor = min(container.width / intrinsic.width, container.height / intrinsic.height)
        return Size(intrinsic.width * factor, intrinsic.height * factor)
    }

    /**
     * The largest offset on each axis at [scale], so the page cannot be dragged off-screen: an axis on which the
     * scaled content is smaller than the container stays centered (0); a larger one can move until its edge
     * reaches the container's edge.
     */
    fun maxOffset(scale: Float, content: Size, container: Size): Offset = Offset(
        max(0f, (content.width * scale - container.width) / 2f),
        max(0f, (content.height * scale - container.height) / 2f),
    )

    fun clampOffset(offset: Offset, scale: Float, content: Size, container: Size): Offset {
        val limit = maxOffset(scale, content, container)
        return Offset(offset.x.coerceIn(-limit.x, limit.x), offset.y.coerceIn(-limit.y, limit.y))
    }

    /**
     * One gesture step: zoom by [zoomChange] around [centroid] (the point under the fingers, or the tapped point,
     * stays where it is), then move by [pan]. The scale is clamped to [MIN_SCALE]..[MAX_SCALE], then the offset
     * with [clampOffset]. A [centroid] that is not specified means the container's center.
     */
    fun transform(
        current: Zoom,
        centroid: Offset,
        zoomChange: Float,
        pan: Offset,
        content: Size,
        container: Size,
    ): Zoom {
        val scale = clampScale(current.scale * zoomChange)
        // The zoom actually applied after clamping, so the point under the fingers stays put at the limits too.
        val appliedZoom = scale / current.scale
        val center = Offset(container.width / 2f, container.height / 2f)
        val fromCenter = if (centroid.isSpecified) centroid - center else Offset.Zero
        // A point at fromCenter stays put when the offset follows: offset' = fromCenter * (1 - z) + offset * z.
        val offset = fromCenter * (1f - appliedZoom) + current.offset * appliedZoom + pan
        return Zoom(scale, clampOffset(offset, scale, content, container))
    }

    /**
     * The zoom factor a double tap animates by: at 1× it zooms in to [DOUBLE_TAP_SCALE]; when zoomed in, it
     * zooms back out to 1× (where [clampOffset] re-centers the page).
     */
    fun doubleTapZoomFactor(currentScale: Float): Float =
        if (currentScale > MIN_SCALE) MIN_SCALE / currentScale else DOUBLE_TAP_SCALE / currentScale
}
