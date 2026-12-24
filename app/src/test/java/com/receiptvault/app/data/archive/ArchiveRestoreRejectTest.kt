package com.receiptvault.app.data.archive

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.TestArchiveReceipt
import com.receiptvault.app.testutil.ZipItem
import com.receiptvault.app.testutil.archiveItems
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.noisyJpegBytes
import com.receiptvault.app.testutil.testArchiveReceipt
import com.receiptvault.app.testutil.zipBytes
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Files that are refused as a whole, both by the preview's check (so the refusal shows instead of the preview) and by
 * the import before anything is added: afterwards the database, receipts/, pending-deletes/ and staging/ are unchanged.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ArchiveRestoreRejectTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = MutableClock(Instant.parse("2026-11-01T10:00:00Z"))
    private val vault = ArchiveTestVault(context, clock)
    private lateinit var rows: List<ArchiveTestVault.Snapshot>
    private lateinit var listing: Map<String, String>

    private val receipt = testArchiveReceipt(listOf("jpg" to jpegBytes(width = 71)))
    private val other = testArchiveReceipt(listOf("jpg" to jpegBytes(width = 72), "jpg" to jpegBytes(width = 73)))

    @Before
    fun setUp() {
        // The phone holds a receipt in the list and one in the trash with a delete marker.
        vault.scan(jpegBytes(width = 74))
        val trashed = vault.scan(jpegBytes(width = 75))
        vault.moveToTrash(trashed)
        vault.files.writeDeleteMarker(trashed)
        rows = vault.snapshot()
        listing = vault.fileListing()
    }

    @After
    fun tearDown() {
        vault.close()
    }

    /** Refused by the preview's check (before the preview is shown) and by the import itself. */
    private fun assertRefused(uri: Uri, reason: RestoreRefusal): ArchiveRefusedException {
        val inCheck = assertThrows(ArchiveRefusedException::class.java) { vault.check(uri) }
        assertEquals(inCheck.message, reason, inCheck.reason)
        val inRestore = assertThrows(ArchiveRefusedException::class.java) { vault.restore(uri) }
        assertEquals(inRestore.message, reason, inRestore.reason)
        // Nothing on the phone changed.
        assertEquals(rows, vault.snapshot())
        assertEquals(listing, vault.fileListing())
        assertTrue(vault.stagingIsEmpty())
        return inRestore
    }

    private fun refused(name: String, bytes: ByteArray, reason: RestoreRefusal) =
        assertRefused(vault.document(name, bytes), reason)

    private fun validItems() = archiveItems(listOf(receipt, other))

    private fun manifestText(receipts: List<TestArchiveReceipt> = listOf(receipt, other)): String =
        String(archiveItems(receipts)[1].bytes, Charsets.UTF_8)

    private fun receiptsText(): String = String(validItems()[2].bytes, Charsets.UTF_8)

    private fun withManifest(text: String) = zipBytes(validItems().also { it[1] = ZipItem("manifest.json", text.toByteArray(), false) })

    private fun withReceiptsJson(text: String) =
        zipBytes(validItems().also { it[2] = ZipItem("receipts.json", text.toByteArray(), false) })

    @Test
    fun aValidArchiveIsAccepted() {
        // The control case for every refusal below.
        val uri = vault.document("valid.zip", zipBytes(validItems()))
        assertEquals(RestoreSummary(added = 2), vault.restore(uri))
    }

    @Test
    fun randomBytes_andAnEmptyFile_areNotABackup() {
        refused("random.zip", ByteArray(10_000) { (it * 7919 % 251).toByte() }, RestoreRefusal.NOT_BACKUP)
        refused("empty.zip", ByteArray(0), RestoreRefusal.NOT_BACKUP)
        refused("short.zip", byteArrayOf(0x50, 0x4B), RestoreRefusal.NOT_BACKUP)
    }

    @Test
    fun aZipOfPhotos_isRefusedAtItsFirstEntry_withoutReadingTheRest() {
        val photos = zipBytes((1..8).map { ZipItem("IMG_000$it.jpg", noisyJpegBytes(400, 400)) })
        assertTrue(photos.size > 1_000_000)
        val read = AtomicLong()
        vault.docs.wrapInput = { input ->
            object : FilterInputStream(input) {
                override fun read(b: ByteArray, off: Int, len: Int): Int =
                    super.read(b, off, len).also { if (it > 0) read.addAndGet(it.toLong()) }

                override fun read(): Int = super.read().also { if (it >= 0) read.incrementAndGet() }
            }
        }

        refused("photos.zip", photos, RestoreRefusal.NOT_BACKUP)

        // Twice (the preview's check and the import), each only the first entry's header and a buffer.
        assertTrue("Read ${read.get()} bytes", read.get() < 2 * 64 * 1024)
    }

    @Test
    fun theWrongFormat_isNotABackup() {
        refused("format.zip", withManifest(manifestText().replace("receipt-vault-archive", "other-archive")), RestoreRefusal.NOT_BACKUP)
    }

    @Test
    fun formatVersion_zeroIsDamaged_threeIsNewer_aStringIsDamaged() {
        val manifest = manifestText()
        refused("v0.zip", withManifest(manifest.replace("\"format_version\": 2", "\"format_version\": 0")), RestoreRefusal.DAMAGED)
        refused("v3.zip", withManifest(manifest.replace("\"format_version\": 2", "\"format_version\": 3")), RestoreRefusal.NEWER)
        refused(
            "v3-fields.zip",
            withManifest(manifest.replace("\"format_version\": 2", "\"format_version\": 3, \"encrypted\": true, \"merchants\": []")),
            RestoreRefusal.NEWER,
        )
        refused("v-string.zip", withManifest(manifest.replace("\"format_version\": 2", "\"format_version\": \"2\"")), RestoreRefusal.DAMAGED)
    }

    private fun String.replaceLast(old: String, new: String) = lastIndexOf(old).let { replaceRange(it, it + old.length, new) }

    @Test
    fun anInvalidReceiptsJson_isDamaged() {
        val text = receiptsText()
        val uuid = receipt.receipt.uuid
        listOf(
            text.replaceFirst("\"source\": \"scan\"", "\"source\": \"camera\""),
            text.replaceFirst("\"source\": \"scan\"", "\"source\": \"scan\", \"merchant\": \"x\""),
            text.replaceFirst("\"bytes\": ", "\"bytes\": \"").replaceFirst(",\n          \"sha256\"", "\",\n          \"sha256\""),
            text.replace(uuid, uuid.uppercase()),
            text.replaceFirst("receipts/$uuid/1.jpg", "receipts/$uuid/../../1.jpg"),
            text.replaceFirst("\"note\": null,", ""),
            // The last receipt's value, with a good one before it.
            text.replaceLast("\"manual_date\": null", "\"manual_date\": \"2026-02-30\""),
            text.replaceLast("\"manual_total\": null", "\"manual_total\": \"12.5\""),
            text.replaceLast("\"manual_currency\": null", "\"manual_currency\": \"dollar\""),
            text.dropLast(5),
            text + "{}",
        ).forEachIndexed { i, damaged ->
            assertTrue("case $i must change the text", damaged != text)
            refused("receipts-$i.zip", withReceiptsJson(damaged), RestoreRefusal.DAMAGED)
        }
    }

    @Test
    fun metadataAfterAnImage_isRefused() {
        val items = validItems()
        // An image before manifest.json: not a backup.
        refused("image-first.zip", zipBytes(listOf(items[0], items[3], items[1], items[2]) + items.drop(4)), RestoreRefusal.NOT_BACKUP)
        // An image between manifest.json and receipts.json: damaged.
        refused("image-between.zip", zipBytes(listOf(items[0], items[1], items[3], items[2]) + items.drop(4)), RestoreRefusal.DAMAGED)
        // receipts.json missing.
        refused("no-receipts.zip", zipBytes(listOf(items[0], items[1]) + items.drop(3)), RestoreRefusal.DAMAGED)
    }

    @Test
    fun countsThatDoNotMatch_areDamaged() {
        val manifest = manifestText()
        listOf(
            "\"receipt_count\": 2" to "\"receipt_count\": 3",
            "\"trashed_receipt_count\": 0" to "\"trashed_receipt_count\": 1",
            "\"page_count\": 3" to "\"page_count\": 2",
            "\"image_bytes\": " to "\"image_bytes\": 1",
        ).forEachIndexed { i, (from, to) ->
            assertTrue(manifest.contains(from))
            refused("counts-$i.zip", withManifest(manifest.replace(from, to)), RestoreRefusal.DAMAGED)
        }
    }

    @Test
    fun notEnoughSpace_isRefused_withTheAmountToFree() {
        val needed = receipt.images.sumOf { it.size.toLong() } + other.images.sumOf { it.size.toLong() }
        vault.usableSpace = { ArchiveFormat.FREE_SPACE_HEADROOM_BYTES + needed - 12_345 }

        val e = refused("space.zip", zipBytes(validItems()), RestoreRefusal.NO_SPACE)

        assertEquals(12_345L, e.bytesToFree)
    }

    @Test
    fun aFileTruncatedInsideTheMetadata_isDamaged() {
        val bytes = zipBytes(validItems())
        // The README, the manifest and part of receipts.json (all DEFLATEd and small): cut inside receipts.json.
        val receiptsHeader = String(bytes, Charsets.ISO_8859_1).indexOf("receipts.json")
        refused("truncated.zip", bytes.copyOf(receiptsHeader + 60), RestoreRefusal.DAMAGED)
    }

    @Test
    fun aFileThatCannotBeOpenedOrRead_isUnreadable() {
        val uri = vault.document("unreadable.zip", zipBytes(validItems()))
        vault.docs.readable = false
        assertRefused(uri, RestoreRefusal.UNREADABLE)

        vault.docs.readable = true
        vault.docs.wrapInput = { input ->
            object : FilterInputStream(input) {
                var count = 0
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (++count > 1) throw IOException("The cloud file is not available offline")
                    return super.read(b, off, minOf(len, 100))
                }
            }
        }
        assertRefused(uri, RestoreRefusal.UNREADABLE)
    }
}
