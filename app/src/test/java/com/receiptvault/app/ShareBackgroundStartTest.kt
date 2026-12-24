package com.receiptvault.app

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.receiptvault.app.data.DatabaseBackup
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.OcrStatus
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.data.ReceiptDao
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.RecognitionWorker
import com.receiptvault.app.data.TrashedRef
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.allPages
import com.receiptvault.app.testutil.clearFileProviderRootCache
import com.receiptvault.app.testutil.installV1Fixture
import com.receiptvault.app.testutil.jpegBytes
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The files of a directory as name → (size, modification time), to prove nothing in it changed. */
private fun snapshot(dir: File): Map<String, Pair<Long, Long>> =
    dir.walkTopDown().filter { it.isFile }.associate { it.relativeTo(dir).path to (it.length() to it.lastModified()) }

/** Reads [file] (a stored page) the way another app does: through the share provider, with no activity. */
private fun readThroughTheProvider(context: Context, file: File): ByteArray {
    val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file, "receipt-2026-11-03-1910.jpg")
    return context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
}

/** Joins the start-up work the first activity started and returns it. */
private fun ActivityScenario<MainActivity>.joinStartup(): Job {
    var job: Job? = null
    onActivity { job = it.startupJob }
    runBlocking { withTimeout(10_000) { job!!.join() } }
    return job!!
}

/**
 * Owner decision: a process that another app starts in the background to read a shared image (the application is
 * created, no activity) only serves the image. It opens no database, so it finishes no interrupted delete and purges no
 * trash, and a text recognition run started there (WorkManager reschedules unfinished work when a process starts) reads
 * nothing; MainActivity's first start then runs all of the start-up work, once per process.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = ShareBackgroundStartTest.PreparedApp::class)
class ShareBackgroundStartTest {

    /** Prepares, before its container is created, a database at the current version and the files around it. */
    class PreparedApp : ReceiptVaultApp() {
        val trashQueries = AtomicInteger()
        val markerQueries = AtomicInteger()
        val recognitionRequests = AtomicInteger()
        val recognized = AtomicInteger()

        override fun onCreate() {
            clearFileProviderRootCache()
            prepare(this)
            super.onCreate()
        }

        override fun createContainer(): AppContainer = AppContainer(
            this,
            clock = Clock.fixed(NOW, ZoneOffset.UTC),
            wrapDao = { real -> CountingDao(real, trashQueries, markerQueries) },
            recognize = { _, _ ->
                recognized.incrementAndGet()
                emptyList()
            },
            ensureRecognizerModel = { ReadingState.READING },
            enqueueRecognition = { recognitionRequests.incrementAndGet() },
        )
    }

    /** Counts the purge's candidate query and the marker check of finishing interrupted deletes. */
    private class CountingDao(real: ReceiptDao, val trashQueries: AtomicInteger, val markerQueries: AtomicInteger) :
        DelegatingReceiptDao(real) {
        override suspend fun findTrashedUpTo(cutoff: Long): List<TrashedRef> {
            trashQueries.incrementAndGet()
            return super.findTrashedUpTo(cutoff)
        }

        override suspend fun countByUuid(uuid: String): Int {
            markerQueries.incrementAndGet()
            return super.countByUuid(uuid)
        }
    }

    @Test
    fun aProviderOnlyStart_servesTheImage_andRunsNoStartupWork_untilTheScreenOpens() {
        val app = ApplicationProvider.getApplicationContext<PreparedApp>()
        val container = app.container
        val files = container.receiptFiles
        val databaseDir = app.getDatabasePath(ReceiptDatabase.FILE_NAME).parentFile!!
        val databaseFilesBefore = snapshot(databaseDir)
        val backups = File(app.filesDir, DatabaseBackup.BACKUPS_DIR)

        // Another app reads the active receipt's page: exactly the stored bytes.
        assertArrayEquals(PAGE_BYTES, readThroughTheProvider(app, files.pageFile(ACTIVE, PAGE)))
        // WorkManager runs a text recognition run left from an earlier process: it ends at once, successfully.
        assertEquals(ListenableWorker.Result.success(), runRecognitionWorker(app))

        // Nothing else happened: no database open (its files are untouched), no safety copy, no finished delete, no purge.
        assertEquals(DatabaseStatus.OPENING, container.databaseStatus.value)
        assertFalse(container.database.isOpen)
        assertEquals(databaseFilesBefore, snapshot(databaseDir))
        assertFalse(backups.exists())
        assertTrue("The expired receipt must still be there", files.pageFile(EXPIRED, PAGE).isFile)
        assertTrue("The interrupted delete must not be finished", files.pageFile(DELETED, PAGE).isFile)
        assertEquals(listOf(DELETED), files.deleteMarkerNames())
        assertEquals(0, app.trashQueries.get())
        assertEquals(0, app.markerQueries.get())
        assertEquals(0, app.recognized.get())
        assertEquals(0, app.recognitionRequests.get())

        // The owner opens the app: the start-up work runs, all of it.
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.joinStartup()
            assertEquals(DatabaseStatus.READY, container.databaseStatus.value)
            assertFalse("The expired receipt is purged", files.receiptDir(EXPIRED).exists())
            assertFalse("The interrupted delete is finished", files.receiptDir(DELETED).exists())
            assertEquals(emptyList<String>(), files.deleteMarkerNames())
            assertTrue(files.pageFile(ACTIVE, PAGE).isFile)
            assertFalse("No safety copy is needed at the current version", backups.exists())
            assertEquals(1, app.trashQueries.get())
            assertEquals(1, app.markerQueries.get())
            // Text recognition is started for the pages left, and a run now reads them.
            runBlocking { withTimeout(10_000) { while (app.recognitionRequests.get() == 0) delay(10) } }
            assertEquals(ListenableWorker.Result.success(), runRecognitionWorker(app))
            assertEquals(1, app.recognized.get())
            assertEquals(OcrStatus.DONE, container.database.allPages().single().ocrStatus)

            // Once per process: a recreated activity (a rotation) starts nothing again.
            scenario.recreate()
            var again: Job? = null
            scenario.onActivity { again = it.startupJob }
            assertNull(again)
        }
        // A later screen in the same process starts nothing either.
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var job: Job? = Job()
            scenario.onActivity { job = it.startupJob }
            assertNull(job)
        }
        assertEquals(1, app.trashQueries.get())
        assertEquals(1, app.markerQueries.get())
    }

    private fun runRecognitionWorker(app: PreparedApp): ListenableWorker.Result =
        runBlocking { TestListenableWorkerBuilder<RecognitionWorker>(app).build().doWork() }

    companion object {
        private val NOW: Instant = Instant.parse("2026-11-28T12:00:00Z")
        const val PAGE = "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.jpg"
        val PAGE_BYTES: ByteArray = jpegBytes(width = 32, height = 48)

        /** Not in the trash. */
        const val ACTIVE = "c0000000-0000-4000-8000-000000000001"

        /** In the trash for 31 days. */
        const val EXPIRED = "e0000000-0000-4000-8000-000000000001"

        /** Deleted, but the delete was interrupted after the row: its marker and files are left. */
        const val DELETED = "d0000000-0000-4000-8000-000000000001"

        fun prepare(context: Context) {
            val files = ReceiptFiles(context.filesDir, context.cacheDir)
            val db = ReceiptDatabase.build(context)
            val now = NOW.toEpochMilli()
            val rows = listOf(ACTIVE to null, EXPIRED to now - Duration.ofDays(31).toMillis())
            rows.forEachIndexed { index, (uuid, deletedAt) ->
                db.openHelper.writableDatabase.execSQL(
                    "INSERT INTO receipts (uuid, captured_at, captured_utc_offset_min, added_at, source, updated_at, " +
                        "deleted_at) VALUES (?, ?, 0, ?, 'scan', ?, ?)",
                    arrayOf<Any?>(uuid, now - 1000, now - 1000, now - 1000, deletedAt),
                )
                db.openHelper.writableDatabase.execSQL(
                    "INSERT INTO receipt_pages (receipt_id, page_index, file_name) VALUES (?, 0, ?)",
                    arrayOf<Any?>(index + 1, PAGE),
                )
            }
            db.close()
            listOf(ACTIVE, EXPIRED, DELETED).forEach { uuid ->
                files.pageFile(uuid, PAGE).apply {
                    parentFile!!.mkdirs()
                    writeBytes(PAGE_BYTES)
                }
            }
            files.writeDeleteMarker(DELETED)
        }
    }
}

