package com.receiptvault.app.data.archive

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteException
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.ReceiptValues
import com.receiptvault.app.data.ReceiptWithPages
import com.receiptvault.app.data.TrashedRef
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.TempDocuments
import com.receiptvault.app.testutil.filesBelow
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.noisyJpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.testutil.sha256Hex
import com.receiptvault.app.testutil.updateNote
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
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
 * The export: a saved archive holds every receipt and page in the writer's order and byte for byte; the check after
 * writing catches every write problem; any failure or Cancel deletes the unfinished document and changes nothing on the
 * phone; unreadable pages and rows the format cannot hold are left out and counted, and the export is still saved.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ArchiveExportTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var database: ReceiptDatabase
    private val files = ReceiptFiles(context.filesDir, context.cacheDir)
    private val clock = MutableClock(Instant.parse("2026-12-02T13:03:12.345Z"), ZoneId.of("Europe/Paris"))
    private val docs = TempDocuments()
    private var counter = 0

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
    }

    @After
    fun tearDown() {
        database.close()
        docs.cleanUp()
    }

    private val repo by lazy {
        ReceiptRepository(database.receiptDao(), files, context.contentResolver, clock)
    }

    private fun exporter(
        openForCopy: (File) -> InputStream = ::FileInputStream,
        receiptsJsonMaxBytes: Long = ArchiveFormat.RECEIPTS_JSON_MAX_BYTES,
    ) = ArchiveExporter(
        repository = repo,
        files = files,
        documents = docs.documents,
        clock = clock,
        appVersionName = "0.1.0-test",
        appVersionCode = 7,
        readme = { context.assets.open(ArchiveFormat.README_ASSET).use { it.readBytes() } },
        receiptsJsonMaxBytes = receiptsJsonMaxBytes,
        openForCopy = openForCopy,
    )

    private suspend fun save(pages: List<ByteArray>): String =
        repo.createReceipt(pages.map { scannerOutputFile(context, "export_${counter++}.jpg", it) }, ReceiptSource.SCAN)

    private fun pageFilesOf(uuid: String): List<File> {
        val row = database.findReceiptByUuid(uuid)!!
        return database.pagesOfReceipt(row.id).map { files.pageFile(uuid, it.fileName) }
    }

    /** The empty document Android's save screen creates for a new file name. */
    private fun createdBySaveScreen(name: String = "backup.zip") = docs.file(docs.uri(name)).writeBytes(ByteArray(0))

    /** An earlier backup the owner chose to save over. */
    private val oldBackup = ByteArray(200_000) { (it % 251).toByte() }

    private fun assertLeftUntouched(result: ExportResult, code: String?, cancelled: Boolean = false) {
        assertTrue(result.toString(), result is ExportResult.Failed)
        result as ExportResult.Failed
        assertEquals(code, result.code)
        assertEquals(cancelled, result.cancelled)
        assertTrue(result.fileUntouched)
        assertFalse(result.fileDeleted)
        assertTrue(docs.deleted.isEmpty())
        assertEquals(0, docs.outputOpens)
        assertArrayEquals(oldBackup, docs.file(docs.uri("backup.zip")).readBytes())
    }

    private fun export(
        name: String = "backup.zip",
        cancel: CancelSignal = CancelSignal(),
        exporter: ArchiveExporter = exporter(),
    ): ExportResult = runBlocking { exporter.export(docs.uri(name), cancel) {} }

    /** The app's files before an export; nothing may change. */
    private fun appFiles(): Map<String, String> =
        filesBelow(context.filesDir).associateWith { sha256Hex(File(context.filesDir, it)) }

    @Test
    fun savesEveryReceiptAndPage_inTheWritersOrder_byteForByte() = runTest {
        val first = save(listOf(jpegBytes(color = Color.WHITE), jpegBytes(width = 50, color = Color.GRAY)))
        val second = save(listOf(noisyJpegBytes()))
        repo.updateNote(database.findReceiptByUuid(second)!!.id, "Line one\nLine two · ünïcode")
        repo.moveToTrash(database.findReceiptByUuid(first)!!.id)
        val before = appFiles()

        val result = export()

        assertTrue(result.toString(), result is ExportResult.Saved)
        result as ExportResult.Saved
        assertEquals(2, result.receiptCount)
        assertEquals(1, result.trashedCount)
        assertEquals(3, result.pageCount)
        assertEquals(0, result.unreadablePages)
        assertEquals(0, result.skippedReceipts)
        val file = docs.file(docs.uri("backup.zip"))
        assertEquals(file.length(), result.fileBytes)

        ZipFile(file).use { zip ->
            val names = zip.entries().toList().map { it.name }
            val images = listOf("receipts/$first/1.jpg", "receipts/$first/2.jpg", "receipts/$second/1.jpg")
            assertEquals(listOf("README.txt", "manifest.json", "receipts.json") + images, names)
            // Images STORED, text DEFLATEd; every image byte for byte.
            val stored = names.drop(3).map { zip.getEntry(it) }
            assertTrue(stored.all { it.method == java.util.zip.ZipEntry.STORED })
            assertTrue(names.take(3).all { zip.getEntry(it).method == java.util.zip.ZipEntry.DEFLATED })
            val expected = pageFilesOf(first) + pageFilesOf(second)
            stored.forEachIndexed { i, entry ->
                assertArrayEquals(expected[i].readBytes(), zip.getInputStream(entry).readBytes())
            }
            // The README is the asset, as it is.
            assertArrayEquals(
                context.assets.open(ArchiveFormat.README_ASSET).use { it.readBytes() },
                zip.getInputStream(zip.getEntry("README.txt")).readBytes(),
            )
        }

        val session = ArchiveReader().open(FileInputStream(file), strict = true)
        session.use {
            val manifest = it.index.manifest
            assertEquals(2, manifest.formatVersion)
            assertEquals(TimeCodec.ParsedTime(clock.millis(), 60), manifest.exportedAt)
            assertEquals("0.1.0-test", manifest.appVersionName)
            assertEquals(7L, manifest.appVersionCode)
            val receipts = it.index.receipts
            assertEquals(listOf(first, second), receipts.map { r -> r.uuid })
            val firstRow = database.findReceiptByUuid(first)!!
            assertEquals(firstRow.deletedAt, receipts[0].deletedAtMillis)
            assertEquals("Line one\nLine two · ünïcode", receipts[1].note)
            assertEquals(pageFilesOf(first).map { f -> f.name }, receipts[0].pages.map { p -> p.fileName })
        }
        // An export never writes to the database or filesDir.
        assertEquals(before, appFiles())
    }

    /** Values no app version writes, put into the database by hand: the receipt is exported all the same, and imports. */
    @Test
    fun aValueThatCannotBeExported_neverLeavesOutItsReceipt() = runTest {
        val uuid = save(listOf(jpegBytes()))
        database.openHelper.writableDatabase.execSQL(
            "UPDATE receipts SET manual_merchant = ' two' || char(10) || 'lines ', manual_date = 'yesterday', manual_total = '12.5', " +
                "manual_sign = ' ', manual_currency = 'dollar', assumed_currency = 'cad'",
        )
        val result = export()
        assertTrue(result.toString(), result is ExportResult.Saved)
        assertEquals(0, (result as ExportResult.Saved).skippedReceipts)
        ArchiveReader().open(FileInputStream(docs.file(docs.uri("backup.zip"))), strict = true).use {
            val receipt = it.index.receipts.single()
            assertEquals(uuid, receipt.uuid)
            assertEquals(1, receipt.pages.size)
            assertEquals(ReceiptValues(manualMerchant = "two lines"), receipt.values)
        }
    }

    @Test
    fun anEmptyVault_isSavedAsAValidArchive() {
        val result = export()
        assertTrue(result is ExportResult.Saved)
        assertEquals(0, (result as ExportResult.Saved).receiptCount)
        ArchiveReader().open(FileInputStream(docs.file(docs.uri("backup.zip"))), strict = true).use {
            assertTrue(it.index.receipts.isEmpty())
            assertNull(it.nextImage())
        }
    }

    /**
     * docs/CONSTRAINTS.md, rule 3: app-internal state is never exported (an exported delete marker could delete a
     * receipt on import). With a delete marker, a pre-upgrade database copy, a staged page, preferences and a stray file
     * in a receipt's directory on the phone, the archive holds only its three text entries and the pages of the rows.
     */
    @Test
    fun appInternalStateIsNeverExported() = runTest {
        val uuid = save(listOf(jpegBytes()))
        val other = files.newReceiptUuid()
        files.writeDeleteMarker(other)
        File(context.filesDir, "db-backups/0001-v1-to-v2").apply { mkdirs() }.resolve("receipts.db").writeText("copy")
        files.stagingDir(other).apply { mkdirs() }.resolve("${files.newPageUuid()}.jpg").writeBytes(jpegBytes())
        context.getSharedPreferences("export_test_prefs", Context.MODE_PRIVATE).edit().putBoolean("seen", true).commit()
        File(files.receiptDir(uuid), "stray.jpg").writeBytes(jpegBytes())

        val result = export()

        assertTrue(result.toString(), result is ExportResult.Saved)
        val file = docs.file(docs.uri("backup.zip"))
        ZipFile(file).use { zip ->
            val names = zip.entries().toList().map { it.name }
            assertEquals(listOf("README.txt", "manifest.json", "receipts.json", "receipts/$uuid/1.jpg"), names)
            val text = listOf("manifest.json", "receipts.json").joinToString("\n") {
                zip.getInputStream(zip.getEntry(it)).readBytes().toString(Charsets.UTF_8)
            }
            listOf(other, "pending-deletes", "db-backups", "staging", "export_test_prefs", "stray").forEach {
                assertFalse("The archive's metadata names $it", text.contains(it))
            }
        }
    }

    // ---- The check after writing catches every write problem ----

    private fun assertFailedAndDeleted(result: ExportResult, code: String) {
        assertTrue(result.toString(), result is ExportResult.Failed)
        result as ExportResult.Failed
        assertEquals(code, result.code)
        assertFalse(result.cancelled)
        assertTrue(result.fileDeleted)
        assertEquals(listOf(docs.uri("backup.zip")), docs.deleted)
        assertFalse(docs.file(docs.uri("backup.zip")).exists())
    }

    /** Changes what reaches the document after [offset] bytes: [transform] gets each byte's position. */
    private class Corrupting(out: OutputStream, private val transform: (position: Long, byte: Int) -> Int?) : FilterOutputStream(out) {
        private var position = 0L

        override fun write(b: Int) {
            transform(position++, b)?.let { out.write(it) }
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            for (i in off until off + len) write(b[i].toInt() and 0xFF)
        }
    }

    @Test
    fun verify_catchesAFlippedByte() = runTest {
        save(listOf(noisyJpegBytes()))
        // A byte inside the image data (after the text entries): only the whole-file check can see it.
        docs.wrapOutput = { out -> Corrupting(out) { position, b -> if (position == 20_000L) b xor 0x01 else b } }
        val before = appFiles()

        assertFailedAndDeleted(export(), ExportResult.CODE_VERIFY)
        assertEquals(before, appFiles())
    }

    @Test
    fun verify_catchesADroppedTail() = runTest {
        save(listOf(noisyJpegBytes()))
        docs.wrapOutput = { out -> Corrupting(out) { position, b -> if (position < 10_000L) b else null } }

        assertFailedAndDeleted(export(), ExportResult.CODE_VERIFY)
    }

    @Test
    fun verify_catchesOldBytesLeftAfterTheEnd_ofAReplacedFileUnderANonTruncatingW() = runTest {
        save(listOf(jpegBytes()))
        docs.file(docs.uri("backup.zip")).writeBytes(ByteArray(3_000_000) { 0x5A })
        docs.truncates = false

        assertFailedAndDeleted(export(), ExportResult.CODE_VERIFY)
    }

    @Test
    fun verify_aDestinationThatCannotBeReadBack_fails() = runTest {
        save(listOf(jpegBytes()))
        docs.readable = false

        assertFailedAndDeleted(export(), ExportResult.CODE_VERIFY)
    }

    @Test
    fun savingOverAnExistingLongerFile_withWt_replacesIt() = runTest {
        save(listOf(jpegBytes()))
        val file = docs.file(docs.uri("backup.zip"))
        file.writeBytes(ByteArray(3_000_000) { 0x5A })

        val result = export()

        assertTrue(result.toString(), result is ExportResult.Saved)
        assertEquals(file.length(), (result as ExportResult.Saved).fileBytes)
        assertTrue(file.length() < 3_000_000)
        ZipFile(file).use { assertEquals(4, it.size()) }
    }

    @Test
    fun aFailedDeleteNamesTheUnfinishedFile() = runTest {
        save(listOf(jpegBytes()))
        docs.readable = false
        docs.deletable = false

        val result = export() as ExportResult.Failed

        assertEquals(ExportResult.CODE_VERIFY, result.code)
        assertFalse(result.fileDeleted)
        assertEquals("backup.zip", result.fileName)
    }

    @Test
    fun aWriteErrorFails_andDeletesTheDocument() = runTest {
        save(listOf(noisyJpegBytes()))
        docs.wrapOutput = { out ->
            object : FilterOutputStream(out) {
                var written = 0L
                override fun write(b: ByteArray, off: Int, len: Int) {
                    written += len
                    if (written > 10_000) throw java.io.IOException("No space left on the USB stick")
                    out.write(b, off, len)
                }
            }
        }

        assertFailedAndDeleted(export(), ExportResult.CODE_WRITE)
    }

    @Test
    fun cancelDuringTheWrite_deletesTheDocument_andReleasesTheGate() = runBlocking {
        val trashed = save(listOf(noisyJpegBytes()))
        repo.moveToTrash(database.findReceiptByUuid(trashed)!!.id)
        save(listOf(noisyJpegBytes(), noisyJpegBytes()))
        val cancel = CancelSignal()
        docs.wrapOutput = { out ->
            object : FilterOutputStream(out) {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    out.write(b, off, len)
                    cancel.cancel()
                }
            }
        }
        val before = appFiles()

        val result = export(cancel = cancel) as ExportResult.Failed

        assertTrue(result.cancelled)
        assertNull(result.code)
        assertTrue(result.fileDeleted)
        assertFalse(docs.file(docs.uri("backup.zip")).exists())
        assertEquals(before, appFiles())
        // The gate is released: a permanent delete goes through at once.
        val row = database.findReceiptByUuid(trashed)!!
        val deleted = withTimeout(5_000) { repo.deletePermanently(listOf(TrashedRef(row.id, row.deletedAt!!))) }
        assertEquals(1, deleted.deleted)
    }

    @Test
    fun cancelBeforeWriting_deletesTheEmptyDocumentTheSaveScreenCreated() = runTest {
        save(listOf(jpegBytes()))
        createdBySaveScreen()
        val cancel = CancelSignal().apply { cancel() }

        val result = export(cancel = cancel) as ExportResult.Failed

        assertTrue(result.cancelled)
        assertTrue(result.fileDeleted)
        assertFalse(result.fileUntouched)
        assertEquals(0, docs.outputOpens)
        assertFalse(docs.file(docs.uri("backup.zip")).exists())
    }

    @Test
    fun cancelBeforeWriting_leavesAnEarlierBackupChosenToBeReplacedByteIdentical() = runTest {
        save(listOf(jpegBytes()))
        docs.file(docs.uri("backup.zip")).writeBytes(oldBackup)

        assertLeftUntouched(export(cancel = CancelSignal().apply { cancel() }), code = null, cancelled = true)
    }

    @Test
    fun cancelWhileReadingReceipts_leavesAnEarlierBackupByteIdentical() = runTest {
        save(listOf(noisyJpegBytes()))
        save(listOf(noisyJpegBytes()))
        docs.file(docs.uri("backup.zip")).writeBytes(oldBackup)
        val cancel = CancelSignal()
        // Cancel during the first read of the page files ("Reading receipts…").
        val exporter = ArchiveExporter(
            repository = repo,
            files = files,
            documents = docs.documents,
            clock = clock,
            appVersionName = "test",
            appVersionCode = 1,
            readme = { ByteArray(0) },
        )
        val result = runBlocking {
            exporter.export(docs.uri("backup.zip"), cancel) { progress ->
                if (progress.phase == ExportPhase.READING) cancel.cancel()
            }
        }

        assertLeftUntouched(result, code = null, cancelled = true)
    }

    @Test
    fun failuresBeforeWriting_leaveAnEarlierBackupByteIdentical() = runTest {
        save(listOf(jpegBytes()))
        docs.file(docs.uri("backup.zip")).writeBytes(oldBackup)

        // receipts.json above its limit: found by a dry run before the document is opened (and truncated).
        assertLeftUntouched(export(exporter = exporter(receiptsJsonMaxBytes = 200)), ExportResult.CODE_TOO_LARGE)
        // The README cannot be read.
        val noReadme = ArchiveExporter(
            repository = repo,
            files = files,
            documents = docs.documents,
            clock = clock,
            appVersionName = "test",
            appVersionCode = 1,
            readme = { throw java.io.IOException("asset missing") },
        )
        assertLeftUntouched(export(exporter = noReadme), ExportResult.CODE_OTHER)
    }

    @Test
    fun aProviderWithoutSizes_leavesANeverOpenedDocumentAlone() = runTest {
        save(listOf(jpegBytes()))
        createdBySaveScreen()
        docs.sizeKnown = false

        val result = export(cancel = CancelSignal().apply { cancel() }) as ExportResult.Failed

        assertTrue(result.fileUntouched)
        assertTrue(docs.file(docs.uri("backup.zip")).exists())
    }

    // ---- Left out and counted, still saved ----

    @Test
    fun missingEmptyAndInvalidPages_andAnInvalidReceiptRow_areLeftOutAndCounted() = runTest {
        val intact = save(listOf(jpegBytes(), jpegBytes(width = 20), jpegBytes(width = 30)))
        val pages = pageFilesOf(intact)
        // Page 1 missing, page 2 empty, page 3 intact.
        assertTrue(pages[0].delete())
        pages[1].writeBytes(ByteArray(0))
        val other = save(listOf(jpegBytes()))
        val db = database.openHelper.writableDatabase
        // A page row whose file name fails validation.
        db.execSQL(
            "INSERT INTO receipt_pages (receipt_id, page_index, file_name) VALUES (?, 1, '../../evil.jpg')",
            arrayOf<Any>(database.findReceiptByUuid(other)!!.id),
        )
        // A receipt row whose uuid is not canonical, with a page.
        db.execSQL(
            "INSERT INTO receipts (uuid, captured_at, captured_utc_offset_min, added_at, source, note, updated_at) " +
                "VALUES ('NOT-A-UUID', 1795000000000, 0, 1795000000000, 'scan', NULL, 1795000000000)",
        )
        db.execSQL(
            "INSERT INTO receipt_pages (receipt_id, page_index, file_name) " +
                "SELECT id, 0, '0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.jpg' FROM receipts WHERE uuid = 'NOT-A-UUID'",
        )

        val result = export()

        assertTrue(result.toString(), result is ExportResult.Saved)
        result as ExportResult.Saved
        assertEquals(2, result.receiptCount)
        assertEquals(2, result.pageCount)
        assertEquals(3, result.unreadablePages)
        assertEquals(1, result.skippedReceipts)
        ArchiveReader().open(FileInputStream(docs.file(docs.uri("backup.zip"))), strict = true).use { session ->
            val receipts = session.index.receipts
            assertEquals(listOf(intact, other), receipts.map { it.uuid })
            // The intact page is renumbered without a gap and keeps its page id.
            assertEquals(listOf(pages[2].name), receipts[0].pages.map { it.fileName })
            assertEquals(1, receipts[1].pages.size)
            val entry = session.nextImage()!!
            assertEquals("receipts/$intact/1.jpg", ArchiveFormat.pageEntryName(intact, 0, entry.page.extension))
        }

        // The archive is restorable: on an empty phone both receipts come back with the pages the backup holds.
        val emptyPhone = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()
        try {
            context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
            val restorer = ArchiveRestorer(
                ReceiptRepository(emptyPhone.receiptDao(), files, context.contentResolver, clock),
                files,
                docs.documents,
                clock,
            )
            val summary = runBlocking { restorer.restore(docs.uri("backup.zip"), CancelSignal()) {} }
            assertEquals(2, summary.added)
            assertEquals(0, summary.failed)
            assertEquals(1, emptyPhone.pagesOfReceipt(emptyPhone.findReceiptByUuid(intact)!!.id).size)
        } finally {
            emptyPhone.close()
        }
    }

    @Test
    fun aPageThatChangesBetweenTheTwoReads_failsWithExportChanged() = runTest {
        save(listOf(noisyJpegBytes()))
        val flipping: (File) -> InputStream = { file ->
            val bytes = file.readBytes().also { it[it.size / 2] = (it[it.size / 2].toInt() xor 0x40).toByte() }
            ByteArrayInputStream(bytes)
        }

        assertFailedAndDeleted(export(exporter = exporter(openForCopy = flipping)), ExportResult.CODE_CHANGED)
    }

    @Test
    fun aPageThatGrowsBetweenTheTwoReads_failsWithExportChanged() = runTest {
        save(listOf(jpegBytes()))
        val growing: (File) -> InputStream = { file -> ByteArrayInputStream(file.readBytes() + byteArrayOf(1, 2, 3)) }

        assertFailedAndDeleted(export(exporter = exporter(openForCopy = growing)), ExportResult.CODE_CHANGED)
    }

    @Test
    fun receiptsJsonAboveTheCap_failsWithExportTooLarge() = runTest {
        repeat(3) { save(listOf(jpegBytes())) }
        createdBySaveScreen()

        assertFailedAndDeleted(export(exporter = exporter(receiptsJsonMaxBytes = 500)), ExportResult.CODE_TOO_LARGE)
    }

    @Test
    fun aNoteWithAnUnpairedSurrogate_isExportedWithU_FFFD_andThePhonesNoteIsUntouched() = runTest {
        val uuid = save(listOf(jpegBytes()))
        repo.updateNote(database.findReceiptByUuid(uuid)!!.id, "Shop")
        // A note as SQLite could hand back a lone surrogate (it cannot come from a keyboard).
        val odd = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun allReceiptsWithPages(): List<ReceiptWithPages> = real.allReceiptsWithPages().map {
                it.copy(receipt = it.receipt.copy(note = "Shop \uD83E and \uDDFE café"))
            }
        }
        val exporter = ArchiveExporter(
            repository = ReceiptRepository(odd, files, context.contentResolver, clock),
            files = files,
            documents = docs.documents,
            clock = clock,
            appVersionName = "test",
            appVersionCode = 1,
            readme = { ByteArray(0) },
        )

        val result = export(exporter = exporter) as ExportResult.Saved

        assertEquals(1, result.receiptCount)
        assertEquals(1, result.pageCount)
        assertEquals(0, result.skippedReceipts)
        ArchiveReader().open(FileInputStream(docs.file(docs.uri("backup.zip"))), strict = true).use {
            assertEquals("Shop \uFFFD and \uFFFD café", it.index.receipts.single().note)
        }
        assertEquals("Shop", database.findReceiptByUuid(uuid)!!.note)
    }

    @Test
    fun aReceiptWithAnUnknownSource_isLeftOutAndCounted() = runTest {
        val kept = save(listOf(jpegBytes()))
        database.openHelper.writableDatabase.execSQL(
            "INSERT INTO receipts (uuid, captured_at, captured_utc_offset_min, added_at, source, note, updated_at) " +
                "VALUES ('0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4e', 1795000000000, 0, 1795000000000, 'camera', NULL, 1795000000000)",
        )

        val result = export() as ExportResult.Saved

        assertEquals(1, result.receiptCount)
        assertEquals(1, result.skippedReceipts)
        ArchiveReader().open(FileInputStream(docs.file(docs.uri("backup.zip"))), strict = true).use {
            assertEquals(listOf(kept), it.index.receipts.map { r -> r.uuid })
        }
    }

    @Test
    fun aDatabaseThatCannotBeRead_failsWithExportRead() {
        val failing = object : DelegatingReceiptDao(database.receiptDao()) {
            override suspend fun allReceiptsWithPages(): List<ReceiptWithPages> = throw SQLiteException("disk I/O error")
        }
        val exporter = ArchiveExporter(
            repository = ReceiptRepository(failing, files, context.contentResolver, clock),
            files = files,
            documents = docs.documents,
            clock = clock,
            appVersionName = "test",
            appVersionCode = 1,
            readme = { ByteArray(0) },
        )
        createdBySaveScreen()

        assertFailedAndDeleted(export(exporter = exporter), ExportResult.CODE_READ)

        // The same failure with an earlier backup chosen to be replaced leaves it as it was.
        docs.deleted.clear()
        docs.file(docs.uri("backup.zip")).writeBytes(oldBackup)
        assertLeftUntouched(export(exporter = exporter), ExportResult.CODE_READ)
    }

    @Test
    fun aClosedDatabase_failsWithExportRead_andIsNoCancellation() {
        createdBySaveScreen()
        database.close()

        assertFailedAndDeleted(export(), ExportResult.CODE_READ)
    }
}
