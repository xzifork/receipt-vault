package com.receiptvault.app.data.archive

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.ReceiptDatabase
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every column of every entity in the current schema (`ReceiptDatabase.VERSION`, read from the committed schema JSON)
 * has a decided archive treatment in [ArchiveFormat.COLUMN_MAPPING] (docs/plans/step-4-zip-export-restore.md, section
 * 3.3). A later step that adds a column fails here until it decides how backups treat it: export it (with a new
 * `format_version`, an older-version reader and a fixture archive) or record why it is not exported.
 */
@RunWith(AndroidJUnit4::class)
class ArchiveColumnCoverageTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun schemaColumns(): Set<String> {
        val path = "${ReceiptDatabase::class.java.name}/${ReceiptDatabase.VERSION}.json"
        val schema = JSONObject(context.assets.open(path).use { it.readBytes().toString(Charsets.UTF_8) })
        val database = schema.getJSONObject("database")
        assertEquals(ReceiptDatabase.VERSION, database.getInt("version"))
        val entities = database.getJSONArray("entities")
        return buildSet {
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                val fields = entity.getJSONArray("fields")
                for (j in 0 until fields.length()) add("$table.${fields.getJSONObject(j).getString("columnName")}")
            }
        }
    }

    @Test
    fun everySchemaColumnHasAnArchiveMapping() {
        val columns = schemaColumns()
        assertTrue("The schema has no columns?", columns.size >= 13)
        val unmapped = columns - ArchiveFormat.COLUMN_MAPPING.keys
        assertTrue(
            "Columns without a decided archive treatment (add them to ArchiveFormat.COLUMN_MAPPING and update " +
                "export/restore, the format version and the round-trip test): $unmapped",
            unmapped.isEmpty(),
        )
    }

    @Test
    fun theMappingNamesNoColumnThatDoesNotExist() {
        val stale = ArchiveFormat.COLUMN_MAPPING.keys - schemaColumns()
        assertTrue("Mapped columns that are not in the schema: $stale", stale.isEmpty())
    }
}
