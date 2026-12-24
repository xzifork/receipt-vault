package com.receiptvault.app.data.archive

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.EditedTotal
import com.receiptvault.app.data.ReceiptEdit
import com.receiptvault.app.data.ReceiptEntity
import com.receiptvault.app.data.ReceiptValues
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.MutableClock
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * The committed archive of format_version 2 (app/src/test/resources/archives/format-v2.zip, invented content, generated
 * once by the version-2 code) restores with every value exactly as written here. This test stays forever: every later
 * app version must keep restoring version-2 backups. Never regenerate the file; a new format version gets its own
 * fixture and test.
 */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ArchiveFormatV2FixtureTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = MutableClock(Instant.parse("2026-12-05T09:00:00Z"))
    private val vault = ArchiveTestVault(context, clock)

    @After
    fun tearDown() {
        vault.close()
    }

    private val fixture: ByteArray by lazy {
        checkNotNull(javaClass.classLoader!!.getResourceAsStream("archives/format-v2.zip")) { "Missing format-v2.zip" }
            .use { it.readBytes() }
    }

    private val corrected = "68ae4238-ee02-47aa-ad6e-40ab9a4f3863"

    private fun expected(
        uuid: String,
        addedAt: String,
        values: ReceiptValues,
        pages: List<Pair<String, String>>,
        source: String = "scan",
        note: String? = null,
        updatedAt: String = addedAt,
        deletedAt: String? = null,
    ) = ArchiveTestVault.Snapshot(
        entity = ReceiptEntity(
            uuid = uuid,
            capturedAt = Instant.parse(addedAt).toEpochMilli(),
            capturedUtcOffsetMin = 60,
            addedAt = Instant.parse(addedAt).toEpochMilli(),
            source = source,
            note = note,
            updatedAt = Instant.parse(updatedAt).toEpochMilli(),
            deletedAt = deletedAt?.let { Instant.parse(it).toEpochMilli() },
            values = values,
        ),
        pageFileNames = pages.map { "${it.first}.jpg" },
        pageSha256 = pages.map { it.second },
    )

    private val expected = listOf(
        expected(
            corrected,
            "2026-12-01T09:00:00Z",
            ReceiptValues(
                manualMerchant = "City Hardware · Café Ünïcode 🧾",
                manualDate = "2026-11-28",
                manualTotal = "42.85",
                manualSign = "$",
            ),
            listOf(
                "e30fcd8a-9ffd-4236-b41d-6ce80f1a2869" to "558aac54b4e62ba746681fff8453d1d5ca67dd3ba01760a41907d5cdba8ddb23",
                "2d9aff7b-1a33-40a0-834c-bd9951c36293" to "1904648f2bbba5fc2c3beb1aa611f517d450d987d7e7eecc9f7cf66caafe4827",
            ),
            note = "Paint for the fence",
            updatedAt = "2026-12-01T10:00:00Z",
        ),
        // A date after the export's day, and a currency no phone knows.
        expected(
            "7b60705c-d57b-4193-80bb-99538f3a5958",
            "2026-12-01T11:00:00Z",
            ReceiptValues(manualDate = "2031-01-05", manualTotal = "-1200", manualCurrency = "QQQ"),
            listOf("126868eb-fcb8-4055-af97-96ae2d702748" to "91b30f77016719dc9dcead58c10b30d8162254c6dd2f40f7a6c8af6df0f9872e"),
        ),
        // Emptied values stay empty, never unknown.
        expected(
            "5da04f22-296a-4ad4-a92a-7eed24a4f997",
            "2026-12-01T12:00:00Z",
            ReceiptValues(manualMerchant = "", manualDate = "", manualTotal = "", assumedCurrency = "CAD"),
            listOf("7063705d-b80b-48d8-9d92-da76db6ee554" to "9e63e6d00c31b90ac2c7bcf22378094fad6e9d64acbae6db82d75b768816bcc5"),
            source = "import",
        ),
        expected(
            "20ffc482-53f8-4a65-8e1a-002fd5773949",
            "2026-12-01T13:00:00Z",
            ReceiptValues(manualCurrency = "EUR"),
            listOf("f42dbb29-4797-4fdc-b48b-197249c2bf5f" to "ebdbc78d865e33d31db7985cac3e076bc0037344a30a73cfbffd7fea36ed718c"),
        ),
        // Its found values were not exported: the pages are read again.
        expected(
            "39f375f3-e8a8-4a4e-8f49-39e43f874fea",
            "2026-12-01T14:00:00Z",
            ReceiptValues(assumedCurrency = "EUR"),
            listOf("ee0ae1cf-3b39-42fe-8a98-e6d6a66add03" to "9eccbb0819d46ffeda61388c82e043c2142382182c2debc725f029824280f66b"),
        ),
        expected(
            "dc3af30a-7e4a-4040-a5bf-b3f03e78f094",
            "2026-12-01T15:00:00Z",
            ReceiptValues(manualMerchant = "99 Books"),
            listOf("74a33672-9ef8-4393-8261-9a99b87e847a" to "326ffb0cc075d38840df048019e4f652ae573d0a1780b088285d02563574ec70"),
            deletedAt = "2026-12-01T16:00:00Z",
        ),
    )

    @Test
    fun restoresEveryValueAsWritten() {
        val summary = vault.restore(vault.document("format-v2.zip", fixture))
        assertEquals(RestoreSummary(added = 6, addedToTrash = 1), summary)
        assertEquals(expected, vault.snapshot())
    }

    @Test
    fun aReceiptAlreadyHere_takesNothingFromTheFile() {
        val document = vault.document("format-v2.zip", fixture)
        vault.restore(document)
        vault.edit(corrected, ReceiptEdit("Corrected since", "", EditedTotal("5.00", null)))
        val before = vault.snapshot()
        assertEquals(0, vault.restore(document).added)
        assertEquals(before, vault.snapshot())
    }
}
