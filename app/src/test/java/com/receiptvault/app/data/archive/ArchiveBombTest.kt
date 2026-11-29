package com.receiptvault.app.data.archive

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.ZipItem
import com.receiptvault.app.testutil.archiveItems
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.testArchiveReceipt
import com.receiptvault.app.testutil.zipBytes
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Entries a restore does not use are read through within one shared budget of 16 MiB (docs/plans/step-4-zip-export-
 * restore.md, section 5.3), so a large or highly compressed decoy cannot keep the phone busy: the reading stops early,
 * and what was not read counts as "could not be restored".
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ArchiveBombTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val vault = ArchiveTestVault(context, MutableClock(Instant.parse("2026-11-01T10:00:00Z")))
    private val receipt = testArchiveReceipt(listOf("jpg" to jpegBytes(width = 95)))

    @After
    fun tearDown() {
        vault.close()
    }

    /** Counts the archive bytes the restore reads from the document (compressed). */
    private val read = AtomicLong()

    private fun countReads() {
        vault.docs.wrapInput = { input ->
            object : FilterInputStream(input) {
                override fun read(b: ByteArray, off: Int, len: Int): Int =
                    super.read(b, off, len).also { if (it > 0) read.addAndGet(it.toLong()) }

                override fun read(): Int = super.read().also { if (it >= 0) read.incrementAndGet() }
            }
        }
    }

    @Test
    fun unknownEntriesBeyond16MiB_stopTheReading() {
        // Twenty unknown 1 MiB entries (like __MACOSX/ resource forks) before the image.
        val unknown = (1..20).map { ZipItem("__MACOSX/._junk$it", ByteArray(1 shl 20) { b -> b.toByte() }) }
        val items = archiveItems(listOf(receipt))
        items.addAll(3, unknown)
        countReads()

        val summary = vault.restore(vault.document("junk.zip", zipBytes(items)))

        assertEquals(RestoreSummary(RestoreSummary.Outcome.FINISHED, failed = 1, planned = 1), summary)
        // The pre-check is not involved here; phase A read at most the budget plus one entry's buffer.
        assertTrue("Read ${read.get()} bytes", read.get() < (17L shl 20) + 100_000)
        assertTrue(vault.stagingIsEmpty())
    }

    @Test
    fun aFewUnknownEntries_withinTheBudget_areSkipped() {
        val items = archiveItems(listOf(receipt))
        items.addAll(3, (1..3).map { ZipItem("__MACOSX/._junk$it", ByteArray(1 shl 20)) })
        items.add(3, ZipItem("receipts/", ByteArray(0)))

        assertEquals(1, vault.restore(vault.document("junk.zip", zipBytes(items))).added)
    }

    /** A DEFLATEd entry of [size] zero bytes: about a thousandth of that in the archive. */
    private fun decoy(name: String, size: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val items = archiveItems(listOf(receipt))
        ZipOutputStream(out).use { zip ->
            zip.setLevel(Deflater.BEST_COMPRESSION)
            fun put(item: ZipItem) {
                val entry = ZipEntry(item.name)
                if (item.stored) {
                    entry.method = ZipEntry.STORED
                    entry.size = item.bytes.size.toLong()
                    entry.compressedSize = item.bytes.size.toLong()
                    entry.crc = java.util.zip.CRC32().apply { update(item.bytes) }.value
                }
                zip.putNextEntry(entry)
                zip.write(item.bytes)
                zip.closeEntry()
            }
            items.take(3).forEach(::put)
            zip.putNextEntry(ZipEntry(name))
            val zeros = ByteArray(1 shl 20)
            var written = 0L
            while (written < size) {
                zip.write(zeros)
                written += zeros.size
            }
            zip.closeEntry()
            items.drop(3).forEach(::put)
        }
        return out.toByteArray()
    }

    @Test
    fun aHighlyCompressedDecoy_stopsTheReadingEarly() {
        val bytes = decoy("decoy.bin", 512L shl 20)
        assertTrue("A 512 MiB decoy of ${bytes.size} bytes", bytes.size < 2_000_000)
        countReads()
        val started = System.nanoTime()

        val summary = vault.restore(vault.document("decoy.zip", bytes))

        assertEquals(1, summary.failed)
        // Only about 16 MiB were inflated: a small part of the archive's compressed bytes was read.
        assertTrue("Read ${read.get()} of ${bytes.size} bytes", read.get() < bytes.size / 4)
        assertTrue("Took too long", System.nanoTime() - started < 20_000_000_000L)
    }

    @Test
    fun aDecoyBeforeTheIndex_isNotABackup() {
        val readme = ZipItem("README.txt", ByteArray(20 shl 20), stored = false)
        val items = archiveItems(listOf(receipt)).also { it[0] = readme }

        val e = assertThrows(ArchiveRefusedException::class.java) { vault.check(vault.document("big-readme.zip", zipBytes(items))) }

        assertEquals(RestoreRefusal.NOT_BACKUP, e.reason)
    }
}
