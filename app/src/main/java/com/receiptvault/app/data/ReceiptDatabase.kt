package com.receiptvault.app.data

import android.content.Context
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory

/**
 * The app's Room database. Every version's schema is exported to app/schemas/ and committed.
 *
 * docs/CONSTRAINTS.md, rule 8: never use fallbackToDestructiveMigration (or any other wipe on upgrade). Without a
 * migration Room throws instead of wiping, and the app shows the database-error screen. Before Room upgrades the file,
 * its open helper copies the database files to filesDir/db-backups/; if that copy fails, the database is not opened at
 * all ([DatabaseBackup]).
 *
 * A corrupt database file is never deleted, recreated or modified either (owner decision): see
 * [KeepDatabaseOpenHelperFactory].
 */
@Database(
    entities = [ReceiptEntity::class, ReceiptPageEntity::class],
    version = ReceiptDatabase.VERSION,
    exportSchema = true,
)
abstract class ReceiptDatabase : RoomDatabase() {

    abstract fun receiptDao(): ReceiptDao

    /**
     * How the database reports to its owner ([com.receiptvault.app.AppContainer]). Each hook runs on whichever thread
     * made the database access, before that access returns or throws.
     */
    class OpenHooks(
        /** SQLite reported the file as corrupt, while opening or in any later query; the file is left untouched. */
        val onCorruption: () -> Unit = {},
        /**
         * A required safety copy failed: called before the open throws [DatabaseBackupFailedException], and again
         * (with the same failure) before every later open in this process throws.
         */
        val onBackupFailed: (DatabaseBackupFailure) -> Unit = {},
        /**
         * This process's pre-open check required a safety copy (one was made, or the newest copy was identical):
         * the file was not at the current version, so this start may upgrade it. Called before the open continues.
         */
        val onCopyRequired: () -> Unit = {},
    )

    companion object {
        /** File name in Room's default databases/ directory. */
        const val FILE_NAME = "receipt_vault.db"

        /** The current schema version; also the version the pre-open check compares with. */
        const val VERSION = 5

        /**
         * Version 1 → 2: `updated_at`, backfilled from `added_at`, and the nullable `deleted_at` (the trash). Only ADD
         * COLUMN (docs/CONSTRAINTS.md, rule 8). Room runs it inside the open's transaction and then validates the
         * whole schema in the same transaction, so any failure rolls back to the untouched version-1 file.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE receipts ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE receipts SET updated_at = added_at")
                db.execSQL("ALTER TABLE receipts ADD COLUMN deleted_at INTEGER")
            }
        }

        /**
         * Version 2 → 3: the pages' text recognition columns. Only ADD COLUMN (docs/CONSTRAINTS.md, rule 8): every
         * existing page becomes `'pending'` with no text and 0 attempts, so it is read once after the update. Receipt
         * rows, `updated_at` included, are not touched.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE receipt_pages ADD COLUMN ocr_status TEXT NOT NULL DEFAULT 'pending'")
                db.execSQL("ALTER TABLE receipt_pages ADD COLUMN ocr_text TEXT")
                db.execSQL("ALTER TABLE receipt_pages ADD COLUMN ocr_attempts INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * Version 3 → 4: the shop name, date and total, found and typed ([ReceiptValues]). Only ADD COLUMN
         * (docs/CONSTRAINTS.md, rule 8): every existing receipt has none of them and the rules' version 0, so the rules
         * run on it once after the update. No existing column is touched.
         */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    "extracted_merchant TEXT",
                    "extracted_date TEXT",
                    "extracted_total TEXT",
                    "extracted_sign TEXT",
                    "extracted_date_unsure INTEGER NOT NULL DEFAULT 0",
                    "extracted_total_unsure INTEGER NOT NULL DEFAULT 0",
                    "extraction_version INTEGER NOT NULL DEFAULT 0",
                    "manual_merchant TEXT",
                    "manual_date TEXT",
                    "manual_total TEXT",
                    "manual_sign TEXT",
                    "manual_currency TEXT",
                    "assumed_currency TEXT",
                ).forEach { db.execSQL("ALTER TABLE receipts ADD COLUMN $it") }
            }
        }

        /**
         * Version 4 → 5: `ocr_version`, the reading that made each page's text, and `ocr_confidences`, how sure it is of
         * each row. Only ADD COLUMN (docs/CONSTRAINTS.md, rule 8): every existing page has version 0 and no confidences, so
         * each page that was read or failed is read once more after the update. Its attempts belonged to the reading
         * that ended, so they start at 0 again. Text, status and receipts are not touched.
         */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE receipt_pages ADD COLUMN ocr_version INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE receipt_pages ADD COLUMN ocr_confidences TEXT")
                db.execSQL("UPDATE receipt_pages SET ocr_attempts = 0 WHERE ocr_status != 'pending'")
            }
        }

        /**
         * Every migration, in order. Each one ships with a MigrationTestHelper test; the database files are copied
         * to filesDir/db-backups/ before Room runs them (docs/CONSTRAINTS.md, rule 9).
         */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)

        /**
         * Builds the database object; nothing is opened until first use. The first open in this process (whoever
         * makes it: the start-up, a save, a query) first runs [backup]'s pre-open check, and the copy when one is
         * required. [migrations] is replaceable only so tests can run a failing migration.
         */
        fun build(
            context: Context,
            name: String = FILE_NAME,
            hooks: OpenHooks = OpenHooks(),
            migrations: Array<Migration> = MIGRATIONS,
            backup: DatabaseBackup = DatabaseBackup.forDatabase(context.applicationContext, name, VERSION),
        ): ReceiptDatabase =
            Room.databaseBuilder(context.applicationContext, ReceiptDatabase::class.java, name)
                .addMigrations(*migrations)
                .openHelperFactory(KeepDatabaseOpenHelperFactory(hooks, backup))
                .build()
    }
}

