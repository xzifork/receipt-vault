package com.receiptvault.app.ui.detail

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Discard changes?" asks only when the text differs: an exact text comparison. */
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
