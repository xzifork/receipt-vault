package com.receiptvault.app.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.testutil.ArchiveTestVault
import com.receiptvault.app.testutil.MutableClock
import com.receiptvault.app.testutil.jpegBytes
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The editor's Save ([ReceiptRepository.saveEdit]): only what it is given, in the stored form, in one statement. */
@RunWith(AndroidJUnit4::class)
@Config(application = Application::class)
class ReceiptSaveEditTest {

    private val clock = MutableClock(Instant.parse("2026-11-28T09:00:00Z"))
    private val vault = ArchiveTestVault(ApplicationProvider.getApplicationContext<Context>(), clock)

    @After
    fun tearDown() {
        vault.close()
    }

    @Test
    fun onlyTheGivenValues_areWritten_eachInItsStoredForm() {
        val uuid = vault.scan(jpegBytes(), note = "Old note")
        val other = vault.scan(jpegBytes())
        val untouched = vault.row(other)
        clock.advance(Duration.ofHours(1))
        var expected = vault.row(uuid)

        fun save(edit: ReceiptEdit, change: (ReceiptEntity) -> ReceiptEntity) {
            clock.advance(Duration.ofMinutes(1))
            vault.edit(uuid, edit)
            expected = change(expected).copy(updatedAt = clock.millis())
            assertEquals(edit.toString(), expected, vault.row(uuid))
        }
        fun values(change: (ReceiptValues) -> ReceiptValues): (ReceiptEntity) -> ReceiptEntity = { it.copy(values = change(it.values)) }

        save(ReceiptEdit(merchant = " City\nHardware "), values { it.copy(manualMerchant = "City Hardware") })
        save(ReceiptEdit(date = "2026-11-28"), values { it.copy(manualDate = "2026-11-28") })
        save(ReceiptEdit(total = EditedTotal("-42.85", ShownCurrency.Printed("$"))), values { it.copy(manualTotal = "-42.85", manualSign = "$") })
        save(ReceiptEdit(total = EditedTotal("40", ShownCurrency.Code("CAD"))), values { it.copy(manualTotal = "40", manualSign = null, manualCurrency = "CAD") })
        save(ReceiptEdit(note = " New\nnote ")) { it.copy(note = "New\nnote") }
        save(ReceiptEdit(merchant = "", date = ""), values { it.copy(manualMerchant = "", manualDate = "") })
        // Emptied: a currency picked before stays, for the next total.
        save(ReceiptEdit(total = EditedTotal("", null)), values { it.copy(manualTotal = "") })
        save(ReceiptEdit(total = EditedTotal("5", ShownCurrency.Printed("$"))), values { it.copy(manualTotal = "5", manualSign = "$", manualCurrency = null) })
        save(ReceiptEdit(total = EditedTotal("", null)), values { it.copy(manualTotal = "", manualSign = null) })
        save(ReceiptEdit(currency = ShownCurrency.Code("EUR")), values { it.copy(manualCurrency = "EUR") })
        // Back to the sign on the receipt: no currency of the user's.
        save(ReceiptEdit(currency = ShownCurrency.Printed("$")), values { it.copy(manualCurrency = null) })
        save(ReceiptEdit(note = "  ")) { it.copy(note = null) }
        assertEquals(untouched, vault.row(other))
    }

    @Test
    fun aValueWithoutAStoredForm_isRefused_andNothingIsWritten() {
        val uuid = vault.scan(jpegBytes())
        val before = vault.row(uuid)
        for (edit in listOf(
            ReceiptEdit(note = "New", date = "28.11.2026"),
            ReceiptEdit(note = "New", total = EditedTotal("12.5", null)),
            ReceiptEdit(note = "New", total = EditedTotal("12.50", ShownCurrency.Code("dollar"))),
            ReceiptEdit(note = "New", currency = ShownCurrency.Printed("")),
        )) {
            assertThrows(edit.toString(), IllegalArgumentException::class.java) { vault.edit(uuid, edit) }
        }
        assertEquals(before, vault.row(uuid))
    }

    @Test
    fun nothingChanges_inTheTrash_orOnceTheDatabaseIsFailed() {
        val uuid = vault.scan(jpegBytes())
        val id = vault.row(uuid).id
        vault.failed.set(true)
        assertThrows(DatabaseFailedException::class.java) { vault.edit(uuid, ReceiptEdit(merchant = "Shop")) }
        vault.failed.set(false)
        vault.moveToTrash(uuid)
        val before = vault.row(uuid)
        assertEquals(0, runBlocking { vault.repository.saveEdit(id, ReceiptEdit(merchant = "Shop")) })
        assertEquals(before, vault.row(uuid))
        assertEquals(0, runBlocking { vault.repository.saveEdit(id + 1, ReceiptEdit(merchant = "Shop")) })
    }
}
