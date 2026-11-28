package com.receiptvault.app.ui.trash

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.ui.home.ReceiptThumbnail
import com.receiptvault.app.ui.home.asOneLine
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

object TrashTestTags {
    const val SCREEN = "trash_screen"
    const val BACK = "trash_back"
    const val EMPTY_TRASH = "trash_empty_trash"
    const val HEADER = "trash_header"
    const val COUNT = "trash_count"
    const val LIST = "trash_list"
    const val ROW = "trash_row"
    const val ROW_NOTE = "trash_row_note"
    const val ROW_DAYS_LEFT = "trash_row_days_left"
    const val RESTORE = "trash_restore"
    const val EMPTY_STATE = "trash_empty_state"
    const val EMPTY_DIALOG = "trash_empty_dialog"
    const val EMPTY_DIALOG_CONFIRM = "trash_empty_dialog_confirm"
    const val EMPTY_DIALOG_CANCEL = "trash_empty_dialog_cancel"
}

/**
 * The trash (docs/plans/step-3c-trash.md, section 6.4): an explanation of the 30-day rule and the count, then one row
 * per receipt, most recently moved to the trash first, with the days left and a "Restore" button. "Empty trash" in the
 * top bar asks first and is hidden while the trash is empty. Tapping a row opens the receipt. Stateless; all events go
 * to the caller.
 *
 * @param rows the rows, or null while loading (nothing is shown then).
 * @param restoringIds rows whose restore is running (their Restore button is disabled).
 * @param isEmptying "Empty trash" is running (its action and every Restore button are disabled).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(
    rows: List<TrashRow>?,
    restoringIds: Set<Long>,
    isEmptying: Boolean,
    showEmptyTrashDialog: Boolean,
    onBack: () -> Unit,
    onRowClick: (receiptId: Long) -> Unit,
    onRestore: (receiptId: Long) -> Unit,
    onEmptyTrashClick: () -> Unit,
    onEmptyTrashConfirm: () -> Unit,
    onEmptyTrashDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        modifier = modifier.testTag(TrashTestTags.SCREEN),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.trash_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag(TrashTestTags.BACK)) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = stringResource(R.string.detail_back),
                        )
                    }
                },
                actions = {
                    if (!rows.isNullOrEmpty()) {
                        TextButton(
                            onClick = onEmptyTrashClick,
                            enabled = !isEmptying,
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.testTag(TrashTestTags.EMPTY_TRASH),
                        ) {
                            Text(stringResource(R.string.trash_empty_action))
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                rows == null -> Unit
                rows.isEmpty() -> EmptyTrash(Modifier.align(Alignment.Center))
                else -> TrashList(rows, restoringIds, isEmptying, onRowClick, onRestore)
            }
        }
    }
    if (showEmptyTrashDialog && !rows.isNullOrEmpty()) {
        EmptyTrashDialog(count = rows.size, onConfirm = onEmptyTrashConfirm, onDismiss = onEmptyTrashDismiss)
    }
}

@Composable
private fun TrashList(
    rows: List<TrashRow>,
    restoringIds: Set<Long>,
    isEmptying: Boolean,
    onRowClick: (Long) -> Unit,
    onRestore: (Long) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag(TrashTestTags.LIST),
    ) {
        item(key = "header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag(TrashTestTags.HEADER),
            ) {
                Text(
                    text = stringResource(R.string.trash_info),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = pluralStringResource(R.plurals.trash_count, rows.size, rows.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag(TrashTestTags.COUNT),
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        items(rows, key = { it.id }) { row ->
            TrashListRow(
                row = row,
                restoreEnabled = row.id !in restoringIds && !isEmptying,
                onClick = { onRowClick(row.id) },
                onRestore = { onRestore(row.id) },
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun TrashListRow(row: TrashRow, restoreEnabled: Boolean, onClick: () -> Unit, onRestore: () -> Unit) {
    val context = LocalContext.current
    // The receipt's date as in the list: the phone's own date and time format, in the current time zone.
    val capturedAt = DateUtils.formatDateTime(
        context,
        row.capturedAtMillis,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or
            DateUtils.FORMAT_SHOW_TIME,
    )
    ListItem(
        modifier = Modifier
            .clickable(onClick = onClick)
            .testTag(TrashTestTags.ROW),
        leadingContent = { ReceiptThumbnail(row.thumbnail) },
        headlineContent = { Text(capturedAt) },
        supportingContent = {
            Column {
                Text(pluralStringResource(R.plurals.receipt_page_count, row.pageCount, row.pageCount))
                if (row.note != null) {
                    Text(
                        text = row.note.asOneLine(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag(TrashTestTags.ROW_NOTE),
                    )
                }
                Text(
                    text = if (row.daysLeft > 0) {
                        pluralStringResource(R.plurals.trash_days_left, row.daysLeft, row.daysLeft)
                    } else {
                        stringResource(R.string.trash_deleted_soon)
                    },
                    modifier = Modifier.testTag(TrashTestTags.ROW_DAYS_LEFT),
                )
            }
        },
        trailingContent = {
            // Text only, so the row's lines keep enough width on a narrow phone. Every row's button says "Restore", so
            // accessibility services hear which receipt it restores.
            val restoreDescription = stringResource(R.string.trash_restore_description, capturedAt)
            TextButton(
                onClick = onRestore,
                enabled = restoreEnabled,
                modifier = Modifier
                    .testTag(TrashTestTags.RESTORE)
                    .semantics { contentDescription = restoreDescription },
            ) {
                Text(stringResource(R.string.trash_restore))
            }
        },
    )
}

@Composable
private fun EmptyTrash(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .padding(horizontal = 32.dp)
            .testTag(TrashTestTags.EMPTY_STATE),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.trash_empty_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.trash_empty_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/** "Empty trash?": every receipt shown is removed from the phone; this cannot be undone. */
@Composable
private fun EmptyTrashDialog(count: Int, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(TrashTestTags.EMPTY_DIALOG),
        title = { Text(stringResource(R.string.empty_trash_dialog_title)) },
        text = { Text(pluralStringResource(R.plurals.empty_trash_dialog_message, count, count)) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag(TrashTestTags.EMPTY_DIALOG_CONFIRM),
            ) {
                Text(stringResource(R.string.empty_trash_dialog_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag(TrashTestTags.EMPTY_DIALOG_CANCEL)) {
                Text(stringResource(R.string.delete_dialog_cancel))
            }
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun TrashScreenPreview() {
    ReceiptVaultTheme {
        TrashScreen(
            rows = listOf(
                TrashRow(2, 1_795_000_000_000, 1, null, "Lunch", 1_795_100_000_000, 30),
                TrashRow(1, 1_794_900_000_000, 3, null, null, 1_793_000_000_000, 0),
            ),
            restoringIds = emptySet(),
            isEmptying = false,
            showEmptyTrashDialog = false,
            onBack = {},
            onRowClick = {},
            onRestore = {},
            onEmptyTrashClick = {},
            onEmptyTrashConfirm = {},
            onEmptyTrashDismiss = {},
        )
    }
}
