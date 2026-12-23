package com.receiptvault.app.testutil

import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Gives the screen a status bar, a navigation bar and, with a height, a [keyboard] (measured from the bottom edge);
 * Robolectric has none of them. Call it after the content is set.
 */
fun AndroidComposeTestRule<*, ComponentActivity>.applyInsets(keyboard: Dp = 0.dp) {
    fun px(dp: Dp) = with(density) { dp.roundToPx() }
    runOnUiThread {
        val content = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(24.dp), 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(48.dp)))
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px(keyboard)))
            .setVisible(WindowInsetsCompat.Type.ime(), keyboard > 0.dp)
            .build()
        ViewCompat.dispatchApplyWindowInsets(content, insets)
    }
    waitForIdle()
}
