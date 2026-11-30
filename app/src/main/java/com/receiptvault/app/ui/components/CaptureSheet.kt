package com.receiptvault.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import kotlinx.coroutines.launch

/**
 * A bottom sheet in the design's style (docs/plans/step-4b-ui-polish.md, sections 2.1 and 2.5): the surface colour,
 * 22 dp top corners, a grab handle (only when it can be swiped away), the theme's scrim, and its content padded
 * above the navigation bar; the content scrolls when it is taller than the window. Used for the questions while
 * capturing and for the Backup panel; the caller lays out the title, at most two lines and the buttons in thumb reach
 * ([SheetTitle], [SheetText], [SheetButtons], [ChoiceTile], [SheetItem]).
 *
 * [dismissible] true: a swipe down, a tap on the scrim and Back (also the back gesture) all call [onDismissRequest].
 * [dismissible] false (the photo question): the sheet refuses to hide, ignores the scrim and swipes, and only Back
 * calls [onDismissRequest] (through a handler inside the sheet, which is its own window); the caller closes it by
 * removing it from the composition.
 *
 * What you see is what you tap: for a moment after the sheet appears its content and its scrim ignore taps (the second
 * tap of the double tap that opened it neither presses an item nor closes it again), while Back closes it at once;
 * once it starts to slide away its items no longer react and a touch no longer catches it; and when it is gone the
 * screen beneath ignores taps for a moment ([GuardTheScreenBeneathOnClose]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    dismissible: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    // A screen sliding away after Back (or being covered) takes no input; its sheet would stay on top and tappable.
    if (LocalScreenInert.current) return
    val colors = ReceiptVaultTheme.colors
    // Whether the sheet has been open for longer than the tap guard; until then a tap on the scrim does not close it.
    // Only a tap on the scrim waits (Back closes the sheet at once).
    val settled = rememberAppearGuardPassed()
    // Whether the sheet has accepted to hide (a tap on the scrim, Back, a swipe down): it is sliding away.
    var closing by remember { mutableStateOf(false) }
    // Fully expanded or hidden, never half open.
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        confirmValueChange = { target ->
            val accepted = target != SheetValue.Hidden || dismissible
            if (accepted) closing = target == SheetValue.Hidden
            accepted
        },
    )
    val scope = rememberCoroutineScope()
    GuardTheScreenBeneathOnClose()
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        // Once it is sliding away, a touch no longer catches it (and brings it back) on its way out.
        sheetGesturesEnabled = dismissible && !closing,
        shape = ReceiptVaultShapes.sheet,
        containerColor = colors.surface,
        contentColor = colors.ink,
        tonalElevation = 0.dp,
        scrimColor = colors.scrim,
        // The handle promises a swipe; a sheet that cannot be swiped away has none, and its content keeps the space.
        dragHandle = if (dismissible) {
            { GrabHandle() }
        } else {
            null
        },
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = dismissible,
            shouldDismissOnClickOutside = dismissible && settled,
        ),
    ) {
        if (!dismissible) {
            BackHandler(onBack = onDismissRequest)
        } else {
            // Material's own Back (and back gesture) handling starts only once the sheet counts as visible, when it has
            // slid in, and ignores Back until then; meanwhile this handler takes it, so Back closes the sheet at once.
            BackHandler(enabled = !sheetState.isVisible && !closing) {
                closing = true
                scope.launch { sheetState.hide() }.invokeOnCompletion { if (!sheetState.isVisible) onDismissRequest() }
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                // Its items ignore taps for a moment after it appears, and for good once it is sliding away.
                .tapGuard(blocked = closing || sheetState.targetValue == SheetValue.Hidden)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                // 16 dp: the last row or button brings its own inner space (the design's ~25 dp in all).
                .padding(start = 20.dp, end = 20.dp, top = if (dismissible) 0.dp else 24.dp, bottom = 16.dp),
            content = content,
        )
    }
}

@Composable
private fun GrabHandle() {
    Box(
        Modifier
            .padding(top = 12.dp, bottom = 16.dp)
            .size(width = 36.dp, height = 4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(ReceiptVaultTheme.colors.hairline),
    )
}

/** A sheet's title (19/25 700). */
@Composable
fun SheetTitle(text: String, modifier: Modifier = Modifier) {
    DialogTitle(text, modifier.padding(bottom = 8.dp))
}

/** One of a sheet's at most two short lines. */
@Composable
fun SheetText(text: String, modifier: Modifier = Modifier) {
    DialogMessage(text, modifier.padding(bottom = 8.dp))
}

/** A sheet's buttons, at the end of the sheet (the thumb's side), 8 dp apart. */
@Composable
fun SheetButtons(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/**
 * A large choice on the tray colour (the photo question's "1 receipt, 5 pages" / "5 receipts"): an accent [icon], the
 * [title] and a [detail] line. One click target; TalkBack reads title and detail.
 */
@Composable
fun ChoiceTile(
    @DrawableRes icon: Int,
    title: String,
    detail: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = ReceiptVaultTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(ReceiptVaultShapes.card)
            .background(colors.tray)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = colors.accent, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(text = title, style = ReceiptVaultTheme.type.captureButton, color = colors.ink)
            Text(text = detail, style = ReceiptVaultTheme.type.meta, color = colors.fadedInk)
        }
    }
}

/**
 * An action row of a sheet (the Backup panel's "Back up" / "Restore"): a 40 dp accent-wash icon tile, the [title]
 * and a [detail] line, with a hairline above. One click target; disabled rows fade and ignore clicks.
 */
@Composable
fun SheetItem(
    @DrawableRes icon: Int,
    title: String,
    detail: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = ReceiptVaultTheme.colors
    // The whole item, hairline included, is the click target, so [modifier] (a test tag, for example) is on the
    // clickable node and carries its enabled state.
    Column(
        modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.hairline),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(ReceiptVaultShapes.card)
                    .background(colors.accentWash),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(icon),
                    contentDescription = null,
                    tint = if (enabled) colors.accent else colors.disabled,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = ReceiptVaultTheme.type.captureButton,
                    color = if (enabled) colors.ink else colors.disabled,
                )
                Text(
                    text = detail,
                    style = ReceiptVaultTheme.type.meta,
                    color = if (enabled) colors.fadedInk else colors.disabled,
                )
            }
        }
    }
}
