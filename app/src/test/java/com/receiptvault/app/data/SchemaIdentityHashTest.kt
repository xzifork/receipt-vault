package com.receiptvault.app.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins Room's identity hash of every released schema version. A released version's shape is frozen
 * (docs/CONSTRAINTS.md, rule 8): changing an entity without a new database version regenerates that version's JSON with
 * a different hash, and this test fails.
 *
 * When a new schema version is added, pin its hash here in the same PR, together with its Migration and
 * migration test.
 */
class SchemaIdentityHashTest {

    private val pinnedIdentityHashes = mapOf(
        1 to "dfe86b19d08ac0097f4527aa44e92018",
        // Version 2: updated_at and deleted_at (MIGRATION_1_2).
        2 to "8ec59d8e5c6611697066f4a368c67cc9",
        // Version 3: the pages' ocr_status, ocr_text and ocr_attempts (MIGRATION_2_3).
        3 to "46f68c363349f4b920255a05f98bafb0",
        // Version 4: the shop name, date and total of each receipt, found and typed (MIGRATION_3_4).
        4 to "75810d719630d89246fa3596f35b556e",
        // Version 5: the reading that made each page's text and how sure it is, ocr_version and ocr_confidences (MIGRATION_4_5).
        5 to "7c81b3abff7638baf8633951f81225fe",
    )

    // Unit tests run with the module directory (app/) as the working directory.
    private val schemaDir = File("schemas/com.receiptvault.app.data.ReceiptDatabase")

    @Test
    fun everyExportedSchemaVersionKeepsItsPinnedIdentityHash() {
        val exported = schemaDir.listFiles { file -> file.name.endsWith(".json") }.orEmpty()
            .associate { it.nameWithoutExtension.toInt() to identityHash(it) }
        assertTrue("No exported schemas found in ${schemaDir.absolutePath}", exported.isNotEmpty())

        assertEquals(
            "Every exported schema version must be pinned here, and every pinned version must still be exported",
            pinnedIdentityHashes.keys,
            exported.keys,
        )
        for ((version, pinned) in pinnedIdentityHashes) {
            assertEquals(
                "Schema version $version changed. Released versions are frozen: bump the database version and " +
                    "add a Migration plus a migration test instead.",
                pinned,
                exported[version],
            )
        }
    }

    private fun identityHash(schemaJson: File): String {
        val match = Regex("\"identityHash\"\\s*:\\s*\"([0-9a-f]+)\"").find(schemaJson.readText())
        return checkNotNull(match) { "No identityHash in $schemaJson" }.groupValues[1]
    }
}
