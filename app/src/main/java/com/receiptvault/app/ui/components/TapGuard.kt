package com.receiptvault.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * How long a dialog or sheet ignores taps after it appears: long enough for the second tap of the double tap that
 * opened it, short enough never to be in the way of a deliberate tap.
 */
const val TAP_GUARD_MILLIS = 350L

/**
 * What you see is what you tap, for dialogs, sheets and screens that are not on top (docs/plans/step-4f-simplify.md,
 * B17):
 * - [guardOnAppear] (dialogs and sheets): for [TAP_GUARD_MILLIS] after this content first appears, every finger that
 *   touches it is ignored (all its pointer events, from its down until it lifts, are consumed before anything inside
 *   sees them), so the second tap of the double tap that opened it does nothing instead of pressing one of its buttons.
 *   Taps after that work as usual.
 * - [blocked] true consumes every pointer event, for as long as it is true (a sheet sliding away, a screen that is not
 *   on top), and a finger that touches it meanwhile stays ignored until it lifts.
 *
 * A finger that was already down when the content appeared is not cut off. The time comes from the frame clock and the
 * events' own times, so a paused test clock drives it. While the guard is on it waits for frames, so a test that waits
 * for idle also waits it out. TalkBack and keyboard actions are not pointer events and are not affected.
 */
fun Modifier.tapGuard(blocked: Boolean = false, guardOnAppear: Boolean = true): Modifier =
    this then TapGuardElement(blocked, guardOnAppear)

/**
 * True inside a screen that no longer takes input: one being covered by the screen opened over it, or one sliding away
 * after Back. Its dialogs and sheets (separate windows, which would stay on top and tappable) are not shown meanwhile.
 */
val LocalScreenInert = compositionLocalOf { false }

/**
 * False for [TAP_GUARD_MILLIS] after the calling content first appears, then true: for what a guard cannot cover,
 * such as a dialog's or sheet's tap outside it, which must not close it while it may still be the second tap of the
 * double tap that opened it. The time comes from the frame clock, like the guard's.
 */
@Composable
fun rememberAppearGuardPassed(): Boolean {
    var passed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        do {
            val now = withFrameMillis { it }
        } while (now - start < TAP_GUARD_MILLIS)
        passed = true
    }
    return passed
}

private data class TapGuardElement(
    val blocked: Boolean,
    val guardOnAppear: Boolean,
) : ModifierNodeElement<TapGuardNode>() {
    override fun create() = TapGuardNode(blocked, guardOnAppear)

    override fun update(node: TapGuardNode) {
        node.blocked = blocked
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "tapGuard"
        properties["blocked"] = blocked
        properties["guardOnAppear"] = guardOnAppear
    }
}

private class TapGuardNode(
    var blocked: Boolean,
    private val guardOnAppear: Boolean,
) : Modifier.Node(), PointerInputModifierNode {
    /** Events up to (not including) this uptime are consumed; [Long.MAX_VALUE] until the guard's first frame. */
    private var guardedUntil = Long.MIN_VALUE
    private var job: Job? = null

    /** The fingers that touched down while the guard was on (or while [blocked]): ignored until they lift. */
    private val ignoredPointers = mutableSetOf<PointerId>()

    override fun onAttach() {
        if (guardOnAppear) startGuard()
    }

    override fun onDetach() {
        job = null
        guardedUntil = Long.MIN_VALUE
        ignoredPointers.clear()
    }

    private fun startGuard() {
        guardedUntil = Long.MAX_VALUE
        job?.cancel()
        job = coroutineScope.launch {
            val start = withFrameMillis { it }
            guardedUntil = start + TAP_GUARD_MILLIS
            // Waiting for frames until the guard ends keeps a test's "wait for idle" waiting too.
            do {
                val now = withFrameMillis { it }
            } while (now < guardedUntil)
            guardedUntil = Long.MIN_VALUE
        }
    }

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        // The first pass runs from the outside in, so nothing inside sees an event consumed here as unconsumed.
        if (pass != PointerEventPass.Initial) return
        pointerEvent.changes.forEach { change ->
            // Only a finger that touches down while the guard is on is ignored, so a gesture already in progress goes
            // on.
            if (change.changedToDownIgnoreConsumed() && (blocked || change.uptimeMillis < guardedUntil)) {
                ignoredPointers += change.id
            }
            if (blocked || change.id in ignoredPointers) change.consume()
            if (change.changedToUpIgnoreConsumed()) ignoredPointers -= change.id
        }
    }

    override fun onCancelPointerInput() {
        ignoredPointers.clear()
    }
}
