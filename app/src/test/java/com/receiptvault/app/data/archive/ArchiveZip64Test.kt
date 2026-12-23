package com.receiptvault.app.data.archive

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.FileTrees
import com.receiptvault.app.data.ReceiptValues
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipFile
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * An archive with more than 65,535 entries: the writer ends it with ZIP64 records (ZipFile reads them), and the stream
 * reader reads every entry. Images never come near 4 GB, so only the central directory and its end record need ZIP64.
 */
@RunWith(AndroidJUnit4::class)
class ArchiveZip64Test {

    private val file = File.createTempFile("zip64", ".zip")

    @After
    fun tearDown() {
        file.delete()
    }

    private fun sha256(bytes: ByteArray) =
        FileTrees.sha256Hex(MessageDigest.getInstance("SHA-256").apply { update(bytes) })

    @Test
    fun moreThan65535Entries_zip64EndRecords_andTheStreamReaderReadsEveryEntry() {
        val receiptsCount = 661
        val pagesPerReceipt = 100
        val random = java.util.Random(7)
        fun uuid() = UUID(random.nextLong(), random.nextLong()).let {
            // A version-4 UUID string, lowercase.
            UUID.fromString(it.toString().replaceRange(14, 15, "4").replaceRange(19, 20, "8")).toString()
        }
        fun pageBytes(r: Int, p: Int) = ByteBuffer.allocate(8).putInt(r).putInt(p).array()
        val receipts = (0 until receiptsCount).map { r ->
            ArchiveReceipt(
                uuid = uuid(),
                source = "scan",
                capturedAtMillis = 1_795_000_000_000L + r,
                capturedOffsetMinutes = 0,
                addedAtMillis = 1_795_000_000_000L + r,
                updatedAtMillis = 1_795_000_000_000L + r,
                deletedAtMillis = null,
                note = null,
                values = ReceiptValues(),
                pages = (0 until pagesPerReceipt).map { p ->
                    val bytes = pageBytes(r, p)
                    ArchivePage(uuid(), "jpg", bytes.size.toLong(), sha256(bytes))
                },
            )
        }
        val entries = receiptsCount * pagesPerReceipt
        assertTrue(entries > 65_535)

        val manifest = ArchiveManifest.of(receipts, TimeCodec.ParsedTime(1_795_000_000_000, 0), "test", 1)
        ArchiveWriter(BufferedOutputStream(FileOutputStream(file)), 1_795_000_000_000).use { writer ->
            writer.writeTextEntry(ArchiveFormat.README_ENTRY) { it.write("readme".toByteArray()) }
            writer.writeTextEntry(ArchiveFormat.MANIFEST_ENTRY) { ArchiveJson.writeManifest(it, manifest) }
            writer.writeTextEntry(ArchiveFormat.RECEIPTS_ENTRY) { ArchiveJson.writeReceipts(it, receipts) }
            receipts.forEachIndexed { r, receipt ->
                receipt.pages.forEachIndexed { p, page ->
                    val bytes = pageBytes(r, p)
                    val crc = CRC32().apply { update(bytes) }.value
                    writer.writeStoredEntry(ArchiveFormat.pageEntryName(receipt.uuid, p, page.extension), page.bytes, crc) {
                        it.write(bytes)
                    }
                }
            }
            writer.finish()
        }

        // The ZIP64 end of central directory record (signature 0x06064b50) and its locator (0x07064b50).
        val tail = RandomAccessFile(file, "r").use { raf ->
            val size = minOf(raf.length(), 256L).toInt()
            ByteArray(size).also {
                raf.seek(raf.length() - size)
                raf.readFully(it)
            }
        }
        fun containsSignature(sig: Int): Boolean {
            val le = byteArrayOf(sig.toByte(), (sig ushr 8).toByte(), (sig ushr 16).toByte(), (sig ushr 24).toByte())
            return (0..tail.size - 4).any { i -> (0 until 4).all { tail[i + it] == le[it] } }
        }
        assertTrue("ZIP64 end record", containsSignature(0x06064b50))
        assertTrue("ZIP64 end locator", containsSignature(0x07064b50))
        ZipFile(file).use { assertEquals(entries + 3, it.size()) }

        // The stream reader, in the export's strict mode, reads every entry once with the right size and SHA-256.
        val session = ArchiveReader().open(FileInputStream(file), strict = true)
        session.use {
            assertEquals(receipts, it.index.receipts)
            var read = 0
            while (true) {
                val entry = it.nextImage() ?: break
                assertEquals(PageReadResult.OK, entry.read(null))
                read++
            }
            assertEquals(entries, read)
            assertTrue(it.missingEntries().isEmpty())
            val (length, _) = it.drainSource()
            assertEquals(file.length(), length)
        }
    }
}
