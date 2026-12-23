package com.receiptvault.app.ui.home

import android.content.res.Resources
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.receiptvault.app.AppContainer
import com.receiptvault.app.R
import com.receiptvault.app.data.AppPreferences
import com.receiptvault.app.data.DatabaseFailedException
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptListItem
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.UnsupportedImageException
import com.receiptvault.app.ui.ReadStatus
import com.receiptvault.app.ui.ShownValues
import com.receiptvault.app.ui.detail.CorrectedDate
import com.receiptvault.app.ui.pageFileOrNull
import com.receiptvault.app.ui.rowStatus
import com.receiptvault.app.ui.shown
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One row of the home list, ready to display. */
@Immutable
data class ReceiptRow(
    val id: Long,
    /** The receipt's permanent identity, so the list can scroll to a newly saved receipt. */
    val uuid: String,
    val addedAtMillis: Long,
    val pageCount: Int,
    /** First page's image file, decoded on the fly for the thumbnail; null if there is none. */
    val thumbnail: File?,
    val values: ShownValues = ShownValues(),
    /** Shown instead of [values] while they are all empty: why there are none; null: they are shown. */
    val status: ReadStatus? = null,
    /** Every page was read, so a missing date is "No date". */
    val isRead: Boolean = true,
    /** The user's note, or null when there is none. */
    val note: String? = null,
    /** The receipt came with the latest arrival and has not been opened since ("New"). */
    val isNew: Boolean = false,
)

data class HomeUiState(
    /** Null while the list is loading. */
    val receipts: List<ReceiptRow>? = null,
    /** [receipts] grouped for display: headers and day stubs ([receiptListItems]); null while loading. */
    val listItems: List<HomeListItem>? = null,
    /** What the receipts that are not read yet wait for, when the user can do something about it; else null. */
    val readingNotice: ReadingState? = null,
    val isSaving: Boolean = false,
    val showScanHint: Boolean = false,
    /** The list could not be read from the database. */
    val loadFailed: Boolean = false,
    /** Several photos were picked: the "Combine / Import as N" question is shown for this many; null: no question. */
    val importChoiceCount: Int? = null,
    /** A receipt the list scrolls to once its row is there: newly saved, or its date was corrected; null: none. */
    val scrollToReceiptUuid: String? = null,
    /** A failure whose fix lies outside the app, shown as a dialog with OK; null: none. */
    val blockingProblem: HomeBlockingProblem? = null,
)

/**
 * Scan or Import cannot work because something outside the app is missing. Shown as a dialog with OK until
 * [HomeViewModel.onBlockingProblemAcknowledged]; kept in saved state.
 */
enum class HomeBlockingProblem {
    /**
     * The document scanner cannot start although Google Play services is there, for example on a low-RAM phone. The
     * dialog points to Photos.
     */
    SCANNER_UNAVAILABLE,

    /**
     * The document scanner cannot start because Google Play services is missing, turned off or not genuine. The dialog
     * says so and points to Photos.
     */
    SCANNER_NO_PLAY_SERVICES,

    /** The document scanner cannot start because Google Play services is too old. The dialog says to update it. */
    SCANNER_OUTDATED,

    /** No app can show a photo picker. */
    PICKER_UNAVAILABLE,
}

/** One-shot messages, shown as a snackbar. */
sealed interface HomeMessage {
    /**
     * True for a message that stays until the user dismisses it: a receipt (or some photos) were not saved, which the
     * user must not miss at the till before throwing the paper away. Every other message disappears on its own.
     */
    val staysUntilDismissed: Boolean get() = this == SaveFailed || this is ImportedSome

    /** A message with fixed text. */
    sealed class Fixed(@param:StringRes val text: Int) : HomeMessage

    /** A scan could not be saved. */
    data object SaveFailed : Fixed(R.string.save_failed)

    /** One photo or "Combine": a photo is not JPEG, PNG, WebP or HEIC (detected from its bytes); nothing imported. */
    data object ImportUnsupported : Fixed(R.string.import_unsupported)

    /** One photo or "Combine": any other failure (unreadable, revoked read grant, unreadable header, storage full). */
    data object ImportFailed : Fixed(R.string.import_failed)

