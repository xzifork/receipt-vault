package com.receiptvault.app.ui.trash

import android.content.res.Resources
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.receiptvault.app.AppContainer
import com.receiptvault.app.R
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.TrashListItem
import com.receiptvault.app.data.TrashRetention
import com.receiptvault.app.data.TrashedRef
import java.io.File
import java.io.IOException
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One row of the trash, ready to display. */
@Immutable
data class TrashRow(
    val id: Long,
    val capturedAtMillis: Long,
    val pageCount: Int,
    /** First page's image file, decoded on the fly for the thumbnail; null if there is none. */
    val thumbnail: File?,
    val note: String?,
    /** `deleted_at`: what "Empty trash" passes on, so a receipt changed meanwhile is skipped. */
    val deletedAtMillis: Long,
    /** From [TrashRetention.daysLeft]; 0 means "deleting soon". */
    val daysLeft: Int,
    /** The receipt's permanent identity, so a restore can mark it "New" in the list (F1). UI model only. */
    val uuid: String,
)

/** How urgent a trash row's days left look (docs/plans/step-4b-ui-polish.md, section 2.3). */
enum class TrashUrgency {
    /** 4 days or more: the number in ink. */
    NORMAL,

    /** 3 to 1 days: the number in red. */
    URGENT,

    /** The 30 days are over (0): a red warning and "Deleting soon". */
    DELETING_SOON,
}

/** The urgency for [daysLeft] (from [TrashRetention.daysLeft], 0…30). */
fun trashUrgency(daysLeft: Int): TrashUrgency = when {
    daysLeft <= 0 -> TrashUrgency.DELETING_SOON
    daysLeft <= URGENT_DAYS -> TrashUrgency.URGENT
    else -> TrashUrgency.NORMAL
}

private const val URGENT_DAYS = 3

/** One-shot messages of the trash screen, shown as a snackbar. */
sealed interface TrashMessage {
    data object Restored : TrashMessage

    /** Restore found the receipt already deleted permanently (for example by the 30-day rule). */
    data object AlreadyDeleted : TrashMessage

    data object RestoreFailed : TrashMessage

    /** "Empty trash": [count] receipts could not be deleted; they stay in the trash. */
    data class EmptyFailed(val count: Int) : TrashMessage
}

/** The text of [message] as the snackbar shows it. */
fun TrashMessage.text(resources: Resources): String = when (this) {
    TrashMessage.Restored -> resources.getString(R.string.receipt_restored)
    TrashMessage.AlreadyDeleted -> resources.getString(R.string.receipt_already_deleted)
    TrashMessage.RestoreFailed -> resources.getString(R.string.restore_failed)
    is TrashMessage.EmptyFailed -> resources.getQuantityString(R.plurals.empty_trash_failed, count, count)
}

/**
 * The trash screen's logic, scoped to its navigation entry (docs/plans/step-3c-trash.md, section 6.4).
 *
 * - [rows] follows Room: most recently moved to the trash first, with the days left read from [clock] at each update.
 *   A failing query calls [onLoadFailed] (the database-error screen replaces everything).
 * - Restores and "Empty trash" run in [writeScope] (application scope), so leaving the screen never cancels them.
 * - Whether the "Empty trash" question is open is kept in [savedStateHandle].
 *
 * All functions are called on the main thread.
 */
