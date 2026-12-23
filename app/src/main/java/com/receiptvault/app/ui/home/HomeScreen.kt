package com.receiptvault.app.ui.home

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.ui.components.AppBar
import com.receiptvault.app.ui.components.AppButton
import com.receiptvault.app.ui.components.AppButtonStyle
import com.receiptvault.app.ui.components.AppIconButton
import com.receiptvault.app.ui.components.AppSnackbarHost
import com.receiptvault.app.ui.components.BlockingDialog
import com.receiptvault.app.ui.components.CaptureBar
import com.receiptvault.app.ui.components.CaptureBarTestTags
import com.receiptvault.app.ui.components.CaptureSheet
import com.receiptvault.app.ui.components.ChoiceTile
import com.receiptvault.app.ui.components.LocalScreenInert
import com.receiptvault.app.ui.components.ReceiptImage
import com.receiptvault.app.ui.components.SheetButtons
import com.receiptvault.app.ui.components.SheetText
import com.receiptvault.app.ui.components.SheetTitle
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import java.time.ZoneId
import java.util.Locale

object HomeTestTags {
    const val SCAN_FAB = CaptureBarTestTags.SCAN
    const val IMPORT = CaptureBarTestTags.IMPORT
    const val SAVING = CaptureBarTestTags.SAVING
    /** The app bar's ⋮ button, and its menu with Export, Import and Trash. */
    const val MORE = "home_more"
    const val MENU = "home_menu"
    const val MENU_EXPORT = "home_menu_export"
    const val MENU_IMPORT = "home_menu_import"
    const val MENU_TRASH = "home_menu_trash"
    const val IMPORT_CHOICE = "home_import_choice"
    const val IMPORT_COMBINE = "home_import_combine"
    const val IMPORT_SEPARATELY = "home_import_separately"
    const val IMPORT_CANCEL = "home_import_cancel"
    const val EMPTY = "home_empty"
    const val EMPTY_HINT = "home_empty_hint"
    const val LIST = "home_list"
    const val MONTH_HEADER = "home_month_header"
    const val RECEIPT_ROW = "home_receipt_row"
    const val DAY_STUB = "home_day_stub"
    const val RECEIPT_THUMBNAIL = "home_receipt_thumbnail"
    const val RECEIPT_NOTE = "home_receipt_note"
    const val RECEIPT_NEW = "home_receipt_new"
    const val SCAN_HINT = "home_scan_hint"
    const val SCAN_HINT_OK = "home_scan_hint_ok"
    const val SCAN_HINT_NOT_NOW = "home_scan_hint_not_now"
    const val SCANNER_UNAVAILABLE = "home_scanner_unavailable"
    const val PICKER_UNAVAILABLE = "home_picker_unavailable"
}

/** The lazy list's content type of a month header (also used to find its height). */
private const val MONTH_HEADER_TYPE = "month"
private const val RECEIPT_TYPE = "receipt"

/**
 * The list: the app bar "Receipt Vault" with one ⋮ button whose menu has Export ([onExportClick]), Import
 * ([onRestoreClick]) and Trash ([onTrashClick]); the receipts (none in the trash), newest capture first, under sticky
 * month headers, with day stubs; the capture bar at the bottom (Photos, Scan, the saving line) and short messages just
 * above it. Tapping a row opens the receipt. Stateless apart from whether the menu is open (saveable); every event goes
 * to the caller.
 *
 * @param items the list's items ([receiptListItems]), or null while they are loading (nothing is shown then).
 * @param importChoiceCount when not null, the "N photos picked" question is shown for that many photos; it closes only
 *   through Cancel or Back ([onImportChoiceDismiss]).
 * @param scrollToReceiptUuid a newly saved receipt: once its row is in [items], the list scrolls to it (below its pinned
 *   month header) and then calls [onScrolledToReceipt] with its uuid. While the row is not there yet, nothing happens.
 * @param backupEnabled false while an export or import job is not idle (running or its result is showing): the menu's Export and Import are off.
 * @param blockingProblem a dialog with OK ([onBlockingProblemOk]) for a failure whose fix lies outside the app.
 * @param initialMenuOpen whether the ⋮ menu starts open (it is saveable state); used by screenshots.
 */
