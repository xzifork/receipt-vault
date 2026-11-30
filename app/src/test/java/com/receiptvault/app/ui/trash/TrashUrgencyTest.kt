package com.receiptvault.app.ui.trash

import org.junit.Assert.assertEquals
import org.junit.Test

/** How a trash row's days left look (docs/plans/step-4b-ui-polish.md, sections 2.3 and 6.3). */
class TrashUrgencyTest {

    @Test
    fun thirtyToFour_areNormal() {
        (4..30).forEach { assertEquals("$it days", TrashUrgency.NORMAL, trashUrgency(it)) }
    }

    @Test
    fun threeToOne_areRed() {
        (1..3).forEach { assertEquals("$it days", TrashUrgency.URGENT, trashUrgency(it)) }
    }

    @Test
    fun zero_isDeletingSoon() {
        assertEquals(TrashUrgency.DELETING_SOON, trashUrgency(0))
    }
}
