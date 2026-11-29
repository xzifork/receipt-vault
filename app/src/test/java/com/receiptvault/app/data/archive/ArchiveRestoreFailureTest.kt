package com.receiptvault.app.data.archive

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.DatabaseFailedException
import com.receiptvault.app.data.ReceiptDao
import com.receiptvault.app.data.ReceiptEntity
import com.receiptvault.app.data.ReceiptWithPages
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.archiveItems
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.noisyJpegBytes
import com.receiptvault.app.testutil.testArchiveReceipt
import com.receiptvault.app.testutil.zipBytes
import java.io.FilterInputStream
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A restore that is stopped (docs/plans/step-4-zip-export-restore.md, sections 5.5, 5.8 and 5.9): a database that becomes
 * FAILED stops it with no query afterwards; what was committed is complete and the rest of staging is deleted; a failing
 * insert removes its directory only after a query proves no row; Cancel in phase A changes nothing, Cancel in phase B
 * stops after the current receipt.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ArchiveRestoreFailureTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val vault = ArchiveTestVault(context, MutableClock(Instant.parse("2026-11-01T10:00:00Z")))
    private val receipts = listOf(
        testArchiveReceipt(listOf("jpg" to jpegBytes(width = 111))),
        testArchiveReceipt(listOf("jpg" to noisyJpegBytes(), "jpg" to jpegBytes(width = 112))),
        testArchiveReceipt(listOf("jpg" to jpegBytes(width = 113))),
    )
    private val uuids = receipts.map { it.receipt.uuid }
    private val backup by lazy { vault.document("backup.zip", zipBytes(archiveItems(receipts))) }

    /** Counts every DAO call. */
    private val calls = AtomicInteger()

    private inner class CountingDao(real: ReceiptDao) : DelegatingReceiptDao(real) {
        override suspend fun allReceiptsWithPages(): List<ReceiptWithPages> =
            calls.incrementAndGet().let { real.allReceiptsWithPages() }

        override suspend fun findWithPagesByUuid(uuid: String): ReceiptWithPages? =
            calls.incrementAndGet().let { real.findWithPagesByUuid(uuid) }

        override suspend fun insertReceiptWithPages(receipt: ReceiptEntity, pageFileNames: List<String>): Long =
            calls.incrementAndGet().let { real.insertReceiptWithPages(receipt, pageFileNames) }

        override suspend fun countByUuid(uuid: String): Int = calls.incrementAndGet().let { real.countByUuid(uuid) }

        override suspend fun findById(id: Long): ReceiptEntity? = calls.incrementAndGet().let { real.findById(id) }
    }

    @After
    fun tearDown() {
        vault.close()
    }

    private fun counting() {
        vault.wrapDao = { CountingDao(it) }
        vault.newRepository()
    }

    @Test
    fun theDatabaseFailedBeforePhaseB_stopsWithoutAQuery_andStagingIsDeleted() {
        counting()
        var callsAtFailure = -1
        vault.beforePhaseB = {
            vault.failed.set(true)
            callsAtFailure = calls.get()
        }

        val summary = vault.restore(backup)

        assertEquals(RestoreSummary.Outcome.STOPPED, summary.outcome)
        assertEquals(0, summary.added)
        assertEquals("No query after FAILED", callsAtFailure, calls.get())
        assertTrue(vault.stagingIsEmpty())
        assertTrue(vault.files.receiptsRoot.list().orEmpty().isEmpty())
    }

    @Test
    fun theDatabaseFailedBetweenReceipts_keepsTheCommittedOneComplete() {
        counting()
        var callsAtFailure = -1
        vault.aroundCommit = { uuid, before ->
            if (uuid == uuids[0] && !before) {
                vault.failed.set(true)
                callsAtFailure = calls.get()
            }
        }

        val summary = vault.restore(backup)

        assertEquals(RestoreSummary.Outcome.STOPPED, summary.outcome)
        assertEquals(1, summary.added)
        assertEquals("No query after FAILED", callsAtFailure, calls.get())
        vault.failed.set(false)
        assertNotNull(vault.database.findReceiptByUuid(uuids[0]))
        assertEquals(1, vault.pageFiles(uuids[0]).size)
        assertEquals(listOf(uuids[0]), vault.files.receiptsRoot.list()!!.toList())
        assertTrue(vault.stagingIsEmpty())
    }

    @Test
    fun aRestoreStartedWhileTheDatabaseIsFailed_touchesNothing() {
        counting()
        vault.failed.set(true)

        assertThrows(DatabaseFailedException::class.java) { vault.restore(backup) }
        assertThrows(DatabaseFailedException::class.java) { vault.check(backup) }
        assertEquals(0, calls.get())
        assertTrue(vault.stagingIsEmpty())
    }

    @Test
    fun aFailingInsert_removesItsDirectoryAfterAQuery_andTheOthersAreAdded() {
        vault.wrapDao = { real ->
            object : DelegatingReceiptDao(real) {
                override suspend fun insertReceiptWithPages(receipt: ReceiptEntity, pageFileNames: List<String>): Long {
                    if (receipt.uuid == uuids[1]) throw SQLiteException("disk I/O error")
                    return real.insertReceiptWithPages(receipt, pageFileNames)
                }
            }
        }
        vault.newRepository()

        val summary = vault.restore(backup)

        assertEquals(RestoreSummary(RestoreSummary.Outcome.FINISHED, added = 2, failed = 1, planned = 3), summary)
        assertNull(vault.database.findReceiptByUuid(uuids[1]))
        assertFalse(vault.files.receiptDir(uuids[1]).exists())
        assertNotNull(vault.database.findReceiptByUuid(uuids[2]))
        assertTrue(vault.stagingIsEmpty())
    }

    @Test
    fun cancelInPhaseA_addsNothing_andLeavesStagingEmpty() {
        val cancel = CancelSignal()
        var read = 0L
        // Cancel once part of the images has been read (the first receipt is already staged then).
        vault.docs.wrapInput = { input ->
            object : FilterInputStream(input) {
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    val n = super.read(b, off, len)
                    if (n > 0) read += n
                    if (read > 20_000) cancel.cancel()
                    return n
                }
            }
        }

        val summary = vault.restore(backup, cancel)

        assertEquals(RestoreSummary(RestoreSummary.Outcome.CANCELLED), summary)
        assertTrue(vault.snapshot().isEmpty())
        assertTrue(vault.stagingIsEmpty())
        assertTrue(vault.files.receiptsRoot.list().orEmpty().isEmpty())
    }

    @Test
    fun cancelDuringThePreCheck_throwsAndChangesNothing() {
        val cancel = CancelSignal().apply { cancel() }

        assertThrows(JobCancelledException::class.java) { vault.check(backup, cancel) }
        assertTrue(vault.stagingIsEmpty())
    }

    @Test
    fun cancelInPhaseB_stopsAfterTheCurrentReceipt() {
        val cancel = CancelSignal()
        vault.aroundCommit = { uuid, before -> if (uuid == uuids[0] && !before) cancel.cancel() }

        val summary = vault.restore(backup, cancel)

        assertEquals(RestoreSummary(RestoreSummary.Outcome.STOPPED, added = 1, planned = 3), summary)
        assertNotNull(vault.database.findReceiptByUuid(uuids[0]))
        assertNull(vault.database.findReceiptByUuid(uuids[1]))
        assertTrue(vault.stagingIsEmpty())
        // Restoring again adds the rest.
        assertEquals(RestoreSummary(RestoreSummary.Outcome.FINISHED, added = 2, present = 1, planned = 2), vault.restore(backup))
    }

    @Test
    fun cancelAfterPhaseAReadTheLastEntry_isCancelled_andNothingChanged() {
        val cancel = CancelSignal()
        vault.beforePhaseB = { cancel.cancel() }

        val summary = vault.restore(backup, cancel)

        assertEquals(RestoreSummary(RestoreSummary.Outcome.CANCELLED), summary)
        assertTrue(vault.snapshot().isEmpty())
        assertTrue(vault.stagingIsEmpty())
        assertTrue(vault.files.receiptsRoot.list().orEmpty().isEmpty())
    }

    @Test
    fun cancelInPhaseB_withOnlyRepairsToDo_stopsAfterTheFirstRepair() {
        // Every receipt of the backup is on the phone; two of them miss a page.
        vault.restore(backup)
        val damaged = listOf(uuids[0], uuids[2])
        damaged.forEach { assertTrue(vault.pageFiles(it)[0].delete()) }
        val cancel = CancelSignal()
        vault.aroundCommit = { uuid, before -> if (uuid == uuids[0] && !before) cancel.cancel() }

        val summary = vault.restore(backup, cancel)

        assertEquals(RestoreSummary(RestoreSummary.Outcome.STOPPED, present = 1, repairedPages = 1, planned = 0), summary)
        assertTrue(vault.pageFiles(uuids[0])[0].isFile)
        assertFalse(vault.pageFiles(uuids[2])[0].exists())
        assertTrue(vault.stagingIsEmpty())
    }

    @Test
    fun cancelInPhaseB_beforeAnythingWasCommitted_isCancelled() {
        // Only receipts already on the phone and intact: phase B commits nothing that changes the phone.
        vault.restore(backup)
        val rows = vault.snapshot()
        val cancel = CancelSignal()
        vault.aroundCommit = { uuid, before -> if (uuid == uuids[0] && !before) cancel.cancel() }

        val summary = vault.restore(backup, cancel)

        assertEquals(RestoreSummary(RestoreSummary.Outcome.CANCELLED, present = 1), summary)
        assertEquals(rows, vault.snapshot())
    }

    @Test
    fun progressReportsBothPhases() {
        val phases = mutableListOf<RestoreProgress>()

        vault.restore(backup) { phases += it }

        assertEquals(RestorePhase.CHECKING, phases.first().phase)
        val adding = phases.filter { it.phase == RestorePhase.ADDING }
        assertTrue(adding.isNotEmpty())
        assertEquals(3L, adding.first().total)
    }
}
