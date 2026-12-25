package com.receiptvault.app.data.extraction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** [TotalRule] on invented receipts. */
class TotalRuleTest {

    /** The total, with "?" when it is marked, or null without one. */
    private fun total(vararg pages: String, isComplete: Boolean = true): String? {
        val reading = readPaper(*pages, isComplete = isComplete)
        return reading.total?.let { if (reading.isTotalUnsure) "$it?" else it }
    }

    @Test
    fun subtotalPlusTax_confirmsTheTotal() = assertEquals(
        "42.85",
        total(
            """
            CITY HARDWARE
            Wall paint 24.90
            Roller set 9.95
            Masking tape 4.50
            SUBTOTAL 39.35
            TAX 3.50
            TOTAL $42.85
            """,
        ),
    )

    @Test
    fun cashAndChange_theCashHandedOverIsNotTheTotal() {
        assertEquals("7.20", total("HARBOUR BAKERY\nTOTAL 7.20\nCASH 20.00\nCHANGE 12.80"))
        // Also when no total word stands beside it.
        assertEquals("7.20", total("HARBOUR BAKERY\nBread 4.00\nRolls 3.20\n7.20\nCASH 20.00\nCHANGE 12.80"))
    }

    @Test
    fun aTaxTable_doesNotTakeTheTotalsPlace() = assertEquals(
        "106.00",
        total(
            """
            MILL GARAGE
            Service 100.00
            Total Excl. GST 100.00
            GST 6.00
            Total Incl. GST 106.00
            GST Summary Amount Tax
            SR 6% 100.00 6.00
            """,
        ),
    )

    @Test
    fun aTip_isPartOfTheTotal_whenTheSumWasPaid() {
        assertEquals("60.00", total("PIER CAFE\nSUBTOTAL 46.30\nTAX 3.70\nTOTAL 50.00\nTIP 10.00\nVISA 60.00"))
        // A second total after the tip row.
        assertEquals("60.00", total("PIER CAFE\nSUBTOTAL 46.30\nTAX 3.70\nTOTAL 50.00\nTIP 10.00\nTOTAL 60.00"))
        // Suggested tips are no tip.
        assertEquals("50.00", total("PIER CAFE\nSUBTOTAL 46.30\nTAX 3.70\nAMOUNT DUE 50.00\nGratuity\n18% 9.00\nTotal: 59.00")?.removeSuffix("?"))
        assertEquals("50.00", total("PIER CAFE\nSUBTOTAL 46.30\nTAX 3.70\nTOTAL 50.00\nTip 18% 9.00\nTip 20% 10.00"))
    }

    @Test
    fun otherRowsWithTheWordTotal_areNoTotal() {
        for (row in listOf("TOTAL SAVED 88.00", "TOTAL COUPONS 88.00", "Sub.Total 88.00", "SUBT0TAL 88.00", "TOTAL TAX 88.00", "TOTAL DISCOUNT 88.00", "TOTAL FOOD 88.00", "TOTAL WINE 88.00")) {
            assertEquals(row, "12.00", total("FRESH MARKET\nMilk 12.00\n$row\nTOTAL 12.00")?.removeSuffix("?"))
        }
        // Part of a shop's name.
        val wine = readPaper("TOTAL WINE & MORE 14.99\nRed wine 14.99\nWhite wine 9.99\nTOTAL 24.98")
        assertEquals("24.98", wine.total)
    }

    @Test
    fun aTotalIncludingOrAfterTax_isTheTotal() {
        for (label in listOf("TOTAL INCL TAX", "TOTAL (INCL. TAX)", "Total incl.tax", "TOTAL AFTER TAX", "TOTAL INCLUDING TAX", "TOTAL INC TAX")) {
            assertEquals(label, "106.00", total("MILL GARAGE\nTOTAL 100.00\nTAX 6.00\n$label 106.00")?.removeSuffix("?"))
            assertEquals(label, "106.00", total("MILL GARAGE\nSUBTOTAL 100.00\nTAX 6.00\n$label 106.00"))
        }
        // With less than another total it is the tax.
        for (tax in listOf("TAX", "GST", "VAT")) for (label in listOf("TOTAL INCL $tax", "TOTAL INCL $tax OF", "TOTAL INC. $tax", "TOTAL $tax INCL")) {
            assertEquals(label, "106.00", total("MILL GARAGE\nTOTAL 106.00\n$label 6.00\nVISA 106.00"))
            assertEquals(label, "106.00", total("MILL GARAGE\n$label\n6.00\nTOTAL\n106.00\nVISA 106.00")?.removeSuffix("?"))
        }
        assertEquals("106.00", total("MILL GARAGE\nTOTAL INCL GST 106.00\nTOTAL INCL GST OF 6.00\nVISA 106.00"))
        // With more than a tax it is the total after a discount.
        assertEquals("106.00?", total("MILL GARAGE\nTOTAL 120.00\nDISCOUNT 14.00\nTOTAL INCL GST 106.00\nVISA 106.00"))
        assertEquals("20.00?", total("MILL GARAGE\nTOTAL 60.00\nVOUCHER 40.00\nTOTAL INCL GST 20.00\nVISA 20.00"))
        // The tax itself, and the amount without it, are no total.
        for (label in listOf("TOTAL TAX", "TOTAL BEFORE TAX", "TAX TOTAL")) {
            assertEquals(label, "100.00", total("MILL GARAGE\nTOTAL 100.00\n$label 6.00\nVISA 100.00"))
        }
    }

    @Test
    fun aLargerCardPayment_marksTheTotal() {
        assertEquals("30.00?", total("BIGMART\nTOTAL 30.00\nVISA 42.50"))
        assertEquals("30.00", total("BIGMART\nTOTAL 30.00\nVISA 30.00"))
    }

    @Test
    fun twoTotals_areMarked_untilOneIsConfirmed() {
        assertEquals("182.64?", total("BIGMART\nTOTAL 171.02\nDELIVERY 11.62\nAMOUNT DUE 182.64"))
        val reading = readPaper("BIGMART\nTOTAL 171.02\nDELIVERY 11.62\nAMOUNT DUE 182.64")
        assertEquals(listOf("182.64", "171.02", "11.62"), reading.totals.map { it.value })
        assertEquals("171.02", total("BIGMART\nSUBTOTAL 160.00\nTAX 11.02\nTOTAL 171.02\nBALANCE DUE 0.00"))
    }

    @Test
    fun amountsAreReadAsPrinted() {
        assertEquals("12.50", total("FOURNIL\nPain 12,50\nTOTAL 12,50 €")?.removeSuffix("?"))
        assertEquals("1234.50", total("MOBEL\nTOTAL 1.234,50")?.removeSuffix("?"))
        assertEquals("1234.50", total("FURNITURE\nTOTAL $1,234.50")?.removeSuffix("?"))
        assertEquals("1200", total("NOODLES\nTOTAL ¥1200")?.removeSuffix("?"))
        assertEquals("1234", total("NOODLES\nTOTAL 1,234")?.removeSuffix("?"))
        assertEquals("12.50", total("KIOSK\nTOTAL 12.5")?.removeSuffix("?"))
        // It can mean either.
        assertNull(total("NOODLES\nTOTAL 1.234"))
    }

    @Test
    fun aRefund_keepsItsMinus() {
        for (printed in listOf("-42.85", "$-42.85", "-$42.85", "− 42.85".replace(" ", ""), "42.85-")) {
            assertEquals(printed, "-42.85", total("CITY HARDWARE\nRETURN\nTOTAL $printed")?.removeSuffix("?"))
        }
        // A dash before the amount is none.
        assertEquals("42.85", total("CITY HARDWARE\nTOTAL - 42.85")?.removeSuffix("?"))
        assertEquals("42.85", total("CITY HARDWARE\nTOTAL-42.85")?.removeSuffix("?"))
    }

    @Test
    fun theOnlyAmount_isSureWithATotalWord_andMarkedWithout() {
        assertEquals("6.00", total("AIRPORT PARKING\nTOTAL 6.00"))
        assertEquals("6.00?", total("AIRPORT PARKING\nLevel 2 6.00"))
        assertNull(total("AIRPORT PARKING\nNo amount here"))
        // What is still due is no total paid.
        assertNull(total("CLINIC\nDUE 20.00"))
        assertEquals("28.00?", total("PIER CAFE\nTea set 28.00\nSubtotal 28.00\nDue 28.00"))
    }

