package com.receiptvault.app.ui.backup

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * What you see is what you tap on the job surface: when its kind changes (reading → question → progress → result), a
 * tap aimed at the button that was there a moment ago never presses the button now in its place, and a deliberate tap a
 * moment later works as usual.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class BackupSurfaceTapTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val calls = mutableListOf<String>()
    private var state: BackupDialogState by mutableStateOf(BackupSamples.restoreQuestion)

    private fun show(initial: BackupDialogState) {
        state = initial
        composeRule.setContent {
            ReceiptVaultTheme {
                BackupSurface(
                    state = state,
                    onCancel = { calls += "cancel" },
                    onRestore = { calls += "restore" },
                    onDismissQuestion = { calls += "dismiss" },
                    onDone = { calls += "done" },
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun bounds(tag: String): Rect = composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun frames(n: Int) = repeat(n) { composeRule.mainClock.advanceTimeByFrame() }

    private fun tap(point: Offset) = composeRule.onRoot().performTouchInput { click(point) }

    /** With the clock paused: sets the state, as the job does, and lets [framesBefore] frames pass. */
    private fun changeTo(next: BackupDialogState, framesBefore: Int = 2) {
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread { state = next }
        Snapshot.sendApplyNotifications()
        frames(framesBefore)
    }

    @Test
    fun aDoubleTapOnRestore_neverCancelsTheRestoreThatStarted() {
        show(BackupSamples.restoreQuestion)
        val restore = bounds(BackupTestTags.RESTORE).center
        composeRule.mainClock.autoAdvance = false

        tap(restore)
        // What the job does on Restore: the question becomes the restore's progress, with its full-width Cancel.
        changeTo(BackupDialogState.Progress(restore = true, phase = BackupPhase.CHECKING, fraction = null))
        composeRule.onNodeWithTag(BackupTestTags.PROGRESS).fetchSemanticsNode()
        tap(restore)
        frames(2)

        assertEquals(listOf("restore"), calls)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertFalse("Cancel lies where Restore was", bounds(BackupTestTags.CANCEL).intersect(Rect(restore, 1f)).isEmpty)
        assertEquals(listOf("restore"), calls)
    }

    @Test
    fun aTapOnCancelJustAsReadingFinishes_neverStartsTheRestore() {
        show(BackupSamples.restoreReading)
        val cancel = bounds(BackupTestTags.CANCEL)
        // The right half of the full-width Cancel, where the question's Restore appears.
        val point = Offset(cancel.left + cancel.width * 0.75f, cancel.center.y)

        changeTo(BackupSamples.restoreQuestion)
        composeRule.onNodeWithTag(BackupTestTags.RESTORE).fetchSemanticsNode()
        tap(point)
        frames(2)

        assertEquals(emptyList<String>(), calls)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertFalse("Restore lies where Cancel was", bounds(BackupTestTags.RESTORE).intersect(Rect(point, 1f)).isEmpty)
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun aTapOnCancelJustAsTheExportFinishes_neverPressesDone() {
        show(BackupSamples.exportProgress)
        val cancel = bounds(BackupTestTags.CANCEL).center

        changeTo(BackupSamples.exportDone)
        composeRule.onNodeWithTag(BackupTestTags.OK).fetchSemanticsNode()
        tap(cancel)
        frames(2)

        assertEquals(emptyList<String>(), calls)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertFalse("Done lies where Cancel was", bounds(BackupTestTags.OK).intersect(Rect(cancel, 1f)).isEmpty)
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun aDeliberateTapAMomentAfterTheChange_works() {
        show(BackupSamples.restoreReading)
        val cancel = bounds(BackupTestTags.CANCEL)
        val point = Offset(cancel.left + cancel.width * 0.75f, cancel.center.y)

        changeTo(BackupSamples.restoreQuestion)
        composeRule.mainClock.advanceTimeBy(400)
        tap(point)
        frames(2)

        assertEquals(listOf("restore"), calls)
    }

    @Test
    fun progressUpdatesOfTheSameKind_neverBlockCancel() {
        show(BackupSamples.exportProgress)
        val cancel = bounds(BackupTestTags.CANCEL).center
        composeRule.mainClock.autoAdvance = false
        composeRule.mainClock.advanceTimeBy(400)

        // The amount changes every few frames while the export runs; Cancel stays where it is and keeps working.
        composeRule.runOnUiThread { state = BackupSamples.exportProgress.copy(fraction = 0.6f, sizeDone = "250 MB") }
        Snapshot.sendApplyNotifications()
        frames(1)
        tap(cancel)
        frames(2)

        assertEquals(listOf("cancel"), calls)
    }
}
