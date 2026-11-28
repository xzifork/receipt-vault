# Ideas and TODO

Nothing here is decided. Do not implement any of it; anything outside the product scope in CLAUDE.md needs the owner's go-ahead first. When an idea is decided, record it in `docs/DECISIONS.md` and, if it becomes work, in `docs/ROADMAP.md`.

## Multi-language support (owner)

- Receipts in languages other than English: OCR models, extraction rules and search (including CJK search, moved here from step ⑦). More languages than CJK may be needed later.
- Chinese is the first additional language to implement when multi-language work starts.

## Stitching long receipts (not decided)

- Stitch overlapping parts of a long receipt into one image. Today a long receipt photographed in several overlapping parts is stored as several pages, with no de-duplication.

## Batch operations on the list (not decided)

- Long-press a receipt to enter multi-select, then act on the selection: move to trash (with a confirmation naming the receipt and page counts, as for one receipt); later maybe export selected, merge into one receipt, re-run OCR.
- Owner preference: only after the trash feature exists. The trash exists since step ③c (the former "Trash / undo delete" idea became that step), so this idea can now be considered; moving receipts to the trash from the list (by multi-select or by a swipe) is not part of ③c.
- Owner preference: swipe-to-delete was not wanted while delete was permanent. Since ③c a delete from the list would only move a receipt to the trash, but a swipe is still not planned; it needs the owner's decision like the rest of this idea.

## Add a page to an existing receipt (not decided)

- Add a scanned or imported page to a receipt that is already saved. Today a receipt's pages are fixed once it is saved (whole receipts only, owner decision); a missing page means deleting the receipt and saving it again.

## Duplicate import warning (not decided)

- Warn when an imported image is already stored in the app, using a content hash per page. Needs a schema column (the hash) and a migration.

## Share a single receipt (not decided)

- Share one receipt's images through the Android share sheet, with a read-only `FileProvider` grant: no network and nothing written outside `filesDir`.
- Out of the current scope; the owner says it is not urgent, because the app is a vault for now, not a bookkeeping tool.

## Maestro end-to-end tests (removed from the roadmap; not decided)

- Formerly step ③b: Maestro tests on an emulator in GitHub Actions that bypass the document scanner by driving the real gallery import with test images pushed to the emulator's gallery (no hidden injection hook, because the CI APK is the owner's install), covering import → save → list → detail → delete.
- Removed on 2026-11-27 (see `docs/DECISIONS.md`, "Roadmap"): Robolectric activity-level tests already cover these flows, the real scanner, the real photo picker and the look on a real phone cannot be covered by an emulator anyway, and emulator CI is slow and flaky while a green CI gates every merge. Revisit after V1 if manual testing on the phone becomes a burden.
- Notes kept from ③a, should it ever be planned: use an emulator image with the system photo picker; test images need known (or no) EXIF dates, because imported receipts are placed by photo date; selecting several images shows the "Combine / Import as N" question, which the flow must answer.

## Very long images (not decided)

- Tiled decoding so very long images (e.g. a long scrolling screenshot of a digital receipt) stay readable when zoomed. Today the viewer decodes at most 4096 px on the long side, so such images are blurry when zoomed (accepted limitation in ③/③a, owner decision).

## Flexible grouping on import (not decided)

- Choosing which of several picked images form which receipt. Today: one image is imported directly; several images are either combined into one receipt or imported as one receipt each.

## Desktop access (owner; not decided)

Ways to view receipts on a computer:

1. A static web viewer for exported archives (relies on step ④'s documented archive format).
2. Automatic export to a synced folder.
3. A self-hosted Docker server paired with the phone via QR code, LAN by default.

Option 3 needs network access, which would require relaxing hard constraint 1 at that time.
