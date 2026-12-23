package com.receiptvault.app.ui.detail

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.ui.ShownValues
import com.receiptvault.app.ui.components.AppBar
import com.receiptvault.app.ui.components.AppButton
import com.receiptvault.app.ui.components.AppButtonSize
import com.receiptvault.app.ui.components.AppButtonStyle
import com.receiptvault.app.ui.components.AppIconButton
import com.receiptvault.app.ui.components.AppSnackbarHost
import com.receiptvault.app.ui.components.BlockingDialog
import com.receiptvault.app.ui.components.ConfirmDialog
import com.receiptvault.app.ui.components.ConfirmStyle
import com.receiptvault.app.ui.components.ProgressDialog
import com.receiptvault.app.ui.components.ReceiptImage
import com.receiptvault.app.ui.error.roundUpToWholeMegabytes
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import com.receiptvault.app.ui.theme.TABULAR_NUMBERS
import java.time.LocalDate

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
    const val DATE = "detail_date"

    /** The one link beside the date: "Check total", "Check date" or "Add note". */
    const val LINK = "detail_link"
    const val EDIT = "detail_edit"

    /** The line under why a value is missing, and its button ("Read again", "Update", "Open download page"). */
    const val STATUS_LINE = "detail_status_line"
    const val STATUS_BUTTON = "detail_status_button"

    /** The editor below the receipt. */
    const val EDITOR = "detail_editor"
    const val EDIT_FIELD = "detail_edit_field"
    const val EDIT_CLEAR = "detail_edit_clear"
    const val EDIT_SAVE = "detail_edit_save"
    const val EDIT_CANCEL = "detail_edit_cancel"
    const val EDIT_ERROR = "detail_edit_error"
    const val SUGGESTION = "detail_edit_suggestion"
    const val CALENDAR = "detail_edit_calendar"
    const val CURRENCY = "detail_edit_currency"
    const val CURRENCY_MENU = "detail_currency_menu"
    const val CURRENCY_MORE = "detail_currency_more"
    const val CURRENCY_LIST = "detail_currency_list"
    const val CURRENCY_SEARCH = "detail_currency_search"
    const val CURRENCY_ROW = "detail_currency_row"
    fun editorTab(tab: EditorTab) = "detail_edit_tab_${tab.name}"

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

    /** The "Can't share" dialog. */
    const val SHARE_UNAVAILABLE_DIALOG = "detail_share_unavailable_dialog"
    const val SHARE_UNAVAILABLE_OK = "detail_share_unavailable_ok"

    /** The info strip's "To gallery" (active mode only). */
    const val SAVE_TO_GALLERY = "detail_save_to_gallery"

    /** "Save 3 pages to gallery?" */
    const val SAVE_QUESTION_DIALOG = "detail_save_question_dialog"
    const val SAVE_CONFIRM = "detail_save_confirm"
    const val SAVE_CANCEL = "detail_save_cancel"

    /** The blocking "Saving…" dialog while a save to the gallery runs. */
    const val SAVING_DIALOG = "detail_saving_dialog"

    /** The "Not enough space" dialog after Save to gallery. */
    const val SAVE_NO_SPACE_DIALOG = "gallery_save_no_space_dialog"
    const val SAVE_NO_SPACE_OK = "gallery_save_no_space_ok"
}

/**
 * The receipt screen: an app bar with Back only and the labelled "Move to trash" (or, in the trash, "Delete
 * permanently" in red); the viewer, where the page lies on the desk colour with the edges of its neighbours peeking in
 * at the sides and an "n / N" pill for several pages (swipe between pages at 1×, pinch or double-tap to zoom,
 * [ZoomablePage]); and the [InfoStrip] below it. While the editor is open ([EditorDock]), it takes the panel's place and
 * the app bar goes, so the receipt stays in view above it. Stateless; all events go to the caller.
 *
 * Two modes:
 * - [trash] null (opened from the list): its values and note can be edited, the receipt's images can be shared (Share) or
 *   saved as copies to the gallery ("To gallery"), and "Move to trash" asks before it moves the receipt to the trash.
 * - [trash] set (opened from the trash): the strip shows the red banner and Restore; nothing can be edited; "Delete
 *   permanently" asks first.
 *
 * @param isWriting a move, restore or permanent delete is running: their buttons are disabled.
 * @param infoExpanded whether the info strip is expanded; [onInfoExpandedChange] asks to change it.
 * @param initialPage the page shown first (the current page is saveable, so it survives rotation and process
 *   death); used by screenshots.
 * @param showShareUnavailable the "Can't share" dialog: no app on the phone can receive images.
 * @param saveQuestion "Save 3 pages to gallery?" is asking.
 * @param isSavingToGallery a save to the gallery runs: the blocking "Saving…" dialog covers the screen and Back does
 *   nothing.
 * @param saveNoSpace the "Not enough space" dialog after a save.
 */
