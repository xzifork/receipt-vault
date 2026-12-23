package com.receiptvault.app.ui.home

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult

/** Starts Google's document scanner. Obtain one with [rememberScanLauncher]. */
class ScanLauncher internal constructor(
    /** Whether Google Play services, which runs the scanner, is available on this phone (true when it cannot be checked). */
    val playServicesAvailable: () -> Boolean = { true },
    private val start: () -> Unit,
) {
    fun launch() = start()
}

/**
 * The only UI code that touches ML Kit. The scanner screen runs inside Google Play services, which also
 * operates the camera, so the app needs no camera permission.
 *
 * - [onScanFinished] receives the scanned pages' image URIs in page order, or an empty list when the user
 *   cancelled (or Google's screen returned without a result, which looks the same).
 * - [onScannerUnavailable] is called with the dialog to show when the scanner cannot start, for example without
 *   Google Play services, with them too old, or on a low-RAM device (see [scannerProblem]).
 *
 * The result launcher re-registers under a saveable key after activity recreation, so a result is still
 * delivered when the activity (or the whole process) was destroyed while the scanner was open.
 */
@Composable
fun rememberScanLauncher(
    onScanFinished: (List<Uri>) -> Unit,
    onScannerUnavailable: (HomeBlockingProblem) -> Unit,
): ScanLauncher {
    val activity = LocalActivity.current
    val currentOnScanFinished by rememberUpdatedState(onScanFinished)
    val currentOnScannerUnavailable by rememberUpdatedState(onScannerUnavailable)
    val resultLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val pages = if (result.resultCode == Activity.RESULT_OK) {
            result.data?.let { GmsDocumentScanningResult.fromActivityResultIntent(it) }?.pages?.map { it.imageUri }
        } else {
            null
        }
        currentOnScanFinished(scannedPagesToSave(result.resultCode, pages))
    }
    return remember(activity, resultLauncher) {
        val playServicesAvailable = {
            activity != null && playServicesStatus(activity).let { it == null || it == ConnectionResult.SUCCESS }
        }
        ScanLauncher(playServicesAvailable) {
            if (activity == null) {
                currentOnScannerUnavailable(HomeBlockingProblem.SCANNER_UNAVAILABLE)
                return@ScanLauncher
            }
            val unavailable = { currentOnScannerUnavailable(scannerProblem(playServicesStatus(activity))) }
            try {
                GmsDocumentScanning.getClient(scannerOptions())
                    .getStartScanIntent(activity)
                    .addOnSuccessListener { intentSender ->
                        try {
                            resultLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                        } catch (e: RuntimeException) {
                            // Also reached if the activity was recreated while getStartScanIntent ran (stale launcher).
                            if (activity.isDestroyed) {
                                Log.w(TAG, "Could not launch the scanner: activity recreated while it started", e)
                            } else {
                                Log.w(TAG, "Could not launch the document scanner", e)
                            }
                            unavailable()
                        }
                    }
                    .addOnFailureListener { e ->
                        Log.w(TAG, "Document scanner is not available", e)
                        unavailable()
                    }
            } catch (e: RuntimeException) {
                Log.w(TAG, "Document scanner is not available", e)
                unavailable()
            }
        }
    }
}

/**
 * Why the scanner cannot start, from Google Play services' [ConnectionResult] code ([playServicesStatus]): missing,
 * turned off or not genuine ([HomeBlockingProblem.SCANNER_NO_PLAY_SERVICES]); too old
 * ([HomeBlockingProblem.SCANNER_OUTDATED], the only case where updating helps); otherwise, for example updating right
 * now, up to date while the scanner still fails (a low-RAM phone), or not checkable,
 * [HomeBlockingProblem.SCANNER_UNAVAILABLE]. All but the outdated case point to Photos, which works on every phone.
 */
internal fun scannerProblem(playServicesStatus: Int?): HomeBlockingProblem = when (playServicesStatus) {
    ConnectionResult.SERVICE_MISSING, ConnectionResult.SERVICE_DISABLED, ConnectionResult.SERVICE_INVALID ->
        HomeBlockingProblem.SCANNER_NO_PLAY_SERVICES
    ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED -> HomeBlockingProblem.SCANNER_OUTDATED
    else -> HomeBlockingProblem.SCANNER_UNAVAILABLE
}

/** Google Play services' [ConnectionResult] code on this phone, or null when it cannot be checked. */
private fun playServicesStatus(context: Context): Int? = try {
    GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
} catch (e: RuntimeException) {
    Log.w(TAG, "Could not check Google Play services", e)
    null
}

/**
 * Scanner options: full mode (auto-crop, filters, cleanup), JPEG pages only, gallery
 * import inside the scanner allowed (owner decision; imported pages come back as new JPEGs and are saved like scans),
 * and no page limit.
 */
private fun scannerOptions(): GmsDocumentScannerOptions =
    GmsDocumentScannerOptions.Builder()
        .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
        .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
        .setGalleryImportAllowed(true)
        .build()

private const val TAG = "ScanLauncher"
