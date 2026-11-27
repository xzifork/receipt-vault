package com.receiptvault.app.data

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID

/**
 * The only place that builds and validates receipt file paths; nothing else concatenates paths.
 * Every violation throws before a file is read, written or deleted.
 *
 * Layout (docs/plans/step-2-scan-save.md, section 3; docs/plans/step-3-detail-notes-delete.md, section 5):
 * ```
 * filesDir/receipts/<receipt-uuid>/<page-file-uuid>.<ext>   committed images (the only place images live)
 * filesDir/staging/<receipt-uuid>/<page-file-uuid>.part     a page being copied (staging only, never committed)
 * filesDir/staging/<receipt-uuid>/<page-file-uuid>.<ext>    a copied page, renamed once its format is known
 * filesDir/pending-deletes/<receipt-uuid>                   empty delete markers: the user confirmed deleting it
 * ```
 * staging/ is wiped at app start. `<ext>` is one of [KNOWN_EXTENSIONS]; `.part` is never a valid page name.
 * Images are only ever written below filesDir (hard constraint 2). Nothing here sweeps receipts/: an unreferenced
 * receipt directory is left alone, because a sweep would delete every image if the database were ever empty or
 * unreadable ("leak rather than lose"). A receipt directory is only ever deleted by a running delete, by the
 * cleanup of a failed save, or when finishing a delete the user confirmed (a marker exists).
 *
 * Every recursive delete goes through one walk that never follows symbolic links ([deleteTree]): a link is
 * deleted as a link, never its target.
 */
open class ReceiptFiles(filesDir: File, cacheDir: File) {

    private val filesRoot: File = filesDir.canonicalFile
    private val cacheRoot: File = cacheDir.canonicalFile

    // Canonical forms, resolved once on first use (not per call); symlinks are still followed when resolved.
    private val canonicalReceiptsRoot: File by lazy { receiptsRoot.canonicalFile }
    private val canonicalStagingRoot: File by lazy { stagingRoot.canonicalFile }
    private val canonicalPendingDeletesRoot: File by lazy { pendingDeletesRoot.canonicalFile }

    /** filesDir/receipts: committed receipt directories. */
    val receiptsRoot: File = File(filesRoot, RECEIPTS_DIR)

    /** filesDir/staging: in-progress saves; never holds committed data. */
    val stagingRoot: File = File(filesRoot, STAGING_DIR)

    /**
     * filesDir/pending-deletes: one empty marker file per receipt whose delete the user confirmed and that may not
     * have finished yet. App-internal state; never exported.
     */
    val pendingDeletesRoot: File = File(filesRoot, PENDING_DELETES_DIR)

    /** A new receipt identity: random UUID v4, canonical lowercase. */
    fun newReceiptUuid(): String = UUID.randomUUID().toString()

    /** A new random page file name, `<lowercase-uuid>.<extension>`. */
    fun newPageFileName(extension: String = EXTENSION_JPG): String = pageFileName(newPageUuid(), extension)

    /** A new page identity (random UUID v4, canonical lowercase): the base of its staged and final file names. */
    fun newPageUuid(): String = UUID.randomUUID().toString()

    /** `<pageUuid>.<extension>`, validated. */
    fun pageFileName(pageUuid: String, extension: String): String {
        require(extension in KNOWN_EXTENSIONS) { "Unknown image extension: $extension" }
        return requirePageFileName("${requireUuid(pageUuid, "page")}.$extension")
    }

    /** filesDir/receipts/<uuid>. */
    fun receiptDir(uuid: String): File =
        requireInside(receiptsRoot, File(receiptsRoot, requireReceiptUuid(uuid)))

    /** filesDir/receipts/<uuid>/<fileName>. */
    open fun pageFile(uuid: String, fileName: String): File =
        requireInside(receiptDir(uuid), File(receiptDir(uuid), requirePageFileName(fileName)))

    /** filesDir/staging/<uuid>. */
    fun stagingDir(uuid: String): File =
        requireInside(stagingRoot, File(stagingRoot, requireReceiptUuid(uuid)))

