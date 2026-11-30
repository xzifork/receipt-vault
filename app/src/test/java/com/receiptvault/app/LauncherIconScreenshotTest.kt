package com.receiptvault.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.receiptvault.app.testutil.captureNotBlank
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * Launcher icon previews for visually checking the icons: the regular adaptive icon (foreground on the
 * `ic_launcher_background` colour, the theme's accent teal since step 4b, circle mask) and the monochrome themed-icon
 * layer (tinted dark on a light circle, as the system does).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LauncherIconScreenshotTest {

    @Test
    fun launcher_icon() {
        captureNotBlank("launcher_icon") { path ->
            captureRoboImage(path) {
                Box(
                    Modifier
                        .size(108.dp)
                        .clip(CircleShape)
                        .background(colorResource(R.color.ic_launcher_background)),
                ) {
                    Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null)
                }
            }
        }
    }

    @Test
    fun launcher_icon_monochrome() {
        captureNotBlank("launcher_icon_monochrome") { path ->
            captureRoboImage(path) {
                Box(
                    Modifier
                        .size(108.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                ) {
                    Image(
                        painterResource(R.drawable.ic_launcher_monochrome),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(Color(0xFF1B2022)),
                    )
                }
            }
        }
    }
}
