package com.receiptvault.app.testutil

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue

/**
 * The committed schema-version-1 database made by the version-1 code (app/src/test/resources/databases/), copied to
 * [name] in the app's databases directory. Returns the database file.
 */
fun installV1Fixture(context: Context, name: String): File {
    val target = context.getDatabasePath(name)
    target.parentFile!!.mkdirs()
    listOf("", "-wal", "-shm", "-journal").forEach { File(target.path + it).delete() }
    val stream = checkNotNull(DatabaseFilesMarker::class.java.classLoader!!.getResourceAsStream(V1_FIXTURE)) {
        "Missing test resource $V1_FIXTURE"
    }
    stream.use { input -> target.outputStream().use { input.copyTo(it) } }
    return target
}

private object DatabaseFilesMarker

const val V1_FIXTURE = "databases/v1-from-main.db"

/** Room's identity hash of schema version 1, as pinned in SchemaIdentityHashTest. */
const val V1_IDENTITY_HASH = "dfe86b19d08ac0097f4527aa44e92018"

/** The main file's bytes and the write-ahead log's bytes (null when there is none) of a database. */
class DatabaseFileState(val main: ByteArray, val wal: ByteArray?)

fun databaseFileState(databaseFile: File): DatabaseFileState {
    val wal = File(databaseFile.path + "-wal")
    return DatabaseFileState(databaseFile.readBytes(), if (wal.isFile) wal.readBytes() else null)
}

/**
 * The database is "byte-identical" to [before]: the main file byte for byte, and the WAL's content unchanged (a WAL
 * that existed is byte-identical; one that did not is absent or empty). `-shm` is never compared: a read-only open
 * may create it, and an empty WAL, next to the file.
 */
fun assertDatabaseUnchanged(before: DatabaseFileState, databaseFile: File) {
    assertArrayEquals("The main database file must not change", before.main, databaseFile.readBytes())
    val wal = File(databaseFile.path + "-wal")
    if (before.wal != null) {
        assertArrayEquals("The write-ahead log must not change", before.wal, wal.readBytes())
    } else {
        assertTrue("No write-ahead log content may appear", !wal.exists() || wal.length() == 0L)
    }
}

/** Reads one long from [sql] through a read-only connection that never deletes a corrupt file. */
fun readOnlyLong(databaseFile: File, sql: String): Long =
    SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY) {}.use { db ->
        db.rawQuery(sql, null).use { c ->
            check(c.moveToFirst()) { "No result for $sql" }
            c.getLong(0)
        }
    }

fun readOnlyUserVersion(databaseFile: File): Int =
    SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY) {}.use { it.version }

/** Runs [block] on a read-write connection to [databaseFile] without Room (and without its pre-open check). */
fun <T> withRawDatabase(databaseFile: File, block: (SQLiteDatabase) -> T): T =
    SQLiteDatabase.openDatabase(
        databaseFile.path,
        null,
        SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING,
    ) {}.use(block)

/** Reads one string from [sql] through a read-only connection that never deletes a corrupt file. */
fun readOnlyString(databaseFile: File, sql: String): String =
    SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY) {}.use { db ->
        db.rawQuery(sql, null).use { c ->
            check(c.moveToFirst()) { "No result for $sql" }
            c.getString(0)
        }
    }

/** Every row of [sql] as a list of column values (Long, String or null), through a read-only connection. */
fun readOnlyRows(databaseFile: File, sql: String): List<List<Any?>> =
    SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY) {}.use { db ->
        db.rawQuery(sql, null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        (0 until c.columnCount).map { i ->
                            when (c.getType(i)) {
                                android.database.Cursor.FIELD_TYPE_NULL -> null
                                android.database.Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                                else -> c.getString(i)
                            }
                        },
                    )
                }
            }
        }
    }

/** The column names of [table], in order. */
fun readOnlyColumns(databaseFile: File, table: String): List<String> =
    readOnlyRows(databaseFile, "PRAGMA table_info($table)").map { it[1] as String }

/**
 * The version-1 fixture at [name] plus one receipt (note "WAL only") that exists only in the write-ahead log, as a
 * killed process leaves it: made by copying a still-open database's main file and WAL with automatic checkpoints
 * off. Returns the database file; its WAL has content.
 */
fun installV1FixtureWithWalOnlyReceipt(context: Context, name: String): File {
    val target = installV1Fixture(context, name)
    val source = installV1Fixture(context, "wal_source_$name")
    val sourceDb = SQLiteDatabase.openDatabase(
        source.path,
        null,
        SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING,
    )
    try {
        sourceDb.rawQuery("PRAGMA wal_autocheckpoint = 0", null).use { it.moveToFirst() }
        sourceDb.execSQL(
            "INSERT INTO receipts (uuid, captured_at, captured_utc_offset_min, added_at, source, note) " +
                "VALUES ('0b0b0b0b-0b0b-4b0b-8b0b-0b0b0b0b0b0b', 1795800000000, 60, 1795800000000, 'scan', 'WAL only')",
        )
        source.copyTo(target, overwrite = true)
        File(source.path + "-wal").copyTo(File(target.path + "-wal"), overwrite = true)
    } finally {
        sourceDb.close()
    }
    check(File(target.path + "-wal").length() > 0) { "The WAL must hold the receipt" }
    return target
}
