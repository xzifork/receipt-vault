package com.receiptvault.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.ui.AppContent
import com.receiptvault.app.ui.backup.BackupUi
import com.receiptvault.app.ui.backup.BackupViewModel
import com.receiptvault.app.ui.backup.rememberExportLauncher
import com.receiptvault.app.ui.backup.rememberRestoreLauncher
import com.receiptvault.app.ui.detail.ReceiptDetailViewModel
import com.receiptvault.app.ui.home.HomeViewModel
import com.receiptvault.app.ui.home.rememberImportLauncher
import com.receiptvault.app.ui.home.rememberScanLauncher
import com.receiptvault.app.ui.trash.TrashViewModel
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import kotlinx.coroutines.Job

class MainActivity : ComponentActivity() {

    /**
     * The start-up work this activity started ([AppContainer.openDatabase]: open, finish interrupted deletes, purge),
     * or null when it was already started in this process (a recreated activity, or the app's screen opened again).
     * Tests join it.
     */
    internal var startupJob: Job? = null
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as ReceiptVaultApp).container
        // The start-up work runs once per process, when the app's screen is first created, before the database check
        // below; never in a process another app started in the background to read a shared image. openDatabase() does
        // nothing when it was already started.
        startupJob = container.openDatabase()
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
                // The same for the backup's save and open screens: registered from the first frame.
                val backupViewModel: BackupViewModel = viewModel(factory = BackupViewModel.factory(container, applicationContext))
                val exportLauncher = rememberExportLauncher(
                    onDocumentCreated = backupViewModel::onExportDocumentCreated,
                    onUnavailable = backupViewModel::onExportPickerUnavailable,
                )
                val restoreLauncher = rememberRestoreLauncher(
                    onDocumentPicked = backupViewModel::onRestoreDocumentPicked,
                    onUnavailable = backupViewModel::onRestorePickerUnavailable,
                )
                AppContent(
                    databaseStatus = databaseStatus,
                    homeViewModel = homeViewModel,
                    scanLauncher = scanLauncher,
                    importLauncher = importLauncher,
                    detailViewModelFactory = { receiptId, mode ->
                        ReceiptDetailViewModel.factory(container, receiptId, mode)
                    },
                    trashViewModelFactory = { TrashViewModel.factory(container) },
                    backupFailure = container.backupFailure,
                    onCloseApp = ::closeApp,
                    backup = remember(backupViewModel, exportLauncher, restoreLauncher) {
                        BackupUi(backupViewModel, exportLauncher, restoreLauncher)
                    },
                )
            }
        }
    }

    /**
     * The app comes back to the screen: a text recognition run starts, so "Not read yet" ends once internet, an update of
     * Google Play services or a restart has helped. At the first start the run waits for the database
     * ([AppContainer.openDatabase]).
     */
    override fun onStart() {
        super.onStart()
        val container = (application as ReceiptVaultApp).container
        if (container.databaseStatus.value == DatabaseStatus.READY) container.requestRecognition()
    }

    /**
     * "Close app" on the database-error screen after a failed safety copy: finishes the task, then ends the process,
     * because a failed safety copy is final for the process and only a new process tries again (Home or Back would
     * leave it running).
     */
    private fun closeApp() {
        finishAndRemoveTask()
        (application as ReceiptVaultApp).endProcess()
    }
}