/**
 * The same with a database that needs an upgrade: a provider-only start makes no safety copy and upgrades nothing; the
 * first screen does.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = ShareBackgroundStartUpgradeTest.OldDatabaseApp::class)
class ShareBackgroundStartUpgradeTest {

    /** Installs a version-1 database (made by the version-1 code) before its container is created. */
    class OldDatabaseApp : ReceiptVaultApp() {
        override fun onCreate() {
            clearFileProviderRootCache()
            installV1Fixture(this, ReceiptDatabase.FILE_NAME)
            ReceiptFiles(filesDir, cacheDir).pageFile(ShareBackgroundStartTest.ACTIVE, ShareBackgroundStartTest.PAGE).apply {
                parentFile!!.mkdirs()
                writeBytes(ShareBackgroundStartTest.PAGE_BYTES)
            }
            super.onCreate()
        }
    }

    @Test
    fun aProviderOnlyStart_makesNoSafetyCopy_andUpgradesNothing_untilTheScreenOpens() {
        val app = ApplicationProvider.getApplicationContext<OldDatabaseApp>()
        val container = app.container
        val databaseFile = app.getDatabasePath(ReceiptDatabase.FILE_NAME)
        val before = databaseFile.readBytes()
        val backups = File(app.filesDir, DatabaseBackup.BACKUPS_DIR)

        val page = container.receiptFiles.pageFile(ShareBackgroundStartTest.ACTIVE, ShareBackgroundStartTest.PAGE)
        assertArrayEquals(ShareBackgroundStartTest.PAGE_BYTES, readThroughTheProvider(app, page))

        assertEquals(DatabaseStatus.OPENING, container.databaseStatus.value)
        assertFalse(container.database.isOpen)
        assertFalse("No safety copy in a provider-only start", backups.exists())
        assertArrayEquals("The version-1 file is untouched", before, databaseFile.readBytes())

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.joinStartup()
            assertEquals(DatabaseStatus.READY, container.databaseStatus.value)
            val copies = backups.listFiles().orEmpty().map { it.name }
            assertEquals(1, copies.size)
            assertTrue(copies.single(), copies.single().endsWith("-v1-to-v${ReceiptDatabase.VERSION}"))
        }
    }
}
