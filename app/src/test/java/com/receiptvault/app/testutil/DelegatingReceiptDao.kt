package com.receiptvault.app.testutil

import com.receiptvault.app.data.ReceiptDao
import com.receiptvault.app.data.ReceiptEntity
import com.receiptvault.app.data.ReceiptListItem
import com.receiptvault.app.data.ReceiptPageEntity
import com.receiptvault.app.data.ReceiptWithPages
import kotlinx.coroutines.flow.Flow

/** A DAO that forwards every call to [real]; tests override single calls to make them fail or misbehave. */
open class DelegatingReceiptDao(protected val real: ReceiptDao) : ReceiptDao() {
    override fun observeReceiptList(): Flow<List<ReceiptListItem>> = real.observeReceiptList()

    override suspend fun insertReceiptWithPages(receipt: ReceiptEntity, pageFileNames: List<String>): Long =
        real.insertReceiptWithPages(receipt, pageFileNames)

    override suspend fun countByUuid(uuid: String): Int = real.countByUuid(uuid)

    override fun observeReceiptWithPages(id: Long): Flow<ReceiptWithPages?> = real.observeReceiptWithPages(id)

    override suspend fun findById(id: Long): ReceiptEntity? = real.findById(id)

    override suspend fun updateNote(id: Long, note: String?): Int = real.updateNote(id, note)

    override suspend fun deleteById(id: Long): Int = real.deleteById(id)

    // Only reached through insertReceiptWithPages, which is forwarded as a whole.
    final override suspend fun insertReceipt(receipt: ReceiptEntity): Long = error("unused")

    final override suspend fun insertPages(pages: List<ReceiptPageEntity>) = error("unused")
}
