package com.receiptvault.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.receiptvault.app.data.DatabaseBackupFailure
import com.receiptvault.app.data.DatabaseStatus
import com.receiptvault.app.ui.backup.BackupRoute
import com.receiptvault.app.ui.backup.BackupUi
import com.receiptvault.app.ui.detail.DetailMode
import com.receiptvault.app.ui.detail.ReceiptDetailRoute
import com.receiptvault.app.ui.detail.ReceiptDetailViewModel
import com.receiptvault.app.ui.error.DatabaseBackupFailedScreen
import com.receiptvault.app.ui.error.DatabaseErrorScreen
import com.receiptvault.app.ui.home.HomeRoute
import com.receiptvault.app.ui.home.HomeViewModel
import com.receiptvault.app.ui.home.ImportLauncher
import com.receiptvault.app.ui.home.ScanLauncher
import com.receiptvault.app.ui.trash.TrashRoute
import com.receiptvault.app.ui.trash.TrashViewModel
import kotlinx.serialization.Serializable

/** The receipt list. Always the bottom of the back stack. */
@Serializable
data object HomeKey : NavKey

/**
 * The receipt screen, opened from the list. The local row id is fine here: it only lives in the app's saved state, and
 * is never exported or used in file names.
 */
@Serializable
data class ReceiptDetailKey(val receiptId: Long) : NavKey

/** The trash, opened from the list's ⋮ menu. */
@Serializable
data object TrashKey : NavKey

/** A receipt in the trash, opened from the trash: the receipt screen in its trashed mode. */
@Serializable
data class TrashedReceiptKey(val receiptId: Long) : NavKey

/** Opens receipt [receiptId], but only from the list: a second tap (or a tap during the transition) is ignored. */
fun MutableList<NavKey>.openReceipt(receiptId: Long) {
    if (lastOrNull() == HomeKey) add(ReceiptDetailKey(receiptId))
}

/** Opens the trash, but only from the list, so a double tap never stacks two trash screens. */
fun MutableList<NavKey>.openTrash() {
    if (lastOrNull() == HomeKey) add(TrashKey)
}

/** Opens receipt [receiptId] in the trash, but only from the trash: a second tap is ignored. */
fun MutableList<NavKey>.openTrashedReceipt(receiptId: Long) {
    if (lastOrNull() == TrashKey) add(TrashedReceiptKey(receiptId))
}

/** Closes [key] only if it is still on top, so a write finishing while Back is pressed never pops twice. */
fun MutableList<NavKey>.close(key: NavKey) {
    if (size > 1 && lastOrNull() == key) removeAt(lastIndex)
}

/**
 * The activity's whole content: the database status decides between nothing (opening), the screens, the
 * database-error screen, and the backup-failed screen (with [backupFailure]; its button and Back call [onCloseApp]).
 *
 * - The back stack is created first, outside the status check, so after process death it is restored on the very
 *   first frame whatever the status is. The screens (and so every database query) exist only while READY.
 * - [homeViewModel] is the activity-scoped instance, passed into the list entry explicitly: viewModel() inside an
 *   entry would create a second, entry-scoped instance that never sees a scan or picker result delivered to the
 *   activity. It also shows "Moved to trash" when a receipt screen closes because Room reports its receipt in the
 *   trash.
 * - The receipt screen's and the trash's view models are entry-scoped (cleared when the screen leaves the back
 *   stack) and get a SavedStateHandle through the entry decorators.
 * - When a receipt opened from the trash closes because it was restored, a one-shot "restored" notice is kept in
 *   saveable state here until the trash shows "Receipt restored" (docs/plans/step-3c-trash.md, section 6.3).
 * - [backup] (step 4): the backup dialog is shown over every screen while READY; the list's ⋮ menu starts its flows.
 */
@Composable
fun AppContent(
    databaseStatus: DatabaseStatus,
    homeViewModel: HomeViewModel,
    scanLauncher: ScanLauncher,
    importLauncher: ImportLauncher,
    detailViewModelFactory: (receiptId: Long, mode: DetailMode) -> ViewModelProvider.Factory,
    trashViewModelFactory: () -> ViewModelProvider.Factory,
    backupFailure: DatabaseBackupFailure?,
    onCloseApp: () -> Unit,
    backStack: NavBackStack<NavKey> = rememberNavBackStack(HomeKey),
    backup: BackupUi? = null,
) {
    var restoredNotice by rememberSaveable { mutableStateOf(false) }
    when (databaseStatus) {
        // Opening takes a moment on first start; show the plain background meanwhile.
        DatabaseStatus.OPENING -> Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        )
        DatabaseStatus.READY -> Box(Modifier.fillMaxSize()) {
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.lastOrNull()?.let { backStack.close(it) } },
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
                entryProvider = entryProvider {
                    entry<HomeKey> {
                        HomeRoute(
                            viewModel = homeViewModel,
                            scanLauncher = scanLauncher,
                            importLauncher = importLauncher,
                            onReceiptClick = { id -> backStack.openReceipt(id) },
                            onTrashClick = { backStack.openTrash() },
                            backup = backup,
                        )
                    }
                    entry<ReceiptDetailKey> { key ->
                        ReceiptDetailRoute(
                            viewModel = viewModel<ReceiptDetailViewModel>(
                                factory = detailViewModelFactory(key.receiptId, DetailMode.ACTIVE),
                            ),
                            onClose = { backStack.close(key) },
                            onMovedToTrash = homeViewModel::onMovedToTrash,
                        )
                    }
                    entry<TrashKey> { key ->
                        TrashRoute(
                            viewModel = viewModel<TrashViewModel>(factory = trashViewModelFactory()),
                            onBack = { backStack.close(key) },
                            onReceiptClick = { id -> backStack.openTrashedReceipt(id) },
                            showRestoredNotice = restoredNotice,
                            onRestoredNoticeShown = { restoredNotice = false },
                        )
                    }
                    entry<TrashedReceiptKey> { key ->
                        ReceiptDetailRoute(
                            viewModel = viewModel<ReceiptDetailViewModel>(
                                factory = detailViewModelFactory(key.receiptId, DetailMode.TRASHED),
                            ),
                            onClose = { backStack.close(key) },
                            onRestored = { restoredNotice = true },
                        )
                    }
                },
            )
            // Over every screen while a backup job or its result is showing; only while READY, so a database that
            // fails during a restore shows the error screen instead.
            backup?.let { BackupRoute(it.viewModel) }
        }
        DatabaseStatus.FAILED -> DatabaseErrorScreen()
        DatabaseStatus.BACKUP_FAILED -> {
            // Back closes the app too: leaving the process alive would keep its failure pinned, and reopening from
            // the launcher would show this screen again without trying again.
            BackHandler(onBack = onCloseApp)
            DatabaseBackupFailedScreen(
                // Always set before the status changes; the fallback only keeps the screen total.
                failure = backupFailure ?: DatabaseBackupFailure(DatabaseBackupFailure.Reason.COPY_OTHER),
                onClose = onCloseApp,
            )
        }
    }
}
