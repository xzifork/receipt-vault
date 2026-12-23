package com.receiptvault.app.ui.detail

import android.util.Log
import androidx.compose.runtime.Immutable
import com.receiptvault.app.data.EditedTotal
import com.receiptvault.app.data.ReceiptEdit
import com.receiptvault.app.data.ReceiptExtraction
import com.receiptvault.app.data.ReceiptPageEntity
import com.receiptvault.app.data.ReceiptValues
import com.receiptvault.app.data.ReceiptWithPages
import com.receiptvault.app.data.ShownCurrency
import com.receiptvault.app.data.StoredValues
import com.receiptvault.app.data.extraction.Candidate
import com.receiptvault.app.data.extraction.ReceiptRules
import com.receiptvault.app.data.extraction.Region
import com.receiptvault.app.ui.editableAmount
import java.time.LocalDate
import kotlinx.serialization.Serializable

/** The editor's tabs. */
enum class EditorTab { MERCHANT, TOTAL, DATE, NOTE }

/** The tabs of the values, in the order the keyboard's key and "Edit" go through them. */
private val VALUE_TABS = listOf(EditorTab.MERCHANT, EditorTab.TOTAL, EditorTab.DATE)

/** Where on the receipt a value stands: its page, and how far down that page (0 the top, 1 the end). */
@Serializable
@Immutable
data class PaperPosition(val page: Int, val fraction: Float)

/** A likely value offered as a button; [position] is null when it is not known where it was read. */
@Serializable
@Immutable
data class Suggestion(val value: String, val position: PaperPosition? = null)

/** Up to three likely values for each tab, the found one first. */
@Immutable
data class Suggestions(
    val merchants: List<Suggestion> = emptyList(),
    val totals: List<Suggestion> = emptyList(),
    val dates: List<Suggestion> = emptyList(),
) {
    companion object {
        private const val MAX = 3

        /**
         * What the rules read on the pages of [row] now. The found values stored with the receipt come first, also when
         * the rules would read another one today (the phone's region changed). Empty when the rules fail.
         */
        fun of(row: ReceiptWithPages, region: Region): Suggestions {
            val values = row.receipt.values
            val pages = row.pages.sortedBy { it.pageIndex }
            val reading = try {
                ReceiptRules.read(ReceiptExtraction.rowsOf(pages), isComplete = true, ReceiptExtraction.capturedOn(row.receipt), region)
            } catch (e: Throwable) {
                // Only the buttons are missing then.
                Log.w(TAG, "The rules failed on receipt ${row.receipt.id}", e)
                null
            }
            fun suggest(found: String?, read: List<Candidate>?): List<Suggestion> {
                val all = read.orEmpty().map { Suggestion(it.value, positionOf(it.row, pages)) }
                val first = found?.let { value -> all.firstOrNull { it.value == value } ?: Suggestion(value) }
                return (listOfNotNull(first) + all).distinctBy { it.value }.take(MAX)
            }
            return Suggestions(
                merchants = suggest(values.extractedMerchant, reading?.merchants),
                totals = suggest(values.extractedTotal, reading?.totals),
                dates = suggest(values.extractedDate, reading?.dates),
            )
        }

        /** The place of the paper's row [row] ([ReceiptRules.rows]), from its page's number of rows. */
        private fun positionOf(row: Int, pages: List<ReceiptPageEntity>): PaperPosition? {
            var first = 0
            pages.forEachIndexed { index, page ->
                val rows = page.ocrText?.let { ReceiptRules.rows(listOf(it)).size } ?: 0
                if (row < first + rows) return PaperPosition(index, (row - first + 0.5f) / rows)
                first += rows
            }
            return null
        }

        private const val TAG = "Suggestions"
    }
}

/**
 * One value in the editor.
 *
 * @param original what was shown when the editor opened; empty when there was nothing.
 * @param text what the field holds now.
 * @param isMissing it was neither found nor typed.
 * @param isUnsure it was shown with "?".
 * @param isChecked the user dealt with the "?": changed the value, or tapped a button or the keyboard's key on it.
 */
@Serializable
@Immutable
data class EditedValue(
    val original: String,
    val text: String = original,
    val isMissing: Boolean = false,
    val isUnsure: Boolean = false,
    val isChecked: Boolean = false,
    val suggestions: List<Suggestion> = emptyList(),
)

/**
 * The editor: one field with a tab for each value. A snapshot from when it opened, so nothing in it moves when the
 * receipt's reading finishes meanwhile, and Save stores only what the user dealt with ([toEdit]). Kept in saved state.
 *
 * @param printedSign the sign on the receipt, or null when it has none.
 * @param currency what the total is shown in.
 * @param isAmountInvalid Save was tapped with a total that is no amount; until it is changed.
 */
