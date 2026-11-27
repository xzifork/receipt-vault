package com.receiptvault.app.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.receiptvault.app.R
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

object HomeTestTags {
    const val SCAN_FAB = "home_scan_fab"
    const val EMPTY = "home_empty"
}

/**
 * Home screen: the receipt list. The skeleton only has the empty state.
 * Stateless composable; all events are passed to the caller through callbacks.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onScanClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.home_title)) })
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onScanClick,
                modifier = Modifier.testTag(HomeTestTags.SCAN_FAB),
                icon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_scan),
                        // The FAB's visible text already labels it; a description here would make TalkBack read it twice.
                        contentDescription = null,
                    )
                },
                text = { Text(stringResource(R.string.home_scan)) },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.home_empty),
                modifier = Modifier.testTag(HomeTestTags.EMPTY),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    ReceiptVaultTheme { HomeScreen(onScanClick = {}) }
}
