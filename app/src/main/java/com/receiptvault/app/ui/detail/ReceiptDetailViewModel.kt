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
import androidx.savedstate.SavedState
import androidx.savedstate.serialization.decodeFromSavedState
import androidx.savedstate.serialization.encodeToSavedState
import com.receiptvault.app.AppContainer
import com.receiptvault.app.data.GalleryPage
import com.receiptvault.app.data.GallerySaveResult
import com.receiptvault.app.data.OcrStatus
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptPageEntity
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.ReceiptWithPages
import com.receiptvault.app.data.ShownCurrency
import com.receiptvault.app.data.TrashRetention
import com.receiptvault.app.data.TrashedRef
import com.receiptvault.app.data.extraction.Region
import com.receiptvault.app.ui.ReadStatus
import com.receiptvault.app.ui.ShownValues
import com.receiptvault.app.ui.pageFileOrNull
import com.receiptvault.app.ui.readStatus
import com.receiptvault.app.ui.runInWriteScope
import com.receiptvault.app.ui.savedState
import com.receiptvault.app.ui.shown
import java.io.File
import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One page of the receipt screen. */
@Immutable
data class DetailPage(
    /** Stable pager key. */
    val key: String,
    /** The page's image file, or null when it cannot be shown (missing file or invalid stored name). */
    val file: File?,
    /**
     * Where the page is stored (its validated path, whether or not the file exists), for Share, which checks the files
     * again when it is tapped; null when the stored name is invalid, or for the placeholder of a receipt without pages.
     */
    val storedFile: File? = file,
)

/** One time line in the receipt's expanded panel, for example "Photo taken" and "Tue, Nov 3, 2026, 6:22 PM". */
@Immutable
data class TimeLine(val kind: Kind, val millis: Long) {
    enum class Kind {
        /** "Scanned" with <captured_at>. */
        SCANNED,

        /** "Photo taken" with <captured_at>: an imported photo's own capture time. */
        PHOTO_TAKEN,

        /** "Added" with <added_at>. */
        ADDED,
    }
}

/**
 * The time lines a receipt shows. The only place that decides them (the screen never compares timestamps):
 * - a scan: "Scanned <captured_at>";
 * - an import whose `captured_at != added_at`: "Photo taken <captured_at>" and "Added <added_at>";
 * - an import whose `captured_at == added_at`: only "Added <added_at>", because that means no photo time was
 *   found (the import time was used).
 */
fun receiptTimeLines(source: String, capturedAtMillis: Long, addedAtMillis: Long): List<TimeLine> = when {
    source != ReceiptSource.IMPORT -> listOf(TimeLine(TimeLine.Kind.SCANNED, capturedAtMillis))
    capturedAtMillis != addedAtMillis -> listOf(
        TimeLine(TimeLine.Kind.PHOTO_TAKEN, capturedAtMillis),
        TimeLine(TimeLine.Kind.ADDED, addedAtMillis),
    )
    else -> listOf(TimeLine(TimeLine.Kind.ADDED, addedAtMillis))
}

/** A receipt, ready to display. */
@Immutable
data class ReceiptDetail(
    val id: Long,
    /** The receipt's permanent identity (UI model only; for the list's "New" mark). */
    val uuid: String,
    /** One of the [ReceiptSource] constants. */
    val source: String,
    val capturedAtMillis: Long,
    val addedAtMillis: Long,
    /** What the expanded panel shows, from [receiptTimeLines]. */
    val timeLines: List<TimeLine>,
    val values: ShownValues,
    /** Why a value is missing or marked, or null. */
    val status: DetailStatus?,
    val note: String?,
    /** The pages in page order; never empty (one placeholder page when the receipt has no stored pages). */
    val pages: List<DetailPage>,
    /** The number of stored pages (0 when the receipt has none), for the delete question. */
    val storedPageCount: Int,
) {
    /** Whether any page can be shown, and so shared or saved. */
    val hasImage: Boolean get() = pages.any { it.file != null }
}

/**
 * Why a value of the receipt is missing or marked.
 *
 * @param reading what unread pages wait for, while [status] is [ReadStatus.WAITING].
 * @param failedPages the numbers of the pages that could not be read, when only some could not; empty otherwise.
 * @param canReadAgain whether "Read again" is offered.
 */
@Immutable
data class DetailStatus(
    val status: ReadStatus,
    val reading: ReadingState = ReadingState.READING,
    val failedPages: List<Int> = emptyList(),
    val canReadAgain: Boolean = false,
)

/** The user changed the receipt's date to [date], or emptied it (null). */
data class CorrectedDate(val date: LocalDate?)

/** How the receipt screen was opened: from the list, or from the trash. */
enum class DetailMode {
    /** Opened from the list ([com.receiptvault.app.ui.ReceiptDetailKey]): the receipt is expected outside the trash. */
    ACTIVE,

    /** Opened from the trash ([com.receiptvault.app.ui.TrashedReceiptKey]): the receipt is expected in the trash. */
    TRASHED,
}

