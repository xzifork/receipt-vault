package com.receiptvault.app.ui.error

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import com.receiptvault.app.R
import com.receiptvault.app.data.DatabaseBackupFailure
import com.receiptvault.app.ui.components.SafetyLine
import com.receiptvault.app.ui.components.SafetyScreen
import com.receiptvault.app.ui.components.doNotUninstallLine
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

/** The code shown for a database that cannot be used (an identifier; never translated). */
private const val OPEN_FAILED_CODE = "db-unusable"

object DatabaseErrorTestTags {
    const val SCREEN = "database_error"
    const val NEXT_STEP = "database_error_next_step"
    const val CLOSE = "database_error_close"
}

/**
 * The one screen shown instead of the app when the receipts cannot be opened (docs/plans/step-4f-simplify.md, B11):
 * "Receipts can't be opened", then not to uninstall (uninstalling deletes all receipts), then one line on what to do.
 * - [failure] null: the database cannot be used (a newer schema left by a newer build, after installing an older build
 *   over it, or a corrupt file): install the newest build and, if that does not help, report the problem. No button.
 * - [failure] set: the safety copy that must precede a database upgrade could not be made, so the database was not
 *   opened (docs/plans/step-3c-trash.md, section 3.5): how much storage to free when space was the cause, otherwise a
 *   code to report. "Close app" ends the process ([onClose]): the failure is fixed for the life of the process, so
 *   only a new start tries again.
 *
 * Stateless; showing it never touches a file.
 */
@Composable
fun DatabaseErrorScreen(
    modifier: Modifier = Modifier,
    failure: DatabaseBackupFailure? = null,
    onClose: () -> Unit = {},
) {
    val context = LocalContext.current
    val nextStep = when {
        failure == null -> SafetyLine(
            icon = R.drawable.ic_update,
            text = AnnotatedString(stringResource(R.string.database_error_next_step, OPEN_FAILED_CODE)),
            tag = DatabaseErrorTestTags.NEXT_STEP,
        )
        failure.reason == DatabaseBackupFailure.Reason.NO_SPACE -> SafetyLine(
            icon = R.drawable.ic_storage,
            text = AnnotatedString(
                stringResource(
                    R.string.database_error_no_space,
                    Formatter.formatShortFileSize(context, roundUpToWholeMegabytes(failure.missingBytes)),
                ),
            ),
            tag = DatabaseErrorTestTags.NEXT_STEP,
        )
        else -> SafetyLine(
            icon = R.drawable.ic_restore,
            text = AnnotatedString(stringResource(R.string.database_error_code, failure.reason.code)),
            tag = DatabaseErrorTestTags.NEXT_STEP,
        )
    }
    SafetyScreen(
        icon = R.drawable.ic_alert,
        title = stringResource(R.string.database_error_title),
        lines = listOf(doNotUninstallLine(), nextStep),
        buttonLabel = if (failure != null) stringResource(R.string.database_error_close) else null,
        onButtonClick = onClose,
        buttonTag = DatabaseErrorTestTags.CLOSE,
        modifier = modifier.testTag(DatabaseErrorTestTags.SCREEN),
    )
}

/**
 * [bytes] rounded up to whole megabytes (the SI megabytes the platform's file-size formatter uses), at least one, so
 * the advice never asks for less than is missing.
 */
internal fun roundUpToWholeMegabytes(bytes: Long): Long {
    val megabyte = 1_000_000L
    return maxOf(1L, (bytes + megabyte - 1) / megabyte) * megabyte
}

@Preview(showBackground = true)
@Composable
private fun DatabaseErrorScreenPreview() {
    ReceiptVaultTheme { DatabaseErrorScreen() }
}

@Preview(showBackground = true)
@Composable
private fun DatabaseErrorScreenNoSpacePreview() {
    ReceiptVaultTheme {
        DatabaseErrorScreen(
            failure = DatabaseBackupFailure(DatabaseBackupFailure.Reason.NO_SPACE, missingBytes = 14_200_000),
        )
    }
}
