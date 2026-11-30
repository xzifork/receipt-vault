package com.receiptvault.app.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The tap guard: for [TAP_GUARD_MILLIS] after the guarded content appears or its key changes, and after a dialog over
 * it closes, taps on it do nothing; a deliberate tap after that works as usual.
 */
@RunWith(AndroidJUnit4::class)
class TapGuardTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var taps = 0
    private var key by mutableIntStateOf(0)
    private var dialog by mutableStateOf(false)

    private fun frames(n: Int) = repeat(n) { composeRule.mainClock.advanceTimeByFrame() }

    private fun tapTheContent() = composeRule.onRoot().performTouchInput { click(center) }

    private fun showGuarded() {
        composeRule.setContent {
            Box(
                Modifier
                    .fillMaxSize()
                    .tapGuard(key)
                    .clickable { taps++ },
            )
        }
        composeRule.waitForIdle()
    }

    private fun set(block: () -> Unit) {
        composeRule.runOnUiThread(block)
        Snapshot.sendApplyNotifications()
    }

    @Test
    fun aTapRightAfterAppearingOrAKeyChange_doesNothing_andOneAMomentLaterWorks() {
        composeRule.mainClock.autoAdvance = false
        showGuarded()
        frames(2)
        tapTheContent()
        frames(2)
        assertEquals(0, taps)

        composeRule.mainClock.advanceTimeBy(TAP_GUARD_MILLIS + 50)
        tapTheContent()
        frames(2)
        assertEquals(1, taps)

        set { key++ }
        frames(3)
        tapTheContent()
        frames(2)
        assertEquals(1, taps)

        composeRule.mainClock.advanceTimeBy(400)
        tapTheContent()
        frames(2)
        assertEquals(2, taps)
    }

    @Test
    fun aTestThatWaitsForIdle_waitsTheGuardOut() {
        showGuarded()
        tapTheContent()
        composeRule.waitForIdle()
        assertEquals(1, taps)
    }

    @Test
    fun aTapRightAfterADialogCloses_neverReachesTheScreenBeneath() {
        composeRule.setContent {
            ReceiptVaultTheme {
                TapGuardBox(Modifier.fillMaxSize()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .testTag("screen")
                            .clickable { taps++ },
                    )
                    if (dialog) {
                        BlockingDialog(title = "Title", message = "Message", onOk = { dialog = false })
                    }
                }
            }
        }
        composeRule.waitForIdle()
        set { dialog = true }
        composeRule.waitForIdle()
        val ok = composeRule.onNodeWithTag(DialogTestTags.OK).fetchSemanticsNode().boundsInRoot.center

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(DialogTestTags.OK).performClick()
        frames(2)
        assertEquals(0, composeRule.onAllNodesWithTag(DialogTestTags.OK).fetchSemanticsNodes().size)
        // The second tap of a double tap on OK lands on the screen the dialog uncovered.
        composeRule.onNodeWithTag("screen").performTouchInput { click(ok) }
        frames(2)
        assertEquals(0, taps)

        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag("screen").performTouchInput { click(ok) }
        frames(2)
        assertEquals(1, taps)
    }
}
