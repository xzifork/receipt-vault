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
import com.receiptvault.app.data.GalleryPage
import com.receiptvault.app.data.GallerySaveJobs
import com.receiptvault.app.data.ReceiptFiles
import com.receiptvault.app.data.ReceiptRepository
import com.receiptvault.app.data.ReceiptSource
import com.receiptvault.app.data.ReceiptWithPages
import com.receiptvault.app.data.TrashRetention
import com.receiptvault.app.data.TrashedRef
import java.io.File
import java.io.IOException
import java.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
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

/** One time line in the receipt's info strip, for example "Photo taken" and "Tue, Nov 3, 2026, 6:22 PM". */
@Immutable
data class TimeLine(val kind: Kind, val millis: Long) {
    enum class Kind {
        /** "Scanned" with <captured_at>. */
        SCANNED,

        /** "Photo taken" with <captured_at>: an imported photo's own capture time. */
        PHOTO_TAKEN,

        /** "Imported" with <added_at>. */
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
    /** The receipt's permanent identity (UI model only; F1, docs/plans/step-4b-ui-polish.md, section 3). */
    val uuid: String,
    /** One of the [ReceiptSource] constants. */
    val source: String,
    val capturedAtMillis: Long,
    val addedAtMillis: Long,
    /** What the info strip shows, from [receiptTimeLines]; the collapsed strip shows the first. */
    val timeLines: List<TimeLine>,
    val note: String?,
    /** The pages in page order; never empty (one placeholder page when the receipt has no stored pages). */
    val pages: List<DetailPage>,
    /** The number of stored pages (0 when the receipt has none), for the delete question. */
    val storedPageCount: Int,
)

/** How the receipt screen was opened: from the list, or from the trash (docs/plans/step-3c-trash.md, section 6.3). */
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

/**
 * "Share 2 of 3 pages?" (docs/plans/step-4c-share-receipt.md, section 1, item 6): the 1-based numbers of the pages that
 * cannot be read ([leftOut], never empty) and the receipt's number of stored pages ([total]).
 */
@Immutable
data class SharePartialQuestion(val leftOut: List<Int>, val total: Int) {
    /** How many pages Share would send. */
    val sharedCount: Int get() = total - leftOut.size
}

/** A short message after Share, shown once. */
enum class ShareMessage {
    /** "No images to share.": no page can be read, or the receipt has no stored pages. */
    NO_IMAGES,

    /** "Couldn't open the share sheet.": starting it failed (other than no app at all). */
    FAILED,
}

/**
 * "Save 3 pages to gallery?" / "Save 2 of 3 pages to gallery?" (docs/plans/step-4c-share-receipt.md, section 10.1,
 * item 2), asked before every save: the 1-based numbers of the pages that cannot be read ([leftOut], often empty) and
 * the receipt's number of stored pages ([total]).
 */
@Immutable
data class SaveQuestion(val leftOut: List<Int>, val total: Int) {
    /** How many pages Save would copy. */
    val savedCount: Int get() = total - leftOut.size
}

/**
 * A short message from Save to gallery's own check, shown once. The save's result ("Saved to the Receipt Vault
 * folder.", "Couldn't save to gallery. Try again.", "Not enough space") comes from [GallerySaveJobs.outcomes] instead, on whichever
 * screen is visible when it finishes.
 */
enum class SaveMessage {
    /** "No images to save.": no page can be read. */
    NO_IMAGES,

    /** "Couldn't save to gallery. Try again.": the page check failed. */
    FAILED,
}

/** How starting the share sheet for a [SharePlan.Ready] went ([ReceiptDetailViewModel.onShareSheetResult]). */
enum class ShareSheetOutcome {
    STARTED,

    /** No app can receive images (`ActivityNotFoundException`): F3's "Can't share" dialog. */
    UNAVAILABLE,

