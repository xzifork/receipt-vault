Draft — not approved

# Step ④f Simplify — plan

Section A is decided by the owner (2026-12-05) and is implemented. Section B lists simplification proposals for the owner to approve or reject one by one (owner decision, 2026-12-05). Each proposal was checked against the code on `feat/4e-page-fingerprints` (2026-12-05).

Rules for every change in ④f:
- No schema change and no backup format change: export keeps writing `format_version` 1; import reads every existing version with the frozen readers.
- Hard constraints 1–8 stay intact. Every product-scope feature and every "(owner decision)" stays.
- Every user-visible text follows the UI text rule (CLAUDE.md, Key facts); fewer states and texts are preferred.
- Tests are deleted only together with the code they test; behaviour that is kept keeps its tests.

## A. The owner's decisions (decided)

**A1. Import adds, never changes.** ⋮ → Import → pick a file: every receipt of the file that is not on the phone is added (pages, note, dates, trash state); every receipt already on the phone stays exactly as it is. No page repair, no "Different, phone's kept". One short result: "Added 12, already on this phone 40", plus "Couldn't add 2" when some failed.
- Details decided by the coordinator: receipts that were in the file's trash with their 30 days over are not added and not counted. Cancel stops after the current receipt and shows the same result for what was done; import the file again to add the rest (nothing is added twice).
- Removes: the page repair (`ReceiptRepository.repairLocked`, staged repaired pages), the "differing" and "pages repaired" counts, and the three result kinds (finished, stopped, cancelled).
- Safety: import loses its only path that replaced a file of a receipt already on the phone, so it can no longer change existing data. Hard constraints 6 and 8 are unaffected. The archive's `README.txt` section 7 ("How restore works") is rewritten for import; `format_version` stays 1, because the data and its meaning do not change.
- Files: `data/archive/ArchiveRestorer.kt`, `data/ReceiptRepository.kt` (restore commit), `data/archive/ArchiveJobs.kt`, `ui/backup/*`, `ui/components/StatRows.kt`, `strings.xml`, `assets/archive/README.txt`.
- Tests: `ArchiveRestoreRepairTest` removed with the repair. Changed: `ArchiveRestoreMergeTest` (an existing receipt with a damaged or missing page stays untouched), `RestorePreviewCountsTest`, `ArchiveRoundTripTest`, `ArchiveFormatV1FixtureTest`, `ArchiveReadmeTest`, `BackupViewModelTest`, `BackupSurfaceTest`, `StatRowsTest` and the backup screenshots. Kept: reject, damage, failure, ZIP64, zip-slip and bomb tests.

**A2. New names.** "Backup" and "Back up" become "Export"; "Restore" of a backup file becomes "Import"; the capture bar's "Import" becomes "Photos".
- Kept: the trash's "Restore" (a receipt from the trash), the gallery-import question ("Combine into one receipt" / "Import as N receipts") and "Imported …" on a receipt (owner decisions, ③a).
- The empty list's hint stops saying "import": "Scan a paper receipt, or add a screenshot or photo from Photos." (coordinator wording; checked by the UX review).
- Only texts change; class and file names may stay. Tests: `HomeScreenTest` and every screenshot that shows these texts.

**A3. One ⋮ menu.** The top bar's labelled "Backup" button and trash icon are replaced by one ⋮ button (TalkBack "More options") with Export, Import and Trash. The Backup panel (bottom sheet) goes.
- Files: `ui/home/HomeScreen.kt`, `ui/components/AppBar.kt`, `ui/backup/BackupLaunchers.kt`, `ui/AppContent.kt`.
- Tests: `HomeScreenTest` (each entry opens its picker or the trash), `OverlayTapTest`, `TransitionTapTest`, `NavigationTest`, home screenshots light and dark and `FontScaleScreenshotTest`.

## B. Simplification proposals (owner decides each one)

"Do" = recommended; "Skip" = keep as it is. Technical details are in the appendix.

### Import and export

- **B1. Import starts right after you pick the file. Do.** You notice: no question with counts ("To add", "Space needed", "Receipts you deleted permanently after this backup will be added back") before the import; picking the file is the confirmation. Removes: the check pass, the question and its texts. Risk: an older file brings back receipts you deleted permanently after it was made, without a warning; you can move them to the trash again. A file that is not a backup, too new, damaged or too big for the free space is still refused before anything is added.
- **B2. A failed export says one thing. Do.** You notice: "Export not saved" with "Export again." (owner decision: a failed export says so and to export again); after Cancel the screen just closes. Removes: "Backup cancelled" and the four lines about the file ("deleted", "wasn't touched", "Delete X. It's incomplete.", unnamed). Risk: a rare unfinished file that could not be deleted is not named; import refuses it as damaged.
- **B3. Keep the check that reads the whole export back. Skip.** It is what makes "saved and checked" true.
- **B4. Keep the size test made before an export opens the file. Skip.** It protects an older backup file you chose to save over.
- **B5. Keep the special handling of broken characters in notes. Skip.** A few lines that keep such a receipt in the export.

