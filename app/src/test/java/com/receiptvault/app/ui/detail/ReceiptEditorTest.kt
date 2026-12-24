package com.receiptvault.app.ui.detail

import android.app.Application
import androidx.savedstate.serialization.decodeFromSavedState
import androidx.savedstate.serialization.encodeToSavedState
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.EditedTotal
import com.receiptvault.app.data.OcrStatus
import com.receiptvault.app.data.ReceiptEdit
import com.receiptvault.app.data.ReceiptEntity
import com.receiptvault.app.data.ReceiptPageEntity
import com.receiptvault.app.data.ReceiptValues
import com.receiptvault.app.data.ReceiptWithPages
import com.receiptvault.app.data.ShownCurrency
import com.receiptvault.app.data.extraction.Region
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** [ReceiptEditor]: what counts as changed, and exactly what Save stores. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReceiptEditorTest {

    private val found = ReceiptValues(
        extractedMerchant = "City Hardware",
        extractedDate = "2026-11-28",
        extractedTotal = "42.85",
        extractedSign = "$",
    )

    private fun editor(values: ReceiptValues = found, tab: EditorTab? = null, note: String? = null) =
        ReceiptEditor.of(values, note, Suggestions(totals = listOf(Suggestion("42.85"), Suggestion("-40.00"))), tab)

    private fun ReceiptEditor.on(tab: EditorTab, text: String) = copy(tab = tab).typed(text)

    @Test
    fun anUntouchedEditor_storesNothing() {
        val untouched = editor(found.copy(extractedTotalUnsure = true, extractedDateUnsure = true))
        assertEquals(ReceiptEdit(), untouched.toEdit())
        assertFalse(untouched.hasChanges)
        assertTrue(untouched.isMarked(EditorTab.TOTAL))
        // Going through the tabs changes nothing.
        assertEquals(ReceiptEdit(), untouched.copy(tab = EditorTab.DATE).copy(tab = EditorTab.TOTAL).toEdit())
        // Dealing with a value that has no "?" changes nothing either.
        assertEquals(ReceiptEdit(), editor().checked().toEdit())
    }

    @Test
    fun aCheckedMark_isStoredAsShown_andTypingBackDealsWithItToo() {
        val unsure = editor(found.copy(extractedTotalUnsure = true, extractedDateUnsure = true), EditorTab.TOTAL)
        val stored = ReceiptEdit(total = EditedTotal("42.85", ShownCurrency.Printed("$")))
        assertEquals(stored, unsure.checked().toEdit())
        assertEquals(stored, unsure.suggestionTapped("42.85").toEdit())
        assertEquals(stored, unsure.typed("42.8").typed("42.85").toEdit())
        assertFalse(unsure.checked().isMarked(EditorTab.TOTAL))
        assertTrue(unsure.checked().isMarked(EditorTab.DATE))
        assertEquals(ReceiptEdit(date = "2026-11-28"), unsure.copy(tab = EditorTab.DATE).checked().toEdit())
    }

    @Test
    fun whatLooksTheSame_isNoChange() {
        assertFalse(editor().on(EditorTab.MERCHANT, " City Hardware ").hasChanges)
        assertFalse(editor().on(EditorTab.TOTAL, "42,85").hasChanges)
        assertTrue(editor().on(EditorTab.MERCHANT, "City hardware").hasChanges)
        assertTrue(editor().on(EditorTab.NOTE, " ").hasChanges)
    }

    @Test
    fun amounts_andTheirMinus() {
        assertEquals("-40.00", editor().suggestionTapped("-40.00").toEdit()!!.total!!.amount)
        assertEquals("\u221240.00", editor().suggestionTapped("-40.00").total.text)
        assertEquals(1, editor().typed("-40").suggestionTapped("-40.00").selectedSuggestion(EditorTab.TOTAL))
        assertEquals("-42.85", editor().typed("-42.85").toEdit()!!.total!!.amount)
        for (invalid in listOf("12.5x", "-", "1.234", ".")) assertNull(invalid, editor().typed(invalid).toEdit())
        // The "?" goes only with a decision, and the error with the next change.
        assertFalse(editor().typed("x").copy(isAmountInvalid = true).typed("5").isAmountInvalid)
    }

    @Test
    fun currencies_goWithTheirAmount() {
        val euro = ShownCurrency.Code("EUR")
        assertEquals(ReceiptEdit(total = EditedTotal("42.85", euro)), editor().copy(currency = euro).toEdit())
        assertEquals(ReceiptEdit(total = EditedTotal("5", ShownCurrency.Printed("$"))), editor().typed("5").toEdit())
        // The assumed currency is stored with the amount it was shown with.
        val assumed = found.copy(extractedSign = null, assumedCurrency = "CAD")
        assertEquals(EditedTotal("5", ShownCurrency.Code("CAD")), editor(assumed).typed("5").toEdit()!!.total)
        // Without an amount only the currency is stored, and the total is not emptied.
        val none = found.copy(extractedTotal = null, extractedSign = null, assumedCurrency = "CAD")
        assertEquals(ReceiptEdit(currency = euro), editor(none).copy(currency = euro).toEdit())
        // Emptied: the currency only when it was changed as well.
        assertEquals(EditedTotal("", null), editor().typed("").toEdit()!!.total)
        assertEquals(EditedTotal("", euro), editor().typed("").copy(currency = euro).toEdit()!!.total)
        // Changed and changed back is no change.
        assertFalse(editor().copy(currency = euro).copy(currency = ShownCurrency.Printed("$")).hasChanges)
    }

    @Test
    fun theSignOnTheReceipt_staysOffered_whateverWasPicked() {
        assertEquals("$", editor(found.copy(manualCurrency = "EUR")).printedSign)
        assertEquals("kr", editor(ReceiptValues(manualTotal = "5", manualSign = "kr")).printedSign)
        assertNull(editor(ReceiptValues(assumedCurrency = "CAD")).printedSign)
    }

    @Test
    fun theKeysNextTab_isTheNextMissingOrMarkedValue() {
        val values = found.copy(extractedMerchant = null, extractedDateUnsure = true)
        val editor = editor(values)
        assertEquals(EditorTab.MERCHANT, editor.tab)
        assertEquals(EditorTab.DATE, editor.nextTab)
        assertNull(editor.copy(tab = EditorTab.DATE).nextTab)
        assertNull(editor.copy(tab = EditorTab.DATE).checked().copy(tab = EditorTab.MERCHANT).nextTab)
        assertNull(editor.copy(tab = EditorTab.NOTE).nextTab)
    }

    @Test
    fun thePosition_isWhereTheValueStands_elseTheTopOrTheEnd() {
        val position = PaperPosition(1, 0.4f)
        val editor = ReceiptEditor.of(
            found, null, Suggestions(merchants = listOf(Suggestion("City Hardware", position)), totals = listOf(Suggestion("42.85"))), null,
        )
        assertEquals(position, editor.copy(tab = EditorTab.MERCHANT).position)
        assertEquals(PaperPosition(0, 0f), editor.on(EditorTab.MERCHANT, "Typed").position)
        assertEquals(PaperPosition(0, 1f), editor.copy(tab = EditorTab.TOTAL).position)
        assertEquals(PaperPosition(0, 0f), editor.copy(tab = EditorTab.DATE).position)
    }

    @Test
    fun suggestions_knowTheirPage_andAreAtMostThree() {
        fun page(index: Int, text: String?) = ReceiptPageEntity(
            receiptId = 1, pageIndex = index, fileName = "p$index.jpg", ocrStatus = if (text == null) OcrStatus.FAILED else OcrStatus.DONE, ocrText = text,
        )
        val row = ReceiptWithPages(
            ReceiptEntity(1, "u", 1_795_800_000_000, 0, 1_795_800_000_000, "scan", null, 0, values = found.copy(extractedMerchant = "Kept name")),
            // Out of order, as Room may give them.
            listOf(page(2, "SUBTOTAL 39.35\nTAX 3.50\nVISA 60.00\nTOTAL 42.85"), page(0, "City Hardware\nTools, paint"), page(1, null)),
        )
        val suggestions = Suggestions.of(row, Region(isDayFirst = false, currency = "USD", currencySign = "$"))
        assertEquals(listOf("Kept name", "City Hardware", "Tools, paint"), suggestions.merchants.map { it.value })
        assertEquals(PaperPosition(0, 0.25f), suggestions.merchants[1].position)
        assertEquals(3, suggestions.totals.size)
        assertEquals(Suggestion("42.85", PaperPosition(2, 0.875f)), suggestions.totals.first())
        assertEquals(listOf(Suggestion("2026-11-28")), suggestions.dates)
    }

    @Test
    fun suggestions_leaveOutARow_theRecognizerIsNotSureOf() {
        val page = ReceiptPageEntity(
            receiptId = 1, pageIndex = 0, fileName = "p.jpg", ocrStatus = OcrStatus.DONE,
            ocrText = "Cltv Haroware\nCity Hardware\nTOTAL 42.85", ocrConfidences = "30 90 90",
        )
        val row = ReceiptWithPages(ReceiptEntity(1, "u", 1_795_800_000_000, 0, 1_795_800_000_000, "scan", null, 0), listOf(page))
        val suggestions = Suggestions.of(row, Region(isDayFirst = false, currency = "USD", currencySign = "$"))
        assertEquals(listOf(Suggestion("City Hardware", PaperPosition(0, 0.5f))), suggestions.merchants)
    }

    @Test
    fun everythingTyped_survivesTheSavedState() {
        val editor = editor(found.copy(extractedTotalUnsure = true), note = "Note")
            .on(EditorTab.NOTE, "Line\nTwo 🧾").on(EditorTab.TOTAL, "x").copy(currency = ShownCurrency.Code("EUR"), isAmountInvalid = true)
        assertEquals(editor, decodeFromSavedState(ReceiptEditor.serializer(), encodeToSavedState(ReceiptEditor.serializer(), editor)))
    }
}
