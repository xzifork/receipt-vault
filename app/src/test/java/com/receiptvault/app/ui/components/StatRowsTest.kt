package com.receiptvault.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The pure rules that turn result counts into stat rows (docs/plans/step-4b-ui-polish.md, sections 2.5 and 6.3):
 * only non-zero rows unless a row is always shown, sub-rows right after their parent and only under a shown parent,
 * warning rows kept as warnings. The export and restore mappings built on these rules add their own cases here.
 */
class StatRowsTest {

    @Test
    fun zeroCounts_areLeftOut_unlessAlwaysShown() {
        val rows = statRows(
            listOf(
                countLine("Added", 0, always = true),
                countLine("Already on this phone", 0),
                countLine("Pages repaired", 3),
            ),
        )
        assertEquals(listOf(StatRow("Added", "0"), StatRow("Pages repaired", "3")), rows)
    }

    @Test
    fun subRows_followTheirParent_indented_andOnlyWhenNotZero() {
        val rows = statRows(
            listOf(
                countLine("Receipts", 214, subRows = listOf(countLine("In the trash", 3), countLine("Other", 0))),
                countLine("Pages", 391),
            ),
        )
        assertEquals(
            listOf(
                StatRow("Receipts", "214"),
                StatRow("In the trash", "3", indent = true),
                StatRow("Pages", "391"),
            ),
            rows,
        )
    }

    @Test
    fun aHiddenParent_hidesItsSubRows() {
        val rows = statRows(
            listOf(countLine("Already on this phone", 0, subRows = listOf(countLine("Different, phone's kept", 2)))),
        )
        assertEquals(emptyList<StatRow>(), rows)
    }

    @Test
    fun warningRows_stayWarnings_andValueLinesAreAlwaysShown() {
        val rows = statRows(
            listOf(
                countLine("Couldn't be restored", 1, warning = true),
                countLine("Pages left out, unreadable", 0, warning = true),
                valueLine("Space needed", "38 MB", subRows = listOf(valueLine("Free", "9.4 GB"))),
            ),
        )
        assertEquals(
            listOf(
                StatRow("Couldn't be restored", "1", warning = true),
                StatRow("Space needed", "38 MB"),
                StatRow("Free", "9.4 GB", indent = true),
            ),
            rows,
        )
    }

    @Test
    fun theOrderIsKept() {
        val labels = statRows(listOf(countLine("C", 1), countLine("A", 2), countLine("B", 3))).map { it.label }
        assertEquals(listOf("C", "A", "B"), labels)
    }
}
