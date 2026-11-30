package com.receiptvault.app.ui.detail

import android.text.format.Formatter
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.receiptvault.app.R
import com.receiptvault.app.data.GallerySaveJobs
import com.receiptvault.app.data.GallerySaveOutcome
import com.receiptvault.app.data.GallerySaveResult
import com.receiptvault.app.ui.components.BlockingDialog
import com.receiptvault.app.ui.components.LocalScreenInert
import com.receiptvault.app.ui.error.roundUpToWholeMegabytes

object GallerySaveTestTags {
    /** F3's "Not enough space" after Save to gallery. */
    const val NO_SPACE_DIALOG = "gallery_save_no_space_dialog"
    const val NO_SPACE_OK = "gallery_save_no_space_ok"
}

/**
 * Shows the oldest finished save to the gallery ([GallerySaveJobs.outcomes]) on the screen it is placed in, but only
 * while that screen is the one on top (the receipt screen, or the list after Back): "Saved to the Receipt Vault folder."
 * or "Couldn't save to gallery." in its [snackbarHostState], or F3's "Not enough space" dialog. Each outcome is shown
 * once; while no such screen is on top (the trash), it waits.
 */
@Composable
fun GallerySaveOutcomeHost(jobs: GallerySaveJobs?, snackbarHostState: SnackbarHostState) {
    if (jobs == null || LocalScreenInert.current) return
    val outcomes by jobs.outcomes.collectAsStateWithLifecycle()
    val first = outcomes.firstOrNull() ?: return
    GallerySaveOutcomeView(first, snackbarHostState, onShown = { jobs.onOutcomeShown(first.id) })
}

/** One [outcome]: a short message, or the "Not enough space" dialog; [onShown] once it was shown (or closed). */
@Composable
fun GallerySaveOutcomeView(outcome: GallerySaveOutcome, snackbarHostState: SnackbarHostState, onShown: () -> Unit) {
    val currentOnShown by rememberUpdatedState(onShown)
    when (val result = outcome.result) {
        is GallerySaveResult.NoSpace -> GallerySaveNoSpaceDialog(bytesToFree = result.bytesToFree, onOk = onShown)
        else -> {
            val message = stringResource(
                if (result is GallerySaveResult.Saved) R.string.gallery_save_done else R.string.gallery_save_failed,
            )
            LaunchedEffect(outcome.id) {
                try {
                    snackbarHostState.showSnackbar(message)
                } finally {
                    // Also when the screen is left while the message shows: it is not repeated elsewhere.
                    currentOnShown()
                }
            }
        }
    }
}

/**
 * "Not enough space" / "Free 12 MB, then try again." (how much more the pages need, when the free space is known;
 * otherwise "Free some space on your phone, then try again.") / OK, like restore's.
 */
@Composable
fun GallerySaveNoSpaceDialog(bytesToFree: Long?, onOk: () -> Unit) {
    val context = LocalContext.current
    val message = if (bytesToFree != null) {
        stringResource(
            R.string.gallery_save_no_space_free,
            Formatter.formatShortFileSize(context, roundUpToWholeMegabytes(bytesToFree)),
        )
    } else {
        stringResource(R.string.gallery_save_no_space_message)
    }
    BlockingDialog(
        title = stringResource(R.string.gallery_save_no_space_title),
        message = message,
        onOk = onOk,
        modifier = Modifier.testTag(GallerySaveTestTags.NO_SPACE_DIALOG),
        okTag = GallerySaveTestTags.NO_SPACE_OK,
    )
}
