package com.receiptvault.app.ui.home

import android.content.res.Resources
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.receiptvault.app.AppContainer
import com.receiptvault.app.R
import com.receiptvault.app.data.AppPreferences
import com.receiptvault.app.data.DatabaseFailedException
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptListItem
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.UnsupportedImageException
import java.io.File
import java.io.IOException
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One row of the home list, ready to display. */
@Immutable
data class ReceiptRow(
    val id: Long,
    /** The receipt's permanent identity, so the list can scroll to a newly saved receipt. */
    val uuid: String,
    val capturedAtMillis: Long,
    val pageCount: Int,
    /** First page's image file, decoded on the fly for the thumbnail; null if there is none. */
    val thumbnail: File?,
    /** The user's note, or null when there is none. */
    val note: String? = null,
)

data class HomeUiState(
    /** Null while the list is loading. */
    val receipts: List<ReceiptRow>? = null,
    val isSaving: Boolean = false,
    val showScanHint: Boolean = false,
    /** The list could not be read from the database. */
    val loadFailed: Boolean = false,
    /** Several photos were picked: the "Combine / Import as N" question is shown for this many; null: no question. */
    val importChoiceCount: Int? = null,
    /** A newly saved receipt the list scrolls to once its row is there; null: nothing to scroll to. */
    val scrollToReceiptUuid: String? = null,
)

/** One-shot messages, shown as a snackbar. */
sealed interface HomeMessage {
    /** A message with fixed text. */
    sealed class Fixed(@param:StringRes val text: Int) : HomeMessage

    data object ScannerUnavailable : Fixed(R.string.scan_unavailable)

    /** A scan could not be saved. */
    data object SaveFailed : Fixed(R.string.save_failed)

    /** One photo or "Combine": a photo is not JPEG, PNG, WebP or HEIC (detected from its bytes); nothing imported. */
    data object ImportUnsupported : Fixed(R.string.import_unsupported)

    /** One photo or "Combine": any other failure (unreadable, revoked read grant, unreadable header, storage full). */
    data object ImportFailed : Fixed(R.string.import_failed)

    /** No app can show a photo picker. */
    data object PickerUnavailable : Fixed(R.string.import_picker_unavailable)

    /**
     * A receipt was moved to the trash (Room reported it there, so the receipt screen closed). No action button: there
     * is no Undo, the trash is the way back (owner decision, docs/plans/step-3c-trash.md, Q1).
     */
    data object MovedToTrash : Fixed(R.string.moved_to_trash)

    /** "Import as N receipts": only [imported] of [total] photos became receipts. */
    data class ImportedSome(val imported: Int, val total: Int) : HomeMessage
}

/** The text of [message] as the snackbar shows it. */
fun HomeMessage.text(resources: Resources): String = when (this) {
    is HomeMessage.Fixed -> resources.getString(text)
    is HomeMessage.ImportedSome -> resources.getQuantityString(R.plurals.import_partial, total, imported, total)
}

