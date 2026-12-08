package com.receiptvault.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.DatabaseBackup
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.OcrStatus
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.archive.ArchiveJobState
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.TempDocuments
import com.receiptvault.app.testutil.allPages
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.registerContentUri
import com.receiptvault.app.testutil.scannerOutputFile
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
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
 * When the app starts text recognition runs: once the database is READY, after every save or import, and when an export
 * or import ends; never before the database is open or after it failed. A run that cannot be started never fails a save
 * or an import (docs/CONSTRAINTS.md, rule 18).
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

    private fun container(enqueue: (Context) -> Unit = { requests.incrementAndGet() }) = AppContainer(
        context,
        databaseName,
        clock,
        archiveDocuments = docs.documents,
        recognize = { _, _ ->
            recognized.incrementAndGet()
            emptyList()
        },
        ensureRecognizerModel = { true },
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
    fun aRunIsRequested_onceReady_afterEverySaveAndImport_andWhenAnExportEnds() {
        val container = container()

        // Before the screen opens the database: nothing is requested, and a run reads nothing.
        runBlocking { container.pageRecognition.readPendingPages() }
        assertFalse(container.database.isOpen)
        assertEquals(0, requests.get())

        runBlocking { withTimeout(10_000) { container.openDatabase()!!.join() } }
        awaitRequests(1)
        scan(container)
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

        runBlocking { container.pageRecognition.readPendingPages() }
        assertEquals(2, recognized.get())
        assertTrue(container.database.allPages().all { it.ocrStatus == OcrStatus.DONE })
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
