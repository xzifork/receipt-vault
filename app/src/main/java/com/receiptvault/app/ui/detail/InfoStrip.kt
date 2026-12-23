package com.receiptvault.app.ui.detail

import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.receiptvault.app.R
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.ui.ReadStatus
import com.receiptvault.app.ui.ShownValues
import com.receiptvault.app.ui.components.AppButton
import com.receiptvault.app.ui.components.AppButtonSize
import com.receiptvault.app.ui.components.AppButtonStyle
import com.receiptvault.app.ui.components.MerchantText
import com.receiptvault.app.ui.components.ReadStatusLine
import com.receiptvault.app.ui.components.TotalText
import com.receiptvault.app.ui.components.isLargeFont
import com.receiptvault.app.ui.components.markedValue
import com.receiptvault.app.ui.components.scrollEdgeFades
import com.receiptvault.app.ui.components.spokenValue
import com.receiptvault.app.ui.components.text
import com.receiptvault.app.ui.dayAdded
import com.receiptvault.app.ui.fullDay
import com.receiptvault.app.ui.home.asOneLine
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import com.receiptvault.app.ui.theme.TABULAR_NUMBERS

/**
 * The panel below the viewer, never over the image, so it cannot clash with pan gestures: the shop name and the total,
 * the date, and one link beside it: "Check total", else "Check date", else "Add note". Above them, why a value is missing
 * or marked ([DetailStatus]), with what helps. While every value is empty, only that and the day it was added.
 *
 * Tapping it outside its buttons toggles [expanded] (200 ms height animation; instant when the phone's animations are
 * off), which shows the whole note and the time lines; TalkBack names the tap "Show details" / "Show less". It takes at
 * most [maxHeight] (60 % of the screen) and its text scrolls inside (fading at an edge with more beyond it), while its
 * buttons stay at the bottom, in thumb reach: "Edit", "To gallery" and "Share" (the last two only with an image). In the
 * trash ([trash] set) nothing can be edited: the red banner and Restore instead.
 *
 * The panel draws under the navigation bar and pads its content by it.
 */
