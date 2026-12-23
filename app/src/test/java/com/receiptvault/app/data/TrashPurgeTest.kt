package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.AppContainer
import com.receiptvault.app.MainActivity
import com.receiptvault.app.ReceiptVaultApp
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.installV1Fixture
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.readOnlyRows
import com.receiptvault.app.testutil.scannerOutputFile
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The 30-day rule: at start-up, after READY and after finishing interrupted deletes, every receipt that has been in the
 * trash for at least 30 days is deleted permanently with every file; a receipt outside the trash, or restored after the
 * candidates were read, never is; and nothing is purged in the start that needed a safety copy.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class TrashPurgeTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val databaseName = "trash_purge_test.db"
    private val files = ReceiptFiles(context.filesDir, context.cacheDir)
    private val start = Instant.parse("2026-10-01T09:00:00Z")
    private val clock = MutableClock(start)
    private val failed = AtomicBoolean(false)
    private lateinit var database: ReceiptDatabase
    private val containers = mutableListOf<AppContainer>()
    private var counter = 0

    @Before
    fun setUp() {
        context.deleteDatabase(databaseName)
        File(context.filesDir, DatabaseBackup.BACKUPS_DIR).deleteRecursively()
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
        afterCandidates: (List<TrashedRef>) -> Unit = {},
        deleteReceiptDir: (String) -> Boolean = files::deleteReceiptDir,
    ) = ReceiptRepository(
        dao = dao,
        files = files,
        contentResolver = context.contentResolver,
        clock = clock,
        isDatabaseFailed = failed::get,
        beforeRowDeleteForTest = beforeRowDelete,
        afterPurgeCandidatesForTest = afterCandidates,
        deleteReceiptDir = deleteReceiptDir,
    )

    private class Saved(val id: Long, val uuid: String, val pageFiles: List<File>)

    private suspend fun save(pages: Int = 1): Saved {
        val uris = (0 until pages).map { scannerOutputFile(context, "purge_${counter++}.jpg", jpegBytes()) }
        val uuid = repository().createReceipt(uris, ReceiptSource.SCAN)
        val id = database.findReceiptByUuid(uuid)!!.id
        return Saved(id, uuid, database.pagesOfReceipt(id).map { files.pageFile(uuid, it.fileName) })
    }

    /** A receipt moved to the trash at the clock's current time. */
    private suspend fun savedAndTrashed(pages: Int = 1): Saved = save(pages).also {
        assertTrue(repository().moveToTrash(it.id))
    }

    private fun deletedAt(saved: Saved): Long = database.findReceiptByUuid(saved.uuid)!!.deletedAt!!

    private fun assertGone(saved: Saved) {
        assertNull(database.findReceiptByUuid(saved.uuid))
        saved.pageFiles.forEach { assertFalse("${it.name} must be deleted", it.exists()) }
        assertFalse(files.receiptDir(saved.uuid).exists())
    }

    private fun assertKept(saved: Saved) {
        assertNotNull(database.findReceiptByUuid(saved.uuid))
        saved.pageFiles.forEach { assertTrue("${it.name} must still exist", it.isFile) }
    }

    @Test
    fun theThirtyDayBoundary() = runTest {
        val exactly = savedAndTrashed(pages = 2)
        clock.advance(Duration.ofMillis(1))
        val oneMsLater = savedAndTrashed()
        clock.advance(Duration.ofMillis(1))
        val twoMsLater = savedAndTrashed()
        // Now: 30 days + 1 ms after the first move, exactly 30 days after the second, 30 days − 1 ms after the third.
        clock.now = Instant.ofEpochMilli(deletedAt(exactly)).plus(Duration.ofDays(30)).plusMillis(1)

        val result = repository().purgeExpiredTrash()

        assertEquals(ReceiptRepository.PermanentDeleteResult(deleted = 2, skipped = 0, failed = 0), result)
        assertGone(exactly)
        assertGone(oneMsLater)
        assertKept(twoMsLater)
        assertTrue(files.deleteMarkerNames().isEmpty())
    }

    @Test
    fun receiptsOutsideTheTrash_areKept_howeverOld() = runTest {
        val old = save(pages = 2)
        clock.advance(Duration.ofDays(3 * 365))
        val trashed = savedAndTrashed()
        clock.advance(Duration.ofDays(31))

        repository().purgeExpiredTrash()

        assertKept(old)
        assertGone(trashed)
        assertEquals(listOf(old.uuid), repository().observeReceiptList().first().map { it.uuid })
    }

    @Test
    fun aDeletedAtInTheFuture_isKept() = runTest {
        // Moved while the clock was a year ahead; the clock is correct again at the purge.
        clock.advance(Duration.ofDays(365))
        val trashed = savedAndTrashed()
        clock.now = start.plus(Duration.ofDays(60))

        repository().purgeExpiredTrash()

        assertKept(trashed)
    }

    @Test
    fun restoredBetweenTheCandidateQueryAndTheDelete_isKeptWithEveryFile() = runTest {
        val trashed = savedAndTrashed(pages = 3)
        clock.advance(Duration.ofDays(31))
        val other = repository()

        val result = repository(
            afterCandidates = { candidates ->
                assertEquals(listOf(trashed.id), candidates.map { it.id })
                runBlocking { other.restoreFromTrash(trashed.id) }
            },
        ).purgeExpiredTrash()

        assertEquals(ReceiptRepository.PermanentDeleteResult(deleted = 0, skipped = 1, failed = 0), result)
        assertKept(trashed)
        assertEquals(listOf(trashed.uuid), repository().observeReceiptList().first().map { it.uuid })
        assertTrue(files.deleteMarkerNames().isEmpty())
    }

    @Test
    fun restoredAndMovedToTheTrashAgain_isKept() = runTest {
        val trashed = savedAndTrashed()
        clock.advance(Duration.ofDays(31))
        val other = repository()

        repository(
            afterCandidates = {
                runBlocking {
                    other.restoreFromTrash(trashed.id)
                    // The clock moved on, so the new move gets a new deleted_at.
                    other.moveToTrash(trashed.id)
                }
            },
        ).purgeExpiredTrash()

        assertKept(trashed)
        assertEquals(clock.millis(), deletedAt(trashed))
    }

    @Test
    fun aFailedDatabaseDuringThePurge_stopsIt_andKeepsTheRest() = runTest {
        val first = savedAndTrashed()
        clock.advance(Duration.ofMinutes(1))
        val second = savedAndTrashed()
        clock.advance(Duration.ofMinutes(1))
        val third = savedAndTrashed()
        clock.advance(Duration.ofDays(40))
        val deletes = AtomicInteger()

        assertThrows(DatabaseFailedException::class.java) {
            runBlocking {
                repository(beforeRowDelete = { if (deletes.incrementAndGet() == 2) failed.set(true) }).purgeExpiredTrash()
            }
        }

        assertGone(first)
        assertKept(second)
        assertKept(third)
    }

    @Test
    fun aFailingCandidateQuery_deletesNothing() = runTest {
        val trashed = savedAndTrashed()
        clock.advance(Duration.ofDays(31))
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun findTrashedUpTo(cutoff: Long): List<TrashedRef> = throw SQLiteException("forced")
        }

        assertThrows(SQLiteException::class.java) { runBlocking { repository(dao).purgeExpiredTrash() } }

        assertKept(trashed)
        assertFalse(files.pendingDeletesRoot.exists())
    }

    @Test
    fun aFailingDirectoryDelete_keepsItsMarker_purgesTheNext_andIsFinishedAtTheNextStart() = runTest {
        val stuck = savedAndTrashed(pages = 2)
        clock.advance(Duration.ofMinutes(1))
        val next = savedAndTrashed()
        clock.advance(Duration.ofDays(31))

        val result = repository(
            deleteReceiptDir = { uuid -> if (uuid == stuck.uuid) false else files.deleteReceiptDir(uuid) },
        ).purgeExpiredTrash()

        assertEquals(ReceiptRepository.PermanentDeleteResult(deleted = 2, skipped = 0, failed = 0), result)
        assertNull(database.findReceiptByUuid(stuck.uuid))
        assertTrue(stuck.pageFiles.all { it.isFile })
        assertTrue(files.deleteMarker(stuck.uuid).exists())
        assertGone(next)

        repository().finishPendingDeletes()
        assertGone(stuck)
        assertFalse(files.deleteMarker(stuck.uuid).exists())
    }

    @Test
    fun severalExpiredReceipts_areAllDeleted() = runTest {
        val trashed = (1..4).map { savedAndTrashed(pages = it).also { clock.advance(Duration.ofHours(5)) } }
        clock.advance(Duration.ofDays(30))

        val result = repository().purgeExpiredTrash()

        assertEquals(4, result.deleted)
        trashed.forEach { assertGone(it) }
        assertTrue(repository().observeTrash().first().isEmpty())
    }

    @Test
    fun aTimeZoneChangeBetweenTheMoveAndThePurge_changesNothing() = runTest {
        val berlinClock = MutableClock(start, ZoneId.of("Europe/Berlin"))
        val berlinRepo = ReceiptRepository(
            database.receiptDao(), files, context.contentResolver, berlinClock, isDatabaseFailed = failed::get,
        )
        val uris = listOf(scannerOutputFile(context, "tz.jpg", jpegBytes()))
        val uuid = berlinRepo.createReceipt(uris, ReceiptSource.SCAN)
        val id = database.findReceiptByUuid(uuid)!!.id
        berlinRepo.moveToTrash(id)
        val movedAt = database.findReceiptByUuid(uuid)!!.deletedAt!!

        fun losAngelesRepo(at: Instant) = ReceiptRepository(
            database.receiptDao(), files, context.contentResolver,
            MutableClock(at, ZoneId.of("America/Los_Angeles")), isDatabaseFailed = failed::get,
        )
        val thirtyDays = Instant.ofEpochMilli(movedAt).plus(Duration.ofDays(30))

        losAngelesRepo(thirtyDays.minusMillis(1)).purgeExpiredTrash()
        assertNotNull(database.findReceiptByUuid(uuid))

        losAngelesRepo(thirtyDays).purgeExpiredTrash()
        assertNull(database.findReceiptByUuid(uuid))
    }

    // --- The start path ---

    /** Records the order of the start-up work through the DAO calls it makes. */
    private class RecordingDao(real: ReceiptDao, val calls: MutableList<String>) : DelegatingReceiptDao(real) {
        override suspend fun countByUuid(uuid: String): Int = super.countByUuid(uuid).also { calls += "countByUuid" }

        override suspend fun findTrashedUpTo(cutoff: Long): List<TrashedRef> =
            super.findTrashedUpTo(cutoff).also { calls += "findTrashedUpTo" }
    }

    @Test
    fun atStartUp_thePurgeRunsAfterReadyAndAfterFinishingInterruptedDeletes() = runTest {
        val expired = savedAndTrashed(pages = 2)
        clock.advance(Duration.ofDays(29))
        val recent = savedAndTrashed()
        clock.advance(Duration.ofDays(2))
        // An interrupted delete for finishPendingDeletes to finish: a marker and a directory without a row.
        val rowless = "3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69"
        files.pageFile(rowless, "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.jpg").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(1))
        }
        files.writeDeleteMarker(rowless)
        database.close()

        val calls = Collections.synchronizedList(mutableListOf<String>())
        val container = AppContainer(context, databaseName, clock, wrapDao = { RecordingDao(it, calls) })
            .also { containers += it }
        assertEquals(DatabaseStatus.OPENING, container.databaseStatus.value)
        assertTrue("Nothing runs before the open", calls.isEmpty())
        container.openDatabase()!!.join()

        assertEquals(DatabaseStatus.READY, container.databaseStatus.value)
        assertEquals(listOf("countByUuid", "findTrashedUpTo"), calls.filter { it == "countByUuid" || it == "findTrashedUpTo" }.distinct())
        assertTrue(calls.indexOf("countByUuid") < calls.indexOf("findTrashedUpTo"))
        database = ReceiptDatabase.build(context, databaseName)
        assertGone(expired)
        assertKept(recent)
        assertFalse(files.receiptDir(rowless).exists())
    }

    @Test
    fun atStartUp_withADatabaseThatCannotOpen_nothingIsPurged() = runTest {
        val expired = savedAndTrashed(pages = 2)
        clock.advance(Duration.ofDays(31))
        database.openHelper.writableDatabase.version = ReceiptDatabase.VERSION + 1
        database.close()

        val container = AppContainer(context, databaseName, clock).also { containers += it }
        container.openDatabase()!!.join()

        assertEquals(DatabaseStatus.FAILED, container.databaseStatus.value)
        expired.pageFiles.forEach { assertTrue(it.isFile) }
        // Reopen a usable test database for tearDown.
        context.deleteDatabase(databaseName)
        database = ReceiptDatabase.build(context, databaseName)
    }

    @Test
    fun notInTheStartThatUpgraded_evenIfAFaultyMigrationPutEveryReceiptInTheTrash() = runTest {
        database.close()
        context.deleteDatabase(databaseName)
        val file = installV1Fixture(context, databaseName)
        // Every page of the version-1 file gets its image file.
        val pages = readOnlyRows(
            file,
            "SELECT r.uuid, p.file_name FROM receipt_pages p JOIN receipts r ON r.id = p.receipt_id",
        ).map { (uuid, name) ->
            files.pageFile(uuid as String, name as String).apply {
                parentFile!!.mkdirs()
                writeBytes(jpegBytes())
            }
        }
        assertEquals(9, pages.size)
        // An interrupted delete, which is not finished in that start either.
        val rowless = "3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69"
        val rowlessDir = files.pageFile(rowless, "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.jpg").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(1))
        }.parentFile!!
        files.writeDeleteMarker(rowless)
        val thirtyOneDaysAgo = clock.millis() - Duration.ofDays(31).toMillis()
        val faulty = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                ReceiptDatabase.MIGRATION_1_2.migrate(db)
                db.execSQL("UPDATE receipts SET deleted_at = $thirtyOneDaysAgo")
            }
        }

        val upgrading = AppContainer(
            context,
            databaseName,
            clock,
            buildDatabase = { c, n, hooks ->
                ReceiptDatabase.build(c, n, hooks, migrations = arrayOf(faulty, ReceiptDatabase.MIGRATION_2_3, ReceiptDatabase.MIGRATION_3_4))
            },
        ).also { containers += it }
        upgrading.openDatabase()!!.join()

        assertEquals(DatabaseStatus.READY, upgrading.databaseStatus.value)
        assertEquals("The damage is visible: every receipt is in the trash", 5, upgrading.receiptRepository.observeTrash().first().size)
        pages.forEach { assertTrue("${it.name} must still exist after the upgrading start", it.isFile) }
        assertTrue(rowlessDir.isDirectory)
        assertTrue(files.deleteMarker(rowless).exists())
        upgrading.appScope.cancel()
        upgrading.database.close()
        containers -= upgrading

        // The next start (no copy needed any more) purges them and finishes the interrupted delete.
        val next = AppContainer(context, databaseName, clock).also { containers += it }
        next.openDatabase()!!.join()
        assertEquals(DatabaseStatus.READY, next.databaseStatus.value)
        assertTrue(next.receiptRepository.observeTrash().first().isEmpty())
        pages.forEach { assertFalse(it.exists()) }
        assertFalse(rowlessDir.exists())
        database = ReceiptDatabase.build(context, databaseName)
    }
}

