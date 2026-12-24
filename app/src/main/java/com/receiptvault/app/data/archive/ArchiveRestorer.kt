package com.receiptvault.app.data.archive

import android.net.Uri
import android.util.Log
import com.receiptvault.app.data.DatabaseFailedException
import com.receiptvault.app.data.FileTrees
import com.receiptvault.app.data.ImageFormats
import com.receiptvault.app.data.PageRecognition
import com.receiptvault.app.data.ReceiptEntity
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptRepository.RestoreCommitResult
import com.receiptvault.app.data.TrashRetention
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * What the import's preview shows before anything changes. Counted like the import's result: [toAdd] are the receipts
 * the import will add (also those that go into the trash), [present] those already on this phone; receipts of the file
 * whose 30 days in the trash are over are in neither.
 */
data class RestorePreview(
    val exportedAt: TimeCodec.ParsedTime,
    val toAdd: Int,
    val present: Int,
)

/** What an import does right now. */
enum class RestorePhase { CHECKING, ADDING }

/** Phase A: image bytes read of the file's total; phase B: receipts done of those in the file. */
data class RestoreProgress(val phase: RestorePhase, val done: Long, val total: Long)

/**
 * What an import did: the receipts it added, those of the file it found already on this phone (left exactly as they
 * are), and those it could not add. Receipts of the file whose 30 days in the trash are over are neither added nor
 * counted. A Cancel stops after the current receipt, so the counts are those of the receipts handled until then;
 * importing the same file again adds the rest.
 */
data class RestoreSummary(
    val added: Int = 0,
    /** Of [added], those that went into the trash (they were in the file's trash). */
    val addedToTrash: Int = 0,
    /** Receipts of the file that are already on this phone: none of their values or files changed. */
    val present: Int = 0,
    /** Could not be added: damaged or missing in the file, a leftover that did not match, or not saved. */
    val failed: Int = 0,
    /** Stopped by Cancel before every receipt was handled: the result is "Import cancelled" with [added] only. */
    val cancelled: Boolean = false,
)

/**
 * Imports a backup archive into the phone: every receipt of the file that is not on the phone (by uuid) is added with
 * all its values, pages and trash state; every receipt already on the phone stays exactly as it is (none of its values
 * or files is written or deleted). Import never deletes a receipt.
 *
 * Before anything else an import waits until text recognition reads no page ([awaitRecognitionIdle]); when that takes
 * too long the file is refused with [RestoreRefusal.RECOGNITION_STUCK] and nothing is written.
 *
 * Phase A reads README, manifest and receipts.json (every index check), asks the database which receipts are on the
 * phone, and checks the free space for the additions; a file that fails any of these throws [ArchiveRefusedException]
 * before anything is written. It then reads every image, checks it, and stages the receipts it will add in
 * filesDir/staging/ (synced); nothing else is written. Phase B commits them receipt by receipt under the storage lock
 * ([ReceiptRepository.commitRestoredReceipt]). Before the import, [check] runs the same index and space checks for the
 * preview and writes nothing.
 *
 * No path ever comes from the archive; staged files are named by validated uuids and page ids only.
 */
