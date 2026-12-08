package com.receiptvault.app.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** One row of the home list: the receipt's columns plus its thumbnail page and page count. */
data class ReceiptListItem(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "uuid") val uuid: String,
    @ColumnInfo(name = "captured_at") val capturedAt: Long,
    @ColumnInfo(name = "captured_utc_offset_min") val capturedUtcOffsetMin: Int,
    @ColumnInfo(name = "source") val source: String,
    @ColumnInfo(name = "note") val note: String?,
    /** File name of the page with the lowest page_index; null only if a receipt has no pages. */
    @ColumnInfo(name = "thumbnail_file_name") val thumbnailFileName: String?,
    @ColumnInfo(name = "page_count") val pageCount: Int,
)

/** One row of the trash: the list's columns plus when the receipt was moved to the trash. */
data class TrashListItem(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "uuid") val uuid: String,
    @ColumnInfo(name = "captured_at") val capturedAt: Long,
    @ColumnInfo(name = "captured_utc_offset_min") val capturedUtcOffsetMin: Int,
    @ColumnInfo(name = "source") val source: String,
    @ColumnInfo(name = "note") val note: String?,
    @ColumnInfo(name = "thumbnail_file_name") val thumbnailFileName: String?,
    @ColumnInfo(name = "page_count") val pageCount: Int,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long,
)

/**
 * A receipt as someone saw it in the trash: its id and the `deleted_at` it had then. A permanent delete acts only if
 * the receipt is still in the trash with exactly this `deleted_at`.
 */
data class TrashedRef(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long,
)

/** A page text recognition is about to read: its row id, where its image is, and how often reading it started. */
data class PageToRead(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "receipt_uuid") val receiptUuid: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "ocr_attempts") val ocrAttempts: Int,
)

/** One receipt with all its pages, read in one transaction. The pages are in no particular order. */
data class ReceiptWithPages(
    @Embedded val receipt: ReceiptEntity,
    @Relation(parentColumn = "id", entityColumn = "receipt_id")
    val pages: List<ReceiptPageEntity>,
)

/**
 * Queries only: adding or changing a query does not change the schema or its identity hash (entities do; see
 * SchemaIdentityHashTest).
 */
@Dao
abstract class ReceiptDao {

    /**
     * The home list in one query (no loading of every page): every receipt that is not in the trash, newest capture
     * first, with the row id as a deterministic tie-break.
     */
    @Query(
        """
        SELECT r.id, r.uuid, r.captured_at, r.captured_utc_offset_min, r.source, r.note,
            (SELECT p.file_name FROM receipt_pages p WHERE p.receipt_id = r.id
                ORDER BY p.page_index LIMIT 1) AS thumbnail_file_name,
            (SELECT COUNT(*) FROM receipt_pages p WHERE p.receipt_id = r.id) AS page_count
        FROM receipts r
        WHERE r.deleted_at IS NULL
        ORDER BY r.captured_at DESC, r.id DESC
        """,
    )
    abstract fun observeReceiptList(): Flow<List<ReceiptListItem>>

    /** The trash: the list's columns plus `deleted_at`, most recently moved to the trash first. */
    @Query(
        """
        SELECT r.id, r.uuid, r.captured_at, r.captured_utc_offset_min, r.source, r.note,
            (SELECT p.file_name FROM receipt_pages p WHERE p.receipt_id = r.id
                ORDER BY p.page_index LIMIT 1) AS thumbnail_file_name,
            (SELECT COUNT(*) FROM receipt_pages p WHERE p.receipt_id = r.id) AS page_count,
            r.deleted_at
        FROM receipts r
        WHERE r.deleted_at IS NOT NULL
        ORDER BY r.deleted_at DESC, r.id DESC
        """,
    )
    abstract fun observeTrash(): Flow<List<TrashListItem>>

    /** Receipts in the trash whose `deleted_at` is at or before [cutoff] (the 30-day purge's candidates). */
    @Query(
        "SELECT id, deleted_at FROM receipts WHERE deleted_at IS NOT NULL AND deleted_at <= :cutoff " +
            "ORDER BY deleted_at, id",
    )
    abstract suspend fun findTrashedUpTo(cutoff: Long): List<TrashedRef>

    /**
     * Every receipt (trash included) with all its pages, in local row-id order (the order they were added to this
     * phone), read in one transaction, so all rows come from one point in time: the backup export's snapshot and the
     * import's plan. The pages of each receipt are in no particular order.
     */
    @Transaction
    @Query("SELECT * FROM receipts ORDER BY id")
    abstract suspend fun allReceiptsWithPages(): List<ReceiptWithPages>

