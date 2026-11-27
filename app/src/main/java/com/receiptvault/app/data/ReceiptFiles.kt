package com.receiptvault.app.data

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID

/**
 * The only place that builds and validates receipt file paths; nothing else concatenates paths.
 * Every violation throws before a file is read, written or deleted.
 *
 * Layout (docs/plans/step-2-scan-save.md, section 3):
 * ```
 * filesDir/receipts/<receipt-uuid>/<page-file-uuid>.<ext>   committed images (the only place images live)
 * filesDir/staging/<receipt-uuid>/...                       in-progress saves; wiped at app start
 * ```
 * Images are only ever written below filesDir (hard constraint 2). Nothing here sweeps receipts/: an unreferenced
 * receipt directory is left alone, because a sweep would delete every image if the database were ever empty or
 * unreadable ("leak rather than lose").
 */
class ReceiptFiles(filesDir: File, cacheDir: File) {

    private val filesRoot: File = filesDir.canonicalFile
    private val cacheRoot: File = cacheDir.canonicalFile

    // Canonical forms, resolved once on first use (not per call); symlinks are still followed when resolved.
    private val canonicalReceiptsRoot: File by lazy { receiptsRoot.canonicalFile }
    private val canonicalStagingRoot: File by lazy { stagingRoot.canonicalFile }

    /** filesDir/receipts: committed receipt directories. */
    val receiptsRoot: File = File(filesRoot, RECEIPTS_DIR)

    /** filesDir/staging: in-progress saves; never holds committed data. */
    val stagingRoot: File = File(filesRoot, STAGING_DIR)

    /** A new receipt identity: random UUID v4, canonical lowercase. */
    fun newReceiptUuid(): String = UUID.randomUUID().toString()

    /** A new random page file name, `<lowercase-uuid>.<extension>`. */
    fun newPageFileName(extension: String = EXTENSION_JPG): String {
        require(extension in KNOWN_EXTENSIONS) { "Unknown image extension: $extension" }
        return "${UUID.randomUUID()}.$extension"
    }

    /** filesDir/receipts/<uuid>. */
    fun receiptDir(uuid: String): File =
        requireInside(receiptsRoot, File(receiptsRoot, requireReceiptUuid(uuid)))

    /** filesDir/receipts/<uuid>/<fileName>. */
    fun pageFile(uuid: String, fileName: String): File =
        requireInside(receiptDir(uuid), File(receiptDir(uuid), requirePageFileName(fileName)))

    /** filesDir/staging/<uuid>. */
    fun stagingDir(uuid: String): File =
        requireInside(stagingRoot, File(stagingRoot, requireReceiptUuid(uuid)))

    /** filesDir/staging/<uuid>/<fileName>. */
    fun stagingPageFile(uuid: String, fileName: String): File =
        requireInside(stagingDir(uuid), File(stagingDir(uuid), requirePageFileName(fileName)))

    /**
     * Deletes everything in filesDir/staging/. Called synchronously at app start, before any save can begin.
     * Staging never holds committed data, so this can never delete a saved receipt. Nothing else is wiped.
     */
    fun wipeStaging() {
        if (stagingRoot.exists() && !stagingRoot.deleteRecursively()) {
            Log.w(TAG, "Could not fully wipe $stagingRoot")
        }
    }

    /**
     * Atomically moves filesDir/staging/<uuid> to filesDir/receipts/<uuid> (a rename within filesDir), then
     * syncs filesDir/receipts so the rename survives a power loss.
     */
    fun commitStaging(uuid: String) {
        val from = stagingDir(uuid)
        val to = receiptDir(uuid)
        if (!from.isDirectory) throw IOException("Nothing staged for $uuid")
        if (to.exists()) throw IOException("Receipt directory already exists: $uuid")
        if (!receiptsRoot.isDirectory && !receiptsRoot.mkdirs() && !receiptsRoot.isDirectory) {
            throw IOException("Could not create $receiptsRoot")
        }
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE)
        syncDirectory(receiptsRoot)
    }

    /**
     * Best-effort delete of one of the document scanner's temporary output files, after its copy is committed.
     * Only `file://` URIs whose canonical path is inside this app's own cacheDir are deleted. Content URIs
     * (gallery import) are never touched and return false. A `file://` URI outside cacheDir throws.
     */
    fun deleteScannerTempFile(uri: Uri): Boolean {
        if (uri.scheme != ContentResolver.SCHEME_FILE) return false
        val path = uri.path ?: return false
        val file = File(path).canonicalFile
        require(isStrictlyInside(cacheRoot, file)) { "Refusing to delete a file outside cacheDir: $file" }
        return file.isFile && file.delete()
    }

    private fun requireInside(parent: File, candidate: File): File {
        // Every receipt path must resolve inside filesDir/receipts or filesDir/staging, which themselves must
        // resolve inside filesDir (canonical paths, so symlinks and ".." cannot escape).
        val parentCanonical = parent.canonicalFile
        val root = when {
            isSameOrInside(canonicalReceiptsRoot, parentCanonical) -> canonicalReceiptsRoot
            isSameOrInside(canonicalStagingRoot, parentCanonical) -> canonicalStagingRoot
            else -> throw IllegalArgumentException("Not a receipt path: $parent")
        }
        require(isStrictlyInside(filesRoot, root)) { "$root resolves outside filesDir" }
        val canonical = candidate.canonicalFile
        require(isStrictlyInside(parentCanonical, canonical)) { "$candidate resolves outside $parent" }
        return candidate
    }

    companion object {
        private const val TAG = "ReceiptFiles"
        const val RECEIPTS_DIR = "receipts"
        const val STAGING_DIR = "staging"
        const val EXTENSION_JPG = "jpg"

        /** Extensions a page file may have. Step 3a extends this list for imported formats. */
        val KNOWN_EXTENSIONS: Set<String> = setOf(EXTENSION_JPG)

        /** True if [value] is a canonical lowercase UUID string. */
        fun isCanonicalUuid(value: String): Boolean =
            try {
                UUID.fromString(value).toString() == value
            } catch (e: IllegalArgumentException) {
                false
            }

        /** True if [name] is `<canonical lowercase uuid>.<known extension>`. */
        fun isValidPageFileName(name: String): Boolean {
            val dot = name.lastIndexOf('.')
            if (dot <= 0) return false
            return isCanonicalUuid(name.substring(0, dot)) && name.substring(dot + 1) in KNOWN_EXTENSIONS
        }

        fun requireReceiptUuid(uuid: String): String {
            require(isCanonicalUuid(uuid)) { "Not a canonical lowercase receipt UUID: '$uuid'" }
            return uuid
        }

        fun requirePageFileName(name: String): String {
            require(isValidPageFileName(name)) { "Not a valid page file name: '$name'" }
            return name
        }

        private fun isStrictlyInside(parent: File, child: File): Boolean =
            child.path.startsWith(parent.path + File.separator)

        /** Both arguments must already be canonical. */
        private fun isSameOrInside(parent: File, child: File): Boolean =
            child.path == parent.path || isStrictlyInside(parent, child)

        /** Flushes a directory's entries to storage (fsync on the directory). Best-effort; logs on failure. */
        fun syncDirectory(dir: File) {
            try {
                FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
            } catch (e: IOException) {
                Log.w(TAG, "Could not sync directory $dir", e)
            } catch (e: UnsupportedOperationException) {
                Log.w(TAG, "Could not sync directory $dir", e)
            }
        }
    }
}