    /**
     * A receipt was moved to the trash (Room reported it there, so the receipt screen closed). No action button: there
     * is no Undo, the trash is the way back (owner decision).
     */
    data object MovedToTrash : Fixed(R.string.moved_to_trash)

    /** "Import as N receipts": only [imported] of [total] photos became receipts. */
    data class ImportedSome(val imported: Int, val total: Int) : HomeMessage {
        /** The photos that could not be imported. */
        val failed: Int get() = total - imported
    }
}

/** The text of [message] as the snackbar shows it. */
fun HomeMessage.text(resources: Resources): String = when (this) {
    is HomeMessage.Fixed -> resources.getString(text)
    is HomeMessage.ImportedSome -> resources.getQuantityString(R.plurals.import_partial, total, imported, total, failed)
}

/**
 * Home screen logic. Saves run in [saveScope] (application scope, not viewModelScope), so leaving the screen
 * never cancels a save. All functions are called on the main thread.
 *
 * [savedStateHandle] (the activity's saved state) keeps the "New" marks ([KEY_NEW_MARKS]), "Last added"
 * ([KEY_LAST_ADDED]) and the blocking problem ([KEY_BLOCKING_PROBLEM]), so they survive rotation and a process killed in
 * the background. [reading] is what unread pages wait for ([com.receiptvault.app.data.PageRecognition.state]). [zone] is
 * the time zone the list is grouped in (the phone's current one).
 *
 * [onListLoadFailed] is called when the list query fails after the database opened. In the app it sets the
 * database status to FAILED ([AppContainer.markDatabaseFailed]), so the error screen is shown and no save
 * reaches the database for the rest of the session.
 */
