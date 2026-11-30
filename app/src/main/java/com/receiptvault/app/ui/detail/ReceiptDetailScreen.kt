package com.receiptvault.app.ui.detail

import android.icu.text.ListFormatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.ui.components.AppBar
import com.receiptvault.app.ui.components.AppButton
import com.receiptvault.app.ui.components.AppButtonSize
import com.receiptvault.app.ui.components.AppButtonStyle
import com.receiptvault.app.ui.components.AppIconButton
import com.receiptvault.app.ui.components.AppSnackbarHost
import com.receiptvault.app.ui.components.BlockingDialog
import com.receiptvault.app.ui.components.ConfirmDialog
import com.receiptvault.app.ui.components.ConfirmStyle
import com.receiptvault.app.ui.components.GuardTheScreenBeneathOnClose
import com.receiptvault.app.ui.components.ReceiptImage
import com.receiptvault.app.ui.components.tapGuard
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import com.receiptvault.app.ui.theme.TABULAR_NUMBERS

object ReceiptDetailTestTags {
    const val SCREEN = "detail_screen"
    const val BACK = "detail_back"
    const val MOVE_TO_TRASH = "detail_move_to_trash"
    const val PAGER = "detail_pager"

    /** The "n / N" pill (TalkBack: "Page n of N"). */
    const val PAGE_LABEL = "detail_page_label"
    const val TIME_LINE = "detail_time_line"
    const val PAGE_UNAVAILABLE = "detail_page_unavailable"
    const val INFO_STRIP = "detail_info_strip"
    const val NOTE = "detail_note"
    const val EDIT_NOTE = "detail_edit_note"

    /** The full-screen note editor. */
    const val NOTE_DIALOG = "detail_note_dialog"
    const val NOTE_FIELD = "detail_note_field"
    const val NOTE_SAVE = "detail_note_save"

    /** The editor's ✕. */
    const val NOTE_CANCEL = "detail_note_cancel"
    const val NOTE_ERROR = "detail_note_error"
    const val DISCARD_DIALOG = "detail_discard_dialog"
    const val DISCARD_CONFIRM = "detail_discard_confirm"
    const val DISCARD_KEEP = "detail_discard_keep"
    const val MOVE_TO_TRASH_DIALOG = "detail_move_to_trash_dialog"
    const val MOVE_TO_TRASH_CONFIRM = "detail_move_to_trash_confirm"
    const val MOVE_TO_TRASH_CANCEL = "detail_move_to_trash_cancel"
    const val TRASH_BANNER = "detail_trash_banner"
    const val MOVED_TO_TRASH_LINE = "detail_moved_to_trash_line"
    const val RESTORE = "detail_restore"
    const val DELETE_PERMANENTLY = "detail_delete_permanently"
    const val DELETE_PERMANENTLY_DIALOG = "detail_delete_permanently_dialog"
    const val DELETE_PERMANENTLY_CONFIRM = "detail_delete_permanently_confirm"
    const val DELETE_PERMANENTLY_CANCEL = "detail_delete_permanently_cancel"

    /** The info strip's Share (active mode only). */
    const val SHARE = "detail_share"

    /** "Share 2 of 3 pages?" */
    const val SHARE_PARTIAL_DIALOG = "detail_share_partial_dialog"
    const val SHARE_PARTIAL_CONFIRM = "detail_share_partial_confirm"
    const val SHARE_PARTIAL_CANCEL = "detail_share_partial_cancel"

    /** F3's "Can't share". */
    const val SHARE_UNAVAILABLE_DIALOG = "detail_share_unavailable_dialog"
    const val SHARE_UNAVAILABLE_OK = "detail_share_unavailable_ok"

    /** The info strip's "To gallery" (active mode only). */
    const val SAVE_TO_GALLERY = "detail_save_to_gallery"

