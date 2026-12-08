package com.receiptvault.app.testutil

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import org.robolectric.Shadows.shadowOf

/** Real image bytes in [format] (Robolectric native graphics), so header checks behave as on a phone. */
fun imageBytes(
    format: Bitmap.CompressFormat,
    width: Int = 40,
    height: Int = 60,
    color: Int = Color.WHITE,
): ByteArray {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
    return bitmap.encode(format)
}

/** [this] encoded in [format] at quality 90. */
private fun Bitmap.encode(format: Bitmap.CompressFormat): ByteArray =
    ByteArrayOutputStream().use { out ->
        check(compress(format, 90, out)) { "Could not encode $format" }
        out.toByteArray()
    }

fun pngBytes(width: Int = 40, height: Int = 60, color: Int = Color.WHITE) =
    imageBytes(Bitmap.CompressFormat.PNG, width, height, color)

fun webpBytes(width: Int = 40, height: Int = 60, color: Int = Color.WHITE) =
    imageBytes(Bitmap.CompressFormat.WEBP_LOSSY, width, height, color)

/** A JPEG of random noise, so most of the file is image data after the headers. */
fun noisyJpegBytes(width: Int = 200, height: Int = 200): ByteArray {
    val random = Random(42)
    val pixels = IntArray(width * height) { Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)) }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).encode(Bitmap.CompressFormat.JPEG)
}

private fun ascii(text: String) = text.toByteArray(Charsets.ISO_8859_1)

private fun int32(value: Int) =
    byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte())

private fun filler(size: Int = 256) = ByteArray(size) { (it * 31 + 7).toByte() }

/** An ISO-BMFF `ftyp` box with [major] and [compatible] brands, followed by filler bytes. */
fun ftypFileBytes(major: String, vararg compatible: String): ByteArray {
    val body = ascii(major) + int32(0) + compatible.fold(ByteArray(0)) { acc, brand -> acc + ascii(brand) }
    return int32(8 + body.size) + ascii("ftyp") + body + filler()
}

/** A HEIC-shaped file (`ftyp heic`). Robolectric can neither encode nor read HEIC, so the header check is a seam. */
fun fakeHeicBytes() = ftypFileBytes("heic", "mif1", "heic")

fun avifBytes() = ftypFileBytes("avif", "mif1", "miaf")

fun gifBytes() = ascii("GIF89a") + byteArrayOf(40, 0, 60, 0) + filler()

/** A supported signature (PNG) whose header no decoder can read. */
fun pngSignatureWithGarbage() =
    byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ascii("this is not an IHDR chunk") + filler()

/**
 * [bytes] with EXIF [tags] written by ExifInterface.saveAttributes on the test's own temporary file (outside the
 * app's data directory), never on app data.
 */
fun withExif(bytes: ByteArray, extension: String, tags: Map<String, String>): ByteArray {
    val dir = Files.createTempDirectory("exif-fixture").toFile()
    try {
        val file = File(dir, "fixture.$extension").apply { writeBytes(bytes) }
        ExifInterface(file).apply {
            tags.forEach { (tag, value) -> setAttribute(tag, value) }
            saveAttributes()
        }
        return file.readBytes()
    } finally {
        dir.deleteRecursively()
    }
}

/** The photo-time tags of a photo taken on 3 Nov 2026 at 18:22:05 in UTC+9. */
val PHOTO_TIME_TAGS = mapOf(
    ExifInterface.TAG_DATETIME_ORIGINAL to "2026:11:03 18:22:05",
    ExifInterface.TAG_OFFSET_TIME_ORIGINAL to "+09:00",
)

/** A JPEG whose APP1 segment says "Exif" but holds garbage instead of a TIFF structure. */
fun jpegWithCorruptExif(): ByteArray {
    val jpeg = jpegBytes()
    val payload = ascii("Exif") + byteArrayOf(0, 0) + ascii("XXgarbage, not a TIFF header") + filler(64)
    val app1 = byteArrayOf(0xFF.toByte(), 0xE1.toByte()) +
        byteArrayOf(((payload.size + 2) ushr 8).toByte(), (payload.size + 2).toByte()) + payload
    // Right after the start-of-image marker (FF D8).
    return jpeg.copyOfRange(0, 2) + app1 + jpeg.copyOfRange(2, jpeg.size)
}

/**
 * A real PNG with an `eXIf` chunk whose declared length is [declaredLength], inserted right before IEND (after
 * the image data, so the header check still reads the image's header).
 */
fun pngWithExifChunkLength(declaredLength: Int): ByteArray {
    val png = pngBytes()
    val iend = png.size - 12
    check(String(png, iend + 4, 4, Charsets.ISO_8859_1) == "IEND") { "IEND is not the last chunk" }
    val chunk = int32(declaredLength) + ascii("eXIf") + ascii("MM") + filler(16) + int32(0)
    return png.copyOfRange(0, iend) + chunk + png.copyOfRange(iend, png.size)
}

/**
 * [jpeg] cut off shortly after its start-of-scan header: the header (with the dimensions) is intact, most of the
 * image data is missing.
 */
fun truncatedAfterScanHeader(jpeg: ByteArray, keepScanBytes: Int = 64): ByteArray {
    var i = 2
    while (i + 4 <= jpeg.size) {
        check(jpeg[i] == 0xFF.toByte()) { "Not a JPEG marker at $i" }
        val marker = jpeg[i + 1].toInt() and 0xFF
        val length = ((jpeg[i + 2].toInt() and 0xFF) shl 8) or (jpeg[i + 3].toInt() and 0xFF)
        if (marker == 0xDA) {
            val end = i + 2 + length + keepScanBytes
            check(end < jpeg.size / 2) { "The image data is too short to truncate meaningfully" }
            return jpeg.copyOf(end)
        }
        i += 2 + length
    }
    error("No start-of-scan marker")
}

/** Returns at most one byte per read() call, like a slow or unusual content provider. */
class OneBytePerReadStream(private val bytes: ByteArray) : InputStream() {
    private var position = 0

    override fun read(): Int = if (position < bytes.size) bytes[position++].toInt() and 0xFF else -1

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val value = read()
        if (value < 0) return -1
        b[off] = value.toByte()
        return 1
    }
}

/**
 * Registers a `content://` URI with the content resolver of [context] (the one the repository reads through),
 * like a photo picker URI. Every open is counted in [opens]; [stream] supplies the bytes (default: [bytes]).
 */
fun registerContentUri(
    context: Context,
    name: String,
    bytes: ByteArray,
    opens: AtomicInteger = AtomicInteger(),
    stream: () -> InputStream = { ByteArrayInputStream(bytes) },
): Uri {
    val uri = Uri.parse("content://com.receiptvault.test.picker/$name")
    shadowOf(context.contentResolver).registerInputStreamSupplier(uri) {
        opens.incrementAndGet()
        stream()
    }
    return uri
}
