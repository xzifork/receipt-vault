# Step ④f Simplify — plan

Done; superseded where `docs/DECISIONS.md` says otherwise.

Section A is decided by the owner (2026-12-05) and is implemented in this step. Section B lists the simplification proposals; the owner decided the visible ones one by one and left the code-only ones to the coordinator (2026-12-05). The plan is approved by the owner (2026-12-05). Each proposal was checked against the code on `feat/4e-page-fingerprints` (2026-12-05).

Rules for every change in ④f:
- No schema change and no backup format change: export keeps writing `format_version` 1; import reads every existing version with the frozen readers.
- Hard constraints 1–8 stay intact. Every product-scope feature and every "(owner decision)" stays.
- Every user-visible text follows the UI text rule (CLAUDE.md, Key facts); fewer states and texts are preferred.
- Tests are deleted only together with the code they test; behaviour that is kept keeps its tests.

## A. The owner's decisions (decided)

**A1. Import adds, never changes.** ⋮ → Import → pick a file: every receipt of the file that is not on the phone is added (pages, note, dates, trash state); every receipt already on the phone stays exactly as it is. No page repair, no "Different, phone's kept". One short result: "Added 12, already on this phone 40", plus "Couldn't add 2" when some failed.
- Details decided by the coordinator: receipts that were in the file's trash with their 30 days over are not added and not counted. Cancel stops after the current receipt and shows "Import cancelled" with "Added" for what was done and "Import the file again to add the rest." (owner decision, 2026-12-05); import the file again to add the rest (nothing is added twice).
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

## B. Simplification proposals (decided)

"Do" = implemented in ④f; "Skip" = stays as it is. Each item records who decided it. Technical details are in the appendix.

### Import and export

- **B1. Import starts right after you pick the file. Skip (owner decision, reversed 2026-12-05: a preview before import, against a mis-picked file).** Instead of step ④'s question with its rows, a short preview (content decided by the coordinator): after the file is picked, a progress dialog "Reading the file…" with Cancel while the app checks its index and the free space without writing anything, then "Import this file?" with "Exported 5 Dec 2026, 14:03" (the file's export date and time, in the phone's zone) and "Adds 12 receipts. 40 are already on this phone." (counted like the import's result), and Cancel / Import. When nothing would be added: "Nothing to import", the date line, "All 52 receipts are already on this phone." and OK. A file the import would refuse shows its refusal instead of the preview. No warning about receipts deleted permanently, no space numbers. Import keeps every check of its own (A1 unchanged).
- **B2. A failed export says one thing. Do (owner decision).** You notice: "Export failed" with "Export again." (owner decision: a failed export says so and to export again; titled "Export failed" since the export and import screens mirror each other, owner decision 2026-12-05); after Cancel "Export cancelled" alone with OK (owner decision, 2026-12-05, replacing "the screen just closes"). Removes: "Backup cancelled" and the four lines about the file ("deleted", "wasn't touched", "Delete X. It's incomplete.", unnamed). Risk: a rare unfinished file that could not be deleted is not named; import refuses it as damaged when it was cut off, while a complete one (its delete failed after a Cancel during the read-back check) imports normally.
- **B3. Keep the check that reads the whole export back. Skip (owner decision).** It is what makes "Export finished" (formerly "saved and checked") true.
- **B4. Keep the size test made before an export opens the file. Skip (owner decision).** It protects an older backup file you chose to save over.
- **B5. Keep the special handling of broken characters in notes. Skip (owner decision).** A few lines that keep such a receipt in the export.

### Save to gallery and share

- **B6. Save to gallery on the receipt screen. Do (owner decision).** You notice: after Save, the receipt screen shows a spinner for the second or two the save takes, then "Saved to the Receipt Vault folder."; the screen cannot be left during that time. Removes: the app-wide save job, the message that follows you to the list, and the four buttons disabled during a save. Risk: none for your receipts; all pages still appear together or not at all.
- **B7. "Not enough space" without an amount when saving to the gallery. Skip (owner decision).** You notice: no "Free 12 MB, then try again." line. Removes: the free-space check before saving and the size read-back of each copy. Risk: none; a full phone is still reported.
- **B8. A missing page file no longer asks a question. Do (owner decision).** You notice (only if a page file is lost, which practically never happens): Share and To gallery use the pages that can be read; with none, one message "No images to share." / "No images to save.". Removes: two partial-page questions. Risk: a missing page is left out without a warning; the receipt screen already shows "This page can't be shown".
- **B9. Keep the question before every save to the gallery. Skip (owner decision).** It prevents a mis-tap next to Share.

