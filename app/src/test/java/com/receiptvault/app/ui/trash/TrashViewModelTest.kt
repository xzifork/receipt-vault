package com.receiptvault.app.ui.trash

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.R
import com.receiptvault.app.data.ReceiptDao
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.TrashListItem
import com.receiptvault.app.data.TrashedRef
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import java.time.Duration
import java.time.Instant
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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

/** The trash screen's logic (docs/plans/step-3c-trash.md, section 6.4). */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class TrashViewModelTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: ReceiptDatabase
    private val files by lazy { ReceiptFiles(context.filesDir, context.cacheDir) }
    private lateinit var writeScope: CoroutineScope
    private val clock = MutableClock(Instant.parse("2026-11-01T08:00:00Z"))
    private val loadFailures = AtomicInteger()
    private var counter = 0

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
        writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        writeScope.cancel()
        database.close()
        Dispatchers.resetMain()
    }

    private fun repository(dao: ReceiptDao = database.receiptDao()) = ReceiptRepository(
        dao = dao,
        files = files,
        contentResolver = context.contentResolver,
        clock = clock,
    )

    private fun viewModel(
        repository: ReceiptRepository = repository(),
        handle: SavedStateHandle = SavedStateHandle(),
    ) = TrashViewModel(repository, files, clock, handle, writeScope, onLoadFailed = { loadFailures.incrementAndGet() })

    /** A receipt with [pages] pages and [note], moved to the trash at the clock's time; returns its id. */
    private fun trashed(pages: Int = 1, note: String? = null): Long = trashedWithUuid(pages, note).first

    /** As [trashed], returning the id and the uuid. */
    private fun trashedWithUuid(pages: Int = 1, note: String? = null): Pair<Long, String> = runBlocking {
        val repo = repository()
        val uris = (0 until pages).map { scannerOutputFile(context, "trash_vm_${counter++}.jpg", jpegBytes()) }
        val uuid = repo.createReceipt(uris, ReceiptSource.SCAN)
        val id = database.findReceiptByUuid(uuid)!!.id
        if (note != null) repo.updateNote(id, note)
        check(repo.moveToTrash(id))
        id to uuid
    }

    private fun TrashViewModel.awaitRows(predicate: (List<TrashRow>) -> Boolean = { true }): List<TrashRow> =
        runBlocking { withTimeout(10_000) { rows.first { it != null && predicate(it) }!! } }

    private fun TrashViewModel.awaitMessage(): TrashMessage = runBlocking { withTimeout(10_000) { messages.first() } }

    private fun awaitTrue(message: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "Timed out waiting: $message" }
            Thread.sleep(10)
        }
    }

    @Test
    fun rows_areMostRecentlyTrashedFirst_withTheDaysLeftFromTheClock() {
        val oldest = trashed(pages = 3)
        clock.advance(Duration.ofDays(10))
        val middle = trashed(note = "Lunch")
        clock.advance(Duration.ofDays(19).plusHours(12))
        val newest = trashed()
        // 29.5 days after the first move (half a day left) and 19.5 days after the second (10.5 days left).

        val rows = viewModel().awaitRows()

        assertEquals(listOf(newest, middle, oldest), rows.map { it.id })
        assertEquals(listOf(30, 11, 1), rows.map { it.daysLeft })
        assertEquals(listOf(1, 1, 3), rows.map { it.pageCount })
        assertEquals("Lunch", rows[1].note)
        assertTrue(rows.all { it.thumbnail?.isFile == true })
        assertEquals(0, loadFailures.get())
    }

    @Test
    fun aReceiptRestoredFromItsOwnScreen_isAnnouncedOnce() {
        val vm = viewModel()
        vm.onReceiptRestoredElsewhere()
        assertEquals(TrashMessage.Restored, vm.awaitMessage())
        assertNull(runBlocking { withTimeoutOrNull(300) { vm.messages.first() } })
    }

    @Test
    fun aReceiptWhoseThirtyDaysAreOver_showsZeroDaysLeft() {
        trashed()
        clock.advance(Duration.ofDays(31))
        assertEquals(listOf(0), viewModel().awaitRows().map { it.daysLeft })
    }

    @Test
    fun restore_restored_saysReceiptRestored_theRowLeaves_andReportsTheUuid() {
        val (id, uuid) = trashedWithUuid()
        val vm = viewModel()
        assertEquals(uuid, vm.awaitRows { it.isNotEmpty() }.single().uuid)
        val reported = CopyOnWriteArrayList<String>()

        vm.onRestore(id) { reported += it }

        assertEquals(TrashMessage.Restored, vm.awaitMessage())
        assertEquals(listOf(uuid), reported)
        assertEquals(context.getString(R.string.receipt_restored), TrashMessage.Restored.text(context.resources))
        vm.awaitRows { it.isEmpty() }
        assertTrue(vm.restoringIds.isEmpty())
    }

    @Test
    fun restore_whoseReportThrows_stillSaysReceiptRestored() {
        val (id, uuid) = trashedWithUuid()
        val vm = viewModel()
        vm.awaitRows { it.isNotEmpty() }
        val reported = CopyOnWriteArrayList<String>()

        vm.onRestore(id) { restoredUuid ->
            reported += restoredUuid
            throw IllegalStateException("forced")
        }

        // The callback failed after the restore succeeded: the result is the restore's, not "Couldn't restore".
        assertEquals(TrashMessage.Restored, vm.awaitMessage())
        assertEquals(listOf(uuid), reported)
        vm.awaitRows { it.isEmpty() }
        assertTrue(vm.restoringIds.isEmpty())
    }

    /** B15 (docs/plans/step-4f-simplify.md): a receipt deleted permanently meanwhile just leaves the list, silently. */
    @Test
    fun restore_ofAReceiptDeletedPermanentlyMeanwhile_saysNothing_andItLeavesTheList() {
        val id = trashed()
        val vm = viewModel()
        val shown = vm.awaitRows { it.isNotEmpty() }.single()
        runBlocking { repository().deletePermanently(listOf(TrashedRef(id, shown.deletedAtMillis))) }
        val reported = CopyOnWriteArrayList<String>()

        vm.onRestore(id) { reported += it }

        awaitTrue("the restore finished") { vm.restoringIds.isEmpty() }
        assertNull(runBlocking { withTimeoutOrNull(300) { vm.messages.first() } })
        vm.awaitRows { it.isEmpty() }
        // Gone: nothing comes back to the list, so nothing is marked.
        assertTrue(reported.isEmpty())
    }

    @Test
    fun restore_failure_saysCouldNotRestore_andTheButtonIsDisabledWhileItRuns() {
        val id = trashed()
        val gate = CountDownLatch(1)
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun restoreFromTrash(id: Long): Int {
                gate.await(10, TimeUnit.SECONDS)
                throw SQLiteException("forced failure")
            }
        }
        val vm = viewModel(repository(dao))
        vm.awaitRows { it.isNotEmpty() }
        val reported = CopyOnWriteArrayList<String>()

        vm.onRestore(id) { reported += it }
        assertEquals(setOf(id), vm.restoringIds)
        vm.onRestore(id) { reported += it }
        gate.countDown()

        assertEquals(TrashMessage.RestoreFailed, vm.awaitMessage())
        assertTrue(reported.isEmpty())
        assertEquals(context.getString(R.string.restore_failed), TrashMessage.RestoreFailed.text(context.resources))
        assertTrue(vm.restoringIds.isEmpty())
        assertNull(runBlocking { withTimeoutOrNull(300) { vm.messages.first() } })
        assertEquals(1, vm.awaitRows().size)
    }

    @Test
    fun emptyTrash_asksFirst_inSavedState_andDeletesExactlyTheShownRows() {
        val first = trashed(pages = 2)
        clock.advance(Duration.ofMinutes(1))
        val second = trashed()
        val passed = Collections.synchronizedList(mutableListOf<TrashedRef>())
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun deleteIfTrashedAt(id: Long, deletedAt: Long): Int {
                passed += TrashedRef(id, deletedAt)
                return super.deleteIfTrashedAt(id, deletedAt)
            }
        }
        val handle = SavedStateHandle()
        val vm = viewModel(repository(dao), handle)
        val shown = vm.awaitRows { it.size == 2 }

        vm.onEmptyTrashClick()
        assertTrue(vm.isEmptyTrashDialogOpen)
        assertEquals(true, handle.get<Boolean>(TrashViewModel.KEY_EMPTY_TRASH_DIALOG_OPEN))
        vm.onEmptyTrashDismiss()
        assertFalse(vm.isEmptyTrashDialogOpen)
        assertEquals(false, handle.get<Boolean>(TrashViewModel.KEY_EMPTY_TRASH_DIALOG_OPEN))

        vm.onEmptyTrashClick()
        vm.onEmptyTrashConfirm()

        vm.awaitRows { it.isEmpty() }
        awaitTrue("the empty finishes") { !vm.isEmptying }
        assertEquals(shown.map { TrashedRef(it.id, it.deletedAtMillis) }.toSet(), passed.toSet())
        assertEquals(setOf(first, second), passed.map { it.id }.toSet())
        assertNull(runBlocking { withTimeoutOrNull(300) { vm.messages.first() } })
    }

    @Test
    fun emptyTrash_skipsAReceiptRestoredMeanwhile() {
        val restoredMeanwhile = trashed()
        clock.advance(Duration.ofMinutes(1))
        val other = trashed()
        val vm = viewModel()
        vm.awaitRows { it.size == 2 }
        vm.onEmptyTrashClick()
        // Restored elsewhere after the question opened; the row list the screen showed still has it.
        val dao = database.receiptDao()
        runBlocking { dao.restoreFromTrash(restoredMeanwhile) }

        vm.onEmptyTrashConfirm()

        awaitTrue("the empty finishes") { !vm.isEmptying }
        assertNull(runBlocking { dao.findById(other) })
        assertTrue(runBlocking { dao.findById(restoredMeanwhile) } != null)
    }

    @Test
    fun emptyTrash_withAFailure_saysHowManyCouldNotBeDeleted() {
        val failing = trashed()
        clock.advance(Duration.ofMinutes(1))
        trashed()
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun deleteIfTrashedAt(id: Long, deletedAt: Long): Int =
                if (id == failing) throw SQLiteException("forced") else super.deleteIfTrashedAt(id, deletedAt)
        }
        val vm = viewModel(repository(dao))
        vm.awaitRows { it.size == 2 }

        vm.onEmptyTrashClick()
        vm.onEmptyTrashConfirm()

        assertEquals(TrashMessage.EmptyFailed(1), vm.awaitMessage())
        assertEquals("Couldn't delete 1 receipt. Try again.", TrashMessage.EmptyFailed(1).text(context.resources))
        assertEquals("Couldn't delete 2 receipts. Try again.", TrashMessage.EmptyFailed(2).text(context.resources))
        assertEquals(listOf(failing), vm.awaitRows { it.size == 1 }.map { it.id })
    }

    @Test
    fun emptyTrash_isNotOfferedWhileTheTrashIsEmpty() {
        val vm = viewModel()
        vm.awaitRows()
        vm.onEmptyTrashClick()
        assertFalse(vm.isEmptyTrashDialogOpen)
    }

    @Test
    fun theDialogIsRestoredFromSavedState() {
        val vm = viewModel(handle = SavedStateHandle(mapOf(TrashViewModel.KEY_EMPTY_TRASH_DIALOG_OPEN to true)))
        assertTrue(vm.isEmptyTrashDialogOpen)
    }

    @Test
    fun aFailingQuery_marksTheDatabaseFailed_andShowsNoRows() {
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override fun observeTrash(): Flow<List<TrashListItem>> = flow { throw SQLiteException("forced") }
        }
        val vm = viewModel(repository(dao))

        val seen = mutableListOf<List<TrashRow>?>()
        runBlocking { withTimeoutOrNull(500) { vm.rows.collect { seen += it } } }

        assertEquals(1, loadFailures.get())
        assertEquals(listOf<List<TrashRow>?>(null), seen.distinct())
    }

    // --- F1: a row's Restore reports the receipt for its "New" mark ---

    @Test
    fun aReceiptAlreadyRestoredElsewhere_isReportedToo() {
        val (id, uuid) = trashedWithUuid()
        val vm = viewModel()
        vm.awaitRows { it.isNotEmpty() }
        runBlocking { repository().restoreFromTrash(id) }
        val reported = CopyOnWriteArrayList<String>()

        vm.onRestore(id) { reported += it }

        assertEquals(TrashMessage.Restored, vm.awaitMessage())
        assertEquals(listOf(uuid), reported)
    }

    @Test
    fun theReport_runsOnTheMainDispatcher_evenAfterTheScreensViewModelWasCleared() {
        val (id, uuid) = trashedWithUuid()
        val main = Executors.newSingleThreadExecutor { Thread(it, "test-main") }
        Dispatchers.resetMain()
        Dispatchers.setMain(main.asCoroutineDispatcher())
        try {
            val gate = CountDownLatch(1)
            val dao = object : DelegatingReceiptDao(database.receiptDao()) {
                override suspend fun restoreFromTrash(id: Long): Int {
                    gate.await(10, TimeUnit.SECONDS)
                    return super.restoreFromTrash(id)
                }
            }
            val repository = repository(dao)
            val store = ViewModelStore()
            val vm = ViewModelProvider.create(
                store,
                viewModelFactory {
                    initializer { TrashViewModel(repository, files, clock, SavedStateHandle(), writeScope, onLoadFailed = {}) }
                },
            )[TrashViewModel::class.java]
            vm.awaitRows { it.isNotEmpty() }
            val reported = CopyOnWriteArrayList<Pair<String, String>>()
            val done = CountDownLatch(1)
            runBlocking(Dispatchers.Main) {
                vm.onRestore(id) {
                    reported += it to Thread.currentThread().name
                    done.countDown()
                }
            }

            // The user leaves the trash before the result arrives.
            runBlocking(Dispatchers.Main) { store.clear() }
            gate.countDown()

            assertTrue(done.await(10, TimeUnit.SECONDS))
            assertEquals(listOf(uuid), reported.map { it.first })
            // The thread's name carries a coroutine suffix in debug mode.
            assertTrue(reported.single().second, reported.single().second.startsWith("test-main"))
            assertTrue(runBlocking { repository.observeTrash().first() }.isEmpty())
        } finally {
            Dispatchers.resetMain()
            Dispatchers.setMain(UnconfinedTestDispatcher())
            main.shutdown()
        }
    }
}