### Save to gallery and share

- **B6. Save to gallery on the receipt screen. Do.** You notice: after Save, the receipt screen shows a spinner for the second or two the save takes, then "Saved to the Receipt Vault folder."; the screen cannot be left during that time. Removes: the app-wide save job, the message that follows you to the list, and the four buttons disabled during a save. Risk: none for your receipts; all pages still appear together or not at all.
- **B7. "Not enough space" without an amount when saving to the gallery. Do.** You notice: no "Free 12 MB, then try again." line. Removes: the free-space check before saving and the size read-back of each copy. Risk: none; a full phone is still reported.
- **B8. A missing page file no longer asks a question. Do.** You notice (only if a page file is lost, which practically never happens): Share and To gallery use the pages that can be read; with none, one message "No images to share." / "No images to save.". Removes: two partial-page questions. Risk: a missing page is left out without a warning; the receipt screen already shows "This page can't be shown".
- **B9. Keep the question before every save to the gallery. Skip.** It prevents a mis-tap next to Share.

### Database safety copy (before an app update changes the database)

- **B10. A simpler safety copy. Do.** Nothing visible. One copy per database upgrade, kept forever, checked by size after it is written to storage; if the copy fails, the app still does not open the database. Removes: numbering, skipping identical copies, keeping three, SHA-256 and the reopen check. Risk: a copy damaged without changing its size would not be noticed (storage reports write errors, so this is very unlikely).
- **B11. One problem screen instead of two. Do.** You notice only when something is badly wrong: "Receipts can't be opened" and the safety-copy failure become one screen with "Don't uninstall the app" and one line on what to do (free space, or install the newest build and report the code). Risk: none.

### Deletes and trash

- **B12. Keep the safeguards that finish a delete after a crash. Skip.** They make sure a permanently deleted receipt's images are really removed (hard constraint 6).
- **B13. Keep the guard against a phone clock that is behind. Skip.** It keeps the 30-day promise of the trash.
- **B14. Keep the pause of permanent deletes during an export. Skip.** Two lines; without it a purge at start-up could make an export fail.
- **B15. No "Already deleted permanently" message. Do.** You notice (very rarely): restoring a receipt from the trash that was deleted at that moment just makes it disappear. Risk: none.
- **B16. Shorter "Delete permanently?" question. Do.** You notice: "This can't be undone." under the title, instead of "This receipt and its 3 pages will be removed. This can't be undone."; the thumbnail stays. Removes: the page-count text and its "no pages" variant.

### Taps

- **B17. Double-tap protection only on dialogs. Do.** Nothing visible in normal use. Dialog buttons keep ignoring taps for 0.35 s after a dialog opens, and only the top screen takes taps (the fix of the bug you reported). Removes: the pause after every screen change, import/export step and trash-list change. Risk: a very fast double tap can press a button of the next screen; none of those buttons deletes anything without a dialog.

### Texts

- **B18. Keep "Deleting soon" and the export's "isn't encrypted" line. Skip.** Owner decisions.

### Not visible (code and docs)

- **B19. Do.** One shared SHA-256 function instead of three, one file copy-and-sync instead of two, one "Not enough space" and one "OK" text in the code.
- **B20. Do.** Import no longer replaces a leftover receipt folder that has no database entry after a byte check; it leaves the folder alone and counts that receipt as "Couldn't add". This removes one of the few places that delete files.
- **B21. Do.** Shorter docs: the archive rule repeated under ⑤–⑦ is stated once; `docs/DECISIONS.md` is condensed, keeping every "(owner decision)" and "(approved by the owner)" entry in substance; superseded entries are reduced to one line each. Plans of finished steps stay as they are.

## Commits (one PR)

| # | Content | Implementer |
|---|---|---|
| 1 | A1–A3 (import add-only, names, ⋮ menu) | opus xhigh for import; sonnet medium for names and menu |
| 2 | B1, B2, B20 (import and export outcomes) | opus xhigh |
| 3 | B6–B8 (gallery and share) | opus high (MediaStore clean-up guard) |
| 4 | B10, B11, B15 (safety copy, problem screen, trash) | opus xhigh |
| 5 | B16, B17 and the texts of B19 | sonnet medium |
| 6 | B19 code (duplicated code) | sonnet medium |
| 7 | B21 (docs), last | sonnet medium |