class TrashViewModel(
    private val repository: ReceiptRepository,
    private val receiptFiles: ReceiptFiles,
    private val clock: Clock,
    private val savedStateHandle: SavedStateHandle,
    private val writeScope: CoroutineScope,
    private val onLoadFailed: () -> Unit,
) : ViewModel() {

    /**
     * The uuid of every receipt this screen has shown, by id, so a Restore tapped on a row that has just left (for
     * example restored on its own screen a moment earlier) still reports which receipt came back.
     */
    private val shownUuids = ConcurrentHashMap<Long, String>()

    /** The rows, or null while loading (and after a failed query). */
    val rows: StateFlow<List<TrashRow>?> = repository.observeTrash()
        .map<List<TrashListItem>, List<TrashRow>?> { items ->
            val now = clock.millis()
            items.map { item -> item.toRow(now).also { shownUuids[it.id] = it.uuid } }
        }
        .flowOn(Dispatchers.IO)
        .catch { e ->
            Log.e(LOAD_TAG, "Trash query failed after the database opened; showing the database-error screen", e)
            onLoadFailed()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private val messageChannel = Channel<TrashMessage>(Channel.BUFFERED)

    /** One-shot messages for the UI; each is delivered once. */
    val messages: Flow<TrashMessage> = messageChannel.receiveAsFlow()

    /** Rows whose restore is running: their Restore buttons are disabled. */
    var restoringIds: Set<Long> by mutableStateOf(emptySet())
        private set

    /** "Empty trash" is running: its action and the Restore buttons are disabled. */
    var isEmptying: Boolean by mutableStateOf(false)
        private set

    private var emptyDialogOpenState by mutableStateOf(savedStateHandle.get<Boolean>(KEY_EMPTY_TRASH_DIALOG_OPEN) ?: false)

    /** Whether the "Empty trash" question is open. Saved state. */
    var isEmptyTrashDialogOpen: Boolean
        get() = emptyDialogOpenState
        private set(value) {
            emptyDialogOpenState = value
            savedStateHandle[KEY_EMPTY_TRASH_DIALOG_OPEN] = value
        }

    /**
     * A row's Restore: puts the receipt back in the list, then says what happened. When it is back (restored now, or
     * already), [onRestored] gets its uuid on the main thread, from within the application-scope write, so the list's
     * "New" mark (F1) is set even when this screen was left before the result arrived.
     */
    fun onRestore(id: Long, onRestored: (uuid: String) -> Unit = {}) {
        if (id in restoringIds || isEmptying) return
        val uuid = shownUuids[id]
        restoringIds = restoringIds + id
        viewModelScope.launch {
            val result = runInWriteScope(
                failureMessage = "Could not restore receipt $id",
                block = { repository.restoreFromTrash(id) },
                afterSuccess = { result ->
                    val back = result == ReceiptRepository.RestoreResult.RESTORED ||
                        result == ReceiptRepository.RestoreResult.ALREADY_RESTORED
                    // SavedStateHandle.set is @MainThread; this block runs on the write scope's IO threads.
                    if (back && uuid != null) withContext(Dispatchers.Main) { onRestored(uuid) }
                },
            )
            restoringIds = restoringIds - id
            messageChannel.trySend(
                when (result) {
                    ReceiptRepository.RestoreResult.RESTORED,
                    ReceiptRepository.RestoreResult.ALREADY_RESTORED,
                    -> TrashMessage.Restored
                    ReceiptRepository.RestoreResult.GONE -> TrashMessage.AlreadyDeleted
                    null -> TrashMessage.RestoreFailed
                },
            )
        }
    }

    /** A receipt opened from the trash was restored there: "Receipt restored", once. */
    fun onReceiptRestoredElsewhere() {
        messageChannel.trySend(TrashMessage.Restored)
    }

    /** "Empty trash": asks first. */
    fun onEmptyTrashClick() {
        if (rows.value.isNullOrEmpty() || isEmptying) return
        isEmptyTrashDialogOpen = true
    }

    fun onEmptyTrashDismiss() {
        isEmptyTrashDialogOpen = false
    }

    /**
     * "Empty trash" in the question: deletes permanently exactly the rows this screen shows, each only if it is
     * still in the trash with the `deleted_at` shown (docs/plans/step-3c-trash.md, section 4.4). A receipt moved to
     * the trash after the screen loaded is not included; one restored meanwhile is skipped. When some fail, a message
     * says how many; they stay in the trash.
     */
    fun onEmptyTrashConfirm() {
        isEmptyTrashDialogOpen = false
        if (isEmptying) return
        val shown = rows.value.orEmpty()
        if (shown.isEmpty()) return
        isEmptying = true
        viewModelScope.launch {
            val result = runInWriteScope("Could not empty the trash") {
                repository.deletePermanently(shown.map { TrashedRef(it.id, it.deletedAtMillis) })
            }
            isEmptying = false
            val failed = result?.failed ?: shown.size
            if (failed > 0 && !repository.isDatabaseFailed()) messageChannel.trySend(TrashMessage.EmptyFailed(failed))
        }
    }

    /**
     * Runs [block] in the application scope, so leaving the screen never cancels the write, and waits for it here.
     * Returns its result, or null if it failed. If this view model is cleared meanwhile, the outcome is dropped.
     * [afterSuccess] then runs with the result in the same application-scope block; it is outside [block]'s failure
     * handling, so a failure in it is only logged and never turns a successful write into a failed one.
     */
    private suspend fun <T : Any> runInWriteScope(
        failureMessage: String,
        afterSuccess: suspend (T) -> Unit = {},
        block: suspend () -> T,
    ): T? =
        writeScope.async {
            val result = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, failureMessage, e)
                null
            }
            if (result != null) {
                try {
                    afterSuccess(result)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "A callback after a successful write failed", e)
                }
            }
            result
        }.await()

    private fun TrashListItem.toRow(now: Long): TrashRow = TrashRow(
        id = id,
        capturedAtMillis = capturedAt,
        pageCount = pageCount,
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
        note = note,
        deletedAtMillis = deletedAt,
        daysLeft = TrashRetention.daysLeft(deletedAt, now),
        uuid = uuid,
    )

    companion object {
        private const val TAG = "TrashViewModel"
        private const val LOAD_TAG = "TrashLoad"
        private const val STOP_TIMEOUT_MS = 5_000L

        internal const val KEY_EMPTY_TRASH_DIALOG_OPEN = "empty_trash_dialog_open"

        fun factory(container: AppContainer): ViewModelProvider.Factory = factory(
            repository = container.receiptRepository,
            receiptFiles = container.receiptFiles,
            clock = container.clock,
            writeScope = container.appScope,
            onLoadFailed = container::markDatabaseFailed,
        )

        /** The SavedStateHandle comes from the navigation entry (its saveable state), so it survives process death. */
        fun factory(
            repository: ReceiptRepository,
            receiptFiles: ReceiptFiles,
            clock: Clock,
            writeScope: CoroutineScope,
            onLoadFailed: () -> Unit,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                TrashViewModel(
                    repository = repository,
                    receiptFiles = receiptFiles,
                    clock = clock,
                    savedStateHandle = createSavedStateHandle(),
                    writeScope = writeScope,
                    onLoadFailed = onLoadFailed,
                )
            }
        }
    }
}
