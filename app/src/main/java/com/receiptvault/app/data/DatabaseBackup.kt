package com.receiptvault.app.data

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale

/** Why the safety copy before a database upgrade could not be made (docs/plans/step-3c-trash.md, section 3.5). */
data class DatabaseBackupFailure(
    val reason: Reason,
    /** For [Reason.NO_SPACE]: how many bytes of usable space are missing; 0 otherwise. */
    val missingBytes: Long = 0,
) {
    enum class Reason(
        /** The code the database-error screen shows for a problem report. An identifier; never translated. */
        val code: String,
    ) {
        /** Not enough usable space for the copy plus its headroom; nothing was written. */
        NO_SPACE("no-space"),

        /** An I/O error while hashing, copying, syncing or renaming. */
        COPY_IO("copy-io"),

        /** A copied file's SHA-256 differs from its source's. */
        COPY_HASH("copy-hash"),

        /** The reopened copy reports a different version or row count, or could not be read. */
        COPY_CHECK("copy-check"),

        /** Anything else. */
        COPY_OTHER("copy-other"),
    }
}

/**
 * A required safety copy failed, so the database was not opened (and so not upgraded). The failure is final for the
 * process: every later open throws this again without trying again.
 */
class DatabaseBackupFailedException(
    val failure: DatabaseBackupFailure,
    message: String,
    cause: Throwable? = null,
) : IllegalStateException(message, cause)

/** What a read-only look at a database file found. */
data class DatabaseInfo(
    val userVersion: Int,
    /** Rows in `receipts`, when counted (see [DatabaseBackup.readDatabaseInfo]); null otherwise. */
    val receiptCount: Long? = null,
    /** Rows in `receipt_pages`, counted together with [receiptCount]. */
    val pageCount: Long? = null,
)

/**
 * The safety copy of the database files before Room upgrades them (CLAUDE.md, hard constraint 8;
 * docs/plans/step-3c-trash.md, section 3). Run once per process, before the first open, by the database's open
 * helper ([ReceiptDatabase]), while no connection is open.
 *
 * - A copy is required whenever the file exists and its version is not known to be [targetVersion] or newer
 *   (section 3.2). When the version cannot be read, the copy is checked by its bytes only.
 * - Copies live in `filesDir/db-backups/<NNNN>-v<from>-to-v<to>/`, or `<NNNN>-unknown-to-v<to>/` when the version
 *   could not be read. `NNNN` is one more than the highest number already there, so names sort in creation order whatever
 *   the clock says. A copy is written into `<name>.partial/` and renamed once it is complete and verified.
 * - A copy is not repeated while the files are identical to the newest complete copy, and only the newest
 *   [KEEP_PER_LABEL] copies of the same label are kept, so a start that fails the same way every time can never push
 *   out the copy taken before an earlier upgrade (section 3.4).
 * - Nothing in the databases/ directory is ever written, renamed or deleted here; only the read-only version check
 *   may create an empty `-wal` and a `-shm` next to the file (section 3.3).
 *
 * The function parameters are replaceable only so tests can make each step fail.
 */
