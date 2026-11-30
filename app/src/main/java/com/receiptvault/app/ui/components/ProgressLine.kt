package com.receiptvault.app.ui.components

import android.animation.ValueAnimator
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect

/** Whether the phone runs animations at all (the animator duration scale is not 0). */
@Composable
internal fun animationsEnabled(): Boolean = remember { ValueAnimator.areAnimatorsEnabled() }

/**
 * A thin indeterminate line: a 40 % segment of [color] runs left to right over [trackColor] (1.4 s per pass). When
 * the phone's animations are off, the segment stands still from 30 % to 70 %. Decorative: callers give the surrounding
 * text or node the label TalkBack reads.
 */
@Composable
fun IndeterminateLine(color: Color, trackColor: Color, modifier: Modifier = Modifier) {
    if (!animationsEnabled()) {
        Canvas(modifier) { drawSegment(trackColor, color, start = 0.3f, end = 0.7f) }
        return
    }
    val transition = rememberInfiniteTransition(label = "indeterminate line")
    val position by transition.animateFloat(
        initialValue = -0.4f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1400, easing = LinearEasing), RepeatMode.Restart),
        label = "indeterminate line position",
    )
    Canvas(modifier) { drawSegment(trackColor, color, start = position, end = position + 0.4f) }
}

/** Fills the track, then the part of it from [start] to [end] (fractions of the width, clipped to the track). */
internal fun DrawScope.drawSegment(trackColor: Color, color: Color, start: Float, end: Float) {
    drawRect(trackColor)
    clipRect {
        val from = size.width * start.coerceIn(0f, 1f)
        val to = size.width * end.coerceIn(0f, 1f)
        if (to > from) {
            drawRect(color, topLeft = Offset(from, 0f), size = Size(to - from, size.height))
        }
    }
}
