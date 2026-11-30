package com.receiptvault.app.ui.backup

import com.receiptvault.app.data.archive.RestoreRefusal
import com.receiptvault.app.data.archive.RestoreSummary

/**
 * The job surface's states for its screenshots (docs/plans/step-4b-ui-polish.md, section 6.1), shared by the light and
 * dark set and the 200 % set. Sizes are as the phone's formatter gives them in the app: with a no-break space; the
 * date is in the app's format for en-US.
 */
object BackupSamples {
    private const val NBSP = " "

    val exportReading = BackupDialogState.Progress(restore = false, phase = BackupPhase.READING_RECEIPTS, fraction = null)

    val exportProgress = BackupDialogState.Progress(
        restore = false,
        phase = BackupPhase.WRITING,
        fraction = 0.4f,
        sizeDone = "165${NBSP}MB",
        sizeTotal = "412${NBSP}MB",
    )

    val exportCancelling = exportProgress.copy(cancelling = true)

    /** Every row: receipts with some in the trash, pages, both kinds left out, the size. */
    val exportDone = BackupDialogState.ExportSaved(214, 3, 391, "412${NBSP}MB", unreadablePages = 2, skippedReceipts = 1)

    /** An unfinished file left where it was saved, with a problem code. */
    val exportFailed = BackupDialogState.ExportNotSaved(
        cancelled = false,
        code = "export-write",
        fileDeleted = false,
        fileName = "receipt-vault-backup-2026-11-29-1842.zip",
    )

    /** Failed before anything was written: the chosen file is as it was. */
    val exportFailedUntouched = BackupDialogState.ExportNotSaved(
        cancelled = false,
        code = "export-read",
        fileDeleted = false,
        fileName = null,
        fileUntouched = true,
    )

    val exportCancelled = BackupDialogState.ExportNotSaved(
        cancelled = true,
        code = null,
        fileDeleted = true,
        fileName = "receipt-vault-backup-2026-11-29-1842.zip",
    )

    val restoreReading = BackupDialogState.Progress(restore = true, phase = BackupPhase.READING_BACKUP, fraction = null)

    /** Every row: 11 + 202 + 1 = 214. */
    val restoreQuestion = BackupDialogState.RestoreQuestion(
        backupDate = "Sun, Nov 1, 2026, 9:05 PM",
        receiptCount = 214,
        toAdd = 11,
        present = 202,
        differing = 2,
        expired = 1,
        needed = "38${NBSP}MB",
        free = "9.4${NBSP}GB",
    )

    val restoreQuestionNothing = restoreQuestion.copy(toAdd = 0, present = 213, needed = null)

    val restoreChecking = BackupDialogState.Progress(
        restore = true,
        phase = BackupPhase.CHECKING,
        fraction = 0.5f,
        sizeDone = "205${NBSP}MB",
        sizeTotal = "409${NBSP}MB",
    )

    val restoreProgress = BackupDialogState.Progress(true, BackupPhase.ADDING, fraction = 0.27f, done = 57, total = 214)

    /** Every row of a finished restore, with one that couldn't be restored. */
    val restoreDone = BackupDialogState.RestoreDone(
        RestoreSummary(
            RestoreSummary.Outcome.FINISHED,
            added = 10,
            addedToTrash = 2,
            present = 202,
            repairedPages = 3,
            differing = 2,
            expired = 1,
            failed = 1,
            planned = 11,
        ),
    )

    val restoreStopped = BackupDialogState.RestoreDone(
        RestoreSummary(RestoreSummary.Outcome.STOPPED, added = 40, present = 3, planned = 120),
    )

    /** Stopped while it only repaired pages of receipts already here. */
    val restoreStoppedRepairs = BackupDialogState.RestoreDone(
        RestoreSummary(RestoreSummary.Outcome.STOPPED, present = 5, repairedPages = 2, planned = 0),
    )

    val restoreCancelled = BackupDialogState.RestoreDone(RestoreSummary(RestoreSummary.Outcome.CANCELLED))

    val errorNewer = BackupDialogState.RestoreError(RestoreRefusal.NEWER, null)

    val errorNoSpace = BackupDialogState.RestoreError(RestoreRefusal.NO_SPACE, "138${NBSP}MB")
}