Only approved B items are implemented. Each commit runs `./gradlew assembleDebug testDebugUnitTest` and has every new or changed screenshot opened. Before the PR: an independent review (opus high) and a UX review (opus high).

## Manual test on device

1. Install the new APK over the current one. The list shows every receipt as before; open one with a note: pages and note are unchanged.
2. Tap ⋮: it shows Export, Import and Trash; Trash opens the trash.
3. Tap Photos in the capture bar and add one test photo: it becomes a new receipt.
4. ⋮ → Export, save the file: the result says it was saved and checked.
5. ⋮ → Import, pick that file: the result says "Added 0, already on this phone N", where N is every receipt including the trash.
6. Move the test receipt from step 3 to the trash and delete it permanently ("This can't be undone." if B16 is approved). Import the same file again: "Added 1, already on this phone N − 1", and the test receipt is back.
7. (If B6 is approved) On a receipt, To gallery → Save: a spinner, then "Saved to the Receipt Vault folder."; all its pages are in Photos.

## Appendix: technical notes for B

- **B1**: `ArchiveRestorer.check` and `RestorePreview` go; the index checks and the space check (`bytesNeeded` against free space, plus headroom) run at the start of the import, before anything is staged. States `RestoreChecking`/`RestoreReady` and the question go. Tests: `RestorePreviewCountsTest` removed with the preview; `ArchiveRestoreRejectTest` and `BackupSurfaceTest` changed.
- **B2**: `ExportResult.Failed` keeps `code` for the log and the problem code; `fileUntouched`/`fileDeleted`/`fileName` stay in the exporter (the rule "never delete a file the export never opened for writing unless it is empty" stays) but no longer choose a text. Tests: `ArchiveExportTest` keeps the file rules; `BackupSurfaceTest` changed.
- **B6–B7**: `GallerySaveJobs` and `GallerySaveOutcomeHost` go; the save runs in `ReceiptDetailViewModel`'s scope under a blocking progress dialog (Back ignored while it runs). `GallerySaver` keeps `IS_PENDING`, publishing in `NonCancellable`, ENOSPC detection and the delete guard (only this attempt's own items), so photos saved earlier can never be removed. Hard constraint 2 unchanged. Tests: `GallerySaveOutcomeHostTest` removed; `GallerySaverTest` keeps the pending, publish and delete-guard tests; `ReceiptSaveToGalleryTest` changed.
- **B8**: `SharePartialQuestion` and `SaveQuestion`'s partial form go. Tests: `ShareRequestTest`, `ReceiptShareTest` changed.
- **B10**: `DatabaseBackup` writes `db-backups/v<from>-to-v<to>/` (or `unknown-to-v<to>/`) through `.partial` plus an atomic rename, the main file and a non-empty WAL or journal, each synced and compared by size; an existing complete copy of the same name means no new copy (an upgrade that failed rolled back, so the file is unchanged; an older app cannot be installed over a newer one without an uninstall). Kept: `BACKUP_FAILED` blocks the open (hard constraint 8), the no-space reason, and no purge or interrupted-delete finishing in a start that needed a copy. Existing numbered copies are never touched. Tests: `DatabaseBackupTest` and `DatabaseBackupStartTest` changed (hash, reopen and pruning cases removed with their code; block-on-failure cases kept).
- **B11**: `DatabaseErrorScreen` and `DatabaseBackupFailedScreen` become one screen; the safety-copy text keeps no "update" in its title (owner decision). Tests: `DatabaseOpenFailureTest`, `MainActivityBackupTest` and their screenshots changed.
- **B15**: `RestoreResult.GONE` is handled like a finished restore without a message. Tests: `TrashViewModelTest` changed.
- **B17**: `TapGuardBox`, `LocalTapGuard` and the restart handle go; `Modifier.tapGuard` stays for dialogs and for blocking screens that are not on top. Tests: `DoubleTapTest` reduced to the dialog cases; `OverlayTapTest` and `TransitionTapTest` keep the top-screen cases.
- **B19**: one `sha256Hex` and one `copyAndSync` in `FileTrees`; strings `no_space_title` and `ok`. Tests unchanged.
- **B20**: the leftover rule in `ReceiptRepository.commitRestoredReceipt` is replaced by "a folder without a row: skip and count as failed". Tests: `ArchiveRestoreLeftoverTest` changed to assert the folder is untouched.
- Skipped: B3, B4, B5, B9, B12, B13, B14, B18 — each keeps a data-safety guard or an owner decision.
