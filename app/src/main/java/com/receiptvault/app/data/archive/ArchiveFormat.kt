package com.receiptvault.app.data.archive

import com.receiptvault.app.data.ImageFormat
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptValues
import com.receiptvault.app.data.StoredValues

/**
 * The backup archive, `format_version` 2: constants, the in-memory model and how every Room column maps onto it. The
 * format is documented for people in `app/src/main/assets/archive/README.txt`.
 *
 * Once the owner holds one backup the format is frozen: any change of its content or meaning needs a new
 * [CURRENT_VERSION], a frozen reader for every older version and a committed fixture archive. Version 1 had none of
 * [VALUE_KEYS].
 *
 * ```
 * README.txt                     what the file is, every field (plain English)
 * manifest.json                  format id, format_version, exported_at, app version, counts
 * receipts.json                  every receipt and its pages
 * receipts/<uuid>/<n>.<ext>      page n (1-based) of a receipt, the stored file byte for byte (STORED)
 * ```
 * Entries are written in exactly this order, so restore can read the archive as a stream.
 */
object ArchiveFormat {
    /** `format` in manifest.json: tells a backup from any other ZIP. */
    const val FORMAT_ID = "receipt-vault-archive"

    /** The only version the writer writes; restore accepts 1 through this one. */
    const val CURRENT_VERSION = 2

    const val README_ENTRY = "README.txt"
    const val MANIFEST_ENTRY = "manifest.json"
    const val RECEIPTS_ENTRY = "receipts.json"
    const val IMAGES_PREFIX = "receipts/"

    /** Where the README that is copied into every archive lives in the app's assets. */
    const val README_ASSET = "archive/README.txt"

    /** manifest.json is read whole into memory; larger means damaged. */
    const val MANIFEST_MAX_BYTES: Long = 64L * 1024

    /** receipts.json above this (about 60,000 receipts) is refused by restore, so the export refuses to write it. */
    const val RECEIPTS_JSON_MAX_BYTES: Long = 64L * 1024 * 1024

    /** All entries a restore reads through without using them (README, directories, unknown) together. */
    const val SKIPPED_MAX_BYTES: Long = 16L * 1024 * 1024

    /** Free storage a restore always leaves on top of what it writes. */
    const val FREE_SPACE_HEADROOM_BYTES: Long = 100L * 1000 * 1000

    // manifest.json keys.
    const val KEY_FORMAT = "format"
    const val KEY_FORMAT_VERSION = "format_version"
    const val KEY_EXPORTED_AT = "exported_at"
    const val KEY_APP_VERSION_NAME = "app_version_name"
    const val KEY_APP_VERSION_CODE = "app_version_code"
    const val KEY_RECEIPT_COUNT = "receipt_count"
    const val KEY_TRASHED_RECEIPT_COUNT = "trashed_receipt_count"
    const val KEY_PAGE_COUNT = "page_count"
    const val KEY_IMAGE_BYTES = "image_bytes"

    // receipts.json keys.
    const val KEY_RECEIPTS = "receipts"
    const val KEY_UUID = "uuid"
    const val KEY_SOURCE = "source"
    const val KEY_CAPTURED_AT = "captured_at"
    const val KEY_ADDED_AT = "added_at"
    const val KEY_UPDATED_AT = "updated_at"
    const val KEY_DELETED_AT = "deleted_at"
    const val KEY_NOTE = "note"
    const val KEY_MANUAL_MERCHANT = "manual_merchant"
    const val KEY_MANUAL_DATE = "manual_date"
    const val KEY_MANUAL_TOTAL = "manual_total"
    const val KEY_MANUAL_SIGN = "manual_sign"
    const val KEY_MANUAL_CURRENCY = "manual_currency"
    const val KEY_ASSUMED_CURRENCY = "assumed_currency"
    const val KEY_PAGES = "pages"
    const val KEY_PAGE_ID = "id"
    const val KEY_PAGE_FILE = "file"
    const val KEY_PAGE_BYTES = "bytes"
    const val KEY_PAGE_SHA256 = "sha256"

