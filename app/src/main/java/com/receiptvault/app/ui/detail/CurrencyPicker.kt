package com.receiptvault.app.ui.detail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.receiptvault.app.R
import com.receiptvault.app.data.ShownCurrency
import com.receiptvault.app.data.extraction.Region
import com.receiptvault.app.ui.CurrencyChoice
import com.receiptvault.app.ui.allCurrencies
import com.receiptvault.app.ui.components.AppBar
import com.receiptvault.app.ui.components.AppIconButton
import com.receiptvault.app.ui.components.LocalScreenInert
import com.receiptvault.app.ui.components.tapGuard
import com.receiptvault.app.ui.currencyChoice
import com.receiptvault.app.ui.theme.ReceiptVaultShapes
import com.receiptvault.app.ui.theme.ReceiptVaultTheme

/** The currencies the menu always offers. */
private val COMMON_CURRENCIES = listOf("USD", "EUR", "GBP", "JPY", "CAD")

/**
 * The menu under the currency before the amount: "On the receipt" when it has a sign, the common currencies (and the one
 * in use, when it is another), and "More…" for the full list.
 */
@Composable
internal fun CurrencyMenu(
    isOpen: Boolean,
    editor: ReceiptEditor,
    onDismiss: () -> Unit,
    onPicked: (ShownCurrency) -> Unit,
    onMore: () -> Unit,
) {
    // A separate window: not over a screen that no longer takes input.
    DropdownMenu(
        expanded = isOpen && !LocalScreenInert.current,
        onDismissRequest = onDismiss,
        shape = ReceiptVaultShapes.card,
        containerColor = ReceiptVaultTheme.colors.surface,
        modifier = Modifier
            .widthIn(min = 300.dp)
            .testTag(ReceiptDetailTestTags.CURRENCY_MENU),
    ) {
        val current = editor.currency
        if (editor.printedSign != null) {
            OnTheReceiptRow(editor.printedSign, current, onPicked)
            RowDivider()
        }
        val used = listOfNotNull(editor.originalCurrency, current).filterIsInstance<ShownCurrency.Code>().map { it.code }
        val codes = remember(used) { (used + COMMON_CURRENCIES).distinct().map(::currencyChoice) }
        codes.forEach { CurrencyRow(it, current, onPicked) }
        RowDivider()
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onMore)
                .testTag(ReceiptDetailTestTags.CURRENCY_MORE)
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.currency_more),
                style = ReceiptVaultTheme.type.captureButton.copy(fontWeight = FontWeight.Normal),
                color = ReceiptVaultTheme.colors.ink,
            )
        }
    }
}

/**
 * Every currency in use, over the whole receipt screen: search by name, code or sign; without a search "On the receipt"
 * and the currency of the phone's region first.
 */
