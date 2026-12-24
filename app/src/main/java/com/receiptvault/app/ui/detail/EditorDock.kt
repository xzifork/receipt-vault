package com.receiptvault.app.ui.detail

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.data.ShownCurrency
import com.receiptvault.app.data.StoredValues
import com.receiptvault.app.ui.components.AppButton
import com.receiptvault.app.ui.components.AppButtonSize
import com.receiptvault.app.ui.components.AppButtonStyle
import com.receiptvault.app.ui.components.AppIconButton
import com.receiptvault.app.ui.components.UNSURE_MARK
import com.receiptvault.app.ui.components.scrollEdgeFades
import com.receiptvault.app.ui.components.spokenValue
import com.receiptvault.app.ui.components.tapGuard
import com.receiptvault.app.ui.editableAmount
import com.receiptvault.app.ui.fullDay
import com.receiptvault.app.ui.shownAmount
import com.receiptvault.app.ui.shownSign
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultTheme
import com.receiptvault.app.ui.theme.TABULAR_NUMBERS
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.filterNotNull

/** What the editor's events do; see [ReceiptDetailViewModel]. */
class EditorActions(
    val onTabClick: (EditorTab) -> Unit = {},
    val onTextChange: (String) -> Unit = {},
    val onSuggestionClick: (value: String) -> Unit = {},
    /** The keyboard's key: the next missing or marked value, else Save. */
    val onKey: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onCurrencyPicked: (ShownCurrency) -> Unit = {},
    val onCurrencyListOpen: () -> Unit = {},
    val onCurrencyListDismiss: () -> Unit = {},
)

/** The editor and what happens around it. */
data class EditorUi(
    val editor: ReceiptEditor,
    /** Save runs: nothing can be changed and Save says "Saving…". */
    val isSaving: Boolean = false,
    /** The last Save failed. */
    val showSaveError: Boolean = false,
    val showDiscardQuestion: Boolean = false,
    val showCurrencyList: Boolean = false,
    /** The day the receipt was added, where the calendar opens without a date, and today, its last day. */
    val addedOn: LocalDate,
    val today: LocalDate,
)

/**
 * The editor, below the receipt and above the keyboard: ✕, the tabs Merchant, Total, Date and Note (with "?" for a value
 * that may be wrong and a dot for a changed one) and Save; one field; up to three likely values as buttons; for the date a
 * calendar instead of the keyboard. With a large font the tabs have their own row.
 *
 * It takes at most two thirds of the height that the status bar and the keyboard leave (for the date three quarters, so a
 * whole month fits), so the receipt stays in view, and scrolls below its tabs. An error may take the rest of the height,
 * and it and the field are brought into view. What you see is what you tap: it ignores taps for a moment after it opens.
 */
