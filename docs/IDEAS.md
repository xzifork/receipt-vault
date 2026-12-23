# Ideas and TODO

Nothing here is decided. Entries are the owner's ideas. Do not implement any of it.

## Multi-language support

- Receipts in languages other than English: OCR models, extraction rules and search (including CJK search, moved here from step ⑦). More languages than CJK may be needed later.
- Chinese is the first additional language to implement when multi-language work starts.

## Standard build without Google Play services (for step ⑥; not decided)

- When the standard build finds no Google Play services, its text recognition can never run; where ⑥ shows recognition results, say so and point to the build without Google Play services. The scanner needs Google Play services in both builds, so the scanner message keeps pointing to Photos.

## Stitching long receipts (not decided)

- Stitch overlapping parts of a long receipt into one image. Today a long receipt photographed in several overlapping parts is stored as several pages, with no de-duplication.

## Batch operations on the list (not decided)

- Long-press a receipt to enter multi-select, then act on the selection: move to trash (with a confirmation naming the receipt and page counts, as for one receipt); later maybe: merge into one receipt or re-run OCR.
- Owner preference: only after the trash feature exists. The trash exists since step ③c (the former "Trash / undo delete" idea became that step), so this idea can now be considered; moving receipts to the trash from the list (by multi-select or by a swipe) is not part of ③c.
- Owner preference: swipe-to-delete was not wanted while delete was permanent. Since ③c a delete from the list would only move a receipt to the trash, but a swipe is still not planned; it needs the owner's decision like the rest of this idea.
- Export selected receipts: not part of ④ (owner decision, 2026-11-29). It would need a mark for a partial backup in a later archive `format_version`.

## Duplicate import warning (not decided)

- Warn when an imported image is already stored in the app, using a content hash per page. Step ④e, which would have stored a per-page fingerprint (SHA-256), was cancelled (2026-12-05), so this would need its own hash.

## Maestro end-to-end tests (removed from the roadmap; not decided)

- Formerly step ③b: Maestro tests on an emulator in GitHub Actions that bypass the document scanner by driving the real gallery import with test images pushed to the emulator's gallery (no hidden injection hook, because the CI APK is the owner's install), covering import → save → list → detail → delete.
- Removed on 2026-11-27: Robolectric activity-level tests already cover these flows, the real scanner, the real photo picker and the look on a real phone cannot be covered by an emulator anyway, and emulator CI is slow and flaky while a green CI gates every merge. Revisit after V1 if manual testing on the phone becomes a burden.
- Notes kept from ③a, should it ever be planned: use an emulator image with the system photo picker; test images need known (or no) EXIF dates, because imported receipts are placed by photo date; selecting several images shows the "Combine / Import as N" question, which the flow must answer.

## Very long images (not decided)

- Tiled decoding so very long images (e.g. a long scrolling screenshot of a digital receipt) stay readable when zoomed. Today the viewer decodes at most 4096 px on the long side, so such images are blurry when zoomed (accepted limitation in ③/③a, approved by the owner).

## Flexible grouping on import (not decided)

- Choosing which of several picked images form which receipt. Today: one image is imported directly; several images are either combined into one receipt or imported as one receipt each.

## Backup reminder (not planned)

- A reminder to back up, for example "Last export 12 days ago, 5 receipts added since", formerly an input for step ④. Not planned (owner decision, 2026-11-29): there is no push to back up, so ④ shows no reminder and stores no last-export state.

## Encrypted backups (not decided)

- A password-protected backup archive. ④'s archive is not encrypted: anyone with the file can read every receipt and note, and the app says so when an export finishes.

## Incomplete export file (not decided)

- When an export fails after the file was created, the app asks the user to delete `receipt-vault-backup-….zip` but does not say which folder it is in, and the incomplete file is named like a good backup, so it could be picked during a later restore. Restore already refuses a damaged file.

## Overwriting an earlier backup (not decided)

