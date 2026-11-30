package com.receiptvault.app.ui.detail

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.R
import com.receiptvault.app.data.GalleryPage
import com.receiptvault.app.data.GallerySaveResult
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptEntity
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.ui.components.AppButtonTestTags
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "To gallery" on the receipt screen with the real view model, files and database (docs/plans/step-4c-share-receipt.md,
 * sections 10.1 and 10.6); the gallery itself is a stand-in here (GallerySaverTest covers the MediaStore sequence): the
 * question every time (and its missing-page variant) and Cancel, "No images to save.", the result messages, "Not enough
 * space", progress while saving, leaving the screen cancels without a message, no button in the trash or without stored
 * pages, a double tap asks once, the question is saved state and its Save checks the files again.
 */
@RunWith(AndroidJUnit4::class)
class ReceiptSaveToGalleryTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val context get() = composeRule.activity.applicationContext

    /** Tue, Nov 3, 2026, 7:10 PM in Los Angeles: every receipt here is saved at this time. */
    private val clock = Clock.fixed(Instant.parse("2026-11-04T03:10:00Z"), ZoneId.of("America/Los_Angeles"))
    private lateinit var database: ReceiptDatabase
    private lateinit var files: ReceiptFiles
    private lateinit var repository: ReceiptRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Every call of the stand-in gallery, and what it answers. */
    private val saved = mutableListOf<List<GalleryPage>>()
    private var answer: suspend (List<GalleryPage>) -> GallerySaveResult = { GallerySaveResult.Saved(it.size) }

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
        files = ReceiptFiles(context.filesDir, context.cacheDir)
        repository = ReceiptRepository(database.receiptDao(), files, context.contentResolver, clock)
    }

    @After
    fun tearDown() {
        scope.cancel()
        database.close()
        files.receiptsRoot.deleteRecursively()
    }

    private class Saved(val id: Long, val pageFiles: List<File>)

    private fun save(pages: Int): Saved = runBlocking {
        val uris = (0 until pages).map { scannerOutputFile(context, "gallery_$it.jpg", jpegBytes(color = 0xFF000000.toInt() + it)) }
        val uuid = repository.createReceipt(uris, ReceiptSource.SCAN)
        val id = database.findReceiptByUuid(uuid)!!.id
        Saved(id, database.pagesOfReceipt(id).map { files.pageFile(uuid, it.fileName) })
    }

    private fun viewModel(id: Long, mode: DetailMode = DetailMode.ACTIVE, handle: SavedStateHandle = SavedStateHandle()) =
        ReceiptDetailViewModel(
            receiptId = id,
            mode = mode,
            repository = repository,
            receiptFiles = files,
            clock = clock,
            savedStateHandle = handle,
            writeScope = scope,
            onLoadFailed = {},
            saveToGallery = { pages ->
                saved += pages
                answer(pages)
            },
        )

    private var shown: ReceiptDetailViewModel? by mutableStateOf(null)

    /** Content is set once per test; later calls swap the view model (null shows nothing: the screen was left). */
    private fun show(viewModel: ReceiptDetailViewModel?) {
        val first = shown == null && !contentSet
        composeRule.runOnUiThread { shown = viewModel }
        if (first) {
            contentSet = true
            composeRule.setContent {
                ReceiptVaultTheme {
                    shown?.let { current -> key(current) { ReceiptDetailRoute(viewModel = current, onClose = {}) } }
                }
            }
        }
        composeRule.waitForIdle()
        if (viewModel != null) {
            composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.INFO_STRIP), timeoutMillis = 10_000)
        }
    }

    private var contentSet = false

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun tapToGallery() = composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).performClick()

    private fun waitForQuestion() = composeRule.waitUntilExactlyOneExists(
        hasTestTag(ReceiptDetailTestTags.SAVE_QUESTION_DIALOG),
        timeoutMillis = 10_000,
    )

    private fun waitForText(text: String) = composeRule.waitUntilExactlyOneExists(hasText(text), timeoutMillis = 10_000)

    private fun confirmAfterTheGuard() {
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_CONFIRM).performClick()
    }

    private val warning get() = string(R.string.gallery_save_question_message)

    @Test
    fun toGallery_isALabelledButton_thatTalkBackReadsAsSaveToGallery() {
        show(viewModel(save(pages = 1).id))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY)
            .assertIsDisplayed()
            .assertIsEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("Save to gallery")))
    }

    @Test
    fun theQuestionAsksEveryTime_cancelSavesNothing_saveSavesEveryPage() {
        val receipt = save(pages = 3)
        val viewModel = viewModel(receipt.id)
        show(viewModel)

        tapToGallery()
        waitForQuestion()
        composeRule.onNodeWithText("Save 3 pages to gallery?").assertIsDisplayed()
        composeRule.onNodeWithText(warning).assertIsDisplayed()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_CANCEL).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_QUESTION_DIALOG).assertCountEquals(0)
        assertEquals(0, saved.size)

        // Asked again the next time, then Save copies every page in order, named as for sharing.
        composeRule.mainClock.advanceTimeBy(1_000)
        tapToGallery()
        waitForQuestion()
        confirmAfterTheGuard()
        waitForText(string(R.string.gallery_save_done))
        assertEquals(1, saved.size)
        assertEquals(
            listOf(
                "receipt-2026-11-03-1910-page-1-of-3.jpg",
                "receipt-2026-11-03-1910-page-2-of-3.jpg",
                "receipt-2026-11-03-1910-page-3-of-3.jpg",
            ),
            saved.single().map { it.displayName },
        )
        assertEquals(receipt.pageFiles, saved.single().map { it.file })
        assertEquals(listOf("image/jpeg", "image/jpeg", "image/jpeg"), saved.single().map { it.mimeType })
    }

    @Test
    fun aMissingPage_asksSave2Of3_withBothLines_andSavesPages1And3() {
        val receipt = save(pages = 3)
        assertTrue(receipt.pageFiles[1].delete())
        show(viewModel(receipt.id))

        tapToGallery()
        waitForQuestion()
        composeRule.onNodeWithText("Save 2 of 3 pages to gallery?").assertIsDisplayed()
        composeRule.onNodeWithText("Page 2 is missing.\n$warning").assertIsDisplayed()
        confirmAfterTheGuard()
        waitForText(string(R.string.gallery_save_done))
        assertEquals(
            listOf("receipt-2026-11-03-1910-page-1-of-3.jpg", "receipt-2026-11-03-1910-page-3-of-3.jpg"),
            saved.single().map { it.displayName },
        )
    }

    @Test
    fun theQuestionsSave_checksTheFilesAgain_andAsksAgainWhenTheyChanged() {
        val receipt = save(pages = 2)
        show(viewModel(receipt.id))
        tapToGallery()
        waitForQuestion()
        composeRule.onNodeWithText("Save 2 pages to gallery?").assertIsDisplayed()

        assertTrue(receipt.pageFiles[0].delete())
        confirmAfterTheGuard()
        waitForText("Save 1 of 2 pages to gallery?")
        composeRule.onNodeWithText("Page 1 is missing.\n$warning").assertIsDisplayed()
        assertEquals(0, saved.size)

        confirmAfterTheGuard()
        waitForText(string(R.string.gallery_save_done))
        assertEquals(listOf("receipt-2026-11-03-1910-page-2-of-2.jpg"), saved.single().map { it.displayName })
    }

    @Test
    fun noReadablePage_saysNoImagesToSave_withoutAQuestion() {
        val receipt = save(pages = 2)
        receipt.pageFiles.forEach { assertTrue(it.delete()) }
        show(viewModel(receipt.id))

        tapToGallery()
        waitForText(string(R.string.gallery_save_no_images))
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_QUESTION_DIALOG).assertCountEquals(0)
        assertEquals(0, saved.size)
    }

    @Test
    fun aFailedSave_saysCouldntSaveToGallery() {
        answer = { GallerySaveResult.Failed }
        show(viewModel(save(pages = 1).id))

        tapToGallery()
        waitForQuestion()
        confirmAfterTheGuard()
        waitForText(string(R.string.gallery_save_failed))
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_NO_SPACE_DIALOG).assertCountEquals(0)
    }

    @Test
    fun notEnoughSpace_isADialog_okClosesIt_andItIsSavedState() {
        answer = { GallerySaveResult.NoSpace }
        val handle = SavedStateHandle()
        val receipt = save(pages = 1)
        val viewModel = viewModel(receipt.id, handle = handle)
        show(viewModel)

        tapToGallery()
        waitForQuestion()
        confirmAfterTheGuard()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SAVE_NO_SPACE_DIALOG), timeoutMillis = 10_000)
        composeRule.onNodeWithText("Not enough space").assertIsDisplayed()
        composeRule.onNodeWithText("Free some space on your phone, then try again.").assertIsDisplayed()
        assertTrue(viewModel(receipt.id, handle = handle).isSaveNoSpaceOpen)

        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_NO_SPACE_OK).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_NO_SPACE_DIALOG).assertCountEquals(0)
    }

    @Test
    fun whileSaving_theButtonShowsProgress_andIsDisabled() {
        val done = CompletableDeferred<GallerySaveResult>()
        answer = { done.await() }
        val viewModel = viewModel(save(pages = 1).id)
        show(viewModel)

        tapToGallery()
        waitForQuestion()
        confirmAfterTheGuard()
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            saved.size == 1
        }
        // The spinner turns forever: the clock is paused while it shows.
        composeRule.mainClock.autoAdvance = false
        composeRule.mainClock.advanceTimeBy(100)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY)
            .assertIsNotEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Saving…"))
        composeRule.onAllNodesWithTag(AppButtonTestTags.BUSY, useUnmergedTree = true).assertCountEquals(1)
        // A tap now starts nothing.
        composeRule.runOnUiThread { viewModel.onSaveToGalleryClick() }
        assertNull(viewModel.saveQuestion)

        done.complete(GallerySaveResult.Saved(1))
        composeRule.mainClock.autoAdvance = true
        waitForText(string(R.string.gallery_save_done))
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).assertIsEnabled()
        composeRule.onAllNodesWithTag(AppButtonTestTags.BUSY, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun leavingTheScreenWhileSaving_cancelsIt_withoutAMessage() {
        val cancelled = AtomicBoolean(false)
        val started = CompletableDeferred<Unit>()
        answer = {
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled.set(true)
            }
        }
        val store = ViewModelStore()
        val id = save(pages = 1).id
        val viewModel = ViewModelProvider(store, viewModelFactory { initializer { viewModel(id) } })[ReceiptDetailViewModel::class.java]
        show(viewModel)

        tapToGallery()
        waitForQuestion()
        confirmAfterTheGuard()
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            started.isCompleted
        }

        // Back: the screen leaves and its view model is cleared.
        show(null)
        composeRule.runOnUiThread { store.clear() }
        composeRule.waitUntil(10_000) { cancelled.get() }
        composeRule.waitForIdle()
        assertNull(viewModel.saveMessage)
        assertEquals(false, viewModel.isSaveNoSpaceOpen)
    }

    @Test
    fun aDoubleTap_asksOnce() {
        show(viewModel(save(pages = 2).id))

        tapToGallery()
        tapToGallery()
        waitForQuestion()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_QUESTION_DIALOG).assertCountEquals(1)
    }

    @Test
    fun theQuestion_isSavedState() {
        val receipt = save(pages = 3)
        assertTrue(receipt.pageFiles[2].delete())
        val handle = SavedStateHandle()
        show(viewModel(receipt.id, handle = handle))
        tapToGallery()
        waitForQuestion()

        val restored = viewModel(receipt.id, handle = handle)
        assertEquals(SaveQuestion(leftOut = listOf(3), total = 3), restored.saveQuestion)
        show(restored)
        waitForQuestion()
        composeRule.onNodeWithText("Save 2 of 3 pages to gallery?").assertIsDisplayed()
    }

    @Test
    fun theTrash_andAReceiptWithoutStoredPages_haveNoButton() {
        val trashed = save(pages = 1)
        runBlocking { assertTrue(repository.moveToTrash(trashed.id)) }
        val inTrash = viewModel(trashed.id, mode = DetailMode.TRASHED)
        show(inTrash)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).assertCountEquals(0)
        composeRule.runOnUiThread { inTrash.onSaveToGalleryClick() }
        composeRule.waitForIdle()
        assertNull(inTrash.saveQuestion)

        val empty = runBlocking {
            database.receiptDao().insertReceiptWithPages(
                ReceiptEntity(
                    uuid = "7c9e6679-7425-40de-944b-e07fc1f90ae7",
                    capturedAt = clock.millis(),
                    capturedUtcOffsetMin = 0,
                    addedAt = clock.millis(),
                    source = ReceiptSource.SCAN,
                    updatedAt = clock.millis(),
                ),
                emptyList(),
            )
        }
        show(viewModel(empty))
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).assertCountEquals(0)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).assertIsDisplayed()
        assertEquals(0, saved.size)
    }
}
