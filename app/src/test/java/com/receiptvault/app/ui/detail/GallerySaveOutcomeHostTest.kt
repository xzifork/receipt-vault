package com.receiptvault.app.ui.detail

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.GalleryPage
import com.receiptvault.app.data.GallerySaveJobs
import com.receiptvault.app.data.GallerySaveResult
import com.receiptvault.app.ui.components.AppSnackbarHost
import com.receiptvault.app.ui.components.LocalScreenInert
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * [GallerySaveOutcomeHost] shows each finished save exactly once, on exactly one screen: two hosts stand for the receipt
 * screen and the list, only the one "on top" (not inert) shows anything, like after Back. A message counts as shown only
 * once it appeared; one that waited behind another message, or a dialog not yet closed, moves on to the next screen.
 */
@RunWith(AndroidJUnit4::class)
class GallerySaveOutcomeHostTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var result: GallerySaveResult = GallerySaveResult.Saved(1)
    private val jobs = GallerySaveJobs(scope) { result }
    private val saved = "Saved to the Receipt Vault folder."

    /** Which screen is on top: "A" (the receipt screen), "B" (the list) or both (never in the app; for one test). */
    private var aOnTop by mutableStateOf(true)
    private var bOnTop by mutableStateOf(false)

    /** A message already showing on A, in front of the gallery's. */
    private var otherMessageOnA by mutableStateOf(false)

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Composable
    private fun Screen(tag: String, onTop: Boolean, other: Boolean = false) {
        val snackbars = remember { SnackbarHostState() }
        if (other) {
            LaunchedEffect(Unit) { snackbars.showSnackbar("Other message", duration = SnackbarDuration.Indefinite) }
        }
        CompositionLocalProvider(LocalScreenInert provides !onTop) {
            Column(Modifier.testTag(tag)) {
                GallerySaveOutcomeHost(jobs, snackbars)
                AppSnackbarHost(snackbars)
            }
        }
    }

    private fun setScreens() {
        composeRule.setContent {
            ReceiptVaultTheme {
                Column {
                    Screen("A", aOnTop, otherMessageOnA)
                    Screen("B", bOnTop)
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun finishASave(with: GallerySaveResult = GallerySaveResult.Saved(1)) {
        result = with
        val before = jobs.outcomes.value.size
        assertTrue(jobs.start(receiptId = jobs.outcomes.value.size + 1L, pages = listOf(GalleryPage(1, File("p.jpg"), "p.jpg", "image/jpeg"))))
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            jobs.outcomes.value.size > before || jobs.claims.value.isNotEmpty()
        }
        composeRule.waitForIdle()
    }

    private fun savedOn(screen: String) = composeRule.onAllNodes(hasText(saved) and hasAnyAncestor(hasTestTag(screen)))

    private fun onTop(a: Boolean, b: Boolean) {
        composeRule.runOnUiThread {
            aOnTop = a
            bOnTop = b
        }
        composeRule.waitForIdle()
    }

    @Test
    fun aMessageThatAppeared_isNotRepeatedOnTheNextScreen() {
        setScreens()
        finishASave()
        savedOn("A").assertCountEquals(1)

        // Back: the list is on top in the same frame as the receipt screen leaves.
        onTop(a = false, b = true)

        savedOn("A").assertCountEquals(0)
        savedOn("B").assertCountEquals(0)
        assertTrue(jobs.outcomes.value.isEmpty())
        assertTrue(jobs.claims.value.isEmpty())
    }

    @Test
    fun aMessageWaitingBehindAnother_isShownOnTheNextScreenOnTop_onlyThere() {
        composeRule.runOnUiThread { otherMessageOnA = true }
        setScreens()
        finishASave()
        // Claimed by A, but behind A's other message: it has not appeared, and B (not on top) shows nothing.
        savedOn("A").assertCountEquals(0)
        assertEquals(1, jobs.outcomes.value.size)

        onTop(a = false, b = true)

        composeRule.waitUntil(10_000) { savedOn("B").fetchSemanticsNodes().size == 1 }
        savedOn("A").assertCountEquals(0)
        // It is gone once its message ended.
        composeRule.mainClock.advanceTimeBy(10_000)
        composeRule.waitForIdle()
        assertTrue(jobs.outcomes.value.isEmpty())
        savedOn("B").assertCountEquals(0)
    }

    @Test
    fun aMessageCutBeforeItAppeared_byTheScreenBeingRecreated_isShownByTheNewOne() {
        composeRule.runOnUiThread { otherMessageOnA = true }
        setScreens()
        finishASave()
        savedOn("A").assertCountEquals(0)

        // The screen is recreated (as on rotation): a new host, without the other message.
        composeRule.runOnUiThread {
            aOnTop = false
            otherMessageOnA = false
        }
        composeRule.waitForIdle()
        onTop(a = true, b = false)

        composeRule.waitUntil(10_000) { savedOn("A").fetchSemanticsNodes().size == 1 }
        savedOn("B").assertCountEquals(0)
    }

    @Test
    fun evenWithTwoHostsOnTop_exactlyOneShowsAnOutcome() {
        onTop(a = true, b = true)
        setScreens()
        finishASave()

        assertEquals(1, savedOn("A").fetchSemanticsNodes().size + savedOn("B").fetchSemanticsNodes().size)
        assertEquals(1, jobs.claims.value.size)
    }

    @Test
    fun notEnoughSpace_leftBeforeOk_isShownAgainOnTheNextScreen_andOkEndsIt() {
        setScreens()
        finishASave(GallerySaveResult.NoSpace(null))
        composeRule.onAllNodesWithTag(GallerySaveTestTags.NO_SPACE_DIALOG).assertCountEquals(1)

        onTop(a = false, b = true)

        composeRule.onAllNodesWithTag(GallerySaveTestTags.NO_SPACE_DIALOG).assertCountEquals(1)
        assertEquals(1, jobs.outcomes.value.size)
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(GallerySaveTestTags.NO_SPACE_OK).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(GallerySaveTestTags.NO_SPACE_DIALOG).assertCountEquals(0)
        assertTrue(jobs.outcomes.value.isEmpty())
    }

    @Test
    fun aHostThatIsNotEnabled_showsNothing_untilItIs() {
        var enabled by mutableStateOf(false)
        composeRule.setContent {
            ReceiptVaultTheme {
                val snackbars = remember { SnackbarHostState() }
                Column(Modifier.testTag("B")) {
                    GallerySaveOutcomeHost(jobs, snackbars, enabled = enabled)
                    AppSnackbarHost(snackbars)
                }
            }
        }
        finishASave(GallerySaveResult.NoSpace(null))
        composeRule.onAllNodesWithTag(GallerySaveTestTags.NO_SPACE_DIALOG).assertCountEquals(0)
        assertTrue(jobs.claims.value.isEmpty())

        composeRule.runOnUiThread { enabled = true }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(GallerySaveTestTags.NO_SPACE_DIALOG).assertCountEquals(1)
    }
}
