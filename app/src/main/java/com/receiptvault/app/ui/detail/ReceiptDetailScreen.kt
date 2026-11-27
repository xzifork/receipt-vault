package com.receiptvault.app.ui.detail

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

object ReceiptDetailTestTags {
    const val SCREEN = "detail_screen"
    const val BACK = "detail_back"
    const val DELETE = "detail_delete"
    const val PAGER = "detail_pager"
    const val PAGE_LABEL = "detail_page_label"
    const val TIME_LINE = "detail_time_line"
    const val PAGE_UNAVAILABLE = "detail_page_unavailable"
    const val NOTE = "detail_note"
    const val EDIT_NOTE = "detail_edit_note"
    const val NOTE_DIALOG = "detail_note_dialog"
    const val NOTE_FIELD = "detail_note_field"
    const val NOTE_SAVE = "detail_note_save"
    const val NOTE_CANCEL = "detail_note_cancel"
    const val NOTE_ERROR = "detail_note_error"
    const val DELETE_DIALOG = "detail_delete_dialog"
    const val DELETE_CONFIRM = "detail_delete_confirm"
    const val DELETE_CANCEL = "detail_delete_cancel"
}

/** The note dialog's state, or no dialog at all (null). */
@Immutable
data class NoteDialogState(
    val text: String,
    /** A write is running: Save, Cancel and Back are disabled. */
    val isSaving: Boolean,
    /** The last write failed: "Could not save the note" is shown, with [text] still in the box. */
    val showError: Boolean,
)

/**
 * The receipt screen: the pages (swipe between them, pinch or double-tap to zoom), the receipt's time lines ("Scanned
 * …", or "Photo taken …" and "Imported …"), the note, and a delete button that asks first. Stateless; all events go
 * to the caller.
 *
 * @param initialPage the page shown first (the current page is saveable, so it survives rotation and process
 *   death); used by screenshots.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiptDetailScreen(
    receipt: ReceiptDetail,
    isDeleting: Boolean,
    showDeleteDialog: Boolean,
    noteDialog: NoteDialogState?,
    onBack: () -> Unit,
    onDeleteClick: () -> Unit,
    onDeleteConfirm: () -> Unit,
    onDeleteDismiss: () -> Unit,
    onEditNoteClick: () -> Unit,
    onNoteTextChange: (String) -> Unit,
    onNoteSave: () -> Unit,
    onNoteCancel: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    initialPage: Int = 0,
) {
    Scaffold(
        modifier = modifier.testTag(ReceiptDetailTestTags.SCREEN),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.detail_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag(ReceiptDetailTestTags.BACK)) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.detail_back),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onDeleteClick,
                        enabled = !isDeleting,
                        modifier = Modifier.testTag(ReceiptDetailTestTags.DELETE),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_delete),
                            contentDescription = stringResource(R.string.detail_delete),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // The details below the page take at most half the height (scrollable), so the page stays visible
            // in landscape too.
            val detailsMaxHeight = maxHeight / 2
            Column(Modifier.fillMaxSize()) {
                val pagerState = rememberPagerState(initialPage = initialPage) { receipt.pages.size }
                var currentPageZoomed by remember { mutableStateOf(false) }
                HorizontalPager(
                    state = pagerState,
                    key = { index -> receipt.pages[index].key },
                    beyondViewportPageCount = 0,
                    // While zoomed, drags move the page instead of changing page.
                    userScrollEnabled = !currentPageZoomed,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .testTag(ReceiptDetailTestTags.PAGER),
                ) { index ->
                    ZoomablePage(
                        file = receipt.pages[index].file,
                        contentDescription = stringResource(
                            R.string.detail_page_label,
                            index + 1,
                            receipt.pages.size,
                        ),
                        isCurrent = index == pagerState.settledPage,
                        onZoomedChange = { zoomed -> currentPageZoomed = zoomed },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                ReceiptDetails(
                    receipt = receipt,
                    currentPage = pagerState.currentPage,
                    onEditNoteClick = onEditNoteClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = detailsMaxHeight)
                        .verticalScroll(rememberScrollState()),
                )
            }
        }
    }
    if (showDeleteDialog) {
        DeleteDialog(
            storedPageCount = receipt.storedPageCount,
            onConfirm = onDeleteConfirm,
            onDismiss = onDeleteDismiss,
        )
    }
    if (noteDialog != null) {
        NoteDialog(
            state = noteDialog,
            onTextChange = onNoteTextChange,
            onSave = onNoteSave,
            onCancel = onNoteCancel,
        )
    }
}

@Composable
private fun ReceiptDetails(
    receipt: ReceiptDetail,
    currentPage: Int,
    onEditNoteClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Column(modifier = modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                receipt.timeLines.forEach { line ->
                    // The phone's own date and time format, in the current time zone, as in the list.
                    val time = DateUtils.formatDateTime(
                        context,
                        line.millis,
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or
                            DateUtils.FORMAT_SHOW_TIME,
                    )
                    val label = when (line.kind) {
                        TimeLine.Kind.SCANNED -> R.string.detail_scanned_at
                        TimeLine.Kind.PHOTO_TAKEN -> R.string.detail_photo_taken_at
                        TimeLine.Kind.IMPORTED -> R.string.detail_imported_at
                    }
                    Text(
                        text = stringResource(label, time),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag(ReceiptDetailTestTags.TIME_LINE),
                    )
                }
            }
            if (receipt.pages.size > 1) {
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.detail_page_label, currentPage + 1, receipt.pages.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .testTag(ReceiptDetailTestTags.PAGE_LABEL)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        if (receipt.note != null) {
            Spacer(Modifier.size(12.dp))
            Text(
                text = receipt.note,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag(ReceiptDetailTestTags.NOTE),
            )
        }
        Spacer(Modifier.size(12.dp))
        OutlinedButton(
            onClick = onEditNoteClick,
            contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
            modifier = Modifier.testTag(ReceiptDetailTestTags.EDIT_NOTE),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_edit),
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
            Spacer(Modifier.size(ButtonDefaults.IconSpacing))
            Text(stringResource(if (receipt.note == null) R.string.detail_add_note else R.string.detail_edit_note))
        }
    }
}

@Composable
private fun DeleteDialog(storedPageCount: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(ReceiptDetailTestTags.DELETE_DIALOG),
        title = { Text(stringResource(R.string.delete_dialog_title)) },
        text = {
            Text(
                if (storedPageCount > 0) {
                    pluralStringResource(R.plurals.delete_dialog_message, storedPageCount, storedPageCount)
                } else {
                    stringResource(R.string.delete_dialog_message_no_pages)
                },
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag(ReceiptDetailTestTags.DELETE_CONFIRM),
            ) {
                Text(stringResource(R.string.delete_dialog_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag(ReceiptDetailTestTags.DELETE_CANCEL)) {
                Text(stringResource(R.string.delete_dialog_cancel))
            }
        },
    )
}

/**
 * The note dialog. A tap outside never closes it, so typed text is not lost by accident; Back and Cancel discard
 * the edit. While saving, Save, Cancel and Back are disabled and the text cannot change.
 */
