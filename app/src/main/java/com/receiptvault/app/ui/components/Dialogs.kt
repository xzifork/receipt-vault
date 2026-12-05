package com.receiptvault.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

/** How a confirmation's confirm button looks: ink for a reversible action, red for one that cannot be undone. */
enum class ConfirmStyle { Ink, Red }

/**
 * A centred confirmation (docs/plans/step-4b-ui-polish.md, section 2.5): an optional 48 × 64 dp receipt [thumbnail]
 * beside the [title] (Move to trash, Delete permanently), one [message] line (none when null: the title is the whole
 * question), then the buttons side by side with
 * [dismissLabel] on the left and [confirmLabel] on the right. When they do not fit side by side they stack, confirm
 * on top and dismiss at the bottom, so the button nearest the thumb is always the harmless one. A tap outside or Back
 * dismisses, as [onDismiss]. [enabled] false disables both buttons (while the action runs).
 *
 * Built on a Compose `Dialog`, not Material's `AlertDialog`, whose stacked buttons put confirm below Cancel (plan,
 * risk R2).
 */
@Composable
fun ConfirmDialog(
    title: String,
    message: String?,
    confirmLabel: String,
    dismissLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    confirmStyle: ConfirmStyle = ConfirmStyle.Red,
    thumbnail: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    confirmTag: String = DialogTestTags.CONFIRM,
    dismissTag: String = DialogTestTags.DISMISS,
) {
    AppDialog(onDismissRequest = onDismiss, title = title, modifier = modifier) {
        if (thumbnail != null) {
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    Modifier
                        .size(width = 48.dp, height = 64.dp)
                        .testTag(DialogTestTags.THUMBNAIL),
                ) { thumbnail() }
                Spacer(Modifier.width(16.dp))
                DialogTitle(title, Modifier.padding(top = 4.dp))
            }
            if (message != null) Spacer(Modifier.height(12.dp))
        } else {
            DialogTitle(title)
            if (message != null) Spacer(Modifier.height(8.dp))
        }
        if (message != null) DialogMessage(message)
        Spacer(Modifier.height(16.dp))
        DialogButtons(
            dismiss = {
                AppButton(
                    text = dismissLabel,
                    onClick = onDismiss,
                    style = AppButtonStyle.AccentText,
                    enabled = enabled,
                    modifier = Modifier.testTag(dismissTag),
                )
            },
            confirm = {
                AppButton(
                    text = confirmLabel,
                    onClick = onConfirm,
                    style = if (confirmStyle == ConfirmStyle.Red) AppButtonStyle.Red else AppButtonStyle.Ink,
                    enabled = enabled,
                    modifier = Modifier.testTag(confirmTag),
                )
            },
        )
    }
}

/**
 * A failure whose fix lies outside the app (F3: scanner not available, no photo picker, no app to save or open
 * files): [title], one [message] line (none when null) and one "OK". OK, Back and a tap outside all call [onOk].
 */
@Composable
fun BlockingDialog(
    title: String,
    message: String?,
    onOk: () -> Unit,
    modifier: Modifier = Modifier,
    okTag: String = DialogTestTags.OK,
) {
    AppDialog(onDismissRequest = onOk, title = title, modifier = modifier) {
        DialogTitle(title)
        if (message != null) {
            Spacer(Modifier.height(8.dp))
            DialogMessage(message)
        }
        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            AppButton(
                text = stringResource(R.string.ok),
                onClick = onOk,
                style = AppButtonStyle.AccentText,
                modifier = Modifier.testTag(okTag),
            )
        }
    }
}

/**
 * A short wait (Save to gallery, docs/plans/step-4f-simplify.md, B6; reading a file for the import's preview, B1): a
 * spinner beside [title]. Without [cancelLabel] it has no buttons and Back and a tap outside do nothing; with it, a
 * [cancelLabel] button (placed like a dialog's single button) and Back call [onCancel]. A tap outside does nothing.
 * The caller removes it when the wait is over.
 */
