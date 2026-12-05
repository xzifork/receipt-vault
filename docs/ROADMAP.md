# Roadmap and acceptance criteria

Each step is one PR. Order: ① → ①b → ② → ③ → ③a → ③c → ④ → License → ④b → ④c → ④f → ⑤ → ⑥ → ⑦ (owner decision, 2026-11-29; step ④d was removed and ④e added, owner decision, 2026-12-02; `0.1.0` is released after ④e; step ④f was added after ④e, and `0.1.0` is released after ④f, owner decision, 2026-12-04; step ④e was removed (cancelled), owner decision, 2026-12-05).

- **Plan mode**: steps marked "plan mode" start with a written plan in `docs/plans/`; nothing is implemented until the owner approves it (see CLAUDE.md, Orchestration).
- **Ticking**: a step is ticked (`[x]`) in its own PR, as the last commit before merging (see CLAUDE.md, Workflow).
- **Notes for later** under a step hold only approved content (see CLAUDE.md, Workflow). "Decided:" notes are owner or recorded decisions (see `docs/DECISIONS.md`); "Constraint:" notes are facts or constraints that follow from the merged code, a hard constraint, an owner decision or an approved plan, and that step's plan must honor them; "Open:" notes name a question that step's plan must settle. Under steps that are done, unlabelled notes record what the approved plan settled and the merged code does.
- Rules that apply to every step (hard constraints, required checks) are in CLAUDE.md and are not repeated here.
- **Releases** (see `docs/DECISIONS.md`, "Versions and releases"): `0.1.0` once V0 is complete (after ④f: backup, UI polish, sharing, Save to gallery and simplification; owner decision, 2026-12-04, earlier planned after ④e, and before that after ④d; ④e was cancelled, owner decision, 2026-12-05). After that, releases are made whenever the owner wants one, and SemVer decides which digit a release bumps (minor for features, patch for fixes); one release can hold several steps (owner decision, 2026-12-05, superseding "`0.2.0` once V1 is complete, after ⑦"). `1.0.0` is declared once an export → import round trip has been verified on the phone without reinstalling, export/import has survived at least one schema migration, and the app has been in real use for a while, and the owner trusts the app as the only copy of their receipts. Settled when `0.1.0` was prepared (owner decisions, 2026-12-05): releases are built by their own workflow (`release.yml`) from a pushed tag `v<version>`, from the `release` build type with the fixed CI key, and published as a GitHub Release with `ReceiptVault-<version>.apk` and the notes in `docs/release-notes/<version>.md`; the release `versionName` is the tag's version and its `versionCode` is kept in the repository and raised by 1 for each release by a script; regular CI only checks that the release build compiles; debug builds are a separate app (`com.receiptvault.app.debug`, "Receipt Vault Debug", `versionName` `run<N>-<sha7>`).
- Step ④e (Page fingerprints) was removed from the roadmap (cancelled, owner decision, 2026-12-05; see `docs/DECISIONS.md`, "Roadmap"): no per-page hash is stored.
- Step ③b (Maestro E2E tests) was removed from the roadmap; it is kept as an idea in `docs/IDEAS.md`.
- Step ④d (Pages and version history) was removed from the roadmap (owner decision, 2026-12-02; see `docs/DECISIONS.md`, "Roadmap"); page editing and version history are kept as an idea in `docs/IDEAS.md`. Step ④e (Page fingerprints) was added in its place.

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
  - CI APKs carry `versionCode` = `github.run_number` and `versionName` = `"<semantic>-run<N>-<sha7>"` (the semantic part only changes on real releases); local builds default to `versionCode` 1 (superseded 2026-12-05: CI APKs are the debug app with `versionName` `run<N>-<sha7>`, and releases have their own version; see `docs/DECISIONS.md`, "Versions and releases")

