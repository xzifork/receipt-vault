package com.receiptvault.app.data

import androidx.room.ColumnInfo
import com.receiptvault.app.data.extraction.ReceiptRules
import java.time.LocalDate
import kotlinx.serialization.Serializable

/**
 * A receipt's shop name, date and total (schema version 4; columns of `receipts`): what the rules found on the paper,
 * and what the user typed or checked. Every value is in its stored form ([StoredValues]).
 *
 * - The `extracted_` columns are written only by the extraction ([ReceiptExtraction]) and are made again from the pages'
 *   text whenever the rules change. They are not exported.
 * - The `manual_` columns are written only by the editor's Save and by an import. They win over what was found, and no
 *   rule ever changes them.
 */
data class ReceiptValues(
    @ColumnInfo(name = "extracted_merchant") val extractedMerchant: String? = null,
    @ColumnInfo(name = "extracted_date") val extractedDate: String? = null,
    @ColumnInfo(name = "extracted_total") val extractedTotal: String? = null,
    /** The currency sign as printed; null when the paper shows none. */
    @ColumnInfo(name = "extracted_sign") val extractedSign: String? = null,
    /** Something on the paper or the day of the scan contradicts how the date was read. */
    @ColumnInfo(name = "extracted_date_unsure", defaultValue = "0") val extractedDateUnsure: Boolean = false,
    /** Nothing else on the paper confirms the total, or a page could not be read. */
    @ColumnInfo(name = "extracted_total_unsure", defaultValue = "0") val extractedTotalUnsure: Boolean = false,
    /** The version of the rules that last ran on this receipt; 0 when they have not run on its current pages. */
    @ColumnInfo(name = "extraction_version", defaultValue = "0") val extractionVersion: Int = 0,
    /** NULL when the user has not corrected or checked it, empty when they emptied it. The same for the other two. */
    @ColumnInfo(name = "manual_merchant") val manualMerchant: String? = null,
    @ColumnInfo(name = "manual_date") val manualDate: String? = null,
    @ColumnInfo(name = "manual_total") val manualTotal: String? = null,
    /** The printed sign [manualTotal] was stored with; NULL when [manualCurrency] applies or no sign was known. */
    @ColumnInfo(name = "manual_sign") val manualSign: String? = null,
    /** The currency the user picked, or the assumed one [manualTotal] was stored with. */
    @ColumnInfo(name = "manual_currency") val manualCurrency: String? = null,
    /**
     * The currency of the phone's region when the rules first ran without finding a sign. Written once, so the amount
     * keeps its currency when the phone's region changes.
     */
    @ColumnInfo(name = "assumed_currency") val assumedCurrency: String? = null,
) {
    /** The shop name shown, or null when there is none. */
    val merchant: String? get() = (manualMerchant ?: extractedMerchant)?.ifEmpty { null }

    /** The receipt's date shown, or null when none is known. */
    val date: LocalDate? get() = (manualDate ?: extractedDate)?.let(StoredValues::date)

    /** The total shown, or null when there is none. */
    val total: String? get() = (manualTotal ?: extractedTotal)?.ifEmpty { null }

    /** A found date that may be wrong and that the user has not dealt with. */
    val isDateUnsure: Boolean get() = manualDate == null && extractedDateUnsure && date != null

    /** A found total that may be wrong and that the user has not dealt with. */
    val isTotalUnsure: Boolean get() = manualTotal == null && extractedTotalUnsure && total != null

    /**
     * The currency [total] is shown in: a code to show in the phone's short form, or the printed sign. A total typed before
     * any was known takes the one found or assumed since.
     */
    val currency: ShownCurrency?
        get() = when {
            manualCurrency != null -> ShownCurrency.Code(manualCurrency)
            manualTotal?.isNotEmpty() == true && manualSign != null -> ShownCurrency.Printed(manualSign)
            extractedSign != null -> ShownCurrency.Printed(extractedSign)
            else -> assumedCurrency?.let(ShownCurrency::Code)
        }

    /** Whether the current rules have run on the receipt's current pages. */
    val isExtracted: Boolean get() = extractionVersion >= ReceiptRules.VERSION
}

/** The currency an amount is shown in. */
@Serializable
sealed interface ShownCurrency {
    /** As printed on the receipt ("$"). */
    @Serializable
    data class Printed(val sign: String) : ShownCurrency

    /** Picked or assumed, a currency code ("CAD"). */
    @Serializable
    data class Code(val code: String) : ShownCurrency
}

/**
 * What the editor's Save stores of one receipt; null means not touched. Only the user's own values, and in one statement.
 *
 * @param merchant and [date] the new value, empty when the user emptied it.
 * @param total the new total with the currency it was shown in; null leaves both.
 * @param currency a currency picked while there is no amount; a printed one goes back to the sign on the receipt.
 * @param note the new note, empty for none.
 */
data class ReceiptEdit(
    val merchant: String? = null,
    val date: String? = null,
    val total: EditedTotal? = null,
    val currency: ShownCurrency? = null,
    val note: String? = null,
) {
    val isEmpty: Boolean get() = this == ReceiptEdit()
}

/**
 * A total ([amount] empty when the user emptied it) and the currency it was shown in. An emptied one's [currency] is only
 * the one picked with it; null leaves a currency picked before.
 */
data class EditedTotal(val amount: String, val currency: ShownCurrency?)
