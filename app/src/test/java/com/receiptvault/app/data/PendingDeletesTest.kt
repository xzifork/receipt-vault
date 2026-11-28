package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.AppContainer
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Finishing interrupted deletes at app start is not a sweep: it only acts on receipts with a delete marker (the user
 * confirmed the delete), deletes files only right after a successful query proves the row is gone and only while
 * the database status is not FAILED, and runs only once the status is READY.
 *
 * Runs with a plain Application, so the app's own start-up cannot race the markers these tests create.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class PendingDeletesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val databaseName = "pending_deletes_test.db"
    private val files = ReceiptFiles(context.filesDir, context.cacheDir)
    private val failed = AtomicBoolean(false)
    private lateinit var database: ReceiptDatabase
    private val containers = mutableListOf<AppContainer>()

    /** Receipt directories with no row, as left by an interrupted delete (or by a crash during a save). */
    private val rowlessUuid = "3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69"
    private val secondRowlessUuid = "7b1e4d2c-9a8f-4e6d-b5c4-3a2b1c0d9e8f"
    private val pageName = "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.jpg"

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

    private fun repository(dao: ReceiptDao = database.receiptDao()) = ReceiptRepository(
        dao = dao,
        files = files,
        contentResolver = context.contentResolver,
        clock = Clock.fixed(Instant.parse("2026-11-27T10:00:00Z"), ZoneOffset.UTC),
        isDatabaseFailed = failed::get,
    )

    private fun rowlessReceiptDir(uuid: String): File =
        files.pageFile(uuid, pageName).apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3))
        }.parentFile!!

    private suspend fun savedReceiptUuid(): String =
        repository().createReceipt(listOf(scannerOutputFile(context, "scan.jpg", jpegBytes())), ReceiptSource.SCAN)

    private fun hasMarker(uuid: String) = files.deleteMarker(uuid).exists()

    @Test
    fun markerWithAnExistingRow_removesOnlyTheMarker_andKeepsTheReceipt() = runTest {
        val uuid = savedReceiptUuid()
        val pageFile = files.receiptDir(uuid).listFiles()!!.single()
        val bytes = pageFile.readBytes()
        files.writeDeleteMarker(uuid)

        repository().finishPendingDeletes()

        assertFalse(hasMarker(uuid))
        assertNotNull(database.findReceiptByUuid(uuid))
        assertArrayEquals(bytes, pageFile.readBytes())
    }

    @Test
    fun markerOfATrashedReceiptWhoseRowExists_removesOnlyTheMarker_andKeepsItInTheTrashWithItsFiles() = runTest {
        // For example a permanent delete that stopped before its row delete, or a receipt restored and moved to the
        // trash again before it.
        val uuid = savedReceiptUuid()
        val id = database.findReceiptByUuid(uuid)!!.id
        assertTrue(repository().moveToTrash(id))
        val deletedAt = database.findReceiptByUuid(uuid)!!.deletedAt
        val pageFile = files.receiptDir(uuid).listFiles()!!.single()
        val bytes = pageFile.readBytes()
        files.writeDeleteMarker(uuid)

        repository().finishPendingDeletes()

        assertFalse(hasMarker(uuid))
        assertEquals(deletedAt, database.findReceiptByUuid(uuid)!!.deletedAt)
        assertEquals(listOf(id), repository().observeTrash().first().map { it.id })
        assertArrayEquals(bytes, pageFile.readBytes())
    }

    @Test
    fun markerWithoutARow_deletesTheDirectoryAndTheMarker() = runTest {
        val dir = rowlessReceiptDir(rowlessUuid)
        files.writeDeleteMarker(rowlessUuid)

        repository().finishPendingDeletes()

        assertFalse(dir.exists())
        assertFalse(hasMarker(rowlessUuid))
    }

    @Test
    fun markerWithoutARowOrADirectory_removesTheMarker() = runTest {
        files.writeDeleteMarker(rowlessUuid)

        repository().finishPendingDeletes()

        assertFalse(hasMarker(rowlessUuid))
    }

    @Test
    fun queryFails_deletesNothing_andKeepsEveryMarker() = runTest {
        val dir = rowlessReceiptDir(rowlessUuid)
        val secondDir = rowlessReceiptDir(secondRowlessUuid)
        files.writeDeleteMarker(rowlessUuid)
        files.writeDeleteMarker(secondRowlessUuid)
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun countByUuid(uuid: String): Int = throw SQLiteException("forced query failure")
        }

        repository(dao).finishPendingDeletes()

        assertTrue(dir.isDirectory)
        assertTrue(secondDir.isDirectory)
        assertTrue(hasMarker(rowlessUuid))
        assertTrue(hasMarker(secondRowlessUuid))
    }

    @Test
    fun statusBecomesFailedBetweenTheNoRowQueryAndTheDirectoryDelete_keepsDirectoryAndMarker() = runTest {
        val dir = rowlessReceiptDir(rowlessUuid)
        val secondDir = rowlessReceiptDir(secondRowlessUuid)
        files.writeDeleteMarker(rowlessUuid)
        files.writeDeleteMarker(secondRowlessUuid)
        // The query succeeds ("no row"), then corruption is reported before the files are touched.
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun countByUuid(uuid: String): Int = real.countByUuid(uuid).also { failed.set(true) }
        }

        repository(dao).finishPendingDeletes()

        assertTrue(dir.isDirectory)
        assertTrue(secondDir.isDirectory)
        assertTrue(hasMarker(rowlessUuid))
        assertTrue(hasMarker(secondRowlessUuid))
    }

    @Test
    fun statusFailed_deletesNothing() = runTest {
        val dir = rowlessReceiptDir(rowlessUuid)
        files.writeDeleteMarker(rowlessUuid)
        failed.set(true)

        repository().finishPendingDeletes()

        assertTrue(dir.isDirectory)
        assertTrue(hasMarker(rowlessUuid))
    }

    @Test
    fun invalidMarkerNames_areLeftAlone_andValidMarkersAreStillFinished() = runTest {
        val dir = rowlessReceiptDir(rowlessUuid)
        files.writeDeleteMarker(rowlessUuid)
        val upper = rowlessUuid.uppercase()
        // A directory that an invalid marker name would point at, if names were not checked.
        val other = File(files.receiptsRoot, upper).apply { mkdirs() }
        val invalid = listOf("not-a-uuid", upper, "1-1-1-1-1").map { File(files.pendingDeletesRoot, it) }
        invalid.forEach { it.writeBytes(ByteArray(0)) }

        repository().finishPendingDeletes()

        invalid.forEach { assertTrue("${it.name} must be left alone", it.exists()) }
        assertTrue(other.isDirectory)
        assertFalse(dir.exists())
        assertFalse(hasMarker(rowlessUuid))
    }

    @Test
    fun anUnreferencedReceiptDirectoryWithoutAMarker_isNeverDeleted() = runTest {
        // Sweep guard: only directories the user confirmed for deletion may go.
        val withMarker = rowlessReceiptDir(rowlessUuid)
        files.writeDeleteMarker(rowlessUuid)
        val withoutMarker = rowlessReceiptDir(secondRowlessUuid)

        repository().finishPendingDeletes()

        assertFalse(withMarker.exists())
        assertTrue("An unreferenced directory without a marker must not be deleted", withoutMarker.isDirectory)
        assertArrayEquals(byteArrayOf(1, 2, 3), File(withoutMarker, pageName).readBytes())
    }

    @Test
    fun appStart_finishesDeletesOnlyOnceTheDatabaseIsReady() {
        val dir = rowlessReceiptDir(rowlessUuid)
        files.writeDeleteMarker(rowlessUuid)
        database.close()

        // OPENING: creating the container (as at every app start) touches nothing.
        val container = AppContainer(context, databaseName).also { containers += it }
        assertEquals(DatabaseStatus.OPENING, container.databaseStatus.value)
        assertTrue(dir.isDirectory)
        assertTrue(hasMarker(rowlessUuid))

        // READY: the interrupted delete is finished.
        runBlocking { withTimeout(10_000) { container.openDatabase()!!.join() } }
        assertEquals(DatabaseStatus.READY, container.databaseStatus.value)
        assertFalse(dir.exists())
        assertFalse(hasMarker(rowlessUuid))
        database = ReceiptDatabase.build(context, databaseName)
    }

    @Test
    fun appStart_withADatabaseThatCannotOpen_deletesNothing() {
        val dir = rowlessReceiptDir(rowlessUuid)
        files.writeDeleteMarker(rowlessUuid)
        // A database left by a newer build: Room cannot open it, so the status becomes FAILED.
        database.openHelper.writableDatabase
        database.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath(databaseName).path, null, SQLiteDatabase.OPEN_READWRITE)
            .use { it.version = 99 }

        val container = AppContainer(context, databaseName).also { containers += it }
        runBlocking { withTimeout(10_000) { container.openDatabase()!!.join() } }

        assertEquals(DatabaseStatus.FAILED, container.databaseStatus.value)
        assertTrue(dir.isDirectory)
        assertTrue(hasMarker(rowlessUuid))
        // Room never got to open it; reopen a fresh test database for tearDown.
        context.deleteDatabase(databaseName)
        database = ReceiptDatabase.build(context, databaseName)
    }

    @Test
    fun appStart_markerOfAnExistingReceipt_keepsTheReceiptVisible() {
        val uuid = runBlocking { savedReceiptUuid() }
        files.writeDeleteMarker(uuid)
        database.close()

        val container = AppContainer(context, databaseName).also { containers += it }
        runBlocking { withTimeout(10_000) { container.openDatabase()!!.join() } }

        assertFalse(hasMarker(uuid))
        val list = runBlocking { container.receiptRepository.observeReceiptList().first() }
        assertEquals(listOf(uuid), list.map { it.uuid })
        assertTrue(files.receiptDir(uuid).isDirectory)
        database = ReceiptDatabase.build(context, databaseName)
        assertNull(database.findReceiptByUuid(rowlessUuid))
    }
}
