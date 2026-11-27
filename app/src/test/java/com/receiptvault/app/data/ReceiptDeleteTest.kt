package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.AppContainer
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.filesBelow
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.scannerOutputFile
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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
 * Deleting a receipt removes its rows and every image file (hard constraint 6), in the order marker, status
 * re-check, row, status re-check, directory, marker; an interrupted delete is finished at the next start
 * (docs/plans/step-3-detail-notes-delete.md, section 5).
 *
 * Runs with a plain Application, so the app's own start-up cannot race the markers these tests create.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReceiptDeleteTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val databaseName = "receipt_delete_test.db"
    private val files = ReceiptFiles(context.filesDir, context.cacheDir)

    /** Stands in for AppContainer's "status is FAILED" check. */
    private val failed = AtomicBoolean(false)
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
        clock = Clock.fixed(Instant.parse("2026-11-27T10:00:00Z"), ZoneOffset.UTC),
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

    private suspend fun assertDeleteFails(repo: ReceiptRepository, id: Long) {
        try {
            repo.deleteReceipt(id)
            fail("The delete should have failed")
        } catch (expected: Exception) {
            // Expected.
        }
    }

    /** A new app start on the same database: the container opens it, reaches READY and finishes deletes. */
    private suspend fun startApp(): AppContainer {
        database.close()
        val container = AppContainer(context, databaseName).also { containers += it }
        container.openDatabase()!!.join()
        assertEquals(DatabaseStatus.READY, container.databaseStatus.value)
        database = ReceiptDatabase.build(context, databaseName)
        return container
    }

    @Test
    fun deletesRowsAndEveryFile_keepsOtherReceiptByteIdentical_leavesNoMarker() = runTest {
        val doomed = saveReceipt(pages = 3)
        val kept = saveReceipt(pages = 2)
        val keptBytes = bytesBelow(files.receiptDir(kept.uuid))

        repository().deleteReceipt(doomed.id)

        assertCompletelyGone(doomed)
        assertFalse(hasMarker(doomed.uuid))
        assertTrue(files.deleteMarkerNames().isEmpty())
        assertIntact(kept)
        assertSameBytes(keptBytes, files.receiptDir(kept.uuid))
        assertEquals(listOf(kept.uuid), database.receiptDao().observeReceiptListOnce().map { it.uuid })
    }

    @Test
    fun unknownId_isANoOp_andDeletingTwiceIsHarmless() = runTest {
        val saved = saveReceipt(pages = 1)
        val repo = repository()

        repo.deleteReceipt(saved.id + 100)
        assertIntact(saved)
        assertFalse(files.pendingDeletesRoot.exists())

        // A double tap: two deletes of the same receipt, serialized by the storage mutex.
        listOf(async { repo.deleteReceipt(saved.id) }, async { repo.deleteReceipt(saved.id) }).awaitAll()
        assertCompletelyGone(saved)
        assertTrue(files.deleteMarkerNames().isEmpty())
    }

    @Test
    fun databaseFailedAtTheStart_touchesNothing() = runTest {
        val saved = saveReceipt(pages = 2)
        failed.set(true)

        try {
            repository().deleteReceipt(saved.id)
            fail("The delete must be refused while the database is FAILED")
        } catch (expected: DatabaseFailedException) {
            // Expected.
        }

        failed.set(false)
        assertIntact(saved)
        assertFalse(files.pendingDeletesRoot.exists())
    }

    @Test
    fun databaseFailedRightBeforeTheRowDelete_keepsRowFilesAndMarker_thenAReadyStartRemovesOnlyTheMarker() = runTest {
        val saved = saveReceipt(pages = 2)
        val bytes = bytesBelow(files.receiptDir(saved.uuid))

        try {
            repository(beforeRowDelete = { failed.set(true) }).deleteReceipt(saved.id)
            fail("The delete must stop once the database is FAILED")
        } catch (expected: DatabaseFailedException) {
            // Expected.
        }

        assertIntact(saved)
        assertTrue("The marker stays", hasMarker(saved.uuid))

        // The next start that reaches READY finds the row: it removes the marker and keeps the receipt.
        failed.set(false)
        startApp()
        assertFalse(hasMarker(saved.uuid))
        assertIntact(saved)
        assertSameBytes(bytes, files.receiptDir(saved.uuid))
    }

    @Test
    fun rowDeleteThrows_keepsMarkerRowAndFiles_thenFinishingRemovesOnlyTheMarker() = runTest {
        val saved = saveReceipt(pages = 2)
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun deleteById(id: Long): Int = throw SQLiteException("forced delete failure")
        }
        val repo = repository(dao)

        assertDeleteFails(repo, saved.id)

        assertIntact(saved)
        assertTrue(hasMarker(saved.uuid))

        repo.finishPendingDeletes()
        assertFalse(hasMarker(saved.uuid))
        assertIntact(saved)
    }

    @Test
    fun rowDeleteThrowsAfterTheRowIsGone_keepsMarker_thenFinishingDeletesDirectoryAndMarker() = runTest {
        val saved = saveReceipt(pages = 3)
        // The outcome is unknown to the app: the row was deleted, but the call reported a failure.
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun deleteById(id: Long): Int {
                real.deleteById(id)
                throw SQLiteException("forced failure after the delete")
            }
        }
        val repo = repository(dao)

        assertDeleteFails(repo, saved.id)

        assertNull(database.findReceiptByUuid(saved.uuid))
        assertTrue("Files stay until a query proves the row is gone", saved.pageFiles.all { it.isFile })
        assertTrue(hasMarker(saved.uuid))

        repo.finishPendingDeletes()
        assertCompletelyGone(saved)
        assertFalse(hasMarker(saved.uuid))
    }

    @Test
    fun rowDeleteReturnsZeroWithTheRowGone_deletesFiles_leavesNoMarker() = runTest {
        val saved = saveReceipt(pages = 2)
        // The row vanished between the lookup and the delete.
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun deleteById(id: Long): Int {
                real.deleteById(id)
                return 0
            }
        }

        repository(dao).deleteReceipt(saved.id)

        assertCompletelyGone(saved)
        assertFalse(hasMarker(saved.uuid))
    }

    @Test
    fun rowDeleteReturnsZeroButTheRowStillExists_keepsEverything() = runTest {
        val saved = saveReceipt(pages = 1)
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun deleteById(id: Long): Int = 0
        }

        assertDeleteFails(repository(dao), saved.id)

        assertIntact(saved)
        assertTrue(hasMarker(saved.uuid))
    }

    @Test
    fun databaseFailedAfterTheRowDelete_keepsFilesAndMarker_thenAReadyStartDeletesBoth() = runTest {
        val saved = saveReceipt(pages = 2)
        val kept = saveReceipt(pages = 1)

        // The row is gone, so the delete counts as done for the user; the files wait for a READY start.
        repository(afterRowDelete = { failed.set(true) }).deleteReceipt(saved.id)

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
        val saved = saveReceipt(pages = 2)

        repository(deleteReceiptDir = { false }).deleteReceipt(saved.id)

        assertNull(database.findReceiptByUuid(saved.uuid))
        assertTrue(saved.pageFiles.all { it.isFile })
        assertTrue(hasMarker(saved.uuid))

        startApp()
        assertCompletelyGone(saved)
        assertFalse(hasMarker(saved.uuid))
    }

    @Test
    fun directoryDeleteThrows_rowGoneAndMarkerKept() = runTest {
        val saved = saveReceipt(pages = 1)

        repository(deleteReceiptDir = { throw IllegalArgumentException("forced invalid path") }).deleteReceipt(saved.id)

        assertNull(database.findReceiptByUuid(saved.uuid))
        assertTrue(saved.pageFiles.all { it.isFile })
        assertTrue(hasMarker(saved.uuid))
    }

    @Test
    fun receiptWhoseDirectoryIsAlreadyMissing_deletesTheRow_andLeavesNoMarker() = runTest {
        // The power-loss case: the row came back, but its files had already been deleted.
        val saved = saveReceipt(pages = 2)
        assertTrue(files.deleteReceiptDir(saved.uuid))

        repository().deleteReceipt(saved.id)

        assertCompletelyGone(saved)
        assertFalse(hasMarker(saved.uuid))
    }

    @Test
    fun invalidStoredUuid_throwsBeforeTouchingAnything() = runTest {
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO receipts (id, uuid, captured_at, captured_utc_offset_min, added_at, source) " +
                "VALUES (42, '../staging', 0, 0, 0, 'scan')",
        )

        assertDeleteFails(repository(), 42)

        assertNotNull(database.receiptDao().findById(42))
        assertFalse(files.pendingDeletesRoot.exists())
    }

    private suspend fun ReceiptDao.observeReceiptListOnce() = observeReceiptList().first()
}
