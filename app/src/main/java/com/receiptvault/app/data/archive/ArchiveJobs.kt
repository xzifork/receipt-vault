package com.receiptvault.app.data.archive

import android.net.Uri
import android.util.Log
import com.receiptvault.app.data.DatabaseFailedException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the backup dialogs show (docs/plans/step-4-zip-export-restore.md, section 6.2). */
sealed interface ArchiveJobState {
    /** No dialog. */
    data object Idle : ArchiveJobState

    /** An export runs; [progress] is null until its first report. [cancelling] once Cancel was tapped. */
    data class Exporting(val progress: ExportProgress? = null, val cancelling: Boolean = false) : ArchiveJobState

    /** Stays until the owner taps OK. */
    data class ExportFinished(val result: ExportResult) : ArchiveJobState

    /** "Reading backup…": the pre-check reads the index; nothing is changed. */
    data object RestoreChecking : ArchiveJobState

    /** The question with its preview; the picked file is kept in memory only. */
    data class RestoreReady(val preview: RestorePreview) : ArchiveJobState

    /** The file cannot be restored; nothing on the phone was changed. Stays until OK. */
    data class RestoreRefused(val reason: RestoreRefusal, val bytesToFree: Long = 0) : ArchiveJobState

    /** A restore runs; [progress] is null until its first report. [cancelling] once Cancel was tapped. */
    data class Restoring(val progress: RestoreProgress? = null, val cancelling: Boolean = false) : ArchiveJobState

    /** Stays until the owner taps OK. */
    data class RestoreFinished(val summary: RestoreSummary) : ArchiveJobState
}

/**
 * Runs at most one export or restore at a time, in [scope] (the application scope), so rotating the phone or the
 * activity being recreated never stops it, and holds its state for the dialogs (section 6). A job starts only while the
 * state is [ArchiveJobState.Idle]; the dialog covers the app while a job runs, so export and restore never run together,
 * which the export's snapshot and the restore's commits rely on.
 *
 * Cancel is cooperative ([CancelSignal]): an export or restore stops at its next safe point and cleans up itself. A
 * pre-check writes nothing, so Cancel ends it at once and its late result is ignored.
 */
