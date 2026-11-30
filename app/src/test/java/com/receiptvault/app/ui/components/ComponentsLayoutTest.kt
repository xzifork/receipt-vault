package com.receiptvault.app.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertRangeInfoEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The shared components' large-font rules (docs/plans/step-4b-ui-polish.md, sections 2.5 and 2.8): the app-bar title
 * is left out rather than cut while its actions stay, the capture bar stacks Import above Scan, dialog buttons stack
 * with confirm above dismiss, and a stat value that does not fit moves below its label. The rules depend on what fits,
 * not on the font scale itself: Android scales large text non-linearly, so on a 411 dp phone at font scale 2 the
 * home bar's title, the capture bar's two buttons and "Cancel" / "Delete" still fit side by side. The stacking cases
 * therefore run on a narrow 320 dp phone at font scale 2.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class ComponentsLayoutTest {

    private companion object {
        const val NARROW_PHONE = "en-rUS-w320dp-h640dp"
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun setHomeBar() = composeRule.setContent {
        ReceiptVaultTheme {
            AppBar(title = "Receipt Vault", actions = {
                AppIconButton(icon = R.drawable.ic_trash, contentDescription = "Trash", onClick = {})
                AppButton("Backup", {}, style = AppButtonStyle.InkText, size = AppButtonSize.Small, icon = R.drawable.ic_backup)
            })
        }
    }

    @Test
    fun appBar_showsTheWholeTitle_atNormalFontSize() {
        setHomeBar()
        composeRule.onNodeWithTag(AppBarTestTags.TITLE).assertIsDisplayed()
        composeRule.onNodeWithText("Receipt Vault").assertIsDisplayed()
        composeRule.onNodeWithText("Backup").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = NARROW_PHONE, fontScale = 2f)
    fun appBar_leavesTheTitleOut_butKeepsItsActions_atFontScale2() {
        setHomeBar()
        composeRule.onAllNodesWithTag(AppBarTestTags.TITLE).assertCountEquals(0)
        composeRule.onNodeWithText("Backup").assertIsDisplayed()
    }

    private fun setCaptureBar(onScan: () -> Unit = {}, onImport: () -> Unit = {}) = composeRule.setContent {
        ReceiptVaultTheme { CaptureBar(isSaving = false, onImportClick = onImport, onScanClick = onScan) }
    }

    @Test
    fun captureBar_putsImportLeftOfAWiderScan_andCallsBack() {
        var scans = 0
        var imports = 0
        setCaptureBar(onScan = { scans++ }, onImport = { imports++ })
        val importBounds = composeRule.onNodeWithTag(CaptureBarTestTags.IMPORT).getUnclippedBoundsInRoot()
        val scanBounds = composeRule.onNodeWithTag(CaptureBarTestTags.SCAN).getUnclippedBoundsInRoot()
        assertEquals(importBounds.top, scanBounds.top)
        assertTrue(importBounds.right < scanBounds.left)
        assertTrue(scanBounds.width > importBounds.width)
        composeRule.onNodeWithTag(CaptureBarTestTags.SCAN).performClick()
        composeRule.onNodeWithTag(CaptureBarTestTags.IMPORT).performClick()
        assertEquals(1, scans)
        assertEquals(1, imports)
    }

    @Test
    @Config(qualifiers = NARROW_PHONE, fontScale = 2f)
    fun captureBar_stacksImportAboveScan_atFontScale2() {
        setCaptureBar()
        val importBounds = composeRule.onNodeWithTag(CaptureBarTestTags.IMPORT).getUnclippedBoundsInRoot()
        val scanBounds = composeRule.onNodeWithTag(CaptureBarTestTags.SCAN).getUnclippedBoundsInRoot()
        assertTrue("Scan is below Import", scanBounds.top >= importBounds.bottom)
        assertEquals(importBounds.width, scanBounds.width)
    }

    @Test
    fun captureBar_whileSaving_showsTheLine_withItsTalkBackLabel() {
        composeRule.setContent { ReceiptVaultTheme { CaptureBar(isSaving = true, onImportClick = {}, onScanClick = {}) } }
        composeRule.onNodeWithTag(CaptureBarTestTags.SAVING, useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals("Saving a receipt")
    }

    private fun setConfirm(onConfirm: () -> Unit = {}, onDismiss: () -> Unit = {}) = composeRule.setContent {
        ReceiptVaultTheme {
            ConfirmDialog(
                title = "Move to trash?",
                message = "You can restore it for 30 days.",
                confirmLabel = "Move to trash",
                confirmStyle = ConfirmStyle.Ink,
                dismissLabel = "Cancel",
                onConfirm = onConfirm,
                onDismiss = onDismiss,
            )
        }
    }

    @Test
    fun confirmDialog_putsCancelLeftOfConfirm_andCallsBack() {
        var confirms = 0
        var dismissals = 0
        setConfirm(onConfirm = { confirms++ }, onDismiss = { dismissals++ })
        val dismiss = composeRule.onNodeWithTag(DialogTestTags.DISMISS).getUnclippedBoundsInRoot()
        val confirm = composeRule.onNodeWithTag(DialogTestTags.CONFIRM).getUnclippedBoundsInRoot()
        assertEquals(dismiss.top, confirm.top)
        assertTrue(dismiss.right <= confirm.left)
        composeRule.onNodeWithTag(DialogTestTags.CONFIRM).performClick()
        composeRule.onNodeWithTag(DialogTestTags.DISMISS).performClick()
        assertEquals(1, confirms)
        assertEquals(1, dismissals)
    }

    @Test
    @Config(qualifiers = NARROW_PHONE, fontScale = 2f)
    fun confirmDialog_stacksConfirmAboveCancel_atFontScale2() {
        setConfirm()
        val dismiss = composeRule.onNodeWithTag(DialogTestTags.DISMISS).getUnclippedBoundsInRoot()
        val confirm = composeRule.onNodeWithTag(DialogTestTags.CONFIRM).getUnclippedBoundsInRoot()
        assertTrue("Confirm is above Cancel", confirm.bottom <= dismiss.top)
    }

    @Test
    fun blockingDialog_okCallsBack() {
        var oks = 0
        composeRule.setContent {
            ReceiptVaultTheme { BlockingDialog(title = "No photo picker", message = "No app on this phone can pick photos.", onOk = { oks++ }) }
        }
        composeRule.onNodeWithText("No photo picker").assertIsDisplayed()
        composeRule.onNodeWithTag(DialogTestTags.OK).performClick()
        assertEquals(1, oks)
    }

    @Test
    fun segmentedProgressBar_reportsTheJobsProgress_determinateWhenKnown_indeterminateOtherwise() {
        var stages by mutableStateOf(
            listOf(
                JobStage("Reading receipts", StageState.Done),
                JobStage("Writing backup", StageState.Current, progress = 0.5f),
                JobStage("Checking backup", StageState.Upcoming),
            ),
        )
        composeRule.setContent { ReceiptVaultTheme { SegmentedProgressBar(stages) } }
        val bar = composeRule.onNodeWithTag(JobSurfaceTestTags.PROGRESS)

        // One stage done and half of the second: half of the job.
        bar.assertRangeInfoEquals(ProgressBarRangeInfo(0.5f, 0f..1f))

        stages = stages.map { if (it.state == StageState.Current) it.copy(progress = null) else it }
        composeRule.waitForIdle()
        bar.assertRangeInfoEquals(ProgressBarRangeInfo.Indeterminate)
    }

    @Test
    fun jobProgress_countsEachStageAsAnEqualShare() {
        assertEquals(null, jobProgress(emptyList()))
        assertEquals(0f, jobProgress(listOf(JobStage("a", StageState.Current, progress = 0f), JobStage("b", StageState.Upcoming)))!!, 0.0001f)
        assertEquals(0.75f, jobProgress(listOf(JobStage("a", StageState.Done), JobStage("b", StageState.Current, progress = 0.5f)))!!, 0.0001f)
        assertEquals(1f, jobProgress(listOf(JobStage("a", StageState.Done), JobStage("b", StageState.Done)))!!, 0.0001f)
        assertEquals(null, jobProgress(listOf(JobStage("a", StageState.Done), JobStage("b", StageState.Current))))
    }

    @Test
    fun statRows_putTheValueBesideTheLabel_whenItFits_andBelowWhenNot() {
        composeRule.setContent {
            ReceiptVaultTheme {
                Column {
                    StatRows(listOf(StatRow("Receipts", "214")))
                    StatRows(
                        listOf(StatRow("Receipts left out, unreadable", "1,234,567,890")),
                        Modifier.width(160.dp),
                    )
                }
            }
        }
        val label = composeRule.onNodeWithText("Receipts", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val value = composeRule.onNodeWithText("214", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(label.top, value.top)
        val longLabel = composeRule.onNodeWithText("Receipts left out, unreadable", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val longValue = composeRule.onNodeWithText("1,234,567,890", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("The value moved below its label", longValue.top >= longLabel.bottom)
    }
}
