package com.receiptvault.app.ui.backup

import androidx.annotation.StringRes
import com.receiptvault.app.R
import com.receiptvault.app.data.archive.RestoreSummary
import com.receiptvault.app.ui.components.StatLine
import com.receiptvault.app.ui.components.countLine
import com.receiptvault.app.ui.components.valueLine

/** The labels of the job surface's result rows (docs/plans/step-4b-ui-polish.md, section 4.4). */
enum class StatLabel(@param:StringRes val text: Int) {
    RECEIPTS(R.string.stat_receipts),
    IN_TRASH(R.string.stat_in_trash),
    PAGES(R.string.stat_pages),
    PAGES_UNREADABLE(R.string.stat_pages_unreadable),
    RECEIPTS_UNREADABLE(R.string.stat_receipts_unreadable),
    FILE_SIZE(R.string.stat_file_size),
    ADDED(R.string.stat_added),
    PRESENT(R.string.stat_present),
    FAILED(R.string.stat_failed),
}

/** The texts the mappings need: the app resolves them from strings.xml; plain JUnit tests use fixed ones. */
fun interface StatTexts {
    fun label(label: StatLabel): String
}

/*
 * The mappings below are pure (StatRowsTest): each returns the lines before filtering; statRows() then keeps the
 * non-zero ones (and those always shown) with their sub-rows.
 */

/** "Export finished": the receipts (always) with those in the trash, the pages, what was left out, the size. */
fun exportSavedLines(state: BackupDialogState.ExportSaved, texts: StatTexts): List<StatLine> = listOf(
    countLine(
        texts.label(StatLabel.RECEIPTS),
        state.receipts.toLong(),
        always = true,
        subRows = listOf(countLine(texts.label(StatLabel.IN_TRASH), state.trashed.toLong())),
    ),
    countLine(texts.label(StatLabel.PAGES), state.pages.toLong()),
    countLine(texts.label(StatLabel.PAGES_UNREADABLE), state.unreadablePages.toLong(), warning = true),
    countLine(texts.label(StatLabel.RECEIPTS_UNREADABLE), state.skippedReceipts.toLong(), warning = true),
    valueLine(texts.label(StatLabel.FILE_SIZE), state.size),
)

/**
 * The import result (docs/plans/step-4f-simplify.md, A1): "Added" always, with "In the trash" under it (those of them
 * that went into the trash, like the export's), then "Already on this phone" and "Couldn't add" (red) when they are
 * not zero. After a Cancel ("Import cancelled") only "Added": the receipts added until then.
 */
fun restoreDoneLines(summary: RestoreSummary, texts: StatTexts): List<StatLine> {
    if (summary.cancelled) return listOf(countLine(texts.label(StatLabel.ADDED), summary.added.toLong(), always = true))
    return listOf(
        countLine(
            texts.label(StatLabel.ADDED),
            summary.added.toLong(),
            always = true,
            subRows = listOf(countLine(texts.label(StatLabel.IN_TRASH), summary.addedToTrash.toLong())),
        ),
        countLine(texts.label(StatLabel.PRESENT), summary.present.toLong()),
        countLine(texts.label(StatLabel.FAILED), summary.failed.toLong(), warning = true),
    )
}
