package com.receiptvault.app.ui.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.receiptvault.app.R
import com.receiptvault.app.data.archive.RestoreRefusal
import com.receiptvault.app.data.archive.RestoreSummary

object BackupTestTags {
    const val DIALOG = "backup_dialog"
    const val PROGRESS = "backup_progress"
    const val PHASE = "backup_phase"
    const val SIZE = "backup_size"
    const val MESSAGE = "backup_message"
    const val CANCEL = "backup_cancel"
    const val RESTORE = "backup_restore"
    const val OK = "backup_ok"
}

/** Shows [BackupViewModel]'s dialog, if any. Shown by AppContent over every screen while the database is READY. */
@Composable
fun BackupRoute(viewModel: BackupViewModel) {
    val state by viewModel.dialog.collectAsStateWithLifecycle()
    state?.let {
        BackupDialog(
            state = it,
            onCancel = viewModel::onCancel,
            onRestore = viewModel::onConfirmRestore,
            onDismissQuestion = viewModel::onDismissQuestion,
            onOk = viewModel::onOk,
        )
    }
}

/**
 * Every backup dialog (docs/plans/step-4-zip-export-restore.md, sections 1 and 8.1), stateless:
 * - a running job's progress: its phase, a bar, the sizes, "Keep the app open until it is done." and Cancel. It keeps
 *   the screen on while it shows (section 6.1) and cannot be dismissed by Back or a tap outside; Cancel is the way out;
 * - the restore question (Cancel / Restore; Back cancels, a tap outside does nothing);
 * - the export's result, the restore's summary, and a file that cannot be restored: they stay until OK.
 */
@Composable
fun BackupDialog(
    state: BackupDialogState,
    onCancel: () -> Unit,
    onRestore: () -> Unit,
    onDismissQuestion: () -> Unit,
    onOk: () -> Unit,
) {
    when (state) {
        is BackupDialogState.Progress -> ProgressDialog(state, onCancel)
        is BackupDialogState.RestoreQuestion -> RestoreQuestionDialog(state, onRestore, onDismissQuestion)
        is BackupDialogState.ExportSaved -> ResultDialog(stringResource(R.string.export_done_title), exportSavedLines(state), onOk)
        is BackupDialogState.ExportNotSaved -> ResultDialog(
            stringResource(R.string.export_failed_title),
            exportNotSavedLines(state),
            onOk,
        )
        is BackupDialogState.RestoreDone -> ResultDialog(
            stringResource(
                when (state.summary.outcome) {
                    RestoreSummary.Outcome.FINISHED -> R.string.restore_done_title
                    RestoreSummary.Outcome.STOPPED -> R.string.restore_stopped_title
                    RestoreSummary.Outcome.CANCELLED -> R.string.restore_cancelled_title
                },
            ),
            restoreDoneLines(state.summary),
            onOk,
        )
        is BackupDialogState.RestoreError -> ResultDialog(stringResource(R.string.restore_error_title), restoreErrorLines(state), onOk)
    }
}

/** Keeps the screen on while composed: `View.keepScreenOn`, the Compose form of FLAG_KEEP_SCREEN_ON. */
@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
private fun ProgressDialog(state: BackupDialogState.Progress, onCancel: () -> Unit) {
    KeepScreenOn()
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        modifier = Modifier.testTag(BackupTestTags.DIALOG),
        title = { Text(stringResource(if (state.restore) R.string.restore_title else R.string.export_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = if (state.phase == BackupPhase.ADDING) {
                        pluralStringResource(R.plurals.backup_phase_adding, state.total, state.done, state.total)
                    } else {
                        stringResource(state.phase.text)
                    },
                    modifier = Modifier.testTag(BackupTestTags.PHASE),
                )
                val progressModifier = Modifier
                    .fillMaxWidth()
                    .testTag(BackupTestTags.PROGRESS)
                if (state.fraction == null) {
                    LinearProgressIndicator(modifier = progressModifier)
                } else {
                    LinearProgressIndicator(progress = { state.fraction }, modifier = progressModifier)
                }
                if (state.sizeDone != null && state.sizeTotal != null) {
                    Text(
                        text = stringResource(R.string.backup_progress_size, state.sizeDone, state.sizeTotal),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag(BackupTestTags.SIZE),
                    )
                }
                Text(stringResource(R.string.backup_keep_open))
            }
        },
        confirmButton = {
            TextButton(
                onClick = onCancel,
                enabled = !state.cancelling,
                modifier = Modifier.testTag(BackupTestTags.CANCEL),
            ) {
                Text(stringResource(if (state.cancelling) R.string.backup_cancelling else R.string.backup_cancel))
            }
        },
    )
}

