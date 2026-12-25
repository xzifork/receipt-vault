package com.receiptvault.app.data.extraction

import java.text.Normalizer
import kotlin.math.abs

/**
 * Finds the shop's name: a chain of a short list, else the first line that can be a name, as it is printed.
 *
 * The list holds only chains whose receipts are known to give a wrong or incomplete name by the first line (a survey,
 * coupon or slogan stands on top, the logo is misread, or the name runs over several rows). A shop is added only when a
 * real receipt shows the problem, and only by what no item, street, gift card or other shop prints: the name is never
 * marked as unsure, so a wrong one is worse than a missing one. What is known of a shop is an entry of [CHAINS], all of them
 * compared alike: no rule is made for a single shop.
 */
internal object MerchantRule {

    /**
     * The names in order of preference, the found one first; empty when no line can be a name. A row the recognizer is not
     * sure of is a name only when it is a chain's.
     */
    fun find(paper: List<PaperRow>): List<Candidate> {
        val rows = paper.map { it.text }
        val lines = lines(paper)
        val name = byName(rows) ?: byText(rows) ?: lines.find { isCleanerCopy(it, lines[0], paper) }
        return (listOfNotNull(name) + lines).distinctBy { letters(it.value) }
    }

    /**
     * Whether [line] starts with the name in [first], the logo above it, that was read with one letter wrong ("GLANTERN" above
     * "Lantern City Lights"): it says more, and the recognizer is surer of it. "Lantern, Harbour" is an address, and
     * one word a web address.
     */
    private fun isCleanerCopy(line: Candidate, first: Candidate, paper: List<PaperRow>): Boolean {
        val logo = letters(first.value)
        val text = letters(line.value.substringBefore(','))
        val starts = line.value.split(' ').runningReduce { start, word -> start + word }.map(::letters)
        return line.row - first.row in 1..5 && (paper[line.row].confidence ?: 0) > (paper[first.row].confidence ?: 100) &&
            ' ' in line.value && line.value.none { it in ":@" } && text.length > logo.length && logo !in text &&
            starts.any { Misreadings.differences(it, logo) <= 1 && (logo.length > SHORT_LOGO || logo.length == SHORT_LOGO && it.length > logo.length) }
    }

    /**
     * A chain's name alone on a row, or on two or three rows below each other, above the first row with an amount. Not right
     * above a price, where it is an item; and on a paper with a gift card, which another shop may have sold, only at the top.
     */
    private fun byName(rows: List<String>): Candidate? {
        val end = aboveAmounts(rows)
        val top = rows.take(if (isPrice(rows, end)) maxOf(1, end - 1) else end)
        val lastStart = if (hasGiftCard(rows)) 0 else top.lastIndex
        for (length in 1..3) {
            top.windowed(length).take(lastStart + 1).forEachIndexed { i, part ->
                val name = ARTICLE.replace(withoutWelcome(part.joinToString(" ")), "")
                // A bar can be a letter ("She||") or an edge.
                val reads = listOf(name, BRANCH.replace(name, "")).flatMap { listOf(it, it.replace(BARS, "")) }.map(::looks)
                val chain = CHAINS.find { chain -> chain.names.any { text -> reads.any { isLike(it, text) } } }
                // A row without a word is no part of a name: table 7 above another shop's "Eleven".
                if (chain != null && part.all(LETTER::containsMatchIn)) return Candidate(chain.name, i)
            }
        }
        return null
    }

    /**
     * What only that chain prints, anywhere on the paper: beside other words on a row, or alone on two rows. Not as a part of a
     * word, a longer domain or an e-mail address, nor on a paper with a gift card, which another shop may have sold.
     */
    private fun byText(rows: List<String>): Candidate? {
        if (hasGiftCard(rows)) return null
        rows.forEachIndexed { i, row ->
            val ends = TEXT_END.findAll(row).map { it.range.first + 1 }.toList()
            val parts = TEXT_START.findAll(row).map { it.range.first }
                .flatMap { start -> ends.filter { it in start + 1..start + LONGEST_TEXT }.map { row.substring(start, it) } }.filter { '@' !in it }
            // Two rows that each hold a word, as with a name.
            val bothRows = rows.getOrNull(i + 1)?.takeIf(LETTER::containsMatchIn)?.let { "$row $it" }
            val reads = (parts + listOfNotNull(bothRows)).map(::looks).toList()
            val chain = CHAINS.find { chain -> chain.texts.any { reads.any(it::matches) } }
            if (chain != null) return Candidate(chain.name, i)
        }
        return null
    }

