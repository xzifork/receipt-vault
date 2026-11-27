package com.receiptvault.app.ui.home

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.remember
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
import coil3.compose.AsyncImage
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

object HomeTestTags {
    const val SCAN_FAB = "home_scan_fab"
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
 * Home screen: the receipt list, newest capture first. Tapping a row opens the receipt.
 * Stateless composable; all events are passed to the caller through callbacks.
 *
 * @param receipts the rows to show, or null while they are loading (nothing is shown then).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    receipts: List<ReceiptRow>?,
    isSaving: Boolean,
    showScanHint: Boolean,
    onScanClick: () -> Unit,
    onScanHintConfirm: () -> Unit,
    onScanHintDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onReceiptClick: (receiptId: Long) -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.home_title)) })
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
                else -> ReceiptList(receipts, onReceiptClick)
            }
            if (isSaving) {
                val savingDescription = stringResource(R.string.home_saving)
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
}

@Composable
private fun ReceiptList(receipts: List<ReceiptRow>, onReceiptClick: (Long) -> Unit) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag(HomeTestTags.LIST),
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
        leadingContent = { ReceiptThumbnail(receipt) },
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

@Composable
private fun ReceiptThumbnail(receipt: ReceiptRow) {
    val shape = RoundedCornerShape(6.dp)
    AsyncImage(
        // Decoded from the image file into memory at thumbnail size; no thumbnail files are written.
        model = receipt.thumbnail,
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

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    ReceiptVaultTheme {
        HomeScreen(
            receipts = listOf(
                ReceiptRow(id = 2, capturedAtMillis = 1_795_000_000_000, pageCount = 1, thumbnail = null, note = "Note"),
                ReceiptRow(id = 1, capturedAtMillis = 1_794_900_000_000, pageCount = 3, thumbnail = null),
            ),
            isSaving = true,
            showScanHint = false,
            onScanClick = {},
            onScanHintConfirm = {},
            onScanHintDismiss = {},
        )
    }
}
