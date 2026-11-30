package com.receiptvault.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

object AppBarTestTags {
    const val TITLE = "app_bar_title"
}

private enum class AppBarSlot { Navigation, Actions, Title }

/** The bar's minimum height ("54 dp class" in the design; 56 dp so its 48 dp buttons have room). */
private val AppBarMinHeight = 56.dp

/**
 * The app bar (docs/plans/step-4b-ui-polish.md, sections 2.5 and 2.8): an optional [navigationIcon] (Back or ✕), the
 * [title] in 19/24 700, and the [actions] at the end. It draws on the screen background and pads itself by the
 * status bar and the horizontal safe-drawing insets.
 *
 * Actions are labelled where the design labels them and are never dropped. When the whole title does not fit
 * between the navigation icon and the actions (at about font scale 1.5 and above), the title is left out instead of
 * being cut to a few letters; the bar then shows only its buttons. A null [title] shows none.
 */
@Composable
fun AppBar(
    title: String?,
    modifier: Modifier = Modifier,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = ReceiptVaultTheme.colors
    val titleStyle = ReceiptVaultTheme.type.appBar
    val textMeasurer = rememberTextMeasurer()
    SubcomposeLayout(
        modifier
            .fillMaxWidth()
            .background(colors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(start = 4.dp, end = 8.dp),
    ) { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val navigation = navigationIcon?.let { icon -> subcompose(AppBarSlot.Navigation, icon).map { it.measure(loose) } }
            .orEmpty()
        val navigationWidth = navigation.maxOfOrNull { it.width } ?: 0
        val actionPlaceables = subcompose(AppBarSlot.Actions) {
            Row(verticalAlignment = Alignment.CenterVertically, content = actions)
        }.map { it.measure(loose.copy(maxWidth = (constraints.maxWidth - navigationWidth).coerceAtLeast(0))) }
        val actionsWidth = actionPlaceables.maxOfOrNull { it.width } ?: 0

        val titleStart = (if (navigation.isEmpty()) 12.dp else 4.dp).roundToPx()
        val titleEndGap = 8.dp.roundToPx()
        val titleRoom = constraints.maxWidth - navigationWidth - actionsWidth - titleStart - titleEndGap
        // The whole title on one line, measured at the current font scale; it is composed only when it fits, so a
        // left-out title is neither drawn nor read by TalkBack.
        val titleFits = title != null && titleRoom > 0 &&
            textMeasurer.measure(text = title, style = titleStyle, maxLines = 1, softWrap = false).size.width <= titleRoom
        val titlePlaceables = if (titleFits) {
            subcompose(AppBarSlot.Title) {
                Text(
                    text = title.orEmpty(),
                    style = titleStyle,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier
                        .semantics { heading() }
                        .testTag(AppBarTestTags.TITLE),
                )
            }.map { it.measure(loose.copy(maxWidth = titleRoom)) }
        } else {
            emptyList()
        }

        val height = maxOf(
            AppBarMinHeight.roundToPx(),
            navigation.maxOfOrNull { it.height } ?: 0,
            actionPlaceables.maxOfOrNull { it.height } ?: 0,
            titlePlaceables.maxOfOrNull { it.height } ?: 0,
        ).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(constraints.maxWidth, height) {
            navigation.forEach { it.placeRelative(0, (height - it.height) / 2) }
            titlePlaceables.forEach { it.placeRelative(navigationWidth + titleStart, (height - it.height) / 2) }
            actionPlaceables.forEach { it.placeRelative(constraints.maxWidth - it.width, (height - it.height) / 2) }
        }
    }
}
