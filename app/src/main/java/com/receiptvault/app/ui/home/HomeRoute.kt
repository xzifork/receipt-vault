package com.receiptvault.app.ui.home

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.receiptvault.app.R
import com.receiptvault.app.ui.backup.BackupUi
import com.receiptvault.app.ui.error.DatabaseErrorScreen

/**
 * Connects [HomeViewModel], the document scanner and the photo picker to the stateless [HomeScreen]. The
 * [scanLauncher] and [importLauncher] are created by the caller with [rememberScanLauncher] and
 * [rememberImportLauncher], wired to the same view model. [onReceiptClick] opens a receipt; [onTrashClick] opens the
 * trash. [backup] connects the ⋮ menu's "Export backup" and "Restore from backup" to the save and open screens; its
 * messages (no app to show them) share the list's snackbar.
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
    onReceiptClick: (receiptId: Long) -> Unit,
    onTrashClick: () -> Unit,
    backup: BackupUi? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message.text(context.resources))
        }
    }
    if (backup != null) {
        LaunchedEffect(backup.viewModel) {
            backup.viewModel.messages.collect { message -> snackbarHostState.showSnackbar(context.getString(message.text)) }
        }
    }

    if (state.loadFailed) {
        // The list query failed after the database opened (logged by HomeViewModel under "HomeListLoad"). The view
        // model has also set the database status to FAILED, so AppContent switches to the same screen; this
        // covers the frame in between. An open failure never gets here, AppContent shows the error screen for it.
        DatabaseErrorScreen()
        return
    }
    HomeScreen(
        receipts = state.receipts,
        isSaving = state.isSaving,
        showScanHint = state.showScanHint,
        onScanClick = { if (viewModel.onScanClick()) scanLauncher.launch() },
        onImportClick = { if (viewModel.onImportClick()) importLauncher.launch() },
        onScanHintConfirm = { if (viewModel.onScanHintConfirmed()) scanLauncher.launch() },
        onScanHintDismiss = viewModel::onScanHintDismissed,
        onReceiptClick = onReceiptClick,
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
        snackbarHostState = snackbarHostState,
    )
}