    val MANIFEST_KEYS: List<String> = listOf(
        KEY_FORMAT, KEY_FORMAT_VERSION, KEY_EXPORTED_AT, KEY_APP_VERSION_NAME, KEY_APP_VERSION_CODE,
        KEY_RECEIPT_COUNT, KEY_TRASHED_RECEIPT_COUNT, KEY_PAGE_COUNT, KEY_IMAGE_BYTES,
    )

    /** What the user typed or checked, and the currency the app assumed; since version 2. */
    val VALUE_KEYS: List<String> = listOf(
        KEY_MANUAL_MERCHANT, KEY_MANUAL_DATE, KEY_MANUAL_TOTAL, KEY_MANUAL_SIGN, KEY_MANUAL_CURRENCY, KEY_ASSUMED_CURRENCY,
    )

    /** The keys of a receipt in [version]; each is always present, and no other. */
    fun receiptKeys(version: Int): List<String> = listOf(
        KEY_UUID, KEY_SOURCE, KEY_CAPTURED_AT, KEY_ADDED_AT, KEY_UPDATED_AT, KEY_DELETED_AT, KEY_NOTE, KEY_PAGES,
    ) + if (version >= 2) VALUE_KEYS else emptyList()

    val PAGE_KEYS: List<String> = listOf(KEY_PAGE_ID, KEY_PAGE_FILE, KEY_PAGE_BYTES, KEY_PAGE_SHA256)

    /**
     * How every column of the current schema (`ReceiptDatabase.VERSION`) is treated by the archive.
     * ArchiveColumnCoverageTest fails when a schema column is missing here, so a later step cannot add a column without
     * deciding how backups treat it.
     */
    val COLUMN_MAPPING: Map<String, String> = mapOf(
        "receipts.id" to "not exported (local row id); sets the order of \"receipts\"; a new id on restore",
        "receipts.uuid" to "\"uuid\"",
        "receipts.captured_at" to "the instant of \"captured_at\"",
        "receipts.captured_utc_offset_min" to "the offset of \"captured_at\"",
        "receipts.added_at" to "\"added_at\" (UTC)",
        "receipts.source" to "\"source\"",
        "receipts.note" to "\"note\" (restored through ReceiptRepository.normalizeNote)",
        "receipts.updated_at" to "\"updated_at\" (UTC)",
        "receipts.deleted_at" to "\"deleted_at\" (UTC) or null; an expired one is not restored",
        "receipts.extracted_merchant" to "not exported (found again from the image); NULL on import",
        "receipts.extracted_date" to "not exported (found again from the image); NULL on import",
        "receipts.extracted_total" to "not exported (found again from the image); NULL on import",
        "receipts.extracted_sign" to "not exported (found again from the image); NULL on import",
        "receipts.extracted_date_unsure" to "not exported; 0 on import",
        "receipts.extracted_total_unsure" to "not exported; 0 on import",
        "receipts.extraction_version" to "not exported; 0 on import, so the rules run on the receipt",
        "receipts.manual_merchant" to "\"manual_merchant\" (not in version 1: NULL)",
        "receipts.manual_date" to "\"manual_date\" (not in version 1: NULL)",
        "receipts.manual_total" to "\"manual_total\" (not in version 1: NULL)",
        "receipts.manual_sign" to "\"manual_sign\" (not in version 1: NULL)",
        "receipts.manual_currency" to "\"manual_currency\" (not in version 1: NULL)",
        "receipts.assumed_currency" to "\"assumed_currency\" (not in version 1: NULL)",
        "receipt_pages.id" to "not exported (local row id)",
        "receipt_pages.receipt_id" to "implied by nesting in \"pages\"",
        "receipt_pages.page_index" to "the position in \"pages\"; the entry is <position + 1>.<ext>",
        "receipt_pages.file_name" to "\"id\" plus the extension of \"file\"",
        "receipt_pages.ocr_status" to "not exported (read again from the image); an imported page starts 'pending'",
        "receipt_pages.ocr_text" to "not exported (read again from the image); NULL on import",
        "receipt_pages.ocr_attempts" to "not exported; 0 on import",
        "receipt_pages.ocr_version" to "not exported (which reading made the text); 0 on import",
        "receipt_pages.ocr_confidences" to "not exported (belongs to the text); NULL on import",
    )

