package com.receiptvault.app.data.archive

import android.net.Uri
import android.util.Log
import com.receiptvault.app.data.DatabaseFailedException
import com.receiptvault.app.data.FileTrees
import com.receiptvault.app.data.ImageFormats
import com.receiptvault.app.data.ReceiptEntity
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptRepository.RestoreCommitResult
import com.receiptvault.app.data.ReceiptWithPages
import com.receiptvault.app.data.TrashRetention
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * What the restore question shows before anything changes (docs/plans/step-4-zip-export-restore.md, section 5.1).
 * Every receipt of the backup is counted exactly once in [toAdd], [present] or [expired], so their sum is
 * [receiptCount] (F4, docs/plans/step-4b-ui-polish.md, section 3).
 */
data class RestorePreview(
    val exportedAt: TimeCodec.ParsedTime,
    val receiptCount: Int,
    /** Not on the phone and not expired: will be added. */
    val toAdd: Int,
    /** Already on the phone (same uuid): the phone's version is kept. */
    val present: Int,
    /** In the trash in the backup with their 30 days over, and not on the phone: will not be restored. */
    val expired: Int,
    /** Of [present]: on the phone with values or pages that differ from the backup (the phone's version is kept). */
    val differing: Int,
    /** The image bytes of the receipts that will be added. */
    val bytesNeeded: Long,
    val bytesFree: Long,
)

/** What a restore does right now. */
enum class RestorePhase { CHECKING, ADDING }

/** Phase A: image bytes read of the backup's total; phase B: receipts done of those in the backup. */
data class RestoreProgress(val phase: RestorePhase, val done: Long, val total: Long)

/** The result summary (section 5.9). */
data class RestoreSummary(
    val outcome: Outcome,
    val added: Int = 0,
    /** How many of [added] went to the trash. */
    val addedToTrash: Int = 0,
    /** Receipts of the backup that are already on this phone. */
    val present: Int = 0,
    val repairedPages: Int = 0,
    /** Receipts on the phone that differ from the backup; the phone's version was kept. */
    val differing: Int = 0,
    /** In the trash in the backup, with their 30 days over: not restored. */
    val expired: Int = 0,
    /** Could not be restored: damaged or missing in the backup, a leftover that did not match, or not saved. */
    val failed: Int = 0,
    /** How many receipts phase A meant to add (for "40 of 117 were added"). */
    val planned: Int = 0,
) {
    enum class Outcome {
        /** Every receipt of the backup was handled. */
        FINISHED,

        /** Cancel in phase B (or a failed database): stopped after the current receipt; what was added is complete. */
        STOPPED,

        /** Cancel before anything was added or repaired: nothing on the phone changed. */
        CANCELLED,
    }
}