### Database safety copy (before an app update changes the database)

- **B10. A simpler safety copy. Skip (owner decision).** Nothing visible. One copy per database upgrade, kept forever, checked by size after it is written to storage; if the copy fails, the app still does not open the database. Removes: numbering, skipping identical copies, keeping three, SHA-256 and the reopen check. Risk: a copy damaged without changing its size would not be noticed (storage reports write errors, so this is very unlikely).
- **B11. One problem screen instead of two. Do (owner decision).** You notice only when something is badly wrong: "Receipts can't be opened" and the safety-copy failure become one screen with "Don't uninstall the app" and one line on what to do (free space, or install the newest build and report the code). Risk: none.

### Deletes and trash

- **B12. Keep the safeguards that finish a delete after a crash. Skip (owner decision).** They make sure a permanently deleted receipt's images are really removed (hard constraint 6).
- **B13. Remove the guard against a phone clock that is behind. Do (owner decision: a clock set back is the user's own doing).** Moving a receipt to the trash records the phone's current time. Risk accepted: a receipt moved to the trash while the clock is behind can be deleted permanently sooner than 30 days later.
- **B14. Keep the pause of permanent deletes during an export. Skip (owner decision).** Two lines; without it a purge at start-up could make an export fail.
- **B15. No "Already deleted permanently" message. Do (coordinator; the trash is purged only at app start, so this happens only when a receipt is restored while that purge runs).** You notice (very rarely): restoring a receipt from the trash that was deleted at that moment just makes it disappear. Risk: none.
- **B16. Shorter "Delete permanently?" question. Skip (owner decision).** You notice: "This can't be undone." under the title, instead of "This receipt and its 3 pages will be removed. This can't be undone."; the thumbnail stays. Removes: the page-count text and its "no pages" variant.

### Taps

- **B17. Double-tap protection only on dialogs. Do (coordinator).** Nothing visible in normal use. Dialog buttons keep ignoring taps for 0.35 s after a dialog opens, and only the top screen takes taps (the fix of the bug you reported). Removes: the pause after every screen change, import/export step and trash-list change. Risk: a very fast double tap can press a button of the next screen; none of those buttons deletes anything without a dialog.

### Texts

- **B18. Keep "Deleting soon" and the export's "isn't encrypted" line. Skip (owner decision).** Owner decisions.

### Not visible (code and docs)

- **B19. Do (owner decision).** One shared SHA-256 function instead of three, one file copy-and-sync instead of two, one "Not enough space" and one "OK" text in the code.
- **B20. Skip (coordinator).** Import keeps replacing a leftover receipt folder without a database entry when every file in it is byte-identical to the receipt being added; without it, a receipt whose import was interrupted between its files and its row could never be added again.
- **B21. Do (owner decision).** Shorter docs: the archive rule repeated under ⑤–⑦ is stated once; `docs/DECISIONS.md` is condensed, keeping every "(owner decision)" and "(approved by the owner)" entry in substance; superseded entries are reduced to one line each. Plans of finished steps stay as they are.

## Commits (one PR)

| # | Content | Implementer |
|---|---|---|
| 1 | A1–A3 (import add-only, names, ⋮ menu) | opus xhigh for import; sonnet medium for names and menu |
| 2 | B1, B2 (import and export outcomes) | opus xhigh |
| 3 | B6, B8 (gallery and share) | opus high (MediaStore clean-up guard) |
| 4 | B11, B13, B15 (problem screen, trash) | opus xhigh |
| 5 | B17 and the texts of B19 | sonnet medium |
| 6 | B19 code (duplicated code) | sonnet medium |
| 7 | B21 (docs), last | sonnet medium |

Only approved B items are implemented. Each commit runs `./gradlew assembleDebug testDebugUnitTest` and has every new or changed screenshot opened. Before the PR: an independent review (opus high) and a UX review (opus high).

## Manual test on device

1. Install the new APK over the current one. The list shows every receipt as before; open one with a note: pages and note are unchanged.
2. Tap ⋮: it shows Export, Import and Trash; Trash opens the trash.
3. Tap Photos in the capture bar and add one test photo: it becomes a new receipt.
4. ⋮ → Export, save the file: "Export finished".
5. ⋮ → Import, pick that file: "Nothing to import", "Exported" with today's date and the export's time, and "All N receipts are already on this phone.", where N is every receipt including the trash; OK closes it.
6. Move the test receipt from step 3 to the trash and delete it permanently. ⋮ → Import, pick the same file: "Import this file?" with today's date and time and "Adds 1 receipt. N − 1 are already on this phone."; tap Import: "Import finished" with "Added 1" and "Already on this phone N − 1", and the test receipt is back.
7. On a receipt, To gallery → Save: a spinner, then "Saved to the Receipt Vault folder."; all its pages are in Photos.

## Appendix: technical notes for B

- **B1** (reversed 2026-12-05): `ArchiveRestorer.check` returns a smaller `RestorePreview` (export time, to add, already here) after the index and space checks, writing nothing; `ArchiveJobs` has `RestoreChecking` (shown as a `ProgressDialog` with Cancel) and `RestoreReady` again, and the import starts only from Import on the preview. Nothing of A1 comes back (no repair, no differing count, one result kind plus "Import cancelled"). Tests: `RestorePreviewCountsTest` (counts match the import's result), `ArchiveRestoreRejectTest` (refused by the preview's check too), `ArchiveJobsTest`, `BackupViewModelTest`, `BackupSurfaceTest`, `MainActivityBackupTest` and screenshots light, dark and 200 %.
- **B2**: `ExportResult.Failed` keeps `code` for the log and the problem code; `fileUntouched`/`fileDeleted`/`fileName` stay in the exporter (the rule "never delete a file the export never opened for writing unless it is empty" stays) but no longer choose a text. Tests: `ArchiveExportTest` keeps the file rules; `BackupSurfaceTest` changed.
- **B6**: `GallerySaveJobs` and `GallerySaveOutcomeHost` go; the save runs in `ReceiptDetailViewModel`'s scope under a blocking progress dialog (Back ignored while it runs). `GallerySaver` keeps `IS_PENDING`, publishing in `NonCancellable`, ENOSPC detection, the free-space check, the size read-back (B7 skipped) and the delete guard (only this attempt's own items), so photos saved earlier can never be removed. Hard constraint 2 unchanged. Tests: `GallerySaveOutcomeHostTest` removed; `GallerySaverTest` keeps the pending, publish and delete-guard tests; `ReceiptSaveToGalleryTest` changed.
- **B8**: `SharePartialQuestion` and `SaveQuestion`'s partial form go. Tests: `ShareRequestTest`, `ReceiptShareTest` changed.
- **B11**: `DatabaseErrorScreen` and `DatabaseBackupFailedScreen` become one screen; the safety-copy text keeps no "update" in its title (owner decision). Tests: `DatabaseOpenFailureTest`, `MainActivityBackupTest` and their screenshots changed.
- **B13**: `ReceiptDao.moveToTrash` sets `deleted_at` to the given time, with no floor from the table. Future times from an import stay as they are (DECISIONS.md, owner decision). Tests: the floor cases in the trash tests are removed with it.
- **B15**: `RestoreResult.GONE` is handled like a finished restore without a message. Tests: `TrashViewModelTest` changed.
- **B17**: `TapGuardBox`, `LocalTapGuard` and the restart handle go; `Modifier.tapGuard` stays for dialogs and for blocking screens that are not on top. Tests: `DoubleTapTest` reduced to the dialog cases; `OverlayTapTest` and `TransitionTapTest` keep the top-screen cases.
- **B19**: one `sha256Hex` and one `copyAndSync` in `FileTrees`; strings `no_space_title` and `ok`. Tests unchanged.
- Skipped: B3, B4, B5, B7, B9, B10, B12, B14, B16, B18, B20.
