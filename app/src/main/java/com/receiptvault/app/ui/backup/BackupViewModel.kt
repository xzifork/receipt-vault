package com.receiptvault.app.ui.backup

import android.content.Context
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn

/** What a backup progress dialog says it is doing. */
enum class BackupPhase(@param:StringRes val text: Int) {
    READING_RECEIPTS(R.string.backup_phase_reading_receipts),
    WRITING(R.string.backup_phase_writing),
    VERIFYING(R.string.backup_phase_verifying),
    READING_BACKUP(R.string.backup_phase_reading_backup),
    CHECKING(R.string.backup_phase_checking),

    /** "Adding receipts… 2 of 3" (a plural; [BackupDialogState.Progress.done] of [BackupDialogState.Progress.total]). */
    ADDING(0),
}

/** The backup dialog, ready to display (docs/plans/step-4-zip-export-restore.md, section 8.1). Sizes are formatted. */
@Immutable
sealed interface BackupDialogState {
    /** A running job: it keeps the screen on and cannot be dismissed except by Cancel. */
    data class Progress(
        val restore: Boolean,
        val phase: BackupPhase,
        /** 0…1, or null for an indeterminate bar. */
        val fraction: Float?,
        /** The sizes of "120 MB of 1.2 GB": done and total; null when there are none. */
        val sizeDone: String? = null,
        val sizeTotal: String? = null,
        val done: Int = 0,
        val total: Int = 0,
        val cancelling: Boolean = false,
    ) : BackupDialogState

    data class RestoreQuestion(
        val backupDate: String,
        val receiptCount: Int,
        val toAdd: Int,
        val differing: Int,
        val needed: String,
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

/** One-shot messages, shown as a snackbar on the list. */
enum class BackupMessage(@param:StringRes val text: Int) {
    EXPORT_PICKER_UNAVAILABLE(R.string.export_picker_unavailable),
    RESTORE_PICKER_UNAVAILABLE(R.string.restore_picker_unavailable),
}

/**
 * The backup flows' logic (activity-scoped like HomeViewModel, so the save and open screens' results, delivered to the
 * activity, always reach it). Receives the launchers' results, calls [ArchiveJobs] (which holds every job's state,
 * including the restore question's file, in memory only) and maps its state to the dialog's. All functions are called
 * on the main thread.
 */
class BackupViewModel(
    private val jobs: ArchiveJobs,
    private val clock: Clock,
    private val formatSize: (Long) -> String,
    private val formatDateTime: (Long) -> String,
) : ViewModel() {

    private val messageChannel = Channel<BackupMessage>(Channel.BUFFERED)

    /** True from a menu tap that opens the save screen until its result (or a launch failure) arrives. */
    private var exportLaunchInProgress = false
    private var restoreLaunchInProgress = false

    val messages: Flow<BackupMessage> = messageChannel.receiveAsFlow()

    /** The dialog to show, or null for none. */
    val dialog: StateFlow<BackupDialogState?> = jobs.state
        .map(::toDialog)
        .stateIn(viewModelScope, SharingStarted.Eagerly, toDialog(jobs.state.value))

    /** "Export backup" tapped: true when the caller should open the save screen now. */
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
        messageChannel.trySend(BackupMessage.EXPORT_PICKER_UNAVAILABLE)
    }

    /** "Restore from backup" tapped: true when the caller should open the open screen now. */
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
        messageChannel.trySend(BackupMessage.RESTORE_PICKER_UNAVAILABLE)
    }

    fun onConfirmRestore() {
        jobs.confirmRestore()
    }

    fun onDismissQuestion() = jobs.dismissRestore()

    fun onCancel() = jobs.cancel()

    fun onOk() = jobs.acknowledge()

    private fun toDialog(state: ArchiveJobState): BackupDialogState? = when (state) {
        ArchiveJobState.Idle -> null
        is ArchiveJobState.Exporting -> {
            val progress = state.progress
            if (progress == null) {
                BackupDialogState.Progress(false, BackupPhase.READING_RECEIPTS, fraction = null, cancelling = state.cancelling)
            } else {
                // One bar across the first read, the write and the check; the sizes are those of the current phase.
                val index = progress.phase.ordinal
                val within = if (progress.bytesTotal > 0) progress.bytesDone.toFloat() / progress.bytesTotal else 1f
                BackupDialogState.Progress(
                    restore = false,
                    phase = when (progress.phase) {
                        ExportPhase.READING -> BackupPhase.READING_RECEIPTS
                        ExportPhase.WRITING -> BackupPhase.WRITING
                        ExportPhase.VERIFYING -> BackupPhase.VERIFYING
                    },
                    fraction = ((index + within.coerceIn(0f, 1f)) / ExportPhase.entries.size),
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
                differing = preview.differing,
                needed = formatSize(preview.bytesNeeded),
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

    /** [bytes] formatted, or null when the phase has no total. */
    private fun size(bytes: Long, total: Long): String? = if (total <= 0) null else formatSize(bytes)

    private fun fraction(done: Long, total: Long): Float = if (total <= 0) 1f else (done.toFloat() / total).coerceIn(0f, 1f)

    companion object {
        private val FILE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("uuuu-MM-dd-HHmm")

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
                                DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or
                                    DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
                            )
                        },
                    )
                }
            }
        }
    }
}
