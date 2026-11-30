package com.receiptvault.app.data

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.clearFileProviderRootCache
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pngBytes
import com.receiptvault.app.ui.detail.SharePlan
import com.receiptvault.app.ui.detail.ShareRequest
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * [ReceiptShareProvider] is read only and serves page files only (docs/plans/step-4c-share-receipt.md, sections 2 and
 * 7): exact bytes in mode "r", every other mode refused, nothing deleted, inserted or updated, validated display names,
 * types from the name alone, and every URI that tries to leave `receipts/` or names anything but a page refused.
 *
 * Runs with a plain Application: the provider never needs the app's container.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReceiptShareProviderTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val resolver get() = context.contentResolver
    private val files = ReceiptFiles(context.filesDir, context.cacheDir)
    private val authority = "${context.packageName}.share"
    private val receiptUuid = "3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69"
    private val pageName = "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.jpg"
    private val bytes = jpegBytes(width = 64, height = 96)
    private lateinit var page: File

    @Before
    fun setUp() {
        clearFileProviderRootCache()
        files.receiptsRoot.deleteRecursively()
        page = files.pageFile(receiptUuid, pageName).apply {
            parentFile!!.mkdirs()
            writeBytes(bytes)
        }
    }

    @After
    fun tearDown() {
        files.receiptsRoot.deleteRecursively()
        File(context.filesDir, "elsewhere").deleteRecursively()
    }

    /** The provider instance the app's resolver reaches (the merged manifest's entry). */
    private fun provider(): ReceiptShareProvider =
        resolver.acquireContentProviderClient(authority)!!.use { it.localContentProvider as ReceiptShareProvider }

    private fun uriOf(file: File, displayName: String? = null): Uri = if (displayName == null) {
        FileProvider.getUriForFile(context, authority, file)
    } else {
        FileProvider.getUriForFile(context, authority, file, displayName)
    }

    private fun raw(path: String): Uri = Uri.parse("content://$authority$path")

    private fun sha256(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes())

    private fun queryNameAndSize(uri: Uri): Pair<String, Long> =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)!!.use { c ->
            assertTrue(c.moveToFirst())
            c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) to
                c.getLong(c.getColumnIndexOrThrow(OpenableColumns.SIZE))
        }

    @Test
    fun theUriHasTheShareAuthority_andTheReceiptsRoot() {
        val uri = uriOf(page)
        assertEquals("content", uri.scheme)
        assertEquals(authority, uri.authority)
        assertEquals("/receipts/$receiptUuid/$pageName", uri.path)
    }

    @Test
    fun readMode_returnsExactlyTheStoredBytes() {
        val read = resolver.openInputStream(uriOf(page, "receipt-2026-11-03-1910.jpg"))!!.use { it.readBytes() }
        assertArrayEquals(bytes, read)
        provider().openFile(uriOf(page), "r").use { pfd ->
            assertEquals(bytes.size.toLong(), pfd.statSize)
        }
    }

    @Test
    fun everyOtherMode_isRefused_andTheFileIsUnchanged() {
        val before = sha256(page)
        for (mode in listOf("w", "wt", "wa", "rw", "rwt", "R", "r ", "")) {
            assertThrows("mode '$mode'", SecurityException::class.java) { provider().openFile(uriOf(page), mode) }
            assertThrows("mode '$mode'", SecurityException::class.java) { provider().openFile(uriOf(page), mode, null) }
        }
        assertArrayEquals(before, sha256(page))
        assertEquals(bytes.size.toLong(), page.length())
    }

    @Test
    fun deleteDeletesNothing_andInsertAndUpdateThrow() {
        val before = sha256(page)
        assertEquals(0, resolver.delete(uriOf(page), null, null))
        assertEquals(0, provider().delete(uriOf(page), null, null))
        assertTrue(page.isFile)
        assertArrayEquals(before, sha256(page))

        val values = ContentValues().apply { put(OpenableColumns.DISPLAY_NAME, "x.jpg") }
        assertThrows(UnsupportedOperationException::class.java) { provider().insert(uriOf(page), values) }
        assertThrows(UnsupportedOperationException::class.java) { provider().update(uriOf(page), values, null, null) }
        assertArrayEquals(before, sha256(page))
    }

    @Test
    fun query_returnsTheValidatedDisplayNameAndTheSize() {
        assertEquals("receipt-2026-11-03-1910.jpg" to bytes.size.toLong(), queryNameAndSize(uriOf(page, "receipt-2026-11-03-1910.jpg")))
        assertEquals(
            "receipt-2026-11-03-1910-page-02-of-12.jpg" to bytes.size.toLong(),
            queryNameAndSize(uriOf(page, "receipt-2026-11-03-1910-page-02-of-12.jpg")),
        )
    }

    @Test
    fun query_fallsBackToTheStoredName_forABadOrMismatchingDisplayName() {
        val bad = listOf(
            "invoice.jpg",
            "receipt-2026-11-03-1910.png",
            "receipt-2026-11-03-1910.jpg.exe",
            "../receipt-2026-11-03-1910.jpg",
            "receipt-2026-11-03-1910/x.jpg",
            "receipt-2026-11-03-19:10.jpg",
            "",
        )
        for (name in bad) {
            assertEquals("display name '$name'", pageName to bytes.size.toLong(), queryNameAndSize(uriOf(page, name)))
        }
        assertEquals(pageName to bytes.size.toLong(), queryNameAndSize(uriOf(page)))
    }

    @Test
    fun getType_comesFromTheNameAlone_forAllFourFormats_withoutTheFile() {
        val missingReceipt = "7c9e6679-7425-40de-944b-e07fc1f90ae7"
        val expected = mapOf("jpg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp", "heic" to "image/heic")
        for ((extension, type) in expected) {
            val uri = raw("/receipts/$missingReceipt/${UUID.randomUUID()}.$extension")
            assertFalse(File(files.receiptsRoot, missingReceipt).exists())
            assertEquals(type, resolver.getType(uri))
            assertEquals(type, provider().getType(uri))
        }
    }

    /** Every way out of receipts/, and every name that is not a page: refused by openFile, query and getType. */
    @Test
    fun urisThatLeaveReceiptsOrNameNoPage_areRefusedEverywhere() {
        // A database file and a safety copy, so a successful escape would find something to read.
        File(context.filesDir.parentFile, "databases/receipt-vault.db").apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1)) }
        File(context.filesDir, "db-backups/0001-v1-to-v2/receipt-vault.db").apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(2)) }
        File(files.receiptDir(receiptUuid), "notes.txt").writeBytes(byteArrayOf(3))
        File(files.receiptDir(receiptUuid), "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4e.part").writeBytes(byteArrayOf(4))
        val upper = receiptUuid.uppercase()
        val bad = listOf(
            "/receipts/../../databases/receipt-vault.db",
            "/receipts/%2e%2e/%2e%2e/databases/receipt-vault.db",
            "/receipts/$receiptUuid/..%2F..%2F..%2Fdatabases%2Freceipt-vault.db",
            "/receipts/$receiptUuid/%2e%2e%2F%2e%2e%2Fdb-backups%2F0001-v1-to-v2%2Freceipt-vault.db",
            "/receipts/..%2F..%2Fdb-backups/0001-v1-to-v2.jpg",
            "/receipts/$receiptUuid/notes.txt",
            "/receipts/$receiptUuid/0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4e.part",
            "/receipts/$receiptUuid",
            "/receipts/$receiptUuid/",
            "/receipts",
            "/receipts/$upper/$pageName",
            "/receipts/$receiptUuid/${pageName.uppercase()}",
            "/receipts/$receiptUuid/$pageName/extra",
            "//receipts/$receiptUuid/$pageName",
            "/receipts//$receiptUuid/$pageName",
            "/receipts/$receiptUuid/${pageName.replace("-", "%2D")}",
            "/other/$receiptUuid/$pageName",
            "/databases/receipt-vault.db",
            "/db-backups/0001-v1-to-v2/receipt-vault.db",
        )
        for (path in bad) {
            val uri = raw(path)
            assertThrows(path, FileNotFoundException::class.java) { provider().openFile(uri, "r") }
            assertThrows(path, IllegalArgumentException::class.java) { provider().query(uri, null, null, null, null) }
            assertNull(path, provider().getType(uri))
            assertEquals(path, 0, provider().delete(uri, null, null))
        }
        // Another authority is not ours either.
        val foreign = Uri.parse("content://com.example.other/receipts/$receiptUuid/$pageName")
        assertThrows(FileNotFoundException::class.java) { provider().openFile(foreign, "r") }
        assertNull(provider().getType(foreign))
    }

    @Test
    fun aReceiptDirectoryLinkedOutsideReceipts_isRefused() {
        val outsideUuid = "7c9e6679-7425-40de-944b-e07fc1f90ae7"
        val elsewhere = File(context.filesDir, "elsewhere").apply { mkdirs() }
        File(elsewhere, pageName).writeBytes(byteArrayOf(9, 9, 9))
        Files.createSymbolicLink(File(files.receiptsRoot, outsideUuid).toPath(), elsewhere.toPath())
        val uri = raw("/receipts/$outsideUuid/$pageName")

        assertThrows(FileNotFoundException::class.java) { provider().openFile(uri, "r") }
        assertThrows(IllegalArgumentException::class.java) { provider().query(uri, null, null, null, null) }
    }

    @Test
    fun aPageThatIsALinkOrADirectory_orIsMissing_isNotServed() {
        val linkName = "11111111-2222-4333-8444-555555555555.jpg"
        Files.createSymbolicLink(File(files.receiptDir(receiptUuid), linkName).toPath(), page.toPath())
        val dirName = "11111111-2222-4333-8444-666666666666.jpg"
        File(files.receiptDir(receiptUuid), dirName).mkdirs()
        val missingName = "11111111-2222-4333-8444-777777777777.jpg"
        for (name in listOf(linkName, dirName, missingName)) {
            assertThrows(name, FileNotFoundException::class.java) {
                provider().openFile(raw("/receipts/$receiptUuid/$name"), "r")
            }
        }
    }

    // --- End to end: the share request's URIs through the real provider and paths file ---

    @Test
    fun theShareRequestsUris_resolveToTheStoredBytesNamesAndTypes() {
        val second = files.pageFile(receiptUuid, "11111111-2222-4333-8444-888888888888.png").apply { writeBytes(pngBytes()) }
        val capturedAt = Instant.parse("2026-11-04T03:10:00Z").toEpochMilli()
        val plan = ShareRequest.plan(
            ShareRequest.checkPages(listOf(page, second)),
            capturedAt,
            ZoneId.of("America/Los_Angeles"),
        ) as SharePlan.Ready
        val intent = ShareRequest.sendIntent(context, plan)
        val uris = intent.getParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, Uri::class.java)!!

        assertTrue(resolver.acquireContentProviderClient(authority)!!.use { it.localContentProvider } is ReceiptShareProvider)
        assertEquals(listOf(authority, authority), uris.map { it.authority })
        assertEquals("${context.packageName}.share", ReceiptShareProvider.authority(context))
        val expected = listOf(
            Triple(page, "receipt-2026-11-03-1910-page-1-of-2.jpg", "image/jpeg"),
            Triple(second, "receipt-2026-11-03-1910-page-2-of-2.png", "image/png"),
        )
        uris.zip(expected).forEach { (uri, want) ->
            val (file, name, type) = want
            assertArrayEquals(file.readBytes(), resolver.openInputStream(uri)!!.use { it.readBytes() })
            assertEquals(name to file.length(), queryNameAndSize(uri))
            assertEquals(type, resolver.getType(uri))
        }
    }
}
