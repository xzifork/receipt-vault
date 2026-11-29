package com.receiptvault.app.data.archive

import java.io.EOFException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/** Why a whole file is refused (docs/plans/step-4-zip-export-restore.md, section 5.2). [code] is for a report. */
enum class RestoreRefusal(val code: String) {
    /** Not a ZIP stream, a foreign ZIP, or the wrong `format`. */
    NOT_BACKUP("restore-not-backup"),

    /** `format_version` above what this app reads. */
    NEWER("restore-newer"),

    /** The index (manifest.json, receipts.json) breaks a rule of the format. */
    DAMAGED("restore-damaged"),

    /** The file could not be opened or read (a provider error). */
    UNREADABLE("restore-unreadable"),

    /** Not enough free storage for what would be added. */
    NO_SPACE("restore-no-space"),

    /** Anything else (for example the phone's own receipts could not be read); logged. */
    OTHER("restore-other"),
}

/** The whole file is refused; nothing on the phone was changed. */
class ArchiveRefusedException(
    val reason: RestoreRefusal,
    message: String,
    cause: Throwable? = null,
    /** For [RestoreRefusal.NO_SPACE]: how many more bytes must be freed. */
    val bytesToFree: Long = 0,
) : IOException(message, cause)

/**
 * The archive stream cannot be read any further (a broken ZIP structure, a truncation, an entry longer than declared,
 * too many skipped bytes, a provider error). Ends the reading of images; what was complete stays usable.
 */
class ArchiveStreamBrokenException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * An I/O error of the source stream itself (the content provider), carried through `ZipInputStream` and the JSON
 * reader unchanged, so it is never mistaken for a damaged archive.
 */
private class SourceReadException(cause: IOException) : RuntimeException(cause)

/** What reading one expected image entry gave (section 5.3). */
enum class PageReadResult {
    /** Exactly the declared bytes with the recorded SHA-256 (and, by `ZipInputStream`, a correct CRC-32). */
    OK,

    /** Fewer bytes than declared. */
    SHORT,

    /** The right size, a different SHA-256. */
    WRONG_SHA256,

    /** A ZIP error inside the entry (CRC, invalid data, unsupported method). */
    CORRUPT,

    /** The bytes were read and checked, but writing them to the sink failed (for example a full storage). */
    SINK_FAILED,
}

/**
 * Reads an archive once, front to back, as a stream (section 5.3): no random access and no local copy. No path ever
 * comes from the archive: expected entry names are built from the validated index and matched by exact string
 * comparison; anything else is read through (bounded) and never written anywhere.
 *
 * Open with [open], which reads README.txt, manifest.json and receipts.json and checks all of section 5.2's index
 * rules; then call [Session.nextImage] until it returns null.
 */
class ArchiveReader(private val limits: Limits = Limits()) {

    data class Limits(
        val manifestMaxBytes: Long = ArchiveFormat.MANIFEST_MAX_BYTES,
        val receiptsMaxBytes: Long = ArchiveFormat.RECEIPTS_JSON_MAX_BYTES,
        val skippedMaxBytes: Long = ArchiveFormat.SKIPPED_MAX_BYTES,
    )

    /** The parsed and checked index. */
    class Index(val manifest: ArchiveManifest, val receipts: List<ArchiveReceipt>)

    /** One page of the index: receipt [receiptIndex] (in [Index.receipts] order), page [pageIndex]. */
    data class PageRef(val receiptIndex: Int, val pageIndex: Int)

    /**
     * Opens [source] and reads the index. Throws [ArchiveRefusedException] when the whole file must be refused. With
     * [strict] (the export's check), the archive must be exactly what the writer writes: README.txt first, then the
     * index, then only the expected images, each once, and no directory or other entry.
     *
     * The session owns [source] and closes it.
     */
    fun open(source: InputStream, strict: Boolean = false): Session {
        val session = Session(source, strict)
        try {
            session.readIndex()
        } catch (e: Throwable) {
            session.close()
            throw classifyIndexFailure(e)
        }
        return session
    }

