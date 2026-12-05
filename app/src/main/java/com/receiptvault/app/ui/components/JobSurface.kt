package com.receiptvault.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import com.receiptvault.app.ui.theme.TABULAR_NUMBERS

/**
 * How a full-screen surface's title icon is tinted: accent for a job and a good result, faded ink for a cancelled job
 * (neither success nor failure), red for a failure.
 */
enum class JobTone { Normal, Neutral, Problem }

object JobSurfaceTestTags {
    const val SURFACE = "job_surface"
    const val TITLE = "job_surface_title"
    const val STAGES = "job_surface_stages"
    const val PROGRESS = "job_surface_progress"

    /** The current stage's row (its label and its amount, merged into one TalkBack item). */
    const val CURRENT_STAGE = "job_surface_current_stage"
}

/**
 * The full-screen surface of backup and restore (docs/plans/step-4b-ui-polish.md, section 2.5): the [title]
 * (24/30 700) with its [icon], then [content], then [footer] (for example "Keep the app open…"), pushed to the bottom
 * of the screen when there is room; content and footer scroll together when they are taller than the window (very
 * large font), with a fade at an edge that has more content beyond it. The [bottomBar]'s buttons stay fixed at the
 * bottom. It draws on the screen background and pads itself by the safe-drawing insets. The caller decides the states,
 * the cross-fade between them and keeping the screen on.
 */
@Composable
fun JobSurface(
    title: String,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    tone: JobTone = JobTone.Normal,
    footer: @Composable ColumnScope.() -> Unit = {},
    bottomBar: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = ReceiptVaultTheme.colors
    Column(
        modifier
            .fillMaxSize()
            .background(colors.bg)
            .safeDrawingPadding()
            .testTag(JobSurfaceTestTags.SURFACE),
    ) {
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            val viewport = maxHeight
            val scroll = rememberScrollState()
            Column(
                Modifier
                    .fillMaxWidth()
                    // Content cut by the bottom buttons (very large font) fades out, so it reads as "scroll for more".
                    .scrollEdgeFades(scroll, colors.bg)
                    .verticalScroll(scroll),
            ) {
                // At least the viewport's height, so the weighted spacer pushes the footer to the bottom.
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = viewport)
                        .padding(start = 20.dp, end = 20.dp, top = 28.dp),
                ) {
                    // The icon sits on the title's first line, also when a large font wraps the title.
                    val titleStyle = ReceiptVaultTheme.type.surfaceTitle
                    Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(bottom = 12.dp)) {
                        Icon(
                            painter = painterResource(icon),
                            contentDescription = null,
                            tint = when (tone) {
                                JobTone.Normal -> colors.accent
                                JobTone.Neutral -> colors.fadedInk
                                JobTone.Problem -> colors.red
                            },
                            modifier = Modifier
                                .padding(top = firstLineInset(titleStyle.lineHeight, 26.dp))
                                .size(26.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = title,
                            style = titleStyle,
                            color = colors.ink,
                            modifier = Modifier
                                .semantics { heading() }
                                .testTag(JobSurfaceTestTags.TITLE),
                        )
                    }
                    content()
                    Spacer(Modifier.height(12.dp))
                    Spacer(Modifier.weight(1f))
                    footer()
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = bottomBar,
        )
    }
}

/**
 * A surface's two bottom buttons: side by side with equal widths, [dismiss] on the left and [confirm] on the right,
 * when both labels fit in half the width; otherwise stacked full-width, confirm on top and dismiss at the bottom (the
 * button nearest the thumb is the harmless one).
 */
