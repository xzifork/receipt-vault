package com.receiptvault.app.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.receiptvault.app.R

/**
 * Connects [ReceiptDetailViewModel] to the stateless [ReceiptDetailScreen].
 *
 * [onClose] leaves the screen (back arrow, or the receipt no longer exists). The screen closes on its own only
 * when Room reports that the row does not exist ([DetailContent.NotFound]), never while loading or after a query
 * failure.
 */
@Composable
fun ReceiptDetailRoute(viewModel: ReceiptDetailViewModel, onClose: () -> Unit) {
    val content by viewModel.content.collectAsStateWithLifecycle()
    val currentOnClose by rememberUpdatedState(onClose)
    LaunchedEffect(content) {
        if (content is DetailContent.NotFound) currentOnClose()
    }

    val loaded = content as? DetailContent.Loaded
    if (loaded == null) {
        // Loading (normally a few milliseconds), or about to close: a plain background, no spinner flash.
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        )
        return
    }

    val snackbarHostState = remember { SnackbarHostState() }
    if (viewModel.deleteFailed) {
        val message = stringResource(R.string.detail_delete_failed)
        LaunchedEffect(Unit) {
            snackbarHostState.showSnackbar(message)
            viewModel.onDeleteFailedShown()
        }
    }

    ReceiptDetailScreen(
        receipt = loaded.receipt,
        isDeleting = viewModel.isDeleting,
        showDeleteDialog = viewModel.isDeleteDialogOpen,
        // Shown only once the receipt has loaded, so after process death the dialog reopens with its draft then.
        noteDialog = if (viewModel.isNoteDialogOpen) {
            NoteDialogState(
                text = viewModel.noteDraft,
                isSaving = viewModel.isNoteSaving,
                showError = viewModel.noteSaveFailed,
            )
        } else {
            null
        },
        onBack = onClose,
        onDeleteClick = viewModel::onDeleteClick,
        onDeleteConfirm = viewModel::onDeleteConfirm,
        onDeleteDismiss = viewModel::onDeleteDismiss,
        onEditNoteClick = viewModel::onEditNoteClick,
        onNoteTextChange = viewModel::onNoteDraftChange,
        onNoteSave = viewModel::onNoteSave,
        onNoteCancel = viewModel::onNoteCancel,
        snackbarHostState = snackbarHostState,
    )
}
