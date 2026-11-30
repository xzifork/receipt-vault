package com.receiptvault.app.ui.trash

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Connects [TrashViewModel] to the stateless [TrashScreen]. [onReceiptClick] opens a receipt in the trash.
 *
 * [showRestoredNotice] is set when a receipt opened from the trash was restored there (its screen closed through
 * Room's report); this screen shows "Receipt restored" once it is on top again and clears the notice through
 * [onRestoredNoticeShown].
 *
 * [onRestored] gets the uuid of a receipt a row's Restore brought back (F1: the list marks it "New"); it is called
 * from the application-scope write, on the main thread, even when this screen has been left meanwhile.
 */
@Composable
fun TrashRoute(
    viewModel: TrashViewModel,
    onBack: () -> Unit,
    onReceiptClick: (receiptId: Long) -> Unit,
    showRestoredNotice: Boolean,
    onRestoredNoticeShown: () -> Unit,
    onRestored: (uuid: String) -> Unit = {},
) {
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val currentOnRestoredNoticeShown by rememberUpdatedState(onRestoredNoticeShown)

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message.text(context.resources))
        }
    }
    LaunchedEffect(showRestoredNotice) {
        if (!showRestoredNotice) return@LaunchedEffect
        // Handed to the view model's messages, whose collector above outlives this effect (clearing the notice
        // restarts this effect, which must not cancel the snackbar).
        viewModel.onReceiptRestoredElsewhere()
        currentOnRestoredNoticeShown()
    }

    TrashScreen(
        rows = rows,
        restoringIds = viewModel.restoringIds,
        isEmptying = viewModel.isEmptying,
        showEmptyTrashDialog = viewModel.isEmptyTrashDialogOpen,
        onBack = onBack,
        onRowClick = onReceiptClick,
        onRestore = { id -> viewModel.onRestore(id, onRestored) },
        onEmptyTrashClick = viewModel::onEmptyTrashClick,
        onEmptyTrashConfirm = viewModel::onEmptyTrashConfirm,
        onEmptyTrashDismiss = viewModel::onEmptyTrashDismiss,
        snackbarHostState = snackbarHostState,
    )
}
