package com.receiptvault.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.ui.error.DatabaseErrorScreen
import com.receiptvault.app.ui.home.HomeRoute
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
                // Created before the database check, so the scanner's result launcher is registered from the first
                // frame: a scan result delivered after a process restart is saved even while the database opens.
                val homeViewModel: HomeViewModel = viewModel(factory = HomeViewModel.factory(container))
                val scanLauncher = rememberScanLauncher(
                    onScanFinished = homeViewModel::onScanFinished,
                    onScannerUnavailable = homeViewModel::onScannerUnavailable,
                )
                when (databaseStatus) {
                    // Opening takes a moment on first start; show the plain background meanwhile.
                    DatabaseStatus.OPENING -> Box(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                    )
                    DatabaseStatus.READY -> HomeRoute(homeViewModel, scanLauncher)
                    DatabaseStatus.FAILED -> DatabaseErrorScreen()
                }
            }
        }
    }
}