@Composable
fun HomeScreen(
    items: List<HomeListItem>?,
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
    backupEnabled: Boolean = true,
    blockingProblem: HomeBlockingProblem? = null,
    onBlockingProblemOk: () -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    listState: LazyListState = rememberLazyListState(),
    initialMenuOpen: Boolean = false,
) {
    var menuOpen by rememberSaveable { mutableStateOf(initialMenuOpen) }
    val colors = ReceiptVaultTheme.colors
    var monthHeaderHeight by remember { mutableIntStateOf(0) }
    val currentOnScrolledToReceipt by rememberUpdatedState(onScrolledToReceipt)
    LaunchedEffect(scrollToReceiptUuid, items) {
        val target = scrollToReceiptUuid ?: return@LaunchedEffect
        // Room's update with the new row arrives after the save returns: until then, the target just waits.
        val index = items?.indexOfFirst { it is HomeListItem.Receipt && it.row.uuid == target } ?: -1
        if (index < 0) return@LaunchedEffect
        if (items?.getOrNull(index - 1) is HomeListItem.MonthHeader) {
            // The first row of its month: its own header goes to the top, the row right below it.
            listState.animateScrollToItem(index - 1)
        } else {
            // Leave the row below the month header that will be pinned over the top of the list.
            val headerHeight = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.contentType == MONTH_HEADER_TYPE }?.size ?: monthHeaderHeight
            listState.animateScrollToItem(index, scrollOffset = -headerHeight)
        }
        currentOnScrolledToReceipt(target)
    }
    Column(
        modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        AppBar(
            title = stringResource(R.string.home_title),
            actions = {
                MoreMenu(
                    open = menuOpen,
                    onOpenChange = { menuOpen = it },
                    backupEnabled = backupEnabled,
                    onExportClick = onExportClick,
                    onImportClick = onRestoreClick,
                    onTrashClick = onTrashClick,
                )
            },
        )
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) {
            when {
                items == null -> Unit
                items.isEmpty() -> EmptyList(Modifier.align(Alignment.Center))
                else -> ReceiptList(
                    items = items,
                    listState = listState,
                    onReceiptClick = onReceiptClick,
                    onMonthHeaderMeasured = { monthHeaderHeight = it },
                )
            }
            AppSnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
        }
        CaptureBar(isSaving = isSaving, onImportClick = onImportClick, onScanClick = onScanClick)
    }

    if (showScanHint) {
        ScanHintSheet(onConfirm = onScanHintConfirm, onDismiss = onScanHintDismiss)
    }
    if (importChoiceCount != null) {
        ImportChoiceSheet(
            count = importChoiceCount,
            onCombine = onCombine,
            onImportSeparately = onImportSeparately,
            onDismiss = onImportChoiceDismiss,
        )
    }
    when (blockingProblem) {
        HomeBlockingProblem.SCANNER_UNAVAILABLE,
        HomeBlockingProblem.SCANNER_NO_PLAY_SERVICES,
        HomeBlockingProblem.SCANNER_OUTDATED,
        -> BlockingDialog(
            title = stringResource(R.string.scan_unavailable_title),
            message = stringResource(
                when (blockingProblem) {
                    HomeBlockingProblem.SCANNER_NO_PLAY_SERVICES -> R.string.scan_unavailable_no_play_services
                    HomeBlockingProblem.SCANNER_OUTDATED -> R.string.scan_unavailable_update
                    else -> R.string.scan_unavailable_photos
                },
            ),
            onOk = onBlockingProblemOk,
            modifier = Modifier.testTag(HomeTestTags.SCANNER_UNAVAILABLE),
        )
        HomeBlockingProblem.PICKER_UNAVAILABLE -> BlockingDialog(
            title = stringResource(R.string.import_picker_unavailable_title),
            message = stringResource(R.string.import_picker_unavailable_message),
            onOk = onBlockingProblemOk,
            modifier = Modifier.testTag(HomeTestTags.PICKER_UNAVAILABLE),
        )
        null -> Unit
    }
}

