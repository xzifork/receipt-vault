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
import com.receiptvault.app.ui.components.SafetyTone
import com.receiptvault.app.ui.components.doNotUninstallLine
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

object DatabaseBackupFailedTestTags {
    const val SCREEN = "database_backup_failed"
    const val NEXT_STEP = "database_backup_failed_next_step"
    const val CLOSE = "database_backup_failed_close"
}

/**
 * Shown when the safety copy that must precede a database upgrade could not be made, so the database was not
 * opened and nothing changed (docs/plans/step-3c-trash.md, section 3.5; text from docs/plans/step-4b-ui-polish.md,
 * section 4.5). It says not to uninstall, that the receipts are safe (the only screen allowed to reassure), and then
 * either how much storage to free (when space was the cause) or a code to report. "Close app" ends the process
 * ([onClose]): the failure is fixed for the life of the process, so only a new start tries again. Stateless; showing
 * it never touches a file.
 */
@Composable
fun DatabaseBackupFailedScreen(failure: DatabaseBackupFailure, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val noSpace = failure.reason == DatabaseBackupFailure.Reason.NO_SPACE
    val nextStep = if (noSpace) {
        stringResource(
            R.string.database_backup_failed_no_space,
            Formatter.formatShortFileSize(context, roundUpToWholeMegabytes(failure.missingBytes)),
        )
    } else {
        stringResource(R.string.database_backup_failed_other, failure.reason.code)
    }
    SafetyScreen(
        icon = R.drawable.ic_lock,
        tone = SafetyTone.Protected,
        title = stringResource(R.string.database_backup_failed_title),
        lines = listOf(
            doNotUninstallLine(),
            SafetyLine(R.drawable.ic_check_circle, AnnotatedString(stringResource(R.string.database_backup_failed_message))),
            SafetyLine(
                icon = if (noSpace) R.drawable.ic_storage else R.drawable.ic_restore,
                text = AnnotatedString(nextStep),
                tag = DatabaseBackupFailedTestTags.NEXT_STEP,
            ),
        ),
        buttonLabel = stringResource(R.string.database_backup_failed_close),
        onButtonClick = onClose,
        buttonTag = DatabaseBackupFailedTestTags.CLOSE,
        modifier = modifier.testTag(DatabaseBackupFailedTestTags.SCREEN),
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
private fun DatabaseBackupFailedScreenPreview() {
    ReceiptVaultTheme {
        DatabaseBackupFailedScreen(
            failure = DatabaseBackupFailure(DatabaseBackupFailure.Reason.NO_SPACE, missingBytes = 14_200_000),
            onClose = {},
        )
    }
}
