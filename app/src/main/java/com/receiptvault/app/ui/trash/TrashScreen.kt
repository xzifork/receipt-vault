package com.receiptvault.app.ui.trash

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.receiptvault.app.R
import com.receiptvault.app.ui.components.AppBar
import com.receiptvault.app.ui.components.AppButton
import com.receiptvault.app.ui.components.AppButtonSize
import com.receiptvault.app.ui.components.AppButtonStyle
import com.receiptvault.app.ui.components.AppIconButton
import com.receiptvault.app.ui.components.AppSnackbarHost
import com.receiptvault.app.ui.components.ConfirmDialog
import com.receiptvault.app.ui.components.ConfirmStyle
import com.receiptvault.app.ui.components.ReceiptImage
import com.receiptvault.app.ui.components.tapGuard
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
    const val ROW_DELETING_SOON = "trash_row_deleting_soon"
    const val RESTORE = "trash_restore"
    const val EMPTY_STATE = "trash_empty_state"
    const val EMPTY_DIALOG = "trash_empty_dialog"
    const val EMPTY_DIALOG_CONFIRM = "trash_empty_dialog_confirm"
    const val EMPTY_DIALOG_CANCEL = "trash_empty_dialog_cancel"
}

/**
 * The trash (docs/plans/step-4b-ui-polish.md, sections 1 and 2.3): "N receipts. Each is deleted permanently 30 days
 * after it was moved here.", then one row per receipt, most recently moved to the trash first, with the days left on
 * the left (red at 3 or fewer; a red warning and "Deleting soon" once the 30 days are over), the full date with year,
 * the time and page count, one note line and a tonal Restore. "Empty trash" (red text in the app bar) asks first and is
 * hidden while the trash is empty. Tapping a row opens the receipt. Stateless; all events go to the caller.
 *
 * @param rows the rows, or null while loading (nothing is shown then).
 * @param restoringIds rows whose restore is running (their Restore button is disabled and shows a spinner).
 * @param isEmptying "Empty trash" is running (its action and every Restore button are disabled).
 */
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
    val colors = ReceiptVaultTheme.colors
    Column(
        modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag(TrashTestTags.SCREEN),
    ) {
        AppBar(
            title = stringResource(R.string.trash_title),
            navigationIcon = {
                AppIconButton(
                    icon = R.drawable.ic_back,
                    contentDescription = stringResource(R.string.detail_back),
                    onClick = onBack,
                    modifier = Modifier.testTag(TrashTestTags.BACK),
                )
            },
            actions = {
                if (!rows.isNullOrEmpty()) {
                    AppButton(
                        text = stringResource(R.string.trash_empty_action),
                        onClick = onEmptyTrashClick,
                        style = AppButtonStyle.RedText,
                        size = AppButtonSize.Small,
                        enabled = !isEmptying,
                        modifier = Modifier.testTag(TrashTestTags.EMPTY_TRASH),
                    )
                }
            },
        )
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) {
            when {
                rows == null -> Unit
                rows.isEmpty() -> EmptyTrash(Modifier.align(Alignment.Center))
                else -> TrashList(rows, restoringIds, isEmptying, onRowClick, onRestore)
            }
            AppSnackbarHost(
                snackbarHostState,
                Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)),
            )
        }
    }
    if (showEmptyTrashDialog && !rows.isNullOrEmpty()) {
        ConfirmDialog(
            title = stringResource(R.string.empty_trash_dialog_title),
            message = pluralStringResource(R.plurals.empty_trash_dialog_message, rows.size, rows.size),
            confirmLabel = stringResource(R.string.empty_trash_dialog_confirm),
            dismissLabel = stringResource(R.string.delete_dialog_cancel),
            onConfirm = onEmptyTrashConfirm,
            onDismiss = onEmptyTrashDismiss,
            confirmStyle = ConfirmStyle.Red,
            modifier = Modifier.testTag(TrashTestTags.EMPTY_DIALOG),
            confirmTag = TrashTestTags.EMPTY_DIALOG_CONFIRM,
            dismissTag = TrashTestTags.EMPTY_DIALOG_CANCEL,
        )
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
    val colors = ReceiptVaultTheme.colors
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            // When a row comes or goes (a restore finished), the rows below it move under the finger: for a moment
            // the list ignores taps, so the second tap of a double tap on Restore never restores the next receipt.
            .tapGuard(key = rows.map { it.id })
            .testTag(TrashTestTags.LIST),
        // The last row stays above the navigation bar.
        contentPadding = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom).asPaddingValues().let {
            PaddingValues(bottom = it.calculateBottomPadding() + 8.dp)
        },
    ) {
        item(key = "header") {
            val count = pluralStringResource(R.plurals.trash_count, rows.size, rows.size)
            val info = stringResource(R.string.trash_info)
            Box(
                Modifier
                    .fillMaxWidth()
                    .testTag(TrashTestTags.HEADER)
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
            ) {
                // "3 receipts." in bold ink, then the 30-day rule.
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = colors.ink)) { append(count) }
                        append(" ")
                        append(info)
                    },
                    style = ReceiptVaultTheme.type.meta,
                    color = colors.fadedInk,
                    modifier = Modifier.testTag(TrashTestTags.COUNT),
                )
            }
        }
        items(rows, key = { it.id }) { row ->
            TrashListRow(
                row = row,
                restoring = row.id in restoringIds,
                restoreEnabled = row.id !in restoringIds && !isEmptying,
                onClick = { onRowClick(row.id) },
                onRestore = { onRestore(row.id) },
            )
        }
    }
}