@Composable
internal fun EditorDock(ui: EditorUi, actions: EditorActions, screenHeight: Dp, modifier: Modifier = Modifier) {
    val colors = ReceiptVaultTheme.colors
    val editor = ui.editor
    val title = stringResource(R.string.edit_title)
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val bottom = insets.calculateBottomPadding()
    val error = when {
        editor.tab == EditorTab.TOTAL && editor.isAmountInvalid -> R.string.edit_invalid_amount
        ui.showSaveError -> R.string.edit_save_failed
        else -> null
    }
    // Above the keyboard an error may need all the height there is.
    val needsAll = error != null && editor.tab != EditorTab.DATE
    val part = if (needsAll) 1f else if (editor.tab == EditorTab.DATE) DATE_MAX_PART else MAX_PART
    val maxHeight = bottom + (screenHeight - insets.calculateTopPadding() - bottom) * part
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .background(colors.surface)
            .drawBehind {
                val line = 1.dp.toPx()
                drawLine(colors.hairline, Offset(0f, line / 2), Offset(size.width, line / 2), strokeWidth = line)
            }
            .tapGuard()
            .semantics { paneTitle = title }
            .testTag(ReceiptDetailTestTags.EDITOR)
            // Above the keyboard and the navigation bar.
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)),
    ) {
        DockHeader(
            close = {
                AppIconButton(
                    icon = R.drawable.ic_close,
                    contentDescription = stringResource(R.string.edit_close),
                    onClick = actions.onCancel,
                    enabled = !ui.isSaving,
                    modifier = Modifier.testTag(ReceiptDetailTestTags.EDIT_CANCEL),
                )
            },
            tabs = {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    EditorTab.entries.forEach { tab -> DockTab(tab, editor, onTabClick = { actions.onTabClick(tab) }) }
                }
            },
            save = {
                AppButton(
                    text = stringResource(
                        when {
                            ui.isSaving -> R.string.edit_saving
                            editor.hasOtherChanges -> R.string.edit_save_all
                            else -> R.string.edit_save
                        },
                    ),
                    onClick = actions.onSave,
                    style = AppButtonStyle.Accent,
                    size = AppButtonSize.Small,
                    enabled = !ui.isSaving,
                    modifier = Modifier.testTag(ReceiptDetailTestTags.EDIT_SAVE),
                )
            },
            longSaves = {
                for (label in listOf(R.string.edit_save_all, R.string.edit_saving)) {
                    AppButton(stringResource(label), onClick = {}, size = AppButtonSize.Small, modifier = Modifier.clearAndSetSemantics {})
                }
            },
        )
        val scroll = rememberScrollState()
        Column(
            Modifier
                .weight(1f, fill = false)
                // Not over the error, which may stand at the very end.
                .then(if (needsAll) Modifier else Modifier.scrollEdgeFades(scroll, colors.surface))
                .verticalScroll(scroll),
        ) {
            val field = remember { BringIntoViewRequester() }
            val message = remember { BringIntoViewRequester() }
            LaunchedEffect(error) {
                if (error == null) return@LaunchedEffect
                field.bringIntoView()
                // When the two do not fit, the message.
                message.bringIntoView()
            }
            Column(Modifier.bringIntoViewRequester(field)) {
                FieldBox(isError = error == R.string.edit_invalid_amount) {
                    if (editor.tab == EditorTab.TOTAL) CurrencyPart(editor, ui.isSaving, actions)
                    if (editor.tab == EditorTab.DATE) DateField(editor.pickedDate) else TextPart(ui, actions)
                    if (editor.value(editor.tab).text.isNotEmpty()) {
                        AppIconButton(
                            icon = R.drawable.ic_clear,
                            contentDescription = stringResource(R.string.edit_clear),
                            onClick = { actions.onTextChange("") },
                            enabled = !ui.isSaving,
                            modifier = Modifier.testTag(ReceiptDetailTestTags.EDIT_CLEAR),
                        )
                    }
                }
                if (error != null) FieldError(error, Modifier.bringIntoViewRequester(message))
            }
            SuggestionRow(editor, enabled = !ui.isSaving, onClick = actions.onSuggestionClick)
            if (editor.tab == EditorTab.DATE) {
                Calendar(editor.pickedDate, ui.addedOn, ui.today, onPicked = { actions.onTextChange(it.toString()) })
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** The part of the free height the editor may take. */
private const val MAX_PART = 2f / 3
private const val DATE_MAX_PART = 3f / 4

/**
 * ✕, the tabs and Save on one row, or the tabs on their own row below when they do not fit between them. Save is always as
 * wide as the widest of [longSaves], the button with its longer labels, which are not shown, so nothing moves when its
 * label changes.
 */
@Composable
private fun DockHeader(
    close: @Composable () -> Unit,
    tabs: @Composable () -> Unit,
    save: @Composable () -> Unit,
    longSaves: @Composable () -> Unit,
) {
    Layout(contents = listOf(close, tabs, save, longSaves), modifier = Modifier.fillMaxWidth()) { lists, constraints ->
        val (closeMeasurable, tabsMeasurable, saveMeasurable) = lists.take(3).map { it.single() }
        val width = constraints.maxWidth
        val end = 12.dp.roundToPx()
        val loose = Constraints(maxWidth = width)
        val closeButton = closeMeasurable.measure(loose)
        val saveWidth = lists[3].maxOf { it.measure(loose).width }
        val saveButton = saveMeasurable.measure(Constraints(minWidth = saveWidth, maxWidth = width))
        val rowHeight = maxOf(56.dp.roundToPx(), saveButton.height)
        val room = width - closeButton.width - saveButton.width - end
        val isOneRow = tabsMeasurable.maxIntrinsicWidth(Constraints.Infinity) <= room
        val tabRow = tabsMeasurable.measure(Constraints(maxWidth = if (isOneRow) room else width - end))
        layout(width, if (isOneRow) rowHeight else rowHeight + tabRow.height) {
            closeButton.placeRelative(0, (rowHeight - closeButton.height) / 2)
            saveButton.placeRelative(width - saveButton.width - end, (rowHeight - saveButton.height) / 2)
            if (isOneRow) {
                tabRow.placeRelative(closeButton.width, (rowHeight - tabRow.height) / 2)
            } else {
                tabRow.placeRelative(7.dp.roundToPx(), rowHeight)
            }
        }
    }
}

private val EditorTab.label: Int
    @StringRes get() = when (this) {
        EditorTab.MERCHANT -> R.string.edit_merchant
        EditorTab.TOTAL -> R.string.edit_total
        EditorTab.DATE -> R.string.edit_date
        EditorTab.NOTE -> R.string.edit_note
    }

/** One tab: bold and underlined when it is showing, "?" beside a value that may be wrong, a dot once it was changed. */
@Composable
private fun DockTab(tab: EditorTab, editor: ReceiptEditor, onTabClick: () -> Unit) {
    val colors = ReceiptVaultTheme.colors
    val type = ReceiptVaultTheme.type
    val isSelected = editor.tab == tab
    val isChanged = editor.isChanged(tab)
    val isMarked = editor.isMarked(tab)
    // With a large font on a narrow phone the tabs scroll: the one that is showing is always in view.
    val intoView = remember { BringIntoViewRequester() }
    LaunchedEffect(isSelected) { if (isSelected) intoView.bringIntoView() }
    val label = stringResource(tab.label)
    val spoken = if (isChanged) stringResource(R.string.edit_changed, label) else spokenValue(label, isMarked)
    Row(
        Modifier
            .testTag(ReceiptDetailTestTags.editorTab(tab))
            .bringIntoViewRequester(intoView)
            .heightIn(min = 48.dp)
            .clickable(onClick = onTabClick)
            .clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Tab
                selected = isSelected
                onClick {
                    onTabClick()
                    true
                }
            }
            .padding(start = 9.dp)
            .wrapContentHeight(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = type.button.copy(fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium),
            color = if (isSelected) colors.ink else colors.fadedInk,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .drawBehind {
                    if (isSelected) {
                        val height = 3.dp.toPx()
                        drawRoundRect(
                            colors.accent,
                            topLeft = Offset(0f, size.height + 4.dp.toPx()),
                            size = Size(size.width, height),
                            cornerRadius = CornerRadius(height / 2, height / 2),
                        )
                    }
                }
                .heightIn(min = 20.dp)
                .alignByBaseline(),
        )
        Box(Modifier.defaultMinSize(minWidth = 9.dp).then(if (isMarked) Modifier.alignByBaseline() else Modifier)) {
            if (isMarked) Text(UNSURE_MARK, style = type.button, color = colors.fadedInk, maxLines = 1, softWrap = false)
            if (isChanged) {
                Box(
                    Modifier
                        .padding(start = 1.dp, bottom = 10.dp)
                        .size(7.dp)
                        .background(colors.accent, RoundedCornerShape(50)),
                )
            }
        }
    }
}

/** The one field: 52 dp high or more, outlined in the accent, or in red when its text is no amount. */
@Composable
private fun FieldBox(isError: Boolean, content: @Composable RowScope.() -> Unit) {
    val colors = ReceiptVaultTheme.colors
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .height(IntrinsicSize.Min)
            .border(2.dp, if (isError) colors.red else colors.accent, ReceiptVaultShapes.card)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** The currency before the amount, with a triangle: opens the currency menu. */
@Composable
private fun CurrencyPart(editor: ReceiptEditor, isSaving: Boolean, actions: EditorActions) {
    val colors = ReceiptVaultTheme.colors
    val sign = editor.currency?.let(::shownSign)
    val description = if (sign == null) stringResource(R.string.currency_title) else stringResource(R.string.edit_currency, sign)
    var isMenuOpen by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxHeight()) {
        Row(
            Modifier
                .fillMaxHeight()
                .heightIn(min = 48.dp)
                .clickable(enabled = !isSaving, role = Role.Button) { isMenuOpen = true }
                .semantics { contentDescription = description }
                .testTag(ReceiptDetailTestTags.CURRENCY)
                .padding(start = 14.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (sign != null) {
                Text(
                    text = sign,
                    style = ReceiptVaultTheme.type.dialogTitle,
                    color = colors.ink,
                    maxLines = 1,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
            Icon(painterResource(R.drawable.ic_triangle), contentDescription = null, tint = colors.ink, modifier = Modifier.size(18.dp))
        }
        CurrencyMenu(
            isOpen = isMenuOpen,
            editor = editor,
            onDismiss = { isMenuOpen = false },
            onPicked = {
                isMenuOpen = false
                actions.onCurrencyPicked(it)
            },
            onMore = {
                isMenuOpen = false
                actions.onCurrencyListOpen()
            },
        )
    }
    Box(
        Modifier
            .width(1.dp)
            .fillMaxHeight()
            .background(colors.hairline),
    )
}

/** The text field of the merchant, the total and the note. One field for all three, so the keyboard stays between them. */
@Composable
private fun RowScope.TextPart(ui: EditorUi, actions: EditorActions) {
    val colors = ReceiptVaultTheme.colors
    val type = ReceiptVaultTheme.type
    val editor = ui.editor
    val tab = editor.tab
    val text = editor.value(tab).text
    val isNote = tab == EditorTab.NOTE
    // The total opens selected, so typing replaces it, but never what was typed: this runs again after a rotation, too.
    var typed by remember(tab) {
        val isUntouched = tab == EditorTab.TOTAL && text == editableAmount(editor.total.original)
        mutableStateOf(TextFieldValue(text, if (isUntouched) TextRange(0, text.length) else TextRange(text.length)))
    }
    // The view model holds the text; a button or ✕ changes it there.
    val shown = if (typed.text == text) typed else TextFieldValue(text, TextRange(text.length))
    val focusRequester = remember { FocusRequester() }
    val inspection = LocalInspectionMode.current
    // Under the full list of currencies the field takes no keys; it has the focus again when that closes. Not in
    // screenshots, where a blinking cursor is not wanted.
    LaunchedEffect(ui.showCurrencyList) { if (!inspection && !ui.showCurrencyList) focusRequester.requestFocus() }
    val label = stringResource(tab.label)
    // The value-based overload on purpose: the text lives in the view model's saved state, which decides which changes it
    // takes; a TextFieldState would be a second copy that could drift from it.
    @Suppress("DEPRECATION")
    BasicTextField(
        value = shown,
        onValueChange = {
            typed = it
            if (it.text != text) actions.onTextChange(it.text)
        },
        readOnly = ui.isSaving,
        textStyle = if (isNote) {
            type.body.copy(color = colors.ink)
        } else {
            type.dialogTitle.copy(color = colors.ink, fontFeatureSettings = TABULAR_NUMBERS)
        },
        singleLine = !isNote,
        maxLines = if (isNote) NOTE_LINES else 1,
        keyboardOptions = when (tab) {
            // Signed: a refund is negative. The text is checked only on Save, because some keyboards send "." before "−".
            EditorTab.TOTAL -> KeyboardOptions(keyboardType = KeyboardType.DecimalSigned, imeAction = editor.keyAction)
            EditorTab.NOTE -> KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
            else -> KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = editor.keyAction)
        },
        keyboardActions = KeyboardActions(onNext = { actions.onKey() }, onDone = { actions.onKey() }),
        cursorBrush = SolidColor(if (editor.isAmountInvalid && tab == EditorTab.TOTAL) colors.red else colors.accent),
        modifier = Modifier
            .weight(1f)
            .padding(start = 12.dp, top = if (isNote) 10.dp else 0.dp, bottom = if (isNote) 10.dp else 0.dp)
            .focusRequester(focusRequester)
            .focusProperties { canFocus = !ui.showCurrencyList }
            .semantics { contentDescription = label }
            .testTag(ReceiptDetailTestTags.EDIT_FIELD),
    )
}

private val ReceiptEditor.keyAction: ImeAction get() = if (nextTab != null) ImeAction.Next else ImeAction.Done

/** How many lines of the note the field shows before it scrolls. */
private const val NOTE_LINES = 5

@Composable
private fun RowScope.DateField(date: LocalDate?) {
    val type = ReceiptVaultTheme.type
    val colors = ReceiptVaultTheme.colors
    Text(
        text = date?.let { fullDay(LocalContext.current, it) } ?: stringResource(R.string.value_no_date),
        style = if (date == null) type.dialogTitle.copy(fontWeight = FontWeight.Normal) else type.dialogTitle,
        color = if (date == null) colors.fadedInk else colors.ink,
        modifier = Modifier
            .weight(1f)
            .padding(start = 12.dp)
            .testTag(ReceiptDetailTestTags.EDIT_FIELD),
    )
}

@Composable
private fun FieldError(@StringRes text: Int, modifier: Modifier) {
    val colors = ReceiptVaultTheme.colors
    Row(
        modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_alert), contentDescription = null, tint = colors.red, modifier = Modifier.size(18.dp))
        Text(
            text = stringResource(text),
            style = ReceiptVaultTheme.type.body,
            color = colors.red,
            modifier = Modifier
                .testTag(ReceiptDetailTestTags.EDIT_ERROR)
                .semantics { liveRegion = LiveRegionMode.Assertive },
        )
    }
}

/** The likely values of the tab that is showing; they never move, and the one in the field is outlined. */
@Composable
private fun SuggestionRow(editor: ReceiptEditor, enabled: Boolean, onClick: (String) -> Unit) {
    val suggestions = editor.value(editor.tab).suggestions
    if (suggestions.isEmpty()) return
    val colors = ReceiptVaultTheme.colors
    val context = LocalContext.current
    val selectedIndex = editor.selectedSuggestion(editor.tab)
    Row(
        Modifier
            .padding(top = 8.dp)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        suggestions.forEachIndexed { index, suggestion ->
            val isSelected = index == selectedIndex
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(ReceiptVaultShapes.button)
                    .background(if (isSelected) colors.accentWash else colors.tray)
                    .then(if (isSelected) Modifier.border(2.dp, colors.accent, ReceiptVaultShapes.button) else Modifier)
                    .clickable(enabled = enabled, role = Role.Button) { onClick(suggestion.value) }
                    .semantics { selected = isSelected }
                    .testTag(ReceiptDetailTestTags.SUGGESTION)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = when (editor.tab) {
                        EditorTab.TOTAL -> shownAmount(suggestion.value, editor.currency)
                        EditorTab.DATE -> StoredValues.date(suggestion.value)?.let { fullDay(context, it) } ?: suggestion.value
                        else -> suggestion.value
                    },
                    style = ReceiptVaultTheme.type.captureButton.copy(fontFeatureSettings = TABULAR_NUMBERS),
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * The calendar: opens at [date], or without one at the month the receipt was added ([addedOn]). No day after [today] can
 * be picked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Calendar(date: LocalDate?, addedOn: LocalDate, today: LocalDate, onPicked: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = date?.utcMillis,
        initialDisplayedMonthMillis = (date ?: addedOn).utcMillis,
        yearRange = remember { minOf(FIRST_YEAR, (date ?: addedOn).year)..maxOf(today.year, (date ?: addedOn).year) },
        selectableDates = remember(today) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= today.utcMillis
                override fun isSelectableYear(year: Int) = year <= today.year
            }
        },
    )
    val currentDate by rememberUpdatedState(date)
    val currentOnPicked by rememberUpdatedState(onPicked)
    LaunchedEffect(state) {
        snapshotFlow { state.selectedDateMillis }.filterNotNull().collect { millis ->
            val picked = Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate()
            if (picked != currentDate) currentOnPicked(picked)
        }
    }
    // One of the buttons, or ✕.
    LaunchedEffect(date) {
        if (state.selectedDateMillis != date?.utcMillis) {
            state.selectedDateMillis = date?.utcMillis
            if (date != null) state.displayedMonthMillis = date.withDayOfMonth(1).utcMillis
        }
    }
    // The picker draws its month and the arrow beside it in the content colour, which is black by default.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // The picker is never narrower than this: on a narrower screen it is drawn smaller, so no weekday is cut off.
        val density = LocalDensity.current
        val scale = (maxWidth / PICKER_WIDTH).coerceAtMost(1f)
        CompositionLocalProvider(
            LocalContentColor provides ReceiptVaultTheme.colors.ink,
            LocalDensity provides Density(density.density * scale, density.fontScale),
        ) {
            DatePicker(
                state = state,
                title = null,
                headline = null,
                showModeToggle = false,
                colors = DatePickerDefaults.colors(
                    containerColor = ReceiptVaultTheme.colors.surface,
                    navigationContentColor = ReceiptVaultTheme.colors.ink,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ReceiptDetailTestTags.CALENDAR),
            )
        }
    }
}

private val LocalDate.utcMillis: Long get() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/** The least width of Material's date picker. */
private val PICKER_WIDTH = 360.dp

/** The first year the calendar offers. */
private const val FIRST_YEAR = 1970
