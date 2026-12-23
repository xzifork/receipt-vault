package com.receiptvault.app.ui.components

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.ui.ReadStatus
import com.receiptvault.app.ui.ShownValues
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import com.receiptvault.app.ui.theme.TABULAR_NUMBERS

object ReceiptValueTestTags {
    const val MERCHANT = "value_merchant"
    const val TOTAL = "value_total"
    const val STATUS = "value_status"
    const val NEW = "value_new"
}

/** A value that may be wrong is followed by this; TalkBack says "not sure". */
const val UNSURE_MARK = "?"

/** From this font scale on, a receipt's total stands under its name, so neither is cut. */
private const val LARGE_FONT_SCALE = 1.3f

/** Whether the phone's font is so large that values stand below each other. */
@Composable
fun isLargeFont(): Boolean = LocalDensity.current.fontScale > LARGE_FONT_SCALE

/** The shop name, or "No merchant" in lighter type. */
@Composable
fun MerchantText(values: ShownValues, style: TextStyle, modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    Text(
        text = values.merchant ?: stringResource(R.string.value_no_merchant),
        style = if (values.merchant == null) style.copy(fontWeight = FontWeight.Normal) else style,
        color = if (values.merchant == null) colors.fadedInk else colors.ink,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.testTag(ReceiptValueTestTags.MERCHANT),
    )
}

/** The total, in lighter type with "?" when it may be wrong, or "No total". Never cut. */
@Composable
fun TotalText(values: ShownValues, style: TextStyle, modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    val total = values.total
    val light = total == null || values.isTotalUnsure
    // Only the "?" needs other words; the rest is read as it stands.
    val description = if (total != null && values.isTotalUnsure) spokenValue(total, true) else null
    Text(
        text = if (total == null) {
            AnnotatedString(stringResource(R.string.value_no_total))
        } else {
            markedValue(total, values.isTotalUnsure)
        },
        style = style.copy(
            fontWeight = if (light) FontWeight.Normal else style.fontWeight,
            fontFeatureSettings = TABULAR_NUMBERS,
        ),
        color = if (total == null) colors.fadedInk else colors.ink,
        modifier = modifier
            .testTag(ReceiptValueTestTags.TOTAL)
            .semantics { if (description != null) contentDescription = description },
    )
}

/** [text], followed by the "?" of a value that may be wrong. */
@Composable
fun markedValue(text: String, isUnsure: Boolean): AnnotatedString {
    val faded = ReceiptVaultTheme.colors.fadedInk
    return buildAnnotatedString {
        append(text)
        if (isUnsure) withStyle(SpanStyle(color = faded, fontWeight = FontWeight.Medium)) { append(UNSURE_MARK) }
    }
}

/** What TalkBack reads for a value: "$171.02, not sure". */
@Composable
fun spokenValue(text: String, isUnsure: Boolean): String =
    if (isUnsure) stringResource(R.string.value_not_sure, text) else text

/**
 * The first line of a list or trash row: the shop name and the total, or the [status] shown instead of them, and "New".
 * With a large font the total stands under the name.
 */
@Composable
fun RowHeadline(values: ShownValues, status: ReadStatus?, isNew: Boolean = false) {
    val style = ReceiptVaultTheme.type.rowTime
    when {
        status != null -> FlowRow(
            itemVerticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ReadStatusLine(status, style, iconSize = 18.dp)
            if (isNew) NewTag()
        }
        isLargeFont() -> Column {
            MerchantText(values, style)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                TotalText(values, style)
                if (isNew) NewTag()
            }
        }
        else -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MerchantText(values, style, Modifier.weight(1f, fill = false))
                if (isNew) NewTag()
            }
            TotalText(values, style)
        }
    }
}

/** The tag on a receipt of the latest arrival. */
@Composable
private fun NewTag() {
    val colors = ReceiptVaultTheme.colors
    Text(
        text = stringResource(R.string.home_new_mark),
        style = ReceiptVaultTheme.type.tag,
        color = colors.onAccent,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .background(colors.accent, ReceiptVaultShapes.tag)
            .padding(horizontal = 6.dp, vertical = 1.dp)
            .testTag(ReceiptValueTestTags.NEW),
    )
}

/** Why values are missing ("Reading…"): an icon and one line. [text] replaces the status's own text. */
@Composable
fun ReadStatusLine(
    status: ReadStatus,
    style: TextStyle,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    text: String = stringResource(status.text),
) {
    val colors = ReceiptVaultTheme.colors
    val waiting = status == ReadStatus.WAITING || status == ReadStatus.NEEDS_PLAY_SERVICES
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (iconSize > 20.dp) 9.dp else 7.dp),
    ) {
        Icon(
            painter = painterResource(
                when (status) {
                    ReadStatus.READING -> R.drawable.ic_reading
                    ReadStatus.WAITING -> R.drawable.ic_clock
                    ReadStatus.NEEDS_PLAY_SERVICES -> R.drawable.ic_phone
                    ReadStatus.UNREADABLE -> R.drawable.ic_unread
                },
            ),
            contentDescription = null,
            tint = when {
                status == ReadStatus.READING -> colors.accent
                waiting -> colors.fadedInk
                else -> colors.ink
            },
            modifier = Modifier.size(iconSize),
        )
        Text(
            text = text,
            style = style.copy(fontWeight = FontWeight.Medium),
            color = if (waiting) colors.fadedInk else colors.ink,
            modifier = Modifier
                .weight(1f, fill = false)
                .testTag(ReceiptValueTestTags.STATUS),
        )
    }
}

val ReadStatus.text: Int
    get() = when (this) {
        ReadStatus.READING -> R.string.reading_now
        ReadStatus.WAITING -> R.string.reading_waiting
        ReadStatus.NEEDS_PLAY_SERVICES -> R.string.reading_needs_play_services
        ReadStatus.UNREADABLE -> R.string.reading_failed
    }

/**
 * What TalkBack reads for a row's values: the shop name, the total and [date] (already formatted; null: none is known),
 * or the [status] shown instead of them, and [added] ("Added Tue, Nov 17") when the row says so.
 */
fun spokenValues(resources: Resources, values: ShownValues, status: ReadStatus?, date: String?, added: String?): String {
    fun spoken(text: String, isUnsure: Boolean) = if (isUnsure) resources.getString(R.string.value_not_sure, text) else text
    val shown = if (status != null) {
        listOf(resources.getString(status.text))
    } else {
        listOf(
            values.merchant ?: resources.getString(R.string.value_no_merchant),
            values.total?.let { spoken(it, values.isTotalUnsure) } ?: resources.getString(R.string.value_no_total),
        )
    }
    val day = date?.let { spoken(it, values.isDateUnsure) } ?: resources.getString(R.string.value_no_date_description)
    return (shown + day + listOfNotNull(added)).joinToString(", ")
}
