package com.receiptvault.app.ui.error

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import com.receiptvault.app.R
import com.receiptvault.app.ui.components.SafetyLine
import com.receiptvault.app.ui.components.SafetyScreen
import com.receiptvault.app.ui.components.SafetyTone
import com.receiptvault.app.ui.components.doNotUninstallLine
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

object DatabaseErrorTestTags {
    const val SCREEN = "database_error"
}

/**
 * Shown instead of crashing when the database cannot be used: a newer schema left by a newer build (after
 * installing an older build over it), or a corrupt file. It tells the user not to uninstall, because uninstalling
 * deletes all receipts, then to install the newest build and, if that does not help, to report the problem. It has no
 * button. Showing it never touches the database file.
 */
@Composable
fun DatabaseErrorScreen(modifier: Modifier = Modifier) {
    SafetyScreen(
        icon = R.drawable.ic_alert,
        tone = SafetyTone.Problem,
        title = stringResource(R.string.database_error_title),
        lines = listOf(
            doNotUninstallLine(),
            SafetyLine(R.drawable.ic_update, AnnotatedString(stringResource(R.string.database_error_next_step))),
        ),
        modifier = modifier.testTag(DatabaseErrorTestTags.SCREEN),
    )
}

@Preview(showBackground = true)
@Composable
private fun DatabaseErrorScreenPreview() {
    ReceiptVaultTheme { DatabaseErrorScreen() }
}
