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
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest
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
 * Trash rule (docs/plans/step-3c-trash.md, section 4): a receipt in the trash is an ordinary receipt with `deleted_at`
 * set. Moving into or out of the trash changes that one column, never a file. Only a permanent delete removes files,
 * and only of a receipt that is still in the trash exactly as the caller saw it.
 *
 * Delete rule: the row goes first, then the directory, guarded by a delete marker that lets an interrupted delete
 * be finished at the next start (docs/plans/step-3-detail-notes-delete.md, section 5).
 *
 * Once [isDatabaseFailed] reports [DatabaseStatus.FAILED] or [DatabaseStatus.BACKUP_FAILED] (open failure, failed
 * safety copy, corruption or a failed query), nothing reaches the database: not even a cleanup query, and files are
 * kept ("leak rather than lose"; plan decision D9).
 */
class ReceiptRepository(
    private val dao: ReceiptDao,
    private val files: ReceiptFiles,
    private val contentResolver: ContentResolver,
    private val clock: Clock,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /**
     * True once the database status is [DatabaseStatus.FAILED] or [DatabaseStatus.BACKUP_FAILED]: nothing may be
     * written for the rest of the session.
     */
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
    /** Test seam: runs between the purge's candidate query and its first delete. */
    private val afterPurgeCandidatesForTest: (List<TrashedRef>) -> Unit = {},
    /** Deletes filesDir/receipts/<uuid>; replaceable only so tests can make the directory delete fail. */
    private val deleteReceiptDir: (uuid: String) -> Boolean = files::deleteReceiptDir,
    /** Test seam: runs in a restore's page repair, under the storage lock, right before the rename. */
    private val beforeReplacePageForTest: (uuid: String, fileName: String) -> Unit = { _, _ -> },
) {
    /**
     * Serializes the operations that touch both files and rows (saves, permanent deletes, finishing interrupted
     * deletes, committing a restored receipt or repairing its pages), so they never interleave their file steps. Note
     * writes, moves to the trash and restores from the trash touch one column and no files, and do not take it.
     */
    private val storageMutex = Mutex()

    /**
     * Pauses permanent deletes while a backup export reads and writes the files of its snapshot
     * (docs/plans/step-4-zip-export-restore.md, section 4.2): only a permanent delete can remove files of a receipt that
     * still has a row, so pausing permanent deletes and nothing else keeps every file of the snapshot in place. Lock
     * order: this gate, then [storageMutex]; nothing takes them the other way round. Saves, note writes, moves to the
     * trash and restores from the trash never take it, so they never wait for an export. A restore never takes it
     * either (export and restore never run at the same time).
     */
    private val permanentDeleteGate = Mutex()

    fun observeReceiptList(): Flow<List<ReceiptListItem>> = dao.observeReceiptList()

    /** The trash, most recently moved to the trash first. */
    fun observeTrash(): Flow<List<TrashListItem>> = dao.observeTrash()

    /**
     * One receipt with its pages (in no particular order), or null once the row does not exist. The row says whether
     * it is in the trash (`deleted_at`).
     */
    fun observeReceipt(id: Long): Flow<ReceiptWithPages?> = dao.observeReceiptWithPages(id)

    /**
     * Every receipt (trash included) with all its pages, in row-id order, read in one transaction (the export's snapshot
     * and the restore's comparison). Throws [DatabaseFailedException] without a query once the database is failed.
     */
    suspend fun allReceiptsWithPages(): List<ReceiptWithPages> = withContext(ioDispatcher) {
        if (isDatabaseFailed()) throw DatabaseFailedException()
        dao.allReceiptsWithPages()
    }

    /**
     * Runs [block] while permanent deletes are paused (a backup export, from before its snapshot until its last image is
     * written). A permanent delete, including the 30-day purge, waits per receipt until [block] returns; nothing else
     * waits. [block] must not delete permanently itself (the gate is not reentrant).
     */
    suspend fun <T> withPermanentDeletesPaused(block: suspend () -> T): T = permanentDeleteGate.withLock { block() }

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
            val format = ImageFormats.detect(ImageFormats.readHeader(part))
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

        // 7.-9. Move into receipts/, re-check, insert; leak rather than lose.
        moveRecheckAndInsert(
            entity = ReceiptEntity(
                uuid = uuid,
                capturedAt = prepared.capturedAt.instant.toEpochMilli(),
                capturedUtcOffsetMin = prepared.capturedAt.utcOffsetMinutes,
                addedAt = prepared.addedAt.toEpochMilli(),
                source = prepared.source,
                updatedAt = prepared.addedAt.toEpochMilli(),
                deletedAt = null,
            ),
            pageFileNames = prepared.pageFileNames,
            isComplete = { file, _ -> file.isFile && file.length() > 0L },
        )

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
     * The steps a save and a restore share, under the storage lock and not cancellable (docs/plans/step-2-scan-save.md,
     * section 3; docs/plans/step-4-zip-export-restore.md, section 5.5):
     * 1. Move staging/<uuid> into receipts/ atomically (the caller deletes staging if this fails).
     * 2. Re-check every committed page file with [isComplete], then the status (it may have become FAILED meanwhile:
     *    then no row may be written), then insert all rows in one transaction.
     * 3. Leak rather than lose: after a failure in 2, with the database FAILED the files are kept (no query may run);
     *    otherwise the directory is removed only after a query shows no row with that uuid.
     */
    private suspend fun moveRecheckAndInsert(
        entity: ReceiptEntity,
        pageFileNames: List<String>,
        isComplete: (file: File, fileName: String) -> Boolean,
    ) {
        val uuid = entity.uuid
        files.commitStaging(uuid)
        try {
            afterCommitForTest(files.receiptDir(uuid))
            pageFileNames.forEach { name ->
                if (!isComplete(files.pageFile(uuid, name), name)) throw IOException("Committed page file missing: $name")
            }
            if (isDatabaseFailed()) throw DatabaseFailedException()
            dao.insertReceiptWithPages(entity, pageFileNames)
        } catch (e: Throwable) {
            if (isDatabaseFailed()) {
                // No query may reach a FAILED database, so nothing proves there is no row: keep the files.
                Log.w(TAG, "Database FAILED during the commit of receipt $uuid; keeping its files")
            } else {
                removeUnreferencedReceiptDir(uuid)
            }
            throw e
        }
    }

    /**
     * A receipt from a backup, prepared by a restore's phase A (docs/plans/step-4-zip-export-restore.md, section 5.5).
     *
     * @param entity the backup's values for every column (id 0; the note already normalized).
     * @param pageFileNames all its pages' file names (`<page id>.<ext>`), in page order.
     * @param pageSizes and [pageSha256] the backup's size and SHA-256 of each page, by file name.
     * @param stagedPages the page files staged in staging/<uuid>/ by phase A: every page when [toAdd], otherwise the
     *   pages to repair (each proved to be the backup's original by its size and SHA-256).
     * @param toAdd whether phase A found no receipt with this uuid on the phone and staged every page to add it.
     */
    class RestoredReceipt(
        val entity: ReceiptEntity,
        val pageFileNames: List<String>,
        val pageSizes: Map<String, Long>,
        val pageSha256: Map<String, String>,
        val stagedPages: Set<String>,
        val toAdd: Boolean,
    )

    /** What [commitRestoredReceipt] did. */
    sealed interface RestoreCommitResult {
        /** Added, to the list or (with a `deleted_at`) to the trash. */
        data class Added(val toTrash: Boolean) : RestoreCommitResult

        /**
         * A receipt with this uuid is on the phone: none of its columns changed. [differs] when any value or its list of
         * pages differs from the backup; [repairedPages] page files were replaced by the backup's verified copy;
         * [failedRepairs] could not be.
         */
        data class AlreadyPresent(val differs: Boolean, val repairedPages: Int, val failedRepairs: Int) : RestoreCommitResult

        /** In the trash in the backup and its 30 days are over now: not restored. */
        data object Expired : RestoreCommitResult

        /** Not restored: a leftover directory that did not match, or the receipt vanished since phase A. */
        data class NotRestored(val reason: String) : RestoreCommitResult
    }

    /**
     * Commits one receipt of a restore, under the storage lock and not cancellable (docs/plans/step-4-zip-export-restore.md,
     * sections 5.5–5.7). The phone wins: a receipt that exists keeps every column and its trash state; only its missing
     * or damaged page files are replaced by the backup's verified copies. Restore never writes or removes delete markers
     * and never takes the permanent-delete gate. The caller deletes what is left in staging/<uuid>/ afterwards.
     *
     * 1. Database FAILED: throws [DatabaseFailedException] (the restore stops; nothing is written).
     * 2. A row with this uuid exists: compare it with the backup, apply the staged page repairs (each re-checked under
     *    the lock: the page row still exists and the phone's file is still missing or different). Nothing else changes.
     * 3. No row, but the receipt was on the phone in phase A ([RestoredReceipt.toAdd] false): it was deleted permanently
     *    meanwhile; nothing is written (restoring again adds it). In the trash with its 30 days over now: not restored.
     * 4. receipts/<uuid>/ exists without a row: the leftover rule. It is deleted only when it is a real directory whose
     *    entries are all regular files, each byte-identical to a page committed now; otherwise nothing is touched.
     * 5. Move, re-check (each page a regular file of exactly its declared size), insert with the backup's values; leak
     *    rather than lose ([moveRecheckAndInsert]).
     *
     * Other failures throw; the receipt is then not restored.
     */
    suspend fun commitRestoredReceipt(restored: RestoredReceipt): RestoreCommitResult = withContext(ioDispatcher) {
        storageMutex.withLock {
            withContext(NonCancellable) { commitRestoredLocked(restored) }
        }
    }

    private suspend fun commitRestoredLocked(restored: RestoredReceipt): RestoreCommitResult {
        val entity = restored.entity
        val uuid = entity.uuid
        // 1.
        if (isDatabaseFailed()) throw DatabaseFailedException()
        // 2.
        val row = dao.findWithPagesByUuid(uuid)
        if (row != null) return repairLocked(row, restored)
        // 3.
        if (!restored.toAdd) return RestoreCommitResult.NotRestored("Receipt $uuid was deleted since the backup was read")
        val deletedAt = entity.deletedAt
        if (deletedAt != null && TrashRetention.isExpired(deletedAt, clock.instant().toEpochMilli())) {
            return RestoreCommitResult.Expired
        }
        // 4.
        val dir = files.receiptDir(uuid)
        if (Files.exists(dir.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            val mismatch = leftoverMismatch(dir, restored)
            if (mismatch != null) {
                Log.w(TAG, "Receipt $uuid has a directory without a row that does not match the backup ($mismatch); not restoring it")
                return RestoreCommitResult.NotRestored(mismatch)
            }
            if (!FileTrees.deleteTree(dir)) throw IOException("Could not delete the leftover directory of $uuid")
            FileTrees.syncDirectory(files.receiptsRoot)
            Log.i(TAG, "Replaced the leftover directory of receipt $uuid by the backup's identical pages")
        }
        // A receipt without pages gets an empty directory, like any other.
        val staging = files.stagingDir(uuid)
        if (!staging.isDirectory && !staging.mkdirs()) throw IOException("Could not create $staging")
        // 5.
        moveRecheckAndInsert(
            entity = entity,
            pageFileNames = restored.pageFileNames,
            isComplete = { file, name ->
                Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) && file.length() == restored.pageSizes[name]
            },
        )
        return RestoreCommitResult.Added(toTrash = deletedAt != null)
    }

    /** Step 2 of [commitRestoredLocked]: compare, then repair the staged pages; no column changes. */
    private fun repairLocked(row: ReceiptWithPages, restored: RestoredReceipt): RestoreCommitResult.AlreadyPresent {
        val uuid = row.receipt.uuid
        val phonePages = row.pages.sortedBy { it.pageIndex }.map { it.fileName }
        val differs = row.receipt.copy(id = 0) != restored.entity.copy(id = 0) || phonePages != restored.pageFileNames
        var repaired = 0
        var failed = 0
        for (name in restored.stagedPages) {
            // Not repaired: a page the phone does not have (the phone wins).
            if (name !in phonePages) continue
            try {
                val target = files.pageFile(uuid, name)
                val intact = Files.isRegularFile(target.toPath(), LinkOption.NOFOLLOW_LINKS) &&
                    sha256Hex(target) == restored.pageSha256[name]
                if (intact) continue
                beforeReplacePageForTest(uuid, name)
                files.replacePageFile(uuid, name)
                repaired++
                Log.i(TAG, "Repaired page $name of receipt $uuid from the backup")
            } catch (e: Exception) {
                Log.w(TAG, "Could not repair page $name of receipt $uuid", e)
                failed++
            }
        }
        return RestoreCommitResult.AlreadyPresent(differs, repaired, failed)
    }

    /**
     * The leftover rule's check (section 5.7): null when [dir] is a real directory whose entries are all regular files,
     * each byte-identical (SHA-256) to one of the pages committed now; otherwise why not.
     */
    private fun leftoverMismatch(dir: File, restored: RestoredReceipt): String? {
        val path = dir.toPath()
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return "not a real directory"
        val committed = restored.pageSha256.filterKeys { it in restored.stagedPages }.values.toSet()
        // DirectoryStream, not Files.list(...).toList(): Stream.toList() does not exist before Android 14.
        val entries = Files.newDirectoryStream(path).use { stream -> stream.toList() }
        for (entry in entries) {
            if (!Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) return "${entry.fileName} is not a regular file"
            if (sha256Hex(entry.toFile()) !in committed) return "${entry.fileName} differs from every page in the backup"
        }
        return null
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
     * Also sets `updated_at` to now: a note save is a change to the receipt's own content. A note cannot change in the
     * trash.
     *
     * Does not take the storage mutex: it writes one row and no files, and Room serializes database writes, so a note
     * write never waits behind a long save. Throws [DatabaseFailedException] without writing once the database is
     * failed.
     *
     * @return the number of updated rows: 1, or 0 when the receipt no longer exists or is in the trash.
     */
    suspend fun updateNote(id: Long, text: String): Int = withContext(ioDispatcher) {
        if (isDatabaseFailed()) throw DatabaseFailedException()
        dao.updateNote(id, normalizeNote(text), clock.instant().toEpochMilli())
    }

    /**
     * Moves receipt [id] to the trash: one conditional update of `deleted_at` (never earlier than the latest time the
     * table already records, so a clock that is behind cannot shorten the 30 days). Its rows and files stay exactly
     * where they are. Without the storage mutex, like a note write. Throws [DatabaseFailedException] without writing
     * once the database is failed.
     *
     * @return true when the receipt moved; false when it was already in the trash or is gone (not an error).
     */
    suspend fun moveToTrash(id: Long): Boolean = withContext(ioDispatcher) {
        if (isDatabaseFailed()) throw DatabaseFailedException()
        dao.moveToTrash(id, clock.instant().toEpochMilli()) == 1
    }

    /** The outcome of [restoreFromTrash]. */
    enum class RestoreResult {
        /** The receipt left the trash. */
        RESTORED,

        /** It was already out of the trash (restored meanwhile); shown like a success. */
        ALREADY_RESTORED,

        /** It no longer exists: it was deleted permanently meanwhile. */
        GONE,
    }

    /**
     * Takes receipt [id] out of the trash: one conditional update that clears `deleted_at`; `updated_at` does not
     * change. Without the storage mutex: its safety against a permanent delete comes from that delete's
     * compare-and-delete. Throws [DatabaseFailedException] without writing once the database is failed; a failing
     * query throws.
     */
    suspend fun restoreFromTrash(id: Long): RestoreResult = withContext(ioDispatcher) {
        if (isDatabaseFailed()) throw DatabaseFailedException()
        if (dao.restoreFromTrash(id) == 1) return@withContext RestoreResult.RESTORED
        val row = dao.findById(id) ?: return@withContext RestoreResult.GONE
        // Restored, then moved to the trash again, between the update and the query: report a failure, so the user
        // sees it is still in the trash and can try again.
        check(row.deletedAt == null) { "Receipt $id changed while it was restored" }
        RestoreResult.ALREADY_RESTORED
    }

    /** The outcome of [deletePermanently]: how many targets were deleted, skipped (changed or gone) or failed. */
    data class PermanentDeleteResult(val deleted: Int, val skipped: Int, val failed: Int)

    private enum class Outcome { DELETED, SKIPPED }

    /**
     * Deletes [targets] permanently: rows, page rows and every image file (hard constraint 6), each target on its own
     * under the storage mutex (so a long batch blocks a save's commit for at most one receipt). Each target first waits
     * while a backup export has permanent deletes paused ([withPermanentDeletesPaused]). A target is deleted
     * only if it is still in the trash with exactly the `deleted_at` the caller saw; a receipt restored meanwhile
     * (or restored and moved to the trash again) is skipped with its files untouched, and so is one already gone.
     *
     * Per target (docs/plans/step-3c-trash.md, section 4.3): status check, lookup and comparison, path validation,
     * marker, status re-check, compare-and-delete of the row, status re-check, directory, marker. Throws
     * [DatabaseFailedException] (stopping the batch) once the database is failed. Any other failure of one target is
     * counted, and the next target is still tried; such a receipt stays in the trash, or its marker lets the next
     * start finish it ([finishPendingDeletes]).
     */
    suspend fun deletePermanently(targets: List<TrashedRef>): PermanentDeleteResult = withContext(ioDispatcher) {
        var deleted = 0
        var skipped = 0
        var failed = 0
        for (target in targets) {
            val outcome = try {
                permanentDeleteGate.withLock { storageMutex.withLock { deletePermanentlyLocked(target) } }
            } catch (e: DatabaseFailedException) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not delete receipt ${target.id} permanently", e)
                null
            }
            when (outcome) {
                Outcome.DELETED -> deleted++
                Outcome.SKIPPED -> skipped++
                null -> failed++
            }
        }
        PermanentDeleteResult(deleted, skipped, failed)
    }

    private suspend fun deletePermanentlyLocked(target: TrashedRef): Outcome {
        // 1. Database failed: touch nothing.
        if (isDatabaseFailed()) throw DatabaseFailedException()
        // 2. Gone (already deleted), or no longer in the trash exactly as the caller saw it: skip. A failing query
        // throws; nothing is touched.
        val receipt = dao.findById(target.id) ?: return Outcome.SKIPPED
        if (receipt.deletedAt != target.deletedAt) return Outcome.SKIPPED
        val uuid = receipt.uuid
        // 3. Validate the directory path before deleting anything; an invalid uuid or path throws here.
        files.receiptDir(uuid)

        // From the marker on, finish even if the caller is cancelled.
        return withContext(NonCancellable) {
            // 4. The marker: this delete was decided.
            files.writeDeleteMarker(uuid)

            // 5. Failed now: nothing is deleted. The marker stays; the next start that reaches READY sees the row
            // and removes it.
            beforeRowDeleteForTest()
            if (isDatabaseFailed()) throw DatabaseFailedException()

            // 6. The row, only if it is still in the trash with the same deleted_at (page rows go with it). If this
            // throws, the outcome is unknown: the marker stays and finishPendingDeletes decides by querying.
            if (dao.deleteIfTrashedAt(target.id, target.deletedAt) != 1) {
                // Only a successful query proves the row is gone. Otherwise the receipt changed after step 2
                // (restored, or restored and moved to the trash again): its files stay untouched.
                if (dao.countByUuid(uuid) != 0) {
                    Log.i(TAG, "Receipt ${target.id} changed before its permanent delete; skipping it")
                    if (!files.removeDeleteMarker(uuid)) {
                        Log.w(TAG, "The delete marker of receipt $uuid stays until the next start")
                    }
                    return@withContext Outcome.SKIPPED
                }
            }
            afterRowDeleteForTest()

            // 7. Failed now: the row is gone, but the files and the marker are kept; the next start that reaches
            // READY deletes both.
            if (isDatabaseFailed()) {
                Log.w(TAG, "Database failed after deleting the row of receipt $uuid; its files are deleted later")
                return@withContext Outcome.DELETED
            }

            // 8.-9. The directory (missing counts as gone), then the marker.
            finishFilesOfDeletedReceipt(uuid)
            Outcome.DELETED
        }
    }

    /**
     * The 30-day rule (owner decision; docs/plans/step-3c-trash.md, section 5): deletes permanently every receipt that
     * has been in the trash for at least [TrashRetention.PERIOD], read once from the clock. Each candidate goes
     * through [deletePermanently], so one restored after the candidates were read is never deleted. Called once per
     * start, after READY and after [finishPendingDeletes], and never in a start that needed a safety copy. A receipt
     * outside the trash is never a candidate. A failing query or a failed database stops it; the next start tries
     * again.
     */
    suspend fun purgeExpiredTrash(): PermanentDeleteResult = withContext(ioDispatcher) {
        if (isDatabaseFailed()) throw DatabaseFailedException()
        val cutoff = TrashRetention.cutoff(clock.instant().toEpochMilli())
        val candidates = dao.findTrashedUpTo(cutoff)
        afterPurgeCandidatesForTest(candidates)
        val result = if (candidates.isEmpty()) PermanentDeleteResult(0, 0, 0) else deletePermanently(candidates)
        Log.i(
            TAG,
            "Trash purge: ${result.deleted} deleted, ${result.skipped} skipped, ${result.failed} failed",
        )
        result
    }

    /**
     * Finishes deletes that were interrupted (crash, failure or FAILED status), one delete marker at a time. Called
     * once the database status is READY, never while it is OPENING or failed, and never in a start that needed a
     * safety copy. Not a sweep: it only touches receipts
     * the user confirmed for deletion, and deletes files only right after a successful query proved the row is
     * gone. A receipt directory without a marker is never touched.
     *
     * - Row exists (the delete never reached the row, or the receipt was restored before it did): only the marker is
     *   removed; the receipt stays intact where it is (in the list or in the trash).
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

        /** A note as stored: trimmed, and NULL when blank. */
        fun normalizeNote(text: String): String? = text.trim().ifEmpty { null }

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
            val hex = "0123456789abcdef"
            return buildString(64) {
                for (b in digest.digest()) {
                    append(hex[(b.toInt() ushr 4) and 0x0F])
                    append(hex[b.toInt() and 0x0F])
                }
            }
        }
    }
}

/**
 * A write was refused because the database status is [DatabaseStatus.FAILED] or [DatabaseStatus.BACKUP_FAILED];
 * nothing was written to it.
 */
class DatabaseFailedException : IllegalStateException("The database is unusable (FAILED); nothing was written")

/**
 * A page is not one of the supported formats (JPEG, PNG, WebP, HEIC; a scanned page must be JPEG), detected from
 * its own bytes. Nothing of the receipt was saved.
 */
class UnsupportedImageException(message: String) : IOException(message)
