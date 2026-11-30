package com.receiptvault.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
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
 * How long taps are ignored after the content under the finger changed: long enough for the second tap of a double
 * tap (or a tap aimed at what was there a moment ago), short enough never to be in the way of a deliberate tap.
 */
const val TAP_GUARD_MILLIS = 350L

/**
 * What you see is what you tap: for [TAP_GUARD_MILLIS] after this content first appears and after every change of
 * [key], every finger that touches it is ignored (all its pointer events, from its down until it lifts, are consumed
 * before anything inside sees them), so a tap meant for what was there a moment ago (the second tap of a double tap; a
 * tap aimed just as a screen, a job's step or a list's rows changed) does nothing instead of pressing whatever is there
 * now. A finger that was already down when the guard started is not cut off: a drag, scroll or pinch in progress goes
 * on. Taps after that work as usual. [blocked] true consumes every pointer event, for as long as it is true (a sheet
 * sliding away, a screen that is not on top), and a finger that touches it meanwhile stays ignored until it lifts.
 *
 * The time comes from the frame clock and the events' own times, so a paused test clock drives it. While the guard is
 * on it waits for frames, so a test that waits for idle also waits it out. TalkBack and keyboard actions are not
 * pointer events and are not affected.
 */
fun Modifier.tapGuard(key: Any? = Unit, blocked: Boolean = false): Modifier =
    this then TapGuardElement(key, blocked, guardOnAppear = true, handle = null)

/**
 * A guard that the content inside it can restart: a dialog, sheet or full-screen layer that closes calls
 * [LocalTapGuard]'s [TapGuardHandle.restart], so the screen it uncovers ignores taps for a moment, like after a change
 * of [key]. Each screen of the back stack, and the app's content as a whole, sits in one. [guardOnAppear] false: no
 * guard when it first appears (only after a change of [key] or a restart). [blocked] as for [tapGuard].
 */
@Composable
fun TapGuardBox(
    modifier: Modifier = Modifier,
    key: Any? = Unit,
    guardOnAppear: Boolean = true,
    blocked: Boolean = false,
    content: @Composable () -> Unit,
) {
    val handle = remember { TapGuardHandle() }
    Box(modifier.then(TapGuardElement(key, blocked, guardOnAppear, handle))) {
        CompositionLocalProvider(LocalTapGuard provides handle, content = content)
    }
}

/**
 * True inside a screen that no longer takes input: one being covered by the screen opened over it, or one sliding away
 * after Back. Its dialogs and sheets (separate windows, which would stay on top and tappable) are not shown meanwhile.
 */
val LocalScreenInert = compositionLocalOf { false }

/** The innermost [TapGuardBox]'s handle; null outside one (a screen shown on its own, in a test or a screenshot). */
val LocalTapGuard = staticCompositionLocalOf<TapGuardHandle?> { null }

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

/** Restarts the guard of a [TapGuardBox]. */
class TapGuardHandle internal constructor() {
    internal var node: TapGuardNode? = null

    /** Ignores taps on the guarded content for [TAP_GUARD_MILLIS] from now. */
    fun restart() {
        node?.restart()
    }
}

/**
 * For a layer drawn over the screen (a dialog, a sheet, the note editor): when it leaves the composition, the screen it
 * uncovers ignores taps for a moment ([TapGuardBox]).
 */
@Composable
fun GuardTheScreenBeneathOnClose() {
    val guard = LocalTapGuard.current
    DisposableEffect(guard) { onDispose { guard?.restart() } }
}

private data class TapGuardElement(
    val key: Any?,
    val blocked: Boolean,
    val guardOnAppear: Boolean,
    val handle: TapGuardHandle?,
) : ModifierNodeElement<TapGuardNode>() {
    override fun create() = TapGuardNode(key, blocked, guardOnAppear, handle)

    override fun update(node: TapGuardNode) {
        node.blocked = blocked
        if (node.handle !== handle) {
            node.handle?.takeIf { it.node === node }?.node = null
            node.handle = handle
            handle?.node = node
        }
        if (node.key != key) {
            node.key = key
            node.restart()
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "tapGuard"
        properties["key"] = key
        properties["blocked"] = blocked
    }
}

internal class TapGuardNode(
    var key: Any?,
    var blocked: Boolean,
    private val guardOnAppear: Boolean,
    var handle: TapGuardHandle?,
) : Modifier.Node(), PointerInputModifierNode {
    /** Events up to (not including) this uptime are consumed; [Long.MAX_VALUE] until the guard's first frame. */
    private var guardedUntil = Long.MIN_VALUE
    private var job: Job? = null

    /** The fingers that touched down while the guard was on (or while [blocked]): ignored until they lift. */
    private val ignoredPointers = mutableSetOf<PointerId>()

    override fun onAttach() {
        handle?.node = this
        if (guardOnAppear) restart()
    }

    override fun onDetach() {
        if (handle?.node === this) handle?.node = null
        job = null
        guardedUntil = Long.MIN_VALUE
        ignoredPointers.clear()
    }

    fun restart() {
        if (!isAttached) return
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
            // Only a finger that touches down while the guard is on is ignored, so a gesture already in progress when
            // the guard restarts (a list's rows changing under a scroll) goes on.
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
