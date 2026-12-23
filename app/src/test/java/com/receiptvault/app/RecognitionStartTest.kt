package com.receiptvault.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.AppPreferences
import com.receiptvault.app.data.DatabaseBackup
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.OcrStatus
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.TrashedRef
import com.receiptvault.app.data.archive.ArchiveJobState
import com.receiptvault.app.data.archive.ExportResult
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.TempDocuments
import com.receiptvault.app.testutil.allPages
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.registerContentUri
import com.receiptvault.app.testutil.scannerOutputFile
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * When the app starts text recognition runs: once the database is READY, after every save (scan or Photos), and when an
 * export or import ends; never before the database is open or after it failed. A run that cannot be started never fails
 * a save (docs/CONSTRAINTS.md, rule 18). An export opens its document only once the page being read is finished.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class RecognitionStartTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val databaseName = "recognition_start_test.db"
    private val clock = MutableClock(Instant.parse("2026-10-01T09:00:00Z"))
    private val docs = TempDocuments()
    private val requests = AtomicInteger()
    private val recognized = AtomicInteger()
    private val containers = mutableListOf<AppContainer>()

    @Before
    fun setUp() {
        context.deleteDatabase(databaseName)
        File(context.filesDir, DatabaseBackup.BACKUPS_DIR).deleteRecursively()
    }

    @After
    fun tearDown() {
        containers.forEach {
            it.appScope.cancel()
            it.database.close()
        }
        context.deleteDatabase(databaseName)
    }

    private fun container(
        enqueue: (Context) -> Unit = { requests.incrementAndGet() },
        recognize: suspend () -> Unit = {},
    ) = AppContainer(
        context,
        databaseName,
        clock,
        archiveDocuments = docs.documents,
        recognize = { _, _ ->
            recognized.incrementAndGet()
            recognize()
            emptyList()
        },
        ensureRecognizerModel = { ReadingState.READING },
        enqueueRecognition = enqueue,
    ).also { containers += it }

    private fun awaitRequests(count: Int) = runBlocking {
        withTimeout(10_000) { while (requests.get() < count) delay(10) }
    }

    private var counter = 0

    private fun scan(container: AppContainer): String = runBlocking {
        val uri = scannerOutputFile(context, "start_${counter++}.jpg", jpegBytes())
        container.receiptRepository.createReceipt(listOf(uri), ReceiptSource.SCAN)
    }

    private fun import(container: AppContainer): String = runBlocking {
        val uri = registerContentUri(context, "start/import_${counter++}", jpegBytes())
        container.receiptRepository.createReceipt(listOf(uri), ReceiptSource.IMPORT)
    }

    @Test
    fun aRunIsRequested_onceReady_afterEverySave_andWhenAnExportOrImportEnds() {
        val container = container()

        // Before the screen opens the database: nothing is requested, and a run reads nothing.
        runBlocking { container.pageRecognition.readPendingPages() }
        assertFalse(container.database.isOpen)
        assertEquals(0, requests.get())

        runBlocking { withTimeout(10_000) { container.openDatabase()!!.join() } }
        awaitRequests(1)
        val scanned = scan(container)
        assertEquals(2, requests.get())
        import(container)
        assertEquals(3, requests.get())

        // An export pauses recognition; when it ends (its result acknowledged), a run is requested again.
        assertTrue(container.archiveJobs.startExport(docs.uri("backup.zip")))
        runBlocking {
            withTimeout(10_000) { container.archiveJobs.state.first { it is ArchiveJobState.ExportFinished } }
        }
        assertEquals(3, requests.get())
        container.archiveJobs.acknowledge()
        awaitRequests(4)

        // An import of the backup adds the scan back without requesting a run itself; the run is requested when the
        // import ends.
        runBlocking {
            val repository = container.receiptRepository
            assertTrue(repository.moveToTrash(container.database.findReceiptByUuid(scanned)!!.id))
            val trashed = container.database.findReceiptByUuid(scanned)!!
            assertEquals(1, repository.deletePermanently(listOf(TrashedRef(trashed.id, trashed.deletedAt!!))).deleted)
        }
        assertTrue(container.archiveJobs.checkRestore(docs.uri("backup.zip")))
        runBlocking { withTimeout(10_000) { container.archiveJobs.state.first { it is ArchiveJobState.RestoreReady } } }
        assertTrue(container.archiveJobs.confirmRestore())
        val finished = runBlocking {
            withTimeout(10_000) { container.archiveJobs.state.first { it is ArchiveJobState.RestoreFinished } }
        }
        assertEquals(1, (finished as ArchiveJobState.RestoreFinished).summary.added)
        assertEquals(4, requests.get())
        container.archiveJobs.acknowledge()
        awaitRequests(5)

        runBlocking { container.pageRecognition.readPendingPages() }
        assertEquals(2, recognized.get())
        assertTrue(container.database.allPages().all { it.ocrStatus == OcrStatus.DONE })
    }

    @Test
    fun anExport_opensItsDocumentOnlyOnceThePageBeingReadIsFinished() {
        val reading = CompletableDeferred<Unit>()
        val finishPage = CompletableDeferred<Unit>()
        val container = container(recognize = {
            reading.complete(Unit)
            finishPage.await()
        })
        runBlocking { withTimeout(10_000) { container.openDatabase()!!.join() } }
        scan(container)
        scan(container)

        runBlocking {
            val reader = async(Dispatchers.Default) { container.pageRecognition.readPendingPages() }
            withTimeout(10_000) { reading.await() }
            assertTrue(container.archiveJobs.startExport(docs.uri("backup.zip")))
            delay(500)
            assertEquals(0, docs.outputOpens)

            finishPage.complete(Unit)
            val finished = withTimeout(10_000) {
                container.archiveJobs.state.first { it is ArchiveJobState.ExportFinished }
            }
            assertTrue((finished as ArchiveJobState.ExportFinished).result is ExportResult.Saved)
            withTimeout(10_000) { reader.await() }
        }
        assertEquals(1, docs.outputOpens)
        assertEquals("The second page waits for the export", 1, recognized.get())
    }

    @Test
    fun afterAStuckRecognition_exactlyOneProcessThatOpenedTheDatabaseReadsNoPages() {
        val stuck = container()
        runBlocking { withTimeout(10_000) { stuck.openDatabase()!!.join() } }
        scan(stuck)
        stuck.preferences.recognitionStuck = true

        // A process Android started in the background (the database is not open) does not use the flag up.
        val background = container()
        runBlocking { background.pageRecognition.readPendingPages() }
        assertTrue(AppPreferences(context).recognitionStuck)

        val next = container()
        runBlocking { withTimeout(10_000) { next.openDatabase()!!.join() } }
        runBlocking { next.pageRecognition.readPendingPages() }
        assertFalse(AppPreferences(context).recognitionStuck)
        scan(next)
        runBlocking { next.pageRecognition.readPendingPages() }
        assertEquals("Remembered for the whole process", 0, recognized.get())
        assertTrue(next.database.allPages().all { it.ocrStatus == OcrStatus.PENDING && it.ocrAttempts == 0 })

        val after = container()
        runBlocking { withTimeout(10_000) { after.openDatabase()!!.join() } }
        runBlocking { after.pageRecognition.readPendingPages() }
        assertEquals(2, recognized.get())
    }

    @Test
    fun aDatabaseThatFailedToOpen_requestsNoRun_andIsNeverRead() {
        ReceiptDatabase.build(context, databaseName).apply {
            openHelper.writableDatabase.version = ReceiptDatabase.VERSION + 1
            close()
        }
        val container = container()

        runBlocking { withTimeout(10_000) { container.openDatabase()!!.join() } }
        runBlocking { container.pageRecognition.readPendingPages() }

        assertEquals(DatabaseStatus.FAILED, container.databaseStatus.value)
        assertEquals(0, requests.get())
        assertEquals(0, recognized.get())
    }

    @Test
    fun saveAndImport_succeed_whenARunCannotBeStarted() {
        val container = container(enqueue = {
            requests.incrementAndGet()
            throw IllegalStateException("WorkManager is not available")
        })
        runBlocking { withTimeout(10_000) { container.openDatabase()!!.join() } }

        scan(container)
        import(container)

        assertEquals(DatabaseStatus.READY, container.databaseStatus.value)
        val pages = container.database.allPages()
        assertEquals(2, pages.size)
        assertTrue(pages.all { it.ocrStatus == OcrStatus.PENDING && it.ocrAttempts == 0 })
        assertTrue(requests.get() >= 3)
    }

    @Test
    fun aSave_succeeds_whenTheRepositorysCallbackThrows() {
        val database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
        try {
            val repository = ReceiptRepository(
                dao = database.receiptDao(),
                files = ReceiptFiles(context.filesDir, context.cacheDir),
                contentResolver = context.contentResolver,
                clock = clock,
                onPagesAdded = { throw IllegalStateException("cannot start") },
            )
            val uri = scannerOutputFile(context, "callback.jpg", jpegBytes())
            runBlocking { repository.createReceipt(listOf(uri), ReceiptSource.SCAN) }
            assertEquals(OcrStatus.PENDING, database.allPages().single().ocrStatus)
        } finally {
            database.close()
        }
    }
}