/**
 * Room's default open helper factory, except that it never deletes the database file, and that the first open runs
 * the pre-upgrade safety copy.
 *
 * By default, when SQLite reports corruption (while opening, or later in any query), the framework's
 * SupportSQLiteOpenHelper.Callback.onCorruption deletes the database file, and Room then silently creates an
 * empty database in its place: every receipt would be gone. Here, corruption is only logged and reported to
 * the caller. The file is kept exactly as it is, so the failing open or query throws and the app shows the
 * database-error screen. allowDataLossOnRecovery is forced off, so the framework's retry after a failed open
 * never deletes the file either.
 *
 * Every open Room makes goes through the helper this factory creates and its two getters (Room 2.8.5), so the
 * check in [BackupBeforeOpenHelper] runs before any code path can open, and so upgrade, the file.
 */
private class KeepDatabaseOpenHelperFactory(
    private val hooks: ReceiptDatabase.OpenHooks,
    private val backup: DatabaseBackup,
) : SupportSQLiteOpenHelper.Factory {

    private val framework = FrameworkSQLiteOpenHelperFactory()

    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper =
        BackupBeforeOpenHelper(
            delegate = framework.create(
                SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
                    .name(configuration.name)
                    .noBackupDirectory(configuration.useNoBackupDirectory)
                    .allowDataLossOnRecovery(false)
                    .callback(KeepDatabaseCallback(configuration.callback, hooks.onCorruption))
                    .build(),
            ),
            gate = PreOpenGate(backup, hooks),
        )
}

/**
 * Hands every call to [delegate]; the two getters first pass the [gate], so the pre-open check (and the copy) runs
 * before the framework opens the file and Room migrates it.
 */
private class BackupBeforeOpenHelper(
    private val delegate: SupportSQLiteOpenHelper,
    private val gate: PreOpenGate,
) : SupportSQLiteOpenHelper {

    override val databaseName: String?
        get() = delegate.databaseName

    override fun setWriteAheadLoggingEnabled(enabled: Boolean) = delegate.setWriteAheadLoggingEnabled(enabled)

    override val writableDatabase: SupportSQLiteDatabase
        get() {
            gate.pass()
            return delegate.writableDatabase
        }

    override val readableDatabase: SupportSQLiteDatabase
        get() {
            gate.pass()
            return delegate.readableDatabase
        }

    override fun close() = delegate.close()
}

/**
 * Runs [backup]'s pre-open check once, under a lock, before the first open. Its outcome is fixed for the life of
 * this object (one per database object, so per process in the app): after a success later calls go straight
 * through; after a failed copy every later call reports the same failure and throws again without trying again.
 * Only a new process tries again.
 */
private class PreOpenGate(
    private val backup: DatabaseBackup,
    private val hooks: ReceiptDatabase.OpenHooks,
) {
    @Volatile
    private var passed = false
    private var failure: DatabaseBackupFailure? = null

    fun pass() {
        if (passed) return
        synchronized(this) {
            if (passed) return
            failure?.let { known ->
                hooks.onBackupFailed(known)
                throw DatabaseBackupFailedException(known, "The safety copy failed earlier in this process")
            }
            val copyRequired = try {
                backup.runPreOpenCheck()
            } catch (e: Exception) {
                val known = (e as? DatabaseBackupFailedException)?.failure
                    ?: DatabaseBackupFailure(DatabaseBackupFailure.Reason.COPY_OTHER)
                failure = known
                Log.e(TAG, "The safety copy failed (${known.reason.code}); the database is not opened", e)
                hooks.onBackupFailed(known)
                throw e as? DatabaseBackupFailedException
                    ?: DatabaseBackupFailedException(known, "Unexpected error in the pre-open check", e)
            }
            if (copyRequired) hooks.onCopyRequired()
            passed = true
        }
    }

    private companion object {
        const val TAG = "ReceiptDatabase"
    }
}

/** Forwards every callback to Room's [delegate], except corruption, which is only logged and reported. */
private class KeepDatabaseCallback(
    private val delegate: SupportSQLiteOpenHelper.Callback,
    private val onCorruptionReported: () -> Unit,
) : SupportSQLiteOpenHelper.Callback(delegate.version) {

    override fun onConfigure(db: SupportSQLiteDatabase) = delegate.onConfigure(db)

    override fun onCreate(db: SupportSQLiteDatabase) = delegate.onCreate(db)

    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
        delegate.onUpgrade(db, oldVersion, newVersion)

    override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
        delegate.onDowngrade(db, oldVersion, newVersion)

    override fun onOpen(db: SupportSQLiteDatabase) = delegate.onOpen(db)

    /**
     * Never calls the default implementation, which deletes the file (or closes the database and then deletes
     * it). The database is not closed here either: closing can checkpoint the write-ahead log into the file.
     */
    override fun onCorruption(db: SupportSQLiteDatabase) {
        Log.e(TAG, "SQLite reported a corrupt database: ${db.path}. The file is kept unchanged.")
        onCorruptionReported()
    }

    private companion object {
        const val TAG = "ReceiptDatabase"
    }
}
