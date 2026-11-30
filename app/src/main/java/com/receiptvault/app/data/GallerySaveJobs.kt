package com.receiptvault.app.data

import android.util.Log
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A finished save to the gallery, to be shown once on whichever screen is visible ([GallerySaveJobs.outcomes]). */
data class GallerySaveOutcome(val id: Long, val result: GallerySaveResult)

/**
 * Saves to the gallery run here, in the application scope ([scope], `AppContainer.appScope`), like backups
 * ([com.receiptvault.app.data.archive.ArchiveJobs]), so leaving the receipt screen (Back, or the screen closing) never
 * stops a save the owner confirmed. A process killed meanwhile loses an unpublished save (its pending items are
 * removed by Android after about a week); that is accepted.
 *
 * - [running]: the receipts (local ids) whose save runs; their screen shows progress and disables "To gallery", "Move to
 *   trash", Share and "Edit note" meanwhile. One save per receipt at a time.
 * - [outcomes]: finished saves in the order they finished, until the visible screen (the receipt screen or the list)
 *   has shown each one ([onOutcomeShown]): "Saved to the Receipt Vault folder.", "Couldn't save to gallery." or
 *   "Not enough space". In memory only.
 */
class GallerySaveJobs(
    private val scope: CoroutineScope,
    private val save: suspend (List<GalleryPage>) -> GallerySaveResult,
) {
    private val _running = MutableStateFlow<Set<Long>>(emptySet())
    val running: StateFlow<Set<Long>> = _running.asStateFlow()

    private val _outcomes = MutableStateFlow<List<GallerySaveOutcome>>(emptyList())
    val outcomes: StateFlow<List<GallerySaveOutcome>> = _outcomes.asStateFlow()

    private val nextId = AtomicLong(1)

    /** Starts saving [pages] of receipt [receiptId]; false (and nothing starts) when that receipt's save already runs. */
    fun start(receiptId: Long, pages: List<GalleryPage>): Boolean {
        var started = false
        _running.update { running ->
            started = receiptId !in running
            if (started) running + receiptId else running
        }
        if (!started) return false
        scope.launch {
            val result = try {
                save(pages)
            } catch (e: CancellationException) {
                _running.update { it - receiptId }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Save to gallery of receipt $receiptId failed", e)
                GallerySaveResult.Failed
            }
            // The outcome first, so a screen never sees the save as done without its message waiting.
            _outcomes.update { it + GallerySaveOutcome(nextId.getAndIncrement(), result) }
            _running.update { it - receiptId }
        }
        return true
    }

    /** The visible screen has shown outcome [id] (or the owner closed its dialog). */
    fun onOutcomeShown(id: Long) {
        _outcomes.update { outcomes -> outcomes.filterNot { it.id == id } }
    }

    private companion object {
        const val TAG = "GallerySaveJobs"
    }
}
