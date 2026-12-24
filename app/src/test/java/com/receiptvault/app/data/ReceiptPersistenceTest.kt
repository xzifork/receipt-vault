package com.receiptvault.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.findReceiptByUuid
import com.receiptvault.app.testutil.jpegBytes
import com.receiptvault.app.testutil.pagesOfReceipt
import com.receiptvault.app.testutil.scannerOutputFile
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Simulates killing and reopening the app: a new database instance on the same file still has the receipt. */
@RunWith(AndroidJUnit4::class)
class ReceiptPersistenceTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val databaseName = "persistence_test.db"

    @Test
    fun receiptSurvivesReopeningTheDatabase() = runTest {
        val files = ReceiptFiles(context.filesDir, context.cacheDir)
        val capturedAt = Instant.parse("2026-11-27T08:30:00Z")
        val first = ReceiptDatabase.build(context, databaseName)
        val uuid = ReceiptRepository(
            dao = first.receiptDao(),
            files = files,
            contentResolver = context.contentResolver,
            clock = Clock.fixed(capturedAt, ZoneOffset.ofHours(2)),
        ).createReceipt(
            listOf(scannerOutputFile(context, "p0.jpg", jpegBytes()), scannerOutputFile(context, "p1.jpg", jpegBytes())),
            ReceiptSource.SCAN,
        )
        first.close()

        val reopened = ReceiptDatabase.build(context, databaseName)
        try {
            val item = reopened.receiptDao().observeReceiptList().first().single()
            assertEquals(uuid, item.uuid)
            assertEquals(capturedAt.toEpochMilli(), item.addedAt)
            assertEquals(2, item.pageCount)
            val row = reopened.findReceiptByUuid(uuid)!!
            assertEquals(capturedAt.toEpochMilli(), row.capturedAt)
            assertEquals(120, row.capturedUtcOffsetMin)
            reopened.pagesOfReceipt(item.id).forEach { page ->
                assertTrue(files.pageFile(uuid, page.fileName).isFile)
            }
        } finally {
            reopened.close()
        }
    }
}