@Composable
internal fun InfoStrip(
    receipt: ReceiptDetail,
    trash: TrashedReceiptInfo?,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    isWriting: Boolean,
    onEditClick: (EditorTab?) -> Unit,
    onRestoreClick: () -> Unit,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
    onShareClick: () -> Unit = {},
    onSaveToGalleryClick: () -> Unit = {},
    onReadAgainClick: () -> Unit = {},
    onUpdatePlayServicesClick: () -> Unit = {},
    onOpenDownloadPageClick: () -> Unit = {},
) {
    val colors = ReceiptVaultTheme.colors
    val type = ReceiptVaultTheme.type
    val currentExpanded by rememberUpdatedState(expanded)
    val currentOnExpandedChange by rememberUpdatedState(onExpandedChange)
    val toggleLabel = stringResource(if (expanded) R.string.detail_show_less else R.string.detail_show_details)
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .background(colors.surface)
            .drawBehind {
                val line = 1.dp.toPx()
                drawLine(colors.hairline, Offset(0f, line / 2), Offset(size.width, line / 2), strokeWidth = line)
            }
            // A tap anywhere outside a button toggles; a button's own tap is consumed before it gets here. Not a
            // `clickable`, so the panel's texts stay separate nodes instead of being merged.
            .pointerInput(Unit) { detectTapGestures(onTap = { currentOnExpandedChange(!currentExpanded) }) }
            .semantics {
                role = Role.Button
                onClick(label = toggleLabel) {
                    currentOnExpandedChange(!currentExpanded)
                    true
                }
            }
            .testTag(ReceiptDetailTestTags.INFO_STRIP)
            .animateContentSize(animationSpec = tween(durationMillis = 200))
            .windowInsetsPadding(
                WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
                    .union(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            )
            .padding(horizontal = 16.dp),
    ) {
        GrabHandle()
        val textScroll = rememberScrollState()
        Column(
            Modifier
                .weight(1f, fill = false)
                // When the capped panel cuts its text, the cut edge fades, so it reads as "scroll for more".
                .scrollEdgeFades(textScroll, colors.surface)
                .verticalScroll(textScroll),
        ) {
            receipt.status?.let { status ->
                StatusBlock(status, trash != null, onReadAgainClick, onUpdatePlayServicesClick, onOpenDownloadPageClick)
            }
            val values = receipt.values
            val showsValues = !values.isEmpty || receipt.status == null
            if (showsValues) ValuesLine(values)
            DateLine(
                text = when {
                    values.date != null -> fullDay(LocalContext.current, values.date)
                    showsValues -> stringResource(R.string.value_no_date)
                    else -> stringResource(R.string.added_on, fullDay(LocalContext.current, dayAdded(receipt.addedAtMillis)))
                },
                isUnsure = values.isDateUnsure,
                link = when {
                    trash != null -> null
                    values.isTotalUnsure -> EditorTab.TOTAL
                    values.isDateUnsure -> EditorTab.DATE
                    receipt.note == null -> EditorTab.NOTE
                    else -> null
                },
                onLinkClick = onEditClick,
                isAboveNote = receipt.note != null,
            )
            if (receipt.note != null) {
                Text(
                    text = if (expanded) receipt.note else receipt.note.asOneLine(),
                    style = type.body,
                    color = colors.ink,
                    maxLines = if (expanded) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(top = LineSpacing)
                        .testTag(ReceiptDetailTestTags.NOTE),
                )
            }
            if (expanded) {
                Box(
                    Modifier
                        .padding(top = if (receipt.note != null) 10.dp else 0.dp, bottom = 6.dp)
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(colors.hairline),
                )
                receipt.timeLines.forEach { TimeLineRow(it) }
            }
            if (trash != null) TrashBanner(trash)
        }
        if (trash != null) {
            AppButton(
                text = stringResource(R.string.trash_restore),
                onClick = onRestoreClick,
                style = AppButtonStyle.Accent,
                icon = R.drawable.ic_restore,
                enabled = !isWriting,
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .fillMaxWidth()
                    .testTag(ReceiptDetailTestTags.RESTORE),
            )
        } else if (!receipt.hasImage) {
            // Without its image, nothing to share or save: "Edit" alone.
            EditButton(
                onClick = { onEditClick(null) },
                modifier = Modifier
                    .padding(vertical = 4.dp)
                    // The text button's own padding is pulled back, so its icon lines up with the text above.
                    .offset(x = (-12).dp),
            )
        } else {
            StripButtons(
                edit = { EditButton(onClick = { onEditClick(null) }) },
                saveToGallery = {
                    AppButton(
                        text = stringResource(R.string.detail_save_to_gallery),
                        onClick = onSaveToGalleryClick,
                        style = AppButtonStyle.InkText,
                        size = AppButtonSize.Small,
                        icon = R.drawable.ic_download,
                        contentDescription = stringResource(R.string.detail_save_to_gallery_description),
                        modifier = Modifier.testTag(ReceiptDetailTestTags.SAVE_TO_GALLERY),
                    )
                },
                share = {
                    AppButton(
                        text = stringResource(R.string.detail_share),
                        onClick = onShareClick,
                        // Secondary to "Edit": ink, not the accent.
                        style = AppButtonStyle.InkText,
                        size = AppButtonSize.Small,
                        icon = R.drawable.ic_share,
                        modifier = Modifier.testTag(ReceiptDetailTestTags.SHARE),
                    )
                },
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun EditButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    AppButton(
        text = stringResource(R.string.detail_edit),
        onClick = onClick,
        style = AppButtonStyle.AccentText,
        size = AppButtonSize.Small,
        icon = R.drawable.ic_pen,
        modifier = modifier.testTag(ReceiptDetailTestTags.EDIT),
    )
}

/** Between the panel's lines of text. */
private val LineSpacing = 4.dp

/** The shop name and the total, 19 sp; the total below the name with a large font. */
@Composable
private fun ValuesLine(values: ShownValues) {
    val style = ReceiptVaultTheme.type.dialogTitle
    if (isLargeFont()) {
        MerchantText(values, style, Modifier.padding(top = 4.dp))
        TotalText(values, style)
    } else {
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MerchantText(values, style, Modifier.weight(1f))
            TotalText(values, style)
        }
    }
}

/**
 * The date in lighter colour, and the one [link] at the end of its row (on its own row when it does not fit). Above a note
 * the row is only as high as its text; the link then reaches over the rows around it.
 */
@Composable
private fun DateLine(text: String, isUnsure: Boolean, link: EditorTab?, onLinkClick: (EditorTab) -> Unit, isAboveNote: Boolean) {
    val type = ReceiptVaultTheme.type
    val spoken = spokenValue(text, isUnsure)
    val date = @Composable { modifier: Modifier ->
        Text(
            text = markedValue(text, isUnsure),
            style = type.body.copy(fontFeatureSettings = TABULAR_NUMBERS),
            color = ReceiptVaultTheme.colors.fadedInk,
            modifier = modifier
                .testTag(ReceiptDetailTestTags.DATE)
                .semantics { contentDescription = spoken },
        )
    }
    if (link == null) {
        date(Modifier.padding(top = LineSpacing))
        return
    }
    FlowRow(
        Modifier
            .fillMaxWidth()
            .padding(top = if (isAboveNote) LineSpacing else 0.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        date(Modifier)
        AppButton(
            text = stringResource(
                when (link) {
                    EditorTab.TOTAL -> R.string.detail_check_total
                    EditorTab.DATE -> R.string.detail_check_date
                    else -> R.string.detail_add_note
                },
            ),
            onClick = { onLinkClick(link) },
            style = AppButtonStyle.AccentText,
            size = AppButtonSize.Small,
            modifier = Modifier
                // Its label ends where the total ends, or starts where the date starts, beside the button's own padding.
                .layout { measurable, constraints ->
                    val padding = 12.dp.roundToPx()
                    val button = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth + 2 * padding))
                    val height = if (isAboveNote) minOf(button.height, 21.sp.roundToPx()) else button.height
                    layout((button.width - 2 * padding).coerceAtLeast(0), height) {
                        button.placeRelative(-padding, (height - button.height) / 2)
                    }
                }
                .testTag(ReceiptDetailTestTags.LINK),
        )
    }
}

/** Why a value is missing or marked, one line on what helps, and the button for it (none in the trash). */
@Composable
private fun StatusBlock(
    status: DetailStatus,
    isInTrash: Boolean,
    onReadAgainClick: () -> Unit,
    onUpdatePlayServicesClick: () -> Unit,
    onOpenDownloadPageClick: () -> Unit,
) {
    val type = ReceiptVaultTheme.type
    val isWaiting = status.status == ReadStatus.WAITING
    val isOutdated = isWaiting && status.reading == ReadingState.PLAY_SERVICES_OUTDATED
    val button: (@Composable () -> Unit)? = when {
        isInTrash -> null
        status.canReadAgain -> { -> StatusButton(R.string.reading_again, onReadAgainClick) }
        isOutdated -> { -> StatusButton(R.string.reading_update, onUpdatePlayServicesClick) }
        else -> null
    }
    FlowRow(
        Modifier
            .fillMaxWidth()
            .padding(top = if (button == null) 4.dp else 0.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        ReadStatusLine(
            status = status.status,
            style = type.dialogTitle,
            iconSize = 22.dp,
            modifier = Modifier
                .heightIn(min = if (button == null) 36.dp else 48.dp)
                .padding(end = 8.dp),
            text = if (status.failedPages.isEmpty()) {
                stringResource(status.status.text)
            } else {
                pluralStringResource(
                    R.plurals.reading_failed_pages,
                    status.failedPages.size,
                    status.failedPages.joinToString(", ") { "%d".format(it) },
                )
            },
        )
        button?.invoke()
    }
    val line = when {
        status.status == ReadStatus.NEEDS_PLAY_SERVICES -> R.string.reading_no_play_services_line
        !isWaiting -> null
        isOutdated -> R.string.reading_update_line
        status.reading == ReadingState.NEEDS_INTERNET -> R.string.reading_internet_line
        else -> R.string.reading_stopped_line
    }
    if (line != null) {
        Text(
            text = stringResource(line),
            style = type.body,
            color = ReceiptVaultTheme.colors.ink,
            modifier = Modifier.testTag(ReceiptDetailTestTags.STATUS_LINE),
        )
    }
    if (status.status == ReadStatus.NEEDS_PLAY_SERVICES && !isInTrash) {
        StatusButton(R.string.reading_open_download_page, onOpenDownloadPageClick, Modifier.padding(top = 8.dp, bottom = 6.dp))
    }
}

@Composable
private fun StatusButton(@StringRes text: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AppButton(
        text = stringResource(text),
        onClick = onClick,
        style = AppButtonStyle.Tonal,
        size = AppButtonSize.Small,
        modifier = modifier.testTag(ReceiptDetailTestTags.STATUS_BUTTON),
    )
}

/**
 * The active panel's buttons: [edit] at the start, [saveToGallery] and [share] together at the end of one row, each
 * text button's own 12 dp padding pulled back on the row's outer edges so its icon and text line up with the strip's
 * text (the total ends where Share's label ends). Where they do not fit on one row (large font sizes,
 * narrow screens), "Edit" stays alone at the start and "To gallery" and Share move to a second row at the end, in
 * thumb reach; only where those two do not fit side by side either do all three stack in the row's order, at the start,
 * instead of clipping. The busy spinner takes the icon's place and width, so a running save never changes the layout.
 */
@Composable
private fun StripButtons(
    edit: @Composable () -> Unit,
    saveToGallery: @Composable () -> Unit,
    share: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(contents = listOf(edit, saveToGallery, share), modifier = modifier.fillMaxWidth()) { lists, constraints ->
        val (editMeasurable, galleryMeasurable, shareMeasurable) = lists.map { it.single() }
        val width = constraints.maxWidth
        val pullBack = 12.dp.roundToPx()
        val gap = 8.dp.roundToPx()
        // The outer buttons may reach 12 dp past the row's edges (their own padding there is empty).
        val available = width + 2 * pullBack
        val editWidth = editMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        val galleryWidth = galleryMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        val shareWidth = shareMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        when {
            // One row: "Edit" … "To gallery" Share.
            editWidth + gap + galleryWidth + shareWidth <= available -> {
                val edit = editMeasurable.measure(Constraints.fixedWidth(editWidth))
                val gallery = galleryMeasurable.measure(Constraints.fixedWidth(galleryWidth))
                val shareButton = shareMeasurable.measure(Constraints.fixedWidth(shareWidth))
                val height = maxOf(edit.height, gallery.height, shareButton.height)
                layout(width, height) {
                    edit.placeRelative(-pullBack, (height - edit.height) / 2)
                    val shareX = width - shareWidth + pullBack
                    shareButton.placeRelative(shareX, (height - shareButton.height) / 2)
                    gallery.placeRelative(shareX - galleryWidth, (height - gallery.height) / 2)
                }
            }
            // Two rows: "Edit" at the start; "To gallery" Share at the end of the second row.
            galleryWidth + shareWidth <= available -> {
                val edit = editMeasurable.measure(Constraints(maxWidth = available))
                val gallery = galleryMeasurable.measure(Constraints.fixedWidth(galleryWidth))
                val shareButton = shareMeasurable.measure(Constraints.fixedWidth(shareWidth))
                val second = maxOf(gallery.height, shareButton.height)
                layout(width, edit.height + second) {
                    edit.placeRelative(-pullBack, 0)
                    val shareX = width - shareWidth + pullBack
                    shareButton.placeRelative(shareX, edit.height + (second - shareButton.height) / 2)
                    gallery.placeRelative(shareX - galleryWidth, edit.height + (second - gallery.height) / 2)
                }
            }
            // Stacked: each as wide as its label needs, up to the row (a longer label wraps inside its button).
            else -> {
                val maxWidth = available.coerceAtLeast(0)
                val placeables = listOf(editMeasurable, galleryMeasurable, shareMeasurable)
                    .map { it.measure(Constraints(maxWidth = maxWidth)) }
                layout(width, placeables.sumOf { it.height }) {
                    var y = 0
                    placeables.forEach {
                        it.placeRelative(-pullBack, y)
                        y += it.height
                    }
                }
            }
        }
    }
}

@Composable
private fun GrabHandle() {
    Box(Modifier.fillMaxWidth().padding(top = 5.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(width = 32.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(ReceiptVaultTheme.colors.hairline),
        )
    }
}

/** A date and time with weekday and year, in the phone's own format and current time zone. */
@Composable
internal fun detailDateTime(millis: Long): String = DateUtils.formatDateTime(
    LocalContext.current,
    millis,
    DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or
        DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME,
)

/** "Scanned" on the left, the date and time on the right; one TalkBack item. Wraps rather than cuts. */
@Composable
private fun TimeLineRow(line: TimeLine) {
    val colors = ReceiptVaultTheme.colors
    val type = ReceiptVaultTheme.type
    val label = when (line.kind) {
        TimeLine.Kind.SCANNED -> R.string.detail_scanned
        TimeLine.Kind.PHOTO_TAKEN -> R.string.detail_photo_taken
        TimeLine.Kind.ADDED -> R.string.detail_added
    }
    Row(
        Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .testTag(ReceiptDetailTestTags.TIME_LINE)
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = stringResource(label), style = type.body, color = colors.fadedInk)
        Text(
            text = detailDateTime(line.millis),
            style = type.body.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = TABULAR_NUMBERS),
            color = colors.ink,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

/** "In the trash, 12 days left" (or "In the trash. Deleting soon.") in red, and "Moved …", on the red wash. */
@Composable
private fun TrashBanner(trash: TrashedReceiptInfo) {
    val colors = ReceiptVaultTheme.colors
    val type = ReceiptVaultTheme.type
    Column(
        Modifier
            .padding(top = 10.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.redWash)
            .testTag(ReceiptDetailTestTags.TRASH_BANNER)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            text = if (trash.daysLeft > 0) {
                pluralStringResource(R.plurals.trashed_banner, trash.daysLeft, trash.daysLeft)
            } else {
                stringResource(R.string.trashed_banner_soon)
            },
            style = type.body.copy(fontWeight = FontWeight.Bold),
            color = colors.red,
        )
        Text(
            text = stringResource(R.string.detail_moved_to_trash_at, detailDateTime(trash.movedAtMillis)),
            style = type.meta,
            color = colors.ink,
            modifier = Modifier.testTag(ReceiptDetailTestTags.MOVED_TO_TRASH_LINE),
        )
    }
}