    private fun classifyIndexFailure(e: Throwable): Throwable = when (e) {
        is ArchiveRefusedException -> e
        is SourceReadException -> ArchiveRefusedException(RestoreRefusal.UNREADABLE, "The file could not be read", e.cause)
        is SecurityException -> ArchiveRefusedException(RestoreRefusal.UNREADABLE, "No permission to read the file", e)
        is ArchiveStreamBrokenException -> ArchiveRefusedException(RestoreRefusal.DAMAGED, e.message ?: "Broken", e)
        // ZipException, EOFException (a truncated file), malformed names and anything else of the ZIP structure.
        is IOException, is IllegalArgumentException -> ArchiveRefusedException(RestoreRefusal.DAMAGED, "Damaged index", e)
        else -> e
    }

    inner class Session internal constructor(source: InputStream, private val strict: Boolean) : AutoCloseable {
        private val counting = CountingStream(source)
        private val zip = ZipInputStream(SourceGuard(counting))
        private val buffer = ByteArray(BUFFER_BYTES)
        private var skippedBytes = 0L
        private var expected: Map<String, PageRef> = emptyMap()
        private val seen = HashSet<String>()
        private var pending: ImageEntry? = null
        private var ended = false

        lateinit var index: Index
            private set

        /** Image bytes read so far (expected entries only), for progress. */
        var imageBytesRead: Long = 0
            private set

        internal fun readIndex() {
            var readmeSeen = false
            var entry = nextEntry() ?: throw notBackup("No ZIP entries")
            while (entry.name != ArchiveFormat.MANIFEST_ENTRY) {
                when {
                    strict -> {
                        if (entry.name != ArchiveFormat.README_ENTRY || readmeSeen) throw notBackup("Unexpected ${entry.name}")
                        readmeSeen = true
                        skip(beforeIndex = true)
                    }
                    entry.isDirectory -> skip(beforeIndex = true)
                    entry.name == ArchiveFormat.README_ENTRY && !readmeSeen -> {
                        readmeSeen = true
                        skip(beforeIndex = true)
                    }
                    else -> throw notBackup("Unexpected entry before manifest.json: ${entry.name}")
                }
                entry = nextEntry() ?: throw notBackup("No manifest.json")
            }
            if (strict && !readmeSeen) throw notBackup("No README.txt")

            val manifestBytes = readSmallEntry(limits.manifestMaxBytes)
                ?: throw ArchiveRefusedException(RestoreRefusal.DAMAGED, "manifest.json is too large")
            val manifest = ArchiveJson.readManifest(manifestBytes)

            entry = nextEntry() ?: throw damaged("No receipts.json")
            while (entry.isDirectory && !strict) {
                skip(beforeIndex = true)
                entry = nextEntry() ?: throw damaged("No receipts.json")
            }
            if (entry.name != ArchiveFormat.RECEIPTS_ENTRY) throw damaged("Expected receipts.json, found ${entry.name}")
            val capped = CappedInputStream(zip, limits.receiptsMaxBytes)
            val receipts = ArchiveJson.readReceipts(capped)
            // Read to the end of the entry (the reader already did; this proves it), so its CRC-32 was checked.
            if (capped.read(buffer) >= 0) throw damaged("Content after receipts.json's JSON value")

            checkTotals(manifest, receipts)
            index = Index(manifest, receipts)
            expected = buildMap {
                receipts.forEachIndexed { r, receipt ->
                    receipt.pages.forEachIndexed { p, page ->
                        put(ArchiveFormat.pageEntryName(receipt.uuid, p, page.extension), PageRef(r, p))
                    }
                }
            }
        }

        private fun checkTotals(manifest: ArchiveManifest, receipts: List<ArchiveReceipt>) {
            val pages = receipts.sumOf { it.pages.size }
            val bytes = try {
                receipts.fold(0L) { sum, r -> r.pages.fold(sum) { s, p -> Math.addExact(s, p.bytes) } }
            } catch (e: ArithmeticException) {
                throw damaged("image_bytes overflows")
            }
            if (manifest.receiptCount != receipts.size ||
                manifest.trashedReceiptCount != receipts.count { it.deletedAtMillis != null } ||
                manifest.pageCount != pages ||
                manifest.imageBytes != bytes
            ) {
                throw damaged("The manifest's counts do not match receipts.json")
            }
        }

        /**
         * The next expected image entry, or null at the end of the archive. Directory and unknown entries are read
         * through, bounded by [Limits.skippedMaxBytes] together; in strict mode any of them is an error. An entry seen
         * before is returned with [ImageEntry.duplicate] set. An entry the caller did not read is read through first
         * (bounded). Throws [ArchiveStreamBrokenException] when the stream cannot be read further.
         */
        fun nextImage(): ImageEntry? {
            if (ended) return null
            pending?.let { if (!it.consumed) it.read(null) }
            pending = null
            while (true) {
                // A ZIP error between entries (an unsupported method, encryption, a STORED entry with a data
                // descriptor, a name the platform refuses) means the stream cannot be read further.
                val entry = structural { guarded { zip.nextEntry } }
                if (entry == null) {
                    ended = true
                    return null
                }
                val name = entry.name
                val ref = expected[name]
                if (ref == null || entry.isDirectory) {
                    if (strict) {
                        ended = true
                        throw ArchiveStreamBrokenException("Unexpected entry: $name")
                    }
                    structural { guarded { skip(beforeIndex = false) } }
                    continue
                }
                val duplicate = !seen.add(name)
                if (duplicate && strict) throw ArchiveStreamBrokenException("Duplicate entry: $name")
                return ImageEntry(ref, index.receipts[ref.receiptIndex].pages[ref.pageIndex], duplicate).also {
                    pending = it
                }
            }
        }

        /** Expected entries that never appeared (after [nextImage] returned null). */
        fun missingEntries(): List<PageRef> = expected.filterKeys { it !in seen }.values.toList()

        /** Reads the rest of the source (after the last entry) and returns the length and SHA-256 of all of it. */
        fun drainSource(): Pair<Long, String> {
            guarded {
                while (counting.read(buffer) >= 0) Unit
            }
            return counting.count to counting.sha256Hex()
        }

        override fun close() {
            ended = true
            try {
                zip.close()
            } catch (e: Exception) {
                // Nothing to do: the source is only read.
            }
        }

        /** One expected image entry. Read it once with [read]. */
        inner class ImageEntry(val ref: PageRef, val page: ArchivePage, val duplicate: Boolean) {
            internal var consumed = false

            /**
             * Reads up to the declared [ArchivePage.bytes] plus one byte, writing at most the declared bytes to [sink]
             * (none when null), and checks size and SHA-256. More bytes than declared stops the reading of the whole
             * archive at once (throws [ArchiveStreamBrokenException]; the rest is never decompressed), so what reaches
             * [sink] never exceeds what receipts.json declares.
             */
            fun read(sink: OutputStream?): PageReadResult {
                check(!consumed) { "Entry already read" }
                consumed = true
                val digest = MessageDigest.getInstance("SHA-256")
                var remaining = page.bytes
                var sinkFailed = false
                try {
                    while (remaining > 0) {
                        val n = guarded { zip.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt()) }
                        if (n < 0) return PageReadResult.SHORT
                        digest.update(buffer, 0, n)
                        if (sink != null && !sinkFailed) {
                            try {
                                sink.write(buffer, 0, n)
                            } catch (e: IOException) {
                                sinkFailed = true
                            }
                        }
                        remaining -= n
                        imageBytesRead += n
                    }
                    val extra = guarded { zip.read(buffer, 0, 1) }
                    if (extra > 0) {
                        ended = true
                        throw ArchiveStreamBrokenException("${page.fileName} is longer than declared")
                    }
                } catch (e: ZipException) {
                    return PageReadResult.CORRUPT
                }
                return when {
                    hex(digest.digest()) != page.sha256 -> PageReadResult.WRONG_SHA256
                    sinkFailed -> PageReadResult.SINK_FAILED
                    else -> PageReadResult.OK
                }
            }
        }

