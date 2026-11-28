package com.receiptvault.app.ui.detail

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.ReceiptDao
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.ReceiptWithPages
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The receipt screen's logic: loading states (the screen closes only on Room's "no such row"), the note dialog
 * (the draft survives a failed write), and delete.
 *
 * Runs with a plain Application, so the app's own start-up cannot race the delete markers deletes create.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReceiptDetailViewModelTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: ReceiptDatabase
    private lateinit var files: ReceiptFiles
    private lateinit var writeScope: CoroutineScope
    private val loadFailures = AtomicInteger(0)
    private var scanCounter = 0

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
        files = ReceiptFiles(context.filesDir, context.cacheDir)
        writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        writeScope.cancel()
        database.close()
        Dispatchers.resetMain()
    }

    private fun repository(dao: ReceiptDao = database.receiptDao(), failed: () -> Boolean = { false }) =
        ReceiptRepository(
            dao = dao,
            files = files,
            contentResolver = context.contentResolver,
            clock = Clock.fixed(Instant.parse("2026-11-27T10:00:00Z"), ZoneOffset.UTC),
            isDatabaseFailed = failed,
        )

    private fun viewModel(
        id: Long,
        repository: ReceiptRepository = repository(),
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
    ) = ReceiptDetailViewModel(
        receiptId = id,
        repository = repository,
        receiptFiles = files,
        savedStateHandle = savedStateHandle,
        writeScope = writeScope,
        onLoadFailed = { loadFailures.incrementAndGet() },
    )

    private fun saveReceipt(pages: Int = 1): Pair<Long, String> = runBlocking {
        val uris = (0 until pages).map { scannerOutputFile(context, "scan_${scanCounter++}.jpg", jpegBytes()) }
        val uuid = repository().createReceipt(uris, ReceiptSource.SCAN)
        database.findReceiptByUuid(uuid)!!.id to uuid
    }

    private fun ReceiptDetailViewModel.awaitContent(predicate: (DetailContent) -> Boolean): DetailContent =
        runBlocking { withTimeout(10_000) { content.first(predicate) } }

    private fun ReceiptDetailViewModel.awaitLoaded(): ReceiptDetail =
        (awaitContent { it is DetailContent.Loaded } as DetailContent.Loaded).receipt

    private fun awaitTrue(message: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "Timed out waiting: $message" }
            Thread.sleep(10)
        }
    }

    private fun insertRaw(sql: String) = database.openHelper.writableDatabase.execSQL(sql)

    // --- Time lines (step 3a) ---

    @Test
    fun timeLines_scanShowsScanned_importShowsPhotoTakenAndImported_orOnlyImported() {
        val photoTaken = 1_794_000_000_000L
        val imported = 1_795_000_000_000L
        insertRaw(
            "INSERT INTO receipts (id, uuid, captured_at, captured_utc_offset_min, added_at, source) VALUES " +
                "(21, '21212121-2121-4121-8121-212121212121', $imported, 60, $imported, 'scan'), " +
                "(22, '22222222-2222-4222-8222-222222222222', $photoTaken, 540, $imported, 'import'), " +
                "(23, '23232323-2323-4323-8323-232323232323', $imported, 60, $imported, 'import')",
        )

        val scan = viewModel(21).awaitLoaded()
        assertEquals(listOf(TimeLine(TimeLine.Kind.SCANNED, imported)), scan.timeLines)
        assertEquals(ReceiptSource.SCAN, scan.source)

        // captured_at != added_at: the photo's own time was found.
        val withPhotoTime = viewModel(22).awaitLoaded()
        assertEquals(
            listOf(TimeLine(TimeLine.Kind.PHOTO_TAKEN, photoTaken), TimeLine(TimeLine.Kind.IMPORTED, imported)),
            withPhotoTime.timeLines,
        )
        assertEquals(ReceiptSource.IMPORT, withPhotoTime.source)
        assertEquals(photoTaken, withPhotoTime.capturedAtMillis)
        assertEquals(imported, withPhotoTime.addedAtMillis)

        // captured_at == added_at: no photo time was found, so only the import time is shown.
        val withoutPhotoTime = viewModel(23).awaitLoaded()
        assertEquals(listOf(TimeLine(TimeLine.Kind.IMPORTED, imported)), withoutPhotoTime.timeLines)
    }

    @Test
    fun receiptTimeLines_isTheOneRule() {
        assertEquals(listOf(TimeLine(TimeLine.Kind.SCANNED, 5)), receiptTimeLines(ReceiptSource.SCAN, 5, 5))
        // A scan always shows "Scanned", even if the two times ever differed.
        assertEquals(listOf(TimeLine(TimeLine.Kind.SCANNED, 5)), receiptTimeLines(ReceiptSource.SCAN, 5, 9))
        assertEquals(
            listOf(TimeLine(TimeLine.Kind.PHOTO_TAKEN, 5), TimeLine(TimeLine.Kind.IMPORTED, 9)),
            receiptTimeLines(ReceiptSource.IMPORT, 5, 9),
        )
        assertEquals(listOf(TimeLine(TimeLine.Kind.IMPORTED, 9)), receiptTimeLines(ReceiptSource.IMPORT, 9, 9))
    }

    // --- Loading ---

    @Test
    fun pagePathThatThrowsIoException_showsTheCantBeShownPlaceholder_andDoesNotFailTheDatabase() {
        val (id, _) = saveReceipt(pages = 1)
        val throwingFiles = object : ReceiptFiles(context.filesDir, context.cacheDir) {
            override fun pageFile(uuid: String, fileName: String): File = throw IOException("canonicalFile failed")
        }
        val vm = ReceiptDetailViewModel(
            receiptId = id,
            repository = repository(),
            receiptFiles = throwingFiles,
            savedStateHandle = SavedStateHandle(),
            writeScope = writeScope,
            onLoadFailed = { loadFailures.incrementAndGet() },
        )

        val receipt = vm.awaitLoaded()

        assertEquals(1, receipt.pages.size)
        assertNull(receipt.pages.single().file)
        assertEquals(0, loadFailures.get())
    }

    @Test
    fun startsLoading_thenShowsThePagesSortedByPageIndex() {
        val uuid = "3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69"
        val names = listOf(
            "00000000-0000-4000-8000-000000000000.jpg",
            "11111111-1111-4111-8111-111111111111.jpg",
            "22222222-2222-4222-8222-222222222222.jpg",
        )
        names.forEach { files.pageFile(uuid, it).apply { parentFile!!.mkdirs(); writeBytes(jpegBytes()) } }
        insertRaw(
            "INSERT INTO receipts (id, uuid, captured_at, captured_utc_offset_min, added_at, source, note) " +
                "VALUES (5, '$uuid', 1795767000000, 60, 1795767000000, 'scan', 'Lunch')",
        )
        // Inserted out of order.
        listOf(2, 0, 1).forEach { index ->
            insertRaw("INSERT INTO receipt_pages (receipt_id, page_index, file_name) VALUES (5, $index, '${names[index]}')")
        }
        val vm = viewModel(5)
        assertEquals(DetailContent.Loading, vm.content.value)

        val receipt = vm.awaitLoaded()

        assertEquals(5L, receipt.id)
        assertEquals(1795767000000L, receipt.capturedAtMillis)
        assertEquals("Lunch", receipt.note)
        assertEquals(3, receipt.storedPageCount)
        assertEquals(names.map { files.pageFile(uuid, it) }, receipt.pages.map { it.file })
        assertEquals(3, receipt.pages.map { it.key }.toSet().size)
        assertEquals(0, loadFailures.get())
    }

    @Test
    fun receiptWithoutPages_showsOnePlaceholderPage() {
        insertRaw(
            "INSERT INTO receipts (id, uuid, captured_at, captured_utc_offset_min, added_at, source) " +
                "VALUES (9, '3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69', 0, 0, 0, 'scan')",
        )
        val receipt = viewModel(9).awaitLoaded()
        assertEquals(0, receipt.storedPageCount)
        assertEquals(1, receipt.pages.size)
        assertNull(receipt.pages.single().file)
    }

    @Test
    fun missingFileOrInvalidStoredName_showsAPageThatCannotBeShown_andChangesNothing() {
        val uuid = "3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69"
        val present = "00000000-0000-4000-8000-000000000000.jpg"
        files.pageFile(uuid, present).apply { parentFile!!.mkdirs(); writeBytes(jpegBytes()) }
        insertRaw(
            "INSERT INTO receipts (id, uuid, captured_at, captured_utc_offset_min, added_at, source) " +
                "VALUES (3, '$uuid', 0, 0, 0, 'scan')",
        )
        insertRaw("INSERT INTO receipt_pages (receipt_id, page_index, file_name) VALUES (3, 0, '$present')")
        insertRaw(
            "INSERT INTO receipt_pages (receipt_id, page_index, file_name) " +
                "VALUES (3, 1, '11111111-1111-4111-8111-111111111111.jpg')",
        )
        insertRaw("INSERT INTO receipt_pages (receipt_id, page_index, file_name) VALUES (3, 2, '../escape.jpg')")

        val receipt = viewModel(3).awaitLoaded()

        assertEquals(listOf(files.pageFile(uuid, present), null, null), receipt.pages.map { it.file })
        assertEquals(3, receipt.storedPageCount)
        assertTrue(files.pageFile(uuid, present).isFile)
        assertEquals(3, runBlocking { database.receiptDao().observeReceiptWithPages(3).first()!!.pages.size })
    }

    @Test
    fun rowThatDoesNotExist_isNotFound() {
        val vm = viewModel(404)
        assertEquals(DetailContent.NotFound, vm.awaitContent { it != DetailContent.Loading })
        assertEquals(0, loadFailures.get())
    }

    @Test
    fun failingQuery_marksTheDatabaseFailed_andStaysLoading_neverNotFound() {
        val (id, _) = saveReceipt()
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override fun observeReceiptWithPages(id: Long): Flow<ReceiptWithPages?> =
                flow { throw SQLiteException("forced receipt query failure") }
        }
        val vm = viewModel(id, repository(dao))

        val seen = mutableListOf<DetailContent>()
        runBlocking { withTimeoutOrNull(500) { vm.content.collect { seen += it } } }

        assertEquals(1, loadFailures.get())
        assertEquals(listOf<DetailContent>(DetailContent.Loading), seen.distinct())
        assertEquals(DetailContent.Loading, vm.content.value)
    }

    // --- Notes ---

    @Test
    fun noteDialog_opensWithTheCurrentNote_keepsTheDraftInSavedState_andCancelDiscardsIt() {
        val (id, uuid) = saveReceipt()
        runBlocking { repository().updateNote(id, "Old note") }
        val handle = SavedStateHandle()
        val vm = viewModel(id, savedStateHandle = handle)
        vm.awaitContent { (it as? DetailContent.Loaded)?.receipt?.note == "Old note" }

        vm.onEditNoteClick()
        assertTrue(vm.isNoteDialogOpen)
        assertEquals("Old note", vm.noteDraft)

        vm.onNoteDraftChange("Old note, edited")
        assertEquals("Old note, edited", vm.noteDraft)
        assertEquals(true, handle.get<Boolean>(ReceiptDetailViewModel.KEY_NOTE_DIALOG_OPEN))
        assertEquals("Old note, edited", handle.get<String>(ReceiptDetailViewModel.KEY_NOTE_DRAFT))

        vm.onNoteCancel()
        assertFalse(vm.isNoteDialogOpen)
        assertEquals("", vm.noteDraft)
        assertEquals(false, handle.get<Boolean>(ReceiptDetailViewModel.KEY_NOTE_DIALOG_OPEN))
        assertEquals("Old note", database.findReceiptByUuid(uuid)!!.note)
    }

    @Test
    fun noteSave_success_storesTheTrimmedNote_andClosesTheDialog() {
        val (id, uuid) = saveReceipt()
        val vm = viewModel(id)
        vm.awaitLoaded()

        vm.onEditNoteClick()
        assertEquals("", vm.noteDraft)
        vm.onNoteDraftChange("  Lunch\nwith the team  ")
        vm.onNoteSave()

        awaitTrue("the dialog closes") { !vm.isNoteDialogOpen }
        assertFalse(vm.isNoteSaving)
        assertFalse(vm.noteSaveFailed)
        assertEquals("", vm.noteDraft)
        assertEquals("Lunch\nwith the team", database.findReceiptByUuid(uuid)!!.note)
        vm.awaitContent { (it as? DetailContent.Loaded)?.receipt?.note == "Lunch\nwith the team" }

        // Clearing all text and saving removes the note.
        vm.onEditNoteClick()
        vm.onNoteDraftChange("   ")
        vm.onNoteSave()
        awaitTrue("the dialog closes") { !vm.isNoteDialogOpen }
        assertNull(database.findReceiptByUuid(uuid)!!.note)
    }

    @Test
    fun noteSave_failure_keepsTheDialogOpenWithTheDraftAndAnError() {
        val (id, uuid) = saveReceipt()
        val failWrites = AtomicBoolean(true)
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun updateNote(id: Long, note: String?, updatedAt: Long): Int =
                if (failWrites.get()) {
                    throw SQLiteException("forced note write failure")
                } else {
                    real.updateNote(id, note, updatedAt)
                }
        }
        val vm = viewModel(id, repository(dao))
        vm.awaitLoaded()
        vm.onEditNoteClick()
        vm.onNoteDraftChange("Typed with care")

        vm.onNoteSave()

        awaitTrue("the write finishes") { !vm.isNoteSaving }
        assertTrue(vm.isNoteDialogOpen)
        assertTrue(vm.noteSaveFailed)
        assertEquals("Typed with care", vm.noteDraft)
        assertNull(database.findReceiptByUuid(uuid)!!.note)

        // Typing clears the error; Save again retries.
        vm.onNoteDraftChange("Typed with care!")
        assertFalse(vm.noteSaveFailed)
        failWrites.set(false)
        vm.onNoteSave()
        awaitTrue("the dialog closes") { !vm.isNoteDialogOpen }
        assertEquals("Typed with care!", database.findReceiptByUuid(uuid)!!.note)
    }

    @Test
    fun noteSave_refusedWhileTheDatabaseIsFailed_keepsTheDraft() {
        val (id, _) = saveReceipt()
        val failed = AtomicBoolean(false)
        val vm = viewModel(id, repository(failed = failed::get))
        vm.awaitLoaded()
        vm.onEditNoteClick()
        vm.onNoteDraftChange("Draft")
        failed.set(true)

        vm.onNoteSave()

        awaitTrue("the write finishes") { !vm.isNoteSaving }
        assertTrue(vm.isNoteDialogOpen)
        assertTrue(vm.noteSaveFailed)
        assertEquals("Draft", vm.noteDraft)
    }

    @Test
    fun noteSave_whileSaving_ignoresCancelTypingAndASecondSave() {
        val (id, uuid) = saveReceipt()
        val gate = CountDownLatch(1)
        val writes = AtomicInteger(0)
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun updateNote(id: Long, note: String?, updatedAt: Long): Int {
                writes.incrementAndGet()
                gate.await(10, TimeUnit.SECONDS)
                return real.updateNote(id, note, updatedAt)
            }
        }
        val vm = viewModel(id, repository(dao))
        vm.awaitLoaded()
        vm.onEditNoteClick()
        vm.onNoteDraftChange("First")
        vm.onNoteSave()
        assertTrue(vm.isNoteSaving)

        vm.onNoteCancel()
        vm.onNoteDraftChange("Changed while saving")
        vm.onNoteSave()
        assertTrue(vm.isNoteDialogOpen)
        assertEquals("First", vm.noteDraft)

        gate.countDown()
        awaitTrue("the dialog closes") { !vm.isNoteDialogOpen }
        assertEquals(1, writes.get())
        assertEquals("First", database.findReceiptByUuid(uuid)!!.note)
    }

    @Test
    fun noteSave_afterTheReceiptWasDeleted_closesTheDialog_andTheScreenCloses() {
        val (id, _) = saveReceipt()
        val vm = viewModel(id)
        vm.awaitLoaded()
        vm.onEditNoteClick()
        vm.onNoteDraftChange("Too late")
        runBlocking { repository().deleteReceipt(id) }

        vm.onNoteSave()

        awaitTrue("the dialog closes") { !vm.isNoteDialogOpen }
        assertFalse(vm.noteSaveFailed)
        assertEquals(DetailContent.NotFound, vm.awaitContent { it == DetailContent.NotFound })
    }

    @Test
    fun dialogsAndDraftAreRestoredFromSavedState() {
        val (id, _) = saveReceipt()
        val handle = SavedStateHandle(
            mapOf(
                ReceiptDetailViewModel.KEY_NOTE_DIALOG_OPEN to true,
                ReceiptDetailViewModel.KEY_NOTE_DRAFT to "Typed before process death",
                ReceiptDetailViewModel.KEY_DELETE_DIALOG_OPEN to true,
            ),
        )
        val vm = viewModel(id, savedStateHandle = handle)

        assertTrue(vm.isNoteDialogOpen)
        assertEquals("Typed before process death", vm.noteDraft)
        assertTrue(vm.isDeleteDialogOpen)
        assertFalse(vm.isNoteSaving)
        assertFalse(vm.noteSaveFailed)
    }

    // --- Delete ---

    @Test
    fun delete_asksFirst_thenDeletesTheReceiptAndItsFiles_andTheScreenCloses() {
        val (id, uuid) = saveReceipt(pages = 2)
        val dir = files.receiptDir(uuid)
        val handle = SavedStateHandle()
        val vm = viewModel(id, savedStateHandle = handle)
        vm.awaitLoaded()

        vm.onDeleteClick()
        assertTrue(vm.isDeleteDialogOpen)
        assertEquals(true, handle.get<Boolean>(ReceiptDetailViewModel.KEY_DELETE_DIALOG_OPEN))
        vm.onDeleteDismiss()
        assertFalse(vm.isDeleteDialogOpen)
        assertEquals(false, handle.get<Boolean>(ReceiptDetailViewModel.KEY_DELETE_DIALOG_OPEN))
        assertTrue(dir.isDirectory)

        vm.onDeleteClick()
        vm.onDeleteConfirm()
        assertFalse(vm.isDeleteDialogOpen)

        assertEquals(DetailContent.NotFound, vm.awaitContent { it == DetailContent.NotFound })
        assertNull(database.findReceiptByUuid(uuid))
        assertFalse(dir.exists())
        assertFalse(vm.deleteFailed)
        // The button stays disabled while the screen closes.
        assertTrue(vm.isDeleting)
    }

    @Test
    fun delete_failure_showsAMessage_andKeepsTheReceipt() {
        val (id, uuid) = saveReceipt(pages = 2)
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun deleteIfTrashedAt(id: Long, deletedAt: Long): Int =
                throw SQLiteException("forced delete failure")
        }
        val vm = viewModel(id, repository(dao))
        vm.awaitLoaded()

        vm.onDeleteClick()
        vm.onDeleteConfirm()

        awaitTrue("the delete fails") { vm.deleteFailed }
        assertFalse(vm.isDeleting)
        assertTrue(vm.content.value is DetailContent.Loaded)
        assertTrue(database.findReceiptByUuid(uuid) != null)
        assertTrue(files.receiptDir(uuid).isDirectory)

        vm.onDeleteFailedShown()
        assertFalse(vm.deleteFailed)
    }
}
