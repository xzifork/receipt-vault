package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.testutil.updateNote
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Notes: trimmed, blank stored as NULL, refused while the database is FAILED, and never blocked by a save.
 *
 * Runs with a plain Application, so the app's own start-up cannot race the delete marker one test creates.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReceiptNoteTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: ReceiptDatabase
    private lateinit var files: ReceiptFiles
    private val failed = AtomicBoolean(false)

    /** Holds a running save (inside the storage mutex) between the file move and the insert. */
    private var saveGate: CountDownLatch? = null
    private var saveReachedGate: CountDownLatch? = null

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
        files = ReceiptFiles(context.filesDir, context.cacheDir)
    }

    @After
    fun tearDown() {
        saveGate?.countDown()
        database.close()
    }

    private val repository by lazy {
        ReceiptRepository(
            dao = database.receiptDao(),
            files = files,
            contentResolver = context.contentResolver,
            clock = Clock.fixed(Instant.parse("2026-11-27T10:00:00Z"), ZoneOffset.UTC),
            isDatabaseFailed = failed::get,
            afterCommitForTest = {
                saveReachedGate?.countDown()
                saveGate?.await(10, TimeUnit.SECONDS)
            },
        )
    }

    private suspend fun saveReceipt(name: String = "scan.jpg"): Pair<Long, String> {
        val uuid = repository.createReceipt(listOf(scannerOutputFile(context, name, jpegBytes())), ReceiptSource.SCAN)
        return database.findReceiptByUuid(uuid)!!.id to uuid
    }

    private fun noteOf(uuid: String): String? = database.findReceiptByUuid(uuid)!!.note

    @Test
    fun saveEditAndClear() = runTest {
        val (id, uuid) = saveReceipt()
        assertNull(noteOf(uuid))

        assertEquals(1, repository.updateNote(id, "Lunch\nwith the team"))
        assertEquals("Lunch\nwith the team", noteOf(uuid))

        assertEquals(1, repository.updateNote(id, "Dinner"))
        assertEquals("Dinner", noteOf(uuid))

        // Clearing all text removes the note.
        assertEquals(1, repository.updateNote(id, ""))
        assertNull(noteOf(uuid))
    }

    @Test
    fun whitespaceOnly_isStoredAsNull_andTextIsTrimmed() = runTest {
        val (id, uuid) = saveReceipt()
        repository.updateNote(id, "something")

        repository.updateNote(id, "  \n\t ")
        assertNull(noteOf(uuid))

        repository.updateNote(id, "  \n Coffee beans  \n")
        assertEquals("Coffee beans", noteOf(uuid))
        // Inner line breaks and spaces are kept.
        repository.updateNote(id, " a \n b ")
        assertEquals("a \n b", noteOf(uuid))
    }

    @Test
    fun noLengthLimit() = runTest {
        val (id, uuid) = saveReceipt()
        val long = "x".repeat(20_000)
        repository.updateNote(id, long)
        assertEquals(long, noteOf(uuid))
    }

    @Test
    fun listProjectionReturnsTheNote() = runTest {
        val (id, uuid) = saveReceipt()
        repository.updateNote(id, "For the tax return")

        val item = repository.observeReceiptList().first().single()
        assertEquals(uuid, item.uuid)
        assertEquals("For the tax return", item.note)
    }

    @Test
    fun deletedReceipt_updatesZeroRows() = runTest {
        val (id, uuid) = saveReceipt()
        repository.moveToTrash(id)
        repository.deletePermanently(listOf(TrashedRef(id, database.findReceiptByUuid(uuid)!!.deletedAt!!)))

        assertEquals(0, repository.updateNote(id, "too late"))
        assertTrue(repository.observeReceiptList().first().isEmpty())
    }

    @Test
    fun databaseFailed_writesNothing() = runTest {
        val (id, uuid) = saveReceipt()
        repository.updateNote(id, "kept")
        failed.set(true)

        try {
            repository.updateNote(id, "must not be written")
            fail("The note write must be refused while the database is FAILED")
        } catch (expected: DatabaseFailedException) {
            // Expected.
        }

        assertEquals("kept", noteOf(uuid))
    }

    @Test
    fun noteWriteCompletesWhileTheStorageMutexIsHeld() {
        val (id, uuid) = runBlocking { saveReceipt("first.jpg") }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            // A second save takes the storage mutex and blocks inside it.
            saveGate = CountDownLatch(1)
            saveReachedGate = CountDownLatch(1)
            val save = scope.async {
                val page = scannerOutputFile(context, "second.jpg", jpegBytes())
                repository.createReceipt(listOf(page), ReceiptSource.SCAN)
            }
            assertTrue("The save must reach the gate", saveReachedGate!!.await(10, TimeUnit.SECONDS))

            // The note write does not wait for the save: notes do not take the storage mutex.
            val updated = runBlocking { withTimeout(5_000) { repository.updateNote(id, "written during a save") } }
            assertEquals(1, updated)
            assertEquals("written during a save", noteOf(uuid))
            assertFalse("The save is still blocked", save.isCompleted)

            saveGate!!.countDown()
            runBlocking { withTimeout(10_000) { save.await() } }
        } finally {
            saveGate?.countDown()
            scope.cancel()
        }
    }
}