    /** filesDir/staging/<uuid>/<fileName>. */
    fun stagingPageFile(uuid: String, fileName: String): File =
        requireInside(stagingDir(uuid), File(stagingDir(uuid), requirePageFileName(fileName)))

    /**
     * filesDir/staging/<uuid>/<pageUuid>.part: a page while it is copied, before its format is known. The only
     * builder that accepts the `.part` name; it is never a valid page name, so it can never reach receipts/.
     */
    fun stagingPartFile(uuid: String, pageUuid: String): File =
        requireInside(stagingDir(uuid), File(stagingDir(uuid), "${requireUuid(pageUuid, "page")}.$PART_EXTENSION"))

    /**
     * Renames the staged `<pageUuid>.part` to its final name `<pageUuid>.<extension>` (in staging/<uuid>/, before
     * the commit) and returns the final name. Throws if the rename fails.
     */
    fun renameStagedPart(uuid: String, pageUuid: String, extension: String): String {
        val fileName = pageFileName(pageUuid, extension)
        Files.move(
            stagingPartFile(uuid, pageUuid).toPath(),
            stagingPageFile(uuid, fileName).toPath(),
            StandardCopyOption.ATOMIC_MOVE,
        )
        return fileName
    }

    /** filesDir/pending-deletes/<uuid>: the delete marker of one receipt. */
    fun deleteMarker(uuid: String): File =
        requireInside(pendingDeletesRoot, File(pendingDeletesRoot, requireReceiptUuid(uuid)))

    /**
     * Deletes everything in filesDir/staging/. Called synchronously at app start, before any save can begin.
     * Staging never holds committed data, so this can never delete a saved receipt. Nothing else is wiped.
     */
    fun wipeStaging() {
        if (!deleteTree(stagingRoot)) Log.w(TAG, "Could not fully wipe $stagingRoot")
    }

    /**
     * Deletes filesDir/receipts/<uuid> and everything in it, then syncs filesDir/receipts so the delete survives a
     * power loss. Returns true when the directory is gone afterwards; a directory that does not exist counts as
     * already gone. Throws (before anything is deleted) if [uuid] or the path is invalid.
     */
    fun deleteReceiptDir(uuid: String): Boolean {
        val dir = receiptDir(uuid)
        if (!Files.exists(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) return true
        val gone = deleteTree(dir)
        syncDirectory(receiptsRoot)
        return gone
    }

    /** Deletes filesDir/staging/<uuid> (a failed save). Returns true when it is gone afterwards. */
    fun deleteStagingDir(uuid: String): Boolean = deleteTree(stagingDir(uuid))

    /**
     * Writes the delete marker of [uuid] (keeps it if it already exists), then syncs filesDir/pending-deletes so it
     * survives a power loss. Throws if the marker cannot be written; nothing has been deleted then.
     */
    fun writeDeleteMarker(uuid: String) {
        val marker = deleteMarker(uuid)
        if (!pendingDeletesRoot.isDirectory) {
            if (!pendingDeletesRoot.mkdirs() && !pendingDeletesRoot.isDirectory) {
                throw IOException("Could not create $pendingDeletesRoot")
            }
            syncDirectory(filesRoot)
        }
        if (!marker.createNewFile() && !marker.isFile) throw IOException("Could not write the delete marker of $uuid")
        syncDirectory(pendingDeletesRoot)
    }

    /**
     * Removes the delete marker of [uuid] (a link is removed as a link), then syncs filesDir/pending-deletes.
     * Returns true when no marker is left.
     */
    fun removeDeleteMarker(uuid: String): Boolean {
        val marker = deleteMarker(uuid).toPath()
        return try {
            Files.deleteIfExists(marker)
            syncDirectory(pendingDeletesRoot)
            true
        } catch (e: IOException) {
            Log.w(TAG, "Could not remove the delete marker of $uuid", e)
            false
        }
    }

    /**
     * The names of all entries in filesDir/pending-deletes, sorted. Names are not validated here: callers check
     * [isCanonicalUuid] and leave anything else alone.
     */
    fun deleteMarkerNames(): List<String> = pendingDeletesRoot.list().orEmpty().sorted()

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
        // Every receipt path must resolve inside filesDir/receipts, filesDir/staging or filesDir/pending-deletes,
        // which themselves must resolve inside filesDir (canonical paths, so symlinks and ".." cannot escape).
        val parentCanonical = parent.canonicalFile
        val root = when {
            isSameOrInside(canonicalReceiptsRoot, parentCanonical) -> canonicalReceiptsRoot
            isSameOrInside(canonicalStagingRoot, parentCanonical) -> canonicalStagingRoot
            isSameOrInside(canonicalPendingDeletesRoot, parentCanonical) -> canonicalPendingDeletesRoot
            else -> throw IllegalArgumentException("Not a receipt path: $parent")
        }
        require(isStrictlyInside(filesRoot, root)) { "$root resolves outside filesDir" }
        val canonical = candidate.canonicalFile
        require(isStrictlyInside(parentCanonical, canonical)) { "$candidate resolves outside $parent" }
        return candidate
    }

