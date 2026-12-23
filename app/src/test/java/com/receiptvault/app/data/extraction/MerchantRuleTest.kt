package com.receiptvault.app.data.extraction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** [MerchantRule] on invented receipts. */
class MerchantRuleTest {

    private fun name(paper: String) = readPaper(paper).merchant

    @Test
    fun theFirstLineThatCanBeAName_isTaken_asPrinted() {
        assertEquals("City Hardware", name("City Hardware\nTools, paint, garden\nTOTAL 5.00"))
        assertEquals("Harbour Bakery", name("Welcome to Harbour Bakery\nRolls 5.00"))
        assertEquals("The Mill Garage", name("The Mill Garage #1234\nService 5.00"))
        assertEquals("Pier Cafe", name("Pier Cafe Tel 555 0188\nTea 5.00"))
        // A name may start with a number.
        assertEquals("99 Lanterns", name("99 Lanterns\nTea 5.00"))
        // The name stands above the amounts, or on the first three rows.
        assertEquals("Late Shop", name("5.00\n6.00\nLate Shop\nTea 5.00"))
        assertNull(name("5.00\n6.00\n7.00\nLate Shop"))
        assertNull(name(""))
    }

    @Test
    fun rowsThatAreNoName_areSkipped() {
        val rows = listOf(
            "Tax invoice", "INVOICE", "Duplicate", "Sales receipt", "Customer copy", "Order 12", "Table 4", "Thank you", "Date 11/28/2026",
            "120 Station Road", "12 Harbour Street", "Springfield, XY 12345", "Unit 5 Mill Ave", "(555) 555-0188", "555-555-0188",
            "www.example.com", "example.com", "Tell us how we did", "Take our survey", "Buy one get one", "Coupon inside",
            "Items sold 4", "PURCHASE", "14:26", "***", "12", "Station Road", "Mill Ave 5", "Total due", "Guest check", "Guests: 2",
            "Customer: 42", "Customer service", "Member 1234", "Terminal 12", "Tel. 555", "Time: 14:26", "Ticket no 5", "Take out",
            "Welcome", "Pick up order", "Delivery time 18", "Save 5 today", "Server Anna", "Host: Ben", "Covers 2", "Enjoy your meal",
        )
        for (row in rows) assertEquals(row, "City Hardware", name("$row\nCity Hardware\nPaint 5.00"))
    }

    @Test
    fun ordinaryNames_withWordsOfAReceipt_areTaken() {
        val names = listOf(
            // "Tel", "Ph" and "Phone" inside or among other words.
            "Harbour Hotel", "St Joseph Pharmacy", "Hotel Bristol", "Motel 6", "Intel Store", "The Phone House", "Telford Tools",
            // Words that also stand on receipts.
            "TOTAL WINE & MORE", "Total Tools", "Times Square Deli", "Time Out Market", "Harbour Guesthouse", "Terminal 5 Cafe",
            "Customer Care Shop", "The Copy Shop", "Chef's Table", "Table Talk", "Welcome Inn", "Save Mart", "Get Fresh Deli",
            "Remember Me Flowers", "Delivery Kitchen", "Takeshi Ramen", "Visage Salon", "Date Palm Grocery",
            "Coverstone Books", "Hostel Central", "Orderly Kitchen", "Celebrate Party Store", "Enjoy Coffee", "Ticket Hut", "Thankful Bakery",
            // Words that also stand in addresses.
            "High Street Bakery", "Main Street Cafe", "5th Avenue Deli", "Harbour Road Garage", "Mount St Clare Books",
        )
        for (name in names) assertEquals(name, name, name("$name\nTools, paint\nTea 5.00"))
        // A phone number is still dropped after a name.
        assertEquals("Harbour Hotel", name("Harbour Hotel Tel: 555 0188\nTea 5.00"))
        assertEquals("Harbour Hotel", name("Harbour Hotel Telephone\nTea 5.00"))
    }

    @Test
    fun otherLines_areOfferedAfterTheName() = assertEquals(
        listOf("City Hardware", "Tools, paint, garden", "Unit 7, Station Yard"),
        readPaper("City Hardware\nTools, paint, garden\nUnit 7, Station Yard\nTel 555 0188\nPaint 5.00").merchants.map { it.value },
    )

