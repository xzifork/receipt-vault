package com.receiptvault.app.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The tap guard (docs/plans/step-4f-simplify.md, B17): for [TAP_GUARD_MILLIS] after the guarded content appears, taps
 * on it do nothing and a deliberate tap after that works as usual; while blocked, every tap on it does nothing.
 */
@RunWith(AndroidJUnit4::class)
class TapGuardTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var taps = 0
    private var blocked by mutableStateOf(false)

    private fun frames(n: Int) = repeat(n) { composeRule.mainClock.advanceTimeByFrame() }

    private fun tapTheContent() = composeRule.onRoot().performTouchInput { click(center) }

    private fun showGuarded(guardOnAppear: Boolean = true) {
        composeRule.setContent {
            Box(
                Modifier
                    .fillMaxSize()
                    .tapGuard(blocked = blocked, guardOnAppear = guardOnAppear)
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
    fun aTapRightAfterAppearing_doesNothing_andOneAMomentLaterWorks() {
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
    }

    @Test
    fun aTestThatWaitsForIdle_waitsTheGuardOut() {
        showGuarded()
        tapTheContent()
        composeRule.waitForIdle()
        assertEquals(1, taps)
    }

    @Test
    fun withoutTheAppearGuard_aTapRightAfterAppearingWorks() {
        composeRule.mainClock.autoAdvance = false
        showGuarded(guardOnAppear = false)
        frames(2)
        tapTheContent()
        frames(2)
        assertEquals(1, taps)
    }

    @Test
    fun whileBlocked_everyTapDoesNothing_andOnceUnblockedATapWorksAtOnce() {
        composeRule.mainClock.autoAdvance = false
        blocked = true
        showGuarded(guardOnAppear = false)
        composeRule.mainClock.advanceTimeBy(TAP_GUARD_MILLIS + 50)
        tapTheContent()
        frames(2)
        assertEquals(0, taps)

        set { blocked = false }
        frames(2)
        tapTheContent()
        frames(2)
        assertEquals(1, taps)
    }
}
