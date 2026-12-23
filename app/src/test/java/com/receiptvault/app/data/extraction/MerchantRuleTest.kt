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
            "7-Eleven", "Albertsons", "Buca di Beppo", "Chipotle Mexican Grill", "Costco", "Five Guys", "Home Depot", "IHOP", "Jack in the Box",
            "McDonald's", "Rite Aid", "Taco Bell", "Walmart", "Whole Foods Market",
        )
        val alsoPrinted = mapOf(
            "Costco Wholesale" to "Costco", "OSTCO" to "Costco", "Walmart Supercenter" to "Walmart", "WM SUPERCENTER" to "Walmart",
            "McDonald's Restaurant" to "McDonald's", "RITE AID PHARMACY" to "Rite Aid", "CHIPOTLE" to "Chipotle Mexican Grill",
            "AAlbertsons" to "Albertsons", "A Albertsons" to "Albertsons", "0Albertsons" to "Albertsons", "O Albertsons" to "Albertsons",
            "DAlbertsons" to "Albertsons",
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
        for (row in listOf("Costco Street Bakery", "Near Home Depot", "Walmart gift basket", "Five Guys Named Moe", "Ihopper", "B Albertsons", "Albertsons Way")) {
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
            "Download the Yoshinoya App" to "Yoshinoya",
            "Call 555-555-0188 or Albertsons.com/offers" to "Albertsons",
        )
        for ((proof, chain) in proofs) assertEquals(proof, chain, name("Win a trip today\nTea 5.00\nTOTAL 5.00\n$proof"))
    }

    private val addresses = mapOf(
        "homedepot.com" to "Home Depot", "survey.walmart.com" to "Walmart", "mcdvoice.com" to "McDonald's",
        "chipotle.com" to "Chipotle Mexican Grill", "wincofoods.com" to "WinCo Foods", "yoshinoyaamerica.com" to "Yoshinoya",
        "albertsons.com" to "Albertsons",
    )

    @Test
    fun aMisreadAddress_namesTheChain() {
        for ((address, chain) in addresses) {
            val name = address.removeSuffix(".com")
            val gap = "${name.take(4)} ${name.drop(4)}"
            for (read in listOf(
                "$gap.com/jobs", "$name com", "${name}com", "$name .com", "$gap com", "${name.take(3)}#${name.drop(4)}.com",
                "${name.take(3)}${name.drop(4)}.com", "${name.take(3)}x${name.drop(3)}.com", "www.$gap.com", "Visit $gap.com today",
            )) {
                assertEquals(read, chain, name("Corner Shop\nTea 5.00\n$read"))
            }
        }
        // Two wrong letters only in the longer ones.
        assertEquals("Yoshinoya", name("Corner Shop\nTea 5.00\nYoshin0ya Amerlca.com/jobs"))
        assertEquals("Walmart", name("Corner Shop\nTea 5.00\nsurvay.walmert.com"))
    }

    @Test
    fun anotherAddress_namesNoChain() {
        for (address in addresses.keys) {
            val name = address.removeSuffix(".com")
            for (other in listOf(
                "my$address", "e$address", "my-$address", "$address.example.org", "$address.mx", "me@$address", "a@$address", "$name.example",
                "x$name.net", "${name.take(2)}xyz${name.drop(5)}.com", name,
            )) {
                assertEquals(other, "Corner Shop", name("Corner Shop\nTea 5.00\n$other"))
            }
            assertEquals(address, "Corner Shop", name("Corner Shop\nHome gift card 25.00\nTOTAL 25.00\nTerms at ${name.take(4)} ${name.drop(4)}.com"))
        }
        for (other in listOf("hamedapot.com", "nicevoice.com", "chapelle.com", "wingfoods.com", "robertson.com", "yoshidaamerica.com", "survey.martco.com")) {
            assertEquals(other, "Corner Shop", name("Corner Shop\nTea 5.00\n$other"))
        }
    }

    @Test
    fun aMisreadSlogan_namesTheChain_anotherSloganDoesNot() {
        val slogans = mapOf(
            listOf("H0w doers get more done.", "How d0ers get more dohe", "HOWDOERS GETM0RE DONE", "How doers get\nmore dome") to "Home Depot",
            listOf("More sav1ng. More doing.", "More savings. More do1ng.") to "Home Depot",
            listOf("Expect m0re. Pay less.", "Expect mor. Pay 1ess.", "Expect more.\nPay Iess.") to "Target",
            listOf("Save m0ney. Live better.", "Save money. Live bettor.", "Walmart Save mcney. Live better.") to "Walmart",
            listOf("Download the Yosh1noya App", "Downl0ad the Yoshinoya App", "Download the\nYoshin0ya App") to "Yoshinoya",
        )
        for ((read, chain) in slogans) for (row in read) assertEquals(row, chain, name("Corner Shop\nTea 5.00\n$row"))
        for (other in listOf(
            "How makers get more done", "How doers do more", "Get more done", "More saving. More living.", "More giving. More doing.", "More doing. More saving.",
            "Expect less. Pay less.", "Pay less. Smile more.", "Expect more. Get more.", "Expect more. Pay later.", "Pay less",
            "Save more. Live better.", "Save money. Live well.", "Save energy. Live better.", "Live better", "Download the Yoshida App",
            "Download the App", "Download the Shinoya App",
        )) {
            assertEquals(other, "Corner Shop", name("Corner Shop\nTea 5.00\n$other"))
        }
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
