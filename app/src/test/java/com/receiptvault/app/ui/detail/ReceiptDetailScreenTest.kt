package com.receiptvault.app.ui.detail

import android.os.SystemClock
import android.text.format.DateUtils
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.topCenter
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import coil3.annotation.ExperimentalCoilApi
import coil3.asImage
import coil3.compose.AsyncImagePreviewHandler
import coil3.compose.LocalAsyncImagePreviewHandler
import com.receiptvault.app.R
import com.receiptvault.app.data.GallerySaveResult
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.ReceiptValues
import com.receiptvault.app.data.ShownCurrency
import com.receiptvault.app.testutil.applyInsets
import com.receiptvault.app.testutil.fakeReceiptBitmap
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.testutil.updateNote
import com.receiptvault.app.ui.ReadStatus
import com.receiptvault.app.ui.ShownValues
import com.receiptvault.app.ui.components.AppBarTestTags
import com.receiptvault.app.ui.components.AppButtonTestTags
import com.receiptvault.app.ui.components.DialogTestTags
import com.receiptvault.app.ui.components.ReadStatusLine
import com.receiptvault.app.ui.components.ReceiptValueTestTags
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.io.File
import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * Interaction tests for the stateless [ReceiptDetailScreen]: the viewer's pill, the panel, the editor with
 * "Discard changes?", the confirmations and the trashed mode.
 */
@RunWith(AndroidJUnit4::class)
class ReceiptDetailScreenTest {

