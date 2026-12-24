package com.receiptvault.app.ui.detail

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page zoom's clamping and double-tap math (plain JUnit). */
class ZoomMathTest {

    private val container = Size(1000f, 2000f)

    /** A portrait page that fills the container's width: 1000 × 1500 when fitted. */
    private val content = Size(1000f, 1500f)
    private val center = Offset(500f, 1000f)

    private fun assertOffset(expected: Offset, actual: Offset) {
        assertEquals("x", expected.x, actual.x, 0.01f)
        assertEquals("y", expected.y, actual.y, 0.01f)
    }

    @Test
    fun scaleIsClampedBetweenOneAndFive() {
        assertEquals(1f, ZoomMath.clampScale(0.2f))
        assertEquals(1f, ZoomMath.clampScale(1f))
        assertEquals(3f, ZoomMath.clampScale(3f))
        assertEquals(5f, ZoomMath.clampScale(5f))
        assertEquals(5f, ZoomMath.clampScale(12f))

        var zoom = Zoom.NONE
        repeat(10) { zoom = ZoomMath.transform(zoom, center, 2f, Offset.Zero, content, container) }
        assertEquals(5f, zoom.scale)
        repeat(10) { zoom = ZoomMath.transform(zoom, center, 0.5f, Offset.Zero, content, container) }
        assertEquals(1f, zoom.scale)
        assertOffset(Offset.Zero, zoom.offset)
    }

    @Test
    fun fittedSizeKeepsTheAspectRatio() {
        assertEquals(Size(1000f, 1500f), ZoomMath.fittedSize(Size(2000f, 3000f), container))
        assertEquals(Size(500f, 2000f), ZoomMath.fittedSize(Size(1000f, 4000f), container))
        // Unknown (still loading) or empty: the container.
        assertEquals(container, ZoomMath.fittedSize(Size.Unspecified, container))
        assertEquals(container, ZoomMath.fittedSize(Size(0f, 10f), container))
    }

    @Test
    fun aPageTooLongForTheContainer_hasItsFullWidth_andScrolls() {
        // Whole: three quarters of the width is still readable.
        assertEquals(Size(1000f, 1500f), ZoomMath.pageSize(Size(2000f, 3000f), container))
        assertEquals(Size(750f, 2000f), ZoomMath.pageSize(Size(750f, 2000f), container))
        // Longer: the full width.
        assertEquals(Size(1000f, 4000f), ZoomMath.pageSize(Size(500f, 2000f), container))
        assertEquals(container, ZoomMath.pageSize(Size.Unspecified, container))
        assertEquals(Size.Zero, ZoomMath.pageSize(Size.Zero, Size.Zero))
    }

    @Test
    fun aPlaceOnALongPage_isShownInTheMiddle_asFarAsThePageReaches() {
        val long = Size(1000f, 6000f)
        assertOffset(Offset(0f, 2000f), ZoomMath.offsetShowing(0f, long, container))
        assertOffset(Offset(0f, 600f), ZoomMath.offsetShowing(0.4f, long, container))
        assertOffset(Offset(0f, -2000f), ZoomMath.offsetShowing(1f, long, container))
        // A page that fits does not move.
        assertOffset(Offset.Zero, ZoomMath.offsetShowing(1f, content, container))
    }

    @Test
    fun atOneTimesThePageCannotMove() {
        val zoom = ZoomMath.transform(Zoom.NONE, center, 1f, Offset(300f, -400f), content, container)
        assertEquals(1f, zoom.scale)
        assertOffset(Offset.Zero, zoom.offset)
        assertFalse(zoom.isZoomed)
    }

    @Test
    fun offsetIsClampedSoThePageCannotBeDraggedOffScreen() {
        // At 2×: 2000 × 3000 content in a 1000 × 2000 container can move 500 sideways and 500 up or down.
        assertOffset(Offset(500f, 500f), ZoomMath.maxOffset(2f, content, container))
        val zoomed = Zoom(2f, Offset.Zero)
        assertOffset(
            Offset(500f, -500f),
            ZoomMath.transform(zoomed, center, 1f, Offset(10_000f, -10_000f), content, container).offset,
        )
        assertOffset(
            Offset(120f, -80f),
            ZoomMath.transform(zoomed, center, 1f, Offset(120f, -80f), content, container).offset,
        )
        // At 1.2×: 1800 high fits in 2000, so the page stays vertically centered; 1200 wide can move 100.
        assertOffset(Offset(100f, 0f), ZoomMath.maxOffset(1.2f, content, container))
        assertOffset(
            Offset(-100f, 0f),
            ZoomMath.clampOffset(Offset(-400f, 300f), 1.2f, content, container),
        )
    }

    @Test
    fun zoomKeepsThePointUnderTheFingersInPlace() {
        // Pinch at (800, 1400) from 1× to 2×: that page point must stay at (800, 1400) on screen.
        val centroid = Offset(800f, 1400f)
        val zoom = ZoomMath.transform(Zoom.NONE, centroid, 2f, Offset.Zero, content, container)
        assertEquals(2f, zoom.scale)
        // The page point under the fingers at 1× is the centroid itself; on screen it is now at
        // center + offset + (point - center) * scale.
        val onScreen = center + zoom.offset + (centroid - center) * zoom.scale
        assertOffset(centroid, onScreen)
    }

    @Test
    fun doubleTapTogglesBetweenOneAndTwoAndAHalf() {
        assertEquals(2.5f, ZoomMath.doubleTapZoomFactor(1f))
        val tap = Offset(300f, 600f)
        val zoomedIn = ZoomMath.transform(Zoom.NONE, tap, ZoomMath.doubleTapZoomFactor(1f), Offset.Zero, content, container)
        assertEquals(2.5f, zoomedIn.scale)
        assertTrue(zoomedIn.isZoomed)
        assertOffset(tap, center + zoomedIn.offset + (tap - center) * zoomedIn.scale)

        // A second double tap (anywhere) goes back to 1×, centered.
        val factor = ZoomMath.doubleTapZoomFactor(zoomedIn.scale)
        assertEquals(0.4f, factor, 0.0001f)
        val zoomedOut = ZoomMath.transform(zoomedIn, Offset(900f, 100f), factor, Offset.Zero, content, container)
        assertEquals(1f, zoomedOut.scale)
        assertOffset(Offset.Zero, zoomedOut.offset)

        // From any zoom level, a double tap goes back to 1×.
        assertEquals(1f / 4f, ZoomMath.doubleTapZoomFactor(4f))
    }

    @Test
    fun resetIsOneTimesCentered() {
        assertEquals(Zoom(1f, Offset.Zero), Zoom.NONE)
        assertFalse(Zoom.NONE.isZoomed)
    }

    @Test
    fun unspecifiedCentroidZoomsAroundTheCenter() {
        val zoom = ZoomMath.transform(Zoom.NONE, Offset.Unspecified, 2f, Offset.Zero, content, container)
        assertEquals(2f, zoom.scale)
        assertOffset(Offset.Zero, zoom.offset)
    }
}