    /**
     * Inserts the receipt and all its pages (in [pageFileNames] order) in one transaction; returns the row id. A restored
     * receipt may have no pages (its backup listed none); a new save always has at least one, which
     * [ReceiptRepository.createReceipt] requires.
     */
    @Transaction
    open suspend fun insertReceiptWithPages(receipt: ReceiptEntity, pageFileNames: List<String>): Long {
        val receiptId = insertReceipt(receipt)
        insertPages(
            pageFileNames.mapIndexed { index, fileName ->
                ReceiptPageEntity(receiptId = receiptId, pageIndex = index, fileName = fileName)
            },
        )
        return receiptId
    }

    @Query("SELECT COUNT(*) FROM receipts WHERE uuid = :uuid")
    abstract suspend fun countByUuid(uuid: String): Int

    /**
     * One receipt and its pages, re-emitted whenever either table changes; null once the row does not exist.
     * Room reads the receipt and its pages in one transaction, so they are always consistent.
     */
    @Transaction
    @Query("SELECT * FROM receipts WHERE id = :id")
    abstract fun observeReceiptWithPages(id: Long): Flow<ReceiptWithPages?>

    @Query("SELECT * FROM receipts WHERE id = :id")
    abstract suspend fun findById(id: Long): ReceiptEntity?

    /**
     * Sets the note and `updated_at`. A note cannot change in the trash. Returns the number of updated rows: 0 when
     * the receipt does not exist or is in the trash.
     */
    @Query("UPDATE receipts SET note = :note, updated_at = :updatedAt WHERE id = :id AND deleted_at IS NULL")
    abstract suspend fun updateNote(id: Long, note: String?, updatedAt: Long): Int

    /**
     * Moves the receipt to the trash at [now], the phone's current time as it is (a clock set back is the user's own
     * doing). Returns 1, or 0 when the receipt is already in the trash or gone.
     */
    @Query("UPDATE receipts SET deleted_at = :now WHERE id = :id AND deleted_at IS NULL")
    abstract suspend fun moveToTrash(id: Long, now: Long): Int

    /** Takes the receipt out of the trash. Returns 1, or 0 when it is not in the trash (or gone). */
    @Query("UPDATE receipts SET deleted_at = NULL WHERE id = :id AND deleted_at IS NOT NULL")
    abstract suspend fun restoreFromTrash(id: Long): Int

    /**
     * Deletes the receipt (its page rows go with it through ON DELETE CASCADE), but only if it is still in the trash
     * with exactly [deletedAt], checked in the same statement. There is no other way to delete a receipt row: no query
     * can delete a receipt that is not in the trash. Returns the number of deleted rows.
     */
    @Query("DELETE FROM receipts WHERE id = :id AND deleted_at = :deletedAt")
    abstract suspend fun deleteIfTrashedAt(id: Long, deletedAt: Long): Int

    /**
     * The next page text recognition reads: a `'pending'` page, of the newest receipt first (by capture time, as the
     * list; trash included), then in page order; null when none is left. [skipped] are left out (pages this run already
     * tried).
     */
    @Query(
        """
        SELECT p.id, r.uuid AS receipt_uuid, p.file_name, p.ocr_attempts
        FROM receipt_pages p JOIN receipts r ON r.id = p.receipt_id
        WHERE p.ocr_status = 'pending' AND p.id NOT IN (:skipped)
        ORDER BY r.captured_at DESC, r.id DESC, p.page_index
        LIMIT 1
        """,
    )
    abstract suspend fun nextPageToRead(skipped: List<Long>): PageToRead?

    /**
     * Raises a `'pending'` page's attempt count by [delta] (+1 before it is decoded, -1 to give back an attempt that
     * was not the page's fault); never below 0. Only the OCR columns of that page; returns the number of updated rows.
     */
    @Query(
        "UPDATE receipt_pages SET ocr_attempts = MAX(ocr_attempts + :delta, 0) " +
            "WHERE id = :pageId AND ocr_status = 'pending'",
    )
    abstract suspend fun addOcrAttempts(pageId: Long, delta: Int): Int

    /**
     * Records a `'pending'` page's result: [status] with [text] (null for [OcrStatus.FAILED]). Only the OCR columns of
     * that page; returns 0 when it no longer exists.
     */
    @Query("UPDATE receipt_pages SET ocr_status = :status, ocr_text = :text WHERE id = :pageId AND ocr_status = 'pending'")
    abstract suspend fun finishOcr(pageId: Long, status: String, text: String?): Int

    @Insert
    protected abstract suspend fun insertReceipt(receipt: ReceiptEntity): Long

    @Insert
    protected abstract suspend fun insertPages(pages: List<ReceiptPageEntity>)
}
