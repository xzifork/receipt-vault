package com.receiptvault.app.ui.error

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.R
import com.receiptvault.app.data.DatabaseBackupFailure
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The one database-error screen (docs/plans/step-4f-simplify.md, B11): its title and first line for every cause, its
 * one line on what to do (the database can't be used; the safety copy needs space; another safety-copy failure with
 * its code), and "Close app" only after a failed safety copy (docs/plans/step-3c-trash.md, section 3.5).
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS")
class DatabaseErrorScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int) = composeRule.activity.getString(id)

    private var closes = 0

    private fun setScreen(failure: DatabaseBackupFailure?) {
        composeRule.setContent {
            ReceiptVaultTheme { DatabaseErrorScreen(failure = failure, onClose = { closes++ }) }
        }
    }

    private fun assertTitleAndFirstLine() {
        composeRule.onNodeWithText("Receipts can't be opened").assertIsDisplayed()
        composeRule.onNodeWithText("Don't uninstall the app. That deletes all receipts.").assertIsDisplayed()
        // No reassurance line.
        composeRule.onAllNodesWithText("safe", substring = true).assertCountEquals(0)
    }

    @Test
    fun theDatabaseCantBeUsed_saysToInstallTheNewestBuild_withoutAButton() {
        setScreen(failure = null)
        assertTitleAndFirstLine()
        composeRule.onNodeWithTag(DatabaseErrorTestTags.NEXT_STEP)
            .assertTextEquals("Install the newest build. If that doesn't help, keep the app and report the problem.")
        composeRule.onAllNodesWithTag(DatabaseErrorTestTags.CLOSE).assertCountEquals(0)
    }

    @Test
    fun aSafetyCopyWithoutEnoughSpace_saysHowMuchToFree_roundedUp_andNoCode() {
        setScreen(DatabaseBackupFailure(DatabaseBackupFailure.Reason.NO_SPACE, missingBytes = 14_200_000))
        assertTitleAndFirstLine()
        composeRule.onNodeWithTag(DatabaseErrorTestTags.NEXT_STEP)
            .assertTextEquals("Free 15 MB, then close and reopen the app.")
        composeRule.onNodeWithTag(DatabaseErrorTestTags.CLOSE).assertIsDisplayed()
    }

    @Test
    fun anyOtherSafetyCopyFailure_showsTheCode_andNoStorageAdvice() {
        setScreen(DatabaseBackupFailure(DatabaseBackupFailure.Reason.COPY_IO))
        assertTitleAndFirstLine()
        composeRule.onNodeWithTag(DatabaseErrorTestTags.NEXT_STEP)
            .assertTextEquals("Close and reopen the app. If it keeps happening, report code copy-io.")
    }

    @Test
    fun closeButton_callsBack() {
        setScreen(DatabaseBackupFailure(DatabaseBackupFailure.Reason.COPY_HASH))
        // The button stays fixed at the bottom, outside the scrolling content.
        composeRule.onNodeWithText(string(R.string.database_error_close)).assertIsDisplayed()
        composeRule.onNodeWithTag(DatabaseErrorTestTags.CLOSE).performClick()
        composeRule.waitForIdle()
        assertEquals(1, closes)
    }

    @Test
    fun theAmountIsRoundedUpToWholeMegabytes_atLeastOne() {
        assertEquals(1_000_000L, roundUpToWholeMegabytes(1))
        assertEquals(1_000_000L, roundUpToWholeMegabytes(0))
        assertEquals(1_000_000L, roundUpToWholeMegabytes(1_000_000))
        assertEquals(2_000_000L, roundUpToWholeMegabytes(1_000_001))
        assertEquals(15_000_000L, roundUpToWholeMegabytes(14_200_000))
    }
}
