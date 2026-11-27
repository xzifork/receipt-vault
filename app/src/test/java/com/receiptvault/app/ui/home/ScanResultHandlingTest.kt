package com.receiptvault.app.ui.home

import android.app.Activity
import org.junit.Assert.assertEquals
import org.junit.Test

/** Plain JUnit: which scanner results are saved. */
class ScanResultHandlingTest {

    @Test
    fun cancelledSavesNothing() {
        assertEquals(emptyList<String>(), scannedPagesToSave(Activity.RESULT_CANCELED, listOf("page")))
    }

    @Test
    fun otherResultCodesSaveNothing() {
        assertEquals(emptyList<String>(), scannedPagesToSave(Activity.RESULT_FIRST_USER, listOf("page")))
    }

    @Test
    fun missingResultSavesNothing() {
        assertEquals(emptyList<String>(), scannedPagesToSave<String>(Activity.RESULT_OK, null))
    }

    @Test
    fun zeroPagesSavesNothing() {
        assertEquals(emptyList<String>(), scannedPagesToSave(Activity.RESULT_OK, emptyList<String>()))
    }

    @Test
    fun okKeepsAllPagesInScannerOrder() {
        val pages = listOf("page-0", "page-1", "page-2")
        assertEquals(pages, scannedPagesToSave(Activity.RESULT_OK, pages))
    }
}
