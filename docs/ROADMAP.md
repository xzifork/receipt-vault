# Roadmap and acceptance criteria

Each step is one PR. Order: ① → ①b → ② → ③ → ③a → ③b → ④ → ④b → ⑤ → ⑥ → ⑦.

- **Plan mode**: steps marked "plan mode" start with a written plan in `docs/plans/`; nothing is implemented until the owner approves it (see CLAUDE.md, Orchestration).
- **Ticking**: a step is ticked (`[x]`) in its own PR, as the last commit before merging (see CLAUDE.md, Workflow).
- **Notes for later** under a step were collected while planning earlier steps. Notes starting with "Decided:" are owner or recorded decisions (see `docs/DECISIONS.md`); notes starting with "Input:" are inputs for that step's plan, which confirms or changes them.
- Rules that apply to every step (hard constraints, required checks) are in CLAUDE.md and are not repeated here.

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
  - Decided: `updated_at` is not added in ③; it is deferred to the first schema upgrade (expected in ⑤), backfilled from `added_at` (owner decision).

- [x] **③a Gallery import** (PR #5) — plan mode ([plans/step-3a-gallery-import.md](plans/step-3a-gallery-import.md))
  - One or more images can be imported from the gallery as one receipt (copied into `filesDir`, independent of the originals)
  - Decided: an imported receipt's `captured_at` is the photo's own capture time when available, otherwise the import time; `added_at` is always the import time (owner decision).
  - Decided: one picked image is imported directly; several picked images ask "Combine into one receipt" or "Import as N receipts" (one receipt per image, each all-or-nothing; when some fail, the app says how many were imported) (owner decision).
  - Decided: supported formats are JPEG, PNG, WebP and HEIC/HEIF; AVIF and everything else is rejected with a message naming the supported formats (owner decision).
  - Decided (resolves the input from ②): each page's extension comes from its own bytes (`jpg`, `png`, `webp`, `heic` in `ReceiptFiles.KNOWN_EXTENSIONS`; an extension is never removed once released), and every page, scanned or imported, passes the same header check.

- [ ] **③b Maestro E2E tests**
  - Maestro tests bypass the document scanner by driving the real gallery import with test images pushed to the emulator's gallery; the app has no hidden injection hook (the CI APK is the owner's install)
  - Cover import → save → list → detail → delete
  - Run on an emulator in GitHub Actions
  - Notes for later:
    - Input (from ③a): use an emulator image with the system photo picker; test images need known (or no) EXIF dates, because imported receipts are placed by photo date; selecting several images shows the "Combine / Import as N" question, which the flow must answer.

- [ ] **④ ZIP export / restore (SAF)** — plan mode
  - "Export" in settings saves one ZIP (data JSON + all images) through the system file picker
  - "Restore" fully restores data and images from a chosen ZIP; restoring twice does not create duplicates
  - A corrupt or foreign ZIP shows a friendly message and does not damage existing data
  - Notes for later:
    - Input: the archive has a `format_version`; restore accepts all older versions.
    - Input: export contains every non-recomputable column (notes, manual values) and all original images.
    - Input: from ④ on, every later step that changes the schema also updates export/restore and ships a round-trip test (export, wipe, restore, compare all columns and file bytes).
    - Input: restore merges by `uuid`, never deletes local receipts, and never silently overwrites local manual values.
    - Input: the phone test must never require uninstalling.
    - Input: export only Room data (Google's datatransport library creates its own database).
    - Input: format: documented, versioned, plain JSON + original images, `uuid` identity, ISO-8601 timestamps with offsets, extracted and manual values kept separate, so future desktop viewers can read it (see `docs/IDEAS.md`).
    - Decided (from ③a): for an imported receipt, `captured_at == added_at` means "no photo time was found"; export/restore must preserve both values exactly, so this stays true after a restore.
    - Input (from ③): `filesDir/pending-deletes/` is app-internal and never exported, and a receipt with a delete marker but no row is not exported. If restore re-creates a uuid that still has a marker, the start-up rule "row exists → remove the marker only" keeps the restored receipt; the plan must state this. Restore's file-and-row work takes `storageMutex`.

- [ ] **④b UI polish** — plan mode
  - All V0 screens get one consistent visual design (colors, typography, spacing, list layout, empty states, detail layout)
  - Design options are shown to the owner as mockups before implementation
  - No new features; light and dark screenshots updated for every screen

- [ ] **⑤ Background OCR + line reconstruction** — plan mode
  - After saving, WorkManager runs on-device OCR in the background without blocking the UI; works in airplane mode
  - Text blocks are rebuilt into lines by coordinates (text on the left and amount on the right end up on the same line)
  - The detail screen shows the recognized text; an OCR failure shows a status and offers "re-run OCR"
  - Notes for later:
    - Decided: use the bundled `com.google.mlkit:text-recognition` (Latin) only for now (English receipts first). Keep modules from blocking multi-language support later, but add no language parameters now. It depends on `play-services-mlkit-text-recognition` (a thin API layer), so verify the APK content (bundled model present) rather than artifact names.
    - Decided: the first schema upgrade adds `updated_at` (backfilled from `added_at`), deferred from ③ (owner decision).
    - Input: WorkManager adds `ACCESS_NETWORK_STATE`: remove it, and put no network constraints on OCR work.
    - Input: make the recognized text copyable so the owner can provide samples for ⑥.
    - Input (from ③a): imported photos are stored with their EXIF orientation tag, so OCR must apply EXIF orientation (`InputImage.fromFilePath` does).
    - Decided: overlapping pages of one long receipt can duplicate text lines; OCR and line reconstruction must tolerate this.
    - Input: schema changes also update export/restore with a round-trip test (see ④).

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

- [ ] **⑦ FTS full-text search** — plan mode (schema change; the index must be rebuilt after a restore)
  - A search box on the home screen searches OCR text, merchant and notes; results update instantly
  - Search works for Latin-script (English) text. CJK and other languages are not part of this step (owner decision; see `docs/IDEAS.md`). Keep the design from blocking multi-language search later, but add no language parameters now
  - Notes for later:
    - Input: schema changes also update export/restore with a round-trip test (see ④).
