package com.receiptvault.app.testutil

import com.receiptvault.app.data.PageToRead
import com.receiptvault.app.data.ReceiptDao
import com.receiptvault.app.data.ReceiptEdit
import com.receiptvault.app.data.ReceiptEntity
import com.receiptvault.app.data.ReceiptListItem
import com.receiptvault.app.data.ReceiptPageEntity
import com.receiptvault.app.data.ReceiptWithPages
import com.receiptvault.app.data.TrashedRef
import kotlinx.coroutines.flow.Flow

/** A DAO that forwards every call to [real]; tests override single calls to make them fail or misbehave. */
open class DelegatingReceiptDao(protected val real: ReceiptDao) : ReceiptDao() {
    override fun observeReceiptList(): Flow<List<ReceiptListItem>> = real.observeReceiptList()

    override fun observeTrash(): Flow<List<ReceiptListItem>> = real.observeTrash()

    override suspend fun findTrashedUpTo(cutoff: Long): List<TrashedRef> = real.findTrashedUpTo(cutoff)

    override suspend fun insertReceiptWithPages(receipt: ReceiptEntity, pageFileNames: List<String>): Long =
        real.insertReceiptWithPages(receipt, pageFileNames)

    override suspend fun countByUuid(uuid: String): Int = real.countByUuid(uuid)

    override suspend fun allReceiptsWithPages(): List<ReceiptWithPages> = real.allReceiptsWithPages()

    override fun observeReceiptWithPages(id: Long): Flow<ReceiptWithPages?> = real.observeReceiptWithPages(id)

    override suspend fun findById(id: Long): ReceiptEntity? = real.findById(id)

    override suspend fun saveEdit(id: Long, edit: ReceiptEdit, updatedAt: Long): Int = real.saveEdit(id, edit, updatedAt)

    override suspend fun moveToTrash(id: Long, now: Long): Int = real.moveToTrash(id, now)

    override suspend fun restoreFromTrash(id: Long): Int = real.restoreFromTrash(id)

    override suspend fun deleteIfTrashedAt(id: Long, deletedAt: Long): Int = real.deleteIfTrashedAt(id, deletedAt)

    override suspend fun nextPageToRead(skipped: List<Long>): PageToRead? = real.nextPageToRead(skipped)

    override suspend fun addOcrAttempts(pageId: Long, delta: Int): Int = real.addOcrAttempts(pageId, delta)

    override suspend fun finishOcr(pageId: Long, status: String, text: String?, confidences: String?): Int =
        real.finishOcr(pageId, status, text, confidences)

    override suspend fun readAgain(pageId: Long): Int = real.readAgain(pageId)

    override suspend fun countPendingPages(): Int = real.countPendingPages()

    override suspend fun nextReceiptToExtract(version: Int): ReceiptWithPages? = real.nextReceiptToExtract(version)

    override suspend fun storeExtraction(
        id: Long,
        merchant: String?,
        date: String?,
        total: String?,
        sign: String?,
        dateUnsure: Boolean,
        totalUnsure: Boolean,
        assumedCurrency: String?,
        version: Int,
    ) = real.storeExtraction(id, merchant, date, total, sign, dateUnsure, totalUnsure, assumedCurrency, version)

    override suspend fun storeExtractionFailure(id: Long, version: Int) = real.storeExtractionFailure(id, version)

    // Only reached through the functions above, which are forwarded as a whole.
    final override suspend fun updateUserValues(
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
    ): Int = error("unused")

    final override suspend fun updateOcrResult(pageId: Long, status: String, text: String?, confidences: String?): Int = error("unused")

    final override suspend fun resetExtraction(pageId: Long) = error("unused")

    final override suspend fun insertReceipt(receipt: ReceiptEntity): Long = error("unused")

    final override suspend fun insertPages(pages: List<ReceiptPageEntity>) = error("unused")
}
