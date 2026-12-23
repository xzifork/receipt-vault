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
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.ui.components.AppBar
import com.receiptvault.app.ui.components.AppButton
import com.receiptvault.app.ui.components.AppButtonSize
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
import com.receiptvault.app.ui.components.ReceiptValueTestTags
import com.receiptvault.app.ui.components.RowHeadline
import com.receiptvault.app.ui.components.SheetButtons
import com.receiptvault.app.ui.components.SheetText
import com.receiptvault.app.ui.components.SheetTitle
import com.receiptvault.app.ui.components.UNSURE_MARK
import com.receiptvault.app.ui.components.isLargeFont
import com.receiptvault.app.ui.components.spokenValues
import com.receiptvault.app.ui.formatDay
import com.receiptvault.app.ui.fullDay
import com.receiptvault.app.ui.shortDay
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
    const val RECEIPT_NEW = ReceiptValueTestTags.NEW
    const val READING_NOTICE = "home_reading_notice"
    const val READING_UPDATE = "home_reading_update"
    const val SCAN_HINT = "home_scan_hint"
    const val SCAN_HINT_OK = "home_scan_hint_ok"
    const val SCAN_HINT_NOT_NOW = "home_scan_hint_not_now"
    const val SCANNER_UNAVAILABLE = "home_scanner_unavailable"
    const val PICKER_UNAVAILABLE = "home_picker_unavailable"
}

/** The lazy list's content type of a header (also used to find its height). */
private const val HEADER_TYPE = "header"
private const val RECEIPT_TYPE = "receipt"

/**
 * The list: the app bar "Receipt Vault" with one ⋮ button whose menu has Export ([onExportClick]), Import
 * ([onRestoreClick]) and Trash ([onTrashClick]); the receipts (none in the trash) under sticky headers, "Last added"
 * and the months, with day stubs ([receiptListItems]); the capture bar at the bottom (Photos, Scan, the saving line)
 * and short messages just above it. Tapping a row opens the receipt. Stateless apart from whether the menu is open
 * (saveable); every event goes to the caller.
 *
 * @param items the list's items ([receiptListItems]), or null while they are loading (nothing is shown then).
 * @param importChoiceCount when not null, the "N photos picked" question is shown for that many photos; it closes only
 *   through Cancel or Back ([onImportChoiceDismiss]).
 * @param readingNotice what unread receipts wait for, as a card above the list: internet once, or an update of Google Play
 *   services ([onUpdatePlayServicesClick]).
 * @param scrollToReceiptUuid a newly saved or corrected receipt: once its row is in [items], the list scrolls to it
 *   (below its pinned header) and then calls [onScrolledToReceipt] with its uuid. While the row is not there yet, nothing happens.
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
    readingNotice: ReadingState? = null,
    onUpdatePlayServicesClick: () -> Unit = {},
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
    var headerHeight by remember { mutableIntStateOf(0) }
    StayInPlaceWhenReceiptsMove(items, listState)
    val currentOnScrolledToReceipt by rememberUpdatedState(onScrolledToReceipt)
    LaunchedEffect(scrollToReceiptUuid, items) {
        val target = scrollToReceiptUuid ?: return@LaunchedEffect
        // Room's update with the new row arrives after the save returns: until then, the target just waits.
        val index = items?.indexOfFirst { it is HomeListItem.Receipt && it.row.uuid == target } ?: -1
        if (index < 0) return@LaunchedEffect
        if (items?.getOrNull(index - 1).let { it != null && it !is HomeListItem.Receipt }) {
            // The first row under its header: its own header goes to the top, the row right below it.
            listState.animateScrollToItem(index - 1)
        } else {
            // Leave the row below the header that will be pinned over the top of the list.
            val pinnedHeight = listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.contentType == HEADER_TYPE }?.size ?: headerHeight
            listState.animateScrollToItem(index, scrollOffset = -pinnedHeight)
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
        if (readingNotice != null && !items.isNullOrEmpty()) {
            ReadingNotice(readingNotice, onUpdatePlayServicesClick)
        }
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
                    onHeaderMeasured = { headerHeight = it },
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

/**
 * When receipts moved because they were read, the list stays where it is instead of following the topmost visible one to
 * its new place.
 */
@Composable
private fun StayInPlaceWhenReceiptsMove(items: List<HomeListItem>?, listState: LazyListState) {
    val shown = remember(listState) { arrayOfNulls<List<HomeListItem>>(1) }
    val before = shown[0]
    if (before !== items) {
        shown[0] = items
        val top = listState.firstVisibleItemIndex
        if (before != null && items != null && before.getOrNull(top)?.key != items.getOrNull(top)?.key &&
            before.receiptIds() == items.receiptIds()
        ) {
            SideEffect { listState.requestScrollToItem(top, listState.firstVisibleItemScrollOffset) }
        }
    }
}

