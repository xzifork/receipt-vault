package com.receiptvault.app.ui.backup

import android.content.Context
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.receiptvault.app.AppContainer
import com.receiptvault.app.R
import com.receiptvault.app.data.archive.ArchiveJobState
import com.receiptvault.app.data.archive.ArchiveJobs
import com.receiptvault.app.data.archive.ExportPhase
import com.receiptvault.app.data.archive.ExportResult
import com.receiptvault.app.data.archive.RestorePhase
import com.receiptvault.app.data.archive.RestoreRefusal
import com.receiptvault.app.data.archive.RestoreSummary
import java.time.Clock
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** One numbered stage of an export or import, as the job surface names it. */
enum class BackupPhase(@param:StringRes val text: Int) {
    READING_RECEIPTS(R.string.backup_phase_reading_receipts),
    WRITING(R.string.backup_phase_writing),
    VERIFYING(R.string.backup_phase_verifying),
    CHECKING(R.string.backup_phase_checking),

    /** Its amount is "57 of 214 receipts" ([BackupDialogState.Progress.done] of [BackupDialogState.Progress.total]). */
    ADDING(R.string.backup_phase_adding),
}

/**
 * What the full-screen job surface shows (docs/plans/step-4b-ui-polish.md, sections 1.13 and 2.5), ready to display;
 * sizes and the date are formatted. Null (no surface) while [ArchiveJobs] is Idle.
 */
@Immutable
sealed interface BackupDialogState {
    /** A running job: it keeps the screen on and is left only through Cancel. */
    data class Progress(
        val restore: Boolean,
        val phase: BackupPhase,
        /** The current stage's progress from 0 to 1, or null while it is not known (an indeterminate segment). */
        val fraction: Float?,
        /** The sizes of "120 MB of 1.2 GB": done and total; null when there are none. */
        val sizeDone: String? = null,
        val sizeTotal: String? = null,
        val done: Int = 0,
        val total: Int = 0,
        val cancelling: Boolean = false,
    ) : BackupDialogState

    data class ExportSaved(
        val receipts: Int,
        val trashed: Int,
        val pages: Int,
        val size: String,
        val unreadablePages: Int,
        val skippedReceipts: Int,
    ) : BackupDialogState

    /**
     * "Reading the file…" while the picked file is read for the preview: a progress dialog with Cancel, not the job
     * surface, because nothing is imported yet.
     */
    data object ReadingFile : BackupDialogState

    /**
     * The import's preview (docs/plans/step-4f-simplify.md, B1): when the file was exported ([exportDate], formatted in
     * the phone's zone), what the import will add and what is already on this phone. With [toAdd] 0 it is "Nothing to
     * import" with OK only.
     */
    data class RestoreQuestion(val exportDate: String, val toAdd: Int, val present: Int) : BackupDialogState

    /** "Export failed" with "Export again." and the problem [code] (B2). */
    data class ExportNotSaved(val code: String) : BackupDialogState

    /** "Export cancelled": nothing was saved (the unfinished file is deleted); OK only. */
    data object ExportCancelled : BackupDialogState

    data class RestoreDone(val summary: RestoreSummary) : BackupDialogState

    data class RestoreError(val reason: RestoreRefusal, val amountToFree: String?) : BackupDialogState
}

/**
 * F3 (docs/plans/step-4b-ui-polish.md, section 3): a failure whose fix lies outside the app, shown as a dialog with OK
 * until it is acknowledged. Kept in saved state under [BackupViewModel.KEY_BLOCKING_PROBLEM] by its name.
 */
enum class BackupBlockingProblem {
    /** No app can show Android's save screen. */
    SAVE_PICKER_UNAVAILABLE,

    /** No app can show Android's open screen. */
    OPEN_PICKER_UNAVAILABLE,
}

/**
 * The export and import flows' logic (activity-scoped like HomeViewModel, so the save and open screens' results,
 * delivered to the activity, always reach it). Receives the launchers' results, calls [ArchiveJobs] (which holds every
 * job's state in memory only) and maps its state to the job surface's. A screen that cannot be opened becomes a
 * [BackupBlockingProblem] in [savedStateHandle], so its dialog survives rotation and a process killed in the
 * background. All functions are called on the main thread.
 */
