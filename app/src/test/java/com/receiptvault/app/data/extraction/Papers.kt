package com.receiptvault.app.data.extraction

import java.time.LocalDate

/** The phone's region in the rules' tests: the US, month before day. */
internal val US = Region(isDayFirst = false, currency = "USD", currencySign = "$")

/** The day the test receipts were scanned. */
internal val SCANNED: LocalDate = LocalDate.of(2026, 11, 28)

/** Reads [rows] (their text and confidence) as one page. */
internal fun readRows(vararg rows: Pair<String, Int>): Reading =
    ReceiptRules.read(ReceiptRules.rows(rows.joinToString("\n") { it.first }, rows.joinToString(" ") { "${it.second}" }), true, SCANNED, US)

/** Reads invented receipts, one per page, as the app does. */
internal fun readPaper(
    vararg pages: String,
    isComplete: Boolean = true,
    capturedOn: LocalDate = SCANNED,
    region: Region = US,
): Reading = ReceiptRules.read(pages.flatMap { ReceiptRules.rows(it.trimIndent()) }, isComplete, capturedOn, region)
