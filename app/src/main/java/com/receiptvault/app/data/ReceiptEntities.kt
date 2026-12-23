package com.receiptvault.app.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One receipt (schema version 1; version 2 added [updatedAt] and [deletedAt], version 4 [values]).
 *
 * Once a schema version is installed on the owner's phone its shape is frozen: any change to these classes
 * needs a new database version, a Migration and a migration test (docs/CONSTRAINTS.md, rule 8).
 * SchemaIdentityHashTest fails if the shape changes without a version bump.
 */
@Entity(
    tableName = "receipts",
    indices = [Index(value = ["uuid"], unique = true)],
)
data class ReceiptEntity(
    /** Local row id. Never exported and never used in file names; [uuid] is the identity. */
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0,
    /** Permanent identity: random UUID v4, canonical lowercase. Names the image directory; used by backups. */
    @ColumnInfo(name = "uuid")
    val uuid: String,
    /**
     * Epoch milliseconds (UTC) when the receipt was captured: for a scan, when the scan was saved (equal to [addedAt]);
     * for a gallery import, the photo's own capture time when available, otherwise the import time. Not the transaction
     * date.
     */
    @ColumnInfo(name = "captured_at")
    val capturedAt: Long,
    /** The phone's UTC offset in minutes at capture time, so the local capture date can always be recovered. */
    @ColumnInfo(name = "captured_utc_offset_min")
    val capturedUtcOffsetMin: Int,
    /**
     * Epoch milliseconds (UTC) when the receipt was added to the app (scan saved, or import time). A fact that
     * cannot be reconstructed later, because an import's [capturedAt] is the photo's own time.
     */
    @ColumnInfo(name = "added_at")
    val addedAt: Long,
    /** One of the [ReceiptSource] constants. */
    @ColumnInfo(name = "source")
    val source: String,
    /** User note; a blank note is stored as NULL. */
    @ColumnInfo(name = "note")
    val note: String? = null,
    /**
     * Epoch milliseconds (UTC) of the last change the user made to the receipt's own content: [addedAt] when it is
     * saved, then the time of every Save in the editor. Reading the pages, finding values, moving to the trash
     * and restoring do not change it. Rows from schema version 1 were backfilled with [addedAt]. No Kotlin default, so
     * every caller sets it; the column default exists only because SQLite's `ADD COLUMN … NOT NULL` needs one, and
     * keeps a fresh table and a migrated one identical.
     */
    @ColumnInfo(name = "updated_at", defaultValue = "0")
    val updatedAt: Long,
    /**
     * Epoch milliseconds (UTC) when the receipt was moved to the trash (the phone's time then, or the time an imported
     * receipt carries); null means it is not in the trash. It is deleted permanently once this is at least 30 days in
     * the past ([TrashRetention]).
     */
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null,
    /** The shop name, date and total: found on the paper, and typed or checked by the user. */
    @Embedded
    val values: ReceiptValues = ReceiptValues(),
)

/**
 * One page (one scanner page or one imported image) of a receipt; schema version 3 added the OCR columns, version 5
 * [ocrVersion] and [ocrConfidences].
 */
@Entity(
    tableName = "receipt_pages",
    foreignKeys = [
        ForeignKey(
            entity = ReceiptEntity::class,
            parentColumns = ["id"],
            childColumns = ["receipt_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    // Also covers the foreign-key column, so lookups by receipt_id are indexed.
    indices = [Index(value = ["receipt_id", "page_index"], unique = true)],
)
data class ReceiptPageEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0,
    @ColumnInfo(name = "receipt_id")
    val receiptId: Long,
    /** 0-based page order, as the scanner returned it. */
    @ColumnInfo(name = "page_index")
    val pageIndex: Int,
    /**
     * Only the file name (`<lowercase-uuid>.<ext>`), never a path. The full path is always derived by
     * [ReceiptFiles.pageFile] as `filesDir/receipts/<receipts.uuid>/<file_name>`.
     */
    @ColumnInfo(name = "file_name")
    val fileName: String,
    /**
     * Text recognition (schema version 3): one of the [OcrStatus] constants. A new page, an imported page and every page
     * that existed before version 3 start [OcrStatus.PENDING].
     */
    @ColumnInfo(name = "ocr_status", defaultValue = "'pending'")
    val ocrStatus: String = OcrStatus.PENDING,
    /**
     * The page's text rebuilt into rows ([LineReconstruction]): one line per printed row, its right-hand part after a
     * tab. NULL until the page was read; empty when no text was found. Not exported; made again from the image.
     */
    @ColumnInfo(name = "ocr_text")
    val ocrText: String? = null,
    /**
     * How often reading this page started since its last result. Raised and committed before the page is decoded, so a
     * page that crashes the app is given up after [PageRecognition.MAX_ATTEMPTS] instead of crashing every launch.
     */
    @ColumnInfo(name = "ocr_attempts", defaultValue = "0")
    val ocrAttempts: Int = 0,
    /**
     * The [PageRecognition.READING_VERSION] that read this page last, written together with its result; 0 before the
     * first, and for every page read before schema version 5. A page that is [OcrStatus.DONE] or
     * [OcrStatus.FAILED] in an older version is read again, and stays so with its text until then. Independent of the version
     * of the rules ([ReceiptValues.extractionVersion]).
     */
    @ColumnInfo(name = "ocr_version", defaultValue = "0")
    val ocrVersion: Int = 0,
    /**
     * How sure the recognizer is of each line of [ocrText] ([LineReconstruction.PageRows.confidences]), written together
     * with it. NULL when that is not known.
     */
    @ColumnInfo(name = "ocr_confidences")
    val ocrConfidences: String? = null,
)

/**
 * A page's text recognition status. Stored as explicit strings, not Kotlin enum names (docs/CONSTRAINTS.md, rule 11).
 */
object OcrStatus {
    /** Not read yet, or to be read again after an interrupted attempt. */
    const val PENDING = "pending"

    /** Read; `ocr_text` holds the text (empty when there was none). It stays so while a newer version reads it again. */
    const val DONE = "done"

    /** Could not be read: a missing or broken image, or every attempt failed. It stays so while a newer version tries again. */
    const val FAILED = "failed"
}

/**
 * Where a receipt came from. Stored as explicit string constants, not Kotlin enum names, so renaming code can
 * never change stored data.
 */
object ReceiptSource {
    const val SCAN = "scan"

    /** Gallery import. */
    const val IMPORT = "import"

    val ALL = setOf(SCAN, IMPORT)
}
