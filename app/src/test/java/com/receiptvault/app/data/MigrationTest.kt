package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import androidx.room.migration.Migration
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.receiptvault.app.testutil.V1_IDENTITY_HASH
import com.receiptvault.app.testutil.allPages
import com.receiptvault.app.testutil.allReceipts
import com.receiptvault.app.testutil.installV1Fixture
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.readOnlyColumns
import com.receiptvault.app.testutil.readOnlyRows
import com.receiptvault.app.testutil.readOnlyString
import com.receiptvault.app.testutil.readOnlyUserVersion
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Database upgrades never lose data (docs/CONSTRAINTS.md, rule 8): every migration keeps every row with every value,
 * the result matches the exported schema, and a failing migration leaves the old file untouched (with its safety copy
 * beside it).
 *
 * Every later schema change adds its migration here, and its migration test asserts that `deleted_at` is unchanged
 * for every row, NULL included.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class MigrationTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "migration_test.db"
    private val databaseFile: File get() = context.getDatabasePath(name)
    private val backupsRoot: File get() = File(context.filesDir, DatabaseBackup.BACKUPS_DIR)

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), ReceiptDatabase::class.java)

    @Before
    fun setUp() {
        backupsRoot.deleteRecursively()
    }

    // --- Version 1 from 1.json, with realistic rows ---

    /**
     * Version-1 rows as they would be stored (the two version-2 columns hold the values the migration must give them).
     * Id 3 never existed (a gap); id 5 was the highest id and is deleted, so only sqlite_sequence remembers it.
     */
    private val v1Receipts = listOf(
        // A scan without a note (NULL).
        ReceiptEntity(1, "11111111-aaaa-4aaa-8aaa-111111111111", 1795767000000, 60, 1795767000000, "scan", null, 1795767000000),
        // An import whose photo time (UTC-5) differs from its import time, with a multi-line, non-ASCII note.
        ReceiptEntity(
            2, "22222222-bbbb-4bbb-8bbb-222222222222", 1793661725000, -300, 1795180500137, "import",
            "Lunch\nwith the team — Café Ünal, 2× ☕\n", 1795180500137,
        ),
        // A receipt without pages.
        ReceiptEntity(4, "44444444-dddd-4ddd-8ddd-444444444444", 1795000000000, 330, 1795000000000, "scan", "No pages", 1795000000000),
    )

    /** Receipt 2's three pages were inserted out of order. */
    private val v1Pages = listOf(
        ReceiptPageEntity(1, 1, 0, "a1111111-1111-4111-8111-111111111111.jpg"),
        ReceiptPageEntity(2, 2, 2, "a2222222-2222-4222-8222-222222222222.png"),
        ReceiptPageEntity(3, 2, 0, "a3333333-3333-4333-8333-333333333333.jpg"),
        ReceiptPageEntity(4, 2, 1, "a4444444-4444-4444-8444-444444444444.heic"),
    )

    private fun insertV1(db: SupportSQLiteDatabase, receipt: ReceiptEntity) = db.execSQL(
        "INSERT INTO receipts (id, uuid, captured_at, captured_utc_offset_min, added_at, source, note) " +
            "VALUES (?, ?, ?, ?, ?, ?, ?)",
        arrayOf<Any?>(
            receipt.id, receipt.uuid, receipt.capturedAt, receipt.capturedUtcOffsetMin, receipt.addedAt,
            receipt.source, receipt.note,
        ),
    )

    private fun insertPage(db: SupportSQLiteDatabase, page: ReceiptPageEntity) = db.execSQL(
        "INSERT INTO receipt_pages (id, receipt_id, page_index, file_name) VALUES (?, ?, ?, ?)",
        arrayOf<Any?>(page.id, page.receiptId, page.pageIndex, page.fileName),
    )

    /** A version-1 file built from 1.json, holding [v1Receipts] and [v1Pages], closed. */
    private fun createVersion1() {
        helper.createDatabase(name, 1).apply {
            v1Receipts.forEach { insertV1(this, it) }
            v1Pages.forEach { insertPage(this, it) }
            // The highest id ever used, then deleted (with its page).
            insertV1(this, ReceiptEntity(5, "55555555-eeee-4eee-8eee-555555555555", 1796000000000, 0, 1796000000000, "scan", null, 0))
            insertPage(this, ReceiptPageEntity(5, 5, 0, "a5555555-5555-4555-8555-555555555555.jpg"))
            execSQL("DELETE FROM receipt_pages WHERE receipt_id = 5")
            execSQL("DELETE FROM receipts WHERE id = 5")
            close()
        }
    }

    private fun SupportSQLiteDatabase.receiptRows(): List<ReceiptEntity> =
        query(
            "SELECT id, uuid, captured_at, captured_utc_offset_min, added_at, source, note, updated_at, deleted_at " +
                "FROM receipts ORDER BY id",
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        ReceiptEntity(
                            c.getLong(0), c.getString(1), c.getLong(2), c.getInt(3), c.getLong(4), c.getString(5),
                            if (c.isNull(6)) null else c.getString(6), c.getLong(7), if (c.isNull(8)) null else c.getLong(8),
                        ),
                    )
                }
            }
        }

    private fun SupportSQLiteDatabase.pageRows(): List<ReceiptPageEntity> =
        query("SELECT id, receipt_id, page_index, file_name FROM receipt_pages ORDER BY id").use { c ->
            buildList { while (c.moveToNext()) add(ReceiptPageEntity(c.getLong(0), c.getLong(1), c.getInt(2), c.getString(3))) }
        }

    private fun SupportSQLiteDatabase.sequenceOf(table: String): Long =
        query("SELECT seq FROM sqlite_sequence WHERE name = ?", arrayOf(table)).use { it.moveToFirst(); it.getLong(0) }

    @Test
    fun version1To2_keepsEveryValue_backfillsUpdatedAt_andLeavesEveryReceiptOutOfTheTrash() {
        createVersion1()

        // Validates tables, indices, foreign keys and the default value against 2.json.
        val db = helper.runMigrationsAndValidate(name, 2, true, ReceiptDatabase.MIGRATION_1_2)

        // Every version-1 column unchanged, updated_at == added_at, deleted_at NULL: exactly v1Receipts.
        assertEquals(v1Receipts, db.receiptRows())
        v1Receipts.forEach { assertEquals(it.addedAt, it.updatedAt) }
        assertEquals(v1Pages, db.pageRows())
        assertEquals("sqlite_sequence still remembers the deleted highest id", 5L, db.sequenceOf("receipts"))
        db.close()
    }

    @Test
    fun version1To3_keepsEveryValue_andMakesEveryPagePending() {
        createVersion1()

        // Validates tables, indices, foreign keys and the default values against 3.json.
        val db = helper.runMigrationsAndValidate(name, 3, true, ReceiptDatabase.MIGRATION_1_2, ReceiptDatabase.MIGRATION_2_3)

        assertEquals(v1Receipts, db.receiptRows())
        assertEquals(v1Pages, db.pageRows())
        assertEquals(List(v1Pages.size) { listOf<Any?>(OcrStatus.PENDING, null, 0L) }, db.ocrColumns())
        assertEquals("sqlite_sequence still remembers the deleted highest id", 5L, db.sequenceOf("receipts"))
        db.close()

        // The real database opens the migrated file (Room checks the identity hash) and brings it to the current version.
        val database = ReceiptDatabase.build(context, name)
        helper.closeWhenFinished(database)
        val dao = database.receiptDao()
        val list = runBlocking { dao.observeReceiptList().first() }
        assertEquals(listOf(1L, 2L, 4L), list.map { it.id })
        assertEquals(listOf(1, 3, 0), list.map { it.pageCount })
        assertEquals("a3333333-3333-4333-8333-333333333333.jpg", list.single { it.id == 2L }.thumbnailFileName)
        assertEquals(v1Receipts, database.allReceipts())
        assertEquals(v1Pages, database.allPages())
        assertEquals("No receipt is in the trash", emptyList<ReceiptListItem>(), runBlocking { dao.observeTrash().first() })
        assertTrue("The version-3 file was copied first", File(backupsRoot, "0001-v3-to-v${ReceiptDatabase.VERSION}/$name").isFile)

        // A receipt inserted after the migration gets an id above the highest ever used, not above the highest left.
        val newId = runBlocking {
            dao.insertReceiptWithPages(
                ReceiptEntity(
                    uuid = "66666666-ffff-4fff-8fff-666666666666", capturedAt = 1, capturedUtcOffsetMin = 0,
                    addedAt = 1, source = ReceiptSource.SCAN, updatedAt = 1,
                ),
                listOf("a6666666-6666-4666-8666-666666666666.jpg"),
            )
        }
        assertEquals(6L, newId)

        // ON DELETE CASCADE still works.
        database.openHelper.writableDatabase.execSQL("DELETE FROM receipts WHERE id = 2")
        assertEquals(emptyList<ReceiptPageEntity>(), database.pagesOfReceipt(2))
    }

    // --- Version 2 from 2.json, with realistic rows ---

    /** Version-2 rows: notes edited later (updated_at after added_at), one in the trash, one without pages. */
    private val v2Receipts = listOf(
        ReceiptEntity(1, "11111111-aaaa-4aaa-8aaa-111111111111", 1795767000000, 60, 1795767000000, "scan", null, 1795767000000),
        ReceiptEntity(
            2, "22222222-bbbb-4bbb-8bbb-222222222222", 1793661725000, -300, 1795180500137, "import",
            "Lunch\nwith the team — Café Ünal, 2× ☕\n", 1795999000123, deletedAt = 1796100000456,
        ),
        ReceiptEntity(4, "44444444-dddd-4ddd-8ddd-444444444444", 1795000000000, 330, 1795000000000, "scan", "No pages", 1795000000777),
    )

    private fun insertV2(db: SupportSQLiteDatabase, receipt: ReceiptEntity) = db.execSQL(
        "INSERT INTO receipts (id, uuid, captured_at, captured_utc_offset_min, added_at, source, note, updated_at, " +
            "deleted_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
        arrayOf<Any?>(
            receipt.id, receipt.uuid, receipt.capturedAt, receipt.capturedUtcOffsetMin, receipt.addedAt,
            receipt.source, receipt.note, receipt.updatedAt, receipt.deletedAt,
        ),
    )

    /** Every page's (ocr_status, ocr_text, ocr_attempts), in id order. */
    private fun SupportSQLiteDatabase.ocrColumns(): List<List<Any?>> =
        query("SELECT ocr_status, ocr_text, ocr_attempts FROM receipt_pages ORDER BY id").use { c ->
            buildList { while (c.moveToNext()) add(listOf(c.getString(0), if (c.isNull(1)) null else c.getString(1), c.getLong(2))) }
        }

    @Test
    fun version2To3_keepsEveryValue_andMakesEveryPagePending() {
        helper.createDatabase(name, 2).apply {
            v2Receipts.forEach { insertV2(this, it) }
            v1Pages.forEach { insertPage(this, it) }
            close()
        }

        // Validates tables, indices, foreign keys and the default values against 3.json.
        val db = helper.runMigrationsAndValidate(name, 3, true, ReceiptDatabase.MIGRATION_2_3)

        // Every receipt column unchanged, updated_at and deleted_at (NULL and set) included; every page column too.
        assertEquals(v2Receipts, db.receiptRows())
        assertEquals(v1Pages, db.pageRows())
        assertEquals(List(v1Pages.size) { listOf<Any?>(OcrStatus.PENDING, null, 0L) }, db.ocrColumns())
        db.close()

        // The real database brings it to the current version; the trash and the list are as before.
        val database = ReceiptDatabase.build(context, name)
        helper.closeWhenFinished(database)
        assertEquals(v2Receipts, database.allReceipts())
        assertEquals(v1Pages, database.allPages())
        val dao = database.receiptDao()
        assertEquals(listOf(2L), runBlocking { dao.observeTrash().first() }.map { it.id })
        assertEquals(listOf(1L, 4L), runBlocking { dao.observeReceiptList().first() }.map { it.id })
        // Every page is read once: the newest receipt first, trash included.
        assertEquals(1L, runBlocking { dao.nextPageToRead(emptyList()) }?.id)
        assertTrue("The version-3 file was copied first", File(backupsRoot, "0001-v3-to-v${ReceiptDatabase.VERSION}/$name").isFile)
    }

    // --- Version 3 from 3.json, with realistic rows ---

    /** Every value of the version-4 columns of every receipt, in id order. */
    private fun SupportSQLiteDatabase.valueColumns(): List<List<Any?>> = query(
        "SELECT extracted_merchant, extracted_date, extracted_total, extracted_sign, extracted_date_unsure, " +
            "extracted_total_unsure, extraction_version, manual_merchant, manual_date, manual_total, manual_sign, " +
            "manual_currency, assumed_currency FROM receipts ORDER BY id",
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(List(c.columnCount) { if (c.isNull(it)) null else if (it in 4..6) c.getLong(it) else c.getString(it) })
        }
    }

    @Test
    fun version3To4_keepsEveryValue_andLeavesEveryReceiptToTheRules() {
        // Read, failed and pending pages.
        val ocr = listOf(
            listOf<Any?>("done", "CITY HARDWARE\nTOTAL\t$42.85", 1L),
            listOf<Any?>("failed", null, 3L),
            listOf<Any?>("pending", null, 2L),
            listOf<Any?>("done", "", 1L),
        )
        helper.createDatabase(name, 3).apply {
            v2Receipts.forEach { insertV2(this, it) }
            v1Pages.forEach { insertPage(this, it) }
            ocr.forEachIndexed { i, (status, text, attempts) ->
                execSQL(
                    "UPDATE receipt_pages SET ocr_status = ?, ocr_text = ?, ocr_attempts = ? WHERE id = ?",
                    arrayOf<Any?>(status, text, attempts, i + 1),
                )
            }
            close()
        }

        // Validates tables, indices, foreign keys and the default values against 4.json.
        val db = helper.runMigrationsAndValidate(name, 4, true, ReceiptDatabase.MIGRATION_3_4)

        // Every receipt column unchanged, updated_at and deleted_at (NULL and set) included; every page column too.
        assertEquals(v2Receipts, db.receiptRows())
        assertEquals(v1Pages, db.pageRows())
        assertEquals(ocr, db.ocrColumns())
        // No value yet, and the rules have not run on any receipt.
        val empty = listOf<Any?>(null, null, null, null, 0L, 0L, 0L, null, null, null, null, null, null)
        assertEquals(List(v2Receipts.size) { empty }, db.valueColumns())
        db.close()

        val database = ReceiptDatabase.build(context, name)
        helper.closeWhenFinished(database)
        assertEquals(v2Receipts, database.allReceipts())
        assertTrue("The version-4 file was copied first", File(backupsRoot, "0001-v4-to-v${ReceiptDatabase.VERSION}/$name").isFile)
        // Receipt 4 has no pages, so nothing to wait for; 1's page is read; 2 still has a pending one.
        assertEquals(1L, runBlocking { database.receiptDao().nextReceiptToExtract(1) }?.receipt?.id)
    }

    // --- Version 4 from 4.json, with realistic rows ---

    @Test
    fun version4To5_keepsEveryValue_andLeavesEveryPageToBeReadAgain() {
        // Read (on its last attempt), failed, pending, and read without text.
        val ocr = listOf(
            listOf<Any?>("done", "CITY HARDWARE\nTOTAL\t$42.85", 3L),
            listOf<Any?>("failed", null, 3L),
            listOf<Any?>("pending", null, 2L),
            listOf<Any?>("done", "", 1L),
        )
        // Found and typed values, one receipt with none.
        val values = listOf(
            listOf<Any?>("CITY HARDWARE", "2026-11-28", "42.85", "$", 1L, 1L, 4L, "My shop", "", "40", null, "EUR", null),
            listOf<Any?>("BIGMART", null, null, null, 0L, 0L, 4L, null, null, null, "$", null, "USD"),
            listOf<Any?>(null, null, null, null, 0L, 0L, 0L, null, null, null, null, null, null),
        )
        helper.createDatabase(name, 4).apply {
            v2Receipts.forEach { insertV2(this, it) }
            v1Pages.forEach { insertPage(this, it) }
            ocr.forEachIndexed { i, page ->
                execSQL(
                    "UPDATE receipt_pages SET ocr_status = ?, ocr_text = ?, ocr_attempts = ? WHERE id = ?",
                    (page + (i + 1)).toTypedArray(),
                )
            }
            v2Receipts.zip(values).forEach { (receipt, row) ->
                execSQL(
                    "UPDATE receipts SET extracted_merchant = ?, extracted_date = ?, extracted_total = ?, extracted_sign = ?, " +
                        "extracted_date_unsure = ?, extracted_total_unsure = ?, extraction_version = ?, manual_merchant = ?, " +
                        "manual_date = ?, manual_total = ?, manual_sign = ?, manual_currency = ?, assumed_currency = ? WHERE id = ?",
                    (row + receipt.id).toTypedArray(),
                )
            }
            close()
        }

        // Validates tables, indices, foreign keys and the default values against 5.json.
        val db = helper.runMigrationsAndValidate(name, 5, true, ReceiptDatabase.MIGRATION_4_5)

        // Every receipt column unchanged, updated_at and deleted_at (NULL and set) included; every page column too, but the
        // attempts of the pages that were read or failed.
        assertEquals(v2Receipts, db.receiptRows())
        assertEquals(values, db.valueColumns())
        assertEquals(v1Pages, db.pageRows())
        assertEquals(ocr.map { (status, text, attempts) -> listOf(status, text, if (status == "pending") attempts else 0L) }, db.ocrColumns())
        db.close()

        val database = ReceiptDatabase.build(context, name)
        helper.closeWhenFinished(database)
        assertEquals(List(v1Pages.size) { 0 to null }, database.allPages().map { it.ocrVersion to it.ocrConfidences })
        assertTrue("No copy is needed for a file already at version 5", !backupsRoot.exists())
        // The pending page first, then those that were read or failed, the newest receipt's before.
        val dao = database.receiptDao()
        val toRead = buildList { while (true) add((runBlocking { dao.nextPageToRead(this@buildList) } ?: break).id) }
        assertEquals(listOf(3L, 1L, 4L, 2L), toRead)
    }

    @Test
    fun everyExportedVersion_migratesToTheCurrentOne() {
        for (version in 1 until ReceiptDatabase.VERSION) {
            val chainName = "chain_from_v$version.db"
            helper.createDatabase(chainName, version).apply {
                // From version 2 on, a saved receipt's updated_at is its added_at.
                execSQL(
                    if (version == 1) {
                        "INSERT INTO receipts (uuid, captured_at, captured_utc_offset_min, added_at, source) " +
                            "VALUES ('77777777-aaaa-4aaa-8aaa-777777777777', 10, 0, 20, 'scan')"
                    } else {
                        "INSERT INTO receipts (uuid, captured_at, captured_utc_offset_min, added_at, source, updated_at) " +
                            "VALUES ('77777777-aaaa-4aaa-8aaa-777777777777', 10, 0, 20, 'scan', 20)"
                    },
                )
                if (version >= 2) {
                    execSQL(
                        "INSERT INTO receipts (uuid, captured_at, captured_utc_offset_min, added_at, source, updated_at, deleted_at, note) " +
                            "VALUES ('88888888-aaaa-4aaa-8aaa-888888888888', 10, 0, 20, 'scan', 25, 30, 'In the trash')",
                    )
                }
                close()
            }
            val db = helper.runMigrationsAndValidate(chainName, ReceiptDatabase.VERSION, true, *ReceiptDatabase.MIGRATIONS)
            val rows = db.receiptRows()
            assertEquals(if (version >= 2) 2 else 1, rows.size)
            val row = rows.first()
            assertEquals(20L, row.addedAt)
            assertEquals(20L, row.updatedAt)
            assertEquals(null, row.deletedAt)
            rows.drop(1).forEach { assertEquals(listOf(25L, 30L, "In the trash"), listOf(it.updatedAt, it.deletedAt, it.note)) }
            db.close()
        }
    }

    @Test
    fun version1Json_stillValidatesOnItsOwn() {
        helper.createDatabase("v1_only.db", 1).close()
        helper.runMigrationsAndValidate("v1_only.db", 1, true).close()
    }

    // --- A failing migration leaves version 1 untouched, with its safety copy ---

    private val v1Columns =
        listOf("id", "uuid", "captured_at", "captured_utc_offset_min", "added_at", "source", "note")

    private fun v1RowsOf(file: File): List<List<Any?>> = readOnlyRows(
        file,
        "SELECT id, uuid, captured_at, captured_utc_offset_min, added_at, source, note FROM receipts ORDER BY id",
    )

    private val expectedV1Rows = v1Receipts.map {
        listOf<Any?>(it.id, it.uuid, it.capturedAt, it.capturedUtcOffsetMin.toLong(), it.addedAt, it.source, it.note)
    }

    private fun assertStillVersion1WithACompleteCopy() {
        assertEquals(1, readOnlyUserVersion(databaseFile))
        assertEquals(v1Columns, readOnlyColumns(databaseFile, "receipts"))
        assertEquals(expectedV1Rows, v1RowsOf(databaseFile))
        assertEquals(4L, readOnlyRows(databaseFile, "SELECT COUNT(*) FROM receipt_pages").single().single())
        val copy = File(backupsRoot, "0001-v1-to-v${ReceiptDatabase.VERSION}/$name")
        assertTrue("The complete copy exists", copy.isFile)
        assertEquals(1, readOnlyUserVersion(copy))
        assertEquals(expectedV1Rows, v1RowsOf(copy))
    }

    @Test
    fun aMigrationThatThrows_failsTheOpen_andLeavesVersion1WithItsRows() {
        createVersion1()
        val throwing = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE receipts ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
                throw IllegalStateException("forced migration failure")
            }
        }
        val database = ReceiptDatabase.build(context, name, migrations = arrayOf(throwing, *ReceiptDatabase.MIGRATIONS.drop(1).toTypedArray()))

        assertThrows(Exception::class.java) { database.openHelper.writableDatabase }
        database.close()

        assertStillVersion1WithACompleteCopy()
    }

    @Test
    fun aMigrationThatFailsRoomsValidation_isRolledBack_andLeavesVersion1WithItsRows() {
        createVersion1()
        val incomplete = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE receipts ADD COLUMN deleted_at INTEGER")
            }
        }
        val database = ReceiptDatabase.build(context, name, migrations = arrayOf(incomplete, *ReceiptDatabase.MIGRATIONS.drop(1).toTypedArray()))

        assertThrows(IllegalStateException::class.java) { database.openHelper.writableDatabase }
        database.close()

        // The ADD COLUMN was rolled back together with everything else.
        assertStillVersion1WithACompleteCopy()
    }

    // --- A real version-1 file made by the version-1 code ---

    /** The rows of app/src/test/resources/databases/v1-from-main.db, plus the values versions 2 to 5 must give them. */
    private val fixtureReceipts = listOf(
        ReceiptEntity(
            1, "497e89be-a9cf-4fc3-8272-a19756cc6305", 1795162500000L, 60, 1795162500000L, "scan",
            "Team lunch\nCafé Ünal — 2× espresso\n\nReceipt №17", 1795162500000L,
        ),
        ReceiptEntity(2, "aee27b81-78f3-40f1-804f-b5fa390b3103", 1793661725000L, -300, 1795180500137L, "import", null, 1795180500137L),
        ReceiptEntity(3, "424c6064-48b7-40c6-8ab3-309da62f9fb8", 1795274100274L, 60, 1795274100274L, "scan", null, 1795274100274L),
        ReceiptEntity(
            4, "f3400f35-9343-4f85-9a72-b4bf4911509d", 1795284900411L, 60, 1795284900411L, "import",
            "Warranty until 2028", 1795284900411L,
        ),
        ReceiptEntity(6, "c7413f99-2e7a-4cf3-87a6-3f464c10585b", 1795461300685L, 60, 1795461300685L, "scan", "Parking", 1795461300685L),
    )

    private val fixturePages = listOf(
        ReceiptPageEntity(1, 1, 0, "f7e51807-add9-48f5-93b3-5f46921df183.jpg"),
        ReceiptPageEntity(2, 2, 0, "48bf6245-646c-4b64-bd7b-fdd486a63bbf.jpg"),
        ReceiptPageEntity(3, 2, 1, "98d7405e-e9b0-4366-b52a-2e70cbe341f8.png"),
        ReceiptPageEntity(4, 3, 0, "10e504c5-d46b-4d90-8f96-7b0b715b2172.jpg"),
        ReceiptPageEntity(5, 3, 1, "bf29655c-2aa0-4d9b-89d3-ffda267316f9.jpg"),
        ReceiptPageEntity(6, 3, 2, "ae24ca83-6039-43fa-88af-740777b06a05.jpg"),
        ReceiptPageEntity(7, 4, 0, "b85330f7-57f8-4be5-9c5d-16b48169d1c1.png"),
        ReceiptPageEntity(9, 6, 0, "5f44ddc2-0fc7-4a2e-bada-0ad5bd979766.jpg"),
        ReceiptPageEntity(10, 6, 1, "1a47a35c-bb83-44d3-97d0-fcedcf36cdb0.jpg"),
    )

    @Test
    fun theVersion1FileFromMain_isUpgradedWithEveryValue_afterItsSafetyCopy() {
        val fixtureName = "fixture_upgrade.db"
        val file = installV1Fixture(context, fixtureName)
        // It really is the released version 1: its version and the identity hash Room wrote for it.
        assertEquals(1, readOnlyUserVersion(file))
        assertEquals(
            V1_IDENTITY_HASH,
            readOnlyString(file, "SELECT identity_hash FROM room_master_table WHERE id = 42"),
        )
        val fixtureBytes = file.readBytes()

        val database = ReceiptDatabase.build(context, fixtureName)
        helper.closeWhenFinished(database)
        assertEquals(ReceiptDatabase.VERSION, database.openHelper.writableDatabase.version)

        assertEquals(fixtureReceipts, database.allReceipts())
        assertEquals(fixturePages, database.allPages())
        val dao = database.receiptDao()
        assertEquals(listOf(6L, 4L, 3L, 2L, 1L), runBlocking { dao.observeReceiptList().first() }.map { it.id })
        assertEquals(emptyList<ReceiptListItem>(), runBlocking { dao.observeTrash().first() })
        // The safety copy holds the version-1 bytes.
        assertArrayEquals(fixtureBytes, File(backupsRoot, "0001-v1-to-v${ReceiptDatabase.VERSION}/$fixtureName").readBytes())
        // Ids continue above the highest ever used (7, deleted before the fixture was saved).
        val newId = runBlocking {
            dao.insertReceiptWithPages(
                ReceiptEntity(
                    uuid = "88888888-aaaa-4aaa-8aaa-888888888888", capturedAt = 1, capturedUtcOffsetMin = 0,
                    addedAt = 1, source = ReceiptSource.SCAN, updatedAt = 1,
                ),
                listOf("a8888888-8888-4888-8888-888888888888.jpg"),
            )
        }
        assertEquals(8L, newId)
    }
}