    /** "Save 3 pages to gallery?" / "Save 2 of 3 pages to gallery?" */
    const val SAVE_QUESTION_DIALOG = "detail_save_question_dialog"
    const val SAVE_CONFIRM = "detail_save_confirm"
    const val SAVE_CANCEL = "detail_save_cancel"

    /** F3's "Not enough space" after Save to gallery. */
    const val SAVE_NO_SPACE_DIALOG = "detail_save_no_space_dialog"
    const val SAVE_NO_SPACE_OK = "detail_save_no_space_ok"
}

/** The note editor's state, or no editor at all (null). */
@Immutable
data class NoteEditorState(
    val text: String,
    /** A write is running: ✕, Save and Back are disabled, Save says "Saving…" and the text cannot change. */
    val isSaving: Boolean,
    /** The last write failed: "Couldn't save the note." is shown, with [text] still in the field. */
    val showError: Boolean,
    /** "Discard changes?" is asking (F2). */
    val showDiscardQuestion: Boolean = false,
)

/**
 * The receipt screen (docs/plans/step-4b-ui-polish.md, sections 1, 2.2 and 2.4): an app bar with Back only and the
 * labelled "Move to trash" (or, in the trash, "Delete permanently" in red); the viewer, where the page lies on the
 * desk colour with the edges of its neighbours peeking in at the sides and an "n / N" pill for several pages (swipe
 * between pages at 1×, pinch or double-tap to zoom, [ZoomablePage]); and the [InfoStrip] below it. The note editor
 * is a full-screen layer over the screen. Stateless; all events go to the caller.
 *
 * Two modes (docs/plans/step-3c-trash.md, section 6.3):
 * - [trash] null (opened from the list): the note can be edited, the receipt's images can be shared (Share, step 4c)
 *   or saved as copies to the gallery ("To gallery", step 4c section 10), and "Move to trash" asks before it moves the
 *   receipt to the trash.
 * - [trash] set (opened from the trash): the strip shows the red banner and Restore; the note is read only; "Delete
 *   permanently" asks first.
 *
 * @param isWriting a move, restore or permanent delete is running: their buttons are disabled.
 * @param infoExpanded whether the info strip is expanded; [onInfoExpandedChange] asks to change it.
 * @param initialPage the page shown first (the current page is saveable, so it survives rotation and process
 *   death); used by screenshots.
 * @param sharePartialQuestion "Share 2 of 3 pages?" is asking (some pages cannot be read); its buttons are disabled
 *   while [isShareRechecking].
 * @param showShareUnavailable F3's "Can't share": no app on the phone can receive images.
 * @param saveQuestion "Save … to gallery?" is asking; [isSavingToGallery] shows progress on "To gallery";
 *   [showSaveNoSpace] is F3's "Not enough space".
 */
