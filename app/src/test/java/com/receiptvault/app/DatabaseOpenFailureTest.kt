package com.receiptvault.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.DatabaseBackup
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.ui.error.DatabaseErrorTestTags
import com.receiptvault.app.ui.home.HomeTestTags
import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * A database that cannot be used shows the database-error screen instead of crashing, and the database file
 * stays byte-for-byte unchanged: never deleted, recreated or modified (plan decision D9; owner decision for
 * corruption). Each case prepares the file in its own Application class, before the app creates its container
 * and opens the database through the real start-up path.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = DatabaseOpenFailureTest.NewerDatabaseApp::class)
class DatabaseOpenFailureTest {

    /** A database left by a newer build: newer user_version, and Room has no downgrade path. */
    class NewerDatabaseApp : ReceiptVaultApp() {
        override fun onCreate() {
            writeNewerDatabase(this)
            super.onCreate()
        }
    }

    /** A database whose header was overwritten with garbage: opening it already reports corruption. */
    class CorruptHeaderApp : ReceiptVaultApp() {
        override fun onCreate() {
            writeCorruptHeaderDatabase(this)
            super.onCreate()
        }
    }

    /**
     * A database that opens normally, but whose receipts table page is garbage, so the corruption is found only
     * later, by the home screen's list query.
     */
    class CorruptTableApp : ReceiptVaultApp() {
        override fun onCreate() {
            writeCorruptTableDatabase(this)
            super.onCreate()
        }
    }

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private val databaseFile: File
        get() = composeRule.activity.getDatabasePath(ReceiptDatabase.FILE_NAME)

    private val backupsRoot: File
        get() = File(composeRule.activity.filesDir, DatabaseBackup.BACKUPS_DIR)

    @Test
    fun newerSchemaVersion_showsErrorScreen_andLeavesFileUntouched() {
        assertDatabaseErrorScreenShown()
        assertArrayEquals("The database file must not change", originalBytes, databaseFile.readBytes())
        assertFalse("No write-ahead log may be left behind", walHasContent(databaseFile))
        assertFalse("A newer file needs no safety copy", backupsRoot.exists())
    }

    @Test
    @Config(application = CorruptHeaderApp::class)
    fun corruptDatabaseFile_showsErrorScreen_andIsNeverDeletedOrRecreated() {
        assertDatabaseErrorScreenShown()
        // SQLite's default corruption handling deletes the file and Room then creates an empty database in its
        // place, which would show "No receipts yet". The corrupt file must instead stay exactly as it was.
        assertTrue("The database file must still exist", databaseFile.isFile)
        assertArrayEquals("The database file must not change", originalBytes, databaseFile.readBytes())
        assertFalse("No write-ahead log may be left behind", walHasContent(databaseFile))
        // Its version cannot be read, so a byte copy was made before Room tried to open it.
        assertArrayEquals(
            originalBytes,
            File(backupsRoot, "0001-unknown-to-v2/${ReceiptDatabase.FILE_NAME}").readBytes(),
        )
    }

    @Test
    @Config(application = CorruptTableApp::class)
    fun corruptionFoundAfterOpening_showsErrorScreen_andLeavesFileUntouched() {
        assertDatabaseErrorScreenShown()
        val container = (composeRule.activity.application as ReceiptVaultApp).container
        // The database opened, so the corruption was found later (by the list query), and the connection was not
        // closed by a delete-on-corruption handler.
        assertTrue(container.database.openHelper.writableDatabase.isOpen)
        assertTrue("The database file must still exist", databaseFile.isFile)
        assertArrayEquals("The database file must not change", originalBytes, databaseFile.readBytes())
    }

    private fun assertDatabaseErrorScreenShown() {
        val container = (composeRule.activity.application as ReceiptVaultApp).container
        composeRule.waitUntilExactlyOneExists(hasTestTag(DatabaseErrorTestTags.SCREEN), timeoutMillis = 15_000)

        assertEquals(DatabaseStatus.FAILED, container.databaseStatus.value)
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.database_error_title)).assertIsDisplayed()
        composeRule.onNodeWithText(composeRule.activity.getString(R.string.do_not_uninstall), substring = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag(DatabaseErrorTestTags.NEXT_STEP)
            .assertIsDisplayed()
        // No "Close app": only a failed safety copy has it (docs/plans/step-4f-simplify.md, B11).
        composeRule.onAllNodesWithTag(DatabaseErrorTestTags.CLOSE).assertCountEquals(0)
        composeRule.onAllNodesWithTag(HomeTestTags.SCAN_FAB).assertCountEquals(0)
        composeRule.onAllNodesWithTag(HomeTestTags.EMPTY).assertCountEquals(0)
    }

    companion object {
        /** One above the current version (2). */
        private const val NEWER_VERSION = 3

        /** The database file's bytes as the app found them at start. */
        private lateinit var originalBytes: ByteArray

        fun writeNewerDatabase(context: Context) {
            val file = writeCurrentDatabase(context)
            // ... that a newer build has since upgraded to version 3.
            SQLiteDatabase.openDatabase(
                file.path,
                null,
                SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING,
            ).use { it.version = NEWER_VERSION }
            check(!walHasContent(file)) { "The test database must be fully checkpointed" }
            originalBytes = file.readBytes()
        }

        fun writeCorruptHeaderDatabase(context: Context) {
            val file = writeCurrentDatabase(context)
            overwrite(file, offset = 0, length = SQLITE_HEADER_SIZE)
            originalBytes = file.readBytes()
        }

        fun writeCorruptTableDatabase(context: Context) {
            val file = writeCurrentDatabase(context)
            val (rootPage, pageSize) = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
                .use { db ->
                    val rootPage = db.rawQuery(
                        "SELECT rootpage FROM sqlite_master WHERE type = 'table' AND name = 'receipts'",
                        null,
                    ).use { it.moveToFirst(); it.getLong(0) }
                    val pageSize = db.rawQuery("PRAGMA page_size", null).use { it.moveToFirst(); it.getInt(0) }
                    rootPage to pageSize
                }
            check(rootPage > 1) { "The receipts table must not share the schema page" }
            check(!walHasContent(file)) { "The test database must be fully checkpointed" }
            overwrite(file, offset = (rootPage - 1) * pageSize, length = pageSize)
            originalBytes = file.readBytes()
        }

        /** A real database at the current version with one receipt, as Room creates it (WAL on), closed. */
        private fun writeCurrentDatabase(context: Context): File {
            ReceiptDatabase.build(context).apply {
                openHelper.writableDatabase.execSQL(
                    "INSERT INTO receipts (uuid, captured_at, captured_utc_offset_min, added_at, source) " +
                        "VALUES ('3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69', 1795767000000, 0, 1795767000000, 'scan')",
                )
                close()
            }
            val file = context.getDatabasePath(ReceiptDatabase.FILE_NAME)
            check(!walHasContent(file)) { "The test database must be fully checkpointed" }
            return file
        }

        /** Overwrites [length] bytes of [file] at [offset] with a garbage pattern. */
        private fun overwrite(file: File, offset: Long, length: Int) {
            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(offset)
                raf.write(ByteArray(length) { 0xA5.toByte() })
            }
        }

        private fun walHasContent(databaseFile: File): Boolean =
            File(databaseFile.path + "-wal").let { it.exists() && it.length() > 0 }

        /** The SQLite file header, including the "SQLite format 3" magic string. */
        private const val SQLITE_HEADER_SIZE = 100
    }
}
