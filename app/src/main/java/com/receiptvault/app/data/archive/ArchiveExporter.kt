package com.receiptvault.app.data.archive

import android.net.Uri
import android.util.Log
import com.receiptvault.app.data.FileTrees
import com.receiptvault.app.data.PageRecognition
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptWithPages
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Clock
import java.util.zip.CRC32
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** What an export does right now, for its progress dialog. */
enum class ExportPhase { READING, WRITING, VERIFYING }

/** Progress of the current [phase]: image bytes done of the phase's total. */
data class ExportProgress(val phase: ExportPhase, val bytesDone: Long, val bytesTotal: Long)

/** How an export ended. */
sealed interface ExportResult {
    /** Written, closed, read back and checked. Left-out pages and receipts are counted; the backup holds the rest. */
    data class Saved(
        val receiptCount: Int,
        val trashedCount: Int,
        val pageCount: Int,
        /** The size of the saved file. */
        val fileBytes: Long,
        val unreadablePages: Int,
        val skippedReceipts: Int,
    ) : ExportResult

    /**
     * Not saved: nothing on the phone changed. [code] identifies the failure for a report (null when [cancelled]).
     * [fileUntouched]: the export stopped before it opened the document for writing, and the document held something
     * (or its size is unknown), so it was left exactly as it was (for example an earlier backup the owner chose to save
     * over). Otherwise [fileDeleted] says whether the unfinished document was deleted, and [fileName] names it when the
     * delete did not work.
     */
    data class Failed(
        val code: String?,
        val cancelled: Boolean,
        val fileDeleted: Boolean,
        val fileName: String?,
        val fileUntouched: Boolean = false,
    ) : ExportResult

    companion object {
        const val CODE_READ = "export-read"
        const val CODE_WRITE = "export-write"
        const val CODE_VERIFY = "export-verify"
        const val CODE_CHANGED = "export-changed"
        const val CODE_TOO_LARGE = "export-too-large"
        const val CODE_OTHER = "export-other"

        /** Text recognition did not finish its page in time; only a new app process can end it. */
        const val CODE_RECOGNITION_STUCK = "export-recognition-stuck"
    }
}

/**
 * Exports every receipt (trash included) with every page into one ZIP archive at a document the owner picked. An export
 * never writes to the database or to filesDir.
 *
 * 1. Snapshot: permanent deletes are paused ([ReceiptRepository.withPermanentDeletesPaused]) and all rows are read in
 *    one transaction. Saves, note writes and trash moves go on; their changes after this moment are not in the backup.
 * 2. First read of every page file: size, CRC-32 and SHA-256. A missing, empty, unreadable or invalidly named page is
 *    left out and counted; so is a receipt the format cannot hold. The archive is always self-consistent.
 * 3. Write: first it waits until text recognition reads no page ([awaitRecognitionIdle]; a crash there would leave
 *    neither the earlier backup nor this one); then README.txt, manifest.json, receipts.json (streamed), then each image
 *    STORED; each copy's SHA-256 must equal the first read's. Permanent deletes resume after the last image.
 * 4. Check: the whole document is read back: the same length and SHA-256 as written, and the restore reader (strict)
 *    finds exactly the written index and images.
 *
 * Any failure or Cancel deletes the unfinished document (best effort) and reports [ExportResult.Failed]. A document that
 * was never opened for writing is deleted only when it is empty (the one the save screen created); one that holds
 * something, such as an earlier backup chosen to be replaced, stays exactly as it was. Every failure that can be known
 * before writing (reading the receipts, the README, receipts.json's size limit, a page whose recognition does not end)
 * happens before the document is opened.
 */