@Composable
fun SurfaceButtons(dismiss: @Composable () -> Unit, confirm: @Composable () -> Unit, modifier: Modifier = Modifier) {
    Layout(contents = listOf(dismiss, confirm), modifier = modifier.fillMaxWidth()) { (dismissList, confirmList), constraints ->
        val dismissMeasurable = dismissList.single()
        val confirmMeasurable = confirmList.single()
        val width = constraints.maxWidth
        val gap = 10.dp.roundToPx()
        val half = (width - gap) / 2
        val fits = dismissMeasurable.maxIntrinsicWidth(Constraints.Infinity) <= half &&
            confirmMeasurable.maxIntrinsicWidth(Constraints.Infinity) <= half
        if (fits) {
            val dismissPlaceable = dismissMeasurable.measure(Constraints.fixedWidth(half))
            val confirmPlaceable = confirmMeasurable.measure(Constraints.fixedWidth(half))
            val height = maxOf(dismissPlaceable.height, confirmPlaceable.height)
            layout(width, height) {
                dismissPlaceable.placeRelative(0, (height - dismissPlaceable.height) / 2)
                confirmPlaceable.placeRelative(width - half, (height - confirmPlaceable.height) / 2)
            }
        } else {
            val confirmPlaceable = confirmMeasurable.measure(Constraints.fixedWidth(width))
            val dismissPlaceable = dismissMeasurable.measure(Constraints.fixedWidth(width))
            layout(width, confirmPlaceable.height + gap + dismissPlaceable.height) {
                confirmPlaceable.placeRelative(0, 0)
                dismissPlaceable.placeRelative(0, confirmPlaceable.height + gap)
            }
        }
    }
}

/** Where a job stage stands. */
enum class StageState { Done, Current, Upcoming }

/**
 * One numbered stage of a job ("Reading receipts"), with the current amount under the current stage
 * ([detail], for example "165 MB of 412 MB"), and its part of the segmented bar: [progress] from 0 to 1, or null when
 * the amount is not known yet (the segment then runs as an indeterminate line).
 */
@Immutable
data class JobStage(
    val label: String,
    val state: StageState,
    val detail: String? = null,
    val progress: Float? = null,
)

/**
 * The segmented progress bar: one 6 dp segment per stage, 4 dp apart; done stages full, the current one filled to its
 * progress (or indeterminate), upcoming ones empty. The stage list carries the text TalkBack reads; the bar reports the
 * job's progress as a whole ([jobProgress]): determinate while the current stage's amount is known, indeterminate
 * while it is not.
 */
@Composable
fun SegmentedProgressBar(stages: List<JobStage>, modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    val rangeInfo = jobProgress(stages)?.let { ProgressBarRangeInfo(it, 0f..1f) } ?: ProgressBarRangeInfo.Indeterminate
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 20.dp)
            .semantics { progressBarRangeInfo = rangeInfo }
            .testTag(JobSurfaceTestTags.PROGRESS),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val segment = Modifier
            .weight(1f)
            .height(6.dp)
            .clip(RoundedCornerShape(3.dp))
        stages.forEach { stage ->
            when {
                stage.state == StageState.Done -> Box(segment.background(colors.accent))
                stage.state == StageState.Upcoming -> Box(segment.background(colors.tray))
                stage.progress == null -> IndeterminateLine(colors.accent, colors.tray, segment)
                else -> {
                    val fraction = stage.progress.coerceIn(0f, 1f)
                    Canvas(segment) {
                        drawSegment(colors.tray, colors.accent, start = 0f, end = fraction)
                    }
                }
            }
        }
    }
}

/**
 * The job's progress from 0 to 1, with each stage an equal share: the done stages plus the current stage's
 * [JobStage.progress]; null (indeterminate) while a current stage's amount is not known yet.
 */
internal fun jobProgress(stages: List<JobStage>): Float? {
    if (stages.isEmpty()) return null
    val current = stages.firstOrNull { it.state == StageState.Current }
    val currentShare = when {
        current == null -> 0f
        current.progress == null -> return null
        else -> current.progress.coerceIn(0f, 1f)
    }
    val done = stages.count { it.state == StageState.Done }
    return ((done + currentShare) / stages.size).coerceIn(0f, 1f)
}

/**
 * The numbered stage list: a 24 dp circle per stage (larger at large font sizes) (done: ✓ on the tray; current: its number on the accent;
 * upcoming: its number in a hairline ring), the label (current in ink 500, others in faded ink) and, under the current
 * stage, its [JobStage.detail] in tabular figures.
 */
