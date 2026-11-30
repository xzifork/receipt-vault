package com.receiptvault.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

/**
 * The app's short messages (docs/plans/step-4b-ui-polish.md, section 2.5): text only, no action; in light mode on
 * ink, in dark mode on the tray colour with a 1 dp outline (never a light block on a dark screen). The caller places
 * the host, for example above the capture bar in a `Box` overlay; Material's host announces each message to
 * TalkBack.
 */
@Composable
fun AppSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data -> AppSnackbar(data.visuals.message) }
}

/** One message in the snackbar style; [AppSnackbarHost] shows these. */
@Composable
fun AppSnackbar(message: String, modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    Text(
        text = message,
        style = ReceiptVaultTheme.type.body,
        color = colors.snackbarText,
        modifier = modifier
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .fillMaxWidth()
            .shadow(6.dp, ReceiptVaultShapes.snackbar)
            .clip(ReceiptVaultShapes.snackbar)
            .background(colors.snackbar)
            .border(1.dp, colors.snackbarLine, ReceiptVaultShapes.snackbar)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    )
}