@Composable
internal fun CurrencyListScreen(editor: ReceiptEditor, onPicked: (ShownCurrency) -> Unit, onDismiss: () -> Unit) {
    val colors = ReceiptVaultTheme.colors
    val type = ReceiptVaultTheme.type
    val title = stringResource(R.string.currency_title)
    var search by rememberSaveable { mutableStateOf("") }
    val all = remember { allCurrencies() }
    val regional = remember { Region.current().currency }
    val query = search.trim()
    BackHandler(onBack = onDismiss)
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.bg)
            // Takes every touch, so nothing beneath reacts.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
            .tapGuard()
            .semantics { paneTitle = title }
            .testTag(ReceiptDetailTestTags.CURRENCY_LIST),
    ) {
        AppBar(
            title = title,
            navigationIcon = {
                AppIconButton(R.drawable.ic_back, stringResource(R.string.detail_back), onDismiss)
            },
        )
        SearchField(search, onChange = { search = it })
        LazyColumn(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            contentPadding = PaddingValues(
                bottom = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding(),
            ),
        ) {
            if (query.isEmpty()) {
                if (editor.printedSign != null) {
                    item {
                        OnTheReceiptRow(editor.printedSign, editor.currency, onPicked)
                        RowDivider()
                    }
                }
                all.firstOrNull { it.code == regional }?.let {
                    item {
                        CurrencyRow(it, editor.currency, onPicked)
                        RowDivider()
                    }
                }
                items(all.filter { it.code != regional }, key = { it.code }) { CurrencyRow(it, editor.currency, onPicked) }
            } else {
                val hits = all.filter { it.matches(query) }
                items(hits, key = { it.code }) { CurrencyRow(it, editor.currency, onPicked) }
                if (hits.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.currency_not_found),
                            style = type.dialogTitle,
                            color = colors.ink,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 24.dp, end = 24.dp, top = 96.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun CurrencyChoice.matches(query: String): Boolean =
    listOfNotNull(code, name, sign).any { it.contains(query, ignoreCase = true) }

@Composable
private fun SearchField(text: String, onChange: (String) -> Unit) {
    val colors = ReceiptVaultTheme.colors
    val style = ReceiptVaultTheme.type.captureButton.copy(fontWeight = FontWeight.Normal)
    val hint = stringResource(R.string.currency_search)
    Row(
        Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp)
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .background(colors.surface, ReceiptVaultShapes.card)
            .border(1.dp, colors.fadedInk, ReceiptVaultShapes.card)
            .padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = colors.fadedInk, modifier = Modifier.size(22.dp))
        // The value-based overload, as in the editor.
        @Suppress("DEPRECATION")
        BasicTextField(
            value = text,
            onValueChange = onChange,
            singleLine = true,
            textStyle = style.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text(hint, style = style, color = colors.fadedInk, modifier = Modifier.clearAndSetSemantics {})
                    field()
                }
            },
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = hint }
                .testTag(ReceiptDetailTestTags.CURRENCY_SEARCH),
        )
        if (text.isNotEmpty()) AppIconButton(R.drawable.ic_clear, stringResource(R.string.edit_clear), onClick = { onChange("") })
    }
}

@Composable
private fun OnTheReceiptRow(sign: String, current: ShownCurrency?, onPicked: (ShownCurrency) -> Unit) {
    val printed = ShownCurrency.Printed(sign)
    PickerRow(code = null, name = stringResource(R.string.currency_on_receipt), sign = sign, isSelected = current == printed) {
        onPicked(printed)
    }
}

@Composable
private fun CurrencyRow(choice: CurrencyChoice, current: ShownCurrency?, onPicked: (ShownCurrency) -> Unit) {
    val currency = ShownCurrency.Code(choice.code)
    PickerRow(choice.code, choice.name, choice.sign, isSelected = current == currency) { onPicked(currency) }
}

/** The code, the name, ✓ when it is in use, and at the end what will stand before the amount, unless that is the code. */
@Composable
private fun PickerRow(code: String?, name: String, sign: String?, isSelected: Boolean, onClick: () -> Unit) {
    val colors = ReceiptVaultTheme.colors
    val type = ReceiptVaultTheme.type
    val style = type.captureButton.copy(fontWeight = FontWeight.Normal)
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (isSelected) colors.accentWash else Color.Transparent)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { selected = isSelected }
            .testTag(ReceiptDetailTestTags.CURRENCY_ROW)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (code != null) {
            // Wide enough for any code at any font size, so the names line up.
            val codeWidth = with(LocalDensity.current) { type.rowTime.fontSize.toDp() } * 3
            Text(code, style = type.rowTime, color = colors.ink, modifier = Modifier.widthIn(min = codeWidth))
        }
        Text(name, style = style, color = colors.ink, modifier = Modifier.weight(1f))
        if (isSelected) {
            Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
        }
        Text(sign.orEmpty(), style = style, color = colors.ink, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 26.dp))
    }
}

@Composable
private fun RowDivider() {
    Box(
        Modifier
            .padding(vertical = 6.dp)
            .fillMaxWidth()
            .height(1.dp)
            .background(ReceiptVaultTheme.colors.hairline),
    )
}
