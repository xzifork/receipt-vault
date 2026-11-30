# Ideas and TODO

Nothing here is decided. Entries are ideas the owner raised or approved for recording; an idea whose origin is unclear is marked "(origin unclear; not approved)". Do not implement any of it; anything outside the product scope in CLAUDE.md needs the owner's go-ahead first. When an idea is decided, record it in `docs/DECISIONS.md` and, if it becomes work, in `docs/ROADMAP.md`.

## Multi-language support (owner)

- Receipts in languages other than English: OCR models, extraction rules and search (including CJK search, moved here from step ⑦). More languages than CJK may be needed later.
- Chinese is the first additional language to implement when multi-language work starts.

## Stitching long receipts (not decided)

- Stitch overlapping parts of a long receipt into one image. Today a long receipt photographed in several overlapping parts is stored as several pages, with no de-duplication.

## Batch operations on the list (not decided)

- Long-press a receipt to enter multi-select, then act on the selection: move to trash (with a confirmation naming the receipt and page counts, as for one receipt); later maybe (origin unclear; not approved): merge into one receipt or re-run OCR.
- Owner preference: only after the trash feature exists. The trash exists since step ③c (the former "Trash / undo delete" idea became that step), so this idea can now be considered; moving receipts to the trash from the list (by multi-select or by a swipe) is not part of ③c.
- Owner preference: swipe-to-delete was not wanted while delete was permanent. Since ③c a delete from the list would only move a receipt to the trash, but a swipe is still not planned; it needs the owner's decision like the rest of this idea.
- Export selected receipts: not part of ④ (owner decision, 2026-11-29). It would need a mark for a partial backup in a later archive `format_version`.

## Duplicate import warning (origin unclear; not approved)

- Warn when an imported image is already stored in the app, using a content hash per page. Needs a schema column (the hash) and a migration; ④d adds a stored SHA-256 per page, which this could reuse.

## Maestro end-to-end tests (removed from the roadmap; not decided)

- Formerly step ③b: Maestro tests on an emulator in GitHub Actions that bypass the document scanner by driving the real gallery import with test images pushed to the emulator's gallery (no hidden injection hook, because the CI APK is the owner's install), covering import → save → list → detail → delete.
- Removed on 2026-11-27 (see `docs/DECISIONS.md`, "Roadmap"): Robolectric activity-level tests already cover these flows, the real scanner, the real photo picker and the look on a real phone cannot be covered by an emulator anyway, and emulator CI is slow and flaky while a green CI gates every merge. Revisit after V1 if manual testing on the phone becomes a burden.
- Notes kept from ③a, should it ever be planned: use an emulator image with the system photo picker; test images need known (or no) EXIF dates, because imported receipts are placed by photo date; selecting several images shows the "Combine / Import as N" question, which the flow must answer.

## Very long images (not decided)

- Tiled decoding so very long images (e.g. a long scrolling screenshot of a digital receipt) stay readable when zoomed. Today the viewer decodes at most 4096 px on the long side, so such images are blurry when zoomed (accepted limitation in ③/③a, owner decision).

## Flexible grouping on import (not decided)

- Choosing which of several picked images form which receipt. Today: one image is imported directly; several images are either combined into one receipt or imported as one receipt each.

## Backup reminder (not planned)

- A reminder to back up, for example "Last export 12 days ago, 5 receipts added since", formerly an input for step ④. Not planned (owner decision, 2026-11-29): there is no push to back up, so ④ shows no reminder and stores no last-export state.

## Encrypted backups (not decided)

- A password-protected backup archive. ④'s archive is not encrypted: anyone with the file can read every receipt and note, and the app says so when an export finishes.

## Incomplete export file (from the ④b UX review; not decided)

- When an export fails after the file was created, the app asks the user to delete `receipt-vault-backup-….zip` but does not say which folder it is in, and the incomplete file is named like a good backup, so it could be picked during a later restore. Restore already refuses a damaged file. Recorded with the owner's delegation to the coordinator (2026-11-30).

## Jumping to an older month (from the ④b UX review; not decided)

- The list can only be scrolled; with hundreds of receipts, reaching last year takes many flings, more so at a large font size. Recorded with the owner's delegation to the coordinator (2026-11-30).

## Desktop access (owner; not decided)

Ways to view receipts on a computer:

1. A static web viewer for exported archives (relies on step ④'s documented archive format: every field is described in the archive's own `README.txt`, from `app/src/main/assets/archive/README.txt`).
2. Automatic export to a synced folder. It would need a persistable folder grant (step ④ takes none) and scheduled work (④ runs only while the app is open).
3. A self-hosted Docker server paired with the phone via QR code, LAN by default.

Option 3 needs network access, which would require relaxing hard constraint 1 at that time.

## Fall back to the time a receipt was added (owner; not decided)

- The list is sorted by the transaction date (hard constraint 4). When a receipt has no transaction date, fall back to the time it entered the app (`added_at`) instead of its capture time (`captured_at`), so a receipt just added appears at the top, because that is what the owner intuitively expects: this is a receipt vault, not a photo gallery.
- The photo's own metadata (`captured_at`, the original file with its EXIF) stays stored as before.
- To be decided in step ⑥'s plan, where the transaction date arrives; it changes hard constraint 4's fallback ("falling back to capture time").
