package com.receiptvault.app.ui.backup

import com.receiptvault.app.data.archive.ExportResult
import com.receiptvault.app.data.archive.RestoreRefusal
import com.receiptvault.app.data.archive.RestoreSummary

/**
 * The job surface's states for its screenshots, shared by the light and dark set and the 200 % set. Sizes are as the
 * phone's formatter gives them in the app: with a no-break space.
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

    /** Not saved, with its problem code. */
    val exportFailed = BackupDialogState.ExportNotSaved(code = "export-write")

    /** Not saved because text recognition did not finish its page: close the app from Recents first. */
    val exportRecognitionStuck = BackupDialogState.ExportNotSaved(code = ExportResult.CODE_RECOGNITION_STUCK)

    /** After Cancel: the title alone. */
    val exportCancelled = BackupDialogState.ExportCancelled

    /** The picked file's index is read for the preview: a progress dialog with Cancel. */
    val restoreReading = BackupDialogState.ReadingFile

    /** The import's preview: the export date and the counts. */
    val restorePreview = BackupDialogState.RestoreQuestion("5 Dec 2026, 14:03", toAdd = 12, present = 40)

    /** The preview of a file whose receipts are all on this phone. */
    val restorePreviewNothing = BackupDialogState.RestoreQuestion("5 Dec 2026, 14:03", toAdd = 0, present = 52)

    /** An import before its first report: the first stage, without an amount. */
    val restoreStarting = BackupDialogState.Progress(restore = true, phase = BackupPhase.CHECKING, fraction = null)

    val restoreChecking = BackupDialogState.Progress(
        restore = true,
        phase = BackupPhase.CHECKING,
        fraction = 0.5f,
        sizeDone = "205${NBSP}MB",
        sizeTotal = "409${NBSP}MB",
    )

    val restoreProgress = BackupDialogState.Progress(true, BackupPhase.ADDING, fraction = 0.27f, done = 57, total = 214)

    /** Every row of an import's result, with some added to the trash and one that couldn't be added. */
    val restoreDone = BackupDialogState.RestoreDone(RestoreSummary(added = 10, addedToTrash = 2, present = 202, failed = 1))

    /** The same file imported again: nothing added. */
    val restoreDoneNothing = BackupDialogState.RestoreDone(RestoreSummary(present = 214))

    /** Cancelled while adding: "Added" so far. */
    val restoreCancelled = BackupDialogState.RestoreDone(RestoreSummary(added = 4, present = 53, cancelled = true))

    val errorNewer = BackupDialogState.RestoreError(RestoreRefusal.NEWER, null)

    val errorNoSpace = BackupDialogState.RestoreError(RestoreRefusal.NO_SPACE, "138${NBSP}MB")

    /** Mirrors [exportRecognitionStuck]. */
    val errorRecognitionStuck = BackupDialogState.RestoreError(RestoreRefusal.RECOGNITION_STUCK, null)
}