    private companion object {
        const val NARROW_PHONE = "en-rUS-w320dp-h640dp"
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun receipt(
        pages: Int = 3,
        note: String? = null,
        files: List<File?> = List(pages) { File("page-$it.jpg") },
        source: String = ReceiptSource.SCAN,
        capturedAtMillis: Long = 1_795_771_500_000L,
        addedAtMillis: Long = capturedAtMillis,
        values: ShownValues = ShownValues("City Hardware", "$42.85", LocalDate.of(2026, 11, 28)),
        status: DetailStatus? = null,
    ) = ReceiptDetail(
        id = 1,
        uuid = "uuid-1",
        source = source,
        capturedAtMillis = capturedAtMillis,
        addedAtMillis = addedAtMillis,
        timeLines = receiptTimeLines(source, capturedAtMillis, addedAtMillis),
        values = values,
        status = status,
        note = note,
        pages = (0 until pages).map { DetailPage(key = "$it", file = files[it]) },
        storedPageCount = pages,
    )

    /** Records every callback, so tests can check which were (not) called. */
    private val calls = mutableListOf<String>()

    private val recordingActions = EditorActions(
        onTabClick = { calls += "tab:$it" },
        onTextChange = { calls += "text:$it" },
        onSuggestionClick = { calls += "suggestion:$it" },
        onKey = { calls += "key" },
        onSave = { calls += "save" },
        onCancel = { calls += "cancel" },
        onCurrencyPicked = { calls += "currency:$it" },
        onCurrencyListOpen = { calls += "currencyList" },
        onCurrencyListDismiss = { calls += "currencyListDismiss" },
    )

    /** The editor on a receipt with a sure name and date and an unsure total. */
    private fun editorUi(tab: EditorTab = EditorTab.TOTAL, change: (ReceiptEditor) -> ReceiptEditor = { it }) = EditorUi(
        editor = change(
            ReceiptEditor.of(
                values = ReceiptValues(
                    extractedMerchant = "City Hardware",
                    extractedDate = "2026-11-28",
                    extractedTotal = "42.85",
                    extractedSign = "$",
                    extractedTotalUnsure = true,
                ),
                note = "Hallway paint",
                suggestions = Suggestions(
                    merchants = listOf(Suggestion("City Hardware"), Suggestion("Tools, paint, garden")),
                    totals = listOf(Suggestion("42.85"), Suggestion("39.35"), Suggestion("50.00")),
                    dates = listOf(Suggestion("2026-11-28"), Suggestion("2026-12-28")),
                ),
                tab = tab,
            ),
        ),
        addedOn = LocalDate.of(2026, 11, 29),
        today = LocalDate.of(2026, 11, 29),
    )

    private fun setScreen(
        receipt: ReceiptDetail = receipt(),
        isWriting: Boolean = false,
        showMoveToTrashDialog: Boolean = false,
        editor: EditorUi? = null,
        trash: TrashedReceiptInfo? = null,
        showDeletePermanentlyDialog: Boolean = false,
        expanded: Boolean = false,
        showShareUnavailable: Boolean = false,
        isSavingToGallery: Boolean = false,
        saveQuestion: SaveQuestion? = null,
        saveNoSpace: SaveNoSpace? = null,
    ) {
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt,
                    isWriting = isWriting,
                    showMoveToTrashDialog = showMoveToTrashDialog,
                    editor = editor,
                    onBack = { calls += "back" },
                    onMoveToTrashClick = { calls += "moveToTrash" },
                    onMoveToTrashConfirm = { calls += "moveToTrashConfirm" },
                    onMoveToTrashDismiss = { calls += "moveToTrashDismiss" },
                    onEditClick = { calls += "edit:$it" },
                    editorActions = recordingActions,
                    onReadAgainClick = { calls += "readAgain" },
                    onUpdatePlayServicesClick = { calls += "update" },
                    onOpenDownloadPageClick = { calls += "downloadPage" },
                    onDiscardKeepEditing = { calls += "keepEditing" },
                    onDiscardConfirm = { calls += "discard" },
                    infoExpanded = expanded,
                    onInfoExpandedChange = { calls += "expanded:$it" },
                    trash = trash,
                    showDeletePermanentlyDialog = showDeletePermanentlyDialog,
                    onRestoreClick = { calls += "restore" },
                    onDeletePermanentlyClick = { calls += "deletePermanently" },
                    onDeletePermanentlyConfirm = { calls += "deletePermanentlyConfirm" },
                    onDeletePermanentlyDismiss = { calls += "deletePermanentlyDismiss" },
                    onShareClick = { calls += "share" },
                    showShareUnavailable = showShareUnavailable,
                    onShareUnavailableOk = { calls += "shareUnavailableOk" },
                    onSaveToGalleryClick = { calls += "saveToGallery" },
                    isSavingToGallery = isSavingToGallery,
                    saveQuestion = saveQuestion,
                    onSaveConfirm = { calls += "saveConfirm" },
                    onSaveDismiss = { calls += "saveDismiss" },
                    saveNoSpace = saveNoSpace,
                    onSaveNoSpaceOk = { calls += "saveNoSpaceOk" },
                )
            }
        }
    }

    private fun hasClickLabel(label: String) = SemanticsMatcher("click label \"$label\"") { node ->
        node.config.getOrNull(SemanticsActions.OnClick)?.label == label
    }

    // --- Viewer ---

    @Test
    fun pill_followsASwipe_andIsAnnouncedAsPageNOfN() {
        setScreen(receipt(pages = 3))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL)
            .assertTextEquals("1 / 3")
            .assertContentDescriptionEquals("Page 1 of 3")

        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).performTouchInput { swipeLeft() }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_LABEL)
            .assertTextEquals("2 / 3")
            .assertContentDescriptionEquals("Page 2 of 3")
    }

    @OptIn(ExperimentalCoilApi::class)
    @Test
    fun onePage_hasNoPill_butKeepsItsPageLabel_andTheBarHasNoTitle() {
        val image = fakeReceiptBitmap().asImage()
        composeRule.setContent {
            CompositionLocalProvider(
                LocalInspectionMode provides true,
                LocalAsyncImagePreviewHandler provides AsyncImagePreviewHandler { image },
            ) {
                ReceiptVaultTheme {
                    ReceiptDetailScreen(
                        receipt = receipt(pages = 1, files = listOf(File("page.jpg"))),
                        isWriting = false, showMoveToTrashDialog = false, editor = null, onBack = {},
                        onMoveToTrashClick = {}, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {},
                        onEditClick = {}, editorActions = EditorActions(),
                    )
                }
            }
        }
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.PAGE_LABEL).assertCountEquals(0)
        composeRule.onNodeWithContentDescription("Page 1 of 1").assertExists()
        composeRule.onAllNodesWithTag(AppBarTestTags.TITLE).assertCountEquals(0)
    }

    @Test
    fun pageWithoutAFile_showsThePlaceholder() {
        setScreen(receipt(pages = 1, files = listOf(null)))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGE_UNAVAILABLE).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.detail_page_unavailable)).assertIsDisplayed()
    }

    @Test
    fun pageWhoseFileIsMissing_showsThePlaceholder() {
        val missing = File(composeRule.activity.filesDir, "receipts/missing/page.jpg")
        setScreen(receipt(pages = 1, files = listOf(missing)))
        composeRule.waitUntilExactlyOneExists(
            hasTestTag(ReceiptDetailTestTags.PAGE_UNAVAILABLE),
            timeoutMillis = 10_000,
        )
    }

    // --- App bar ---

    @Test
    fun back_callsItsCallback() {
        setScreen()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.BACK).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("back"), calls)
    }

    @Test
    fun moveToTrash_isALabelledButton_disabledWhileWriting() {
        setScreen(isWriting = true)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH)
            .assertTextEquals(string(R.string.detail_move_to_trash))
            .assertIsDisplayed()
            .assertIsNotEnabled()
    }

    @Test
    fun activeMode_hasNoTrashBannerRestoreOrDeletePermanently() {
        setScreen(receipt(note = "Lunch"))
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.TRASH_BANNER).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.MOVED_TO_TRASH_LINE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.RESTORE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT).assertIsDisplayed()
    }

    // --- Info strip ---

    private val photoTakenAt = 1_794_000_000_000L
    private val importedAt = 1_795_771_500_000L

    private fun formatted(millis: Long) = DateUtils.formatDateTime(
        composeRule.activity,
        millis,
        DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or
            DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
    )

    /** Each time line as "label value" (one TalkBack item each). */
    private fun timeLineTexts(): List<String> =
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.TIME_LINE)
            .fetchSemanticsNodes()
            .map { node -> node.config[SemanticsProperties.Text].joinToString(" ") { it.text } }

    @Test
    fun collapsed_showsTheValues_andTheNoteInOneLine_butNoTimes() {
        setScreen(receipt(pages = 1, note = "Lunch with the team\nPaid with the shared card"))
        composeRule.onNodeWithTag(ReceiptValueTestTags.MERCHANT).assertTextEquals("City Hardware")
        composeRule.onNodeWithTag(ReceiptValueTestTags.TOTAL).assertTextEquals("$42.85")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DATE).assertTextEquals("Sat, Nov 28, 2026")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE).assertTextEquals("Lunch with the team Paid with the shared card")
        assertEquals(emptyList<String>(), timeLineTexts())
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.LINK).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT).assertTextEquals("Edit")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.INFO_STRIP).assert(hasClickLabel("Show details"))
    }

    @Test
    fun theLink_isTheMostUsefulOne_andOpensItsTab() {
        val sure = ShownValues("City Hardware", "$42.85", LocalDate.of(2026, 11, 28))
        var receipt by mutableStateOf(receipt(values = sure.copy(isTotalUnsure = true, isDateUnsure = true)))
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt, isWriting = false, showMoveToTrashDialog = false, editor = null,
                    onBack = {}, onMoveToTrashClick = {}, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {},
                    onEditClick = { calls += "edit:$it" }, editorActions = EditorActions(),
                )
            }
        }
        val link = composeRule.onNodeWithTag(ReceiptDetailTestTags.LINK)
        link.assertTextEquals("Check total").performClick()
        composeRule.onNodeWithTag(ReceiptValueTestTags.TOTAL).assertTextEquals("$42.85?").assertContentDescriptionEquals("$42.85, not sure")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DATE).assertContentDescriptionEquals("Sat, Nov 28, 2026, not sure")

        receipt = receipt(note = "A note", values = sure.copy(isDateUnsure = true))
        composeRule.waitForIdle()
        link.assertTextEquals("Check date").performClick()

        receipt = receipt(values = sure)
        composeRule.waitForIdle()
        link.assertTextEquals("Add note").performClick()

        receipt = receipt(note = "A note", values = ShownValues("City Hardware"))
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.LINK).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptValueTestTags.TOTAL).assertTextEquals("No total")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DATE).assertTextEquals("No date")
        assertEquals(listOf("edit:TOTAL", "edit:DATE", "edit:NOTE"), calls)
    }

    /** Every case of the panel's status: its line, its reason and its button. */
    @Test
    fun theStatus_saysWhy_andOffersOnlyWhatHelps() {
        data class Case(val status: DetailStatus, val title: String, val line: String?, val button: String?, val call: String?)
        val cases = listOf(
            Case(DetailStatus(ReadStatus.READING), string(R.string.reading_now), null, null, null),
            Case(
                DetailStatus(ReadStatus.WAITING, ReadingState.NEEDS_INTERNET),
                string(R.string.reading_waiting), string(R.string.reading_internet_line), null, null,
            ),
            Case(
                DetailStatus(ReadStatus.WAITING, ReadingState.PLAY_SERVICES_OUTDATED),
                string(R.string.reading_waiting), string(R.string.reading_update_line), "Update", "update",
            ),
            Case(
                DetailStatus(ReadStatus.WAITING, ReadingState.STOPPED),
                string(R.string.reading_waiting), string(R.string.reading_stopped_line), null, null,
            ),
            Case(
                DetailStatus(ReadStatus.NEEDS_PLAY_SERVICES, ReadingState.PLAY_SERVICES_MISSING),
                string(R.string.reading_needs_play_services), string(R.string.reading_no_play_services_line),
                "Open download page", "downloadPage",
            ),
            Case(DetailStatus(ReadStatus.UNREADABLE, canReadAgain = true), string(R.string.reading_failed), null, "Read again", "readAgain"),
            Case(DetailStatus(ReadStatus.UNREADABLE), string(R.string.reading_failed), null, null, null),
            Case(
                DetailStatus(ReadStatus.UNREADABLE, failedPages = listOf(2), canReadAgain = true),
                "Page 2 couldn't be read", null, "Read again", "readAgain",
            ),
            Case(
                DetailStatus(ReadStatus.UNREADABLE, failedPages = listOf(2, 3), canReadAgain = true),
                "Pages 2, 3 couldn't be read", null, "Read again", "readAgain",
            ),
        )
        var receipt by mutableStateOf(receipt(values = ShownValues(), status = cases.first().status))
        composeRule.mainClock.autoAdvance = true
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt, isWriting = false, showMoveToTrashDialog = false, editor = null,
                    onBack = {}, onMoveToTrashClick = {}, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {},
                    onEditClick = {}, editorActions = EditorActions(),
                    onReadAgainClick = { calls += "readAgain" },
                    onUpdatePlayServicesClick = { calls += "update" },
                    onOpenDownloadPageClick = { calls += "downloadPage" },
                )
            }
        }
        for (case in cases) {
            receipt = receipt(values = ShownValues(), status = case.status)
            composeRule.waitForIdle()
            calls.clear()
            composeRule.onNodeWithTag(ReceiptValueTestTags.STATUS).assertTextEquals(case.title)
            val lines = composeRule.onAllNodesWithTag(ReceiptDetailTestTags.STATUS_LINE)
            if (case.line == null) lines.assertCountEquals(0) else lines.onFirst().assertTextEquals(case.line)
            val buttons = composeRule.onAllNodesWithTag(ReceiptDetailTestTags.STATUS_BUTTON)
            if (case.button == null) buttons.assertCountEquals(0) else buttons.onFirst().assertTextEquals(case.button).performClick()
            composeRule.waitForIdle()
            assertEquals(case.title, listOfNotNull(case.call), calls)
            // Without any value: only the status, and the day it was added.
            composeRule.onAllNodesWithTag(ReceiptValueTestTags.MERCHANT).assertCountEquals(0)
            composeRule.onNodeWithTag(ReceiptDetailTestTags.DATE).assertTextEquals("Added Fri, Nov 27, 2026")
        }
        // With values, they stand below the status.
        receipt = receipt(status = DetailStatus(ReadStatus.UNREADABLE, failedPages = listOf(2), canReadAgain = true))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptValueTestTags.STATUS).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptValueTestTags.MERCHANT).assertTextEquals("City Hardware")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DATE).assertTextEquals("Sat, Nov 28, 2026")
    }

    @Test
    fun theStatus_offersNothing_inTheTrash() {
        val statuses = listOf(
            DetailStatus(ReadStatus.WAITING, ReadingState.PLAY_SERVICES_OUTDATED),
            DetailStatus(ReadStatus.NEEDS_PLAY_SERVICES, ReadingState.PLAY_SERVICES_MISSING),
            DetailStatus(ReadStatus.UNREADABLE, canReadAgain = true),
        )
        var status by mutableStateOf(statuses.first())
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(values = ShownValues(), status = status), isWriting = false, showMoveToTrashDialog = false,
                    editor = null, onBack = {}, onMoveToTrashClick = {}, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {},
                    onEditClick = {}, editorActions = EditorActions(), trash = TrashedReceiptInfo(movedAtMillis = 0, daysLeft = 3),
                )
            }
        }
        for (next in statuses) {
            status = next
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(ReceiptValueTestTags.STATUS).assertIsDisplayed()
            composeRule.onAllNodesWithTag(ReceiptDetailTestTags.STATUS_BUTTON).assertCountEquals(0)
        }
    }

    @Test
    fun whileReading_theBusyRingTurns() {
        var status by mutableStateOf(ReadStatus.READING)
        composeRule.setContent { ReceiptVaultTheme { ReadStatusLine(status, ReceiptVaultTheme.type.body, 18.dp) } }
        composeRule.onAllNodesWithTag(AppButtonTestTags.BUSY).assertCountEquals(1)
        status = ReadStatus.WAITING
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(AppButtonTestTags.BUSY).assertCountEquals(0)
    }

    @Test
    fun expanded_showsEveryTimeLine_andTheWholeNote_andSaysShowLess() {
        setScreen(
            receipt(pages = 1, note = "Lunch", source = ReceiptSource.IMPORT, capturedAtMillis = photoTakenAt, addedAtMillis = importedAt),
            expanded = true,
        )
        assertEquals(
            listOf("Photo taken ${formatted(photoTakenAt)}", "Added ${formatted(importedAt)}"),
            timeLineTexts(),
        )
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE).assertTextEquals("Lunch")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.INFO_STRIP).assert(hasClickLabel("Show less"))
    }

    @Test
    fun importWithoutAPhotoTime_showsOnlyAdded_andAScanShowsScanned() {
        var receipt by mutableStateOf(
            receipt(pages = 1, source = ReceiptSource.IMPORT, capturedAtMillis = importedAt, addedAtMillis = importedAt),
        )
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt, isWriting = false, showMoveToTrashDialog = false, editor = null,
                    onBack = {}, onMoveToTrashClick = {}, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {},
                    onEditClick = {}, editorActions = EditorActions(), infoExpanded = true,
                )
            }
        }
        assertEquals(listOf("Added ${formatted(importedAt)}"), timeLineTexts())
        receipt = receipt(pages = 2, source = ReceiptSource.SCAN, capturedAtMillis = importedAt)
        composeRule.waitForIdle()
        assertEquals(listOf("Scanned ${formatted(importedAt)}"), timeLineTexts())
    }

    @Test
    fun tappingTheStrip_togglesIt_bothByTouchAndByTalkBack() {
        var expanded by mutableStateOf(false)
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(pages = 1, note = "Lunch", source = ReceiptSource.IMPORT, capturedAtMillis = photoTakenAt, addedAtMillis = importedAt),
                    isWriting = false, showMoveToTrashDialog = false, editor = null, onBack = {},
                    onMoveToTrashClick = {}, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {},
                    onEditClick = { calls += "edit" }, editorActions = EditorActions(),
                    infoExpanded = expanded,
                    onInfoExpandedChange = { expanded = it },
                )
            }
        }
        val strip = composeRule.onNodeWithTag(ReceiptDetailTestTags.INFO_STRIP)
        // A tap on the grab handle, away from the button.
        strip.performTouchInput { click(topCenter + androidx.compose.ui.geometry.Offset(0f, 8.dp.toPx())) }
        composeRule.waitForIdle()
        assertTrue(expanded)
        assertEquals(2, timeLineTexts().size)
        strip.assert(hasClickLabel("Show less"))

        strip.performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertFalse(expanded)
        assertEquals(0, timeLineTexts().size)
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun edit_worksInOneTap_whileCollapsed_withoutTogglingTheStrip() {
        setScreen(receipt(note = "Lunch"))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("edit:null"), calls)
    }

    // --- Move to trash ---

    @Test
    fun moveToTrashQuestion_asksFirst_withTheThumbnail_cancelDoesNothing_moveToTrashConfirms() {
        var showDialog by mutableStateOf(false)
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(pages = 3),
                    isWriting = false,
                    showMoveToTrashDialog = showDialog,
                    editor = null,
                    onBack = {},
                    onMoveToTrashClick = { calls += "moveToTrash"; showDialog = true },
                    onMoveToTrashConfirm = { calls += "moveToTrashConfirm"; showDialog = false },
                    onMoveToTrashDismiss = { calls += "moveToTrashDismiss"; showDialog = false },
                    onEditClick = {},
                    editorActions = EditorActions(),
                )
            }
        }
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).assertIsEnabled().performClick()
        composeRule.onNodeWithText(string(R.string.move_to_trash_dialog_title)).assertIsDisplayed()
        composeRule.onNodeWithText("You can restore it for 30 days.").assertIsDisplayed()
        composeRule.onNodeWithTag(DialogTestTags.THUMBNAIL).assertIsDisplayed()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CANCEL).assertTextEquals("Cancel").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG).assertCountEquals(0)
        assertEquals(listOf("moveToTrash", "moveToTrashDismiss"), calls)

        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CONFIRM)
            .assertTextEquals(string(R.string.move_to_trash_dialog_confirm))
            .performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("moveToTrash", "moveToTrashDismiss", "moveToTrash", "moveToTrashConfirm"), calls)
    }

    /** A tap just above and left of the newest dialog's window, outside the dialog's content. */
    private fun tapOutsideTheDialog() {
        val dialog = checkNotNull(ShadowDialog.getLatestDialog()) { "No dialog is showing" }
        composeRule.runOnUiThread {
            val time = SystemClock.uptimeMillis()
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
                val event = MotionEvent.obtain(time, time, action, -10f, -10f, 0)
                dialog.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun aTapOutsideTheMoveToTrashQuestion_dismissesIt() {
        setScreen(showMoveToTrashDialog = true)
        tapOutsideTheDialog()
        assertEquals(listOf("moveToTrashDismiss"), calls)
    }

    @Test
    @Config(qualifiers = NARROW_PHONE, fontScale = 2f)
    fun moveToTrashQuestion_putsConfirmAboveCancel_whenTheyDoNotFit_atFontScale2() {
        setScreen(showMoveToTrashDialog = true)
        val confirm = composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CONFIRM).getUnclippedBoundsInRoot()
        val cancel = composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_CANCEL).getUnclippedBoundsInRoot()
        assertTrue("Confirm is above Cancel", confirm.bottom <= cancel.top)
    }

    // --- Share ---

    private fun bounds(tag: String) = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    /** On a 411 dp phone: "Edit" at the start, "To gallery" and Share together at the end of one row. */
    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp")
    fun edit_toGallery_andShare_shareOneRow_inThatOrder_andEachTakesOneTap() {
        setScreen(receipt(note = "Lunch"))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE)
            .assertTextEquals(string(R.string.detail_share))
            .assertIsDisplayed()
            .assertIsEnabled()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).assertIsDisplayed().assertIsEnabled()
        val edit = bounds(ReceiptDetailTestTags.EDIT)
        val gallery = bounds(ReceiptDetailTestTags.SAVE_TO_GALLERY)
        val share = bounds(ReceiptDetailTestTags.SHARE)
        assertTrue("To gallery is right of Edit", gallery.left >= edit.right)
        assertTrue("Share is right of To gallery", share.left >= gallery.right)
        assertTrue("On one row", share.top < edit.bottom && edit.top < share.bottom && gallery.top < edit.bottom)
        assertTrue("Share ends inside the screen", share.right.value <= 411f)

        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).performClick()
        composeRule.waitForIdle()
        // One tap each; neither toggles the strip.
        assertEquals(listOf("share", "saveToGallery"), calls)
    }

    private fun assertStackedInTheRowsOrder(screenWidth: Float) {
        val edit = bounds(ReceiptDetailTestTags.EDIT)
        val gallery = bounds(ReceiptDetailTestTags.SAVE_TO_GALLERY)
        val share = bounds(ReceiptDetailTestTags.SHARE)
        assertTrue("To gallery is below Edit", gallery.top >= edit.bottom)
        assertTrue("Share is below To gallery", share.top >= gallery.bottom)
        assertEquals("All start at the same place", edit.left.value, gallery.left.value, 0.5f)
        assertEquals("All start at the same place", edit.left.value, share.left.value, 0.5f)
        // Nothing is clipped.
        listOf(edit, gallery, share).forEach { assertTrue(it.right.value <= screenWidth) }
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE).assertIsDisplayed()
    }

    private fun assertTwoRows(screenWidth: Float) {
        val edit = bounds(ReceiptDetailTestTags.EDIT)
        val gallery = bounds(ReceiptDetailTestTags.SAVE_TO_GALLERY)
        val share = bounds(ReceiptDetailTestTags.SHARE)
        assertTrue("To gallery and Share are on the row below Edit", gallery.top >= edit.bottom && share.top >= edit.bottom)
        assertTrue("To gallery and Share share their row", share.top < gallery.bottom && gallery.top < share.bottom)
        assertTrue("Share is right of To gallery", share.left >= gallery.right)
        // At the end, in thumb reach: Share ends where the one-row layout ends it, inside the screen.
        assertTrue(share.right.value <= screenWidth)
        assertTrue("Share is at the end", share.right.value > screenWidth - 24f)
        assertTrue("Edit is at the start", edit.left.value < 16f)
    }

    /**
     * Where the row does not fit (font scale 2), "Edit" stays alone at the start and "To gallery" and Share go to a
     * second row at the end.
     */
    @Test
    @Config(qualifiers = NARROW_PHONE, fontScale = 2f)
    fun toGalleryAndShare_moveToASecondRowAtTheEnd_whenTheRowDoesNotFit_atFontScale2() {
        setScreen(receipt(note = "Lunch"))
        assertTwoRows(320f)
    }

    /** Only where "To gallery" and Share do not fit side by side either (260 dp, font scale 2) do all three stack. */
    @Test
    @Config(qualifiers = "en-rUS-w260dp-h560dp", fontScale = 2f)
    fun theButtons_stackInTheRowsOrder_onA260dpScreen_atFontScale2() {
        setScreen(receipt(note = "Lunch"))
        assertStackedInTheRowsOrder(260f)
    }

    @Test
    fun aReceiptWithoutAnyImage_hasNoShareOrToGallery_butKeepsEdit() {
        setScreen(receipt(pages = 1, files = listOf(null)))
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("edit:null"), calls)
    }

    @Test
    fun share_andToGallery_areThereWhenExpanded_too() {
        setScreen(receipt(note = "Lunch"), expanded = true)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE).assertIsDisplayed().performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).assertIsDisplayed()
        composeRule.waitForIdle()
        assertEquals(listOf("share"), calls)
    }

    // --- Save to gallery ---

    /** While saving, "Saving…" with a spinner covers the screen; the buttons beneath show no progress of their own. */
    @Test
    fun whileSaving_aBlockingDialogSaysSaving() {
        // The spinner turns forever; the clock is paused so the test does not wait on it.
        composeRule.mainClock.autoAdvance = false
        setScreen(isSavingToGallery = true)
        composeRule.mainClock.advanceTimeBy(100)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVING_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithText("Saving to gallery…").assertIsDisplayed()
        composeRule.onAllNodesWithTag(AppButtonTestTags.BUSY, useUnmergedTree = true).assertCountEquals(0)
    }

    /** The screen cannot be left while saving: Back (in the dialog or on the screen) and a tap outside do nothing. */
    @Test
    fun whileSaving_backAndATapOutside_doNothing() {
        composeRule.mainClock.autoAdvance = false
        setScreen(isSavingToGallery = true)
        composeRule.mainClock.advanceTimeBy(100)

        Espresso.pressBackUnconditionally()
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        tapOutsideTheDialog()
        composeRule.mainClock.advanceTimeBy(100)

        assertEquals(emptyList<String>(), calls)
        assertFalse(composeRule.activity.isFinishing)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVING_DIALOG).assertIsDisplayed()
    }

    @Test
    fun saveQuestion_textsButtonsAndThumbnail_cancelAndSaveCallBack() {
        setScreen(receipt(pages = 3), saveQuestion = SaveQuestion(3))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_QUESTION_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithText("Save 3 pages to gallery?").assertIsDisplayed()
        // The title is the whole question: no other line.
        composeRule.onAllNodesWithText("gallery", substring = true).assertCountEquals(1)
        composeRule.onAllNodesWithText("missing", substring = true).assertCountEquals(0)
        composeRule.onNodeWithTag(DialogTestTags.THUMBNAIL).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_CANCEL).assertTextEquals("Cancel")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_CONFIRM).assertTextEquals("Save").performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_CANCEL).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("saveConfirm", "saveDismiss"), calls)
    }

    /** The question counts the pages that can be read, without naming the missing ones. */
    @Test
    fun saveQuestion_withMissingPages_countsTheReadablePages_only() {
        setScreen(receipt(pages = 4, files = listOf(null, File("p2.jpg"), null, File("p4.jpg"))), saveQuestion = SaveQuestion(2))
        composeRule.onNodeWithText("Save 2 pages to gallery?").assertIsDisplayed()
        composeRule.onAllNodesWithText("missing", substring = true).assertCountEquals(0)
        composeRule.onAllNodesWithText("of 4", substring = true).assertCountEquals(0)
    }

    @Test
    fun saveQuestion_forASinglePage_saysPage() {
        setScreen(receipt(pages = 1), saveQuestion = SaveQuestion(1))
        composeRule.onNodeWithText("Save 1 page to gallery?").assertIsDisplayed()
    }

    @Test
    fun aTapOutsideTheSaveQuestion_cancelsIt() {
        setScreen(receipt(pages = 2), saveQuestion = SaveQuestion(2))
        tapOutsideTheDialog()
        assertEquals(listOf("saveDismiss"), calls)
    }

    @Test
    fun notEnoughSpace_saysHowMuchToFree_andOkCallsBack() {
        setScreen(saveNoSpace = SaveNoSpace(12_000_000L))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_NO_SPACE_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithText("Not enough space").assertIsDisplayed()
        composeRule.onNodeWithText("Free 12 MB, then try again.").assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_NO_SPACE_OK).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("saveNoSpaceOk"), calls)
    }

    @Test
    fun notEnoughSpace_withAnUnknownAmount_isTheTitleAlone() {
        setScreen(saveNoSpace = SaveNoSpace(null))
        composeRule.onNodeWithText("Not enough space").assertIsDisplayed()
        composeRule.onAllNodesWithText("Free", substring = true).assertCountEquals(0)
    }

    @Test
    fun cantShare_hasItsTextsAndOk() {
        setScreen(showShareUnavailable = true)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_UNAVAILABLE_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithText("Can't share").assertIsDisplayed()
        composeRule.onNodeWithText("No app on this phone can share images.").assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_UNAVAILABLE_OK).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("shareUnavailableOk"), calls)
    }

    @Test
    fun trashedMode_hasNoShare_andNoShareDialogs() {
        setScreen(
            receipt(pages = 3),
            trash = TrashedReceiptInfo(1_795_800_000_000L, daysLeft = 12),
            showShareUnavailable = true,
            isSavingToGallery = true,
            saveQuestion = SaveQuestion(3),
            saveNoSpace = SaveNoSpace(12_000_000L),
        )
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_QUESTION_DIALOG).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVING_DIALOG).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_NO_SPACE_DIALOG).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE_UNAVAILABLE_DIALOG).assertCountEquals(0)
    }

    // --- Trashed mode (opened from the trash) ---

    private val movedAt = 1_795_800_000_000L

    @Test
    fun trashedMode_collapsed_showsTheValuesTheBannerAndRestore_withoutTimesOrEditing() {
        setScreen(receipt(note = "Lunch with the team"), trash = TrashedReceiptInfo(movedAt, daysLeft = 12))

        composeRule.onNodeWithTag(ReceiptDetailTestTags.TRASH_BANNER).assertIsDisplayed()
        composeRule.onNodeWithText("In the trash, 12 days left").assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.MOVED_TO_TRASH_LINE)
            .assertTextEquals("Moved ${formatted(movedAt)}")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.RESTORE).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY)
            .assertTextEquals(string(R.string.delete_permanently))
            .assertIsDisplayed()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.TIME_LINE).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptValueTestTags.MERCHANT).assertTextEquals("City Hardware")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE).assertTextEquals("Lunch with the team")
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.LINK).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.EDIT).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).assertCountEquals(0)
    }

    @Test
    fun trashedMode_expanded_alsoShowsTheTimesAndTheNote_readOnly() {
        setScreen(receipt(note = "Lunch with the team"), trash = TrashedReceiptInfo(movedAt, daysLeft = 12), expanded = true)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.TRASH_BANNER).assertIsDisplayed()
        assertEquals(1, timeLineTexts().size)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE).assertTextEquals("Lunch with the team")
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.EDIT).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.RESTORE).assertIsDisplayed()
    }

    @Test
    fun trashedMode_bannerSaysOneDay_orDeletingSoon() {
        var trash by mutableStateOf(TrashedReceiptInfo(movedAt, daysLeft = 1))
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(), isWriting = false, showMoveToTrashDialog = false, editor = null,
                    onBack = {}, onMoveToTrashClick = {}, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {},
                    onEditClick = {}, editorActions = EditorActions(), trash = trash,
                )
            }
        }
        composeRule.onNodeWithText("In the trash, 1 day left").assertIsDisplayed()
        trash = TrashedReceiptInfo(movedAt, daysLeft = 0)
        composeRule.onNodeWithText("In the trash. Deleting soon.").assertIsDisplayed()
    }

    @Test
    fun trashedMode_restoreAndDeletePermanently_callBack() {
        setScreen(trash = TrashedReceiptInfo(movedAt, daysLeft = 30))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.RESTORE).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("restore", "deletePermanently"), calls)
    }

    @Test
    fun trashedMode_buttonsAreDisabledWhileWriting() {
        setScreen(trash = TrashedReceiptInfo(movedAt, daysLeft = 30), isWriting = true)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.RESTORE).assertIsNotEnabled()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY).assertIsNotEnabled()
    }

    @Test
    fun deletePermanentlyQuestion_namesThePages_showsTheThumbnail_cancelAndConfirmCallBack() {
        setScreen(receipt(pages = 3), trash = TrashedReceiptInfo(movedAt, 30), showDeletePermanentlyDialog = true)
        composeRule.onNodeWithText(string(R.string.delete_permanently_dialog_title)).assertIsDisplayed()
        composeRule.onNodeWithText("This receipt and its 3 pages will be removed. This can't be undone.").assertIsDisplayed()
        composeRule.onNodeWithTag(DialogTestTags.THUMBNAIL).assertIsDisplayed()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY_CANCEL).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DELETE_PERMANENTLY_CONFIRM)
            .assertTextEquals("Delete")
            .performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("deletePermanentlyDismiss", "deletePermanentlyConfirm"), calls)
    }

    @Test
    fun deletePermanentlyQuestion_onePage() {
        setScreen(receipt(pages = 1), trash = TrashedReceiptInfo(movedAt, 30), showDeletePermanentlyDialog = true)
        composeRule.onNodeWithText("This receipt and its page will be removed. This can't be undone.").assertIsDisplayed()
    }

    @Test
    fun deletePermanentlyQuestion_receiptWithoutStoredPages_usesTheVariantWithoutACount_andStillAThumbnail() {
        setScreen(
            receipt(pages = 1).copy(storedPageCount = 0),
            trash = TrashedReceiptInfo(movedAt, 30),
            showDeletePermanentlyDialog = true,
        )
        composeRule.onNodeWithText("This receipt will be removed. This can't be undone.").assertIsDisplayed()
        composeRule.onNodeWithTag(DialogTestTags.THUMBNAIL).assertIsDisplayed()
    }

    @Test
    fun aTapOutsideTheDeletePermanentlyQuestion_dismissesIt() {
        setScreen(trash = TrashedReceiptInfo(movedAt, 30), showDeletePermanentlyDialog = true)
        tapOutsideTheDialog()
        assertEquals(listOf("deletePermanentlyDismiss"), calls)
    }

    @Test
    fun trashedMode_neverShowsTheEditorOrTheMoveToTrashQuestion() {
        setScreen(
            trash = TrashedReceiptInfo(movedAt, 30),
            showMoveToTrashDialog = true,
            editor = editorUi().copy(showDiscardQuestion = true),
        )
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.EDITOR).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.DISCARD_DIALOG).assertCountEquals(0)
    }

    // --- The editor ---

    /** The screen with an editor that changes as in the app, starting with [start]. */
    private fun setEditor(start: EditorUi, saved: (EditorUi) -> EditorUi = { it }): () -> EditorUi {
        var ui by mutableStateOf(start)
        fun change(what: (ReceiptEditor) -> ReceiptEditor) { ui = ui.copy(editor = what(ui.editor)) }
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(), isWriting = false, showMoveToTrashDialog = false, editor = ui, onBack = { calls += "back" },
                    onMoveToTrashClick = {}, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {}, onEditClick = {},
                    editorActions = EditorActions(
                        onTabClick = { tab -> change { it.copy(tab = tab) } },
                        onTextChange = { text -> change { it.typed(text) } },
                        onSuggestionClick = { value -> change { it.suggestionTapped(value) } },
                        onKey = { calls += "key" },
                        onSave = {
                            calls += "save"
                            ui = saved(ui)
                        },
                        onCancel = { calls += "cancel" },
                        onCurrencyPicked = { currency ->
                            change { it.copy(currency = currency) }
                            ui = ui.copy(showCurrencyList = false)
                        },
                        onCurrencyListOpen = { ui = ui.copy(showCurrencyList = true) },
                        onCurrencyListDismiss = { ui = ui.copy(showCurrencyList = false) },
                    ),
                )
            }
        }
        composeRule.waitForIdle()
        return { ui }
    }

    private fun tab(tab: EditorTab) = composeRule.onNodeWithTag(ReceiptDetailTestTags.editorTab(tab))

    private val field get() = composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_FIELD)

    @Test
    fun theEditor_keepsTheReceiptInView_insteadOfTheBarAndThePanel() {
        setEditor(editorUi())
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDITOR).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.PAGER).assertIsDisplayed()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.MOVE_TO_TRASH).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.INFO_STRIP).assertCountEquals(0)
        assertTrue(bounds(ReceiptDetailTestTags.EDITOR).top >= bounds(ReceiptDetailTestTags.PAGER).bottom)

        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_CANCEL).assertContentDescriptionEquals(string(R.string.edit_close)).performClick()
        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals(listOf("cancel", "cancel"), calls)
        assertFalse(composeRule.activity.isFinishing)
    }

    @Test
    fun theTabs_sayWhatIsMarkedAndChanged() {
        val ui = setEditor(editorUi())
        tab(EditorTab.TOTAL).assertIsSelected().assertContentDescriptionEquals("Total, not sure")
        tab(EditorTab.MERCHANT).assertContentDescriptionEquals("Merchant").performClick()
        field.assert(hasText("City Hardware"))
        // Looking at the marked total did not deal with it.
        tab(EditorTab.TOTAL).assertContentDescriptionEquals("Total, not sure")

        field.performTextReplacement("City Hardware Ltd")
        tab(EditorTab.MERCHANT).assertContentDescriptionEquals(composeRule.activity.getString(R.string.edit_changed, "Merchant"))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_CLEAR).performClick()
        composeRule.waitForIdle()
        assertEquals("", ui().editor.merchant.text)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.EDIT_CLEAR).assertCountEquals(0)

        tab(EditorTab.NOTE).performClick()
        field.assert(hasText("Hallway paint"))
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SUGGESTION).assertCountEquals(0)
    }

    @Test
    fun theButtons_showTheLikelyValues_andATapPutsOneInTheField() {
        val ui = setEditor(editorUi())
        val buttons = composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SUGGESTION)
        buttons.assertCountEquals(3)
        buttons[0].assertTextEquals("$42.85").assertIsSelected()
        buttons[1].assertTextEquals("$39.35").performClick()
        composeRule.waitForIdle()
        assertEquals("39.35", ui().editor.total.text)
        field.assert(hasText("39.35"))
        // They do not move.
        buttons[0].assertTextEquals("$42.85").assertIsNotSelected()
        buttons[1].assertIsSelected()

        tab(EditorTab.DATE).performClick()
        buttons.assertCountEquals(2)
        buttons[0].assertTextEquals("Sat, Nov 28, 2026")
    }

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h1200dp")
    fun theDate_isPickedInACalendar() {
        val ui = setEditor(editorUi(EditorTab.DATE))
        field.assertTextEquals("Sat, Nov 28, 2026")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.CALENDAR).assertExists()
        composeRule.onNode(hasText("Tuesday, November 24, 2026", substring = true)).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(LocalDate.of(2026, 11, 24), ui().editor.pickedDate)
        // Tomorrow cannot be picked.
        composeRule.onNode(hasText("Monday, November 30, 2026", substring = true)).assertIsNotEnabled()

        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_CLEAR).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(null, ui().editor.pickedDate)
        field.assertTextEquals("No date")
        // A button moves the calendar too: picking its day again needs no month change.
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SUGGESTION)[0].performClick()
        composeRule.waitForIdle()
        assertEquals(LocalDate.of(2026, 11, 28), ui().editor.pickedDate)
    }

    @Test
    fun theKeyboardsKey_isNextWhileAValueWaits_elseDone() {
        // On Merchant the marked total is next.
        setEditor(editorUi(EditorTab.MERCHANT))
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.ImeAction, ImeAction.Next)).performImeAction()
        tab(EditorTab.TOTAL).performClick()
        composeRule.waitForIdle()
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.ImeAction, ImeAction.Done)).performImeAction()
        assertEquals(listOf("key", "key"), calls)
    }

    @Test
    fun theCurrency_isPickedInTheMenu_orInTheFullList() {
        val ui = setEditor(editorUi())
        composeRule.onNodeWithTag(ReceiptDetailTestTags.CURRENCY).assertContentDescriptionEquals("Currency, $").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.CURRENCY_MENU).assertExists()
        composeRule.onNode(hasTestTag(ReceiptDetailTestTags.CURRENCY_ROW) and hasText("On the receipt", substring = true)).assertIsSelected()
        composeRule.onNode(hasTestTag(ReceiptDetailTestTags.CURRENCY_ROW) and hasText("Euro", substring = true)).performClick()
        composeRule.waitForIdle()
        assertEquals(ShownCurrency.Code("EUR"), ui().editor.currency)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SUGGESTION)[0].assertTextEquals("€42.85")
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.CURRENCY_MENU).assertCountEquals(0)

        composeRule.onNodeWithTag(ReceiptDetailTestTags.CURRENCY).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.CURRENCY_MORE).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.CURRENCY_LIST).assertIsDisplayed()
        // The editor beneath is hidden from TalkBack.
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.EDITOR).assertCountEquals(0)
        val search = composeRule.onNodeWithTag(ReceiptDetailTestTags.CURRENCY_SEARCH)
        search.performTextInput("zzz")
        composeRule.onNodeWithText(string(R.string.currency_not_found)).assertIsDisplayed()
        search.performTextReplacement("swiss")
        composeRule.onNode(hasTestTag(ReceiptDetailTestTags.CURRENCY_ROW) and hasText("CHF")).performClick()
        composeRule.waitForIdle()
        assertEquals(ShownCurrency.Code("CHF"), ui().editor.currency)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.CURRENCY_LIST).assertCountEquals(0)
        // Back to the one on the paper; the full list closes with Back too.
        composeRule.onNodeWithTag(ReceiptDetailTestTags.CURRENCY).performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasTestTag(ReceiptDetailTestTags.CURRENCY_ROW) and hasText("On the receipt", substring = true)).performClick()
        composeRule.waitForIdle()
        assertEquals(ShownCurrency.Printed("$"), ui().editor.currency)
    }

    @Test
    fun theFullListOfCurrencies_closesWithBack_andKeepsTheEditor() {
        val ui = setEditor(editorUi().copy(showCurrencyList = true))
        Espresso.pressBack()
        composeRule.waitForIdle()
        assertFalse(ui().showCurrencyList)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDITOR).assertIsDisplayed()
        assertEquals(emptyList<String>(), calls)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun underTheFullListOfCurrencies_keysDoNotChangeTheTotal_andTheFieldHasTheFocusAgainAfterIt() {
        val ui = setEditor(editorUi())
        field.assertIsFocused()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.CURRENCY).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.CURRENCY_MORE).performClick()
        composeRule.waitForIdle()
        composeRule.onRoot().performKeyInput {
            pressKey(Key.Five)
            pressKey(Key.Enter)
        }
        composeRule.waitForIdle()
        assertEquals("42.85", ui().editor.total.text)
        assertEquals(emptyList<String>(), calls)

        Espresso.pressBack()
        composeRule.waitForIdle()
        assertFalse(ui().showCurrencyList)
        field.assertIsFocused()
    }

    /** The field is created anew: after a rotation, or on coming back to the tab. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theTotal_isSelectedOnlyWhileNothingWasTyped() {
        val ui = setEditor(editorUi { it.typed("17") })
        composeRule.onRoot().performKeyInput { pressKey(Key.Five) }
        composeRule.waitForIdle()
        assertEquals("175", ui().editor.total.text)
        tab(EditorTab.NOTE).performClick()
        tab(EditorTab.TOTAL).performClick()
        composeRule.waitForIdle()
        composeRule.onRoot().performKeyInput { pressKey(Key.Five) }
        composeRule.waitForIdle()
        assertEquals("1755", ui().editor.total.text)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun theFoundTotal_isReplacedByTyping() {
        val ui = setEditor(editorUi())
        composeRule.onRoot().performKeyInput { pressKey(Key.Five) }
        composeRule.waitForIdle()
        assertEquals("5", ui().editor.total.text)
    }

    @Test
    @Config(qualifiers = NARROW_PHONE)
    fun theCalendar_showsAllSevenDays_onANarrowPhone() {
        setEditor(editorUi(EditorTab.DATE))
        for (day in listOf("Sunday, November 22, 2026", "Saturday, November 28, 2026")) {
            // In pixels (1 px is 1 dp here): the smaller calendar has its own dp.
            val node = composeRule.onNode(hasText(day, substring = true)).fetchSemanticsNode()
            val right = node.positionInRoot.x + node.size.width
            assertTrue("$day: ${node.positionInRoot.x} to $right", node.positionInRoot.x >= 0f && right <= 320f)
        }
    }

    /** Saves above a keyboard of height [keyboard], scrolled to the end, and expects the tabs, the field and the error in view. */
    private fun assertTheErrorIsInView(height: Int, keyboard: Int, start: EditorUi, saved: (EditorUi) -> EditorUi) {
        setEditor(start, saved)
        composeRule.applyInsets(keyboard = keyboard.dp)
        if (start.editor.value(start.editor.tab).suggestions.isNotEmpty()) {
            composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SUGGESTION)[0].performScrollTo()
        }
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_SAVE).performClick()
        composeRule.waitForIdle()
        val tabs = bounds(ReceiptDetailTestTags.editorTab(start.editor.tab))
        val field = bounds(ReceiptDetailTestTags.EDIT_FIELD)
        val error = bounds(ReceiptDetailTestTags.EDIT_ERROR)
        assertTrue("$tabs", tabs.top >= 24.dp)
        assertTrue("$field below $tabs", field.top >= tabs.bottom)
        assertTrue("$error below $field", error.top >= field.bottom)
        assertTrue("$error", error.bottom <= (height - keyboard).dp)
    }

    @Test
    @Config(qualifiers = "en-rUS-w780dp-h360dp-land")
    fun anInvalidAmount_isInView_aboveTheKeyboardOfAPhoneOnItsSide() = assertTheErrorIsInView(
        height = 360,
        keyboard = 190,
        start = editorUi { it.typed("171.0.2") },
    ) { it.copy(editor = it.editor.copy(isAmountInvalid = true)) }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h640dp")
    fun aFailedSave_isInView_aboveTheKeyboardOfASmallPhone() = assertTheErrorIsInView(
        height = 640,
        keyboard = 340,
        start = editorUi(EditorTab.NOTE) { it.typed("One\nTwo\nThree\nFour\nFive\nSix") },
    ) { it.copy(showSaveError = true) }

    @Test
    fun nothingMoves_whileSaving() {
        setEditor(editorUi(EditorTab.NOTE)) { it.copy(isSaving = true) }
        val tags = EditorTab.entries.map(ReceiptDetailTestTags::editorTab) + ReceiptDetailTestTags.EDIT_SAVE + ReceiptDetailTestTags.EDIT_FIELD
        val before = tags.map(::bounds)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_SAVE).assertTextEquals("Save").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_SAVE).assertTextEquals("Saving…")
        assertEquals(before, tags.map(::bounds))
    }

    private val save get() = composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_SAVE)

    @Test
    fun save_saysSaveAll_whileAnotherTabHoldsAChange() {
        setEditor(editorUi()) { it.copy(isSaving = true) }
        save.assertTextEquals("Save")
        field.performTextReplacement("42.80")
        save.assertTextEquals("Save")
        tab(EditorTab.DATE).performClick()
        save.assertTextEquals("Save all")
        tab(EditorTab.TOTAL).performClick()
        save.assertTextEquals("Save")
        // Two changed tabs, on either.
        tab(EditorTab.NOTE).performClick()
        field.performTextReplacement("Hall")
        save.assertTextEquals("Save all")
        tab(EditorTab.TOTAL).performClick()
        save.assertTextEquals("Save all").performClick()
        save.assertTextEquals("Saving…")
    }

    @Test
    fun save_saysSaveAgain_afterTheChangeWasUndone() {
        setEditor(editorUi(EditorTab.MERCHANT))
        field.performTextReplacement("City")
        tab(EditorTab.NOTE).performClick()
        save.assertTextEquals("Save all")
        tab(EditorTab.MERCHANT).performClick()
        field.performTextReplacement("City Hardware")
        tab(EditorTab.NOTE).performClick()
        save.assertTextEquals("Save")
    }

    /** The tabs beside Save on one row, and the same places whatever Save says. */
    @Test
    @Config(qualifiers = "en-rUS-w360dp-h640dp-xxhdpi")
    fun nothingMoves_whenSaveSaysSomethingElse_onASmallPhone() {
        setEditor(editorUi(EditorTab.NOTE)) { it.copy(isSaving = true) }
        // The label of the tab that is showing is bold, so wider: the places are compared on the same tab.
        val tags = EditorTab.entries.map(ReceiptDetailTestTags::editorTab) + ReceiptDetailTestTags.EDIT_SAVE + ReceiptDetailTestTags.EDIT_FIELD
        val before = tags.map(::bounds)
        val button = bounds(ReceiptDetailTestTags.EDIT_SAVE)
        for (tab in EditorTab.entries) {
            val bounds = bounds(ReceiptDetailTestTags.editorTab(tab))
            assertTrue("$tab $bounds, $button", bounds.top < button.bottom && bounds.right <= button.left)
        }
        save.assertTextEquals("Save")
        tab(EditorTab.MERCHANT).performClick()
        field.performTextReplacement("City")
        tab(EditorTab.NOTE).performClick()
        save.assertTextEquals("Save all")
        assertEquals(before, tags.map(::bounds))
        save.performClick()
        save.assertTextEquals("Saving…")
        assertEquals(before, tags.map(::bounds))
    }

    /** At least a third of the screen, on every tab; a quarter beside the calendar. */
    private fun assertTheReceiptStaysInView() {
        setEditor(editorUi())
        for (tab in EditorTab.entries) {
            tab(tab).performClick()
            composeRule.waitForIdle()
            val viewer = bounds(ReceiptDetailTestTags.PAGER)
            assertTrue("$tab: $viewer", viewer.bottom - viewer.top >= bounds(ReceiptDetailTestTags.SCREEN).bottom / (if (tab == EditorTab.DATE) 4 else 3) - 1.dp)
            assertEquals(viewer.bottom.value, bounds(ReceiptDetailTestTags.EDITOR).top.value, 1f)
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w891dp-h411dp-land")
    fun theReceipt_staysInViewAboveTheEditor_inLandscape() = assertTheReceiptStaysInView()

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h640dp")
    fun theReceipt_staysInViewAboveTheEditor_onASmallPhone() = assertTheReceiptStaysInView()

    @OptIn(ExperimentalCoilApi::class)
    @Test
    fun theReceipt_isShownWhereTheValueWasRead_onItsPage() {
        val image = fakeReceiptBitmap(width = 900, height = 5000).asImage()
        val places = mapOf(
            EditorTab.MERCHANT to PaperPosition(0, 0.3f),
            EditorTab.TOTAL to PaperPosition(1, 0.8f),
            EditorTab.DATE to PaperPosition(1, 0.6f),
        )
        val start = editorUi(EditorTab.MERCHANT) {
            it.copy(
                merchant = it.merchant.copy(suggestions = listOf(Suggestion("City Hardware", places[EditorTab.MERCHANT]))),
                total = it.total.copy(suggestions = listOf(Suggestion("42.85", places[EditorTab.TOTAL]))),
                date = it.date.copy(suggestions = listOf(Suggestion("2026-11-28", places[EditorTab.DATE]))),
            )
        }
        var ui by mutableStateOf(start)
        composeRule.setContent {
            CompositionLocalProvider(
                LocalInspectionMode provides true,
                LocalAsyncImagePreviewHandler provides AsyncImagePreviewHandler { image },
            ) {
                ReceiptVaultTheme {
                    ReceiptDetailScreen(
                        receipt = receipt(pages = 2), isWriting = false, showMoveToTrashDialog = false, editor = ui, onBack = {},
                        onMoveToTrashClick = {}, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {}, onEditClick = {},
                        editorActions = EditorActions(),
                    )
                }
            }
        }
        // Each tab twice: the first, and one that was left scrolled elsewhere.
        for (tab in places.keys + EditorTab.NOTE + places.keys.reversed()) {
            ui = ui.copy(editor = ui.editor.copy(tab = tab))
            composeRule.waitForIdle()
            val place = places[tab] ?: continue
            val page = composeRule.onNode(hasContentDescription("Page ${place.page + 1} of 2") and hasTestTag(ReceiptDetailTestTags.PAGE_LABEL).not(), useUnmergedTree = true)
                .getUnclippedBoundsInRoot()
            val viewer = bounds(ReceiptDetailTestTags.PAGER)
            val row = page.top + (page.bottom - page.top) * place.fraction
            assertTrue("$tab at $row in $viewer (page $page)", row > viewer.top && row < viewer.bottom)
        }
    }

    @Test
    fun theEditor_whileSaving_saysSaving_andTakesNothing() {
        setScreen(editor = editorUi().copy(isSaving = true))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_SAVE).assertTextEquals("Saving…").assertIsNotEnabled()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_CANCEL).assertIsNotEnabled()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_CLEAR).assertIsNotEnabled()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.CURRENCY).assertIsNotEnabled()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SUGGESTION)[1].assertIsNotEnabled()

        Espresso.pressBackUnconditionally()
        composeRule.waitForIdle()
        assertEquals(emptyList<String>(), calls)
        // Back was taken by the editor: it neither left the screen nor the app.
        assertFalse(composeRule.activity.isFinishing)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDITOR).assertIsDisplayed()
    }

    @Test
    fun errors_areShownWithTheTypedTextStillInTheField() {
        val typed = editorUi { it.typed("12.5x").copy(isAmountInvalid = true) }
        val ui = setEditor(typed)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_ERROR).assertTextEquals(string(R.string.edit_invalid_amount))
        field.assert(hasText("12.5x"))
        // The error goes with the next change.
        field.performTextReplacement("12.50")
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.EDIT_ERROR).assertCountEquals(0)
        assertEquals("12.50", ui().editor.amount)
    }

    @Test
    fun aFailedSave_saysSo_andSaveWorksAgain() {
        setScreen(editor = editorUi().copy(showSaveError = true))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_ERROR).assertTextEquals(string(R.string.edit_save_failed))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_SAVE).assertTextEquals("Save").assertIsEnabled().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("save"), calls)
    }

    @Test
    fun theEditor_ignoresATapRightAfterItOpened_andTakesOneAMomentLater() {
        var editor by mutableStateOf<EditorUi?>(null)
        composeRule.setContent {
            ReceiptVaultTheme {
                ReceiptDetailScreen(
                    receipt = receipt(), isWriting = false, showMoveToTrashDialog = false, editor = editor, onBack = { calls += "back" },
                    onMoveToTrashClick = { calls += "moveToTrash" }, onMoveToTrashConfirm = {}, onMoveToTrashDismiss = {},
                    onEditClick = { calls += "edit" }, editorActions = recordingActions,
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false

        composeRule.runOnUiThread {
            editor = editorUi()
            Snapshot.sendApplyNotifications()
        }
        repeat(8) { composeRule.mainClock.advanceTimeByFrame() }
        // A second tap aimed at the panel's buttons a moment ago does nothing.
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_SAVE).performTouchInput { click() }
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_CANCEL).performTouchInput { click() }
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        assertEquals(emptyList<String>(), calls)

        composeRule.mainClock.advanceTimeBy(400)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_SAVE).performTouchInput { click() }
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        assertEquals(listOf("save"), calls)
    }

    // --- Discard changes? ---

    @Test
    fun discardQuestion_textsAndButtons_keepEditingAndDiscardCallBack() {
        setScreen(editor = editorUi().copy(showDiscardQuestion = true))
        composeRule.onNodeWithText("Discard changes?").assertIsDisplayed()
        composeRule.onNodeWithText("Your edits will be lost.").assertIsDisplayed()
        composeRule.onAllNodesWithTag(DialogTestTags.THUMBNAIL).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DISCARD_KEEP).assertTextEquals("Keep editing").performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DISCARD_CONFIRM).assertTextEquals("Discard").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("keepEditing", "discard"), calls)
    }

    @Test
    fun discardQuestion_aTapOutside_keepsEditing() {
        setScreen(editor = editorUi().copy(showDiscardQuestion = true))
        tapOutsideTheDialog()
        assertEquals(listOf("keepEditing"), calls)
    }

    @Test
    fun discardQuestion_back_keepsEditing() {
        setScreen(editor = editorUi().copy(showDiscardQuestion = true))
        Espresso.pressBack()
        composeRule.waitForIdle()
        assertEquals(listOf("keepEditing"), calls)
    }

    // --- "Discard changes?" with the real view model: the question, and the stored note untouched after Discard ---

    private fun withRealViewModel(note: String, test: (viewModel: ReceiptDetailViewModel, read: () -> String?) -> Unit) {
        val context = composeRule.activity.applicationContext
        val database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val files = ReceiptFiles(context.filesDir, context.cacheDir)
            val repository = ReceiptRepository(database.receiptDao(), files, context.contentResolver, Clock.systemUTC())
            val (id, uuid) = runBlocking {
                val uuid = repository.createReceipt(
                    listOf(scannerOutputFile(context, "f2.jpg", jpegBytes())),
                    ReceiptSource.SCAN,
                )
                val id = database.findReceiptByUuid(uuid)!!.id
                repository.updateNote(id, note)
                id to uuid
            }
            val viewModel = ReceiptDetailViewModel(
                receiptId = id,
                mode = DetailMode.ACTIVE,
                repository = repository,
                receiptFiles = files,
                clock = Clock.systemUTC(),
                savedStateHandle = SavedStateHandle(),
                writeScope = scope,
                onLoadFailed = {},
                saveToGallery = { GallerySaveResult.Failed },
            )
            composeRule.setContent { ReceiptVaultTheme { ReceiptDetailRoute(viewModel = viewModel, onClose = { calls += "close" }) } }
            composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.EDIT), timeoutMillis = 10_000)
            test(viewModel) { database.findReceiptByUuid(uuid)!!.note }
        } finally {
            scope.cancel()
            database.close()
        }
    }

    @Test
    fun withAChange_xAndSystemBackAsk_discardChanges_andDiscardLeavesTheStoredNote() = withRealViewModel("Old note") { _, storedNote ->
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.EDITOR), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.editorTab(EditorTab.NOTE)).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_FIELD).assert(hasText("Old note"))

        // Unchanged: ✕ closes at once.
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_CANCEL).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.EDITOR).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.DISCARD_DIALOG).assertCountEquals(0)

        // Changed: ✕ asks; Keep editing keeps the text.
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT).performClick()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.EDITOR), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.editorTab(EditorTab.NOTE)).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_FIELD).performTextReplacement("Old note, edited")
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_CANCEL).performClick()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DISCARD_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DISCARD_KEEP).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.DISCARD_DIALOG).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_FIELD).assert(hasText("Old note, edited"))

        // System Back asks too; Discard closes the editor and the stored note is untouched.
        Espresso.pressBack()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DISCARD_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.DISCARD_CONFIRM).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.EDITOR).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE).assertTextEquals("Old note")
        assertEquals("Old note", storedNote())
        assertEquals(emptyList<String>(), calls)
        composeRule.onAllNodesWithText("Old note, edited").assertCountEquals(0)
    }
}
