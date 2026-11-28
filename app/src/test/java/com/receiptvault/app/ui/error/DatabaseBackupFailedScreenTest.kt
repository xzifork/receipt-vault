package com.receiptvault.app.ui.error

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.R
import com.receiptvault.app.data.DatabaseBackupFailure
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The backup-failed screen's two variants and its button (docs/plans/step-3c-trash.md, section 3.5). */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS")
class DatabaseBackupFailedScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int) = composeRule.activity.getString(id)

    private var closes = 0

    private fun setScreen(failure: DatabaseBackupFailure) {
        composeRule.setContent {
            ReceiptVaultTheme { DatabaseBackupFailedScreen(failure = failure, onClose = { closes++ }) }
        }
    }

    @Test
    fun notEnoughSpace_saysHowMuchToFree_roundedUp_andNoCode() {
        setScreen(DatabaseBackupFailure(DatabaseBackupFailure.Reason.NO_SPACE, missingBytes = 14_200_000))
        composeRule.onNodeWithText(string(R.string.database_backup_failed_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.database_error_do_not_uninstall)).assertIsDisplayed()
        composeRule.onNodeWithTag(DatabaseBackupFailedTestTags.NEXT_STEP).assertTextEquals(
            "There is not enough free storage for the copy. Free up at least 15 MB, then close Receipt Vault " +
                "and open it again.",
        )
    }

    @Test
    fun anyOtherCause_showsTheCode_andNoStorageAdvice() {
        setScreen(DatabaseBackupFailure(DatabaseBackupFailure.Reason.COPY_IO))
        composeRule.onNodeWithTag(DatabaseBackupFailedTestTags.NEXT_STEP).assertTextEquals(
            "Close Receipt Vault and open it again. If this keeps happening, keep the app installed and report " +
                "the problem with this code: copy-io",
        )
    }

    @Test
    fun closeButton_callsBack() {
        setScreen(DatabaseBackupFailure(DatabaseBackupFailure.Reason.COPY_HASH))
        // The screen scrolls when it is taller than the window.
        composeRule.onNodeWithText(string(R.string.database_backup_failed_close)).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(DatabaseBackupFailedTestTags.CLOSE).performClick()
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
