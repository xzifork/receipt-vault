package com.receiptvault.app.ui.detail

import android.text.format.Formatter
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object GallerySaveTestTags {
    /** F3's "Not enough space" after Save to gallery. */
    const val NO_SPACE_DIALOG = "gallery_save_no_space_dialog"
    const val NO_SPACE_OK = "gallery_save_no_space_ok"
}

/**
 * Shows the oldest finished save to the gallery ([GallerySaveJobs.outcomes]) on the screen it is placed in, but only
 * while that screen is the one on top (the receipt screen, or the list after Back) and [enabled] (the list passes false
 * while the backup job surface covers it): "Saved to the Receipt Vault folder." or "Couldn't save to gallery." in its
 * [snackbarHostState], or F3's "Not enough space" dialog.
 *
 * Exactly one screen shows a given outcome, once: a host claims it first ([GallerySaveJobs.claim]) and shows it only
 * while it holds the claim. A message counts as shown once it actually appeared (it is the current snackbar; one queued
 * behind another message has not); a dialog once its OK was tapped. A host that leaves (Back, rotation, covered) before
 * that releases its claim, so the next screen on top shows the outcome; one that leaves after its message appeared
 * marks it shown, so no other screen repeats it. While no such screen is on top (the trash), the outcome waits.
 */
@Composable
fun GallerySaveOutcomeHost(jobs: GallerySaveJobs?, snackbarHostState: SnackbarHostState, enabled: Boolean = true) {
    if (jobs == null || !enabled || LocalScreenInert.current) return
    val outcomes by jobs.outcomes.collectAsStateWithLifecycle()
    val claims by jobs.claims.collectAsStateWithLifecycle()
    val first = outcomes.firstOrNull() ?: return
    // This host's identity in the claims (a new one after the screen is recreated).
    val owner = remember { Any() }
    key(first.id) {
        // Whether this outcome's message has appeared here (not snapshot state: only read when leaving).
        val appeared = remember { BooleanArray(1) }
        DisposableEffect(Unit) {
            jobs.claim(first.id, owner)
            onDispose {
                if (appeared[0]) jobs.onOutcomeShown(first.id) else jobs.release(first.id, owner)
            }
        }
        if (claims[first.id] === owner) {
            GallerySaveOutcomeView(
                outcome = first,
                snackbarHostState = snackbarHostState,
                onAppeared = { appeared[0] = true },
                onDone = { jobs.onOutcomeShown(first.id) },
            )
        }
    }
}

/**
 * One [outcome]: a short message, then [onDone] once it ended, with [onAppeared] as soon as it is the current snackbar
 * (not while it waits behind another message); or the "Not enough space" dialog, whose OK calls [onDone].
 */
@Composable
fun GallerySaveOutcomeView(
    outcome: GallerySaveOutcome,
    snackbarHostState: SnackbarHostState,
    onAppeared: () -> Unit,
    onDone: () -> Unit,
) {
    val currentOnAppeared by rememberUpdatedState(onAppeared)
    val currentOnDone by rememberUpdatedState(onDone)
    when (val result = outcome.result) {
        is GallerySaveResult.NoSpace -> GallerySaveNoSpaceDialog(bytesToFree = result.bytesToFree, onOk = onDone)
        else -> {
            val message = stringResource(
                if (result is GallerySaveResult.Saved) R.string.gallery_save_done else R.string.gallery_save_failed,
            )
            LaunchedEffect(outcome.id) {
                val visuals = GallerySaveMessage(message)
                val showing = launch { snackbarHostState.showSnackbar(visuals) }
                snapshotFlow { snackbarHostState.currentSnackbarData?.visuals }.first { it === visuals }
                currentOnAppeared()
                showing.join()
                currentOnDone()
            }
        }
    }
}

/** A gallery save's message, a distinct object so the host can tell when it is the current snackbar. */
private class GallerySaveMessage(override val message: String) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction: Boolean = false
    override val duration: SnackbarDuration = SnackbarDuration.Short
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