@Composable
fun ReceiptDetailScreen(
    receipt: ReceiptDetail,
    isWriting: Boolean,
    showMoveToTrashDialog: Boolean,
    noteEditor: NoteEditorState?,
    onBack: () -> Unit,
    onMoveToTrashClick: () -> Unit,
    onMoveToTrashConfirm: () -> Unit,
    onMoveToTrashDismiss: () -> Unit,
    onEditNoteClick: () -> Unit,
    onNoteTextChange: (String) -> Unit,
    onNoteSave: () -> Unit,
    onNoteCancel: () -> Unit,
    modifier: Modifier = Modifier,
    onDiscardKeepEditing: () -> Unit = {},
    onDiscardConfirm: () -> Unit = {},
    infoExpanded: Boolean = false,
    onInfoExpandedChange: (Boolean) -> Unit = {},
    trash: TrashedReceiptInfo? = null,
    showDeletePermanentlyDialog: Boolean = false,
    onRestoreClick: () -> Unit = {},
    onDeletePermanentlyClick: () -> Unit = {},
    onDeletePermanentlyConfirm: () -> Unit = {},
    onDeletePermanentlyDismiss: () -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    initialPage: Int = 0,
    onShareClick: () -> Unit = {},
    sharePartialQuestion: SharePartialQuestion? = null,
    isShareRechecking: Boolean = false,
    onSharePartialConfirm: () -> Unit = {},
    onSharePartialDismiss: () -> Unit = {},
    showShareUnavailable: Boolean = false,
    onShareUnavailableOk: () -> Unit = {},
    onSaveToGalleryClick: () -> Unit = {},
    isSavingToGallery: Boolean = false,
    saveQuestion: SaveQuestion? = null,
    onSaveConfirm: () -> Unit = {},
    onSaveDismiss: () -> Unit = {},
    showSaveNoSpace: Boolean = false,
    onSaveNoSpaceOk: () -> Unit = {},
) {
    val colors = ReceiptVaultTheme.colors
    val editor = noteEditor?.takeIf { trash == null }
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag(ReceiptDetailTestTags.SCREEN),
    ) {
        val stripMaxHeight = maxHeight * 0.6f
        Column(
            Modifier
                .fillMaxSize()
                // Under the editor the screen is neither touched (the editor takes every touch) nor read by TalkBack.
                .then(if (editor != null) Modifier.clearAndSetSemantics {} else Modifier),
        ) {
            AppBar(
                title = null,
                navigationIcon = {
                    AppIconButton(
                        icon = R.drawable.ic_back,
                        contentDescription = stringResource(R.string.detail_back),
                        onClick = onBack,
                        modifier = Modifier.testTag(ReceiptDetailTestTags.BACK),
                    )
                },
                actions = {
                    if (trash == null) {
                        AppButton(
                            text = stringResource(R.string.detail_move_to_trash),
                            onClick = onMoveToTrashClick,
                            style = AppButtonStyle.InkOutlined,
                            size = AppButtonSize.Small,
                            icon = R.drawable.ic_bin_in,
                            enabled = !isWriting,
                            modifier = Modifier.testTag(ReceiptDetailTestTags.MOVE_TO_TRASH),
                        )
                    } else {
                        AppButton(
                            text = stringResource(R.string.delete_permanently),
                            onClick = onDeletePermanentlyClick,
                            style = AppButtonStyle.RedText,
                            size = AppButtonSize.Small,
                            enabled = !isWriting,
                            modifier = Modifier.testTag(ReceiptDetailTestTags.DELETE_PERMANENTLY),
                        )
                    }
                },
            )
            Viewer(
                receipt = receipt,
                initialPage = initialPage,
                snackbarHostState = snackbarHostState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
            InfoStrip(
                receipt = receipt,
                trash = trash,
                expanded = infoExpanded,
                onExpandedChange = onInfoExpandedChange,
                isWriting = isWriting,
                onEditNoteClick = onEditNoteClick,
                onShareClick = onShareClick,
                onSaveToGalleryClick = onSaveToGalleryClick,
                isSavingToGallery = isSavingToGallery,
                onRestoreClick = onRestoreClick,
                maxHeight = stripMaxHeight,
            )
        }
        if (editor != null) {
            NoteEditor(
                state = editor,
                onTextChange = onNoteTextChange,
                onSave = onNoteSave,
                onCancel = onNoteCancel,
            )
        }
    }
    if (showMoveToTrashDialog && trash == null) {
        ConfirmDialog(
            title = stringResource(R.string.move_to_trash_dialog_title),
            message = stringResource(R.string.move_to_trash_dialog_message),
            confirmLabel = stringResource(R.string.move_to_trash_dialog_confirm),
            dismissLabel = stringResource(R.string.delete_dialog_cancel),
            onConfirm = onMoveToTrashConfirm,
            onDismiss = onMoveToTrashDismiss,
            // Reversible: the trash is the way back, so ink, not red.
            confirmStyle = ConfirmStyle.Ink,
            thumbnail = { DialogThumbnail(receipt) },
            modifier = Modifier.testTag(ReceiptDetailTestTags.MOVE_TO_TRASH_DIALOG),
            confirmTag = ReceiptDetailTestTags.MOVE_TO_TRASH_CONFIRM,
            dismissTag = ReceiptDetailTestTags.MOVE_TO_TRASH_CANCEL,
        )
    }
    if (showDeletePermanentlyDialog && trash != null) {
        ConfirmDialog(
            title = stringResource(R.string.delete_permanently_dialog_title),
            message = if (receipt.storedPageCount > 0) {
                pluralStringResource(R.plurals.delete_dialog_message, receipt.storedPageCount, receipt.storedPageCount)
            } else {
                stringResource(R.string.delete_dialog_message_no_pages)
            },
            confirmLabel = stringResource(R.string.delete_dialog_confirm),
            dismissLabel = stringResource(R.string.delete_dialog_cancel),
            onConfirm = onDeletePermanentlyConfirm,
            onDismiss = onDeletePermanentlyDismiss,
            confirmStyle = ConfirmStyle.Red,
            thumbnail = { DialogThumbnail(receipt) },
            modifier = Modifier.testTag(ReceiptDetailTestTags.DELETE_PERMANENTLY_DIALOG),
            confirmTag = ReceiptDetailTestTags.DELETE_PERMANENTLY_CONFIRM,
            dismissTag = ReceiptDetailTestTags.DELETE_PERMANENTLY_CANCEL,
        )
    }
    if (sharePartialQuestion != null && trash == null && editor == null) {
        // A changed question (the files were checked again) is a new dialog, so it ignores taps for a moment again.
        key(sharePartialQuestion) {
            SharePartialDialog(
                receipt = receipt,
                question = sharePartialQuestion,
                enabled = !isShareRechecking,
                onConfirm = onSharePartialConfirm,
                onDismiss = onSharePartialDismiss,
            )
        }
    }
    if (showShareUnavailable && trash == null) {
        BlockingDialog(
            title = stringResource(R.string.share_unavailable_title),
            message = stringResource(R.string.share_unavailable_message),
            onOk = onShareUnavailableOk,
            modifier = Modifier.testTag(ReceiptDetailTestTags.SHARE_UNAVAILABLE_DIALOG),
            okTag = ReceiptDetailTestTags.SHARE_UNAVAILABLE_OK,
        )
    }
    if (saveQuestion != null && trash == null && editor == null) {
        // A changed question (the files were checked again) is a new dialog, so it ignores taps for a moment again.
        key(saveQuestion) {
            SaveQuestionDialog(
                receipt = receipt,
                question = saveQuestion,
                onConfirm = onSaveConfirm,
                onDismiss = onSaveDismiss,
            )
        }
    }
    if (showSaveNoSpace && trash == null) {
        BlockingDialog(
            title = stringResource(R.string.gallery_save_no_space_title),
            message = stringResource(R.string.gallery_save_no_space_message),
            onOk = onSaveNoSpaceOk,
            modifier = Modifier.testTag(ReceiptDetailTestTags.SAVE_NO_SPACE_DIALOG),
            okTag = ReceiptDetailTestTags.SAVE_NO_SPACE_OK,
        )
    }
    if (editor != null && editor.showDiscardQuestion) {
        ConfirmDialog(
            title = stringResource(R.string.discard_dialog_title),
            message = stringResource(R.string.discard_dialog_message),
            confirmLabel = stringResource(R.string.discard_dialog_confirm),
            dismissLabel = stringResource(R.string.discard_dialog_keep),
            onConfirm = onDiscardConfirm,
            onDismiss = onDiscardKeepEditing,
            // The typed text cannot be brought back.
            confirmStyle = ConfirmStyle.Red,
            modifier = Modifier.testTag(ReceiptDetailTestTags.DISCARD_DIALOG),
            confirmTag = ReceiptDetailTestTags.DISCARD_CONFIRM,
            dismissTag = ReceiptDetailTestTags.DISCARD_KEEP,
        )
    }
}

