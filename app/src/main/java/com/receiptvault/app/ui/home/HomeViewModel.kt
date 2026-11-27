package com.receiptvault.app.ui.home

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
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptListItem
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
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
)

/** One-shot messages, shown as a snackbar. */
enum class HomeMessage(@param:StringRes val text: Int) {
    SCANNER_UNAVAILABLE(R.string.scan_unavailable),
    SAVE_FAILED(R.string.save_failed),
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

    /** True from a Scan tap that starts the scanner until its result (or failure) arrives. */
    private var scannerLaunchInProgress = false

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
        combine(receipts, savesInProgress, scanHintVisible) { list, saves, hint ->
            HomeUiState(
                receipts = (list as? ListState.Loaded)?.rows,
                isSaving = saves > 0,
                showScanHint = hint,
                loadFailed = list is ListState.Failed,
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
        messageChannel.trySend(HomeMessage.SCANNER_UNAVAILABLE)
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
        savesInProgress.update { it + 1 }
        saveScope.launch {
            try {
                repository.createReceipt(pageUris, ReceiptSource.SCAN)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Could not save the receipt", e)
                messageChannel.trySend(HomeMessage.SAVE_FAILED)
            } finally {
                savesInProgress.update { it - 1 }
            }
        }
    }

    private fun ReceiptListItem.toRow(): ReceiptRow = ReceiptRow(
        id = id,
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