private fun List<HomeListItem>.receiptIds(): Set<Long> = mapNotNullTo(HashSet()) { (it as? HomeListItem.Receipt)?.row?.id }

/** The card above the list: why receipts are not read yet, and "Update" when Google Play services are too old. */
@Composable
private fun ReadingNotice(reading: ReadingState, onUpdateClick: () -> Unit) {
    val colors = ReceiptVaultTheme.colors
    val outdated = reading == ReadingState.PLAY_SERVICES_OUTDATED
    val update = @Composable {
        AppButton(
            text = stringResource(R.string.reading_update),
            onClick = onUpdateClick,
            style = AppButtonStyle.Tonal,
            size = AppButtonSize.Small,
            modifier = Modifier.testTag(HomeTestTags.READING_UPDATE),
        )
    }
    val beside = !isLargeFont()
    Row(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .fillMaxWidth()
            .background(colors.surface, ReceiptVaultShapes.card)
            .testTag(HomeTestTags.READING_NOTICE)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(R.drawable.ic_info), contentDescription = null, tint = colors.ink)
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(if (outdated) R.string.reading_update_title else R.string.reading_internet_title),
                style = ReceiptVaultTheme.type.body.copy(fontWeight = FontWeight.Bold),
                color = colors.ink,
            )
            Text(
                text = stringResource(if (outdated) R.string.reading_update_message else R.string.reading_internet_message),
                style = ReceiptVaultTheme.type.meta,
                color = colors.fadedInk,
            )
            if (outdated && !beside) update()
        }
        if (outdated && beside) update()
    }
}

@Composable
private fun ReceiptList(
    items: List<HomeListItem>,
    listState: LazyListState,
    onReceiptClick: (Long) -> Unit,
    onHeaderMeasured: (heightPx: Int) -> Unit,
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
                is HomeListItem.Receipt -> item(key = item.key, contentType = RECEIPT_TYPE) {
                    ReceiptListRow(item, onClick = { onReceiptClick(item.row.id) })
                }
                else -> stickyHeader(key = item.key, contentType = HEADER_TYPE) {
                    ListHeader(item, Modifier.onSizeChanged { onHeaderMeasured(it.height) })
                }
            }
        }
    }
}

/**
 * "Last added", or "November 2026" in the phone's own month-and-year format, month in 700 and the year in 400. A month
 * is hidden from TalkBack: every row's label already says its full date.
 */
@Composable
private fun ListHeader(item: HomeListItem, modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    val month = item as? HomeListItem.MonthHeader
    Text(
        text = if (month == null) AnnotatedString(stringResource(R.string.home_last_added)) else monthLabel(month),
        style = ReceiptVaultTheme.type.rowTime,
        color = colors.ink,
        modifier = modifier
            .fillMaxWidth()
            .testTag(HomeTestTags.MONTH_HEADER)
            .then(if (month == null) Modifier.semantics { heading() } else Modifier.clearAndSetSemantics {})
            .background(colors.bg)
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp),
    )
}

@Composable
private fun monthLabel(item: HomeListItem.MonthHeader): AnnotatedString {
    val colors = ReceiptVaultTheme.colors
    val label = DateUtils.formatDateTime(
        LocalContext.current,
        item.labelMillis,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_MONTH_DAY or DateUtils.FORMAT_SHOW_YEAR,
    )
    val year = String.format(Locale.getDefault(), "%d", item.yearMonth.year)
    val yearStart = label.lastIndexOf(year)
    return buildAnnotatedString {
        if (yearStart < 0) {
            append(label)
        } else {
            append(label.substring(0, yearStart))
            withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = colors.fadedInk)) { append(year) }
            append(label.substring(yearStart + year.length))
        }
    }
}

/**
 * One receipt, at least 76 dp high: the day stub, the 48 × 64 dp thumbnail (from the top), then the shop name and the
 * total ([RowHeadline]), the day it was added when it has no date, up to two lines of the note and the page count when
 * there are several. One click target, labelled for TalkBack "‹values›, ‹date›, ‹n pages›[, note: …][, new]"; the stub
 * and the thumbnail are hidden from TalkBack.
 */
