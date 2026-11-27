package com.receiptvault.app.data

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Receipts: Room rows plus image files below filesDir/receipts/.
 *
 * Save rule: the database row is written only after every image file is complete and re-checked, so a row never
 * points at missing images. The worst case after a crash is an unreferenced directory, which is left on disk
 * ("leak rather than lose"; docs/plans/step-2-scan-save.md, section 3).
 *
 * Delete rule: the row goes first, then the directory, guarded by a delete marker that lets an interrupted delete
 * be finished at the next start (docs/plans/step-3-detail-notes-delete.md, section 5).
 *
 * Once [isDatabaseFailed] reports [DatabaseStatus.FAILED] (open failure, corruption or a failed query), nothing
 * reaches the database: not even a cleanup query, and files are kept ("leak rather than lose"; plan decision D9).
 */
class ReceiptRepository(
    private val dao: ReceiptDao,
    private val files: ReceiptFiles,
    private val contentResolver: ContentResolver,
    private val clock: Clock,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** True once the database status is [DatabaseStatus.FAILED]: nothing may be written for the rest of the session. */
    val isDatabaseFailed: () -> Boolean = { false },
    /** Test seam: runs after the move into receipts/ and before the pre-insert re-check. */
    private val afterCommitForTest: (receiptDir: File) -> Unit = {},
    /** Test seam: runs after the delete marker is written, before the status re-check that precedes the row delete. */
    private val beforeRowDeleteForTest: () -> Unit = {},
    /** Test seam: runs after the row delete and before the status re-check that precedes the directory delete. */
    private val afterRowDeleteForTest: () -> Unit = {},
    /** Deletes filesDir/receipts/<uuid>; replaceable only so tests can make the directory delete fail. */
    private val deleteReceiptDir: (uuid: String) -> Boolean = files::deleteReceiptDir,
) {
    /**
     * Serializes the operations that touch both files and rows (saves, deletes, finishing interrupted deletes), so
     * they never interleave their file steps. Note writes touch one column and no files, and do not take it.
     */
    private val storageMutex = Mutex()

    fun observeReceiptList(): Flow<List<ReceiptListItem>> = dao.observeReceiptList()

    /** One receipt with its pages (in no particular order), or null once the row does not exist. */
    fun observeReceipt(id: Long): Flow<ReceiptWithPages?> = dao.observeReceiptWithPages(id)

    /**
     * Copies [sources] (one per page, in page order) into app-private storage and inserts the receipt.
     * Works for `file://` and `content://` URIs. Throws if anything fails; nothing half-saved is left behind
     * except, in rare cases, an unreferenced directory in receipts/ (never a row without its images).
     * Throws [DatabaseFailedException] without writing to the database once the status is FAILED.
     *
     * @return the new receipt's uuid.
     */
    suspend fun createReceipt(sources: List<Uri>, source: String): String = withContext(ioDispatcher) {
        require(sources.isNotEmpty()) { "A receipt needs at least one page" }
        require(source in ReceiptSource.ALL) { "Unknown source: $source" }
        storageMutex.withLock {
            // Once files start moving, finish the save even if the caller is cancelled.
            withContext(NonCancellable) { saveLocked(sources, source) }
        }
    }

    private suspend fun saveLocked(sources: List<Uri>, source: String): String {
        // 0. Database already FAILED: touch nothing. The scanner's output stays in cacheDir.
        if (isDatabaseFailed()) throw DatabaseFailedException()

        // 1. Identity, file names, and one clock reading: the time the receipt is added to the app, which for a
        // scan is also its capture time.
        val uuid = files.newReceiptUuid()
        val pageFileNames = sources.map { files.newPageFileName(ReceiptFiles.EXTENSION_JPG) }
        val now = clock.instant()
        val offsetMinutes = clock.zone.rules.getOffset(now).totalSeconds / 60

        // 2.-4. Copy every page into staging/<uuid>, then move the directory into receipts/ atomically.
        val stagingDir = files.stagingDir(uuid)
        try {
            if (!stagingDir.mkdirs()) throw IOException("Could not create $stagingDir")
            sources.forEachIndexed { index, uri ->
                val target = files.stagingPageFile(uuid, pageFileNames[index])
                copyAndSync(uri, target)
                if (target.length() <= 0L) throw IOException("Page ${index + 1} is empty")
                // Scans must decode as images. Imports (step 3a) skip this: their checks depend on the image type
                // (for example, BitmapFactory cannot decode AVIF on Android 11).
                if (source == ReceiptSource.SCAN && !hasImageBounds(target)) {
                    throw IOException("Page ${index + 1} is not a readable image")
                }
            }
            ReceiptFiles.syncDirectory(stagingDir)
            files.commitStaging(uuid)
        } catch (e: Throwable) {
            // Nothing is committed yet: staging never holds saved data, so it is always safe to delete.
            try {
                if (!files.deleteStagingDir(uuid)) Log.w(TAG, "Could not fully delete staging for $uuid")
            } catch (cleanup: Exception) {
                e.addSuppressed(cleanup)
            }
            throw e
        }

        // 5.-6. Re-check the committed files, then insert all rows in one transaction.
        try {
            afterCommitForTest(files.receiptDir(uuid))
            pageFileNames.forEach { name ->
                val file = files.pageFile(uuid, name)
                if (!file.isFile || file.length() <= 0L) throw IOException("Committed page file missing: $name")
            }
            // The status may have become FAILED while the files were copied: then no row may be written.
            if (isDatabaseFailed()) throw DatabaseFailedException()
            dao.insertReceiptWithPages(
                ReceiptEntity(
                    uuid = uuid,
                    capturedAt = now.toEpochMilli(),
                    capturedUtcOffsetMin = offsetMinutes,
                    addedAt = now.toEpochMilli(),
                    source = source,
                ),
                pageFileNames,
            )
        } catch (e: Throwable) {
            if (isDatabaseFailed()) {
                // No query may reach a FAILED database, so nothing proves there is no row: keep the files.
                Log.w(TAG, "Database FAILED during the save of receipt $uuid; keeping its files")
            } else {
                removeUnreferencedReceiptDir(uuid)
            }
            throw e
        }

        // 7. Only after the commit: best-effort delete of the scanner's temporary files.
        sources.forEach { uri ->
            try {
                files.deleteScannerTempFile(uri)
            } catch (e: Exception) {
                Log.w(TAG, "Could not delete scanner temp file $uri", e)
            }
        }
        return uuid
    }

    /**
     * After a failed re-check or insert: deletes receipts/<uuid> only if a query succeeds and shows no row with
     * that uuid. If the query itself fails, the directory is kept, because losing images is worse than leaking them.
     */
    private suspend fun removeUnreferencedReceiptDir(uuid: String) {
        val rows = try {
            dao.countByUuid(uuid)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Could not check for receipt $uuid; keeping its files", e)
            return
        }
        if (rows == 0) {
            if (!deleteReceiptDir(uuid)) Log.w(TAG, "Could not fully delete the unsaved receipt $uuid")
        } else {
            Log.w(TAG, "Receipt $uuid has a row after a failed save; keeping its files")
        }
    }

    /**
     * Sets the note of receipt [id]: [text] is trimmed, and blank text is stored as NULL (no note). No length limit.
     *
     * Does not take the storage mutex: it writes one column of one row and no files, and Room serializes database
     * writes, so a note write never waits behind a long save. Throws [DatabaseFailedException] without writing
     * once the status is FAILED.
     *
     * @return the number of updated rows: 1, or 0 when the receipt no longer exists (deleted meanwhile).
     */
    suspend fun updateNote(id: Long, text: String): Int = withContext(ioDispatcher) {
        if (isDatabaseFailed()) throw DatabaseFailedException()
        dao.updateNote(id, normalizeNote(text))
    }

    /**
     * Deletes receipt [id]: its row and page rows, then its directory with every image file (hard constraint 6).
     * Deleting a receipt that does not exist does nothing, so a double tap is harmless.
     *
     * Order (docs/plans/step-3-detail-notes-delete.md, section 5): marker, status re-check, row, status re-check,
     * directory, marker. The row goes first, so a row never points at deleted images; the marker records that the
     * user confirmed the delete, so [finishPendingDeletes] can finish it after a crash. Throws when the receipt
     * could not be deleted; the receipt then stays as it was, except when the row delete failed with an unknown
     * outcome, which [finishPendingDeletes] resolves by querying. Once the row is gone, a failure to delete the
     * files does not throw: the marker stays and the files are retried at the next start.
     */
    suspend fun deleteReceipt(id: Long): Unit = withContext(ioDispatcher) {
        storageMutex.withLock { deleteLocked(id) }
    }

    private suspend fun deleteLocked(id: Long) {
        // 1. Database FAILED: touch nothing.
        if (isDatabaseFailed()) throw DatabaseFailedException()
        // 2. No row: nothing to delete. A failing query throws; nothing is touched.
        val receipt = dao.findById(id) ?: return
        val uuid = receipt.uuid
        // 3. Validate the directory path before deleting anything; an invalid uuid or path throws here.
        files.receiptDir(uuid)

        // From the marker on, finish even if the caller is cancelled.
        withContext(NonCancellable) {
            // 4. The marker: the user confirmed this delete.
            files.writeDeleteMarker(uuid)

            // 5. FAILED now: nothing is deleted. The marker stays; the next start that reaches READY sees the row
            // and removes it.
            beforeRowDeleteForTest()
            if (isDatabaseFailed()) throw DatabaseFailedException()

            // 6. The row (page rows go with it through ON DELETE CASCADE). If this throws, the outcome is unknown:
            // the marker stays and finishPendingDeletes decides at the next start by querying.
            if (dao.deleteById(id) != 1) {
                // The row vanished after step 2. Only a successful query proves it is gone.
                val remaining = dao.countByUuid(uuid)
                if (remaining != 0) throw IllegalStateException("Receipt $uuid still exists after its delete")
            }
            afterRowDeleteForTest()

            // 7. FAILED now: the row is gone, but the files and the marker are kept; the next start that reaches
            // READY deletes both.
            if (isDatabaseFailed()) {
                Log.w(TAG, "Database FAILED after deleting the row of receipt $uuid; its files are deleted later")
                return@withContext
            }

            // 8.-9. The directory (missing counts as gone), then the marker.
            finishFilesOfDeletedReceipt(uuid)
        }
    }

    /**
     * Finishes deletes that were interrupted (crash, failure or FAILED status), one delete marker at a time. Called
     * once the database status is READY, never while it is OPENING or FAILED. Not a sweep: it only touches receipts
     * the user confirmed for deletion, and deletes files only right after a successful query proved the row is
     * gone. A receipt directory without a marker is never touched.
     *
     * - Row exists (the delete never reached the row): only the marker is removed; the receipt stays intact.
     * - No row: the directory is deleted, then the marker.
     * - Status FAILED, or the query fails: stop and keep every remaining marker and directory.
     * - A marker name that is not a canonical uuid: logged and left alone.
     */
    suspend fun finishPendingDeletes(): Unit = withContext(ioDispatcher) {
        storageMutex.withLock {
            withContext(NonCancellable) { finishPendingDeletesLocked() }
        }
    }

    private suspend fun finishPendingDeletesLocked() {
        for (name in files.deleteMarkerNames()) {
            if (!ReceiptFiles.isCanonicalUuid(name)) {
                Log.w(TAG, "Ignoring an unexpected entry in pending-deletes: '$name'")
                continue
            }
            if (isDatabaseFailed()) {
                Log.w(TAG, "Database FAILED; keeping the remaining delete markers")
                return
            }
            val rows = try {
                dao.countByUuid(name)
            } catch (e: Exception) {
                Log.w(TAG, "Could not check for receipt $name; keeping the remaining delete markers", e)
                return
            }
            try {
                if (rows != 0) {
                    // The delete never reached the row: the receipt is intact and the user can delete it again.
                    Log.i(TAG, "Receipt $name still exists; removing its stale delete marker")
                    files.removeDeleteMarker(name)
                    continue
                }
                // The query proved the row is gone. Re-check the status right before deleting files.
                if (isDatabaseFailed()) {
                    Log.w(TAG, "Database FAILED; keeping the remaining delete markers")
                    return
                }
                finishFilesOfDeletedReceipt(name)
            } catch (e: Exception) {
                // For example an invalid path (a symbolic link): logged, the marker stays.
                Log.w(TAG, "Could not finish the delete of receipt $name", e)
            }
        }
    }

    /**
     * Steps 8 and 9 of a delete, for a receipt whose row is known to be gone: deletes its directory (missing
     * counts as gone), then its marker. If the directory is not gone, the marker stays for the next start.
     */
    private fun finishFilesOfDeletedReceipt(uuid: String) {
        val gone = try {
            deleteReceiptDir(uuid)
        } catch (e: Exception) {
            Log.w(TAG, "Could not delete the files of receipt $uuid", e)
            false
        }
        if (!gone) {
            Log.w(TAG, "Files of receipt $uuid are not fully deleted; retrying at the next start")
            return
        }
        val markerRemoved = try {
            files.removeDeleteMarker(uuid)
        } catch (e: Exception) {
            Log.w(TAG, "Could not remove the delete marker of receipt $uuid", e)
            false
        }
        // A marker left behind is harmless: the next start finds no row and no directory and removes it.
        if (!markerRemoved) Log.w(TAG, "The delete marker of receipt $uuid stays until the next start")
    }

    private fun copyAndSync(uri: Uri, target: File) {
        val input = contentResolver.openInputStream(uri) ?: throw IOException("Could not open $uri")
        input.use { stream ->
            FileOutputStream(target).use { out ->
                stream.copyTo(out)
                out.flush()
                out.fd.sync()
            }
        }
    }

    private fun hasImageBounds(file: File): Boolean {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        return options.outWidth > 0 && options.outHeight > 0
    }

    companion object {
        private const val TAG = "ReceiptRepository"

        /** A note as stored: trimmed, and NULL when blank. */
        fun normalizeNote(text: String): String? = text.trim().ifEmpty { null }
    }
}

/** A write was refused because the database status is [DatabaseStatus.FAILED]; nothing was written to it. */
class DatabaseFailedException : IllegalStateException("The database is unusable (FAILED); nothing was written")
