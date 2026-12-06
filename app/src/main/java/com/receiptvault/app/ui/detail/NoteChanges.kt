package com.receiptvault.app.ui.detail

/**
 * Whether the note editor's [draft] differs from the note's text when the editor opened ([original]), so that leaving
 * it asks "Discard changes?" first. An exact text comparison: a whitespace-only edit counts as a change too, because
 * the user typed it.
 */
fun noteHasChanges(original: String, draft: String): Boolean = original != draft