class ArchiveExporter(
    private val repository: ReceiptRepository,
    private val files: ReceiptFiles,
    private val documents: ArchiveDocuments,
    private val clock: Clock,
    private val appVersionName: String,
    private val appVersionCode: Long,
    /** The README copied into every archive ([ArchiveFormat.README_ASSET]). */
    private val readme: () -> ByteArray,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** receipts.json above this fails the export (restore would refuse it); lowered only by tests. */
    private val receiptsJsonMaxBytes: Long = ArchiveFormat.RECEIPTS_JSON_MAX_BYTES,
    /** Opens a page file for the copy into the archive (its second read); replaceable only by tests. */
    private val openForCopy: (File) -> InputStream = ::FileInputStream,
    /**
     * Returns once text recognition reads no page and starts none until the export ends
     * ([PageRecognition.awaitNoPageInFlight]).
     */
    private val awaitRecognitionIdle: suspend () -> Unit = {},
    /** How long the export waits for [awaitRecognitionIdle] before it fails; lowered only by tests. */
    private val recognitionWaitMs: Long = PageRecognition.ARCHIVE_JOB_WAIT_MS,
) {
    private class ExportFailure(val code: String, message: String, cause: Throwable? = null) : Exception(message, cause)

    private class PreparedPage(val file: File, val page: ArchivePage, val crc: Long)

    private class PreparedReceipt(val archive: ArchiveReceipt, val pages: List<PreparedPage>)

    private class Prepared(val receipts: List<PreparedReceipt>, val unreadablePages: Int, val skippedReceipts: Int) {
        val imageBytes: Long get() = receipts.sumOf { r -> r.pages.sumOf { it.page.bytes } }
    }

    /** The open document, while it is written. Every entry's time is [entryTimeMillis]. */
    private class Output(val raw: OutputStream, entryTimeMillis: Long) {
        val hashing = HashingOutputStream(raw)
        val writer = ArchiveWriter(BufferedOutputStream(hashing, BUFFER_BYTES), entryTimeMillis)
    }

    private class Written(val manifest: ArchiveManifest, val receipts: List<ArchiveReceipt>)

    /** Mutable state shared by the steps of one export. */
    private class Run {
        var output: Output? = null
    }

    suspend fun export(uri: Uri, cancel: CancelSignal, onProgress: (ExportProgress) -> Unit): ExportResult =
        withContext(ioDispatcher) {
            val run = Run()
            val throttle = ProgressThrottle()
            val report: (ExportProgress, Boolean) -> Unit = { progress, force ->
                if (throttle.shouldReport(force)) onProgress(progress)
            }
            try {
                val started = clock.instant()
                val exportedAt = TimeCodec.ParsedTime(
                    started.toEpochMilli(),
                    clock.zone.rules.getOffset(started).totalSeconds / 60,
                )
                val (prepared, written) = repository.withPermanentDeletesPaused {
                    val snapshot = try {
                        repository.allReceiptsWithPages()
                    } catch (e: CancellationException) {
                        // Only a cancellation of this export is one; anything else (a closed database) is a failed read.
                        currentCoroutineContext().ensureActive()
                        throw ExportFailure(ExportResult.CODE_READ, "Could not read the receipts", e)
                    } catch (e: Exception) {
                        throw ExportFailure(ExportResult.CODE_READ, "Could not read the receipts", e)
                    }
                    val prepared = preRead(snapshot, cancel, report)
                    if (!cancel.waitAtMost(recognitionWaitMs, awaitRecognitionIdle)) {
                        throw ExportFailure(ExportResult.CODE_RECOGNITION_STUCK, "Text recognition did not finish its page")
                    }
                    prepared to write(uri, run, prepared, exportedAt, cancel, report)
                }
                val (length, sha256) = finishAndClose(run.output!!)
                verify(uri, written, length, sha256, prepared.imageBytes, cancel, report)
                val manifest = written.manifest
                Log.i(TAG, "Backup saved: ${manifest.receiptCount} receipts, $length bytes")
                ExportResult.Saved(
                    receiptCount = manifest.receiptCount,
                    trashedCount = manifest.trashedReceiptCount,
                    pageCount = manifest.pageCount,
                    fileBytes = length,
                    unreadablePages = prepared.unreadablePages,
                    skippedReceipts = prepared.skippedReceipts,
                )
            } catch (e: JobCancelledException) {
                Log.i(TAG, "Export cancelled")
                cleanUp(uri, run, code = null, cancelled = true)
            } catch (e: ExportFailure) {
                Log.e(TAG, "Export failed (${e.code})", e)
                cleanUp(uri, run, e.code, cancelled = false)
            } catch (e: CancellationException) {
                withContext(NonCancellable) { cleanUp(uri, run, code = null, cancelled = true) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Export failed (${ExportResult.CODE_OTHER})", e)
                cleanUp(uri, run, ExportResult.CODE_OTHER, cancelled = false)
            }
        }

    /** Step 2: reads every page file once (size, CRC-32, SHA-256), in snapshot order. */
    private fun preRead(
        snapshot: List<ReceiptWithPages>,
        cancel: CancelSignal,
        report: (ExportProgress, Boolean) -> Unit,
    ): Prepared {
        var unreadable = 0
        var skipped = 0
        // The phase's total from the file sizes now (a stat each), so the bar is determinate from the start.
        val total = snapshot.sumOf { row ->
            row.pages.sumOf { page ->
                try {
                    if (ReceiptFiles.isValidPageFileName(page.fileName)) files.pageFile(row.receipt.uuid, page.fileName).length() else 0L
                } catch (e: IllegalArgumentException) {
                    0L
                }
            }
        }
        var done = 0L
        report(ExportProgress(ExportPhase.READING, 0, total), true)
        val receipts = mutableListOf<PreparedReceipt>()
        for (row in snapshot) {
            cancel.check()
            val r = row.receipt
            val base = ArchiveReceipt(
                uuid = r.uuid,
                source = r.source,
                capturedAtMillis = r.capturedAt,
                capturedOffsetMinutes = r.capturedUtcOffsetMin,
                addedAtMillis = r.addedAt,
                updatedAtMillis = r.updatedAt,
                deletedAtMillis = r.deletedAt,
                note = r.note?.let { note ->
                    // UTF-8 cannot encode a lone surrogate: the backup gets U+FFFD in its place; the phone's note stays.
                    ArchiveJson.replaceLoneSurrogates(note).also {
                        if (it != note) Log.w(TAG, "Receipt ${r.uuid}: its note has an unpaired surrogate; exported with U+FFFD")
                    }
                },
                values = exportedValues(r.values),
                pages = emptyList(),
            )
            if (!ArchiveJson.isWritable(base)) {
                Log.w(TAG, "Receipt row ${r.id} (uuid '${r.uuid}', source '${r.source}') cannot be written in the archive format; leaving it out")
                skipped++
                continue
            }
            val pages = mutableListOf<PreparedPage>()
            val ids = HashSet<String>()
            // @Relation returns the pages in no particular order.
            for (page in row.pages.sortedBy { it.pageIndex }) {
                val name = page.fileName
                val file = try {
                    if (!ReceiptFiles.isValidPageFileName(name)) null else files.pageFile(r.uuid, name)
                } catch (e: IllegalArgumentException) {
                    null
                }
                val id = name.substringBeforeLast('.')
                if (file == null || !ids.add(id)) {
                    Log.w(TAG, "Page row ${page.id} of receipt row ${r.id} has an invalid or repeated file name; leaving it out")
                    unreadable++
                    continue
                }
                val read = readOnce(file, cancel) { n ->
                    done += n
                    report(ExportProgress(ExportPhase.READING, done, total), false)
                }
                if (read == null) {
                    Log.w(TAG, "Page row ${page.id} of receipt row ${r.id} is missing, empty or unreadable; leaving it out")
                    unreadable++
                    continue
                }
                pages += PreparedPage(
                    file = file,
                    page = ArchivePage(id, name.substringAfterLast('.'), read.size, read.sha256),
                    crc = read.crc,
                )
            }
            receipts += PreparedReceipt(base.copy(pages = pages.map { it.page }), pages)
        }
        return Prepared(receipts, unreadable, skipped)
    }

    private class FileRead(val size: Long, val crc: Long, val sha256: String)

    /** One read of [file]: its size, CRC-32 and SHA-256, or null when it is missing, empty or unreadable. */
    private fun readOnce(file: File, cancel: CancelSignal, onBytes: (Int) -> Unit): FileRead? {
        if (!file.isFile) return null
        val digest = MessageDigest.getInstance("SHA-256")
        val crc = CRC32()
        var size = 0L
        try {
            FileInputStream(file).use { input ->
                val buffer = ByteArray(BUFFER_BYTES)
                while (true) {
                    cancel.check()
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                    crc.update(buffer, 0, n)
                    size += n
                    onBytes(n)
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Could not read ${file.name}", e)
            return null
        }
        if (size <= 0) return null
        return FileRead(size, crc.value, FileTrees.sha256Hex(digest))
    }

    /** Step 3: opens the document and writes every entry (the central directory comes in [finishAndClose]). */
    private fun write(
        uri: Uri,
        run: Run,
        prepared: Prepared,
        exportedAt: TimeCodec.ParsedTime,
        cancel: CancelSignal,
        report: (ExportProgress, Boolean) -> Unit,
    ): Written {
        cancel.check()
        val receipts = prepared.receipts.map { it.archive }
        val manifest = ArchiveManifest.of(receipts, exportedAt, appVersionName, appVersionCode)
        val readmeBytes = readme()
        // receipts.json's size limit is checked before the document is opened (and so truncated): a dry run that only
        // counts bytes.
        try {
            ArchiveJson.writeReceipts(CappedOutputStream(DiscardingOutputStream, receiptsJsonMaxBytes), receipts)
        } catch (e: CappedOutputStream.TooLargeException) {
            throw ExportFailure(ExportResult.CODE_TOO_LARGE, "receipts.json would exceed $receiptsJsonMaxBytes bytes", e)
        }
        cancel.check()
        val total = prepared.imageBytes
        var done = 0L
        report(ExportProgress(ExportPhase.WRITING, 0, total), true)
        destination {
            run.output = Output(documents.openOutput(uri), exportedAt.epochMillis)
        }
        val writer = run.output!!.writer
        destination {
            writer.writeTextEntry(ArchiveFormat.README_ENTRY) { it.write(readmeBytes) }
            writer.writeTextEntry(ArchiveFormat.MANIFEST_ENTRY) { ArchiveJson.writeManifest(it, manifest) }
            try {
                writer.writeTextEntry(ArchiveFormat.RECEIPTS_ENTRY) {
                    ArchiveJson.writeReceipts(CappedOutputStream(it, receiptsJsonMaxBytes), receipts)
                }
            } catch (e: CappedOutputStream.TooLargeException) {
                throw ExportFailure(ExportResult.CODE_TOO_LARGE, "receipts.json would exceed $receiptsJsonMaxBytes bytes", e)
            }
        }
        for (receipt in prepared.receipts) {
            receipt.pages.forEachIndexed { position, prepared ->
                cancel.check()
                val page = prepared.page
                val name = ArchiveFormat.pageEntryName(receipt.archive.uuid, position, page.extension)
                destination {
                    writer.writeStoredEntry(name, page.bytes, prepared.crc) { out ->
                        copyPage(prepared, out, cancel) { n ->
                            done += n
                            report(ExportProgress(ExportPhase.WRITING, done, total), false)
                        }
                    }
                }
            }
        }
        return Written(manifest, receipts)
    }

    /**
     * Copies exactly the first read's bytes of a page into the archive and proves they are the same: the same size and
     * SHA-256, else [ExportResult.CODE_CHANGED] (the file changed or was damaged between the two reads).
     */
    private fun copyPage(prepared: PreparedPage, out: OutputStream, cancel: CancelSignal, onBytes: (Int) -> Unit) {
        val page = prepared.page
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_BYTES)
        val input = try {
            openForCopy(prepared.file)
        } catch (e: IOException) {
            throw ExportFailure(ExportResult.CODE_CHANGED, "${page.fileName} cannot be read again", e)
        }
        input.use {
            var remaining = page.bytes
            while (remaining > 0) {
                cancel.check()
                val n = source { input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt()) }
                if (n < 0) throw ExportFailure(ExportResult.CODE_CHANGED, "${page.fileName} became shorter")
                digest.update(buffer, 0, n)
                out.write(buffer, 0, n)
                remaining -= n
                onBytes(n)
            }
            if (source { input.read() } >= 0) throw ExportFailure(ExportResult.CODE_CHANGED, "${page.fileName} became longer")
        }
        if (FileTrees.sha256Hex(digest) != page.sha256) {
            throw ExportFailure(ExportResult.CODE_CHANGED, "${page.fileName} changed between the two reads")
        }
    }

    /** Writes the central directory, syncs the file when the provider handed out a real one, closes. */
    private fun finishAndClose(output: Output): Pair<Long, String> {
        destination {
            output.writer.finish()
            output.writer.flush()
            (output.raw as? FileOutputStream)?.let { stream ->
                try {
                    stream.fd.sync()
                } catch (e: IOException) {
                    Log.w(TAG, "Could not sync the backup file (best effort)", e)
                }
            }
            // Some providers report write errors only when the stream closes.
            output.writer.close()
        }
        return output.hashing.count to output.hashing.sha256Hex()
    }

    /** Step 4: reads the whole document back and compares it with what was written. */
    private fun verify(
        uri: Uri,
        written: Written,
        length: Long,
        sha256: String,
        imageBytes: Long,
        cancel: CancelSignal,
        report: (ExportProgress, Boolean) -> Unit,
    ) {
        report(ExportProgress(ExportPhase.VERIFYING, 0, imageBytes), true)
        try {
            ArchiveReader().open(documents.openInput(uri), strict = true).use { session ->
                if (session.index.manifest != written.manifest) throw IOException("manifest.json differs")
                if (session.index.receipts != written.receipts) throw IOException("receipts.json differs")
                while (true) {
                    cancel.check()
                    val entry = session.nextImage() ?: break
                    val result = entry.read(null)
                    if (result != PageReadResult.OK) throw IOException("${entry.page.fileName}: $result")
                    report(ExportProgress(ExportPhase.VERIFYING, session.imageBytesRead, imageBytes), false)
                }
                if (session.missingEntries().isNotEmpty()) throw IOException("Missing entries: ${session.missingEntries()}")
                val (readLength, readSha256) = session.drainSource()
                if (readLength != length || readSha256 != sha256) {
                    throw IOException("The saved file differs: $readLength bytes read, $length written")
                }
            }
        } catch (e: JobCancelledException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ExportFailure(ExportResult.CODE_VERIFY, "The saved file could not be checked", e)
        }
    }

    /**
     * After a failure or Cancel (not cancellable): close, then delete the document (best effort), report. A document
     * that was never opened for writing is deleted only when it is empty; otherwise it is left exactly as it was.
     */
    private suspend fun cleanUp(uri: Uri, run: Run, code: String?, cancelled: Boolean): ExportResult.Failed =
        withContext(NonCancellable) {
            val output = run.output
            if (output != null) {
                // Close the document itself first, so the ZIP writer's close below (which would write its central
                // directory) cannot reach it; that close only releases the writer's Deflater.
                try {
                    output.raw.close()
                } catch (e: Exception) {
                    Log.w(TAG, "Could not close the unfinished backup file", e)
                }
                runCatching { output.writer.close() }
            } else {
                val size = try {
                    documents.size(uri)
                } catch (e: Exception) {
                    Log.w(TAG, "Could not read the size of the chosen file", e)
                    null
                }
                if (size != 0L) {
                    Log.i(TAG, "The export stopped before writing; the chosen file ($size bytes) is left as it was")
                    return@withContext ExportResult.Failed(
                        code = code,
                        cancelled = cancelled,
                        fileDeleted = false,
                        fileName = null,
                        fileUntouched = true,
                    )
                }
            }
            val deleted = try {
                documents.delete(uri)
            } catch (e: Exception) {
                Log.w(TAG, "Could not delete the unfinished backup file", e)
                false
            }
            val name = if (deleted) {
                null
            } else {
                try {
                    documents.displayName(uri)
                } catch (e: Exception) {
                    null
                }
            }
            ExportResult.Failed(code = code, cancelled = cancelled, fileDeleted = deleted, fileName = name)
        }

    /** Runs a step that writes to the document: an I/O error there is [ExportResult.CODE_WRITE]. */
    private inline fun <T> destination(block: () -> T): T = try {
        block()
    } catch (e: ExportFailure) {
        throw e
    } catch (e: JobCancelledException) {
        throw e
    } catch (e: IOException) {
        throw ExportFailure(ExportResult.CODE_WRITE, "Could not write the backup file", e)
    } catch (e: SecurityException) {
        throw ExportFailure(ExportResult.CODE_WRITE, "No permission to write the backup file", e)
    }

    /** Runs a read of a page file during the copy: an I/O error there is [ExportResult.CODE_CHANGED]. */
    private inline fun <T> source(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw ExportFailure(ExportResult.CODE_CHANGED, "A page file could not be read again", e)
    }

    /** Discards everything (OutputStream.nullOutputStream() exists only from Android 13). */
    private object DiscardingOutputStream : OutputStream() {
        override fun write(b: Int) = Unit

        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }

    /** Counts and hashes every byte written to the document. */
    private class HashingOutputStream(out: OutputStream) : FilterOutputStream(out) {
        private val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            digest.update(b.toByte())
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            digest.update(b, off, len)
            count += len
        }

        fun sha256Hex(): String = FileTrees.sha256Hex(digest)
    }

    private companion object {
        const val TAG = "ArchiveExporter"
        const val BUFFER_BYTES = 64 * 1024
    }
}
