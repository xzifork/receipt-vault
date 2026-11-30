package com.receiptvault.app.ui.home

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.io.File

object HomeTestTags {
    const val SCAN_FAB = "home_scan_fab"
    const val IMPORT = "home_import"
    const val MORE = "home_more"
    const val MENU_TRASH = "home_menu_trash"
    const val MENU_EXPORT = "home_menu_export"
    const val MENU_RESTORE = "home_menu_restore"
    const val IMPORT_CHOICE = "home_import_choice"
    const val IMPORT_COMBINE = "home_import_combine"
    const val IMPORT_SEPARATELY = "home_import_separately"
    const val IMPORT_CANCEL = "home_import_cancel"
    const val EMPTY = "home_empty"
    const val LIST = "home_list"
    const val RECEIPT_ROW = "home_receipt_row"
    const val RECEIPT_NOTE = "home_receipt_note"
    const val SAVING = "home_saving"
    const val SCAN_HINT = "home_scan_hint"
    const val SCAN_HINT_OK = "home_scan_hint_ok"
}

/** Leaves room below the last row so the Scan button never covers it. */
private val ListBottomPaddingForFab = 88.dp

/**
 * Home screen: the receipt list (receipts in the trash are not in it), newest capture first. Tapping a row opens the
 * receipt. "Import" in the top bar opens the photo picker; "Scan" opens the document scanner; the ⋮ menu holds
 * "Export backup" ([onExportClick]), "Restore from backup" ([onRestoreClick]), a divider, then "Trash" ([onTrashClick]).
 * Stateless composable, apart from whether the ⋮ menu is open; all events are passed to the caller through callbacks.
 *
 * @param receipts the rows to show, or null while they are loading (nothing is shown then).
 * @param importChoiceCount when not null, the "Combine / Import as N" question is shown for that many photos.
 * @param scrollToReceiptUuid a newly saved receipt: once its row is in [receipts], the list scrolls to it and then
 *   calls [onScrolledToReceipt] with its uuid. While the row is not there yet, nothing happens.
 * @param initialMenuOpen whether the ⋮ menu starts open (it is saveable state); used by screenshots.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    receipts: List<ReceiptRow>?,
    isSaving: Boolean,
    showScanHint: Boolean,
    onScanClick: () -> Unit,
    onImportClick: () -> Unit,
    onScanHintConfirm: () -> Unit,
    onScanHintDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onReceiptClick: (receiptId: Long) -> Unit = {},
    importChoiceCount: Int? = null,
    onCombine: () -> Unit = {},
    onImportSeparately: () -> Unit = {},
    onImportChoiceDismiss: () -> Unit = {},
    scrollToReceiptUuid: String? = null,
    onScrolledToReceipt: (uuid: String) -> Unit = {},
    onTrashClick: () -> Unit = {},
    onExportClick: () -> Unit = {},
    onRestoreClick: () -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    initialMenuOpen: Boolean = false,
) {
    var menuOpen by rememberSaveable { mutableStateOf(initialMenuOpen) }
    val listState = rememberLazyListState()
    val currentOnScrolledToReceipt by rememberUpdatedState(onScrolledToReceipt)
    LaunchedEffect(scrollToReceiptUuid, receipts) {
        val target = scrollToReceiptUuid ?: return@LaunchedEffect
        // Room's update with the new row arrives after the save returns: until then, the target just waits.
        val index = receipts?.indexOfFirst { it.uuid == target } ?: -1
        if (index < 0) return@LaunchedEffect
        listState.animateScrollToItem(index)
        currentOnScrolledToReceipt(target)
    }
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.home_title)) },
                actions = {
                    TextButton(
                        onClick = onImportClick,
                        contentPadding = ButtonDefaults.TextButtonWithIconContentPadding,
                        modifier = Modifier.testTag(HomeTestTags.IMPORT),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_import),
                            contentDescription = null,
                            modifier = Modifier.size(ButtonDefaults.IconSize),
                        )
                        Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                        Text(stringResource(R.string.home_import))
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag(HomeTestTags.MORE)) {
                            Icon(
                                painter = painterResource(R.drawable.ic_more_vert),
                                contentDescription = stringResource(R.string.home_more_options),
                            )
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.home_menu_export)) },
                                leadingIcon = {
                                    Icon(painter = painterResource(R.drawable.ic_backup), contentDescription = null)
                                },
                                onClick = {
                                    menuOpen = false
                                    onExportClick()
                                },
                                modifier = Modifier.testTag(HomeTestTags.MENU_EXPORT),
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.home_menu_restore)) },
                                leadingIcon = {
                                    Icon(painter = painterResource(R.drawable.ic_backup_restore), contentDescription = null)
                                },
                                onClick = {
                                    menuOpen = false
                                    onRestoreClick()
                                },
                                modifier = Modifier.testTag(HomeTestTags.MENU_RESTORE),
                            )
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.home_menu_trash)) },
                                leadingIcon = {
                                    Icon(painter = painterResource(R.drawable.ic_delete), contentDescription = null)
                                },
                                onClick = {
                                    menuOpen = false
                                    onTrashClick()
                                },
                                modifier = Modifier.testTag(HomeTestTags.MENU_TRASH),
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            val scanLabel = stringResource(R.string.home_scan)
            ExtendedFloatingActionButton(
                onClick = onScanClick,
                // Material 3 hides the button's icon and text from accessibility services, so the button itself
                // carries the label TalkBack reads.
                modifier = Modifier
                    .testTag(HomeTestTags.SCAN_FAB)
                    .semantics { contentDescription = scanLabel },
                icon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_scan),
                        contentDescription = null,
                    )
                },
                text = { Text(scanLabel) },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                receipts == null -> Unit
                receipts.isEmpty() -> Text(
                    text = stringResource(R.string.home_empty),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .testTag(HomeTestTags.EMPTY),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> ReceiptList(receipts, listState, onReceiptClick)
            }
            if (isSaving) {
                val savingDescription = stringResource(R.string.home_saving_description)
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .testTag(HomeTestTags.SAVING)
                        .semantics { contentDescription = savingDescription },
                )
            }
        }
    }
    if (showScanHint) {
        ScanHintDialog(onConfirm = onScanHintConfirm, onDismiss = onScanHintDismiss)
    }
    if (importChoiceCount != null) {
        ImportChoiceDialog(
            count = importChoiceCount,
            onCombine = onCombine,
            onImportSeparately = onImportSeparately,
            onDismiss = onImportChoiceDismiss,
        )
    }
}

@Composable
private fun ReceiptList(receipts: List<ReceiptRow>, listState: LazyListState, onReceiptClick: (Long) -> Unit) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag(HomeTestTags.LIST),
        state = listState,
        contentPadding = PaddingValues(bottom = ListBottomPaddingForFab),
    ) {
        items(receipts, key = { it.id }) { receipt ->
            ReceiptListRow(receipt, onClick = { onReceiptClick(receipt.id) })
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun ReceiptListRow(receipt: ReceiptRow, onClick: () -> Unit) {
    val context = LocalContext.current
    // The phone's own date and time format (including its 12/24-hour setting), in the current time zone.
    val capturedAt = DateUtils.formatDateTime(
        context,
        receipt.capturedAtMillis,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or
            DateUtils.FORMAT_SHOW_TIME,
    )
    ListItem(
        modifier = Modifier
            .clickable(onClick = onClick)
            .testTag(HomeTestTags.RECEIPT_ROW),
        leadingContent = { ReceiptThumbnail(receipt.thumbnail) },
        supportingContent = {
            Column {
                Text(pluralStringResource(R.plurals.receipt_page_count, receipt.pageCount, receipt.pageCount))
                if (receipt.note != null) {
                    // One line, cut off with an ellipsis. Line breaks become spaces, so a note's first line is
                    // never cut short just because a second line follows.
                    Text(
                        text = receipt.note.asOneLine(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag(HomeTestTags.RECEIPT_NOTE),
                    )
                }
            }
        },
    ) {
        Text(capturedAt)
    }
}

/** The note's lines joined with single spaces, for a one-line preview. */
internal fun String.asOneLine(): String =
    lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

