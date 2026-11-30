package com.receiptvault.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultSpacing
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

/**
 * The app's short messages (docs/plans/step-4b-ui-polish.md, section 2.5): text only, no action button; in light
 * mode on ink, in dark mode on the tray colour with a 1 dp outline (never a light block on a dark screen). The caller
 * places the host, for example above the capture bar in a `Box` overlay; Material's host announces each message to
 * TalkBack.
 *
 * A message shown with `withDismissAction = true` (and `SnackbarDuration.Indefinite`), such as "Couldn't save the
 * receipt.", ends with a ✕ and stays until the user taps it, so it cannot be missed; messages sent meanwhile wait
 * behind it (Material's queue).
 */
@Composable
fun AppSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        AppSnackbar(
            message = data.visuals.message,
            onDismiss = if (data.visuals.withDismissAction) data::dismiss else null,
        )
    }
}

/** One message in the snackbar style; [AppSnackbarHost] shows these. With [onDismiss], it ends with a ✕ button. */
@Composable
fun AppSnackbar(message: String, modifier: Modifier = Modifier, onDismiss: (() -> Unit)? = null) {
    val colors = ReceiptVaultTheme.colors
    Row(
        modifier = modifier
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .fillMaxWidth()
            .shadow(6.dp, ReceiptVaultShapes.snackbar)
            .clip(ReceiptVaultShapes.snackbar)
            .background(colors.snackbar)
            .border(1.dp, colors.snackbarLine, ReceiptVaultShapes.snackbar)
            // The whole message takes taps (only the ✕ uses them), so a tap on it never presses what is beneath.
            .pointerInput(Unit) {}
            .padding(start = 16.dp, end = if (onDismiss != null) 0.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            style = ReceiptVaultTheme.type.body,
            color = colors.snackbarText,
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 12.dp),
        )
        if (onDismiss != null) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(ReceiptVaultSpacing.touchTarget)
                    .testTag(AppSnackbarTestTags.DISMISS),
                colors = IconButtonDefaults.iconButtonColors(contentColor = colors.snackbarText),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.snackbar_dismiss),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

object AppSnackbarTestTags {
    /** The ✕ of a message that stays until it is dismissed. */
    const val DISMISS = "snackbar_dismiss"
}