        private fun nextEntry(): ZipEntry? = zip.nextEntry

        /** Reads the current entry whole if it holds at most [max] bytes, else returns null. */
        private fun readSmallEntry(max: Long): ByteArray? {
            val out = java.io.ByteArrayOutputStream()
            var total = 0L
            while (true) {
                val n = zip.read(buffer)
                if (n < 0) return out.toByteArray()
                total += n
                if (total > max) return null
                out.write(buffer, 0, n)
            }
        }

        /** Reads the current entry through without using it, within the shared skip budget. */
        private fun skip(beforeIndex: Boolean) {
            while (true) {
                val n = zip.read(buffer)
                if (n < 0) return
                skippedBytes += n
                if (skippedBytes > limits.skippedMaxBytes) {
                    ended = true
                    if (beforeIndex) throw notBackup("Too many bytes before the index")
                    throw ArchiveStreamBrokenException("More than ${limits.skippedMaxBytes} bytes in skipped entries")
                }
            }
        }

        /** Runs [block], turning a [ZipException] into [ArchiveStreamBrokenException] (outside an image's data). */
        private inline fun <T> structural(block: () -> T): T = try {
            block()
        } catch (e: ZipException) {
            ended = true
            throw ArchiveStreamBrokenException("Broken ZIP structure", e)
        }

