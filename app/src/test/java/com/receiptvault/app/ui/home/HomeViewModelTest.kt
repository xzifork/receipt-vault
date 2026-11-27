package com.receiptvault.app.ui.home

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.AppPreferences
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.testutil.filesBelow
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.scannerOutputFile
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class HomeViewModelTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: ReceiptDatabase
    private lateinit var files: ReceiptFiles
    private lateinit var preferences: AppPreferences
    private lateinit var saveScope: CoroutineScope

    /** Holds a running save between the file move and the insert while the test checks `isSaving`. */
    private var saveGate: CountDownLatch? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
        files = ReceiptFiles(context.filesDir, context.cacheDir)
        preferences = AppPreferences(context)
        saveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        saveGate?.countDown()
        saveScope.cancel()
        database.close()
        Dispatchers.resetMain()
    }

    private fun repository(
        clock: Clock = Clock.fixed(Instant.parse("2026-11-27T10:00:00Z"), ZoneOffset.UTC),
        isDatabaseFailed: () -> Boolean = { false },
    ) = ReceiptRepository(
        dao = database.receiptDao(),
        files = files,
        contentResolver = context.contentResolver,
        clock = clock,
        afterCommitForTest = { saveGate?.await(10, TimeUnit.SECONDS) },
        isDatabaseFailed = isDatabaseFailed,
    )

    private fun viewModel(repository: ReceiptRepository = repository()) =
        HomeViewModel(repository, files, preferences, saveScope, onListLoadFailed = {})

    private fun HomeViewModel.awaitState(predicate: (HomeUiState) -> Boolean): HomeUiState = runBlocking {
        withTimeout(10_000) { uiState.first(predicate) }
    }

    private fun page(name: String): Uri = scannerOutputFile(context, name, jpegBytes())

    @Test
    fun listFlowsFromDatabase_newestFirst_withThumbnailAndPageCount() {
        val older = repository(Clock.fixed(Instant.parse("2026-11-20T09:00:00Z"), ZoneOffset.UTC))
        val newer = repository(Clock.fixed(Instant.parse("2026-11-27T18:30:00Z"), ZoneOffset.UTC))
        val olderUuid = runBlocking { older.createReceipt(listOf(page("o.jpg")), "scan") }
        val newerUuid = runBlocking { newer.createReceipt(listOf(page("n0.jpg"), page("n1.jpg"), page("n2.jpg")), "scan") }
        val vm = viewModel()

        val rows = vm.awaitState { it.receipts?.size == 2 }.receipts!!

        assertEquals(
            listOf(Instant.parse("2026-11-27T18:30:00Z"), Instant.parse("2026-11-20T09:00:00Z")).map { it.toEpochMilli() },
            rows.map { it.capturedAtMillis },
        )
        assertEquals(listOf(3, 1), rows.map { it.pageCount })
        val newerFirstPage = runBlocking {
            database.pagesOfReceipt(database.findReceiptByUuid(newerUuid)!!.id).first { it.pageIndex == 0 }
        }
        assertEquals(files.pageFile(newerUuid, newerFirstPage.fileName), rows[0].thumbnail)
        assertEquals(files.receiptDir(olderUuid), rows[1].thumbnail!!.parentFile)
        assertTrue(rows.all { it.thumbnail!!.isFile })
    }

    @Test
    fun thumbnailPathThatThrowsIoException_showsNoThumbnail_andDoesNotFailTheDatabase() {
        runBlocking { repository().createReceipt(listOf(page("io.jpg")), "scan") }
        val throwingFiles = object : ReceiptFiles(context.filesDir, context.cacheDir) {
            override fun pageFile(uuid: String, fileName: String): File = throw IOException("canonicalFile failed")
        }
        var listLoadFailures = 0
        val vm = HomeViewModel(repository(), throwingFiles, preferences, saveScope, onListLoadFailed = { listLoadFailures++ })

        val state = vm.awaitState { it.receipts != null || it.loadFailed }

        assertFalse(state.loadFailed)
        assertEquals(0, listLoadFailures)
        assertNull(state.receipts!!.single().thumbnail)
    }

    @Test
    fun rowsCarryTheNote() {
        val repo = repository()
        val withNote = runBlocking { repo.createReceipt(listOf(page("with.jpg")), "scan") }
        runBlocking { repo.createReceipt(listOf(page("without.jpg")), "scan") }
        runBlocking { repo.updateNote(database.findReceiptByUuid(withNote)!!.id, "  Lunch\nwith the team ") }
        val vm = viewModel(repo)

        val rows = vm.awaitState { state -> state.receipts?.any { it.note != null } == true }.receipts!!

        assertEquals(2, rows.size)
        val withNoteId = database.findReceiptByUuid(withNote)!!.id
        assertEquals("Lunch\nwith the team", rows.single { it.id == withNoteId }.note)
        assertNull(rows.single { it.id != withNoteId }.note)
    }

    @Test
    fun emptyDatabase_givesEmptyList() {
        val state = viewModel().awaitState { it.receipts != null }
        assertEquals(emptyList<ReceiptRow>(), state.receipts)
        assertFalse(state.isSaving)
        assertFalse(state.loadFailed)
    }

    @Test
    fun scanFinished_savesInBackground_andIsSavingToggles() {
        preferences.scanHintShown = true
        val vm = viewModel()
        vm.awaitState { it.receipts == emptyList<ReceiptRow>() }
        saveGate = CountDownLatch(1)

        assertTrue(vm.onScanClick())
        vm.onScanFinished(listOf(page("a.jpg"), page("b.jpg")))

        vm.awaitState { it.isSaving }
        saveGate!!.countDown()
        val state = vm.awaitState { !it.isSaving && it.receipts?.size == 1 }
        assertEquals(2, state.receipts!!.single().pageCount)
    }

    @Test
    fun saveError_emitsOneShotMessage_andSavesNothing() {
        val vm = viewModel()
        vm.awaitState { it.receipts != null }
        val missing = Uri.fromFile(File(context.cacheDir, "mlkit_docscan_ui_client/missing.jpg"))

        vm.onScanFinished(listOf(missing))

        val message = runBlocking { withTimeout(10_000) { vm.messages.first() } }
        assertEquals(HomeMessage.SAVE_FAILED, message)
        val state = vm.awaitState { !it.isSaving }
        assertEquals(emptyList<ReceiptRow>(), state.receipts)
        // Delivered once: no second message.
        assertNull(runBlocking { withTimeoutOrNull(300) { vm.messages.first() } })
    }

    @Test
    fun scanResultWhileDatabaseFailed_savesNothing() {
        preferences.scanHintShown = true
        val vm = viewModel(repository(isDatabaseFailed = { true }))
        val scan = page("while_failed.jpg")

        // For example a result delivered after a process restart, once the database turned out to be unusable.
        assertTrue(vm.onScanClick())
        vm.onScanFinished(listOf(scan))

        assertFalse(vm.uiState.value.isSaving)
        // No message either: the database-error screen is showing.
        assertNull(runBlocking { withTimeoutOrNull(300) { vm.messages.first() } })
        assertTrue(runBlocking { database.receiptDao().observeReceiptList().first() }.isEmpty())
        assertTrue("Nothing may be moved into receipts/", filesBelow(files.receiptsRoot).isEmpty())
        assertTrue(filesBelow(files.stagingRoot).isEmpty())
        assertTrue("The scanner's output stays in cacheDir", File(scan.path!!).isFile)
        // The launch is over, so the state machine is not stuck.
        assertTrue(vm.onScanClick())
    }

    @Test
    fun cancelledScan_savesNothing_andShowsNoMessage() {
        preferences.scanHintShown = true
        val vm = viewModel()
        vm.awaitState { it.receipts != null }

        assertTrue(vm.onScanClick())
        vm.onScanFinished(emptyList())

        assertNull(runBlocking { withTimeoutOrNull(300) { vm.messages.first() } })
        assertEquals(emptyList<ReceiptRow>(), vm.awaitState { it.receipts != null }.receipts)
        // The launch is over, so Scan works again.
        assertTrue(vm.onScanClick())
    }

    @Test
    fun secondScanTapDuringLaunch_isIgnored() {
        preferences.scanHintShown = true
        val vm = viewModel()

        assertTrue(vm.onScanClick())
        assertFalse(vm.onScanClick())
        assertFalse(vm.onScanClick())

        vm.onScanFinished(emptyList())
        assertTrue(vm.onScanClick())
    }

    @Test
    fun scannerUnavailable_showsMessage_andAllowsAnotherTap() {
        preferences.scanHintShown = true
        val vm = viewModel()

        assertTrue(vm.onScanClick())
        vm.onScannerUnavailable()

        assertEquals(HomeMessage.SCANNER_UNAVAILABLE, runBlocking { withTimeout(10_000) { vm.messages.first() } })
        assertTrue(vm.onScanClick())
    }

    @Test
    fun firstScanHint_isShownOnce() {
        assertFalse(preferences.scanHintShown)
        val vm = viewModel()

        // First tap: the hint instead of the scanner.
        assertFalse(vm.onScanClick())
        assertTrue(vm.awaitState { it.receipts != null }.showScanHint)
        // Taps while the hint is open do nothing.
        assertFalse(vm.onScanClick())

        // OK starts the scanner and remembers the hint.
        assertTrue(vm.onScanHintConfirmed())
        assertTrue(preferences.scanHintShown)
        assertFalse(vm.awaitState { !it.showScanHint }.showScanHint)
        vm.onScanFinished(emptyList())

        // Later taps, and a new screen instance, go straight to the scanner.
        assertTrue(vm.onScanClick())
        vm.onScanFinished(emptyList())
        val another = viewModel()
        assertTrue(another.onScanClick())
        assertFalse(another.awaitState { it.receipts != null }.showScanHint)
    }

    @Test
    fun dismissedHint_isShownAgainNextTime() {
        val vm = viewModel()

        assertFalse(vm.onScanClick())
        vm.onScanHintDismissed()

        assertFalse(preferences.scanHintShown)
        assertFalse(vm.awaitState { it.receipts != null && !it.showScanHint }.showScanHint)
        assertFalse(vm.onScanClick())
        assertTrue(vm.awaitState { it.showScanHint }.showScanHint)
    }
}