    @Test
    fun wholeNumbersOnOtherRows_keepAWholeTotalFromBeingTheOnlyAmount() {
        assertEquals("1200?", total("NOODLES\nNOODLES 800\nTEA 500\nTOTAL 1200"))
        assertEquals("1200?", total("NOODLES\n¥800 noodles, large\nTOTAL ¥1200"))
        assertEquals("1200?", total("NOODLES\nTOTAL 1,200\nCASH 2,000"))
        // The same number, or numbers that stand where no amount does.
        assertEquals("1200", total("AIRPORT PARKING\nLevel 2 north\nTel 555 0188\nTOTAL 1200\nVISA 1200"))
    }

    @Test
    fun change_isItsOwnWordBelowTheTotalOrPayment() {
        assertEquals("53.99", total("MILL GARAGE\nOIL CHANGE 49.99\nSUBTOTAL 49.99\nTAX 4.00\nTOTAL 53.99\nVISA 53.99"))
        assertEquals("53.99", total("MILL GARAGE\nCashier 12\nOIL CHANGE 49.99\nSUBTOTAL 49.99\nTAX 4.00\nTOTAL 53.99\nVISA 53.99"))
        assertEquals("12.00", total("BUREAU\nTOTAL 12.00\nVISA 12.00\nEXCHANGED 5.00")?.removeSuffix("?"))
        assertEquals("7.20", total("HARBOUR BAKERY\nTOTAL 7.20\nCASH 20.00\nCHANGEDUE 12.80"))
        // Alone on its row it also counts above the total: the cash handed over is not the total.
        assertEquals("7.20", total("HARBOUR BAKERY\nBread 7.20\nChange: 12.80\nTOTAL CASH 20.00")?.removeSuffix("?"))
        assertEquals("7.20", total("HARBOUR BAKERY\nBread 7.20\nCHANGE DUE $12.80\nTOTAL CASH 20.00")?.removeSuffix("?"))
        // Items.
        assertEquals("53.99", total("MILL GARAGE\nCHANGE OIL 49.99\nSUBTOTAL 49.99\nTAX 4.00\nTOTAL 53.99\nVISA 53.99"))
        assertEquals("15.00", total("BIGMART\nCHANGE MAT 12.00\nMILK 3.00\nTOTAL 15.00\nVISA 15.00"))
    }

    @Test
    fun net_isItsOwnWord() {
        assertEquals("NET", "80.00", total("CITY HARDWARE\nLamp 20.00\nShelf 60.00\nNET 80.00"))
        assertEquals("90.00?", total("CITY HARDWARE\nCABINET 80.00\nLamp 10.00\n90.00"))
    }

    @Test
    fun labelAndAmount_onSeparateRows() {
        assertEquals("18.40", total("FRESH MARKET\nApples 10.40\nCheese 8.00\nTOTAL\n$18.40\nVISA 18.40"))
        assertEquals("18.40", total("FRESH MARKET\nApples 10.40\nCheese 8.00\n$18.40\nTOTAL\nVISA 18.40"))
        assertEquals("1840", total("NOODLES\nTOTAL\n¥1840")?.removeSuffix("?"))
    }

    @Test
    fun amountsBelowTheirLabels_theLastItemsPriceIsNotTheTotal() {
        assertEquals("4.30", total("PIER CAFE\nMilk\n4.00\nTOTAL\n4.30\nVISA ****1234")?.removeSuffix("?"))
        assertEquals("4.30", total("PIER CAFE\nMilk\n4.00\nTAX\n0.30\nTOTAL\n4.30\nVISA ****1234"))
        assertEquals("9.60", total("PIER CAFE\nTea\n4.00\nCake\n4.00\nTOTAL\n8.00\nTIP\n1.60\nTOTAL\n9.60")?.removeSuffix("?"))
        // Above them, a card's balance below included.
        assertEquals("8.30", total("PIER CAFE\n8.00\nMilk\n0.30\nTAX\n8.30\nTOTAL\n8.30\nVISA\n90.00\nBALANCE")?.removeSuffix("?"))
    }

    @Test
    fun aTotalRowWithItsOwnNumber_takesNoAmountOfTheRowsBesideIt() {
        assertEquals("8.00", total("PIER CAFE\nTea\n4.00\nTea\n4.00\nTOTAL\nUSD 8.00"))
        for ((row, isTotal) in listOf("TOTAL 12.5" to "12.50", "TOTAL $12" to "12")) {
            assertEquals(row, isTotal, total("PIER CAFE\nMilk\n4.00\n$row")?.removeSuffix("?"))
        }
        assertEquals("8.00", total("PIER CAFE\nMilk\n4.00\nCake\n4.00\nTOTAL\nVISA 8.00")?.removeSuffix("?"))
        assertEquals("4.30?", total("PIER CAFE\nMilk\n4.00\nTOTAL 4.3Z"))
    }

    // --- A supermarket paper that names its total "BALANCE" and prints a savings section below ---

    private val items = """
        MOONPIER MARKET
        Rye crackers 4.10 4.10 S
        Rye crackers 4.10 4.10 S
        Rye crackers 4.10 4.10 S
        Pear jam 9.40 8.90 S
        Oat bars 2.60 2.60 S
    """.trimIndent()

    private val end = listOf(
        "TAX" to "0.00", "*** BALANCE" to "23.80", "Credit Purchase" to null, "PAYMENT AMOUNT" to "23.80", "Visa" to "23.80",
        "CHANGE" to "0.00", "YOUR SAVINGS" to null, "Store Savings" to "0.50", "Total" to "0.50",
        "TOTAL NUMBER OF ITEMS SOLD = 5" to null,
    )

    /** [end] below [items], with each amount beside, below or above its label. */
    private fun paper(end: List<Pair<String, String?>> = this.end, join: (String, String) -> String) =
        items + "\n" + end.joinToString("\n") { (label, amount) -> if (amount == null) label else join(label, amount) }

    private val forms = mapOf<String, (String, String) -> String>(
        "beside" to { label, amount -> "$label $amount" },
        "below" to { label, amount -> "$label\n$amount" },
        "above" to { label, amount -> "$amount\n$label" },
    )

    private fun misread(vararg words: Pair<String, String>) =
        end.map { (label, amount) -> words.fold(label) { text, (word, asRead) -> text.replace(word, asRead) } to amount }

    @Test
    fun aBalance_isTheTotal_andTheSavingsTotalIsNot_howeverLabelAndAmountStand() {
        for ((form, join) in forms) {
            assertEquals(form, "23.80", total(paper(join = join)))
            // One of the names, or the heading of the savings, misread.
            assertEquals(form, "23.80", total(paper(misread("BALANCE" to "B4LNCE"), join)))
            assertEquals(form, "23.80", total(paper(misread("PAYMENT" to "PAVNENT"), join)))
            assertEquals(form, "23.80", total(paper(misread("YOUR SAVINGS" to "Y0UR S4V"), join)))
            // No name left: the largest amount, not the price printed most often.
            assertEquals(form, "23.80", total(paper(misread("BALANCE" to "B4LNCE", "PAYMENT" to "PAVNENT"), join))?.removeSuffix("?"))
        }
    }

    @Test
    fun withoutATotalWord_theLargestAmountThatCanBeOne_isTaken_marked() {
        fun first(paper: String) = readPaper(paper).totals.map { it.value }
        assertEquals("23.80?", total("$items\n23.80"))
        // The buttons follow the same order.
        assertEquals(listOf("23.80", "9.40", "8.90", "4.10", "2.60"), first("$items\n23.80"))
        // Known to be something else.
        for (row in listOf("YOU SAVED 40.00", "Store savings 40.00", "Points 40.00", "Card balance 40.00", "Rewards balance 40.00")) {
            assertEquals(row, "12.00?", total("FRESH MARKET\nMilk 4.00\nLamp 8.00\n12.00\n$row"))
            assertEquals(row, "40.00", first("FRESH MARKET\nMilk 4.00\nLamp 8.00\n12.00\n$row").last())
        }
        assertEquals("12.00?", total("FRESH MARKET\nMilk 4.00\n12.00\nCASH 20.00\nCHANGE 7.90"))
        assertEquals("5.00?", total("FRESH MARKET\nRice 5.00\nMilk 2.20\nCASH 20.00\nCHANGE 12.80"))
        assertEquals("12.00?", total("FRESH MARKET\nSUBTOTAL 11.00\nTAX 0.90\n12.00"))
        // With nothing larger below it, a subtotal can be the total.
        assertEquals("11.00?", total("FRESH MARKET\nMilk 4.00\nSUBTOTAL 11.00\nVISA 11.00"))
    }

