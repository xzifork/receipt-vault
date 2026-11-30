package com.receiptvault.app.ui.backup

import android.content.ActivityNotFoundException
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/** Opens Android's "save as" screen for a backup. Obtain one with [rememberExportLauncher]. */
class ExportLauncher internal constructor(private val start: (suggestedName: String) -> Unit) {
    fun launch(suggestedName: String) = start(suggestedName)
}

/** Opens Android's "open" screen to pick a backup. Obtain one with [rememberRestoreLauncher]. */
class RestoreLauncher internal constructor(private val start: () -> Unit) {
    fun launch() = start()
}

/** What the list's Backup panel needs for the backup flows: the activity-scoped view model and the two launchers. */
class BackupUi(val viewModel: BackupViewModel, val exportLauncher: ExportLauncher, val restoreLauncher: RestoreLauncher)

/** What the open screen offers: ZIP files, also when a provider reports them as generic binary data. */
val RESTORE_MIME_TYPES = arrayOf("application/zip", "application/x-zip-compressed", "application/x-zip", "application/octet-stream")

/**
 * Android's "save as" screen (the Storage Access Framework; docs/plans/step-4-zip-export-restore.md, section 8.1): the
 * owner chooses where the backup goes; the app never chooses. [onDocumentCreated] receives the new document, or null
 * after Back. [onUnavailable] is called when no app can show the screen (the launch is caught instead of crashing). No
 * persistable grant is taken.
 *
 * Created in MainActivity from the first frame: the result launcher re-registers under a saveable key, so a result
 * delivered after the activity was recreated still arrives.
 */
@Composable
fun rememberExportLauncher(onDocumentCreated: (Uri?) -> Unit, onUnavailable: () -> Unit): ExportLauncher {
    val currentOnDocumentCreated by rememberUpdatedState(onDocumentCreated)
    val currentOnUnavailable by rememberUpdatedState(onUnavailable)
    val resultLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        currentOnDocumentCreated(uri)
    }
    return remember(resultLauncher) {
        ExportLauncher { name ->
            try {
                resultLauncher.launch(name)
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "No app can show a save screen", e)
                currentOnUnavailable()
            } catch (e: RuntimeException) {
                Log.w(TAG, "Could not open the save screen", e)
                currentOnUnavailable()
            }
        }
    }
}

/**
 * Android's "open" screen for a backup ([RESTORE_MIME_TYPES]). [onDocumentPicked] receives the picked document, or null
 * after Back; [onUnavailable] when no app can show the screen. The read grant lasts while MainActivity's task exists;
 * no persistable grant is taken. Created from the first frame, like [rememberExportLauncher].
 */
@Composable
fun rememberRestoreLauncher(onDocumentPicked: (Uri?) -> Unit, onUnavailable: () -> Unit): RestoreLauncher {
    val currentOnDocumentPicked by rememberUpdatedState(onDocumentPicked)
    val currentOnUnavailable by rememberUpdatedState(onUnavailable)
    val resultLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        currentOnDocumentPicked(uri)
    }
    return remember(resultLauncher) {
        RestoreLauncher {
            try {
                resultLauncher.launch(RESTORE_MIME_TYPES)
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "No app can show an open screen", e)
                currentOnUnavailable()
            } catch (e: RuntimeException) {
                Log.w(TAG, "Could not open the open screen", e)
                currentOnUnavailable()
            }
        }
    }
}

private const val TAG = "BackupLaunchers"
