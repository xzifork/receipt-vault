package com.receiptvault.app.data

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Receipts: Room rows plus image files below filesDir/receipts/.
 *
 * Save rule: the database row is written only after every image file is complete and re-checked, so a row never
 * points at missing images. The worst case after a crash is an unreferenced directory, which is left on disk
 * ("leak rather than lose"; docs/plans/step-2-scan-save.md, section 3). A save prepares its files in its own
 * staging directory without the storage lock, and takes the lock only to commit them
 * (docs/plans/step-3a-gallery-import.md, section 4.1).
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
    /**
     * The header check every page must pass: this phone can read the image's dimensions from its header. Replaceable
     * only so tests can accept HEIC, whose headers Robolectric cannot read.
     */
    private val hasReadableImageHeader: (File) -> Boolean = ::hasImageBounds,
    /**
     * Test seam: runs once the prepare phase is complete, immediately before waiting for the storage lock (the wait
     * is the next and only suspension point), without the lock.
     */
    private val beforeStorageLockForTest: (stagingDir: File) -> Unit = {},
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
     *
     * Every page must be JPEG, PNG, WebP or HEIC, detected from its own bytes, and a scanned page must be JPEG;
     * otherwise [UnsupportedImageException]. A page whose header this phone cannot read fails like an unreadable
     * source (an [IOException], not [UnsupportedImageException]). One failing page fails the whole receipt.
     * For an import, `captured_at` is the earliest photo time found in the pages' EXIF data, or the import time
     * (see [PhotoCaptureTime]); `added_at` is always the time of this call. Throws [DatabaseFailedException]
     * without writing to the database once the status is FAILED.
     *
     * Two phases (docs/plans/step-3a-gallery-import.md, section 4.1):
     * 1. Prepare, without the storage lock: copy, check and read every page into staging/<uuid>/, so a slow or
     *    stalled source never blocks deletes or other saves. A failure or cancellation here, or while waiting for
     *    the lock, deletes staging/<uuid>/ and commits nothing.
     * 2. Commit, under the storage lock and not cancellable: the FAILED check, the move into receipts/, the
     *    re-check and the insert.
     *
     * @return the new receipt's uuid.
     */
    suspend fun createReceipt(sources: List<Uri>, source: String): String = withContext(ioDispatcher) {
        require(sources.isNotEmpty()) { "A receipt needs at least one page" }
        require(source in ReceiptSource.ALL) { "Unknown source: $source" }
        // 1. Database already FAILED: touch nothing. The scanner's output stays in cacheDir.
        if (isDatabaseFailed()) throw DatabaseFailedException()

        // 2. One clock reading: the time the receipt is added to the app, which for a scan is also its capture time.
        // The phone's time zone now is also the zone for photo times without an offset.
        val now = clock.instant()
        val zone = clock.zone
        // 3. A new identity, so concurrent saves never share a staging directory.
        val uuid = files.newReceiptUuid()
        try {
            val prepared = prepare(uuid, sources, source, now, zone)
            beforeStorageLockForTest(files.stagingDir(uuid))
            storageMutex.withLock {
                // Once files start moving, finish the save even if the caller is cancelled.
                withContext(NonCancellable) { commitLocked(prepared) }
            }
        } catch (e: Throwable) {
            // Nothing in staging is ever committed data, so it is always safe to delete; after a successful move
            // into receipts/ it is already gone. Also reached when cancelled while waiting for the lock.
            try {
                if (!files.deleteStagingDir(uuid)) Log.w(TAG, "Could not fully delete staging for $uuid")
            } catch (cleanup: Exception) {
                e.addSuppressed(cleanup)
            }
            throw e
        }
    }

    /** A receipt whose pages are complete in staging/<uuid>/, ready to be committed. */
    private class PreparedReceipt(
        val uuid: String,
        val source: String,
        val sources: List<Uri>,
        val pageFileNames: List<String>,
        val capturedAt: CaptureTime,
        val addedAt: Instant,
    )

    /**
     * Phase 1, without the storage lock: copies every page into staging/<uuid>/, detects its format from the
     * staged bytes, renames it to its final name, checks its header and, for imports, reads its photo time.
     */
    private suspend fun prepare(
        uuid: String,
        sources: List<Uri>,
        source: String,
        now: Instant,
        zone: ZoneId,
    ): PreparedReceipt {
        val stagingDir = files.stagingDir(uuid)
        if (!stagingDir.mkdirs()) throw IOException("Could not create $stagingDir")
        val pageFileNames = mutableListOf<String>()
        val photoTimes = mutableListOf<CaptureTime?>()
        sources.forEachIndexed { index, uri ->
            currentCoroutineContext().ensureActive()
            val page = index + 1
            val pageUuid = files.newPageUuid()
            val part = files.stagingPartFile(uuid, pageUuid)
            copyAndSync(uri, part)
            if (part.length() <= 0L) throw IOException("Page $page is empty")

            // The format comes from the staged file's own bytes, never from the source's MIME type.
            val format = ImageFormats.detect(readHeader(part))
                ?: throw UnsupportedImageException("Page $page is not JPEG, PNG, WebP or HEIC")
            if (source == ReceiptSource.SCAN && format != ImageFormat.JPEG) {
                throw UnsupportedImageException("Scanned page $page is $format, not JPEG")
            }
            val fileName = files.renameStagedPart(uuid, pageUuid, format.extension)
            val staged = files.stagingPageFile(uuid, fileName)

            // A supported signature whose header this phone cannot read is unreadable, not an unsupported format.
            if (!hasReadableImageHeader(staged)) throw IOException("Page $page has no readable image header")

            if (source == ReceiptSource.IMPORT) photoTimes += readPhotoTime(staged, page, now, zone)
            pageFileNames += fileName
        }
        FileTrees.syncDirectory(stagingDir)

        val capturedAt = if (source == ReceiptSource.IMPORT) {
            PhotoCaptureTime.forReceipt(photoTimes, now, zone)
        } else {
            CaptureTime(now, zone.rules.getOffset(now).totalSeconds / 60)
        }
        return PreparedReceipt(uuid, source, sources, pageFileNames, capturedAt, addedAt = now)
    }

    /** Phase 2, under the storage lock and not cancellable: move into receipts/, re-check, insert. */
    private suspend fun commitLocked(prepared: PreparedReceipt): String {
        val uuid = prepared.uuid
        // 6. FAILED meanwhile: nothing is committed (the caller deletes staging).
        if (isDatabaseFailed()) throw DatabaseFailedException()

        // 7. Move staging/<uuid> into receipts/ atomically (the caller deletes staging if this fails).
        files.commitStaging(uuid)

        // 8. Re-check the committed files, then insert all rows in one transaction.
        try {
            afterCommitForTest(files.receiptDir(uuid))
            prepared.pageFileNames.forEach { name ->
                val file = files.pageFile(uuid, name)
                if (!file.isFile || file.length() <= 0L) throw IOException("Committed page file missing: $name")
            }
            // The status may have become FAILED while the files were copied: then no row may be written.
            if (isDatabaseFailed()) throw DatabaseFailedException()
            dao.insertReceiptWithPages(
                ReceiptEntity(
                    uuid = uuid,
                    capturedAt = prepared.capturedAt.instant.toEpochMilli(),
                    capturedUtcOffsetMin = prepared.capturedAt.utcOffsetMinutes,
                    addedAt = prepared.addedAt.toEpochMilli(),
                    source = prepared.source,
                    updatedAt = prepared.addedAt.toEpochMilli(),
                    deletedAt = null,
                ),
                prepared.pageFileNames,
            )
        } catch (e: Throwable) {
            // 9. Leak rather than lose.
            if (isDatabaseFailed()) {
                // No query may reach a FAILED database, so nothing proves there is no row: keep the files.
                Log.w(TAG, "Database FAILED during the save of receipt $uuid; keeping its files")
            } else {
                removeUnreferencedReceiptDir(uuid)
            }
            throw e
        }

        // Only after the commit, and only for scans: best-effort delete of the scanner's temporary files.
        if (prepared.source == ReceiptSource.SCAN) {
            prepared.sources.forEach { uri ->
                try {
                    files.deleteScannerTempFile(uri)
                } catch (e: Exception) {
                    Log.w(TAG, "Could not delete scanner temp file $uri", e)
                }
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

    /** Copies [uri] as it is (streamed, nothing decoded or peeked) into [target], then syncs it to storage. */
    private fun copyAndSync(uri: Uri, target: File) {
        try {
            val input = contentResolver.openInputStream(uri) ?: throw IOException("Could not open $uri")
            input.use { stream ->
                FileOutputStream(target).use { out ->
                    stream.copyTo(out)
                    out.flush()
                    out.fd.sync()
                }
            }
        } catch (e: SecurityException) {
            // A picked photo's read grant ends with MainActivity's task (docs/plans/step-3a-gallery-import.md, R6);
            // it can end while the photo is opened or while it is being read.
            Log.w(TAG, "Read permission for the picked photo is gone: $uri", e)
            throw e
        }
    }

    /**
     * The photo time of one imported page, read from its staged copy (so the source is opened only once), or null.
     * Never fails the import: corrupt or hostile metadata can make the parser throw anything (for example an
     * OutOfMemoryError for a huge declared chunk length), and that only means "no photo time" (hard constraint 3).
     * The file is opened read-only and saveAttributes() is never called, so it cannot change.
     */
    private fun readPhotoTime(file: File, page: Int, importTime: Instant, zone: ZoneId): CaptureTime? =
        try {
            FileInputStream(file).use { input ->
                val exif = ExifInterface(input)
                PhotoCaptureTime.parse(
                    dateTimeOriginal = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
                    offsetTimeOriginal = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
                    zone = zone,
                    importTime = importTime,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "Could not read the photo time of page $page; using the import time", e)
            null
        }

    companion object {
        private const val TAG = "ReceiptRepository"

        /**
         * The default header check: BitmapFactory reads the image's dimensions from its header (no pixel data is
         * decoded, so it is cheap even for large photos). It proves that this phone recognizes the format and can
         * read the header, not that the whole image decodes.
         */
        fun hasImageBounds(file: File): Boolean {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, options)
            return options.outWidth > 0 && options.outHeight > 0
        }

        /** Up to [ImageFormats.HEADER_BYTES] bytes from the start of [file] (fewer if the file is shorter). */
        private fun readHeader(file: File): ByteArray =
            RandomAccessFile(file, "r").use { raf ->
                val buffer = ByteArray(ImageFormats.HEADER_BYTES)
                var filled = 0
                while (filled < buffer.size) {
                    val read = raf.read(buffer, filled, buffer.size - filled)
                    if (read < 0) break
                    filled += read
                }
                buffer.copyOf(filled)
            }

        /** A note as stored: trimmed, and NULL when blank. */
        fun normalizeNote(text: String): String? = text.trim().ifEmpty { null }
    }
}

/** A write was refused because the database status is [DatabaseStatus.FAILED]; nothing was written to it. */
class DatabaseFailedException : IllegalStateException("The database is unusable (FAILED); nothing was written")

/**
 * A page is not one of the supported formats (JPEG, PNG, WebP, HEIC; a scanned page must be JPEG), detected from
 * its own bytes. Nothing of the receipt was saved.
 */
class UnsupportedImageException(message: String) : IOException(message)