/** "No receipts yet" and one short hint line; no button (the capture bar is right below). */
@Composable
private fun EmptyList(modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    Column(
        modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.home_empty),
            style = ReceiptVaultTheme.type.dialogTitle,
            color = colors.ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag(HomeTestTags.EMPTY),
        )
        Text(
            text = stringResource(R.string.home_empty_hint),
            style = ReceiptVaultTheme.type.body,
            color = colors.fadedInk,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag(HomeTestTags.EMPTY_HINT),
        )
    }
}

@Composable
private fun ReceiptList(
    items: List<HomeListItem>,
    listState: LazyListState,
    onReceiptClick: (Long) -> Unit,
    onMonthHeaderMeasured: (heightPx: Int) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag(HomeTestTags.LIST),
        state = listState,
        contentPadding = PaddingValues(bottom = 8.dp),
    ) {
        for (item in items) {
            when (item) {
                is HomeListItem.MonthHeader -> stickyHeader(key = item.key, contentType = MONTH_HEADER_TYPE) {
                    MonthHeader(item, Modifier.onSizeChanged { onMonthHeaderMeasured(it.height) })
                }
                is HomeListItem.Receipt -> item(key = item.key, contentType = RECEIPT_TYPE) {
                    ReceiptListRow(item, onClick = { onReceiptClick(item.row.id) })
                }
            }
        }
    }
}

/**
 * "November 2026" in the phone's own month-and-year format, month in 700 and the year in 400. Hidden from TalkBack:
 * every row's label already says its full date.
 */
@Composable
private fun MonthHeader(item: HomeListItem.MonthHeader, modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    val context = LocalContext.current
    val label = DateUtils.formatDateTime(
        context,
        item.labelMillis,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_MONTH_DAY or DateUtils.FORMAT_SHOW_YEAR,
    )
    val year = String.format(Locale.getDefault(), "%d", item.yearMonth.year)
    val yearStart = label.lastIndexOf(year)
    val text = buildAnnotatedString {
        if (yearStart < 0) {
            append(label)
        } else {
            append(label.substring(0, yearStart))
            withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = colors.fadedInk)) { append(year) }
            append(label.substring(yearStart + year.length))
        }
    }
    Text(
        text = text,
        style = ReceiptVaultTheme.type.rowTime,
        color = colors.ink,
        modifier = modifier
            .fillMaxWidth()
            .testTag(HomeTestTags.MONTH_HEADER)
            .clearAndSetSemantics {}
            .background(colors.bg)
            .padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

/**
 * One receipt: the day stub, the 80 × 106 dp thumbnail (from the top), then the time (and "New" when marked), the page
 * count and up to two lines of the note. One click target, labelled for TalkBack "Receipt, ‹date, time›, ‹n pages›
 * [, note: …][, new]"; the stub and the thumbnail are hidden from TalkBack.
 */
@Composable
private fun ReceiptListRow(item: HomeListItem.Receipt, onClick: () -> Unit) {
    val row = item.row
    val colors = ReceiptVaultTheme.colors
    val type = ReceiptVaultTheme.type
    val context = LocalContext.current
    // The phone's own date and time formats (including its 12/24-hour setting), in the current time zone.
    val time = DateUtils.formatDateTime(context, row.capturedAtMillis, DateUtils.FORMAT_SHOW_TIME)
    val fullDate = DateUtils.formatDateTime(
        context,
        row.capturedAtMillis,
        DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or
            DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
    )
    val pages = pluralStringResource(R.plurals.receipt_page_count, row.pageCount, row.pageCount)
    // Line breaks become spaces, so a note's first line is never cut short just because a second line follows.
    val note = row.note?.asOneLine()?.takeIf { it.isNotEmpty() }
    var label = stringResource(R.string.home_row_description, fullDate, pages)
    if (note != null) label = stringResource(R.string.home_row_description_note, label, note)
    if (row.isNew) label = stringResource(R.string.home_row_description_new, label)
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                if (row.isNew) {
                    Modifier
                        .background(colors.accentWash)
                        .drawBehind { drawRect(colors.accent, size = Size(4.dp.toPx(), size.height)) }
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(HomeTestTags.RECEIPT_ROW)
            .padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
    ) {
        DayStubColumn(item)
        Spacer(Modifier.width(8.dp))
        ReceiptImage(
            file = row.thumbnail,
            modifier = Modifier
                .size(width = 80.dp, height = 106.dp)
                .testTag(HomeTestTags.RECEIPT_THUMBNAIL)
                .clearAndSetSemantics {},
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = time, style = type.rowTime, color = colors.ink)
                if (row.isNew) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.home_new_mark),
                        style = type.tag,
                        color = colors.onAccent,
                        modifier = Modifier
                            .background(colors.accent, ReceiptVaultShapes.tag)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                            .testTag(HomeTestTags.RECEIPT_NEW),
                    )
                }
            }
            Text(text = pages, style = type.meta, color = colors.fadedInk)
            if (note != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = note,
                    style = type.meta,
                    color = colors.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(HomeTestTags.RECEIPT_NOTE),
                )
            }
        }
    }
}

