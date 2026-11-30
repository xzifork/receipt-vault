package com.receiptvault.app.ui

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import com.receiptvault.app.data.DatabaseBackupFailure
import com.receiptvault.app.ui.error.DatabaseBackupFailedScreen
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The 200 % font set (docs/plans/step-4b-ui-polish.md, section 6.1), in light mode. The font scale is set through the
 * configuration (`@Config(fontScale = 2f)`), not inside the composition, so dialogs and sheets, which are separate
 * windows, are scaled too.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-" + RobolectricDeviceQualifiers.Pixel7, fontScale = 2f)
class FontScaleScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setUp() {
        composeRule.activity.enableEdgeToEdge()
    }

    private fun capture(name: String) = composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    /** The content scrolls and "Close app" stays at the bottom. */
    @Test
    fun font200_database_backup_failed() {
        composeRule.setContent {
            ReceiptVaultTheme {
                DatabaseBackupFailedScreen(DatabaseBackupFailure(DatabaseBackupFailure.Reason.COPY_IO), onClose = {})
            }
        }
        composeRule.waitForIdle()
        capture("font200_database_backup_failed")
    }
}
