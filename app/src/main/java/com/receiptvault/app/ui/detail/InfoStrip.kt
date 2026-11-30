package com.receiptvault.app.ui.detail

import android.text.format.DateUtils
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.ui.components.AppButton
import com.receiptvault.app.ui.components.AppButtonSize
import com.receiptvault.app.ui.components.AppButtonStyle
import com.receiptvault.app.ui.components.scrollEdgeFades
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import com.receiptvault.app.ui.theme.TABULAR_NUMBERS

/**
 * The info strip below the viewer (docs/plans/step-4b-ui-polish.md, section 2.4), never over the image, so it cannot
 * clash with pan gestures. Tapping it outside its button toggles [expanded] (200 ms height animation; instant when the
 * phone's animations are off); TalkBack names the tap "Show details" / "Show less". Expanded, it takes at most
 * [maxHeight] (60 % of the screen) and its text scrolls inside (fading at an edge with more beyond it), while its
 * button stays at the bottom, in thumb reach.
 *
 * - Active mode ([trash] null): collapsed, the first time line, the note's first line, and "Edit note" / "Add note"
 *   (one tap) with "Share" at the other end of the same row (step 4c; [StripButtons]; no Share for a receipt without
 *   stored pages); expanded, every time line and the whole note, with the same buttons.
 * - Trashed mode: collapsed, the red banner ("In the trash, 12 days left", "Moved …") and a full-width Restore, so
 *   the page stays fully visible; expanded, also the time lines and the note (read only).
 *
 * The strip draws under the navigation bar and pads its content by it.
 */
@Composable
internal fun InfoStrip(
    receipt: ReceiptDetail,
    trash: TrashedReceiptInfo?,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    isWriting: Boolean,
    onEditNoteClick: () -> Unit,
    onRestoreClick: () -> Unit,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
    onShareClick: () -> Unit = {},
) {
    val colors = ReceiptVaultTheme.colors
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
            // A tap anywhere outside the button toggles; the button's own tap is consumed before it gets here. Not a
            // `clickable`, so the strip's texts stay separate nodes (time lines, note, banner) instead of being merged.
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
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp),
    ) {
        GrabHandle()
        val textScroll = rememberScrollState()
        Column(
            Modifier
                .weight(1f, fill = false)
                // When the capped strip cuts its text, the cut edge fades, so it reads as "scroll for more".
                .scrollEdgeFades(textScroll, colors.surface)
                .verticalScroll(textScroll),
        ) {
            if (trash != null) TrashBanner(trash)
            val lines = when {
                expanded -> receipt.timeLines
                trash == null -> receipt.timeLines.take(1)
                else -> emptyList()
            }
            lines.forEach { TimeLineRow(it) }
            val note = receipt.note
            if (note != null && (expanded || trash == null)) {
                if (expanded) {
                    Box(
                        Modifier
                            .padding(top = 8.dp)
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(colors.hairline),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = note,
                        style = ReceiptVaultTheme.type.body,
                        color = colors.ink,
                        modifier = Modifier.testTag(ReceiptDetailTestTags.NOTE),
                    )
                } else {
                    Text(
                        text = note,
                        style = ReceiptVaultTheme.type.body,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .testTag(ReceiptDetailTestTags.NOTE),
                    )
                }
            }
        }
        if (trash == null && receipt.storedPageCount == 0) {
            // No stored pages, nothing to share: "Add note" / "Edit note" alone.
            EditNoteButton(
                receipt = receipt,
                onClick = onEditNoteClick,
                modifier = Modifier
                    .padding(top = 4.dp)
                    // The text button's own padding is pulled back, so its icon lines up with the text above.
                    .offset(x = (-12).dp),
            )
        } else if (trash == null) {
            StripButtons(
                editNote = { EditNoteButton(receipt = receipt, onClick = onEditNoteClick) },
                share = {
                    AppButton(
                        text = stringResource(R.string.detail_share),
                        onClick = onShareClick,
                        // Secondary to "Edit note": ink, not the accent.
                        style = AppButtonStyle.InkText,
                        size = AppButtonSize.Small,
                        icon = R.drawable.ic_share,
                        modifier = Modifier.testTag(ReceiptDetailTestTags.SHARE),
                    )
                },
                modifier = Modifier.padding(top = 4.dp),
            )
        } else {
            AppButton(
                text = stringResource(R.string.trash_restore),
                onClick = onRestoreClick,
                style = AppButtonStyle.Accent,
                icon = R.drawable.ic_restore,
                enabled = !isWriting,
                modifier = Modifier
                    .padding(top = 8.dp)
                    .fillMaxWidth()
                    .testTag(ReceiptDetailTestTags.RESTORE),
            )
        }
    }
}

/** "Add note" / "Edit note". */
@Composable
private fun EditNoteButton(receipt: ReceiptDetail, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AppButton(
        text = stringResource(if (receipt.note == null) R.string.detail_add_note else R.string.detail_edit_note),
        onClick = onClick,
        style = AppButtonStyle.AccentText,
        size = AppButtonSize.Small,
        icon = R.drawable.ic_pen,
        modifier = modifier.testTag(ReceiptDetailTestTags.EDIT_NOTE),
    )
}

/**
 * The active strip's buttons: [editNote] at the start and [share] at the end of one row, each text button's own 12 dp
 * padding pulled back so its icon and text line up with the strip's text (the time line's date ends where Share's label
 * ends). When both do not fit on one row (very large font sizes), they stack, "Edit note" on top, both at the start,
 * instead of clipping.
 */
@Composable
private fun StripButtons(editNote: @Composable () -> Unit, share: @Composable () -> Unit, modifier: Modifier = Modifier) {
    Layout(contents = listOf(editNote, share), modifier = modifier.fillMaxWidth()) { (editList, shareList), constraints ->
        val editMeasurable = editList.single()
        val shareMeasurable = shareList.single()
        val width = constraints.maxWidth
        val pullBack = 12.dp.roundToPx()
        val gap = 8.dp.roundToPx()
        // Each button may reach 12 dp past the row's edge on its outer side (its own padding there is empty).
        val available = width + 2 * pullBack
        val editWidth = editMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        val shareWidth = shareMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        if (editWidth + gap + shareWidth <= available) {
            val edit = editMeasurable.measure(Constraints.fixedWidth(editWidth))
            val share = shareMeasurable.measure(Constraints.fixedWidth(shareWidth))
            val height = maxOf(edit.height, share.height)
            layout(width, height) {
                edit.placeRelative(-pullBack, (height - edit.height) / 2)
                share.placeRelative(width - shareWidth + pullBack, (height - share.height) / 2)
            }
        } else {
            // Stacked: each as wide as its label needs, up to the row (a longer label wraps inside its button).
            val maxWidth = available.coerceAtLeast(0)
            val edit = editMeasurable.measure(Constraints(maxWidth = maxWidth))
            val share = shareMeasurable.measure(Constraints(maxWidth = maxWidth))
            layout(width, edit.height + share.height) {
                edit.placeRelative(-pullBack, 0)
                share.placeRelative(-pullBack, edit.height)
            }
        }
    }
}

@Composable
private fun GrabHandle() {
    Box(Modifier.fillMaxWidth().padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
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
        TimeLine.Kind.IMPORTED -> R.string.detail_imported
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
    Spacer(Modifier.height(8.dp))
}