    /**
     * The app's one recursive delete. Deletes [root] and everything below it, walking without following symbolic
     * links: a link anywhere below [root] is deleted as a link, never its target. Kotlin's File.deleteRecursively
     * is not used, because its walk follows symlinked directories.
     *
     * - A [root] that does not exist counts as already gone (true).
     * - [root] itself must be a real directory, checked without following links. A symlinked root (or a plain
     *   file) is refused and logged; nothing is deleted (false).
     * - Entries that cannot be deleted are logged and the walk continues; the result says whether [root] is gone.
     */
    private fun deleteTree(root: File): Boolean {
        val rootPath = root.toPath()
        if (!Files.exists(rootPath, LinkOption.NOFOLLOW_LINKS)) return true
        if (!Files.isDirectory(rootPath, LinkOption.NOFOLLOW_LINKS)) {
            Log.w(TAG, "Refusing to delete $root: not a real directory (a symbolic link or a file)")
            return false
        }
        try {
            // No FOLLOW_LINKS: a symbolic link is passed to visitFile and deleted as a link.
            Files.walkFileTree(
                rootPath,
                object : SimpleFileVisitor<Path>() {
                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        deleteEntry(file)
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                        // For example a directory that cannot be listed; try to remove the entry itself anyway.
                        Log.w(TAG, "Could not visit $file", exc)
                        deleteEntry(file)
                        return FileVisitResult.CONTINUE
                    }

                    override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                        if (exc != null) Log.w(TAG, "Could not list all of $dir", exc)
                        deleteEntry(dir)
                        return FileVisitResult.CONTINUE
                    }
                },
            )
        } catch (e: IOException) {
            Log.w(TAG, "Could not delete $root", e)
        }
        return !Files.exists(rootPath, LinkOption.NOFOLLOW_LINKS)
    }

    private fun deleteEntry(path: Path) {
        try {
            Files.deleteIfExists(path)
        } catch (e: IOException) {
            Log.w(TAG, "Could not delete $path", e)
        }
    }

    companion object {
        private const val TAG = "ReceiptFiles"
        const val RECEIPTS_DIR = "receipts"
        const val STAGING_DIR = "staging"
        const val PENDING_DELETES_DIR = "pending-deletes"
        const val EXTENSION_JPG = "jpg"
        const val EXTENSION_PNG = "png"
        const val EXTENSION_WEBP = "webp"
        const val EXTENSION_HEIC = "heic"

        /** A page being copied into staging; never a valid page name. */
        private const val PART_EXTENSION = "part"

        /**
         * Extensions a page file may have (lowercase). An extension is never removed once released, because stored
         * files and backup archives use it (step 3a).
         */
        val KNOWN_EXTENSIONS: Set<String> = setOf(EXTENSION_JPG, EXTENSION_PNG, EXTENSION_WEBP, EXTENSION_HEIC)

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

        fun requireReceiptUuid(uuid: String): String = requireUuid(uuid, "receipt")

        private fun requireUuid(uuid: String, what: String): String {
            require(isCanonicalUuid(uuid)) { "Not a canonical lowercase $what UUID: '$uuid'" }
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
