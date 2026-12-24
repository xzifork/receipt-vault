package com.receiptvault.app.testutil

import android.net.Uri
import com.receiptvault.app.data.FileTrees
import com.receiptvault.app.data.ReceiptValues
import com.receiptvault.app.data.archive.ArchiveDocuments
import com.receiptvault.app.data.archive.ArchiveFormat
import com.receiptvault.app.data.archive.ArchiveJson
import com.receiptvault.app.data.archive.ArchiveManifest
import com.receiptvault.app.data.archive.ArchivePage
import com.receiptvault.app.data.archive.ArchiveReceipt
import com.receiptvault.app.data.archive.TimeCodec
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Documents the owner "picked", as files in a temporary directory outside the app's data directory, addressed by
 * `content://` URIs. Every function of [documents] can be changed by a test (failing, corrupting or blocking streams).
 */
class TempDocuments {
    val dir: File = Files.createTempDirectory("picked-documents").toFile()

    fun uri(name: String): Uri = Uri.parse("content://com.receiptvault.test.documents/$name")

    fun file(uri: Uri): File = File(dir, uri.lastPathSegment!!)

    /** Wraps every output stream (to corrupt, drop or block what is written). */
    @Volatile
    var wrapOutput: (OutputStream) -> OutputStream = { it }

    /** Wraps every input stream. */
    @Volatile
    var wrapInput: (InputStream) -> InputStream = { it }

    /** False: opening for reading fails, like a destination that cannot be read back. */
    @Volatile
    var readable = true

    /** False: delete fails, like a provider without delete support. */
    @Volatile
    var deletable = true

    /** False: the provider reports no size. */
    @Volatile
    var sizeKnown = true

    /** False: writing does not truncate, like a provider whose "w" keeps old bytes after the end. */
    @Volatile
    var truncates = true

    val deleted = mutableListOf<Uri>()
    var outputOpens = 0
        private set
    var inputOpens = 0
        private set

    val documents = ArchiveDocuments(
        openOutput = { uri ->
            outputOpens++
            val file = file(uri)
            wrapOutput(if (truncates) FileOutputStream(file) else NonTruncatingOutputStream(file))
        },
        openInput = { uri ->
            inputOpens++
            if (!readable) throw FileNotFoundException("Cannot read $uri")
            wrapInput(FileInputStream(file(uri)))
        },
        delete = { uri ->
            if (deletable) {
                deleted += uri
                file(uri).delete()
                !file(uri).exists()
            } else {
                false
            }
        },
        displayName = { uri -> uri.lastPathSegment },
        size = { uri -> if (sizeKnown) file(uri).takeIf { it.exists() }?.length() else null },
    )

    fun cleanUp() {
        dir.deleteRecursively()
    }

    /** Writes from the start of [file] without truncating it. */
    private class NonTruncatingOutputStream(file: File) : OutputStream() {
        private val raf = RandomAccessFile(file, "rw")

        override fun write(b: Int) = raf.write(b)

        override fun write(b: ByteArray, off: Int, len: Int) = raf.write(b, off, len)

        override fun close() = raf.close()
    }
}

fun sha256Hex(bytes: ByteArray): String =
    FileTrees.sha256Hex(MessageDigest.getInstance("SHA-256").apply { update(bytes) })

fun sha256Hex(file: File): String = sha256Hex(file.readBytes())

/** A new random canonical UUID. */
fun randomUuid(): String = UUID.randomUUID().toString()

/** One ZIP entry for [zipBytes]: STORED (with its real size and CRC-32) or DEFLATED. */
class ZipItem(val name: String, val bytes: ByteArray, val stored: Boolean = true)

/** A ZIP file of [items], in that order, written with java.util.zip (no checks). */
fun zipBytes(items: List<ZipItem>): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        for (item in items) {
            val entry = ZipEntry(item.name)
            if (item.stored) {
                entry.method = ZipEntry.STORED
                entry.size = item.bytes.size.toLong()
                entry.compressedSize = item.bytes.size.toLong()
                entry.crc = CRC32().apply { update(item.bytes) }.value
            } else {
                entry.method = ZipEntry.DEFLATED
            }
            zip.putNextEntry(entry)
            zip.write(item.bytes)
            zip.closeEntry()
        }
    }
    return out.toByteArray()
}

/** A receipt for a hand-built archive, with its page images by page. */
class TestArchiveReceipt(val receipt: ArchiveReceipt, val images: List<ByteArray>)

/** [images] as the pages of a new archive receipt (ids random unless given), with every column set. */
fun testArchiveReceipt(
    images: List<Pair<String, ByteArray>>,
    uuid: String = randomUuid(),
    source: String = "scan",
    capturedAtMillis: Long = 1_795_000_000_000,
    capturedOffsetMinutes: Int = 60,
    addedAtMillis: Long = capturedAtMillis,
    updatedAtMillis: Long = addedAtMillis,
    deletedAtMillis: Long? = null,
    note: String? = null,
    values: ReceiptValues = ReceiptValues(),
    pageIds: List<String> = images.map { randomUuid() },
) = TestArchiveReceipt(
    ArchiveReceipt(
        uuid = uuid,
        source = source,
        capturedAtMillis = capturedAtMillis,
        capturedOffsetMinutes = capturedOffsetMinutes,
        addedAtMillis = addedAtMillis,
        updatedAtMillis = updatedAtMillis,
        deletedAtMillis = deletedAtMillis,
        note = note,
        values = values,
        pages = images.mapIndexed { i, (ext, bytes) -> ArchivePage(pageIds[i], ext, bytes.size.toLong(), sha256Hex(bytes)) },
    ),
    images.map { it.second },
)

/** The entry name of page [position] of [receipt]. */
fun entryName(receipt: ArchiveReceipt, position: Int): String =
    ArchiveFormat.pageEntryName(receipt.uuid, position, receipt.pages[position].extension)

/**
 * The entries of a valid archive of [receipts], in the writer's order: README, manifest, receipts.json, images. Tests
 * change the list (drop, reorder, corrupt, add) and write it with [zipBytes].
 */
fun archiveItems(
    receipts: List<TestArchiveReceipt>,
    manifest: ArchiveManifest = ArchiveManifest.of(
        receipts.map { it.receipt },
        TimeCodec.ParsedTime(1_795_100_000_000, 60),
        "test",
        1,
    ),
    receiptsJson: ByteArray = ByteArrayOutputStream().also { ArchiveJson.writeReceipts(it, receipts.map { r -> r.receipt }) }
        .toByteArray(),
    manifestJson: ByteArray = ByteArrayOutputStream().also { ArchiveJson.writeManifest(it, manifest) }.toByteArray(),
): MutableList<ZipItem> = mutableListOf(
    ZipItem(ArchiveFormat.README_ENTRY, "Receipt Vault backup".toByteArray(), stored = false),
    ZipItem(ArchiveFormat.MANIFEST_ENTRY, manifestJson, stored = false),
    ZipItem(ArchiveFormat.RECEIPTS_ENTRY, receiptsJson, stored = false),
).apply {
    for (r in receipts) {
        r.images.forEachIndexed { i, bytes -> add(ZipItem(entryName(r.receipt, i), bytes)) }
    }
}
