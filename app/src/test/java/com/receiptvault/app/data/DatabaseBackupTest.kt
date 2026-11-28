package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.DatabaseFileState
import com.receiptvault.app.testutil.assertDatabaseUnchanged
import com.receiptvault.app.testutil.databaseFileState
import com.receiptvault.app.testutil.installV1Fixture
import com.receiptvault.app.testutil.installV1FixtureWithWalOnlyReceipt
import com.receiptvault.app.testutil.readOnlyLong
import com.receiptvault.app.testutil.readOnlyUserVersion
import com.receiptvault.app.testutil.withRawDatabase
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The safety copy before a database upgrade (docs/plans/step-3c-trash.md, section 3), on its own: when a copy is
 * required, what it holds, how it is verified, numbered, kept and pruned, and that every failure leaves the live
 * database byte-identical without a complete copy. The open path (the copy before Room's migration, whoever opens
 * first, and BACKUP_FAILED) is covered by [DatabaseBackupStartTest].
 *
 * Each check here stands for one app start: a new [DatabaseBackup] on the same files, with nothing open.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class DatabaseBackupTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "backup_test.db"
    private val databaseFile: File get() = context.getDatabasePath(name)
    private val backupsRoot: File get() = File(context.filesDir, DatabaseBackup.BACKUPS_DIR)

    @Before
    fun setUp() {
        backupsRoot.deleteRecursively()
        listOf("", "-wal", "-shm", "-journal").forEach { File(databaseFile.path + it).delete() }
    }

    private fun backup(
        targetVersion: Int = 2,
        readInfo: (File, Int) -> DatabaseInfo = DatabaseBackup::readDatabaseInfo,
        copyFile: (File, File) -> Unit = DatabaseBackup::copyAndSync,
        sha256: (File) -> String = DatabaseBackup::sha256Hex,
        usableSpace: (File) -> Long = { it.usableSpace },
        syncDirectory: (File) -> Unit = FileTrees::syncDirectoryOrThrow,
    ) = DatabaseBackup(databaseFile, backupsRoot, targetVersion, readInfo, copyFile, sha256, usableSpace, syncDirectory)

    private fun entries(): List<String> = backupsRoot.list().orEmpty().sorted()

    private fun copyDir(entry: String) = File(backupsRoot, entry)

    private fun receiptCount(file: File) = readOnlyLong(file, "SELECT COUNT(*) FROM receipts")

    private fun pageCount(file: File) = readOnlyLong(file, "SELECT COUNT(*) FROM receipt_pages")

    /** Adds a receipt through a raw connection, then closes it (checkpointing), so the file's bytes change. */
    private fun addRawReceipt(uuid: String) = withRawDatabase(databaseFile) { db ->
        db.execSQL(
            "INSERT INTO receipts (uuid, captured_at, captured_utc_offset_min, added_at, source) " +
                "VALUES ('$uuid', 1795767000000, 0, 1795767000000, 'scan')",
        )
    }

    private fun corruptTheHeader() = RandomAccessFile(databaseFile, "rw").use { raf ->
        raf.seek(0)
        raf.write(ByteArray(100) { 0xA5.toByte() })
    }

    private fun assertFails(reason: DatabaseBackupFailure.Reason, backup: DatabaseBackup): DatabaseBackupFailure {
        try {
            backup.runPreOpenCheck()
            fail("The copy should have failed with $reason")
            error("unreachable")
        } catch (e: DatabaseBackupFailedException) {
            assertEquals(reason, e.failure.reason)
            return e.failure
        }
    }

    // --- When a copy is required ---

    @Test
    fun freshInstall_requiresNoCopy_andCreatesNoBackupDirectory() {
        assertFalse(backup().runPreOpenCheck())
        assertFalse(backupsRoot.exists())
        assertFalse(databaseFile.exists())
    }

    @Test
    fun currentOrNewerVersion_requiresNoCopy_andLeavesTheFileByteIdentical() {
        installV1Fixture(context, name)
        assertFalse("Version 1 is current for a version-1 app", backup(targetVersion = 1).runPreOpenCheck())
        withRawDatabase(databaseFile) { it.version = 3 }
        val before = databaseFileState(databaseFile)

        assertFalse("A newer file is never copied: Room refuses it", backup(targetVersion = 2).runPreOpenCheck())

        assertFalse(backupsRoot.exists())
        assertDatabaseUnchanged(before, databaseFile)
    }

    @Test
    fun version1File_isCopiedCompleteAndVerified_andTheLiveFileStaysByteIdentical() {
        installV1Fixture(context, name)
        val before = databaseFileState(databaseFile)

        assertTrue(backup().runPreOpenCheck())

        assertEquals(listOf("0001-v1-to-v2"), entries())
        val copy = File(copyDir("0001-v1-to-v2"), name)
        assertArrayEquals("The copy holds exactly the v1 bytes", before.main, copy.readBytes())
        assertEquals(1, readOnlyUserVersion(copy))
        assertEquals(5, receiptCount(copy))
        assertEquals(9, pageCount(copy))
        assertDatabaseUnchanged(before, databaseFile)
        assertEquals(1, readOnlyUserVersion(databaseFile))
    }

    @Test
    fun version0File_isCopiedWithItsVersionInTheLabel() {
        // A file Room never finished creating: user_version 0 and no tables.
        databaseFile.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(databaseFile, null).close()

        assertTrue(backup().runPreOpenCheck())

        assertEquals(listOf("0001-v0-to-v2"), entries())
    }

    @Test
    fun latestRowsOnlyInTheWriteAheadLog_areInTheCopy() {
        // As a killed process leaves it: committed rows in the WAL, never checkpointed into the main file.
        installV1FixtureWithWalOnlyReceipt(context, name)
        assertTrue("The test needs WAL content", File(databaseFile.path + "-wal").length() > 0)
        val before = databaseFileState(databaseFile)

        assertTrue(backup().runPreOpenCheck())

        val dir = copyDir("0001-v1-to-v2")
        assertArrayEquals(before.wal, File(dir, "$name-wal").readBytes())
        assertEquals("The WAL-only receipt is in the copy", 6, receiptCount(File(dir, name)))
        assertEquals(
            1L,
            readOnlyLong(File(dir, name), "SELECT COUNT(*) FROM receipts WHERE note = 'WAL only'"),
        )
        assertDatabaseUnchanged(before, databaseFile)
    }

    @Test
    fun corruptFile_isCopiedByItsBytesOnly_asUnknown_andKeptByteIdentical() {
        installV1Fixture(context, name)
        corruptTheHeader()
        val before = databaseFileState(databaseFile)

        assertTrue(backup().runPreOpenCheck())

        assertEquals(listOf("0001-unknown-to-v2"), entries())
        assertArrayEquals(before.main, File(copyDir("0001-unknown-to-v2"), name).readBytes())
        assertTrue(databaseFile.isFile)
        assertDatabaseUnchanged(before, databaseFile)
    }

    // --- Unchanged files and retention ---

    @Test
    fun unchangedFile_isNotCopiedAgain_butStillCountsAsRequired() {
        installV1Fixture(context, name)
        assertTrue(backup().runPreOpenCheck())

        assertTrue("A copy is still required: the file is not at the current version", backup().runPreOpenCheck())

        assertEquals(listOf("0001-v1-to-v2"), entries())
    }

    @Test
    fun theIdentityCheckIgnoresShmAndAnEmptyWal_onBothSides() {
        installV1Fixture(context, name)
        assertTrue(backup().runPreOpenCheck())
        // Read-only opens create these next to the live file and inside the copy; they hold no data.
        val copy = copyDir("0001-v1-to-v2")
        File(copy, "$name-shm").writeBytes(ByteArray(32_768) { 7 })
        File(copy, "$name-wal").writeBytes(ByteArray(0))
        File(databaseFile.path + "-wal").writeBytes(ByteArray(0))
        readOnlyUserVersion(databaseFile)

        assertTrue(backup().runPreOpenCheck())

        assertEquals(listOf("0001-v1-to-v2"), entries())
    }

    @Test
    fun aCorruptFileOnThreeStarts_makesOneCopy_andNeverTouchesAnEarlierUpgradesCopy() {
        // The copy taken before an earlier, successful upgrade.
        installV1Fixture(context, name)
        assertTrue(backup().runPreOpenCheck())
        val earlier = File(copyDir("0001-v1-to-v2"), name).readBytes()
        corruptTheHeader()

        repeat(3) { assertTrue(backup().runPreOpenCheck()) }

        assertEquals(listOf("0001-v1-to-v2", "0002-unknown-to-v2"), entries())
        assertArrayEquals(earlier, File(copyDir("0001-v1-to-v2"), name).readBytes())
    }

    @Test
    fun aFourthCopyOfOneLabel_removesOnlyTheOldestOfThatLabel() {
        installV1Fixture(context, name)
        // Another label's copy, older than all of them: never pruned because of this label.
        copyDir("0001-unknown-to-v2").mkdirs()
        File(copyDir("0001-unknown-to-v2"), name).writeBytes(byteArrayOf(1, 2, 3))
        val uuids = listOf(
            "10000000-0000-4000-8000-000000000001",
            "10000000-0000-4000-8000-000000000002",
            "10000000-0000-4000-8000-000000000003",
        )
        assertTrue(backup().runPreOpenCheck())
        uuids.forEach { uuid ->
            addRawReceipt(uuid)
            assertTrue(backup().runPreOpenCheck())
        }

        assertEquals(
            listOf("0001-unknown-to-v2", "0003-v1-to-v2", "0004-v1-to-v2", "0005-v1-to-v2"),
            entries(),
        )
        assertEquals(8, receiptCount(File(copyDir("0005-v1-to-v2"), name)))
        assertArrayEquals(byteArrayOf(1, 2, 3), File(copyDir("0001-unknown-to-v2"), name).readBytes())
    }

    @Test
    fun aLeftoverPartialCopy_isDeleted_andTheNewCopyIsNumberedAfterIt() {
        installV1Fixture(context, name)
        val leftover = copyDir("0004-v1-to-v2.partial").apply { mkdirs() }
        File(leftover, name).writeBytes(byteArrayOf(1))
        // Entries with any other name are never touched.
        val foreign = File(backupsRoot, "notes.txt").apply { writeText("keep") }

        assertTrue(backup().runPreOpenCheck())

        assertEquals(listOf("0005-v1-to-v2", "notes.txt"), entries())
        assertEquals("keep", foreign.readText())
    }

    @Test
    fun aSymbolicLinkInsideDbBackups_isDeletedAsALink_andItsTargetSurvives() {
        installV1Fixture(context, name)
        val outside = File(context.filesDir, "elsewhere/keep.bin").apply {
            parentFile!!.mkdirs()
            writeBytes(byteArrayOf(4, 2))
        }
        val leftover = copyDir("0001-v1-to-v2.partial").apply { mkdirs() }
        Files.createSymbolicLink(File(leftover, "link-to-dir").toPath(), outside.parentFile!!.toPath())
        Files.createSymbolicLink(File(leftover, "link-to-file").toPath(), outside.toPath())

        assertTrue(backup().runPreOpenCheck())

        assertFalse(Files.exists(leftover.toPath(), LinkOption.NOFOLLOW_LINKS))
        assertEquals(listOf("0002-v1-to-v2"), entries())
        assertArrayEquals("A link's target must survive", byteArrayOf(4, 2), outside.readBytes())
    }

    // --- Failures: the live file stays byte-identical, and no complete copy is left from the attempt ---

    private fun assertFailedCleanly(before: DatabaseFileState) {
        assertDatabaseUnchanged(before, databaseFile)
        assertEquals(1, readOnlyUserVersion(databaseFile))
        assertEquals("No copy may be left from the failed attempt", emptyList<String>(), entries())
    }

    @Test
    fun copyThrows_isCopyIo() {
        installV1Fixture(context, name)
        val before = databaseFileState(databaseFile)

        assertFails(
            DatabaseBackupFailure.Reason.COPY_IO,
            backup(copyFile = { _, to -> to.writeBytes(byteArrayOf(1)); throw IOException("forced copy failure") }),
        )

        assertFailedCleanly(before)
    }

    @Test
    fun aCopyWithDifferentBytes_isCopyHash() {
        installV1Fixture(context, name)
        val before = databaseFileState(databaseFile)

        assertFails(
            DatabaseBackupFailure.Reason.COPY_HASH,
            backup(copyFile = { from, to -> to.writeBytes(from.readBytes().copyOf(from.length().toInt() - 1)) }),
        )

        assertFailedCleanly(before)
    }

    @Test
    fun aReopenedCopyWithADifferentCount_isCopyCheck() {
        installV1Fixture(context, name)
        val before = databaseFileState(databaseFile)
        val lying: (File, Int) -> DatabaseInfo = { file, below ->
            val real = DatabaseBackup.readDatabaseInfo(file, below)
            if (file.path.startsWith(backupsRoot.path)) real.copy(receiptCount = real.receiptCount!! - 1) else real
        }

        assertFails(DatabaseBackupFailure.Reason.COPY_CHECK, backup(readInfo = lying))

        assertFailedCleanly(before)
    }

    @Test
    fun notEnoughSpace_isNoSpaceWithTheMissingAmount_andWritesNothing() {
        installV1Fixture(context, name)
        val before = databaseFileState(databaseFile)
        val needed = databaseFile.length() + DatabaseBackup.HEADROOM_BYTES

        val failure = assertFails(DatabaseBackupFailure.Reason.NO_SPACE, backup(usableSpace = { needed - 1234 }))

        assertEquals(1234L, failure.missingBytes)
        assertFailedCleanly(before)
    }

    /** A directory sync that fails for [failing] (chosen when the sync happens) and works for every other directory. */
    private fun failingSyncOf(failing: () -> File): (File) -> Unit = { dir ->
        if (dir.canonicalPath == failing().canonicalPath) throw IOException("forced sync failure of $dir")
        FileTrees.syncDirectoryOrThrow(dir)
    }

    @Test
    fun aFailedSyncOfTheCopysDirectory_isCopyIo_andLeavesNoCompleteCopy() {
        installV1Fixture(context, name)
        val before = databaseFileState(databaseFile)
        val partial = File(backupsRoot, "0001-v1-to-v2.partial")

        assertFails(DatabaseBackupFailure.Reason.COPY_IO, backup(syncDirectory = failingSyncOf { partial }))

        assertFailedCleanly(before)
    }

    @Test
    fun aFailedSyncAfterTheRename_isCopyIo_andRemovesTheRenamedCopy() {
        installV1Fixture(context, name)
        val before = databaseFileState(databaseFile)
        backupsRoot.mkdirs()

        assertFails(DatabaseBackupFailure.Reason.COPY_IO, backup(syncDirectory = failingSyncOf { backupsRoot }))

        assertFailedCleanly(before)
        // The next start (without the failure) makes the copy again.
        assertTrue(backup().runPreOpenCheck())
        assertEquals(listOf("0001-v1-to-v2"), entries())
    }

    @Test
    fun aFailedSyncOfTheParentWhenDbBackupsIsCreated_isCopyIo() {
        installV1Fixture(context, name)
        val before = databaseFileState(databaseFile)

        assertFails(DatabaseBackupFailure.Reason.COPY_IO, backup(syncDirectory = failingSyncOf { context.filesDir }))

        assertFailedCleanly(before)
    }

    @Test
    fun anUnexpectedError_isCopyOther() {
        installV1Fixture(context, name)
        val before = databaseFileState(databaseFile)

        assertFails(
            DatabaseBackupFailure.Reason.COPY_OTHER,
            backup(sha256 = { throw IllegalStateException("forced unexpected failure") }),
        )

        assertFailedCleanly(before)
    }

    @Test
    fun afterAFailure_theNextStartWithoutItMakesTheCopy() {
        installV1Fixture(context, name)
        assertFails(DatabaseBackupFailure.Reason.NO_SPACE, backup(usableSpace = { 0 }))

        assertTrue(backup().runPreOpenCheck())

        assertEquals(listOf("0001-v1-to-v2"), entries())
    }
}
