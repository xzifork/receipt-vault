package com.receiptvault.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Plain JUnit: a page's format comes from its own first bytes (docs/plans/step-3a-gallery-import.md, 4.2). */
class ImageFormatsTest {

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun ascii(text: String) = text.toByteArray(Charsets.ISO_8859_1)

    /** Some image data after the signature, so detection never depends on the file ending right there. */
    private val tail = ByteArray(64) { (it * 7).toByte() }

    /** An ISO-BMFF `ftyp` box with [major] and [compatible] brands; [size] overrides the box size. */
    private fun ftyp(major: String, vararg compatible: String, size: Int? = null): ByteArray {
        val body = ascii(major) + bytes(0, 0, 0, 0) + compatible.fold(ByteArray(0)) { acc, brand -> acc + ascii(brand) }
        val boxSize = size ?: (8 + body.size)
        return bytes(boxSize ushr 24, (boxSize ushr 16) and 0xFF, (boxSize ushr 8) and 0xFF, boxSize and 0xFF) +
            ascii("ftyp") + body + tail
    }

    @Test
    fun jpeg() {
        assertEquals(ImageFormat.JPEG, ImageFormats.detect(bytes(0xFF, 0xD8, 0xFF, 0xE0) + tail))
        assertEquals(ImageFormat.JPEG, ImageFormats.detect(bytes(0xFF, 0xD8, 0xFF, 0xE1) + tail))
        assertEquals(ImageFormat.JPEG, ImageFormats.detect(bytes(0xFF, 0xD8, 0xFF)))
        assertEquals("jpg", ImageFormat.JPEG.extension)
    }

    @Test
    fun png() {
        assertEquals(ImageFormat.PNG, ImageFormats.detect(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + tail))
        assertEquals("png", ImageFormat.PNG.extension)
    }

    @Test
    fun webp() {
        assertEquals(ImageFormat.WEBP, ImageFormats.detect(ascii("RIFF") + bytes(0x24, 0, 0, 0) + ascii("WEBPVP8 ") + tail))
        assertEquals("webp", ImageFormat.WEBP.extension)
    }

    @Test
    fun heif_withAHeifBrandAsMajorOrOnlyAsCompatibleBrand() {
        assertEquals(ImageFormat.HEIC, ImageFormats.detect(ftyp("heic", "mif1", "heic")))
        assertEquals(ImageFormat.HEIC, ImageFormats.detect(ftyp("heic")))
        assertEquals(ImageFormat.HEIC, ImageFormats.detect(ftyp("mif1", "heic")))
        for (brand in listOf("heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1")) {
            assertEquals(brand, ImageFormat.HEIC, ImageFormats.detect(ftyp(brand)))
        }
        // The HEIF brand only in the compatible list, after an unrelated major brand.
        assertEquals(ImageFormat.HEIC, ImageFormats.detect(ftyp("isom", "mp41", "heic")))
        assertEquals("heic", ImageFormat.HEIC.extension)
    }

    @Test
    fun avif_isRejected() {
        assertNull(ImageFormats.detect(ftyp("avif", "mif1", "miaf")))
        assertNull(ImageFormats.detect(ftyp("avis", "msf1")))
        // AVIF even when a HEIF brand is listed too.
        assertNull(ImageFormats.detect(ftyp("mif1", "avif")))
        assertNull(ImageFormats.detect(ftyp("heic", "avif")))
    }

    @Test
    fun otherFormats_areRejected() {
        assertNull("GIF", ImageFormats.detect(ascii("GIF89a") + tail))
        assertNull("GIF87a", ImageFormats.detect(ascii("GIF87a") + tail))
        assertNull("BMP", ImageFormats.detect(ascii("BM") + tail))
        assertNull("TIFF/DNG little-endian", ImageFormats.detect(bytes(0x49, 0x49, 0x2A, 0x00) + tail))
        assertNull("TIFF/DNG big-endian", ImageFormats.detect(bytes(0x4D, 0x4D, 0x00, 0x2A) + tail))
        assertNull("WAVE", ImageFormats.detect(ascii("RIFF") + bytes(0x24, 0, 0, 0) + ascii("WAVEfmt ") + tail))
        assertNull("MP4 isom", ImageFormats.detect(ftyp("isom", "isom", "iso2", "mp41")))
        assertNull("MP4 mp42", ImageFormats.detect(ftyp("mp42", "mp42", "isom")))
        assertNull("SVG", ImageFormats.detect(ascii("<svg xmlns=\"http://www.w3.org/2000/svg\">")))
        assertNull("garbage", ImageFormats.detect(ascii("hello, not an image at all")))
    }

    @Test
    fun ftypBoxWithANonsenseSize_isRejected() {
        // Too small for major brand and minor version.
        assertNull(ImageFormats.detect(ftyp("heic", size = 12)))
        // 0 ("to the end of the file") and 1 ("64-bit size") are not sane for an ftyp box.
        assertNull(ImageFormats.detect(ftyp("heic", size = 0)))
        assertNull(ImageFormats.detect(ftyp("heic", size = 1)))
        // Not a whole number of brands.
        assertNull(ImageFormats.detect(ftyp("heic", "mif1", size = 22)))
        // Larger than the bytes there are.
        assertNull(ImageFormats.detect(ftyp("heic", size = 100_000)))
        assertNull(ImageFormats.detect(ftyp("heic", size = -1)))
    }

    @Test
    fun shortAndEmptyHeaders_areRejected() {
        assertNull(ImageFormats.detect(ByteArray(0)))
        assertNull(ImageFormats.detect(bytes(0xFF)))
        assertNull(ImageFormats.detect(bytes(0xFF, 0xD8)))
        assertNull(ImageFormats.detect(bytes(0x89, 0x50, 0x4E, 0x47)))
        assertNull(ImageFormats.detect(ascii("RIFF") + bytes(0, 0, 0, 0) + ascii("WEB")))
        // An ftyp box cut off inside its brands.
        assertNull(ImageFormats.detect(ftyp("heic", "mif1").copyOf(14)))
    }
}
