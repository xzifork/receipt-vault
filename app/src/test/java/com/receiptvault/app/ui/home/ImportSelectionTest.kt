package com.receiptvault.app.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

/** Plain JUnit: what the picker's result leads to. */
class ImportSelectionTest {

    @Test
    fun empty_importsNothing() {
        assertEquals(ImportSelection.Nothing, importSelection(emptyList<String>()))
    }

    @Test
    fun oneImage_isImportedDirectly() {
        assertEquals(ImportSelection.ImportDirectly("a"), importSelection(listOf("a")))
    }

    @Test
    fun severalImages_ask_inTapOrder() {
        assertEquals(ImportSelection.Ask(listOf("b", "a")), importSelection(listOf("b", "a")))
        assertEquals(ImportSelection.Ask(listOf("c", "a", "b")), importSelection(listOf("c", "a", "b")))
    }

    @Test
    fun theSelectionIsACopy() {
        val picked = mutableListOf("a", "b")
        val selection = importSelection(picked) as ImportSelection.Ask
        picked.clear()
        assertEquals(listOf("a", "b"), selection.uris)
    }
}
