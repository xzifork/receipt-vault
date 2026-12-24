package com.receiptvault.app.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Relation
import androidx.room.RewriteQueriesToDropUnusedColumns
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** One row of the home list or the trash: the receipt's columns plus its thumbnail page and page counts. */
data class ReceiptListItem(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "uuid") val uuid: String,
    @ColumnInfo(name = "added_at") val addedAt: Long,
    @ColumnInfo(name = "note") val note: String?,
    /** When it was moved to the trash; null in the home list. */
    @ColumnInfo(name = "deleted_at") val deletedAt: Long?,
    @Embedded val values: ReceiptValues,
    /** File name of the page with the lowest page_index; null only if a receipt has no pages. */
    @ColumnInfo(name = "thumbnail_file_name") val thumbnailFileName: String?,
    @ColumnInfo(name = "page_count") val pageCount: Int,
    /** How many pages are not read yet. */
    @ColumnInfo(name = "pending_count") val pendingCount: Int,
)

/**
 * A receipt as someone saw it in the trash: its id and the `deleted_at` it had then. A permanent delete acts only if
 * the receipt is still in the trash with exactly this `deleted_at`.
 */
data class TrashedRef(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "deleted_at") val deletedAt: Long,
)

/** A page text recognition is about to read: its row id, where its image is, its status and how often reading it started. */
data class PageToRead(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "receipt_uuid") val receiptUuid: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "ocr_status") val ocrStatus: String,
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
     * The home list in one query (no loading of every page): every receipt that is not in the trash, the one added last
     * first. The list itself orders them by the receipt's date.
     */
    @RewriteQueriesToDropUnusedColumns
    @Query("$LIST_COLUMNS WHERE r.deleted_at IS NULL ORDER BY r.added_at DESC, r.id DESC")
    abstract fun observeReceiptList(): Flow<List<ReceiptListItem>>

    /** The trash: most recently moved to the trash first. */
    @RewriteQueriesToDropUnusedColumns
    @Query("$LIST_COLUMNS WHERE r.deleted_at IS NOT NULL ORDER BY r.deleted_at DESC, r.id DESC")
    abstract fun observeTrash(): Flow<List<ReceiptListItem>>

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
     * The editor's Save, in one statement: the user's values and the note, each only when it was changed (a null
     * parameter, or false for [setNote], [setSign] and [setCurrency], leaves the column as it is), and `updated_at`.
     * Nothing can change in the trash. Returns the number of updated rows: 0 when the receipt does not exist or is in the
     * trash.
     */
    @Query(
        """
        UPDATE receipts SET
            manual_merchant = COALESCE(:merchant, manual_merchant),
            manual_date = COALESCE(:date, manual_date),
            manual_total = COALESCE(:total, manual_total),
            manual_sign = CASE WHEN :setSign THEN :sign ELSE manual_sign END,
            manual_currency = CASE WHEN :setCurrency THEN :currency ELSE manual_currency END,
            note = CASE WHEN :setNote THEN :note ELSE note END,
            updated_at = :updatedAt
        WHERE id = :id AND deleted_at IS NULL
        """,
    )
    protected abstract suspend fun updateUserValues(
        id: Long,
        merchant: String?,
        date: String?,
        total: String?,
        setSign: Boolean,
        sign: String?,
        setCurrency: Boolean,
        currency: String?,
        setNote: Boolean,
        note: String?,
        updatedAt: Long,
    ): Int

    /** Stores [edit] ([updateUserValues]); a blank note becomes NULL. */
    open suspend fun saveEdit(id: Long, edit: ReceiptEdit, updatedAt: Long): Int = updateUserValues(
        id = id,
        merchant = edit.merchant,
        date = edit.date,
        total = edit.total?.amount,
        setSign = edit.total != null,
        sign = (edit.total?.currency as? ShownCurrency.Printed)?.sign,
        setCurrency = edit.total?.let { it.amount.isNotEmpty() || it.currency != null } ?: (edit.currency != null),
        currency = ((if (edit.total != null) edit.total.currency else edit.currency) as? ShownCurrency.Code)?.code,
        setNote = edit.note != null,
        note = edit.note?.ifEmpty { null },
        updatedAt = updatedAt,
    )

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
     * The next page text recognition reads ([TO_READ]): the `'pending'` ones first, then those of an older version; of
     * the newest receipt first (by capture time, trash included), then in page order. Null when none is left. [skipped]
     * are left out (pages this run already tried).
     */
    @Query(
        """
        SELECT p.id, r.uuid AS receipt_uuid, p.file_name, p.ocr_status, p.ocr_attempts
        FROM receipt_pages p JOIN receipts r ON r.id = p.receipt_id
        WHERE $TO_READ AND p.id NOT IN (:skipped)
        ORDER BY p.ocr_status = 'pending' DESC, r.captured_at DESC, r.id DESC, p.page_index
        LIMIT 1
        """,
    )
    abstract suspend fun nextPageToRead(skipped: List<Long>): PageToRead?

    /**
     * Raises the attempt count of a page to read ([TO_READ]) by [delta] (+1 before it is decoded, -1 to give back an
     * attempt that was not the page's fault); never below 0. Only the OCR columns of that page; returns the number of updated rows.
     */
    @Query(
        "UPDATE receipt_pages SET ocr_attempts = MAX(ocr_attempts + :delta, 0) " +
            "WHERE id = :pageId AND $TO_READ",
    )
    abstract suspend fun addOcrAttempts(pageId: Long, delta: Int): Int

    /**
     * Records the result of a page to read ([TO_READ]): [status] with [text] (null for [OcrStatus.FAILED]), the
     * [confidences] of its rows and the reading version, and in the same transaction sets its receipt's
     * `extraction_version` to 0, so the rules run on the receipt again. A page that was read before stays `'done'`, and
     * keeps its text and confidences when the new reading failed or found none; a `'failed'` one becomes `'done'` when it
     * can be read now.
     * Returns 0 when the page no longer exists.
     */
    @Transaction
    open suspend fun finishOcr(pageId: Long, status: String, text: String?, confidences: String? = null): Int {
        val updated = updateOcrResult(pageId, status, text, confidences)
        if (updated > 0) resetExtraction(pageId)
        return updated
    }

    @Query(
        """
        UPDATE receipt_pages SET
            ocr_status = CASE WHEN ocr_status = 'done' THEN 'done' ELSE :status END,
            ocr_text = COALESCE(NULLIF(:text, ''), ocr_text, :text),
            ocr_confidences = CASE WHEN NULLIF(:text, '') IS NULL THEN ocr_confidences ELSE :confidences END,
            ocr_attempts = 0,
            ocr_version = ${PageRecognition.READING_VERSION}
        WHERE id = :pageId AND $TO_READ
        """,
    )
    protected abstract suspend fun updateOcrResult(pageId: Long, status: String, text: String?, confidences: String?): Int

    @Query(
        "UPDATE receipts SET extraction_version = 0 " +
            "WHERE id = (SELECT receipt_id FROM receipt_pages WHERE id = :pageId)",
    )
    protected abstract suspend fun resetExtraction(pageId: Long)

    /**
     * "Read again": a `'failed'` page becomes `'pending'` with one attempt left, so a page that crashes the app does so at
     * most once per tap. Only outside the trash. Returns the number of updated rows.
     */
    @Query(
        "UPDATE receipt_pages SET ocr_status = 'pending', ocr_attempts = ${PageRecognition.MAX_ATTEMPTS - 1} " +
            "WHERE id = :pageId AND ocr_status = 'failed' " +
            "AND EXISTS (SELECT 1 FROM receipts r WHERE r.id = receipt_id AND r.deleted_at IS NULL)",
    )
    abstract suspend fun readAgain(pageId: Long): Int

    /** How many pages are not read yet (trash included); not those that were read or failed and are read again. */
    @Query("SELECT COUNT(*) FROM receipt_pages WHERE ocr_status = 'pending'")
    abstract suspend fun countPendingPages(): Int

    /**
     * The next receipt the rules run on: one without pending pages that they have not run on, or only in a version older
     * than [version] (trash included); null when none is left.
     */
    @Transaction
    @Query(
        """
        SELECT * FROM receipts r
        WHERE r.extraction_version < :version
            AND NOT EXISTS (SELECT 1 FROM receipt_pages p WHERE p.receipt_id = r.id AND p.ocr_status = 'pending')
        ORDER BY r.added_at DESC, r.id DESC
        LIMIT 1
        """,
    )
    abstract suspend fun nextReceiptToExtract(version: Int): ReceiptWithPages?

    /**
     * Stores what the rules found, and their [version]. [assumedCurrency] is written only while none is stored. Never
     * touches a `manual_` column or `updated_at`.
     */
    @Query(
        """
        UPDATE receipts SET
            extracted_merchant = :merchant,
            extracted_date = :date,
            extracted_total = :total,
            extracted_sign = :sign,
            extracted_date_unsure = :dateUnsure,
            extracted_total_unsure = :totalUnsure,
            extraction_version = :version,
            assumed_currency = COALESCE(assumed_currency, :assumedCurrency)
        WHERE id = :id
        """,
    )
    abstract suspend fun storeExtraction(
        id: Long,
        merchant: String?,
        date: String?,
        total: String?,
        sign: String?,
        dateUnsure: Boolean,
        totalUnsure: Boolean,
        assumedCurrency: String?,
        version: Int,
    )

    /** The rules failed on the receipt: only their [version] is stored, so they are not run on it again. */
    @Query("UPDATE receipts SET extraction_version = :version WHERE id = :id")
    abstract suspend fun storeExtractionFailure(id: Long, version: Int)

    @Insert
    protected abstract suspend fun insertReceipt(receipt: ReceiptEntity): Long

    @Insert
    protected abstract suspend fun insertPages(pages: List<ReceiptPageEntity>)

    private companion object {
        /** A page text recognition has to read: not read yet, or read or given up by an older version of the reading. */
        const val TO_READ = "(ocr_status = 'pending' OR ocr_version < ${PageRecognition.READING_VERSION})"

        const val LIST_COLUMNS = "SELECT r.*, " +
            "(SELECT p.file_name FROM receipt_pages p WHERE p.receipt_id = r.id " +
            "ORDER BY p.page_index LIMIT 1) AS thumbnail_file_name, " +
            "(SELECT COUNT(*) FROM receipt_pages p WHERE p.receipt_id = r.id) AS page_count, " +
            "(SELECT COUNT(*) FROM receipt_pages p WHERE p.receipt_id = r.id AND p.ocr_status = 'pending') AS pending_count " +
            "FROM receipts r"
    }
}
