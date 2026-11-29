package com.receiptvault.app.data.archive

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.ReceiptEntity
import com.receiptvault.app.data.TrashRetention
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.allReceipts
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.sha256Hex
import java.io.ByteArrayInputStream
import java.time.Instant
import java.util.zip.ZipInputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The committed archive of format_version 1 (app/src/test/resources/archives/format-v1.zip, synthetic content, generated
 * once by the version-1 code) restores with every value exactly as written here. This test stays forever: every later
 * app version must keep restoring version-1 backups (docs/plans/step-4-zip-export-restore.md, section 3.8). Never
 * regenerate the file; a new format version gets its own fixture and test.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ArchiveFormatV1FixtureTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** Five days after the export: the receipt in the trash has 25 of its 30 days left. */
    private val clock = MutableClock(Instant.parse("2026-11-25T14:00:00Z"))
    private val vault = ArchiveTestVault(context, clock)

    @After
    fun tearDown() {
        vault.close()
    }

    private fun millis(text: String) = Instant.parse(text).toEpochMilli()

    private val fixture: ByteArray by lazy {
        checkNotNull(javaClass.classLoader!!.getResourceAsStream("archives/format-v1.zip")) { "Missing format-v1.zip" }
            .use { it.readBytes() }
    }

    private val scan = "aed2b120-792a-4cc6-94af-28672d267fe3"
    private val photoImport = "51ee4f0d-a4d4-4464-b643-17248fc1b552"
    private val plainImport = "aa270eb2-7171-4f3d-9bac-54414564aefc"
    private val trashed = "ca159bcd-90a1-4299-ab42-15581bb01296"
    private val pageLost = "b6ff34d2-c432-4815-adf4-9ce3bc10ac29"

    private val expectedRows = listOf(
        ReceiptEntity(
            uuid = scan,
            capturedAt = millis("2026-11-20T09:00:00Z"),
            capturedUtcOffsetMin = 345,
            addedAt = millis("2026-11-20T09:00:00Z"),
            source = "scan",
            note = "Hardware store\nwarranty 2 years · Café Ünïcode 🧾",
            updatedAt = millis("2026-11-20T10:00:00Z"),
            deletedAt = null,
        ),
        ReceiptEntity(
            uuid = photoImport,
            capturedAt = millis("2026-11-18T23:22:05Z"),
            capturedUtcOffsetMin = -300,
            addedAt = millis("2026-11-20T11:00:00Z"),
            source = "import",
            note = null,
            updatedAt = millis("2026-11-20T11:00:00Z"),
            deletedAt = null,
        ),
        ReceiptEntity(
            uuid = plainImport,
            capturedAt = millis("2026-11-20T12:00:00Z"),
            capturedUtcOffsetMin = 345,
            addedAt = millis("2026-11-20T12:00:00Z"),
            source = "import",
            note = null,
            updatedAt = millis("2026-11-20T12:00:00Z"),
            deletedAt = null,
        ),
        ReceiptEntity(
            uuid = trashed,
            capturedAt = millis("2026-11-20T13:00:00Z"),
            capturedUtcOffsetMin = 345,
            addedAt = millis("2026-11-20T13:00:00Z"),
            source = "scan",
            note = "In the trash",
            updatedAt = millis("2026-11-20T13:00:00Z"),
            deletedAt = millis("2026-11-20T14:00:00Z"),
        ),
        ReceiptEntity(
            uuid = pageLost,
            capturedAt = millis("2026-11-20T15:00:00Z"),
            capturedUtcOffsetMin = 345,
            addedAt = millis("2026-11-20T15:00:00Z"),
            source = "scan",
            note = "Page lost",
            updatedAt = millis("2026-11-20T15:00:00Z"),
            deletedAt = null,
        ),
    )

    /** Each receipt's page file names in page order, with each file's SHA-256. */
    private val expectedPages = mapOf(
        scan to listOf(
            "25826fc7-0a61-4397-af63-9d66db21e936.jpg" to "ff6fed6cdaddc1bdb3782a5ce2c6a6a1a0ec1040088a18b34f69d5f7a8e131f7",
            "5846afc8-520a-4f53-8838-dccc0c3c2bc0.jpg" to "dadda1a2b1076ab6d8b34d8508feb0870dc4a33fa690a959a7a5100e30cc1e2a",
        ),
        photoImport to listOf(
            "529afb7e-4cc1-4ec0-ab3e-e85556db599e.jpg" to "fba2e318b81feeb463b5d0c00cb33d8e7e6cfeda4558934dafd1c80a37622df1",
        ),
        plainImport to listOf(
            "eae0c229-4e6e-4bf9-9bfa-26c25e735ee2.webp" to "e9f7c31ef1ba661a47c8e6e60df382820594296435a21ae4befc96c74fe14aa6",
            "446fa44a-cc9d-4b43-9685-360ae3cef24c.heic" to "e9a6c8ea3b89812a2e291df8a6614f30382c357b72d6fc3933a7b40dac0d1759",
            "496ba292-637e-4112-bcb3-b3bf2f087840.png" to "5c560193a3945dd464f54ad6305f490fc1cf04495076e94000a0bd83a851fee9",
        ),
        trashed to listOf(
            "7e552abe-e5ec-4a23-8e4b-77060bea1623.jpg" to "36fcaa1aab72dbbab7220f0fff7fb5ec3df76a40b10b344e85483bbaa9057b8c",
        ),
        pageLost to emptyList(),
    )

    @Test
    fun theFixtureHasTheV1Layout() {
        val names = ZipInputStream(ByteArrayInputStream(fixture)).use { zip ->
            generateSequence { zip.nextEntry }.map { it.name }.toList()
        }
        assertEquals(listOf("README.txt", "manifest.json", "receipts.json"), names.take(3))
        assertEquals(10, names.size)
        assertTrue(names.drop(3).all { it.startsWith("receipts/") })
    }

    @Test
    fun thePreviewShowsTheBackup() {
        val preview = vault.check(vault.document("format-v1.zip", fixture))

        assertEquals(TimeCodec.ParsedTime(millis("2026-11-20T16:00:00Z"), 345), preview.exportedAt)
        assertEquals(5, preview.receiptCount)
        assertEquals(5, preview.toAdd)
        assertEquals(0, preview.differing)
        assertEquals(38_046L, preview.bytesNeeded)
    }

    @Test
    fun restoresEveryValueAsWritten() {
        val summary = vault.restore(vault.document("format-v1.zip", fixture))

        assertEquals(
            RestoreSummary(RestoreSummary.Outcome.FINISHED, added = 5, addedToTrash = 1, planned = 5),
            summary,
        )
        val rows = vault.database.allReceipts()
        assertEquals(expectedRows, rows.map { it.copy(id = 0) })
        rows.forEach { row ->
            val pages = vault.database.pagesOfReceipt(row.id)
            val expected = expectedPages.getValue(row.uuid)
            assertEquals(row.uuid, expected.indices.toList(), pages.map { it.pageIndex })
            assertEquals(row.uuid, expected.map { it.first }, pages.map { it.fileName })
            assertEquals(row.uuid, expected.map { it.second }, pages.map { sha256Hex(vault.files.pageFile(row.uuid, it.fileName)) })
            assertEquals(expected.map { it.first }.sorted(), vault.files.receiptDir(row.uuid).list()!!.sorted())
        }
        // An import without a photo time keeps captured_at == added_at.
        assertEquals(rows[2].addedAt, rows[2].capturedAt)
        assertEquals(25, TrashRetention.daysLeft(rows[3].deletedAt!!, clock.millis()))
        assertEquals(listOf(pageLost, plainImport, scan, photoImport), vault.listUuids())
        assertEquals(listOf(trashed), vault.trashUuids())
    }
}
