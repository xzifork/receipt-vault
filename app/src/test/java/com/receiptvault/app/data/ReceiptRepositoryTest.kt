package com.receiptvault.app.data

import android.content.Context
import android.os.Environment
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.ReceiptVaultApp
import com.receiptvault.app.testutil.filesBelow
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.scannerOutputFile
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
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
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class ReceiptRepositoryTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val captureInstant = Instant.parse("2026-11-27T10:15:30.123Z")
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

    private fun repository(zone: String = "Europe/Paris") = ReceiptRepository(
        dao = database.receiptDao(),
        files = files,
        contentResolver = context.contentResolver,
        clock = Clock.fixed(captureInstant, ZoneId.of(zone)),
    )

    @Test
    fun savesPagesByteForByteAndRecordsRows() = runTest {
        val pages = listOf(
            jpegBytes(color = android.graphics.Color.WHITE),
            jpegBytes(width = 50, color = android.graphics.Color.GRAY),
            jpegBytes(width = 60, color = android.graphics.Color.BLACK),
        )
        val uris = pages.mapIndexed { i, bytes -> scannerOutputFile(context, "scan_$i.jpg", bytes) }
        // The test application opens its own database at start; let it finish so its files are in the snapshot.
        val app = context as ReceiptVaultApp
        withContext(Dispatchers.Default) {
            withTimeout(10_000) { app.container.databaseStatus.first { it != DatabaseStatus.OPENING } }
        }
        val dataDirBefore = filesBelow(context.dataDir).toSet()

        val uuid = repository().createReceipt(uris, ReceiptSource.SCAN)

        assertTrue(ReceiptFiles.isCanonicalUuid(uuid))
        val receipt = database.findReceiptByUuid(uuid)!!
        assertEquals(captureInstant.toEpochMilli(), receipt.capturedAt)
        assertEquals(60, receipt.capturedUtcOffsetMin)
        // A scan is added to the app at the moment it is captured: both come from the same clock reading.
        assertEquals(captureInstant.toEpochMilli(), receipt.addedAt)
        assertEquals(ReceiptSource.SCAN, receipt.source)
        assertNull(receipt.note)

        val pageRows = database.pagesOfReceipt(receipt.id)
        assertEquals(listOf(0, 1, 2), pageRows.map { it.pageIndex })
        pageRows.forEachIndexed { i, row ->
            assertTrue(row.fileName, ReceiptFiles.isValidPageFileName(row.fileName))
            // Identical bytes, in the scanner's page order: the original is stored without re-encoding.
            assertArrayEquals(pages[i], files.pageFile(uuid, row.fileName).readBytes())
        }
        assertEquals(3, pageRows.map { it.fileName }.toSet().size)

        // The receipt directory holds exactly the page files.
        assertEquals(pageRows.map { it.fileName }.sorted(), filesBelow(files.receiptDir(uuid)))
        // Staging is empty and the scanner's temporary files are deleted after the commit.
        assertTrue(filesBelow(files.stagingRoot).isEmpty())
        uris.forEach { assertFalse(File(it.path!!).exists()) }

        // Nothing new appears anywhere in the app's data directory except the receipt's own files.
        val created = filesBelow(context.dataDir).toSet() - dataDirBefore
        val receiptPrefix = files.receiptDir(uuid).relativeTo(context.dataDir.canonicalFile).path + File.separator
        assertTrue("Unexpected files: $created", created.all { it.startsWith(receiptPrefix) })
        assertEquals(3, created.size)
        // Never MediaStore or external storage (hard constraint 2).
        @Suppress("DEPRECATION")
        assertTrue(shadowOf(context.contentResolver).insertStatements.isEmpty())
        assertTrue(filesBelow(Environment.getExternalStorageDirectory()).isEmpty())
        context.getExternalFilesDirs(null).filterNotNull().forEach { assertTrue(filesBelow(it).isEmpty()) }
    }

    @Test
    fun recordsTheUtcOffsetOfTheCaptureInstant() = runTest {
        // New York observes daylight saving time; 27 November is standard time (UTC-5).
        val uuid = repository(zone = "America/New_York")
            .createReceipt(listOf(scannerOutputFile(context, "a.jpg", jpegBytes())), ReceiptSource.SCAN)
        assertEquals(-300, database.findReceiptByUuid(uuid)!!.capturedUtcOffsetMin)

        // Nepal is UTC+5:45, so the offset is stored in minutes, not hours.
        val nepal = repository(zone = "Asia/Kathmandu")
            .createReceipt(listOf(scannerOutputFile(context, "b.jpg", jpegBytes())), ReceiptSource.SCAN)
        assertEquals(345, database.findReceiptByUuid(nepal)!!.capturedUtcOffsetMin)
    }

    @Test
    fun listShowsNewestFirstWithThumbnailAndPageCount() = runTest {
        val repo = repository()
        val first = repo.createReceipt(listOf(scannerOutputFile(context, "a.jpg", jpegBytes())), ReceiptSource.SCAN)
        val second = repo.createReceipt(
            (0 until 3).map { scannerOutputFile(context, "b$it.jpg", jpegBytes()) },
            ReceiptSource.SCAN,
        )

        val list = repo.observeReceiptList().first()

        // Same captured_at (fixed clock): the newer row (higher id) comes first.
        assertEquals(listOf(second, first), list.map { it.uuid })
        assertEquals(listOf(3, 1), list.map { it.pageCount })
        val secondId = database.findReceiptByUuid(second)!!.id
        val firstPage = database.pagesOfReceipt(secondId).first { it.pageIndex == 0 }
        assertEquals(firstPage.fileName, list[0].thumbnailFileName)
    }

    @Test
    fun concurrentSavesAreSerializedAndAllSucceed() = runTest {
        val repo = repository()
        val uuids = (0 until 5).map { i ->
            async { repo.createReceipt(listOf(scannerOutputFile(context, "c$i.jpg", jpegBytes())), ReceiptSource.SCAN) }
        }.awaitAll()

        assertEquals(5, uuids.toSet().size)
        assertEquals(5, repo.observeReceiptList().first().size)
        uuids.forEach { assertEquals(1, filesBelow(files.receiptDir(it)).size) }
    }

    @Test
    fun importsSkipTheDecodeCheck() = runTest {
        // Step 3a chooses the checks for imports by image type (BitmapFactory cannot decode AVIF on Android 11);
        // the shared save path only requires a non-empty file.
        val uri = scannerOutputFile(context, "imported.bin", "not a jpeg".toByteArray())
        val uuid = repository().createReceipt(listOf(uri), ReceiptSource.IMPORT)
        val receipt = database.findReceiptByUuid(uuid)!!
        assertEquals(ReceiptSource.IMPORT, receipt.source)
        // added_at is the moment the receipt entered the app, read from the clock.
        assertEquals(captureInstant.toEpochMilli(), receipt.addedAt)
    }
}
