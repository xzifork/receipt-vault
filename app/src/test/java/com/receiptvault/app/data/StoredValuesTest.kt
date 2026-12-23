package com.receiptvault.app.data

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The stored forms of a receipt's values ([StoredValues]). */
class StoredValuesTest {

    @Test
    fun amounts_areStoredWholeOrWithTwoDecimals() {
        val stored = mapOf(
            "42.85" to "42.85", " 42,85 " to "42.85", "1200" to "1200", "0" to "0", "12.5" to "12.50", "12,5" to "12.50", "007" to "7",
            "1,234" to "1234", "1,234.5" to "1234.50", "1,234,567.89" to "1234567.89", "1.234,50" to "1234.50", "1.234.567,89" to "1234567.89",
            "-42.85" to "-42.85", "−42.85" to "-42.85", "- 42.85" to "-42.85", "-0" to "0", "-0.00" to "0.00", "999999999.99" to "999999999.99",
        )
        for ((typed, amount) in stored) {
            assertEquals(typed, amount, StoredValues.amount(typed))
            // The stored form is its own stored form.
            assertTrue(amount, StoredValues.isAmount(amount))
            assertEquals(amount, StoredValues.amount(amount))
        }
        for (typed in listOf(
            "", " ", "-", "abc", "12.", ".5", "1.234", "0,123", "12,34,56", "1 234.50", "1.2.3", "12.345", "$5", "5€", "--5", "1000000000", "9".repeat(50),
        )) {
            assertNull(typed, StoredValues.amount(typed))
        }
        for (notStored in listOf("12.5", "1,234", "-0", "007", "+5", "")) assertFalse(notStored, StoredValues.isAmount(notStored))
    }

    @Test
    fun dates_haveOneForm() {
        assertEquals(LocalDate.of(2024, 2, 29), StoredValues.date("2024-02-29"))
        for (text in listOf("", "2026-02-29", "2026-2-3", "11/28/2026", "2026-11-28T00:00", "+2026-11-28")) assertNull(text, StoredValues.date(text))
    }

    @Test
    fun signsAndCurrencies() {
        for (sign in listOf("$", "CA$", "€", "kr", "zł", "Rs.")) assertTrue(sign, StoredValues.isSign(sign))
        for (sign in listOf("", " ", "$ ", "5", "\n", "\uD83E", "123456789", "abcdefghi")) assertFalse(sign, StoredValues.isSign(sign))
        assertTrue(StoredValues.isCurrency("CAD"))
        for (code in listOf("", "cad", "CA", "CADS", "C4D")) assertFalse(code, StoredValues.isCurrency(code))
    }

    @Test
    fun aMerchant_isOneTrimmedLineOfValidText() {
        assertEquals("City Hardware", StoredValues.merchant("  City Hardware \n"))
        assertEquals("City Hardware", StoredValues.merchant("City\nHardware"))
        assertEquals("City Hardware", StoredValues.merchant("City\u2028Hardware"))
        assertEquals("Größe 🧾", StoredValues.merchant("Größe 🧾"))
        assertEquals("a\uFFFD", StoredValues.merchant("a\uD83E"))
        assertEquals("", StoredValues.merchant(" \t "))
    }
}
