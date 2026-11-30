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
import com.receiptvault.app.data.GallerySaveJobs
import com.receiptvault.app.data.GallerySaveResult
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.ReceiptWithPages
import com.receiptvault.app.data.TrashedRef
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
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
 * The receipt screen's logic in both modes: what Room's answer means (the screen closes only on what Room reports),
 * the note dialog (the draft survives a failed write), moving to the trash, restoring and deleting permanently
 * (docs/plans/step-3c-trash.md, section 6.3).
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

    private val clock = MutableClock(Instant.parse("2026-11-27T10:00:00Z"))

    private fun repository(dao: ReceiptDao = database.receiptDao(), failed: () -> Boolean = { false }) =
        ReceiptRepository(
            dao = dao,
            files = files,
            contentResolver = context.contentResolver,
            clock = clock,
            isDatabaseFailed = failed,
        )

    private fun viewModel(
        id: Long,
        repository: ReceiptRepository = repository(),
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
        mode: DetailMode = DetailMode.ACTIVE,
    ) = ReceiptDetailViewModel(
        receiptId = id,
        mode = mode,
        repository = repository,
        receiptFiles = files,
        clock = clock,
        savedStateHandle = savedStateHandle,
        writeScope = writeScope,
        onLoadFailed = { loadFailures.incrementAndGet() },
        galleryJobs = GallerySaveJobs(writeScope) { GallerySaveResult.Failed },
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
            mode = DetailMode.ACTIVE,
            repository = repository(),
            receiptFiles = throwingFiles,
            clock = clock,
            savedStateHandle = SavedStateHandle(),
            writeScope = writeScope,
            onLoadFailed = { loadFailures.incrementAndGet() },
            galleryJobs = GallerySaveJobs(writeScope) { GallerySaveResult.Failed },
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
        assertEquals(uuid, receipt.uuid)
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

    // --- What Room's answer means, per mode (the table in section 6.3) ---

    private val gone = DetailContent.Closed(CloseReason.GONE)
    private val movedToTrash = DetailContent.Closed(CloseReason.MOVED_TO_TRASH)
    private val restored = DetailContent.Closed(CloseReason.RESTORED)

    @Test
    fun noRow_closesAsGone_inBothModes() {
        assertEquals(gone, viewModel(404).awaitContent { it != DetailContent.Loading })
        assertEquals(gone, viewModel(404, mode = DetailMode.TRASHED).awaitContent { it != DetailContent.Loading })
        assertEquals(0, loadFailures.get())
    }

    @Test
    fun aReceiptOutsideTheTrash_isLoadedFromTheList_andClosesAsRestoredFromTheTrash() {
        val (id, _) = saveReceipt()
        val active = viewModel(id).awaitContent { it != DetailContent.Loading }
        assertTrue(active is DetailContent.Loaded)
        assertNull((active as DetailContent.Loaded).trash)

        assertEquals(restored, viewModel(id, mode = DetailMode.TRASHED).awaitContent { it != DetailContent.Loading })
    }

    @Test
    fun aReceiptInTheTrash_closesAsMovedToTrashFromTheList_andIsLoadedWithItsTrashInfoFromTheTrash() {
        val (id, uuid) = saveReceipt()
        runBlocking { repository().moveToTrash(id) }
        val deletedAt = database.findReceiptByUuid(uuid)!!.deletedAt!!
        clock.advance(Duration.ofDays(18))

        assertEquals(movedToTrash, viewModel(id).awaitContent { it != DetailContent.Loading })

        val trashed = viewModel(id, mode = DetailMode.TRASHED).awaitContent { it != DetailContent.Loading }
        assertEquals(TrashedReceiptInfo(movedAtMillis = deletedAt, daysLeft = 12), (trashed as DetailContent.Loaded).trash)
    }

    @Test
    fun aReceiptMovedToTheTrashWhileShownFromTheList_closesAsMovedToTrash() {
        val (id, _) = saveReceipt()
        val vm = viewModel(id)
        vm.awaitLoaded()
        runBlocking { repository().moveToTrash(id) }
        assertEquals(movedToTrash, vm.awaitContent { it is DetailContent.Closed })
    }

    @Test
    fun failingQuery_marksTheDatabaseFailed_andStaysLoading_neverClosed() {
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
    fun noteEditor_opensWithTheCurrentNote_keepsTheDraftAndOriginalInSavedState_andCancelWithoutAChangeCloses() {
        val (id, uuid) = saveReceipt()
        runBlocking { repository().updateNote(id, "Old note") }
        val handle = SavedStateHandle()
        val vm = viewModel(id, savedStateHandle = handle)
        vm.awaitContent { (it as? DetailContent.Loaded)?.receipt?.note == "Old note" }

        vm.onEditNoteClick()
        assertTrue(vm.isNoteDialogOpen)
        assertEquals("Old note", vm.noteDraft)
        assertEquals("Old note", vm.noteOriginal)
        assertEquals("Old note", handle.get<String>(ReceiptDetailViewModel.KEY_NOTE_ORIGINAL))

        vm.onNoteDraftChange("Old note, edited")
        assertEquals("Old note, edited", vm.noteDraft)
        assertEquals(true, handle.get<Boolean>(ReceiptDetailViewModel.KEY_NOTE_DIALOG_OPEN))
        assertEquals("Old note, edited", handle.get<String>(ReceiptDetailViewModel.KEY_NOTE_DRAFT))

        // Typed back to the original: no change, so ✕ / Back closes at once.
        vm.onNoteDraftChange("Old note")
        vm.onNoteCancel()
        assertFalse(vm.isDiscardDialogOpen)
        assertFalse(vm.isNoteDialogOpen)
        assertEquals("", vm.noteDraft)
        assertEquals(false, handle.get<Boolean>(ReceiptDetailViewModel.KEY_NOTE_DIALOG_OPEN))
        assertEquals("Old note", database.findReceiptByUuid(uuid)!!.note)
    }

    // --- Discard changes? (F2) ---

    @Test
    fun cancelWithAChange_asksFirst_keepEditingKeepsTheDraft() {
        val (id, uuid) = saveReceipt()
        val handle = SavedStateHandle()
        val vm = viewModel(id, savedStateHandle = handle)
        vm.awaitLoaded()
        vm.onEditNoteClick()
        vm.onNoteDraftChange("Typed")

        vm.onNoteCancel()
        assertTrue(vm.isDiscardDialogOpen)
        assertTrue(vm.isNoteDialogOpen)
        assertEquals(true, handle.get<Boolean>(ReceiptDetailViewModel.KEY_DISCARD_DIALOG_OPEN))

        vm.onDiscardKeepEditing()
        assertFalse(vm.isDiscardDialogOpen)
        assertTrue(vm.isNoteDialogOpen)
        assertEquals("Typed", vm.noteDraft)
        assertEquals(false, handle.get<Boolean>(ReceiptDetailViewModel.KEY_DISCARD_DIALOG_OPEN))
        assertNull(database.findReceiptByUuid(uuid)!!.note)
    }

    @Test
    fun discard_closesTheEditor_dropsTheDraft_andLeavesTheStoredNote() {
        val (id, uuid) = saveReceipt()
        runBlocking { repository().updateNote(id, "Stored") }
        val vm = viewModel(id)
        vm.awaitContent { (it as? DetailContent.Loaded)?.receipt?.note == "Stored" }
        vm.onEditNoteClick()
        vm.onNoteDraftChange("Stored, but edited")
        vm.onNoteCancel()

        vm.onDiscardConfirm()

        assertFalse(vm.isNoteDialogOpen)
        assertFalse(vm.isDiscardDialogOpen)
        assertEquals("", vm.noteDraft)
        assertEquals("Stored", database.findReceiptByUuid(uuid)!!.note)
        // Opening again starts from the stored note.
        vm.onEditNoteClick()
        assertEquals("Stored", vm.noteDraft)
        assertFalse(vm.isDiscardDialogOpen)
    }

    @Test
    fun aWhitespaceOnlyEdit_countsAsAChange() {
        val (id, _) = saveReceipt()
        val vm = viewModel(id)
        vm.awaitLoaded()
        vm.onEditNoteClick()
        vm.onNoteDraftChange(" ")
        vm.onNoteCancel()
        assertTrue(vm.isDiscardDialogOpen)
    }

    @Test
    fun theQuestionAndTheOriginal_surviveRecreationFromSavedState() {
        val (id, uuid) = saveReceipt()
        runBlocking { repository().updateNote(id, "Original") }
        val handle = SavedStateHandle()
        val first = viewModel(id, savedStateHandle = handle)
        first.awaitContent { (it as? DetailContent.Loaded)?.receipt?.note == "Original" }
        first.onEditNoteClick()
        first.onNoteDraftChange("Original plus")
        first.onNoteCancel()

        // Process death: a new view model on the restored SavedStateHandle.
        val restored = viewModel(id, savedStateHandle = SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
        assertTrue(restored.isNoteDialogOpen)
        assertTrue(restored.isDiscardDialogOpen)
        assertEquals("Original plus", restored.noteDraft)
        assertEquals("Original", restored.noteOriginal)

        // Keep editing, back to the original text: no change any more, so ✕ closes without asking.
        restored.onDiscardKeepEditing()
        restored.onNoteDraftChange("Original")
        restored.onNoteCancel()
        assertFalse(restored.isDiscardDialogOpen)
        assertFalse(restored.isNoteDialogOpen)
        assertEquals("Original", database.findReceiptByUuid(uuid)!!.note)
    }

    @Test
    fun whileSaving_cancelAndDiscardAreIgnored() {
        val (id, uuid) = saveReceipt()
        val gate = CountDownLatch(1)
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun updateNote(id: Long, note: String?, updatedAt: Long): Int {
                gate.await(10, TimeUnit.SECONDS)
                return real.updateNote(id, note, updatedAt)
            }
        }
        val vm = viewModel(id, repository(dao))
        vm.awaitLoaded()
        vm.onEditNoteClick()
        vm.onNoteDraftChange("Saving this")
        vm.onNoteSave()
        assertTrue(vm.isNoteSaving)

        vm.onNoteCancel()
        assertFalse(vm.isDiscardDialogOpen)
        vm.onDiscardConfirm()
        assertTrue(vm.isNoteDialogOpen)
        assertEquals("Saving this", vm.noteDraft)

        gate.countDown()
        awaitTrue("the editor closes") { !vm.isNoteDialogOpen }
        assertEquals("Saving this", database.findReceiptByUuid(uuid)!!.note)
        assertFalse(vm.isDiscardDialogOpen)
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
    fun noteSave_afterTheReceiptWasMovedToTheTrash_closesTheDialog_andTheScreenCloses() {
        val (id, _) = saveReceipt()
        val vm = viewModel(id)
        vm.awaitLoaded()
        vm.onEditNoteClick()
        vm.onNoteDraftChange("Too late")
        runBlocking { repository().moveToTrash(id) }

        vm.onNoteSave()

        // The note save updates 0 rows in the trash: the dialog closes, and Room's report closes the screen.
        awaitTrue("the dialog closes") { !vm.isNoteDialogOpen }
        assertFalse(vm.noteSaveFailed)
        assertEquals(movedToTrash, vm.awaitContent { it is DetailContent.Closed })
    }

    @Test
    fun dialogsAndDraftAreRestoredFromSavedState() {
        val (id, _) = saveReceipt()
        val handle = SavedStateHandle(
            mapOf(
                ReceiptDetailViewModel.KEY_NOTE_DIALOG_OPEN to true,
                ReceiptDetailViewModel.KEY_NOTE_DRAFT to "Typed before process death",
                ReceiptDetailViewModel.KEY_NOTE_ORIGINAL to "Before",
                ReceiptDetailViewModel.KEY_DISCARD_DIALOG_OPEN to true,
                ReceiptDetailViewModel.KEY_MOVE_TO_TRASH_DIALOG_OPEN to true,
                ReceiptDetailViewModel.KEY_DELETE_PERMANENTLY_DIALOG_OPEN to true,
            ),
        )
        val vm = viewModel(id, savedStateHandle = handle)

        assertTrue(vm.isNoteDialogOpen)
        assertEquals("Typed before process death", vm.noteDraft)
        assertEquals("Before", vm.noteOriginal)
        assertTrue(vm.isDiscardDialogOpen)
        assertTrue(vm.isMoveToTrashDialogOpen)
        assertTrue(vm.isDeletePermanentlyDialogOpen)
        assertFalse(vm.isNoteSaving)
        assertFalse(vm.noteSaveFailed)
    }

    // --- Move to trash (opened from the list) ---

    @Test
    fun moveToTrash_asksFirst_cancelWritesNothing_thenMovesIt_andTheScreenClosesAsMovedToTrash() {
        val (id, uuid) = saveReceipt(pages = 2)
        val dir = files.receiptDir(uuid)
        val handle = SavedStateHandle()
        val vm = viewModel(id, savedStateHandle = handle)
        vm.awaitLoaded()

        vm.onMoveToTrashClick()
        assertTrue(vm.isMoveToTrashDialogOpen)
        assertEquals(true, handle.get<Boolean>(ReceiptDetailViewModel.KEY_MOVE_TO_TRASH_DIALOG_OPEN))
        vm.onMoveToTrashDismiss()
        assertFalse(vm.isMoveToTrashDialogOpen)
        assertEquals(false, handle.get<Boolean>(ReceiptDetailViewModel.KEY_MOVE_TO_TRASH_DIALOG_OPEN))
        assertNull(database.findReceiptByUuid(uuid)!!.deletedAt)

        vm.onMoveToTrashClick()
        vm.onMoveToTrashConfirm()
        assertFalse(vm.isMoveToTrashDialogOpen)
        assertTrue("The button is disabled while the move runs", vm.isWriting)

        assertEquals(movedToTrash, vm.awaitContent { it is DetailContent.Closed })
        assertEquals(clock.millis(), database.findReceiptByUuid(uuid)!!.deletedAt)
        assertTrue("Moving to the trash deletes no file", dir.isDirectory)
        assertNull(vm.writeFailure)
        // The button stays disabled while the screen closes.
        assertTrue(vm.isWriting)
    }

    @Test
    fun moveToTrash_failure_showsAMessage_andKeepsTheReceipt() {
        val (id, uuid) = saveReceipt()
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun moveToTrash(id: Long, now: Long): Int = throw SQLiteException("forced failure")
        }
        val vm = viewModel(id, repository(dao))
        vm.awaitLoaded()

        vm.onMoveToTrashClick()
        vm.onMoveToTrashConfirm()

        awaitTrue("the move fails") { vm.writeFailure == WriteFailure.MOVE_TO_TRASH }
        assertFalse(vm.isWriting)
        assertTrue(vm.content.value is DetailContent.Loaded)
        assertNull(database.findReceiptByUuid(uuid)!!.deletedAt)

        vm.onWriteFailureShown()
        assertNull(vm.writeFailure)
    }

    @Test
    fun theTrashedModeActions_doNothingFromTheList() {
        val (id, uuid) = saveReceipt()
        val vm = viewModel(id)
        vm.awaitLoaded()

        vm.onRestoreClick()
        vm.onDeletePermanentlyClick()
        vm.onDeletePermanentlyConfirm()

        assertFalse(vm.isWriting)
        assertFalse(vm.isDeletePermanentlyDialogOpen)
        assertTrue(database.findReceiptByUuid(uuid) != null)
    }

    // --- Restore and delete permanently (opened from the trash) ---

    private fun savedInTrash(pages: Int = 1): Pair<Long, String> = saveReceipt(pages).also { (id, _) ->
        runBlocking { repository().moveToTrash(id) }
    }

    @Test
    fun restore_takesItOutOfTheTrash_andTheScreenClosesAsRestored() {
        val (id, uuid) = savedInTrash()
        val vm = viewModel(id, mode = DetailMode.TRASHED)
        vm.awaitLoaded()

        vm.onRestoreClick()

        assertEquals(restored, vm.awaitContent { it is DetailContent.Closed })
        assertNull(database.findReceiptByUuid(uuid)!!.deletedAt)
        assertNull(vm.writeFailure)
    }

    @Test
    fun restore_failure_showsAMessage() {
        val (id, _) = savedInTrash()
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun restoreFromTrash(id: Long): Int = throw SQLiteException("forced failure")
        }
        val vm = viewModel(id, repository(dao), mode = DetailMode.TRASHED)
        vm.awaitLoaded()

        vm.onRestoreClick()

        awaitTrue("the restore fails") { vm.writeFailure == WriteFailure.RESTORE }
        assertFalse(vm.isWriting)
        assertTrue(vm.content.value is DetailContent.Loaded)
    }

    @Test
    fun deletePermanently_asksFirst_passesTheShownDeletedAt_andTheScreenClosesAsGone() {
        val (id, uuid) = savedInTrash(pages = 2)
        val shown = database.findReceiptByUuid(uuid)!!.deletedAt!!
        val dir = files.receiptDir(uuid)
        val passed = mutableListOf<TrashedRef>()
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun deleteIfTrashedAt(id: Long, deletedAt: Long): Int {
                passed += TrashedRef(id, deletedAt)
                return super.deleteIfTrashedAt(id, deletedAt)
            }
        }
        val handle = SavedStateHandle()
        val vm = viewModel(id, repository(dao), handle, DetailMode.TRASHED)
        vm.awaitLoaded()

        vm.onDeletePermanentlyClick()
        assertTrue(vm.isDeletePermanentlyDialogOpen)
        assertEquals(true, handle.get<Boolean>(ReceiptDetailViewModel.KEY_DELETE_PERMANENTLY_DIALOG_OPEN))
        vm.onDeletePermanentlyDismiss()
        assertEquals(false, handle.get<Boolean>(ReceiptDetailViewModel.KEY_DELETE_PERMANENTLY_DIALOG_OPEN))
        assertTrue(dir.isDirectory)

        vm.onDeletePermanentlyClick()
        vm.onDeletePermanentlyConfirm()
        assertFalse(vm.isDeletePermanentlyDialogOpen)

        assertEquals(gone, vm.awaitContent { it is DetailContent.Closed })
        assertEquals(listOf(TrashedRef(id, shown)), passed)
        assertNull(database.findReceiptByUuid(uuid))
        // Room reports the row gone (closing the screen) before the directory delete that follows it finishes.
        awaitTrue("the receipt's files are deleted") { !dir.exists() }
        assertNull(vm.writeFailure)
    }

    @Test
    fun deletePermanently_failure_showsAMessage_andKeepsTheReceiptInTheTrash() {
        val (id, uuid) = savedInTrash()
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun deleteIfTrashedAt(id: Long, deletedAt: Long): Int =
                throw SQLiteException("forced delete failure")
        }
        val vm = viewModel(id, repository(dao), mode = DetailMode.TRASHED)
        vm.awaitLoaded()

        vm.onDeletePermanentlyClick()
        vm.onDeletePermanentlyConfirm()

        awaitTrue("the delete fails") { vm.writeFailure == WriteFailure.DELETE_PERMANENTLY }
        assertFalse(vm.isWriting)
        assertTrue(vm.content.value is DetailContent.Loaded)
        assertTrue(database.findReceiptByUuid(uuid)!!.deletedAt != null)
        assertTrue(files.receiptDir(uuid).isDirectory)
    }

    @Test
    fun deletePermanently_ofAReceiptRestoredMeanwhile_isSkipped_andTheScreenClosesAsRestored() {
        val (id, uuid) = savedInTrash()
        val restoring = repository()
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun deleteIfTrashedAt(id: Long, deletedAt: Long): Int {
                // Restored from elsewhere between the check and the row delete.
                restoring.restoreFromTrash(id)
                return super.deleteIfTrashedAt(id, deletedAt)
            }
        }
        val vm = viewModel(id, repository(dao), mode = DetailMode.TRASHED)
        vm.awaitLoaded()

        vm.onDeletePermanentlyClick()
        vm.onDeletePermanentlyConfirm()

        assertEquals(restored, vm.awaitContent { it is DetailContent.Closed })
        assertTrue(database.findReceiptByUuid(uuid) != null)
        assertTrue(files.receiptDir(uuid).isDirectory)
        awaitTrue("the buttons work again") { !vm.isWriting }
        assertNull(vm.writeFailure)
    }

    @Test
    fun inTheTrash_theNoteCannotBeEdited_andMoveToTrashDoesNothing() {
        val (id, _) = savedInTrash()
        val vm = viewModel(id, mode = DetailMode.TRASHED)
        vm.awaitLoaded()

        vm.onEditNoteClick()
        vm.onMoveToTrashClick()
        vm.onMoveToTrashConfirm()

        assertFalse(vm.isNoteDialogOpen)
        assertFalse(vm.isMoveToTrashDialogOpen)
        assertFalse(vm.isWriting)
    }
}
