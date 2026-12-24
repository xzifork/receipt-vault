package com.receiptvault.app.ui.detail

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.GallerySaveResult
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.data.ReceiptDao
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptEdit
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.ReceiptValues
import com.receiptvault.app.data.ReceiptWithPages
import com.receiptvault.app.data.ShownCurrency
import com.receiptvault.app.data.TrashedRef
import com.receiptvault.app.data.extraction.ReceiptRules
import com.receiptvault.app.data.extraction.Region
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.ui.ReadStatus
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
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
 * The receipt screen's logic in both modes: what Room's answer means (the screen closes only on what Room reports), the
 * note dialog (the draft survives a failed write), moving to the trash, restoring and deleting permanently.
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
        reading: ReadingState = ReadingState.READING,
    ) = ReceiptDetailViewModel(
        receiptId = id,
        mode = mode,
        repository = repository,
        receiptFiles = files,
        clock = clock,
        savedStateHandle = savedStateHandle,
        writeScope = writeScope,
        onLoadFailed = { loadFailures.incrementAndGet() },
        saveToGallery = { GallerySaveResult.Failed },
        reading = MutableStateFlow(reading),
        region = { Region.of(Locale.US) },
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

    // --- Time lines ---

    @Test
    fun timeLines_scanShowsScanned_importShowsPhotoTakenAndAdded_orOnlyAdded() {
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
            listOf(TimeLine(TimeLine.Kind.PHOTO_TAKEN, photoTaken), TimeLine(TimeLine.Kind.ADDED, imported)),
            withPhotoTime.timeLines,
        )
        assertEquals(ReceiptSource.IMPORT, withPhotoTime.source)
        assertEquals(photoTaken, withPhotoTime.capturedAtMillis)
        assertEquals(imported, withPhotoTime.addedAtMillis)

        // captured_at == added_at: no photo time was found, so only the import time is shown.
        val withoutPhotoTime = viewModel(23).awaitLoaded()
        assertEquals(listOf(TimeLine(TimeLine.Kind.ADDED, imported)), withoutPhotoTime.timeLines)
    }

    @Test
    fun receiptTimeLines_isTheOneRule() {
        assertEquals(listOf(TimeLine(TimeLine.Kind.SCANNED, 5)), receiptTimeLines(ReceiptSource.SCAN, 5, 5))
        // A scan always shows "Scanned", even if the two times ever differed.
        assertEquals(listOf(TimeLine(TimeLine.Kind.SCANNED, 5)), receiptTimeLines(ReceiptSource.SCAN, 5, 9))
        assertEquals(
            listOf(TimeLine(TimeLine.Kind.PHOTO_TAKEN, 5), TimeLine(TimeLine.Kind.ADDED, 9)),
            receiptTimeLines(ReceiptSource.IMPORT, 5, 9),
        )
        assertEquals(listOf(TimeLine(TimeLine.Kind.ADDED, 9)), receiptTimeLines(ReceiptSource.IMPORT, 9, 9))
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
            saveToGallery = { GallerySaveResult.Failed },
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

    // --- What Room's answer means, per mode ---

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

    // --- The editor ---

    private fun row(uuid: String) = database.findReceiptByUuid(uuid)!!

    /** Stores [values] as found on the receipt [uuid]: all its pages are read. */
    private fun storeFound(uuid: String, values: ReceiptValues) {
        val id = row(uuid).id
        insertRaw("UPDATE receipt_pages SET ocr_status = 'done', ocr_text = '' WHERE receipt_id = $id")
        runBlocking {
            database.receiptDao().storeExtraction(
                id = id,
                merchant = values.extractedMerchant,
                date = values.extractedDate,
                total = values.extractedTotal,
                sign = values.extractedSign,
                dateUnsure = values.extractedDateUnsure,
                totalUnsure = values.extractedTotalUnsure,
                assumedCurrency = values.assumedCurrency,
                version = ReceiptRules.VERSION,
            )
        }
    }

    private val found = ReceiptValues(
        extractedMerchant = "City Hardware",
        extractedDate = "2026-11-20",
        extractedTotal = "42.85",
        extractedSign = "$",
    )

    private fun savedWith(values: ReceiptValues): Pair<Long, String> = saveReceipt().also { (_, uuid) -> storeFound(uuid, values) }

    private fun ReceiptDetailViewModel.open(tab: EditorTab? = null): ReceiptEditor {
        awaitLoaded()
        onEditClick(tab)
        awaitTrue("the editor opens") { editor != null }
        return editor!!
    }

    private fun ReceiptDetailViewModel.saveAndWait() {
        onEditSave()
        awaitTrue("the editor closes") { editor == null }
        assertFalse(isEditSaving)
    }

    private fun recreated(id: Long, handle: SavedStateHandle) =
        viewModel(id, savedStateHandle = SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))

    @Test
    fun edit_opensTheFirstMissingValue_thenTheFirstMarkedOne_elseTheTotal() {
        fun tabFor(values: ReceiptValues) = viewModel(savedWith(values).first).open().tab
        assertEquals(EditorTab.MERCHANT, tabFor(ReceiptValues()))
        assertEquals(EditorTab.DATE, tabFor(found.copy(extractedDate = null, extractedTotalUnsure = true)))
        assertEquals(EditorTab.TOTAL, tabFor(found.copy(extractedTotalUnsure = true, extractedDateUnsure = true)))
        assertEquals(EditorTab.DATE, tabFor(found.copy(extractedDateUnsure = true)))
        assertEquals(EditorTab.TOTAL, tabFor(found))
        // A link opens its own tab.
        assertEquals(EditorTab.NOTE, viewModel(savedWith(ReceiptValues()).first).open(EditorTab.NOTE).tab)
    }

    @Test
    fun withoutAChange_xCloses_andSaveStoresNothing() {
        val (id, uuid) = savedWith(found.copy(extractedTotalUnsure = true))
        val vm = viewModel(id)
        val before = row(uuid)

        // Looking at the marked total and at the other tabs is no change.
        vm.open()
        EditorTab.entries.forEach(vm::onEditorTabClick)
        vm.onEditCancel()
        assertNull(vm.editor)
        assertFalse(vm.isDiscardDialogOpen)

        vm.open(EditorTab.MERCHANT)
        vm.onEditorTextChange("City Hardware, Main Street")
        vm.onEditorTextChange("City Hardware")
        vm.onEditSave()
        assertNull(vm.editor)
        assertEquals(before, row(uuid))
    }

    @Test
    fun save_storesOnlyWhatTheUserChangedOrChecked() {
        val (id, uuid) = savedWith(found.copy(extractedDateUnsure = true, extractedTotalUnsure = true))
        val vm = viewModel(id)
        vm.open(EditorTab.MERCHANT)
        vm.onEditorTextChange("  City Hardware Ltd ")
        vm.onEditorTabClick(EditorTab.DATE)
        vm.onSuggestionClick("2026-11-20")
        vm.onEditorTabClick(EditorTab.NOTE)
        vm.onEditorTextChange("  Hallway\npaint ")
        vm.saveAndWait()

        val stored = row(uuid)
        assertEquals("City Hardware Ltd", stored.values.manualMerchant)
        assertEquals("2026-11-20", stored.values.manualDate)
        assertEquals("Hallway\npaint", stored.note)
        // The marked total was not touched: it keeps its "?".
        assertNull(stored.values.manualTotal)
        assertTrue(stored.values.isTotalUnsure)
        assertFalse(stored.values.isDateUnsure)
        // What was found stays as it was.
        assertEquals("City Hardware", stored.values.extractedMerchant)
        // The day did not change, so the list has nothing to say.
        assertNull(vm.correctedDate)
    }

    @Test
    fun editRightAfterSave_opensOnTheSavedValues_whileTheScreenStillShowsTheOldOnes() {
        val (id, uuid) = savedWith(found.copy(extractedMerchant = null))
        val gate = CountDownLatch(1)
        val screens = AtomicInteger(0)
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            // What the screen observes: the row after the Save arrives late.
            override fun observeReceiptWithPages(id: Long): Flow<ReceiptWithPages?> =
                if (screens.getAndIncrement() > 0) {
                    real.observeReceiptWithPages(id)
                } else {
                    real.observeReceiptWithPages(id).onEach { if (it!!.receipt.values.manualMerchant != null) gate.await(10, TimeUnit.SECONDS) }
                }
        }
        val vm = viewModel(id, repository(dao))
        assertEquals(EditorTab.MERCHANT, vm.open().tab)
        vm.onEditorTextChange("City Hardware")
        vm.onEditorTabClick(EditorTab.TOTAL)
        vm.onEditorTextChange("45.00")
        vm.saveAndWait()

        val again = vm.open()
        assertNull(vm.awaitLoaded().values.merchant)
        assertEquals("City Hardware", again.merchant.text)
        assertEquals("45.00", again.total.text)
        assertEquals(EditorTab.TOTAL, again.tab)
        // Another Save writes nothing back.
        vm.onEditSave()
        assertNull(vm.editor)
        assertEquals("45.00", row(uuid).values.manualTotal)
        gate.countDown()
    }

    @Test
    fun saveOnAMarkedValuesTab_checksIt() {
        val (id, uuid) = savedWith(found.copy(extractedTotalUnsure = true))
        val vm = viewModel(id)
        vm.open()
        vm.saveAndWait()
        val values = row(uuid).values
        assertEquals("42.85", values.manualTotal)
        assertEquals("$", values.manualSign)
        assertNull(values.manualCurrency)
        assertFalse(values.isTotalUnsure)
    }

    @Test
    fun emptiedValues_stayEmpty() {
        val (id, uuid) = savedWith(found)
        val vm = viewModel(id)
        vm.open()
        listOf(EditorTab.MERCHANT, EditorTab.TOTAL, EditorTab.DATE).forEach {
            vm.onEditorTabClick(it)
            vm.onEditorTextChange("")
        }
        vm.saveAndWait()
        val values = row(uuid).values
        assertEquals(listOf("", "", ""), listOf(values.manualMerchant, values.manualDate, values.manualTotal))
        assertEquals(listOf(null, null, null), listOf(values.merchant, values.date, values.total))
        assertEquals(CorrectedDate(null), vm.correctedDate)

        // Emptied is not missing: Edit opens the total, and the key saves.
        vm.awaitContent { (it as? DetailContent.Loaded)?.receipt?.values?.merchant == null }
        assertEquals(EditorTab.TOTAL, vm.open().tab)
        assertNull(vm.editor!!.nextTab)
    }

    @Test
    fun aCorrectedDate_isReportedOnce() {
        val (id, uuid) = savedWith(found)
        val vm = viewModel(id)
        vm.open(EditorTab.DATE)
        vm.onEditorTextChange("2026-11-02")
        vm.saveAndWait()
        assertEquals("2026-11-02", row(uuid).values.manualDate)
        assertEquals(CorrectedDate(LocalDate.of(2026, 11, 2)), vm.correctedDate)
        vm.onDateCorrectionReported()
        assertNull(vm.correctedDate)
    }

    @Test
    fun theKeyboardsKey_checksAndGoesOn_thenSaves() {
        val (id, uuid) = savedWith(found.copy(extractedTotalUnsure = true, extractedDate = null))
        val vm = viewModel(id)
        vm.open(EditorTab.MERCHANT)
        assertEquals(EditorTab.TOTAL, vm.editor!!.nextTab)
        vm.onEditorKey()
        assertEquals(EditorTab.TOTAL, vm.editor!!.tab)
        vm.onEditorKey()
        assertEquals(EditorTab.DATE, vm.editor!!.tab)
        vm.onEditorTextChange("2026-11-21")
        vm.onEditorKey()
        awaitTrue("the editor closes") { vm.editor == null }
        val values = row(uuid).values
        // The merchant was right and had no "?": nothing of it is stored.
        assertEquals(listOf(null, "42.85", "2026-11-21"), listOf(values.manualMerchant, values.manualTotal, values.manualDate))
    }

    @Test
    fun aTotalThatIsNoAmount_opensItsTab_andStoresNothing() {
        val (id, uuid) = savedWith(found)
        val vm = viewModel(id)
        val before = row(uuid)
        vm.open()
        listOf("12.5x", "1.2.3", "-", "12345678901234567890123").forEach { typed ->
            vm.onEditorTabClick(EditorTab.TOTAL)
            vm.onEditorTextChange(typed)
            vm.onEditorTabClick(EditorTab.NOTE)
            vm.onEditSave()
            assertEquals(typed, EditorTab.TOTAL, vm.editor!!.tab)
            assertTrue(typed, vm.editor!!.isAmountInvalid)
            assertEquals(typed, vm.editor!!.total.text)
            assertFalse(vm.isEditSaving)
        }
        assertEquals(before, row(uuid))

        // A refund is an amount.
        vm.onEditorTextChange("-12.5")
        assertFalse(vm.editor!!.isAmountInvalid)
        vm.saveAndWait()
        assertEquals("-12.50", row(uuid).values.manualTotal)
    }

    @Test
    fun aPickedCurrency_isStoredWithTheTotal_andTheReceiptsOwnGoesBack() {
        val (id, uuid) = savedWith(found)
        val vm = viewModel(id)
        vm.open()
        vm.onCurrencyListOpen()
        assertTrue(vm.isCurrencyListOpen)
        vm.onCurrencyPicked(ShownCurrency.Code("CAD"))
        assertFalse(vm.isCurrencyListOpen)
        vm.saveAndWait()
        assertEquals(ShownCurrency.Code("CAD"), row(uuid).values.currency)
        assertEquals("42.85", row(uuid).values.manualTotal)

        vm.awaitContent { (it as? DetailContent.Loaded)?.receipt?.values?.total == "CA$42.85" }
        vm.open()
        assertEquals("$", vm.editor!!.printedSign)
        vm.onCurrencyPicked(ShownCurrency.Printed("$"))
        vm.saveAndWait()
        assertEquals(ShownCurrency.Printed("$"), row(uuid).values.currency)
        assertNull(row(uuid).values.manualCurrency)
    }

    @Test
    fun aCurrencyPickedWithoutAnAmount_neverEmptiesATotalFoundMeanwhile() {
        val (id, uuid) = savedWith(found.copy(extractedTotal = null, extractedSign = null, assumedCurrency = "USD"))
        val vm = viewModel(id)
        vm.open()
        vm.onCurrencyPicked(ShownCurrency.Code("JPY"))
        storeFound(uuid, found)
        vm.saveAndWait()
        val values = row(uuid).values
        assertNull(values.manualTotal)
        assertEquals("42.85", values.total)
        assertEquals(ShownCurrency.Code("JPY"), values.currency)
    }

    @Test
    fun whenTheReadingFinishesMeanwhile_nothingInTheEditorMoves_andOnlyTheUsersValuesAreStored() {
        val (id, uuid) = saveReceipt()
        val vm = viewModel(id)
        val opened = vm.open(EditorTab.NOTE)
        vm.onEditorTextChange("Typed")
        storeFound(uuid, found.copy(extractedTotalUnsure = true))
        vm.awaitContent { (it as? DetailContent.Loaded)?.receipt?.values?.merchant == "City Hardware" }
        assertEquals(opened.typed("Typed"), vm.editor)

        vm.saveAndWait()

        val stored = row(uuid)
        assertEquals("Typed", stored.note)
        assertEquals(found.copy(extractedTotalUnsure = true, extractionVersion = ReceiptRules.VERSION), stored.values)
    }

    @Test
    fun theEditor_offersWhatTheRulesFind_aroundTheFoundValue() {
        val (id, uuid) = savedWith(found.copy(extractedTotal = "40.00"))
        insertRaw("UPDATE receipt_pages SET ocr_text = 'CITY HARDWARE\n2026-11-20\nSUBTOTAL 39.35\nTAX 3.50\nTOTAL 42.85' WHERE receipt_id = ${row(uuid).id}")
        val editor = viewModel(id).open()
        assertEquals("40.00", editor.total.suggestions.first().value)
        assertNull(editor.total.suggestions.first().position)
        assertEquals("42.85", editor.total.suggestions[1].value)
        assertTrue(editor.total.suggestions.size <= 3)
        // The last of five rows.
        assertEquals(PaperPosition(0, 0.9f), editor.total.suggestions[1].position)
        assertEquals("2026-11-20", editor.date.suggestions.single().value)
    }

    @Test
    fun inTheTrash_nothingCanBeEdited_andMoveToTrashDoesNothing() {
        val (id, _) = savedInTrash()
        val vm = viewModel(id, mode = DetailMode.TRASHED)
        vm.awaitLoaded()

        vm.onEditClick()
        vm.onMoveToTrashClick()
        vm.onMoveToTrashConfirm()

        assertNull(vm.editor)
        assertFalse(vm.isMoveToTrashDialogOpen)
        assertFalse(vm.isWriting)
    }

    // --- Discard changes? ---

    @Test
    fun cancelWithAChange_asksFirst_keepEditingKeepsEverything_discardStoresNothing() {
        val (id, uuid) = savedWith(found)
        val handle = SavedStateHandle()
        val vm = viewModel(id, savedStateHandle = handle)
        val before = row(uuid)
        vm.open(EditorTab.NOTE)
        // Spaces count too: the user typed them.
        vm.onEditorTextChange(" ")

        vm.onEditCancel()
        assertTrue(vm.isDiscardDialogOpen)
        assertTrue(vm.editor != null)
        assertEquals(true, handle.get<Boolean>(ReceiptDetailViewModel.KEY_DISCARD_DIALOG_OPEN))
        // The question is asking: Save waits for its answer.
        vm.onEditSave()
        assertFalse(vm.isEditSaving)

        vm.onDiscardKeepEditing()
        assertFalse(vm.isDiscardDialogOpen)
        assertEquals(" ", vm.editor!!.note.text)

        vm.onEditCancel()
        vm.onDiscardConfirm()
        assertNull(vm.editor)
        assertFalse(vm.isDiscardDialogOpen)
        assertEquals(before, row(uuid))
        // Opening again starts from what is stored.
        assertEquals("", vm.open(EditorTab.NOTE).note.text)
    }

    @Test
    fun theEditorAndItsQuestion_surviveRecreationFromSavedState() {
        val (id, uuid) = savedWith(found.copy(extractedTotalUnsure = true))
        val handle = SavedStateHandle()
        val first = viewModel(id, savedStateHandle = handle)
        first.open()
        first.onEditorTextChange("43")
        first.onCurrencyPicked(ShownCurrency.Code("EUR"))
        first.onEditorTabClick(EditorTab.DATE)
        first.onEditorTextChange("")
        first.onEditorTabClick(EditorTab.NOTE)
        first.onEditorTextChange("Typed before process death")
        first.onEditCancel()

        // Process death: a new view model on the restored SavedStateHandle.
        val restored = recreated(id, handle)
        assertEquals(first.editor, restored.editor)
        assertTrue(restored.isDiscardDialogOpen)
        assertFalse(restored.isEditSaving)
        restored.onDiscardKeepEditing()
        restored.onCurrencyListOpen()
        assertTrue(recreated(id, handle = SavedStateHandle(mapOf(ReceiptDetailViewModel.KEY_CURRENCY_LIST_OPEN to true))).isCurrencyListOpen)
        restored.saveAndWait()
        val stored = row(uuid)
        assertEquals("43", stored.values.manualTotal)
        assertEquals("EUR", stored.values.manualCurrency)
        assertEquals("", stored.values.manualDate)
        assertEquals("Typed before process death", stored.note)
    }

    @Test
    fun aFailedSave_keepsTheEditorOpenWithEverythingTyped_andSaveRetries() {
        val (id, uuid) = savedWith(found)
        val failWrites = AtomicBoolean(true)
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun saveEdit(id: Long, edit: ReceiptEdit, updatedAt: Long): Int =
                if (failWrites.get()) throw SQLiteException("forced write failure") else real.saveEdit(id, edit, updatedAt)
        }
        val vm = viewModel(id, repository(dao))
        vm.open(EditorTab.MERCHANT)
        vm.onEditorTextChange("Typed with care")
        vm.onEditSave()
        awaitTrue("the write finishes") { !vm.isEditSaving }
        assertTrue(vm.editSaveFailed)
        assertEquals("Typed with care", vm.editor!!.merchant.text)
        assertNull(row(uuid).values.manualMerchant)
        assertNull(vm.correctedDate)

        // Typing clears the error; Save again retries.
        vm.onEditorTextChange("Typed with care!")
        assertFalse(vm.editSaveFailed)
        failWrites.set(false)
        vm.saveAndWait()
        assertEquals("Typed with care!", row(uuid).values.manualMerchant)
    }

    @Test
    fun aSaveRefusedWhileTheDatabaseIsFailed_keepsTheEditor() {
        val (id, _) = savedWith(found)
        val failed = AtomicBoolean(false)
        val vm = viewModel(id, repository(failed = failed::get))
        vm.open(EditorTab.NOTE)
        vm.onEditorTextChange("Draft")
        failed.set(true)
        vm.onEditSave()
        awaitTrue("the write finishes") { !vm.isEditSaving }
        assertTrue(vm.editSaveFailed)
        assertEquals("Draft", vm.editor!!.note.text)
    }

    @Test
    fun whileSaving_everythingIsIgnored() {
        val (id, uuid) = savedWith(found)
        val gate = CountDownLatch(1)
        val writes = AtomicInteger(0)
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun saveEdit(id: Long, edit: ReceiptEdit, updatedAt: Long): Int {
                writes.incrementAndGet()
                gate.await(10, TimeUnit.SECONDS)
                return real.saveEdit(id, edit, updatedAt)
            }
        }
        val vm = viewModel(id, repository(dao))
        vm.open(EditorTab.NOTE)
        vm.onEditorTextChange("First")
        vm.onEditSave()
        assertTrue(vm.isEditSaving)

        val saving = vm.editor
        vm.onEditCancel()
        vm.onDiscardConfirm()
        vm.onEditorTextChange("Changed while saving")
        vm.onEditorTabClick(EditorTab.TOTAL)
        vm.onSuggestionClick("1.00")
        vm.onCurrencyPicked(ShownCurrency.Code("EUR"))
        vm.onEditorKey()
        vm.onEditSave()
        assertEquals(saving, vm.editor)
        assertFalse(vm.isDiscardDialogOpen)

        gate.countDown()
        awaitTrue("the editor closes") { vm.editor == null }
        assertEquals(1, writes.get())
        assertEquals("First", row(uuid).note)
    }

    @Test
    fun aSaveAfterTheReceiptWasMovedToTheTrash_closesTheEditor_andTheScreenCloses() {
        val (id, uuid) = savedWith(found)
        val vm = viewModel(id)
        vm.open(EditorTab.DATE)
        vm.onEditorTextChange("2026-11-01")
        runBlocking { repository().moveToTrash(id) }

        // The save updates 0 rows in the trash: the editor closes, and Room's report closes the screen.
        vm.saveAndWait()
        assertFalse(vm.editSaveFailed)
        assertNull(vm.correctedDate)
        assertNull(row(uuid).values.manualDate)
        assertEquals(movedToTrash, vm.awaitContent { it is DetailContent.Closed })
    }

    // --- Status and "Read again" ---

    /** The status with the pages of a receipt in [statuses], while recognition waits for [reading]. */
    private fun statusFor(vararg statuses: String, reading: ReadingState = ReadingState.READING): DetailStatus? {
        val (id, _) = saveReceipt(pages = statuses.size)
        statuses.forEachIndexed { index, status ->
            insertRaw("UPDATE receipt_pages SET ocr_status = '$status' WHERE receipt_id = $id AND page_index = $index")
        }
        if ("pending" !in statuses) insertRaw("UPDATE receipts SET extraction_version = ${ReceiptRules.VERSION} WHERE id = $id")
        if ("done" in statuses) insertRaw("UPDATE receipts SET extracted_merchant = 'City Hardware' WHERE id = $id")
        return viewModel(id, reading = reading).awaitLoaded().status
    }

    @Test
    fun theStatus_saysWhyAValueIsMissing() {
        assertNull(statusFor("done", "done"))
        assertEquals(DetailStatus(ReadStatus.READING), statusFor("done", "pending"))
        for (waiting in listOf(ReadingState.NEEDS_INTERNET, ReadingState.PLAY_SERVICES_OUTDATED, ReadingState.STOPPED)) {
            assertEquals(DetailStatus(ReadStatus.WAITING, waiting), statusFor("pending", reading = waiting))
        }
        assertEquals(
            DetailStatus(ReadStatus.NEEDS_PLAY_SERVICES, ReadingState.PLAY_SERVICES_MISSING),
            statusFor("pending", reading = ReadingState.PLAY_SERVICES_MISSING),
        )
        assertEquals(DetailStatus(ReadStatus.UNREADABLE, canReadAgain = true), statusFor("failed", "failed"))
        assertEquals(
            DetailStatus(ReadStatus.UNREADABLE, failedPages = listOf(2), canReadAgain = true),
            statusFor("done", "failed", "done"),
        )
        // A read page's receipt does not wait for anything the reading needs.
        assertNull(statusFor("done", reading = ReadingState.NEEDS_INTERNET))
    }

    @Test
    fun readAgain_putsTheFailedPagesBack_onceWhileTheAppRuns() {
        val (id, _) = saveReceipt(pages = 2)
        insertRaw("UPDATE receipt_pages SET ocr_status = 'done', ocr_text = '' WHERE page_index = 0")
        insertRaw("UPDATE receipt_pages SET ocr_status = 'failed', ocr_attempts = 3 WHERE page_index = 1")
        insertRaw("UPDATE receipts SET extraction_version = ${ReceiptRules.VERSION}")
        val repository = repository()
        val vm = viewModel(id, repository)
        vm.awaitContent { (it as? DetailContent.Loaded)?.receipt?.status?.canReadAgain == true }
        vm.onReadAgainClick()
        vm.awaitContent { (it as? DetailContent.Loaded)?.receipt?.status?.status == ReadStatus.READING }

        // It failed again: the button is gone until the app starts again.
        insertRaw("UPDATE receipt_pages SET ocr_status = 'failed' WHERE page_index = 1")
        insertRaw("UPDATE receipts SET extraction_version = ${ReceiptRules.VERSION}")
        database.invalidationTracker.refreshAsync()
        assertEquals(
            DetailStatus(ReadStatus.UNREADABLE, failedPages = listOf(2)),
            viewModel(id, repository).awaitLoaded().status,
        )
        assertEquals(true, viewModel(id, repository()).awaitLoaded().status?.canReadAgain)
    }

    @Test
    fun theQuestions_areRestoredFromSavedState() {
        val (id, _) = saveReceipt()
        val handle = SavedStateHandle(
            mapOf(
                ReceiptDetailViewModel.KEY_MOVE_TO_TRASH_DIALOG_OPEN to true,
                ReceiptDetailViewModel.KEY_DELETE_PERMANENTLY_DIALOG_OPEN to true,
            ),
        )
        val vm = viewModel(id, savedStateHandle = handle)
        assertTrue(vm.isMoveToTrashDialogOpen)
        assertTrue(vm.isDeletePermanentlyDialogOpen)
        assertNull(vm.editor)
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
}