/** A receipt in the trash: when it was moved there, and how many days are left before it is deleted permanently. */
@Immutable
data class TrashedReceiptInfo(
    /** `deleted_at`: also the value a permanent delete from this screen must still find. */
    val movedAtMillis: Long,
    /** From [TrashRetention.daysLeft]; 0 means "deleted permanently soon". */
    val daysLeft: Int,
)

/** Why the receipt screen closes on its own. */
enum class CloseReason {
    /** The row does not exist (deleted permanently, or a stale id after process death). */
    GONE,

    /** Opened from the list, but the receipt is in the trash: the list shows "Moved to trash". */
    MOVED_TO_TRASH,

    /** Opened from the trash, but the receipt is out of it: the trash shows "Receipt restored". */
    RESTORED,
}

/** What the receipt screen shows. */
sealed interface DetailContent {
    /** Before Room's first answer: an empty background. Also kept after a failed query (the error screen shows). */
    data object Loading : DetailContent

    /** The receipt; [trash] is set exactly when the screen was opened from the trash. */
    data class Loaded(val receipt: ReceiptDetail, val trash: TrashedReceiptInfo? = null) : DetailContent

    /** Room reported a state this screen does not show: the screen closes (and says why, [reason]). */
    data class Closed(val reason: CloseReason) : DetailContent
}

/** A move to the trash, restore or permanent delete that failed; the screen shows a message once. */
enum class WriteFailure { MOVE_TO_TRASH, RESTORE, DELETE_PERMANENTLY }

/** A short message after Share, shown once. */
enum class ShareMessage {
    /** "No images to share.": no page can be read, or the receipt has no stored pages. */
    NO_IMAGES,

    /** "Couldn't open the share sheet.": starting it failed (other than no app at all). */
    FAILED,
}

/**
 * "Save 3 pages to gallery?", asked before every save: [count] is the number of pages that can be read, which the save
 * copies.
 */
@Immutable
data class SaveQuestion(val count: Int)

/** A short message after Save to gallery, shown once. */
enum class SaveMessage {
    /** "Saved to the Receipt Vault folder.": every readable page is in the gallery. */
    SAVED,

    /** "No images to save.": no page can be read. */
    NO_IMAGES,

    /** "Couldn't save to gallery. Try again.": the page check or the save failed. */
    FAILED,
}

/** The "Not enough space" dialog after Save to gallery: [bytesToFree] is how much more the pages need, when known. */
@Immutable
data class SaveNoSpace(val bytesToFree: Long?)

/** How starting the share sheet for a [SharePlan.Ready] went ([ReceiptDetailViewModel.onShareSheetResult]). */
enum class ShareSheetOutcome {
    STARTED,

    /** No app can receive images (`ActivityNotFoundException`): the "Can't share" dialog. */
    UNAVAILABLE,

    /** Any other failure to start it (for example a too-large transaction): "Couldn't open the share sheet.". */
    FAILED,
}

/**
 * The receipt screen's logic, scoped to its navigation entry (cleared when the screen leaves the back stack).
 *
 * - [mode] decides what Room's answer means: opened from the list, a receipt in the trash closes the screen
 *   ([CloseReason.MOVED_TO_TRASH]); opened from the trash, a receipt out of it closes the screen
 *   ([CloseReason.RESTORED]); no row closes it in both ([CloseReason.GONE]). Room's answer, not a write's result,
 *   closes the screen and drives the "Moved to trash" and "Receipt restored" messages, so they also hold after the
 *   screen was recreated. The screen never closes on the initial [DetailContent.Loading] or on a query failure: a
 *   failing query calls [onLoadFailed], which sets the database status to FAILED, so the database-error screen replaces
 *   everything.
 * - The editor's writes, moves to the trash, restores and permanent deletes run in [writeScope] (application scope), so
 *   leaving the screen never cancels them; their outcome updates this view model's state directly (no one-shot event
 *   a rotation could lose).
 * - Whether a dialog is open, the editor with everything typed in it and whether "Discard changes?" is asking are kept
 *   in [savedStateHandle], so they survive rotation and process death. Whether a write is running, and whether it
 *   failed, live in memory only (a write cannot survive process death). None of it is stored data: the stored values
 *   change only through Save.
 * - Share (opened from the list): [onShareClick] checks every page file off the main thread, then hands the pages that
 *   can be read to the screen ([pendingShare]), which starts Android's share sheet and reports back
 *   ([onShareSheetResult]), or says "No images to share." when none can. The "Can't share" dialog is saved state. A
 *   "share starting" flag ignores further taps until the activity resumes ([onResumed]) or the attempt failed. A check
 *   that finishes after the screen moved on (a move, restore or delete is running, the editor or the move-to-trash
 *   question is open, or the receipt is no longer shown here) is dropped. Nothing is written: no file, no row.
 * - Save to gallery (opened from the list): [onSaveToGalleryClick] checks the page files the same way, then always asks
 *   first ([saveQuestion], saved state; "No images to save." when none can be read). Its Save checks again (asking
 *   again when the number changed; dropped when the screen moved on meanwhile) and copies the readable pages to the
 *   gallery in this view model's scope ([isSavingToGallery]): the screen shows a blocking progress dialog and ignores
 *   Back meanwhile, then "Saved to the Receipt Vault folder.", "Couldn't save to gallery. Try again." or the "Not
 *   enough space" ([saveNoSpace], saved state). If this view model is cleared during the save, the save is cancelled;
 *   [saveToGallery] then leaves nothing of it behind unless it was already publishing, which it finishes.
 *
 * All functions are called on the main thread.
 */