    @Test
    fun otherWordsForTheTotal() {
        for (label in listOf(
            "BALANCE", "**** BALANCE", "BAL", "18:40 Balance", "TAX 0.90 BAL", "Payment Due", "Amt Due", "Ant Due",
            "Amt. Due", "Ant.Due", "Total with Tax", "PAYMENT AMOUNT",
        )) {
            assertEquals(label, "15.90", total("FRESH MARKET\nMilk 4.00\nLamp 11.00\nWas 18.00\n$label 15.90\nVISA 15.90"))
        }
    }

    @Test
    fun weakWords_comeBeforeUnnamedAmounts_butNeverBeforeATotal() {
        for (label in listOf(
            "Amount:", "AMOUNT", "Payment", "Fuel Sale", "FUEL TOTAL", "Fuel Amount", "Sale Amount", "Amount Paid", "Paid Amount:", "Tot Paid:",
            "Total Paid", "AUTH AMT :", "Authorized Amount", "2 ITEMS TOTAL:", "TOTAL FOR 5 ITEMS",
        )) {
            assertEquals(label, "15.90?", total("FRESH MARKET\nMilk 4.00\nWas 18.00\n$label 15.90"))
            assertEquals(label, "15.90?", total("FRESH MARKET\nMilk 4.00\nWas 18.00\n$label\n15.90"))
            for (name in listOf("TOTAL", "BALANCE")) {
                assertEquals("$label, $name", "15.90", total("FRESH MARKET\nMilk 4.00\n$name 15.90\n$label 18.90")?.removeSuffix("?"))
                assertEquals("$label, $name", "15.90", total("FRESH MARKET\nMilk 4.00\n$name 15.90\n$label 20.00\nCHANGE 4.10")?.removeSuffix("?"))
            }
            // Cash handed over.
            assertEquals(label, "15.90", total("FRESH MARKET\nMilk 4.00\n15.90\n$label 20.00\nCHANGE 4.10")?.removeSuffix("?"))
        }
    }

    @Test
    fun aBalanceOfSomethingElse_isNoTotal() {
        for (label in listOf(
            "Previous balance", "Account balance", "Card balance", "GIFT CARD BALANCE", "Points balance", "Rewards balance",
            "Remaining balance", "Available balance", "NEW BALANCE", "Beginning balance", "End bal", "Balance forward", "Store credit balance",
            "Last payment amount", "Minimum payment amount",
        )) {
            assertEquals(label, "12.00", total("FRESH MARKET\nMilk 12.00\nTOTAL 12.00\nVISA 12.00\n$label 88.00"))
        }
        // What is left after a payment: change, or nothing.
        assertEquals("18.60", total("FRESH MARKET\nMilk 18.60\nTOTAL 18.60\nCASH 20.00\nBalance 1.40")?.removeSuffix("?"))
        assertEquals("35.00", total("FRESH MARKET\nLamp 35.00\nTOTAL 35.00\nVISA 35.00\nBALANCE 0.00"))
        assertEquals("35.00?", total("FRESH MARKET\nLamp 35.00\nVISA 35.00\nBALANCE 0.00"))
        assertEquals("50.00", total("FRESH MARKET\nLamp 50.00\nTOTAL 50.00\nGIFT CARD 20.00\nBALANCE 30.00\nVISA 30.00"))
        assertEquals("24.00", total("PIER CAFE\nTea 20.00\nPAYMENT AMOUNT 20.00\nTIP 4.00\nTOTAL 24.00"))
    }

    @Test
    fun aBalanceOrPayment_belowATotal_isNoTotal() {
        assertEquals("23.45", total("FRESH MARKET\nLamp 23.45\nTOTAL 23.45\nEBT 23.45\nBALANCE 156.20")?.removeSuffix("?"))
        assertEquals("23.45", total("FRESH MARKET\nLamp 23.45\nTOTAL 23.45\nPAYMENT AMOUNT 50.00")?.removeSuffix("?"))
        assertEquals("120.00", total("FRESH MARKET\nLamp 120.00\nTotal 120.00\nVisa 120.00\nNext payment due 20.00"))
        assertEquals("120.00", total("FRESH MARKET\nLamp 120.00\nTotal 120.00\nVisa 120.00\nPAYMENT DUE 20.00"))
        assertEquals("15.90", total("FRESH MARKET\nMilk 4.00\nLamp 11.90\nTOTAL 15.90\nPAYMENT AMOUNT 20.00\nCHANGE 4.10")?.removeSuffix("?"))
        assertEquals("15.90", total("FRESH MARKET\nMilk 4.00\nLamp 11.90\n15.90\nPAYMENT AMOUNT 20.00\nCHANGE 4.10")?.removeSuffix("?"))
        assertEquals("23.45", total("FRESH MARKET\nLamp 23.45\nBALANCE 23.45\nEBT 23.45\nBALANCE 156.20")?.removeSuffix("?"))
        // Printed again after a voucher or another tax, before the payment.
        assertEquals("15.96", total("FRESH MARKET\nLamp 15.00\nTAX 0.90 BAL 15.90\nTAX 0.96 BAL 15.96\nCASH 20.00\nCHANGE 4.04"))
        // The total and the tip.
        assertEquals("24.00", total("PIER CAFE\nTea 20.00\nTOTAL 20.00\nTIP 4.00\nBALANCE 24.00")?.removeSuffix("?"))
    }

    @Test
    fun whatIsDueAfterADate_isNoTotal() {
        for (label in listOf("AMOUNT DUE AFTER 11/03/2026", "Amount Due After Nov 3, 2026", "Total due thereafter", "If paid after 11/03/26 pay amount")) {
            assertEquals(label, "40.00", total("CITY WATER\nWater 25.00\nSewer 15.00\nAMOUNT DUE 40.00\n$label 44.00"))
            assertEquals(label, "40.00?", total("CITY WATER\nUsage 38.00\n40.00\n$label 44.00"))
        }
        assertEquals("40.00", total("KIOSK\nLamp 45.00\nTOTAL AFTER MARKDOWN 40.00\nVISA 40.00"))
        // An amount behind "after" is no date.
        assertEquals("80.00?", total("KIOSK\nLamp 100.00\nTOTAL AFTER 20.00 DEPOSIT 80.00"))
        assertEquals("40.00?", total("CITY WATER\nAmount due 40.00\nAmount due after 28.11.26 44.00"))
    }

    @Test
    fun withoutATotalWord_theOneCardPayment_comesBeforeALargerAmount_marked() {
        for (row in listOf("VISA 32.00", "11/04/2026 VS 4321 32.00", "MC *4321 32.00", "AX ****1003 32.00", "Visa -32.00", "MC 32.00", "11/04 AX 32.00", "4-NOV-26 VI -32.00")) {
            assertEquals(row, "32.00?", total("HARBOUR INN\nRoom 30.00\nTax 2.00\nRate 45.00\n$row"))
        }
        assertEquals("-32.00?", total("HARBOUR INN\nRoom -30.00\nRate -45.00\nVISA -32.00"))
        // What is missing to the larger amount is printed: another payment, or a tip that was added. And words that are no card.
        for (other in listOf("CASH", "Apple Pay", "Pier Points")) {
            assertEquals(other, "45.00?", total("HARBOUR INN\nDinner 45.00\n$other 20.00\nVISA 25.00"))
        }
        assertEquals("45.00?", total("HARBOUR INN\nDinner 40.00\nVISA 40.00\nTip 5.00\n45.00"))
        assertEquals("8.00?", total("KIOSK\nMC DOUBLE 3.29\nFries 8.00"))
        assertEquals("20.00?", total("KIOSK\nLions VS Bears 12.00\nMug 20.00"))
        assertEquals("80.00?", total("KIOSK\nVISA gift card 50.00\nMug 80.00"))
        // Several payments, a word that is no card, and the larger amount with its first digit lost.
        assertEquals("45.00?", total("HARBOUR INN\nRoom 30.00\nRate 45.00\nVISA 32.00\nVISA 12.00"))
        assertEquals("45.00?", total("HARBOUR INN\nRoom 30.00\nRate 45.00\nT ax 2.00"))
        assertEquals("39.80?", total("HARBOUR INN\nLunch 39.80\nVISA 9.80"))
        assertEquals("45.00", total("HARBOUR INN\nRoom 30.00\nBreakfast 15.00\nTOTAL 45.00\nVISA 32.00")?.removeSuffix("?"))
    }

