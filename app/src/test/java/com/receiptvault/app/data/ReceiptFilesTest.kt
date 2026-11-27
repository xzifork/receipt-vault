package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Paths are built and validated in one place, and every recursive delete walks without following symbolic links.
 *
 * Runs with a plain Application: the app's own start-up (which finishes interrupted deletes) must not race the
 * delete markers these tests create.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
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
        for (extension in listOf("jpg", "png", "webp", "heic")) {
            val name = files.newPageFileName(extension)
            assertTrue(name, ReceiptFiles.isValidPageFileName(name))
            assertTrue(name.endsWith(".$extension"))
        }
        for (extension in listOf("avif", "gif", "jpeg", "JPG", "part", "")) {
            assertThrows(extension, IllegalArgumentException::class.java) { files.newPageFileName(extension) }
        }
    }

    @Test
    fun knownExtensions_areExactlyTheSupportedFormats() {
        // An extension is never removed once released (stored files and archives use it).
        assertEquals(setOf("jpg", "png", "webp", "heic"), ReceiptFiles.KNOWN_EXTENSIONS)
        assertEquals(ReceiptFiles.KNOWN_EXTENSIONS, ImageFormat.entries.map { it.extension }.toSet())
        for (extension in listOf("jpg", "png", "webp", "heic")) {
            val name = "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.$extension"
            assertTrue(name, ReceiptFiles.isValidPageFileName(name))
            assertEquals(File(files.receiptDir(uuid), name), files.pageFile(uuid, name))
            assertEquals(File(files.stagingDir(uuid), name), files.stagingPageFile(uuid, name))
        }
        for (extension in listOf("avif", "gif", "bmp", "dng", "heif", "jpeg", "part", "tmp")) {
            val name = "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.$extension"
            assertFalse(name, ReceiptFiles.isValidPageFileName(name))
            assertThrows(name, IllegalArgumentException::class.java) { files.pageFile(uuid, name) }
            assertThrows(name, IllegalArgumentException::class.java) { files.stagingPageFile(uuid, name) }
        }
    }

    @Test
    fun partFile_isAcceptedOnlyByTheStagingBuilder() {
        val pageUuid = "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d"
        val partName = "$pageUuid.part"

        // The staging-only builder gives staging/<uuid>/<page-uuid>.part ...
        assertEquals(File(files.stagingDir(uuid), partName), files.stagingPartFile(uuid, pageUuid))
        // ... and validates the page uuid like every other path.
        for (value in listOf("", "..", "a/b", pageUuid.uppercase(), "$pageUuid.jpg", "1-1-1-1-1")) {
            assertThrows("stagingPartFile('$value')", IllegalArgumentException::class.java) {
                files.stagingPartFile(uuid, value)
            }
        }
        // The .part name is never a page name: not in receipts/, not as a staged page.
        assertFalse(ReceiptFiles.isValidPageFileName(partName))
        assertThrows(IllegalArgumentException::class.java) { files.pageFile(uuid, partName) }
        assertThrows(IllegalArgumentException::class.java) { files.stagingPageFile(uuid, partName) }
    }

    @Test
    fun renameStagedPart_givesTheFinalNameInStaging() {
        val pageUuid = "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d"
        val part = files.stagingPartFile(uuid, pageUuid).apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1, 2)) }

        val name = files.renameStagedPart(uuid, pageUuid, "webp")

        assertEquals("$pageUuid.webp", name)
        assertFalse(part.exists())
        assertArrayEquals(byteArrayOf(1, 2), files.stagingPageFile(uuid, name).readBytes())
        assertThrows(IllegalArgumentException::class.java) { files.renameStagedPart(uuid, pageUuid, "avif") }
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
            "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.avif", // AVIF is not supported (step 3a)
            "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.part", // a page being copied, staging only
            "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.PNG",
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

    // --- The shared recursive delete (step 3) ---

    private val otherUuid = "7b1e4d2c-9a8f-4e6d-b5c4-3a2b1c0d9e8f"

    /** A receipt directory with two pages and a nested directory, like a future derived-files folder. */
    private fun receiptDirWithFiles(id: String): File {
        val page = files.pageFile(id, pageName).apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1, 2)) }
        File(page.parentFile, "1b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e.jpg").writeBytes(byteArrayOf(3))
        File(page.parentFile, "nested/deeper").mkdirs()
        File(page.parentFile, "nested/deeper/x.bin").writeBytes(byteArrayOf(4))
        return files.receiptDir(id)
    }

    /** A directory outside filesDir with one file, standing in for data a symlink could point at. */
    private fun outsideDirWithFile(): Pair<File, File> {
        val outside = Files.createTempDirectory("outside").toFile()
        val target = File(outside, "precious.jpg").apply { writeBytes(byteArrayOf(7, 7, 7)) }
        return outside to target
    }

    @Test
    fun deleteReceiptDir_deletesTheWholeDirectory_andNothingElse() {
        val dir = receiptDirWithFiles(uuid)
        val other = receiptDirWithFiles(otherUuid)
        val otherFilesBefore = other.walkTopDown().filter { it.isFile }.associate { it.path to it.readBytes() }

        assertTrue(files.deleteReceiptDir(uuid))

        assertFalse(dir.exists())
        assertTrue(files.receiptsRoot.isDirectory)
        otherFilesBefore.forEach { (path, bytes) -> assertArrayEquals(path, bytes, File(path).readBytes()) }
    }

    @Test
    fun deleteReceiptDir_missingDirectoryCountsAsGone() {
        assertFalse(files.receiptDir(uuid).exists())
        assertTrue(files.deleteReceiptDir(uuid))
        assertTrue(files.deleteStagingDir(uuid))
    }

    @Test
    fun deleteReceiptDir_rejectsInvalidUuidsBeforeTouchingAnything() {
        val dir = receiptDirWithFiles(uuid)
        val staged = files.stagingPageFile(uuid, pageName).apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1)) }
        val invalid = listOf("", "..", ".", "../staging", "$uuid/..", uuid.uppercase(), "a/b", " $uuid")
        for (value in invalid) {
            assertThrows("deleteReceiptDir('$value')", IllegalArgumentException::class.java) {
                files.deleteReceiptDir(value)
            }
            assertThrows("deleteStagingDir('$value')", IllegalArgumentException::class.java) {
                files.deleteStagingDir(value)
            }
        }
        assertTrue(dir.isDirectory)
        assertEquals(3, dir.walkTopDown().count { it.isFile })
        assertTrue(staged.isFile)
        assertTrue(files.receiptsRoot.isDirectory)
        assertTrue(files.stagingRoot.isDirectory)
    }

    @Test
    fun deleteReceiptDir_removesSymlinksInsideAsLinks_andNeverTheirTargets() {
        val dir = receiptDirWithFiles(uuid)
        val (outside, target) = outsideDirWithFile()
        try {
            val dirLink = File(dir, "link-to-dir")
            val fileLink = File(dir, "nested/link-to-file")
            Files.createSymbolicLink(dirLink.toPath(), outside.toPath())
            Files.createSymbolicLink(fileLink.toPath(), target.toPath())

            assertTrue(files.deleteReceiptDir(uuid))

            assertFalse(dir.exists())
            assertFalse(Files.exists(dirLink.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
            assertTrue("The link's target directory must survive", outside.isDirectory)
            assertArrayEquals(byteArrayOf(7, 7, 7), target.readBytes())
        } finally {
            outside.deleteRecursively()
        }
    }

    @Test
    fun deleteReceiptDir_refusesASymlinkedRoot() {
        // receipts/<uuid> is a link to another receipt's directory (inside receipts/, so the path itself is valid).
        val other = receiptDirWithFiles(otherUuid)
        val link = File(files.receiptsRoot, uuid)
        Files.createSymbolicLink(link.toPath(), other.toPath())
        val otherFiles = other.walkTopDown().filter { it.isFile }.map { it.path }.toList()

        assertFalse("A symlinked root must be refused", files.deleteReceiptDir(uuid))

        assertTrue(Files.isSymbolicLink(link.toPath()))
        otherFiles.forEach { assertTrue(it, File(it).isFile) }
    }

    @Test
    fun deleteReceiptDir_refusesASymlinkedRootPointingOutside_beforeTouchingAnything() {
        val (outside, target) = outsideDirWithFile()
        val link = File(files.receiptsRoot.apply { mkdirs() }, uuid)
        Files.createSymbolicLink(link.toPath(), outside.toPath())
        try {
            assertThrows(IllegalArgumentException::class.java) { files.deleteReceiptDir(uuid) }
            assertTrue(Files.isSymbolicLink(link.toPath()))
            assertArrayEquals(byteArrayOf(7, 7, 7), target.readBytes())
        } finally {
            Files.delete(link.toPath())
            outside.deleteRecursively()
        }
    }

    @Test
    fun wipeStaging_removesSymlinksAsLinks_andNeverTheirTargets() {
        files.stagingPageFile(uuid, pageName).apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1)) }
        val (outside, target) = outsideDirWithFile()
        try {
            Files.createSymbolicLink(File(files.stagingDir(uuid), "link-to-dir").toPath(), outside.toPath())
            Files.createSymbolicLink(File(files.stagingRoot, "link-to-file").toPath(), target.toPath())

            files.wipeStaging()

            assertFalse(Files.exists(files.stagingRoot.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
            assertTrue(outside.isDirectory)
            assertArrayEquals(byteArrayOf(7, 7, 7), target.readBytes())
        } finally {
            outside.deleteRecursively()
        }
    }

    @Test
    fun deleteStagingDir_removesSymlinksAsLinks_andNeverTheirTargets() {
        val staged = files.stagingPageFile(uuid, pageName).apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1)) }
        val otherStaged = files.stagingPageFile(otherUuid, pageName).apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(2))
        }
        val (outside, target) = outsideDirWithFile()
        try {
            Files.createSymbolicLink(File(staged.parentFile, "link-to-dir").toPath(), outside.toPath())

            assertTrue(files.deleteStagingDir(uuid))

            assertFalse(files.stagingDir(uuid).exists())
            assertTrue(otherStaged.isFile)
            assertTrue(outside.isDirectory)
            assertArrayEquals(byteArrayOf(7, 7, 7), target.readBytes())
        } finally {
            outside.deleteRecursively()
        }
    }

    // --- Delete markers (step 3) ---

    @Test
    fun deleteMarkerPathsAreBuiltAndValidatedLikeReceiptPaths() {
        val root = File(context.filesDir.canonicalFile, "pending-deletes")
        assertEquals(File(root, uuid), files.deleteMarker(uuid))
        for (value in listOf("", "..", "../receipts", uuid.uppercase(), "a/b", "$uuid/..", "1-1-1-1-1")) {
            assertThrows("deleteMarker('$value')", IllegalArgumentException::class.java) { files.deleteMarker(value) }
            assertThrows(IllegalArgumentException::class.java) { files.writeDeleteMarker(value) }
            assertThrows(IllegalArgumentException::class.java) { files.removeDeleteMarker(value) }
        }
        assertFalse("Nothing may be created for an invalid uuid", root.exists())
    }

    @Test
    fun writeAndRemoveDeleteMarker() {
        files.writeDeleteMarker(uuid)
        assertTrue(files.deleteMarker(uuid).isFile)
        assertEquals(0L, files.deleteMarker(uuid).length())
        // Writing it again (a retry after a failed delete) keeps it.
        files.writeDeleteMarker(uuid)
        files.writeDeleteMarker(otherUuid)
        assertEquals(listOf(uuid, otherUuid).sorted(), files.deleteMarkerNames())

        assertTrue(files.removeDeleteMarker(uuid))
        assertFalse(files.deleteMarker(uuid).exists())
        assertTrue("Removing a missing marker is fine", files.removeDeleteMarker(uuid))
        assertEquals(listOf(otherUuid), files.deleteMarkerNames())
    }

    @Test
    fun rejectsADeleteMarkerThatIsASymlinkOutside() {
        val (outside, target) = outsideDirWithFile()
        files.pendingDeletesRoot.mkdirs()
        val link = File(files.pendingDeletesRoot, uuid)
        Files.createSymbolicLink(link.toPath(), target.toPath())
        try {
            assertThrows(IllegalArgumentException::class.java) { files.removeDeleteMarker(uuid) }
            assertTrue(target.isFile)
        } finally {
            Files.delete(link.toPath())
            outside.deleteRecursively()
        }
    }
}
