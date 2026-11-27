package com.receiptvault.app.data

import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.pagesOfReceipt
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The committed schema JSON (app/schemas/) matches the entities, and a database created from it opens with the
 * real [ReceiptDatabase] without losing rows. This is also the harness for future migration tests: each schema
 * version bump adds a test here that creates the old version, inserts rows, runs the migration with
 * [MigrationTestHelper.runMigrationsAndValidate] and checks every value (CLAUDE.md, hard constraint 8).
 */
@RunWith(AndroidJUnit4::class)
class DatabaseSchemaTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val databaseName = "schema_test.db"

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), ReceiptDatabase::class.java)

    @Test
    fun version1FromSchemaJsonOpensWithRealDatabaseAndKeepsRows() = runTest {
        helper.createDatabase(databaseName, 1).apply {
            // An import of an older photo: added_at differs from captured_at, so a mix-up of the two would show.
            execSQL(
                "INSERT INTO receipts (id, uuid, captured_at, captured_utc_offset_min, added_at, source, note) " +
                    "VALUES (7, '3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69', 1795767000000, -300, 1795770600000, " +
                    "'import', 'lunch')",
            )
            // Inserted out of order: the list must still use page_index 0 as the thumbnail.
            execSQL(
                "INSERT INTO receipt_pages (receipt_id, page_index, file_name) " +
                    "VALUES (7, 1, '11111111-1111-4111-8111-111111111111.jpg')",
            )
            execSQL(
                "INSERT INTO receipt_pages (receipt_id, page_index, file_name) " +
                    "VALUES (7, 0, '00000000-0000-4000-8000-000000000000.jpg')",
            )
            close()
        }
        // Validates the on-disk tables, indices and foreign keys against 1.json.
        helper.runMigrationsAndValidate(databaseName, 1, true).close()

        // Room checks the identity hash written from 1.json against the compiled entities when it opens.
        val database = ReceiptDatabase.build(context, databaseName)
        helper.closeWhenFinished(database)
        val item = database.receiptDao().observeReceiptList().first().single()
        assertEquals(
            ReceiptListItem(
                id = 7,
                uuid = "3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69",
                capturedAt = 1795767000000,
                capturedUtcOffsetMin = -300,
                source = "import",
                note = "lunch",
                thumbnailFileName = "00000000-0000-4000-8000-000000000000.jpg",
                pageCount = 2,
            ),
            item,
        )
        assertEquals(
            ReceiptEntity(
                id = 7,
                uuid = "3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69",
                capturedAt = 1795767000000,
                capturedUtcOffsetMin = -300,
                addedAt = 1795770600000,
                source = "import",
                note = "lunch",
            ),
            database.findReceiptByUuid("3f2c8a9e-5b1d-4c7e-9a0f-1e2d3c4b5a69"),
        )

        // Room turns foreign keys on, so deleting a receipt deletes its page rows (ON DELETE CASCADE).
        database.openHelper.writableDatabase.execSQL("DELETE FROM receipts WHERE id = 7")
        assertEquals(emptyList<ReceiptPageEntity>(), database.pagesOfReceipt(7))
    }
}
