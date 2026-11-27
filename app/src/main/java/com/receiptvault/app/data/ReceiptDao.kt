package com.receiptvault.app.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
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

    @Insert
    protected abstract suspend fun insertReceipt(receipt: ReceiptEntity): Long

    @Insert
    protected abstract suspend fun insertPages(pages: List<ReceiptPageEntity>)
}
