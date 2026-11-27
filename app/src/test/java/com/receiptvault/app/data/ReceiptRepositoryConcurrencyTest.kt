package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.filesBelow
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.registerContentUri
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The two-phase save (docs/plans/step-3a-gallery-import.md, section 4.1): copying a source happens without the
 * storage lock, so a slow or stalled photo never blocks deletes or other saves; only the commit is serialized.
 *
 * Runs with a plain Application, so the app's own start-up does not race these tests.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReceiptRepositoryConcurrencyTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: ReceiptDatabase
    private lateinit var files: ReceiptFiles
    private lateinit var scope: CoroutineScope
    private val failed = AtomicBoolean(false)
    private val latches = mutableListOf<CountDownLatch>()

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
        files = ReceiptFiles(context.filesDir, context.cacheDir)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        latches.forEach { it.countDown() }
        scope.cancel()
        database.close()
    }

    private fun latch() = CountDownLatch(1).also { latches += it }

    private fun repository(
        afterPrepare: (File) -> Unit = {},
        afterCommit: (File) -> Unit = {},
    ) = ReceiptRepository(
        dao = database.receiptDao(),
        files = files,
        contentResolver = context.contentResolver,
        clock = Clock.fixed(Instant.parse("2026-11-27T10:00:00Z"), ZoneOffset.UTC),
        isDatabaseFailed = failed::get,
        afterPrepareForTest = afterPrepare,
        afterCommitForTest = afterCommit,
    )

    /**
     * A source that signals [started] on its first read, then blocks until [release] before serving [bytes]; runs
     * [onRelease] right before it serves them.
     */
    private fun blockingUri(
        name: String,
        started: CountDownLatch,
        release: CountDownLatch,
        bytes: ByteArray = jpegBytes(),
        onRelease: () -> Unit = {},
    ): Uri = registerContentUri(context, name, bytes) {
        object : InputStream() {
            private var delegate: InputStream? = null

            private fun open(): InputStream = delegate ?: run {
                started.countDown()
                check(release.await(20, TimeUnit.SECONDS)) { "The test never released $name" }
                onRelease()
                ByteArrayInputStream(bytes).also { delegate = it }
            }

            override fun read(): Int = open().read()

            override fun read(b: ByteArray, off: Int, len: Int): Int = open().read(b, off, len)
        }
    }

    private fun await(latch: CountDownLatch, what: String) {
        assertTrue("Timed out waiting: $what", latch.await(10, TimeUnit.SECONDS))
    }

    private fun stagingDirs(): List<String> = files.stagingRoot.list().orEmpty().sorted()

    private fun receiptDirs(): List<String> = files.receiptsRoot.list().orEmpty().sorted()

    private fun saveImport(repo: ReceiptRepository, name: String): String = runBlocking {
        repo.createReceipt(listOf(registerContentUri(context, name, jpegBytes())), ReceiptSource.IMPORT)
    }

    @Test
    fun aBlockingSource_doesNotHoldTheStorageLock_deletesAndOtherSavesComplete() {
        val repo = repository()
        val existing = saveImport(repo, "existing")
        val existingId = database.findReceiptByUuid(existing)!!.id
        val started = latch()
        val release = latch()
        val slow = scope.async {
            repo.createReceipt(listOf(blockingUri("slow", started, release)), ReceiptSource.IMPORT)
        }
        await(started, "the slow source is being read")

        runBlocking {
            withTimeout(10_000) {
                // Both need the storage lock; neither waits for the stalled copy.
                repo.deleteReceipt(existingId)
                repo.createReceipt(listOf(registerContentUri(context, "fast", jpegBytes())), ReceiptSource.IMPORT)
            }
        }
        assertNull(database.findReceiptByUuid(existing))
        assertFalse(slow.isCompleted)

        release.countDown()
        val slowUuid = runBlocking { withTimeout(10_000) { slow.await() } }
        assertEquals(ReceiptSource.IMPORT, database.findReceiptByUuid(slowUuid)!!.source)
        assertEquals(2, runBlocking { database.receiptDao().observeReceiptList().first() }.size)
        assertTrue(stagingDirs().isEmpty())
    }

    @Test
    fun statusBecomesFailedDuringThePreparePhase_nothingIsCommitted_andStagingIsClean() {
        val started = latch()
        val release = latch().apply { countDown() }
        // Corruption reported while the photo is being copied.
        val uri = blockingUri("failed-during-copy", started, release, onRelease = { failed.set(true) })

        try {
            runBlocking { withTimeout(10_000) { repository().createReceipt(listOf(uri), ReceiptSource.IMPORT) } }
            fail("The save must be refused once the status is FAILED")
        } catch (expected: DatabaseFailedException) {
            // Expected.
        }

        assertTrue("Nothing may be moved into receipts/", filesBelow(files.receiptsRoot).isEmpty())
        assertTrue(stagingDirs().isEmpty())
        failed.set(false)
        assertTrue(runBlocking { database.receiptDao().observeReceiptList().first() }.isEmpty())
    }

    @Test
    fun aSaveCancelledWhileWaitingForTheStorageLock_cleansItsStaging_andCommitsNothing() {
        // One repository (one storage lock). Save A holds the lock: its commit blocks right after its move into
        // receipts/. Save B prepares fully, then has to wait for the lock.
        val holdingLock = latch()
        val releaseLock = latch()
        val prepared = latch()
        val prepares = AtomicInteger()
        val commits = AtomicInteger()
        var preparedDir: File? = null
        val repo = repository(
            afterPrepare = { dir ->
                if (prepares.incrementAndGet() == 2) {
                    preparedDir = dir
                    prepared.countDown()
                }
            },
            afterCommit = {
                if (commits.incrementAndGet() == 1) {
                    holdingLock.countDown()
                    check(releaseLock.await(20, TimeUnit.SECONDS))
                }
            },
        )
        val holder = scope.async {
            repo.createReceipt(listOf(registerContentUri(context, "holder", jpegBytes())), ReceiptSource.IMPORT)
        }
        await(holdingLock, "the first save holds the storage lock")

        val waiter = scope.launch {
            repo.createReceipt(listOf(registerContentUri(context, "waiter", jpegBytes())), ReceiptSource.IMPORT)
        }
        await(prepared, "the second save is prepared")
        val waiterStaging = checkNotNull(preparedDir)
        assertEquals("B's page is staged", 1, filesBelow(waiterStaging).size)
        // Give B time to reach the lock and suspend there.
        Thread.sleep(200)
        assertFalse(waiter.isCompleted)

        runBlocking { withTimeout(10_000) { waiter.cancelAndJoin() } }

        // B's staging is gone at once, before A even releases the lock.
        assertFalse(waiterStaging.exists())
        assertTrue(stagingDirs().isEmpty())
        releaseLock.countDown()
        val holderUuid = runBlocking { withTimeout(10_000) { holder.await() } }
        assertEquals(listOf(holderUuid), receiptDirs())
        assertEquals(
            listOf(holderUuid),
            runBlocking { database.receiptDao().observeReceiptList().first() }.map { it.uuid },
        )
    }

    @Test
    fun twoSavesPreparingAtTheSameTime_useSeparateStagingDirectories() {
        val repo = repository()
        val startedA = latch()
        val startedB = latch()
        val release = latch()
        val a = scope.async { repo.createReceipt(listOf(blockingUri("parallel-a", startedA, release)), ReceiptSource.IMPORT) }
        val b = scope.async { repo.createReceipt(listOf(blockingUri("parallel-b", startedB, release)), ReceiptSource.IMPORT) }
        await(startedA, "A is being read")
        await(startedB, "B is being read")

        // Both copy at the same time, each into its own staging/<uuid>/ with its own page being copied.
        val staging = stagingDirs()
        assertEquals(2, staging.size)
        staging.forEach { dir ->
            val entries = File(files.stagingRoot, dir).list().orEmpty().toList()
            assertEquals(1, entries.size)
            assertTrue(entries.single(), entries.single().endsWith(".part"))
        }

        release.countDown()
        val uuids = runBlocking { withTimeout(10_000) { listOf(a.await(), b.await()) } }
        assertNotEquals(uuids[0], uuids[1])
        assertEquals(staging, uuids.sorted())
        assertEquals(uuids.sorted(), receiptDirs())
        assertTrue(stagingDirs().isEmpty())
    }
}
