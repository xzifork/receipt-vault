package com.receiptvault.app.ui.detail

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
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.ReceiptWithPages
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One page of the receipt screen. */
@Immutable
data class DetailPage(
    /** Stable pager key. */
    val key: String,
    /** The page's image file, or null when it cannot be shown (missing file or invalid stored name). */
    val file: File?,
)

/** One time line under the receipt's page, for example "Photo taken 3 Nov 2026, 18:22". */
@Immutable
data class TimeLine(val kind: Kind, val millis: Long) {
    enum class Kind {
        /** "Scanned <captured_at>". */
        SCANNED,

        /** "Photo taken <captured_at>": an imported photo's own capture time. */
        PHOTO_TAKEN,

        /** "Imported <added_at>". */
        IMPORTED,
    }
}

/**
 * The time lines a receipt shows. The only place that decides them (the screen never compares timestamps):
 * - a scan: "Scanned <captured_at>";
 * - an import whose `captured_at != added_at`: "Photo taken <captured_at>" and "Imported <added_at>";
 * - an import whose `captured_at == added_at`: only "Imported <added_at>", because that means no photo time was
 *   found (the import time was used).
 */
fun receiptTimeLines(source: String, capturedAtMillis: Long, addedAtMillis: Long): List<TimeLine> = when {
    source != ReceiptSource.IMPORT -> listOf(TimeLine(TimeLine.Kind.SCANNED, capturedAtMillis))
    capturedAtMillis != addedAtMillis -> listOf(
        TimeLine(TimeLine.Kind.PHOTO_TAKEN, capturedAtMillis),
        TimeLine(TimeLine.Kind.IMPORTED, addedAtMillis),
    )
    else -> listOf(TimeLine(TimeLine.Kind.IMPORTED, addedAtMillis))
}

/** A receipt, ready to display. */
@Immutable
data class ReceiptDetail(
    val id: Long,
    /** One of the [ReceiptSource] constants. */
    val source: String,
    val capturedAtMillis: Long,
    val addedAtMillis: Long,
    /** What the screen shows under the page, from [receiptTimeLines]. */
    val timeLines: List<TimeLine>,
    val note: String?,
    /** The pages in page order; never empty (one placeholder page when the receipt has no stored pages). */
    val pages: List<DetailPage>,
    /** The number of stored pages (0 when the receipt has none), for the delete question. */
    val storedPageCount: Int,
)

/** What the receipt screen shows. */
sealed interface DetailContent {
    /** Before Room's first answer: an empty background. Also kept after a failed query (the error screen shows). */
    data object Loading : DetailContent

    data class Loaded(val receipt: ReceiptDetail) : DetailContent

    /** Room answered that the row does not exist (deleted, or a stale id after process death): the screen closes. */
    data object NotFound : DetailContent
}

/**
 * The receipt screen's logic, scoped to its navigation entry (cleared when the screen leaves the back stack).
 *
 * - The screen closes only when Room reports that the row does not exist ([DetailContent.NotFound]), never on the
 *   initial [DetailContent.Loading] or on a query failure. A failing query calls [onLoadFailed], which sets the
 *   database status to FAILED, so the database-error screen replaces everything.
 * - Note and delete writes run in [writeScope] (application scope), so leaving the screen never cancels them;
 *   their outcome updates this view model's state directly (no one-shot event a rotation could lose).
 * - Whether a dialog is open, and the typed note draft, are kept in [savedStateHandle], so they survive rotation
 *   and process death. Whether a write is running, and whether it failed, live in memory only (a write cannot
 *   survive process death).
 *
 * All functions are called on the main thread.
 */
