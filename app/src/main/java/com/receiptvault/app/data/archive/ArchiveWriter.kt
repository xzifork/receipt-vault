package com.receiptvault.app.data.archive

import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes the archive's ZIP entries (docs/plans/step-4-zip-export-restore.md, sections 3.1, 3.5 and 3.6) with
 * `java.util.zip.ZipOutputStream`, which writes ZIP64 records by itself once the archive passes 4 GB or 65,535 entries.
 *
 * - Text entries (README, manifest, receipts.json) are DEFLATEd.
 * - Images are STORED (method 0) with their size and CRC-32 known up front, so the local header holds the real values
 *   and no data descriptor follows (which `ZipInputStream` needs for STORED entries). `ZipOutputStream` itself checks
 *   at the end of each entry that the bytes written match that size and CRC.
 * - Every entry's time is [entryTimeMillis] (the export's start; restore ignores it). No directory entries.
 *
 * [output] is not buffered here; the caller passes a buffered stream. Closing this writer closes [output].
 */
class ArchiveWriter(output: OutputStream, private val entryTimeMillis: Long) : AutoCloseable {

    private val zip = ZipOutputStream(output)

    /** Writes one DEFLATEd entry; [write] gets a stream that must not be closed (closing it is ignored). */
    fun writeTextEntry(name: String, write: (OutputStream) -> Unit) {
        val entry = ZipEntry(name).apply {
            method = ZipEntry.DEFLATED
            time = entryTimeMillis
        }
        zip.putNextEntry(entry)
        write(NonClosingOutputStream(zip))
        zip.closeEntry()
    }

    /**
     * Writes one STORED entry of exactly [size] bytes whose CRC-32 is [crc]. [write] must write exactly those bytes;
     * otherwise the entry fails with a `ZipException` when it is closed.
     */
    fun writeStoredEntry(name: String, size: Long, crc: Long, write: (OutputStream) -> Unit) {
        val entry = ZipEntry(name).apply {
            method = ZipEntry.STORED
            this.size = size
            compressedSize = size
            this.crc = crc
            time = entryTimeMillis
        }
        zip.putNextEntry(entry)
        write(NonClosingOutputStream(zip))
        zip.closeEntry()
    }

    /** Writes the central directory (and ZIP64 records when needed) without closing [output]. */
    fun finish() {
        zip.finish()
    }

    /** Flushes everything written so far through to [output]. */
    fun flush() {
        zip.flush()
    }

    override fun close() {
        zip.close()
    }

    private class NonClosingOutputStream(out: OutputStream) : FilterOutputStream(out) {
        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
        }

        override fun close() {
            flush()
        }
    }
}

/** Counts the bytes written through it and throws [TooLargeException] once more than [cap] would be written. */
internal class CappedOutputStream(out: OutputStream, private val cap: Long) : FilterOutputStream(out) {
    var count: Long = 0
        private set

    class TooLargeException(cap: Long) : IOException("More than $cap bytes")

    override fun write(b: Int) {
        reserve(1)
        out.write(b)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        reserve(len.toLong())
        out.write(b, off, len)
    }

    private fun reserve(bytes: Long) {
        if (count + bytes > cap) throw TooLargeException(cap)
        count += bytes
    }
}
