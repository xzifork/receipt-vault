package com.receiptvault.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.receiptvault.app.ui.AppContent
import com.receiptvault.app.ui.detail.ReceiptDetailViewModel
import com.receiptvault.app.ui.home.HomeViewModel
import com.receiptvault.app.ui.home.rememberScanLauncher
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as ReceiptVaultApp).container
        setContent {
            ReceiptVaultTheme {
                val databaseStatus by container.databaseStatus.collectAsStateWithLifecycle()
                // Activity-scoped and created before the database check, so the scanner's result launcher is
                // registered from the first frame: a scan result delivered after a process restart is saved even
                // while the database opens. AppContent passes this instance into the list screen.
                val homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.factory(container))
                val scanLauncher = rememberScanLauncher(
                    onScanFinished = homeViewModel::onScanFinished,
                    onScannerUnavailable = homeViewModel::onScannerUnavailable,
                )
                AppContent(
                    databaseStatus = databaseStatus,
                    homeViewModel = homeViewModel,
                    scanLauncher = scanLauncher,
                    detailViewModelFactory = { receiptId -> ReceiptDetailViewModel.factory(container, receiptId) },
                )
            }
        }
    }
}
