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

/** What the job surface shows (docs/plans/step-4-zip-export-restore.md, section 6.2; docs/plans/step-4f-simplify.md). */
sealed interface ArchiveJobState {
    /** No dialog. */
    data object Idle : ArchiveJobState

    /** An export runs; [progress] is null until its first report. [cancelling] once Cancel was tapped. */
    data class Exporting(val progress: ExportProgress? = null, val cancelling: Boolean = false) : ArchiveJobState

    /** Saved, or failed for a reason other than Cancel. Stays until the owner taps OK. */
    data class ExportFinished(val result: ExportResult) : ArchiveJobState

    /** The file cannot be imported; nothing on the phone was changed. Stays until OK. */
    data class RestoreRefused(val reason: RestoreRefusal, val bytesToFree: Long = 0) : ArchiveJobState

    /** An import runs; [progress] is null until its first report. [cancelling] once Cancel was tapped. */
    data class Restoring(val progress: RestoreProgress? = null, val cancelling: Boolean = false) : ArchiveJobState

    /** Stays until the owner taps OK. */
    data class RestoreFinished(val summary: RestoreSummary) : ArchiveJobState
}

/**
 * Runs at most one export or import at a time, in [scope] (the application scope), so rotating the phone or the
 * activity being recreated never stops it, and holds its state for the job surface (section 6). A job starts only while
 * the state is [ArchiveJobState.Idle]; the surface covers the app while a job runs, so export and import never run
 * together, which the export's snapshot and the import's commits rely on.
 *
 * Cancel is cooperative ([CancelSignal]): an export or import stops at its next safe point and cleans up itself. An
 * export cancelled, or an import cancelled during the file check (phase A), has nothing to report: the state goes
 * back to Idle and the surface closes. An import cancelled once adding has started shows its result with the counts
 * so far (docs/plans/step-4f-simplify.md, A1 and B2).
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

    /** Starts an export to [uri]. Returns false (and does nothing) unless the state is Idle. */
    fun startExport(uri: Uri): Boolean {
        val signal = CancelSignal()
        synchronized(lock) {
            if (_state.value != ArchiveJobState.Idle) return false
            cancel = signal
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
            _state.value = if (result is ExportResult.Failed && result.cancelled) {
                // After Cancel the surface just closes (B2).
                ArchiveJobState.Idle
            } else {
                ArchiveJobState.ExportFinished(result)
            }
        }
        return true
    }

    /**
     * Starts the import of [uri] right away: picking the file is the confirmation (B1). A file that cannot be imported is
     * refused before anything is added. Returns false (and does nothing) unless the state is Idle.
     */
    fun startRestore(uri: Uri): Boolean {
        val signal = CancelSignal()
        synchronized(lock) {
            if (_state.value != ArchiveJobState.Idle) return false
            cancel = signal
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
                Log.w(TAG, "The file cannot be imported (${e.reason.code}): ${e.message}", e)
                ArchiveJobState.RestoreRefused(e.reason, e.bytesToFree)
            } catch (e: DatabaseFailedException) {
                ArchiveJobState.Idle
            } catch (e: Throwable) {
                Log.e(TAG, "The import stopped unexpectedly", e)
                ArchiveJobState.RestoreRefused(RestoreRefusal.OTHER)
            }
            _state.value = next
        }
        return true
    }

    /** "Cancel" while a job runs. */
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
                else -> Unit
            }
        }
    }

    /** Done or OK on a finished or refused job's result. */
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
