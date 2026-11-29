package com.receiptvault.app.data

import java.io.File
import java.io.RandomAccessFile

/**
 * The image formats a page may have (docs/plans/step-3a-gallery-import.md, section 4.2), each with the file
 * extension its page file gets. Once released, an extension is never removed: stored files and archives use it.
 */
enum class ImageFormat(val extension: String) {
    JPEG(ReceiptFiles.EXTENSION_JPG),
    PNG(ReceiptFiles.EXTENSION_PNG),
    WEBP(ReceiptFiles.EXTENSION_WEBP),
    HEIC(ReceiptFiles.EXTENSION_HEIC),
}

/**
 * Detects a page's format from the first bytes of the file itself. The bytes are the single source of truth: the
 * MIME type a content provider reports is never trusted, and nothing is decoded here. Pure Kotlin (plain JUnit). Used by
 * saves and by restore (docs/plans/step-4-zip-export-restore.md, section 5.3).
 */
object ImageFormats {
    /** How many bytes of a file [detect] looks at (at most). */
    const val HEADER_BYTES = 4096

    private val JPEG_SIGNATURE = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    /** HEIF brands of still images (HEIC and its variants), from the ISO-BMFF `ftyp` box. */
    private val HEIF_BRANDS = setOf("heic", "heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1")

    /** AVIF brands. AVIF is not supported (owner decision), even when a HEIF brand such as `mif1` is listed too. */
    private val AVIF_BRANDS = setOf("avif", "avis")

    /**
     * The format of a file whose first bytes are [header] (up to [HEADER_BYTES]), or null when it is not one of
     * the supported formats (for example AVIF, GIF, BMP, TIFF/DNG, video, garbage, or too few bytes).
     */
    fun detect(header: ByteArray): ImageFormat? = when {
        header.startsWith(JPEG_SIGNATURE) -> ImageFormat.JPEG
        header.startsWith(PNG_SIGNATURE) -> ImageFormat.PNG
        isWebp(header) -> ImageFormat.WEBP
        isHeif(header) -> ImageFormat.HEIC
        else -> null
    }

    /** Up to [HEADER_BYTES] bytes from the start of [file] (fewer if the file is shorter), for [detect]. */
    fun readHeader(file: File): ByteArray =
        RandomAccessFile(file, "r").use { raf ->
            val buffer = ByteArray(HEADER_BYTES)
            var filled = 0
            while (filled < buffer.size) {
                val read = raf.read(buffer, filled, buffer.size - filled)
                if (read < 0) break
                filled += read
            }
            buffer.copyOf(filled)
        }

    /** `RIFF`, a 4-byte size, then `WEBP`. */
    private fun isWebp(header: ByteArray): Boolean =
        header.size >= 12 && header.ascii(0, 4) == "RIFF" && header.ascii(8, 4) == "WEBP"

    /**
     * An ISO-BMFF file starting with an `ftyp` box: 4-byte big-endian box size, `ftyp`, the major brand, a 4-byte
     * minor version, then compatible brands (4 bytes each) up to the end of the box. The box size must be sane:
     * at least 16, a whole number of brands, and inside [header] (a size of 0 or 1, meaning "to the end of the
     * file" or "64-bit size", is not sane for an `ftyp` box).
     */
    private fun isHeif(header: ByteArray): Boolean {
        if (header.size < 16 || header.ascii(4, 4) != "ftyp") return false
        val boxSize = header.uInt32(0)
        if (boxSize < 16 || boxSize > header.size || (boxSize - 16) % 4 != 0L) return false
        val brands = buildSet {
            add(header.ascii(8, 4))
            var offset = 16
            while (offset + 4 <= boxSize) {
                add(header.ascii(offset, 4))
                offset += 4
            }
        }
        return brands.any { it in HEIF_BRANDS } && brands.none { it in AVIF_BRANDS }
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

    /** [length] bytes from [offset] as ISO-8859-1 text (one char per byte, never fails). */
    private fun ByteArray.ascii(offset: Int, length: Int): String = String(this, offset, length, Charsets.ISO_8859_1)

    private fun ByteArray.uInt32(offset: Int): Long =
        ((this[offset].toLong() and 0xFF) shl 24) or
            ((this[offset + 1].toLong() and 0xFF) shl 16) or
            ((this[offset + 2].toLong() and 0xFF) shl 8) or
            (this[offset + 3].toLong() and 0xFF)
}