/**
 * Home screen logic. Saves run in [saveScope] (application scope, not viewModelScope), so leaving the screen
 * never cancels a save. All functions are called on the main thread.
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
) : ViewModel() {

    private val savesInProgress = MutableStateFlow(0)
    private val scanHintVisible = MutableStateFlow(false)
    private val messageChannel = Channel<HomeMessage>(Channel.BUFFERED)

    /**
     * Several picked photos (in tap order) waiting for the "Combine / Import as N" answer. Kept in memory only:
     * the picker's read grant cannot be relied on after process death, so a selection is never kept across it
     * (docs/plans/step-3a-gallery-import.md, section 3, risk R6). Survives rotation (this view model is
     * activity-scoped).
     */
    private val pendingImport = MutableStateFlow<List<Uri>?>(null)

    /** The receipt the list scrolls to next; cleared only by [onScrolledToReceipt] or replaced by a newer save. */
    private val scrollTarget = MutableStateFlow<String?>(null)

    /** True from a Scan tap that starts the scanner until its result (or failure) arrives. */
    private var scannerLaunchInProgress = false

    /** True from an Import tap that opens the picker until its result (or a launch failure) arrives. */
    private var pickerLaunchInProgress = false

    /** One-shot messages for the UI; each is delivered once. */
    val messages: Flow<HomeMessage> = messageChannel.receiveAsFlow()

    private val receipts: Flow<ListState> = repository.observeReceiptList()
        .map<List<ReceiptListItem>, ListState> { items -> ListState.Loaded(items.map { it.toRow() }) }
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

    val uiState: StateFlow<HomeUiState> =
        combine(receipts, savesInProgress, scanHintVisible, pendingImport, scrollTarget) { list, saves, hint, pending, scroll ->
            HomeUiState(
                receipts = (list as? ListState.Loaded)?.rows,
                isSaving = saves > 0,
                showScanHint = hint,
                loadFailed = list is ListState.Failed,
                importChoiceCount = pending?.size,
                scrollToReceiptUuid = scroll,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), HomeUiState())

    /**
     * Scan tapped. Returns true when the caller should start the scanner now. Taps are ignored while a launch
     * is in progress or the scanner is open. The first tap ever shows the one-time hint instead.
     */
    fun onScanClick(): Boolean {
        if (scannerLaunchInProgress || scanHintVisible.value) return false
        if (!preferences.scanHintShown) {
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

    fun onScannerUnavailable() {
        scannerLaunchInProgress = false
        messageChannel.trySend(HomeMessage.ScannerUnavailable)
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

    /** The picker could not be opened (no app can show one): a message, and Import works again. */
    fun onPickerUnavailable() {
        pickerLaunchInProgress = false
        messageChannel.trySend(HomeMessage.PickerUnavailable)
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

    /** The list scrolled to [uuid]. Clears the target only if it is still [uuid] (a newer save keeps its own). */
    fun onScrolledToReceipt(uuid: String) {
        scrollTarget.compareAndSet(uuid, null)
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
                scrollTarget.value = repository.createReceipt(uris, source)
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
                created.firstOrNull()?.let { scrollTarget.value = it }
                if (created.size < uris.size && !repository.isDatabaseFailed()) {
                    messageChannel.trySend(HomeMessage.ImportedSome(imported = created.size, total = uris.size))
                }
            } finally {
                savesInProgress.update { it - 1 }
            }
        }
    }

    /** The message for a failed save of one receipt, or null when the database is FAILED (its screen shows). */
    private fun failureMessage(e: Exception, source: String): HomeMessage? = when {
        e is DatabaseFailedException || repository.isDatabaseFailed() -> null
        source == ReceiptSource.SCAN -> HomeMessage.SaveFailed
        e is UnsupportedImageException -> HomeMessage.ImportUnsupported
        else -> HomeMessage.ImportFailed
    }

    private fun ReceiptListItem.toRow(): ReceiptRow = ReceiptRow(
        id = id,
        uuid = uuid,
        capturedAtMillis = capturedAt,
        pageCount = pageCount,
        note = note,
        thumbnail = thumbnailFileName?.let { name ->
            try {
                receiptFiles.pageFile(uuid, name)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Invalid page file name for receipt $id", e)
                null
            } catch (e: IOException) {
                Log.w(TAG, "Could not resolve the thumbnail of receipt $id", e)
                null
            }
        },
    )

    private sealed interface ListState {
        data object Loading : ListState
        data class Loaded(val rows: List<ReceiptRow>) : ListState
        data object Failed : ListState
    }

    companion object {
        private const val TAG = "HomeViewModel"
        private const val LIST_LOAD_TAG = "HomeListLoad"
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                HomeViewModel(
                    repository = container.receiptRepository,
                    receiptFiles = container.receiptFiles,
                    preferences = container.preferences,
                    saveScope = container.appScope,
                    onListLoadFailed = container::markDatabaseFailed,
                )
            }
        }
    }
}
