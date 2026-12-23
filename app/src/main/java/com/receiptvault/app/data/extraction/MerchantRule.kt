package com.receiptvault.app.data.extraction

/**
 * Finds the shop's name: a chain of a short list, else the first line that can be a name, as it is printed.
 *
 * The list holds only chains whose receipts are known to give a wrong or incomplete name by the first line (a survey,
 * coupon or slogan stands on top, the logo is misread, or the name runs over several rows). A shop is added only when a
 * real receipt shows the problem, and a slogan or address only when it belongs to that chain alone.
 */
internal object MerchantRule {

    /** The names in order of preference, the found one first; empty when no line can be a name. */
    fun find(rows: List<String>): List<Candidate> {
        val chain = byName(rows) ?: bySloganOrAddress(rows)
        return (listOfNotNull(chain) + lines(rows)).distinctBy { letters(it.value) }
    }

    /** A chain's name alone on a row, or on two or three rows below each other, above the first row with an amount. */
    private fun byName(rows: List<String>): Candidate? {
        val top = rows.take(aboveAmounts(rows))
        top.forEachIndexed { i, row -> NAMES[letters(withoutBranch(row))]?.let { return Candidate(it, i) } }
        for (length in 2..3) {
            top.windowed(length).forEachIndexed { i, part ->
                NAMES[letters(withoutBranch(part.joinToString(" ")))]?.let { return Candidate(it, i) }
            }
        }
        return null
    }

    /** What only that chain prints, anywhere on the paper: the whole slogan (also over two rows) or web address. */
    private fun bySloganOrAddress(rows: List<String>): Candidate? {
        // Another shop may have sold the gift card.
        val hasGiftCard = rows.any { GIFT_CARD.containsMatchIn(it) && Amounts.withDecimals(it).isNotEmpty() }
        rows.forEachIndexed { i, row ->
            if (!hasGiftCard) {
                ADDRESSES.forEach { (address, chain) -> if (address.containsMatchIn(row)) return Candidate(chain, i) }
            }
            val text = letters(row)
            val withNext = text + letters(rows.getOrElse(i + 1) { "" })
            SLOGANS.forEach { (slogan, chain) ->
                val atEnd = slogan == WALMART_SLOGAN && text.endsWith(slogan)
                if (text == slogan || withNext == slogan || atEnd) return Candidate(chain, i)
            }
        }
        return null
    }

    /** The lines that can be a name, top to bottom. */
    private fun lines(rows: List<String>): List<Candidate> =
        rows.take(maxOf(MIN_LINES, aboveAmounts(rows))).mapIndexedNotNull { i, row ->
            val name = PHONE_AT_END.replace(NUMBER_AT_END.replace(LONG_NUMBER_AT_END.replace(withoutWelcome(row).trim(), ""), ""), "")
            val canBeName = LETTER.findAll(name).count() >= 3 &&
                listOf(PHONE, RECEIPT_WORD, NO_NAME, ADDRESS).none { it.containsMatchIn(name) } &&
                !POSTCODE.containsMatchIn(row) &&
                Amounts.withDecimals(name).isEmpty()
            if (canBeName) Candidate(name, i) else null
        }

    private fun aboveAmounts(rows: List<String>): Int = rows.indexOfFirst { AMOUNT.containsMatchIn(it) }.let { if (it < 0) rows.size else it }

    private fun withoutWelcome(row: String): String = WELCOME.replace(row, "")

    /** [row] without "Welcome to", "The" and a branch number such as "#1234". */
    private fun withoutBranch(row: String): String {
        val name = ARTICLE.replace(withoutWelcome(row), "")
        return if (letters(name) in NAMES) name else BRANCH.replace(name, "")
    }

