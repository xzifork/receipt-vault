package com.receiptvault.app.ui.home

import android.app.Activity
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
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult

/** Starts Google's document scanner. Obtain one with [rememberScanLauncher]. */
class ScanLauncher internal constructor(private val start: () -> Unit) {
    fun launch() = start()
}

/**
 * The only UI code that touches ML Kit. The scanner screen runs inside Google Play services, which also
 * operates the camera, so the app needs no camera permission.
 *
 * - [onScanFinished] receives the scanned pages' image URIs in page order, or an empty list when the user
 *   cancelled (or Google's screen returned without a result, which looks the same).
 * - [onScannerUnavailable] is called when the scanner cannot start, for example without an up-to-date
 *   Google Play services, or on a low-RAM device.
 *
 * The result launcher re-registers under a saveable key after activity recreation, so a result is still
 * delivered when the activity (or the whole process) was destroyed while the scanner was open.
 */
@Composable
fun rememberScanLauncher(
    onScanFinished: (List<Uri>) -> Unit,
    onScannerUnavailable: () -> Unit,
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
        ScanLauncher {
            if (activity == null) {
                currentOnScannerUnavailable()
                return@ScanLauncher
            }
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
                            currentOnScannerUnavailable()
                        }
                    }
                    .addOnFailureListener { e ->
                        Log.w(TAG, "Document scanner is not available", e)
                        currentOnScannerUnavailable()
                    }
            } catch (e: RuntimeException) {
                Log.w(TAG, "Document scanner is not available", e)
                currentOnScannerUnavailable()
            }
        }
    }
}

/**
 * Scanner options (step 2 plan, decisions D2-D4): full mode (auto-crop, filters, cleanup), JPEG pages only,
 * gallery import inside the scanner allowed (owner decision, step 3a; imported pages come back as new JPEGs and are saved like scans), and no page limit.
 */
private fun scannerOptions(): GmsDocumentScannerOptions =
    GmsDocumentScannerOptions.Builder()
        .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
        .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
        .setGalleryImportAllowed(true)
        .build()

private const val TAG = "ScanLauncher"
