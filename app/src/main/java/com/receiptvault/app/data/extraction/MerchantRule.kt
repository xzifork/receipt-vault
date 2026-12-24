package com.receiptvault.app.data.extraction

import java.text.Normalizer

/**
 * Finds the shop's name: a chain of a short list, else the first line that can be a name, as it is printed.
 *
 * The list holds only chains whose receipts are known to give a wrong or incomplete name by the first line (a survey,
 * coupon or slogan stands on top, the logo is misread, or the name runs over several rows). A shop is added only when a
 * real receipt shows the problem, and only by what no item, street, gift card or other shop prints: the name is never
 * marked as unsure, so a wrong one is worse than a missing one.
 */
internal object MerchantRule {

    /**
     * The names in order of preference, the found one first; empty when no line can be a name. A row the recognizer is not
     * sure of is a name only when it is a chain's.
     */
    fun find(paper: List<PaperRow>): List<Candidate> {
        val rows = paper.map { it.text }
        val lines = lines(paper)
        val name = byName(rows) ?: byOwnText(rows) ?: lines.find { isCleanerCopy(it, lines[0], paper) }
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
     * One letter can be glued to the front of a long name ("RHome Depot").
     */
    private fun byName(rows: List<String>): Candidate? {
        val end = aboveAmounts(rows)
        val top = rows.take(if (isPrice(rows, end)) maxOf(1, end - 1) else end)
        val lastStart = if (hasGiftCard(rows)) 0 else top.lastIndex
        for (length in 1..3) {
            val names = if (length == 1) NAMES else NAMES_OVER_ROWS
            top.windowed(length).take(lastStart + 1).forEachIndexed { i, part ->
                val name = withoutBranch(part.joinToString(" "))
                val chain = names[letters(name)] ?: names[letters(name.drop(1))].takeIf { length == 1 && name.length > 8 && name.take(2).all(Char::isLetter) }
                if (chain != null) return Candidate(chain, i)
            }
        }
        return null
    }

    /** What only that chain prints, anywhere on the paper: its [OWN_TEXTS], a slogan, a web address, or Shell's greeting. */
    private fun byOwnText(rows: List<String>): Candidate? {
        val hasGiftCard = hasGiftCard(rows)
        rows.forEachIndexed { i, row ->
            val chain = (if (hasGiftCard) null else chainOfAddress(row) ?: OWN_TEXTS.firstOrNull { (text, _) -> text.containsMatchIn(row) }?.second)
                ?: chainOfSlogan(rows.subList(i, minOf(i + 3, rows.size)))
                ?: "Shell".takeIf { withoutWelcome(row, misread = 2).let { it != row && SHELL.matches(it) } }
            if (chain != null) return Candidate(chain, i)
        }
        return null
    }

    /** The chain whose slogan starts on the first of [rows]. */
    private fun chainOfSlogan(rows: List<String>): String? {
        val text = letters(rows[0])
        val withNext = text + letters(rows.getOrElse(1) { "" })
        return SLOGANS[text] ?: SLOGANS[withNext]
            ?: "Walmart".takeIf { text.endsWith(WALMART_SLOGAN) }
            ?: "Home Depot".takeIf {
                startsLike(withNext, HOME_DEPOT_SLOGAN) ||
                    HOME_DEPOT_PARTS.find(rows.joinToString(" "))?.let { it.range.first < rows[0].length } == true
            }
            ?: "Yoshinoya".takeIf { startsLike(withNext, YOSHINOYA_SLOGAN) }
    }

    /** Whether [text] starts with [words], one letter wrong, missing or extra. */
    private fun startsLike(text: String, words: String): Boolean =
        (-1..1).any { Misreadings.differences(text.take(words.length + it), words) <= 1 }

    /** The chain whose address stands on [row]; not as a part of a longer domain or of an e-mail address. */
    private fun chainOfAddress(row: String): String? {
        val starts = ADDRESS_START.findAll(row).map { it.range.first }
        val ends = ADDRESS_END.findAll(row).map { it.range.last }.toList()
        val parts = starts.flatMap { start -> ends.filter { it in start..start + LONGEST_ADDRESS }.map { row.substring(start, it + 1) } }
            .filter { '@' !in it }.toList()
        return parts.firstNotNullOfOrNull { ADDRESSES[it.lowercase()] } ?: "Yoshinoya".takeIf {
            parts.map(::letters).any { (it == YOSHINOYA_ADDRESS || YOSHINOYA_ADDRESS !in it) && Misreadings.differences(it, YOSHINOYA_ADDRESS) <= 2 }
        }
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
     * number or behind "Store:", then the first part of a web address.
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
        val addresses = names { i -> WEB_ADDRESS.matchEntire(rows[i])?.let { nameOn(it.groupValues[1]) } }
        return printed + parts + addresses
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

    /** [row] without "Welcome to" at its start, also with up to [misread] letters misread or a space inside. */
    private fun withoutWelcome(row: String, misread: Int = 1): String {
        val greeting = GREETING.find(row) ?: return row
        return if (Misreadings.differences(letters(greeting.groupValues[1]), "WELCOME") <= misread) row.substring(greeting.range.last + 1) else row
    }

    /** [row] without "Welcome to", "The" and a branch number such as "#1234". */
    private fun withoutBranch(row: String): String {
        val name = ARTICLE.replace(withoutWelcome(row), "")
        return if (letters(name) in NAMES) name else BRANCH.replace(name, "")
    }

    /** Capital letters and digits only, so case, accents, spaces and punctuation do not count. */
    private fun letters(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    private fun pattern(text: String) = Regex(text, RegexOption.IGNORE_CASE)

    /** Also printed over two or three rows. */
    private val NAMES_OVER_ROWS: Map<String, String> = mapOf(
        "Buca di Beppo" to "Buca di Beppo",
        "Costco Wholesale" to "Costco",
        "Five Guys" to "Five Guys",
        "Home Depot" to "Home Depot",
        "McDonald's Restaurant" to "McDonald's",
        "Rite Aid" to "Rite Aid",
        "Rite Aid Pharmacy" to "Rite Aid",
        "Walmart Supercenter" to "Walmart",
        "WM Supercenter" to "Walmart",
        "Whole Foods Market" to "Whole Foods Market",
    ).mapKeys { (name, _) -> letters(name) }

    /** Only on one row: "Chipotle" is on many menus, and a table 7 can stand above another shop's "Eleven". */
    private val NAMES: Map<String, String> = NAMES_OVER_ROWS + mapOf(
        "7-Eleven" to "7-Eleven",
        "Albertsons" to "Albertsons",
        // The logo before the name is read as a letter.
        "A Albertsons" to "Albertsons",
        "Chipotle Mexican Grill" to "Chipotle Mexican Grill",
        "Costco" to "Costco",
        // The logo without its C.
        "OSTCO" to "Costco",
        "IHOP" to "IHOP",
        "McDonald's" to "McDonald's",
        "Walmart" to "Walmart",
        // The star behind it.
        "Walmart k" to "Walmart",
    ).mapKeys { (name, _) -> letters(name) }

    private const val WALMART_SLOGAN = "SAVEMONEYLIVEBETTER"

    /** Exact: with one other letter most are ordinary words ("Save money. Give better."). */
    private val SLOGANS = mapOf(
        "EXPECTMOREPAYLESS" to "Target",
        WALMART_SLOGAN to "Walmart",
    )

    /** One letter may be misread: it is long, and nothing else reads like it. More text may follow. */
    private const val YOSHINOYA_SLOGAN = "DOWNLOADTHEYOSHINOYAAPP"

    /** One letter may be misread. "How doers" alone is enough, another shop can print "get more done" ([HOME_DEPOT_PARTS]). */
    private const val HOME_DEPOT_SLOGAN = "HOWDOERSGETMOREDONE"

    /**
     * "How doers", and "More saving. More doing." with at most a row between them; pieces of the logo can stand before,
     * between and behind.
     */
    private val HOME_DEPOT_PARTS = listOf("HOWDOERS", "MORESAVING", "MOREDOING").map { it.toList().joinToString("\\W*") }
        .let { (doers, saving, doing) -> pattern("$doers|$saving.*$doing") }

    /** Exact, as with one other letter they can be another's; "www." before and a path after an address are fine. */
    private val ADDRESSES = mapOf(
        "homedepot.com" to "Home Depot",
        "survey.walmart.com" to "Walmart",
        "mcdvoice.com" to "McDonald's",
        // Without its last letter, as it was read.
        "mcdvoic.com" to "McDonald's",
        "chipotle.com" to "Chipotle Mexican Grill",
        "wincofoods.com" to "WinCo Foods",
        "albertsons.com" to "Albertsons",
        "avis.com" to "Avis",
        "embassysuites.com" to "Embassy Suites",
        "hm.com" to "H&M",
        "mcdonalds.ca" to "McDonald's",
        "mcdonalds-survey.ca" to "McDonald's",
        "mywalgreens.com" to "Walgreens",
        "tesco.com" to "Tesco",
        "tescoviews.com" to "Tesco",
        "walgreens.com" to "Walgreens",
    )

    /** No other word is near this name, so a few letters may be misread, and spaces read into it. */
    private const val YOSHINOYA_ADDRESS = "YOSHINOYAAMERICACOM"
    private val ADDRESS_START = pattern("(?<![a-z0-9@-])(?<!@[a-z0-9.-]{1,$LONGEST_ADDRESS})[a-z0-9]")
    private val ADDRESS_END = pattern("[a-z0-9](?![a-z0-9-]|\\.[a-z])")

    /** No address is longer, spaces that were read into it included; keeps the search fast on a long row. */
    private const val LONGEST_ADDRESS = 40

    private val OWN_TEXTS = listOf(
        // Of "SHOPPING AT ASDA", as its start is misread.
        "ping [aá]t asda\\W*$|^\\W*asda? saving you money every day\\b" to "ASDA",
        "\\bstore:? ?[0-9]+ ?- ?carl.?s ?jr\\b" to "Carl's Jr.",
        // "2X Member 111800000000": twelve digits, the first two always these; an amount of the next row can stand behind them.
        "^\\W*(?:[A-Z0-9]{2}\\s+)?me[mn]ber\\s+11(?:\\s?[0-9]){10}(?![0-9])" to "Costco",
        "\\brenting from hertz\\b" to "Hertz",
        "\\bkroger plus customer\\b" to "Kroger",
        "\\blyft (?:fare|ride receipt)\\b" to "Lyft",
        "\\buber ?xl?\\b|\\buber total\\b|\\bfor choosing uber\\b(?! eats)" to "Uber",
        "ping at walgreens\\b" to "Walgreens",
    ).map { (text, chain) -> pattern(text) to chain }

    /** Behind "Welcome to": the narrow ll is read as one letter or as bars. */
    private val SHELL = pattern("\\s*she(?:\\s*[l1i|!]){1,2}\\W*")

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

    private val STORE = pattern("^\\W*store\\s*:\\s*")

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
            "orders?|reservations?|bookings|enquiries|billing|sales?|shop|service|support|help|info|office|contact|questions|" +
            "phone|telephone|tel|fax|call|text|mobile|cell|whatsapp|toll|free|tax|vat|gst|hst|pst|e|electronic|digital|online|" +
            "simplified|full|pro|forma|proforma|commercial|retail|customer|original|duplicate|final|cash|credit|abbreviated|" +
            "standard|continued|company|regular|rental|repair|store|pharmacy)\\b)+[^A-Z]*",
    )

    /** What edges and stains are read as; not the signs that can belong to a name ("Yum!", "Bar +"). */
    private const val STRAY_SIGNS = "|\\/_~^<>=*•·- "
    private val PHONE = Regex("\\b[0-9]{3}[^0-9]{0,3}[0-9]{3}[^0-9][0-9]{4}")

    /** Alone on its row; its first part names the shop. */
    private val WEB_ADDRESS = pattern("\\W*(?:www\\. ?)?([a-z0-9-]{3,}) ?\\. ?com\\W*")

    /** Not "Food" or "Store", which stand on receipts as well. */
    private val SHOP_TYPE = pattern(
        "\\W*(?:(?:hotel|inn|suites|foods|stores|market|drug ?mart|pharmacy|bookshop|indian|restaurant|cafe|bar|grill|kitchen|pizza|deli|" +
            "cleaners|printing|cabs?|taxi|army)\\b\\W*)+",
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
            // Costco prints two characters before it.
            "^\\W*(?:[A-Z0-9]{2}\\s+)?me[mn]bert?[\\s0-9]*$|" +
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
            "^sav(?:e|ings?) (?:[0-9$%]|up|money|time|big|more|today|now|your|this|with|on your)|^savings?\\W*$|^more (?:sav|doing)|" +
            "blogspot|www|\\.com|gift cert|give the gift|^visa\\b|^hms(?: ?host\\b|\\W*$)|store #|\\bchk\\b|^tb[l1]\\b|" +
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