class ArchiveRestorer(
    private val repository: ReceiptRepository,
    private val files: ReceiptFiles,
    private val documents: ArchiveDocuments,
    private val clock: Clock,
    /** Usable space of filesDir; replaceable only by tests. */
    private val usableSpace: () -> Long = { files.receiptsRoot.parentFile!!.usableSpace },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val readerLimits: ArchiveReader.Limits = ArchiveReader.Limits(),
    /** Test seam: runs between phase A and phase B. */
    private val beforePhaseBForTest: suspend () -> Unit = {},
    /** Test seam: runs in phase B before (true) and after (false) each receipt's commit. */
    private val aroundCommitForTest: suspend (uuid: String, before: Boolean) -> Unit = { _, _ -> },
    /**
     * Returns once text recognition reads no page and starts none until the import ends
     * ([PageRecognition.awaitNoPageInFlight]).
     */
    private val awaitRecognitionIdle: suspend () -> Unit = {},
    /** How long the import waits for [awaitRecognitionIdle] before the file is refused; lowered only by tests. */
    private val recognitionWaitMs: Long = PageRecognition.ARCHIVE_JOB_WAIT_MS,
) {
    private enum class Action { ADD, PRESENT, EXPIRED }

    /** One receipt of the file during an import. */
    private class Item(val archive: ArchiveReceipt, val action: Action) {
        val uuid: String get() = archive.uuid

        /** An addition whose pages did not all pass: not added. */
        var damaged = false

        /** Pages seen in the archive (first occurrence). */
        val seenPages = HashSet<Int>()

        var stagingCreated = false
    }

    // ---- Preview ----

    /**
     * The preview: reads only README, manifest and receipts.json (every index check), asks the database which receipts
     * are on the phone and checks the free space for the additions, exactly as phase A starts; throws
     * [ArchiveRefusedException] for a file the import would refuse. Writes nothing.
     */
    suspend fun check(uri: Uri, cancel: CancelSignal): RestorePreview = withContext(ioDispatcher) {
        if (repository.isDatabaseFailed()) throw DatabaseFailedException()
        val session = ArchiveReader(readerLimits).open(openArchive(uri, cancel))
        session.use {
            val items = plan(session.index.receipts)
            requireSpace(bytesToAdd(items))
            RestorePreview(
                exportedAt = session.index.manifest.exportedAt,
                toAdd = items.count { it.action == Action.ADD },
                present = items.count { it.action == Action.PRESENT },
            )
        }
    }

    // ---- Import ----

    /**
     * Imports [uri]. A Cancel in phase A adds nothing and throws [JobCancelledException]; in phase B it stops after the
     * current receipt, and the summary counts what was done.
     */
    suspend fun restore(uri: Uri, cancel: CancelSignal, onProgress: (RestoreProgress) -> Unit): RestoreSummary =
        withContext(ioDispatcher) {
            if (repository.isDatabaseFailed()) throw DatabaseFailedException()
            if (!cancel.waitAtMost(recognitionWaitMs, awaitRecognitionIdle)) {
                throw ArchiveRefusedException(RestoreRefusal.RECOGNITION_STUCK, "Text recognition did not finish its page")
            }
            val throttle = ProgressThrottle()
            val report: (RestoreProgress, Boolean) -> Unit = { p, force -> if (throttle.shouldReport(force)) onProgress(p) }
            val run = Run()
            try {
                phaseA(uri, run, cancel, report)
            } catch (e: Throwable) {
                withContext(NonCancellable) { deleteStaging(run.items) }
                throw e
            }
            try {
                beforePhaseBForTest()
                phaseB(run.items, cancel, report)
            } finally {
                withContext(NonCancellable) { deleteStaging(run.items) }
            }
        }

    /** The receipts of one import, known to the cleanup from the moment they are planned. */
    private class Run {
        var items: List<Item> = emptyList()
    }

    /** Phase A: reads and checks everything, stages the additions. Writes only into staging/. */
    private suspend fun phaseA(
        uri: Uri,
        run: Run,
        cancel: CancelSignal,
        report: (RestoreProgress, Boolean) -> Unit,
    ) {
        val session = ArchiveReader(readerLimits).open(openArchive(uri, cancel))
        session.use {
            val index = session.index
            val items = plan(index.receipts)
            run.items = items
            requireSpace(bytesToAdd(items))
            val total = index.manifest.imageBytes
            report(RestoreProgress(RestorePhase.CHECKING, 0, total), true)
            readImages(session, items, cancel) { report(RestoreProgress(RestorePhase.CHECKING, session.imageBytesRead, total), false) }
            // An addition that misses a page in the archive is damaged.
            for (item in items) {
                if (item.action != Action.ADD) continue
                val missing = item.archive.pages.indices.filter { it !in item.seenPages }
                if (missing.isNotEmpty()) markDamaged(item, "pages ${missing.map { it + 1 }} are missing in the backup")
            }
        }
        // Staged pages are durable before anything is committed.
        for (item in run.items) {
            if (item.stagingCreated && !item.damaged) FileTrees.syncDirectory(files.stagingDir(item.uuid))
        }
    }

    private fun readImages(session: ArchiveReader.Session, items: List<Item>, cancel: CancelSignal, onBytes: () -> Unit) {
        while (true) {
            cancel.check()
            val entry = try {
                session.nextImage()
            } catch (e: ArchiveStreamBrokenException) {
                // What is complete stays usable; the rest counts as damaged or missing.
                Log.w(TAG, "The backup cannot be read further", e)
                return
            } ?: return
            val item = items[entry.ref.receiptIndex]
            val position = entry.ref.pageIndex
            val adding = item.action == Action.ADD
            try {
                when {
                    entry.duplicate -> {
                        entry.read(null)
                        if (adding) markDamaged(item, "page ${position + 1} appears twice")
                    }
                    adding && !item.damaged -> {
                        item.seenPages += position
                        if (!stage(item, entry.page, entry)) markDamaged(item, "page ${position + 1} is damaged in the backup")
                    }
                    else -> {
                        // Already on the phone, expired or already damaged: read through, bounded, and never written.
                        item.seenPages += position
                        entry.read(null)
                    }
                }
            } catch (e: IOException) {
                if (e is ArchiveStreamBrokenException) {
                    if (adding) markDamaged(item, "the backup ends inside page ${position + 1}")
                    Log.w(TAG, "The backup cannot be read further", e)
                    return
                }
                // Staging failed (for example a full storage): this receipt is not added.
                Log.w(TAG, "Could not stage page ${position + 1} of ${item.uuid}", e)
                if (adding) markDamaged(item, "page ${position + 1} could not be saved")
            }
            onBytes()
        }
    }

    /**
     * Writes one page from [entry] into staging/<uuid>/<id>.part (synced), checks its size and SHA-256 (by the reader)
     * and that its format is the one its extension names, then renames it to `<id>.<ext>`. Returns false (and deletes
     * the part) when the backup's copy fails any check.
     */
    private fun stage(item: Item, page: ArchivePage, entry: ArchiveReader.Session.ImageEntry): Boolean {
        if (!item.stagingCreated) {
            // A stale staging/<uuid>/ (only from an earlier import in this process whose cleanup failed) never holds
            // committed data.
            if (!files.deleteStagingDir(item.uuid)) throw IOException("Could not clear staging for ${item.uuid}")
            val dir = files.stagingDir(item.uuid)
            if (!dir.mkdirs()) throw IOException("Could not create $dir")
            item.stagingCreated = true
        }
        val part = files.stagingPartFile(item.uuid, page.id)
        val result = try {
            FileOutputStream(part).use { out ->
                val result = entry.read(out)
                if (result == PageReadResult.OK) {
                    out.flush()
                    out.fd.sync()
                }
                result
            }
        } catch (e: Throwable) {
            // A broken stream, Cancel or a write error inside the entry: nothing of it stays.
            part.delete()
            throw e
        }
        if (result != PageReadResult.OK) {
            Log.w(TAG, "Page ${page.fileName} of ${item.uuid} in the backup: $result")
            part.delete()
            if (result == PageReadResult.SINK_FAILED) throw IOException("Could not write the staged page")
            return false
        }
        // The bytes are the original (size and SHA-256); the format must match its extension (a .jpg must be JPEG).
        // The phone-dependent header check is not applied: the original is added even if this phone cannot read it.
        if (ImageFormats.detect(ImageFormats.readHeader(part)) != ArchiveFormat.formatOfExtension(page.extension)) {
            Log.w(TAG, "Page ${page.fileName} of ${item.uuid} is not the format its extension names")
            part.delete()
            return false
        }
        files.renameStagedPart(item.uuid, page.id, page.extension)
        return true
    }

    private fun markDamaged(item: Item, why: String) {
        if (item.damaged) return
        item.damaged = true
        Log.w(TAG, "Receipt ${item.uuid} will not be added: $why")
        if (item.stagingCreated && !files.deleteStagingDir(item.uuid)) {
            Log.w(TAG, "Could not delete the staging of ${item.uuid}; it is wiped at the next start")
        }
    }

    /**
     * Phase B: one receipt at a time, in archive order; each addition is committed under the storage lock. A Cancel or a
     * failed database stops it before the next receipt.
     */
    private suspend fun phaseB(
        items: List<Item>,
        cancel: CancelSignal,
        report: (RestoreProgress, Boolean) -> Unit,
    ): RestoreSummary {
        var added = 0
        var addedToTrash = 0
        var present = 0
        var failed = 0
        var cancelled = false
        val total = items.size.toLong()
        report(RestoreProgress(RestorePhase.ADDING, 0, total), true)
        for ((index, item) in items.withIndex()) {
            if (cancel.isCancelled) {
                Log.i(TAG, "Import cancelled after $index of ${items.size} receipts")
                cancelled = true
                break
            }
            if (repository.isDatabaseFailed()) {
                Log.w(TAG, "Database FAILED; the import stops")
                break
            }
            when {
                item.action == Action.EXPIRED -> Unit
                item.action == Action.PRESENT -> present++
                item.damaged -> failed++
                else -> {
                    aroundCommitForTest(item.uuid, true)
                    val result = try {
                        repository.commitRestoredReceipt(restoredOf(item))
                    } catch (e: DatabaseFailedException) {
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not add receipt ${item.uuid}", e)
                        null
                    } finally {
                        clearStaging(item)
                    }
                    aroundCommitForTest(item.uuid, false)
                    when (result) {
                        RestoreCommitResult.Added -> {
                            added++
                            if (item.archive.deletedAtMillis != null) addedToTrash++
                        }
                        RestoreCommitResult.AlreadyPresent -> present++
                        RestoreCommitResult.Expired -> Unit
                        is RestoreCommitResult.NotRestored, null -> failed++
                    }
                    if (repository.isDatabaseFailed()) break
                }
            }
            report(RestoreProgress(RestorePhase.ADDING, index + 1L, total), false)
        }
        val summary = RestoreSummary(added, addedToTrash, present, failed, cancelled)
        Log.i(TAG, "Import: $summary")
        return summary
    }

    private fun restoredOf(item: Item): ReceiptRepository.RestoredReceipt {
        val archive = item.archive
        return ReceiptRepository.RestoredReceipt(
            entity = entityOf(archive),
            pageFileNames = archive.pages.map { it.fileName },
            pageSizes = archive.pages.associate { it.fileName to it.bytes },
            pageSha256 = archive.pages.associate { it.fileName to it.sha256 },
        )
    }

    // ---- Shared ----

    /** Decides per receipt: on the phone (left as it is), expired (not added), or to add. */
    private suspend fun plan(receipts: List<ArchiveReceipt>): List<Item> {
        val phone = repository.allReceiptsWithPages().mapTo(HashSet()) { it.receipt.uuid }
        val now = clock.instant().toEpochMilli()
        return receipts.map { archive ->
            val action = when {
                archive.uuid in phone -> Action.PRESENT
                archive.deletedAtMillis != null && TrashRetention.isExpired(archive.deletedAtMillis, now) -> Action.EXPIRED
                else -> Action.ADD
            }
            Item(archive, action)
        }
    }

    private fun bytesToAdd(items: List<Item>): Long =
        items.filter { it.action == Action.ADD }.sumOf { item -> item.archive.pages.sumOf { it.bytes } }

    /** Throws [RestoreRefusal.NO_SPACE] unless filesDir has [needed] bytes plus the headroom free. */
    private fun requireSpace(needed: Long) {
        val free = usableSpace()
        val required = needed + ArchiveFormat.FREE_SPACE_HEADROOM_BYTES
        if (free < required) {
            throw ArchiveRefusedException(
                RestoreRefusal.NO_SPACE,
                "Needs $required bytes, $free free",
                bytesToFree = required - free,
            )
        }
    }

    private fun entityOf(archive: ArchiveReceipt) = ReceiptEntity(
        uuid = archive.uuid,
        capturedAt = archive.capturedAtMillis,
        capturedUtcOffsetMin = archive.capturedOffsetMinutes,
        addedAt = archive.addedAtMillis,
        source = archive.source,
        note = archive.note?.let(ReceiptRepository::normalizeNote),
        updatedAt = archive.updatedAtMillis,
        deletedAt = archive.deletedAtMillis,
        values = archive.values,
    )

    private fun openArchive(uri: Uri, cancel: CancelSignal): InputStream {
        val input = try {
            documents.openInput(uri)
        } catch (e: IOException) {
            throw ArchiveRefusedException(RestoreRefusal.UNREADABLE, "The file could not be opened", e)
        } catch (e: SecurityException) {
            throw ArchiveRefusedException(RestoreRefusal.UNREADABLE, "No permission to open the file", e)
        } catch (e: IllegalArgumentException) {
            throw ArchiveRefusedException(RestoreRefusal.UNREADABLE, "The file could not be opened", e)
        }
        return CancellableInputStream(input, cancel)
    }

    private fun deleteStaging(items: List<Item>) = items.forEach(::clearStaging)

    /** Deletes [item]'s staging/<uuid>/ if it made one; a failure is only logged (staging is wiped at the next start). */
    private fun clearStaging(item: Item) {
        if (item.stagingCreated && !files.deleteStagingDir(item.uuid)) {
            Log.w(TAG, "Could not delete the staging of ${item.uuid}; it is wiped at the next start")
        }
        item.stagingCreated = false
    }

    /** Checks [cancel] on every read, so Cancel also works while a provider downloads or the index is parsed. */
    private class CancellableInputStream(input: InputStream, private val cancel: CancelSignal) : FilterInputStream(input) {
        override fun read(): Int {
            cancel.check()
            return super.read()
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            cancel.check()
            return super.read(b, off, len)
        }
    }

    private companion object {
        const val TAG = "ArchiveRestorer"
    }
}
