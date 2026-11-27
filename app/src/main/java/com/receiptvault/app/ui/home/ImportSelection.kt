package com.receiptvault.app.ui.home

/** What to do with the photos the picker returned (docs/plans/step-3a-gallery-import.md, section 3). */
sealed interface ImportSelection<out T> {
    /** The picker was cancelled: nothing is imported and no message is shown. */
    data object Nothing : ImportSelection<kotlin.Nothing>

    /** One photo: imported right away as a one-page receipt, without a question. */
    data class ImportDirectly<T>(val uri: T) : ImportSelection<T>

    /** Several photos, in tap order: ask "Combine into one receipt" or "Import as N receipts". */
    data class Ask<T>(val uris: List<T>) : ImportSelection<T>
}

/** Decides from the picker's result (in tap order) whether to import directly, ask, or do nothing. */
fun <T> importSelection(uris: List<T>): ImportSelection<T> = when (uris.size) {
    0 -> ImportSelection.Nothing
    1 -> ImportSelection.ImportDirectly(uris.single())
    else -> ImportSelection.Ask(uris.toList())
}
