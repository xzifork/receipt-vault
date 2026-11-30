package com.receiptvault.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

/** The safety screen's icon tile: red for "something is wrong", accent for "your receipts are protected". */
enum class SafetyTone { Problem, Protected }

/** One line of a safety screen: an [icon], the [text]; [warning] tints the icon red. [tag] marks it for tests. */
@Immutable
data class SafetyLine(
    @DrawableRes val icon: Int,
    val text: AnnotatedString,
    val warning: Boolean = false,
    val tag: String? = null,
)

/**
 * The shared layout of the two safety screens (docs/plans/step-4b-ui-polish.md, sections 2.5 and 4.5): a 56 dp icon
 * tile, the [title], then [lines] each with an icon and a hairline above. The first line is always
 * [doNotUninstallLine]. The content scrolls when it is taller than the window; the optional bottom button
 * ([buttonLabel], [onButtonClick]) stays fixed at the bottom, full width. Showing it never touches any file.
 */
@Composable
fun SafetyScreen(
    @DrawableRes icon: Int,
    tone: SafetyTone,
    title: String,
    lines: List<SafetyLine>,
    modifier: Modifier = Modifier,
    buttonLabel: String? = null,
    onButtonClick: () -> Unit = {},
    buttonTag: String? = null,
) {
    val colors = ReceiptVaultTheme.colors
    Column(
        modifier
            .fillMaxSize()
            .background(colors.bg)
            .safeDrawingPadding(),
    ) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 48.dp, bottom = 16.dp),
        ) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(ReceiptVaultShapes.iconTile)
                    .background(if (tone == SafetyTone.Problem) colors.redWash else colors.accentWash),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    tint = if (tone == SafetyTone.Problem) colors.red else colors.accent,
                    modifier = Modifier.size(32.dp),
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = title,
                style = ReceiptVaultTheme.type.surfaceTitle,
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(16.dp))
            lines.forEach { line -> SafetyLineRow(line) }
        }
        if (buttonLabel != null) {
            AppButton(
                text = buttonLabel,
                onClick = onButtonClick,
                style = AppButtonStyle.Accent,
                modifier = Modifier
                    .padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 16.dp)
                    .fillMaxWidth()
                    .let { if (buttonTag != null) it.testTag(buttonTag) else it },
            )
        }
    }
}

@Composable
private fun SafetyLineRow(line: SafetyLine) {
    val colors = ReceiptVaultTheme.colors
    Column(Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.hairline),
        )
        Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.Top) {
            Icon(
                painter = painterResource(line.icon),
                contentDescription = null,
                tint = if (line.warning) colors.red else colors.fadedInk,
                modifier = Modifier
                    .padding(top = 1.dp)
                    .size(22.dp),
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = line.text,
                style = ReceiptVaultTheme.type.body,
                color = colors.ink,
                modifier = Modifier
                    .weight(1f)
                    .let { if (line.tag != null) it.testTag(line.tag) else it },
            )
        }
    }
}

/**
 * "Don't uninstall the app. That deletes all receipts." with the first sentence in bold (700): the first line of
 * every safety screen, with the stop icon in red.
 */
@Composable
fun doNotUninstallLine(): SafetyLine {
    val warning = stringResource(R.string.do_not_uninstall)
    val reason = stringResource(R.string.do_not_uninstall_reason)
    return SafetyLine(
        icon = R.drawable.ic_stop,
        text = buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(warning) }
            append(' ')
            append(reason)
        },
        warning = true,
    )
}
