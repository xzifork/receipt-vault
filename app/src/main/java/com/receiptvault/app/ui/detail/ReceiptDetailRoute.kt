package com.receiptvault.app.ui.detail

import android.content.ActivityNotFoundException
import android.content.Intent
import android.util.Log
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.receiptvault.app.R
import com.receiptvault.app.data.GallerySaveJobs
import com.receiptvault.app.ui.components.LocalScreenInert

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
 *
 * Share (step 4c): when the view model hands over a checked share ([ReceiptDetailViewModel.pendingShare]), this starts
 * Android's share sheet with [startActivity] (the activity's own; replaced only by tests) and reports how it went: no
 * app at all (`ActivityNotFoundException`) shows "Can't share", any other failure "Couldn't open the share sheet.".
 * Every resume of the activity (for example back from the share sheet) lets Share be tapped again. Save to gallery's
 * own messages ("No images to save.") are shown here, and so is a finished save of [galleryJobs] while this screen is on
 * top ([GallerySaveOutcomeHost]).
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
    startActivity: ((Intent) -> Unit)? = null,
    galleryJobs: GallerySaveJobs? = null,
) {
    val content by viewModel.content.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onResumed() }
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
    val shareMessage = viewModel.shareMessage
    if (shareMessage != null) {
        val message = stringResource(
            when (shareMessage) {
                ShareMessage.NO_IMAGES -> R.string.share_no_images
                ShareMessage.FAILED -> R.string.share_failed
            },
        )
        LaunchedEffect(shareMessage) {
            snackbarHostState.showSnackbar(message)
            viewModel.onShareMessageShown()
        }
    }
    val saveMessage = viewModel.saveMessage
    if (saveMessage != null) {
        val message = stringResource(
            when (saveMessage) {
                SaveMessage.NO_IMAGES -> R.string.gallery_save_no_images
                SaveMessage.FAILED -> R.string.gallery_save_failed
            },
        )
        LaunchedEffect(saveMessage) {
            snackbarHostState.showSnackbar(message)
            viewModel.onSaveMessageShown()
        }
    }
    // A finished save to the gallery (of this or any receipt), shown while this screen is on top.
    GallerySaveOutcomeHost(galleryJobs, snackbarHostState)
    val pendingShare = viewModel.pendingShare
    // Not from a screen that no longer takes input (sliding away after Back while the files were checked): the share
    // sheet would open over the list. Its view model is cleared once it is gone.
    if (pendingShare != null && !LocalScreenInert.current) {
        val context = LocalContext.current
        val chooserTitle = stringResource(R.string.share_chooser_title)
        val start = startActivity ?: { intent: Intent -> context.startActivity(intent) }
        LaunchedEffect(pendingShare) {
            // The screen may have moved on since the files were checked (a write, the note editor): then nothing starts.
            if (!viewModel.onShareSheetStarting(pendingShare)) return@LaunchedEffect
            val outcome = try {
                start(ShareRequest.chooserIntent(context, pendingShare, chooserTitle))
                ShareSheetOutcome.STARTED
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "No app can share images", e)
                ShareSheetOutcome.UNAVAILABLE
            } catch (e: RuntimeException) {
                // For example a share of hundreds of pages that exceeds Android's transaction limit.
                Log.w(TAG, "Could not open the share sheet", e)
                ShareSheetOutcome.FAILED
            }
            viewModel.onShareSheetResult(pendingShare, outcome)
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
        onShareClick = viewModel::onShareClick,
        sharePartialQuestion = viewModel.sharePartialQuestion,
        isShareRechecking = viewModel.isShareRechecking,
        onSharePartialConfirm = viewModel::onSharePartialConfirm,
        onSharePartialDismiss = viewModel::onSharePartialDismiss,
        showShareUnavailable = viewModel.isShareUnavailableOpen,
        onShareUnavailableOk = viewModel::onShareUnavailableOk,
        onSaveToGalleryClick = viewModel::onSaveToGalleryClick,
        isSavingToGallery = viewModel.isSavingToGallery,
        saveQuestion = viewModel.saveQuestion,
        onSaveConfirm = viewModel::onSaveConfirm,
        onSaveDismiss = viewModel::onSaveDismiss,
        infoExpanded = infoStripExpanded,
        onInfoExpandedChange = onInfoStripExpandedChange,
        snackbarHostState = snackbarHostState,
    )
}

private const val TAG = "ReceiptDetailRoute"
