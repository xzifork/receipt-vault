package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import android.os.Environment
import androidx.exifinterface.media.ExifInterface
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.OneBytePerReadStream
import com.receiptvault.app.testutil.PHOTO_TIME_TAGS
import com.receiptvault.app.testutil.fakeHeicBytes
import com.receiptvault.app.testutil.filesBelow
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.pngBytes
import com.receiptvault.app.testutil.registerContentUri
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.testutil.webpBytes
import com.receiptvault.app.testutil.withExif
import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Gallery import through the shared save path (docs/plans/step-3a-gallery-import.md, sections 4 and 5): picker-like
 * `content://` URIs, each page's format and extension from its own bytes, files stored exactly as handed over, and
 * the photo's own capture time.
 *
 * Runs with a plain Application, so the app's own start-up writes nothing into the data directory these tests
 * snapshot.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReceiptRepositoryImportTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val importInstant = Instant.parse("2026-11-27T14:03:00.123Z")
    private val zone = ZoneId.of("Europe/Paris")
    private lateinit var database: ReceiptDatabase
    private lateinit var files: ReceiptFiles

    /** Robolectric cannot read HEIC headers; everything else goes through the real BitmapFactory check. */
    private val headerCheckAcceptingHeic: (File) -> Boolean =
        { file -> file.extension == ReceiptFiles.EXTENSION_HEIC || ReceiptRepository.hasImageBounds(file) }

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
        files = ReceiptFiles(context.filesDir, context.cacheDir)
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun repository() = ReceiptRepository(
        dao = database.receiptDao(),
        files = files,
        contentResolver = context.contentResolver,
        clock = Clock.fixed(importInstant, zone),
        hasReadableImageHeader = headerCheckAcceptingHeic,
    )

    private fun pageFiles(uuid: String): List<File> {
        val receipt = database.findReceiptByUuid(uuid)!!
        return database.pagesOfReceipt(receipt.id).map { files.pageFile(uuid, it.fileName) }
    }

    @Test
    fun importsJpegPngWebpAndHeic_byteIdentical_withTheirExtensions_inTheGivenOrder() = runTest {
        val sources = listOf(
            "jpg" to jpegBytes(),
            "png" to pngBytes(),
            "webp" to webpBytes(),
            "heic" to fakeHeicBytes(),
        )
        val opens = sources.map { AtomicInteger() }
        // The names say nothing about the format: only the bytes count.
        val uris = sources.mapIndexed { i, (_, bytes) -> registerContentUri(context, "formats/$i", bytes, opens[i]) }

        val uuid = repository().createReceipt(uris, ReceiptSource.IMPORT)

        val receipt = database.findReceiptByUuid(uuid)!!
        assertEquals(ReceiptSource.IMPORT, receipt.source)
        val pages = database.pagesOfReceipt(receipt.id)
        assertEquals(listOf(0, 1, 2, 3), pages.map { it.pageIndex })
        pages.forEachIndexed { i, page ->
            val (extension, bytes) = sources[i]
            assertTrue(page.fileName, ReceiptFiles.isValidPageFileName(page.fileName))
            assertEquals(extension, page.fileName.substringAfterLast('.'))
            assertArrayEquals("page $i", bytes, files.pageFile(uuid, page.fileName).readBytes())
        }
        assertEquals(pages.map { it.fileName }.sorted(), filesBelow(files.receiptDir(uuid)))
        assertTrue(filesBelow(files.stagingRoot).isEmpty())
        // Each source is opened exactly once per save.
        assertEquals(listOf(1, 1, 1, 1), opens.map { it.get() })
        // No photo time in any page (the HEIC one included): the import time.
        assertEquals(receipt.addedAt, receipt.capturedAt)
        assertEquals(importInstant.toEpochMilli(), receipt.addedAt)
    }

    @Test
    fun jpegWithDateTimeAndOffset_givesThatCaptureTime_whileAddedAtIsTheImportTime() = runTest {
        val bytes = withExif(jpegBytes(), "jpg", PHOTO_TIME_TAGS)
        val opens = AtomicInteger()
        val uri = registerContentUri(context, "exif/jpeg", bytes, opens)

        val uuid = repository().createReceipt(listOf(uri), ReceiptSource.IMPORT)

        val receipt = database.findReceiptByUuid(uuid)!!
        assertEquals(Instant.parse("2026-11-03T09:22:05Z").toEpochMilli(), receipt.capturedAt)
        assertEquals(540, receipt.capturedUtcOffsetMin)
        assertEquals(importInstant.toEpochMilli(), receipt.addedAt)
        // Opened once, although the EXIF data was read too (from the staged copy).
        assertEquals(1, opens.get())
        // Stored exactly as handed over, EXIF included, after the read.
        val stored = pageFiles(uuid).single()
        assertArrayEquals(bytes, stored.readBytes())
        val storedExif = FileInputStream(stored).use { ExifInterface(it) }
        assertEquals("2026:11:03 18:22:05", storedExif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals("+09:00", storedExif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL))
    }

    @Test
    fun pngWithAnExifChunk_andWebpWithAnExifChunk_giveThePhotoTime() = runTest {
        val png = withExif(pngBytes(), "png", mapOf(ExifInterface.TAG_DATETIME_ORIGINAL to "2026:10:01 12:00:00"))
        val webp = withExif(webpBytes(), "webp", mapOf(ExifInterface.TAG_DATETIME_ORIGINAL to "2026:10:02 08:30:00"))

        val pngUuid = repository().createReceipt(listOf(registerContentUri(context, "exif/png", png)), ReceiptSource.IMPORT)
        val webpUuid = repository().createReceipt(listOf(registerContentUri(context, "exif/webp", webp)), ReceiptSource.IMPORT)

        // No offset recorded: the local time in the phone's zone (Paris, UTC+2 in early October).
        val pngReceipt = database.findReceiptByUuid(pngUuid)!!
        assertEquals(Instant.parse("2026-10-01T10:00:00Z").toEpochMilli(), pngReceipt.capturedAt)
        assertEquals(120, pngReceipt.capturedUtcOffsetMin)
        val webpReceipt = database.findReceiptByUuid(webpUuid)!!
        assertEquals(Instant.parse("2026-10-02T06:30:00Z").toEpochMilli(), webpReceipt.capturedAt)
        assertEquals(120, webpReceipt.capturedUtcOffsetMin)
        assertEquals(importInstant.toEpochMilli(), webpReceipt.addedAt)
        assertArrayEquals(png, pageFiles(pngUuid).single().readBytes())
        assertArrayEquals(webp, pageFiles(webpUuid).single().readBytes())
        assertEquals("png", pageFiles(pngUuid).single().extension)
        assertEquals("webp", pageFiles(webpUuid).single().extension)
    }

    @Test
    fun severalPages_theEarliestValidPhotoTimeWithItsOffset() = runTest {
        val uris = listOf(
            // Page 1 has no photo time (for example a screenshot).
            registerContentUri(context, "earliest/0", pngBytes()),
            registerContentUri(context, "earliest/1", withExif(jpegBytes(), "jpg", PHOTO_TIME_TAGS)),
            registerContentUri(
                context,
                "earliest/2",
                withExif(
                    jpegBytes(),
                    "jpg",
                    mapOf(
                        ExifInterface.TAG_DATETIME_ORIGINAL to "2026:11:02 20:00:00",
                        ExifInterface.TAG_OFFSET_TIME_ORIGINAL to "-05:00",
                    ),
                ),
            ),
            registerContentUri(
                context,
                "earliest/3",
                withExif(webpBytes(), "webp", mapOf(ExifInterface.TAG_DATETIME_ORIGINAL to "2026:11:04 09:00:00")),
            ),
        )

        val uuid = repository().createReceipt(uris, ReceiptSource.IMPORT)

        val receipt = database.findReceiptByUuid(uuid)!!
        // 2026-11-02 20:00 at UTC-5 is 2026-11-03T01:00Z, earlier than page 2's 09:22:05Z.
        assertEquals(Instant.parse("2026-11-03T01:00:00Z").toEpochMilli(), receipt.capturedAt)
        assertEquals(-300, receipt.capturedUtcOffsetMin)
        assertEquals(importInstant.toEpochMilli(), receipt.addedAt)
        assertEquals(4, pageFiles(uuid).size)
    }

    @Test
    fun withoutExif_capturedAtEqualsAddedAt_withTheCurrentOffset() = runTest {
        val uuid = repository().createReceipt(listOf(registerContentUri(context, "plain", jpegBytes())), ReceiptSource.IMPORT)

        val receipt = database.findReceiptByUuid(uuid)!!
        assertEquals(importInstant.toEpochMilli(), receipt.capturedAt)
        assertEquals(receipt.addedAt, receipt.capturedAt)
        assertEquals(60, receipt.capturedUtcOffsetMin)
    }

    @Test
    fun heic_givesNoPhotoTimeUnderRobolectric_andIsStoredAsHeic() = runTest {
        // HEIC metadata is read through the platform's MediaMetadataRetriever, which yields nothing here.
        val bytes = fakeHeicBytes()
        val uuid = repository().createReceipt(listOf(registerContentUri(context, "heic", bytes)), ReceiptSource.IMPORT)

        val receipt = database.findReceiptByUuid(uuid)!!
        assertEquals(receipt.addedAt, receipt.capturedAt)
        val stored = pageFiles(uuid).single()
        assertEquals("heic", stored.extension)
        assertArrayEquals(bytes, stored.readBytes())
    }

    @Test
    fun aSourceThatReturnsOneBytePerRead_givesTheRightFormat_identicalBytes_andThePhotoTime() = runTest {
        val bytes = withExif(pngBytes(), "png", PHOTO_TIME_TAGS)
        val opens = AtomicInteger()
        val uri = registerContentUri(context, "one-byte", bytes, opens) { OneBytePerReadStream(bytes) }

        val uuid = repository().createReceipt(listOf(uri), ReceiptSource.IMPORT)

        val stored = pageFiles(uuid).single()
        assertEquals("png", stored.extension)
        assertArrayEquals(bytes, stored.readBytes())
        assertEquals(Instant.parse("2026-11-03T09:22:05Z").toEpochMilli(), database.findReceiptByUuid(uuid)!!.capturedAt)
        assertEquals(1, opens.get())
    }

    @Test
    fun sourcesAreUntouched_andNothingIsWrittenOutsideTheReceiptDirectory() = runTest {
        // The picked photos live outside the app (here: a temporary directory), read through content URIs.
        val outside = Files.createTempDirectory("gallery").toFile()
        try {
            val sourceFiles = listOf(
                File(outside, "a.jpg").apply { writeBytes(withExif(jpegBytes(), "jpg", PHOTO_TIME_TAGS)) },
                File(outside, "b.png").apply { writeBytes(pngBytes()) },
            )
            val before = sourceFiles.map { it.readBytes() to it.lastModified() }
            val uris = sourceFiles.mapIndexed { i, file ->
                registerContentUri(context, "untouched/$i", ByteArray(0)) { FileInputStream(file) }
            }
            // A file:// URI inside cacheDir, like the scanner's output: an import must never delete it.
            val cacheUri = scannerOutputFile(context, "imported-from-cache.webp", webpBytes())
            val dataDirBefore = filesBelow(context.dataDir).toSet()

            val uuid = repository().createReceipt(uris + cacheUri, ReceiptSource.IMPORT)

            sourceFiles.forEachIndexed { i, file ->
                assertArrayEquals(before[i].first, file.readBytes())
                assertEquals(before[i].second, file.lastModified())
            }
            assertTrue("No scanner-temp deletion for imports", File(cacheUri.path!!).isFile)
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
        } finally {
            outside.deleteRecursively()
        }
    }

    @Test
    fun scansStillProduceJpg_withCapturedAtEqualsAddedAt_evenWithExifInThePage() = runTest {
        // A scan's capture time is when it is saved; its EXIF data is not read.
        val scan = scannerOutputFile(context, "scan.jpg", withExif(jpegBytes(), "jpg", PHOTO_TIME_TAGS))

        val uuid = repository().createReceipt(listOf(scan), ReceiptSource.SCAN)

        val receipt = database.findReceiptByUuid(uuid)!!
        assertEquals(importInstant.toEpochMilli(), receipt.capturedAt)
        assertEquals(receipt.addedAt, receipt.capturedAt)
        assertEquals(ReceiptSource.SCAN, receipt.source)
        assertEquals("jpg", pageFiles(uuid).single().extension)
        // The scanner's temporary file is deleted after the commit, as before.
        assertTrue(!File(scan.path!!).exists())
    }
}
