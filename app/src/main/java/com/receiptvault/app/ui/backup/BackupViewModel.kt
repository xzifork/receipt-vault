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

/** One numbered stage of a backup job, as the job surface names it. */
enum class BackupPhase(@param:StringRes val text: Int) {
    READING_RECEIPTS(R.string.backup_phase_reading_receipts),
    WRITING(R.string.backup_phase_writing),
    VERIFYING(R.string.backup_phase_verifying),
    READING_BACKUP(R.string.backup_phase_reading_backup),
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
    /** A running job, or one reading: it keeps the screen on and is left only through Cancel. */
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

    /**
     * The restore question. [toAdd] + [present] + [expired] == [receiptCount] (F4); [differing] is part of [present].
     * [needed] is null when the receipts to add need no space.
     */
    data class RestoreQuestion(
        val backupDate: String,
        val receiptCount: Int,
        val toAdd: Int,
        val present: Int,
        val differing: Int,
        val expired: Int,
        val needed: String?,
        val free: String,
    ) : BackupDialogState

    data class ExportSaved(
        val receipts: Int,
        val trashed: Int,
        val pages: Int,
        val size: String,
        val unreadablePages: Int,
        val skippedReceipts: Int,
    ) : BackupDialogState

    data class ExportNotSaved(
        val cancelled: Boolean,
        val code: String?,
        val fileDeleted: Boolean,
        val fileName: String?,
        /** The chosen file was never opened for writing and is exactly as it was. */
        val fileUntouched: Boolean = false,
    ) : BackupDialogState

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
 * The backup flows' logic (activity-scoped like HomeViewModel, so the save and open screens' results, delivered to the
 * activity, always reach it). Receives the launchers' results, calls [ArchiveJobs] (which holds every job's state,
 * including the restore question's file, in memory only) and maps its state to the job surface's. A screen that cannot
 * be opened becomes a [BackupBlockingProblem] in [savedStateHandle], so its dialog survives rotation and a process
 * killed in the background. All functions are called on the main thread.
 */
class BackupViewModel(
    private val jobs: ArchiveJobs,
    private val clock: Clock,
    private val formatSize: (Long) -> String,
    private val formatDateTime: (Long) -> String,
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {

    /** True from a panel tap that opens the save screen until its result (or a launch failure) arrives. */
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

    /** "Back up" tapped: true when the caller should open the save screen now. */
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

    /** "Restore" tapped: true when the caller should open the open screen now. */
    fun onRestoreClick(): Boolean {
        if (exportLaunchInProgress || restoreLaunchInProgress || jobs.state.value != ArchiveJobState.Idle) return false
        restoreLaunchInProgress = true
        return true
    }

    /** The open screen returned: the picked document, or null after Back (then nothing happens). */
    fun onRestoreDocumentPicked(uri: Uri?) {
        restoreLaunchInProgress = false
        if (uri != null) jobs.checkRestore(uri)
    }

    fun onRestorePickerUnavailable() {
        restoreLaunchInProgress = false
        setBlockingProblem(BackupBlockingProblem.OPEN_PICKER_UNAVAILABLE)
    }

    /** OK on a blocking problem's dialog: it closes. */
    fun onBlockingProblemAcknowledged() = setBlockingProblem(null)

    fun onConfirmRestore() {
        jobs.confirmRestore()
    }

    fun onDismissQuestion() = jobs.dismissRestore()

    fun onCancel() = jobs.cancel()

    /** Done or OK on a result. */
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
        ArchiveJobState.RestoreChecking -> BackupDialogState.Progress(true, BackupPhase.READING_BACKUP, fraction = null)
        is ArchiveJobState.RestoreReady -> state.preview.let { preview ->
            BackupDialogState.RestoreQuestion(
                backupDate = formatDateTime(preview.exportedAt.epochMillis),
                receiptCount = preview.receiptCount,
                toAdd = preview.toAdd,
                present = preview.present,
                differing = preview.differing,
                expired = preview.expired,
                needed = if (preview.bytesNeeded > 0) formatSize(preview.bytesNeeded) else null,
                free = formatSize(preview.bytesFree),
            )
        }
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
            is ExportResult.Failed -> BackupDialogState.ExportNotSaved(
                cancelled = result.cancelled,
                code = result.code,
                fileDeleted = result.fileDeleted,
                fileName = result.fileName,
                fileUntouched = result.fileUntouched,
            )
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
                        formatDateTime = { millis ->
                            DateUtils.formatDateTime(
                                appContext,
                                millis,
                                DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or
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