    /** Capital letters and digits only, so case, spaces and punctuation do not count. */
    private fun letters(text: String): String = text.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }

    private fun pattern(text: String) = Regex(text, RegexOption.IGNORE_CASE)

    private val NAMES: Map<String, String> = listOf(
        "7-Eleven", "Buca di Beppo", "Chipotle Mexican Grill", "Costco", "Five Guys", "Home Depot", "IHOP", "Jack in the Box",
        "McDonald's", "Rite Aid", "Taco Bell", "Walmart", "Whole Foods Market",
    ).associateBy(::letters) + mapOf(
        "COSTCOWHOLESALE" to "Costco",
        // The logo without its C.
        "OSTCO" to "Costco",
        "WALMARTSUPERCENTER" to "Walmart",
        "WMSUPERCENTER" to "Walmart",
        "MCDONALDSRESTAURANT" to "McDonald's",
        "RITEAIDPHARMACY" to "Rite Aid",
        "CHIPOTLE" to "Chipotle Mexican Grill",
    )

    private const val WALMART_SLOGAN = "SAVEMONEYLIVEBETTER"
    private val SLOGANS = mapOf(
        "HOWDOERSGETMOREDONE" to "Home Depot",
        "MORESAVINGMOREDOING" to "Home Depot",
        "EXPECTMOREPAYLESS" to "Target",
        WALMART_SLOGAN to "Walmart",
    )

    /** "www." before and a path after an address are fine, a longer domain ("myhomedepot.com") is not. */
    private val ADDRESSES: List<Pair<Regex, String>> = listOf(
        "homedepot.com" to "Home Depot",
        "survey.walmart.com" to "Walmart",
        "mcdvoice.com" to "McDonald's",
        "chipotle.com" to "Chipotle Mexican Grill",
        "wincofoods.com" to "WinCo Foods",
        "yoshinoyaamerica.com" to "Yoshinoya",
    ).map { (address, chain) -> pattern("(?:^|[^a-z0-9@-])${Regex.escape(address)}(?![a-z0-9-]|\\.[a-z])") to chain }
    private val GIFT_CARD = pattern("gift ?card|gift ?crd|gftcrd|e-?gift")

    private val WELCOME = pattern("^\\s*(?:W?el?come|we[1i]come)\\s+to\\s+")
    private val ARTICLE = pattern("^\\s*the\\s+")
    private val BRANCH = pattern("[\\s,]*(?:store|no\\.?|#|st#)?\\s*[#:]?\\s*[0-9]+\\s*$")

    /** A name is looked for on at least this many lines, also when amounts start higher up. */
    private const val MIN_LINES = 3
    private val LETTER = Regex("[A-Za-z]")
    private val AMOUNT = Regex("[0-9]+[.,]\\s?[0-9]{2}(?![0-9])")
    private val LONG_NUMBER_AT_END = Regex("(?<=[A-Za-z.'])\\s+[0-9]{4,}$")
    private val NUMBER_AT_END = pattern("\\s*[-,]?\\s*(?:store\\s*)?#\\s*[0-9].*$")
    private val PHONE_AT_END = pattern("\\s*\\b(?:tele)?(?:phone|tel|ph)\\b[^A-Za-z]*$")
    private val PHONE = Regex("\\b[0-9]{3}[^0-9]{0,3}[0-9]{3}[^0-9][0-9]{4}")

    /** The whole line is a word every receipt can have, or a label with its number, name or nothing after it. */
    private val RECEIPT_WORD = pattern(
        "^\\W*(?:sales|customer|merchant|guest)?\\s*(?:copy|check|store|welcome|dine.?in|to.?go|" +
            "take.?(?:out|away)|bill|facture|shopping|purchase|terminal|customer|guests?|members?|covers?|delivery|pick.?up|" +
            "drive.?thru|client|enjoy)[^A-Za-z0-9_]*[0-9]*\\W*$|" +
            "^\\W*(?:order|check|table|ticket|date|time|tel|telephone|phone|customer|guests?|members?|covers?|client|" +
            "delivery|pick.?up|take.?(?:out|away)|dine.?in)\\b(?:\\W*$|\\s*[:#0-9]|" +
            "\\W*(?:no|nr|num|number|id|type|name|time|date|taker|count|order|address|since)\\b)|" +
            // "Terminal 5 Cafe" is a name.
            "^\\W*terminal\\b\\W*(?:[:#]|(?:id|no|num|number)\\b)",
    )

    /** Texts that stand on a receipt but in no name. */
    private val NO_NAME = pattern(
        "items sold|give ?us\\b|place your|your order|^your |w/cheese|be safe|seller:|invoice|receipt|^\\W*duplicate\\b|" +
            "\\bcopy\\W*$|(?:customer|merchant|guest|store) copy|reprint|re-print|sub.?total|" +
            "\\btotal\\b\\W*(?:$|[0-9]|(?:due|amount|items?|tax|gst|vat|sav\\w*|disc\\w*|paid|qty|number|sales?|to pay|for)\\b)|" +
            "credit card|\\bdebit\\b|^order\\b|transaction|\\bcashier\\b|\\bserver\\b|^\\W*host\\b|operated by|" +
            "\\bwelcome\\W*$|welcomes? you|welcome (?:back|to)\\b|thank you|^\\W*thanks?\\b|see back|" +
            "^sav(?:e|ings?) (?:[0-9$%]|up|money|time|big|more|today|now|your|this|with|on your)|^savings?\\W*$|^more (?:sav|doing)|" +
            "blogspot|www|\\.com|gift cert|give the gift|^visa\\b|^hms(?: ?host\\b|\\W*$)|store #|\\bchk\\b|^tb[l1]\\b|" +
            "enjoy (?:your|our|the|a)\\b|\\bcoupons?\\b|buy one|^get (?:a|an|your|free|[0-9$]|the|more|up|rewards)\\b|tell us|survey|" +
            "feedback|celebrate (?:with|your|our)|^since\\b|since [0-9]{4}|\\bapproved\\b|(?:dear|valued) customer|" +
            "customer (?:service|satisfaction|care\\W*$)|expires|how are we|^take (?:our|a|the|[0-9])\\b",
    )

    /** "Springfield, XY 12345"; looked for before a long number at the end is dropped. */
    private val POSTCODE = pattern("\\b[A-Z]{2}\\s+[0-9]{5}")

    private const val STREET = "(?:street|st|ave|avenue|road|rd|blvd|hwy|highway|suite|drive|dr)"

    /** A street word alone is in many names ("High Street Bakery"): it needs a number beside it or stands at the end. */
    private val ADDRESS = pattern(
        "^[0-9]{3,}\\s+[A-Z0-9_]+|^[0-9]+\\s+[0-9]|" +
            "(?<!^)\\b$STREET\\W*$|\\b[0-9]+\\b.*(?<!^)\\b$STREET\\b|(?<!^)\\b$STREET\\b.*\\b[0-9]+\\b|" +
            "\\(?[0-9]{3}\\)?[ .-][0-9]{3}[ .-][0-9]{4}|[0-9]{1,2}[/-][0-9]{1,2}[/-][0-9]{2}|" +
            "[0-9]{1,2}:[0-9]{2}",
    )
}