@Composable
private fun RestoreQuestionDialog(state: BackupDialogState.RestoreQuestion, onRestore: () -> Unit, onDismiss: () -> Unit) {
    val lines = buildList {
        add(pluralStringResource(R.plurals.restore_confirm_backup, state.receiptCount, state.backupDate, state.receiptCount))
        add(
            if (state.toAdd > 0) {
                pluralStringResource(R.plurals.restore_confirm_adds, state.toAdd, state.toAdd)
            } else {
                stringResource(R.string.restore_confirm_nothing)
            },
        )
        if (state.differing > 0) add(pluralStringResource(R.plurals.restore_confirm_differ, state.differing, state.differing))
        add(stringResource(R.string.restore_confirm_unchanged))
        add(stringResource(R.string.restore_confirm_space, state.needed, state.free))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false),
        modifier = Modifier.testTag(BackupTestTags.DIALOG),
        title = { Text(stringResource(R.string.restore_confirm_title)) },
        text = { Lines(lines) },
        confirmButton = {
            TextButton(onClick = onRestore, modifier = Modifier.testTag(BackupTestTags.RESTORE)) {
                Text(stringResource(R.string.restore_confirm_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag(BackupTestTags.CANCEL)) {
                Text(stringResource(R.string.backup_cancel))
            }
        },
    )
}

@Composable
private fun ResultDialog(title: String, lines: List<String>, onOk: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        modifier = Modifier.testTag(BackupTestTags.DIALOG),
        title = { Text(title) },
        text = { Lines(lines) },
        confirmButton = {
            TextButton(onClick = onOk, modifier = Modifier.testTag(BackupTestTags.OK)) {
                Text(stringResource(R.string.backup_ok))
            }
        },
    )
}

/** The dialog's text, one paragraph per line, scrollable when it does not fit. */
@Composable
private fun Lines(lines: List<String>) {
    val scroll = rememberScrollState()
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .verticalScroll(scroll)
            .testTag(BackupTestTags.MESSAGE),
    ) {
        lines.forEach { Text(it) }
    }
}

@Composable
private fun exportSavedLines(state: BackupDialogState.ExportSaved): List<String> {
    val receipts = pluralStringResource(R.plurals.export_done_receipts, state.receipts, state.receipts)
    val receiptsPart = if (state.trashed > 0) stringResource(R.string.export_done_trashed, receipts, state.trashed) else receipts
    val pages = pluralStringResource(R.plurals.receipt_page_count, state.pages, state.pages)
    return buildList {
        add(stringResource(R.string.export_done_summary, receiptsPart, pages, state.size) + " " + stringResource(R.string.export_done_checked))
        if (state.unreadablePages > 0) {
            add(pluralStringResource(R.plurals.export_done_unreadable, state.unreadablePages, state.unreadablePages))
        }
        if (state.skippedReceipts > 0) {
            add(pluralStringResource(R.plurals.export_done_skipped_receipts, state.skippedReceipts, state.skippedReceipts))
        }
        add(stringResource(R.string.export_done_hint))
        add(stringResource(R.string.export_not_encrypted))
    }
}

@Composable
private fun exportNotSavedLines(state: BackupDialogState.ExportNotSaved): List<String> = buildList {
    add(stringResource(if (state.cancelled) R.string.export_cancelled else R.string.export_failed_message))
    add(
        when {
            state.fileUntouched -> stringResource(R.string.export_failed_file_untouched)
            state.fileDeleted -> stringResource(R.string.export_failed_deleted)
            state.fileName != null -> stringResource(R.string.export_failed_file_left, state.fileName)
            else -> stringResource(R.string.export_failed_file_left_unnamed)
        },
    )
    state.code?.let { add(stringResource(R.string.backup_error_code, it)) }
}

@Composable
private fun restoreDoneLines(summary: RestoreSummary): List<String> = buildList {
    when (summary.outcome) {
        RestoreSummary.Outcome.CANCELLED -> {
            add(stringResource(R.string.restore_error_nothing_changed))
            return@buildList
        }
        RestoreSummary.Outcome.STOPPED -> if (summary.planned > 0) {
            add(pluralStringResource(R.plurals.restore_stopped_added, summary.planned, summary.added, summary.planned))
        }
        RestoreSummary.Outcome.FINISHED -> add(
            if (summary.addedToTrash > 0) {
                pluralStringResource(R.plurals.restore_done_added_trash, summary.added, summary.added, summary.addedToTrash)
            } else {
                pluralStringResource(R.plurals.restore_done_added, summary.added, summary.added)
            },
        )
    }
    if (summary.present > 0) add(pluralStringResource(R.plurals.restore_done_present, summary.present, summary.present))
    if (summary.repairedPages > 0) {
        add(pluralStringResource(R.plurals.restore_done_repaired, summary.repairedPages, summary.repairedPages))
    }
    if (summary.differing > 0) add(pluralStringResource(R.plurals.restore_done_differ, summary.differing, summary.differing))
    if (summary.expired > 0) add(pluralStringResource(R.plurals.restore_done_expired, summary.expired, summary.expired))
    if (summary.failed > 0) add(pluralStringResource(R.plurals.restore_done_failed, summary.failed, summary.failed))
    if (summary.outcome == RestoreSummary.Outcome.STOPPED) {
        add(
            stringResource(
                if (summary.planned > 0) R.string.restore_stopped_message else R.string.restore_stopped_message_repairs,
            ),
        )
    }
}

@Composable
private fun restoreErrorLines(state: BackupDialogState.RestoreError): List<String> = buildList {
    add(
        when (state.reason) {
            RestoreRefusal.NOT_BACKUP -> stringResource(R.string.restore_error_not_backup)
            RestoreRefusal.NEWER -> stringResource(R.string.restore_error_newer)
            RestoreRefusal.DAMAGED -> stringResource(R.string.restore_error_damaged)
            RestoreRefusal.UNREADABLE -> stringResource(R.string.restore_error_unreadable)
            RestoreRefusal.NO_SPACE -> stringResource(R.string.restore_error_no_space, state.amountToFree.orEmpty())
            RestoreRefusal.OTHER -> stringResource(R.string.restore_error_other)
        },
    )
    add(stringResource(R.string.restore_error_nothing_changed))
    add(stringResource(R.string.backup_error_code, state.reason.code))
}
