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
 * Once [isDatabaseFailed] reports [DatabaseStatus.FAILED] (open failure, corruption or a failed list query), no
 * save reaches the database: not even the cleanup query, and files already moved into receipts/ are kept (plan
 * decision D9).
 */
class ReceiptRepository(
    private val dao: ReceiptDao,
    private val files: ReceiptFiles,
    private val contentResolver: ContentResolver,
    private val clock: Clock,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** True once the database status is [DatabaseStatus.FAILED]: nothing may be saved for the rest of the session. */
    val isDatabaseFailed: () -> Boolean = { false },
    /** Test seam: runs after the move into receipts/ and before the pre-insert re-check. */
    private val afterCommitForTest: (receiptDir: File) -> Unit = {},
) {
    /** Serializes saves, so two saves never interleave their file and database steps. */
    private val saveMutex = Mutex()

    fun observeReceiptList(): Flow<List<ReceiptListItem>> = dao.observeReceiptList()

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
        saveMutex.withLock {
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
            stagingDir.deleteRecursively()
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
            files.receiptDir(uuid).deleteRecursively()
        } else {
            Log.w(TAG, "Receipt $uuid has a row after a failed save; keeping its files")
        }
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

    private companion object {
        const val TAG = "ReceiptRepository"
    }
}

/** A save was refused because the database status is [DatabaseStatus.FAILED]; nothing was written to it. */
class DatabaseFailedException : IllegalStateException("The database is unusable (FAILED); nothing was saved")
