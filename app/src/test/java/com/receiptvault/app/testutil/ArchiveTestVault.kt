package com.receiptvault.app.testutil

import android.content.Context
import android.net.Uri
import androidx.room.Room
import com.receiptvault.app.data.PageRecognition
import com.receiptvault.app.data.ReceiptDao
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptEdit
import com.receiptvault.app.data.ReceiptEntity
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.TrashedRef
import com.receiptvault.app.data.archive.ArchiveExporter
import com.receiptvault.app.data.archive.ArchiveFormat
import com.receiptvault.app.data.archive.ArchiveReader
import com.receiptvault.app.data.archive.ArchiveRestorer
import com.receiptvault.app.data.archive.CancelSignal
import com.receiptvault.app.data.archive.ExportResult
import com.receiptvault.app.data.archive.RestorePreview
import com.receiptvault.app.data.archive.RestoreProgress
import com.receiptvault.app.data.archive.RestoreSummary
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * A vault for archive tests: a Room database, the app's file layout below filesDir, the real [ReceiptRepository],
 * exporter and restorer, documents in [docs], and every test seam as a replaceable property. Tests run in an
 * `Application` (not ReceiptVaultApp), so no other container touches filesDir.
 */
class ArchiveTestVault(
    val context: Context,
    val clock: MutableClock,
    val docs: TempDocuments = TempDocuments(),
) {
    /** Stands in for AppContainer's check: true for FAILED and BACKUP_FAILED. */
    val failed = AtomicBoolean(false)
    val files = ReceiptFiles(context.filesDir, context.cacheDir)

    lateinit var database: ReceiptDatabase
        private set
    lateinit var repository: ReceiptRepository
        private set

    /** Wraps the DAO of every new repository (counting or failing calls). */
    var wrapDao: (ReceiptDao) -> ReceiptDao = { it }

    @Volatile
    var usableSpace: () -> Long = { 1L shl 50 }

    @Volatile
    var afterCommit: (File) -> Unit = {}

    var beforePhaseB: suspend () -> Unit = {}
    var aroundCommit: suspend (String, Boolean) -> Unit = { _, _ -> }

    /** Robolectric cannot read HEIC headers: accept a `.heic` page, check every other one as the app does. */
    private val headerCheck: (File) -> Boolean = { file ->
        file.name.endsWith(".heic") || ReceiptRepository.hasImageBounds(file)
    }

    private var counter = 0

    init {
        database = newDatabase()
        repository = newRepository()
    }

    private fun newDatabase() = Room.inMemoryDatabaseBuilder(context, ReceiptDatabase::class.java).build()

    /** A new repository on the same database and files, like a new container (for example after a "process death"). */
    fun newRepository(): ReceiptRepository = ReceiptRepository(
        dao = wrapDao(database.receiptDao()),
        files = files,
        contentResolver = context.contentResolver,
        clock = clock,
        isDatabaseFailed = failed::get,
        hasReadableImageHeader = headerCheck,
        afterCommitForTest = { afterCommit(it) },
    ).also { repository = it }

    fun exporter(
        awaitRecognitionIdle: suspend () -> Unit = {},
        recognitionWaitMs: Long = PageRecognition.ARCHIVE_JOB_WAIT_MS,
    ) = ArchiveExporter(
        repository = repository,
        files = files,
        documents = docs.documents,
        clock = clock,
        appVersionName = "0.1.0-test",
        appVersionCode = 7,
        readme = { context.assets.open(ArchiveFormat.README_ASSET).use { it.readBytes() } },
        awaitRecognitionIdle = awaitRecognitionIdle,
        recognitionWaitMs = recognitionWaitMs,
    )

    fun restorer(
        limits: ArchiveReader.Limits = ArchiveReader.Limits(),
        awaitRecognitionIdle: suspend () -> Unit = {},
        recognitionWaitMs: Long = PageRecognition.ARCHIVE_JOB_WAIT_MS,
    ) = ArchiveRestorer(
        repository = repository,
        files = files,
        documents = docs.documents,
        clock = clock,
        usableSpace = { usableSpace() },
        readerLimits = limits,
        beforePhaseBForTest = { beforePhaseB() },
        aroundCommitForTest = { uuid, before -> aroundCommit(uuid, before) },
        awaitRecognitionIdle = awaitRecognitionIdle,
        recognitionWaitMs = recognitionWaitMs,
    )

    // ---- Making receipts ----

    /** A scan of [pages] (JPEG), saved at the clock's time. */
    fun scan(vararg pages: ByteArray, note: String? = null): String = runBlocking {
        val uris = pages.map { scannerOutputFile(context, "vault_scan_${counter++}.jpg", it) }
        val uuid = repository.createReceipt(uris, ReceiptSource.SCAN)
        if (note != null) repository.updateNote(row(uuid).id, note)
        uuid
    }

    /** An import of [pages] (any supported format, EXIF kept), combined into one receipt. */
    fun import(vararg pages: ByteArray): String = runBlocking {
        val uris = pages.map { registerContentUri(context, "vault/import_${counter++}", it) }
        repository.createReceipt(uris, ReceiptSource.IMPORT)
    }

    /** Sets the note at the clock's time (so `updated_at` is that time). */
    fun note(uuid: String, text: String) = runBlocking { check(repository.updateNote(row(uuid).id, text) == 1) }

    /** The editor's Save at the clock's time. */
    fun edit(uuid: String, edit: ReceiptEdit) = runBlocking { check(repository.saveEdit(row(uuid).id, edit) == 1) }

    fun row(uuid: String): ReceiptEntity = checkNotNull(database.findReceiptByUuid(uuid)) { "No receipt $uuid" }

    fun pageFiles(uuid: String): List<File> =
        database.pagesOfReceipt(row(uuid).id).map { files.pageFile(uuid, it.fileName) }

    fun moveToTrash(uuid: String) = runBlocking { check(repository.moveToTrash(row(uuid).id)) }

    fun deletePermanently(uuid: String) = runBlocking {
        val row = row(uuid)
        if (row.deletedAt == null) check(repository.moveToTrash(row.id))
        val trashed = row(uuid)
        check(repository.deletePermanently(listOf(TrashedRef(trashed.id, trashed.deletedAt!!))).deleted == 1)
    }

    // ---- Export and import ----

    fun export(name: String = "backup.zip"): ExportResult.Saved = runBlocking {
        val result = exporter().export(docs.uri(name), CancelSignal()) {}
        check(result is ExportResult.Saved) { "Export failed: $result" }
        result
    }

    /** The import's preview of [uri]; it writes nothing. */
    fun check(uri: Uri, cancel: CancelSignal = CancelSignal()): RestorePreview =
        runBlocking { restorer().check(uri, cancel) }

    fun restore(
        uri: Uri,
        cancel: CancelSignal = CancelSignal(),
        limits: ArchiveReader.Limits = ArchiveReader.Limits(),
        onProgress: (RestoreProgress) -> Unit = {},
    ): RestoreSummary = runBlocking { restorer(limits).restore(uri, cancel, onProgress) }

    /** Writes [bytes] as the document [name] and returns its URI. */
    fun document(name: String, bytes: ByteArray): Uri = docs.uri(name).also { docs.file(it).writeBytes(bytes) }

    /** Everything gone: a new, empty database and nothing below filesDir, as on a new phone. */
    fun wipe() {
        database.close()
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        database = newDatabase()
        newRepository()
    }

    // ---- What the vault holds ----

    /** One receipt: every column except the local ids, its page file names in order and their SHA-256. */
    data class Snapshot(val entity: ReceiptEntity, val pageFileNames: List<String>, val pageSha256: List<String>)

    fun snapshot(): List<Snapshot> = database.allReceipts().map { row ->
        val pages = database.pagesOfReceipt(row.id)
        Snapshot(
            entity = row.copy(id = 0),
            pageFileNames = pages.map { it.fileName },
            pageSha256 = pages.map { sha256Hex(files.pageFile(row.uuid, it.fileName)) },
        )
    }

    /** Every file below filesDir (relative path → SHA-256). */
    fun fileListing(): Map<String, String> =
        filesBelow(context.filesDir).associateWith { sha256Hex(File(context.filesDir, it)) }

    fun listUuids(): List<String> = runBlocking { repository.observeReceiptList().first().map { it.uuid } }

    fun trashUuids(): List<String> = runBlocking { repository.observeTrash().first().map { it.uuid } }

    fun stagingIsEmpty(): Boolean = filesBelow(files.stagingRoot).isEmpty() &&
        (files.stagingRoot.list()?.isEmpty() ?: true)

    fun close() {
        database.close()
        docs.cleanUp()
    }
}
