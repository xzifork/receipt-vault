package com.receiptvault.app.data.archive

import android.app.Application
import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.MainActivity
import com.receiptvault.app.ReceiptVaultApp
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.BackupTestApp
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.noisyJpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import java.io.FilterOutputStream
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper

/**
 * One export or import at a time, its states for the job surface, the import's preview, and that finished, cancelled
 * and refused states stay until the owner taps OK or Done (owner decisions, 2026-12-05: a preview before import, and a
 * result after Cancel).
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ArchiveJobsTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val vault = ArchiveTestVault(context, MutableClock(Instant.parse("2026-11-01T10:00:00Z")))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ArchiveJobs(scope, vault.exporter(), vault.restorer())
    private val release = CountDownLatch(1)

    @After
    fun tearDown() {
        release.countDown()
        scope.cancel()
        vault.close()
    }

    private inline fun <reified T : ArchiveJobState> await(): T = runBlocking {
        withTimeout(20_000) { jobs.state.first { it is T } } as T
    }

    /** Holds every export at its first write to the document until [release]. */
    private fun holdExports() {
        vault.docs.wrapOutput = { out ->
            object : FilterOutputStream(out) {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    release.await(20, TimeUnit.SECONDS)
                    out.write(b, off, len)
                }
            }
        }
    }

    @Test
    fun oneJobAtATime_andAFinishedStateStaysUntilOk() {
        vault.scan(noisyJpegBytes(), noisyJpegBytes())
        holdExports()

        assertTrue(jobs.startExport(vault.docs.uri("a.zip")))
        await<ArchiveJobState.Exporting>()
        assertFalse(jobs.startExport(vault.docs.uri("b.zip")))
        assertFalse(jobs.checkRestore(vault.docs.uri("a.zip")))
        assertFalse(jobs.confirmRestore())
        jobs.acknowledge()
        assertTrue(jobs.state.value is ArchiveJobState.Exporting)

        release.countDown()
        val finished = await<ArchiveJobState.ExportFinished>()
        assertTrue(finished.result is ExportResult.Saved)
        runBlocking { delay(300) }
        assertEquals(finished, jobs.state.value)
        assertFalse(jobs.startExport(vault.docs.uri("b.zip")))

        jobs.acknowledge()
        assertEquals(ArchiveJobState.Idle, jobs.state.value)
        assertTrue(jobs.checkRestore(vault.docs.uri("a.zip")))
    }

    @Test
    fun anImport_showsItsPreviewFirst_thenImportStartsIt_andItsSummaryStaysUntilDone() {
        vault.scan(jpegBytes())
        vault.export()
        vault.wipe()
        val importJobs = ArchiveJobs(scope, vault.exporter(), vault.restorer())

        assertTrue(importJobs.checkRestore(vault.docs.uri("backup.zip")))
        val ready = runBlocking { withTimeout(20_000) { importJobs.state.first { it is ArchiveJobState.RestoreReady } } }
            as ArchiveJobState.RestoreReady
        assertEquals(1, ready.preview.toAdd)
        assertEquals(0, ready.preview.present)
        // Nothing is added before Import.
        assertTrue(vault.snapshot().isEmpty())
        assertTrue(importJobs.confirmRestore())
        val finished = runBlocking { withTimeout(20_000) { importJobs.state.first { it is ArchiveJobState.RestoreFinished } } }
            as ArchiveJobState.RestoreFinished
        assertEquals(RestoreSummary(added = 1), finished.summary)
        // The preview cannot be confirmed twice.
        assertFalse(importJobs.confirmRestore())
        importJobs.acknowledge()
        assertEquals(ArchiveJobState.Idle, importJobs.state.value)
    }

    @Test
    fun aRecognitionThatNeverEnds_isReported_beforeTheExportOrImportShowsItsFailure() {
        vault.scan(jpegBytes())
        vault.export()
        vault.wipe()
        val shownWhenReported = mutableListOf<ArchiveJobState>()
        lateinit var stuckJobs: ArchiveJobs
        stuckJobs = ArchiveJobs(
            scope,
            vault.exporter({ awaitCancellation() }, recognitionWaitMs = 300),
            vault.restorer(awaitRecognitionIdle = { awaitCancellation() }, recognitionWaitMs = 300),
            onRecognitionStuck = { shownWhenReported += stuckJobs.state.value },
        )

        assertTrue(stuckJobs.startExport(vault.docs.uri("new.zip")))
        runBlocking { withTimeout(20_000) { stuckJobs.state.first { it is ArchiveJobState.ExportFinished } } }
        assertTrue(shownWhenReported.single() is ArchiveJobState.Exporting)
        stuckJobs.acknowledge()

        assertTrue(stuckJobs.checkRestore(vault.docs.uri("backup.zip")))
        runBlocking { withTimeout(20_000) { stuckJobs.state.first { it is ArchiveJobState.RestoreReady } } }
        assertEquals(1, shownWhenReported.size)
        assertTrue(stuckJobs.confirmRestore())
        runBlocking { withTimeout(20_000) { stuckJobs.state.first { it is ArchiveJobState.RestoreRefused } } }
        assertEquals(2, shownWhenReported.size)
        assertTrue(shownWhenReported.last() is ArchiveJobState.Restoring)
    }

    @Test
    fun cancelOnThePreview_forgetsTheFile_andAddsNothing() {
        vault.scan(jpegBytes())
        vault.export()
        vault.wipe()
        val importJobs = ArchiveJobs(scope, vault.exporter(), vault.restorer())
        assertTrue(importJobs.checkRestore(vault.docs.uri("backup.zip")))
        runBlocking { withTimeout(20_000) { importJobs.state.first { it is ArchiveJobState.RestoreReady } } }

        importJobs.cancel()

        assertEquals(ArchiveJobState.Idle, importJobs.state.value)
        assertFalse(importJobs.confirmRestore())
        runBlocking { delay(300) }
        assertTrue(vault.snapshot().isEmpty())
        assertTrue(vault.stagingIsEmpty())
    }

    @Test
    fun aPreviewWithNothingToAdd_cannotBeImported_andOkClosesIt() {
        vault.scan(jpegBytes())
        vault.export()
        assertTrue(jobs.checkRestore(vault.docs.uri("backup.zip")))
        val ready = await<ArchiveJobState.RestoreReady>()
        assertEquals(RestorePreview(ready.preview.exportedAt, toAdd = 0, present = 1), ready.preview)

        assertFalse(jobs.confirmRestore())
        jobs.acknowledge()

        assertEquals(ArchiveJobState.Idle, jobs.state.value)
        runBlocking { delay(300) }
        assertEquals(1, vault.listUuids().size)
    }

    @Test
    fun aRefusedFile_showsItsRefusalInsteadOfThePreview_andItStaysUntilOk() {
        assertTrue(jobs.checkRestore(vault.document("photo.zip", ByteArray(100) { 1 })))
        val refused = await<ArchiveJobState.RestoreRefused>()
        assertEquals(RestoreRefusal.NOT_BACKUP, refused.reason)
        assertFalse(jobs.confirmRestore())
        assertFalse(jobs.startExport(vault.docs.uri("x.zip")))
        jobs.acknowledge()
        assertEquals(ArchiveJobState.Idle, jobs.state.value)
    }

    @Test
    fun cancelWhileThePreviewReadsTheFile_endsAtOnce_andALateResultIsIgnored() {
        vault.scan(jpegBytes())
        vault.export()
        val reading = CountDownLatch(1)
        vault.docs.wrapInput = { input ->
            reading.countDown()
            release.await(20, TimeUnit.SECONDS)
            input
        }
        assertTrue(jobs.checkRestore(vault.docs.uri("backup.zip")))
        assertEquals(ArchiveJobState.RestoreChecking, jobs.state.value)
        assertTrue(reading.await(20, TimeUnit.SECONDS))

        jobs.cancel()
        assertEquals(ArchiveJobState.Idle, jobs.state.value)
        release.countDown()
        runBlocking { delay(500) }
        assertEquals(ArchiveJobState.Idle, jobs.state.value)
    }

    @Test
    fun cancelWhileAnImportReadsTheFile_showsImportCancelled_withNothingAdded() {
        vault.scan(jpegBytes())
        vault.export()
        vault.wipe()
        val importJobs = ArchiveJobs(scope, vault.exporter(), vault.restorer())
        assertTrue(importJobs.checkRestore(vault.docs.uri("backup.zip")))
        runBlocking { withTimeout(20_000) { importJobs.state.first { it is ArchiveJobState.RestoreReady } } }
        // The import opens the file again: hold that read until Cancel was tapped.
        val reading = CountDownLatch(1)
        vault.docs.wrapInput = { input ->
            reading.countDown()
            release.await(20, TimeUnit.SECONDS)
            input
        }
        assertTrue(importJobs.confirmRestore())
        assertTrue(reading.await(20, TimeUnit.SECONDS))

        importJobs.cancel()
        assertTrue((importJobs.state.value as ArchiveJobState.Restoring).cancelling)
        release.countDown()

        val finished = runBlocking { withTimeout(20_000) { importJobs.state.first { it is ArchiveJobState.RestoreFinished } } }
            as ArchiveJobState.RestoreFinished
        assertEquals(RestoreSummary(cancelled = true), finished.summary)
        assertTrue(vault.snapshot().isEmpty())
        assertTrue(vault.stagingIsEmpty())
        importJobs.acknowledge()
        assertEquals(ArchiveJobState.Idle, importJobs.state.value)
    }

    @Test
    fun cancelDuringAnExport_reportsCancelling_thenExportCancelled_untilOk() {
        vault.scan(noisyJpegBytes(), noisyJpegBytes())
        // The empty document Android's save screen creates.
        val uri = vault.document("a.zip", ByteArray(0))
        holdExports()
        assertTrue(jobs.startExport(uri))
        await<ArchiveJobState.Exporting>()

        jobs.cancel()
        assertTrue((jobs.state.value as ArchiveJobState.Exporting).cancelling)
        release.countDown()

        // "Export cancelled" stays until OK; the unfinished file is deleted.
        val finished = await<ArchiveJobState.ExportFinished>()
        assertTrue((finished.result as ExportResult.Failed).cancelled)
        assertEquals(listOf(uri), vault.docs.deleted)
        assertFalse(vault.docs.file(uri).exists())
        runBlocking { delay(300) }
        assertEquals(finished, jobs.state.value)
        jobs.acknowledge()
        assertEquals(ArchiveJobState.Idle, jobs.state.value)
    }
}