@Composable
fun ReceiptDetailScreen(
    receipt: ReceiptDetail,
    isWriting: Boolean,
    showMoveToTrashDialog: Boolean,
    editor: EditorUi?,
    onBack: () -> Unit,
    onMoveToTrashClick: () -> Unit,
    onMoveToTrashConfirm: () -> Unit,
    onMoveToTrashDismiss: () -> Unit,
    onEditClick: (EditorTab?) -> Unit,
    editorActions: EditorActions,
    modifier: Modifier = Modifier,
    onReadAgainClick: () -> Unit = {},
    onUpdatePlayServicesClick: () -> Unit = {},
    onOpenDownloadPageClick: () -> Unit = {},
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
    showShareUnavailable: Boolean = false,
    onShareUnavailableOk: () -> Unit = {},
    onSaveToGalleryClick: () -> Unit = {},
    isSavingToGallery: Boolean = false,
    saveQuestion: SaveQuestion? = null,
    onSaveConfirm: () -> Unit = {},
    onSaveDismiss: () -> Unit = {},
    saveNoSpace: SaveNoSpace? = null,
    onSaveNoSpaceOk: () -> Unit = {},
) {
    val colors = ReceiptVaultTheme.colors
    val editorUi = editor?.takeIf { trash == null }
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(colors.bg)
            .testTag(ReceiptDetailTestTags.SCREEN),
    ) {
        val stripMaxHeight = maxHeight * 0.6f
        val screenHeight = maxHeight
        val showCurrencyList = editorUi?.showCurrencyList == true
        if (editorUi != null) {
            BackHandler { if (!editorUi.isSaving) editorActions.onCancel() }
        }
        Column(
            Modifier
                .fillMaxSize()
                // Under the list of currencies the screen is neither touched (the list takes every touch) nor read by
                // TalkBack.
                .then(if (showCurrencyList) Modifier.clearAndSetSemantics {} else Modifier),
        ) {
            if (editorUi == null) AppBar(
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
                showing = editorUi?.let { remember(it.editor.tab) { it.editor.position } },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .then(
                        if (editorUi == null) {
                            Modifier
                        } else {
                            // Without the app bar, the receipt starts below the status bar.
                            Modifier
                                .background(colors.desk)
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                        },
                    ),
            )
            if (editorUi != null) {
                EditorDock(editorUi, editorActions, maxHeight = screenHeight)
            } else InfoStrip(
                receipt = receipt,
                trash = trash,
                expanded = infoExpanded,
                onExpandedChange = onInfoExpandedChange,
                isWriting = isWriting,
                onEditClick = onEditClick,
                onReadAgainClick = onReadAgainClick,
                onUpdatePlayServicesClick = onUpdatePlayServicesClick,
                onOpenDownloadPageClick = onOpenDownloadPageClick,
                onShareClick = onShareClick,
                onSaveToGalleryClick = onSaveToGalleryClick,
                onRestoreClick = onRestoreClick,
                maxHeight = stripMaxHeight,
            )
        }
        if (editorUi != null && showCurrencyList) {
            CurrencyListScreen(
                editor = editorUi.editor,
                onPicked = editorActions.onCurrencyPicked,
                onDismiss = editorActions.onCurrencyListDismiss,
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
    if (showShareUnavailable && trash == null) {
        BlockingDialog(
            title = stringResource(R.string.share_unavailable_title),
            message = stringResource(R.string.share_unavailable_message),
            onOk = onShareUnavailableOk,
            modifier = Modifier.testTag(ReceiptDetailTestTags.SHARE_UNAVAILABLE_DIALOG),
            okTag = ReceiptDetailTestTags.SHARE_UNAVAILABLE_OK,
        )
    }
    if (saveQuestion != null && trash == null && editorUi == null) {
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
    if (isSavingToGallery && trash == null) {
        // The screen cannot be left while the copies are written: Back does nothing, here and in the dialog.
        BackHandler {}
        ProgressDialog(
            title = stringResource(R.string.gallery_saving),
            modifier = Modifier.testTag(ReceiptDetailTestTags.SAVING_DIALOG),
        )
    }
    if (saveNoSpace != null && trash == null) {
        GallerySaveNoSpaceDialog(bytesToFree = saveNoSpace.bytesToFree, onOk = onSaveNoSpaceOk)
    }
    if (editorUi != null && editorUi.showDiscardQuestion) {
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
 * "Save 3 pages to gallery?", asked before every save, the title alone: the number of pages that can be read. The first
 * page that can be shown is its thumbnail; Cancel on the left, Save on the right.
 */
@Composable
private fun SaveQuestionDialog(
    receipt: ReceiptDetail,
    question: SaveQuestion,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val first = receipt.pages.firstOrNull { it.file != null } ?: receipt.pages.firstOrNull()
    ConfirmDialog(
        title = pluralStringResource(R.plurals.gallery_save_question_title, question.count, question.count),
        message = null,
        confirmLabel = stringResource(R.string.gallery_save_confirm),
        dismissLabel = stringResource(R.string.gallery_save_cancel),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        // Nothing on the phone is removed: ink, not red.
        confirmStyle = ConfirmStyle.Ink,
        thumbnail = {
            ReceiptImage(file = first?.file ?: first?.storedFile, modifier = Modifier.fillMaxSize())
        },
        modifier = Modifier.testTag(ReceiptDetailTestTags.SAVE_QUESTION_DIALOG),
        confirmTag = ReceiptDetailTestTags.SAVE_CONFIRM,
        dismissTag = ReceiptDetailTestTags.SAVE_CANCEL,
    )
}

/**
 * "Not enough space" / "Free 12 MB, then try again." (how much more the pages need, when the free space is known;
 * otherwise the title alone) / OK.
 */
@Composable
private fun GallerySaveNoSpaceDialog(bytesToFree: Long?, onOk: () -> Unit) {
    val context = LocalContext.current
    val message = bytesToFree?.let {
        stringResource(R.string.gallery_save_no_space_free, Formatter.formatShortFileSize(context, roundUpToWholeMegabytes(it)))
    }
    BlockingDialog(
        title = stringResource(R.string.no_space_title),
        message = message,
        onOk = onOk,
        modifier = Modifier.testTag(ReceiptDetailTestTags.SAVE_NO_SPACE_DIALOG),
        okTag = ReceiptDetailTestTags.SAVE_NO_SPACE_OK,
    )
}

/**
 * The pages on the desk. Each page is inset from the sides, so the gutters can show that a neighbour exists (its paper
 * edge peeks in) and a zoomed page stays clipped to its own bounds; page swipes work only at 1×.
 *
 * @param showing the page and the part of it to show whenever it changes (the editor's value), or null.
 */
@Composable
private fun Viewer(
    receipt: ReceiptDetail,
    initialPage: Int,
    snackbarHostState: SnackbarHostState,
    showing: PaperPosition?,
    modifier: Modifier = Modifier,
) {
    val colors = ReceiptVaultTheme.colors
    val pageCount = receipt.pages.size
    val pagerState = rememberPagerState(initialPage = initialPage) { pageCount }
    var currentPageZoomed by remember { mutableStateOf(false) }
    val several = pageCount > 1
    LaunchedEffect(showing) {
        if (showing != null && showing.page < pageCount) pagerState.scrollToPage(showing.page)
    }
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
                showing = showing?.takeIf { it.page == index },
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
                values = ShownValues("City Hardware", "$42.85", LocalDate.of(2026, 11, 28)),
                status = null,
                note = "Lunch with the team",
                pages = listOf(DetailPage("0", null), DetailPage("1", null)),
                storedPageCount = 2,
            ),
            isWriting = false,
            showMoveToTrashDialog = false,
            editor = null,
            onBack = {},
            onMoveToTrashClick = {},
            onMoveToTrashConfirm = {},
            onMoveToTrashDismiss = {},
            onEditClick = {},
            editorActions = EditorActions(),
        )
    }
}
