package com.receiptvault.app.ui.components

import com.receiptvault.app.data.archive.RestoreSummary
import com.receiptvault.app.ui.backup.BackupDialogState
import com.receiptvault.app.ui.backup.StatLabel
import com.receiptvault.app.ui.backup.StatTexts
import com.receiptvault.app.ui.backup.exportSavedLines
import com.receiptvault.app.ui.backup.restoreDoneLines
import com.receiptvault.app.ui.backup.restoreQuestionLines
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * The pure rules that turn result counts into stat rows (docs/plans/step-4b-ui-polish.md, sections 2.5 and 6.3):
 * only non-zero rows unless a row is always shown, sub-rows right after their parent and only under a shown parent,
 * warning rows kept as warnings; then the export and restore mappings built on them (the backup's job surface): the
 * export result, the restore question (F4) and the restore result. Labels are the [StatLabel] names here.
 */
class StatRowsTest {

    @Test
    fun zeroCounts_areLeftOut_unlessAlwaysShown() {
        val rows = statRows(
            listOf(
                countLine("Added", 0, always = true),
                countLine("Already on this phone", 0),
                countLine("Pages repaired", 3),
            ),
        )
        assertEquals(listOf(StatRow("Added", "0"), StatRow("Pages repaired", "3")), rows)
    }

    @Test
    fun subRows_followTheirParent_indented_andOnlyWhenNotZero() {
        val rows = statRows(
            listOf(
                countLine("Receipts", 214, subRows = listOf(countLine("In the trash", 3), countLine("Other", 0))),
                countLine("Pages", 391),
            ),
        )
        assertEquals(
            listOf(
                StatRow("Receipts", "214"),
                StatRow("In the trash", "3", indent = true),
                StatRow("Pages", "391"),
            ),
            rows,
        )
    }

    @Test
    fun aHiddenParent_hidesItsSubRows() {
        val rows = statRows(
            listOf(countLine("Already on this phone", 0, subRows = listOf(countLine("Different, phone's kept", 2)))),
        )
        assertEquals(emptyList<StatRow>(), rows)
    }

    @Test
    fun warningRows_stayWarnings_andValueLinesAreAlwaysShown() {
        val rows = statRows(
            listOf(
                countLine("Couldn't be restored", 1, warning = true),
                countLine("Pages left out, unreadable", 0, warning = true),
                valueLine("Space needed", "38 MB", subRows = listOf(valueLine("Free", "9.4 GB"))),
            ),
        )
        assertEquals(
            listOf(
                StatRow("Couldn't be restored", "1", warning = true),
                StatRow("Space needed", "38 MB"),
                StatRow("Free", "9.4 GB", indent = true),
            ),
            rows,
        )
    }

    @Test
    fun theOrderIsKept() {
        val labels = statRows(listOf(countLine("C", 1), countLine("A", 2), countLine("B", 3))).map { it.label }
        assertEquals(listOf("C", "A", "B"), labels)
    }

    // ---- The backup's mappings ----

    private val texts = object : StatTexts {
        override fun label(label: StatLabel) = label.name

        override fun addedOf(added: Int, planned: Int) = "$added of $planned"
    }

    private fun row(label: StatLabel, value: String, indent: Boolean = false, warning: Boolean = false) =
        StatRow(label.name, value, indent, warning)

    @Test
    fun exportSaved_everyRow_inOrder() {
        val state = BackupDialogState.ExportSaved(214, 3, 391, "412 MB", unreadablePages = 2, skippedReceipts = 1)

        assertEquals(
            listOf(
                row(StatLabel.RECEIPTS, "214"),
                row(StatLabel.IN_TRASH, "3", indent = true),
                row(StatLabel.PAGES, "391"),
                row(StatLabel.PAGES_UNREADABLE, "2", warning = true),
                row(StatLabel.RECEIPTS_UNREADABLE, "1", warning = true),
                row(StatLabel.FILE_SIZE, "412 MB"),
            ),
            statRows(exportSavedLines(state, texts)),
        )
    }

    @Test
    fun exportSaved_leavesOutZeroRows_butAlwaysSaysHowManyReceipts() {
        assertEquals(
            listOf(row(StatLabel.RECEIPTS, "1"), row(StatLabel.PAGES, "1"), row(StatLabel.FILE_SIZE, "1 MB")),
            statRows(exportSavedLines(BackupDialogState.ExportSaved(1, 0, 1, "1 MB", 0, 0), texts)),
        )
        // An empty vault: still "Receipts 0" and the size.
        assertEquals(
            listOf(row(StatLabel.RECEIPTS, "0"), row(StatLabel.FILE_SIZE, "2 KB")),
            statRows(exportSavedLines(BackupDialogState.ExportSaved(0, 0, 0, "2 KB", 0, 0), texts)),
        )
    }

    private val question = BackupDialogState.RestoreQuestion(
        backupDate = "Sun, Nov 1, 2026, 9:05 PM",
        receiptCount = 214,
        toAdd = 11,
        present = 202,
        differing = 2,
        expired = 1,
        needed = "38 MB",
        free = "9.4 GB",
    )

    @Test
    fun restoreQuestion_everyRow_andItsCountsAddUpToTheBackup() {
        val rows = statRows(restoreQuestionLines(question, texts))

        assertEquals(
            listOf(
                row(StatLabel.MADE, "Sun, Nov 1, 2026, 9:05 PM"),
                row(StatLabel.IN_BACKUP, "214"),
                row(StatLabel.TO_ADD, "11"),
                row(StatLabel.PRESENT, "202"),
                row(StatLabel.DIFFERING, "2", indent = true),
                row(StatLabel.EXPIRED, "1"),
                row(StatLabel.SPACE_NEEDED, "38 MB"),
                row(StatLabel.FREE, "9.4 GB", indent = true),
            ),
            rows,
        )
        // F4: "To add" + "Already on this phone" + "Skipped, expired in trash" = "In the backup".
        val value = rows.associate { it.label to it.value }
        assertEquals(
            value.getValue(StatLabel.IN_BACKUP.name).toInt(),
            listOf(StatLabel.TO_ADD, StatLabel.PRESENT, StatLabel.EXPIRED).sumOf { value.getValue(it.name).toInt() },
        )
    }

    @Test
    fun restoreQuestion_hidesZeroRows_exceptInTheBackupAndToAdd() {
        val rows = statRows(restoreQuestionLines(question.copy(receiptCount = 3, toAdd = 3, present = 0, differing = 0, expired = 0), texts))

        assertEquals(
            listOf(
                row(StatLabel.MADE, "Sun, Nov 1, 2026, 9:05 PM"),
                row(StatLabel.IN_BACKUP, "3"),
                row(StatLabel.TO_ADD, "3"),
                row(StatLabel.SPACE_NEEDED, "38 MB"),
                row(StatLabel.FREE, "9.4 GB", indent = true),
            ),
            rows,
        )
    }

    @Test
    fun restoreQuestion_withNothingToAdd_saysSoInPlaceOfToAdd_andNeedsNoSpace() {
        val rows = statRows(
            restoreQuestionLines(
                question.copy(receiptCount = 3, toAdd = 0, present = 2, differing = 0, expired = 1, needed = null),
                texts,
            ),
        )

        assertEquals(
            listOf(
                row(StatLabel.MADE, "Sun, Nov 1, 2026, 9:05 PM"),
                row(StatLabel.IN_BACKUP, "3"),
                row(StatLabel.NOTHING_TO_ADD, ""),
                row(StatLabel.PRESENT, "2"),
                row(StatLabel.EXPIRED, "1"),
            ),
            rows,
        )
    }

    @Test
    fun restoreQuestion_whenEveryReceiptIsExpired_showsNothingToAdd_andOnlyTheExpiredRow() {
        val rows = statRows(
            restoreQuestionLines(
                question.copy(receiptCount = 2, toAdd = 0, present = 0, differing = 0, expired = 2, needed = null),
                texts,
            ),
        )

        // Nothing is on the phone, so no row may say so: "Skipped, expired in trash" explains the empty "To add".
        assertEquals(
            listOf(
                row(StatLabel.MADE, "Sun, Nov 1, 2026, 9:05 PM"),
                row(StatLabel.IN_BACKUP, "2"),
                row(StatLabel.NOTHING_TO_ADD, ""),
                row(StatLabel.EXPIRED, "2"),
            ),
            rows,
        )
    }

    @Test
    fun restoreFinished_everyRow_inTheQuestionsOrder() {
        val summary = RestoreSummary(
            RestoreSummary.Outcome.FINISHED,
            added = 10,
            addedToTrash = 2,
            present = 202,
            repairedPages = 3,
            differing = 2,
            expired = 1,
            failed = 1,
            planned = 11,
        )

        assertEquals(
            listOf(
                row(StatLabel.ADDED, "10"),
                row(StatLabel.TO_TRASH, "2", indent = true),
                row(StatLabel.PRESENT, "202"),
                row(StatLabel.DIFFERING, "2", indent = true),
                row(StatLabel.REPAIRED, "3"),
                row(StatLabel.EXPIRED, "1"),
                row(StatLabel.FAILED, "1", warning = true),
            ),
            statRows(restoreDoneLines(summary, texts)),
        )
    }

    @Test
    fun restoreFinished_alwaysShowsAdded_evenWhenItIsZero() {
        assertEquals(
            listOf(row(StatLabel.ADDED, "0"), row(StatLabel.PRESENT, "5")),
            statRows(restoreDoneLines(RestoreSummary(RestoreSummary.Outcome.FINISHED, present = 5), texts)),
        )
    }

    /**
     * "Couldn't be restored" also counts failed page repairs of receipts already on the phone: no row may sum to
     * "To add" (the plan's note in section 6.3). Here 1 was planned, 1 added, and still 1 could not be restored.
     */
    @Test
    fun restoreFinished_aFailedRepair_isCounted_withoutAnyRowClaimingASum() {
        val rows = statRows(
            restoreDoneLines(
                RestoreSummary(RestoreSummary.Outcome.FINISHED, added = 1, present = 1, failed = 1, planned = 1),
                texts,
            ),
        )

        assertEquals(
            listOf(row(StatLabel.ADDED, "1"), row(StatLabel.PRESENT, "1"), row(StatLabel.FAILED, "1", warning = true)),
            rows,
        )
        assertFalse(rows.any { it.label == StatLabel.TO_ADD.name })
    }

    @Test
    fun restoreStopped_showsAddedAsPartOfThePlan() {
        assertEquals(
            listOf(row(StatLabel.ADDED, "40 of 120"), row(StatLabel.PRESENT, "3")),
            statRows(
                restoreDoneLines(RestoreSummary(RestoreSummary.Outcome.STOPPED, added = 40, present = 3, planned = 120), texts),
            ),
        )
        // Nothing was to be added (only repairs): "Added 0", never "0 of 0".
        assertEquals(
            listOf(row(StatLabel.ADDED, "0"), row(StatLabel.PRESENT, "1"), row(StatLabel.REPAIRED, "1")),
            statRows(
                restoreDoneLines(
                    RestoreSummary(RestoreSummary.Outcome.STOPPED, present = 1, repairedPages = 1, planned = 0),
                    texts,
                ),
            ),
        )
    }

    @Test
    fun restoreCancelled_hasNoRows() {
        assertEquals(emptyList<StatRow>(), statRows(restoreDoneLines(RestoreSummary(RestoreSummary.Outcome.CANCELLED), texts)))
    }
}