class HomeViewModel(
    private val repository: ReceiptRepository,
    private val receiptFiles: ReceiptFiles,
    private val preferences: AppPreferences,
    private val saveScope: CoroutineScope,
    private val onListLoadFailed: () -> Unit,
    reading: StateFlow<ReadingState> = MutableStateFlow(ReadingState.READING),
    private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) : ViewModel() {

    private val savesInProgress = MutableStateFlow(0)
    private val scanHintVisible = MutableStateFlow(false)
    private val messageChannel = Channel<HomeMessage>(Channel.BUFFERED)

    /**
     * Several picked photos (in tap order) waiting for the "Combine / Import as N" answer. Kept in memory only: the
     * picker's read grant cannot be relied on after process death, so a selection is never kept across it. Survives
     * rotation (this view model is activity-scoped).
     */
    private val pendingImport = MutableStateFlow<List<Uri>?>(null)

    /** The receipt the list scrolls to next; cleared only by [onScrolledToReceipt] or replaced by a newer one. */
    private val scrollTarget = MutableStateFlow<ScrollTarget?>(null)

    /**
     * The receipts of the latest save, in their saved order ("Last added"). Mirrors [KEY_LAST_ADDED]; written on the main
     * thread only.
     */
    private val lastAdded = MutableStateFlow<List<String>>(savedStateHandle.get<ArrayList<String>>(KEY_LAST_ADDED).orEmpty())

    /** The latest arrival's receipts. Mirrors [KEY_NEW_MARKS]; written on the main thread only. */
    private val newMarks = MutableStateFlow(NewMarks(savedStateHandle.get<ArrayList<String>>(KEY_NEW_MARKS).orEmpty()))

    /** Mirrors [KEY_BLOCKING_PROBLEM]. */
    private val blockingProblem = MutableStateFlow(
        savedStateHandle.get<String>(KEY_BLOCKING_PROBLEM)?.let { name ->
            HomeBlockingProblem.entries.firstOrNull { it.name == name }
        },
    )

    /** True from a Scan tap that starts the scanner until its result (or failure) arrives. */
    private var scannerLaunchInProgress = false

    /** True from an Import tap that opens the picker until its result (or a launch failure) arrives. */
    private var pickerLaunchInProgress = false

    /** One-shot messages for the UI; each is delivered once. */
    val messages: Flow<HomeMessage> = messageChannel.receiveAsFlow()

    private val receipts: Flow<ListState> = combine<_, _, ListState>(repository.observeReceiptList(), reading) { items, state ->
        ListState.Loaded(
            rows = items.map { it.toRow(state) },
            readingNotice = state.takeIf {
                (it == ReadingState.NEEDS_INTERNET || it == ReadingState.PLAY_SERVICES_OUTDATED) && items.any { r -> r.pendingCount > 0 }
            },
        )
    }
        .flowOn(Dispatchers.IO)
        .onStart { emit(ListState.Loading) }
        .catch { e ->
            // Logged under its own tag and message: the database had opened, and the list query failed later.
            // An open failure is logged by AppContainer, corruption by ReceiptDatabase.
            Log.e(
                LIST_LOAD_TAG,
                "Receipt list query failed after the database opened; showing the database-error screen",
                e,
            )
            // Block every write before anything else can happen: a scan result arriving now is not saved.
            onListLoadFailed()
            emit(ListState.Failed)
        }

    private val baseState = combine(receipts, savesInProgress, scanHintVisible, pendingImport, scrollTarget) { list, saves, hint, pending, scroll ->
        val rows = (list as? ListState.Loaded)?.rows
        HomeUiState(
            receipts = rows,
            isSaving = saves > 0,
            showScanHint = hint,
            loadFailed = list is ListState.Failed,
            importChoiceCount = pending?.size,
            readingNotice = (list as? ListState.Loaded)?.readingNotice,
            // A corrected receipt only once its row has the new date, so the list never scrolls to its old place.
            scrollToReceiptUuid = scroll?.takeIf { target ->
                target.date == null || rows?.any { it.uuid == target.uuid && it.values.date == target.date.date } == true
            }?.uuid,
        )
    }

    val uiState: StateFlow<HomeUiState> =
        combine(baseState, newMarks, lastAdded, blockingProblem) { base, marks, latest, problem ->
            val rows = base.receipts?.map { row -> if (row.uuid in marks) row.copy(isNew = true) else row }
            base.copy(
                receipts = rows,
                listItems = rows?.let { receiptListItems(it, latest, zone()) },
                blockingProblem = problem,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HomeUiState())

    /**
     * Scan tapped. Returns true when the caller should start the scanner now. Taps are ignored while a launch
     * is in progress or the scanner is open. The first tap ever shows the one-time hint instead, unless
     * [playServicesAvailable] is false: the hint is about Google Play services' download, so then the scanner is started
     * at once and its "Scanner not available" dialog follows (the hint stays unconfirmed).
     */
    fun onScanClick(playServicesAvailable: Boolean = true): Boolean {
        if (scannerLaunchInProgress || scanHintVisible.value) return false
        if (playServicesAvailable && !preferences.scanHintShown) {
            scanHintVisible.value = true
            return false
        }
        scannerLaunchInProgress = true
        return true
    }

    /** "OK" on the one-time hint. Returns true when the caller should start the scanner now. */
    fun onScanHintConfirmed(): Boolean {
        if (!scanHintVisible.value) return false
        preferences.scanHintShown = true
        scanHintVisible.value = false
        if (scannerLaunchInProgress) return false
        scannerLaunchInProgress = true
        return true
    }

    /** The hint was dismissed without "OK": no scan, and the hint is shown again next time. */
    fun onScanHintDismissed() {
        scanHintVisible.value = false
    }

    /**
     * The scanner cannot start: the "Scanner not available" dialog for [problem] (one of the SCANNER_ problems);
     * Scan works again.
     */
    fun onScannerUnavailable(problem: HomeBlockingProblem = HomeBlockingProblem.SCANNER_UNAVAILABLE) {
        scannerLaunchInProgress = false
        setBlockingProblem(problem)
    }

    /** OK on a blocking problem's dialog: it closes. */
    fun onBlockingProblemAcknowledged() {
        setBlockingProblem(null)
    }

    /**
     * The scanner returned. An empty list means cancel: nothing is saved and no message is shown. While the
     * database status is FAILED nothing is saved either (the error screen is showing); the scanner's output is
     * left in cacheDir.
     */
    fun onScanFinished(pageUris: List<Uri>) {
        scannerLaunchInProgress = false
        if (pageUris.isEmpty()) return
        if (repository.isDatabaseFailed()) {
            Log.w(TAG, "Scan result arrived while the database is FAILED; not saving it")
            return
        }
        saveOneReceipt(pageUris, ReceiptSource.SCAN)
    }

    /**
     * Import tapped. Returns true when the caller should open the photo picker now. Taps are ignored while the
     * picker launch is in progress or the picker is open.
     */
    fun onImportClick(): Boolean {
        if (pickerLaunchInProgress) return false
        pickerLaunchInProgress = true
        return true
    }

    /** The picker could not be opened (no app can show one): the "No photo picker" dialog, and Import works again. */
    fun onPickerUnavailable() {
        pickerLaunchInProgress = false
        setBlockingProblem(HomeBlockingProblem.PICKER_UNAVAILABLE)
    }

    /**
     * The picker returned [uris] in tap order. None (cancel): nothing happens. One: imported right away. Several:
     * the "Combine / Import as N" question is shown. While the database status is FAILED nothing is imported.
     */
    fun onImagesPicked(uris: List<Uri>) {
        pickerLaunchInProgress = false
        val selection = importSelection(uris)
        if (selection == ImportSelection.Nothing) return
        if (repository.isDatabaseFailed()) {
            Log.w(TAG, "Picked photos arrived while the database is FAILED; not importing them")
            return
        }
        when (selection) {
            is ImportSelection.ImportDirectly -> saveOneReceipt(listOf(selection.uri), ReceiptSource.IMPORT)
            is ImportSelection.Ask -> pendingImport.value = selection.uris
            ImportSelection.Nothing -> Unit
        }
    }

    /** "Combine into one receipt": one receipt whose pages are the photos in tap order (all or nothing). */
    fun onCombineChosen() {
        val uris = takePendingImport() ?: return
        saveOneReceipt(uris, ReceiptSource.IMPORT)
    }

    /**
     * "Import as N receipts": one receipt per photo, one after another in tap order. Each photo succeeds or fails
     * on its own; when some fail, one message says how many were imported.
     */
    fun onImportSeparatelyChosen() {
        val uris = takePendingImport() ?: return
        saveSeparately(uris)
    }

    /** "Cancel" or Back on the question: the selection is dropped and nothing is read. */
    fun onImportChoiceDismissed() {
        pendingImport.value = null
    }

    /** The receipt screen closed because its receipt is now in the trash: "Moved to trash", once. */
    fun onMovedToTrash() {
        messageChannel.trySend(HomeMessage.MovedToTrash)
    }

    /**
     * The receipt [uuid] was opened (its screen was actually added to the back stack): its "New" mark goes away.
     */
    fun onReceiptOpened(uuid: String) {
        setNewMarks(newMarks.value.remove(uuid))
    }

    /**
     * The receipt [uuid] was restored from the trash (by a trash row's Restore or on its own screen): it becomes the
     * new batch. The list does not scroll to it. Main thread only (it writes saved state).
     */
    fun onRestoredFromTrash(uuid: String) {
        setNewMarks(newMarks.value.replace(listOf(uuid)))
    }

    /**
     * The user changed the date of receipt [uuid] to [date] (null: emptied it): the list scrolls to its new place. In
     * "Last added" it stays where it is.
     */
    fun onDateCorrected(uuid: String, date: LocalDate?) {
        if (uuid !in lastAdded.value) scrollTarget.value = ScrollTarget(uuid, CorrectedDate(date))
    }

    /** The list scrolled to [uuid]. Clears the target only if it is still [uuid] (a newer save keeps its own). */
    fun onScrolledToReceipt(uuid: String) {
        scrollTarget.update { if (it?.uuid == uuid) null else it }
    }

    private fun takePendingImport(): List<Uri>? {
        val uris = pendingImport.value ?: return null
        pendingImport.value = null
        if (repository.isDatabaseFailed()) {
            Log.w(TAG, "The database is FAILED; not importing the picked photos")
            return null
        }
        return uris
    }

    /** One receipt from [uris] (a scan, one photo, or "Combine"), saved in the application scope. */
    private fun saveOneReceipt(uris: List<Uri>, source: String) {
        savesInProgress.update { it + 1 }
        saveScope.launch {
            try {
                val uuid = repository.createReceipt(uris, source)
                arrived(listOf(uuid))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Could not save the receipt ($source)", e)
                failureMessage(e, source)?.let { messageChannel.trySend(it) }
            } finally {
                savesInProgress.update { it - 1 }
            }
        }
    }

    /**
     * "Import as N receipts": N saves of one photo each, one after another in tap order, with the progress bar on
     * until the last one finishes. The list scrolls to the first created receipt once, after the last photo.
     * Once the database is FAILED the remaining photos are not attempted (the error screen replaces everything).
     */
    private fun saveSeparately(uris: List<Uri>) {
        savesInProgress.update { it + 1 }
        saveScope.launch {
            try {
                val created = mutableListOf<String>()
                for ((index, uri) in uris.withIndex()) {
                    if (repository.isDatabaseFailed()) {
                        Log.w(TAG, "The database is FAILED; skipping the remaining ${uris.size - index} photos")
                        return@launch
                    }
                    try {
                        created += repository.createReceipt(listOf(uri), ReceiptSource.IMPORT)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Could not import photo ${index + 1} of ${uris.size}", e)
                    }
                }
                arrived(created)
                if (created.size < uris.size && !repository.isDatabaseFailed()) {
                    messageChannel.trySend(HomeMessage.ImportedSome(imported = created.size, total = uris.size))
                }
            } finally {
                savesInProgress.update { it - 1 }
            }
        }
    }

    /**
     * A save ended having created [created] (in tap order): the list scrolls to the first one and they become the
     * batch and "Last added", together and on the main thread, because [SavedStateHandle.set] must run there. Nothing
     * created: neither changes.
     */
    private suspend fun arrived(created: List<String>) {
        if (created.isEmpty()) return
        withContext(Dispatchers.Main) {
            setNewMarks(newMarks.value.replace(created))
            savedStateHandle[KEY_LAST_ADDED] = ArrayList(created)
            lastAdded.value = created.toList()
            scrollTarget.value = ScrollTarget(created.first())
        }
    }

    private fun setNewMarks(marks: NewMarks) {
        if (marks == newMarks.value) return
        savedStateHandle[KEY_NEW_MARKS] = ArrayList(marks.uuids)
        newMarks.value = marks
    }

    private fun setBlockingProblem(problem: HomeBlockingProblem?) {
        savedStateHandle[KEY_BLOCKING_PROBLEM] = problem?.name
        blockingProblem.value = problem
    }

    /** The message for a failed save of one receipt, or null when the database is FAILED (its screen shows). */
    private fun failureMessage(e: Exception, source: String): HomeMessage? = when {
        e is DatabaseFailedException || repository.isDatabaseFailed() -> null
        source == ReceiptSource.SCAN -> HomeMessage.SaveFailed
        e is UnsupportedImageException -> HomeMessage.ImportUnsupported
        else -> HomeMessage.ImportFailed
    }

    private fun ReceiptListItem.toRow(reading: ReadingState): ReceiptRow {
        val shown = values.shown()
        return ReceiptRow(
            id = id,
            uuid = uuid,
            addedAtMillis = addedAt,
            pageCount = pageCount,
            values = shown,
            status = rowStatus(shown, reading),
            isRead = pendingCount == 0 && values.isExtracted,
            note = note,
            thumbnail = thumbnailFileName?.let { receiptFiles.pageFileOrNull(uuid, it, TAG, id) },
        )
    }

    /** Where the list scrolls to; a [date] means only once the row has it. */
    private data class ScrollTarget(val uuid: String, val date: CorrectedDate? = null)

    private sealed interface ListState {
        data object Loading : ListState
        data class Loaded(val rows: List<ReceiptRow>, val readingNotice: ReadingState?) : ListState
        data object Failed : ListState
    }

    companion object {
        private const val TAG = "HomeViewModel"
        private const val LIST_LOAD_TAG = "HomeListLoad"
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Saved-state key of the "New" marks' batch: the uuids of the latest arrival. */
        internal const val KEY_NEW_MARKS = "new_marks"

        /** Saved-state key of "Last added": the uuids of the latest save. */
        internal const val KEY_LAST_ADDED = "last_added"

        /** Saved-state key of the blocking problem (a [HomeBlockingProblem] name). */
        internal const val KEY_BLOCKING_PROBLEM = "blocking_problem"

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                HomeViewModel(
                    repository = container.receiptRepository,
                    receiptFiles = container.receiptFiles,
                    preferences = container.preferences,
                    saveScope = container.appScope,
                    onListLoadFailed = container::markDatabaseFailed,
                    reading = container.pageRecognition.state,
                    savedStateHandle = createSavedStateHandle(),
                )
            }
        }
    }
}
