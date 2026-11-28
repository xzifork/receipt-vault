package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.AppContainer
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.filesBelow
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.scannerOutputFile
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Deleting a receipt permanently removes its rows and every image file (hard constraint 6), in the order marker,
 * status re-check, row, status re-check, directory, marker; an interrupted delete is finished at the next start
 * (docs/plans/step-3-detail-notes-delete.md, section 5). Only a receipt that is still in the trash exactly as the
 * caller saw it is ever deleted (docs/plans/step-3c-trash.md, section 4.3).
 *
 * Runs with a plain Application, so the app's own start-up cannot race the markers these tests create.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReceiptDeleteTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val databaseName = "receipt_delete_test.db"
    private val files = ReceiptFiles(context.filesDir, context.cacheDir)
    private val clock = MutableClock(Instant.parse("2026-11-27T10:00:00Z"))

    /** Stands in for AppContainer's "the database is failed" check. */
    private val failed = java.util.concurrent.atomic.AtomicBoolean(false)
    private lateinit var database: ReceiptDatabase
    private val containers = mutableListOf<AppContainer>()
    private var scanCounter = 0

    @Before
    fun setUp() {
        context.deleteDatabase(databaseName)
        database = ReceiptDatabase.build(context, databaseName)
    }

    @After
    fun tearDown() {
        database.close()
        containers.forEach {
            it.appScope.cancel()
            it.database.close()
        }
    }

    private fun repository(
        dao: ReceiptDao = database.receiptDao(),
        beforeRowDelete: () -> Unit = {},
        afterRowDelete: () -> Unit = {},
        deleteReceiptDir: (String) -> Boolean = files::deleteReceiptDir,
    ) = ReceiptRepository(
        dao = dao,
        files = files,
        contentResolver = context.contentResolver,
        clock = clock,
        isDatabaseFailed = failed::get,
        beforeRowDeleteForTest = beforeRowDelete,
        afterRowDeleteForTest = afterRowDelete,
        deleteReceiptDir = deleteReceiptDir,
    )

    /** A saved receipt, with its row id, uuid and page files. */
    private class Saved(val id: Long, val uuid: String, val pageFiles: List<File>)

    private suspend fun saveReceipt(pages: Int): Saved {
        val uris = (0 until pages).map { scannerOutputFile(context, "scan_${scanCounter++}.jpg", jpegBytes()) }
        val uuid = repository().createReceipt(uris, ReceiptSource.SCAN)
        val id = database.findReceiptByUuid(uuid)!!.id
        val pageFiles = database.pagesOfReceipt(id).map { files.pageFile(uuid, it.fileName) }
        assertEquals(pages, pageFiles.size)
        pageFiles.forEach { assertTrue(it.isFile) }
        return Saved(id, uuid, pageFiles)
    }

    /** Moves [saved] to the trash and returns it as the trash shows it. */
    private suspend fun trash(saved: Saved): TrashedRef {
        clock.advance(Duration.ofMinutes(1))
        assertTrue(repository().moveToTrash(saved.id))
        return TrashedRef(saved.id, database.findReceiptByUuid(saved.uuid)!!.deletedAt!!)
    }

    private suspend fun savedInTrash(pages: Int): Pair<Saved, TrashedRef> = saveReceipt(pages).let { it to trash(it) }

    private fun bytesBelow(dir: File): Map<String, ByteArray> =
        filesBelow(dir).associateWith { File(dir, it).readBytes() }

    private fun assertSameBytes(expected: Map<String, ByteArray>, dir: File) {
        assertEquals(expected.keys, filesBelow(dir).toSet())
        expected.forEach { (name, bytes) -> assertArrayEquals(name, bytes, File(dir, name).readBytes()) }
    }

    /** The receipt's row and page rows are gone, and so is every one of its files and its directory. */
    private fun assertCompletelyGone(saved: Saved) {
        assertNull(database.findReceiptByUuid(saved.uuid))
        assertTrue(database.pagesOfReceipt(saved.id).isEmpty())
        saved.pageFiles.forEach { assertFalse("${it.name} must be deleted", it.exists()) }
        assertFalse(files.receiptDir(saved.uuid).exists())
    }

    /** Row, page rows and files are all still there, unchanged. */
    private fun assertIntact(saved: Saved, db: ReceiptDatabase = database) {
        val row = db.findReceiptByUuid(saved.uuid)
        assertNotNull("The row must still exist", row)
        assertEquals(saved.pageFiles.size, db.pagesOfReceipt(row!!.id).size)
        saved.pageFiles.forEach { assertTrue("${it.name} must still exist", it.isFile) }
    }

    private fun hasMarker(uuid: String) = files.deleteMarker(uuid).exists()

    private fun deletedAtOf(saved: Saved): Long? = database.findReceiptByUuid(saved.uuid)!!.deletedAt

    private suspend fun listUuids() = database.receiptDao().observeReceiptList().first().map { it.uuid }

    private suspend fun trashIds() = database.receiptDao().observeTrash().first().map { it.id }

    /** A new app start on the same database: the container opens it, reaches READY and finishes deletes. */
    private suspend fun startApp(): AppContainer {
        database.close()
        val container = AppContainer(context, databaseName, clock).also { containers += it }
        container.openDatabase()!!.join()
        assertEquals(DatabaseStatus.READY, container.databaseStatus.value)
        database = ReceiptDatabase.build(context, databaseName)
        return container
    }

    private val noChange = ReceiptRepository.PermanentDeleteResult(deleted = 0, skipped = 1, failed = 0)
    private val oneDeleted = ReceiptRepository.PermanentDeleteResult(deleted = 1, skipped = 0, failed = 0)
    private val oneFailed = ReceiptRepository.PermanentDeleteResult(deleted = 0, skipped = 0, failed = 1)

    // --- Step 3's guarantees, now for permanent deletes of receipts in the trash ---

    @Test
    fun deletesRowsAndEveryFile_keepsOtherReceiptsByteIdentical_leavesNoMarker() = runTest {
        val (doomed, ref) = savedInTrash(pages = 3)
        val keptInList = saveReceipt(pages = 2)
        val (keptInTrash, _) = savedInTrash(pages = 1)
        val listBytes = bytesBelow(files.receiptDir(keptInList.uuid))
        val trashBytes = bytesBelow(files.receiptDir(keptInTrash.uuid))

        assertEquals(oneDeleted, repository().deletePermanently(listOf(ref)))

        assertCompletelyGone(doomed)
        assertFalse(hasMarker(doomed.uuid))
        assertTrue(files.deleteMarkerNames().isEmpty())
        assertIntact(keptInList)
        assertSameBytes(listBytes, files.receiptDir(keptInList.uuid))
        assertIntact(keptInTrash)
        assertSameBytes(trashBytes, files.receiptDir(keptInTrash.uuid))
        assertEquals(listOf(keptInList.uuid), listUuids())
        assertEquals(listOf(keptInTrash.id), trashIds())
    }

    @Test
    fun alreadyGone_isSkippedNotAnError_andAConcurrentDoubleDeleteIsHarmless() = runTest {
        val (saved, ref) = savedInTrash(pages = 1)
        val repo = repository()

        assertEquals(noChange, repo.deletePermanently(listOf(TrashedRef(saved.id + 100, ref.deletedAt))))
        assertIntact(saved)
        assertFalse(files.pendingDeletesRoot.exists())

        // A double tap: two deletes of the same receipt, serialized by the storage mutex.
        val results = listOf(
            async { repo.deletePermanently(listOf(ref)) },
            async { repo.deletePermanently(listOf(ref)) },
        ).awaitAll()
        assertEquals(setOf(oneDeleted, noChange), results.toSet())
        assertCompletelyGone(saved)
        assertTrue(files.deleteMarkerNames().isEmpty())
    }

    @Test
    fun databaseFailedAtTheStart_touchesNothing() = runTest {
        val (saved, ref) = savedInTrash(pages = 2)
        failed.set(true)

        try {
            repository().deletePermanently(listOf(ref))
            fail("The delete must be refused while the database is failed")
        } catch (expected: DatabaseFailedException) {
            // Expected.
        }

        failed.set(false)
        assertIntact(saved)
        assertFalse(files.pendingDeletesRoot.exists())
    }

    @Test
    fun databaseFailedRightBeforeTheRowDelete_keepsRowFilesAndMarker_thenAReadyStartRemovesOnlyTheMarker() = runTest {
        val (saved, ref) = savedInTrash(pages = 2)
        val bytes = bytesBelow(files.receiptDir(saved.uuid))

        try {
            repository(beforeRowDelete = { failed.set(true) }).deletePermanently(listOf(ref))
            fail("The delete must stop once the database is failed")
        } catch (expected: DatabaseFailedException) {
            // Expected.
        }

        assertIntact(saved)
        assertTrue("The marker stays", hasMarker(saved.uuid))

        // The next start that reaches READY finds the row: it removes the marker and keeps the receipt in the trash.
        failed.set(false)
        startApp()
        assertFalse(hasMarker(saved.uuid))
        assertIntact(saved)
        assertSameBytes(bytes, files.receiptDir(saved.uuid))
        assertEquals(ref.deletedAt, deletedAtOf(saved))
    }

    @Test
    fun rowDeleteThrows_keepsMarkerRowAndFiles_countsAFailure_thenFinishingRemovesOnlyTheMarker() = runTest {
        val (saved, ref) = savedInTrash(pages = 2)
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun deleteIfTrashedAt(id: Long, deletedAt: Long): Int =
                throw SQLiteException("forced delete failure")
        }
        val repo = repository(dao)

        assertEquals(oneFailed, repo.deletePermanently(listOf(ref)))

        assertIntact(saved)
        assertTrue(hasMarker(saved.uuid))

        repo.finishPendingDeletes()
        assertFalse(hasMarker(saved.uuid))
        assertIntact(saved)
        assertEquals(listOf(saved.id), trashIds())
    }

    @Test
    fun rowDeleteThrowsAfterTheRowIsGone_keepsMarker_thenFinishingDeletesDirectoryAndMarker() = runTest {
        val (saved, ref) = savedInTrash(pages = 3)
        // The outcome is unknown to the app: the row was deleted, but the call reported a failure.
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun deleteIfTrashedAt(id: Long, deletedAt: Long): Int {
                real.deleteIfTrashedAt(id, deletedAt)
                throw SQLiteException("forced failure after the delete")
            }
        }
        val repo = repository(dao)

        assertEquals(oneFailed, repo.deletePermanently(listOf(ref)))

        assertNull(database.findReceiptByUuid(saved.uuid))
        assertTrue("Files stay until a query proves the row is gone", saved.pageFiles.all { it.isFile })
        assertTrue(hasMarker(saved.uuid))

        repo.finishPendingDeletes()
        assertCompletelyGone(saved)
        assertFalse(hasMarker(saved.uuid))
    }

    @Test
    fun rowDeleteReturnsZeroWithTheRowGone_deletesFiles_leavesNoMarker() = runTest {
        val (saved, ref) = savedInTrash(pages = 2)
        // The row vanished between the lookup and the delete.
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun deleteIfTrashedAt(id: Long, deletedAt: Long): Int {
                real.deleteIfTrashedAt(id, deletedAt)
                return 0
            }
        }

        assertEquals(oneDeleted, repository(dao).deletePermanently(listOf(ref)))

        assertCompletelyGone(saved)
        assertFalse(hasMarker(saved.uuid))
    }

    @Test
    fun databaseFailedAfterTheRowDelete_keepsFilesAndMarker_thenAReadyStartDeletesBoth() = runTest {
        val (saved, ref) = savedInTrash(pages = 2)
        val kept = saveReceipt(pages = 1)

        // The row is gone, so the delete counts as done; the files wait for a READY start.
        assertEquals(oneDeleted, repository(afterRowDelete = { failed.set(true) }).deletePermanently(listOf(ref)))

        assertNull(database.findReceiptByUuid(saved.uuid))
        assertTrue(saved.pageFiles.all { it.isFile })
        assertTrue(hasMarker(saved.uuid))

        failed.set(false)
        startApp()
        assertCompletelyGone(saved)
        assertFalse(hasMarker(saved.uuid))
        assertIntact(kept)
    }

    @Test
    fun directoryDeleteFails_rowGoneAndMarkerKept_thenAFreshStartDeletesDirectoryAndMarker() = runTest {
        val (saved, ref) = savedInTrash(pages = 2)

        assertEquals(oneDeleted, repository(deleteReceiptDir = { false }).deletePermanently(listOf(ref)))

        assertNull(database.findReceiptByUuid(saved.uuid))
        assertTrue(saved.pageFiles.all { it.isFile })
        assertTrue(hasMarker(saved.uuid))

        startApp()
        assertCompletelyGone(saved)
        assertFalse(hasMarker(saved.uuid))
    }

    @Test
    fun directoryDeleteThrows_rowGoneAndMarkerKept() = runTest {
        val (saved, ref) = savedInTrash(pages = 1)

        repository(deleteReceiptDir = { throw IllegalArgumentException("forced invalid path") })
            .deletePermanently(listOf(ref))

        assertNull(database.findReceiptByUuid(saved.uuid))
        assertTrue(saved.pageFiles.all { it.isFile })
        assertTrue(hasMarker(saved.uuid))
    }

    @Test
    fun receiptWhoseDirectoryIsAlreadyMissing_deletesTheRow_andLeavesNoMarker() = runTest {
        // The power-loss case: the row came back (in the trash), but its files had already been deleted.
        val (saved, ref) = savedInTrash(pages = 2)
        assertTrue(files.deleteReceiptDir(saved.uuid))

        assertEquals(oneDeleted, repository().deletePermanently(listOf(ref)))

        assertCompletelyGone(saved)
        assertFalse(hasMarker(saved.uuid))
    }

    @Test
    fun invalidStoredUuid_failsBeforeTouchingAnything() = runTest {
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO receipts (id, uuid, captured_at, captured_utc_offset_min, added_at, source, deleted_at) " +
                "VALUES (42, '../staging', 0, 0, 0, 'scan', 5)",
        )

        assertEquals(oneFailed, repository().deletePermanently(listOf(TrashedRef(42, 5))))

        assertNotNull(database.receiptDao().findById(42))
        assertFalse(files.pendingDeletesRoot.exists())
    }

    // --- Only a receipt still in the trash, exactly as the caller saw it, is ever deleted ---

    @Test
    fun aReceiptOutsideTheTrash_isNeverDeleted() = runTest {
        val neverTrashed = saveReceipt(pages = 2)
        val (restored, ref) = savedInTrash(pages = 1)
        assertEquals(ReceiptRepository.RestoreResult.RESTORED, repository().restoreFromTrash(restored.id))
        val repo = repository()

        // Whatever deleted_at the caller claims, a receipt outside the trash is skipped.
        val result = repo.deletePermanently(
            listOf(TrashedRef(neverTrashed.id, 0), TrashedRef(neverTrashed.id, clock.millis()), ref),
        )

        assertEquals(ReceiptRepository.PermanentDeleteResult(deleted = 0, skipped = 3, failed = 0), result)
        assertIntact(neverTrashed)
        assertIntact(restored)
        assertEquals(setOf(neverTrashed.uuid, restored.uuid), listUuids().toSet())
        assertTrue(files.deleteMarkerNames().isEmpty())
    }

    @Test
    fun aStaleDeletedAt_isSkipped() = runTest {
        val (saved, ref) = savedInTrash(pages = 1)

        assertEquals(noChange, repository().deletePermanently(listOf(ref.copy(deletedAt = ref.deletedAt - 1))))

        assertIntact(saved)
        assertEquals(listOf(saved.id), trashIds())
    }

    @Test
    fun restoredBetweenTheCheckAndTheRowDelete_keepsTheReceiptWithEveryFile_backInTheList() = runTest {
        val (saved, ref) = savedInTrash(pages = 2)
        val bytes = bytesBelow(files.receiptDir(saved.uuid))
        val restoringRepo = repository()
        val repo = repository(
            beforeRowDelete = { runBlocking { assertEquals(ReceiptRepository.RestoreResult.RESTORED, restoringRepo.restoreFromTrash(saved.id)) } },
        )

        assertEquals(noChange, repo.deletePermanently(listOf(ref)))

        assertIntact(saved)
        assertSameBytes(bytes, files.receiptDir(saved.uuid))
        assertNull(deletedAtOf(saved))
        assertEquals(listOf(saved.uuid), listUuids())
        assertFalse("No marker is left", hasMarker(saved.uuid))
    }

    @Test
    fun restoredAndMovedToTheTrashAgainWithANewTime_isSkipped() = runTest {
        val (saved, ref) = savedInTrash(pages = 1)
        val repo = repository()
        repo.restoreFromTrash(saved.id)
        // The clock moves past the trash-time floor, so the second move gets a new deleted_at (section 4.3).
        clock.advance(Duration.ofHours(1))
        assertTrue(repo.moveToTrash(saved.id))
        assertTrue(deletedAtOf(saved)!! > ref.deletedAt)

        assertEquals(noChange, repo.deletePermanently(listOf(ref)))

        assertIntact(saved)
        assertEquals(listOf(saved.id), trashIds())
    }

    @Test
    fun restoredAndMovedAgainBetweenTheCheckAndTheRowDelete_isSkippedWithItsFiles() = runTest {
        val (saved, ref) = savedInTrash(pages = 1)
        val other = repository()
        val repo = repository(
            beforeRowDelete = {
                runBlocking {
                    other.restoreFromTrash(saved.id)
                    clock.advance(Duration.ofHours(1))
                    other.moveToTrash(saved.id)
                }
            },
        )

        assertEquals(noChange, repo.deletePermanently(listOf(ref)))

        assertIntact(saved)
        assertEquals(listOf(saved.id), trashIds())
        assertFalse(hasMarker(saved.uuid))
    }

    @Test
    fun aBatchWithOneFailingTarget_deletesTheOthers_andKeepsTheFailedOneInTheTrash() = runTest {
        val (first, firstRef) = savedInTrash(pages = 1)
        val (failing, failingRef) = savedInTrash(pages = 2)
        val (third, thirdRef) = savedInTrash(pages = 1)
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun deleteIfTrashedAt(id: Long, deletedAt: Long): Int =
                if (id == failing.id) throw SQLiteException("forced failure") else real.deleteIfTrashedAt(id, deletedAt)
        }
        val repo = repository(dao)

        val result = repo.deletePermanently(listOf(firstRef, failingRef, thirdRef))

        assertEquals(ReceiptRepository.PermanentDeleteResult(deleted = 2, skipped = 0, failed = 1), result)
        assertCompletelyGone(first)
        assertCompletelyGone(third)
        assertIntact(failing)
        repo.finishPendingDeletes()
        assertEquals(listOf(failing.id), trashIds())
        assertEquals(failingRef.deletedAt, deletedAtOf(failing))
    }
}