class BackupViewModel(
    private val jobs: ArchiveJobs,
    private val clock: Clock,
    private val formatSize: (Long) -> String,
    /** The export time of a file for the preview, for example "5 Dec 2026, 14:03", in the phone's zone. */
    private val formatDate: (Long) -> String,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {

    /** True from a menu tap that opens the save or open screen until its result (or a launch failure) arrives. */
    private var exportLaunchInProgress = false
    private var restoreLaunchInProgress = false

    /** The job surface to show, or null while no job, question or result is showing. */
    val dialog: StateFlow<BackupDialogState?> = jobs.state
        .map(::toDialog)
        .stateIn(viewModelScope, SharingStarted.Eagerly, toDialog(jobs.state.value))

    private val _blockingProblem = MutableStateFlow(
        savedStateHandle.get<String>(KEY_BLOCKING_PROBLEM)?.let { name ->
            BackupBlockingProblem.entries.firstOrNull { it.name == name }
        },
    )

    /** F3: the dialog to show, or null for none. */
    val blockingProblem: StateFlow<BackupBlockingProblem?> = _blockingProblem.asStateFlow()

    /** "Export" tapped: true when the caller should open the save screen now. */
    fun onExportClick(): Boolean {
        if (exportLaunchInProgress || restoreLaunchInProgress || jobs.state.value != ArchiveJobState.Idle) return false
        exportLaunchInProgress = true
        return true
    }

    /** The local date and time for the suggested file name, for example "2026-12-02-1403". */
    fun exportTimestamp(): String = FILE_TIME.format(clock.instant().atZone(clock.zone))

    /** The save screen returned: the new document, or null after Back (then nothing happens). */
    fun onExportDocumentCreated(uri: Uri?) {
        exportLaunchInProgress = false
        if (uri != null) jobs.startExport(uri)
    }

    fun onExportPickerUnavailable() {
        exportLaunchInProgress = false
        setBlockingProblem(BackupBlockingProblem.SAVE_PICKER_UNAVAILABLE)
    }

    /** "Import" tapped: true when the caller should open the open screen now. */
    fun onRestoreClick(): Boolean {
        if (exportLaunchInProgress || restoreLaunchInProgress || jobs.state.value != ArchiveJobState.Idle) return false
        restoreLaunchInProgress = true
        return true
    }

    /** The open screen returned: the picked document, whose preview is prepared (B1), or null after Back. */
    fun onRestoreDocumentPicked(uri: Uri?) {
        restoreLaunchInProgress = false
        if (uri != null) jobs.checkRestore(uri)
    }

    /** Import on the preview: the import starts. */
    fun onConfirmRestore() {
        jobs.confirmRestore()
    }

    fun onRestorePickerUnavailable() {
        restoreLaunchInProgress = false
        setBlockingProblem(BackupBlockingProblem.OPEN_PICKER_UNAVAILABLE)
    }

    /** OK on a blocking problem's dialog: it closes. */
    fun onBlockingProblemAcknowledged() = setBlockingProblem(null)

    /** Cancel while a job runs, or Cancel (and Back) on the preview. */
    fun onCancel() = jobs.cancel()

    /** Done or OK on a result, or OK on "Nothing to import". */
    fun onOk() = jobs.acknowledge()

    private fun setBlockingProblem(problem: BackupBlockingProblem?) {
        savedStateHandle[KEY_BLOCKING_PROBLEM] = problem?.name
        _blockingProblem.value = problem
    }

    private fun toDialog(state: ArchiveJobState): BackupDialogState? = when (state) {
        ArchiveJobState.Idle -> null
        is ArchiveJobState.Exporting -> {
            val progress = state.progress
            if (progress == null) {
                // Before the first report: the first stage, indeterminate.
                BackupDialogState.Progress(false, BackupPhase.READING_RECEIPTS, fraction = null, cancelling = state.cancelling)
            } else {
                // One segment per stage; the amount and the fraction are those of the current stage.
                BackupDialogState.Progress(
                    restore = false,
                    phase = when (progress.phase) {
                        ExportPhase.READING -> BackupPhase.READING_RECEIPTS
                        ExportPhase.WRITING -> BackupPhase.WRITING
                        ExportPhase.VERIFYING -> BackupPhase.VERIFYING
                    },
                    fraction = fraction(progress.bytesDone, progress.bytesTotal),
                    sizeDone = size(progress.bytesDone, progress.bytesTotal),
                    sizeTotal = size(progress.bytesTotal, progress.bytesTotal),
                    cancelling = state.cancelling,
                )
            }
        }
        ArchiveJobState.RestoreChecking -> BackupDialogState.ReadingFile
        is ArchiveJobState.RestoreReady -> BackupDialogState.RestoreQuestion(
            exportDate = formatDate(state.preview.exportedAt.epochMillis),
            toAdd = state.preview.toAdd,
            present = state.preview.present,
        )
        is ArchiveJobState.Restoring -> {
            val progress = state.progress
            when {
                progress == null ->
                    BackupDialogState.Progress(true, BackupPhase.CHECKING, fraction = null, cancelling = state.cancelling)
                progress.phase == RestorePhase.CHECKING -> BackupDialogState.Progress(
                    restore = true,
                    phase = BackupPhase.CHECKING,
                    fraction = fraction(progress.done, progress.total),
                    sizeDone = size(progress.done, progress.total),
                    sizeTotal = size(progress.total, progress.total),
                    cancelling = state.cancelling,
                )
                else -> BackupDialogState.Progress(
                    restore = true,
                    phase = BackupPhase.ADDING,
                    fraction = fraction(progress.done, progress.total),
                    done = progress.done.toInt(),
                    total = progress.total.toInt(),
                    cancelling = state.cancelling,
                )
            }
        }
        is ArchiveJobState.ExportFinished -> when (val result = state.result) {
            is ExportResult.Saved -> BackupDialogState.ExportSaved(
                receipts = result.receiptCount,
                trashed = result.trashedCount,
                pages = result.pageCount,
                size = formatSize(result.fileBytes),
                unreadablePages = result.unreadablePages,
                skippedReceipts = result.skippedReceipts,
            )
            is ExportResult.Failed -> if (result.cancelled) {
                BackupDialogState.ExportCancelled
            } else {
                BackupDialogState.ExportNotSaved(result.code ?: ExportResult.CODE_OTHER)
            }
        }
        is ArchiveJobState.RestoreFinished -> BackupDialogState.RestoreDone(state.summary)
        is ArchiveJobState.RestoreRefused -> BackupDialogState.RestoreError(
            reason = state.reason,
            amountToFree = if (state.reason == RestoreRefusal.NO_SPACE) formatSize(state.bytesToFree) else null,
        )
    }

    /** [bytes] formatted, or null when the stage has no total. */
    private fun size(bytes: Long, total: Long): String? = if (total <= 0) null else formatSize(bytes)

    private fun fraction(done: Long, total: Long): Float = if (total <= 0) 1f else (done.toFloat() / total).coerceIn(0f, 1f)

    companion object {
        private val FILE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd-HHmm")

        /** Saved-state key of F3's blocking problem (a [BackupBlockingProblem] name). */
        internal const val KEY_BLOCKING_PROBLEM = "blocking_problem"

        fun factory(container: AppContainer, context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return viewModelFactory {
                initializer {
                    BackupViewModel(
                        jobs = container.archiveJobs,
                        clock = container.clock,
                        // A no-break space keeps "250 MB" on one line.
                        formatSize = { bytes -> Formatter.formatShortFileSize(appContext, bytes).replace(' ', '\u00A0') },
                        // "5 Dec 2026, 14:03" in the phone's zone, locale and 12/24-hour setting.
                        formatDate = { millis ->
                            DateUtils.formatDateTime(
                                appContext,
                                millis,
                                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or
                                    DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
                            )
                        },
                        savedStateHandle = createSavedStateHandle(),
                    )
                }
            }
        }
    }
}
