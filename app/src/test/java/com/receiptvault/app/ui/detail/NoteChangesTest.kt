package com.receiptvault.app.ui.detail

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F2's one rule: an exact text comparison (docs/plans/step-4b-ui-polish.md, sections 3 and 6.3). */
class NoteChangesTest {

    @Test
    fun equalText_isNoChange() {
        assertFalse(noteHasChanges(original = "", draft = ""))
        assertFalse(noteHasChanges(original = "Lunch\nwith the team", draft = "Lunch\nwith the team"))
    }

    @Test
    fun editedText_isAChange() {
        assertTrue(noteHasChanges(original = "Lunch", draft = "Lunch!"))
        assertTrue(noteHasChanges(original = "Lunch", draft = ""))
        assertTrue(noteHasChanges(original = "", draft = "Lunch"))
    }

    @Test
    fun whitespaceOnlyDifferences_areChangesToo() {
        assertTrue(noteHasChanges(original = "Lunch", draft = "Lunch "))
        assertTrue(noteHasChanges(original = "", draft = " "))
        assertTrue(noteHasChanges(original = "Lunch\n", draft = "Lunch"))
    }
}