@Composable
private fun ReceiptListRow(item: HomeListItem.Receipt, onClick: () -> Unit) {
    val row = item.row
    val colors = ReceiptVaultTheme.colors
    val type = ReceiptVaultTheme.type
    val context = LocalContext.current
    val pages = pluralStringResource(R.plurals.receipt_page_count, row.pageCount, row.pageCount)
    val added = item.addedOn?.let { stringResource(R.string.added_on, shortDay(context, it)) }
    // Line breaks become spaces, so a note's first line is never cut short just because a second line follows.
    val note = row.note?.asOneLine()?.takeIf { it.isNotEmpty() }
    val spoken = spokenValues(context.resources, row.values, row.status, row.values.date?.let { fullDay(context, it) }, added)
    var label = stringResource(R.string.home_row_description, spoken, pages)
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
            .padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DayStubColumn(item.dayStub)
        ReceiptImage(
            file = row.thumbnail,
            modifier = Modifier
                .size(RowThumbnailSize)
                .testTag(HomeTestTags.RECEIPT_THUMBNAIL)
                .clearAndSetSemantics {},
        )
        Column(
            Modifier
                .weight(1f)
                .padding(top = 2.dp),
            verticalArrangement = Arrangement.spacedBy(RowLineSpacing),
        ) {
            RowHeadline(row.values, row.status, row.isNew)
            val details = @Composable {
                if (added != null) Text(text = added, style = type.meta, color = colors.fadedInk)
                if (note != null) {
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
            when {
                row.pageCount <= 1 -> details()
                isLargeFont() -> {
                    details()
                    Text(text = pages, style = type.meta, color = colors.fadedInk)
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(RowLineSpacing)) { details() }
                    Text(text = pages, style = type.meta, color = colors.fadedInk)
                }
            }
        }
    }
}

/**
 * The receipt's day: the number (22/24 700, lighter and with "?" when it may be wrong) and the weekday, or the month and
 * year; nothing when the row above shows the same day; "–" without a date. At least 48 dp wide, and with a large font
 * wide enough for a year and for a "?" that ends before the thumbnail. Hidden from TalkBack (the row's label has the date).
 */
@Composable
private fun DayStubColumn(stub: DayStub) {
    val colors = ReceiptVaultTheme.colors
    val type = ReceiptVaultTheme.type
    val textMeasurer = rememberTextMeasurer()
    val markStyle = type.rowTime.copy(fontWeight = FontWeight.Medium)
    // Every row's stub has the same width, so the thumbnails line up at any font size.
    val stubWidth = with(LocalDensity.current) {
        val day = textMeasurer.measure(number(WIDEST_DAY), type.dayStub, maxLines = 1).size.width.toDp()
        val mark = textMeasurer.measure(UNSURE_MARK, markStyle, maxLines = 1).size.width.toDp()
        // The "?" stands beside the centred number and may use 10 dp of the gap before the thumbnail.
        // "Oct 2026" may take two lines, but neither word is ever broken.
        val year = textMeasurer.measure(WIDEST_YEAR, type.smallLabel, maxLines = 1).size.width.toDp()
        maxOf(48.dp, year + 1.dp, day + (mark + 1.dp - 10.dp) * 2)
    }
    Column(
        Modifier
            .width(stubWidth)
            .padding(top = 3.dp)
            .testTag(HomeTestTags.DAY_STUB)
            .clearAndSetSemantics {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val label = when (stub) {
            is DayStub.Day -> {
                Row {
                    Text(
                        text = number(stub.date.dayOfMonth),
                        style = if (stub.isUnsure) type.dayStub.copy(fontWeight = FontWeight.Normal) else type.dayStub,
                        color = colors.ink,
                        modifier = Modifier.alignByBaseline(),
                    )
                    if (stub.isUnsure) {
                        Text(
                            text = UNSURE_MARK,
                            style = markStyle,
                            color = colors.fadedInk,
                            modifier = Modifier
                                .alignByBaseline()
                                // Beside the number, so the number stays centred over the weekday.
                                .layout { measurable, _ ->
                                    val mark = measurable.measure(Constraints())
                                    layout(0, mark.height) { mark.place(1.dp.roundToPx(), 0) }
                                },
                        )
                    }
                }
                formatDay(
                    LocalContext.current,
                    stub.date,
                    if (stub.withMonth) {
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_MONTH_DAY or DateUtils.FORMAT_ABBREV_MONTH or
                            DateUtils.FORMAT_SHOW_YEAR
                    } else {
                        DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
                    },
                )
            }
            is DayStub.NoDate -> {
                Text(text = "–", style = type.dayStub.copy(fontWeight = FontWeight.Normal), color = colors.fadedInk)
                if (stub.isRead) stringResource(R.string.value_no_date) else null
            }
            DayStub.SameDay -> null
        }
        if (label != null) Text(text = label, style = type.smallLabel, color = colors.fadedInk, textAlign = TextAlign.Center)
    }
}

private fun number(day: Int): String = String.format(Locale.getDefault(), "%d", day)

/** The widest day number in tabular figures: any two digits. */
private const val WIDEST_DAY = 28
private const val WIDEST_YEAR = "2028"

/** Between the lines of a row, in the list and the trash. */
val RowLineSpacing = 3.dp

/** A row's thumbnail, in the list and the trash. */
val RowThumbnailSize = DpSize(48.dp, 64.dp)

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
                    ReceiptRow(id = 2, uuid = "b", addedAtMillis = 1_795_000_000_000, pageCount = 1, thumbnail = null, note = "Note", isNew = true),
                    ReceiptRow(id = 1, uuid = "a", addedAtMillis = 1_794_900_000_000, pageCount = 3, thumbnail = null),
                ),
                emptyList(),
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
