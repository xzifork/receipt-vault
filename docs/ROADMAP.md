# Roadmap and acceptance criteria

Each step is one PR. Order: ① → ①b → ② → ③ → ③a → ③c → ④ → License → ④b → ④c → ④f → ⑤ → ⑥ → ⑦ (owner decisions; see `docs/DECISIONS.md`, "Roadmap"). Removed: ③b (Maestro E2E tests) and ④d (pages and version history), both kept in `docs/IDEAS.md`; ④e (page fingerprints) was cancelled. Releases: `docs/DECISIONS.md`, "Versions and releases".

**Notes for later** under a step: "Decided:" notes are owner or recorded decisions (see `docs/DECISIONS.md`); "Constraint:" notes are facts or constraints that follow from the merged code, a hard constraint, an owner decision or an approved plan, and that step's plan must honor them; "Open:" notes name a question that step's plan must settle.

## Done

The criteria and notes of done steps are in their plans, their PRs and `docs/DECISIONS.md`.

- [x] **① Skeleton** (PR #1)
- [x] **①b Fixed release-style signing key** (PR #2)
- [x] **② Scan + save** (PR #3) — [plan](plans/step-2-scan-save.md)
- [x] **③ Detail / notes / delete** (PR #4) — [plan](plans/step-3-detail-notes-delete.md)
- [x] **③a Gallery import** (PR #5) — [plan](plans/step-3a-gallery-import.md)
- [x] **③c Trash** (PR #6) — [plan](plans/step-3c-trash.md)
- [x] **④ ZIP export / restore (SAF)** (PR #7) — [plan](plans/step-4-zip-export-restore.md); restore became the add-only Import in ④f
- [x] **License** (PR #9)
- [x] **④b UI polish** (PR #10) — [plan](plans/step-4b-ui-polish.md)
- [x] **④c Share a receipt** (PR #11) — [plan](plans/step-4c-share-receipt.md)
- [x] **④f Simplify** (PR #15) — [plan](plans/step-4f-simplify.md)

## Next

Constraint for ⑤–⑦ (from ③c): every schema change's migration test asserts that `deleted_at` is unchanged for every row, NULL included.
Decided for ⑤–⑦: keep modules from blocking multi-language support later, but add no language parameters now.

- [ ] **⑤ Background OCR + line reconstruction** — plan mode
  - After saving, WorkManager runs on-device OCR in the background without blocking the UI; works in airplane mode
  - Text blocks are rebuilt into lines by coordinates (text on the left and amount on the right end up on the same line)
  - The detail screen shows the recognized text; an OCR failure shows a status and offers "re-run OCR"
  - Notes for later:
    - Constraint (License step review): `com.google.mlkit:text-recognition` 16.0.1 pulls in `com.google.android.odml:image` 1.0.0-beta1 (a beta, Android SDK License, covered by the additional permission); the plan must reconcile it with the stable-releases-only rule.
    - Decided: use the bundled `com.google.mlkit:text-recognition` (Latin) only for now (English receipts first). It depends on `play-services-mlkit-text-recognition` (a thin API layer), so verify the APK content (bundled model present) rather than artifact names.
    - Constraint: WorkManager adds `ACCESS_NETWORK_STATE`, which must be removed (hard constraint 1), so OCR work can have no network constraints.
    - Constraint (from ③a): imported photos are stored with their EXIF orientation tag, so OCR must apply EXIF orientation (`InputImage.fromFilePath` does).
    - Decided: overlapping pages of one long receipt can duplicate text lines; OCR and line reconstruction must tolerate this.
    - Open (from ④): whether OCR results are exported or recomputed after an import. Constraint (from ④): imported receipts outside the trash are queued for OCR when it never ran.
    - Constraint (from ③c): receipts in the trash are not queued for OCR; restoring one queues it if its OCR never ran; an OCR job for a receipt moved to the trash meanwhile may store its result, and one whose receipt was deleted permanently writes nothing (0 rows) and does not fail because of it.
    - Constraint (from ③c): ⑤'s schema upgrade reuses ③c's safety copy in `filesDir/db-backups/` (nothing is deleted automatically in the start that upgrades).

- [ ] **⑥ Merchant / date / total extraction** — plan mode
  - Rules extract merchant, transaction date and total, shown in the list and detail screen
  - Values can be corrected manually; manual values win and re-running OCR never overwrites them
  - The list is sorted by transaction date
  - All real OCR sample regression tests (`app/src/test/resources/receipts/`) pass
  - Notes for later:
    - Decided: English rules first.
    - Open (from ③c): whether to store a currency; the owner decides in ⑥'s plan, before its columns are frozen.
    - Constraint: regression samples are `*.txt` files with the expected merchant/date/total; the sample loader reads only that extension (the directory also holds `.gitkeep`).
    - Constraint: personal data (card digits, addresses, member numbers) is redacted from samples before they are committed, because the owner's personal details are never recorded in the repository (owner decision).
    - Decided: overlapping pages of one long receipt can duplicate text lines; extraction must tolerate this (e.g. a total appearing twice).
    - Constraint (from ④): manual values are always exported, extracted ones kept in separate fields; import never changes a receipt already on the phone.
    - Constraint (from ③c): receipts in the trash are treated as in ⑤; manual corrections set `updated_at`.

- [ ] **⑦ FTS full-text search** — plan mode (schema change; the index must be rebuilt after an import)
  - A search box on the home screen searches OCR text, merchant and notes; results update instantly
  - Search works for Latin-script (English) text. CJK and other languages are not part of this step (owner decision; see `docs/IDEAS.md`)
  - Notes for later:
    - Constraint (from ④): the full-text index is rebuilt or updated after an import (import adds rows through the DAO).
    - Constraint (from ③c): search covers only receipts that are not in the trash.
