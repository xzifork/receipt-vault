package com.receiptvault.app.ui.home

import android.content.res.Resources
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.receiptvault.app.R
import com.receiptvault.app.data.GallerySaveJobs
import com.receiptvault.app.ui.backup.BackupUi
import com.receiptvault.app.ui.detail.GallerySaveOutcomeHost
import com.receiptvault.app.ui.error.DatabaseErrorScreen

/**
 * Connects [HomeViewModel], the document scanner and the photo picker to the stateless [HomeScreen]. The
 * [scanLauncher] and [importLauncher] are created by the caller with [rememberScanLauncher] and
 * [rememberImportLauncher], wired to the same view model. [onReceiptClick] opens a receipt and returns whether it did
 * (a second tap while one opens is ignored), so only an opened receipt loses its "New" mark (F1); [onTrashClick] opens
 * the trash. [backup] connects the Backup panel's "Back up" and "Restore" to the save and open screens (both off while
 * a job is not idle: running, its question or its result is showing). When no app can show those screens, the job
 * surface's route shows F3's dialog (BackupRoute), not the list. A save to the gallery ([galleryJobs]) that finishes
 * while the list is on top shows its message here.
 *
 * [viewModel] is the activity-scoped instance, passed in explicitly: an instance created here with viewModel()
 * would be scoped to the navigation entry and would never see a scan or picker result delivered to the activity's
 * instance.
 */
@Composable
fun HomeRoute(
    viewModel: HomeViewModel,
    scanLauncher: ScanLauncher,
    importLauncher: ImportLauncher,
    onReceiptClick: (receiptId: Long) -> Boolean,
    onTrashClick: () -> Unit,
    backup: BackupUi? = null,
    galleryJobs: GallerySaveJobs? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    // Null exactly while the backup jobs are Idle.
    val backupSurface = backup?.viewModel?.dialog?.collectAsState()?.value

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbarHostState.showHomeMessage(message, context.resources)
        }
    }

    // A save to the gallery that finished after its receipt screen was left (step 4c), shown while the list is on top
    // and not covered by the backup job surface (its dialog must never appear over the surface).
    GallerySaveOutcomeHost(galleryJobs, snackbarHostState, enabled = backupSurface == null)

    if (state.loadFailed) {
        // The list query failed after the database opened (logged by HomeViewModel under "HomeListLoad"). The view
        // model has also set the database status to FAILED, so AppContent switches to the same screen; this
        // covers the frame in between. An open failure never gets here, AppContent shows the error screen for it.
        DatabaseErrorScreen()
        return
    }
    HomeScreen(
        items = state.listItems,
        isSaving = state.isSaving,
        showScanHint = state.showScanHint,
        onScanClick = { if (viewModel.onScanClick()) scanLauncher.launch() },
        onImportClick = { if (viewModel.onImportClick()) importLauncher.launch() },
        onScanHintConfirm = { if (viewModel.onScanHintConfirmed()) scanLauncher.launch() },
        onScanHintDismiss = viewModel::onScanHintDismissed,
        onReceiptClick = { id ->
            if (onReceiptClick(id)) {
                state.receipts?.firstOrNull { it.id == id }?.let { viewModel.onReceiptOpened(it.uuid) }
            }
        },
        importChoiceCount = state.importChoiceCount,
        onCombine = viewModel::onCombineChosen,
        onImportSeparately = viewModel::onImportSeparatelyChosen,
        onImportChoiceDismiss = viewModel::onImportChoiceDismissed,
        scrollToReceiptUuid = state.scrollToReceiptUuid,
        onScrolledToReceipt = viewModel::onScrolledToReceipt,
        onTrashClick = onTrashClick,
        onExportClick = {
            if (backup != null && backup.viewModel.onExportClick()) {
                backup.exportLauncher.launch(context.getString(R.string.export_file_name, backup.viewModel.exportTimestamp()))
            }
        },
        onRestoreClick = {
            if (backup != null && backup.viewModel.onRestoreClick()) backup.restoreLauncher.launch()
        },
        backupEnabled = backup != null && backupSurface == null,
        blockingProblem = state.blockingProblem,
        onBlockingProblemOk = viewModel::onBlockingProblemAcknowledged,
        snackbarHostState = snackbarHostState,
    )
}

/**
 * Shows [message] as a snackbar: a message that [stays until dismissed][HomeMessage.staysUntilDismissed] ("Couldn't
 * save the receipt.", "3 of 5 photos imported…") has a ✕ and no time limit; every other one goes after a short time.
 */
internal suspend fun SnackbarHostState.showHomeMessage(message: HomeMessage, resources: Resources) {
    val stays = message.staysUntilDismissed
    showSnackbar(
        message = message.text(resources),
        withDismissAction = stays,
        duration = if (stays) SnackbarDuration.Indefinite else SnackbarDuration.Short,
    )
}