/**
 * Restores a backup archive into the phone by merging by uuid (docs/plans/step-4-zip-export-restore.md, section 5). The
 * phone wins: a receipt that already exists keeps every value and its trash state; only its missing or damaged page
 * files are repaired from the backup's verified copies. Restore never deletes a receipt.
 *
 * - [check]: reads only README, manifest and receipts.json (every index check of section 5.2) and one database query,
 *   and returns the question's preview, or throws [ArchiveRefusedException].
 * - [restore]: phase A reads the whole archive again from the start, checks everything again, and stages what will be
 *   added and the pages that will be repaired in filesDir/staging/ (synced); nothing else is written. Phase B commits
 *   receipt by receipt under the storage lock ([ReceiptRepository.commitRestoredReceipt]).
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
) {
    private enum class Action { ADD, PRESENT, EXPIRED }

    /** One receipt of the backup during a restore. */
    private class Item(val archive: ArchiveReceipt, val action: Action, val phoneRow: ReceiptWithPages?) {
        val uuid: String get() = archive.uuid

        /** An addition whose pages did not all pass: not restored. */
        var damaged = false

        /** Page files staged in staging/<uuid>/ (all pages of an addition; repairs of a receipt on the phone). */
        val staged = LinkedHashSet<String>()

        /** Repairs that were needed but whose backup copy failed or could not be staged. */
        var failedRepairs = 0

        /** Pages seen in the archive (first occurrence). */
        val seenPages = HashSet<Int>()

        var stagingCreated = false
    }

    // ---- Pre-check ----

    suspend fun check(uri: Uri, cancel: CancelSignal): RestorePreview = withContext(ioDispatcher) {
        if (repository.isDatabaseFailed()) throw DatabaseFailedException()
        val session = ArchiveReader(readerLimits).open(openArchive(uri, cancel))
        session.use {
            val index = session.index
            val items = plan(index.receipts)
            val needed = bytesToAdd(items)
            val free = requireSpace(needed)
            RestorePreview(
                exportedAt = index.manifest.exportedAt,
                receiptCount = index.receipts.size,
                toAdd = items.count { it.action == Action.ADD },
                present = items.count { it.action == Action.PRESENT },
                expired = items.count { it.action == Action.EXPIRED },
                differing = items.count { it.action == Action.PRESENT && differs(it.archive, it.phoneRow!!) },
                bytesNeeded = needed,
                bytesFree = free,
            )
        }
    }

    // ---- Restore ----

    suspend fun restore(uri: Uri, cancel: CancelSignal, onProgress: (RestoreProgress) -> Unit): RestoreSummary =
        withContext(ioDispatcher) {
            if (repository.isDatabaseFailed()) throw DatabaseFailedException()
            val throttle = ProgressThrottle()
            val report: (RestoreProgress, Boolean) -> Unit = { p, force -> if (throttle.shouldReport(force)) onProgress(p) }
            val run = Run()
            try {
                phaseA(uri, run, cancel, report)
            } catch (e: JobCancelledException) {
                withContext(NonCancellable) { deleteStaging(run.items) }
                Log.i(TAG, "Restore cancelled before anything was committed")
                return@withContext RestoreSummary(RestoreSummary.Outcome.CANCELLED)
            } catch (e: Throwable) {
                withContext(NonCancellable) { deleteStaging(run.items) }
                throw e
            }
            try {
                beforePhaseBForTest()
                // Cancel that arrived after phase A read its last entry: nothing was changed yet.
                if (cancel.isCancelled) {
                    Log.i(TAG, "Restore cancelled before anything was committed")
                    return@withContext RestoreSummary(RestoreSummary.Outcome.CANCELLED)
                }
                phaseB(run.items, cancel, report)
            } finally {
                withContext(NonCancellable) { deleteStaging(run.items) }
            }
        }

    /** The receipts of one restore, known to the cleanup from the moment they are planned. */
    private class Run {
        var items: List<Item> = emptyList()
    }

    /** Phase A: reads and checks everything, stages additions and repairs. Writes only into staging/. */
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
            // Pages that never arrived: an addition missing one is damaged; a needed repair without a copy failed.
            for (item in items) {
                val missing = item.archive.pages.indices.filter { it !in item.seenPages }
                if (missing.isEmpty()) continue
                when (item.action) {
                    Action.ADD -> markDamaged(item, "pages ${missing.map { it + 1 }} are missing in the backup")
                    Action.PRESENT -> item.failedRepairs += missing.count { needsRepair(item, item.archive.pages[it]) }
                    Action.EXPIRED -> Unit
                }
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
            val page = entry.page
            // A repair of a receipt on the phone is being staged from this entry.
            var repairing = false
            try {
                when {
                    entry.duplicate -> {
                        entry.read(null)
                        when (item.action) {
                            Action.ADD -> markDamaged(item, "page ${position + 1} appears twice")
                            Action.PRESENT -> if (item.staged.remove(page.fileName) || needsRepair(item, page)) {
                                files.stagingPageFile(item.uuid, page.fileName).delete()
                                item.failedRepairs++
                            }
                            Action.EXPIRED -> Unit
                        }
                    }
                    item.action == Action.ADD && !item.damaged -> {
                        item.seenPages += position
                        if (!stage(item, page, entry)) markDamaged(item, "page ${position + 1} is damaged in the backup")
                    }
                    item.action == Action.PRESENT && needsRepair(item, page) -> {
                        repairing = true
                        item.seenPages += position
                        if (usableSpace() < page.bytes + ArchiveFormat.FREE_SPACE_HEADROOM_BYTES) {
                            Log.w(TAG, "Not enough space to repair page ${page.fileName} of ${item.uuid}")
                            entry.read(null)
                            item.failedRepairs++
                        } else if (!stage(item, page, entry)) {
                            Log.w(TAG, "The backup's copy of page ${page.fileName} of ${item.uuid} is damaged; not repairing it")
                            files.stagingPageFile(item.uuid, page.fileName).delete()
                            item.failedRepairs++
                        }
                    }
                    else -> {
                        // Expired, already damaged, or a page on the phone that needs no repair: read through, bounded.
                        item.seenPages += position
                        entry.read(null)
                    }
                }
            } catch (e: IOException) {
                if (e is ArchiveStreamBrokenException) {
                    if (item.action == Action.ADD) markDamaged(item, "the backup ends inside page ${position + 1}")
                    // The repair this entry was for cannot be made (its page is already counted as seen).
                    if (repairing) item.failedRepairs++
                    Log.w(TAG, "The backup cannot be read further", e)
                    return
                }
                // Staging failed (for example a full storage): this receipt or repair is not restored.
                Log.w(TAG, "Could not stage page ${position + 1} of ${item.uuid}", e)
                when {
                    item.action == Action.ADD -> markDamaged(item, "page ${position + 1} could not be saved")
                    repairing -> item.failedRepairs++
                }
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
            // A stale staging/<uuid>/ (only from an earlier restore in this process whose cleanup failed) never holds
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
        // The phone-dependent header check is not applied: the original is restored even if this phone cannot read it.
        if (ImageFormats.detect(ImageFormats.readHeader(part)) != ArchiveFormat.formatOfExtension(page.extension)) {
            Log.w(TAG, "Page ${page.fileName} of ${item.uuid} is not the format its extension names")
            part.delete()
            return false
        }
        files.renameStagedPart(item.uuid, page.id, page.extension)
        item.staged += page.fileName
        return true
    }

    /**
     * Whether the phone's file of [page] must be repaired: the receipt has a page row with exactly this file name, and
     * the file is missing or its SHA-256 differs from the backup's.
     */
    private fun needsRepair(item: Item, page: ArchivePage): Boolean {
        val row = item.phoneRow ?: return false
        if (row.pages.none { it.fileName == page.fileName }) return false
        return try {
            val file = files.pageFile(item.uuid, page.fileName)
            !Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) ||
                file.length() != page.bytes ||
                ReceiptRepository.sha256Hex(file) != page.sha256
        } catch (e: IllegalArgumentException) {
            // A path that cannot be validated is never written to.
            Log.w(TAG, "Page ${page.fileName} of ${item.uuid} has an invalid path; not repairing it", e)
            false
        } catch (e: IOException) {
            Log.w(TAG, "Could not read page ${page.fileName} of ${item.uuid}; repairing it", e)
            true
        }
    }

    private fun markDamaged(item: Item, why: String) {
        if (item.damaged) return
        item.damaged = true
        Log.w(TAG, "Receipt ${item.uuid} will not be restored: $why")
        item.staged.clear()
        if (item.stagingCreated && !files.deleteStagingDir(item.uuid)) {
            Log.w(TAG, "Could not delete the staging of ${item.uuid}; it is wiped at the next start")
        }
    }

    /** Phase B: one receipt at a time, in archive order, each under the storage lock. */
    private suspend fun phaseB(
        items: List<Item>,
        cancel: CancelSignal,
        report: (RestoreProgress, Boolean) -> Unit,
    ): RestoreSummary {
        var added = 0
        var addedToTrash = 0
        var present = 0
        var repaired = 0
        var differing = 0
        var expired = 0
        var failed = 0
        val planned = items.count { it.action == Action.ADD }
        var outcome = RestoreSummary.Outcome.FINISHED
        var stoppedByCancel = false
        val total = items.size.toLong()
        report(RestoreProgress(RestorePhase.ADDING, 0, total), true)
        for ((index, item) in items.withIndex()) {
            if (cancel.isCancelled) {
                outcome = RestoreSummary.Outcome.STOPPED
                stoppedByCancel = true
                break
            }
            if (repository.isDatabaseFailed()) {
                Log.w(TAG, "Database FAILED; the restore stops")
                outcome = RestoreSummary.Outcome.STOPPED
                break
            }
            when {
                item.action == Action.EXPIRED -> expired++
                item.action == Action.ADD && item.damaged -> failed++
                else -> {
                    aroundCommitForTest(item.uuid, true)
                    val result = try {
                        repository.commitRestoredReceipt(restoredOf(item))
                    } catch (e: DatabaseFailedException) {
                        outcome = RestoreSummary.Outcome.STOPPED
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not restore receipt ${item.uuid}", e)
                        null
                    } finally {
                        if (item.stagingCreated && !files.deleteStagingDir(item.uuid)) {
                            Log.w(TAG, "Could not delete the staging of ${item.uuid}; it is wiped at the next start")
                        }
                        item.stagingCreated = false
                    }
                    aroundCommitForTest(item.uuid, false)
                    when (result) {
                        is RestoreCommitResult.Added -> {
                            added++
                            if (result.toTrash) addedToTrash++
                        }
                        is RestoreCommitResult.AlreadyPresent -> {
                            present++
                            repaired += result.repairedPages
                            if (result.differs) differing++
                            if (result.failedRepairs + item.failedRepairs > 0) failed++
                        }
                        RestoreCommitResult.Expired -> expired++
                        is RestoreCommitResult.NotRestored, null -> failed++
                    }
                    if (repository.isDatabaseFailed()) {
                        outcome = RestoreSummary.Outcome.STOPPED
                        break
                    }
                }
            }
            report(RestoreProgress(RestorePhase.ADDING, index + 1L, total), false)
        }
        // Cancelled before any receipt was added or any page repaired: nothing on the phone changed.
        if (stoppedByCancel && added == 0 && repaired == 0) {
            outcome = RestoreSummary.Outcome.CANCELLED
        }
        val summary = RestoreSummary(outcome, added, addedToTrash, present, repaired, differing, expired, failed, planned)
        Log.i(TAG, "Restore: $summary")
        return summary
    }

    private fun restoredOf(item: Item): ReceiptRepository.RestoredReceipt {
        val archive = item.archive
        return ReceiptRepository.RestoredReceipt(
            entity = entityOf(archive),
            pageFileNames = archive.pages.map { it.fileName },
            pageSizes = archive.pages.associate { it.fileName to it.bytes },
            pageSha256 = archive.pages.associate { it.fileName to it.sha256 },
            stagedPages = item.staged.toSet(),
            toAdd = item.action == Action.ADD,
        )
    }

    // ---- Shared ----

    /** Decides per receipt: on the phone (the phone wins), expired (not restored), or to add. */
    private suspend fun plan(receipts: List<ArchiveReceipt>): List<Item> {
        val phone = repository.allReceiptsWithPages().associateBy { it.receipt.uuid }
        val now = clock.instant().toEpochMilli()
        return receipts.map { archive ->
            val row = phone[archive.uuid]
            val action = when {
                row != null -> Action.PRESENT
                archive.deletedAtMillis != null && TrashRetention.isExpired(archive.deletedAtMillis, now) -> Action.EXPIRED
                else -> Action.ADD
            }
            Item(archive, action, row)
        }
    }

    private fun bytesToAdd(items: List<Item>): Long =
        items.filter { it.action == Action.ADD }.sumOf { item -> item.archive.pages.sumOf { it.bytes } }

    /** Throws [RestoreRefusal.NO_SPACE] unless filesDir has [needed] bytes plus the headroom free; returns the free bytes. */
    private fun requireSpace(needed: Long): Long {
        val free = usableSpace()
        val required = needed + ArchiveFormat.FREE_SPACE_HEADROOM_BYTES
        if (free < required) {
            throw ArchiveRefusedException(
                RestoreRefusal.NO_SPACE,
                "Needs $required bytes, $free free",
                bytesToFree = required - free,
            )
        }
        return free
    }

    /** The phone's receipt differs from the backup in any value of section 3.3 or its list of pages. */
    private fun differs(archive: ArchiveReceipt, row: ReceiptWithPages): Boolean =
        row.receipt.copy(id = 0) != entityOf(archive) ||
            row.pages.sortedBy { it.pageIndex }.map { it.fileName } != archive.pages.map { it.fileName }

    private fun entityOf(archive: ArchiveReceipt) = ReceiptEntity(
        uuid = archive.uuid,
        capturedAt = archive.capturedAtMillis,
        capturedUtcOffsetMin = archive.capturedOffsetMinutes,
        addedAt = archive.addedAtMillis,
        source = archive.source,
        note = archive.note?.let(ReceiptRepository::normalizeNote),
        updatedAt = archive.updatedAtMillis,
        deletedAt = archive.deletedAtMillis,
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

    private fun deleteStaging(items: List<Item>) {
        for (item in items) {
            if (item.stagingCreated && !files.deleteStagingDir(item.uuid)) {
                Log.w(TAG, "Could not delete the staging of ${item.uuid}; it is wiped at the next start")
            }
            item.stagingCreated = false
        }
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
