package com.receiptvault.app.data

import android.util.Log
import com.receiptvault.app.data.extraction.PaperRow
import com.receiptvault.app.data.extraction.Reading
import com.receiptvault.app.data.extraction.ReceiptRules
import com.receiptvault.app.data.extraction.Region
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Runs the rules ([ReceiptRules]) on every receipt whose pages are read and stores what they found. Part of a text
 * recognition run ([PageRecognition]), which checks before each write that the database is READY.
 *
 * It writes only the `extracted_` columns, the version of the rules and, once, the assumed currency: never a value of the
 * user's, nor `updated_at`. When the rules fail on a receipt, the version is stored all the same, so one receipt can
 * never keep the others from being read; a stopped run or a failed write stores nothing, and a later run repeats it.
 */
class ReceiptExtraction(
    private val dao: ReceiptDao,
    /** The phone's region now. */
    private val region: () -> Region,
    /** The rules; replaceable only by tests. */
    private val read: (rows: List<PaperRow>, isComplete: Boolean, capturedOn: LocalDate, region: Region) -> Reading = ReceiptRules::read,
) {
    /** Reads every receipt that needs it; [write] runs each write, or throws when nothing may be written. */
    suspend fun extractAll(write: suspend (block: suspend () -> Unit) -> Unit) {
        while (true) {
            val next = dao.nextReceiptToExtract(ReceiptRules.VERSION) ?: return
            val receipt = next.receipt
            val now = region()
            val reading = try {
                read(rowsOf(next.pages), next.pages.all { it.ocrStatus == OcrStatus.DONE }, capturedOn(receipt), now)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "The rules failed on receipt ${receipt.id}; it keeps what was found before", e)
                null
            }
            currentCoroutineContext().ensureActive()
            write {
                if (reading == null) {
                    dao.storeExtractionFailure(receipt.id, ReceiptRules.VERSION)
                } else {
                    dao.storeExtraction(
                        id = receipt.id,
                        merchant = reading.merchant,
                        date = reading.date,
                        total = reading.total,
                        sign = reading.sign,
                        dateUnsure = reading.isDateUnsure,
                        totalUnsure = reading.isTotalUnsure,
                        assumedCurrency = now.currency.takeIf { reading.sign == null },
                        version = ReceiptRules.VERSION,
                    )
                }
            }
        }
    }

    companion object {
        private const val TAG = "ReceiptExtraction"

        /** The rows of the pages that were read, in page order. */
        fun rowsOf(pages: List<ReceiptPageEntity>): List<PaperRow> =
            pages.sortedBy { it.pageIndex }.flatMap { page -> page.ocrText?.let { ReceiptRules.rows(it, page.ocrConfidences) }.orEmpty() }

        /** The day of the scan or photo, where it was taken. */
        fun capturedOn(receipt: ReceiptEntity): LocalDate =
            Instant.ofEpochMilli(receipt.capturedAt).atOffset(ZoneOffset.ofTotalSeconds(receipt.capturedUtcOffsetMin * 60)).toLocalDate()
    }
}