    @Test
    fun aTotalWordInASentence_isNoTotal() {
        for (row in listOf("we charged your card 30.00 to pay for the ride", "If you like to pay by mail add 30.00", "I agree to pay any fee 30.00")) {
            assertEquals(row, "40.00?", total("CITY CABS\nRide 40.00\n$row"))
        }
        // The whole number in it, that is; an amount can stand behind the text of another column.
        assertEquals("40.00?", total("CITY CABS\nRide 40.00\nThe total is valid for the next 8 days"))
        assertEquals("40.00?", total("CITY CABS\nRide 45.00\nThank you for riding with us today Total 40.00"))
        assertEquals("40", total("CITY CABS\nTOTAL TO PAY 40"))
        for (row in listOf(
            "Please pay the total amount due by 15 Oct 2026", "For the total amount due please call us on 555 1234", "For the total amount due please call our desk 1234",
        )) {
            assertEquals(row, "40.00?", total("CITY WATER\nUsage 40.00\n$row"))
        }
        assertEquals("8.00?", total("PIER CAFE\nCake 8.00\nPay a total of 8 visits and get one free 10"))
        // One beside a currency sign counts there too.
        assertEquals("1200", total("NOODLE BAR\nTOTAL AMOUNT TO PAY INCL. TAX ¥1200"))
        assertEquals("1200", total("NOODLE BAR\nTOTAL AMOUNT TO PAY ¥1200 incl. all taxes"))
        assertEquals("80.00?", total("KIOSK\nLamp 100.00\nTO PAY80.00"))
    }

    @Test
    fun aBalance_withItsFirstStarReadAsALetter_isTheTotal() =
        assertEquals("12.00", total("FRESH MARKET\nMilk 4.00\nLamp 8.00\nX** BALANCE 12.00"))

    @Test
    fun aSavingsTotal_thatCannotBeToldFromTheTotal_isMarked() {
        // The heading misread, or no amount beside the savings.
        assertEquals("12.00?", total("FRESH MARKET\nMilk 4.00\nLamp 8.00\nTOTAL 12.00\nY0UR S4V\nTotal 1.00"))
        assertEquals("12.00?", total("FRESH MARKET\nMilk 4.00\nLamp 8.00\nTOTAL 12.00\nYOUR SAVINGS\nTotal 1.00"))
        // The real total misread as well.
        assertEquals("1.00?", total("FRESH MARKET\nMilk 4.00\nLamp 8.00\nT0T4L 12.00\nYOUR SAVINGS\nTotal 1.00"))
    }

    @Test
    fun aRowWithItsOwnNumber_belowTheLastAmount_doesNotTakeIt() {
        for (row in listOf("TAX ID 12-345", "VAT NO 123 4567", "Points earned 12")) {
            assertEquals(row, "7.20", total("HARBOUR BAKERY\nBread 7.20\nTOTAL\n7.20\nCASH\n20.00\nCHANGE\n12.80\n$row"))
        }
    }

    @Test
    fun aSecondBalance_isTheTotal_whenItWasPaid() {
        assertEquals("13.90", total("FRESH MARKET\nLamp 15.90\nBALANCE 15.90\nCOUPON 2.00\nBALANCE 13.90\nVISA 13.90")?.removeSuffix("?"))
        assertEquals("15.90?", total("FRESH MARKET\nLamp 15.00\nORDER TOTAL 15.00\nSALES TAX 0.90\nBALANCE 15.90"))
    }

    @Test
    fun aSavingsTotal_isNoTotal_butTheRealOneStaysBesideSavings() {
        assertEquals("20.00", total("FRESH MARKET\nLamp 20.00\nTOTAL 20.00\nVISA 20.00\nSale savings 3.00\nCard savings 1.00\nTotal 4.00"))
        // Savings without that word on their rows leave a second total.
        assertEquals("20.00?", total("FRESH MARKET\nLamp 20.00\nTOTAL 20.00\nVISA 20.00\nYOUR SAVINGS\nStore 3.00\nCoupons 1.00\nTotal 4.00"))
        // The real total below or beside savings.
        assertEquals("16.00", total("FRESH MARKET\nLamp 20.00\nYOUR SAVINGS 4.00\nTOTAL 16.00\nVISA 16.00"))
        assertEquals("16.00", total("FRESH MARKET\nLamp 20.00\nYOUR SAVINGS\n4.00\nTOTAL\n16.00\nVISA 16.00"))
        assertEquals("16.00", total("FRESH MARKET\nSale savings\nLamp 16.00\nTOTAL 16.00\nTAX 0.00"))
        // Half price: as much saved as paid.
        assertEquals("10.00", total("FRESH MARKET\nLamp 20.00\nYOU SAVED 10.00\nTOTAL 10.00\nVISA 10.00"))
        assertEquals("10.00", total("FRESH MARKET\nLamp 20.00\nYOU SAVED 10.00\nTOTAL 10.00\nCASH 15.00\nCHANGE 5.00"))
        assertEquals("10.00", total("FRESH MARKET\nLamp 20.00\nYOU SAVED 10.00\nTOTAL 10.00"))
    }

    @Test
    fun severalPages_areReadAsOnePaper_andAMissingOneMarksTheTotal() {
        val items = "CITY HARDWARE\nWall paint 24.90\nRoller set 9.95"
        val end = "SUBTOTAL 34.85\nTAX 2.00\nTOTAL 36.85"
        assertEquals("36.85", total(items, end))
        assertEquals("36.85?", total(items, end, isComplete = false))
        assertEquals(6, readPaper(items, end).totals.first().row.plus(1))
    }

    @Test
    fun theItemsSum_confirms_andAnUnconfirmedTotalIsMarked() {
        assertEquals("15.00", total("KIOSK\nPens 5.00\nPaper 10.00\nTOTAL 15.00"))
        assertEquals("16.00?", total("KIOSK\nPens 5.00\nPaper 10.00\nTOTAL 16.00"))
        // The same amount twice confirms it.
        assertEquals("16.00", total("KIOSK\nPens 5.00\nPaper 10.00\nTOTAL 16.00\nSigned for 16.00"))
        // Rounded to five cents: the rounded amount was paid.
        assertEquals("15.05", total("KIOSK\nPens 5.02\nPaper 10.01\nTotal 15.03\nRounding 0.02\nRounded total 15.05\nCASH 20.05\nCHANGE 5.00"))
    }

    @Test
    fun numbersThatAreNoAmounts_areNotOffered() {
        val reading = readPaper("KIOSK\n11.28.2026 14:26:03\nTel 555.0188.20\n6.25%\nVAT 12.50%\nPens 5.00\nTOTAL 5.00")
        assertEquals(listOf("5.00"), reading.totals.map { it.value })
        assertTrue(readPaper("").totals.isEmpty())
        assertFalse(readPaper("").isTotalUnsure)
    }