- [x] **③ Detail / notes / delete** (PR #4) — plan mode ([plans/step-3-detail-notes-delete.md](plans/step-3-detail-notes-delete.md))
  - Tapping a list item opens the detail screen; pages can be swiped and zoomed
  - Notes can be added and edited; the note is visible in the list after going back
  - Delete asks for confirmation; afterwards the receipt disappears from the list and its image files are deleted (verified by a test that the files no longer exist)
  - Decided: only whole receipts can be deleted; no single-page delete or page reordering in this step (owner decision). Updated on 2026-12-02: the plan to supersede this in ④d (owner decision, 2026-11-29) was dropped with ④d, so this rule stands again.
  - Decided: `updated_at` is not added in ③; it is deferred to the first schema upgrade (then expected in ⑤, now ③c), backfilled from `added_at` (approved by the owner; ③ plan Q1).

- [x] **③a Gallery import** (PR #5) — plan mode ([plans/step-3a-gallery-import.md](plans/step-3a-gallery-import.md))
  - One or more images can be imported from the gallery as one receipt (copied into `filesDir`, independent of the originals)
  - Decided: an imported receipt's `captured_at` is the photo's own capture time when available, otherwise the import time; `added_at` is always the import time (owner decision).
  - Decided: one picked image is imported directly; several picked images ask "Combine into one receipt" or "Import as N receipts" (one receipt per image, each all-or-nothing; when some fail, the app says how many were imported) (owner decision).
  - Decided: supported formats are JPEG, PNG, WebP and HEIC/HEIF; AVIF and everything else is rejected with a message naming the supported formats (owner decision).
  - Decided: each page's extension comes from its own bytes (`jpg`, `png`, `webp`, `heic` in `ReceiptFiles.KNOWN_EXTENSIONS`; an extension is never removed once released), and every page, scanned or imported, passes the same header check.

- [x] **③c Trash** (PR #6) — plan mode ([plans/step-3c-trash.md](plans/step-3c-trash.md))
  - Deleting a receipt moves it to a trash instead of deleting it at once; from the trash it can be restored with all its pages, its note and its dates
  - Receipts in the trash are deleted permanently and automatically 30 days after they were moved there; the trash also offers "Delete permanently" for one receipt and "Empty trash", each after a confirmation
  - A receipt's image files are deleted when it leaves the trash permanently, not when it enters it (hard constraint 6), verified by a test that the files no longer exist
  - Receipts in the trash are not shown in the receipt list
  - The first schema upgrade (v1 → v2): a column recording when a receipt was moved to the trash, plus the deferred `updated_at`, with an explicit `Migration`, a migration test, and the copy of the database files to `filesDir/db-backups/` before Room upgrades them (hard constraint 8); installing the new build over the previous one keeps every receipt with all its values
  - Notes for later:
    - Decided: ③c comes right after ③a, before ④ (owner decision), because for a vault an irreversible accidental delete is the worst flaw; it brings the first schema upgrade (with the db-backups machinery) forward; ④'s archive format can include the trash from the start; and batch operations (see `docs/IDEAS.md`) wait for it.
    - Decided: trashed receipts are deleted permanently and automatically 30 days after they were moved to the trash, plus manual "Delete permanently" and "Empty trash" (owner decision).
    - Decided: moving a receipt to the trash asks for confirmation first (the question says it can be restored from the trash for 30 days); there is no Undo, and after confirming a short "Moved to trash" message is shown (approved by the owner; ③c plan Q1).

- [x] **④ ZIP export / restore (SAF)** (PR #7) — plan mode ([plans/step-4-zip-export-restore.md](plans/step-4-zip-export-restore.md))
  - "Export" in the home list's ⋮ menu (next to "Trash") saves one ZIP (data JSON + all images) through the system file picker
  - "Restore" fully restores data and images from a chosen ZIP; restoring twice does not create duplicates
  - A corrupt or foreign ZIP shows a friendly message and does not damage existing data
  - Notes for later:
    - The archive has a `format_version`; restore accepts all older versions.
    - Decided: the archive's `format_version` is versioned independently of the app version (owner decision).
    - The export contains every Room column except local row ids, and all original images.
    - From ④ on, every later step that changes the schema also updates export/restore and its round-trip test (hard constraint 8).
    - Restore merges by `uuid` and never deletes local receipts; the phone wins for every value of a receipt that already exists (see the owner decisions below).
    - The phone test never requires uninstalling (uninstalling deletes all receipts).
    - Only Room data is exported, read through Room (Google's datatransport library creates its own database, which is not exported).
    - Format: documented, versioned, plain JSON + original images, `uuid` identity, ISO-8601 timestamps with offsets, and extracted and manual values kept in separate fields once they exist, so future desktop viewers can read it (see `docs/IDEAS.md`).
    - Archive layout: `README.txt` (a plain-English description of the format and every field), `manifest.json` (`format_version`, `exported_at`, app version, counts), `receipts.json`, and the original images as `receipts/<uuid>/<n>.<ext>` (`<n>` is the 1-based page number); images are stored byte-for-byte without recompression.
    - Not planned (owner decision, 2026-11-29): a backup reminder such as "Last backup 12 days ago, 5 new receipts since". ④ has no reminder and stores no last-export state; the idea is kept in `docs/IDEAS.md` as not planned.
    - Restore shows a result summary: how many receipts were added, were already present, had pages repaired, differ from the backup, were deleted by the 30-day rule or could not be restored; its question before restoring says that merging by `uuid` can bring back receipts deleted after the backup was made. Superseded by ④f's add-only import and its one short result (owner decision, 2026-12-05).
    - Large archives: progress is shown; ZIP64; the written archive is verified. A job runs while the app is open and keeps the screen on; leaving the app may stop it safely (no foreground service, no wake lock, no new permission) (approved by the owner, plan Q3 b, 2026-11-29). Sizes are shown in the progress dialogs, the export's result and the restore question (space needed and free); there is no standing storage display. Superseded by B1: import has no question (owner decision, 2026-12-05); reversed the same day: a short preview with the export date and two counts, without sizes (owner decision, 2026-12-05; see ④f).
    - Decided: backups include receipts in the trash (approved by the owner; ③c plan Q2). How they are exported and restored is proposed in ③c's plan (section 7) and confirmed here.
    - Decided: "Export" and "Restore" go into the list's ⋮ menu next to "Trash" (approved by the owner with the ③c plan).
    - From ③c: `updated_at` and `deleted_at` are exported; a trashed receipt is exported with its images, and restore adds a missing one with the archive's `deleted_at` (back into the trash, keeping its original 30 days); one whose 30 days are over is not restored and is counted separately in the summary; restore never changes the trash state of a receipt that already exists on the phone (local wins). `pending-deletes/` and `db-backups/` are never exported. The round-trip test includes trashed receipts.
    - Decided (from ③a): for an imported receipt, `captured_at == added_at` means "no photo time was found"; export/restore must preserve both values exactly, so this stays true after a restore.
    - From ③: `filesDir/pending-deletes/` is app-internal and never exported, and a receipt with a delete marker but no row is not exported. If restore re-creates a uuid that still has a marker, the start-up rule "row exists → remove the marker only" keeps the restored receipt. Restore's file-and-row work takes `storageMutex`.
    - Decided: there is no push to back up (no reminder); anything that simply helps the owner while exporting or restoring is welcome (owner decision, 2026-11-29).
    - Decided: a partly damaged backup adds every receipt whose images are all intact and counts the others (approved by the owner; plan Q2 a).
    - Decided: saving an export over an existing file is allowed (Android's save screen confirms it); a failed export says the backup was not saved and to export again (owner decision).
    - Decided: times in the future are restored as they are; the trash-time floor then keeps receipts moved to the trash later for longer than 30 days, which is accepted as the safe direction (owner decision). Superseded by B13 (owner decision, 2026-12-05).
    - Decided: a receipt is identified by its `uuid`, a page by its receipt's `uuid` plus its page id (the random part of its file name, now exported); SHA-256 only checks bytes and is never an identity (owner decision).
    - Decided: restore repairs a page of a receipt on the phone (same `uuid` and page id) whose file is missing or whose SHA-256 differs from the backup's, using the backup's copy when that copy matches its recorded SHA-256; no quarantine folder; the summary says how many pages were repaired; nothing else of an existing receipt changes (owner decision). Superseded: import repairs no pages (owner decision, 2026-12-05; see ④f).
    - Decided: when a receipt differs between the phone and the backup (note, trash state), the phone wins and the summary says how many differ (owner decision). Updated on 2026-12-02: the earlier plan that restore would add the backup's state as an older version once a version history exists was dropped with ④d; this rule stands. Superseded: import leaves every receipt already on the phone unchanged and does not compare or report differences (owner decision, 2026-12-05; see ④f).
    - Decided: exporting selected receipts is not part of ④; it is an idea next to multi-select (owner decision).
    - Decided: known gap: a page's SHA-256 is not stored when it is saved, so a page damaged on the phone before an export is exported with a freshly computed hash; the export only notices a page file that is missing, empty or cannot be read (it never decodes images), so damage that leaves the file readable is not noticed (owner decision). Updated on 2026-12-02: ④d, which was to close it, was removed; the gap and ④'s residual repair risk (plan section 5.6) are closed by ④e instead (owner decision). Updated on 2026-12-05: closed by nothing; the gap is accepted, because ④e was cancelled and import no longer repairs pages, so the residual repair risk is gone (owner decision, 2026-12-05).

- [x] **License** (PR #9)
  - The repository is licensed GPL-3.0-or-later, with the FSF-template additional permission under GPLv3 section 7 that allows combining the app with the ML Kit / Google Play services libraries (owner decision, 2026-11-29)
  - Every dependency's license is checked for GPLv3 compatibility, and the result is recorded in `docs/DECISIONS.md`
  - CLAUDE.md's "no license yet" line is updated in this PR

- [x] **④b UI polish** (PR #10) — plan mode ([plans/step-4b-ui-polish.md](plans/step-4b-ui-polish.md), approved 2026-11-30)
  - All V0 screens get one consistent visual design (colors, typography, spacing, list layout, empty states, detail layout)
  - The theme (colors, typography, spacing, shared component styles) and the list row layout are settled now, with slots reserved for merchant, total and OCR status, so later steps add content without a redesign
  - List rows are easier to identify: a larger thumbnail cropped from the top of the receipt, a date-only main line, and month section headers
  - The empty list shows a hint (for example to scan or import a receipt)
  - Tapping a long note on the receipt screen expands it
  - Possibly short labels that tell Scan (paper receipts, automatic crop) from Import (screenshots and e-receipts, original kept, photo date) apart (see `docs/DECISIONS.md`, "Scanner")
  - Design options are shown to the owner as mockups before implementation
  - No new data features; light and dark screenshots updated for every screen
  - Notes for later:
    - As implemented: the "Within Reach" design with fixed theme tokens and the system font; month headers, day stubs and top-cropped 80 × 106 dp thumbnails instead of a date-only line; Import/Scan in a bottom capture bar; a labelled "Backup" panel and a trash icon instead of the ⋮ menu; an info strip on the receipt screen that expands the note; one full-screen job surface for backup and restore; no empty merchant/total/OCR slots and no Scan/Import sub-labels in V0 (see `docs/DECISIONS.md`).
    - As implemented: function changes F1–F4 ("New" marks, "Discard changes?", blocking dialogs for missing system screens, restore question counts that add up); no schema or archive change. Superseded by B1: no restore question (owner decision, 2026-12-05); reversed the same day: a short import preview with the export date and two counts (owner decision, 2026-12-05; see ④f).
    - Decided: ④b stays after ④ (owner decision).
    - Decided: ④b is a complete UI redesign from scratch: every part of the current UI, including the ⋮ menu placement and this step's own earlier ideas above, may be changed without a reason; every existing function stays, and changing a function needs an explanation; designer subagents work from CLAUDE.md, a reviewed list of the app's functions, the deliverable format and the official frontend-design skill text only, then debate and produce one final design (see `docs/DECISIONS.md`, "Roadmap") (owner decision, 2026-11-29).
    - Decided: the app uses the phone's system font, so a font the user chose on their phone is not overridden (owner decision, 2026-11-29).
    - Decided: ④b starts in a fresh session, so its design is not biased by earlier conversations (owner decision, 2026-11-29).
    - Decided: the first real release `0.1.0` is a git tag and a GitHub Release with the APK attached and short English notes (owner decision); it is made once V0 is complete, not after ④b (owner decision, 2026-11-29); `0.1.0` is made after ④f (owner decision, 2026-12-04; earlier planned after ④e, and before that after ④d).
    - Constraint (from ③c and ④): the common design also covers the trash screen, the receipt screen's trashed mode, the ⋮ menu's look (its placement is owner-approved) and the backup dialogs (progress, the restore question, the export result, the restore summary, the refusal). Superseded by B1: no restore question (owner decision, 2026-12-05); reversed the same day: a short import preview with the export date and two counts (owner decision, 2026-12-05; see ④f).
    - Decided (owner feedback on ④): all texts are too long (owner decision). Dialogs get a title plus at most one or two short lines stating what happened or will happen and what the user can do; no reassurance lines such as 'Nothing on this phone was changed/deleted' (only the database-backup-failed safety screen may reassure; superseded by B11, owner decision, 2026-12-05). Applies to the backup dialogs and every other screen.

- [x] **④c Share a receipt** (PR #11) — plan mode ([plans/step-4c-share-receipt.md](plans/step-4c-share-receipt.md), approved 2026-11-30)
  - A receipt's images can be shared through the Android share sheet, with a read-only `FileProvider` grant: no network and nothing written outside `filesDir` (moved from `docs/IDEAS.md`)
  - A copy of a receipt's images can be saved to the gallery (album "Receipt Vault") when the user asks for it, after a question every time; all pages appear together or not at all as far as Android allows; no permission, no network (moved from `docs/IDEAS.md`; plan section 10)
  - Notes for later:
    - Decided: ④c comes after ④b (owner decision, 2026-11-29).
    - Decided: CLAUDE.md's product scope lists sharing a receipt under "V0 additions" (owner decision, 2026-11-29; applied in the step-④ PR).
    - Decided: Share sends every page of the receipt at once; it sits in the receipt screen's info strip next to "Edit note"; receipts in the trash have no Share; other apps see names like `receipt-2026-11-03-1910-page-1-of-3.jpg`; the stored originals are shared as they are, metadata included (approved by the owner, 2026-11-30; plan Q1–Q4, Q6).
    - Decided: a process started in the background by another app reading a shared image only serves the image; the start-up work (database open and upgrade, finishing interrupted deletes, the 30-day purge) runs only when the app's screen is opened (approved by the owner, 2026-11-30; plan Q5).
    - Decided: Save to gallery is part of ④c, with a narrow exception to hard constraint 2 (CLAUDE.md's hard constraints 2, 6 and 7 and the product scope updated; owner decision, 2026-11-30); "To gallery" is a third button in the info strip; copies go to the album "Receipt Vault" (`Pictures/Receipt Vault`); saving again adds new copies; the question is asked before every save; copies are byte for byte; no `DATE_TAKEN` is set (approved by the owner, 2026-11-30; plan Q7–Q11 a, Q12 b).

- [x] **④f Simplify** (PR #15) — plan mode ([plans/step-4f-simplify.md](plans/step-4f-simplify.md))
  - Implement the owner's decisions of 2026-12-05 below: import is add-only, the new names, the ⋮ menu
  - Simplify existing code and docs (fewer result states and texts, lighter mechanisms, shorter docs). Every feature in the product scope and every "(owner decision)" stays; what agents added or proposed ("approved by the owner" and unlabelled entries) may be simplified (owner decision, 2026-12-04)
  - Simplifications beyond the owner's decisions are proposals that the owner reviews and approves in the plan; subagents do not simplify without asking (owner decision, 2026-12-05). This replaces the 2026-12-04 wording "subagents decide what to simplify; a change is made without asking the owner once an independent review finds it safe" (superseded, 2026-12-05)
  - Notes for later:
    - Decided: an independent review on 2026-12-04 found the features lean but their implementation heavy (many outcome states and texts, rare-case rules, heavy docs); ④f comes before the `0.1.0` release (owner decision, 2026-12-04).
    - Decided: step ④e "Page fingerprints" is cancelled and no per-page hash is stored, because once import no longer repairs pages a stored hash could only detect damage the app cannot fix, while it would cost a schema upgrade, a new backup format and a fill-in; a column can still be added later, but pages damaged before then would go unnoticed (owner decision, 2026-12-05).
    - Decided: restore becomes Import, and it is add-only: it adds the receipts that are not on the phone and leaves every receipt already there unchanged; no page repair, no "different, phone's kept" comparison, and one short result (for example "Added N, already on this phone M", plus how many receipts couldn't be added, if any). This replaces ④'s repair rule and ④'s merge reporting (owner decision, 2026-12-05).
    - Decided: names: "Backup" becomes "Export", "Back up" becomes "Export", "Restore" (of a backup file) becomes "Import"; the capture bar's gallery button "Import" becomes "Photos" (owner decision, 2026-12-05).
    - Decided: the top bar returns to a single ⋮ overflow menu with Export, Import and Trash; the "Backup" panel (bottom sheet) and the trash icon go (owner decision, 2026-12-05).
    - Decided: ④f's simplifications beyond these decisions are proposals the owner reviews and approves (owner decision, 2026-12-05).

Constraint for ⑤–⑦ (from ④; hard constraint 8): every schema change updates the backup archive: its column mapping (`ArchiveColumnCoverageTest` fails otherwise), a new `format_version` when exported data changes, every older version's reader kept, the new version's committed fixture archive, and the round-trip test (`ArchiveRoundTripTest`) extended.

- [ ] **⑤ Background OCR + line reconstruction** — plan mode
  - After saving, WorkManager runs on-device OCR in the background without blocking the UI; works in airplane mode
  - Text blocks are rebuilt into lines by coordinates (text on the left and amount on the right end up on the same line)
  - The detail screen shows the recognized text; an OCR failure shows a status and offers "re-run OCR"
  - Notes for later:
    - Constraint (License step review): `com.google.mlkit:text-recognition` 16.0.1 pulls in `com.google.android.odml:image` 1.0.0-beta1 (a beta, Android SDK License, covered by the additional permission); the plan must reconcile it with the stable-releases-only rule.
    - Decided: use the bundled `com.google.mlkit:text-recognition` (Latin) only for now (English receipts first). Keep modules from blocking multi-language support later, but add no language parameters now. It depends on `play-services-mlkit-text-recognition` (a thin API layer), so verify the APK content (bundled model present) rather than artifact names.
    - Decided: `updated_at` (deferred from ③, backfilled from `added_at`) comes with the first schema upgrade, which is now ③c (approved by the owner; ③ plan Q1).
    - Constraint: WorkManager adds `ACCESS_NETWORK_STATE`, which must be removed (hard constraint 1), so OCR work can have no network constraints.
    - Constraint (from ③a): imported photos are stored with their EXIF orientation tag, so OCR must apply EXIF orientation (`InputImage.fromFilePath` does).
    - Decided: overlapping pages of one long receipt can duplicate text lines; OCR and line reconstruction must tolerate this.
    - Open (from ④): whether OCR results are exported or recomputed after an import. Constraint (from ④): imported receipts outside the trash are queued for OCR when it never ran.
    - Decided: no release after ⑤ alone; `0.2.0` follows ⑦ (owner decision, 2026-11-29; earlier `0.2.0` after ⑤). (Superseded 2026-12-05: releases are made whenever the owner wants one, owner decision.)
    - Constraint (from ③c): receipts in the trash are not queued for OCR; restoring one queues it if its OCR never ran; an OCR job for a receipt moved to the trash meanwhile may store its result, and one whose receipt was deleted permanently writes nothing (0 rows) and does not fail because of it.
    - Constraint (from ③c): ⑤'s schema upgrade (the first since ③c's, now that ④e was cancelled) reuses ③c's safety copy in `filesDir/db-backups/` (nothing is deleted automatically in the start that upgrades); its migration test asserts that `deleted_at` is unchanged for every row, NULL included.

- [ ] **⑥ Merchant / date / total extraction** — plan mode
  - Rules extract merchant, transaction date and total, shown in the list and detail screen
  - Values can be corrected manually; manual values win and re-running OCR never overwrites them
  - The list is sorted by transaction date
  - All real OCR sample regression tests (`app/src/test/resources/receipts/`) pass
  - Notes for later:
    - Decided: English rules first. Keep modules from blocking multi-language support later, but add no language parameters now.
    - Open (from ③c): whether to store a currency; the owner decides in ⑥'s plan, before its columns are frozen.
    - Constraint (CLAUDE.md, Required checks): regression samples include the expected merchant/date/total; any change to the `*.txt` sample rule in CLAUDE.md needs owner approval.
    - Constraint: personal data (card digits, addresses, member numbers) is redacted from samples before they are committed, because the owner's personal details are never recorded in the repository (owner decision).
    - Decided: overlapping pages of one long receipt can duplicate text lines; extraction must tolerate this (e.g. a total appearing twice).
    - Constraint (from ④): manual values are always exported, extracted ones kept in separate fields; import never changes a receipt already on the phone.
    - Constraint (from ③c): receipts in the trash are treated as in ⑤; manual corrections set `updated_at`; a schema change's migration test asserts that `deleted_at` is unchanged for every row, NULL included.

- [ ] **⑦ FTS full-text search** — plan mode (schema change; the index must be rebuilt after an import)
  - A search box on the home screen searches OCR text, merchant and notes; results update instantly
  - Search works for Latin-script (English) text. CJK and other languages are not part of this step (owner decision; see `docs/IDEAS.md`). Keep the design from blocking multi-language search later, but add no language parameters now
  - Notes for later:
    - Constraint (from ④): the full-text index is rebuilt or updated after an import (import adds rows through the DAO).
    - Decided: V1 is complete after ⑦, and `0.2.0` is released then (owner decision, 2026-11-29; earlier `0.3.0` after ⑥ and ⑦). (The release timing is superseded 2026-12-05: releases are made whenever the owner wants one, owner decision.)
    - Constraint (from ③c): search covers only receipts that are not in the trash; the migration test asserts that `deleted_at` is unchanged for every row, NULL included.