        /**
         * Runs [block], turning every failure of the ZIP stream except a [ZipException] inside an entry (which the
         * caller handles) into [ArchiveStreamBrokenException].
         */
        private inline fun <T> guarded(block: () -> T): T = try {
            block()
        } catch (e: ArchiveStreamBrokenException) {
            ended = true
            throw e
        } catch (e: SourceReadException) {
            ended = true
            throw ArchiveStreamBrokenException("The file could not be read further", e.cause)
        } catch (e: EOFException) {
            ended = true
            throw ArchiveStreamBrokenException("The file ends early", e)
        } catch (e: IllegalArgumentException) {
            ended = true
            throw ArchiveStreamBrokenException("Malformed ZIP entry", e)
        } catch (e: SecurityException) {
            ended = true
            throw ArchiveStreamBrokenException("No permission to read the file further", e)
        }
    }

    /** Counts and hashes every byte read from the source, in order. */
    private class CountingStream(source: InputStream) : FilterInputStream(source) {
        private val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
            private set

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) {
                digest.update(b.toByte())
                count++
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) {
                digest.update(b, off, n)
                count += n
            }
            return n
        }

        override fun skip(n: Long): Long {
            // Every byte must be hashed: skip by reading.
            val buffer = ByteArray(minOf(n, BUFFER_BYTES.toLong()).toInt().coerceAtLeast(1))
            val read = read(buffer, 0, buffer.size)
            return if (read < 0) 0 else read.toLong()
        }

        override fun markSupported() = false

        fun sha256Hex(): String = hex(digest.digest())
    }

    /** Turns the source's IOExceptions into [SourceReadException], so they pass through the ZIP and JSON code. */
    private class SourceGuard(source: InputStream) : FilterInputStream(source) {
        override fun read(): Int = try {
            super.read()
        } catch (e: IOException) {
            throw SourceReadException(e)
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int = try {
            super.read(b, off, len)
        } catch (e: IOException) {
            throw SourceReadException(e)
        }

        override fun skip(n: Long): Long = try {
            super.skip(n)
        } catch (e: IOException) {
            throw SourceReadException(e)
        }

        override fun markSupported() = false
    }

    /** Reads at most [cap] bytes; more makes the index damaged. */
    private class CappedInputStream(input: InputStream, private val cap: Long) : FilterInputStream(input) {
        private var count = 0L

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) add(1)
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) add(n.toLong())
            return n
        }

        override fun close() = Unit

        private fun add(n: Long) {
            count += n
            if (count > cap) throw ArchiveRefusedException(RestoreRefusal.DAMAGED, "receipts.json is larger than $cap bytes")
        }
    }

    companion object {
        private const val BUFFER_BYTES = 64 * 1024

        private fun notBackup(message: String) = ArchiveRefusedException(RestoreRefusal.NOT_BACKUP, message)

        private fun damaged(message: String) = ArchiveRefusedException(RestoreRefusal.DAMAGED, message)

        fun hex(bytes: ByteArray): String {
            val chars = CharArray(bytes.size * 2)
            bytes.forEachIndexed { i, b ->
                val v = b.toInt() and 0xFF
                chars[i * 2] = HEX[v ushr 4]
                chars[i * 2 + 1] = HEX[v and 0x0F]
            }
            return String(chars)
        }

        private val HEX = "0123456789abcdef".toCharArray()
    }
}
