package com.receiptvault.app.ui.home

import android.app.Activity
import com.google.android.gms.common.ConnectionResult
import org.junit.Assert.assertEquals
import org.junit.Test

/** Plain JUnit: which scanner results are saved, and which dialog follows when the scanner cannot start. */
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

    @Test
    fun playServicesMissingOffOrInvalid_sayTheScannerNeedsThem() {
        for (status in listOf(
            ConnectionResult.SERVICE_MISSING,
            ConnectionResult.SERVICE_DISABLED,
            ConnectionResult.SERVICE_INVALID,
        )) {
            assertEquals(HomeBlockingProblem.SCANNER_NO_PLAY_SERVICES, scannerProblem(status))
        }
    }

    @Test
    fun playServicesTooOld_saysToUpdateThem() {
        assertEquals(
            HomeBlockingProblem.SCANNER_OUTDATED,
            scannerProblem(ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED),
        )
    }

    @Test
    fun playServicesThereOrUnknown_pointsToPhotosWithoutACause() {
        for (status in listOf(ConnectionResult.SUCCESS, ConnectionResult.SERVICE_UPDATING, null)) {
            assertEquals(HomeBlockingProblem.SCANNER_UNAVAILABLE, scannerProblem(status))
        }
    }
}
