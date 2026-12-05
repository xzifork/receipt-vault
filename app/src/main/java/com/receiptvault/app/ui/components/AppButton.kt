package com.receiptvault.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.receiptvault.app.ui.theme.ReceiptVaultColors
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultSpacing
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

/**
 * The design's button styles (docs/plans/step-4b-ui-polish.md, section 2.5; the mockup's `.btn` classes). The accent
 * means "act here"; ink is for reversible actions; red only for what cannot be undone.
 */
enum class AppButtonStyle {
    /** Accent-filled: Scan, Restore, Save, Done. */
    Accent,

    /** Tray-filled with ink text: Import, Cancel on a full-screen surface, Restore in a trash row. */
    Tonal,

    /** Ink-filled: a reversible confirmation (Move to trash). */
    Ink,

    /** Red-filled: an irreversible confirmation (Delete, Empty trash, Discard). */
    Red,

    /** Accent text without a container: Cancel and OK in dialogs, Edit note, Not now. */
    AccentText,

    /** Ink text without a container: the receipt screen's small actions. */
    InkText,

    /** Ink text with a hairline outline: the receipt screen's "Move to trash". */
    InkOutlined,

    /** Red text without a container: "Delete permanently", "Empty trash" in an app bar. */
    RedText,
}

object AppButtonTestTags {
    /** The spinner of a [AppButton] whose action is running (in the unmerged tree). */
    const val BUSY = "app_button_busy"
}

/** Button heights: regular 48 dp, small 40 dp (still a 48 dp touch target), the capture bar's 56 dp. */
enum class AppButtonSize(internal val height: Dp) {
    Regular(48.dp),
    Small(40.dp),
    Capture(ReceiptVaultSpacing.captureButtonHeight),
}

/**
 * One button in the design's style: [text] with an optional leading [icon]. The label is never truncated: it wraps
 * when there is no room (at very large font sizes the button grows instead). TalkBack reads [text].
 *
 * [busy]: the action is running; a small accent spinner takes the icon's place (the caller usually also disables the
 * button and tells TalkBack, for example with [stateDescription]).
 *
 * [contentDescription]: what TalkBack reads instead of [text] (for a short label such as "To gallery" that TalkBack
 * reads as "Save to gallery"). [stateDescription]: TalkBack's state of the button, for example "Saving…".
 */
@Composable
fun AppButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: AppButtonStyle = AppButtonStyle.Accent,
    size: AppButtonSize = AppButtonSize.Regular,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    contentDescription: String? = null,
    stateDescription: String? = null,
) {
    val colors = ReceiptVaultTheme.colors
    val (container, content) = style.colors(colors)
    val filled = container != Color.Transparent
    val textStyle: TextStyle = if (size == AppButtonSize.Capture) {
        ReceiptVaultTheme.type.captureButton
    } else {
        ReceiptVaultTheme.type.button
    }
    val shape: Shape = when (size) {
        AppButtonSize.Regular -> ReceiptVaultShapes.button
        AppButtonSize.Small -> ReceiptVaultShapes.buttonSmall
        AppButtonSize.Capture -> ReceiptVaultShapes.captureButton
    }
    val horizontalPadding = when {
        !filled && style != AppButtonStyle.InkOutlined -> 12.dp
        size == AppButtonSize.Small -> 12.dp
        else -> 20.dp
    }
    val label = contentDescription
    val state = stateDescription
    val described = if (label != null || state != null) {
        Modifier.semantics {
            if (label != null) this.contentDescription = label
            if (state != null) this.stateDescription = state
        }
    } else {
        Modifier
    }
    Button(
        onClick = onClick,
        modifier = modifier
            .then(described)
            .defaultMinSize(minHeight = size.height),
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = container,
            contentColor = content,
            // A disabled filled button keeps a quiet tray container, so it still reads as a button.
            disabledContainerColor = if (filled) colors.tray else Color.Transparent,
            disabledContentColor = colors.disabled,
        ),
        elevation = null,
        border = if (style == AppButtonStyle.InkOutlined) BorderStroke(1.5.dp, colors.hairline) else null,
        contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 6.dp),
    ) {
        val iconSize = if (size == AppButtonSize.Small) 18.dp else 20.dp
        if (busy) {
            CircularProgressIndicator(
                color = colors.accent,
                strokeWidth = 2.dp,
                trackColor = Color.Transparent,
                // TalkBack hears the caller's state description instead of a separate progress item.
                modifier = Modifier
                    .testTag(AppButtonTestTags.BUSY)
                    .clearAndSetSemantics {}
                    .size(iconSize)
                    .padding(1.dp),
            )
            Spacer(Modifier.width(8.dp))
        } else if (icon != null) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(iconSize),
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = textStyle,
            textAlign = TextAlign.Center,
            // With a description, TalkBack reads only that.
            modifier = if (label != null) Modifier.clearAndSetSemantics {} else Modifier,
        )
    }
}

private fun AppButtonStyle.colors(c: ReceiptVaultColors): Pair<Color, Color> = when (this) {
    AppButtonStyle.Accent -> c.accent to c.onAccent
    AppButtonStyle.Tonal -> c.tray to c.ink
    AppButtonStyle.Ink -> c.ink to c.bg
    AppButtonStyle.Red -> c.red to c.onRed
    AppButtonStyle.AccentText -> Color.Transparent to c.accent
    AppButtonStyle.InkText -> Color.Transparent to c.ink
    AppButtonStyle.InkOutlined -> Color.Transparent to c.ink
    AppButtonStyle.RedText -> Color.Transparent to c.red
}

/** A 48 dp icon-only button in ink, labelled for TalkBack by [contentDescription] (Back, ✕, the list's trash). */
@Composable
fun AppIconButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.size(ReceiptVaultSpacing.touchTarget),
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(
            contentColor = ReceiptVaultTheme.colors.ink,
            disabledContentColor = ReceiptVaultTheme.colors.disabled,
        ),
    ) {
        Icon(painter = painterResource(icon), contentDescription = contentDescription)
    }
}
