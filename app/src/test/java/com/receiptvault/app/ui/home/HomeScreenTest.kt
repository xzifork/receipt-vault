package com.receiptvault.app.ui.home

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowToast

@RunWith(AndroidJUnit4::class)
class HomeScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun showsTitleAndEmptyState() {
        composeRule.onNodeWithText("Receipts").assertIsDisplayed()
        composeRule.onNodeWithText("还没有收据").assertIsDisplayed()
        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).assertIsDisplayed()
    }

    @Test
    fun clickingScanFab_showsToast() {
        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).performClick()
        composeRule.waitForIdle()
        assertEquals("扫描功能还在开发中", ShadowToast.getTextOfLatestToast())
    }
}
