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
import com.receiptvault.app.ui.home.rememberImportLauncher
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
                // Activity-scoped and created before the database check, so the scanner's and the photo picker's
                // result launchers are registered from the first frame: a result delivered after the activity (or
                // the process) was recreated is handled even while the database opens. AppContent passes this
                // instance into the list screen.
                val homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.factory(container))
                val scanLauncher = rememberScanLauncher(
                    onScanFinished = homeViewModel::onScanFinished,
                    onScannerUnavailable = homeViewModel::onScannerUnavailable,
                )
                val importLauncher = rememberImportLauncher(
                    onImagesPicked = homeViewModel::onImagesPicked,
                    onPickerUnavailable = homeViewModel::onPickerUnavailable,
                )
                AppContent(
                    databaseStatus = databaseStatus,
                    homeViewModel = homeViewModel,
                    scanLauncher = scanLauncher,
                    importLauncher = importLauncher,
                    detailViewModelFactory = { receiptId -> ReceiptDetailViewModel.factory(container, receiptId) },
                )
            }
        }
    }
}
