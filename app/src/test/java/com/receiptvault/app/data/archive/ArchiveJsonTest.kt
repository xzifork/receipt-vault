package com.receiptvault.app.data.archive

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.ReceiptValues
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * manifest.json and receipts.json: the writer's exact output, and the strict reader's refusal of everything the format
 * does not allow. Robolectric, because the JSON classes are the platform's `android.util.JsonWriter` / `JsonReader`.
 */
@RunWith(AndroidJUnit4::class)
class ArchiveJsonTest {

    private fun millis(text: String) = Instant.parse(text).toEpochMilli()

    private val receipts = listOf(
        ArchiveReceipt(
            uuid = "3f2c0d6e-8b1a-4c1e-9f0a-2b7c5d4e1a90",
            source = "import",
            capturedAtMillis = millis("2026-11-20T23:41:07Z"),
            capturedOffsetMinutes = -300,
            addedAtMillis = millis("2026-11-28T13:03:12.345Z"),
            updatedAtMillis = millis("2026-11-28T13:05:40.002Z"),
            deletedAtMillis = null,
            note = "Hardware store\nwarranty 2 years · Café \"Ünïcode\" 🧾\t\\",
            values = ReceiptValues(
                manualMerchant = "Café \"Ünïcode\"",
                manualDate = "2026-11-19",
                manualTotal = "-1200.50",
                manualSign = "$",
                assumedCurrency = "USD",
            ),
            pages = listOf(
                ArchivePage("a71e44d2-0c35-4f5b-8e0e-6d1f2b9c3e10", "jpg", 1834221, "9b74c9897bac770ffc029102a200c5de9b74c9897bac770ffc029102a200c5de"),
                ArchivePage("0c35a71e-44d2-4f5b-8e0e-6d1f2b9c3e11", "png", 12, "00000000000000000000000000000000000000000000000000000000000000ff"),
            ),
        ),
        ArchiveReceipt(
            uuid = "8b1a3f2c-0d6e-4c1e-9f0a-2b7c5d4e1a91",
            source = "scan",
            capturedAtMillis = millis("2026-10-01T09:00:00.001Z"),
            capturedOffsetMinutes = 0,
            addedAtMillis = millis("2026-10-01T09:00:00.001Z"),
            updatedAtMillis = millis("2026-10-01T09:00:00.001Z"),
            deletedAtMillis = millis("2026-11-25T08:00:00Z"),
            note = null,
            values = ReceiptValues(),
            pages = emptyList(),
        ),
    )

    private val manifest = ArchiveManifest(
        formatVersion = 2,
        exportedAt = TimeCodec.ParsedTime(millis("2026-12-02T13:03:12.345Z"), 60),
        appVersionName = "0.1.0-run61-1a2b3c4",
        appVersionCode = 61,
        receiptCount = 2,
        trashedReceiptCount = 1,
        pageCount = 2,
        imageBytes = 1834233,
    )

    private fun resource(name: String): String =
        checkNotNull(javaClass.classLoader!!.getResourceAsStream("archives/$name")) { "Missing $name" }
            .use { it.readBytes().toString(Charsets.UTF_8) }

    private fun writtenReceipts(list: List<ArchiveReceipt> = receipts): String =
        ByteArrayOutputStream().also { ArchiveJson.writeReceipts(it, list) }.toString("UTF-8")

    private fun writtenManifest(): String =
        ByteArrayOutputStream().also { ArchiveJson.writeManifest(it, manifest) }.toString("UTF-8")