/** The receipt's first page as the confirmation's 48 × 64 dp thumbnail ("No image" when it has none). */
@Composable
private fun DialogThumbnail(receipt: ReceiptDetail) {
    ReceiptImage(file = receipt.pages.firstOrNull()?.file, modifier = Modifier.fillMaxSize())
}

/**
 * "Share 2 of 3 pages?" / "Page 2 is missing." (docs/plans/step-4c-share-receipt.md, section 1, item 6), with the
 * first page that is shared as its thumbnail; Cancel on the left, Share on the right. The unreadable page numbers are
 * listed the locale's way ("2 and 3").
 */
@Composable
private fun SharePartialDialog(
    receipt: ReceiptDetail,
    question: SharePartialQuestion,
    enabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val pages = ListFormatter.getInstance(locale).format(question.leftOut.map { String.format(locale, "%d", it) })
    val firstShared = receipt.pages.filterIndexed { index, _ -> (index + 1) !in question.leftOut }.firstOrNull()
    ConfirmDialog(
        title = pluralStringResource(
            R.plurals.share_partial_title,
            question.total,
            question.sharedCount,
            question.total,
        ),
        message = pluralStringResource(R.plurals.share_partial_message, question.leftOut.size, pages),
        confirmLabel = stringResource(R.string.share_partial_confirm),
        dismissLabel = stringResource(R.string.share_partial_cancel),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        // Nothing is removed or changed: ink, not red.
        confirmStyle = ConfirmStyle.Ink,
        thumbnail = {
            ReceiptImage(file = firstShared?.file ?: firstShared?.storedFile, modifier = Modifier.fillMaxSize())
        },
        enabled = enabled,
        modifier = Modifier.testTag(ReceiptDetailTestTags.SHARE_PARTIAL_DIALOG),
        confirmTag = ReceiptDetailTestTags.SHARE_PARTIAL_CONFIRM,
        dismissTag = ReceiptDetailTestTags.SHARE_PARTIAL_CANCEL,
    )
}