/** A receipt's first page, decoded from [file] into memory at thumbnail size; no thumbnail files are written. */
@Composable
internal fun ReceiptThumbnail(file: File?) {
    val shape = RoundedCornerShape(6.dp)
    AsyncImage(
        model = file,
        // Decorative: the row's text describes the receipt.
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .size(width = 48.dp, height = 64.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
    )
}

@Composable
private fun ScanHintDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(HomeTestTags.SCAN_HINT),
        title = { Text(stringResource(R.string.scan_hint_title)) },
        text = { Text(stringResource(R.string.scan_hint_message)) },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag(HomeTestTags.SCAN_HINT_OK)) {
                Text(stringResource(R.string.scan_hint_ok))
            }
        },
    )
}

/**
 * "Import 3 images": combine them into one receipt, import each as its own receipt, or cancel. The three buttons
 * are stacked and full-width, so long labels are never cut off. Back and Cancel drop the selection; a tap outside
 * does not, so a large selection is not lost by accident.
 */
@Composable
private fun ImportChoiceDialog(count: Int, onCombine: () -> Unit, onImportSeparately: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false),
        modifier = Modifier.testTag(HomeTestTags.IMPORT_CHOICE),
        title = { Text(pluralStringResource(R.plurals.import_choice_title, count, count)) },
        text = { Text(pluralStringResource(R.plurals.import_choice_message, count, count)) },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onCombine,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(HomeTestTags.IMPORT_COMBINE),
                ) {
                    Text(stringResource(R.string.import_choice_combine))
                }
                FilledTonalButton(
                    onClick = onImportSeparately,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(HomeTestTags.IMPORT_SEPARATELY),
                ) {
                    Text(pluralStringResource(R.plurals.import_choice_separately, count, count))
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(HomeTestTags.IMPORT_CANCEL),
                ) {
                    Text(stringResource(R.string.import_choice_cancel))
                }
            }
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    ReceiptVaultTheme {
        HomeScreen(
            receipts = listOf(
                ReceiptRow(id = 2, uuid = "b", capturedAtMillis = 1_795_000_000_000, pageCount = 1, thumbnail = null, note = "Note"),
                ReceiptRow(id = 1, uuid = "a", capturedAtMillis = 1_794_900_000_000, pageCount = 3, thumbnail = null),
            ),
            isSaving = true,
            showScanHint = false,
            onScanClick = {},
            onImportClick = {},
            onScanHintConfirm = {},
            onScanHintDismiss = {},
        )
    }
}
