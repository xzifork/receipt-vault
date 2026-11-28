package com.receiptvault.app.testutil

import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptEntity
import com.receiptvault.app.data.ReceiptPageEntity

/** Test-only reads through the database's openHelper, so the production DAO carries no test-only queries. */
fun ReceiptDatabase.findReceiptByUuid(uuid: String): ReceiptEntity? =
    openHelper.readableDatabase.query(
        "SELECT id, uuid, captured_at, captured_utc_offset_min, added_at, source, note, updated_at, deleted_at " +
            "FROM receipts WHERE uuid = ?",
        arrayOf(uuid),
    ).use { c ->
        if (!c.moveToFirst()) null else ReceiptEntity(
            id = c.getLong(0),
            uuid = c.getString(1),
            capturedAt = c.getLong(2),
            capturedUtcOffsetMin = c.getInt(3),
            addedAt = c.getLong(4),
            source = c.getString(5),
            note = if (c.isNull(6)) null else c.getString(6),
            updatedAt = c.getLong(7),
            deletedAt = if (c.isNull(8)) null else c.getLong(8),
        )
    }

fun ReceiptDatabase.pagesOfReceipt(receiptId: Long): List<ReceiptPageEntity> =
    openHelper.readableDatabase.query(
        "SELECT id, receipt_id, page_index, file_name FROM receipt_pages WHERE receipt_id = ? ORDER BY page_index",
        arrayOf<Any>(receiptId),
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(
                    ReceiptPageEntity(
                        id = c.getLong(0),
                        receiptId = c.getLong(1),
                        pageIndex = c.getInt(2),
                        fileName = c.getString(3),
                    ),
                )
            }
        }
    }

/** Every receipt row with all its columns, in id order. */
fun ReceiptDatabase.allReceipts(): List<ReceiptEntity> =
    openHelper.readableDatabase.query(
        "SELECT id, uuid, captured_at, captured_utc_offset_min, added_at, source, note, updated_at, deleted_at " +
            "FROM receipts ORDER BY id",
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(
                    ReceiptEntity(
                        id = c.getLong(0),
                        uuid = c.getString(1),
                        capturedAt = c.getLong(2),
                        capturedUtcOffsetMin = c.getInt(3),
                        addedAt = c.getLong(4),
                        source = c.getString(5),
                        note = if (c.isNull(6)) null else c.getString(6),
                        updatedAt = c.getLong(7),
                        deletedAt = if (c.isNull(8)) null else c.getLong(8),
                    ),
                )
            }
        }
    }

/** Every page row, in id order. */
fun ReceiptDatabase.allPages(): List<ReceiptPageEntity> =
    openHelper.readableDatabase.query(
        "SELECT id, receipt_id, page_index, file_name FROM receipt_pages ORDER BY id",
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(ReceiptPageEntity(c.getLong(0), c.getLong(1), c.getInt(2), c.getString(3)))
        }
    }