    @Test
    fun theSign_isTheOnePrintedBesideTheTotal_elseTheMostCommonOne() {
        fun sign(paper: String) = readPaper(paper).sign
        assertEquals("$", sign("KIOSK\nTOTAL $5.00"))
        assertEquals("€", sign("KIOSK\nTOTAL 5,00 €"))
        assertEquals("CA$", sign("KIOSK\nTOTAL CA$5.00"))
        assertEquals("RM", sign("KIOSK\nPens RM5.00\nTOTAL 5.00"))
        assertEquals("$", sign("KIOSK\nExchange €4.60\nTOTAL $5.00"))
        assertEquals("¥", sign("KIOSK\nNOODLES ¥800\nTEA ¥400\nTOTAL 1200"))
        assertEquals("$", sign("KIOSK\n99¢\n50¢\nTOTAL $5.00"))
        assertNull(sign("KIOSK\n99¢\nPens 0.50¢\nTOTAL 5.00"))
        assertNull(sign("KIOSK\nCable 6 Ft\nRM 204\nTOTAL 1200"))
        assertNull(sign("KIOSK\nTOTAL 5.00"))
        // Letters of a word are no sign.
        assertNull(sign("KIOSK\nFARM 5.00\nTOTAL 5.00"))
    }

    @Test
    fun misreadLabels_stillNameTheirAmounts() {
        for (label in listOf("T0TAL", "TOTAI", "TOTA1", "TOTL", "TOTTAL", "BAIANCE", "AM0UNT DUE")) {
            assertEquals(label, "12.00", total("PIER CAFE\nSoup 4.50\nPie 7.50\n$label 12.00"))
        }
        assertEquals("7.20", total("HARBOUR BAKERY\nBread 7.20\nTOTAI 7.20\nCASH 20.00\nCHAMGE 12.80"))
        assertEquals("12.60", total("PIER CAFE\nSoup 12.00\nSUBTOIAL 12.00\nTAX 0.60\nTOTAL 12.60"))
    }

    @Test
    fun wordsOneLetterFromALabel_areNoLabels() {
        for (item in listOf("TV MOUNT", "Valance", "Tonal", "Debut", "Chang", "Charge", "Amounts", "Payments", "Mr Chang")) {
            val reading = readPaper("CITY HARDWARE\n$item 30.00\nTape 4.50")
            assertEquals(item, "30.00", reading.total)
            assertTrue(item, reading.isTotalUnsure)
            assertEquals(item, "34.50", total("CITY HARDWARE\n$item 30.00\nTape 4.50\nTOTAL 34.50"))
        }
        assertEquals("34.50", total("PIER CAFE\nBalanced 30.00\nTea 4.50\nTOTAL 34.50"))
    }

    @Test
    fun misreadAmounts() {
        assertEquals("15.00", total("KIOSK\nPens 5.O0\nPaper 1O.00\nLamp 10.00\nTOTAL 15.OO"))
        assertEquals("0.50?", total("KIOSK\nPens 0.50\nTOTAL \$O.50"))
        assertEquals("1234.56?", total("KIOSK\nTOTAL 1.234.56"))
        assertEquals("1234.56?", total("KIOSK\nTOTAL 1,234,56"))
        for (row in listOf("TOTAL 12 50", "TOTAL: $12 50", "Total due $ 12-50", "Total given back S12 50", "SUBTOTAL 12 50")) {
            assertEquals(row, "12.50", readPaper("KIOSK\n$row").total)
        }
        assertEquals("$", readPaper("KIOSK\nTOTAL $12 50").sign)
    }

    @Test
    fun otherNumbersInALabelsRow_becomeNoAmounts() {
        for (row in listOf("TAX ID 12-34", "VISA 1234 56", "CREDIT CARD EXP 12 27", "CHANGE WITHIN 10-14 DAYS", "Pens 12 50", "Call 555 01 88")) {
            assertEquals(row, listOf("5.00"), readPaper("KIOSK\nTOTAL 5.00\n$row").totals.map { it.value })
        }
    }

    @Test
    fun theOtherSalesTaxes_areTaxes() {
        for (tax in listOf("HST", "PST", "QST", "HST 13%")) {
            assertEquals(tax, "11.30", total("PIER CAFE\nSoup 10.00\nSUBTOTAL 10.00\n$tax 1.30\nTOTAL 11.30"))
            assertEquals(tax, "11.30", total("PIER CAFE\nSoup 11.30\nTOTAL 11.30\nVISA 11.30\nTOTAL $tax 1.30"))
        }
        assertEquals("11.30", total("PIER CAFE\nSUBTOTAL 10.00\nHST 1.30\nTOTAL INCL HST 11.30"))
        // A time zone.
        assertEquals("12.00", total("PIER CAFE\nTOTAL\n12.00\nVISA\n12.00\n10/17/26 10:31 PST\n8.00"))
    }

    @Test
    fun dueAmount_isATotal_andTotalEft_isNot() {
        assertEquals("30.00", total("CITY GARAGE\nBrakes 20.00\nOil 10.00\nDUE AMOUNT 30.00"))
        assertEquals("30.00", total("CITY GARAGE\nBrakes 20.00\nOil 10.00\nTOTAL 30.00\nPAST DUE AMOUNT 90.00"))
        assertEquals("30.00", total("CITY GARAGE\nBrakes 20.00\nOil 10.00\nTOTAL 30.00\nTOTAL EFT 40.00"))
    }

    @Test
    fun aBalanceOfZero_givesWayToWhatWasPaid_andIsNeverSure() {
        assertEquals("30.00?", total("CITY GARAGE\nBrakes 30.00\nVISA 30.00\nBALANCE DUE 0.00"))
        assertEquals("30.00", total("CITY GARAGE\nBrakes 30.00\nTOTAL 30.00\nVISA 30.00\nBALANCE DUE 0.00"))
        assertEquals("0.00?", total("CITY GARAGE\nCheck-up 0.00\nTOTAL 0.00"))
    }

    @Test
    fun balanceDue_isWhatIsLeft_belowALargerTotalOrPayment() {
        assertEquals("45.00", total("CITY GARAGE\nBrakes 30.00\nOil 15.00\nTOTAL 45.00\nDEPOSIT 20.00\nBALANCE DUE 25.00"))
        assertEquals("45.00", total("CITY GARAGE\nBrakes 30.00\nOil 15.00\nTOTAL 45.00\nVoucher 20.00\nBal. due: 25.00"))
        assertEquals("90.00?", total("PIER HOTEL\nRoom 1 night\nPAYMENT 90.00\nBALANCE DUE 0.00"))
        // Alone, or with the tip or tax, it is the total.
        assertEquals("45.00", total("CITY GARAGE\nBrakes 30.00\nOil 15.00\nBALANCE DUE 45.00"))
        assertEquals("50.00", total("PIER CAFE\nTOTAL 45.00\nTIP 5.00\nBALANCE DUE 50.00\nVISA 50.00"))
        assertEquals("45.00", total("CITY GARAGE\nBrakes 30.00\nOil 15.00\nBALANCE DUE 45.00\nAMERICAN EXPRESS 45.00"))
    }

    @Test
    fun withNothingLeftToPay_theTotalIsWhatWasPaid_notALargerAmountInATerm() {
        val terms = "A CLEANING FEE OF 250.00 MAY APPLY"
        assertEquals("109.10", total("PIER HOTEL\nStay 100.00\nTAX 9.10\nPAYMENT VISA 109.10\nBalance due 0.00\n$terms"))
        assertEquals("109.10", total("PIER HOTEL\nStay 100.00\nTAX 9.10\nVISA 109.10\nBALANCE 0.00\n$terms"))
        // The column of the payments beside the total says nothing about that.
        assertEquals("109.10", total("PIER HOTEL\nCREDIT 45.00\nTOTAL 109.10 0.00\nBALANCE 109.10"))
    }

    @Test
    fun thePaymentOfAnEarlierBill_doesNotMakeTheNewBalanceWhatIsLeft() {
        assertEquals("42.85?", total("CITY WATER\nPREVIOUS BALANCE 80.00\nPAYMENT RECEIVED -80.00\nNew charges 42.85\nBALANCE DUE 42.85"))
        assertEquals("42.85?", total("CITY WATER\nPREVIOUS BALANCE 80.00\nPAYMENT 80.00\nNew charges 42.85\nBALANCE 42.85"))
    }