/**
 * The first receipt of a day: the day number (22/24 700) with the weekday under it. A later receipt of the same day:
 * the day number again, light, so the date stays in view when the first row has scrolled away. At least 48 dp wide,
 * wider with a large font. Hidden from TalkBack (the row's label has the date).
 */
@Composable
private fun DayStubColumn(item: HomeListItem.Receipt) {
    val colors = ReceiptVaultTheme.colors
    val type = ReceiptVaultTheme.type
    val day = String.format(Locale.getDefault(), "%d", item.dayOfMonth)
    // Every row's stub has the width of the widest day number, at least 48 dp, so the thumbnails line up at any
    // font size.
    val textMeasurer = rememberTextMeasurer()
    val widest = String.format(Locale.getDefault(), "%d", WIDEST_DAY)
    val stubWidth = with(LocalDensity.current) {
        maxOf(48.dp, textMeasurer.measure(widest, type.dayStub, maxLines = 1).size.width.toDp() + 4.dp)
    }
    Column(
        Modifier
            .width(stubWidth)
            .padding(top = 2.dp)
            .testTag(HomeTestTags.DAY_STUB)
            .clearAndSetSemantics {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when (item.dayStub) {
            DayStub.FIRST -> {
                val weekday = DateUtils.formatDateTime(
                    LocalContext.current,
                    item.row.capturedAtMillis,
                    DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY,
                )
                Text(text = day, style = type.dayStub, color = colors.ink)
                Text(text = weekday, style = type.smallLabel, color = colors.fadedInk)
            }
            DayStub.CONTINUATION -> Text(
                text = day,
                style = type.rowTime.copy(fontWeight = FontWeight.Normal),
                color = colors.fadedInk,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** The widest day number in tabular figures: any two digits. */
private const val WIDEST_DAY = 28

/** The note's lines joined with single spaces, for a short preview. */
internal fun String.asOneLine(): String =
    lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

/**
 * The ⋮ button (TalkBack "More options") and its menu: Export, Import and Trash. Each entry closes the menu first.
 * Export and Import are off while [backupEnabled] is false (a job is not idle). The menu is a separate window, so it is
 * not shown on a screen that no longer takes input ([LocalScreenInert]).
 */
@Composable
private fun MoreMenu(
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    backupEnabled: Boolean,
    onExportClick: () -> Unit,
    onImportClick: () -> Unit,
    onTrashClick: () -> Unit,
) {
    Box {
        AppIconButton(
            icon = R.drawable.ic_more,
            contentDescription = stringResource(R.string.home_more_options),
            onClick = { onOpenChange(true) },
            modifier = Modifier.testTag(HomeTestTags.MORE),
        )
        DropdownMenu(
            expanded = open && !LocalScreenInert.current,
            onDismissRequest = { onOpenChange(false) },
            shape = ReceiptVaultShapes.card,
            containerColor = ReceiptVaultTheme.colors.surface,
            modifier = Modifier.testTag(HomeTestTags.MENU),
        ) {
            MoreMenuItem(R.drawable.ic_up, R.string.home_menu_export, HomeTestTags.MENU_EXPORT, enabled = backupEnabled) {
                onOpenChange(false)
                onExportClick()
            }
            MoreMenuItem(R.drawable.ic_down, R.string.home_menu_import, HomeTestTags.MENU_IMPORT, enabled = backupEnabled) {
                onOpenChange(false)
                onImportClick()
            }
            MoreMenuItem(R.drawable.ic_trash, R.string.home_menu_trash, HomeTestTags.MENU_TRASH) {
                onOpenChange(false)
                onTrashClick()
            }
        }
    }
}

@Composable
private fun MoreMenuItem(
    @DrawableRes icon: Int,
    @StringRes text: Int,
    tag: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = ReceiptVaultTheme.colors
    DropdownMenuItem(
        text = { Text(stringResource(text), style = ReceiptVaultTheme.type.body) },
        onClick = onClick,
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
        enabled = enabled,
        colors = MenuDefaults.itemColors(
            textColor = colors.ink,
            leadingIconColor = colors.ink,
            disabledTextColor = colors.disabled,
            disabledLeadingIconColor = colors.disabled,
        ),
        modifier = Modifier.testTag(tag),
    )
}

/**
 * The one-time hint before the first scan. "Scan now" records it and starts the scanner; "Not now", Back, a swipe
 * down and a tap on the scrim do not record it, so it shows again next time.
 */
@Composable
private fun ScanHintSheet(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    CaptureSheet(onDismissRequest = onDismiss, modifier = Modifier.testTag(HomeTestTags.SCAN_HINT)) {
        SheetTitle(stringResource(R.string.scan_hint_title))
        SheetText(stringResource(R.string.scan_hint_message))
        SheetText(stringResource(R.string.scan_hint_retry))
        SheetButtons {
            AppButton(
                text = stringResource(R.string.scan_hint_not_now),
                onClick = onDismiss,
                style = AppButtonStyle.AccentText,
                modifier = Modifier.testTag(HomeTestTags.SCAN_HINT_NOT_NOW),
            )
            AppButton(
                text = stringResource(R.string.scan_hint_scan_now),
                onClick = onConfirm,
                style = AppButtonStyle.Accent,
                modifier = Modifier.testTag(HomeTestTags.SCAN_HINT_OK),
            )
        }
    }
}

/**
 * "5 photos picked": one receipt with every photo as a page (in tap order), one receipt per photo, or Cancel. It
 * cannot be closed by a tap on the scrim or a swipe, so a large selection is not lost by accident; Cancel and Back
 * drop the selection.
 */
@Composable
private fun ImportChoiceSheet(count: Int, onCombine: () -> Unit, onImportSeparately: () -> Unit, onDismiss: () -> Unit) {
    CaptureSheet(
        onDismissRequest = onDismiss,
        dismissible = false,
        modifier = Modifier.testTag(HomeTestTags.IMPORT_CHOICE),
    ) {
        SheetTitle(pluralStringResource(R.plurals.import_choice_title, count, count))
        Spacer(Modifier.height(8.dp))
        ChoiceTile(
            icon = R.drawable.ic_pages,
            title = pluralStringResource(R.plurals.import_choice_combine, count, count),
            detail = stringResource(R.string.import_choice_combine_detail),
            onClick = onCombine,
            modifier = Modifier.testTag(HomeTestTags.IMPORT_COMBINE),
        )
        ChoiceTile(
            icon = R.drawable.ic_split,
            title = pluralStringResource(R.plurals.import_choice_separately, count, count),
            detail = stringResource(R.string.import_choice_separately_detail),
            onClick = onImportSeparately,
            modifier = Modifier.testTag(HomeTestTags.IMPORT_SEPARATELY),
        )
        SheetButtons {
            AppButton(
                text = stringResource(R.string.import_choice_cancel),
                onClick = onDismiss,
                style = AppButtonStyle.AccentText,
                modifier = Modifier.testTag(HomeTestTags.IMPORT_CANCEL),
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    ReceiptVaultTheme {
        HomeScreen(
            items = receiptListItems(
                listOf(
                    ReceiptRow(id = 2, uuid = "b", capturedAtMillis = 1_795_000_000_000, pageCount = 1, thumbnail = null, note = "Note", isNew = true),
                    ReceiptRow(id = 1, uuid = "a", capturedAtMillis = 1_794_900_000_000, pageCount = 3, thumbnail = null),
                ),
                ZoneId.systemDefault(),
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