@Composable
fun ProgressDialog(
    title: String,
    modifier: Modifier = Modifier,
    cancelLabel: String? = null,
    onCancel: () -> Unit = {},
    cancelTag: String = DialogTestTags.DISMISS,
) {
    AppDialog(
        onDismissRequest = onCancel,
        title = title,
        modifier = modifier,
        dismissOnClickOutside = false,
        dismissOnBackPress = cancelLabel != null,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        ) {
            CircularProgressIndicator(
                color = ReceiptVaultTheme.colors.accent,
                strokeWidth = 3.dp,
                trackColor = Color.Transparent,
                // TalkBack reads the dialog's title instead of a separate progress item.
                modifier = Modifier
                    .clearAndSetSemantics {}
                    .size(28.dp),
            )
            Spacer(Modifier.width(16.dp))
            DialogTitle(title)
        }
        if (cancelLabel != null) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                AppButton(
                    text = cancelLabel,
                    onClick = onCancel,
                    style = AppButtonStyle.AccentText,
                    modifier = Modifier.testTag(cancelTag),
                )
            }
        }
    }
}

object DialogTestTags {
    const val CONFIRM = "dialog_confirm"
    const val DISMISS = "dialog_dismiss"
    const val OK = "dialog_ok"

    /** The box holding a confirmation's receipt thumbnail. */
    const val THUMBNAIL = "dialog_thumbnail"
}

/**
 * The shared dialog frame: centred, 24 dp from the screen's sides (at most 560 dp wide), the surface colour with 16 dp
 * corners, the theme's scrim behind it. Its content scrolls when it is taller than the window (very large font).
 *
 * What you see is what you tap: for a moment after the dialog appears its buttons ignore taps and a tap outside it
 * does not close it (the second tap of the double tap that opened it; Back closes it at once). The screen beneath takes
 * taps again as soon as the dialog closes (docs/plans/step-4f-simplify.md, B17).
 */
@Composable
fun AppDialog(
    onDismissRequest: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    dismissOnClickOutside: Boolean = true,
    dismissOnBackPress: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    // A screen sliding away after Back (or being covered) takes no input; its dialog would stay on top and tappable.
    if (LocalScreenInert.current) return
    val colors = ReceiptVaultTheme.colors
    val appearGuardPassed = rememberAppearGuardPassed()
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = dismissOnBackPress,
            dismissOnClickOutside = dismissOnClickOutside && appearGuardPassed,
            usePlatformDefaultWidth = false,
        ),
    ) {
        // The window's dim is the scrim: black at the scrim's opacity (the light scrim's near-black reads the same).
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val dim = colors.scrim.alpha
        SideEffect { window?.setDimAmount(dim) }
        Column(
            modifier
                .padding(horizontal = 24.dp, vertical = 24.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clip(ReceiptVaultShapes.dialog)
                .background(colors.surface)
                .tapGuard()
                .semantics { paneTitle = title }
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 12.dp),
            content = content,
        )
    }
}

/** A dialog's or sheet's title, 19/25 700 in ink. */
@Composable
fun DialogTitle(text: String, modifier: Modifier = Modifier) {
    Text(text = text, style = ReceiptVaultTheme.type.dialogTitle, color = ReceiptVaultTheme.colors.ink, modifier = modifier)
}

/** A dialog's or sheet's line of text, body in faded ink. */
@Composable
fun DialogMessage(text: String, modifier: Modifier = Modifier) {
    Text(text = text, style = ReceiptVaultTheme.type.body, color = ReceiptVaultTheme.colors.fadedInk, modifier = modifier)
}

/**
 * Two dialog buttons: side by side at the end (dismiss left, confirm right) when both labels fit on one line, else
 * stacked full-width with confirm on top and dismiss at the bottom.
 */
@Composable
fun DialogButtons(dismiss: @Composable () -> Unit, confirm: @Composable () -> Unit, modifier: Modifier = Modifier) {
    Layout(contents = listOf(dismiss, confirm), modifier = modifier.fillMaxWidth()) { (dismissList, confirmList), constraints ->
        val dismissMeasurable = dismissList.single()
        val confirmMeasurable = confirmList.single()
        val width = constraints.maxWidth
        val gap = 8.dp.roundToPx()
        val dismissWidth = dismissMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        val confirmWidth = confirmMeasurable.maxIntrinsicWidth(Constraints.Infinity)
        if (dismissWidth + gap + confirmWidth <= width) {
            val dismissPlaceable = dismissMeasurable.measure(Constraints.fixedWidth(dismissWidth))
            val confirmPlaceable = confirmMeasurable.measure(Constraints.fixedWidth(confirmWidth))
            val height = maxOf(dismissPlaceable.height, confirmPlaceable.height)
            layout(width, height) {
                confirmPlaceable.placeRelative(width - confirmWidth, (height - confirmPlaceable.height) / 2)
                dismissPlaceable.placeRelative(
                    width - confirmWidth - gap - dismissWidth,
                    (height - dismissPlaceable.height) / 2,
                )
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