    private fun readReceipts(text: String) = ArchiveJson.readReceipts(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)), ArchiveFormat.CURRENT_VERSION)

    private fun readManifest(text: String) = ArchiveJson.readManifest(text.toByteArray(Charsets.UTF_8))

    private fun assertRefused(reason: RestoreRefusal, block: () -> Unit) {
        val e = assertThrows(ArchiveRefusedException::class.java) { block() }
        assertEquals(e.message, reason, e.reason)
    }

    private fun assertReceiptsDamaged(text: String) = assertRefused(RestoreRefusal.DAMAGED) { readReceipts(text) }

    private fun assertManifestDamaged(text: String) = assertRefused(RestoreRefusal.DAMAGED) { readManifest(text) }

    // ---- Writer ----

    @Test
    fun theWriterWritesExactlyTheCommittedJson() {
        assertEquals(resource("expected-receipts.json"), writtenReceipts())
        assertEquals(resource("expected-manifest.json"), writtenManifest())
    }

    @Test
    fun whatIsWrittenReadsBackEqual() {
        assertEquals(receipts, readReceipts(writtenReceipts()))
        assertEquals(manifest, readManifest(writtenManifest()))
        assertEquals(emptyList<ArchiveReceipt>(), readReceipts(writtenReceipts(emptyList())))
    }

    @Test
    fun isWritable_refusesWhatRestoreWouldRefuse() {
        val good = receipts[0]
        assertTrue(ArchiveJson.isWritable(good))
        assertFalse(ArchiveJson.isWritable(good.copy(uuid = "NOT-A-UUID")))
        assertFalse(ArchiveJson.isWritable(good.copy(uuid = good.uuid.uppercase())))
        assertFalse(ArchiveJson.isWritable(good.copy(source = "camera")))
        assertFalse(ArchiveJson.isWritable(good.copy(capturedOffsetMinutes = 19 * 60)))
        assertFalse(ArchiveJson.isWritable(good.copy(addedAtMillis = Long.MAX_VALUE)))
        assertFalse(ArchiveJson.isWritable(good.copy(deletedAtMillis = Long.MIN_VALUE)))
        assertFalse(ArchiveJson.isWritable(good.copy(note = "lone \uD83E surrogate")))
        assertFalse(ArchiveJson.isWritable(good.copy(pages = good.pages + good.pages[0])))
        assertTrue(ArchiveJson.isWritable(good.copy(pages = emptyList())))
    }

    @Test
    fun replaceLoneSurrogates_replacesOnlyUnpairedOnes() {
        assertEquals("plain", ArchiveJson.replaceLoneSurrogates("plain"))
        assertEquals("a \uD83E\uDDFE b", ArchiveJson.replaceLoneSurrogates("a \uD83E\uDDFE b"))
        assertEquals("\uFFFDx", ArchiveJson.replaceLoneSurrogates("\uD83Ex"))
        assertEquals("x\uFFFD", ArchiveJson.replaceLoneSurrogates("x\uDDFE"))
        assertEquals("\uFFFD\uD83E\uDDFE\uFFFD", ArchiveJson.replaceLoneSurrogates("\uDDFE\uD83E\uDDFE\uD83E"))
        assertTrue(ArchiveJson.isWellFormedUtf16(ArchiveJson.replaceLoneSurrogates("\uD83E\uD83E\uDDFE\uDDFE\uDDFE")))
    }

    // ---- receipts.json reader ----

    private val valid get() = writtenReceipts()

    @Test
    fun receipts_acceptsWhitespaceAfterTheValue() {
        assertEquals(receipts, readReceipts(valid + "\n  \n"))
    }

    @Test
    fun receipts_refusesContentAfterTheValue() {
        assertReceiptsDamaged(valid + "{}")
        assertReceiptsDamaged(valid + "x")
    }

    @Test
    fun receipts_refusesStructuralDeviations() {
        assertReceiptsDamaged("")
        assertReceiptsDamaged("[]")
        assertReceiptsDamaged("{}")
        assertReceiptsDamaged("""{"receipts": {}}""")
        assertReceiptsDamaged("""{"receipts": [], "receipts": []}""")
        assertReceiptsDamaged("""{"receipts": [], "extra": 1}""")
        assertReceiptsDamaged("""{"receipts": [1]}""")
        assertReceiptsDamaged("""{"receipts": [null]}""")
        assertReceiptsDamaged("""{"receipts": [}""")
        assertReceiptsDamaged("""{"receipts": [],}""")
        assertReceiptsDamaged("""{receipts: []}""")
        assertReceiptsDamaged("""{'receipts': []}""")
        assertReceiptsDamaged("""/* c */ {"receipts": []}""")
    }

    /** One receipt with one page as JSON text, without the receipt key [drop] or the page key [dropPage]. */
    private fun oneReceipt(drop: String? = null, dropPage: String? = null): String {
        val uuid = "3f2c0d6e-8b1a-4c1e-9f0a-2b7c5d4e1a90"
        val page = linkedMapOf(
            "id" to "\"a71e44d2-0c35-4f5b-8e0e-6d1f2b9c3e10\"",
            "file" to "\"receipts/$uuid/1.jpg\"",
            "bytes" to "5",
            "sha256" to "\"${"ab".repeat(32)}\"",
        ).apply { dropPage?.let(::remove) }
        val receipt = linkedMapOf(
            "uuid" to "\"$uuid\"",
            "source" to "\"scan\"",
            "captured_at" to "\"2026-11-20T18:41:07.000-05:00\"",
            "added_at" to "\"2026-11-20T23:41:07.000Z\"",
            "updated_at" to "\"2026-11-20T23:41:07.000Z\"",
            "deleted_at" to "null",
            "note" to "null",
            "manual_merchant" to "null",
            "manual_date" to "null",
            "manual_total" to "null",
            "manual_sign" to "null",
            "manual_currency" to "null",
            "assumed_currency" to "null",
            "pages" to "[${page.entries.joinToString(", ", "{", "}") { "\"${it.key}\": ${it.value}" }}]",
        ).apply { drop?.let(::remove) }
        return """{"receipts": [${receipt.entries.joinToString(", ", "{", "}") { "\"${it.key}\": ${it.value}" }}]}"""
    }

    @Test
    fun receipts_refusesAMissingKey() {
        assertEquals(1, readReceipts(oneReceipt()).size)
        ArchiveFormat.receiptKeys(2).forEach { assertReceiptsDamaged(oneReceipt(drop = it)) }
        ArchiveFormat.PAGE_KEYS.forEach { assertReceiptsDamaged(oneReceipt(dropPage = it)) }
    }

    @Test
    fun receipts_refusesUnknownAndDuplicateKeys() {
        assertReceiptsDamaged(valid.replaceFirst("\"source\":", "\"merchant\": \"x\", \"source\":"))
        assertReceiptsDamaged(valid.replaceFirst("\"source\":", "\"uuid\": \"3f2c0d6e-8b1a-4c1e-9f0a-2b7c5d4e1a90\", \"source\":"))
        assertReceiptsDamaged(valid.replaceFirst("\"bytes\":", "\"width\": 1, \"bytes\":"))
        assertReceiptsDamaged(valid.replaceFirst("\"bytes\":", "\"bytes\": 1834221, \"bytes\":"))
    }

    @Test
    fun receipts_refusesEveryTypeError() {
        // A quoted number is not a number.
        assertReceiptsDamaged(valid.replaceFirst("\"bytes\": 1834221", "\"bytes\": \"1834221\""))
        assertReceiptsDamaged(valid.replaceFirst("\"bytes\": 1834221", "\"bytes\": 1834221.0"))
        assertReceiptsDamaged(valid.replaceFirst("\"bytes\": 1834221", "\"bytes\": 1.834221e6"))
        assertReceiptsDamaged(valid.replaceFirst("\"bytes\": 1834221", "\"bytes\": 01834221"))
        assertReceiptsDamaged(valid.replaceFirst("\"bytes\": 1834221", "\"bytes\": 99999999999999999999"))
        assertReceiptsDamaged(valid.replaceFirst("\"bytes\": 1834221", "\"bytes\": null"))
        assertReceiptsDamaged(valid.replaceFirst("\"bytes\": 1834221", "\"bytes\": true"))
        assertReceiptsDamaged(valid.replaceFirst("\"source\": \"import\"", "\"source\": 1"))
        assertReceiptsDamaged(valid.replaceFirst("\"source\": \"import\"", "\"source\": null"))
        assertReceiptsDamaged(valid.replaceFirst("\"uuid\": \"3f2c0d6e-8b1a-4c1e-9f0a-2b7c5d4e1a90\"", "\"uuid\": null"))
        assertReceiptsDamaged(valid.replaceFirst("\"note\": null", "\"note\": 5"))
        assertReceiptsDamaged(valid.replaceFirst("\"note\": null", "\"note\": []"))
        assertReceiptsDamaged(valid.replaceFirst("\"pages\": []", "\"pages\": null"))
        assertReceiptsDamaged(valid.replaceFirst("\"pages\": []", "\"pages\": {}"))
        assertReceiptsDamaged(valid.replaceFirst("\"added_at\": \"2026-11-28T13:03:12.345Z\"", "\"added_at\": null"))
        assertReceiptsDamaged(valid.replaceFirst("\"added_at\": \"2026-11-28T13:03:12.345Z\"", "\"added_at\": 1795000000000"))
        assertReceiptsDamaged(valid.replaceFirst("\"captured_at\": \"2026-11-20T18:41:07.000-05:00\"", "\"captured_at\": null"))
        assertReceiptsDamaged(valid.replaceFirst("\"updated_at\": \"2026-11-28T13:05:40.002Z\"", "\"updated_at\": null"))
        assertReceiptsDamaged(valid.replaceFirst("\"deleted_at\": null", "\"deleted_at\": 0"))
    }

    private fun withValue(key: String, json: String) = oneReceipt().replaceFirst("\"$key\": null", "\"$key\": $json")

    @Test
    fun receipts_takeEveryValueInItsStoredForm_andRefuseAnyOther() {
        val valid = mapOf(
            "manual_merchant" to listOf("\"\"", "\"City Hardware\"", "\"Größe 5 · 🧾\""),
            "manual_date" to listOf("\"\"", "\"2024-02-29\"", "\"2099-12-31\""),
            "manual_total" to listOf("\"\"", "\"0\"", "\"-42.85\"", "\"999999999.99\""),
            "manual_sign" to listOf("\"$\"", "\"kr\"", "\"CA$\""),
            // A code the phone does not know is kept.
            "manual_currency" to listOf("\"CAD\"", "\"QQQ\""),
            "assumed_currency" to listOf("\"USD\"", "\"QQQ\""),
        )
        val invalid = mapOf(
            "manual_merchant" to listOf("5", "\" padded \"", "\"two\\nlines\"", "\"\\ud83e\""),
            "manual_date" to listOf("\"2026-02-30\"", "\"11/28/2026\"", "\" \"", "20261128"),
            "manual_total" to listOf("\"12.5\"", "\"1,234\"", "\"-0\"", "\"1234567890\"", "\"abc\"", "42.85"),
            "manual_sign" to listOf("\"\"", "\"$ \"", "\"5\"", "\"123456789\"", "\"dollarsss\""),
            "manual_currency" to listOf("\"\"", "\"cad\"", "\"CA\"", "\"CADS\"", "7"),
            "assumed_currency" to listOf("\"\"", "\"usd\"", "[]"),
        )
        for ((key, values) in valid) values.forEach { assertEquals("$key $it", 1, readReceipts(withValue(key, it)).size) }
        for ((key, values) in invalid) values.forEach { assertReceiptsDamaged(withValue(key, it)) }
        assertEquals(ArchiveFormat.VALUE_KEYS.toSet(), invalid.keys)
        assertEquals("QQQ", readReceipts(withValue("manual_currency", "\"QQQ\"")).single().values.manualCurrency)
    }

    @Test
    fun receiptsOfVersion1_haveNoValues() {
        fun readVersion1(json: String) = ArchiveJson.readReceipts(ByteArrayInputStream(json.toByteArray()), 1)
        val version1 = ArchiveFormat.VALUE_KEYS.fold(oneReceipt()) { json, key -> json.replaceFirst("\"$key\": null, ", "") }
        assertEquals(ReceiptValues(), readVersion1(version1).single().values)
        // Neither version takes the other's receipts.
        assertRefused(RestoreRefusal.DAMAGED) { readVersion1(oneReceipt()) }
        assertReceiptsDamaged(version1)
    }

    @Test
    fun whatIsExportedOfDamagedValues_isAlwaysReadAgain() {
        val exported = exportedValues(
            ReceiptValues(
                extractedMerchant = "Found",
                manualMerchant = " two\nlines \uD83E",
                manualDate = "28.11.2026",
                manualTotal = "abc",
                manualSign = "5",
                manualCurrency = "cad",
                assumedCurrency = "CAD",
            ),
        )
        assertEquals(ReceiptValues(manualMerchant = "two lines \uFFFD", assumedCurrency = "CAD"), exported)
        val receipt = receipts[0].copy(values = exported)
        assertEquals(listOf(receipt), readReceipts(writtenReceipts(listOf(receipt))))
    }

    @Test
    fun receipts_nullIsAllowedForNoteDeletedAtAndValues() {
        val parsed = readReceipts(valid)
        assertEquals(null, parsed[1].note)
        assertEquals(null, parsed[0].deletedAtMillis)
        assertEquals(ReceiptValues(), parsed[1].values)
    }

    @Test
    fun receipts_refusesInvalidTimes() {
        assertReceiptsDamaged(valid.replaceFirst("2026-11-28T13:03:12.345Z", "2026-11-28T13:03:12.345"))
        assertReceiptsDamaged(valid.replaceFirst("2026-11-28T13:03:12.345Z", "2026-11-28T13:03:12.3456Z"))
        assertReceiptsDamaged(valid.replaceFirst("2026-11-20T18:41:07.000-05:00", "2026-11-20T18:41:07.000-05:00:00"))
        assertReceiptsDamaged(valid.replaceFirst("2026-11-20T18:41:07.000-05:00", "2026-11-20T18:41:07.000-19:00"))
        assertReceiptsDamaged(valid.replaceFirst("2026-11-25T08:00:00.000Z", "never"))
    }

    @Test
    fun receipts_refusesBadUuidsAndSources() {
        val uuid = "3f2c0d6e-8b1a-4c1e-9f0a-2b7c5d4e1a90"
        assertReceiptsDamaged(valid.replace(uuid, uuid.uppercase()))
        assertReceiptsDamaged(valid.replace(uuid, "3f2c0d6e8b1a4c1e9f0a2b7c5d4e1a90"))
        assertReceiptsDamaged(valid.replace(uuid, "../../etc"))
        // Two receipts with the same uuid.
        assertReceiptsDamaged(valid.replace("8b1a3f2c-0d6e-4c1e-9f0a-2b7c5d4e1a91", uuid))
        assertReceiptsDamaged(valid.replaceFirst("\"source\": \"import\"", "\"source\": \"Import\""))
        assertReceiptsDamaged(valid.replaceFirst("\"source\": \"import\"", "\"source\": \"\""))
    }

    @Test
    fun receipts_refusesBadPages() {
        val pageId = "a71e44d2-0c35-4f5b-8e0e-6d1f2b9c3e10"
        val uuid = "3f2c0d6e-8b1a-4c1e-9f0a-2b7c5d4e1a90"
        // Page id: canonical, unique within its receipt.
        assertReceiptsDamaged(valid.replace("\"id\": \"$pageId\"", "\"id\": \"${pageId.uppercase()}\""))
        assertReceiptsDamaged(valid.replace("\"id\": \"$pageId\"", "\"id\": \"page-1\""))
        assertReceiptsDamaged(valid.replace("0c35a71e-44d2-4f5b-8e0e-6d1f2b9c3e11", pageId))
        // File: exactly receipts/<uuid>/<position + 1>.<known ext>.
        assertReceiptsDamaged(valid.replace("receipts/$uuid/1.jpg", "receipts/$uuid/2.jpg"))
        assertReceiptsDamaged(valid.replace("receipts/$uuid/1.jpg", "receipts/$uuid/1.gif"))
        assertReceiptsDamaged(valid.replace("receipts/$uuid/1.jpg", "receipts/$uuid/1.JPG"))
        assertReceiptsDamaged(valid.replace("receipts/$uuid/1.jpg", "receipts/$uuid/1"))
        assertReceiptsDamaged(valid.replace("receipts/$uuid/1.jpg", "receipts/8b1a3f2c-0d6e-4c1e-9f0a-2b7c5d4e1a91/1.jpg"))
        assertReceiptsDamaged(valid.replace("receipts/$uuid/1.jpg", "receipts/$uuid/../1.jpg"))
        assertReceiptsDamaged(valid.replace("receipts/$uuid/1.jpg", "/receipts/$uuid/1.jpg"))
        assertReceiptsDamaged(valid.replace("receipts/$uuid/1.jpg", "receipts/$uuid/01.jpg"))
        // Size above zero.
        assertReceiptsDamaged(valid.replace("\"bytes\": 12", "\"bytes\": 0"))
        assertReceiptsDamaged(valid.replace("\"bytes\": 12", "\"bytes\": -12"))
        // SHA-256: 64 lowercase hex digits.
        val sha = "00000000000000000000000000000000000000000000000000000000000000ff"
        assertReceiptsDamaged(valid.replace(sha, sha.uppercase()))
        assertReceiptsDamaged(valid.replace(sha, sha.dropLast(1)))
        assertReceiptsDamaged(valid.replace(sha, sha + "0"))
        assertReceiptsDamaged(valid.replace(sha, sha.dropLast(1) + "g"))
    }

    @Test
    fun receipts_refusesMalformedUtf8InsteadOfReplacingIt() {
        val bytes = valid.toByteArray(Charsets.UTF_8)
        // "Café": replace the two-byte é (C3 A9) by a lone continuation byte and a space.
        val index = bytes.indices.first { bytes[it] == 0xC3.toByte() && bytes[it + 1] == 0xA9.toByte() }
        val damaged = bytes.copyOf().also {
            it[index] = 0xA9.toByte()
            it[index + 1] = ' '.code.toByte()
        }
        assertRefused(RestoreRefusal.DAMAGED) { ArchiveJson.readReceipts(ByteArrayInputStream(damaged), 2) }
        // A byte order mark is not allowed either.
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + bytes
        assertRefused(RestoreRefusal.DAMAGED) { ArchiveJson.readReceipts(ByteArrayInputStream(bom), 2) }
    }

    // ---- Size caps (enforced while reading the entries) ----

    private fun archiveOf(manifest: String, receiptsJson: String): ByteArray =
        com.receiptvault.app.testutil.zipBytes(
            listOf(
                com.receiptvault.app.testutil.ZipItem("manifest.json", manifest.toByteArray(), stored = false),
                com.receiptvault.app.testutil.ZipItem("receipts.json", receiptsJson.toByteArray(), stored = false),
            ),
        )

    @Test
    fun manifestAndReceiptsJsonAboveTheirCaps_areDamaged() {
        val bytes = archiveOf(writtenManifest(), writtenReceipts())
        // Within the caps: read.
        ArchiveReader().open(ByteArrayInputStream(bytes)).use { assertEquals(receipts, it.index.receipts) }
        // manifest.json one byte above its cap.
        assertRefused(RestoreRefusal.DAMAGED) {
            ArchiveReader(ArchiveReader.Limits(manifestMaxBytes = writtenManifest().toByteArray().size - 1L))
                .open(ByteArrayInputStream(bytes))
        }
        // receipts.json above its cap.
        assertRefused(RestoreRefusal.DAMAGED) {
            ArchiveReader(ArchiveReader.Limits(receiptsMaxBytes = 100)).open(ByteArrayInputStream(bytes))
        }
        // The real caps: 64 KiB and 64 MiB.
        assertEquals(64L * 1024, ArchiveFormat.MANIFEST_MAX_BYTES)
        assertEquals(64L * 1024 * 1024, ArchiveFormat.RECEIPTS_JSON_MAX_BYTES)
    }

    // ---- manifest.json reader ----

    private val validManifest get() = writtenManifest()

    @Test
    fun manifest_formatDecidesNotABackup() {
        assertRefused(RestoreRefusal.NOT_BACKUP) { readManifest(validManifest.replace("receipt-vault-archive", "other-archive")) }
        assertRefused(RestoreRefusal.NOT_BACKUP) { readManifest(validManifest.replace("\"format\": \"receipt-vault-archive\",", "")) }
        assertRefused(RestoreRefusal.NOT_BACKUP) { readManifest("""{"format": 1, "format_version": 1}""") }
        assertRefused(RestoreRefusal.NOT_BACKUP) { readManifest("""{"something": "else"}""") }
    }

    @Test
    fun manifest_formatVersion() {
        // The older version is read as such.
        assertEquals(1, readManifest(validManifest.replace("\"format_version\": 2", "\"format_version\": 1")).formatVersion)
        assertManifestDamaged(validManifest.replace("\"format_version\": 2", "\"format_version\": 0"))
        assertManifestDamaged(validManifest.replace("\"format_version\": 2", "\"format_version\": -1"))
        assertManifestDamaged(validManifest.replace("\"format_version\": 2", "\"format_version\": \"2\""))
        assertManifestDamaged(validManifest.replace("\"format_version\": 2", "\"format_version\": 2.0"))
        assertManifestDamaged(validManifest.replace("\"format_version\": 2,", ""))
        assertRefused(RestoreRefusal.NEWER) { readManifest(validManifest.replace("\"format_version\": 2", "\"format_version\": 3")) }
        assertRefused(RestoreRefusal.NEWER) {
            readManifest(validManifest.replace("\"format_version\": 2", "\"format_version\": 99999999999999"))
        }
        // A newer manifest with new fields (in any order, nested) is "made by a newer version", never damaged.
        assertRefused(RestoreRefusal.NEWER) {
            readManifest(
                """{"encryption": {"kind": ["aes", 1, null, true]}, "format_version": 3, "format": "receipt-vault-archive"}""",
            )
        }
    }

    @Test
    fun manifest_refusesUnknownMissingDuplicateAndMistypedFields() {
        assertManifestDamaged(validManifest.replace("\"page_count\": 2,", "\"page_count\": 2, \"extra\": 1,"))
        assertManifestDamaged(validManifest.replace("\"page_count\": 2,", ""))
        assertManifestDamaged(validManifest.replace("\"page_count\": 2,", "\"page_count\": 2, \"page_count\": 2,"))
        assertManifestDamaged(validManifest.replace("\"page_count\": 2", "\"page_count\": \"2\""))
        assertManifestDamaged(validManifest.replace("\"page_count\": 2", "\"page_count\": -2"))
        assertManifestDamaged(validManifest.replace("\"app_version_code\": 61", "\"app_version_code\": \"61\""))
        assertManifestDamaged(validManifest.replace("\"app_version_name\": \"0.1.0-run61-1a2b3c4\"", "\"app_version_name\": null"))
        assertManifestDamaged(validManifest.replace("2026-12-02T14:03:12.345+01:00", "2026-12-02T14:03:12.345"))
        assertManifestDamaged(validManifest + "x")
        assertManifestDamaged("[" + validManifest + "]")
        assertManifestDamaged("{\"format\": \"receipt-vault-archive\", \"format_version\": 2")
        assertManifestDamaged("[".repeat(1000) + "]".repeat(1000))
    }
}
