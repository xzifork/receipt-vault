package com.receiptvault.app.data

import android.content.Context
import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.filesBelow
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.scannerOutputFile
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every failure leaves no row and no half-saved receipt. Committed images are deleted only when a query proves
 * there is no row for them ("leak rather than lose").
 */
@RunWith(AndroidJUnit4::class)
class ReceiptRepositoryFailureTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: ReceiptDatabase
    private lateinit var files: ReceiptFiles

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
        files = ReceiptFiles(context.filesDir, context.cacheDir)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun repository(
        dao: ReceiptDao = database.receiptDao(),
        afterCommit: (File) -> Unit = {},
    ) = ReceiptRepository(
        dao = dao,
        files = files,
        contentResolver = context.contentResolver,
        clock = Clock.fixed(Instant.parse("2026-11-27T10:00:00Z"), ZoneOffset.UTC),
        afterCommitForTest = afterCommit,
    )

    private suspend fun assertSaveFails(repo: ReceiptRepository, uris: List<Uri>, source: String = ReceiptSource.SCAN) {
        try {
            repo.createReceipt(uris, source)
            fail("Save should have failed")
        } catch (expected: Exception) {
            // Expected.
        }
    }

    private suspend fun assertNothingSaved() {
        assertTrue(database.receiptDao().observeReceiptList().first().isEmpty())
        assertTrue("receipts/ must be empty", filesBelow(files.receiptsRoot).isEmpty())
        assertTrue("staging/ must be empty", filesBelow(files.stagingRoot).isEmpty())
    }

    @Test
    fun unreadableUri_savesNothing() = runTest {
        val good = scannerOutputFile(context, "good.jpg", jpegBytes())
        val missing = Uri.fromFile(File(context.cacheDir, "mlkit_docscan_ui_client/missing.jpg"))

        assertSaveFails(repository(), listOf(good, missing))

        assertNothingSaved()
        // The scanner's output is kept when the save fails; it is only deleted after a commit.
        assertTrue(File(good.path!!).exists())
    }

    @Test
    fun emptyFile_savesNothing() = runTest {
        val empty = scannerOutputFile(context, "empty.jpg", ByteArray(0))
        assertSaveFails(repository(), listOf(empty))
        assertNothingSaved()
    }

    @Test
    fun emptyFile_failsForImportsToo() = runTest {
        val empty = scannerOutputFile(context, "empty.jpg", ByteArray(0))
        assertSaveFails(repository(), listOf(empty), ReceiptSource.IMPORT)
        assertNothingSaved()
    }

    @Test
    fun nonImageScan_savesNothing() = runTest {
        val first = scannerOutputFile(context, "ok.jpg", jpegBytes())
        val notAnImage = scannerOutputFile(context, "text.jpg", "hello, not a jpeg".toByteArray())
        assertSaveFails(repository(), listOf(first, notAnImage))
        assertNothingSaved()
    }

    @Test
    fun pageMissingAtPreInsertRecheck_savesNothing() = runTest {
        val repo = repository(afterCommit = { receiptDir -> receiptDir.listFiles()!!.first().delete() })
        assertSaveFails(repo, listOf(scannerOutputFile(context, "a.jpg", jpegBytes())))
        // The query shows no row, so the incomplete directory is removed.
        assertNothingSaved()
    }

    @Test
    fun insertFails_directoryRemovedWhenQueryShowsNoRow() = runTest {
        val dao = FakeDao(database.receiptDao(), insert = InsertBehavior.FAIL)
        assertSaveFails(repository(dao), listOf(scannerOutputFile(context, "a.jpg", jpegBytes())))
        assertNothingSaved()
    }

    @Test
    fun insertFails_directoryKeptWhenQueryAlsoFails() = runTest {
        val dao = FakeDao(database.receiptDao(), insert = InsertBehavior.FAIL, countFails = true)
        val scan = scannerOutputFile(context, "a.jpg", jpegBytes())

        assertSaveFails(repository(dao), listOf(scan))

        // Leak rather than lose: the committed image stays, because nothing proved there is no row for it.
        val dirs = files.receiptsRoot.listFiles().orEmpty()
        assertEquals(1, dirs.size)
        assertEquals(1, filesBelow(dirs.single()).size)
        assertTrue(database.receiptDao().observeReceiptList().first().isEmpty())
        assertTrue(filesBelow(files.stagingRoot).isEmpty())
    }

    @Test
    fun insertReportsFailureAfterWriting_directoryKeptBecauseRowExists() = runTest {
        val dao = FakeDao(database.receiptDao(), insert = InsertBehavior.WRITE_THEN_FAIL)

        assertSaveFails(repository(dao), listOf(scannerOutputFile(context, "a.jpg", jpegBytes())))

        // A row exists, so its images must stay.
        val row = database.receiptDao().observeReceiptList().first().single()
        assertNotNull(row.thumbnailFileName)
        assertTrue(files.pageFile(row.uuid, row.thumbnailFileName!!).isFile)
    }

    @Test
    fun rejectsEmptyPageListAndUnknownSource() = runTest {
        assertSaveFails(repository(), emptyList())
        assertSaveFails(repository(), listOf(scannerOutputFile(context, "a.jpg", jpegBytes())), "camera")
        assertNothingSaved()
        assertFalse(files.stagingRoot.exists() && files.stagingRoot.list()!!.isNotEmpty())
    }

    private enum class InsertBehavior { FAIL, WRITE_THEN_FAIL }

    /** Delegates to the real DAO, but fails inserts and/or the uuid query on demand. */
    private class FakeDao(
        private val real: ReceiptDao,
        private val insert: InsertBehavior,
        private val countFails: Boolean = false,
    ) : ReceiptDao() {
        override fun observeReceiptList(): Flow<List<ReceiptListItem>> = real.observeReceiptList()

        override suspend fun insertReceiptWithPages(receipt: ReceiptEntity, pageFileNames: List<String>): Long {
            if (insert == InsertBehavior.WRITE_THEN_FAIL) real.insertReceiptWithPages(receipt, pageFileNames)
            throw SQLiteException("forced insert failure")
        }

        override suspend fun countByUuid(uuid: String): Int =
            if (countFails) throw SQLiteException("forced query failure") else real.countByUuid(uuid)

        override suspend fun insertReceipt(receipt: ReceiptEntity): Long = error("unused")

        override suspend fun insertPages(pages: List<ReceiptPageEntity>) = error("unused")
    }
}