class ReceiptDetailViewModel(
    private val receiptId: Long,
    private val repository: ReceiptRepository,
    private val receiptFiles: ReceiptFiles,
    private val savedStateHandle: SavedStateHandle,
    private val writeScope: CoroutineScope,
    private val onLoadFailed: () -> Unit,
) : ViewModel() {

    val content: StateFlow<DetailContent> = repository.observeReceipt(receiptId)
        .map { row -> if (row == null) DetailContent.NotFound else DetailContent.Loaded(row.toDetail()) }
        .flowOn(Dispatchers.IO)
        .catch { e ->
            Log.e(LOAD_TAG, "Receipt query failed after the database opened; showing the database-error screen", e)
            // Emits nothing: the state stays Loading, so the screen is never closed because of a failure.
            onLoadFailed()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DetailContent.Loading)

    // Snapshot state (not a StateFlow), so the note text field reads and writes its text synchronously.
    private var noteDialogOpenState by mutableStateOf(savedStateHandle.get<Boolean>(KEY_NOTE_DIALOG_OPEN) ?: false)
    private var noteDraftState by mutableStateOf(savedStateHandle.get<String>(KEY_NOTE_DRAFT) ?: "")
    private var deleteDialogOpenState by mutableStateOf(savedStateHandle.get<Boolean>(KEY_DELETE_DIALOG_OPEN) ?: false)

    /** Whether the note dialog is open. Saved state. */
    var isNoteDialogOpen: Boolean
        get() = noteDialogOpenState
        private set(value) {
            noteDialogOpenState = value
            savedStateHandle[KEY_NOTE_DIALOG_OPEN] = value
        }

    /** The text in the note dialog, updated on every keystroke. Saved state. */
    var noteDraft: String
        get() = noteDraftState
        private set(value) {
            noteDraftState = value
            savedStateHandle[KEY_NOTE_DRAFT] = value
        }

    /** Whether the delete question is open. Saved state. */
    var isDeleteDialogOpen: Boolean
        get() = deleteDialogOpenState
        private set(value) {
            deleteDialogOpenState = value
            savedStateHandle[KEY_DELETE_DIALOG_OPEN] = value
        }

    /** A note write is running: the dialog's buttons and Back are disabled. */
    var isNoteSaving: Boolean by mutableStateOf(false)
        private set

    /** The last note write failed: the dialog stays open with the draft and shows an error. */
    var noteSaveFailed: Boolean by mutableStateOf(false)
        private set

    /** A delete is running (or finished and the screen is about to close): the delete button is disabled. */
    var isDeleting: Boolean by mutableStateOf(false)
        private set

    /** The last delete failed: the screen shows a message once, then calls [onDeleteFailedShown]. */
    var deleteFailed: Boolean by mutableStateOf(false)
        private set

    /** "Add note" / "Edit note": opens the dialog with the current note. */
    fun onEditNoteClick() {
        val receipt = (content.value as? DetailContent.Loaded)?.receipt ?: return
        if (isNoteDialogOpen) return
        noteDraft = receipt.note.orEmpty()
        noteSaveFailed = false
        isNoteDialogOpen = true
    }

    fun onNoteDraftChange(text: String) {
        if (!isNoteDialogOpen || isNoteSaving) return
        noteDraft = text
        noteSaveFailed = false
    }

    /** Cancel or Back: closes the dialog and discards the draft. Ignored while a write is running. */
    fun onNoteCancel() {
        if (isNoteSaving) return
        isNoteDialogOpen = false
        noteDraft = ""
        noteSaveFailed = false
    }

    /**
     * Save: stores the draft (trimmed; blank removes the note). The dialog stays open until the write finished:
     * on success it closes; on failure it stays open with the draft and shows an error. If the receipt no longer
     * exists (0 rows), the dialog closes and the screen closes through [DetailContent.NotFound].
     */
    fun onNoteSave() {
        if (!isNoteDialogOpen || isNoteSaving) return
        val text = noteDraft
        isNoteSaving = true
        noteSaveFailed = false
        viewModelScope.launch {
            val saved = runInWriteScope("Could not save the note") { repository.updateNote(receiptId, text) }
            isNoteSaving = false
            if (saved != null) {
                isNoteDialogOpen = false
                noteDraft = ""
            } else {
                noteSaveFailed = true
            }
        }
    }

    /** The trash-can button: asks first. */
    fun onDeleteClick() {
        if (isDeleting) return
        isDeleteDialogOpen = true
    }

    fun onDeleteDismiss() {
        isDeleteDialogOpen = false
    }

    /**
     * "Delete" in the question: deletes the receipt in the application scope. On success the receipt flow reports
     * [DetailContent.NotFound] and the screen closes; on failure a message is shown and the receipt stays.
     */
    fun onDeleteConfirm() {
        isDeleteDialogOpen = false
        if (isDeleting) return
        isDeleting = true
        deleteFailed = false
        viewModelScope.launch {
            val deleted = runInWriteScope("Could not delete the receipt") { repository.deleteReceipt(receiptId) }
            if (deleted == null) {
                isDeleting = false
                deleteFailed = true
            }
        }
    }

    fun onDeleteFailedShown() {
        deleteFailed = false
    }

    /**
     * Runs [block] in the application scope, so leaving the screen never cancels the write, and waits for it here.
     * Returns its result, or null if it failed. If this view model is cleared meanwhile, the outcome is dropped.
     */
    private suspend fun <T : Any> runInWriteScope(failureMessage: String, block: suspend () -> T): T? =
        writeScope.async {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, failureMessage, e)
                null
            }
        }.await()

    private fun ReceiptWithPages.toDetail(): ReceiptDetail {
        // @Relation does not guarantee an order.
        val stored = pages.sortedBy { it.pageIndex }
        val shown = if (stored.isEmpty()) {
            listOf(DetailPage(key = "no-pages", file = null))
        } else {
            stored.map { page ->
                DetailPage(
                    key = "${page.pageIndex}/${page.fileName}",
                    file = pageFileOrNull(receipt.uuid, page.fileName),
                )
            }
        }
        return ReceiptDetail(
            id = receipt.id,
            source = receipt.source,
            capturedAtMillis = receipt.capturedAt,
            addedAtMillis = receipt.addedAt,
            timeLines = receiptTimeLines(receipt.source, receipt.capturedAt, receipt.addedAt),
            note = receipt.note,
            pages = shown,
            storedPageCount = stored.size,
        )
    }

    /** The page's file if its stored name is valid and the file exists; otherwise null ("can't be shown"). */
    private fun pageFileOrNull(uuid: String, fileName: String): File? =
        try {
            receiptFiles.pageFile(uuid, fileName).takeIf { it.isFile }
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Invalid page file name in receipt $receiptId", e)
            null
        } catch (e: IOException) {
            // canonicalFile can fail on a broken filesystem; that is a page that cannot be shown, not a failed database.
            Log.w(TAG, "Could not resolve a page file in receipt $receiptId", e)
            null
        }

    companion object {
        private const val TAG = "ReceiptDetailViewModel"
        private const val LOAD_TAG = "ReceiptDetailLoad"
        private const val STOP_TIMEOUT_MS = 5_000L

        internal const val KEY_NOTE_DIALOG_OPEN = "note_dialog_open"
        internal const val KEY_NOTE_DRAFT = "note_draft"
        internal const val KEY_DELETE_DIALOG_OPEN = "delete_dialog_open"

        fun factory(container: AppContainer, receiptId: Long): ViewModelProvider.Factory = factory(
            receiptId = receiptId,
            repository = container.receiptRepository,
            receiptFiles = container.receiptFiles,
            writeScope = container.appScope,
            onLoadFailed = container::markDatabaseFailed,
        )

        /** The SavedStateHandle comes from the navigation entry (its saveable state), so it survives process death. */
        fun factory(
            receiptId: Long,
            repository: ReceiptRepository,
            receiptFiles: ReceiptFiles,
            writeScope: CoroutineScope,
            onLoadFailed: () -> Unit,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ReceiptDetailViewModel(
                    receiptId = receiptId,
                    repository = repository,
                    receiptFiles = receiptFiles,
                    savedStateHandle = createSavedStateHandle(),
                    writeScope = writeScope,
                    onLoadFailed = onLoadFailed,
                )
            }
        }
    }
}
