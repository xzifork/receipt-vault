# Roadmap and acceptance criteria

Each step is one PR. Order: ① → ①b → ② → ③ → ③a → ③c → ④ → ④b → ⑤ → ⑥ → ⑦.

- **Plan mode**: steps marked "plan mode" start with a written plan in `docs/plans/`; nothing is implemented until the owner approves it (see CLAUDE.md, Orchestration).
- **Ticking**: a step is ticked (`[x]`) in its own PR, as the last commit before merging (see CLAUDE.md, Workflow).
- **Notes for later** under a step were collected while planning earlier steps. Notes starting with "Decided:" are owner or recorded decisions (see `docs/DECISIONS.md`); notes starting with "Input:" are inputs for that step's plan, which confirms or changes them.
- Rules that apply to every step (hard constraints, required checks) are in CLAUDE.md and are not repeated here.
- **Releases** (see `docs/DECISIONS.md`, "Versions and releases"): `0.1.0` once V0 is complete (after ④b), `0.2.0` after ⑤, `0.3.0` (V1) after ⑥ and ⑦, `1.0.0` when the owner trusts the app as the only copy of their receipts.
- Step ③b (Maestro E2E tests) was removed from the roadmap; it is kept as an idea in `docs/IDEAS.md`.

## Done

- [x] **① Skeleton** (PR #1)
  - Project builds; home screen shows the title "Receipts" at the top, "No receipts yet" in the center, and a "Scan" button in the bottom-right that shows a Toast when tapped
  - Follows system dark mode; requests no network permission
  - CI builds, tests and takes screenshots on push/PR, and uploads the APK and screenshots
- [x] **①b Fixed release-style signing key** (PR #2; moved before step ② by owner decision, while the app held no data)
  - A fixed signing key is stored in GitHub Secrets and used by CI, so new APKs update the installed app without uninstalling (uninstalling deletes all receipts)
  - Switching keys forces exactly one uninstall; that is why it happens before any real receipts exist
  - After this step the committed debug keystore is no longer used for CI APKs

## Next

- [x] **② Scan + save** (PR #3) — plan mode ([plans/step-2-scan-save.md](plans/step-2-scan-save.md))
  - Tapping scan opens the ML Kit document scanner with multi-page support; afterwards the receipt appears in the home list
  - Images are stored in `filesDir` and do not show up in the gallery; the capture time and the time the receipt was added are recorded
  - After killing and reopening the app the receipt is still there (Room persistence)
  - Cancelling the scan does not create an empty receipt
  - A "page" is one scanner page; the scanner never stitches. A long receipt photographed in several overlapping parts is stored as several pages, with no de-duplication
  - If the scanner is unavailable, a friendly message is shown: no crash, no receipt created
  - Before the first scan, a one-time hint explains that the first use needs a network connection so Google Play services can download the scanner module
  - If the database fails to open, the app shows a "do not uninstall; install the newest build or report the problem" screen instead of crashing
  - CI APKs carry `versionCode` = `github.run_number` and `versionName` = `"<semantic>-run<N>-<sha7>"` (the semantic part only changes on real releases); local builds default to `versionCode` 1

- [x] **③ Detail / notes / delete** (PR #4) — plan mode ([plans/step-3-detail-notes-delete.md](plans/step-3-detail-notes-delete.md))
  - Tapping a list item opens the detail screen; pages can be swiped and zoomed
  - Notes can be added and edited; the note is visible in the list after going back
  - Delete asks for confirmation; afterwards the receipt disappears from the list and its image files are deleted (verified by a test that the files no longer exist)
  - Decided: only whole receipts can be deleted; no single-page delete or page reordering in this step (owner decision).
  - Decided: `updated_at` is not added in ③; it is deferred to the first schema upgrade (then expected in ⑤, now ③c), backfilled from `added_at` (owner decision).

- [x] **③a Gallery import** (PR #5) — plan mode ([plans/step-3a-gallery-import.md](plans/step-3a-gallery-import.md))
  - One or more images can be imported from the gallery as one receipt (copied into `filesDir`, independent of the originals)
  - Decided: an imported receipt's `captured_at` is the photo's own capture time when available, otherwise the import time; `added_at` is always the import time (owner decision).
  - Decided: one picked image is imported directly; several picked images ask "Combine into one receipt" or "Import as N receipts" (one receipt per image, each all-or-nothing; when some fail, the app says how many were imported) (owner decision).
  - Decided: supported formats are JPEG, PNG, WebP and HEIC/HEIF; AVIF and everything else is rejected with a message naming the supported formats (owner decision).
  - Decided (resolves the input from ②): each page's extension comes from its own bytes (`jpg`, `png`, `webp`, `heic` in `ReceiptFiles.KNOWN_EXTENSIONS`; an extension is never removed once released), and every page, scanned or imported, passes the same header check.

- [x] **③c Trash** (PR #6) — plan mode ([plans/step-3c-trash.md](plans/step-3c-trash.md))
  - Deleting a receipt moves it to a trash instead of deleting it at once; from the trash it can be restored with all its pages, its note and its dates
  - Receipts in the trash are deleted permanently and automatically 30 days after they were moved there; the trash also offers "Delete permanently" for one receipt and "Empty trash", each after a confirmation
  - A receipt's image files are deleted when it leaves the trash permanently, not when it enters it (hard constraint 6), verified by a test that the files no longer exist
  - Receipts in the trash are not shown in the receipt list
  - The first schema upgrade (v1 → v2): a column recording when a receipt was moved to the trash, plus the deferred `updated_at`, with an explicit `Migration`, a migration test, and the copy of the database files to `filesDir/db-backups/` before Room upgrades them (hard constraint 8); installing the new build over the previous one keeps every receipt with all its values
  - Notes for later:
    - Decided: ③c comes right after ③a, before ④ (owner decision), because for a vault an irreversible accidental delete is the worst flaw; it brings the first schema upgrade (with the db-backups machinery) forward; ④'s archive format can include the trash from the start; and batch operations (see `docs/IDEAS.md`) wait for it.
    - Decided: trashed receipts are deleted permanently and automatically 30 days after they were moved to the trash, plus manual "Delete permanently" and "Empty trash" (owner decision).
    - Decided: moving a receipt to the trash asks for confirmation first (the question says it can be restored from the trash for 30 days); there is no Undo, and after confirming a short "Moved to trash" message is shown (owner decision).
    - Input (moved from `docs/IDEAS.md`): the plan settles the schema change (e.g. a `deleted_at` column) with a tested migration; hard constraint 6 (files are deleted when the receipt is finally deleted, not when it moves to the trash); whether ④'s export includes trashed receipts; how the list, search and OCR treat trashed receipts.

- [ ] **④ ZIP export / restore (SAF)** — plan mode
  - "Export" in the home list's ⋮ menu (next to "Trash") saves one ZIP (data JSON + all images) through the system file picker
  - "Restore" fully restores data and images from a chosen ZIP; restoring twice does not create duplicates
  - A corrupt or foreign ZIP shows a friendly message and does not damage existing data
  - Notes for later:
    - Input: the archive has a `format_version`; restore accepts all older versions.
    - Decided: the archive's `format_version` is versioned independently of the app version (owner decision).
    - Input: export contains every non-recomputable column (notes, manual values) and all original images.
    - Input: from ④ on, every later step that changes the schema also updates export/restore and ships a round-trip test (export, wipe, restore, compare all columns and file bytes).
    - Input: restore merges by `uuid`, never deletes local receipts, and never silently overwrites local manual values.
    - Input: the phone test must never require uninstalling.
    - Input: export only Room data (Google's datatransport library creates its own database).
    - Input: format: documented, versioned, plain JSON + original images, `uuid` identity, ISO-8601 timestamps with offsets, extracted and manual values kept separate, so future desktop viewers can read it (see `docs/IDEAS.md`).
    - Input: archive layout: `README.txt` (a plain-English description of the format and every field), `manifest.json` (`format_version`, `exported_at`, app version, counts), `receipts.json`, and the original images as `receipts/<uuid>/<n>.<ext>`; images are stored byte-for-byte without recompression.
    - Input: a backup reminder, for example "Last backup 12 days ago, 5 new receipts since"; its state is stored in preferences, not in Room.
    - Input: restore shows a result summary: how many receipts were added and how many were already present, and that merging by `uuid` also brings back receipts deleted after the backup was made.
    - Input: large archives: progress is shown; the export or restore continues in the background and with the screen off; ZIP64; the written archive is verified; the screen shows how much storage the app uses.
    - Decided: backups include receipts in the trash (owner decision). How they are exported and restored is proposed in ③c's plan (section 7) and confirmed here.
    - Decided: "Export" and "Restore" go into the list's ⋮ menu next to "Trash" (approved by the owner with the ③c plan).
    - Input (from ③c): `updated_at` and `deleted_at` are exported; a trashed receipt is exported with its images, and restore adds a missing one with the archive's `deleted_at` (back into the trash, keeping its original 30 days); one whose 30 days are over is not restored and is counted separately in the summary; restore never changes the trash state of a receipt that already exists on the phone (local wins). `pending-deletes/` and `db-backups/` are never exported. The round-trip test includes trashed receipts.
    - Decided (from ③a): for an imported receipt, `captured_at == added_at` means "no photo time was found"; export/restore must preserve both values exactly, so this stays true after a restore.
    - Input (from ③): `filesDir/pending-deletes/` is app-internal and never exported, and a receipt with a delete marker but no row is not exported. If restore re-creates a uuid that still has a marker, the start-up rule "row exists → remove the marker only" keeps the restored receipt; the plan must state this. Restore's file-and-row work takes `storageMutex`.

- [ ] **④b UI polish** — plan mode
  - All V0 screens get one consistent visual design (colors, typography, spacing, list layout, empty states, detail layout)
  - The theme (colors, typography, spacing, shared component styles) and the list row layout are settled now, with slots reserved for merchant, total and OCR status, so later steps add content without a redesign
  - List rows are easier to identify: a larger thumbnail cropped from the top of the receipt, a date-only main line, and month section headers
  - The empty list shows a hint (for example to scan or import a receipt)
  - Tapping a long note on the receipt screen expands it
  - Possibly short labels that tell Scan (paper receipts, automatic crop) from Import (screenshots and e-receipts, original kept, photo date) apart (see `docs/DECISIONS.md`, "Scanner")
  - Design options are shown to the owner as mockups before implementation
  - No new data features; light and dark screenshots updated for every screen
  - Notes for later:
    - Decided: ④b stays after ④ (owner decision).
    - Decided: once ④b is merged, V0 is complete and the first real release `0.1.0` is made: a git tag and a GitHub Release with the APK attached and short English notes (owner decision).
    - Input: how CI builds the release APK (for example its `versionName` without the run suffix) is settled when the first release is prepared.
    - Input (from ③c): the trash screen and the receipt screen's trashed mode get the common design; when the list is empty but the trash is not, the empty state could mention the trash; the ⋮ menu's look (its placement is owner-approved).

- [ ] **⑤ Background OCR + line reconstruction** — plan mode
  - After saving, WorkManager runs on-device OCR in the background without blocking the UI; works in airplane mode
  - Text blocks are rebuilt into lines by coordinates (text on the left and amount on the right end up on the same line)
  - The detail screen shows the recognized text; an OCR failure shows a status and offers "re-run OCR"
  - Notes for later:
    - Decided: use the bundled `com.google.mlkit:text-recognition` (Latin) only for now (English receipts first). Keep modules from blocking multi-language support later, but add no language parameters now. It depends on `play-services-mlkit-text-recognition` (a thin API layer), so verify the APK content (bundled model present) rather than artifact names.
    - Decided: `updated_at` (deferred from ③, backfilled from `added_at`) comes with the first schema upgrade, which is now ③c (owner decision).
    - Input: WorkManager adds `ACCESS_NETWORK_STATE`: remove it, and put no network constraints on OCR work.
    - Input: make the recognized text copyable so the owner can provide samples for ⑥.
    - Input (from ③a): imported photos are stored with their EXIF orientation tag, so OCR must apply EXIF orientation (`InputImage.fromFilePath` does).
    - Decided: overlapping pages of one long receipt can duplicate text lines; OCR and line reconstruction must tolerate this.
    - Input: schema changes also update export/restore with a round-trip test (see ④).
    - Decided: `0.2.0` is released after ⑤ (owner decision).
    - Input (from ③c): receipts in the trash are not queued for OCR; restoring one queues it if its OCR never ran; an OCR job for a receipt moved to the trash meanwhile may store its result, and one whose receipt was deleted permanently writes nothing (0 rows) and does not fail because of it.
    - Input (from ③c): ⑤'s schema upgrade is v2 → v3 and reuses ③c's safety copy in `filesDir/db-backups/` (nothing is deleted automatically in the start that upgrades); its migration test asserts that `deleted_at` is unchanged for every row, NULL included.

- [ ] **⑥ Merchant / date / total extraction** — plan mode
  - Rules extract merchant, transaction date and total, shown in the list and detail screen
  - Values can be corrected manually; manual values win and re-running OCR never overwrites them
  - The list is sorted by transaction date
  - All real OCR sample regression tests (`app/src/test/resources/receipts/`) pass
  - Notes for later:
    - Decided: English rules first. Keep modules from blocking multi-language support later, but add no language parameters now.
    - Input: do not start until a minimum sample set exists.
    - Input: the sample format must include the expected merchant/date/total; consider storing the raw ML Kit output with coordinates (JSON) so line rebuilding can be re-tested. Any change to the `*.txt` sample rule in CLAUDE.md needs owner approval.
    - Input: redact personal data (card digits, addresses, member numbers) from samples before committing.
    - Decided: overlapping pages of one long receipt can duplicate text lines; extraction must tolerate this (e.g. a total appearing twice).
    - Input: schema changes also update export/restore with a round-trip test (see ④).
    - Input: the list shows the same date it sorts by, with a visible mark when it falls back to the capture time.
    - Input: receipts on the same day are ordered deterministically by capture time.
    - Input: decide whether to store a currency before ⑥'s columns are frozen (ask the owner then).
    - Input: a "needs review" filter for receipts with missing or unconfirmed extracted values and for OCR failures.
    - Input (from ③c): like ⑤ for receipts in the trash; manual corrections set `updated_at`; a schema change's migration test asserts that `deleted_at` is unchanged for every row, NULL included.

- [ ] **⑦ FTS full-text search** — plan mode (schema change; the index must be rebuilt after a restore)
  - A search box on the home screen searches OCR text, merchant and notes; results update instantly
  - Search works for Latin-script (English) text. CJK and other languages are not part of this step (owner decision; see `docs/IDEAS.md`). Keep the design from blocking multi-language search later, but add no language parameters now
  - Notes for later:
    - Input: schema changes also update export/restore with a round-trip test (see ④).
    - Decided: `0.3.0` (V1) is released after ⑥ and ⑦ (owner decision).
    - Input (from ③c): search covers only receipts that are not in the trash; the migration test asserts that `deleted_at` is unchanged for every row, NULL included.