    /** Whether [read] is the name [text], a letter wrong, missing or extra for every ten of it. */
    private fun isLike(read: String, text: String): Boolean {
        val mistakes = text.length / 10
        return abs(read.length - text.length) <= mistakes && Misreadings.differences(read, text) <= mistakes
    }

    /** Whether a gift card stands beside or above an amount. */
    private fun hasGiftCard(rows: List<String>): Boolean = rows.indices.any {
        GIFT_CARD.containsMatchIn(rows[it]) && (Amounts.withDecimals(rows[it]).isNotEmpty() || isPrice(rows, it + 1))
    }

    /** Whether row [i] is an amount alone. */
    private fun isPrice(rows: List<String>, i: Int): Boolean =
        i < rows.size && Amounts.withDecimals(rows[i]).isNotEmpty() && !Amounts.hasWords(rows[i])

    /**
     * The lines that can be a name, top to bottom: first those that are printed as one, then what is left of a row beside a page
     * number or behind "Store:".
     */
    private fun lines(paper: List<PaperRow>): List<Candidate> {
        val rows = paper.map { it.text }
        val top = rows.indices.take(maxOf(MIN_LINES, aboveAmounts(rows))).filter { isRead(paper[it]) }
        fun names(nameOf: (Int) -> String?) = top.mapNotNull { i -> nameOf(i)?.let { Candidate(it, i) } }
        val printed = names { i ->
            // "Grill" above a price is an item.
            val hasNext = i + 1 < rows.size && isRead(paper[i + 1]) && !isPrice(rows, i + 2)
            nameOn(rows[i])?.let { if (hasNext) withShopType(it, rows[i + 1]) else it }
        }
        val parts = names { i -> STORE.replace(PAGE.replace(rows[i], " "), "").takeIf { it != rows[i] && !ONLY_LABEL.matches(it) }?.let(::nameOn) }
        return printed + parts
    }

    /** Whether the recognizer is sure enough of [row]. */
    private fun isRead(row: PaperRow): Boolean = (row.confidence ?: 100) >= MIN_CONFIDENCE

    /** The name [row] is, without a greeting, date, number or label beside it; null when it can be none. */
    private fun nameOn(row: String): String? {
        val line = withoutWelcome(row).trim()
        val cut = listOf(LABEL_AT_END, DATE_AT_END, LONG_NUMBER_AT_END, NUMBER_AT_END, PHONE_AT_END)
            .fold(line) { text, atEnd -> atEnd.replace(text, "") }
        val name = withoutSigns(cut)
        val isLabel = cut != line && ONLY_LABEL.matches(name)
        val canBeName = !isLabel && !isReceiptHeading(name) && LETTER.findAll(name).count() >= 3 &&
            listOf(PHONE, RECEIPT_WORD, NO_NAME, ADDRESS).none { it.containsMatchIn(name) } &&
            !POSTCODE.containsMatchIn(row) && listOf(row, name).none(CITY::containsMatchIn) &&
            !PAGE.containsMatchIn(name) && Amounts.withDecimals(name).isEmpty()
        return name.takeIf { canBeName }
    }

    /** [name] with the [next] row when that holds only what kind of shop it is ("LANTERN" / "SUITES"). */
    private fun withShopType(name: String, next: String): String =
        if (SHOP_TYPE.matches(next)) "${name.trimEnd('.', ',')} ${next.trim { !it.isLetterOrDigit() }}" else name

    /** Whether [name] is one of the [HEADINGS] with at most one letter misread, two in a long one. */
    private fun isReceiptHeading(name: String): Boolean {
        val word = letters(name)
        return HEADINGS.any { Misreadings.differences(word, it) <= if (it.length < 10) 1 else 2 }
    }