    @Test
    fun otherWordsForAPayment() {
        for (payment in listOf("AMERICAN EXPRESS", "DISCOVER", "PAYMENT", "Payments")) {
            assertEquals(payment, "42.85", total("CITY HARDWARE\nPaint 40.00\nBrush 5.00\nCoupon -2.15\nTOTAL 42.85\n$payment 42.85\nPoints 12.00"))
        }
        // These can name the total itself, which is then not confirmed; and a cashier is no cash.
        for (row in listOf("PAYMENT AMOUNT", "TOTAL PAYMENT")) assertEquals(row, "42.85?", total("CITY HARDWARE\nPaint 40.00\nBrush 5.00\n$row 42.85"))
        assertEquals("42.85?", total("CITY HARDWARE\nCASHIER 50.00\nPaint 40.00\nTOTAL 42.85"))
        assertEquals("5.00", total("CITY HARDWARE\nCASHIER 7.15\nPaint 5.00\nTOTAL 5.00\nCHANGE 2.15"))
    }

    @Test
    fun aWeight_andPaymentTerms_areNoTotal() {
        for (row in listOf("TOTAL 7 lb", "Total: 7.5 kg", "TOTAL 12 PCS", "TOTAL 9 oz.", "NET WT 2150 g", "Net weight: 2.15 kg", "NET 30", "Terms: Net 45 days")) {
            assertEquals(row, "42.85?", total("CITY HARDWARE\n$row\nNails 42.85\nPAID 42.85"))
        }
        assertEquals("42.85?", total("CITY HARDWARE\nNails 40.00\nVAT 2.85\nNET 40.00\nTOTAL 42.85\nPAID 42.85"))
        assertEquals("37", total("CITY HARDWARE\nNET 37"))
    }

    @Test
    fun aProvenAmount_comesBeforeATotalWithoutProof_marked() {
        val reading = readPaper("PIER CAFE\nSUBTOTAL 20.00\nTAX 1.60\nTOTAL 71.60\nVISA 21.60")
        assertEquals("21.60", reading.total)
        assertTrue(reading.isTotalUnsure)
        assertEquals(listOf("21.60", "71.60"), reading.totals.map { it.value }.take(2))
        // One proof is not enough.
        assertEquals("71.60?", total("PIER CAFE\nTOTAL 71.60\nVISA 21.60"))
    }

    @Test
    fun aTotalPayment_withChange_isMarked() {
        assertEquals("20.00?", total("KIOSK\nTOTAL PAYMENT 20.00\nCHANGE 4.00\nSigned for 20.00"))
        assertEquals("20.00", total("KIOSK\nTOTAL PAYMENT 20.00\nSigned for 20.00"))
    }

    @Test
    fun rowsReadCorrectly_areNotRepaired() {
        // An amount glued to its label keeps its digits.
        for ((row, amount) in listOf("TOTAL8.50" to "8.50", "TOTAL1.00" to "1.00", "TOTAL0.50" to "0.50", "AMOUNT1.00" to "1.00", "T0TAL8.50" to "8.50")) {
            assertEquals(row, amount, readPaper("KIOSK\n$row").total)
        }
        assertEquals("8.50", total("KIOSK\nTOTAL 8.50\nCASH 10.00\nCHANGE1.50"))
        // Two numbers with a space or another mark between them are not one.
        assertEquals("150.00", readPaper("KIOSK\n1. 150.00\n2. 20.00").total)
        assertEquals("123.45", readPaper("KIOSK\nOct 17, 123.45").total)
        assertEquals("123.45", readPaper("KIOSK\n17,123.45 123.45\nTOTAL 123.45").total)
        // Without a currency sign, only a total's or tax's number is an amount.
        for (row in listOf("VISA 12-27", "CARD 12 34", "DEBIT CARD 12 34", "DUE 10-17", "CASH 12 34", "Visa S 1234 50", "SKU 123.456.78")) {
            assertEquals(row, null, total("KIOSK\nPens\n$row"))
        }
        assertEquals("3.25", total("KIOSK\nPens 3.25\nTOTAL 3.25\nAMOUNT DUE 10-17"))
        assertEquals("12.50?", total("KIOSK\nVISA \$12 50"))
    }

    @Test
    fun anotherDueAmount_isNoTotal() {
        for (row in listOf("OVERDUE AMOUNT", "PAST-DUE AMOUNT", "PASTDUE AMOUNT", "NEXT DUE AMOUNT", "MINIMUM DUE AMOUNT")) {
            assertEquals(row, "30.00", total("CITY GARAGE\nBrakes 20.00\nOil 10.00\nTOTAL 30.00\n$row 90.00"))
        }
    }

    @Test
    fun theLastBill_andItsPayment_areNoPaymentOfThisOne() {
        assertEquals("45.00", total("CITY WATER\nLAST PAYMENT RECEIVED 80.00\nCURRENT CHARGES 45.00\nBALANCE DUE 45.00"))
        for (bill in listOf("LAST BILL", "PRIOR BILL", "LAST BILL AMOUNT", "Last statement")) {
            assertEquals(bill, "45.00?", total("CITY WATER\n$bill 80.00\nPAYMENT 80.00\nBALANCE DUE 45.00"))
        }
    }

    @Test
    fun anItemNamedLikeAPayment_doesNotMakeTheBalanceWhatIsLeft() {
        assertEquals("4.00", total("PIER GIFTS\nGreeting card 6.00\nCoupon -2.00\nBALANCE DUE 4.00\nVISA 4.00"))
        assertEquals("4.00", total("PIER GIFTS\nGreeting card\n6.00\nCoupon\n-2.00\nBALANCE DUE\n4.00\nVISA\n4.00"))
        assertEquals("5.00?", total("PIER GIFTS\nDiscover Magazine 6.00\nPens 2.00\nBALANCE DUE 5.00"))
        // Another payment, a tip or a fee is none.
        for (row in listOf("CHECK 20.00", "TIP 5.00", "Fee 3.00")) {
            assertEquals(row, "90.00?", total("CITY GARAGE\nBrakes 90.00\nVISA 60.00\n$row\nBALANCE DUE 10.00"))
        }
        // What follows a payment is the change, points or the payment once more.
        assertEquals("30.00?", total("CITY GARAGE\nBrakes 30.00\nVISA 30.00\nApproved 30.00\nPoints 3.00\nBALANCE DUE 10.00"))
    }

    @Test
    fun aSpaceForThePoint_behindDue_isPutRight() {
        for (row in listOf("TOTAL DUE 12 50", "AMOUNT DUE 12 50", "BALANCE DUE 12 50", "Total due: 12 50")) {
            assertEquals(row, "12.50?", total("KIOSK\nPens 8.00\n$row"))
        }
        // With a dash it can be a date.
        assertTrue(readPaper("KIOSK\nPens 8.00\nAMOUNT DUE 12-27").totals.none { it.value == "12.27" })
    }

    @Test
    fun eft_isAPayment() {
        assertEquals("30.00?", total("CITY GARAGE\nBrakes 30.00\nTOTAL EFT 30.00\nBALANCE DUE 0.00"))
        assertEquals("30.00", total("CITY GARAGE\nBrakes 20.00\nOil 10.00\nEFTPOS 30.00\nBALANCE DUE 0.00"))
        assertEquals("30.00", total("CITY GARAGE\nTOTAL 30.00\nEFT 30.00\nBALANCE DUE 0.00"))
    }

    @Test
    fun aRowThatRepeatsTheFirstBalance_isItsPayment() {
        assertEquals("23.45", total("PIER CAFE\nBALANCE 23.45\nDISCOVER 23.45\nBALANCE 156.20"))
        assertEquals("23.45", total("PIER CAFE\nBALANCE\n23.45\nDISCOVER\n23.45\nBALANCE\n156.20"))
    }

    @Test
    fun aTotalPaidInParts_orWithATip_staysBeforeAProvenPart() {
        assertEquals("40.00?", total("PIER CAFE\nTOTAL 40.00\nVISA 20.00\nCASH 50.00\nCHANGE 30.00"))
        assertEquals("40.00?", total("PIER CAFE\nTOTAL 40.00\nVISA 25.00\nMASTERCARD 20.00\nCHANGE 5.00"))
        assertEquals("26.60?", total("PIER CAFE\nSUBTOTAL 20.00\nTAX 1.60\nVISA 21.60\nTIP\nTOTAL 26.60"))
    }