@Composable
private fun TrashListRow(
    row: TrashRow,
    restoring: Boolean,
    restoreEnabled: Boolean,
    onClick: () -> Unit,
    onRestore: () -> Unit,
) {
    val colors = ReceiptVaultTheme.colors
    val type = ReceiptVaultTheme.type
    val context = LocalContext.current
    // The receipt's capture date and time (not when it was moved here), in the phone's own formats and time zone.
    val date = DateUtils.formatDateTime(
        context,
        row.capturedAtMillis,
        DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or
            DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH,
    )
    val time = DateUtils.formatDateTime(context, row.capturedAtMillis, DateUtils.FORMAT_SHOW_TIME)
    val pages = pluralStringResource(R.plurals.receipt_page_count, row.pageCount, row.pageCount)
    val urgency = trashUrgency(row.daysLeft)
    // Every row's button says "Restore", so TalkBack also hears which receipt it restores.
    val restoreDescription = stringResource(R.string.trash_restore_description, date)
    val restoreLabel = stringResource(R.string.trash_restore)
    val restoringState = stringResource(R.string.trash_restoring)
    val stubWidth = rememberStubWidth()
    val textMeasurer = rememberTextMeasurer()
    val restoreButton = @Composable {
        AppButton(
            text = restoreLabel,
            onClick = onRestore,
            style = AppButtonStyle.Tonal,
            size = AppButtonSize.Small,
            icon = R.drawable.ic_restore,
            enabled = restoreEnabled,
            // While this row's restore runs, a spinner takes the icon's place and TalkBack hears "Restoring…".
            busy = restoring,
            modifier = Modifier
                .testTag(TrashTestTags.RESTORE)
                .semantics {
                    contentDescription = restoreDescription
                    if (restoring) stateDescription = restoringState
                },
        )
    }
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(TrashTestTags.ROW)
            .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
    ) {
        // The text column's width beside the stub and the thumbnail. At a very large font on a narrow phone
        // "Restore" (12 dp sides, 18 dp icon, 8 dp gap and the label) does not fit there without breaking inside the
        // word; the button then goes below the row, at its end, where it has the whole width.
        val textColumnWidth = maxWidth - stubWidth - 8.dp - ThumbnailWidth - 12.dp
        val restoreWidth = with(LocalDensity.current) {
            12.dp + 18.dp + 8.dp + textMeasurer.measure(restoreLabel, type.button, maxLines = 1).size.width.toDp() + 12.dp
        }
        val restoreBeside = restoreWidth <= textColumnWidth
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth()) {
                DaysLeftStub(row.daysLeft, urgency, stubWidth)
                Spacer(Modifier.width(8.dp))
                ReceiptImage(
                    file = row.thumbnail,
                    modifier = Modifier
                        .size(width = ThumbnailWidth, height = 106.dp)
                        .clearAndSetSemantics {},
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = date,
                        style = type.rowTime.copy(fontSize = 14.sp),
                        color = colors.ink,
                    )
                    Text(
                        text = stringResource(R.string.trash_row_time_pages, time, pages),
                        style = type.meta,
                        color = colors.fadedInk,
                    )
                    val note = row.note?.asOneLine()?.takeIf { it.isNotEmpty() }
                    if (note != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = note,
                            style = type.meta,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag(TrashTestTags.ROW_NOTE),
                        )
                    }
                    if (urgency == TrashUrgency.DELETING_SOON) {
                        Text(
                            text = stringResource(R.string.trash_deleted_soon),
                            style = type.meta.copy(fontWeight = FontWeight.Medium),
                            color = colors.red,
                            modifier = Modifier.testTag(TrashTestTags.ROW_DELETING_SOON),
                        )
                    }
                    if (restoreBeside) {
                        Spacer(Modifier.height(6.dp))
                        restoreButton()
                    }
                }
            }
            if (!restoreBeside) {
                Spacer(Modifier.height(6.dp))
                Box(Modifier.align(Alignment.End)) { restoreButton() }
            }
        }
    }
}

