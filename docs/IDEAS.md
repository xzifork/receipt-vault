# Ideas and TODO

Nothing here is decided. Do not implement any of it; anything outside the product scope in CLAUDE.md needs the owner's go-ahead first. When an idea is decided, record it in `docs/DECISIONS.md` and, if it becomes work, in `docs/ROADMAP.md`.

## Multi-language support (owner)

- Receipts in languages other than English: OCR models, extraction rules and search (including CJK search, moved here from step ⑦). More languages than CJK may be needed later.
- Chinese is the first additional language to implement when multi-language work starts.

## Stitching long receipts (not decided)

- Stitch overlapping parts of a long receipt into one image. Today a long receipt photographed in several overlapping parts is stored as several pages, with no de-duplication.

## Trash / undo delete (likely needed later; not decided)

- Deleted receipts go to a trash first and can be restored; the trash is emptied manually or after a retention period. Today delete is immediate and permanent (with a confirmation).
- Things to settle when it is planned: a schema change (e.g. a `deleted_at` column) with a tested migration; hard constraint 6 (files are deleted when the receipt is finally deleted, not when it moves to the trash); whether step ④'s export includes trashed receipts; how the list, search and OCR treat trashed receipts.

## Batch operations on the list (not decided)

- Long-press a receipt to enter multi-select, then act on the selection: delete (with a confirmation naming the receipt and page counts); later maybe export selected, merge into one receipt, re-run OCR.
- Owner preference: only after the trash feature exists (see "Trash / undo delete" above). Swipe-to-delete is not wanted while delete is permanent.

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
