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
 * Connects [ReceiptDetailViewModel] to the stateless [ReceiptDetailScreen], in either mode.
 *
 * [onBack] leaves the screen with the app bar's back arrow (a user Back, like the system Back). [onClose] leaves it
 * because Room reports a state this screen does not show: the screen closes on its own only on what Room successfully
 * reports ([DetailContent.Closed]), never while loading or after a query failure. Before closing it calls
 * [onMovedToTrash] (opened from the list, the receipt is now in the trash) or [onRestored] (opened from the trash, the
 * receipt is now out of it; with the receipt's uuid, for F1's "New" mark) once, so the screen below shows the message.
 *
 * [infoStripExpanded] is whether the info strip is expanded; the caller keeps it (one remembered flag for every
 * receipt opened from the list, and a separate one, starting collapsed, for a receipt opened from the trash).
 */
@Composable
fun ReceiptDetailRoute(
    viewModel: ReceiptDetailViewModel,
    onClose: () -> Unit,
    onMovedToTrash: () -> Unit = {},
    onRestored: (uuid: String?) -> Unit = {},
    infoStripExpanded: Boolean = false,
    onInfoStripExpandedChange: (Boolean) -> Unit = {},
    onBack: () -> Unit = onClose,
) {
    val content by viewModel.content.collectAsStateWithLifecycle()
    val currentOnClose by rememberUpdatedState(onClose)
    val currentOnMovedToTrash by rememberUpdatedState(onMovedToTrash)
    val currentOnRestored by rememberUpdatedState(onRestored)
    LaunchedEffect(content) {
        val closed = content as? DetailContent.Closed ?: return@LaunchedEffect
        when (closed.reason) {
            CloseReason.MOVED_TO_TRASH -> currentOnMovedToTrash()
            CloseReason.RESTORED -> currentOnRestored(viewModel.receiptUuid)
            CloseReason.GONE -> Unit
        }
        currentOnClose()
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
    val failure = viewModel.writeFailure
    if (failure != null) {
        val message = stringResource(
            when (failure) {
                WriteFailure.MOVE_TO_TRASH -> R.string.detail_move_to_trash_failed
                WriteFailure.RESTORE -> R.string.restore_failed
                WriteFailure.DELETE_PERMANENTLY -> R.string.delete_permanently_failed
            },
        )
        LaunchedEffect(failure) {
            snackbarHostState.showSnackbar(message)
            viewModel.onWriteFailureShown()
        }
    }

    ReceiptDetailScreen(
        receipt = loaded.receipt,
        trash = loaded.trash,
        isWriting = viewModel.isWriting,
        showMoveToTrashDialog = viewModel.isMoveToTrashDialogOpen,
        showDeletePermanentlyDialog = viewModel.isDeletePermanentlyDialogOpen,
        // Shown only once the receipt has loaded, so after process death the editor reopens with its draft (and its
        // "Discard changes?" question) then.
        noteEditor = if (viewModel.isNoteDialogOpen) {
            NoteEditorState(
                text = viewModel.noteDraft,
                isSaving = viewModel.isNoteSaving,
                showError = viewModel.noteSaveFailed,
                showDiscardQuestion = viewModel.isDiscardDialogOpen,
            )
        } else {
            null
        },
        onBack = onBack,
        onMoveToTrashClick = viewModel::onMoveToTrashClick,
        onMoveToTrashConfirm = viewModel::onMoveToTrashConfirm,
        onMoveToTrashDismiss = viewModel::onMoveToTrashDismiss,
        onRestoreClick = viewModel::onRestoreClick,
        onDeletePermanentlyClick = viewModel::onDeletePermanentlyClick,
        onDeletePermanentlyConfirm = viewModel::onDeletePermanentlyConfirm,
        onDeletePermanentlyDismiss = viewModel::onDeletePermanentlyDismiss,
        onEditNoteClick = viewModel::onEditNoteClick,
        onNoteTextChange = viewModel::onNoteDraftChange,
        onNoteSave = viewModel::onNoteSave,
        onNoteCancel = viewModel::onNoteCancel,
        onDiscardKeepEditing = viewModel::onDiscardKeepEditing,
        onDiscardConfirm = viewModel::onDiscardConfirm,
        infoExpanded = infoStripExpanded,
        onInfoExpandedChange = onInfoStripExpandedChange,
        snackbarHostState = snackbarHostState,
    )
}
