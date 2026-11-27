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
     * The home list in one query (no loading of every page): newest capture first, with the row id as a
     * deterministic tie-break. Step 6 changes the order to "transaction date, falling back to capture date".
     */
    @Query(
        """
        SELECT r.id, r.uuid, r.captured_at, r.captured_utc_offset_min, r.source, r.note,
            (SELECT p.file_name FROM receipt_pages p WHERE p.receipt_id = r.id
                ORDER BY p.page_index LIMIT 1) AS thumbnail_file_name,
            (SELECT COUNT(*) FROM receipt_pages p WHERE p.receipt_id = r.id) AS page_count
        FROM receipts r
        ORDER BY r.captured_at DESC, r.id DESC
        """,
    )
    abstract fun observeReceiptList(): Flow<List<ReceiptListItem>>

    /** Inserts the receipt and all its pages (in [pageFileNames] order) in one transaction; returns the row id. */
    @Transaction
    open suspend fun insertReceiptWithPages(receipt: ReceiptEntity, pageFileNames: List<String>): Long {
        require(pageFileNames.isNotEmpty()) { "A receipt needs at least one page" }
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

    /** Returns the number of updated rows: 0 when the receipt does not exist. */
    @Query("UPDATE receipts SET note = :note WHERE id = :id")
    abstract suspend fun updateNote(id: Long, note: String?): Int

    /** Deletes the receipt; its page rows go with it (ON DELETE CASCADE). Returns the number of deleted rows. */
    @Query("DELETE FROM receipts WHERE id = :id")
    abstract suspend fun deleteById(id: Long): Int

    @Insert
    protected abstract suspend fun insertReceipt(receipt: ReceiptEntity): Long

    @Insert
    protected abstract suspend fun insertPages(pages: List<ReceiptPageEntity>)
}
