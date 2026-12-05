package com.receiptvault.app.data

/** Result of opening the database at app start. */
enum class DatabaseStatus {
    /** Still opening; the UI shows an empty background. */
    OPENING,

    /** Open and validated; the home screen may read it. */
    READY,

    /**
     * Could not be opened, for example because a newer build left a newer schema version (Room has no downgrade
     * path), SQLite reported the file as corrupt (while opening or in any later query), or the home list query or
     * the receipt screen's query failed after the database opened. It then stays FAILED for the rest of the session
     * and nothing is written to the database. The UI shows the database-error screen. The database file is never
     * deleted, recreated or modified.
     */
    FAILED,

    /**
     * The safety copy that must precede a database upgrade could not be made, so the database was not opened (and
     * not upgraded): the file is untouched. Set only from [OPENING] and final for the process: nothing moves it to
     * another status, and only a new process tries again. Every write path treats it like [FAILED]. The UI shows the
     * database-error screen with the failure's next step and a button that ends the process
     * (docs/plans/step-3c-trash.md, section 3.5; docs/plans/step-4f-simplify.md, B11).
     */
    BACKUP_FAILED,
}