@Serializable
@Immutable
data class ReceiptEditor(
    val tab: EditorTab,
    val merchant: EditedValue,
    val total: EditedValue,
    val date: EditedValue,
    val note: EditedValue,
    val printedSign: String? = null,
    val originalCurrency: ShownCurrency? = null,
    val currency: ShownCurrency? = originalCurrency,
    val isAmountInvalid: Boolean = false,
) {
    fun value(tab: EditorTab): EditedValue = when (tab) {
        EditorTab.MERCHANT -> merchant
        EditorTab.TOTAL -> total
        EditorTab.DATE -> date
        EditorTab.NOTE -> note
    }

    /** The date in the field, or null without one. */
    val pickedDate: LocalDate? get() = StoredValues.date(date.text)

    /** The amount in the field in its stored form, empty without one, or null when it is no amount. */
    val amount: String? get() = if (total.text.isBlank()) "" else StoredValues.amount(total.text)

    /** Which of [tab]'s buttons the field holds, or -1. */
    fun selectedSuggestion(tab: EditorTab): Int {
        val now = if (tab == EditorTab.TOTAL) amount else value(tab).text
        return value(tab).suggestions.indexOfFirst { it.value == now }
    }

    private fun with(tab: EditorTab, change: (EditedValue) -> EditedValue): ReceiptEditor = when (tab) {
        EditorTab.MERCHANT -> copy(merchant = change(merchant))
        EditorTab.TOTAL -> copy(total = change(total), isAmountInvalid = false)
        EditorTab.DATE -> copy(date = change(date))
        EditorTab.NOTE -> copy(note = change(note))
    }

    /** The current tab's field holds [text] now. A change deals with its "?" for good. */
    fun typed(text: String): ReceiptEditor =
        if (text == value(tab).text) this else with(tab) { it.copy(text = text, isChecked = true) }

    /** One of the current tab's buttons was tapped. */
    fun suggestionTapped(value: String): ReceiptEditor = with(tab) {
        it.copy(text = if (tab == EditorTab.TOTAL) editableAmount(value) else value, isChecked = true)
    }

    /** The value of the current tab is right as it stands, if it has one. */
    fun checked(): ReceiptEditor = with(tab) { it.copy(isChecked = true) }

    /** Whether Save would store something of [tab]: it was changed, or its "?" was dealt with. A dot marks it. */
    fun isChanged(tab: EditorTab): Boolean {
        val value = value(tab)
        val isDifferent = when (tab) {
            EditorTab.MERCHANT -> StoredValues.merchant(value.text) != value.original
            EditorTab.TOTAL -> currency != originalCurrency || amount != value.original
            EditorTab.DATE, EditorTab.NOTE -> value.text != value.original
        }
        return isDifferent || (value.isUnsure && value.isChecked)
    }

    /** Whether [tab] still has its "?". */
    fun isMarked(tab: EditorTab): Boolean = value(tab).isUnsure && !isChanged(tab)

    /** Whether leaving the editor loses something. */
    val hasChanges: Boolean get() = EditorTab.entries.any(::isChanged)

    /** Whether a tab other than the current one holds a change; Save, which stores every tab, then says "Save all". */
    val hasOtherChanges: Boolean get() = EditorTab.entries.any { it != tab && isChanged(it) }

    /** The next missing or marked value after the current tab, or null when Save is next. */
    val nextTab: EditorTab?
        get() = VALUE_TABS.firstOrNull { it > tab && !isChanged(it) && (value(it).isMissing || value(it).isUnsure) }

    /**
     * What Save stores: every value that was changed, and every checked one as it was shown. Null when the total is no
     * amount.
     */
    fun toEdit(): ReceiptEdit? {
        val amount = amount ?: return null
        val total = when {
            !isChanged(EditorTab.TOTAL) -> null
            // An amount is stored with the currency it is shown in.
            amount.isNotEmpty() -> EditedTotal(amount, currency)
            // A currency alone never empties the total.
            total.original.isEmpty() -> null
            else -> EditedTotal("", currency.takeIf { it != originalCurrency })
        }
        return ReceiptEdit(
            merchant = merchant.text.takeIf { isChanged(EditorTab.MERCHANT) },
            date = date.text.takeIf { isChanged(EditorTab.DATE) },
            total = total,
            currency = currency.takeIf { total == null && isChanged(EditorTab.TOTAL) },
            note = note.text.takeIf { isChanged(EditorTab.NOTE) },
        )
    }

    /**
     * Where the receipt is shown for the current tab: near the row the value was read from, otherwise on the first page, at
     * its end for the total and at its top for the rest.
     */
    val position: PaperPosition
        get() = value(tab).suggestions.getOrNull(selectedSuggestion(tab))?.position
            ?: PaperPosition(page = 0, fraction = if (tab == EditorTab.TOTAL) 1f else 0f)

    companion object {
        /** The editor for a receipt with [values] and [note], on [tab] or on the value "Edit" opens. */
        fun of(values: ReceiptValues, note: String?, suggestions: Suggestions, tab: EditorTab? = null): ReceiptEditor {
            val editor = ReceiptEditor(
                tab = EditorTab.TOTAL,
                merchant = EditedValue(
                    original = values.merchant.orEmpty(),
                    isMissing = values.manualMerchant == null && values.extractedMerchant == null,
                    suggestions = suggestions.merchants,
                ),
                total = EditedValue(
                    original = values.total.orEmpty(),
                    text = values.total?.let(::editableAmount).orEmpty(),
                    isMissing = values.manualTotal == null && values.extractedTotal == null,
                    isUnsure = values.isTotalUnsure,
                    suggestions = suggestions.totals,
                ),
                date = EditedValue(
                    original = values.date?.toString().orEmpty(),
                    isMissing = values.manualDate == null && values.extractedDate == null,
                    isUnsure = values.isDateUnsure,
                    suggestions = suggestions.dates,
                ),
                note = EditedValue(original = note.orEmpty()),
                printedSign = (values.currency as? ShownCurrency.Printed)?.sign ?: values.extractedSign ?: values.manualSign,
                originalCurrency = values.currency,
            )
            val first = tab ?: VALUE_TABS.firstOrNull { editor.value(it).isMissing }
                ?: VALUE_TABS.firstOrNull { editor.value(it).isUnsure }
                ?: EditorTab.TOTAL
            return editor.copy(tab = first)
        }
    }
}
