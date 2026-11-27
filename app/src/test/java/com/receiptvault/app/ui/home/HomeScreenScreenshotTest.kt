package com.receiptvault.app.ui.home

import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import com.receiptvault.app.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Reference Roborazzi screenshot test: launches the real MainActivity and captures it
 * in light and dark mode. Output goes to app/build/outputs/roborazzi/ and CI uploads it.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel7)
class HomeScreenScreenshotTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun home_empty_light() {
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/home_empty_light.png")
    }

    @Test
    @Config(qualifiers = "+night")
    fun home_empty_dark() {
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/home_empty_dark.png")
    }
}
