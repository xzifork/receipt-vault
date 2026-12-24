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
            "www.example.org", "Visit example.com", "example.com/survey", "me@example.com", "Tell us how we did", "Take our survey", "Buy one get one", "Coupon inside",
            "Items sold 4", "PURCHASE", "14:26", "***", "12", "Station Road", "Mill Ave 5", "Total due", "Guest check", "Guests: 2",
            "Customer: 42", "Customer service", "Member 1234", "Terminal 12", "Tel. 555", "Time: 14:26", "Ticket no 5", "Take out",
            "Welcome", "Pick up order", "Delivery time 18", "Save 5 today", "Server Anna", "Host: Ben", "Covers 2", "Enjoy your meal",
            "2 Pieces", "3 items", "Guest Folio", "Folio 68", "GUEST ACCOUNT", "Account", "GST# 12345", "GST No: 12-34", "ABN no 12 345", "VAT number",
            "Our store", "Pay by mail", "Eat in. Pay by: cash", "Fare breakdown", "Your tax breakdown", "Account summary", "Bill date", "Quick bill summary May",
            "Item Qty Price", "QTY", "Delivered", "Delivered to", "Delivered by Ben", "Date issued", "Date description charges", "Statement",
            "Store: Pier 4", "Store: AB Till: 4", "NO: F", "No.: AB", "Address:", "Service address: Unit 5",
            "Electronic statement", "Points", "Points 40", "Eat in", "Eat in order", "Eat in T24", "Room", "Room 244", "Room: 16 A", "Room no", "Room rate",
            // One letter off, also with accents or a space read into them.
            "RECEPT", "Rece ipt", "INV0ICE", "INVOLCE", "VELCOME", "RÉÇEIPT", "REÇElPT",
            "TRANSACTION RECORD", "-TRANSACTICN REcoRD", "Sales draft", "SALES ORDER", "PRINT BILL", "Table account", "Settlement report", "PASSENGER",
            "Received", "Monthly", "MONTHIY", "Hotel address", "Credit card voucher", "***DUPL ICATE ***",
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
            "Room & Board", "Room Service Cafe", "Date Night Cafe", "Eat Inn", "Eat in Style", "Points of Light Books", "Breakdown Cafe", "The Breakdown",
            "Fashion Statement", "Statement Shoes", "Delivered Fresh Foods", "Our Store Cafe", "Bill's Dates", "Guest House Folio", "Accountant Books",
            "Pieces of Harbour", "99 Pieces Puzzles", "Client Tax Service", "Reception Bar", "Recipe House", "Novatel",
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

    @Test
    fun rowsTheRecognizerIsNotSureOf_areNoName_butCanBeAChain() {
        assertEquals("City Hardware", readRows("Cltv Haroware" to 44, "City Hardware" to 45, "Paint 5.00" to 90).merchant)
        assertEquals(emptyList<Candidate>(), readRows("City Hardware" to 20, "Tools, paint" to 0, "Paint 5.00" to 90).merchants)
        assertEquals("Home Depot", readRows("City Hardware" to 90, "THE HOME DEPOT" to 20, "Paint 5.00" to 90).merchant)
        assertEquals("Home Depot", readRows("City Hardware" to 90, "How doers get more done" to 20, "Paint 5.00" to 90).merchant)
        // The total and the date do not need it.
        val unsure = readRows("City Hardware" to 20, "11/28/2026" to 20, "TOTAL 5.00" to 20)
        assertEquals(listOf(null, "2026-11-28", "5.00"), listOf(unsure.merchant, unsure.date, unsure.total))
    }

    @Test
    fun confidences_countOnly_whenThereIsOneForEveryRow() {
        fun name(confidences: String?) = ReceiptRules.read(ReceiptRules.rows("City Hardware\nPaint 5.00", confidences), true, SCANNED, US).merchant
        assertNull(name("20 90"))
        for (unknown in listOf(null, "", "20", "20 90 90", "x 90")) assertEquals(unknown, "City Hardware", name(unknown))
    }

    @Test
    fun aMisreadLogo_givesWayToTheNameItRepeats() {
        fun name(logo: Pair<String, Int>, repeat: Pair<String, Int>) = readRows(logo, "One Lane 4" to 90, repeat, "Tea 5.00" to 90).merchant
        assertEquals("Lantern City Lights", name("GLANTERN" to 60, "Lantern City Lights" to 85))
        assertEquals("Lantern Books, Pier 4", name("LANTFRN" to 60, "Lantern Books, Pier 4" to 85))
        assertEquals("LA PIER CAFE", name("lapicr" to 60, "LA PIER CAFE" to 85))
        for (repeat in listOf(
            // No surer than the logo, no longer, the same letters, two letters off, a city, a label, an account and web address.
            "Lantorn City Lights" to 60, "Lantorn" to 85, "Lantern City Lights" to 85, "Lontorn City Lights" to 85, "Lantorn, Harbour" to 85,
            "Lantorn code: 7" to 85, "@lantorn lights" to 85, "lantornlights.com" to 85, "The Lantorn" to 85,
        )) {
            assertEquals(repeat.first, "Lantern", name("Lantern" to 60, repeat))
        }
        assertEquals("LANTERN CABS", name("LANTRN" to 60, "LANTERN CABS" to 85))
        // A short logo only gets a missing letter back; the repeat ends where a word does.
        for ((logo, repeat) in listOf(
            "Pia" to "Pie and Tea", "Tony" to "Tonight only free dessert", "Theo" to "The best coffee in town", "LaNE'S" to "LAVE'S HOME CENTERS. LLC",
            "Harbou" to "Harborside parking is free",
        )) {
            assertEquals(repeat, logo, name(logo to 60, repeat to 85))
        }
        // Not further below, and not without confidences.
        assertEquals("GLANTERN", readRows("GLANTERN" to 60, *Array(5) { "One Lane 4" to 90 }, "Lantern City Lights" to 85, "Tea 5.00" to 90).merchant)
        assertEquals("GLANTERN", name("GLANTERN\nLantern City Lights\nTea 5.00"))
    }

    // --- The list of chains ---

    @Test
    fun everyChain_byItsNameAlone_belowOtherLines() {
        val overRows = mapOf(
            "Buca di Beppo" to "Buca di Beppo", "Costco Wholesale" to "Costco", "Five Guys" to "Five Guys", "Home Depot" to "Home Depot",
            "McDonald's Restaurant" to "McDonald's", "Rite Aid" to "Rite Aid", "RITE AID PHARMACY" to "Rite Aid",
            "Walmart Supercenter" to "Walmart", "WM SUPERCENTER" to "Walmart", "Whole Foods Market" to "Whole Foods Market",
        )
        val onOneRow = mapOf(
            "7-Eleven" to "7-Eleven", "Albertsons" to "Albertsons", "AAlbertsons" to "Albertsons", "A/Albertsons" to "Albertsons",
            "Chipotle Mexican Grill" to "Chipotle Mexican Grill", "Costco" to "Costco", "OSTCO" to "Costco", "IHOP" to "IHOP",
            "McDonald's" to "McDonald's", "Walmart" to "Walmart", "Walmart >k" to "Walmart", "RHome Depot" to "Home Depot",
        )
        for ((printed, chain) in overRows + onOneRow) {
            assertEquals(printed, chain, name("Win a trip today\n$printed\nTea 5.00"))
            // Case, spaces, punctuation, "Welcome to", "The" and a branch number do not count.
            assertEquals(printed, chain, name("Win a trip today\nWelcome to the ${printed.uppercase()} #1234\nTea 5.00"))
        }
        for ((printed, chain) in overRows) {
            assertEquals(printed, chain, name("Win a trip today\n${printed.replaceFirst(' ', '\n')}\nTea 5.00"))
        }
        // Nor do accents read into it.
        assertEquals("Whole Foods Market", name("Win a trip today\nWHÒLE FÕODS\nMARKET\nTea 5.00"))
        assertEquals("Buca di Beppo", name("Win a trip today\nBUCA\nDI\nBEPPO\nTea 5.00"))
        // The digit belongs to the name.
        assertEquals("7-Eleven", name("7 ELEVEN\nTea 5.00"))
    }

    @Test
    fun whatAnItemATableOrAGiftCardCanPrint_namesNoChain() {
        for (rows in listOf(
            // Dishes, toys and groceries.
            "CHIPOTLE", "Chipotle\nMexican Grill", "Chipotle con Queso", "Chipotle Mayo", "Jack in the Box", "TACO BELL",
            // Another shop's table 7.
            "7\nEleven", "O Albertsons", "D Albertsons",
        )) {
            assertEquals(rows, "Corner Shop", name("Corner Shop\n$rows\nTea 5.00"))
        }
        // An item above its price, and a gift card.
        assertEquals("Corner Shop", name("Corner Shop\nHOME DEPOT\n25.00\nTOTAL\n25.00"))
        assertEquals("Corner Shop", name("Corner Shop\nHOME DEPOT\nGift card 25.00\nTOTAL 25.00"))
        assertEquals("Costco", name("COSTCO WHOLESALE\n5.00\nTOTAL\n5.00"))
        assertEquals("Corner Shop", name("Corner Shop\nHOME DEPOT\nGift card\n25.00\nTOTAL 25.00"))
        assertEquals("Costco", name("COSTCO WHOLESALE\nGift card 25.00\nTOTAL 25.00"))
        assertEquals("Whole Foods Market", name("WHOLE FOODS\nMARKET\nTea 5.00\nTOTAL 5.00\nGift card 5.00"))
        // A date with dots is no price.
        assertEquals("Costco", name("Win a trip today\nCOSTCO\n04.10.2026\nTea 5.00"))
    }

    @Test
    fun aChainsName_amongOtherWords_orBelowTheAmounts_isNotTheShop() {
        for (row in listOf("Costco Street Bakery", "Near Home Depot", "Walmart gift basket", "Five Guys Named Moe", "Ihopper", "B Albertsons", "Albertsons Way", "SCostco", "2Albertsons", "RSHome Depot")) {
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
            "Go to www.mcdvoic.com within 7 days" to "McDonald's",
            "More saving.\nR More doing." to "Home Depot",
            "chipotle.com" to "Chipotle Mexican Grill",
            "WWW.WINCOFOODS.COM" to "WinCo Foods",
            "yoshinoyaamerica.com" to "Yoshinoya",
            "Download the Yoshinoya App" to "Yoshinoya",
            "Call 555-555-0188 or Albertsons.com/offers" to "Albertsons",
            "www.AVIS.COM" to "Avis",
            "www.embassysuites.com or 1 555 0188" to "Embassy Suites",
            "www.hm.com/XY" to "H&M",
            "Visit mcdonalds.ca/careers" to "McDonald's",
            "Go to mcdonalds-survey.ca" to "McDonald's",
            "VISIT MYWALGREENS.COM." to "Walgreens",
            "at Tesco.com?" to "Tesco",
            "at tescoviews.com" to "Tesco",
            "WALGREENS.COM HAS MORE" to "Walgreens",
            "THANK YOU FOR SHCPPING AT WALGREENS" to "Walgreens",
            "ASD SAVING YOU MONEY EVERY DAY" to "ASDA",
            "FOR SHUPPING ÁT ASDA" to "ASDA",
            "Store: 77 - CARL S JR." to "Carl's Jr.",
            "THANK YOU FOR RENTING FROM HERTZ" to "Hertz",
            "KROGER PLUS CUSTOMER ****77" to "Kroger",
            "Lyft fare (2.5mi, 4m 5s)" to "Lyft",
            "Lyft Ride Receipt <me@example.com>" to "Lyft",
            "Uber XL Receipt" to "Uber",
            "UberX 2.50 miles" to "Uber",
            "Uber Total" to "Uber",
            "Thanks for choosing Uber, Ben" to "Uber",
        )
        for ((proof, chain) in proofs) assertEquals(proof, chain, name("Win a trip today\nTea 5.00\nTOTAL 5.00\n$proof"))
    }

    @Test
    fun homeDepotsLongSlogan_canHaveOneLetterMisread() {
        for (read in listOf(
            "How doers\na get more done.", "H0w doers get more done", "How doers get more dore.", "How doer get\nmore done", "How doers get more done.™", "How d0ers\nget more done",
        )) {
            assertEquals(read, "Home Depot", name("Corner Shop\nTea 5.00\n$read"))
        }
    }

    @Test
    fun homeDepotsSlogans_countWithPiecesOfTheLogoBesideThem() {
        for (read in listOf(
            "THE\nDEPO How doers\nget more done.", "How doers\nDEPO\nget more done", "o How doers |\n® get more d",
            "DE More saving.\no More doing\"", "More saving. DE\nHOME\no More doing", "More saving.\nR More doing.",
        )) {
            assertEquals(read, "Home Depot", name("HOME\n$read\nTea 5.00"))
        }
    }

    @Test
    fun costcosMemberNumber_namesIt() {
        for (row in listOf(
            "2X Member 111800000000", "Member 111800000000", "6S Menber 111800000000", "6S Member 111800000 000", "J7 Member 111800000000 12.99 A",
        )) {
            assertEquals(row, "Costco", name("EWHOLKALE\nPier #12\n$row\nTea 5.00"))
        }
        for (row in listOf(
            "2X Member 211800000000", "Member 11180000000", "Member 1118000000001", "Member ID 111800000000", "New Member 111800000000", "Card 111800000000",
        )) {
            assertEquals(row, "Corner Shop", name("Corner Shop\n$row\nTea 5.00"))
        }
        assertEquals("Corner Shop", name("Corner Shop\nHome gift card 25.00\nTOTAL 25.00\nMember 111800000000"))
    }

    @Test
    fun aMemberLabelWithItsNumber_isNoName() {
        for (row in listOf("2X Member 211800000000", "OK Member 211800000000", "Menbert 211800000", "Membert 211800000 01 1", "XX Member")) {
            assertEquals(row, "Pier Cafe", name("$row\nPier Cafe\nTea 5.00"))
        }
        for (row in listOf("Remember Me", "Member's Corner", "The Members Club")) assertEquals(row, row.removePrefix("The "), name("$row\nTea 5.00")?.removePrefix("The "))
    }

    @Test
    fun welcomeToShell_withItsLastLettersReadAsBars() {
        for (row in listOf(
            "Welcome to Shell", "Welcome to She||", "Welcome to She| |", "Welcome to Shel |", "Welcone to Shel", "Helcone to She1!", "WELCOME TO SHEII",
        )) {
            assertEquals(row, "Shell", name("$row\nPier 4\nTea 5.00"))
        }
        val others = mapOf("Welcome to She" to "She", "Welcome to Shelli" to "Shelli", "Welcome to Shelter Cafe" to "Shelter Cafe", "Shel |" to "Shel")
        for ((row, name) in others) assertEquals(row, name, name("$row\nTea 5.00"))
    }

    @Test
    fun aMisreadGreeting_andStraySignsAtTheEnd_areDropped() {
        for (row in listOf(
            "Welcome to Pier Cafe", "Wel come to Pier Cafe", "We1come to Pier Cafe", "Wejcome to Pier Cafe", "elcome to Pier Cafe", "WELCOM E T0 Pier Cafe",
            "Pier Cafe |", "Pier Cafe >*", "Pier Cafe _ ~", "We lcome to Pier Cafe |",
        )) {
            assertEquals(row, "Pier Cafe", name("$row\nTea 5.00"))
        }
        assertEquals("Pier Cafe", name("Wel come to\nPier Cafe\nTea 5.00"))
        assertEquals("Costco", name("Win a trip today\nWel come to Costco |\nTea 5.00"))
        // Only at the start, and only this greeting; signs that belong to a name stay.
        for (row in listOf("Harbour to Pier Cafe", "Come to Pier Cafe", "Farm to Table", "Yum!", "Pier Cafe (North)", "Tea & Co.", "Bar +", "*PIER CAFE*")) {
            assertEquals(row, row, name("$row\nTea 5.00"))
        }
    }

    @Test
    fun yoshinoyasAddressAndSlogan_canBeMisread() {
        for (read in listOf(
            "yoshi noyaamerica.com/jobs", "Yosh1 noyaAmerica.com", "Yoshin0ya Amerlca.com/jobs", "yoshinoyaamerica com",
            "www.yoshinoyaamerica .com", "Visit yoshinoyaamer1ca.com today", "Download the Yosh1noya App, get a free drink",
            "Download the Yosh1noya App", "Downl0ad the Yoshinoya App", "Download the\nYoshin0ya App",
        )) {
            assertEquals(read, "Yoshinoya", name("Corner Shop\nTea 5.00\n$read"))
        }
        for (other in listOf(
            "myyoshinoyaamerica.com", "yoshinoyaamerica.com.example.org", "me@yoshinoyaamerica.com", "yoshidaamerica.com",
            "Download the Yoshida App", "Download the Shinoya App", "Download the App",
        )) {
            assertEquals(other, "Corner Shop", name("Corner Shop\nTea 5.00\n$other"))
        }
    }

    @Test
    fun everyOtherAddress_countsOnlyExactly() {
        for (address in listOf(
            "homedepot.com", "survey.walmart.com", "mcdvoice.com", "chipotle.com", "wincofoods.com", "albertsons.com",
            "avis.com", "embassysuites.com", "hm.com", "tesco.com", "tescoviews.com", "mywalgreens.com",
        )) {
            val name = address.removeSuffix(".com")
            for (other in listOf(
                "my$address", "e$address", "my-$address", "$address.example.org", "$address.mx", "me@$address", "$name.example", name, "$name com",
                "${name}com", "${name.take(4)} ${name.drop(4)}.com", "${name.dropLast(2)}.com", "${name.take(3)}x${name.drop(4)}.com",
            )) {
                assertEquals(other, "Corner Shop", name("Corner Shop\nTea 5.00\n$other"))
            }
            assertEquals(address, "Corner Shop", name("Corner Shop\nHome gift card 25.00\nTOTAL 25.00\nTerms at $address"))
        }
        for (other in listOf("Chipotle con Queso 5.99", "chipotlecom", "homesdepot.com", "mdvoice.com", "lincofoods.com", "albertson.com", "survey.walmark.com")) {
            assertEquals(other, "Corner Shop", name("Corner Shop\nTea 5.00\n$other"))
        }
    }

    @Test
    fun anotherSlogan_namesNoChain() {
        for (other in listOf(
            "How makers get more done", "How movers get more done", "Doers get more done", "Get more done", "Pros\nget more done",
            "How does it get done", "How doors get more doors", "Get more", "Get more doner kebab", "Get more\nDonuts", "More saving. More living.",
            "More savings\nGet more", "More doing", "More saving\nPier 1\nPier 2\nMore doing",
            "Saving you money every day", "Shopping at ASDA House", "Carl's junior menu", "Hertz", "Kroger", "Lyft driver", "Uber", "Uber Eats", "Thanks for choosing Uber Eats",
            "Walgreens", "We sell for less", "Tesco", "Avis",
            "More saving. More going.", "More shaving. More doing.", "More doing. More saving.", "Expect less. Pay less.", "Expect more. Play less.",
            "Expect more. Get more.", "Pay less", "Save more. Live better.", "Save money. Give better.", "Save energy. Live better.", "Live better",
        )) {
            assertEquals(other, "Corner Shop", name("Corner Shop\nTea 5.00\n$other"))
        }
    }

    @Test
    fun aLongerDomain_aPartOfASlogan_orASoldGiftCard_namesNoChain() {
        for (row in listOf(
            "www.myhomedepot.com", "homedepot.com.example.org", "me@homedepot.com", "walmart.com", "jane@uk.tesco.com", "Ben <me@e.avis.com>", "From: Avis <me@avis.com>",
            "We expect more and pay less", "Save money", "More saving",
        )) {
            assertEquals(row, "Corner Shop", name("Corner Shop\nTea 5.00\n$row"))
        }
        assertEquals("Corner Shop", name("Corner Shop\nHome gift card 25.00\nTOTAL 25.00\nTerms at homedepot.com"))
        // A listed name at the top comes before what stands below.
        assertEquals("Costco", name("OSTCO\nTea 5.00\nhomedepot.com"))
    }

    @Test
    fun labelsSentencesAndCities_areNoNames() {
        for (row in listOf(
            "Account Number 77", "Reservation: 4411", "Confirmation no 77", "Restaurant number 4", "Statement Date", "Sale", "PAID", "Seating",
            "Trip details", "Return information", "Online order number 12", "Your number is 12", "Table number", "Page 1 of 2", "3 messages",
            "Meal voucher", "Boarding pass", "Please pay at the counter", "Items must be unused", "We are proud to serve you", "Ready to take order",
            "My purchase", "Thanks for visiting", "Win a free trip", "Save up to $5", "This card is yours", "This ticket admits one",
            "Springfield, OR", "Springfield, OR Store 12", "Springfield, TX Tel 555-010-4477", "Springfield, TX PHONE 555-010-4477", "Springfield, OR Fax 555-010-4477", "Springfield, OR T: 555-010-4477", "Springfield, OR Ph 555-010-4477", "SPRINGFIELD, OR.", "St. Mary , TX 77",
        )) {
            assertEquals(row, "Pier Cafe", name("$row\nPier Cafe\nTea 5.00"))
        }
    }

    @Test
    fun namesThatOnlyResembleThem_areTaken() {
        for (row in listOf(
            "Restaurant Nora", "Restaurant Update", "Account Books", "Cookies Please", "Clean Laundry", "Sale & Pepe", "Paid Parking", "Numbers",
            "Anna Hill, MD", "Harbour Trading, CO.", "Tea, Pie", "Pier Cafe, North", "TEA, OR COFFEE", "Marina 12", "The Invoice", "Pageant 9",
            "Page Lane Books", "Restaurant: Pier Cafe", "Rental Depot No 5", "Credit Carpets", "Voucher Corner", "Messenger", "Hotel", "Store & Co", "Store: 4 Harbour Books", "No Fuss Cafe", "Property: Pier Hotel", "Address: Pier Cafe", "Sales & Drafts Bar", "Account Tables",
        )) {
            assertEquals(row, if (row == "The Invoice") "Tea" else row, name("$row\nTea\n5.00"))
        }
    }

    @Test
    fun aDatePhoneOrInvoiceNumber_behindTheName_isDropped() {
        for (row in listOf(
            "Pier Cafe Oct 17, 2026 14:20", "Pier Cafe October 17 2026", "Pier Cafe (555) 010-4477", "Pier Cafe 555-010-4477", "Pier Cafe Tel: 555 010 4477",
            "Pier Cafe Invoice 1234", "Pier Cafe Invoice No. Page 1", "Pier Cafe INVOICE",
            "Pier Cafe Cashier# 12", "Pier Cafe Folio ID: 55010", "Pier Cafe Baggage Receipt", "Pier Cafe Bill Ref #: 90-1",
        )) {
            assertEquals(row, "Pier Cafe", name("$row\nTea 5.00"))
        }
        assertEquals("Anna's Repair", name("Anna's Repair Invoice 12\nTea 5.00"))
        for (row in listOf("Tax invoice 12", "Repair invoice 12", "Customer Invoice")) {
            assertEquals(row, "Harbour", name("$row\nHarbour\nTea 5.00"))
        }
        assertEquals("Pier Cafe", name("Pier Cafe Tax Invoice 12\nTea 5.00"))
        // Also a name of one word.
        for (row in listOf("Lantern 555-010-4477", "Lantern (555) 010-4477", "Lantern Invoice 1234", "Lantern Tax Invoice")) {
            assertEquals(row, "Lantern", name("$row\nHarbour\nTea 5.00"))
        }
        assertEquals("The New Hotel", name("The New Hotel 555-010-4477\nTea 5.00"))
    }

    @Test
    fun whatIsLeftBeforeADatePhoneOrInvoice_isNoName_whenItIsOnlyALabel() {
        for (row in listOf(
            "Sat Oct 17, 2026 2:20 PM", "Saturday, October 17 2026", "Thu, Oct 15, 2026", "Printed Oct 17, 2026", "Printed on: Oct 17, 2026", "Opened Oct 17, 2026",
            "Fax: 555-010-4477", "Call 555-010-4477", "Call us at 555-010-4477", "Tel/Fax 555-010-4477", "Toll free 555-010-4477", "Phone orders 555-010-4477",
            "Bookings 555-010-4477", "Enquiries: (555) 010-4477",
            "Station 03 1234 Cashier # 14", "VAT INVOICE", "GST Invoice 12", "Pro forma invoice", "Retail Invoice", "Simplified Invoice", "Simplified VAT invoice 12", "Standard Invoice 12", "Company invoice", "Regular invoice",
            "Pharmacy 555-010-4477", "Billing: 555-010-4477",
            "Abbreviated tax invoice",
        )) {
            assertEquals(row, "Harbour", name("$row\nHarbour\nTea 5.00"))
        }
    }

    @Test
    fun aRowThatOnlySaysWhatKindOfShopItIs_belongsToTheNameAbove() {
        for ((rows, name) in mapOf(
            "LANTERN.\nSUITES" to "LANTERN SUITES", "Pier\nBar & Grill |" to "Pier Bar & Grill", "HARBOUR\nDRUG MART" to "HARBOUR DRUG MART",
            "Harbour\nIndian Restaurant" to "Harbour Indian Restaurant",
            // Another row, and words that are headings as well.
            "Pier\nHotel Bristol" to "Pier", "Pier\nFood" to "Pier", "Pier\nStore" to "Pier", "Pier\nBarn" to "Pier", "Pier\nHarbour\nHotel" to "Pier",
        )) {
            assertEquals(rows, name, name("$rows\nTea 5.00"))
        }
        assertEquals("Whole Foods Market", name("WHOLE FOODS\nMARKET\nTea 5.00"))
        // An item above its price, and a row the recognizer is not sure of.
        assertEquals("Corner Shop", name("Corner Shop\nPizza\n5.00"))
        assertEquals("Harbour", name("Harbour\nGrill\n12.00"))
        assertEquals("Harbour", readRows("Harbour" to 90, "Grill" to 40, "Tea 5.00" to 90).merchant)
    }

    @Test
    fun aWebAddressAlone_namesTheShop_whenNoOtherRowDoes() {
        for (row in listOf("harbour-books.com", "www.harbour-books.com", "Www. harbour-books. com |")) {
            assertEquals(row, "harbour-books", name("Tel 555-010-4477\n$row\n12 Harbour Street\nTea 5.00"))
            for (rows in listOf("Pier Books\n$row", "$row\nPier Books")) assertEquals(rows, "Pier Books", name("$rows\nTea 5.00"))
        }
        assertEquals("HARBOUR", name("www.tellharbour.com\nHARBOUR\nTea 5.00"))
        assertEquals("Harbour Cafe", name("gmail.com\nHarbour Cafe\nTea 5.00"))
        assertNull(name("pier-survey.com\nTea 5.00"))
    }

    @Test
    fun whatStandsBesideAPageNumber_orBehindStore_isTheName_whenNoOtherRowIs() {
        for (row in listOf("Pier Cafe Page 1 of 2", "Page 1 of 1 . Pier Cafe", "Page No. 1 Pier Cafe", "Pier Cafe Page: 3/12", "Store: Pier Cafe")) {
            assertEquals(row, "Pier Cafe", name("$row\n12 Harbour Street\nTea 5.00"))
            assertEquals(row, "Harbour", name("$row\nHarbour\nTea 5.00"))
        }
        assertEquals("Pier Cafe", name("Sales Report Page 1 of 2\nPier Cafe\nTea 5.00"))
        assertEquals("Harbour Books", name("Store: Harbour Books\nTea 5.00"))
        for (row in listOf(
            "Springfield, OR Page 1 of 2", "Guest folio Page 2", "Service address: Harbour Lane Page 1", "Page 2 continued", "Page: l of 2", "Page No. 1",
            "Store: 1234", "Store: Online", "Store: Online Store", "Store:",
        )) {
            assertNull(row, name("$row\nTea 5.00"))
        }
        assertEquals("Pier Cafe", name("Pier Cafe Invoice No. Page 1\nHarbour\nTea 5.00"))
    }

    @Test
    fun creditCards_areNoName() {
        for (row in listOf("CREDIT CARDS", "Credit card", "CREDIT CARO")) assertEquals(row, "Harbour", name("$row\nHarbour\nTea 5.00"))
    }
}
