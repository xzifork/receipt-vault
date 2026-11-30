package com.receiptvault.app.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** F1's batch logic (docs/plans/step-4b-ui-polish.md, sections 3 and 6.3). */
class NewMarksTest {

    @Test
    fun replace_takesTheWholeNewBatch() {
        val marks = NewMarks().replace(listOf("a", "b", "c")).replace(listOf("d"))
        assertEquals(listOf("d"), marks.uuids)
        assertFalse("a" in marks)
        assertTrue("d" in marks)
    }

    @Test
    fun replace_withAnEmptyArrival_isIgnored() {
        val marks = NewMarks(listOf("a", "b"))
        assertSame(marks, marks.replace(emptyList()))
    }

    @Test
    fun remove_dropsOnlyThatOne() {
        val marks = NewMarks(listOf("a", "b", "c")).remove("b")
        assertEquals(listOf("a", "c"), marks.uuids)
        assertFalse("b" in marks)
        assertTrue("a" in marks && "c" in marks)
        // Removing one that is not marked changes nothing.
        assertSame(marks, marks.remove("x"))
    }

    @Test
    fun contains_onlyTheBatch() {
        val marks = NewMarks(listOf("a"))
        assertTrue("a" in marks)
        assertFalse("b" in marks)
        assertFalse("a" in NewMarks())
    }
}