/**
 * "Save 3 pages to gallery?" / "Other apps and photo backups can see the copies. Deleting the receipt won't delete
 * them." (docs/plans/step-4c-share-receipt.md, section 10.1, item 2), asked before every save; with unreadable pages
 * "Save 2 of 3 pages to gallery?" with "Page 2 is missing." above that line (the one question with three short lines,
 * because both warnings matter). The first page that is saved is its thumbnail; Cancel on the left, Save on the right.
 */
@Composable
private fun SaveQuestionDialog(
    receipt: ReceiptDetail,
    question: SaveQuestion,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val firstSaved = receipt.pages.filterIndexed { index, _ -> (index + 1) !in question.leftOut }.firstOrNull()
    val warning = stringResource(R.string.gallery_save_question_message)
    val title: String
    val message: String
    if (question.leftOut.isEmpty()) {
        title = pluralStringResource(R.plurals.gallery_save_question_title, question.savedCount, question.savedCount)
        message = warning
    } else {
        val pages = ListFormatter.getInstance(locale).format(question.leftOut.map { String.format(locale, "%d", it) })
        title = pluralStringResource(R.plurals.gallery_save_partial_title, question.total, question.savedCount, question.total)
        message = pluralStringResource(R.plurals.share_partial_message, question.leftOut.size, pages) + "\n" + warning
    }
    ConfirmDialog(
        title = title,
        message = message,
        confirmLabel = stringResource(R.string.gallery_save_confirm),
        dismissLabel = stringResource(R.string.gallery_save_cancel),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        // Nothing on the phone is removed: ink, not red.
        confirmStyle = ConfirmStyle.Ink,
        thumbnail = {
            ReceiptImage(file = firstSaved?.file ?: firstSaved?.storedFile, modifier = Modifier.fillMaxSize())
        },
        modifier = Modifier.testTag(ReceiptDetailTestTags.SAVE_QUESTION_DIALOG),
        confirmTag = ReceiptDetailTestTags.SAVE_CONFIRM,
        dismissTag = ReceiptDetailTestTags.SAVE_CANCEL,
    )
}

