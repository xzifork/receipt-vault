package com.receiptvault.app.ui.home

import android.content.ActivityNotFoundException
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/** Opens Android's photo picker. Obtain one with [rememberImportLauncher]. */
class ImportLauncher internal constructor(private val start: () -> Unit) {
    fun launch() = start()
}

/**
 * The photo picker for gallery import (docs/plans/step-3a-gallery-import.md, section 2): images only, numbered in
 * the order they are tapped, no permission. On Android 11 and 12 without the system photo picker, androidx falls
 * back to Google Play services' picker or the system document picker (also without a permission).
 *
 * - [onImagesPicked] receives the picked images' URIs in tap order, or an empty list when the picker was
 *   cancelled. Their read access is temporary (it ends with MainActivity's task), so they are read right away
 *   and never stored; no persistable grant is taken and nothing is written to them.
 * - [onPickerUnavailable] is called when no app can show a picker; the launch is caught instead of crashing.
 *
 * The result launcher re-registers under a saveable key after activity recreation, so a result is still
 * delivered when the activity was recreated while the picker was open.
 */
@Composable
fun rememberImportLauncher(
    onImagesPicked: (List<Uri>) -> Unit,
    onPickerUnavailable: () -> Unit,
): ImportLauncher {
    val currentOnImagesPicked by rememberUpdatedState(onImagesPicked)
    val currentOnPickerUnavailable by rememberUpdatedState(onPickerUnavailable)
    // The default maximum: MediaStore.getPickImagesMaxLimit() (usually 100); no app page limit.
    val resultLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        currentOnImagesPicked(uris)
    }
    return remember(resultLauncher) {
        ImportLauncher {
            try {
                resultLauncher.launch(
                    PickVisualMediaRequest(
                        mediaType = ActivityResultContracts.PickVisualMedia.ImageOnly,
                        isOrderedSelection = true,
                    ),
                )
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "No app can show a photo picker", e)
                currentOnPickerUnavailable()
            } catch (e: RuntimeException) {
                Log.w(TAG, "Could not open the photo picker", e)
                currentOnPickerUnavailable()
            }
        }
    }
}

private const val TAG = "ImportLauncher"
