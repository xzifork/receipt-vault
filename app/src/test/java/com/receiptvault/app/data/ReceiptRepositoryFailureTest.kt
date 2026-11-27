package com.receiptvault.app.data

import android.content.Context
import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.avifBytes
import com.receiptvault.app.testutil.filesBelow
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.gifBytes
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.jpegWithCorruptExif
import com.receiptvault.app.testutil.noisyJpegBytes
import com.receiptvault.app.testutil.pngBytes
import com.receiptvault.app.testutil.pngSignatureWithGarbage
import com.receiptvault.app.testutil.pngWithExifChunkLength
import com.receiptvault.app.testutil.registerContentUri
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.testutil.truncatedAfterScanHeader
import com.receiptvault.app.testutil.webpBytes
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLog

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
        clock = Clock.fixed(clockInstant, ZoneOffset.UTC),
        afterCommitForTest = afterCommit,
    )

    private val clockInstant = Instant.parse("2026-11-27T10:00:00Z")

    private suspend fun assertSaveFails(
        repo: ReceiptRepository,
        uris: List<Uri>,
        source: String = ReceiptSource.SCAN,
    ): Exception {
        try {
            repo.createReceipt(uris, source)
        } catch (expected: Exception) {
            return expected
        }
        fail("Save should have failed")
        error("unreachable")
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

    // --- Gallery import (step 3a) ---

    @Test
    fun unsupportedImageAmongValidOnes_gifAndAvif_throwUnsupportedImage_andSaveNothing() = runTest {
        for ((name, bytes) in listOf("gif" to gifBytes(), "avif" to avifBytes())) {
            val uris = listOf(
                registerContentUri(context, "unsupported/$name/0", jpegBytes()),
                registerContentUri(context, "unsupported/$name/1", bytes),
                registerContentUri(context, "unsupported/$name/2", pngBytes()),
            )
            val error = assertSaveFails(repository(), uris, ReceiptSource.IMPORT)
            assertTrue("$name: $error", error is UnsupportedImageException)
            assertNothingSaved()
        }
    }

    @Test
    fun headerCheck_rejectsValidSignatureWithCorruptHeader() = runTest {
        // A PNG signature (so the format is supported) whose header no decoder can read: unreadable, not unsupported.
        val uris = listOf(
            registerContentUri(context, "corrupt-header/0", jpegBytes()),
            registerContentUri(context, "corrupt-header/1", pngSignatureWithGarbage()),
        )
        val error = assertSaveFails(repository(), uris, ReceiptSource.IMPORT)
        assertTrue("$error", error is IOException)
        assertFalse("$error", error is UnsupportedImageException)
        assertNothingSaved()
    }

    @Test
    fun headerCheck_acceptsIntactHeaderWithTruncatedData() = runTest {
        // Only the header is checked, not the image data: such a page shows "can't be shown" later.
        val truncated = truncatedAfterScanHeader(noisyJpegBytes())
        val uuid = repository().createReceipt(
            listOf(registerContentUri(context, "truncated", truncated)),
            ReceiptSource.IMPORT,
        )
        assertEquals(ReceiptSource.IMPORT, database.findReceiptByUuid(uuid)!!.source)
        assertEquals(1, filesBelow(files.receiptDir(uuid)).size)
        assertTrue(filesBelow(files.stagingRoot).isEmpty())
    }

    @Test
    fun unreadableUriAmongValidOnes_savesNothing() = runTest {
        val good = jpegBytes()
        val uris = listOf(
            registerContentUri(context, "unreadable/0", good),
            // Fails after the first bytes, so a partly copied page is in staging when it fails.
            registerContentUri(context, "unreadable/1", ByteArray(0)) { FailingAfterSomeBytes(good) },
            registerContentUri(context, "unreadable/2", webpBytes()),
        )
        val error = assertSaveFails(repository(), uris, ReceiptSource.IMPORT)
        assertFalse("$error", error is UnsupportedImageException)
        assertNothingSaved()
    }

    @Test
    fun revokedReadGrant_securityException_savesNothing_andCleansStaging() = runTest {
        // The picker's read grant can end (risk R6) before the photo is opened or while it is being read.
        val good = jpegBytes()
        val cases = listOf(
            "open" to registerContentUri(context, "revoked/open", ByteArray(0)) { throw SecurityException("grant revoked") },
            "read" to registerContentUri(context, "revoked/read", ByteArray(0)) { RevokedWhileReading(good) },
        )
        for ((name, revoked) in cases) {
            ShadowLog.reset()
            val uris = listOf(registerContentUri(context, "revoked/good-$name", good), revoked)

            val error = assertSaveFails(repository(), uris, ReceiptSource.IMPORT)

            assertTrue("$name: $error", error is SecurityException)
            assertNothingSaved()
            // Logged distinctly from other read failures, so a device log shows this case clearly.
            assertTrue(
                name,
                ShadowLog.getLogsForTag("ReceiptRepository").any { it.msg.startsWith("Read permission for the picked photo is gone") },
            )
        }
    }

    /** Returns the first bytes of [bytes], then fails like a read whose permission was revoked meanwhile. */
    private class RevokedWhileReading(private val bytes: ByteArray) : InputStream() {
        private var position = 0

        override fun read(): Int {
            if (position >= 16) throw SecurityException("grant revoked while reading")
            return bytes[position++].toInt() and 0xFF
        }
    }

    @Test
    fun scanThatIsPng_isRejected() = runTest {
        val error = assertSaveFails(repository(), listOf(scannerOutputFile(context, "scan.png", pngBytes())))
        assertTrue("$error", error is UnsupportedImageException)
        assertNothingSaved()
    }

    @Test
    fun exifFailuresNeverFailTheImport() = runTest {
        val cases = listOf(
            "corrupt EXIF" to jpegWithCorruptExif(),
            // About 2 GB: ExifInterface allocates a buffer of that size (OutOfMemoryError).
            "PNG eXIf chunk of about 2 GB" to pngWithExifChunkLength(0x7FFF_FFF0),
            // Negative: NegativeArraySizeException.
            "PNG eXIf chunk with a negative length" to pngWithExifChunkLength(-16),
        )
        for ((name, bytes) in cases) {
            val uuid = repository().createReceipt(listOf(registerContentUri(context, "exif-fail/$name", bytes)), ReceiptSource.IMPORT)
            val receipt = database.findReceiptByUuid(uuid)!!
            assertEquals(name, clockInstant.toEpochMilli(), receipt.capturedAt)
            assertEquals(name, receipt.addedAt, receipt.capturedAt)
            assertArrayEquals(name, bytes, files.receiptDir(uuid).listFiles()!!.single().readBytes())
        }
        assertTrue(filesBelow(files.stagingRoot).isEmpty())
    }

    /** Returns the first bytes of [bytes], then fails like a photo that cannot be read to the end. */
    private class FailingAfterSomeBytes(private val bytes: ByteArray) : InputStream() {
        private var position = 0

        override fun read(): Int {
            if (position >= 16) throw IOException("unreadable test photo")
            return bytes[position++].toInt() and 0xFF
        }
    }

    private enum class InsertBehavior { FAIL, WRITE_THEN_FAIL }

    /** Delegates to the real DAO, but fails inserts and/or the uuid query on demand. */
    private class FakeDao(
        real: ReceiptDao,
        private val insert: InsertBehavior,
        private val countFails: Boolean = false,
    ) : DelegatingReceiptDao(real) {
        override suspend fun insertReceiptWithPages(receipt: ReceiptEntity, pageFileNames: List<String>): Long {
            if (insert == InsertBehavior.WRITE_THEN_FAIL) real.insertReceiptWithPages(receipt, pageFileNames)
            throw SQLiteException("forced insert failure")
        }

        override suspend fun countByUuid(uuid: String): Int =
            if (countFails) throw SQLiteException("forced query failure") else real.countByUuid(uuid)
    }
}