/**
 * The pages on the desk. Each page is inset from the sides, so the gutters can show that a neighbour exists (its
 * paper edge peeks in) and a zoomed page stays clipped to its own bounds; page swipes work only at 1× (risk R6).
 */
@Composable
private fun Viewer(
    receipt: ReceiptDetail,
    initialPage: Int,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val colors = ReceiptVaultTheme.colors
    val pageCount = receipt.pages.size
    val pagerState = rememberPagerState(initialPage = initialPage) { pageCount }
    var currentPageZoomed by remember { mutableStateOf(false) }
    val several = pageCount > 1
    Box(
        modifier
            .background(colors.desk)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        if (several) {
            if (pagerState.currentPage > 0) Peek(Modifier.align(Alignment.CenterStart), start = true)
            if (pagerState.currentPage < pageCount - 1) Peek(Modifier.align(Alignment.CenterEnd), start = false)
        }
        HorizontalPager(
            state = pagerState,
            key = { index -> receipt.pages[index].key },
            beyondViewportPageCount = 0,
            // While zoomed, drags move the page instead of changing page.
            userScrollEnabled = !currentPageZoomed,
            contentPadding = PaddingValues(
                start = PageGutter,
                end = PageGutter,
                top = 12.dp,
                // Room for the pill, so it never covers the bottom of a page.
                bottom = if (several) 44.dp else 12.dp,
            ),
            pageSpacing = PageGutter,
            modifier = Modifier
                .fillMaxSize()
                .testTag(ReceiptDetailTestTags.PAGER),
        ) { index ->
            ZoomablePage(
                file = receipt.pages[index].file,
                contentDescription = stringResource(R.string.detail_page_label, index + 1, pageCount),
                isCurrent = index == pagerState.settledPage,
                onZoomedChange = { zoomed -> currentPageZoomed = zoomed },
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (several) {
            PagePill(
                current = pagerState.currentPage + 1,
                count = pageCount,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp),
            )
        }
        AppSnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
    }
}

/** The space between a page and the viewer's side (and between two pages). */
private val PageGutter = 16.dp

/**
 * A neighbouring page's paper edge, in the gutter on its side. Decorative. In light mode it is opaque paper with a
 * hairline outline, so it stands out from the light desk; in dark mode it is faded paper without one.
 */
@Composable
private fun Peek(modifier: Modifier, start: Boolean) {
    val colors = ReceiptVaultTheme.colors
    val shape = if (start) {
        RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp)
    } else {
        RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp)
    }
    Box(
        modifier
            .width(8.dp)
            .fillMaxHeight(0.6f)
            .clip(shape)
            .background(colors.peek)
            .border(1.dp, colors.peekLine, shape),
    )
}

/** "1 / 2", announced as "Page 1 of 2" whenever it changes. */
@Composable
private fun PagePill(current: Int, count: Int, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.detail_page_label, current, count)
    Text(
        text = stringResource(R.string.detail_page_pill, current, count),
        style = ReceiptVaultTheme.type.meta.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = TABULAR_NUMBERS),
        color = ReceiptVaultTheme.colors.pillText,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(ReceiptVaultTheme.colors.pill)
            .padding(horizontal = 10.dp, vertical = 3.dp)
            .semantics {
                contentDescription = description
                liveRegion = LiveRegionMode.Polite
            }
            .testTag(ReceiptDetailTestTags.PAGE_LABEL),
    )
}

/**
 * The full-screen note editor (✕, "Note", Save): a layer over the receipt screen inside its navigation entry, with its
 * own Back. ✕ and Back call [onCancel] (which asks "Discard changes?" when the text changed). While saving, ✕, Save
 * and Back are disabled (Back is still taken, so it never leaves the screen), Save says "Saving…" and the text cannot
 * change. A failed save keeps the text and shows "Couldn't save the note." under it.
 *
 * What you see is what you tap: the editor ignores taps for a moment after it opens, and when it closes the receipt
 * screen does ([GuardTheScreenBeneathOnClose]), so the second tap of a double tap on Save or ✕ never presses "Move to
 * trash" or Back beneath them.
 */
