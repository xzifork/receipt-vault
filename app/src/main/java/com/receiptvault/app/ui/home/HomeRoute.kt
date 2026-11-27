package com.receiptvault.app.ui.home

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.receiptvault.app.ui.error.DatabaseErrorScreen

/**
 * Connects [HomeViewModel] and the document scanner to the stateless [HomeScreen]. The [scanLauncher] is created
 * by the caller with [rememberScanLauncher], wired to the same view model. [onReceiptClick] opens a receipt.
 *
 * [viewModel] is the activity-scoped instance, passed in explicitly: an instance created here with viewModel()
 * would be scoped to the navigation entry and would never see a scan result delivered to the activity's instance.
 */
@Composable
fun HomeRoute(viewModel: HomeViewModel, scanLauncher: ScanLauncher, onReceiptClick: (receiptId: Long) -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(context.getString(message.text))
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
        onScanHintConfirm = { if (viewModel.onScanHintConfirmed()) scanLauncher.launch() },
        onScanHintDismiss = viewModel::onScanHintDismissed,
        onReceiptClick = onReceiptClick,
        snackbarHostState = snackbarHostState,
    )
}