class DatabaseBackup(
    private val databaseFile: File,
    private val backupsRoot: File,
    private val targetVersion: Int,
    private val readInfo: (file: File, countRowsBelowVersion: Int) -> DatabaseInfo = ::readDatabaseInfo,
    private val copyFile: (from: File, to: File) -> Unit = ::copyAndSync,
    private val sha256: (File) -> String = ::sha256Hex,
    private val usableSpace: (File) -> Long = { it.usableSpace },
    /** Syncs a directory and throws when that fails (the copy's own steps); replaceable only for tests. */
    private val syncDirectory: (File) -> Unit = FileTrees::syncDirectoryOrThrow,
) {

    /**
     * The pre-open check, and the copy when one is required. Returns true when a copy was required (a new one was
     * made, or the newest complete copy already holds exactly these bytes), false when none was required. Throws
     * [DatabaseBackupFailedException] when a required copy could not be made; the database must then not be opened.
     */
    fun runPreOpenCheck(): Boolean {
        if (!databaseFile.exists()) return false
        val info = try {
            readInfo(databaseFile, targetVersion)
        } catch (e: Exception) {
            // For example a corrupt file, or a hot rollback journal a read-only connection cannot roll back.
            Log.w(TAG, "Could not read the database version; a copy is required (bytes only)", e)
            null
        }
        if (info != null && info.userVersion >= targetVersion) return false
        val label = (if (info == null) UNKNOWN else "v${info.userVersion}") + "-to-v$targetVersion"
        try {
            makeCopy(label, info)
        } catch (e: DatabaseBackupFailedException) {
            throw e
        } catch (e: IOException) {
            throw failed(DatabaseBackupFailure.Reason.COPY_IO, "I/O error during the safety copy", e)
        } catch (e: Exception) {
            throw failed(DatabaseBackupFailure.Reason.COPY_OTHER, "Unexpected error during the safety copy", e)
        }
        return true
    }

    private fun makeCopy(label: String, sourceInfo: DatabaseInfo?) {
        if (!backupsRoot.isDirectory) {
            if (!backupsRoot.mkdirs() && !backupsRoot.isDirectory) throw IOException("Could not create $backupsRoot")
            backupsRoot.parentFile?.let { syncDirectory(it) }
        }
        val entries = listEntries()
        // 1. The number, taken before anything is deleted, so a number is never reused.
        val number = (entries.maxOfOrNull { it.number } ?: 0) + 1

        // 2. Leftovers of a copy interrupted by a process death: incomplete, and their upgrade never ran.
        entries.filter { it.partial }.forEach { leftover ->
            if (!FileTrees.deleteTree(leftover.dir)) Log.w(TAG, "Could not delete the incomplete copy ${leftover.dir.name}")
        }

        // 3. Unchanged since the newest complete copy (of any label): that copy already holds these exact bytes.
        val sources = sourceFiles()
        val hashes = sources.associate { it.name to sha256(it) }
        val newest = entries.filter { !it.partial }.maxByOrNull { it.number }
        if (newest != null && holdsSameFiles(newest.dir, hashes)) {
            Log.i(TAG, "The database files equal the newest copy ${newest.dir.name}; no new copy needed")
            return
        }

        // 4. Space: the copy plus headroom, so the phone is never pushed to zero bytes.
        val needed = sources.sumOf { it.length() } + HEADROOM_BYTES
        val usable = usableSpace(backupsRoot)
        if (usable < needed) {
            throw DatabaseBackupFailedException(
                DatabaseBackupFailure(DatabaseBackupFailure.Reason.NO_SPACE, missingBytes = needed - usable),
                "Not enough space for the safety copy: $needed bytes needed, $usable usable",
            )
        }

        // 5.-8. Copy into <name>.partial, verify, then rename to the final name.
        val name = String.format(Locale.ROOT, "%04d-%s", number, label)
        val partial = File(backupsRoot, "$name$PARTIAL_SUFFIX")
        val complete = File(backupsRoot, name)
        var renamed = false
        try {
            if (!partial.mkdir()) throw IOException("Could not create $partial")
            sources.forEach { source -> copyFile(source, File(partial, source.name)) }
            // Each sync must succeed: the open continues only once the copy is known to be on storage, and an
            // unsynced rename could leave a verified copy as ".partial" after a power cut, which a later start
            // deletes as a leftover.
            syncDirectory(partial)
            verify(partial, sources, hashes, sourceInfo)
            Files.move(partial.toPath(), complete.toPath(), StandardCopyOption.ATOMIC_MOVE)
            renamed = true
            syncDirectory(backupsRoot)
        } catch (e: Throwable) {
            // Best effort: nothing from the failed attempt is left as a complete copy (an incomplete one is also
            // deleted at the next start, step 2). This attempt's own directory never held anything else.
            try {
                FileTrees.deleteTree(if (renamed) complete else partial)
            } catch (cleanup: Exception) {
                e.addSuppressed(cleanup)
            }
            throw e
        }
        Log.i(TAG, "Made the safety copy $name")

        // 9. Prune within the label only; a failure here is only logged.
        try {
            prune(label)
        } catch (e: Exception) {
            Log.w(TAG, "Could not prune older copies labelled $label", e)
        }
    }

    /** Step 7: every copied file has its source's SHA-256, and the reopened copy reports the same version and counts. */
    private fun verify(copyDir: File, sources: List<File>, hashes: Map<String, String>, sourceInfo: DatabaseInfo?) {
        sources.forEach { source ->
            if (sha256(File(copyDir, source.name)) != hashes.getValue(source.name)) {
                throw failed(DatabaseBackupFailure.Reason.COPY_HASH, "The copy of ${source.name} differs from its source")
            }
        }
        if (sourceInfo == null) return // The version could not be read: the byte check is all there is.
        val copyInfo = try {
            readInfo(File(copyDir, databaseFile.name), Int.MAX_VALUE)
        } catch (e: Exception) {
            throw failed(DatabaseBackupFailure.Reason.COPY_CHECK, "The copy could not be opened read-only", e)
        }
        val countsMatch = sourceInfo.receiptCount == null ||
            (copyInfo.receiptCount == sourceInfo.receiptCount && copyInfo.pageCount == sourceInfo.pageCount)
        if (copyInfo.userVersion != sourceInfo.userVersion || !countsMatch) {
            throw failed(
                DatabaseBackupFailure.Reason.COPY_CHECK,
                "The copy reports $copyInfo, the source $sourceInfo",
            )
        }
    }

    /**
     * The files to copy: the main file and, when they exist and are not empty, the write-ahead log (committed changes
     * not yet in the main file) and the rollback journal (an interrupted transaction). Never `-shm`, an index SQLite
     * rebuilds from the WAL.
     */
    private fun sourceFiles(): List<File> = buildList {
        add(databaseFile)
        listOf(WAL_SUFFIX, JOURNAL_SUFFIX).forEach { suffix ->
            val file = File(databaseFile.path + suffix)
            if (file.isFile && file.length() > 0) add(file)
        }
    }

    /**
     * Whether [copyDir] holds exactly the files in [hashes] with the same SHA-256. On both sides only the main file and
     * a WAL or journal that is not empty count: `-shm` and an empty `-wal` (created by a read-only open) are ignored.
     */
    private fun holdsSameFiles(copyDir: File, hashes: Map<String, String>): Boolean = try {
        val relevant = copyDir.listFiles().orEmpty().filter { file ->
            file.isFile && when (file.name) {
                databaseFile.name -> true
                databaseFile.name + WAL_SUFFIX, databaseFile.name + JOURNAL_SUFFIX -> file.length() > 0
                else -> false
            }
        }
        relevant.associate { it.name to sha256(it) } == hashes
    } catch (e: Exception) {
        Log.w(TAG, "Could not compare with the copy ${copyDir.name}; making a new copy", e)
        false
    }

    private fun prune(label: String) {
        val sameLabel = listEntries().filter { !it.partial && it.label == label }.sortedByDescending { it.number }
        sameLabel.drop(KEEP_PER_LABEL).forEach { old ->
            if (FileTrees.deleteTree(old.dir)) {
                Log.i(TAG, "Deleted the older copy ${old.dir.name}")
            } else {
                Log.w(TAG, "Could not delete the older copy ${old.dir.name}")
            }
        }
        FileTrees.syncDirectory(backupsRoot)
    }

    private class Entry(val dir: File, val number: Int, val label: String, val partial: Boolean)

    /** The copies in db-backups/ (complete and partial). Entries with any other name are never touched. */
    private fun listEntries(): List<Entry> = backupsRoot.listFiles().orEmpty().mapNotNull { file ->
        val match = ENTRY_NAME.matchEntire(file.name) ?: return@mapNotNull null
        val number = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
        Entry(file, number, match.groupValues[2], partial = match.groupValues[3].isNotEmpty())
    }

    private fun failed(reason: DatabaseBackupFailure.Reason, message: String, cause: Throwable? = null) =
        DatabaseBackupFailedException(DatabaseBackupFailure(reason), message, cause)

    companion object {
        private const val TAG = "DatabaseBackup"

        /** filesDir/db-backups: the pre-upgrade copies. App-internal; never exported, never shown. */
        const val BACKUPS_DIR = "db-backups"

        /** The newest copies kept per label (for example `v1-to-v2`). */
        const val KEEP_PER_LABEL = 3

        /** Usable space that must remain after the copy. */
        const val HEADROOM_BYTES: Long = 10L * 1024 * 1024

        private const val UNKNOWN = "unknown"
        private const val PARTIAL_SUFFIX = ".partial"
        private const val WAL_SUFFIX = "-wal"
        private const val JOURNAL_SUFFIX = "-journal"
        private val ENTRY_NAME = Regex("""(\d+)-((?:v\d+|unknown)-to-v\d+)(\.partial)?""")

        /** The app's backup of its database [name], in `filesDir/db-backups/`, before upgrading to [targetVersion]. */
        fun forDatabase(context: Context, name: String, targetVersion: Int): DatabaseBackup = DatabaseBackup(
            databaseFile = context.getDatabasePath(name),
            backupsRoot = File(context.filesDir, BACKUPS_DIR),
            targetVersion = targetVersion,
        )

        /** Corruption found by a read-only look is only logged: the default handler would delete the file. */
        private val LOG_ONLY = DatabaseErrorHandler { db ->
            Log.e(TAG, "SQLite reported a corrupt database during a read-only check: ${db.path}. The file is kept.")
        }

        /**
         * Reads [file]'s `user_version` through a read-only connection (which also reads the write-ahead log, so the
         * answer is current even when the latest changes were never checkpointed). When the version is at least 1 and
         * below [countRowsBelowVersion], also counts the rows of `receipts` and `receipt_pages`. Never the platform's
         * default error handler, which deletes a corrupt file. Throws when the file cannot be read.
         */
        fun readDatabaseInfo(file: File, countRowsBelowVersion: Int): DatabaseInfo =
            SQLiteDatabase.openDatabase(
                file.path,
                null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
                LOG_ONLY,
            ).use { db ->
                val version = db.version
                if (version in 1 until countRowsBelowVersion) {
                    DatabaseInfo(version, count(db, "receipts"), count(db, "receipt_pages"))
                } else {
                    DatabaseInfo(version)
                }
            }

        private fun count(db: SQLiteDatabase, table: String): Long =
            db.rawQuery("SELECT COUNT(*) FROM $table", null).use { cursor ->
                check(cursor.moveToFirst()) { "No count for $table" }
                cursor.getLong(0)
            }

        /** Copies [from] to the new file [to], then flushes and fsyncs it. */
        fun copyAndSync(from: File, to: File) {
            FileInputStream(from).use { input ->
                FileOutputStream(to).use { out ->
                    input.copyTo(out)
                    out.flush()
                    out.fd.sync()
                }
            }
        }

        fun sha256Hex(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