/**
 * The real start path (as in DatabaseOpenFailureTest): an Application that prepares trashed receipts with their files
 * before the app's own container is created; MainActivity's first start then opens the database and purges (since step
 * 4c the start-up work runs when the app's screen is first created, not when the application is created).
 */
@RunWith(AndroidJUnit4::class)
@Config(application = TrashPurgeStartTest.PreparedApp::class)
class TrashPurgeStartTest {

    class PreparedApp : ReceiptVaultApp() {
        override fun onCreate() {
            prepare(this)
            super.onCreate()
        }

        override fun createContainer(): AppContainer = AppContainer(this, clock = Clock.fixed(NOW, ZoneOffset.UTC))
    }

    @Test
    fun anAppStartedWithExpiredAndUnexpiredTrashedReceipts_deletesOnlyTheExpiredOnesAndTheirFiles() {
        val app = ApplicationProvider.getApplicationContext<PreparedApp>()
        val files = app.container.receiptFiles
        // Creating the application started nothing: every trashed receipt is still there.
        assertEquals(DatabaseStatus.OPENING, app.container.databaseStatus.value)
        (EXPIRED + KEPT).forEach { uuid -> assertTrue("$uuid must keep its files", files.pageFile(uuid, PAGE).isFile) }

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var startupJob: Job? = null
            scenario.onActivity { startupJob = it.startupJob }
            // The whole start-up (open, finishing interrupted deletes, purge) has finished.
            runBlocking { withTimeout(10_000) { startupJob!!.join() } }
        }
        assertEquals(DatabaseStatus.READY, app.container.databaseStatus.value)

