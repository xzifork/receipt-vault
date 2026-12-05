package com.receiptvault.app.ui.components

import com.receiptvault.app.data.archive.RestoreSummary
import com.receiptvault.app.ui.backup.BackupDialogState
import com.receiptvault.app.ui.backup.StatLabel
import com.receiptvault.app.ui.backup.StatTexts
import com.receiptvault.app.ui.backup.exportSavedLines
import com.receiptvault.app.ui.backup.restoreDoneLines
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The pure rules that turn result counts into stat rows (docs/plans/step-4b-ui-polish.md, sections 2.5 and 6.3):
 * only non-zero rows unless a row is always shown, sub-rows right after their parent and only under a shown parent,
 * warning rows kept as warnings; then the export and import mappings built on them (the job surface): the export
 * result and the import result (docs/plans/step-4f-simplify.md, A1). Labels are the [StatLabel] names here.
 */
class StatRowsTest {

    @Test
    fun zeroCounts_areLeftOut_unlessAlwaysShown() {
        val rows = statRows(
            listOf(
                countLine("Added", 0, always = true),
                countLine("Already on this phone", 0),
                countLine("Couldn't add", 3),
            ),
        )
        assertEquals(listOf(StatRow("Added", "0"), StatRow("Couldn't add", "3")), rows)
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
            listOf(countLine("Receipts", 0, subRows = listOf(countLine("In the trash", 2)))),
        )
        assertEquals(emptyList<StatRow>(), rows)
    }

    @Test
    fun warningRows_stayWarnings_andValueLinesAreAlwaysShown() {
        val rows = statRows(
            listOf(
                countLine("Couldn't add", 1, warning = true),
                countLine("Pages left out, unreadable", 0, warning = true),
                valueLine("Space needed", "38 MB", subRows = listOf(valueLine("Free", "9.4 GB"))),
            ),
        )
        assertEquals(
            listOf(
                StatRow("Couldn't add", "1", warning = true),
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

    private val texts = StatTexts { label -> label.name }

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

    @Test
    fun importDone_everyRow_inOrder() {
        assertEquals(
            listOf(
                row(StatLabel.ADDED, "10"),
                row(StatLabel.IN_TRASH, "2", indent = true),
                row(StatLabel.PRESENT, "202"),
                row(StatLabel.FAILED, "1", warning = true),
            ),
            statRows(restoreDoneLines(RestoreSummary(added = 10, addedToTrash = 2, present = 202, failed = 1), texts)),
        )
    }

    @Test
    fun importDone_alwaysShowsAdded_evenWhenItIsZero() {
        assertEquals(
            listOf(row(StatLabel.ADDED, "0"), row(StatLabel.PRESENT, "5")),
            statRows(restoreDoneLines(RestoreSummary(present = 5), texts)),
        )
        assertEquals(listOf(row(StatLabel.ADDED, "0")), statRows(restoreDoneLines(RestoreSummary(), texts)))
    }

    @Test
    fun importCancelled_showsAddedOnly() {
        assertEquals(
            listOf(row(StatLabel.ADDED, "4")),
            statRows(restoreDoneLines(RestoreSummary(added = 4, addedToTrash = 1, present = 9, failed = 1, cancelled = true), texts)),
        )
        // Cancelled while the file was checked: "Added 0".
        assertEquals(listOf(row(StatLabel.ADDED, "0")), statRows(restoreDoneLines(RestoreSummary(cancelled = true), texts)))
    }
}
