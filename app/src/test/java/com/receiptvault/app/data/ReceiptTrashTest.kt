package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Moving to the trash and restoring are one-column updates that never touch a file and never wait for the storage
 * mutex; the trash time is never set before the latest time already recorded; a note save records `updated_at`
 * (docs/plans/step-3c-trash.md, sections 2, 4.2 and 5.3).
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReceiptTrashTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: ReceiptDatabase
    private val files = ReceiptFiles(context.filesDir, context.cacheDir)
    private val clock = MutableClock(Instant.parse("2026-11-27T10:00:00Z"))

    /** Stands in for AppContainer's check, true for FAILED and BACKUP_FAILED alike. */
    private val failed = AtomicBoolean(false)
    private var counter = 0

    /** Holds a running save (inside the storage mutex) between the file move and the insert. */
    private var saveGate: CountDownLatch? = null
    private var saveReachedGate: CountDownLatch? = null

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
    }

    @After
    fun tearDown() {
        saveGate?.countDown()
        database.close()
    }

    private fun repository(dao: ReceiptDao = database.receiptDao()) = ReceiptRepository(
        dao = dao,
        files = files,
        contentResolver = context.contentResolver,
        clock = clock,
        isDatabaseFailed = failed::get,
        afterCommitForTest = {
            saveReachedGate?.countDown()
            saveGate?.await(10, TimeUnit.SECONDS)
        },
    )

    private val repo by lazy { repository() }

    private suspend fun save(pages: Int = 1): Pair<Long, String> {
        val uris = (0 until pages).map { scannerOutputFile(context, "trash_${counter++}.jpg", jpegBytes()) }
        val uuid = repo.createReceipt(uris, ReceiptSource.SCAN)
        return database.findReceiptByUuid(uuid)!!.id to uuid
    }

    private fun row(uuid: String) = database.findReceiptByUuid(uuid)!!

    private fun bytesBelow(dir: File): Map<String, ByteArray> =
        filesBelow(dir).associateWith { File(dir, it).readBytes() }

    // --- Move to trash ---

    @Test
    fun moveToTrash_setsDeletedAtToTheClock_touchesNoFileOrPage_andMovesItFromTheListToTheTrash() = runTest {
        val (id, uuid) = save(pages = 2)
        val (otherId, _) = save()
        val before = row(uuid)
        val pages = database.pagesOfReceipt(id)
        val bytes = bytesBelow(files.receiptDir(uuid))
        clock.advance(Duration.ofHours(2))

        assertTrue(repo.moveToTrash(id))

        assertEquals(before.copy(deletedAt = clock.millis()), row(uuid))
        assertEquals(pages, database.pagesOfReceipt(id))
        val after = bytesBelow(files.receiptDir(uuid))
        assertEquals(bytes.keys, after.keys)
        bytes.forEach { (name, content) -> assertArrayEquals(content, after.getValue(name)) }
        assertFalse("No marker: moving to the trash is not deleting", files.pendingDeletesRoot.exists())
        assertEquals(listOf(otherId), repo.observeReceiptList().first().map { it.id })
        val trash = repo.observeTrash().first().single()
        assertEquals(id, trash.id)
        assertEquals(clock.millis(), trash.deletedAt)
        assertEquals(2, trash.pageCount)
    }

    @Test
    fun aSecondMove_orAMissingReceipt_returnsFalse_andChangesNothing() = runTest {
        val (id, uuid) = save()
        assertTrue(repo.moveToTrash(id))
        val deletedAt = row(uuid).deletedAt
        clock.advance(Duration.ofDays(3))

        assertFalse(repo.moveToTrash(id))
        assertFalse(repo.moveToTrash(id + 100))

        assertEquals(deletedAt, row(uuid).deletedAt)
    }

    @Test
    fun whileTheDatabaseIsFailed_moveAndRestoreWriteNothing() = runTest {
        val (id, uuid) = save()
        val (trashedId, trashedUuid) = save()
        repo.moveToTrash(trashedId)
        val trashedAt = row(trashedUuid).deletedAt
        failed.set(true)

        assertThrows(DatabaseFailedException::class.java) { runBlocking { repo.moveToTrash(id) } }
        assertThrows(DatabaseFailedException::class.java) { runBlocking { repo.restoreFromTrash(trashedId) } }

        assertNull(row(uuid).deletedAt)
        assertEquals(trashedAt, row(trashedUuid).deletedAt)
    }

    @Test
    fun moveToTrashAndRestore_completeWhileASaveHoldsTheStorageMutex() {
        val (id, uuid) = runBlocking { save() }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            saveGate = CountDownLatch(1)
            saveReachedGate = CountDownLatch(1)
            val blockedSave = scope.async {
                repo.createReceipt(listOf(scannerOutputFile(context, "blocked.jpg", jpegBytes())), ReceiptSource.SCAN)
            }
            assertTrue("The save must reach the gate", saveReachedGate!!.await(10, TimeUnit.SECONDS))

            runBlocking {
                withTimeout(5_000) {
                    assertTrue(repo.moveToTrash(id))
                    assertEquals(ReceiptRepository.RestoreResult.RESTORED, repo.restoreFromTrash(id))
                }
            }
            assertNull(row(uuid).deletedAt)
            assertFalse("The save is still blocked", blockedSave.isCompleted)

            saveGate!!.countDown()
            runBlocking { withTimeout(10_000) { blockedSave.await() } }
        } finally {
            saveGate?.countDown()
            scope.cancel()
        }
    }

    // --- The trash time is never before the latest recorded time (a clock that is behind) ---

    @Test
    fun clockBehindAnotherReceiptsAddedAt_usesThatAddedAt() = runTest {
        val (id, uuid) = save()
        clock.advance(Duration.ofDays(5))
        val (_, newerUuid) = save()
        val newest = row(newerUuid).addedAt
        // The clock is reset to the past (for example after the battery ran flat).
        clock.now = Instant.parse("2026-01-01T00:00:00Z")

        assertTrue(repo.moveToTrash(id))

        assertEquals(newest, row(uuid).deletedAt)
    }

    @Test
    fun clockBehindANotesUpdatedAt_usesThatUpdatedAt() = runTest {
        val (id, uuid) = save()
        val (otherId, otherUuid) = save()
        clock.advance(Duration.ofDays(9))
        repo.updateNote(otherId, "edited later")
        val edited = row(otherUuid).updatedAt
        clock.now = Instant.parse("2026-01-01T00:00:00Z")

        assertTrue(repo.moveToTrash(id))

        assertEquals(edited, row(uuid).deletedAt)
    }

    @Test
    fun clockBehindAnEarlierMoveToTheTrash_usesThatDeletedAt() = runTest {
        val (id, uuid) = save()
        val (otherId, otherUuid) = save()
        clock.advance(Duration.ofDays(12))
        repo.moveToTrash(otherId)
        val earlierMove = row(otherUuid).deletedAt!!
        clock.now = Instant.parse("2026-01-01T00:00:00Z")

        assertTrue(repo.moveToTrash(id))

        assertEquals(earlierMove, row(uuid).deletedAt)
    }

    @Test
    fun allRecordedTimesEarlier_usesTheClock() = runTest {
        val (id, uuid) = save()
        val (otherId, _) = save()
        repo.updateNote(otherId, "note")
        repo.moveToTrash(otherId)
        clock.advance(Duration.ofMinutes(7))

        assertTrue(repo.moveToTrash(id))

        assertEquals(clock.millis(), row(uuid).deletedAt)
    }

    // --- Restore ---

    @Test
    fun restore_bringsItBackWithEveryColumnUnchangedExceptDeletedAt() = runTest {
        val (id, uuid) = save(pages = 3)
        repo.updateNote(id, "Keep me")
        val before = row(uuid)
        clock.advance(Duration.ofDays(1))
        repo.moveToTrash(id)
        clock.advance(Duration.ofDays(2))

        assertEquals(ReceiptRepository.RestoreResult.RESTORED, repo.restoreFromTrash(id))

        assertEquals("updated_at too is unchanged", before, row(uuid))
        assertEquals(listOf(id), repo.observeReceiptList().first().map { it.id })
        assertTrue(repo.observeTrash().first().isEmpty())
        assertEquals(3, database.pagesOfReceipt(id).size)
    }

    @Test
    fun aSecondRestore_isAlreadyRestored_andAPermanentlyDeletedOne_isGone() = runTest {
        val (id, uuid) = save()
        repo.moveToTrash(id)
        assertEquals(ReceiptRepository.RestoreResult.RESTORED, repo.restoreFromTrash(id))
        assertEquals(ReceiptRepository.RestoreResult.ALREADY_RESTORED, repo.restoreFromTrash(id))

        repo.moveToTrash(id)
        repo.deletePermanently(listOf(TrashedRef(id, row(uuid).deletedAt!!)))
        assertEquals(ReceiptRepository.RestoreResult.GONE, repo.restoreFromTrash(id))
    }

    @Test
    fun aFailingQueryAfterZeroRows_throws() = runTest {
        val (id, _) = save()
        val dao = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun findById(id: Long): ReceiptEntity? = throw SQLiteException("forced query failure")
        }

        assertThrows(SQLiteException::class.java) { runBlocking { repository(dao).restoreFromTrash(id) } }
    }

    // --- updated_at ---

    @Test
    fun aSavedReceipt_hasUpdatedAtEqualToAddedAt_andANoteSaveSetsItToNow() = runTest {
        val (id, uuid) = save()
        assertEquals(row(uuid).addedAt, row(uuid).updatedAt)
        clock.advance(Duration.ofHours(3))

        assertEquals(1, repo.updateNote(id, "Lunch"))

        assertEquals(clock.millis(), row(uuid).updatedAt)
        assertEquals("Lunch", row(uuid).note)
    }

    @Test
    fun aNoteSaveInTheTrash_updatesZeroRows_andChangesNothing() = runTest {
        val (id, uuid) = save()
        repo.updateNote(id, "Before")
        repo.moveToTrash(id)
        val before = row(uuid)
        clock.advance(Duration.ofHours(1))

        assertEquals(0, repo.updateNote(id, "In the trash"))

        assertEquals(before, row(uuid))
    }
}
