package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.AppContainer
import com.receiptvault.app.testutil.DelegatingReceiptDao
import com.receiptvault.app.testutil.assertDatabaseUnchanged
import com.receiptvault.app.testutil.databaseFileState
import com.receiptvault.app.testutil.installV1Fixture
import com.receiptvault.app.testutil.installV1FixtureWithWalOnlyReceipt
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.readOnlyLong
import com.receiptvault.app.testutil.readOnlyUserVersion
import com.receiptvault.app.testutil.scannerOutputFile
import com.receiptvault.app.testutil.withRawDatabase
import com.receiptvault.app.ui.AppContent
import com.receiptvault.app.ui.error.DatabaseErrorTestTags
import com.receiptvault.app.ui.home.HomeViewModel
import com.receiptvault.app.ui.home.ImportLauncher
import com.receiptvault.app.ui.home.ScanLauncher
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The safety copy on the real start path: the copy is complete before Room migrates, also when a save is the first
 * database access; a failed copy means BACKUP_FAILED (final for the process) with the version-1 file untouched; and a
 * start that needed a copy deletes nothing automatically. Each [AppContainer] stands for one app start.
 *
 * Runs with a plain Application; the tests build their own containers.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class DatabaseBackupStartTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "backup_start_test.db"
    private val databaseFile: File get() = context.getDatabasePath(name)
    private val backupsRoot: File get() = File(context.filesDir, DatabaseBackup.BACKUPS_DIR)
    private val clock = Clock.fixed(Instant.parse("2026-11-28T10:00:00Z"), ZoneOffset.UTC)
    private val containers = mutableListOf<AppContainer>()

    /** Whether the complete version-1 copy existed when the (recording) migration ran; null: it never ran. */
    private var copyCompleteWhenMigrating: Boolean? = null

    private val recordingMigration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            copyCompleteWhenMigrating = File(backupsRoot, "0001-v1-to-v${ReceiptDatabase.VERSION}/$name").isFile &&
                !File(backupsRoot, "0001-v1-to-v${ReceiptDatabase.VERSION}.partial").exists()
            ReceiptDatabase.MIGRATION_1_2.migrate(db)
        }
    }

    private val failingMigration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) = throw IllegalStateException("forced migration failure")
    }

    @Before
    fun setUp() {
        backupsRoot.deleteRecursively()
        listOf("", "-wal", "-shm", "-journal").forEach { File(databaseFile.path + it).delete() }
    }

    @After
    fun tearDown() {
        containers.forEach {
            it.appScope.cancel()
            it.database.close()
        }
    }

    /** Counts the DAO calls a container's repository makes. */
    private class CountingDao(real: ReceiptDao) : DelegatingReceiptDao(real) {
        val inserts = AtomicInteger()
        val countByUuidCalls = AtomicInteger()

        override suspend fun insertReceiptWithPages(receipt: ReceiptEntity, pageFileNames: List<String>): Long {
            inserts.incrementAndGet()
            return super.insertReceiptWithPages(receipt, pageFileNames)
        }

        override suspend fun countByUuid(uuid: String): Int {
            countByUuidCalls.incrementAndGet()
            return super.countByUuid(uuid)
        }
    }

    /** A new app start on [name]: a container (not yet opened) with test migrations and safety-copy seams. */
    private fun container(
        migrations: Array<Migration> = arrayOf(recordingMigration, *ReceiptDatabase.MIGRATIONS.drop(1).toTypedArray()),
        copyFile: (File, File) -> Unit = DatabaseBackup::copyFileAndSync,
        usableSpace: (File) -> Long = { it.usableSpace },
        wrapDao: (ReceiptDao) -> ReceiptDao = { it },
    ): AppContainer = AppContainer(
        context,
        name,
        clock,
        buildDatabase = { c, n, hooks ->
            ReceiptDatabase.build(
                c,
                n,
                hooks,
                migrations,
                DatabaseBackup(
                    c.getDatabasePath(n),
                    File(c.filesDir, DatabaseBackup.BACKUPS_DIR),
                    ReceiptDatabase.VERSION,
                    copyFile = copyFile,
                    usableSpace = usableSpace,
                ),
            )
        },
        wrapDao = wrapDao,
    ).also { containers += it }

    private fun AppContainer.start(): DatabaseStatus {
        runBlocking { withTimeout(10_000) { openDatabase()!!.join() } }
        return databaseStatus.value
    }

    /** Ends a start: its work is cancelled and its database closed, as when the process ends. */
    private fun AppContainer.stop() {
        appScope.cancel()
        database.close()
        containers -= this
    }

    private fun entries(): List<String> = backupsRoot.list().orEmpty().sorted()

    private fun receiptCount(file: File) = readOnlyLong(file, "SELECT COUNT(*) FROM receipts")

    private fun corruptTheHeader() = RandomAccessFile(databaseFile, "rw").use { raf ->
        raf.seek(0)
        raf.write(ByteArray(100) { 0xA5.toByte() })
    }

    // --- The copy comes before the migration ---

    @Test
    fun version1Database_isCopiedCompletelyBeforeTheMigration_thenUpgradedWithEveryReceipt() {
        installV1Fixture(context, name)
        val before = databaseFileState(databaseFile)

        val app = container()
        assertEquals(DatabaseStatus.READY, app.start())

        assertEquals("The complete copy must exist before the migration runs", true, copyCompleteWhenMigrating)
        assertEquals(listOf("0001-v1-to-v${ReceiptDatabase.VERSION}"), entries())
        val copy = File(backupsRoot, "0001-v1-to-v${ReceiptDatabase.VERSION}/$name")
        assertArrayEquals("The copy holds the files as they were before the start", before.main, copy.readBytes())
        assertEquals(1, readOnlyUserVersion(copy))
        assertEquals(5L, receiptCount(copy))
        assertEquals(ReceiptDatabase.VERSION, app.database.openHelper.writableDatabase.version)
        assertEquals(5, runBlocking { app.receiptRepository.observeReceiptList().first() }.size)
    }

    @Test
    fun version1WithItsLatestReceiptOnlyInTheWal_isCopiedWithTheWal_andUpgradedWithThatReceipt() {
        installV1FixtureWithWalOnlyReceipt(context, name)
        val before = databaseFileState(databaseFile)

        val app = container()
        assertEquals(DatabaseStatus.READY, app.start())

        val copyDir = File(backupsRoot, "0001-v1-to-v${ReceiptDatabase.VERSION}")
        assertArrayEquals(before.wal, File(copyDir, "$name-wal").readBytes())
        assertEquals(6L, receiptCount(File(copyDir, name)))
        val list = runBlocking { app.receiptRepository.observeReceiptList().first() }
        assertEquals(6, list.size)
        assertTrue(list.any { it.note == "WAL only" })
    }

    @Test
    fun aSecondStart_makesNoNewCopy() {
        installV1Fixture(context, name)
        container().apply { assertEquals(DatabaseStatus.READY, start()) }.stop()

        assertEquals(DatabaseStatus.READY, container().start())

        assertEquals(listOf("0001-v1-to-v${ReceiptDatabase.VERSION}"), entries())
    }

    @Test
    fun freshInstall_makesNoCopy() {
        assertEquals(DatabaseStatus.READY, container().start())
        assertFalse(backupsRoot.exists())
        assertNull(copyCompleteWhenMigrating)
    }

    @Test
    fun aNewerFile_getsNoCopy_showsTheDatabaseError_andStaysByteIdentical() {
        installV1Fixture(context, name)
        withRawDatabase(databaseFile) { it.version = ReceiptDatabase.VERSION + 1 }
        val before = databaseFileState(databaseFile)

        assertEquals(DatabaseStatus.FAILED, container().start())

        assertFalse(backupsRoot.exists())
        assertDatabaseUnchanged(before, databaseFile)
    }

    @Test
    fun aCorruptFile_isCopied_showsTheDatabaseError_andIsKeptByteIdentical() {
        installV1Fixture(context, name)
        corruptTheHeader()
        val before = databaseFileState(databaseFile)

        assertEquals(DatabaseStatus.FAILED, container().start())

        assertEquals(listOf("0001-unknown-to-v${ReceiptDatabase.VERSION}"), entries())
        assertTrue(databaseFile.isFile)
        assertDatabaseUnchanged(before, databaseFile)
    }

    // --- Retention when a start fails the same way every time ---

    @Test
    fun aMigrationFailingOnFourStarts_keepsTheNewestThreeCopiesOfItsLabel_andNeverTouchesAnotherLabel() {
        installV1Fixture(context, name)
        val other = File(backupsRoot, "0001-unknown-to-v${ReceiptDatabase.VERSION}").apply { mkdirs() }
        File(other, name).writeBytes(byteArrayOf(7, 7))

        repeat(4) { start ->
            // Between failing starts the file changes (for example a fix build's own writes, or a checkpoint), so
            // every start makes a new copy of the same label and pruning has to choose.
            if (start > 0) {
                withRawDatabase(databaseFile) { db ->
                    db.execSQL(
                        "INSERT INTO receipts (uuid, captured_at, captured_utc_offset_min, added_at, source) " +
                            "VALUES ('d000000$start-0000-4000-8000-000000000000', 1795767000000, 0, 1795767000000, 'scan')",
                    )
                }
            }
            val app = container(migrations = arrayOf(failingMigration, *ReceiptDatabase.MIGRATIONS.drop(1).toTypedArray()))
            assertEquals(DatabaseStatus.FAILED, app.start())
            app.stop()
        }

        // 0002 (5 receipts) was pruned; the newest three of the label remain, the other label is untouched.
        assertEquals(listOf("0001-unknown-to-v${ReceiptDatabase.VERSION}", "0003-v1-to-v${ReceiptDatabase.VERSION}", "0004-v1-to-v${ReceiptDatabase.VERSION}", "0005-v1-to-v${ReceiptDatabase.VERSION}"), entries())
        assertArrayEquals(byteArrayOf(7, 7), File(other, name).readBytes())
        assertEquals(
            listOf(6L, 7L, 8L),
            listOf("0003", "0004", "0005").map { receiptCount(File(backupsRoot, "$it-v1-to-v${ReceiptDatabase.VERSION}/$name")) },
        )
        listOf("0003", "0004", "0005").forEach {
            assertEquals(1, readOnlyUserVersion(File(backupsRoot, "$it-v1-to-v${ReceiptDatabase.VERSION}/$name")))
        }
        assertEquals(1, readOnlyUserVersion(databaseFile))
        assertEquals(8L, receiptCount(databaseFile))
    }

    @Test
    fun aVersion1FileWithoutWalContent_whoseMigrationFailsOnThreeStarts_hasExactlyOneCopy() {
        installV1Fixture(context, name)

        repeat(3) {
            val app = container(migrations = arrayOf(failingMigration, *ReceiptDatabase.MIGRATIONS.drop(1).toTypedArray()))
            assertEquals(DatabaseStatus.FAILED, app.start())
            app.stop()
        }

        // The later starts find the files identical: the -shm and empty -wal that read-only opens create are ignored.
        assertEquals(listOf("0001-v1-to-v${ReceiptDatabase.VERSION}"), entries())
    }

    // --- Whoever opens first: a save while the status is still OPENING ---

    @Test
    fun aSaveAsTheFirstDatabaseAccess_stillMakesTheCopyBeforeTheMigration() {
        installV1Fixture(context, name)
        val app = container()
        assertEquals(DatabaseStatus.OPENING, app.databaseStatus.value)

        val uuid = runBlocking {
            app.receiptRepository.createReceipt(
                listOf(scannerOutputFile(context, "first_access.jpg", jpegBytes())),
                ReceiptSource.SCAN,
            )
        }

        assertEquals(true, copyCompleteWhenMigrating)
        assertEquals(listOf("0001-v1-to-v${ReceiptDatabase.VERSION}"), entries())
        assertEquals(5L, receiptCount(File(backupsRoot, "0001-v1-to-v${ReceiptDatabase.VERSION}/$name")))
        assertEquals(DatabaseStatus.READY, app.start())
        assertTrue(runBlocking { app.receiptRepository.observeReceiptList().first() }.any { it.uuid == uuid })
    }

    @Test
    fun aSaveAsTheFirstAccessWithAFailingCopy_keepsItsFiles_writesNoRow_andTheStatusStaysBackupFailed() {
        installV1Fixture(context, name)
        val before = databaseFileState(databaseFile)
        var dao: CountingDao? = null
        val copies = AtomicInteger()
        val app = container(
            copyFile = { _, _ ->
                copies.incrementAndGet()
                throw IOException("forced copy failure")
            },
            wrapDao = { real -> CountingDao(real).also { dao = it } },
        )

        assertThrows(Exception::class.java) {
            runBlocking {
                app.receiptRepository.createReceipt(
                    listOf(scannerOutputFile(context, "first_access.jpg", jpegBytes())),
                    ReceiptSource.SCAN,
                )
            }
        }

        // The status was set by the hook before the insert failed, so the save kept its committed directory and
        // sent no cleanup query ("leak rather than lose").
        assertEquals(DatabaseStatus.BACKUP_FAILED, app.databaseStatus.value)
        assertEquals(DatabaseBackupFailure.Reason.COPY_IO, app.backupFailure?.reason)
        val receiptDirs = app.receiptFiles.receiptsRoot.listFiles().orEmpty().toList()
        assertEquals(1, receiptDirs.size)
        assertEquals(1, receiptDirs.single().listFiles().orEmpty().count { it.isFile && it.length() > 0 })
        assertEquals(1, dao!!.inserts.get())
        assertEquals("No cleanup query may reach the database", 0, dao!!.countByUuidCalls.get())
        assertDatabaseUnchanged(before, databaseFile)
        assertEquals(5L, receiptCount(databaseFile))

        // Final for the process: a later corruption report and the start-up open do not change it, and the open does
        // not try the copy again.
        app.markDatabaseFailed()
        assertEquals(DatabaseStatus.BACKUP_FAILED, app.databaseStatus.value)
        assertEquals(DatabaseStatus.BACKUP_FAILED, app.start())
        assertEquals(1, copies.get())
        assertTrue(app.isDatabaseFailed())

        // The database-error screen shows, with the reason code.
        val homeViewModel = HomeViewModel(
            repository = app.receiptRepository,
            receiptFiles = app.receiptFiles,
            preferences = app.preferences,
            saveScope = app.appScope,
            onListLoadFailed = app::markDatabaseFailed,
        )
        composeRule.setContent {
            ReceiptVaultTheme {
                val status by app.databaseStatus.collectAsState()
                AppContent(
                    databaseStatus = status,
                    homeViewModel = homeViewModel,
                    scanLauncher = ScanLauncher {},
                    importLauncher = ImportLauncher {},
                    detailViewModelFactory = { _, _ -> error("No screen may open") },
                    trashViewModelFactory = { error("No screen may open") },
                    backupFailure = app.backupFailure,
                    onCloseApp = {},
                )
            }
        }
        composeRule.waitUntilExactlyOneExists(hasTestTag(DatabaseErrorTestTags.SCREEN), timeoutMillis = 10_000)
        composeRule.onNodeWithTag(DatabaseErrorTestTags.NEXT_STEP).assertTextContains("copy-io", substring = true)
    }

    // --- A failed copy at start-up ---

    @Test
    fun aFailedCopy_isFinalForTheProcess_andTheNextStartWithoutTheFailureUpgrades() {
        installV1Fixture(context, name)
        val before = databaseFileState(databaseFile)
        val copies = AtomicInteger()
        val failing = container(
            copyFile = { _, _ ->
                copies.incrementAndGet()
                throw IOException("forced copy failure")
            },
        )

        assertEquals(DatabaseStatus.BACKUP_FAILED, failing.start())
        // A later open in the same process fails the same way without a new attempt.
        assertThrows(DatabaseBackupFailedException::class.java) { failing.database.openHelper.writableDatabase }
        assertEquals(1, copies.get())
        assertNull("The migration never ran", copyCompleteWhenMigrating)
        assertDatabaseUnchanged(before, databaseFile)
        assertEquals(1, readOnlyUserVersion(databaseFile))
        assertEquals("No copy is left from the failed attempt", emptyList<String>(), entries())
        failing.stop()

        val next = container()
        assertEquals(DatabaseStatus.READY, next.start())
        assertEquals(true, copyCompleteWhenMigrating)
        assertEquals(listOf("0001-v1-to-v${ReceiptDatabase.VERSION}"), entries())
        assertEquals(5, runBlocking { next.receiptRepository.observeReceiptList().first() }.size)
    }

    @Test
    fun notEnoughSpace_isBackupFailedWithTheMissingAmount() {
        installV1Fixture(context, name)
        val needed = databaseFile.length() + DatabaseBackup.HEADROOM_BYTES

        val app = container(usableSpace = { needed - 5_000_000 })

        assertEquals(DatabaseStatus.BACKUP_FAILED, app.start())
        assertEquals(DatabaseBackupFailure(DatabaseBackupFailure.Reason.NO_SPACE, 5_000_000), app.backupFailure)
        assertEquals(1, readOnlyUserVersion(databaseFile))
    }

    // --- No automatic deletion in the start that needed a copy ---

    @Test
    fun theStartThatNeededACopy_finishesNoInterruptedDelete_untilTheNextStart() {
        installV1Fixture(context, name)
        // An interrupted delete: a marker and a directory without a row.
        val files = ReceiptFiles(context.filesDir, context.cacheDir)
        val rowless = "3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69"
        val dir = files.pageFile(rowless, "0a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d.jpg").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(1, 2, 3))
        }.parentFile!!
        files.writeDeleteMarker(rowless)

        val upgrading = container()
        assertEquals(DatabaseStatus.READY, upgrading.start())
        assertTrue("Nothing is deleted automatically in the upgrading start", dir.isDirectory)
        assertTrue(files.deleteMarker(rowless).exists())
        upgrading.stop()

        assertEquals(DatabaseStatus.READY, container().start())
        assertFalse(dir.exists())
        assertFalse(files.deleteMarker(rowless).exists())
    }
}