class ArchiveJobs(
    private val scope: CoroutineScope,
    private val exporter: ArchiveExporter,
    private val restorer: ArchiveRestorer,
) {
    private val _state = MutableStateFlow<ArchiveJobState>(ArchiveJobState.Idle)
    val state: StateFlow<ArchiveJobState> = _state.asStateFlow()

    private val lock = Any()
    private var cancel: CancelSignal? = null
    private var pendingRestore: Uri? = null

    /** Increases with every job, so a pre-check that was cancelled cannot set a state afterwards. */
    private var generation = 0L

    /** Starts an export to [uri]. Returns false (and does nothing) unless the state is Idle. */
    fun startExport(uri: Uri): Boolean {
        val signal = CancelSignal()
        synchronized(lock) {
            if (_state.value != ArchiveJobState.Idle) return false
            cancel = signal
            generation++
            _state.value = ArchiveJobState.Exporting()
        }
        scope.launch {
            val result = try {
                exporter.export(uri, signal) { progress ->
                    _state.update { if (it is ArchiveJobState.Exporting) it.copy(progress = progress) else it }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "The export stopped unexpectedly", e)
                ExportResult.Failed(ExportResult.CODE_OTHER, cancelled = false, fileDeleted = false, fileName = null)
            }
            _state.value = ArchiveJobState.ExportFinished(result)
        }
        return true
    }

    /** Starts the pre-check of [uri] ("Reading backup…"). Returns false unless the state is Idle. */
    fun checkRestore(uri: Uri): Boolean {
        val signal = CancelSignal()
        val job: Long
        synchronized(lock) {
            if (_state.value != ArchiveJobState.Idle) return false
            cancel = signal
            job = ++generation
            _state.value = ArchiveJobState.RestoreChecking
        }
        scope.launch {
            val next: ArchiveJobState = try {
                ArchiveJobState.RestoreReady(restorer.check(uri, signal))
            } catch (e: CancellationException) {
                throw e
            } catch (e: JobCancelledException) {
                ArchiveJobState.Idle
            } catch (e: ArchiveRefusedException) {
                Log.w(TAG, "The backup cannot be restored (${e.reason.code}): ${e.message}", e)
                ArchiveJobState.RestoreRefused(e.reason, e.bytesToFree)
            } catch (e: DatabaseFailedException) {
                // The database-error screen replaces everything.
                ArchiveJobState.Idle
            } catch (e: Throwable) {
                Log.e(TAG, "The backup could not be checked", e)
                ArchiveJobState.RestoreRefused(RestoreRefusal.OTHER)
            }
            synchronized(lock) {
                if (generation != job || _state.value != ArchiveJobState.RestoreChecking) return@launch
                if (next is ArchiveJobState.RestoreReady) pendingRestore = uri
                _state.value = next
            }
        }
        return true
    }

    /** "Restore" on the question: starts the restore of the checked file. Returns false unless a question is shown. */
    fun confirmRestore(): Boolean {
        val signal = CancelSignal()
        val uri: Uri
        synchronized(lock) {
            if (_state.value !is ArchiveJobState.RestoreReady) return false
            uri = pendingRestore ?: return false
            pendingRestore = null
            cancel = signal
            generation++
            _state.value = ArchiveJobState.Restoring()
        }
        scope.launch {
            val next: ArchiveJobState = try {
                ArchiveJobState.RestoreFinished(
                    restorer.restore(uri, signal) { progress ->
                        _state.update { if (it is ArchiveJobState.Restoring) it.copy(progress = progress) else it }
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: JobCancelledException) {
                // Cancelled before anything was added: nothing to report, the surface closes.
                ArchiveJobState.Idle
            } catch (e: ArchiveRefusedException) {
                Log.w(TAG, "The backup cannot be restored (${e.reason.code}): ${e.message}", e)
                ArchiveJobState.RestoreRefused(e.reason, e.bytesToFree)
            } catch (e: DatabaseFailedException) {
                ArchiveJobState.Idle
            } catch (e: Throwable) {
                Log.e(TAG, "The restore stopped unexpectedly", e)
                ArchiveJobState.RestoreRefused(RestoreRefusal.OTHER)
            }
            _state.value = next
        }
        return true
    }

    /** "Cancel" on the question: nothing happens; the picked file is forgotten. */
    fun dismissRestore() {
        synchronized(lock) {
            if (_state.value !is ArchiveJobState.RestoreReady) return
            pendingRestore = null
            _state.value = ArchiveJobState.Idle
        }
    }

    /** "Cancel" in a progress dialog. */
    fun cancel() {
        synchronized(lock) {
            when (_state.value) {
                is ArchiveJobState.Exporting, is ArchiveJobState.Restoring -> {
                    cancel?.cancel()
                    // Atomic, so a job that finishes meanwhile keeps its finished state.
                    _state.update {
                        when (it) {
                            is ArchiveJobState.Exporting -> it.copy(cancelling = true)
                            is ArchiveJobState.Restoring -> it.copy(cancelling = true)
                            else -> it
                        }
                    }
                }
                ArchiveJobState.RestoreChecking -> {
                    cancel?.cancel()
                    generation++
                    _state.value = ArchiveJobState.Idle
                }
                else -> Unit
            }
        }
    }

    /** "OK" on a finished or refused job's dialog. */
    fun acknowledge() {
        synchronized(lock) {
            when (_state.value) {
                is ArchiveJobState.ExportFinished,
                is ArchiveJobState.RestoreFinished,
                is ArchiveJobState.RestoreRefused,
                -> _state.value = ArchiveJobState.Idle
                else -> Unit
            }
        }
    }

    private companion object {
        const val TAG = "ArchiveJobs"
    }
}
