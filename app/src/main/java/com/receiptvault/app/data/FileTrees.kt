package com.receiptvault.app.data

import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest

/**
 * The app's one recursive delete, directory sync, copy-and-sync and SHA-256, shared by [ReceiptFiles] (receipt
 * directories, staging), [ReceiptRepository], [DatabaseBackup] (copies in filesDir/db-backups/) and the archive code,
 * so each exists exactly once (docs/plans/step-4f-simplify.md, B19).
 */
object FileTrees {
    private const val TAG = "FileTrees"

    /**
     * Deletes [root] and everything below it, walking without following symbolic links: a link anywhere below
     * [root] is deleted as a link, never its target. Kotlin's File.deleteRecursively is not used anywhere, because
     * its walk follows symlinked directories.
     *
     * - A [root] that does not exist counts as already gone (true).
     * - [root] itself must be a real directory, checked without following links. A symlinked root (or a plain
     *   file) is refused and logged; nothing is deleted (false).
     * - Entries that cannot be deleted are logged and the walk continues; the result says whether [root] is gone.
     */
    fun deleteTree(root: File): Boolean {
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

    /**
     * Flushes a directory's entries to storage (fsync on the directory), and throws the [IOException] when that fails.
     * For steps whose durability must be confirmed before going on (the database's safety copy).
     *
     * An [UnsupportedOperationException] (a platform whose file system cannot fsync a directory at all) is only
     * logged: on such a platform every call would fail the same way, so treating it as an error would block every
     * start for good, while the files themselves are still fsynced. App-private storage on a phone (ext4 or f2fs
     * below /data) supports directory fsync, so this case is not expected there.
     */
    fun syncDirectoryOrThrow(dir: File) {
        try {
            FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } catch (e: UnsupportedOperationException) {
            Log.w(TAG, "This platform cannot sync directory $dir; continuing without it", e)
        }
    }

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

    /**
     * Copies [input] as it is (streamed, nothing decoded) into the new file [target], then flushes and fsyncs it, so
     * the copy is on storage when this returns. [input] is closed afterwards.
     */
    fun copyAndSync(input: InputStream, target: File) {
        input.use { source ->
            FileOutputStream(target).use { out ->
                source.copyTo(out)
                out.flush()
                out.fd.sync()
            }
        }
    }

    /** The SHA-256 of [file], as 64 lowercase hex digits. */
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return sha256Hex(digest)
    }

    /**
     * The SHA-256 that [digest] has taken so far (which resets it), as 64 lowercase hex digits: for a hash taken while
     * the bytes stream past.
     */
    fun sha256Hex(digest: MessageDigest): String {
        val bytes = digest.digest()
        val chars = CharArray(bytes.size * 2)
        bytes.forEachIndexed { i, b ->
            val v = b.toInt() and 0xFF
            chars[i * 2] = HEX[v ushr 4]
            chars[i * 2 + 1] = HEX[v and 0x0F]
        }
        return String(chars)
    }

    private val HEX = "0123456789abcdef".toCharArray()
}