- When the user chooses to save an export over an earlier backup file and the export fails after it started writing, the earlier backup is lost (Android's save screen asks before replacing it). Fully safe would mean writing a new file and replacing the old one only after success, which Android's file picker cannot do reliably.

## Jumping to an older month (not decided)

- The list can only be scrolled; with hundreds of receipts, reaching last year takes many flings, more so at a large font size.

## Desktop access (not decided)

Ways to view receipts on a computer:

1. A static web viewer for exported archives (relies on step ④'s documented archive format: every field is described in the archive's own `README.txt`, from `app/src/main/assets/archive/README.txt`).
2. Automatic export to a synced folder. It would need a persistable folder grant (step ④ takes none) and scheduled work (④ runs only while the app is open).
3. A self-hosted Docker server paired with the phone via QR code, LAN by default.

Option 3 needs network access, which would require lifting the no-network rule (`docs/CONSTRAINTS.md`) at that time.

## Transaction date and list order (not decided; for step ⑥'s plan)

- Capture time (`captured_at`) and transaction date (`transaction_date`) as separate fields, the list sorted by transaction date.
- When a receipt has no transaction date, fall back to the time it entered the app (`added_at`) instead of its capture time (`captured_at`), so a receipt just added appears at the top, because that is what the owner intuitively expects: this is a receipt vault, not a photo gallery. The photo's own metadata (`captured_at`, the original file with its EXIF) stays stored as before.

## Reusing a corrected shop name (not decided)

- The owner's version: names the user typed are added to the app's list of known shop names and matched just as strictly. The owner left it out of step ⑥. In a test with 642 names on 872 public receipt photos, only general words ("Restaurant", "Sales receipt") matched wrongly.

## Default currency symbol (not decided)

- The user can set a default currency symbol, for receipts on which the currency cannot be seen.

## Storing manual corrections (not decided; for step ⑥'s plan)

- Extracted values and manual corrections stored separately (e.g. `extracted_total` and `manual_total`); manual values win when displaying; re-running OCR only overwrites extracted values, never manual ones.

## Real OCR samples for extraction tests (not decided; for step ⑥'s plan)

- Extraction rules regression-tested against real OCR text samples the owner provides (`app/src/test/resources/receipts/*.txt`), all samples passing after any rule change.

## Re-running OCR (not decided; for step ⑥'s plan)

- Re-run text recognition (OCR) on any saved receipt, beyond "Read again" after a failed reading.

## Page editing and version history (not decided)

- Formerly step ④d, removed from the roadmap on 2026-12-02: add, delete and reorder the pages of a saved receipt.
- A full version history, so any edit can be rolled back.
- Open question: once pages can be added to a saved receipt, a receipt can mix scanned and imported pages added at different times; how should the receipt screen show source and times (for example per page)? Today both are receipt-level.
- Constraint should it ever be planned: a page file never changes for its page id (an edited or replaced page gets a new id), because ④'s leftover rule depends on it (the repair rule was removed with the add-only import, 2026-12-05).

## Let AI assistants work with the receipts (not decided)

- The owner's idea: ask an assistant app (such as the Claude app) in natural language to export receipts for analysis. Revisit after V1 (⑦).
- Two ways: (a) Android AppFunctions: the app declares functions that an on-device assistant can call. As of 2026 it is an experimental preview, so not usable under the stable-releases-only rule; Gemini is the shown caller, and no source was found on whether the Claude Android app can call AppFunctions. (b) After ⑥ extracts merchant, date and total, export a CSV or JSON summary and share it through the share sheet to any AI app.
- Either way the data goes to an outside AI app, which may send it to its cloud, so the owner decides the scope then.

## Automatic updates (not decided)

- The app checks whether a new version exists and, if so, shows an update button, the way apps usually do it.

## Scanning without Google services (not decided)

- Phones without Google Play services (most phones sold in mainland China) cannot use the document scanner. A scanner of the app's own (camera, edge detection, crop and deskew, several pages) would work on every phone; the open-source app FairScan (GPL-3.0-only) does this.

## Lasting rules and implementation notes in CONSTRAINTS (not decided)

- `docs/CONSTRAINTS.md` mixes lasting rules with temporary implementation notes; tell them apart and sort them out later.
