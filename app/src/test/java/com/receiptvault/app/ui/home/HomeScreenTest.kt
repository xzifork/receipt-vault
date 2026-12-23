package com.receiptvault.app.ui.home

import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.DpRect
import androidx.test.espresso.Espresso
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.R
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.ui.ReadStatus
import com.receiptvault.app.ui.ShownValues
import com.receiptvault.app.ui.components.AppBarTestTags
import com.receiptvault.app.ui.components.AppSnackbarTestTags
import com.receiptvault.app.ui.components.DialogTestTags
import com.receiptvault.app.ui.components.ReceiptValueTestTags
import com.receiptvault.app.ui.components.text
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Interaction tests for the stateless [HomeScreen]. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class HomeScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun items(receipts: List<ReceiptRow>?, lastAdded: List<String> = emptyList()) = receipts?.let { receiptListItems(it, lastAdded, ZoneId.systemDefault()) }

    private val calls = mutableListOf<String>()

    private fun setHome(
        receipts: List<ReceiptRow>? = emptyList(),
        isSaving: Boolean = false,
        showScanHint: Boolean = false,
        backupEnabled: Boolean = true,
        blockingProblem: HomeBlockingProblem? = null,
        snackbarHostState: SnackbarHostState = SnackbarHostState(),
        readingNotice: ReadingState? = null,
    ) {
        composeRule.setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    items = items(receipts),
                    isSaving = isSaving,
                    showScanHint = showScanHint,
                    onScanClick = { calls += "scan" },
                    onImportClick = { calls += "import" },
                    onScanHintConfirm = { calls += "hintConfirm" },
                    onScanHintDismiss = { calls += "hintDismiss" },
                    onReceiptClick = { calls += "open:$it" },
                    onTrashClick = { calls += "trash" },
                    onExportClick = { calls += "export" },
                    onRestoreClick = { calls += "restore" },
                    backupEnabled = backupEnabled,
                    blockingProblem = blockingProblem,
                    onBlockingProblemOk = { calls += "ok" },
                    snackbarHostState = snackbarHostState,
                    readingNotice = readingNotice,
                    onUpdatePlayServicesClick = { calls += "update" },
                )
            }
        }
    }

    private fun row(id: Long, millis: Long, pages: Int = 1, note: String? = null, isNew: Boolean = false) =
        ReceiptRow(id = id, uuid = "uuid-$id", addedAtMillis = millis, pageCount = pages, thumbnail = null, note = note, isNew = isNew)

    private companion object {
        /** 27 November 2026, 12:05 in Robolectric's time zone (UTC). */
        const val NOON = 1_795_781_100_000L
    }

    // --- The list, its rows and the empty state ---

    @Test
    fun theTotal_standsOnTheFirstLineOfALongName() {
        val name = "Harbour Bakery with a very long name that needs two rows"
        setHome(listOf(row(1, NOON, isNew = true).copy(values = ShownValues(name, "$7.20", null))))
        fun bounds(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
        val merchant = bounds(ReceiptValueTestTags.MERCHANT)
        val total = bounds(ReceiptValueTestTags.TOTAL)
        assertTrue("$merchant $total", merchant.bottom - merchant.top > (total.bottom - total.top) * 1.5f)
        assertEquals(merchant.top.value, total.top.value, 1f)
        val new = bounds(ReceiptValueTestTags.NEW)
        assertTrue("$new $total", new.bottom <= total.bottom + 2.dp)
    }

    @Test
    fun emptyState_showsTheTitle_theEmptyTextWithItsHint_andTheCaptureBar() {
        setHome()
        composeRule.onNodeWithText(string(R.string.home_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(HomeTestTags.EMPTY).assertTextEquals(string(R.string.home_empty)).assertIsDisplayed()
        composeRule.onNodeWithTag(HomeTestTags.EMPTY_HINT)
            .assertTextEquals("Scan a paper receipt, or add a screenshot or photo from Photos.")
            .assertIsDisplayed()
        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.home_scan), useUnmergedTree = true).assertIsDisplayed()
        composeRule.onAllNodesWithTag(HomeTestTags.SAVING, useUnmergedTree = true).assertCountEquals(0)
        composeRule.onAllNodesWithTag(HomeTestTags.LIST).assertCountEquals(0)
    }

    @Test
    fun loading_showsNeitherEmptyTextNorList() {
        setHome(receipts = null)
        composeRule.onAllNodesWithTag(HomeTestTags.EMPTY).assertCountEquals(0)
        composeRule.onAllNodesWithTag(HomeTestTags.LIST).assertCountEquals(0)
        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).assertIsDisplayed()
    }

    @Test
    fun rows_showTheValues_theDay_andThePagesOfSeveral_andTheirLabelSaysThemAll() {
        val bought = LocalDate.of(2026, 11, 28)
        setHome(
            receipts = listOf(
                row(3, NOON, pages = 3, note = "Paint").copy(values = ShownValues("City Hardware", "$42.85", bought)),
                row(2, NOON).copy(values = ShownValues(null, "$6.00", bought, isTotalUnsure = true, isDateUnsure = true)),
                row(1, NOON).copy(values = ShownValues("Hill Street Books")),
            ),
        )

        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW).assertCountEquals(3)
        composeRule.onNodeWithText("City Hardware").assertIsDisplayed()
        composeRule.onNodeWithText("$42.85").assertIsDisplayed()
        composeRule.onNodeWithText("3 pages").assertIsDisplayed()
        composeRule.onAllNodesWithText("1 page").assertCountEquals(0)
        composeRule.onNodeWithText("No merchant").assertIsDisplayed()
        composeRule.onNodeWithText("$6.00?").assertIsDisplayed()
        composeRule.onNodeWithText("No total").assertIsDisplayed()
        composeRule.onNodeWithText("Added Fri, Nov 27").assertIsDisplayed()
        val rows = composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW)
        rows[0].assertContentDescriptionEquals("City Hardware, $42.85, Sat, Nov 28, 2026, 3 pages, note: Paint").assertHasClickAction()
        // TalkBack reads the first; the second is the total's own.
        rows[1].assertContentDescriptionEquals("No merchant, $6.00, not sure, Sat, Nov 28, 2026, not sure, 1 page", "$6.00, not sure")
        rows[2].assertContentDescriptionEquals("Hill Street Books, No total, no date, Added Fri, Nov 27, 1 page")
        composeRule.onAllNodesWithTag(HomeTestTags.EMPTY).assertCountEquals(0)
    }

    @Test
    fun aRowWithoutValues_saysWhy() {
        ReadStatus.entries.forEach { status ->
            val shown = mapOf(
                ReadStatus.READING to "Reading…",
                ReadStatus.WAITING to string(R.string.reading_waiting),
                ReadStatus.NEEDS_PLAY_SERVICES to string(R.string.reading_needs_play_services),
                ReadStatus.UNREADABLE to string(R.string.reading_failed),
            ).getValue(status)
            assertTrue(status.name, string(status.text) == shown)
        }
        setHome(receipts = listOf(row(1, NOON).copy(status = ReadStatus.UNREADABLE)))
        composeRule.onNodeWithText(string(R.string.reading_failed)).assertIsDisplayed()
        composeRule.onAllNodesWithText("No merchant").assertCountEquals(0)
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_ROW)
            .assertContentDescriptionEquals("${string(R.string.reading_failed)}, no date, Added Fri, Nov 27, 1 page")
    }

    // --- The notice while nothing can be read ---

    @Test
    fun withoutInternet_theNoticeHasNoButton() {
        setHome(receipts = listOf(row(1, NOON).copy(status = ReadStatus.WAITING)), readingNotice = ReadingState.NEEDS_INTERNET)
        composeRule.onNodeWithTag(HomeTestTags.READING_NOTICE).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.reading_internet_title)).assertIsDisplayed()
        composeRule.onAllNodesWithTag(HomeTestTags.READING_UPDATE).assertCountEquals(0)
    }

    @Test
    fun withOldPlayServices_theNoticeOffersTheUpdate() {
        setHome(receipts = listOf(row(1, NOON).copy(status = ReadStatus.WAITING)), readingNotice = ReadingState.PLAY_SERVICES_OUTDATED)
        composeRule.onNodeWithText(string(R.string.reading_update_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(HomeTestTags.READING_UPDATE).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("update"), calls)
    }

    // --- Receipts moving while the list is open ---

    @Test
    fun whenReceiptsMove_theListDoesNotFollowTheTopmostVisibleOne() {
        val days = (1..28).map { LocalDate.of(2026, 10, it) }
        fun rowOn(day: LocalDate, date: LocalDate?) =
            row(day.dayOfMonth.toLong(), NOON).copy(values = ShownValues("Shop ${day.dayOfMonth}", "$1.00", date))
        var rows by mutableStateOf(days.map { rowOn(it, it) })
        val listState = LazyListState(firstVisibleItemIndex = 10)
        composeRule.setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    items = items(rows),
                    isSaving = false,
                    showScanHint = false,
                    onScanClick = {}, onImportClick = {}, onScanHintConfirm = {}, onScanHintDismiss = {},
                    listState = listState,
                )
            }
        }
        composeRule.waitForIdle()
        fun visible() = listState.layoutInfo.visibleItemsInfo.map { it.key as String }.filter { it.startsWith("receipt-") }
        val before = visible()
        val top = before.first().removePrefix("receipt-").toInt()

        // The rules find another date for the topmost visible receipt: it goes to the end of the list, alone.
        composeRule.runOnUiThread {
            rows = days.map { rowOn(it, if (it.dayOfMonth == top) LocalDate.of(2026, 9, 1) else it) }
        }
        composeRule.waitForIdle()
        assertEquals(10, listState.firstVisibleItemIndex)
        assertEquals("The rows below it took its place", before.drop(1), visible().take(before.size - 1))

        // Up here, a receipt read meanwhile that goes to the very top does not take the list along either.
        composeRule.runOnUiThread { listState.requestScrollToItem(0) }
        composeRule.waitForIdle()
        composeRule.runOnUiThread { rows = days.map { rowOn(it, if (it.dayOfMonth == 14) LocalDate.of(2026, 12, 24) else it) } }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Shop 14").assertIsDisplayed()
    }

    @Test
    fun theDayStub_theThumbnail_andTheMonthHeader_areHiddenFromTalkBack() {
        setHome(receipts = listOf(row(2, NOON), row(1, NOON)))
        val noText = SemanticsMatcher.keyNotDefined(SemanticsProperties.Text)
        val noDescription = SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)
        composeRule.onAllNodesWithTag(HomeTestTags.DAY_STUB, useUnmergedTree = true).assertCountEquals(2)
        repeat(2) { i ->
            composeRule.onAllNodesWithTag(HomeTestTags.DAY_STUB, useUnmergedTree = true)[i].assert(noText).assert(noDescription)
            composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_THUMBNAIL, useUnmergedTree = true)[i]
                .assert(noText).assert(noDescription)
        }
        composeRule.onNodeWithTag(HomeTestTags.MONTH_HEADER).assertIsDisplayed().assert(noText).assert(noDescription)
    }

    @Test
    fun aMissingFirstPage_drawsTheNoImageTile_withoutItsTextInTheRowsLabel() {
        setHome(receipts = listOf(row(1, 1_795_771_500_000L, pages = 0)))
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_THUMBNAIL, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onAllNodesWithText(string(R.string.home_no_image)).assertCountEquals(0)
    }

    @Test
    fun theNote_isShownOnlyForRowsThatHaveOne_andIsInTheLabel() {
        setHome(receipts = listOf(row(2, NOON, note = "Lunch").copy(values = ShownValues("Cafe")), row(1, 1_795_600_000_000L, pages = 3)))
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_NOTE, useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNodeWithText("Lunch").assertIsDisplayed()
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW)[0]
            .assertContentDescriptionEquals("Cafe, No total, no date, Added Fri, Nov 27, 1 page, note: Lunch")
    }

    @Test
    fun aMultiLineNote_isShownWithItsLineBreaksAsSpaces() {
        setHome(receipts = listOf(row(1, 1_795_771_500_000L, note = "Warranty\n until 2028")))
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_NOTE, useUnmergedTree = true).assertTextEquals("Warranty until 2028")
        assertEquals("a b c", " a \n\n b\r\nc ".asOneLine())
    }

    @Test
    fun tappingARow_opensThatReceipt() {
        setHome(receipts = listOf(row(7, NOON, note = "Seven"), row(3, 1_795_600_000_000L, pages = 2)))
        composeRule.onNodeWithText("2 pages").performClick()
        composeRule.onNodeWithText("Seven").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("open:3", "open:7"), calls)
    }

    // --- The "New" mark ---

    @Test
    fun aMarkedRow_showsNew_andItsLabelEndsWithNew_anUnmarkedOneDoesNot() {
        setHome(receipts = listOf(row(2, NOON, note = "Kettle", isNew = true), row(1, 1_795_600_000_000L)))
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_NEW, useUnmergedTree = true).assertCountEquals(1)
        composeRule.onNodeWithTag(HomeTestTags.RECEIPT_NEW, useUnmergedTree = true)
            .assertTextEquals(string(R.string.home_new_mark))
            .assertIsDisplayed()
        composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW)[0]
            .assertContentDescriptionEquals("No merchant, No total, no date, Added Fri, Nov 27, 1 page, note: Kettle, new")
        val unmarked = composeRule.onAllNodesWithTag(HomeTestTags.RECEIPT_ROW)[1].fetchSemanticsNode()
        val label = unmarked.config[SemanticsProperties.ContentDescription].single()
        assertTrue(label, !label.endsWith(", new"))
    }

    // --- The capture bar, the app bar and the saving line ---

    @Test
    fun saving_showsTheSavingLine() {
        setHome(isSaving = true)
        composeRule.onNodeWithTag(HomeTestTags.SAVING, useUnmergedTree = true)
            .assertIsDisplayed()
            .assertContentDescriptionEquals(string(R.string.home_saving_description))
        // Scan and Photos keep working while a receipt is saving.
        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).assertIsEnabled().performClick()
        composeRule.onNodeWithTag(HomeTestTags.IMPORT).assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("scan", "import"), calls)
    }

    @Test
    fun photosAndScan_areInTheCaptureBar_photosLeftOfScan_andCallTheirCallbacks() {
        setHome()
        composeRule.onNodeWithTag(HomeTestTags.IMPORT).assertIsDisplayed().assertHasClickAction()
        composeRule.onNodeWithText(string(R.string.home_import), useUnmergedTree = true).assertIsDisplayed()
        val importBounds = composeRule.onNodeWithTag(HomeTestTags.IMPORT).getUnclippedBoundsInRoot()
        val scanBounds = composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).getUnclippedBoundsInRoot()
        assertTrue(importBounds.right < scanBounds.left)
        // Both sit at the bottom, below the list area.
        val root = composeRule.onNode(isRoot()).getUnclippedBoundsInRoot()
        assertTrue(root.bottom - scanBounds.bottom < scanBounds.bottom - scanBounds.top)

        composeRule.onNodeWithTag(HomeTestTags.IMPORT).performClick()
        composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("import", "scan"), calls)
    }

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h640dp", fontScale = 2f)
    fun atFontScale2OnANarrowPhone_theMoreButtonStays_andTheCaptureButtonsStack() {
        setHome(receipts = listOf(row(1, 1_795_771_500_000L)))
        composeRule.onNodeWithTag(HomeTestTags.MORE).assertIsDisplayed()
        val importBounds = composeRule.onNodeWithTag(HomeTestTags.IMPORT).getUnclippedBoundsInRoot()
        val scanBounds = composeRule.onNodeWithTag(HomeTestTags.SCAN_FAB).getUnclippedBoundsInRoot()
        assertTrue("Scan is below Photos", scanBounds.top >= importBounds.bottom)
    }

    // --- The ⋮ menu ---

    /** Opens the ⋮ menu. */
    private fun openMenu() {
        composeRule.onNodeWithTag(HomeTestTags.MORE)
            .assertContentDescriptionEquals(string(R.string.home_more_options))
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HomeTestTags.MENU).assertIsDisplayed()
    }

    private fun assertMenuClosed() = composeRule.onAllNodesWithTag(HomeTestTags.MENU).assertCountEquals(0)

    @Test
    fun theAppBar_hasOnlyTheMoreButton_besideTheTitle() {
        setHome()
        composeRule.onNodeWithTag(AppBarTestTags.TITLE).assertTextEquals(string(R.string.home_title))
        composeRule.onNodeWithTag(HomeTestTags.MORE).assertIsDisplayed().assertHasClickAction()
        composeRule.onAllNodesWithText(string(R.string.home_menu_export)).assertCountEquals(0)
        composeRule.onAllNodesWithText(string(R.string.home_menu_trash)).assertCountEquals(0)
        assertMenuClosed()
    }

    @Test
    fun theMenu_hasExportImportAndTrash_inThatOrder() {
        setHome()
        openMenu()
        composeRule.onNodeWithTag(HomeTestTags.MENU_EXPORT, useUnmergedTree = true)
            .assert(hasAnyDescendant(hasText(string(R.string.home_menu_export))))
        composeRule.onNodeWithTag(HomeTestTags.MENU_IMPORT, useUnmergedTree = true)
            .assert(hasAnyDescendant(hasText(string(R.string.home_menu_import))))
        composeRule.onNodeWithTag(HomeTestTags.MENU_TRASH, useUnmergedTree = true)
            .assert(hasAnyDescendant(hasText(string(R.string.home_menu_trash))))
        val export = composeRule.onNodeWithTag(HomeTestTags.MENU_EXPORT).getUnclippedBoundsInRoot()
        val import = composeRule.onNodeWithTag(HomeTestTags.MENU_IMPORT).getUnclippedBoundsInRoot()
        val trash = composeRule.onNodeWithTag(HomeTestTags.MENU_TRASH).getUnclippedBoundsInRoot()
        assertTrue(export.bottom <= import.top)
        assertTrue(import.bottom <= trash.top)
    }

    @Test
    fun export_closesTheMenu_andCallsBack() {
        setHome()
        openMenu()
        composeRule.onNodeWithTag(HomeTestTags.MENU_EXPORT).assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("export"), calls)
        assertMenuClosed()
    }

    @Test
    fun import_closesTheMenu_andCallsBack() {
        setHome()
        openMenu()
        composeRule.onNodeWithTag(HomeTestTags.MENU_IMPORT).assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("restore"), calls)
        assertMenuClosed()
    }

    @Test
    fun trash_closesTheMenu_andOpensTheTrash() {
        setHome()
        openMenu()
        composeRule.onNodeWithTag(HomeTestTags.MENU_TRASH).assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("trash"), calls)
        assertMenuClosed()
    }

    @Test
    fun whileAJobIsNotIdle_exportAndImportAreOff_butTrashWorks() {
        setHome(backupEnabled = false)
        openMenu()
        composeRule.onNodeWithTag(HomeTestTags.MENU_EXPORT).assertIsNotEnabled().performClick()
        composeRule.onNodeWithTag(HomeTestTags.MENU_IMPORT).assertIsNotEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), calls)
        composeRule.onNodeWithTag(HomeTestTags.MENU_TRASH).assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("trash"), calls)
    }

    @Test
    fun theMenu_closesWithBack_withoutStartingAnything() {
        setHome()
        openMenu()

        Espresso.pressBack()
        composeRule.waitForIdle()

        assertMenuClosed()
        assertEquals(emptyList<String>(), calls)
    }

    // --- Snackbars ---

    @Test
    fun theMovedToTrashMessage_hasNoActionButton_andSitsAboveTheCaptureBar() {
        val snackbarHostState = SnackbarHostState()
        setHome(snackbarHostState = snackbarHostState)
        val text = HomeMessage.MovedToTrash.text(composeRule.activity.resources)
        composeRule.runOnUiThread { MainScope().launch { snackbarHostState.showSnackbar(text) } }

        composeRule.onNodeWithText(string(R.string.moved_to_trash)).assertIsDisplayed()
        assertNull(snackbarHostState.currentSnackbarData?.visuals?.actionLabel)
        composeRule.onAllNodesWithText("Undo").assertCountEquals(0)
        val message = composeRule.onNodeWithText(string(R.string.moved_to_trash)).getUnclippedBoundsInRoot()
        val bar = composeRule.onNodeWithTag(HomeTestTags.IMPORT).getUnclippedBoundsInRoot()
        assertTrue("The message is above the capture bar", message.bottom <= bar.top)
    }

    /** Shows [message] the way HomeRoute does. */
    private fun showHomeMessage(message: HomeMessage): String {
        val snackbarHostState = SnackbarHostState()
        setHome(snackbarHostState = snackbarHostState)
        composeRule.runOnUiThread {
            MainScope().launch { snackbarHostState.showHomeMessage(message, composeRule.activity.resources) }
        }
        composeRule.waitForIdle()
        return message.text(composeRule.activity.resources)
    }

    @Test
    fun aShortMessage_hasNoCross_andGoesByItself() {
        val text = showHomeMessage(HomeMessage.MovedToTrash)
        composeRule.onNodeWithText(text).assertIsDisplayed()
        composeRule.onAllNodesWithTag(AppSnackbarTestTags.DISMISS).assertCountEquals(0)

        composeRule.mainClock.advanceTimeBy(15_000)
        composeRule.onAllNodesWithText(text).assertCountEquals(0)
    }

    @Test
    fun couldNotSave_staysUntilItsCrossIsTapped() {
        assertTrue(HomeMessage.SaveFailed.staysUntilDismissed)
        val text = showHomeMessage(HomeMessage.SaveFailed)

        composeRule.mainClock.advanceTimeBy(120_000)
        composeRule.onNodeWithText(text).assertIsDisplayed()
        composeRule.onNodeWithTag(AppSnackbarTestTags.DISMISS)
            .assertContentDescriptionEquals(string(R.string.snackbar_dismiss))
            .performClick()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onAllNodesWithText(text).assertCountEquals(0)
    }

    @Test
    fun aPartialImport_staysUntilItsCrossIsTapped() {
        val text = showHomeMessage(HomeMessage.ImportedSome(imported = 3, total = 5))

        composeRule.mainClock.advanceTimeBy(120_000)
        composeRule.onNodeWithText(text).assertIsDisplayed()
        composeRule.onNodeWithTag(AppSnackbarTestTags.DISMISS).performClick()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onAllNodesWithText(text).assertCountEquals(0)
    }

    @Test
    fun onlyTheSaveFailures_stayUntilDismissed() {
        val staying = listOf(
            HomeMessage.SaveFailed,
            HomeMessage.ImportedSome(imported = 1, total = 2),
            HomeMessage.ImportUnsupported,
            HomeMessage.ImportFailed,
            HomeMessage.MovedToTrash,
        ).filter { it.staysUntilDismissed }
        assertEquals(listOf(HomeMessage.SaveFailed, HomeMessage.ImportedSome(imported = 1, total = 2)), staying)
    }

    // --- The one-time scan hint (a sheet) ---

    private fun setHomeWithHint() {
        var showHint by mutableStateOf(true)
        composeRule.setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    items = emptyList(),
                    isSaving = false,
                    showScanHint = showHint,
                    onScanClick = {},
                    onImportClick = {},
                    onScanHintConfirm = {
                        calls += "hintConfirm"
                        showHint = false
                    },
                    onScanHintDismiss = {
                        calls += "hintDismiss"
                        showHint = false
                    },
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun scanHint_scanNowContinues() {
        setHomeWithHint()
        composeRule.onNodeWithText(string(R.string.scan_hint_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.scan_hint_message)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.scan_hint_retry)).assertIsDisplayed()

        composeRule.onNodeWithTag(HomeTestTags.SCAN_HINT_OK).assertTextEquals(string(R.string.scan_hint_scan_now)).performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("hintConfirm"), calls)
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_HINT).assertCountEquals(0)
    }

    @Test
    fun scanHint_notNow_dismisses() {
        setHomeWithHint()
        composeRule.onNodeWithTag(HomeTestTags.SCAN_HINT_NOT_NOW).assertTextEquals(string(R.string.scan_hint_not_now)).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("hintDismiss"), calls)
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_HINT).assertCountEquals(0)
    }

    @Test
    fun scanHint_backDismisses() {
        setHomeWithHint()
        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals(listOf("hintDismiss"), calls)
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_HINT).assertCountEquals(0)
    }

    @Test
    fun scanHint_aSwipeDownDismisses() {
        setHomeWithHint()
        composeRule.onNodeWithTag(HomeTestTags.SCAN_HINT).performTouchInput { swipeDown() }
        composeRule.waitForIdle()
        assertEquals(listOf("hintDismiss"), calls)
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_HINT).assertCountEquals(0)
    }

    // --- The question after picking several photos (a sheet that only Cancel and Back close) ---

    private fun setHomeWithQuestion(count: Int) {
        var shownCount by mutableStateOf<Int?>(count)
        composeRule.setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    items = emptyList(),
                    isSaving = false,
                    showScanHint = false,
                    onScanClick = {},
                    onImportClick = {},
                    onScanHintConfirm = {},
                    onScanHintDismiss = {},
                    importChoiceCount = shownCount,
                    onCombine = { calls += "combine" },
                    onImportSeparately = { calls += "separately" },
                    onImportChoiceDismiss = {
                        calls += "dismiss"
                        shownCount = null
                    },
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun importQuestion_showsTheCount_andItsChoicesCallTheirCallbacks() {
        setHomeWithQuestion(count = 5)
        composeRule.onNodeWithTag(HomeTestTags.IMPORT_CHOICE).assertIsDisplayed()
        composeRule.onNodeWithText("5 photos picked").assertIsDisplayed()
        composeRule.onNodeWithText("1 receipt, 5 pages").assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.import_choice_combine_detail)).assertIsDisplayed()
        composeRule.onNodeWithText("5 receipts").assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.import_choice_separately_detail)).assertIsDisplayed()

        composeRule.onNodeWithTag(HomeTestTags.IMPORT_COMBINE).performClick()
        composeRule.onNodeWithTag(HomeTestTags.IMPORT_SEPARATELY).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("combine", "separately"), calls)

        composeRule.onNodeWithTag(HomeTestTags.IMPORT_CANCEL).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("combine", "separately", "dismiss"), calls)
        composeRule.onAllNodesWithTag(HomeTestTags.IMPORT_CHOICE).assertCountEquals(0)
    }

    @Test
    fun importQuestion_backDismissesIt() {
        setHomeWithQuestion(count = 2)
        composeRule.onNodeWithText("2 receipts").assertIsDisplayed()

        Espresso.pressBack()
        composeRule.waitForIdle()

        assertEquals(listOf("dismiss"), calls)
        composeRule.onAllNodesWithTag(HomeTestTags.IMPORT_CHOICE).assertCountEquals(0)
    }

    @Test
    fun importQuestion_aTapOnTheScrimAndASwipeDown_doNotCloseIt() {
        setHomeWithQuestion(count = 3)
        val sheetWindow = composeRule.onNode(isRoot() and hasAnyDescendant(hasTestTag(HomeTestTags.IMPORT_CHOICE)))
        // The scrim, near the top of the sheet's window.
        sheetWindow.performTouchInput { click(Offset(centerX, 40f)) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HomeTestTags.IMPORT_CHOICE).performTouchInput { swipeDown() }
        composeRule.waitForIdle()

        assertEquals(emptyList<String>(), calls)
        composeRule.onNodeWithTag(HomeTestTags.IMPORT_CHOICE).assertIsDisplayed()
        composeRule.onNodeWithText("3 photos picked").assertIsDisplayed()
    }

    // --- Blocking problems ---

    @Test
    fun scannerOutdated_saysToUpdateGooglePlayServices() {
        setHome(blockingProblem = HomeBlockingProblem.SCANNER_OUTDATED)
        composeRule.onNodeWithText(string(R.string.scan_unavailable_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.scan_unavailable_update)).assertIsDisplayed()
        composeRule.onAllNodesWithText(string(R.string.scan_unavailable_photos)).assertCountEquals(0)
        composeRule.onAllNodesWithText(string(R.string.scan_unavailable_no_play_services)).assertCountEquals(0)
        composeRule.onNodeWithTag(DialogTestTags.OK).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("ok"), calls)
    }

    @Test
    fun scannerUnavailable_isADialogWithOk_pointingToPhotos() {
        setHome(blockingProblem = HomeBlockingProblem.SCANNER_UNAVAILABLE)
        composeRule.onNodeWithText(string(R.string.scan_unavailable_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.scan_unavailable_photos)).assertIsDisplayed()
        composeRule.onAllNodesWithText(string(R.string.scan_unavailable_update)).assertCountEquals(0)
        composeRule.onAllNodesWithText(string(R.string.scan_unavailable_no_play_services)).assertCountEquals(0)
        composeRule.onNodeWithTag(DialogTestTags.OK).assertTextEquals(string(R.string.ok)).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("ok"), calls)
    }

    @Test
    fun scannerWithoutPlayServices_saysItNeedsThem_andPointsToPhotos() {
        setHome(blockingProblem = HomeBlockingProblem.SCANNER_NO_PLAY_SERVICES)
        composeRule.onNodeWithText(string(R.string.scan_unavailable_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.scan_unavailable_no_play_services)).assertIsDisplayed()
        composeRule.onAllNodesWithText(string(R.string.scan_unavailable_update)).assertCountEquals(0)
        composeRule.onAllNodesWithText(string(R.string.scan_unavailable_photos)).assertCountEquals(0)
        composeRule.onNodeWithTag(DialogTestTags.OK).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("ok"), calls)
    }

    @Test
    fun pickerUnavailable_isADialogWithOk() {
        setHome(blockingProblem = HomeBlockingProblem.PICKER_UNAVAILABLE)
        composeRule.onNodeWithText(string(R.string.import_picker_unavailable_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.import_picker_unavailable_message)).assertIsDisplayed()
        composeRule.onNodeWithTag(DialogTestTags.OK).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("ok"), calls)
    }

    // --- Scrolling to a newly saved receipt ---

    /** No node with exactly [text] is on screen (scrolled away nodes may not exist at all). */
    private fun assertNotOnScreen(text: String) {
        val nodes = composeRule.onAllNodesWithText(text)
        repeat(nodes.fetchSemanticsNodes().size) { nodes[it].assertIsNotDisplayed() }
    }

    /** One receipt a day going back from 27 Nov 2026, so the rows span October and November and more. */
    private val manyRows = (1..40).map { i ->
        row(id = i.toLong(), millis = 1_795_771_500_000L - i * 86_400_000L, note = "Receipt number $i")
    }

    private fun setScrollingHome(receipts: () -> List<ReceiptRow>, target: String, scrolledTo: MutableList<String>) {
        composeRule.setContent {
            ReceiptVaultTheme {
                HomeScreen(
                    items = items(receipts()),
                    isSaving = false,
                    showScanHint = false,
                    onScanClick = {},
                    onImportClick = {},
                    onScanHintConfirm = {},
                    onScanHintDismiss = {},
                    scrollToReceiptUuid = target,
                    onScrolledToReceipt = { scrolledTo += it },
                )
            }
        }
        composeRule.waitForIdle()
    }

    /** The receipt row with [note] is fully visible in the list, below the month header pinned at the list's top. */
    private fun assertFullyVisibleBelowThePinnedHeader(note: String) {
        val list = composeRule.onNodeWithTag(HomeTestTags.LIST).getUnclippedBoundsInRoot()
        val row = composeRule.onNodeWithText(note).getUnclippedBoundsInRoot()
        val headers = composeRule.onAllNodesWithTag(HomeTestTags.MONTH_HEADER)
        val pinned: DpRect = (0 until headers.fetchSemanticsNodes().size)
            .map { headers[it].getUnclippedBoundsInRoot() }
            .minBy { it.top }
        assertEquals("A month header is pinned at the top of the list", list.top.value, pinned.top.value, 0.5f)
        assertTrue("The row ($row) is below the pinned header ($pinned)", row.top >= pinned.bottom)
        assertTrue("The row ($row) ends inside the list ($list)", row.bottom <= list.bottom)
    }

    @Test
    fun theListScrollsToTheNamedReceiptInAnOlderMonth_belowItsPinnedHeader_thenReportsIt() {
        val scrolledTo = mutableListOf<String>()
        // A receipt in the middle of its month: month headers before it are counted, and the row ends up below the
        // header pinned over the top of the list.
        val target = manyRows.first { it.id == 35L }
        val items = items(manyRows)!!
        val index = items.indexOfFirst { it is HomeListItem.Receipt && it.row.id == 35L }
        assertTrue("The target is not the first row of its month", items[index - 1] is HomeListItem.Receipt)
        assertTrue(items.take(index).count { it is HomeListItem.MonthHeader } >= 2)

        setScrollingHome({ manyRows }, target.uuid, scrolledTo)

        composeRule.onNodeWithText("Receipt number 35").assertIsDisplayed()
        assertFullyVisibleBelowThePinnedHeader("Receipt number 35")
        assertNotOnScreen("Receipt number 1")
        assertEquals(listOf(target.uuid), scrolledTo)
    }

    @Test
    fun aTargetThatIsTheFirstRowOfItsMonth_isShownRightBelowItsOwnHeader() {
        val scrolledTo = mutableListOf<String>()
        val items = items(manyRows)!!
        val firstOfAnOlderMonth = items
            .withIndex()
            .filter { (i, item) -> item is HomeListItem.Receipt && i > 0 && items[i - 1] is HomeListItem.MonthHeader }
            .map { it.value as HomeListItem.Receipt }
            .last()
        val note = firstOfAnOlderMonth.row.note!!

        setScrollingHome({ manyRows }, firstOfAnOlderMonth.row.uuid, scrolledTo)

        composeRule.onNodeWithText(note).assertIsDisplayed()
        assertFullyVisibleBelowThePinnedHeader(note)
        assertEquals(listOf(firstOfAnOlderMonth.row.uuid), scrolledTo)
    }

    @Test
    fun aTargetNotInTheListYet_scrollsNothing_untilALaterListUpdateContainsIt() {
        val scrolledTo = mutableListOf<String>()
        var receipts by mutableStateOf(manyRows.filter { it.uuid != "uuid-30" })
        setScrollingHome({ receipts }, "uuid-30", scrolledTo)

        // Room's update with the new row has not arrived yet: nothing scrolls, nothing is reported.
        composeRule.onNodeWithText("Receipt number 1").assertIsDisplayed()
        assertEquals(emptyList<String>(), scrolledTo)

        // An update without the row changes nothing either.
        receipts = manyRows.filter { it.uuid != "uuid-30" && it.uuid != "uuid-40" }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Receipt number 1").assertIsDisplayed()
        assertEquals(emptyList<String>(), scrolledTo)

        receipts = manyRows
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Receipt number 30").assertIsDisplayed()
        assertFullyVisibleBelowThePinnedHeader("Receipt number 30")
        assertNotOnScreen("Receipt number 1")
        assertEquals(listOf("uuid-30"), scrolledTo)
    }
}
