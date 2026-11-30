package com.receiptvault.app.ui.home

/**
 * F1's "New" marks (docs/plans/step-4b-ui-polish.md, section 3): the receipts of the latest arrival (every receipt the
 * latest save created, or one receipt just restored from the trash). The next arrival replaces the whole batch;
 * opening a receipt removes only that one. An arrival that brought nothing leaves the batch as it is. UI state only:
 * kept in the list's saved state, never in the database, the archive or the preferences.
 */
data class NewMarks(val uuids: List<String> = emptyList()) {

    /** The batch of the next arrival, [arrived]; an empty arrival (a save that created nothing) keeps this batch. */
    fun replace(arrived: List<String>): NewMarks = if (arrived.isEmpty()) this else NewMarks(arrived.distinct())

    /** [uuid] was opened: its mark goes away, the others stay. */
    fun remove(uuid: String): NewMarks = if (uuid in uuids) NewMarks(uuids - uuid) else this

    operator fun contains(uuid: String): Boolean = uuid in uuids
}
