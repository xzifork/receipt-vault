package com.receiptvault.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/** Launcher icon preview (foreground + background color, circle mask) for visually checking the icon. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LauncherIconScreenshotTest {

    @Test
    fun launcher_icon() {
        captureRoboImage("build/outputs/roborazzi/launcher_icon.png") {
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