@Composable
private fun NoteEditor(
    state: NoteEditorState,
    onTextChange: (String) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = ReceiptVaultTheme.colors
    val type = ReceiptVaultTheme.type
    val title = stringResource(R.string.note_dialog_title)
    BackHandler { if (!state.isSaving) onCancel() }
    GuardTheScreenBeneathOnClose()
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.bg)
            // Takes every touch, so nothing beneath reacts.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
            .tapGuard()
            .semantics { paneTitle = title }
            .testTag(ReceiptDetailTestTags.NOTE_DIALOG),
    ) {
        AppBar(
            title = title,
            navigationIcon = {
                AppIconButton(
                    icon = R.drawable.ic_close,
                    contentDescription = stringResource(R.string.note_dialog_cancel),
                    onClick = onCancel,
                    enabled = !state.isSaving,
                    modifier = Modifier.testTag(ReceiptDetailTestTags.NOTE_CANCEL),
                )
            },
            actions = {
                AppButton(
                    text = stringResource(if (state.isSaving) R.string.note_saving else R.string.note_dialog_save),
                    onClick = onSave,
                    style = AppButtonStyle.Accent,
                    size = AppButtonSize.Small,
                    enabled = !state.isSaving,
                    modifier = Modifier.testTag(ReceiptDetailTestTags.NOTE_SAVE),
                )
            },
        )
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                // Above the keyboard and the navigation bar.
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val focusRequester = remember { FocusRequester() }
            val inspection = LocalInspectionMode.current
            // "Edit note" opens the keyboard at once (not in screenshots, where a blinking cursor is not wanted).
            LaunchedEffect(Unit) { if (!inspection) focusRequester.requestFocus() }
            val fieldShape = RoundedCornerShape(10.dp)
            // The value-based overload on purpose: the draft lives in the view model's saved state (it survives
            // process death) and the view model decides which changes it takes. The TextFieldState overload would hold
            // a second copy of the text in the composition that could drift from the draft.
            @Suppress("DEPRECATION")
            BasicTextField(
                value = state.text,
                onValueChange = onTextChange,
                readOnly = state.isSaving,
                textStyle = type.body.copy(color = colors.ink),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .clip(fieldShape)
                    .background(colors.surface)
                    .border(2.dp, colors.accent, fieldShape)
                    .padding(12.dp)
                    .testTag(ReceiptDetailTestTags.NOTE_FIELD),
            )
            if (state.showError) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_alert),
                        contentDescription = null,
                        tint = colors.red,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.note_save_failed),
                        style = type.body.copy(fontWeight = FontWeight.Medium),
                        color = colors.red,
                        modifier = Modifier
                            .testTag(ReceiptDetailTestTags.NOTE_ERROR)
                            .semantics { liveRegion = LiveRegionMode.Assertive },
                    )
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun ReceiptDetailScreenPreview() {
    ReceiptVaultTheme {
        ReceiptDetailScreen(
            receipt = ReceiptDetail(
                id = 1,
                uuid = "preview",
                source = "import",
                capturedAtMillis = 1_794_000_000_000,
                addedAtMillis = 1_795_000_000_000,
                timeLines = receiptTimeLines("import", 1_794_000_000_000, 1_795_000_000_000),
                note = "Lunch with the team",
                pages = listOf(DetailPage("0", null), DetailPage("1", null)),
                storedPageCount = 2,
            ),
            isWriting = false,
            showMoveToTrashDialog = false,
            noteEditor = null,
            onBack = {},
            onMoveToTrashClick = {},
            onMoveToTrashConfirm = {},
            onMoveToTrashDismiss = {},
            onEditNoteClick = {},
            onNoteTextChange = {},
            onNoteSave = {},
            onNoteCancel = {},
        )
    }
}