@Composable
private fun NoteDialog(
    state: NoteDialogState,
    onTextChange: (String) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isSaving) onCancel() },
        properties = DialogProperties(dismissOnBackPress = !state.isSaving, dismissOnClickOutside = false),
        modifier = Modifier.testTag(ReceiptDetailTestTags.NOTE_DIALOG),
        title = { Text(stringResource(R.string.note_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.text,
                    onValueChange = onTextChange,
                    readOnly = state.isSaving,
                    minLines = 3,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(ReceiptDetailTestTags.NOTE_FIELD),
                )
                if (state.showError) {
                    Text(
                        text = stringResource(R.string.note_save_failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .testTag(ReceiptDetailTestTags.NOTE_ERROR)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onSave,
                enabled = !state.isSaving,
                modifier = Modifier.testTag(ReceiptDetailTestTags.NOTE_SAVE),
            ) {
                Text(stringResource(R.string.note_dialog_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                enabled = !state.isSaving,
                modifier = Modifier.testTag(ReceiptDetailTestTags.NOTE_CANCEL),
            ) {
                Text(stringResource(R.string.note_dialog_cancel))
            }
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun ReceiptDetailScreenPreview() {
    ReceiptVaultTheme {
        ReceiptDetailScreen(
            receipt = ReceiptDetail(
                id = 1,
                source = "import",
                capturedAtMillis = 1_794_000_000_000,
                addedAtMillis = 1_795_000_000_000,
                timeLines = receiptTimeLines("import", 1_794_000_000_000, 1_795_000_000_000),
                note = "Lunch with the team",
                pages = listOf(DetailPage("0", null), DetailPage("1", null)),
                storedPageCount = 2,
            ),
            isDeleting = false,
            showDeleteDialog = false,
            noteDialog = null,
            onBack = {},
            onDeleteClick = {},
            onDeleteConfirm = {},
            onDeleteDismiss = {},
            onEditNoteClick = {},
            onNoteTextChange = {},
            onNoteSave = {},
            onNoteCancel = {},
        )
    }
}