        EXPIRED.forEach { assertFalse("$it must be purged with its files", files.receiptDir(it).exists()) }
        KEPT.forEach { uuid -> assertTrue("$uuid must keep its files", files.pageFile(uuid, PAGE).isFile) }
        val remaining = runBlocking {
            withTimeout(10_000) {
                app.container.receiptRepository.observeTrash().first().map { it.uuid } +
                    app.container.receiptRepository.observeReceiptList().first().map { it.uuid }
            }
        }
        assertEquals(KEPT.toSet(), remaining.toSet())
    }

    companion object {
        private val NOW: Instant = Instant.parse("2026-11-28T12:00:00Z")
        private const val PAGE = "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.jpg"
        private val EXPIRED = listOf("e0000000-0000-4000-8000-000000000001", "e0000000-0000-4000-8000-000000000002")
        private val KEPT = listOf(
            // In the trash for 30 days minus a minute.
            "c0000000-0000-4000-8000-000000000001",
            // Not in the trash, added years ago.
            "c0000000-0000-4000-8000-000000000002",
        )

        fun prepare(context: Context) {
            val db = ReceiptDatabase.build(context)
            val day = Duration.ofDays(1).toMillis()
            val now = NOW.toEpochMilli()
            val rows = listOf(
                EXPIRED[0] to now - 31 * day,
                EXPIRED[1] to now - 30 * day,
                KEPT[0] to now - 30 * day + 60_000,
                KEPT[1] to null,
            )
            rows.forEachIndexed { index, (uuid, deletedAt) ->
                db.openHelper.writableDatabase.execSQL(
                    "INSERT INTO receipts (uuid, captured_at, captured_utc_offset_min, added_at, source, updated_at, " +
                        "deleted_at) VALUES (?, ?, 0, ?, 'scan', ?, ?)",
                    arrayOf<Any?>(uuid, now - 1000 * day, now - 1000 * day, now - 1000 * day, deletedAt),
                )
                db.openHelper.writableDatabase.execSQL(
                    "INSERT INTO receipt_pages (receipt_id, page_index, file_name) VALUES (?, 0, ?)",
                    arrayOf<Any?>(index + 1, PAGE),
                )
                ReceiptFiles(context.filesDir, context.cacheDir).pageFile(uuid, PAGE).apply {
                    parentFile!!.mkdirs()
                    writeBytes(byteArrayOf(1, 2, 3))
                }
            }
            db.close()
        }
    }
}