    /** `receipts/<uuid>/<position + 1>.<extension>`: the entry of a receipt's page at 0-based [position]. */
    fun pageEntryName(receiptUuid: String, position: Int, extension: String): String =
        "$IMAGES_PREFIX$receiptUuid/${position + 1}.$extension"

    /** The image format a page file with [extension] must have (a `.jpg` must be JPEG), or null if unknown. */
    fun formatOfExtension(extension: String): ImageFormat? = ImageFormat.entries.firstOrNull { it.extension == extension }

    /** True for 64 lowercase hex digits. */
    fun isSha256Hex(value: String): Boolean =
        value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }
}

/** manifest.json. */
data class ArchiveManifest(
    val formatVersion: Int,
    /** When the export started, with the phone's offset then. */
    val exportedAt: TimeCodec.ParsedTime,
    val appVersionName: String,
    val appVersionCode: Long,
    val receiptCount: Int,
    val trashedReceiptCount: Int,
    val pageCount: Int,
    val imageBytes: Long,
) {
    companion object {
        /** The manifest of [receipts], whose totals it states. */
        fun of(
            receipts: List<ArchiveReceipt>,
            exportedAt: TimeCodec.ParsedTime,
            appVersionName: String,
            appVersionCode: Long,
        ) = ArchiveManifest(
            formatVersion = ArchiveFormat.CURRENT_VERSION,
            exportedAt = exportedAt,
            appVersionName = appVersionName,
            appVersionCode = appVersionCode,
            receiptCount = receipts.size,
            trashedReceiptCount = receipts.count { it.deletedAtMillis != null },
            pageCount = receipts.sumOf { it.pages.size },
            imageBytes = receipts.sumOf { r -> r.pages.sumOf { it.bytes } },
        )
    }
}

/**
 * One receipt of receipts.json: every column of its row except the local id and what is found again from the images.
 * Times are exact epoch milliseconds; [capturedOffsetMinutes] is `captured_utc_offset_min`.
 */
data class ArchiveReceipt(
    val uuid: String,
    val source: String,
    val capturedAtMillis: Long,
    val capturedOffsetMinutes: Int,
    val addedAtMillis: Long,
    val updatedAtMillis: Long,
    val deletedAtMillis: Long?,
    val note: String?,
    /** Only what the user typed or checked, and the assumed currency ([exportedValues]). */
    val values: ReceiptValues,
    /** In page order (`page_index`). */
    val pages: List<ArchivePage>,
)

/**
 * What the archive holds of [values], each in its stored form, so an export never writes a value that import refuses: a
 * shop name is repaired, any other value that has no stored form is left out.
 */
fun exportedValues(values: ReceiptValues) = ReceiptValues(
    manualMerchant = values.manualMerchant?.let(StoredValues::merchant),
    manualDate = values.manualDate?.takeIf(::isDateOrEmpty),
    manualTotal = values.manualTotal?.takeIf(::isAmountOrEmpty),
    manualSign = values.manualSign?.takeIf(StoredValues::isSign),
    manualCurrency = values.manualCurrency?.takeIf(StoredValues::isCurrency),
    assumedCurrency = values.assumedCurrency?.takeIf(StoredValues::isCurrency),
)

private fun isDateOrEmpty(text: String) = text.isEmpty() || StoredValues.date(text) != null

private fun isAmountOrEmpty(text: String) = text.isEmpty() || StoredValues.isAmount(text)

/**
 * One page: [id] is the random UUID part of its stored file name (its stable identity together with the receipt's
 * uuid), [extension] the rest. [bytes] and [sha256] describe the file; SHA-256 is never an identity.
 */
data class ArchivePage(
    val id: String,
    val extension: String,
    val bytes: Long,
    val sha256: String,
) {
    /** The page row's `file_name`, `<id>.<extension>`. */
    val fileName: String get() = "$id.$extension"

    init {
        require(extension in ReceiptFiles.KNOWN_EXTENSIONS) { "Unknown extension $extension" }
    }
}