@Composable
fun StageList(stages: List<JobStage>, modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    val type = ReceiptVaultTheme.type
    val circleSize = with(LocalDensity.current) { maxOf(24.dp, type.smallLabel.lineHeight.toDp() + 8.dp) }
    Column(modifier.testTag(JobSurfaceTestTags.STAGES)) {
        stages.forEachIndexed { index, stage ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {}
                    .let { if (stage.state == StageState.Current) it.testTag(JobSurfaceTestTags.CURRENT_STAGE) else it }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                // 24 dp, growing with the number's line height at large font sizes.
                val circle = Modifier
                    .size(circleSize)
                    .clip(CircleShape)
                Box(
                    when (stage.state) {
                        StageState.Done -> circle.background(colors.tray)
                        StageState.Current -> circle.background(colors.accent)
                        StageState.Upcoming -> circle.border(1.5.dp, colors.hairline, CircleShape)
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    if (stage.state == StageState.Done) {
                        Icon(
                            painter = painterResource(R.drawable.ic_check),
                            contentDescription = null,
                            tint = colors.ink,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Text(
                            text = (index + 1).toString(),
                            style = type.smallLabel.copy(fontFeatureSettings = TABULAR_NUMBERS),
                            color = if (stage.state == StageState.Current) colors.onAccent else colors.fadedInk,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).padding(top = 2.dp)) {
                    Text(
                        text = stage.label,
                        style = if (stage.state == StageState.Current) {
                            type.body.copy(fontWeight = FontWeight.Medium)
                        } else {
                            type.body
                        },
                        color = if (stage.state == StageState.Current) colors.ink else colors.fadedInk,
                    )
                    if (stage.detail != null) {
                        Text(
                            text = stage.detail,
                            style = type.meta.copy(fontFeatureSettings = TABULAR_NUMBERS),
                            color = colors.fadedInk,
                        )
                    }
                }
            }
        }
    }
}

/**
 * How far down an icon of [iconSize] goes so it is centred on the first line of text with [lineHeight] beside it
 * (which grows with the font size, while the icon keeps its size).
 */
@Composable
private fun firstLineInset(lineHeight: TextUnit, iconSize: Dp): Dp {
    val line = with(LocalDensity.current) { lineHeight.toDp() }
    return ((line - iconSize) / 2).coerceAtLeast(0.dp)
}

/** A card on the surface colour with a faded [icon] and [text] in ink ("Keep the app open. Leaving may stop it."). */
@Composable
fun NoticeCard(@DrawableRes icon: Int, text: String, modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
            .clip(ReceiptVaultShapes.card)
            .background(colors.surface)
            .padding(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = colors.fadedInk,
            modifier = Modifier
                .padding(top = firstLineInset(ReceiptVaultTheme.type.body.lineHeight, 20.dp))
                .size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(text = text, style = ReceiptVaultTheme.type.body, color = colors.ink, modifier = Modifier.weight(1f))
    }
}

/** One short explanation line of a result, with a small faded [icon] ("Export again."). */
@Composable
fun JobLine(@DrawableRes icon: Int, text: String, modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = colors.fadedInk,
            modifier = Modifier
                .padding(top = firstLineInset(ReceiptVaultTheme.type.body.lineHeight, 18.dp))
                .size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(text = text, style = ReceiptVaultTheme.type.body, color = colors.ink, modifier = Modifier.weight(1f))
    }
}

/**
 * The problem-code chip: [text] (for example "Problem code export-write") in faded ink on the tray, with the [code]
 * inside it in ink 500, so it can be read out in a problem report.
 */
@Composable
fun ProblemCodeChip(text: String, code: String, modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    val start = text.indexOf(code)
    val annotated = buildAnnotatedString {
        append(text)
        if (start >= 0) addStyle(SpanStyle(color = colors.ink, fontWeight = FontWeight.Medium), start, start + code.length)
    }
    Text(
        text = annotated,
        style = ReceiptVaultTheme.type.meta,
        color = colors.fadedInk,
        modifier = modifier
            .padding(top = 4.dp)
            .clip(ReceiptVaultShapes.tag)
            .background(colors.tray)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}
