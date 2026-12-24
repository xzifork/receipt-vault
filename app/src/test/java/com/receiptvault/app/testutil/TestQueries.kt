package com.receiptvault.app.testutil

import com.receiptvault.app.data.ReceiptDatabase
import com.receiptvault.app.data.ReceiptEdit
import com.receiptvault.app.data.ReceiptEntity
import com.receiptvault.app.data.ReceiptPageEntity
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptValues

private const val RECEIPT_COLUMNS = "id, uuid, captured_at, captured_utc_offset_min, added_at, source, note, updated_at, " +
    "deleted_at, extracted_merchant, extracted_date, extracted_total, extracted_sign, extracted_date_unsure, " +
    "extracted_total_unsure, extraction_version, manual_merchant, manual_date, manual_total, manual_sign, manual_currency, " +
    "assumed_currency"

private fun ReceiptDatabase.receiptRows(sql: String, args: Array<Any> = emptyArray()): List<ReceiptEntity> =
    openHelper.readableDatabase.query(sql, args).use { c ->
        fun text(column: Int) = if (c.isNull(column)) null else c.getString(column)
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
                        note = text(6),
                        updatedAt = c.getLong(7),
                        deletedAt = if (c.isNull(8)) null else c.getLong(8),
                        values = ReceiptValues(
                            extractedMerchant = text(9),
                            extractedDate = text(10),
                            extractedTotal = text(11),
                            extractedSign = text(12),
                            extractedDateUnsure = c.getInt(13) != 0,
                            extractedTotalUnsure = c.getInt(14) != 0,
                            extractionVersion = c.getInt(15),
                            manualMerchant = text(16),
                            manualDate = text(17),
                            manualTotal = text(18),
                            manualSign = text(19),
                            manualCurrency = text(20),
                            assumedCurrency = text(21),
                        ),
                    ),
                )
            }
        }
    }

/** Test-only reads through the database's openHelper, so the production DAO carries no test-only queries. */
fun ReceiptDatabase.findReceiptByUuid(uuid: String): ReceiptEntity? =
    receiptRows("SELECT $RECEIPT_COLUMNS FROM receipts WHERE uuid = ?", arrayOf(uuid)).singleOrNull()

/** A receipt's page rows with all their columns, in page order. */
fun ReceiptDatabase.pagesOfReceipt(receiptId: Long): List<ReceiptPageEntity> =
    pageRows("SELECT $PAGE_COLUMNS FROM receipt_pages WHERE receipt_id = ? ORDER BY page_index", arrayOf(receiptId))

private const val PAGE_COLUMNS = "id, receipt_id, page_index, file_name, ocr_status, ocr_text, ocr_attempts, ocr_version, ocr_confidences"

private fun ReceiptDatabase.pageRows(sql: String, args: Array<Any> = emptyArray()): List<ReceiptPageEntity> =
    openHelper.readableDatabase.query(sql, args).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(
                    ReceiptPageEntity(
                        id = c.getLong(0),
                        receiptId = c.getLong(1),
                        pageIndex = c.getInt(2),
                        fileName = c.getString(3),
                        ocrStatus = c.getString(4),
                        ocrText = if (c.isNull(5)) null else c.getString(5),
                        ocrAttempts = c.getInt(6),
                        ocrVersion = c.getInt(7),
                        ocrConfidences = if (c.isNull(8)) null else c.getString(8),
                    ),
                )
            }
        }
    }

/** Every receipt row with all its columns, in id order. */
fun ReceiptDatabase.allReceipts(): List<ReceiptEntity> = receiptRows("SELECT $RECEIPT_COLUMNS FROM receipts ORDER BY id")

/** Every page row with all its columns, in id order. */
fun ReceiptDatabase.allPages(): List<ReceiptPageEntity> = pageRows("SELECT $PAGE_COLUMNS FROM receipt_pages ORDER BY id")

/** Stores only a note, through the editor's Save. */
suspend fun ReceiptRepository.updateNote(id: Long, note: String): Int = saveEdit(id, ReceiptEdit(note = note))
