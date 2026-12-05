package com.receiptvault.app.ui.detail

import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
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
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
 * sections 10.1 and 10.6; docs/plans/step-4f-simplify.md, B6 and B8); the gallery itself is a stand-in here
 * (GallerySaverTest covers the MediaStore sequence): the question every time, counting the pages that can be read, and
 * Cancel, "No images to save.", the result messages, "Not enough space" with how much to free (saved state), the
 * blocking "Saving…" dialog that ignores Back and the other actions while saving, a cleared view model cancels the save,
 * a save whose screen moved on while its files were checked does not start, no button in the trash or without stored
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

    /** The stand-in for GallerySaver.save. */
    private val saveToGallery: suspend (List<GalleryPage>) -> GallerySaveResult = { pages ->
        saved += pages
        answer(pages)
    }

    /** Whether Back reached past the receipt screen (a callback registered before the screen's own). */
    private var backReachedTheActivity = false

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

    private fun viewModel(
        id: Long,
        mode: DetailMode = DetailMode.ACTIVE,
        handle: SavedStateHandle = SavedStateHandle(),
        checkSharePages: (List<File?>) -> List<SharePageCheck> = { ShareRequest.checkPages(it) },
    ) = ReceiptDetailViewModel(
        receiptId = id,
        mode = mode,
        repository = repository,
        receiptFiles = files,
        clock = clock,
        savedStateHandle = handle,
        writeScope = scope,
        onLoadFailed = {},
        saveToGallery = saveToGallery,
        checkSharePages = checkSharePages,
    )

    private var shown: ReceiptDetailViewModel? by mutableStateOf(null)

    /** Content is set once per test; later calls swap the view model (null shows nothing: the screen was left). */
    private fun show(viewModel: ReceiptDetailViewModel?) {
        val first = shown == null && !contentSet
        composeRule.runOnUiThread { shown = viewModel }
        if (first) {
            contentSet = true
            composeRule.runOnUiThread {
                composeRule.activity.onBackPressedDispatcher.addCallback { backReachedTheActivity = true }
            }
            composeRule.setContent {
                ReceiptVaultTheme {
                    shown?.let { current ->
                        key(current) { ReceiptDetailRoute(viewModel = current, onClose = {}) }
                    }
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

    /** The message after a save; the debug app (which unit tests run) names its own album. */
    private val savedMessage = "Saved to the Receipt Vault Debug folder."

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

    /** The question's text nodes inside its dialog. */
    private fun questionTexts(): List<String> = dialogTexts(ReceiptDetailTestTags.SAVE_QUESTION_DIALOG)

    /** The text nodes inside the dialog tagged [tag]. */
    private fun dialogTexts(tag: String): List<String> = composeRule.onAllNodes(
        androidx.compose.ui.test.hasAnyAncestor(hasTestTag(tag)),
        useUnmergedTree = true,
    ).fetchSemanticsNodes().flatMap { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    }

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
        // The title is the whole question.
        assertEquals(setOf("Save 3 pages to gallery?", "Cancel", "Save"), questionTexts().toSet())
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
        waitForText(savedMessage)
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

    /** A missing page is left out without a word (B8): the question counts the pages that can be read. */
    @Test
    fun aMissingPage_isLeftOut_theQuestionCountsTheOthers_andSavesPages1And3() {
        val receipt = save(pages = 3)
        assertTrue(receipt.pageFiles[1].delete())
        show(viewModel(receipt.id))

        tapToGallery()
        waitForQuestion()
        composeRule.onNodeWithText("Save 2 pages to gallery?").assertIsDisplayed()
        assertEquals(setOf("Save 2 pages to gallery?", "Cancel", "Save"), questionTexts().toSet())
        confirmAfterTheGuard()
        waitForText(savedMessage)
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
        waitForText("Save 1 page to gallery?")
        assertEquals(0, saved.size)

        confirmAfterTheGuard()
        waitForText(savedMessage)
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
    fun notEnoughSpace_isADialog_sayingHowMuchToFree_andOkClosesIt() {
        answer = { GallerySaveResult.NoSpace(12_000_000) }
        show(viewModel(save(pages = 1).id))

        tapToGallery()
        waitForQuestion()
        confirmAfterTheGuard()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SAVE_NO_SPACE_DIALOG), timeoutMillis = 10_000)
        composeRule.onNodeWithText("Not enough space").assertIsDisplayed()
        composeRule.onNodeWithText("Free 12 MB, then try again.").assertIsDisplayed()

        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_NO_SPACE_OK).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVE_NO_SPACE_DIALOG).assertCountEquals(0)
        assertEquals(1, saved.size)
    }

    @Test
    fun notEnoughSpace_isSavedState() {
        answer = { GallerySaveResult.NoSpace(12_000_000) }
        val id = save(pages = 1).id
        val handle = SavedStateHandle()
        show(viewModel(id, handle = handle))

        tapToGallery()
        waitForQuestion()
        confirmAfterTheGuard()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SAVE_NO_SPACE_DIALOG), timeoutMillis = 10_000)

        // A new view model on the same saved state (as after process death) shows it again, with the amount.
        val restored = viewModel(id, handle = handle)
        assertEquals(SaveNoSpace(12_000_000), restored.saveNoSpace)
        show(restored)
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SAVE_NO_SPACE_DIALOG), timeoutMillis = 10_000)
        composeRule.onNodeWithText("Free 12 MB, then try again.").assertIsDisplayed()
        // Tapping To gallery again is ignored while it shows (the dialog covers the screen).
        composeRule.runOnUiThread { restored.onSaveToGalleryClick() }
        composeRule.waitForIdle()
        assertNull(restored.saveQuestion)
    }

    @Test
    fun notEnoughSpace_withAnUnknownAmount_saysFreeSomeSpace() {
        answer = { GallerySaveResult.NoSpace(null) }
        show(viewModel(save(pages = 1).id))

        tapToGallery()
        waitForQuestion()
        confirmAfterTheGuard()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.SAVE_NO_SPACE_DIALOG), timeoutMillis = 10_000)
        // The amount is unknown: the title alone.
        composeRule.onNodeWithText("Not enough space").assertIsDisplayed()
        composeRule.onAllNodesWithText("Free", substring = true).assertCountEquals(0)
    }

    /** While the copies are written (B6), "Saving…" covers the screen, Back does nothing and no other action starts. */
    @Test
    fun whileSaving_aBlockingDialogShows_backIsIgnored_andTheResultShowsOnTheReceiptScreen() {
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
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVING_DIALOG).assertIsDisplayed()
        composeRule.onNodeWithText("Saving to gallery…").assertIsDisplayed()
        assertEquals(setOf("Saving to gallery…"), dialogTexts(ReceiptDetailTestTags.SAVING_DIALOG).toSet())
        assertTrue(viewModel.isSavingToGallery)

        // Back does nothing.
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.mainClock.advanceTimeBy(100)
        assertEquals(false, backReachedTheActivity)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVING_DIALOG).assertIsDisplayed()

        // The screen's actions start nothing meanwhile.
        composeRule.runOnUiThread {
            viewModel.onSaveToGalleryClick()
            viewModel.onMoveToTrashClick()
            viewModel.onShareClick()
            viewModel.onEditNoteClick()
        }
        assertNull(viewModel.saveQuestion)
        assertEquals(false, viewModel.isMoveToTrashDialogOpen)
        assertEquals(false, viewModel.isNoteDialogOpen)
        assertNull(viewModel.pendingShare)
        assertEquals(false, viewModel.isShareCheckRunning)

        done.complete(GallerySaveResult.Saved(1))
        composeRule.mainClock.autoAdvance = true
        waitForText(savedMessage)
        assertEquals(savedMessage, composeRule.activity.getString(R.string.gallery_save_done, string(R.string.gallery_album)))
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVING_DIALOG).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).assertIsEnabled()
        assertEquals(1, saved.size)

        // Back works again.
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertTrue(backReachedTheActivity)
    }

    /** A save that throws is a failed save, and the screen works again. */
    @Test
    fun aSaveThatThrows_saysCouldntSaveToGallery_andTheDialogCloses() {
        answer = { throw IllegalStateException("MediaStore failed") }
        show(viewModel(save(pages = 1).id))

        tapToGallery()
        waitForQuestion()
        confirmAfterTheGuard()
        waitForText(string(R.string.gallery_save_failed))
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SAVING_DIALOG).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SAVE_TO_GALLERY).assertIsEnabled()
    }

    /**
     * The screen cannot be left while saving, but if its view model is cleared anyway (the activity finishes), the
     * save is cancelled with it (GallerySaver then removes its unpublished copies; GallerySaverTest).
     */
    @Test
    fun clearingTheViewModelWhileSaving_cancelsTheSave() {
        val done = CompletableDeferred<GallerySaveResult>()
        val cancelled = AtomicBoolean(false)
        answer = {
            try {
                done.await()
            } catch (e: CancellationException) {
                cancelled.set(true)
                throw e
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
            saved.size == 1
        }

        show(null)
        composeRule.runOnUiThread { store.clear() }
        composeRule.waitUntil(10_000) { cancelled.get() }
        assertEquals(false, viewModel.isSaveRunning)
        assertEquals(false, viewModel.isSavingToGallery)
    }

    /** The question's Save checks the files; if the receipt left the screen meanwhile (moved to the trash), nothing starts. */
    @Test
    fun aConfirmedSave_doesNotStart_whenTheScreenMovedOnWhileItsFilesWereChecked() {
        val receipt = save(pages = 1)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        var checks = 0
        val viewModel = viewModel(receipt.id, checkSharePages = { files ->
            if (++checks == 2) {
                entered.countDown()
                assertTrue(release.await(10, TimeUnit.SECONDS))
            }
            ShareRequest.checkPages(files)
        })
        show(viewModel)
        tapToGallery()
        waitForQuestion()
        confirmAfterTheGuard()
        assertTrue(entered.await(10, TimeUnit.SECONDS))

        runBlocking { assertTrue(repository.moveToTrash(receipt.id)) }
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            viewModel.content.value is DetailContent.Closed
        }
        release.countDown()
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            !viewModel.isSaveRunning
        }

        assertEquals(0, saved.size)
        assertEquals(false, viewModel.isSavingToGallery)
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
        assertEquals(SaveQuestion(count = 2), restored.saveQuestion)
        show(restored)
        waitForQuestion()
        composeRule.onNodeWithText("Save 2 pages to gallery?").assertIsDisplayed()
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