    @Test
    fun aTotalIncludingTwoTaxes_isTheTotal() {
        for (row in listOf("TOTAL INCL GST/HST", "TOTAL INCL. GST & PST", "TOTAL INCLUDING GST AND PST", "TOTAL INCL HST")) {
            assertEquals(row, "11.30", readPaper("PIER CAFE\nSoup 10.00\nCake 14.00\n$row 11.30").total)
        }
    }

    @Test
    fun aTotalWhoseNumberWasPutRight_isMarked_unlessThePaperConfirmsIt() {
        for (row in listOf("TOTAL 3 12", "TOTAL 3.1O", "TOTAI 3 12", "TOTAL\n3.1O")) {
            assertEquals(row, true, readPaper("KIOSK\n$row").isTotalUnsure)
        }
        // A label that was put right does not change the number.
        for (row in listOf("TOTAI 3.12", "TOTAI\n3.12")) assertEquals(row, "3.12", total("KIOSK\n$row"))
        // Being printed on another row as well does not confirm it.
        assertEquals("12.50?", total("KIOSK\nPens 12.50\nTOTAL 12 50"))
        // The items' sum, subtotal plus tax, cash minus change, and a payment read as it is do; one that was put right does not.
        assertEquals("12.50", total("KIOSK\nPens 4.50\nPaper 8.00\nTOTAL 12 50"))
        assertEquals("12.50", total("KIOSK\nSUBTOTAL 11.50\nTAX 1.00\nTOTAL 12 50"))
        assertEquals("12.50", total("KIOSK\nTOTAL 12 50\nCASH 20.00\nCHANGE 7.50"))
        assertEquals("12.50", total("KIOSK\nTOTAL 12 50\nVISA 12.50"))
        assertEquals("12.50?", total("KIOSK\nTOTAL 12 50\nVISA \$12 50"))
        // Another row names the same total and was read as it is; a repair elsewhere on the paper does not matter.
        assertEquals("12.50", total("KIOSK\nTOTAL 12 50\nAMOUNT DUE 12.50"))
        assertEquals("12.50", total("KIOSK\nSUBT0TAL 11.50\nTOTAL 12.50\nVISA 12.50"))
    }

    @Test
    fun aLostPoint_isPutRight_whenTheAmountThenFitsTheOthers() {
        val items = "KIOSK\nLamp 12.50\nMug 9.00"
        for (row in listOf("TOTAL 2150", "TOTAL: $2150", "Balance Due 2150", "TAX 1.20 BAL 2150", "TOTAL 2150 T")) {
            assertEquals(row, "21.50?", total("$items\nPens 3.00\n$row"))
        }
        // Confirmed.
        assertEquals("21.50", total("$items\nTOTAL 2150"))
        assertEquals("22.80", total("KIOSK\nSUBTOTAL 21.50\nTAX 1.30\nTOTAL 2280"))
        assertEquals("21.50", total("$items\nPens 3.00\nTOTAL 2150\nVISA 21.50"))
        // Of another size, no other amount, a number of something else, or a total that was read.
        assertEquals("215?", total("KIOSK\nLamp 88.00\nMug 45.00\nTOTAL 215"))
        assertEquals("215000?", total("$items\nTOTAL 215000"))
        assertEquals("2150?", total("KIOSK\nLamp 12.50\nTOTAL 2150"))
        assertEquals("12.50?", total("$items\nTOTAL #2150"))
        assertEquals("24.50?", total("$items\nTOTAL 24.50\nGRAND TOTAL ITEMS 2150"))
        // The year of a date, and currencies without decimals.
        for (row in listOf("AMOUNT DUE BY 15 OCT 2026", "AMOUNT DUE 10 15 2026")) assertEquals(row, "21.50?", total("$items\n21.50\n$row"))
        for (row in listOf("TOTAL JPY 2150", "TOTAL ¥2150", "TOTAL ₩2150", "TOTAL Rp2150")) assertEquals(row, "2150?", total("$items\n$row"))
        // The printed currency stays.
        assertEquals("EUR", readPaper("$items\nTOTAL EUR 2150").sign)
        assertEquals("$", readPaper("$items\nTOTAL $2150").sign)
    }

    @Test
    fun aSpaceInTheThousands_isPutRight_besideATotalWord() {
        for (row in listOf("TOTAL 1, 234.56", "TOTAL: \$1, 234.56", "Total due 1, 234.56", "BALANCE 1, 234.56", "AMOUNT DUE $ 1, 234.56", "TOTAL 1. 234,56")) {
            assertEquals(row, "1234.56?", total("KIOSK\n$row"))
        }
        assertEquals("1234.56", total("KIOSK\nTOTAL 1, 234.56\nVISA 1,234.56"))
        assertEquals("1234.56", total("KIOSK\nSUBTOTAL 1, 134.56\nTAX 100.00\nTOTAL 1, 234.56"))
        // Not where the first number can be one of its own.
        for (row in listOf("Lamp 1, 234.56", "Oct 17, 234.56", "TOTAL ITEMS 2, 234.56", "TOTAL 1. 234.56", "TOTAL 0.10, 234.56")) {
            assertEquals(row, "234.56", readPaper("KIOSK\n$row").totals.first().value)
        }
    }

    @Test
    fun aTotalBelowTheSubtotal_becomesTheSubtotalPlusTheExtras_marked() {
        assertEquals("19.44?", total("KIOSK\nSUBTOTAL 18.00\nTAX 1.44\nTOTAL 9.44"))
        assertEquals("24.24?", total("PIER CAFE\nSUBTOTAL 18.00\nSERVICE CHARGE 1.80\nTAX 1.44\nTIP 3.00\nTOTAL 2.24"))
        // The last subtotal with an amount counts, and only what stands below it.
        assertEquals("19.44?", total("KIOSK\nSUBTOTAL 20.00\nTAX 5.00\nSUBTOTAL 18.00\nTAX 1.44\nSUBTOTAL 0.00\nTOTAL 9.44"))
        assertEquals("-19.44?", total("KIOSK\nSUBTOTAL -18.00\nTAX -1.44\nTOTAL -9.44"))
    }

    @Test
    fun withoutAReadableTotal_theSubtotalPlusTheExtras_isTaken_marked() {
        assertEquals("19.44?", total("KIOSK\nMug 18.00\nSUBTOTAL 18.00\nTAX 1.44\nTOTAL"))
        assertEquals("19.44?", total("KIOSK\nMug 12.00\nTea 6.00\nSUBTOTAL 18.00\nTAX 1.44"))
        assertEquals("21.24?", total("PIER CAFE\nSoup 12.00\nTea 6.00\nSUBTOTAL 18.00\n10% SERVICE 1.80\nTAX 1.44"))
        // Printed again below, also on a tax row: that can be what was paid.
        for (tax in listOf("TAX 8% ON 18.00 1.44", "TAX 1.44 ON 18.00")) assertEquals(tax, "18.00?", total("KIOSK\nSUBTOTAL 18.00\n$tax"))
        // Paid as it is, taken off, or a larger amount that can be the total.
        for (paid in listOf("VISA 18.00", "Apple Pay 18.00")) assertEquals(paid, "18.00?", total("KIOSK\nSUBTOTAL 18.00\nTAX 1.44\n$paid"))
        assertEquals("18.00?", total("KIOSK\nMug 18.00\nSUBTOTAL 18.00\nTAX 1.44\nCOUPON 2.00"))
        assertEquals("20.00?", total("KIOSK\nMug 18.00\nSUBTOTAL 18.00\nTAX 1.44\n20.00"))
    }

    @Test
    fun suggestedTips_taxableSales_andTheSumOfTheTaxes_areNotAdded() {
        assertEquals("19.44?", total("PIER CAFE\nSUBTOTAL 18.00\nTAX 1.44\nTOTAL 9.44\nTip 18% 3.24\nTip 20% 3.60"))
        assertEquals("19.44?", total("KIOSK\nSUBTOTAL 18.00\nTAXABLE SALES 18.00\nTAX 1.44\nTOTAL 9.44"))
        assertEquals("19.44?", total("KIOSK\nSUBTOTAL 18.00\nGST 0.90\nPST 0.54\nTAXES 1.44\nTOTAL 9.44"))
        assertEquals("19.44?", total("KIOSK\nSUBTOTAL 18.00\nSERVICE TAX 1.44\nTOTAL 9.44"))
        assertEquals("19.44?", total("KIOSK\nSUBTOTAL 18.00\nCGST 0.72\nSGST 0.72\nTOTAL 9.44"))
    }

