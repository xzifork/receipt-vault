package com.receiptvault.app.data.archive

import com.receiptvault.app.data.ImageFormat
import com.receiptvault.app.data.ReceiptFiles

/**
 * The backup archive, `format_version` 1: constants, the in-memory model and how every Room column maps onto it. The
 * format is documented for people in `app/src/main/assets/archive/README.txt`.
 *
 * Once the owner holds one backup the format is frozen: any change of its content or meaning needs a new
 * [CURRENT_VERSION], a frozen reader for every older version and a committed fixture archive.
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
    const val CURRENT_VERSION = 1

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
    const val KEY_PAGES = "pages"
    const val KEY_PAGE_ID = "id"
    const val KEY_PAGE_FILE = "file"
    const val KEY_PAGE_BYTES = "bytes"
    const val KEY_PAGE_SHA256 = "sha256"

    val MANIFEST_KEYS: List<String> = listOf(
        KEY_FORMAT, KEY_FORMAT_VERSION, KEY_EXPORTED_AT, KEY_APP_VERSION_NAME, KEY_APP_VERSION_CODE,
        KEY_RECEIPT_COUNT, KEY_TRASHED_RECEIPT_COUNT, KEY_PAGE_COUNT, KEY_IMAGE_BYTES,
    )
    val RECEIPT_KEYS: List<String> = listOf(
        KEY_UUID, KEY_SOURCE, KEY_CAPTURED_AT, KEY_ADDED_AT, KEY_UPDATED_AT, KEY_DELETED_AT, KEY_NOTE, KEY_PAGES,
    )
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
        "receipt_pages.id" to "not exported (local row id)",
        "receipt_pages.receipt_id" to "implied by nesting in \"pages\"",
        "receipt_pages.page_index" to "the position in \"pages\"; the entry is <position + 1>.<ext>",
        "receipt_pages.file_name" to "\"id\" plus the extension of \"file\"",
        "receipt_pages.ocr_status" to "not exported (read again from the image); an imported page starts 'pending'",
        "receipt_pages.ocr_text" to "not exported (read again from the image); NULL on import",
        "receipt_pages.ocr_attempts" to "not exported; 0 on import",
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
 * One receipt of receipts.json: every column of its row except the local id. Times are exact epoch milliseconds;
 * [capturedOffsetMinutes] is `captured_utc_offset_min`.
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
    /** In page order (`page_index`). */
    val pages: List<ArchivePage>,
)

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
