package com.receiptvault.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import com.receiptvault.app.ui.theme.TABULAR_NUMBERS

/**
 * One row of a [StatRows] card: "label … value". [indent] makes it a sub-row of the row above it (indented 16 dp, in
 * faded ink); [warning] draws it in red (for example "Couldn't be restored").
 */
@Immutable
data class StatRow(
    val label: String,
    val value: String,
    val indent: Boolean = false,
    val warning: Boolean = false,
)

/**
 * A row before filtering: shown when [show] is true; its [subRows] are shown, indented, right after it, and only when
 * it is shown.
 */
@Immutable
data class StatLine(
    val label: String,
    val value: String,
    val show: Boolean,
    val warning: Boolean = false,
    val subRows: List<StatLine> = emptyList(),
)

/**
 * A count: shown when it is not zero, or [always] (for example "Added" or "In the backup"). Its value is the plain
 * number, as the plurals elsewhere show it.
 */
fun countLine(
    label: String,
    count: Long,
    always: Boolean = false,
    warning: Boolean = false,
    subRows: List<StatLine> = emptyList(),
): StatLine = StatLine(label, count.toString(), show = always || count != 0L, warning = warning, subRows = subRows)

/** A value that is always shown (a size, a date, "40 of 120"). */
fun valueLine(label: String, value: String, warning: Boolean = false, subRows: List<StatLine> = emptyList()): StatLine =
    StatLine(label, value, show = true, warning = warning, subRows = subRows)

/**
 * The rows to draw for [lines], in order: each shown line, then its shown sub-rows indented. A hidden line hides its
 * sub-rows too, so a sub-row never appears under the wrong parent. Pure, for plain JUnit tests (StatRowsTest).
 */
fun statRows(lines: List<StatLine>): List<StatRow> = buildList {
    for (line in lines) {
        if (!line.show) continue
        add(StatRow(line.label, line.value, indent = false, warning = line.warning))
        for (sub in line.subRows) {
            if (sub.show) add(StatRow(sub.label, sub.value, indent = true, warning = sub.warning))
        }
    }
}

object StatRowsTestTags {
    const val CARD = "stat_rows"
    const val ROW = "stat_row"
}

/**
 * The results card of the full-screen surfaces (section 2.5): labels on the left, numbers on the right (700, tabular
 * figures), a hairline between top-level rows, sub-rows indented 16 dp in faded ink, warning rows in red. When a
 * label and its value do not fit on one line, the value moves below the label (right-aligned); a value is never
 * truncated. Each row is one TalkBack item ("label, value").
 */
@Composable
fun StatRows(rows: List<StatRow>, modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .clip(ReceiptVaultShapes.card)
            .background(colors.surface)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag(StatRowsTestTags.CARD),
    ) {
        rows.forEachIndexed { index, row ->
            if (index > 0 && !row.indent) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(colors.hairline),
                )
            }
            StatRowLine(row)
        }
    }
}

@Composable
private fun StatRowLine(row: StatRow) {
    val colors = ReceiptVaultTheme.colors
    val body = ReceiptVaultTheme.type.body
    val labelColor = when {
        row.warning -> colors.red
        row.indent -> colors.fadedInk
        else -> colors.ink
    }
    val valueColor = if (row.warning) colors.red else labelColor
    val valueStyle = body.copy(
        fontWeight = if (row.indent && !row.warning) FontWeight.Medium else FontWeight.Bold,
        fontFeatureSettings = TABULAR_NUMBERS,
    )
    Layout(
        contents = listOf(
            {
                Text(
                    text = row.label,
                    style = body.copy(fontFeatureSettings = TABULAR_NUMBERS),
                    color = labelColor,
                    modifier = Modifier.padding(start = if (row.indent) 16.dp else 0.dp),
                )
            },
            { Text(text = row.value, style = valueStyle, color = valueColor, textAlign = TextAlign.End) },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .testTag(StatRowsTestTags.ROW)
            .padding(top = if (row.indent) 0.dp else 6.dp, bottom = 6.dp),
    ) { (labelList, valueList), constraints ->
        val label = labelList.single()
        val value = valueList.single()
        val width = constraints.maxWidth
        val gap = 12.dp.roundToPx()
        val valueWidth = value.maxIntrinsicWidth(Constraints.Infinity)
        val labelWidth = label.maxIntrinsicWidth(Constraints.Infinity)
        if (labelWidth + gap + valueWidth <= width) {
            val labelPlaceable = label.measure(Constraints(maxWidth = width - gap - valueWidth))
            val valuePlaceable = value.measure(Constraints(maxWidth = valueWidth))
            val height = maxOf(labelPlaceable.height, valuePlaceable.height)
            layout(width, height) {
                labelPlaceable.placeRelative(0, 0)
                valuePlaceable.placeRelative(width - valuePlaceable.width, 0)
            }
        } else {
            // The value on its own line under the label; it wraps rather than being cut if even that is too narrow.
            val labelPlaceable = label.measure(Constraints(maxWidth = width))
            val valuePlaceable = value.measure(Constraints(maxWidth = width))
            layout(width, labelPlaceable.height + valuePlaceable.height) {
                labelPlaceable.placeRelative(0, 0)
                valuePlaceable.placeRelative(width - valuePlaceable.width, labelPlaceable.height)
            }
        }
    }
}
