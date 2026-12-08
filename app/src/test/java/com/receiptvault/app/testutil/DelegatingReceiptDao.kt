package com.receiptvault.app.testutil

import com.receiptvault.app.data.PageToRead
import com.receiptvault.app.data.ReceiptDao
import com.receiptvault.app.data.ReceiptEntity
import com.receiptvault.app.data.ReceiptListItem
import com.receiptvault.app.data.ReceiptPageEntity
import com.receiptvault.app.data.ReceiptWithPages
import com.receiptvault.app.data.TrashListItem
import com.receiptvault.app.data.TrashedRef
import kotlinx.coroutines.flow.Flow

/** A DAO that forwards every call to [real]; tests override single calls to make them fail or misbehave. */
open class DelegatingReceiptDao(protected val real: ReceiptDao) : ReceiptDao() {
    override fun observeReceiptList(): Flow<List<ReceiptListItem>> = real.observeReceiptList()

    override fun observeTrash(): Flow<List<TrashListItem>> = real.observeTrash()

    override suspend fun findTrashedUpTo(cutoff: Long): List<TrashedRef> = real.findTrashedUpTo(cutoff)

    override suspend fun insertReceiptWithPages(receipt: ReceiptEntity, pageFileNames: List<String>): Long =
        real.insertReceiptWithPages(receipt, pageFileNames)

    override suspend fun countByUuid(uuid: String): Int = real.countByUuid(uuid)

    override suspend fun allReceiptsWithPages(): List<ReceiptWithPages> = real.allReceiptsWithPages()

    override fun observeReceiptWithPages(id: Long): Flow<ReceiptWithPages?> = real.observeReceiptWithPages(id)

    override suspend fun findById(id: Long): ReceiptEntity? = real.findById(id)

    override suspend fun updateNote(id: Long, note: String?, updatedAt: Long): Int =
        real.updateNote(id, note, updatedAt)

    override suspend fun moveToTrash(id: Long, now: Long): Int = real.moveToTrash(id, now)

    override suspend fun restoreFromTrash(id: Long): Int = real.restoreFromTrash(id)

    override suspend fun deleteIfTrashedAt(id: Long, deletedAt: Long): Int = real.deleteIfTrashedAt(id, deletedAt)

    override suspend fun nextPageToRead(skipped: List<Long>): PageToRead? = real.nextPageToRead(skipped)

    override suspend fun addOcrAttempts(pageId: Long, delta: Int): Int = real.addOcrAttempts(pageId, delta)

    override suspend fun finishOcr(pageId: Long, status: String, text: String?): Int = real.finishOcr(pageId, status, text)

    // Only reached through insertReceiptWithPages, which is forwarded as a whole.
    final override suspend fun insertReceipt(receipt: ReceiptEntity): Long = error("unused")

    final override suspend fun insertPages(pages: List<ReceiptPageEntity>) = error("unused")
}
