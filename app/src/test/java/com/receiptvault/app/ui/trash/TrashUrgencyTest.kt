package com.receiptvault.app.ui.trash

import org.junit.Assert.assertEquals
import org.junit.Test

/** How a trash row's days left look. */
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