    @Test
    fun theComputedTotal_standsOnTheSubtotalsRow_beforeTheReadOne() {
        val computed = readPaper("KIOSK\nSUBTOTAL €18.00\nTAX €1.44\nTOTAL €9.44")
        assertEquals(Candidate("19.44", 1), computed.totals[0])
        assertEquals(Candidate("9.44", 3), computed.totals[1])
        assertEquals("€", computed.sign)
        // Printed on the paper as well, it stands there, once.
        val printed = readPaper("KIOSK\nSUBTOTAL 18.00\nTAX 1.44\nTOTAL 9.44\nPoints 19.44")
        assertEquals(1, printed.totals.count { it.value == "19.44" })
        assertEquals("19.44", printed.totals[0].value)
    }

    @Test
    fun aTotalBelowTheSubtotal_stays_whenThePaperExplainsIt() {
        // Nothing to add, a payment that confirms it, a discount and a deposit.
        assertEquals("9.44?", total("KIOSK\nSUBTOTAL 18.00\nTOTAL 9.44"))
        assertEquals("9.44", total("KIOSK\nSUBTOTAL 18.00\nTAX 1.44\nTOTAL 9.44\nVISA 9.44"))
        assertEquals("14.44?", total("KIOSK\nSUBTOTAL 18.00\nDISCOUNT -5.00\nTAX 1.44\nTOTAL 14.44"))
        assertEquals("9.44?", total("KIOSK\nSUBTOTAL 18.00\nTAX 1.44\nDEPOSIT 10.00\nAMOUNT DUE 9.44"))
        assertEquals("14.06?", total("KIOSK\nSUBTOTAL 18.00\nCOUPON -3.00\nLOYALTY -2.00\nTAX 1.06\nTOTAL 14.06"))
        assertEquals("16.04?", total("KIOSK\nSUBTOTAL 18.00\nLOYALTY -2.00\nCLUB -1.00\nTAX 1.04\nTOTAL 16.04"))
        assertEquals("17.28?", total("KIOSK\nSUBTOTAL 20.00\n20% OFF\nTAX 1.28\nTOTAL 17.28"))
        // Under any name, and two of them under a known one; the total is what is left.
        for (name in listOf("SAVINGS", "REWARDS", "PROMO", "LESS", "VOUCHER", "LOYALTY", "STORE CREDIT", "MEMBER")) {
            assertEquals(name, "14.26?", total("KIOSK\nSUBTOTAL 18.00\n$name 5.00\nTAX 1.26\nTOTAL 14.26"))
        }
        for (name in listOf("SAVINGS", "REWARD", "PROMOTION", "VOUCHER", "LOYALTY", "STORE CREDIT")) {
            assertEquals(name, "14.26?", total("KIOSK\nSUBTOTAL 18.00\n$name 3.00\n$name 2.00\nTAX 1.26\nTOTAL 14.26"))
        }
        // A card's row takes nothing off.
        assertEquals("19.26?", total("KIOSK\nSUBTOTAL 18.00\nTAX 1.26\nTOTAL 9.26\nCREDIT CARD\nCREDIT 1234"))
        // The subtotal is the misread one.
        assertEquals("19.46", total("KIOSK\nSUBTOTAL 78.00\nTAX 1.46\nTOTAL 19.46\nAMOUNT DUE 19.46"))
    }

    @Test
    fun aRowThatIsTotalAndPayment_doesNotConfirmItself() {
        assertEquals("23.80?", total("KIOSK\nLamp 21.00\nTOTAL: 23.80 CARD TYPE: VISA"))
        assertEquals("23.80?", total("KIOSK\nRent 21.00\nPAYMENTS PAYABLE TO KIOSK 23.80"))
        assertEquals("80.00?", total("CITY WATER\nUsage 45.00\nAUTO PAYMENT 80.00"))
        assertEquals("80.00?", total("CITY WATER\nUsage 45.00\nAUTOPAYMENT 80.00"))
        assertEquals("23.80", total("KIOSK\nLamp 21.00\nTOTAL: 23.80 CARD TYPE: VISA\nMASTERCARD 23.80"))
        assertEquals("23.80", total("KIOSK\nLamp 21.00\nTO PAY 23.80\nVISA 23.80"))
    }

    @Test
    fun anAmountPrintedTwice_isMarkedBesideALargerTotalOrSubtotal() {
        assertEquals("12.00?", total("KIOSK\nTea 12.00\nSUBTOTAL 45.00\nTOTAL 12.00"))
        assertEquals("12.00", total("KIOSK\nTea 12.00\nMug 30.00\nTOTAL 12.00"))
        assertEquals("12.00", total("KIOSK\nTea 12.00\nMug 30.00\nTOTAL 12.00\nTOTAL SAVINGS 45.00"))
        assertEquals("12.00", total("KIOSK\nTea 3.00\nSUBTOTAL 45.00\nTOTAL 12.00\nAMOUNT DUE 12.00"))
    }

    @Test
    fun aTipBelowThePayment_belongsToTheTotal_whenTheirSumIsPrinted() {
        assertEquals("20.90?", total("CAFE\nTOTAL 19.00\nVISA 19.00\nTIP AMOUNT 1.90\nAUTHORIZED AMOUNT 20.90"))
        // An item can cost as much as the sum.
        assertEquals("18.00", total("CAFE\nSoup 21.00\nTOTAL 18.00\nVISA 18.00\nTIP 3.00"))
    }

    @Test
    fun aSubtotalWithAnEightForItsB_isNoTotal() {
        assertEquals("19.44", total("KIOSK\nSU8TOTAL 18.00\nTAX 1.44\nBALANCE 19.44"))
        assertEquals("18.00", total("KIOSK\nTea 6.00\nTOTAL18.00\nVISA 18.00"))
        assertEquals("19.44", total("KIOSK\nTea 18.00\nTAX 1.44\nS.8TOTAL 18.00\nBALANCE 19.44\nVISA 19.44"))
        assertEquals("18.00", total("PIER CAFE\nSoup 12.00\nTea 6.00\nGUESTS 8 TOTAL 18.00"))
    }

    @Test
    fun theBillsTotalPlusTheTip_provesTheCardSlipsTotal() {
        val bill = "CAFE\nAmount: 60.00\nTAX: 4.80\nTOTAL : 64.80"
        val slip = "CAFE\nAMOUNT $64.80\nTIP $11.00\nTOTAL $75.80"
        assertEquals("75.80", total(bill, slip))
        assertEquals("75.80", total(slip, bill))
        assertEquals("75.80", total("$bill\nSUGGESTED TIP\n18% 11.66\n20% 12.96", slip))
        // No such sum.
        assertEquals("73.80?", total(bill, "CAFE\nAMOUNT $64.80\nTIP $11.00\nTOTAL $73.80"))
    }

    @Test
    fun suggestedTips_proveNoTotal() {
        val bill = "CAFE\nTOTAL 64.80"
        for (tips in listOf(
            "Tip 18% 11.66\nTotal 76.46\nTip 20% 12.96\nTotal 77.76",
            "18%\nTip 11.66\nTotal 76.46\n20%\nTip 12.96\nTotal 77.76",
            "Tip 11.66 12.96\nTotal 76.46 77.76",
            "SUGGESTED TIP\n18% 11.66\nTotal 76.46",
            "TIP\n18% 11.66\nTotal 76.46",
            "Suggested tip 11.66\nTotal 76.46",
        )) {
            assertEquals(tips, "?", total("$bill\n$tips")?.takeLast(1))
        }
        assertEquals("64.80", total("CAFE\nAmount: 60.00\nTAX: 4.80\nTOTAL : 64.80\nSUGGESTED TIP\n18% 11.66\n20% 12.96"))
    }
}
