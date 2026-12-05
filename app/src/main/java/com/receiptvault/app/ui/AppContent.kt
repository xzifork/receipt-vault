package com.receiptvault.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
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
import com.receiptvault.app.data.GallerySaveJobs
import com.receiptvault.app.ui.backup.BackupRoute
import com.receiptvault.app.ui.backup.BackupUi
import com.receiptvault.app.ui.components.LocalScreenInert
import com.receiptvault.app.ui.components.LocalTapGuard
import com.receiptvault.app.ui.components.TapGuardBox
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

/**
 * Closes [key] only if it is still on top, so a write finishing while Back is pressed never pops twice. Returns whether
 * it closed.
 */
fun MutableList<NavKey>.close(key: NavKey): Boolean {
    if (size <= 1 || lastOrNull() != key) return false
    removeAt(lastIndex)
    return true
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
 *   list's ⋮ menu starts the flows; F3's dialogs (no app to save or open files) are shown by the same route.
 * - What you see is what you tap, also while one screen replaces another: see [ScreenSlide] and
 *   [onlyTheTopScreenTakesInput]. The whole content sits in a [TapGuardBox] keyed on whether the job surface is shown,
 *   so the second tap of a double tap on the surface's last button never reaches the screen it uncovers (nor the
 *   surface a tap on the screen just opened); its handle is the one that F3's dialogs restart when they close, and
 *   the one a receipt screen restarts when it closes because of what Room reports (moved to the trash, restored,
 *   deleted), so the second tap of a double tap on the dialog's button that caused it never presses what the screen
 *   returned to shows there (a user Back restarts nothing, see [onlyTheTopScreenTakesInput]).
 * - F1's "New" marks (docs/plans/step-4b-ui-polish.md, section 3) live in [homeViewModel]'s saved state. A receipt
 *   restored from the trash is handed to it as soon as the restore's result is known: a trash row's Restore reports
 *   it from the application-scope write (so also after the trash was left), a trashed receipt's screen when Room
 *   reports the receipt out of the trash. A receipt loses its mark only when its screen was really opened.
 * - [galleryJobs] (step 4c): a save to the gallery runs in the application scope; its result is shown by the list or
 *   the receipt screen, whichever is on top when it finishes.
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
    galleryJobs: GallerySaveJobs? = null,
) {
    var restoredNotice by rememberSaveable { mutableStateOf(false) }
    // Whether the receipt screen's info strip is expanded: one flag for every receipt opened from the list, so it holds
    // across receipts, rotation and a restored process (docs/plans/step-4b-ui-polish.md, section 2.4). UI state only.
    var infoStripExpanded by rememberSaveable { mutableStateOf(false) }
    // The keys whose screen has been shown since it was put on the back stack (see [onlyTheTopScreenTakesInput]). Kept
    // across rotation and a restored process (saved as their places in the back stack, which is restored first), so a
    // screen returned to with Back afterwards is still known as shown.
    val shownKeys = rememberSaveable(saver = shownKeysSaver(backStack)) { mutableSetOf<NavKey>() }
    when (databaseStatus) {
        // Opening takes a moment on first start; show the plain background meanwhile.
        DatabaseStatus.OPENING -> Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        )
        DatabaseStatus.READY -> {
            // Null exactly while the backup jobs are Idle; otherwise the job surface covers the screens below.
            val backupSurface = backup?.viewModel?.dialog?.collectAsStateWithLifecycle()?.value
            TapGuardBox(Modifier.fillMaxSize(), key = backupSurface == null) {
                val contentGuard = LocalTapGuard.current
                // A receipt screen that closes because of what Room reports (not a user Back): the screen returned to
                // ignores taps for a moment, like after any other change under the finger.
                val closeAndGuard = { key: NavKey -> if (backStack.close(key)) contentGuard?.restart() }
                NavDisplay(
                    backStack = backStack,
                    // Hidden from TalkBack while the job surface covers them (they cannot be touched either).
                    modifier = if (backupSurface != null) Modifier.clearAndSetSemantics {} else Modifier,
                    onBack = { backStack.lastOrNull()?.let { backStack.close(it) } },
                    transitionSpec = { ScreenSlide.push() },
                    popTransitionSpec = { ScreenSlide.pop() },
                    predictivePopTransitionSpec = { ScreenSlide.pop() },
                    entryDecorators = listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(),
                    ),
                    entryProvider = onlyTheTopScreenTakesInput(backStack, shownKeys, entryProvider {
                        entry<HomeKey> {
                            HomeRoute(
                                viewModel = homeViewModel,
                                scanLauncher = scanLauncher,
                                importLauncher = importLauncher,
                                onReceiptClick = { id -> backStack.openReceipt(id) },
                                onTrashClick = { backStack.openTrash() },
                                backup = backup,
                                galleryJobs = galleryJobs,
                            )
                        }
                        entry<ReceiptDetailKey> { key ->
                            ReceiptDetailRoute(
                                viewModel = viewModel<ReceiptDetailViewModel>(
                                    factory = detailViewModelFactory(key.receiptId, DetailMode.ACTIVE),
                                ),
                                onBack = { backStack.close(key) },
                                onClose = { closeAndGuard(key) },
                                onMovedToTrash = homeViewModel::onMovedToTrash,
                                infoStripExpanded = infoStripExpanded,
                                onInfoStripExpandedChange = { infoStripExpanded = it },
                                galleryJobs = galleryJobs,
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
                            // A receipt in the trash always opens with its strip collapsed (banner and Restore in
                            // view) and never changes the list's remembered flag; this entry's own flag survives
                            // rotation.
                            var trashedStripExpanded by rememberSaveable { mutableStateOf(false) }
                            ReceiptDetailRoute(
                                viewModel = viewModel<ReceiptDetailViewModel>(
                                    factory = detailViewModelFactory(key.receiptId, DetailMode.TRASHED),
                                ),
                                onBack = { backStack.close(key) },
                                onClose = { closeAndGuard(key) },
                                onRestored = { uuid ->
                                    restoredNotice = true
                                    uuid?.let(homeViewModel::onRestoredFromTrash)
                                },
                                infoStripExpanded = trashedStripExpanded,
                                onInfoStripExpandedChange = { trashedStripExpanded = it },
                                galleryJobs = galleryJobs,
                            )
                        }
                    }),
                )
                // Over every screen while a backup job is not idle; only while READY, so a database that fails during a
                // restore shows the error screen instead. Composed after NavDisplay, so its Back handler comes first.
                backup?.let { BackupRoute(it.viewModel) }
            }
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
 * The screen transitions (docs/plans/step-4b-ui-polish.md, section 2.1): Android's horizontal slide, with opaque
 * screens and no fade, so what is drawn where is what a tap there reaches.
 * - Opening: the new screen slides in from the right, drawn above the one it covers, which stays still beneath it.
 * - Back (a button, the system Back or a completed back gesture): the screen being left slides out to the right, drawn
 *   above the screen returned to, which is there at once beneath it.
 * - The back gesture's preview: the current screen follows the gesture with the same slide; a cancelled gesture brings
 *   it back, a completed one continues as Back.
 *
 * Only the top screen takes input ([onlyTheTopScreenTakesInput]): the covered one and the one sliding away ignore taps.
 */
private object ScreenSlide {
    private const val MILLIS = 250

    fun push() = ContentTransform(slideInHorizontally(tween(MILLIS)) { it }, ExitTransition.None)

    fun pop() = ContentTransform(EnterTransition.None, slideOutHorizontally(tween(MILLIS)) { it })
}

/**
 * Wraps every screen of [provider] so that only the screen on top of [backStack] takes input, also while screens slide
 * (docs/plans/step-4b-ui-polish.md, section 2.1):
 * - The top screen takes every tap that lands on it (an empty pointer handler, as an opaque sheet would), so no tap
 *   falls through to a screen beneath it.
 * - Any other screen still drawn (the one being covered by a screen sliding in, the one sliding away after Back, the
 *   one revealed by a back gesture's preview) is inert: it consumes every pointer event, so none of its buttons,
 *   dialogs or actions can start; it is hidden from TalkBack; and its dialogs and sheets are not shown
 *   ([LocalScreenInert]).
 *   Navigation 3 kept a closed screen drawn above the list and tappable during its transition (leaving the trash and
 *   tapping the list's app-bar button hit the hidden "Empty trash"); here it is drawn but inert.
 * - A screen that is opened sits in a tap guard ([TapGuardBox]): for a moment after it appears it ignores taps, so the
 *   second tap of the double tap that opened it never presses what has just appeared under the finger. A screen
 *   returned to with Back has no such guard (what it shows is where it was before, uncovered as the other slides away),
 *   but, like every screen, ignores taps for a moment after one of its dialogs, sheets or layers closes.
 *
 * [shownKeys] tells the two apart: a key is in it from the first time its screen is shown until it leaves the back
 * stack, also across rotation and a restored process ([shownKeysSaver]).
 */
private fun onlyTheTopScreenTakesInput(
    backStack: List<NavKey>,
    shownKeys: MutableSet<NavKey>,
    provider: (NavKey) -> NavEntry<NavKey>,
): (NavKey) -> NavEntry<NavKey> = { key ->
    val entry = provider(key)
    NavEntry(
        navEntry = entry,
        content = {
            val onTop = backStack.lastOrNull() == key
            // Opened rather than returned to with Back (or shown again after rotation or a restored process).
            val opened = remember { key !in shownKeys }
            SideEffect { shownKeys += key }
            DisposableEffect(Unit) { onDispose { if (key !in backStack) shownKeys -= key } }
            TapGuardBox(
                modifier = Modifier
                    .pointerInput(Unit) {}
                    .then(if (onTop) Modifier else Modifier.clearAndSetSemantics {}),
                guardOnAppear = opened,
                blocked = !onTop,
            ) {
                CompositionLocalProvider(LocalScreenInert provides !onTop) { entry.Content() }
            }
        },
    )
}

/**
 * Saves [onlyTheTopScreenTakesInput]'s shown keys as their places in [backStack] (which is saved and restored on its
 * own, before this), so no key needs serializing here. Keys no longer on the back stack (a screen sliding away) are
 * dropped, as they would be once it is gone.
 */
private fun shownKeysSaver(backStack: List<NavKey>): Saver<MutableSet<NavKey>, Any> = listSaver(
    save = { shown -> backStack.indices.filter { backStack[it] in shown } },
    restore = { places -> places.mapNotNullTo(mutableSetOf()) { backStack.getOrNull(it) } },
)
