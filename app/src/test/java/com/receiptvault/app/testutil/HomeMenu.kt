package com.receiptvault.app.testutil

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.receiptvault.app.ui.home.HomeTestTags

/** Opens the list's ⋮ menu and taps its entry [entry] (one of `HomeTestTags.MENU_*`). */
fun ComposeTestRule.tapMenuEntry(entry: String) {
    onNodeWithTag(HomeTestTags.MORE).performClick()
    waitUntilExactlyOneExists(hasTestTag(entry), timeoutMillis = 10_000)
    onNodeWithTag(entry).performClick()
}
