package com.receiptvault.app.ui.error

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.data.DatabaseBackupFailure
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

object DatabaseBackupFailedTestTags {
    const val SCREEN = "database_backup_failed"
    const val NEXT_STEP = "database_backup_failed_next_step"
    const val CLOSE = "database_backup_failed_close"
}

/**
 * Shown when the safety copy that must precede a database upgrade could not be made, so the database was not
 * opened and nothing changed (docs/plans/step-3c-trash.md, section 3.5). It says the receipts are safe, not to
 * uninstall, and then either how much storage to free (when space was the cause) or a code to report. "Close Receipt
 * Vault" ends the process ([onClose]): the failure is fixed for the life of the process, so only a new start tries
 * again. Stateless; showing it never touches a file.
 */
@Composable
fun DatabaseBackupFailedScreen(failure: DatabaseBackupFailure, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val nextStep = if (failure.reason == DatabaseBackupFailure.Reason.NO_SPACE) {
        stringResource(
            R.string.database_backup_failed_no_space,
            Formatter.formatShortFileSize(context, roundUpToWholeMegabytes(failure.missingBytes)),
        )
    } else {
        stringResource(R.string.database_backup_failed_other, failure.reason.code)
    }
    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag(DatabaseBackupFailedTestTags.SCREEN),
        color = MaterialTheme.colorScheme.background,
    ) {
        BoxWithConstraints(Modifier.safeDrawingPadding()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight)
                    .padding(horizontal = 32.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_warning),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(48.dp),
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.database_backup_failed_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.database_backup_failed_message),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.database_error_do_not_uninstall),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = nextStep,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag(DatabaseBackupFailedTestTags.NEXT_STEP),
                )
                Spacer(Modifier.height(24.dp))
                Button(onClick = onClose, modifier = Modifier.testTag(DatabaseBackupFailedTestTags.CLOSE)) {
                    Text(stringResource(R.string.database_backup_failed_close))
                }
            }
        }
    }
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