    // --- The list of chains ---

    @Test
    fun everyChain_byItsNameAlone_belowOtherLines() {
        val names = listOf(
            "7-Eleven", "Buca di Beppo", "Chipotle Mexican Grill", "Costco", "Five Guys", "Home Depot", "IHOP", "Jack in the Box",
            "McDonald's", "Rite Aid", "Taco Bell", "Walmart", "Whole Foods Market",
        )
        val alsoPrinted = mapOf(
            "Costco Wholesale" to "Costco", "OSTCO" to "Costco", "Walmart Supercenter" to "Walmart", "WM SUPERCENTER" to "Walmart",
            "McDonald's Restaurant" to "McDonald's", "RITE AID PHARMACY" to "Rite Aid", "CHIPOTLE" to "Chipotle Mexican Grill",
        )
        for ((printed, chain) in names.associateWith { it } + alsoPrinted) {
            assertEquals(printed, chain, name("Win a trip today\n$printed\nTea 5.00"))
            // Case, spaces, punctuation, "Welcome to", "The" and a branch number do not count.
            assertEquals(printed, chain, name("Win a trip today\nWelcome to the ${printed.uppercase()} #1234\nTea 5.00"))
            // Over two rows.
            if (' ' in printed) assertEquals(printed, chain, name("Win a trip today\n${printed.replaceFirst(' ', '\n')}\nTea 5.00"))
        }
        assertEquals("Buca di Beppo", name("Win a trip today\nBUCA\nDI\nBEPPO\nTea 5.00"))
        // The digit belongs to the name.
        assertEquals("7-Eleven", name("7 ELEVEN\nTea 5.00"))
    }

    @Test
    fun aChainsName_amongOtherWords_orBelowTheAmounts_isNotTheShop() {
        for (row in listOf("Costco Street Bakery", "Near Home Depot", "Walmart gift basket", "Five Guys Named Moe", "Ihopper")) {
            assertEquals(row, "Corner Shop", name("Corner Shop\n$row\nTea 5.00"))
        }
        assertEquals("Corner Shop", name("Corner Shop\nTea 5.00\nCOSTCO\nCard 5.00"))
        assertEquals("Corner Shop", name("Corner Shop\nTARGET\nTea 5.00"))
    }

    @Test
    fun slogansAndAddresses_nameTheChain_anywhereOnThePaper() {
        val proofs = mapOf(
            "How doers get more done." to "Home Depot",
            "HOW DOERS\nGET MORE DONE" to "Home Depot",
            "More saving. More doing.™" to "Home Depot",
            "Expect more. Pay less." to "Target",
            "Save money. Live better." to "Walmart",
            "Walmart Save money. Live better." to "Walmart",
            "www.homedepot.com/survey" to "Home Depot",
            "Visit survey.walmart.com" to "Walmart",
            "Go to www.mcdvoice.com within 7 days" to "McDonald's",
            "chipotle.com" to "Chipotle Mexican Grill",
            "WWW.WINCOFOODS.COM" to "WinCo Foods",
            "yoshinoyaamerica.com" to "Yoshinoya",
        )
        for ((proof, chain) in proofs) assertEquals(proof, chain, name("Win a trip today\nTea 5.00\nTOTAL 5.00\n$proof"))
    }

    @Test
    fun aLongerDomain_aPartOfASlogan_orASoldGiftCard_namesNoChain() {
        for (row in listOf(
            "www.myhomedepot.com", "homedepot.com.example.org", "me@homedepot.com", "walmart.com", "Doers get more done",
            "We expect more and pay less", "Save money", "More saving",
        )) {
            assertEquals(row, "Corner Shop", name("Corner Shop\nTea 5.00\n$row"))
        }
        assertEquals("Corner Shop", name("Corner Shop\nHome gift card 25.00\nTOTAL 25.00\nTerms at homedepot.com"))
        // A listed name at the top comes before what stands below.
        assertEquals("Costco", name("OSTCO\nTea 5.00\nhomedepot.com"))
    }
}