/** The trash row's thumbnail width (it keeps it at every font size). */
private val ThumbnailWidth = 80.dp

/**
 * The days-left stub's width: every row's stub is as wide as the widest label ("days left"), at least 48 dp, so the
 * thumbnails line up at any font size, also beside the warning icon.
 */
@Composable
private fun rememberStubWidth(): Dp {
    val widestLabel = pluralStringResource(R.plurals.trash_days_left_label, LABEL_WIDTH_SAMPLE)
    val textMeasurer = rememberTextMeasurer()
    val style = ReceiptVaultTheme.type.smallLabel
    return with(LocalDensity.current) {
        maxOf(48.dp, textMeasurer.measure(widestLabel, style, maxLines = 1).size.width.toDp() + 4.dp)
    }
}

/**
 * The days left: the number (22/24 700) with "days left" under it, red at 3 or fewer; once the 30 days are over, a red
 * warning icon instead (the text column says "Deleting soon"). TalkBack reads "12 days left", or nothing for the icon.
 */
@Composable
private fun DaysLeftStub(daysLeft: Int, urgency: TrashUrgency, stubWidth: Dp) {
    val colors = ReceiptVaultTheme.colors
    val type = ReceiptVaultTheme.type
    val tint = if (urgency == TrashUrgency.NORMAL) colors.ink else colors.red
    val labelTint = if (urgency == TrashUrgency.NORMAL) colors.fadedInk else colors.red
    val description = pluralStringResource(R.plurals.trash_days_left_description, daysLeft, daysLeft)
    Column(
        Modifier
            .width(stubWidth)
            .padding(top = 2.dp)
            .testTag(TrashTestTags.ROW_DAYS_LEFT)
            .then(
                if (urgency == TrashUrgency.DELETING_SOON) {
                    Modifier.clearAndSetSemantics {}
                } else {
                    Modifier.clearAndSetSemantics { contentDescription = description }
                },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (urgency == TrashUrgency.DELETING_SOON) {
            Icon(
                painter = painterResource(R.drawable.ic_alert),
                contentDescription = null,
                tint = colors.red,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(24.dp),
            )
        } else {
            Text(text = "%d".format(daysLeft), style = type.dayStub, color = tint)
            Text(
                text = pluralStringResource(R.plurals.trash_days_left_label, daysLeft),
                style = type.smallLabel,
                color = labelTint,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** A count whose "days left" label is the plural one, for measuring the stub's width. */
private const val LABEL_WIDTH_SAMPLE = 30

@Composable
private fun EmptyTrash(modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    Column(
        modifier = modifier
            .padding(horizontal = 32.dp)
            .testTag(TrashTestTags.EMPTY_STATE),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.trash_empty_title),
            style = ReceiptVaultTheme.type.dialogTitle,
            color = colors.ink,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(R.string.trash_empty_message),
            style = ReceiptVaultTheme.type.body,
            color = colors.fadedInk,
            textAlign = TextAlign.Center,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun TrashScreenPreview() {
    ReceiptVaultTheme {
        TrashScreen(
            rows = listOf(
                TrashRow(2, 1_795_000_000_000, 1, null, "Lunch", 1_795_100_000_000, 30, "b"),
                TrashRow(1, 1_794_900_000_000, 3, null, null, 1_793_000_000_000, 0, "a"),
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