class ReceiptDetailViewModel(
    private val receiptId: Long,
    private val mode: DetailMode,
    private val repository: ReceiptRepository,
    private val receiptFiles: ReceiptFiles,
    private val clock: Clock,
    private val savedStateHandle: SavedStateHandle,
    private val writeScope: CoroutineScope,
    private val onLoadFailed: () -> Unit,
    /** Copies pages to the gallery, all or nothing ([com.receiptvault.app.data.GallerySaver.save]). */
    private val saveToGallery: suspend (List<GalleryPage>) -> GallerySaveResult,
    /** What unread pages wait for ([com.receiptvault.app.data.PageRecognition.state]). */
    reading: StateFlow<ReadingState> = MutableStateFlow(ReadingState.READING),
    /** The phone's region now, for the likely values the editor offers. */
    private val region: () -> Region = { Region.current() },
    /**
     * Checks the page files for Share and Save to gallery ([ShareRequest.checkPages]); replaced only by tests. Runs off
     * the main thread.
     */
    private val checkSharePages: (List<File?>) -> List<SharePageCheck> = { ShareRequest.checkPages(it) },
) : ViewModel() {

    /**
     * The uuid of the receipt as Room last reported it (null before its first answer, or when there is no row). When
     * the screen closes as [CloseReason.RESTORED], this is the receipt that left the trash, so the list can mark it
     * "New". Set off the main thread before [content] changes.
     */
    @Volatile
    var receiptUuid: String? = null
        private set

    /** The receipt as last shown, with the values the editor offers; behind a write until Room reports it. Set off the main thread. */
    @Volatile
    private var loaded: LoadedReceipt? = null

    private class LoadedReceipt(val row: ReceiptWithPages, val suggestions: Suggestions)

    private fun load(row: ReceiptWithPages) =
        LoadedReceipt(row, if (mode == DetailMode.ACTIVE) Suggestions.of(row, region()) else Suggestions())

    private val receipt: Flow<ReceiptWithPages?> = repository.observeReceipt(receiptId).onEach { row -> loaded = row?.let(::load) }

    val content: StateFlow<DetailContent> = combine(receipt, reading, repository.pagesReadAgain, ::contentFor)
        .flowOn(Dispatchers.IO)
        .catch { e ->
            // Emits nothing: the state stays Loading, so the screen is never closed because of a failure.
            onQueryFailed(e)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DetailContent.Loading)

    private fun onQueryFailed(e: Throwable) {
        Log.e(LOAD_TAG, "Receipt query failed after the database opened; showing the database-error screen", e)
        onLoadFailed()
    }

    private var editorState by mutableStateOf(
        savedStateHandle.get<SavedState>(KEY_EDITOR)?.let { decodeFromSavedState(ReceiptEditor.serializer(), it) },
    )

    /** The editor with everything typed in it, or null while it is closed. Saved state. */
    var editor: ReceiptEditor?
        get() = editorState
        private set(value) {
            editorState = value
            savedStateHandle[KEY_EDITOR] = value?.let { encodeToSavedState(ReceiptEditor.serializer(), it) }
        }

    /** Whether the full list of currencies is open over the editor. Saved state. */
    var isCurrencyListOpen: Boolean by savedStateHandle.savedState(KEY_CURRENCY_LIST_OPEN, false)
        private set

    /** Whether "Discard changes?" is asking. Saved state. */
    var isDiscardDialogOpen: Boolean by savedStateHandle.savedState(KEY_DISCARD_DIALOG_OPEN, false)
        private set

    /** Whether the move-to-trash question is open (opened from the list). Saved state. */
    var isMoveToTrashDialogOpen: Boolean by savedStateHandle.savedState(KEY_MOVE_TO_TRASH_DIALOG_OPEN, false)
        private set

    /** Whether the delete-permanently question is open (opened from the trash). Saved state. */
    var isDeletePermanentlyDialogOpen: Boolean by savedStateHandle.savedState(KEY_DELETE_PERMANENTLY_DIALOG_OPEN, false)
        private set

    /** The editor's Save is running: its ✕, fields, Save and Back are disabled. */
    var isEditSaving: Boolean by mutableStateOf(false)
        private set

    /** The last Save failed: the editor stays open with everything typed and shows an error. */
    var editSaveFailed: Boolean by mutableStateOf(false)
        private set

    /**
     * A move to the trash, restore or permanent delete is running (or finished and the screen is about to close):
     * its buttons are disabled.
     */
    var isWriting: Boolean by mutableStateOf(false)
        private set

    /**
     * The last move, restore or permanent delete failed: the screen shows a message once, then calls
     * [onWriteFailureShown].
     */
    var writeFailure: WriteFailure? by mutableStateOf(null)
        private set

    /** The "Can't share" dialog is open: no app on the phone can receive images. Saved state. */
    var isShareUnavailableOpen: Boolean by savedStateHandle.savedState(KEY_SHARE_UNAVAILABLE_OPEN, false)
        private set

    /** A short message the screen shows once, then calls [onShareMessageShown]. */
    var shareMessage: ShareMessage? by mutableStateOf(null)
        private set

    /** A share whose files were checked: the screen starts the share sheet, then calls [onShareSheetResult]. */
    var pendingShare: SharePlan.Ready? by mutableStateOf(null)
        private set

    /**
     * Ignores further Share taps once one was taken: until the activity resumes (after the share sheet) or the attempt
     * failed. In memory only.
     */
    private var shareStarting = false
    private var shareJob: Job? = null

    /** Whether Share's page check is running (tests wait for it to finish). */
    internal val isShareCheckRunning: Boolean get() = shareJob?.isActive == true

    private var saveQuestionState by mutableStateOf(
        savedStateHandle.get<Int>(KEY_SAVE_COUNT)?.takeIf { it > 0 }?.let { SaveQuestion(it) },
    )

    /** "Save 3 pages to gallery?" is asking (null: no question). Saved state. */
    var saveQuestion: SaveQuestion?
        get() = saveQuestionState
        private set(value) {
            saveQuestionState = value
            savedStateHandle[KEY_SAVE_COUNT] = value?.count
        }

    /**
     * A save to the gallery runs (its files are checked again, then copied): the screen shows its blocking progress
     * dialog and ignores Back. In memory only: the save runs in this view model's scope.
     */
    var isSavingToGallery: Boolean by mutableStateOf(false)
        private set

    /** A short message the screen shows once, then calls [onSaveMessageShown]. */
    var saveMessage: SaveMessage? by mutableStateOf(null)
        private set

    private var saveNoSpaceState by mutableStateOf(
        if (savedStateHandle.get<Boolean>(KEY_SAVE_NO_SPACE_OPEN) == true) {
            SaveNoSpace(savedStateHandle.get<Long>(KEY_SAVE_NO_SPACE_BYTES))
        } else {
            null
        },
    )

    /** The "Not enough space" dialog after a save (null: no dialog). Saved state. */
    var saveNoSpace: SaveNoSpace?
        get() = saveNoSpaceState
        private set(value) {
            saveNoSpaceState = value
            savedStateHandle[KEY_SAVE_NO_SPACE_OPEN] = value != null
            savedStateHandle[KEY_SAVE_NO_SPACE_BYTES] = value?.bytesToFree
        }

    /** The page check before the question, or the save itself. */
    private var saveJob: Job? = null

    /** Whether Save to gallery's page check or save is running (tests wait for it to finish). */
    internal val isSaveRunning: Boolean get() = saveJob?.isActive == true

    /** "Edit" was tapped and the editor opens as soon as the receipt is read. */
    private var editorOpening: Job? = null
    private val isEditorOpening: Boolean get() = editorOpening?.isActive == true

    /**
     * "Edit" ([tab] null: the first missing value, else the first marked one, else the total), or the link beside the date:
     * opens the editor on the values the database holds now. The shown ones may still be those from before the last Save,
     * and another Save would write them back.
     */
    fun onEditClick(tab: EditorTab? = null) {
        if (isEditorOpening || !canEdit()) return
        editorOpening = viewModelScope.launch {
            val row = repository.observeReceipt(receiptId).catch { onQueryFailed(it) }.firstOrNull() ?: return@launch
            val receipt = loaded?.takeIf { it.row == row } ?: withContext(Dispatchers.IO) { load(row) }
            if (!canEdit() || row.receipt.deletedAt != null) return@launch
            editSaveFailed = false
            isDiscardDialogOpen = false
            isCurrencyListOpen = false
            editor = ReceiptEditor.of(row.receipt.values, row.receipt.note, receipt.suggestions, tab)
        }
    }

    /** Nothing can change in the trash, nor while the receipt is being saved to the gallery or moved to the trash. */
    private fun canEdit(): Boolean = mode == DetailMode.ACTIVE && !isSavingToGallery && !isWriting && !isMoveToTrashDialogOpen &&
        editor == null && content.value is DetailContent.Loaded

    /** Today, the last day the calendar offers. */
    val today: LocalDate get() = LocalDate.now(clock)

    /** Changes the open editor; nothing changes while a Save runs. */
    private fun edit(change: (ReceiptEditor) -> ReceiptEditor) {
        val now = editor ?: return
        if (isEditSaving) return
        val changed = change(now)
        if (changed == now) return
        editor = changed
        editSaveFailed = false
    }

    fun onEditorTabClick(tab: EditorTab) = edit { it.copy(tab = tab) }

    /** The current tab's field holds [text] (a date in its stored form). */
    fun onEditorTextChange(text: String) = edit { it.typed(text) }

    /** One of the current tab's buttons, holding [value]. */
    fun onSuggestionClick(value: String) = edit { it.suggestionTapped(value) }

    /** The keyboard's key: the current value is right; goes to the next missing or marked value, else saves. */
    fun onEditorKey() {
        edit { it.checked() }
        val next = editor?.nextTab
        if (next != null) edit { it.copy(tab = next) } else onEditSave()
    }

    /** "More…" in the currency menu. */
    fun onCurrencyListOpen() {
        if (editor != null && !isEditSaving) isCurrencyListOpen = true
    }

    fun onCurrencyListDismiss() {
        isCurrencyListOpen = false
    }

    /** A currency was picked, in the menu or the list. */
    fun onCurrencyPicked(currency: ShownCurrency) {
        isCurrencyListOpen = false
        edit { it.copy(currency = currency) }
    }

    /** ✕ or Back in the editor: with changes, asks "Discard changes?" first. Ignored while a Save runs. */
    fun onEditCancel() {
        val now = editor ?: return
        if (isEditSaving) return
        if (now.hasChanges) isDiscardDialogOpen = true else closeEditor()
    }

    /** "Keep editing" (or Back or a tap outside the question): closes the question; everything typed stays. */
    fun onDiscardKeepEditing() {
        isDiscardDialogOpen = false
    }

    /** "Discard": closes the editor. Nothing stored is touched. */
    fun onDiscardConfirm() {
        if (!isDiscardDialogOpen || isEditSaving) return
        closeEditor()
    }

    private fun closeEditor() {
        isDiscardDialogOpen = false
        isCurrencyListOpen = false
        editor = null
        editSaveFailed = false
    }

    /**
     * Save: stores what the user changed or checked on every tab, the value of the tab that is showing included. A total
     * that is no amount opens its tab instead. The editor stays open until the write finished: on success it closes
     * ([correctedDate] then says a new date); on failure it stays open with everything typed and shows an error. If the
     * receipt no longer exists or is in the trash (0 rows), the editor closes and the screen closes through what Room
     * reports.
     */
    fun onEditSave() {
        if (isEditSaving || isDiscardDialogOpen) return
        edit { it.checked() }
        val now = editor ?: return
        val values = now.toEdit()
        if (values == null) {
            editor = now.copy(tab = EditorTab.TOTAL, isAmountInvalid = true)
            return
        }
        if (values.isEmpty) {
            closeEditor()
            return
        }
        isEditSaving = true
        editSaveFailed = false
        val isDateChanged = now.date.text != now.date.original
        viewModelScope.launch {
            val saved = runInWriteScope(writeScope, TAG, "Could not save the receipt's values") {
                repository.saveEdit(receiptId, values)
            }
            isEditSaving = false
            if (saved != null) {
                if (saved > 0 && isDateChanged) correctedDate = CorrectedDate(now.pickedDate)
                closeEditor()
            } else {
                editSaveFailed = true
            }
        }
    }

    /** A saved change of the date the list has not heard of yet; then [onDateCorrectionReported]. In memory only. */
    var correctedDate: CorrectedDate? by mutableStateOf(null)
        private set

    fun onDateCorrectionReported() {
        correctedDate = null
    }

    /**
     * "Read again": puts the failed pages back in the queue. Offered once per page and start of the app
     * ([ReceiptRepository.readAgain]).
     */
    fun onReadAgainClick() {
        if (mode != DetailMode.ACTIVE) return
        val pages = loaded?.let { pagesToReadAgain(it.row, repository.pagesReadAgain.value) }.orEmpty()
        if (pages.isEmpty()) return
        viewModelScope.launch {
            runInWriteScope(writeScope, TAG, "Could not put the pages back in the queue") { repository.readAgain(pages) }
        }
    }

    /** "Move to trash" in the app bar (opened from the list): asks first. */
    fun onMoveToTrashClick() {
        if (mode != DetailMode.ACTIVE || isWriting || isSavingToGallery) return
        isMoveToTrashDialogOpen = true
    }

    fun onMoveToTrashDismiss() {
        isMoveToTrashDialogOpen = false
    }

    /**
     * "Move to trash" in the question: moves the receipt in the application scope. On success Room reports it in the
     * trash and the screen closes through [CloseReason.MOVED_TO_TRASH]; "already in the trash, or gone" closes it the
     * same way through what Room reports. On failure a message is shown and the receipt stays.
     */
    fun onMoveToTrashConfirm() {
        isMoveToTrashDialogOpen = false
        if (mode != DetailMode.ACTIVE || isWriting) return
        startWrite(WriteFailure.MOVE_TO_TRASH, "Could not move the receipt to the trash") {
            repository.moveToTrash(receiptId)
            true
        }
    }

    /**
     * "Restore" (opened from the trash): takes the receipt out of the trash in the application scope. Room then
     * reports it outside the trash (or gone) and the screen closes. On failure a message is shown.
     */
    fun onRestoreClick() {
        if (mode != DetailMode.TRASHED || isWriting) return
        startWrite(WriteFailure.RESTORE, "Could not restore the receipt") {
            repository.restoreFromTrash(receiptId)
            true
        }
    }

    /** "Delete permanently" (opened from the trash): asks first. */
    fun onDeletePermanentlyClick() {
        if (mode != DetailMode.TRASHED || isWriting) return
        isDeletePermanentlyDialogOpen = true
    }

    fun onDeletePermanentlyDismiss() {
        isDeletePermanentlyDialogOpen = false
    }

    /**
     * "Delete permanently" in the question: deletes the receipt permanently in the application scope, but only if it
     * is still in the trash with the `deleted_at` this screen shows. On success Room reports no row and the screen
     * closes; if it was restored meanwhile, the delete is skipped and the screen closes through
     * [CloseReason.RESTORED]. On failure a message is shown.
     */
    fun onDeletePermanentlyConfirm() {
        isDeletePermanentlyDialogOpen = false
        if (mode != DetailMode.TRASHED || isWriting) return
        val shown = ((content.value as? DetailContent.Loaded)?.trash ?: return).movedAtMillis
        startWrite(WriteFailure.DELETE_PERMANENTLY, "Could not delete the receipt permanently") {
            val result = repository.deletePermanently(listOf(TrashedRef(receiptId, shown)))
            check(result.failed == 0) { "The permanent delete of receipt $receiptId failed" }
            // Deleted: the screen closes through Room. Skipped (restored, or moved to the trash again with a new
            // time): Room shows what happened, and the buttons work again.
            result.deleted == 1
        }
    }

    fun onWriteFailureShown() {
        writeFailure = null
    }

    /**
     * Share (opened from the list): checks every page file off the main thread, then shares the pages that can be read,
     * or says "No images to share." when none can. Ignored while a share is starting (a double tap), and in the trash.
     */
    fun onShareClick() {
        if (mode != DetailMode.ACTIVE || shareStarting || shareJob?.isActive == true || isSavingToGallery) return
        if (pendingShare != null || isShareUnavailableOpen) return
        val receipt = (content.value as? DetailContent.Loaded)?.receipt ?: return
        shareStarting = true
        shareMessage = null
        checkPagesThenShare(receipt)
    }

    /**
     * The screen is about to start the share sheet for [plan]: true when it still may. False when the screen moved on
     * since the files were checked ([shareStillWanted]); the share is then dropped and Share works again.
     */
    fun onShareSheetStarting(plan: SharePlan.Ready): Boolean {
        if (pendingShare != plan) return false
        if (shareStillWanted()) return true
        pendingShare = null
        shareStarting = false
        return false
    }

    /** The screen tried to start the share sheet for [plan]. */
    fun onShareSheetResult(plan: SharePlan.Ready, outcome: ShareSheetOutcome) {
        if (pendingShare != plan) return
        pendingShare = null
        when (outcome) {
            // The flag stays until the activity resumes, so a tap while the share sheet opens starts nothing.
            ShareSheetOutcome.STARTED -> Unit
            ShareSheetOutcome.UNAVAILABLE -> {
                shareStarting = false
                isShareUnavailableOpen = true
            }
            ShareSheetOutcome.FAILED -> {
                shareStarting = false
                shareMessage = ShareMessage.FAILED
            }
        }
    }

    /** OK on "Can't share". */
    fun onShareUnavailableOk() {
        isShareUnavailableOpen = false
    }

    fun onShareMessageShown() {
        shareMessage = null
    }

    /**
     * "To gallery" (opened from the list): checks every page file off the main thread, then asks "Save 3 pages to
     * gallery?" (the pages that can be read), or says "No images to save.". Ignored while a check or save runs or the
     * question is open (a double tap asks once), and in the trash.
     */
    fun onSaveToGalleryClick() {
        if (mode != DetailMode.ACTIVE || saveJob?.isActive == true || isSavingToGallery) return
        if (saveQuestion != null || saveNoSpace != null) return
        val receipt = (content.value as? DetailContent.Loaded)?.receipt ?: return
        saveMessage = null
        saveJob = viewModelScope.launch {
            val plan = checkPagesForSaving(receipt) ?: return@launch
            // Not over a write, the editor or another question that came up meanwhile.
            if (!saveQuestionStillWanted()) return@launch
            saveQuestion = SaveQuestion(plan.pages.size)
        }
    }

    /** Cancel (or Back, or a tap outside) on the question: nothing is saved. */
    fun onSaveDismiss() {
        saveQuestion = null
    }

    /**
     * Save in the question: the progress dialog shows at once; the files are checked again (after a pause or process
     * death the saved number may be stale), then the readable pages are copied to the gallery; a changed number asks
     * again. The outcome is a message, or the "Not enough space" dialog.
     */
    fun onSaveConfirm() {
        val question = saveQuestion ?: return
        if (mode != DetailMode.ACTIVE || saveJob?.isActive == true || isSavingToGallery) return
        val receipt = (content.value as? DetailContent.Loaded)?.receipt ?: return
        saveQuestion = null
        saveMessage = null
        isSavingToGallery = true
        saveJob = viewModelScope.launch {
            try {
                val plan = checkPagesForSaving(receipt) ?: return@launch
                if (plan.pages.size != question.count) {
                    saveQuestion = SaveQuestion(plan.pages.size)
                    return@launch
                }
                // The screen may have moved on while the files were checked (a write, the editor, another
                // question): then nothing is saved.
                if (!saveStillWanted()) return@launch
                val pages = plan.pages.map { GalleryPage(it.number, it.file, it.displayName, it.mimeType) }
                val result = try {
                    saveToGallery(pages)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Save to gallery of receipt $receiptId failed", e)
                    GallerySaveResult.Failed
                }
                when (result) {
                    is GallerySaveResult.Saved -> saveMessage = SaveMessage.SAVED
                    is GallerySaveResult.NoSpace -> saveNoSpace = SaveNoSpace(result.bytesToFree)
                    GallerySaveResult.Failed -> saveMessage = SaveMessage.FAILED
                }
            } finally {
                isSavingToGallery = false
            }
        }
    }

    fun onSaveMessageShown() {
        saveMessage = null
    }

    /** OK (or Back, or a tap outside) on "Not enough space". */
    fun onSaveNoSpaceOk() {
        saveNoSpace = null
    }

    /**
     * The readable pages of [receipt] for a save, or null after saying "No images to save." (none readable) or
     * "Couldn't save to gallery. Try again." (the check failed).
     */
    private suspend fun checkPagesForSaving(receipt: ReceiptDetail): SharePlan.Ready? {
        val plan = try {
            checkPages(receipt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not check the pages of receipt $receiptId for saving", e)
            saveMessage = SaveMessage.FAILED
            return null
        }
        return when (plan) {
            is SharePlan.Ready -> plan
            SharePlan.NoImages -> {
                saveMessage = SaveMessage.NO_IMAGES
                null
            }
        }
    }

    /** The activity resumed (for example back from the share sheet): Share can be tapped again. */
    fun onResumed() {
        shareStarting = false
    }

    /**
     * Whether a checked share may still go ahead: the receipt is shown here outside the trash, no move, restore or
     * delete is running, and neither the editor, the move-to-trash question nor a Save to gallery question or
     * dialog is open.
     */
    private fun shareStillWanted(): Boolean {
        val loaded = content.value as? DetailContent.Loaded ?: return false
        return mode == DetailMode.ACTIVE && loaded.trash == null && !isWriting && editor == null &&
            !isEditorOpening && !isMoveToTrashDialogOpen && saveQuestion == null && saveNoSpace == null
    }

    /** The same for Save to gallery's question: also not while Share starts or says it can't share. */
    private fun saveQuestionStillWanted(): Boolean =
        shareStillWanted() && pendingShare == null && !isShareUnavailableOpen

    /** Whether a confirmed save may still start: the same as for its question, the question itself now closed. */
    private fun saveStillWanted(): Boolean = saveQuestionStillWanted()

    private fun checkPagesThenShare(receipt: ReceiptDetail) {
        shareJob = viewModelScope.launch {
            val plan = try {
                checkPages(receipt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not check the pages of receipt $receiptId for sharing", e)
                null
            }
            if (!shareStillWanted()) {
                // The screen moved on meanwhile: no message or share sheet.
                shareStarting = false
                return@launch
            }
            when (plan) {
                null -> {
                    shareStarting = false
                    shareMessage = ShareMessage.FAILED
                }
                SharePlan.NoImages -> {
                    shareStarting = false
                    shareMessage = ShareMessage.NO_IMAGES
                }
                // The pages that can be read, without a question.
                is SharePlan.Ready -> pendingShare = plan
            }
        }
    }

    /**
     * Checks every stored page of [receipt] off the main thread ([checkSharePages]) and plans what Share or Save to
     * gallery takes: the readable pages, with their names.
     */
    private suspend fun checkPages(receipt: ReceiptDetail): SharePlan {
        val files = if (receipt.storedPageCount == 0) emptyList() else receipt.pages.map { it.storedFile }
        return withContext(Dispatchers.IO) {
            ShareRequest.plan(checkSharePages(files), receipt.capturedAtMillis, clock.zone)
        }
    }

    /**
     * Runs [write] in the application scope with the buttons disabled. When it returns true the buttons stay disabled
     * (the screen is about to close through Room); false enables them again; a failure enables them and shows
     * [failure] once.
     */
    private fun startWrite(failure: WriteFailure, logMessage: String, write: suspend () -> Boolean) {
        isWriting = true
        writeFailure = null
        viewModelScope.launch {
            when (runInWriteScope(writeScope, TAG, logMessage, block = write)) {
                true -> Unit
                false -> isWriting = false
                null -> {
                    isWriting = false
                    writeFailure = failure
                }
            }
        }
    }

    /** The one place that decides what Room's answer means for this screen. */
    private fun contentFor(row: ReceiptWithPages?, reading: ReadingState, readAgain: Set<Long>): DetailContent {
        if (row == null) return DetailContent.Closed(CloseReason.GONE)
        receiptUuid = row.receipt.uuid
        val deletedAt = row.receipt.deletedAt
        return when (mode) {
            DetailMode.ACTIVE ->
                if (deletedAt != null) {
                    DetailContent.Closed(CloseReason.MOVED_TO_TRASH)
                } else {
                    DetailContent.Loaded(row.toDetail(reading, readAgain))
                }
            DetailMode.TRASHED ->
                if (deletedAt == null) {
                    DetailContent.Closed(CloseReason.RESTORED)
                } else {
                    DetailContent.Loaded(
                        row.toDetail(reading, readAgain),
                        TrashedReceiptInfo(deletedAt, TrashRetention.daysLeft(deletedAt, clock.millis())),
                    )
                }
        }
    }

    private fun ReceiptWithPages.toDetail(reading: ReadingState, readAgain: Set<Long>): ReceiptDetail {
        // @Relation does not guarantee an order.
        val stored = pages.sortedBy { it.pageIndex }
        val shown = if (stored.isEmpty()) {
            listOf(DetailPage(key = "no-pages", file = null))
        } else {
            stored.map { page ->
                // The page's stored path if its stored name is valid; the screen shows the page only when it exists.
                val storedFile = receiptFiles.pageFileOrNull(receipt.uuid, page.fileName, TAG, receiptId)
                DetailPage(
                    key = "${page.pageIndex}/${page.fileName}",
                    file = storedFile?.takeIf { it.isFile },
                    storedFile = storedFile,
                )
            }
        }
        return ReceiptDetail(
            id = receipt.id,
            uuid = receipt.uuid,
            source = receipt.source,
            capturedAtMillis = receipt.capturedAt,
            addedAtMillis = receipt.addedAt,
            timeLines = receiptTimeLines(receipt.source, receipt.capturedAt, receipt.addedAt),
            values = receipt.values.shown(),
            status = statusOf(this, stored, reading, readAgain),
            note = receipt.note,
            pages = shown,
            storedPageCount = stored.size,
        )
    }

    private fun statusOf(
        row: ReceiptWithPages,
        pages: List<ReceiptPageEntity>,
        reading: ReadingState,
        readAgain: Set<Long>,
    ): DetailStatus? {
        val failed = pages.withIndex().filter { it.value.ocrStatus == OcrStatus.FAILED }.map { it.index + 1 }
        val pending = pages.count { it.ocrStatus == OcrStatus.PENDING }
        val status = readStatus(row.receipt.values, pending, failed.isNotEmpty(), reading) ?: return null
        val isUnreadable = status == ReadStatus.UNREADABLE
        return DetailStatus(
            status = status,
            reading = reading,
            failedPages = failed.takeIf { isUnreadable && it.size < pages.size }.orEmpty(),
            canReadAgain = isUnreadable && mode == DetailMode.ACTIVE && pagesToReadAgain(row, readAgain).isNotEmpty(),
        )
    }

    /** The failed pages "Read again" can help: their image is there, and it was not used on them since the app started. */
    private fun pagesToReadAgain(row: ReceiptWithPages, readAgain: Set<Long>): List<Long> = row.pages
        .filter { it.ocrStatus == OcrStatus.FAILED && it.id !in readAgain }
        .filter { receiptFiles.pageFileOrNull(row.receipt.uuid, it.fileName, TAG, receiptId)?.isFile == true }
        .map { it.id }

    companion object {
        private const val TAG = "ReceiptDetailViewModel"
        private const val LOAD_TAG = "ReceiptDetailLoad"
        private const val STOP_TIMEOUT_MS = 5_000L

        internal const val KEY_EDITOR = "editor"
        internal const val KEY_CURRENCY_LIST_OPEN = "currency_list_open"
        internal const val KEY_DISCARD_DIALOG_OPEN = "discard_dialog_open"
        internal const val KEY_MOVE_TO_TRASH_DIALOG_OPEN = "move_to_trash_dialog_open"
        internal const val KEY_DELETE_PERMANENTLY_DIALOG_OPEN = "delete_permanently_dialog_open"
        internal const val KEY_SHARE_UNAVAILABLE_OPEN = "share_unavailable_open"
        internal const val KEY_SAVE_COUNT = "save_count"
        internal const val KEY_SAVE_NO_SPACE_OPEN = "save_no_space_open"
        internal const val KEY_SAVE_NO_SPACE_BYTES = "save_no_space_bytes"

        fun factory(container: AppContainer, receiptId: Long, mode: DetailMode): ViewModelProvider.Factory = factory(
            receiptId = receiptId,
            mode = mode,
            repository = container.receiptRepository,
            receiptFiles = container.receiptFiles,
            clock = container.clock,
            writeScope = container.appScope,
            onLoadFailed = container::markDatabaseFailed,
            saveToGallery = container.gallerySaver::save,
            reading = container.pageRecognition.state,
        )

        /** The SavedStateHandle comes from the navigation entry (its saveable state), so it survives process death. */
        fun factory(
            receiptId: Long,
            mode: DetailMode,
            repository: ReceiptRepository,
            receiptFiles: ReceiptFiles,
            clock: Clock,
            writeScope: CoroutineScope,
            onLoadFailed: () -> Unit,
            saveToGallery: suspend (List<GalleryPage>) -> GallerySaveResult,
            reading: StateFlow<ReadingState> = MutableStateFlow(ReadingState.READING),
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ReceiptDetailViewModel(
                    receiptId = receiptId,
                    mode = mode,
                    repository = repository,
                    receiptFiles = receiptFiles,
                    clock = clock,
                    savedStateHandle = createSavedStateHandle(),
                    writeScope = writeScope,
                    onLoadFailed = onLoadFailed,
                    saveToGallery = saveToGallery,
                    reading = reading,
                )
            }
        }
    }
}
