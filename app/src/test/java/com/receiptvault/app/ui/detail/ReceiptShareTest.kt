package com.receiptvault.app.ui.detail

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.R
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptEntity
import com.receiptvault.app.data.GallerySaveJobs
import com.receiptvault.app.data.GallerySaveResult
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.testutil.clearFileProviderRootCache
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
import org.robolectric.Shadows.shadowOf

/**
 * Share on the receipt screen with the real view model, files and database (docs/plans/step-4c-share-receipt.md,
 * sections 1, 3 and 7): one share sheet per tap (also after a double tap), "Share 2 of 3 pages?" when a page cannot
 * be read, "No images to share.", "Can't share", "Couldn't open the share sheet.", the question's check again, no
 * Share in the trash, and that a share writes no file.
 */
@RunWith(AndroidJUnit4::class)
class ReceiptShareTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val context get() = composeRule.activity.applicationContext
    private val zone = ZoneId.of("America/Los_Angeles")

    /** Tue, Nov 3, 2026, 7:10 PM in Los Angeles: every receipt here is saved at this time. */
    private val clock = Clock.fixed(Instant.parse("2026-11-04T03:10:00Z"), zone)
    private lateinit var database: ReceiptDatabase
    private lateinit var files: ReceiptFiles
    private lateinit var repository: ReceiptRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** What the screen asked to start; replaced per test to fail. */
    private val started = mutableListOf<Intent>()
    private var startActivity: (Intent) -> Unit = { started += it }

    @Before
    fun setUp() {
        clearFileProviderRootCache()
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
        val uris = (0 until pages).map { scannerOutputFile(context, "share_$it.jpg", jpegBytes(color = 0xFF000000.toInt() + it)) }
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
        galleryJobs = GallerySaveJobs(scope) { GallerySaveResult.Failed },
        checkSharePages = checkSharePages,
    )

    /** A page check that waits until [release] is counted down, so the screen can change while it runs. */
    private fun heldCheck(release: CountDownLatch, entered: CountDownLatch): (List<File?>) -> List<SharePageCheck> = {
        entered.countDown()
        assertTrue(release.await(10, TimeUnit.SECONDS))
        ShareRequest.checkPages(it)
    }

    /** The view model the screen shows; content is set once per test, later calls of [show] swap the view model. */
    private var shown: ReceiptDetailViewModel? by mutableStateOf(null)

    private fun show(viewModel: ReceiptDetailViewModel, useTheActivity: Boolean = false) {
        val first = shown == null
        composeRule.runOnUiThread { shown = viewModel }
        if (first) {
            composeRule.setContent {
                ReceiptVaultTheme {
                    shown?.let { current ->
                        key(current) {
                            ReceiptDetailRoute(
                                viewModel = current,
                                onClose = {},
                                startActivity = if (useTheActivity) null else { intent -> startActivity(intent) },
                            )
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.waitUntilExactlyOneExists(hasTestTag(ReceiptDetailTestTags.INFO_STRIP), timeoutMillis = 10_000)
    }

    private fun string(id: Int) = composeRule.activity.getString(id)

    private fun tapShare() {
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE).performClick()
    }

    private fun innerIntent(chooser: Intent): Intent {
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        return chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
    }

    private fun streamNames(send: Intent): List<String> {
        val uris = if (send.action == Intent.ACTION_SEND) {
            listOf(send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)!!)
        } else {
            send.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)!!
        }
        return uris.map { it.getQueryParameter("displayName")!! }
    }

    /** Waits (letting the main thread run the check's result) until [count] share sheets were started. */
    private fun waitForStarted(count: Int) = composeRule.waitUntil(10_000) {
        composeRule.waitForIdle()
        started.size >= count
    }

    private fun waitForDialog(tag: String) = composeRule.waitUntilExactlyOneExists(hasTestTag(tag), timeoutMillis = 10_000)

    @Test
    fun share_startsOneShareSheet_evenAfterADoubleTap_withEveryPageInOrder() {
        val saved = save(pages = 3)
        show(viewModel(saved.id), useTheActivity = true)
        val shadow = shadowOf(composeRule.activity)

        tapShare()
        tapShare()
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            shadow.peekNextStartedActivity() != null
        }
        composeRule.waitForIdle()
        tapShare()
        composeRule.waitForIdle()

        val send = innerIntent(shadow.nextStartedActivity)
        assertNull("One share sheet only", shadow.nextStartedActivity)
        assertEquals(Intent.ACTION_SEND_MULTIPLE, send.action)
        assertEquals("image/jpeg", send.type)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, send.flags)
        assertEquals(
            listOf(
                "receipt-2026-11-03-1910-page-1-of-3.jpg",
                "receipt-2026-11-03-1910-page-2-of-3.jpg",
                "receipt-2026-11-03-1910-page-3-of-3.jpg",
            ),
            streamNames(send),
        )
        assertEquals(
            saved.pageFiles.map { it.name },
            send.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)!!.map { it.lastPathSegment },
        )
    }

    @Test
    fun afterTheActivityResumes_shareWorksAgain() {
        val saved = save(pages = 1)
        val viewModel = viewModel(saved.id)
        show(viewModel)

        tapShare()
        waitForStarted(1)
        tapShare()
        composeRule.waitForIdle()
        assertEquals(1, started.size)

        // Back from the share sheet.
        composeRule.runOnUiThread { viewModel.onResumed() }
        tapShare()
        waitForStarted(2)
        assertEquals(listOf("receipt-2026-11-03-1910.jpg"), streamNames(innerIntent(started[1])))
        assertEquals(Intent.ACTION_SEND, innerIntent(started[1]).action)
    }

    @Test
    fun aMissingPage_asksShare2Of3_cancelStartsNothing_shareSendsPages1And3() {
        val saved = save(pages = 3)
        assertTrue(saved.pageFiles[1].delete())
        show(viewModel(saved.id))

        tapShare()
        waitForDialog(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG)
        composeRule.onNodeWithText("Share 2 of 3 pages?").assertIsDisplayed()
        composeRule.onNodeWithText("Page 2 is missing.").assertIsDisplayed()
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_CANCEL).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG).assertCountEquals(0)
        assertEquals(0, started.size)

        // Cancel lets Share be tapped again; Share in the question sends the readable pages with their own numbers.
        composeRule.mainClock.advanceTimeBy(1_000)
        tapShare()
        waitForDialog(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG)
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_CONFIRM).performClick()
        waitForStarted(1)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG).assertCountEquals(0)
        val send = innerIntent(started.single())
        assertEquals(
            listOf("receipt-2026-11-03-1910-page-1-of-3.jpg", "receipt-2026-11-03-1910-page-3-of-3.jpg"),
            streamNames(send),
        )
    }

    @Test
    fun theQuestionsShare_checksTheFilesAgain_andAsksAgainWhenTheyChanged() {
        val saved = save(pages = 3)
        assertTrue(saved.pageFiles[1].delete())
        show(viewModel(saved.id))
        tapShare()
        waitForDialog(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG)
        composeRule.onNodeWithText("Share 2 of 3 pages?").assertIsDisplayed()

        // Meanwhile page 3 became unreadable too (empty).
        saved.pageFiles[2].writeBytes(ByteArray(0))
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_CONFIRM).performClick()
        composeRule.waitUntilExactlyOneExists(hasText("Share 1 of 3 pages?"), timeoutMillis = 10_000)
        composeRule.onNodeWithText("Pages 2 and 3 are missing.").assertIsDisplayed()
        assertEquals(0, started.size)

        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_CONFIRM).performClick()
        waitForStarted(1)
        val send = innerIntent(started.single())
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals(listOf("receipt-2026-11-03-1910-page-1-of-3.jpg"), streamNames(send))
    }

    @Test
    fun theQuestionsShare_sharesEveryPage_whenThePageCameBack() {
        val saved = save(pages = 2)
        val bytes = saved.pageFiles[1].readBytes()
        assertTrue(saved.pageFiles[1].delete())
        show(viewModel(saved.id))
        tapShare()
        waitForDialog(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG)
        composeRule.onNodeWithText("Share 1 of 2 pages?").assertIsDisplayed()

        saved.pageFiles[1].writeBytes(bytes)
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_CONFIRM).performClick()
        waitForStarted(1)
        assertEquals(
            listOf("receipt-2026-11-03-1910-page-1-of-2.jpg", "receipt-2026-11-03-1910-page-2-of-2.jpg"),
            streamNames(innerIntent(started.single())),
        )
    }

    @Test
    fun noReadablePage_saysNoImagesToShare_andStartsNothing() {
        val saved = save(pages = 2)
        saved.pageFiles.forEach { assertTrue(it.delete()) }
        show(viewModel(saved.id))

        tapShare()
        composeRule.waitUntilExactlyOneExists(hasText(string(R.string.share_no_images)), timeoutMillis = 10_000)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG).assertCountEquals(0)
        assertEquals(0, started.size)
    }

    // --- A check that finishes after the screen moved on opens nothing ---

    @Test
    fun aCheckThatFinishesAfterTheNoteEditorOpened_opensNothing_andShareWorksAgainLater() {
        val saved = save(pages = 2)
        val release = CountDownLatch(1)
        val entered = CountDownLatch(1)
        val viewModel = viewModel(saved.id, checkSharePages = heldCheck(release, entered))
        show(viewModel)

        tapShare()
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        composeRule.runOnUiThread { viewModel.onEditNoteClick() }
        release.countDown()
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            !viewModel.isShareCheckRunning
        }

        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_DIALOG).assertIsDisplayed()
        assertEquals(0, started.size)
        assertNull(viewModel.pendingShare)
        assertNull(viewModel.sharePartialQuestion)
        assertNull(viewModel.shareMessage)

        // The editor closes; Share works again (the "share starting" flag was reset).
        composeRule.runOnUiThread { viewModel.onNoteCancel() }
        composeRule.mainClock.advanceTimeBy(1_000)
        tapShare()
        waitForStarted(1)
    }

    @Test
    fun aCheckThatFinishesAfterAMoveToTrashStarted_opensNothing() {
        val saved = save(pages = 1)
        val release = CountDownLatch(1)
        val entered = CountDownLatch(1)
        val viewModel = viewModel(saved.id, checkSharePages = heldCheck(release, entered))
        show(viewModel)

        tapShare()
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        composeRule.runOnUiThread {
            viewModel.onMoveToTrashClick()
            viewModel.onMoveToTrashConfirm()
        }
        release.countDown()
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            !viewModel.isShareCheckRunning
        }
        composeRule.waitForIdle()

        assertEquals(0, started.size)
        assertNull(viewModel.pendingShare)
        assertNull(viewModel.sharePartialQuestion)
        assertNull(viewModel.shareMessage)
    }

    /** The files were checked, but before the share sheet starts the note editor opened: the share is dropped. */
    @Test
    fun aCheckedShare_isDropped_whenTheScreenMovedOnBeforeTheShareSheetStarts() {
        val saved = save(pages = 1)
        val viewModel = viewModel(saved.id)
        show(viewModel)

        // No frames meanwhile, so the screen cannot start the share sheet before the editor opens.
        composeRule.mainClock.autoAdvance = false
        tapShare()
        composeRule.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            viewModel.pendingShare != null
        }
        viewModel.onEditNoteClick()
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()

        assertEquals(0, started.size)
        assertNull(viewModel.pendingShare)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.NOTE_DIALOG).assertIsDisplayed()
    }

    @Test
    fun aReceiptWithoutStoredPages_hasNoShare() {
        val id = runBlocking {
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
        val viewModel = viewModel(id)
        show(viewModel)

        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE).assertCountEquals(0)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.EDIT_NOTE).assertIsDisplayed()
        // Asked anyway (not from the screen), it says there is nothing to share.
        composeRule.runOnUiThread { viewModel.onShareClick() }
        composeRule.waitUntil(10_000) {
            composeRule.waitForIdle()
            viewModel.shareMessage == ShareMessage.NO_IMAGES
        }
        assertEquals(0, started.size)
    }

    @Test
    fun noAppCanShareImages_showsCantShare_okCloses_andShareWorksAgain() {
        val saved = save(pages = 1)
        var attempts = 0
        startActivity = {
            attempts++
            throw ActivityNotFoundException("No activity")
        }
        show(viewModel(saved.id))

        tapShare()
        waitForDialog(ReceiptDetailTestTags.SHARE_UNAVAILABLE_DIALOG)
        composeRule.onNodeWithText(string(R.string.share_unavailable_title)).assertIsDisplayed()
        composeRule.onNodeWithText(string(R.string.share_unavailable_message)).assertIsDisplayed()
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_UNAVAILABLE_OK).performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE_UNAVAILABLE_DIALOG).assertCountEquals(0)
        assertEquals(1, attempts)

        composeRule.mainClock.advanceTimeBy(1_000)
        tapShare()
        waitForDialog(ReceiptDetailTestTags.SHARE_UNAVAILABLE_DIALOG)
        assertEquals(2, attempts)
    }

    @Test
    fun anotherStartFailure_saysCouldntOpenTheShareSheet_andShareWorksAgain() {
        val saved = save(pages = 2)
        startActivity = { throw IllegalStateException("Transaction too large") }
        show(viewModel(saved.id))

        tapShare()
        composeRule.waitUntilExactlyOneExists(hasText(string(R.string.share_failed)), timeoutMillis = 10_000)
        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE_UNAVAILABLE_DIALOG).assertCountEquals(0)

        startActivity = { started += it }
        tapShare()
        waitForStarted(1)
        assertEquals(2, streamNames(innerIntent(started.single())).size)
    }

    @Test
    fun theTrash_hasNoShare() {
        val saved = save(pages = 1)
        runBlocking { assertTrue(repository.moveToTrash(saved.id)) }
        val viewModel = viewModel(saved.id, mode = DetailMode.TRASHED)
        show(viewModel)

        composeRule.onAllNodesWithTag(ReceiptDetailTestTags.SHARE).assertCountEquals(0)
        composeRule.runOnUiThread { viewModel.onShareClick() }
        composeRule.waitForIdle()
        assertEquals(0, started.size)
        assertNull(viewModel.pendingShare)
        assertNull(viewModel.sharePartialQuestion)
    }

    @Test
    fun theQuestion_andCantShare_areSavedState() {
        val saved = save(pages = 3)
        assertTrue(saved.pageFiles[0].delete())
        val handle = SavedStateHandle()
        val first = viewModel(saved.id, handle = handle)
        show(first)
        tapShare()
        waitForDialog(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG)

        // A new view model on the same saved state (as after process death) asks the same question.
        val restored = viewModel(saved.id, handle = handle)
        assertEquals(SharePartialQuestion(leftOut = listOf(1), total = 3), restored.sharePartialQuestion)
        show(restored)
        waitForDialog(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG)
        composeRule.onNodeWithText("Share 2 of 3 pages?").assertIsDisplayed()
        composeRule.onNodeWithText("Page 1 is missing.").assertIsDisplayed()

        // Its Share checks again and sends pages 2 and 3.
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_CONFIRM).performClick()
        waitForStarted(1)
        assertEquals(
            listOf("receipt-2026-11-03-1910-page-2-of-3.jpg", "receipt-2026-11-03-1910-page-3-of-3.jpg"),
            streamNames(innerIntent(started.single())),
        )

        // "Can't share" too.
        val unavailable = SavedStateHandle()
        startActivity = { throw ActivityNotFoundException() }
        val other = save(pages = 1)
        composeRule.mainClock.advanceTimeBy(1_000)
        show(viewModel(other.id, handle = unavailable))
        tapShare()
        waitForDialog(ReceiptDetailTestTags.SHARE_UNAVAILABLE_DIALOG)
        assertTrue(viewModel(other.id, handle = unavailable).isShareUnavailableOpen)
    }

    /** Hard constraint 2: sharing writes nothing, anywhere in the app's storage. */
    @Test
    fun aShareWritesNoFile() {
        val saved = save(pages = 3)
        assertTrue(saved.pageFiles[1].delete())
        show(viewModel(saved.id))
        composeRule.waitForIdle()
        val before = snapshot()

        tapShare()
        waitForDialog(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG)
        composeRule.mainClock.advanceTimeBy(1_000)
        composeRule.onNodeWithTag(ReceiptDetailTestTags.SHARE_PARTIAL_CONFIRM).performClick()
        waitForStarted(1)
        composeRule.waitForIdle()

        assertEquals(before, snapshot())
    }

    /** Every file and directory under filesDir and cacheDir: name, size and modification time. */
    private fun snapshot(): Map<String, Pair<Long, Long>> = listOf(context.filesDir, context.cacheDir).flatMap { root ->
        root.walkTopDown().map { "${root.name}/${it.relativeTo(root).path}" to ((if (it.isFile) it.length() else -1L) to it.lastModified()) }
    }.toMap()
}
