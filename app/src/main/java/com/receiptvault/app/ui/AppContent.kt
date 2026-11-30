package com.receiptvault.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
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

/** The trash, opened from the list's trash icon. */
@Serializable
data object TrashKey : NavKey

/** A receipt in the trash, opened from the trash: the receipt screen in its trashed mode. */
@Serializable
data class TrashedReceiptKey(val receiptId: Long) : NavKey

/**
 * Opens receipt [receiptId], but only from the list: a second tap (or a tap during the transition) is ignored.
 * Returns whether the receipt screen was added, so only a receipt that really opened loses its "New" mark (F1).
 */
fun MutableList<NavKey>.openReceipt(receiptId: Long): Boolean {
    if (lastOrNull() != HomeKey) return false
    add(ReceiptDetailKey(receiptId))
    return true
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
 * - [backup] (step 4; docs/plans/step-4b-ui-polish.md, section 2.1): while a backup job is not idle, its full-screen
 *   job surface is drawn above NavDisplay (no navigation key: its state is the job's, held in the application scope).
 *   It consumes every touch, and the screens beneath are cleared from the accessibility tree meanwhile; its
 *   BackHandler is composed after NavDisplay's, so Back never reaches them (nor leaves the app from the list). The
 *   list's Backup panel starts the flows; F3's dialogs (no app to save or open files) are shown by the same route.
 * - What you see is what you tap, also while one screen replaces another: see [ScreenFade] and
 *   [shownOnlyWhileOnBackStack].
 * - F1's "New" marks (docs/plans/step-4b-ui-polish.md, section 3) live in [homeViewModel]'s saved state. A receipt
 *   restored from the trash is handed to it as soon as the restore's result is known: a trash row's Restore reports
 *   it from the application-scope write (so also after the trash was left), a trashed receipt's screen when Room
 *   reports the receipt out of the trash. A receipt loses its mark only when its screen was really opened.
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
    // Whether the receipt screen's info strip is expanded: one flag for every receipt opened from the list, so it holds
    // across receipts, rotation and a restored process (docs/plans/step-4b-ui-polish.md, section 2.4). UI state only.
    var infoStripExpanded by rememberSaveable { mutableStateOf(false) }
    when (databaseStatus) {
        // Opening takes a moment on first start; show the plain background meanwhile.
        DatabaseStatus.OPENING -> Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        )
        DatabaseStatus.READY -> Box(Modifier.fillMaxSize()) {
            // Null exactly while the backup jobs are Idle; otherwise the job surface covers the screens below.
            val backupSurface = backup?.viewModel?.dialog?.collectAsStateWithLifecycle()?.value
            NavDisplay(
                backStack = backStack,
                // Hidden from TalkBack while the job surface covers them (they cannot be touched either).
                modifier = if (backupSurface != null) Modifier.clearAndSetSemantics {} else Modifier,
                onBack = { backStack.lastOrNull()?.let { backStack.close(it) } },
                transitionSpec = { ScreenFade.push() },
                popTransitionSpec = { ScreenFade.pop() },
                predictivePopTransitionSpec = { ScreenFade.predictivePop() },
                entryDecorators = listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
                entryProvider = shownOnlyWhileOnBackStack(backStack, entryProvider {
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
                            infoStripExpanded = infoStripExpanded,
                            onInfoStripExpandedChange = { infoStripExpanded = it },
                        )
                    }
                    entry<TrashKey> { key ->
                        TrashRoute(
                            viewModel = viewModel<TrashViewModel>(factory = trashViewModelFactory()),
                            onBack = { backStack.close(key) },
                            onReceiptClick = { id -> backStack.openTrashedReceipt(id) },
                            showRestoredNotice = restoredNotice,
                            onRestoredNoticeShown = { restoredNotice = false },
                            onRestored = homeViewModel::onRestoredFromTrash,
                        )
                    }
                    entry<TrashedReceiptKey> { key ->
                        // A receipt in the trash always opens with its strip collapsed (banner and Restore in view) and
                        // never changes the list's remembered flag; this entry's own flag survives rotation.
                        var trashedStripExpanded by rememberSaveable { mutableStateOf(false) }
                        ReceiptDetailRoute(
                            viewModel = viewModel<ReceiptDetailViewModel>(
                                factory = detailViewModelFactory(key.receiptId, DetailMode.TRASHED),
                            ),
                            onClose = { backStack.close(key) },
                            onRestored = { uuid ->
                                restoredNotice = true
                                uuid?.let(homeViewModel::onRestoredFromTrash)
                            },
                            infoStripExpanded = trashedStripExpanded,
                            onInfoStripExpandedChange = { trashedStripExpanded = it },
                        )
                    }
                }),
            )
            // Over every screen while a backup job is not idle; only while READY, so a database that fails during a
            // restore shows the error screen instead. Composed after NavDisplay, so its Back handler comes first.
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

/**
 * The screen transitions (docs/plans/step-4b-ui-polish.md, section 2.1): a quick fade, so the moment in which two
 * screens are both partly visible is too short to aim a tap at.
 *
 * NavDisplay decides the drawing order itself and ignores a transition's own z-index: a screen being opened is drawn
 * above the one it covers, but on Back the screen returned to is drawn beneath the one being left. So that a tap always
 * reaches the screen being shown, the screen being left on Back is gone at once ([shownOnlyWhileOnBackStack]).
 */
private object ScreenFade {
    private const val MILLIS = 150

    /** Opening: the new screen fades in on top; the one it covers stays beneath it until the fade ends. */
    fun push() = ContentTransform(fadeIn(tween(MILLIS)), ExitTransition.None)

    /** Back: the screen being left is gone at once (see above); the one returned to fades in. */
    fun pop() = ContentTransform(fadeIn(tween(MILLIS)), ExitTransition.None)

    /**
     * The back gesture's preview: the screen being left (still the current one, on top, and the one taps reach) fades
     * with the gesture, showing the one beneath; a cancelled gesture brings it back, a completed one closes it at once.
     */
    fun predictivePop() = ContentTransform(EnterTransition.None, fadeOut(tween(MILLIS)))
}

/**
 * Wraps every screen of [provider] so it exists only while its key is on [backStack]. NavDisplay keeps a closed screen
 * (drawn above the screen returned to) until its transition ends; here it is gone at once instead, with its buttons,
 * dialogs and effects, so a button you can no longer see is never tappable. Each screen also takes every tap that lands
 * on it, so while a new screen fades in on top, no tap falls through to the screen beneath it.
 */
private fun shownOnlyWhileOnBackStack(
    backStack: List<NavKey>,
    provider: (NavKey) -> NavEntry<NavKey>,
): (NavKey) -> NavEntry<NavKey> = { key ->
    val entry = provider(key)
    NavEntry(
        navEntry = entry,
        content = {
            if (key in backStack) {
                // An empty pointer handler takes the taps the screen itself does not use, as an opaque sheet would.
                Box(Modifier.pointerInput(Unit) {}) { entry.Content() }
            }
        },
    )
}