    private fun aboveAmounts(rows: List<String>): Int = rows.indexOfFirst { AMOUNT.containsMatchIn(it) }.let { if (it < 0) rows.size else it }

    /** [name] without stray signs at its end; a frame around it ("*CITY HARDWARE*") stays. */
    private fun withoutSigns(name: String): String =
        if (name.firstOrNull()?.isLetterOrDigit() == true) name.trimEnd { it in STRAY_SIGNS } else name

    /** [row] without "Welcome to" at its start, also with a letter misread or a space inside. */
    private fun withoutWelcome(row: String): String {
        val greeting = GREETING.find(row) ?: return row
        return if (Misreadings.differences(letters(greeting.groupValues[1]), "WELCOME") <= 1) row.substring(greeting.range.last + 1) else row
    }

    /** Capital letters and digits only, or what is in [others], so case, accents, spaces and punctuation do not count. */
    private fun letters(text: String, others: String = ""): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).uppercase().filter { it in 'A'..'Z' || it in '0'..'9' || it in others }

    /** The [letters] of [text], those that look alike being the same ("She||"), and the points of an address. */
    private fun looks(text: String): String = letters(Misreadings.withLetters(OTHER_POINT.replace(text, "")), ".#").replace('I', 'L')

    private fun pattern(text: String) = Regex(text, RegexOption.IGNORE_CASE)

    /** Not inside a web address; above the list, which needs it. */
    private val OTHER_POINT = pattern("(?<![a-z0-9])\\.|\\.(?![a-z0-9])")

    /** A shop with the [names] that stand alone on a row, and the [texts] that no other shop prints; "#" is any digit, as [looks] gives it. */
    private class Chain(val name: String, names: List<String> = emptyList(), texts: List<String> = emptyList()) {
        val names = names.map(::looks)
        val texts = texts.map { Regex(looks(it).replace(".", "\\.").replace("#", "[OL234S67B9]")) }
    }

    private val CHAINS = listOf(
        Chain("7-Eleven", names = listOf("7-Eleven")),
        Chain("Albertsons", names = listOf("Albertsons"), texts = listOf("albertsons.com")),
        Chain("ASDA", texts = listOf("Shopping at ASDA", "ASDA saving you money every day")),
        Chain("Avis", texts = listOf("avis.com")),
        Chain("Buca di Beppo", names = listOf("Buca di Beppo")),
        Chain("Carl's Jr.", names = listOf("Carl's Jr.")),
        Chain("Chipotle Mexican Grill", names = listOf("Chipotle Mexican Grill"), texts = listOf("chipotle.com")),
        Chain("Costco", names = listOf("Costco", "Costco Wholesale"), texts = listOf("Member 11##########")),
        Chain("Embassy Suites", texts = listOf("embassysuites.com")),
        Chain("Five Guys", names = listOf("Five Guys")),
        Chain("H&M", texts = listOf("hm.com")),
        Chain("Hertz", texts = listOf("renting from Hertz")),
        Chain("Home Depot", names = listOf("Home Depot"), texts = listOf("How doers", "How doers get more done", "More saving. More doing.", "homedepot.com")),
        Chain("IHOP", names = listOf("IHOP")),
        Chain("Kroger", texts = listOf("Kroger Plus Customer")),
        Chain("Lyft", texts = listOf("Lyft fare", "Lyft Ride Receipt")),
        Chain("McDonald's", names = listOf("McDonald's", "McDonald's Restaurant"), texts = listOf("mcdvoice.com", "mcdonalds.ca", "mcdonalds-survey.ca")),
        Chain("Rite Aid", names = listOf("Rite Aid", "Rite Aid Pharmacy")),
        Chain("Shell", names = listOf("Shell")),
        Chain("Target", texts = listOf("Expect more. Pay less.")),
        Chain("Tesco", texts = listOf("tesco.com", "tescoviews.com")),
        Chain("Uber", texts = listOf("Uber Total", "for choosing Uber")),
        Chain("Walgreens", texts = listOf("Shopping at Walgreens", "walgreens.com", "mywalgreens.com")),
        Chain("Walmart", names = listOf("Walmart", "Walmart Supercenter", "WM Supercenter"), texts = listOf("Save money. Live better.", "survey.walmart.com")),
        Chain("Whole Foods Market", names = listOf("Whole Foods Market")),
        Chain("WinCo Foods", texts = listOf("wincofoods.com")),
        Chain("Yoshinoya", texts = listOf("Download the Yoshinoya App", "yoshinoyaamerica.com")),
    )

    private val BARS = Regex("[|!]")

    /** No text is longer, spaces that were read into it included; keeps the search fast. */
    private const val LONGEST_TEXT = 40
    private val TEXT_START = pattern("(?<![a-z0-9@-])(?<!@[a-z0-9.-]{1,$LONGEST_TEXT})[a-z0-9]")
    private val TEXT_END = pattern("[a-z0-9](?![a-z0-9-]|\\.[a-z])")

    private val GIFT_CARD = pattern("gift ?card|gift ?crd|gftcrd|e-?gift")

    private val GREETING = pattern("^(.{6,12}?)\\s+t[o0](?:\\s+|$)")
    private val ARTICLE = pattern("^\\s*the\\s+")
    private val BRANCH = pattern("[\\s,]*(?:store|no\\.?|#|st#)?\\s*[#:]?\\s*[0-9]+\\s*$")

    /** A shorter logo with a letter changed is another word ("Theo", "The"); one as long only gets a letter back ("MASTR"). */
    private const val SHORT_LOGO = 5

    /** Below it a row's letters are mostly guessed. */
    private const val MIN_CONFIDENCE = 45

    /** A name is looked for on at least this many lines, also when amounts start higher up. */
    private const val MIN_LINES = 3
    private val LETTER = Regex("[A-Za-z]")
    private val AMOUNT = Regex("[0-9]+[.,]\\s?[0-9]{2}(?![0-9])")

    /** "Store: Harbour Books"; behind it "Online Shop" is no name. */
    private val STORE = pattern("^\\W*store\\s*:\\s*(?:online shop\\W*$)?")

    /** "Page 1 of 2", also beside a name. */
    private val PAGE = pattern("\\W*\\bpage\\W*(?:no\\b\\W*)?[0-9l]{1,3}\\b(?:\\s*(?:of|/)\\s*[0-9l]{1,3}\\b)?\\W*")
    private val LONG_NUMBER_AT_END = Regex("(?<=[A-Za-z.'])\\s+[0-9]{4,}$")
    private val NUMBER_AT_END = pattern("\\s*[-,]?\\s*(?:store\\s*)?#\\s*[0-9].*$")
    private val PHONE_AT_END = pattern(
        "\\s*(?:\\b(?:tele)?(?:phone|tel|ph)\\b[^A-Za-z]*|\\(?[0-9]{3}[) .-]{1,3}[0-9]{3}[ .-][0-9]{4})$",
    )
    private val DATE_AT_END = pattern("\\s*(?<![A-Z])${DateRule.MONTH_NAME}\\.? [0-9]{1,2},? 20[0-9]{2}.*$")

    /** "City Hardware Invoice 1234", "City Hotel Cashier# 12"; not "Folio No.", which stands behind a guest's name. */
    private val LABEL_AT_END = pattern("\\s+(?:tax\\s+)?invoice\\b.*$|(?<=[a-z])\\s+(?:cashier ?#|folio id\\b|baggage receipt|bill ref\\b).*$")

    /** What stands before a date, phone number or "invoice" that is no name: a weekday, a label or a kind of invoice. */
    private val ONLY_LABEL = pattern(
        "(?:[^A-Z]*\\b(?:(?:mon|tues?|wed(?:nes)?|thu(?:rs?)?|fri|sat(?:ur)?|sun)(?:day)?|" +
            "date|time|on|at|by|or|and|to|for|of|the|this|your|our|us|new|open(?:ed)?|closed|printed|issued|sold|placed|created|paid|" +
            "orders?|reservations?|bookings|enquiries|billing|sales?|service|support|help|info|office|contact|questions|" +
            "phone|telephone|tel|fax|call|text|mobile|cell|whatsapp|toll|free|tax|vat|gst|hst|pst|e|electronic|digital|online|" +
            "simplified|full|pro|forma|proforma|commercial|retail|customer|original|duplicate|final|cash|credit|abbreviated|" +
            "standard|continued|company|regular|rental|repair|store|pharmacy)\\b)+[^A-Z]*",
    )

    /** What edges and stains are read as; not the signs that can belong to a name ("Yum!", "Bar +"). */
    private const val STRAY_SIGNS = "|\\/_~^<>=*•·- "
    private val PHONE = Regex("\\b[0-9]{3}[^0-9]{0,3}[0-9]{3}[^0-9][0-9]{4}")

    /** Not "Food" or "Store", which stand on receipts as well. */
    private val SHOP_TYPE = pattern(
        "\\W*(?:(?:hotel|inn|suites|foods|stores|market|drug ?mart|pharmacy|bookshop|indian|restaurant|cafe|bar|grill|kitchen|pizza|deli|" +
            "cleaners|printing|cabs?|taxi)\\b\\W*)+",
    )

    private val HEADINGS = listOf(
        "RECEIPT", "INVOICE", "WELCOME", "TRANSACTIONRECORD", "SALESDRAFT", "SALESORDER", "PRINTBILL", "TABLEACCOUNT", "SETTLEMENTREPORT",
        "PASSENGER", "RECEIVED", "MONTHLY", "HOTELADDRESS", "CREDITCARDVOUCHER", "DUPLICATE",
    )

    /** The whole line is a word every receipt can have, or a label with its number, name or nothing after it. */
    private val RECEIPT_WORD = pattern(
        "^\\W*(?:sales|customer|merchant|guest)?\\s*(?:copy|check|store|welcome|dine.?in|to.?go|" +
            "take.?(?:out|away)|bill|facture|shopping|purchase|terminal|customer|guests?|members?|covers?|delivery|pick.?up|" +
            "drive.?thru|client|enjoy|account|folio|points|our store)[^A-Za-z0-9_]*[0-9]*\\W*$|" +
            "^\\W*(?:order|check|table|ticket|date|time|tel|telephone|phone|customer|guests?|members?|covers?|client|" +
            "delivery|pick.?up|take.?(?:out|away)|dine.?in|eat.?in|room)\\b(?:\\W*$|\\s*t?[:#0-9]|" +
            "\\W*(?:no|nr|num|number|id|type|name|time|date|taker|count|order|address|since)\\b)|" +
            "^\\W*(?:room|date|guest)\\W*(?:description|reference|charges?|rate|rent|tax|payment|folio|issued|taken|promised|shipped)\\b|" +
            // "Terminal 5 Cafe" is a name.
            "^\\W*terminal\\b\\W*(?:[:#]|(?:id|no|num|number)\\b)",
    )

    /** Texts that stand on a receipt but in no name. */
    private val NO_NAME = pattern(
        "^\\W*(?:account|reservation|confirmation|vehicle|invoice|statement)\\b.*(?:number|\\bno\\b|\\bdate|:)|" +
            // These can stand in a name as well ("Restaurant: Pier Cafe").
            "^\\W*(?:restaurant|rental)(?: agreement)?\\b\\W*(?:number|no\\b|date)?\\W*(?:[0-9]|$)|" +
            "^\\W*(?:sales?|paid|seat(?:ing?)?|clean)\\W*$|(?:trip|ride|order|return|pick.?up) (?:details|information)|" +
            "^[0-9]+ (?:pieces|items)\\W*$|\\b(?:gst|hst|vat|abn) ?(?:#|(?:no|number)\\b)|\\bpay by\\b|\\bqty\\b|" +
            "\\b(?:fare|price|cost|charges?|payment|tax|gst|hst|vat) breakdown\\W*$|\\b(?:account|bill) (?:summary|date)\\b|" +
            // Not "Fashion Statement".
            "^\\W*(?:(?:electronic|billing|account|bank|card|monthly|guest|customer) )?statement\\W*$|" +
            "^\\W*(?:(?:store|no\\.?)\\s*:(?!\\s*[0-9]+ [a-z])|address\\W*$|service address\\b)|^\\W*delivered\\W*(?:$|(?:to|on|by|at|from)\\b)|" +
            "\\border (?:number|no)\\b|number is|\\bnumber\\W*$|[0-9] messages?\\b|" +
            "\\bvouchers?\\W*(?:$|[0-9]|(?:no|number|code)\\b)|boarding pass|" +
            "\\bplease [a-z]|\\bmust be\\b|we are proud|take order|my purchase|thanks for|free trip|up to \\$|^\\W*this (?:card|ticket)|" +
            "items sold|give ?us\\b|place your|your order|^your |w/cheese|be safe|seller:|invoice|receipt|^\\W*duplicate\\b|" +
            "\\bcopy\\W*$|(?:customer|merchant|guest|store) copy|reprint|re-print|sub.?total|" +
            "\\btotal\\b\\W*(?:$|[0-9]|(?:due|amount|items?|tax|gst|vat|sav\\w*|disc\\w*|paid|qty|number|sales?|to pay|for)\\b)|" +
            "credit car[a-z]{0,2}\\b|\\bdebit\\b|^order\\b|transaction|\\bcashier\\b|\\bserver\\b|^\\W*host\\b|operated by|" +
            "\\bwelcome\\W*$|welcomes? you|welcome (?:back|to)\\b|thank you|^\\W*thanks?\\b|see back|" +
            "^sav(?:e|ings?) (?:[0-9$%]|up|money|time|big|more|today|now|your|this|with|on your)|^savings?\\W*$|" +
            "blogspot|www|\\.com|gift cert|give the gift|^visa\\b|store #|\\bchk\\b|^tb[l1]\\b|" +
            "enjoy (?:your|our|the|a)\\b|\\bcoupons?\\b|buy one|^get (?:a|an|your|free|[0-9$]|the|more|up|rewards)\\b|tell us|survey|" +
            "feedback|celebrate (?:with|your|our)|^since\\b|since [0-9]{4}|\\bapproved\\b|(?:dear|valued) customer|" +
            "customer (?:service|satisfaction|care\\W*$)|expires|how are we|^take (?:our|a|the|[0-9])\\b",
    )

    /** "Springfield, XY 12345"; looked for before a long number at the end is dropped. */
    private val POSTCODE = pattern("\\b[A-Z]{2}\\s+[0-9]{5}")

    /**
     * "Springfield, OR", also with a phone or store number behind it; without MD, PA and "CO.", which end names as well
     * ("Anna Hill, MD").
     */
    private val CITY = Regex(
        "^[^A-Za-z]*[A-Za-z][A-Za-z. ]*, ?(?:A[KLRZ]|C[AT]|CO(?!\\.)|D[CE]|FL|GA|HI|I[ADLN]|K[SY]|LA|M[AEINOST]|N[CDEHJMVY]|O[HKR]|RI|S[CD]|T[NX]|" +
            "UT|V[AT]|W[AIVY])\\.?(?:[^A-Z]*$| (?:USA?|(?i:store|fax|t))\\b)",
    )

    private const val STREET = "(?:street|st|ave|avenue|road|rd|blvd|hwy|highway|suite|drive|dr)"

    /** A street word alone is in many names ("High Street Bakery"): it needs a number beside it or stands at the end. */
    private val ADDRESS = pattern(
        "^[0-9]{3,}\\s+[A-Z0-9_]+|^[0-9]+\\s+[0-9]|" +
            "(?<!^)\\b$STREET\\W*$|\\b[0-9]+\\b.*(?<!^)\\b$STREET\\b|(?<!^)\\b$STREET\\b.*\\b[0-9]+\\b|" +
            "\\(?[0-9]{3}\\)?[ .-][0-9]{3}[ .-][0-9]{4}|[0-9]{1,2}[/-][0-9]{1,2}[/-][0-9]{2}|" +
            "[0-9]{1,2}:[0-9]{2}",
    )
}
