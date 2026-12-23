package com.receiptvault.app.data.archive

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.ReceiptValues
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The README copied into every archive documents the format: it names every key the writer emits and the current
 * `format_version`.
 */
@RunWith(AndroidJUnit4::class)
class ArchiveReadmeTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val readme: String by lazy {
        context.assets.open(ArchiveFormat.README_ASSET).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    /** Every key the writer emits, read from its own output for a receipt with a page, a note and a trash time. */
    private fun keysTheWriterEmits(): Set<String> {
        val receipt = ArchiveReceipt(
            uuid = "3f2c0d6e-8b1a-4c1e-9f0a-2b7c5d4e1a90",
            source = "scan",
            capturedAtMillis = 1_795_000_000_000,
            capturedOffsetMinutes = 60,
            addedAtMillis = 1_795_000_000_000,
            updatedAtMillis = 1_795_000_000_000,
            deletedAtMillis = 1_795_000_000_000,
            note = "note",
            values = ReceiptValues(),
            pages = listOf(ArchivePage("a71e44d2-0c35-4f5b-8e0e-6d1f2b9c3e10", "jpg", 1, "ab".repeat(32))),
        )
        val manifest = ArchiveManifest.of(listOf(receipt), TimeCodec.ParsedTime(1_795_000_000_000, 60), "1.0", 1)
        val text = ByteArrayOutputStream().also {
            ArchiveJson.writeManifest(it, manifest)
            ArchiveJson.writeReceipts(it, listOf(receipt))
        }.toString("UTF-8")
        return Regex("\"([a-z0-9_]+)\":").findAll(text).map { it.groupValues[1] }.toSet()
    }

    @Test
    fun namesEveryKeyTheWriterEmits() {
        val keys = keysTheWriterEmits()
        assertEquals(
            (ArchiveFormat.MANIFEST_KEYS + ArchiveFormat.KEY_RECEIPTS + ArchiveFormat.receiptKeys(ArchiveFormat.CURRENT_VERSION) + ArchiveFormat.PAGE_KEYS).toSet(),
            keys,
        )
        val missing = keys.filterNot { readme.contains("\"$it\"") }
        assertTrue("README.txt does not describe: $missing", missing.isEmpty())
    }

    @Test
    fun namesTheCurrentFormatVersion() {
        val match = Regex("Current format_version: (\\d+)").find(readme)
        assertEquals(ArchiveFormat.CURRENT_VERSION.toString(), match?.groupValues?.get(1))
        // The version history lists it.
        assertTrue(Regex("\\n  ${ArchiveFormat.CURRENT_VERSION}   ").containsMatchIn(readme))
    }

    @Test
    fun saysTheBackupIsNotEncrypted() {
        assertTrue(readme.contains("NOT ENCRYPTED"))
    }

    @Test
    fun isPlainAscii() {
        assertTrue(readme.all { it.code in 0x0A..0x7E })
    }
}
