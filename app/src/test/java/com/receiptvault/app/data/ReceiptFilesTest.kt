package com.receiptvault.app.data

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReceiptFilesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var files: ReceiptFiles
    private val uuid = "3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69"
    private val pageName = "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.jpg"

    @Before
    fun setUp() {
        files = ReceiptFiles(context.filesDir, context.cacheDir)
    }

    @Test
    fun generatedNamesAreCanonicalAndValid() {
        repeat(20) {
            val newUuid = files.newReceiptUuid()
            assertTrue(newUuid, ReceiptFiles.isCanonicalUuid(newUuid))
            val name = files.newPageFileName()
            assertTrue(name, ReceiptFiles.isValidPageFileName(name))
            assertTrue(name.endsWith(".jpg"))
        }
        assertThrows(IllegalArgumentException::class.java) { files.newPageFileName("png") }
    }

    @Test
    fun buildsPathsInsideFilesDir() {
        val receipts = File(context.filesDir.canonicalFile, "receipts")
        assertEquals(File(receipts, uuid), files.receiptDir(uuid))
        assertEquals(File(File(receipts, uuid), pageName), files.pageFile(uuid, pageName))
        val staging = File(context.filesDir.canonicalFile, "staging")
        assertEquals(File(staging, uuid), files.stagingDir(uuid))
        assertEquals(File(File(staging, uuid), pageName), files.stagingPageFile(uuid, pageName))
    }

    @Test
    fun rejectsInvalidReceiptUuids() {
        val invalid = listOf(
            "",
            "3F2C8A9E-5B1D-4C7E-9A0F-1E2D3C4B5A69", // uppercase
            "1-1-1-1-1", // accepted by UUID.fromString, but not canonical
            "3f2c8a9e5b1d4c7e9a0f1e2d3c4b5a69", // no dashes
            "..",
            ".",
            "../receipts",
            "3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69/..",
            "a/b",
            " 3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69",
        )
        for (value in invalid) {
            assertThrows("receiptDir('$value')", IllegalArgumentException::class.java) { files.receiptDir(value) }
            assertThrows("stagingDir('$value')", IllegalArgumentException::class.java) { files.stagingDir(value) }
            assertThrows(IllegalArgumentException::class.java) { files.pageFile(value, pageName) }
        }
    }

    @Test
    fun rejectsInvalidPageFileNames() {
        val invalid = listOf(
            "",
            "page1.jpg",
            "0A1B2C3D-4E5F-4A6B-8C7D-9E0F1A2B3C4D.jpg", // uppercase
            "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d", // no extension
            "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.png", // unknown extension in step 2
            "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.JPG",
            "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.jpg.jpg",
            "../0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.jpg",
            "x/0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.jpg",
            ".jpg",
        )
        for (name in invalid) {
            assertThrows("pageFile('$name')", IllegalArgumentException::class.java) { files.pageFile(uuid, name) }
            assertThrows(IllegalArgumentException::class.java) { files.stagingPageFile(uuid, name) }
        }
    }

    @Test
    fun rejectsReceiptsDirectoryThatResolvesOutsideFilesDir() {
        // filesDir/receipts is a symlink to somewhere else: every path below it must be refused.
        val outside = Files.createTempDirectory("outside").toFile()
        val link = File(context.filesDir, "receipts")
        link.deleteRecursively()
        Files.createSymbolicLink(link.toPath(), outside.toPath())
        try {
            assertThrows(IllegalArgumentException::class.java) { files.receiptDir(uuid) }
            assertThrows(IllegalArgumentException::class.java) { files.pageFile(uuid, pageName) }
        } finally {
            Files.delete(link.toPath())
            outside.deleteRecursively()
        }
    }

    @Test
    fun rejectsReceiptsDirectoryReplacedBySymlinkAfterRootsWereCached() {
        files.receiptDir(uuid) // caches the resolved roots
        val outside = Files.createTempDirectory("outside").toFile()
        val link = File(context.filesDir, "receipts")
        link.deleteRecursively()
        Files.createSymbolicLink(link.toPath(), outside.toPath())
        try {
            assertThrows(IllegalArgumentException::class.java) { files.receiptDir(uuid) }
            assertThrows(IllegalArgumentException::class.java) { files.pageFile(uuid, pageName) }
        } finally {
            Files.delete(link.toPath())
            outside.deleteRecursively()
        }
    }

    @Test
    fun rejectsReceiptDirectoryThatIsASymlinkOutside() {
        val outside = Files.createTempDirectory("outside").toFile()
        val receipts = File(context.filesDir, "receipts").apply { mkdirs() }
        val link = File(receipts, uuid)
        Files.createSymbolicLink(link.toPath(), outside.toPath())
        try {
            assertThrows(IllegalArgumentException::class.java) { files.receiptDir(uuid) }
            assertThrows(IllegalArgumentException::class.java) { files.pageFile(uuid, pageName) }
        } finally {
            Files.delete(link.toPath())
            outside.deleteRecursively()
        }
    }

    @Test
    fun commitStagingMovesTheWholeDirectory() {
        val staged = files.stagingPageFile(uuid, pageName)
        staged.parentFile!!.mkdirs()
        staged.writeBytes(byteArrayOf(1, 2, 3))

        files.commitStaging(uuid)

        assertFalse(files.stagingDir(uuid).exists())
        assertEquals(listOf<Byte>(1, 2, 3), files.pageFile(uuid, pageName).readBytes().toList())
    }

    @Test
    fun commitStagingNeverOverwritesAnExistingReceipt() {
        val existing = files.pageFile(uuid, pageName)
        existing.parentFile!!.mkdirs()
        existing.writeBytes(byteArrayOf(9))
        files.stagingPageFile(uuid, pageName).apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1)) }

        assertThrows(java.io.IOException::class.java) { files.commitStaging(uuid) }
        assertEquals(listOf<Byte>(9), existing.readBytes().toList())
    }

    @Test
    fun deletesScannerFilesOnlyInsideCacheDir() {
        val inCache = File(context.cacheDir, "mlkit_docscan_ui_client/page.jpg").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(1))
        }
        assertTrue(files.deleteScannerTempFile(Uri.fromFile(inCache)))
        assertFalse(inCache.exists())

        // A file:// URI outside cacheDir is refused before anything is deleted.
        val inFilesDir = File(context.filesDir, "keep.jpg").apply { writeBytes(byteArrayOf(1)) }
        assertThrows(IllegalArgumentException::class.java) { files.deleteScannerTempFile(Uri.fromFile(inFilesDir)) }
        assertTrue(inFilesDir.exists())

        // ".." cannot escape cacheDir either.
        val escaping = Uri.parse("file://${context.cacheDir.path}/../files/keep.jpg")
        assertThrows(IllegalArgumentException::class.java) { files.deleteScannerTempFile(escaping) }
        assertTrue(inFilesDir.exists())

        // cacheDir itself is never deleted.
        assertThrows(IllegalArgumentException::class.java) { files.deleteScannerTempFile(Uri.fromFile(context.cacheDir)) }
        assertTrue(context.cacheDir.exists())
    }

    @Test
    fun neverTouchesContentUris() {
        val uri = Uri.parse("content://media/external/images/media/42")
        assertFalse(files.deleteScannerTempFile(uri))
    }

    @Test
    fun wipeStagingDeletesOnlyStaging() {
        files.stagingPageFile(uuid, pageName).apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1)) }
        val committed = files.pageFile(uuid, pageName).apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(2)) }

        files.wipeStaging()

        assertFalse(files.stagingRoot.exists())
        assertTrue(committed.exists())
    }
}