    /** Any other failure to start it (for example a too-large transaction): "Couldn't open the share sheet.". */
    FAILED,
}

/**
 * The receipt screen's logic, scoped to its navigation entry (cleared when the screen leaves the back stack).
 *
 * - [mode] decides what Room's answer means (docs/plans/step-3c-trash.md, section 6.3): opened from the list, a
 *   receipt in the trash closes the screen ([CloseReason.MOVED_TO_TRASH]); opened from the trash, a receipt out of
 *   it closes the screen ([CloseReason.RESTORED]); no row closes it in both ([CloseReason.GONE]). Room's answer, not a
 *   write's result, closes the screen and drives the "Moved to trash" and "Receipt restored" messages, so they also
 *   hold after the screen was recreated. The screen never closes on the initial [DetailContent.Loading] or on a query
 *   failure: a failing query calls [onLoadFailed], which sets the database status to FAILED, so the database-error
 *   screen replaces everything.
 * - Note writes, moves to the trash, restores and permanent deletes run in [writeScope] (application scope), so
 *   leaving the screen never cancels them; their outcome updates this view model's state directly (no one-shot event
 *   a rotation could lose).
 * - Whether a dialog or the note editor is open, the typed note draft, the note's text when the editor opened and
 *   whether "Discard changes?" is asking (F2, docs/plans/step-4b-ui-polish.md, section 3) are kept in
 *   [savedStateHandle], so they survive rotation and process death. Whether a write is running, and whether it
 *   failed, live in memory only (a write cannot survive process death). None of it is stored data: the stored note
 *   changes only through Save.
 * - Share (opened from the list; docs/plans/step-4c-share-receipt.md, section 3): [onShareClick] checks every page file
 *   off the main thread, then asks "Share 2 of 3 pages?" ([sharePartialQuestion]) when some cannot be read, says "No
 *   images to share." when none can, or hands the share to the screen ([pendingShare]), which starts Android's share
 *   sheet and reports back ([onShareSheetResult]). The question and F3's "Can't share" dialog are saved state; the
 *   question's Share checks the files again and asks again when the result changed. A "share starting" flag ignores
 *   further taps until the activity resumes ([onResumed]), the question is cancelled, or the attempt failed. A check
 *   that finishes after the screen moved on (a move, restore or delete is running, the note editor or the move-to-trash
 *   question is open, or the receipt is no longer shown here) is dropped. Nothing is written: no file, no row.
 * - Save to gallery (opened from the list; section 10 of that plan): [onSaveToGalleryClick] checks the page files the
 *   same way, then always asks first ([saveQuestion], saved state; "No images to save." when none can be read). Its
 *   Save checks again (asking again when the result changed; dropped when the screen moved on meanwhile) and hands the
 *   readable pages to [galleryJobs], which saves them in the application scope, so leaving the screen never stops the
 *   save. While it runs ([isSavingToGallery], also when the screen is opened again), "To gallery" shows progress and
 *   "Move to trash", Share and "Edit note" are disabled; its result is shown by the visible screen.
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
    /** Saves to the gallery in the application scope ([GallerySaveJobs]); outlives this view model. */
    private val galleryJobs: GallerySaveJobs,
    /**
     * Checks the page files for Share and Save to gallery ([ShareRequest.checkPages]); replaced only by tests. Runs off
     * the main thread.
     */
    private val checkSharePages: (List<File?>) -> List<SharePageCheck> = { ShareRequest.checkPages(it) },
) : ViewModel() {

    /**
     * The uuid of the receipt as Room last reported it (null before its first answer, or when there is no row). When
     * the screen closes as [CloseReason.RESTORED], this is the receipt that left the trash, so the list can mark it
     * "New" (F1, docs/plans/step-4b-ui-polish.md, section 3). Set off the main thread before [content] changes.
     */
    @Volatile
    var receiptUuid: String? = null
        private set

    val content: StateFlow<DetailContent> = repository.observeReceipt(receiptId)
        .map { row -> contentFor(row) }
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
    private var noteOriginalState by mutableStateOf(savedStateHandle.get<String>(KEY_NOTE_ORIGINAL) ?: "")
    private var discardDialogOpenState by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_DISCARD_DIALOG_OPEN) ?: false,
    )
    private var moveToTrashDialogOpenState by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_MOVE_TO_TRASH_DIALOG_OPEN) ?: false,
    )
    private var deletePermanentlyDialogOpenState by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_DELETE_PERMANENTLY_DIALOG_OPEN) ?: false,
    )

    /** Whether the full-screen note editor is open. Saved state. */
    var isNoteDialogOpen: Boolean
        get() = noteDialogOpenState
        private set(value) {
            noteDialogOpenState = value
            savedStateHandle[KEY_NOTE_DIALOG_OPEN] = value
        }

    /** The text in the note editor, updated on every keystroke. Saved state. */
    var noteDraft: String
        get() = noteDraftState
        private set(value) {
            noteDraftState = value
            savedStateHandle[KEY_NOTE_DRAFT] = value
        }

    /** The note's text when the editor opened, to tell whether the draft was changed (F2). Saved state. */
    var noteOriginal: String
        get() = noteOriginalState
        private set(value) {
            noteOriginalState = value
            savedStateHandle[KEY_NOTE_ORIGINAL] = value
        }

    /** Whether "Discard changes?" is asking (F2). Saved state. */
    var isDiscardDialogOpen: Boolean
        get() = discardDialogOpenState
        private set(value) {
            discardDialogOpenState = value
            savedStateHandle[KEY_DISCARD_DIALOG_OPEN] = value
        }

    /** Whether the move-to-trash question is open (opened from the list). Saved state. */
    var isMoveToTrashDialogOpen: Boolean
        get() = moveToTrashDialogOpenState
        private set(value) {
            moveToTrashDialogOpenState = value
            savedStateHandle[KEY_MOVE_TO_TRASH_DIALOG_OPEN] = value
        }

    /** Whether the delete-permanently question is open (opened from the trash). Saved state. */
    var isDeletePermanentlyDialogOpen: Boolean
        get() = deletePermanentlyDialogOpenState
        private set(value) {
            deletePermanentlyDialogOpenState = value
            savedStateHandle[KEY_DELETE_PERMANENTLY_DIALOG_OPEN] = value
        }

    /** A note write is running: the editor's ✕, Save and Back are disabled. */
    var isNoteSaving: Boolean by mutableStateOf(false)
        private set

    /** The last note write failed: the editor stays open with the draft and shows an error. */
    var noteSaveFailed: Boolean by mutableStateOf(false)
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

    private var sharePartialQuestionState by mutableStateOf(
        savedStateHandle.get<IntArray>(KEY_SHARE_LEFT_OUT)?.let { leftOut ->
            SharePartialQuestion(leftOut.toList(), savedStateHandle.get<Int>(KEY_SHARE_TOTAL) ?: 0)
        }?.takeIf { it.leftOut.isNotEmpty() && it.sharedCount > 0 },
    )
    private var shareUnavailableOpenState by mutableStateOf(
        savedStateHandle.get<Boolean>(KEY_SHARE_UNAVAILABLE_OPEN) ?: false,
    )

    /** "Share 2 of 3 pages?" is asking (null: no question). Saved state. */
    var sharePartialQuestion: SharePartialQuestion?
        get() = sharePartialQuestionState
        private set(value) {
            sharePartialQuestionState = value
            savedStateHandle[KEY_SHARE_LEFT_OUT] = value?.leftOut?.toIntArray()
            savedStateHandle[KEY_SHARE_TOTAL] = value?.total
        }

    /** F3's "Can't share" dialog is open: no app on the phone can receive images. Saved state. */
    var isShareUnavailableOpen: Boolean
        get() = shareUnavailableOpenState
        private set(value) {
            shareUnavailableOpenState = value
            savedStateHandle[KEY_SHARE_UNAVAILABLE_OPEN] = value
        }

    /** The question's Share is checking the files again: its buttons are disabled meanwhile. */
    var isShareRechecking: Boolean by mutableStateOf(false)
        private set

    /** A short message the screen shows once, then calls [onShareMessageShown]. */
    var shareMessage: ShareMessage? by mutableStateOf(null)
        private set

    /** A share whose files were checked: the screen starts the share sheet, then calls [onShareSheetResult]. */
    var pendingShare: SharePlan.Ready? by mutableStateOf(null)
        private set

    /**
     * Ignores further Share taps once one was taken: until the activity resumes (after the share sheet), the question
     * is cancelled, or the attempt failed. In memory only.
     */
    private var shareStarting = false
    private var shareJob: Job? = null

    /** Whether Share's page check is running (tests wait for it to finish). */
    internal val isShareCheckRunning: Boolean get() = shareJob?.isActive == true

    private var saveQuestionState by mutableStateOf(
        savedStateHandle.get<IntArray>(KEY_SAVE_LEFT_OUT)?.let { leftOut ->
            SaveQuestion(leftOut.toList(), savedStateHandle.get<Int>(KEY_SAVE_TOTAL) ?: 0)
        }?.takeIf { it.savedCount > 0 },
    )

    /** "Save … to gallery?" is asking (null: no question). Saved state. */
    var saveQuestion: SaveQuestion?
        get() = saveQuestionState
        private set(value) {
            saveQuestionState = value
            savedStateHandle[KEY_SAVE_LEFT_OUT] = value?.leftOut?.toIntArray()
            savedStateHandle[KEY_SAVE_TOTAL] = value?.total
        }

    /** The question's Save is checking the files again, before the save is handed to [galleryJobs]. */
    private var preparingSave by mutableStateOf(false)

    /** Whether [galleryJobs] is saving this receipt (also after the screen was left and opened again). */
    private val savingHere: StateFlow<Boolean> = galleryJobs.running
        .map { receiptId in it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, receiptId in galleryJobs.running.value)

    /**
     * A save to the gallery of this receipt is being prepared or runs: "To gallery" shows progress and is disabled, and
     * "Move to trash", Share and "Edit note" are disabled. Snapshot state, read on the main thread.
     */
    val isSavingToGallery: Boolean get() = preparingSave || savingHereState

    private var savingHereState by mutableStateOf(savingHere.value)

    /** A short message the screen shows once, then calls [onSaveMessageShown]. */
    var saveMessage: SaveMessage? by mutableStateOf(null)
        private set

    /** The page check before the question, or the save itself. */
    private var saveJob: Job? = null

    init {
        viewModelScope.launch { savingHere.collect { savingHereState = it } }
    }

    /** Whether Save to gallery's page check is running (tests wait for it to finish). */
    internal val isSaveRunning: Boolean get() = saveJob?.isActive == true

    /** "Add note" / "Edit note": opens the editor with the current note. */
    fun onEditNoteClick() {
        // A note cannot change in the trash, nor while the receipt is being saved to the gallery.
        if (mode != DetailMode.ACTIVE || isSavingToGallery) return
        val receipt = (content.value as? DetailContent.Loaded)?.receipt ?: return
        if (isNoteDialogOpen) return
        val text = receipt.note.orEmpty()
        noteOriginal = text
        noteDraft = text
        noteSaveFailed = false
        isDiscardDialogOpen = false
        isNoteDialogOpen = true
    }

    fun onNoteDraftChange(text: String) {
        if (!isNoteDialogOpen || isNoteSaving) return
        noteDraft = text
        noteSaveFailed = false
    }

    /**
     * ✕ or Back in the editor: with a changed draft ([noteHasChanges]) asks "Discard changes?" first (F2); otherwise
     * closes the editor. Ignored while a write is running.
     */
    fun onNoteCancel() {
        if (!isNoteDialogOpen || isNoteSaving) return
        if (noteHasChanges(original = noteOriginal, draft = noteDraft)) {
            isDiscardDialogOpen = true
        } else {
            closeNoteEditor()
        }
    }

    /** "Keep editing" (or Back or a tap outside the question): closes the question; the draft stays. */
    fun onDiscardKeepEditing() {
        isDiscardDialogOpen = false
    }

    /** "Discard": closes the editor and drops the draft. The stored note is never touched. */
    fun onDiscardConfirm() {
        if (!isDiscardDialogOpen || isNoteSaving) return
        closeNoteEditor()
    }

    private fun closeNoteEditor() {
        isDiscardDialogOpen = false
        isNoteDialogOpen = false
        noteDraft = ""
        noteOriginal = ""
        noteSaveFailed = false
    }

    /**
     * Save: stores the draft (trimmed; blank removes the note). The editor stays open until the write finished:
     * on success it closes; on failure it stays open with the draft and shows an error. If the receipt no longer
     * exists or is in the trash (0 rows), the editor closes and the screen closes through what Room reports.
     */
    fun onNoteSave() {
        if (!isNoteDialogOpen || isNoteSaving || isDiscardDialogOpen) return
        val text = noteDraft
        isNoteSaving = true
        noteSaveFailed = false
        viewModelScope.launch {
            val saved = runInWriteScope("Could not save the note") { repository.updateNote(receiptId, text) }
            isNoteSaving = false
            if (saved != null) {
                closeNoteEditor()
            } else {
                noteSaveFailed = true
            }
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
     * Share (opened from the list): checks every page file off the main thread, then shares every page, asks "Share 2
     * of 3 pages?" when some cannot be read, or says "No images to share." when none can. Ignored while a share is
     * starting (a double tap), and in the trash.
     */
    fun onShareClick() {
        if (mode != DetailMode.ACTIVE || shareStarting || shareJob?.isActive == true || isSavingToGallery) return
        if (sharePartialQuestion != null || pendingShare != null || isShareUnavailableOpen) return
        val receipt = (content.value as? DetailContent.Loaded)?.receipt ?: return
        shareStarting = true
        shareMessage = null
        checkPagesThenShare(receipt, asked = null)
    }

    /**
     * The question's Share: checks the files again (after a pause or process death the saved numbers may be stale).
     * The same result starts the share sheet with the readable pages; a changed result asks again with the new numbers
     * (or shares every page, or says "No images to share.").
     */
    fun onSharePartialConfirm() {
        val question = sharePartialQuestion ?: return
        if (mode != DetailMode.ACTIVE || isShareRechecking || shareJob?.isActive == true) return
        val receipt = (content.value as? DetailContent.Loaded)?.receipt ?: return
        shareStarting = true
        isShareRechecking = true
        checkPagesThenShare(receipt, asked = question)
    }

    /** Cancel (or Back, or a tap outside) on the question: nothing is shared, and Share works again. */
    fun onSharePartialDismiss() {
        shareJob?.cancel()
        isShareRechecking = false
        sharePartialQuestion = null
        shareStarting = false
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
     * gallery?" (or "Save 2 of 3 pages to gallery?" when some cannot be read), or says "No images to save.". Ignored
     * while a check or save runs or the question is open (a double tap asks once), and in the trash.
     */
    fun onSaveToGalleryClick() {
        if (mode != DetailMode.ACTIVE || saveJob?.isActive == true || isSavingToGallery) return
        if (saveQuestion != null) return
        val receipt = (content.value as? DetailContent.Loaded)?.receipt ?: return
        saveMessage = null
        saveJob = viewModelScope.launch {
            val plan = checkPagesForSaving(receipt) ?: return@launch
            // Not over a write, the note editor or another question that came up meanwhile.
            if (!saveQuestionStillWanted()) return@launch
            saveQuestion = SaveQuestion(plan.leftOut, plan.total)
        }
    }

    /** Cancel (or Back, or a tap outside) on the question: nothing is saved. */
    fun onSaveDismiss() {
        saveQuestion = null
    }

    /**
     * Save in the question: checks the files again (after a pause or process death the saved numbers may be stale);
     * the same result copies the readable pages to the gallery, a changed one asks again.
     */
    fun onSaveConfirm() {
        val question = saveQuestion ?: return
        if (mode != DetailMode.ACTIVE || saveJob?.isActive == true || isSavingToGallery) return
        val receipt = (content.value as? DetailContent.Loaded)?.receipt ?: return
        saveQuestion = null
        preparingSave = true
        saveJob = viewModelScope.launch {
            try {
                val plan = checkPagesForSaving(receipt) ?: return@launch
                if (SaveQuestion(plan.leftOut, plan.total) != question) {
                    saveQuestion = SaveQuestion(plan.leftOut, plan.total)
                    return@launch
                }
                // The screen may have moved on while the files were checked (a write, the note editor, another
                // question): then nothing is saved.
                if (!saveStillWanted()) return@launch
                val pages = plan.pages.map { GalleryPage(it.number, it.file, it.displayName, it.mimeType) }
                galleryJobs.start(receiptId, pages)
            } finally {
                // Read at once, so the button never looks idle between preparing and the job's own state arriving.
                savingHereState = receiptId in galleryJobs.running.value
                preparingSave = false
            }
        }
    }

    fun onSaveMessageShown() {
        saveMessage = null
    }

    /**
     * The readable pages of [receipt] for a save, or null after saying "No images to save." (none readable) or
     * "Couldn't save to gallery. Try again." (the check failed).
     */
    private suspend fun checkPagesForSaving(receipt: ReceiptDetail): SharePlan.Ready? {
        val files = if (receipt.storedPageCount == 0) emptyList() else receipt.pages.map { it.storedFile }
        val plan = try {
            withContext(Dispatchers.IO) {
                ShareRequest.plan(checkSharePages(files), receipt.capturedAtMillis, clock.zone)
            }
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
     * delete is running, and neither the note editor, the move-to-trash question nor a Save to gallery question or
     * dialog is open.
     */
    private fun shareStillWanted(): Boolean {
        val loaded = content.value as? DetailContent.Loaded ?: return false
        return mode == DetailMode.ACTIVE && loaded.trash == null && !isWriting && !isNoteDialogOpen &&
            !isMoveToTrashDialogOpen && saveQuestion == null
    }

    /** The same for Save to gallery's question: also not while Share asks, starts or says it can't share. */
    private fun saveQuestionStillWanted(): Boolean =
        shareStillWanted() && sharePartialQuestion == null && pendingShare == null && !isShareUnavailableOpen

    /** Whether a confirmed save may still start: the same as for its question, the question itself now closed. */
    private fun saveStillWanted(): Boolean = saveQuestionStillWanted()

    private fun checkPagesThenShare(receipt: ReceiptDetail, asked: SharePartialQuestion?) {
        val files = if (receipt.storedPageCount == 0) emptyList() else receipt.pages.map { it.storedFile }
        shareJob = viewModelScope.launch {
            val plan = try {
                withContext(Dispatchers.IO) {
                    ShareRequest.plan(checkSharePages(files), receipt.capturedAtMillis, clock.zone)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not check the pages of receipt $receiptId for sharing", e)
                null
            }
            isShareRechecking = false
            if (!shareStillWanted()) {
                // The screen moved on meanwhile: no question, message or share sheet.
                sharePartialQuestion = null
                shareStarting = false
                return@launch
            }
            when {
                plan == null -> {
                    sharePartialQuestion = null
                    shareStarting = false
                    shareMessage = ShareMessage.FAILED
                }
                plan is SharePlan.NoImages -> {
                    sharePartialQuestion = null
                    shareStarting = false
                    shareMessage = ShareMessage.NO_IMAGES
                }
                plan is SharePlan.Ready &&
                    (plan.leftOut.isEmpty() || SharePartialQuestion(plan.leftOut, plan.total) == asked) -> {
                    sharePartialQuestion = null
                    pendingShare = plan
                }
                plan is SharePlan.Ready -> sharePartialQuestion = SharePartialQuestion(plan.leftOut, plan.total)
            }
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
            when (runInWriteScope(logMessage, write)) {
                true -> Unit
                false -> isWriting = false
                null -> {
                    isWriting = false
                    writeFailure = failure
                }
            }
        }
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

    /** The one place that decides what Room's answer means for this screen (the table in section 6.3). */
    private fun contentFor(row: ReceiptWithPages?): DetailContent {
        if (row == null) return DetailContent.Closed(CloseReason.GONE)
        receiptUuid = row.receipt.uuid
        val deletedAt = row.receipt.deletedAt
        return when (mode) {
            DetailMode.ACTIVE ->
                if (deletedAt != null) DetailContent.Closed(CloseReason.MOVED_TO_TRASH) else DetailContent.Loaded(row.toDetail())
            DetailMode.TRASHED ->
                if (deletedAt == null) {
                    DetailContent.Closed(CloseReason.RESTORED)
                } else {
                    DetailContent.Loaded(
                        row.toDetail(),
                        TrashedReceiptInfo(deletedAt, TrashRetention.daysLeft(deletedAt, clock.millis())),
                    )
                }
        }
    }

    private fun ReceiptWithPages.toDetail(): ReceiptDetail {
        // @Relation does not guarantee an order.
        val stored = pages.sortedBy { it.pageIndex }
        val shown = if (stored.isEmpty()) {
            listOf(DetailPage(key = "no-pages", file = null))
        } else {
            stored.map { page ->
                val storedFile = storedPageFileOrNull(receipt.uuid, page.fileName)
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
            note = receipt.note,
            pages = shown,
            storedPageCount = stored.size,
        )
    }

    /**
     * The page's stored path if its stored name is valid (whether or not the file exists); otherwise null. The screen
     * shows a page only when this file exists ("can't be shown" otherwise).
     */
    private fun storedPageFileOrNull(uuid: String, fileName: String): File? =
        try {
            receiptFiles.pageFile(uuid, fileName)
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
        internal const val KEY_NOTE_ORIGINAL = "note_original"
        internal const val KEY_DISCARD_DIALOG_OPEN = "discard_dialog_open"
        internal const val KEY_MOVE_TO_TRASH_DIALOG_OPEN = "move_to_trash_dialog_open"
        internal const val KEY_DELETE_PERMANENTLY_DIALOG_OPEN = "delete_permanently_dialog_open"
        internal const val KEY_SHARE_LEFT_OUT = "share_left_out"
        internal const val KEY_SHARE_TOTAL = "share_total"
        internal const val KEY_SHARE_UNAVAILABLE_OPEN = "share_unavailable_open"
        internal const val KEY_SAVE_LEFT_OUT = "save_left_out"
        internal const val KEY_SAVE_TOTAL = "save_total"

        fun factory(container: AppContainer, receiptId: Long, mode: DetailMode): ViewModelProvider.Factory = factory(
            receiptId = receiptId,
            mode = mode,
            repository = container.receiptRepository,
            receiptFiles = container.receiptFiles,
            clock = container.clock,
            writeScope = container.appScope,
            onLoadFailed = container::markDatabaseFailed,
            galleryJobs = container.galleryJobs,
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
            galleryJobs: GallerySaveJobs,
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
                    galleryJobs = galleryJobs,
                )
            }
        }
    }
}