/** A job lives in the application scope: recreating the activity (a rotation) never stops it. */
@RunWith(AndroidJUnit4::class)
@Config(application = BackupTestApp::class)
class ArchiveJobsActivityTest {

    @Test
    fun aJobKeepsRunningWhenTheActivityIsRecreated() {
        val app = ApplicationProvider.getApplicationContext<BackupTestApp>()
        val container = app.container
        val release = CountDownLatch(1)
        val reached = CountDownLatch(1)
        app.docs.wrapOutput = { out ->
            object : FilterOutputStream(out) {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    reached.countDown()
                    release.await(20, TimeUnit.SECONDS)
                    out.write(b, off, len)
                }
            }
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                runBlocking {
                    withTimeout(10_000) { container.databaseStatus.first { it == DatabaseStatus.READY } }
                    val uris = (0 until 2).map { scannerOutputFile(app, "jobs_$it.jpg", noisyJpegBytes()) }
                    container.receiptRepository.createReceipt(uris, ReceiptSource.SCAN)
                }
                assertTrue(container.archiveJobs.startExport(app.docs.uri("backup.zip")))
                assertTrue(reached.await(20, TimeUnit.SECONDS))

                scenario.recreate()
                shadowOf(Looper.getMainLooper()).idle()
                release.countDown()

                val finished = runBlocking {
                    withTimeout(20_000) { container.archiveJobs.state.first { it is ArchiveJobState.ExportFinished } }
                } as ArchiveJobState.ExportFinished
                assertTrue(finished.result.toString(), finished.result is ExportResult.Saved)
            }
        } finally {
            release.countDown()
            (app as ReceiptVaultApp).container.appScope.cancel()
            app.docs.cleanUp()
        }
    }
}
