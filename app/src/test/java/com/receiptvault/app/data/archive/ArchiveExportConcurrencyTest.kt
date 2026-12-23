package com.receiptvault.app.data.archive

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.TrashedRef
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.TempDocuments
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.noisyJpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.testutil.updateNote
import java.io.File
import java.io.FileInputStream
import java.io.FilterOutputStream
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * An export pauses permanent deletes and nothing else: while it is held in its write step, saves, note writes and moves
 * to the trash complete (and are not in the backup), while a permanent delete and the start-up purge wait until the
 * last image is written; the archive then holds every page of the receipt they delete.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ArchiveExportConcurrencyTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: ReceiptDatabase
    private val files = ReceiptFiles(context.filesDir, context.cacheDir)
    private val clock = MutableClock(Instant.parse("2026-11-01T10:00:00Z"))
    private val docs = TempDocuments()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val reached = CountDownLatch(1)
    private val release = CountDownLatch(1)
    private var counter = 0

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
        // Holds the export at its first write to the document: after the snapshot and the first read, in the write
        // step, with permanent deletes paused.
        docs.wrapOutput = { out ->
            object : FilterOutputStream(out) {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    reached.countDown()
                    release.await(20, TimeUnit.SECONDS)
                    out.write(b, off, len)
                }
            }
        }
    }

    @After
    fun tearDown() {
        release.countDown()
        scope.cancel()
        database.close()
        docs.cleanUp()
    }

    private val repo by lazy { ReceiptRepository(database.receiptDao(), files, context.contentResolver, clock) }

    private val exporter by lazy {
        ArchiveExporter(
            repository = repo,
            files = files,
            documents = docs.documents,
            clock = clock,
            appVersionName = "test",
            appVersionCode = 1,
            readme = { "readme".toByteArray() },
        )
    }

    private class Saved(val id: Long, val uuid: String, val pages: List<File>, val bytes: List<ByteArray>)

    private suspend fun save(pages: Int): Saved {
        val images = (0 until pages).map { noisyJpegBytes() }
        val uuid = repo.createReceipt(images.map { scannerOutputFile(context, "conc_${counter++}.jpg", it) }, ReceiptSource.SCAN)
        val row = database.findReceiptByUuid(uuid)!!
        val pageFiles = database.pagesOfReceipt(row.id).map { files.pageFile(uuid, it.fileName) }
        return Saved(row.id, uuid, pageFiles, images)
    }

    private fun startHeldExport(): Deferred<ExportResult> {
        val result = scope.async { exporter.export(docs.uri("backup.zip"), CancelSignal()) {} }
        assertTrue("The export must reach its write step", reached.await(20, TimeUnit.SECONDS))
        return result
    }

    private fun archivedImages(): Map<String, ByteArray> =
        java.util.zip.ZipFile(docs.file(docs.uri("backup.zip"))).use { zip ->
            zip.entries().toList().filter { it.name.startsWith("receipts/") }
                .associate { it.name to zip.getInputStream(it).readBytes() }
        }

    @Test
    fun savesNotesAndTrashMovesGoOn_whilePermanentDeletesWait() = runBlocking {
        val trashed = save(pages = 2)
        assertTrue(repo.moveToTrash(trashed.id))
        val active = save(pages = 2)
        val deletedAt = database.findReceiptByUuid(trashed.uuid)!!.deletedAt!!

        val export = startHeldExport()

        // A save, a note write and a move to the trash complete while the export is held.
        val newReceipt = withTimeout(10_000) { save(pages = 1) }
        assertEquals(1, withTimeout(10_000) { repo.updateNote(active.id, "Edited during the export") })
        assertTrue(withTimeout(10_000) { repo.moveToTrash(active.id) })
        // A permanent delete waits; the files stay.
        val delete = scope.async { repo.deletePermanently(listOf(TrashedRef(trashed.id, deletedAt))) }
        delay(500)
        assertFalse("A permanent delete must wait for the export", delete.isCompleted)
        assertTrue(trashed.pages.all { it.isFile })

        release.countDown()
        val result = withTimeout(20_000) { export.await() }
        assertTrue(result.toString(), result is ExportResult.Saved)
        assertEquals(1, withTimeout(20_000) { delete.await() }.deleted)
        // Afterwards the delete completed with every file gone.
        assertNull(database.findReceiptByUuid(trashed.uuid))
        assertTrue(trashed.pages.none { it.exists() })
        assertFalse(files.receiptDir(trashed.uuid).exists())

        // The archive holds every page of the deleted receipt, byte for byte; the snapshot is from before the export:
        // the active receipt without its later note and trash state, and no receipt saved during the export.
        val images = archivedImages()
        trashed.bytes.forEachIndexed { i, bytes -> assertArrayEquals(bytes, images["receipts/${trashed.uuid}/${i + 1}.jpg"]) }
        active.bytes.forEachIndexed { i, bytes -> assertArrayEquals(bytes, images["receipts/${active.uuid}/${i + 1}.jpg"]) }
        assertTrue(images.keys.none { it.contains(newReceipt.uuid) })
        ArchiveReader().open(FileInputStream(docs.file(docs.uri("backup.zip"))), strict = true).use { session ->
            val receipts = session.index.receipts
            assertEquals(listOf(trashed.uuid, active.uuid), receipts.map { it.uuid })
            assertNull(receipts[1].note)
            assertNull(receipts[1].deletedAtMillis)
        }
    }

    /**
     * docs/CONSTRAINTS.md, rule 15, and the lock order "permanent-delete gate before storageMutex": a permanent delete
     * waiting for the export holds nothing else, so a save and the finishing of interrupted deletes (which take only
     * the storage mutex) started after it still complete during the export. Taken the other way round, the waiting
     * delete would hold the storage mutex and block them until the export ends.
     */
    @Test
    fun aPermanentDeleteWaitingForTheExport_holdsNoOtherLock() = runBlocking {
        val trashed = save(pages = 1)
        assertTrue(repo.moveToTrash(trashed.id))
        val deletedAt = database.findReceiptByUuid(trashed.uuid)!!.deletedAt!!

        val export = startHeldExport()
        val delete = scope.async { repo.deletePermanently(listOf(TrashedRef(trashed.id, deletedAt))) }
        delay(500)
        assertFalse("A permanent delete must wait for the export", delete.isCompleted)

        val saved = withTimeout(10_000) { save(pages = 1) }
        assertTrue(saved.pages.all { it.isFile })
        withTimeout(10_000) { repo.finishPendingDeletes() }
        assertFalse("The delete must still wait for the export", delete.isCompleted)
        assertTrue(trashed.pages.all { it.isFile })

        release.countDown()
        assertTrue(withTimeout(20_000) { export.await() } is ExportResult.Saved)
        assertEquals(1, withTimeout(20_000) { delete.await() }.deleted)
        assertTrue(trashed.pages.none { it.exists() })
    }

    @Test
    fun theStartUpPurgeWaitsLikewise() = runBlocking {
        val trashed = save(pages = 1)
        assertTrue(repo.moveToTrash(trashed.id))
        save(pages = 2)
        clock.advance(Duration.ofDays(31))

        val export = startHeldExport()
        val purge = scope.async { repo.purgeExpiredTrash() }
        delay(500)
        assertFalse("The purge must wait for the export", purge.isCompleted)
        assertTrue(trashed.pages.all { it.isFile })

        release.countDown()
        assertTrue(withTimeout(20_000) { export.await() } is ExportResult.Saved)
        assertEquals(1, withTimeout(20_000) { purge.await() }.deleted)
        assertTrue(trashed.pages.none { it.exists() })
        assertArrayEquals(trashed.bytes[0], archivedImages()["receipts/${trashed.uuid}/1.jpg"])
    }
}
