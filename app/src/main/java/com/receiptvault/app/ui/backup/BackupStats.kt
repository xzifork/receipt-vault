package com.receiptvault.app.ui.backup

import androidx.annotation.StringRes
import com.receiptvault.app.R
import com.receiptvault.app.data.archive.RestoreSummary
import com.receiptvault.app.ui.components.StatLine
import com.receiptvault.app.ui.components.countLine
import com.receiptvault.app.ui.components.valueLine

/**
 * The labels of the job surface's result rows (docs/plans/step-4b-ui-polish.md, section 4.4). The restore question and
 * the restore result use the same labels, so their numbers can be matched row by row.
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
    DIFFERING(R.string.stat_differing),
    EXPIRED(R.string.stat_expired),
    SPACE_NEEDED(R.string.stat_space_needed),
    FREE(R.string.stat_free),
    ADDED(R.string.stat_added),
    TO_TRASH(R.string.stat_to_trash),
    REPAIRED(R.string.stat_repaired),
    FAILED(R.string.stat_failed),
}

/** The texts the mappings need: the app resolves them from strings.xml; plain JUnit tests use fixed ones. */
interface StatTexts {
    fun label(label: StatLabel): String

    /** A stopped restore's "Added" value, "40 of 120" (`stat_added_of`). */
    fun addedOf(added: Int, planned: Int): String
}

/*
 * The mappings below are pure (StatRowsTest): each returns the lines before filtering; statRows() then keeps the
 * non-zero ones (and those always shown) with their sub-rows. RestoreSummary.failed can include failed page repairs of
 * receipts already on the phone, so no row or line may claim that "Added" and "Couldn't be restored" add up to
 * "To add"; only the question's rows add up ("To add" + "Already on this phone" + "Skipped, expired in trash" =
 * "In the backup", F4).
 */

/** "Backup saved and checked": the receipts (always) with those in the trash, the pages, what was left out, the size. */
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
 * The restore question (F4): when the backup was made, its receipts and "To add" always ("Nothing to add." in its
 * place when there is none), then the non-zero ones of "Already on this phone" (with "Different, phone's kept") and
 * "Skipped, expired in trash", then the space the additions need with the free space.
 */
fun restoreQuestionLines(state: BackupDialogState.RestoreQuestion, texts: StatTexts): List<StatLine> = listOfNotNull(
    valueLine(texts.label(StatLabel.MADE), state.backupDate),
    countLine(texts.label(StatLabel.IN_BACKUP), state.receiptCount.toLong(), always = true),
    if (state.toAdd > 0) {
        countLine(texts.label(StatLabel.TO_ADD), state.toAdd.toLong(), always = true)
    } else {
        valueLine(texts.label(StatLabel.NOTHING_TO_ADD), "")
    },
    countLine(
        texts.label(StatLabel.PRESENT),
        state.present.toLong(),
        subRows = listOf(countLine(texts.label(StatLabel.DIFFERING), state.differing.toLong())),
    ),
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
 * The restore result: "Added" always (as "40 of 120" when a Cancel stopped it with receipts still to add) with those
 * that went to the trash, then the non-zero ones of the question's labels, the repaired pages and what couldn't be
 * restored (red). A cancelled restore changed nothing and shows no rows.
 */
fun restoreDoneLines(summary: RestoreSummary, texts: StatTexts): List<StatLine> {
    if (summary.outcome == RestoreSummary.Outcome.CANCELLED) return emptyList()
    val toTrash = listOf(countLine(texts.label(StatLabel.TO_TRASH), summary.addedToTrash.toLong()))
    val added = if (summary.outcome == RestoreSummary.Outcome.STOPPED && summary.planned > 0) {
        valueLine(texts.label(StatLabel.ADDED), texts.addedOf(summary.added, summary.planned), subRows = toTrash)
    } else {
        countLine(texts.label(StatLabel.ADDED), summary.added.toLong(), always = true, subRows = toTrash)
    }
    return listOf(
        added,
        countLine(
            texts.label(StatLabel.PRESENT),
            summary.present.toLong(),
            subRows = listOf(countLine(texts.label(StatLabel.DIFFERING), summary.differing.toLong())),
        ),
        countLine(texts.label(StatLabel.REPAIRED), summary.repairedPages.toLong()),
        countLine(texts.label(StatLabel.EXPIRED), summary.expired.toLong()),
        countLine(texts.label(StatLabel.FAILED), summary.failed.toLong(), warning = true),
    )
}
