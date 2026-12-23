package com.receiptvault.app.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.ReadingState
import com.receiptvault.app.data.ReceiptValues
import com.receiptvault.app.data.ShownCurrency
import com.receiptvault.app.data.extraction.ReceiptRules
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What the screens show of a receipt's values: which of them, in which currency, and the status in their place. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReceiptValueTextsTest {

    private val defaultLocale = Locale.getDefault()

    @After
    fun tearDown() {
        Locale.setDefault(defaultLocale)
    }

    private val found = ReceiptValues(
        extractedMerchant = "CITY HARDWARE",
        extractedDate = "2026-11-28",
        extractedTotal = "42.85",
        extractedSign = "$",
        extractionVersion = ReceiptRules.VERSION,
    )

    // --- Which value, in which currency ---

    @Test
    fun theUsersValues_comeBeforeTheFoundOnes_alsoWhenEmptied() {
        assertEquals(ShownValues("CITY HARDWARE", "$42.85", LocalDate.of(2026, 11, 28)), found.shown())
        assertEquals(
            ShownValues("Hardware", "$40", LocalDate.of(2026, 11, 27)),
            found.copy(manualMerchant = "Hardware", manualDate = "2026-11-27", manualTotal = "40", manualSign = "$").shown(),
        )
        val emptied = found.copy(manualMerchant = "", manualDate = "", manualTotal = "").shown()
        assertEquals(ShownValues(), emptied)
        assertTrue(emptied.isEmpty)
    }

    @Test
    fun aMark_goesWithTheUsersValue() {
        val unsure = found.copy(extractedTotalUnsure = true, extractedDateUnsure = true)
        assertTrue(unsure.shown().isTotalUnsure)
        assertTrue(unsure.shown().isDateUnsure)
        val checked = unsure.copy(manualTotal = "42.85", manualSign = "$", manualDate = "")
        assertFalse(checked.shown().isTotalUnsure)
        assertFalse(checked.shown().isDateUnsure)
        // Without a value there is nothing to mark.
        assertFalse(unsure.copy(extractedTotal = null).shown().isTotalUnsure)
    }

    @Test
    fun theCurrency_isThePickedOne_thenTheOneTheTotalWasStoredWith_thenThePrintedOne_thenTheAssumedOne() {
        val assumed = found.copy(extractedSign = null, assumedCurrency = "CAD")
        assertEquals(ShownCurrency.Code("CAD"), assumed.currency)
        assertEquals(ShownCurrency.Printed("$"), assumed.copy(extractedSign = "$").currency)
        assertEquals(ShownCurrency.Printed("€"), found.copy(manualTotal = "40", manualSign = "€").currency)
        // A total typed before the receipt was read has neither: the sign found since, else the assumed currency.
        assertEquals(ShownCurrency.Printed("$"), found.copy(manualTotal = "40").currency)
        assertEquals(ShownCurrency.Code("CAD"), assumed.copy(manualTotal = "40").currency)
        assertNull(ReceiptValues(manualTotal = "40").currency)
        assertEquals(ShownCurrency.Code("JPY"), found.copy(manualTotal = "40", manualCurrency = "JPY").currency)
        // Picked without an amount.
        assertEquals(ShownCurrency.Code("JPY"), found.copy(manualCurrency = "JPY").currency)
        // An emptied total leaves the printed sign for a new one.
        assertEquals(ShownCurrency.Printed("$"), found.copy(manualTotal = "").currency)
        assertNull(ReceiptValues().currency)
    }

    @Test
    fun amounts_areGrouped_withTheirCurrencyAndMinusBeforeThem() {
        Locale.setDefault(Locale.US)
        assertEquals("$1,234,567.89", shownAmount("1234567.89", ShownCurrency.Printed("$")))
        assertEquals("\u2212$12.90", shownAmount("-12.90", ShownCurrency.Printed("$")))
        assertEquals("999", shownAmount("999", null))
        assertEquals("kr 5.00", shownAmount("5.00", ShownCurrency.Printed("kr")))
        assertEquals("ALL 146.50", shownAmount("146.50", ShownCurrency.Code("ALL")))
        assertEquals("CA$5.00", shownAmount("5.00", ShownCurrency.Code("CAD")))
        assertEquals("$5.00", shownAmount("5.00", ShownCurrency.Code("USD")))
        assertEquals("QQQ 5.00", shownAmount("5.00", ShownCurrency.Code("QQQ")))
        // In Canada its own dollar has the short sign.
        Locale.setDefault(Locale.CANADA_FRENCH)
        assertEquals("$5.00", shownAmount("5.00", ShownCurrency.Code("CAD")))
        assertEquals("US$5.00", shownAmount("5.00", ShownCurrency.Code("USD")))
        assertEquals("\u221242.85", editableAmount("-42.85"))
    }

    @Test
    fun theListOfCurrencies_holdsThoseOfToday_thatCanBeStored() {
        val codes = allCurrencies().map { it.code }
        assertTrue(codes.containsAll(listOf("CAD", "CHF", "EUR", "JPY", "KRW", "MYR", "USD", "TWD")))
        assertEquals(codes.sorted().distinct(), codes)
        // No longer in use, or with three decimals.
        assertTrue(codes.none { it in listOf("DEM", "FRF", "KWD") })
        assertEquals(CurrencyChoice("QQQ", "QQQ", null), currencyChoice("QQQ"))
    }

    @Test
    fun days_areTheSameWhateverTheTimeZone() {
        Locale.setDefault(Locale.US)
        val context = ApplicationProvider.getApplicationContext<Application>()
        assertEquals("Sat, Nov 28, 2026", fullDay(context, LocalDate.of(2026, 11, 28)))
        assertEquals("Sat, Nov 28", shortDay(context, LocalDate.of(2026, 11, 28)))
        // 23:30 in Los Angeles is the next day in Tokyo.
        assertEquals(LocalDate.of(2026, 11, 28), dayAdded(1_795_937_400_000, ZoneId.of("America/Los_Angeles")))
        assertEquals(LocalDate.of(2026, 11, 29), dayAdded(1_795_937_400_000, ZoneId.of("Asia/Tokyo")))
    }

    // --- The status ---

    private val unread = ReceiptValues()

    private fun status(values: ReceiptValues, pending: Int = 0, failed: Boolean = false, reading: ReadingState = ReadingState.READING) =
        readStatus(values, pending, failed, reading)

    @Test
    fun unreadPages_sayWhatTheyWaitFor() {
        val expected = mapOf(
            ReadingState.READING to ReadStatus.READING,
            ReadingState.NEEDS_INTERNET to ReadStatus.WAITING,
            ReadingState.PLAY_SERVICES_OUTDATED to ReadStatus.WAITING,
            ReadingState.STOPPED to ReadStatus.WAITING,
            ReadingState.PLAY_SERVICES_MISSING to ReadStatus.NEEDS_PLAY_SERVICES,
        )
        assertEquals(ReadingState.entries.toSet(), expected.keys)
        for ((reading, status) in expected) assertEquals(status, status(unread, pending = 1, reading = reading))
    }

    @Test
    fun readPages_waitForTheRules_thenSayWhetherAnythingWasFound() {
        // Read, but the rules have not run yet: also when the recognizer is missing.
        assertEquals(ReadStatus.READING, status(unread, reading = ReadingState.NEEDS_INTERNET))
        val nothingFound = unread.copy(extractionVersion = ReceiptRules.VERSION)
        assertEquals(ReadStatus.UNREADABLE, status(nothingFound))
        assertNull(status(nothingFound.copy(extractedTotal = "5.00")))
        assertNull(status(found))
        assertNull(status(found.copy(extractedTotalUnsure = true)))
        // One page failed: its receipt has a marked total.
        assertEquals(ReadStatus.UNREADABLE, status(found.copy(extractedTotalUnsure = true), failed = true))
        // Rules of an older version ran: they run again.
        assertEquals(ReadStatus.READING, status(found.copy(extractionVersion = 0, extractedDate = null)))
    }

    @Test
    fun whatTheUserDealtWith_needsNoStatus() {
        val typed = ReceiptValues(manualMerchant = "Shop", manualDate = "", manualTotal = "5")
        for (reading in ReadingState.entries) assertNull(status(typed, pending = 1, failed = true, reading = reading))
        assertEquals(ReadStatus.READING, status(typed.copy(manualDate = null), pending = 1))
        assertNull(status(found, pending = 1))
        assertEquals(ReadStatus.READING, status(found.copy(extractedTotalUnsure = true), pending = 1))
    }
}
