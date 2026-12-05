package com.receiptvault.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One receipt (schema version 1, see docs/plans/step-2-scan-save.md, section 2; version 2 added [updatedAt] and
 * [deletedAt], docs/plans/step-3c-trash.md, section 2).
 *
 * Once a schema version is installed on the owner's phone its shape is frozen: any change to these classes
 * needs a new database version, a Migration and a migration test (CLAUDE.md, hard constraint 8).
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
     * Epoch milliseconds (UTC) when the receipt was captured: for a scan, when the scan was saved (equal to
     * [addedAt]); for a gallery import (step 3a), the photo's own capture time when available, otherwise the
     * import time. Not the transaction date.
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
    /** User note; a blank note is stored as NULL. Editable from step 3. */
    @ColumnInfo(name = "note")
    val note: String? = null,
    /**
     * Epoch milliseconds (UTC) of the last change the user made to the receipt's own content: [addedAt] when it is
     * saved, then the time of every note save (from step 6 also every manual correction). Moving to the trash and
     * restoring do not change it. Rows from schema version 1 were backfilled with [addedAt]. No Kotlin default, so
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
)

/** One page (one scanner page or one imported image) of a receipt. */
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
)

/**
 * Where a receipt came from. Stored as explicit string constants, not Kotlin enum names, so renaming code can
 * never change stored data.
 */
object ReceiptSource {
    const val SCAN = "scan"

    /** Gallery import (step 3a). */
    const val IMPORT = "import"

    val ALL = setOf(SCAN, IMPORT)
}
