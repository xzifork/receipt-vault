package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pngBytes
import java.time.Duration
import java.time.Instant
import java.util.zip.ZipFile
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * docs/CONSTRAINTS.md, rule 11: stored values are explicit strings, never code names. A receipt's source is stored as
 * exactly `scan` or `import` in the database and in the backup, and an import of the backup stores the same strings.
 * The expected values are literals here, so renaming [ReceiptSource] or its constants cannot change them unnoticed.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class StoredSourceValuesTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = MutableClock(Instant.parse("2026-11-01T10:00:00Z"))
    private val vault = ArchiveTestVault(context, clock)

    @After
    fun tearDown() {
        vault.close()
    }

    /** The source column as SQLite holds it, read without the entity classes. */
    private fun storedSource(uuid: String): String =
        vault.database.openHelper.readableDatabase.query("SELECT source FROM receipts WHERE uuid = ?", arrayOf(uuid))
            .use { c ->
                check(c.moveToFirst()) { "No receipt $uuid" }
                c.getString(0)
            }

    /** uuid → source as the archive's receipts.json holds it. */
    private fun archivedSources(): Map<String, String> =
        ZipFile(vault.docs.file(vault.docs.uri("backup.zip"))).use { zip ->
            val text = zip.getInputStream(zip.getEntry("receipts.json")).readBytes().toString(Charsets.UTF_8)
            val receipts = JSONObject(text).getJSONArray("receipts")
            (0 until receipts.length()).associate { i ->
                val receipt = receipts.getJSONObject(i)
                receipt.getString("uuid") to receipt.getString("source")
            }
        }

    @Test
    fun theSourceConstantsAreTheStoredStrings() {
        assertEquals("scan", ReceiptSource.SCAN)
        assertEquals("import", ReceiptSource.IMPORT)
        assertEquals(setOf("scan", "import"), ReceiptSource.ALL)
    }

    @Test
    fun aScanAndAnImport_storeScanAndImport_inTheDatabaseTheBackupAndAfterImportingTheBackup() {
        val scanned = vault.scan(jpegBytes(width = 41))
        clock.advance(Duration.ofMinutes(1))
        val imported = vault.import(pngBytes(width = 42))

        assertEquals("scan", storedSource(scanned))
        assertEquals("import", storedSource(imported))

        vault.export()
        assertEquals(mapOf(scanned to "scan", imported to "import"), archivedSources())

        vault.wipe()
        vault.restore(vault.docs.uri("backup.zip"))
        assertEquals("scan", storedSource(scanned))
        assertEquals("import", storedSource(imported))
    }
}
