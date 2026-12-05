package com.receiptvault.app.ui.backup

import androidx.annotation.StringRes
import com.receiptvault.app.R
import com.receiptvault.app.data.archive.RestoreSummary
import com.receiptvault.app.ui.components.StatLine
import com.receiptvault.app.ui.components.countLine
import com.receiptvault.app.ui.components.valueLine

/**
 * The labels of the job surface's result rows (docs/plans/step-4b-ui-polish.md, section 4.4). The import question and
 * the import result use the same labels, so their numbers can be matched row by row.
 */
enum class StatLabel(@param:StringRes val text: Int) {
    RECEIPTS(R.string.stat_receipts),
    IN_TRASH(R.string.stat_in_trash),
    PAGES(R.string.stat_pages),
    PAGES_UNREADABLE(R.string.stat_pages_unreadable),
    RECEIPTS_UNREADABLE(R.string.stat_receipts_unreadable),
    FILE_SIZE(R.string.stat_file_size),
    MADE(R.string.stat_made),
    IN_BACKUP(R.string.stat_in_backup),
    TO_ADD(R.string.stat_to_add),

    /** Replaces the "To add" row when there is nothing to add; it has no value. */
    NOTHING_TO_ADD(R.string.restore_confirm_nothing),
    PRESENT(R.string.stat_present),
    EXPIRED(R.string.stat_expired),
    SPACE_NEEDED(R.string.stat_space_needed),
    FREE(R.string.stat_free),
    ADDED(R.string.stat_added),
    FAILED(R.string.stat_failed),
}

/** The texts the mappings need: the app resolves them from strings.xml; plain JUnit tests use fixed ones. */
fun interface StatTexts {
    fun label(label: StatLabel): String
}

/*
 * The mappings below are pure (StatRowsTest): each returns the lines before filtering; statRows() then keeps the
 * non-zero ones (and those always shown) with their sub-rows. Only the question's rows add up ("To add" + "Already on
 * this phone" + "Skipped, expired in trash" = "In the file", F4).
 */

/** "Export saved and checked": the receipts (always) with those in the trash, the pages, what was left out, the size. */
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
 * The import question (F4): when the file was made, its receipts and "To add" always ("Nothing to add." in its place
 * when there is none), then the non-zero ones of "Already on this phone" and "Skipped, expired in trash", then the
 * space the additions need with the free space.
 */
fun restoreQuestionLines(state: BackupDialogState.RestoreQuestion, texts: StatTexts): List<StatLine> = listOfNotNull(
    valueLine(texts.label(StatLabel.MADE), state.backupDate),
    countLine(texts.label(StatLabel.IN_BACKUP), state.receiptCount.toLong(), always = true),
    if (state.toAdd > 0) {
        countLine(texts.label(StatLabel.TO_ADD), state.toAdd.toLong(), always = true)
    } else {
        valueLine(texts.label(StatLabel.NOTHING_TO_ADD), "")
    },
    countLine(texts.label(StatLabel.PRESENT), state.present.toLong()),
    countLine(texts.label(StatLabel.EXPIRED), state.expired.toLong()),
    state.needed?.let { needed ->
        valueLine(
            texts.label(StatLabel.SPACE_NEEDED),
            needed,
            subRows = listOf(valueLine(texts.label(StatLabel.FREE), state.free)),
        )
    },
)

/**
 * The import result (docs/plans/step-4f-simplify.md, A1): "Added" always, then "Already on this phone" and "Couldn't
 * add" (red) when they are not zero. The same after a Cancel: the counts are those of what was done.
 */
fun restoreDoneLines(summary: RestoreSummary, texts: StatTexts): List<StatLine> = listOf(
    countLine(texts.label(StatLabel.ADDED), summary.added.toLong(), always = true),
    countLine(texts.label(StatLabel.PRESENT), summary.present.toLong()),
    countLine(texts.label(StatLabel.FAILED), summary.failed.toLong(), warning = true),
)
