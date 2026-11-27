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
 * Hard constraint 8: never use fallbackToDestructiveMigration (or any other wipe on upgrade). Without a
 * migration Room throws instead of wiping, and the app shows the database-error screen.
 *
 * A corrupt database file is never deleted, recreated or modified either (owner decision): see
 * [KeepDatabaseOpenHelperFactory].
 */
@Database(
    entities = [ReceiptEntity::class, ReceiptPageEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class ReceiptDatabase : RoomDatabase() {

    abstract fun receiptDao(): ReceiptDao

    companion object {
        /** File name in Room's default databases/ directory. */
        const val FILE_NAME = "receipt_vault.db"

        /**
         * Every migration, in order. Each one ships with a MigrationTestHelper test, and the database files are
         * copied to filesDir/db-backups/ before the first version bump (hard constraint 8).
         */
        val MIGRATIONS: Array<Migration> = emptyArray()

        /**
         * Builds the database object; nothing is opened until first use. [onCorruption] is called (on the thread
         * that ran the failing SQLite call) whenever SQLite reports the file as corrupt, while opening or in any
         * later query; the file itself is left untouched.
         */
        fun build(context: Context, name: String = FILE_NAME, onCorruption: () -> Unit = {}): ReceiptDatabase =
            Room.databaseBuilder(context.applicationContext, ReceiptDatabase::class.java, name)
                .addMigrations(*MIGRATIONS)
                .openHelperFactory(KeepDatabaseOpenHelperFactory(onCorruption))
                .build()
    }
}

/**
 * Room's default open helper factory, except that it never deletes the database file.
 *
 * By default, when SQLite reports corruption (while opening, or later in any query), the framework's
 * SupportSQLiteOpenHelper.Callback.onCorruption deletes the database file, and Room then silently creates an
 * empty database in its place: every receipt would be gone. Here, corruption is only logged and reported to
 * the caller. The file is kept exactly as it is, so the failing open or query throws and the app shows the
 * database-error screen. allowDataLossOnRecovery is forced off, so the framework's retry after a failed open
 * never deletes the file either.
 */
private class KeepDatabaseOpenHelperFactory(
    private val onCorruption: () -> Unit,
) : SupportSQLiteOpenHelper.Factory {

    private val framework = FrameworkSQLiteOpenHelperFactory()

    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper =
        framework.create(
            SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
                .name(configuration.name)
                .noBackupDirectory(configuration.useNoBackupDirectory)
                .allowDataLossOnRecovery(false)
                .callback(KeepDatabaseCallback(configuration.callback, onCorruption))
                .build(),
        )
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
