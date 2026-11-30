Draft — not approved

# Step ④d "Pages and version history": plan

- Branch: `feat/4d-pages-version-history`, started from `main` after ④c (PR #11) and the docs PR #12. This file is committed as `docs/plans/step-4d-pages-version-history.md` on that branch.
- Acceptance criteria: `docs/ROADMAP.md`, step ④d: pages can be added to, deleted from and reordered within a saved receipt; every change to a receipt keeps its previous version, so any edit can be rolled back; one PR with a schema upgrade, an explicit `Migration`, a migration test and the pre-upgrade safety copy.
- Builds on ② (`ReceiptFiles`, "leak rather than lose", the page file name `<page-id>.<ext>`), ③ (`storageMutex`, delete markers, `finishPendingDeletes`), ③a (the two-phase save, `ImageFormats`, the header check, `captured_at` of imports), ③c (`deleted_at`, `updated_at`, the safety copy, the purge, no automatic deletion in a start that upgraded), ④ (archive `format_version` 1, page ids, the repair and leftover rules, `permanentDeleteGate`), ④b ("Within Reach": the viewer and its page pill, the info strip, `ConfirmDialog`, the tap guard, F2/F3) and ④c (Share, Save to gallery and its app-scoped jobs, start-up work only when the screen opens).
- **This step brings the second schema upgrade (v2 → v3) on the owner's phone and archive `format_version` 2.** Both are frozen once installed or once the owner holds one new backup. Implementation subagent: opus, **xhigh** (data safety: a migration, the archive format, restore merges). Review: opus, high. UX review: opus, high. See section 14.
- No new library (dragging is built on Compose Foundation), no new permission, no network.
- Sections 1–10 describe the recommended answer to every question in section 11; where another answer changes the design, section 11 says what changes.
- Revised after a plan review (data safety) and a UX review (both opus, high): fingerprints of older pages and damaged pages became a question and a decision (Q4, C10); restore's merge covers missing files, name clashes and duplicates and keeps ④'s "differs" count; a page add disables "Move to trash" and shows its progress on the receipt screen; restoring a version restores its pages or its note separately; moves in one visit keep one version; dragging uses a handle; "Pages" moved below the page (Q3); the "Edited" line was dropped; the add buttons and the Pages screen name the receipt, so a scan cannot silently land in an old receipt; failure texts follow the list's and ④c's; the phone test no longer leaves traces in real receipts or makes the owner hold a v2 backup. Revised again after both reviewers re-checked: changes other than adding pages are refused for a receipt in the trash; markers are written only for names checked free; damaged pages compare with their recorded fingerprint; the extensions of ④'s rules are labelled; "Pages" stays usable during an add; the restore example's counts are corrected and its two "Different" sub-rows no longer overlap; History also opens from the info strip, and restoring a note lands where the note shows; messages about an add on another screen name the receipt with date and time.

Wherever this plan says "the receipt's content", it means **its pages in order and its note** (C1, section 12). Wherever it says "earlier version", it means the receipt's content as it was right before one saved change.

---

## 1. What the owner will see on the phone

Examples use **receipt B**: scanned Tue, Nov 3, 2026, 7:10 PM, 2 pages, note "Warranty 2 years". Dates and times are shown in the phone's format as today.

### 1.1 After installing the new build

1. The list, the trash and every receipt show the same receipts, order, pages, notes and dates. The one visible addition is a **"Pages"** button below the page on the receipt screen (1.2). On its first start the app makes its safety copy of the database and upgrades it (as in ③c); afterwards it records a fingerprint (SHA-256) of every stored page in the background (section 3.4, Q4). Nothing is shown for either.
2. From now on, only builds from this PR (or from `main` after it is merged) can open the database; an older build shows the "Receipts can't be opened" screen (as after ③c).

### 1.2 Receipt screen (opened from the list)

1. **"Pages"** (pages icon and label, a small tonal button) sits at the end of the band below the page, where the "1 / 2" pill already sits (the band that keeps the pill off the page; Q3). One-page receipts, which have no pill, get the band too. TalkBack: "Pages". The info strip below stays exactly as ④c made it ("Edit note" | "To gallery", "Share").
2. While pages are being added to this receipt (1.3), "Pages" shows a small spinner (TalkBack "Pages, saving") and still opens the Pages screen, which shows the save; **"Move to trash"** is disabled until it ends, as during a gallery save (C14).
3. **Saving a changed note** works as today; the note before the save is kept as an earlier version ("Before editing the note"). Saving the same text again changes nothing (no version, no new `updated_at`).
4. **History from the note side:** when the receipt has earlier versions, the expanded info strip shows a small **"History"** button as the last item of its text: under the note, or under the time lines when the receipt has no note (a real button: tapping it opens History and does not collapse the strip; TalkBack "History"). At very large font, when the strip is capped at 60 % of the screen (④b), it scrolls with the text, whose cut edge fades, instead of taking room from the fixed buttons at the bottom. The collapsed strip is unchanged.
5. The time lines are unchanged: they describe how the receipt was first saved (Q2). After pages are deleted or moved, the viewer keeps showing the page it showed if it still exists (at its new position), otherwise the page now at that position.
6. Share and "To gallery" send the current pages.

### 1.3 Pages screen

Opened by **"Pages"**. A full screen:

- **Top bar:** Back and the title "Pages" (left out at very large font sizes, as on the other screens).
- **Under the bar, always:** which receipt this is, "Receipt from Tue, Nov 3, 2026, 7:10 PM · 2 pages", so a scan cannot land in the wrong receipt unnoticed (also at very large font).
- **A grid of the pages** in order (two columns on a phone, more on wide screens). Each tile shows the whole page (fitted, not cropped) on the desk colour in a 3:4 frame; **below** the page, on the surface colour, a footer with a drag handle (⠿, left), the page number and a bin button (right; TalkBack "Delete page 2"). Nothing covers the page. **Tapping a page** opens it full screen with zoom (Back closes it).
- **At the bottom:** a bar with **"History"** at the start (shown when the receipt has earlier versions) and **"Add photos"** and **"Add scan"** at the end, all tonal (unlike the list's teal Scan, so this screen does not look like the list). Where the three do not fit in one row, "History" takes its own row above the two add buttons; where those two do not fit side by side, they stack.
- **A receipt without stored pages** shows "No pages" in place of the grid.
- **Every action is saved at once** (C3): there is no Save button. Each saved change keeps the receipt as it was before it as an earlier version.

**Adding a scanned page.** Example: on Mon, Nov 30, 2026, 6:02 PM the owner opens receipt B → Pages → **Add scan**.

1. Before the very first scan on this phone (from the list or from here), the one-time hint "Your first scan needs internet once" shows first, exactly as on the list (same stored flag).
2. Google's scanner opens; after scanning one page and finishing there, the Pages screen is back.
3. A thin moving line runs along the bottom bar's top edge with **"Saving page…"** ("Saving 3 pages…" for several; TalkBack "Saving pages"). The add buttons, the bins and the handles are disabled until it ends.
4. The new page appears as **page 3**, the grid scrolls to it, the header says "· 3 pages", and the message **"Added as page 3."** shows ("Added as pages 3 to 5." for several), so a page that went into an existing receipt is never silent.
5. **Cancel** in the scanner: nothing happens.
6. **Scanner not available:** the F3 dialog "Scanner not available" / "Update Google Play services, then try again." / OK, as on the list.
7. **Not enough storage:** the F3 dialog **"Not enough space"** with **"Free 12 MB, then try again."** when the amount is known (the title alone otherwise), as ④c's gallery save.
8. **Any other failure:** **"Couldn't save the page."** ("Couldn't save the pages."), which stays until dismissed (✕), like the list's "Couldn't save the receipt.", because the paper may be thrown away right after. Nothing was added.

**Adding photos.** **Add photos** opens Android's photo picker (images only, numbered in tap order). Every picked photo becomes a page of this receipt, in tap order (no "Combine / Import as N" question; C5). "Saving page…" and "Added as pages 3 and 4." as above. Failures: a photo that is not JPEG, PNG, WebP or HEIC → **"Nothing added. Only JPEG, PNG, WebP and HEIC are supported."**; not enough storage → "Not enough space" as above; any other failure → **"Couldn't add the photo. Try again."** ("…the photos…"; disappears on its own, like the list's "Import failed. Try again."; picking again can succeed); no picker → F3 "No photo picker" / "No app on this phone can pick photos." / OK. One failing photo fails the whole add, as an import does: nothing is added.

**Leaving while it saves.** Saving continues (it runs in the app, not in the screen). Its result shows on whatever is on top: on this receipt's Pages or receipt screen as above; on any other screen as one message naming the receipt by date and time (as the Pages screen's header does), which stays until dismissed when something failed:

- **"Added 1 page to the receipt from Tue, Nov 3, 2026, 7:10 PM."** ("Added 2 pages …");
- a scan that failed: **"Couldn't save the scanned page for the receipt from Tue, Nov 3, 2026, 7:10 PM. Scan it again."** ("…the 2 scanned pages…");
- photos that failed: **"Couldn't add the photo to the receipt from Tue, Nov 3, 2026, 7:10 PM. Try again."** ("…the 2 photos…");
- not enough storage, for a scan: **"Not enough space for the scanned page of the receipt from Tue, Nov 3, 2026, 7:10 PM. Free 12 MB, then scan it again."** ("…the 2 scanned pages… scan them again."); for photos: **"Not enough space for the photo for the receipt from Tue, Nov 3, 2026, 7:10 PM. Free 12 MB, then try again."** ("…the 2 photos…"); "Free some space" when the amount is unknown. A message instead of the dialog, which would not say what it was about.

**Moving a page.** Example: at 6:03 PM the owner drags page 3 by its handle ⠿ before page 2. The tile lifts (a teal outline, slightly larger; visible in light and dark), the others make room, and on release the order is saved: the warranty photo is now page 2. Only the handle drags: scrolling the grid by touching pages never moves one. TalkBack users get "Move earlier" and "Move later" on each tile. All moves made in one visit to this screen, with no other change between them, keep **one** earlier version ("Before moving pages"; C2). A page dropped back where it was changes nothing. If saving fails, the tile returns and **"Couldn't move the page. Try again."** shows.

**Deleting a page.** Example: on Tue, Dec 1, 2026, 9:14 AM the owner taps the bin on page 2 by mistake. A question shows, with page 2 as its thumbnail (C4):

> **Delete page 2?**
> You can bring it back from History.
> **Cancel** / **Delete** (dark, not red: it can be undone)

**Delete** removes page 2: the grid shows pages 1 and 2 (the former page 3 is now page 2), the header "· 2 pages", and "History" appears in the bottom bar if it was not there yet. The page's file stays on the phone, because the earlier version uses it (section 3.5). A failure shows **"Couldn't delete the page. Try again."** and changes nothing. **The only page** cannot be deleted: its bin shows **"Add another page first, or move the receipt to the trash."** instead of the question.

**Back** returns to the receipt screen, which already shows the current pages.

### 1.4 History

Opened by **"History"** on the Pages screen or in the expanded info strip (1.2). Title "History", Back on the left. It lists the receipt's **earlier versions, newest first**. Each row: a thumbnail (the deleted page for "Before deleting page n"; otherwise the version's first page; the "No image" tile for a version without pages), the name in bold, the time of the change, then "3 pages · Warranty 2 years" (the version's page count and note line). A row whose content equals the current content also says **"Same as now"**. Which page a "Before deleting page n" row means is found by comparing that version with the content that followed it on this phone: the next earlier version by local id that does not come from a backup, or the current content when there is none (a version from a backup is dated by when it was current in the backup, so it can sit between them in time and is skipped).

After the example (receipt B, Tue, Dec 1, 2026, 9:14 AM):

| Row | Name | Time | Pages, note |
|---|---|---|---|
| 1 | Before deleting page 2 | Tue, Dec 1, 2026, 9:14 AM | 3 pages · Warranty 2 years |
| 2 | Before moving pages | Mon, Nov 30, 2026, 6:03 PM | 3 pages · Warranty 2 years |
| 3 | Before adding pages | Mon, Nov 30, 2026, 6:02 PM | 2 pages · Warranty 2 years |

Names: "Before adding pages", "Before deleting page n" (n is its number in that version), "Before moving pages", "Before editing the note", "Before restoring pages", "Before restoring the note", and **"From a backup"** for a version a restore added (6.4). TalkBack reads a row as one item: "Before deleting page 2, Tue, Dec 1, 2026, 9:14 AM, 3 pages, note: Warranty 2 years".

**Tapping a row** opens that version on the receipt screen in a read-only third mode (C11): Back only in the top bar; the viewer shows the version's pages ("1 / 3", swipe and zoom; a missing file shows "This page can't be shown."); the info strip shows a neutral banner "Before deleting page 2" / "Tue, Dec 1, 2026, 9:14 AM", the version's note (or "No note"), and at the bottom, in thumb reach, tonal full-width buttons:

- **"Restore pages"**, only when the version's pages differ from the current pages, and not for a version without pages (C4); when the current pages include pages this version lacks, a line above it says so: **"Restoring takes out the current page 4. You can bring it back from History."** ("…the current pages 4 and 5. You can bring them back from History."; "current" because the numbers are those of the receipt's pages now, not of the version shown; the wording of the second sentence follows the delete question), because restoring replaces the whole page list (example: page 2 deleted on Dec 1, a page added on Dec 5; restoring "Before deleting page 2" brings page 2 back and takes out the Dec 5 page, which stays in History);
- **"Restore note"**, only when the version's note differs from the current note;
- neither, with the line **"Same as now."**, when both are equal.

At very large font the strip's text scrolls and the buttons stay at the bottom (④b's strip rule). No "Edit note", "Pages", Share or "To gallery" in this mode (C8).

**Restore pages** (example, at 9:20 AM): makes that version's pages the current pages and keeps the current note, so a note written after the delete is never replaced (C2). It asks nothing (it can itself be undone), returns to the screen History was opened from (here the Pages screen) and shows **"Pages restored."**: receipt B has 3 pages again. History now starts with "Before restoring pages · Tue, Dec 1, 2026, 9:20 AM · 2 pages". **Restore note** does the same for the note only ("Before restoring the note") and always returns to the receipt screen, where the note shows in the info strip, with **"Note restored."**. A failure shows **"Couldn't restore. Try again."** and changes nothing. The restored row stays in History.

An empty History (practically unreachable) shows "No earlier versions".

### 1.5 Source and times when pages are added later (Q2)

The receipt keeps one source and the times of its first save: "Scanned …" for a scan; "Photo taken …" and "Imported …" for an import. Adding pages, deleting or moving them does not change them, and the receipt keeps its place in the list. When and how its pages or note changed is in History ("Before adding pages · Mon, Nov 30, 2026, 6:02 PM"). Pages record nothing of their own.

### 1.6 Trash, sharing, gallery and backups

1. **A receipt in the trash** has no "Pages" and no History (restore it first; C7). Its earlier versions stay with it and come back with it.
2. **Delete permanently, Empty trash and the 30-day rule** delete the receipt with every earlier version and every page file, including pages only earlier versions use (hard constraint 6).
3. **Share and "To gallery"** send the current pages in their current order; an earlier version cannot be shared or saved (C8).
4. **Backups** hold every receipt's earlier versions and the pages only they use (Q1). The Backup panel's line says so: "One ZIP file of every receipt, including the trash and History. It isn't encrypted." (C15). The export's result adds, when they apply, the row **"Pages only in History"** (pages only earlier versions use; its own row, because it is not part of "Pages") and the red row **"Damaged pages"** (a page whose bytes no longer match its fingerprint; it is still in the backup, marked as damaged; C10). No advice line follows: which older backup could repair a page cannot be told, and restoring one also brings back receipts deleted permanently since.
5. **Restoring a backup** keeps ④'s rows; the receipts already on the phone that differ from the backup are now split into two sub-rows that do not overlap and together count every receipt that differs, as ④ counted it (C9):
   - **"Different, backup's in History"**: the backup's differing content is in that receipt's History after the restore (added now as "From a backup", dated when the backup was made, or already there as an earlier version);
   - **"Different, phone's kept"**: only something a version does not hold differs (the trash state or a date), or the backup's content could not be added; nothing of the backup's is kept.

   Example: a backup "Made Fri, Nov 20, 2026, 8:30 PM" with 118 receipts, restored on Wed, Dec 2, 2026, 2:15 PM on a phone with 120 receipts. Receipt B is in it with its 2 pages (pages were added and moved on Nov 30 and Dec 1, 1.3–1.4); receipt C's note was changed on Nov 25 (before this update); receipt D was moved to the trash on Nov 28:

   | Question | | Result | |
   |---|---|---|---|
   | Made | Fri, Nov 20, 2026, 8:30 PM | Added | 0 |
   | In the backup | 118 | Already on this phone | 118 |
   | Nothing to add. | | · Different, backup's in History | 2 |
   | Already on this phone | 118 | · Different, phone's kept | 1 |
   | · Different, backup's in History | 2 | | |
   | · Different, phone's kept | 1 | | |

   Under the rows the question keeps "Receipts already here stay as they are." B's backup content equals its "Before adding pages" version, so nothing is added to B; C's History starts with "From a backup · Fri, Nov 20, 2026, 8:30 PM · 1 page · <the note from Nov 20>"; D differs only in its trash state, which a version does not hold. Restoring the same backup again adds nothing and shows the same rows.

### 1.7 Not in this step

Rotating or cropping a page, splitting or merging receipts, moving a page to another receipt, editing a receipt's dates or source, a per-page source or time (Q2), sharing or saving an earlier version, deleting earlier versions (Q1), comparing two versions side by side, deleting several pages at once (each delete asks), naming the receipts a restore or an export counted (as ④b decided for unreadable pages), and undo inside the note editor. Each needs the owner.

All user-visible text lives in `strings.xml` (section 7.3); counts use `<plurals>`.

---

## 2. Data model: schema version 3

### 2.1 What a version is

- A version is a receipt's **content**: its pages in order (by page id) and its note. `captured_at`, `captured_utc_offset_min`, `added_at`, `source`, `updated_at` and `deleted_at` are not part of a version (C1).
- The **current** content stays where it is today (`receipts.note`, `receipt_pages`), so the list, the receipt screen, Share, the gallery save and the export keep their queries.
- An **earlier version** is a full snapshot (its note and its ordered page list) in two new tables. Snapshots are a few small rows; page files are shared by name, never copied (3.5).
- Each earlier version records **when** it was kept (`kept_at`: the time of the change that replaced it, or, for a version a restore added, when that content was current in the backup) and **why** (`reason`). These are what History needs and cannot be reconstructed later.

### 2.2 Tables and columns

**`receipt_pages`** gets one column:

| Column | Type | Meaning |
|---|---|---|
| `sha256` | TEXT, nullable | The page file's SHA-256 (64 lowercase hex digits): recorded when the page is saved (scan, import, added page, restore), and for pages saved before v3 as Q4 decides. NULL means none recorded yet. |

**`receipt_versions`** (new):

| Column | Type | Meaning |
|---|---|---|
| `id` | INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL | Local row id; never exported. |
| `receipt_id` | INTEGER NOT NULL, FK → `receipts(id)` ON DELETE CASCADE, indexed | The receipt. |
| `kept_at` | INTEGER NOT NULL | Epoch milliseconds (UTC), as in 2.1. |
| `reason` | TEXT NOT NULL | One of the `VersionReason` constants. |
| `note` | TEXT, nullable | The note of this version (normalized like `receipts.note`). |

**`receipt_version_pages`** (new):

| Column | Type | Meaning |
|---|---|---|
| `id` | INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL | Local row id; never exported. |
| `version_id` | INTEGER NOT NULL, FK → `receipt_versions(id)` ON DELETE CASCADE | The version. |
| `page_index` | INTEGER NOT NULL | 0-based order; unique index (`version_id`, `page_index`), which also covers the foreign key. |
| `file_name` | TEXT NOT NULL | `<page-id>.<ext>`, as in `receipt_pages`; the file lives in `receipts/<receipt uuid>/`. |
| `sha256` | TEXT, nullable | As in `receipt_pages`. |

`VersionReason`, stored as explicit strings (like `ReceiptSource`, so renaming code never changes stored data): `pages_added`, `page_deleted`, `pages_moved`, `note_edited`, `pages_restored`, `note_restored`, `backup`. A later step that adds a kind of change adds a constant (and, if exported, a new `format_version`).

Invariants (tested, section 8):

- **I1** A page file's bytes never change for its page id (④'s constraint). Nothing writes into an existing `receipts/<uuid>/<id>.<ext>` except ④'s repair, which puts back verified bytes (6.4); every move into `receipts/` first checks that the target name does not exist.
- **I2** Every row (current or earlier version) names a file that was committed before the row was written.
- **I3** The rows of one receipt that name the same file either all hold no hash or all hold the same hash.
- **I4** A version's page list holds each page id at most once.

The schema rule (`docs/DECISIONS.md`, "Database") is met: the version tables are what this step needs; `sha256` is the owner's decision; `kept_at` and `reason` record facts that cannot be reconstructed later. Nothing else is added (no per-page source or time, Q2; no page size; no index on `file_name`).

### 2.3 The migration

```kotlin
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE receipt_pages ADD COLUMN sha256 TEXT")
        db.execSQL(/* receipt_versions: the exact createSql from 3.json */)
        db.execSQL(/* index_receipt_versions_receipt_id: exact SQL from 3.json */)
        db.execSQL(/* receipt_version_pages: the exact createSql from 3.json */)
        db.execSQL(/* index_receipt_version_pages_version_id_page_index: exact SQL from 3.json */)
    }
}
```

- Existing tables change only by `ADD COLUMN`; the two new tables are created with `CREATE TABLE` (hard constraint 8 restricts how existing tables change; its wording is clarified in 13.3, C13). No row is touched (the fingerprints are recorded after the open, 3.4; existing receipts start without earlier versions).
- Room runs it inside the open's transaction and validates the whole v3 schema there; any failure rolls back to the untouched v2 file, which the safety copy (`db-backups/<NNNN>-v2-to-v3/`) also holds (③c). The CREATE statements are copied from `3.json`; `runMigrationsAndValidate` proves a fresh and a migrated v3 are identical.
- `ReceiptDatabase.VERSION = 3`, `MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3)`; `3.json` committed; `1.json` and `2.json` byte-identical; `SchemaIdentityHashTest` keeps both pins and pins v3.
- In the start that upgrades, nothing is deleted automatically (③c): finishing interrupted deletes, the purge and the cleanup of interrupted page adds (3.6) wait for the next start. The fingerprint backfill (3.4) deletes nothing and runs.

### 2.4 Entities and DAO

- `ReceiptPageEntity` gets `@ColumnInfo(name = "sha256") val sha256: String? = null`. New entities `ReceiptVersionEntity`, `ReceiptVersionPageEntity`; `@Database(entities = [...four...])`.
- New relation classes `ReceiptVersionWithPages` and `ReceiptWithHistory` (receipt, pages, versions with pages).
- New queries (they do not change the identity hash): `observeHistory(receiptId)` (id, `kept_at`, `reason`, `note`, its pages; `ORDER BY kept_at DESC, id DESC`); `observeVersion(versionId)` (with the receipt's id, uuid and `deleted_at`, so the version screen closes like the receipt screen); `observeVersionCount(receiptId)`; `allReceiptsWithHistory()` (`@Transaction`, every receipt in id order with pages and versions; replaces `allReceiptsWithPages()` for the export snapshot and the restore pre-check); `findHistoryByUuid(uuid)`; `rowsNamingFile(receiptId, fileName)` (current and version rows; the cleanups' proof); `pagesWithoutHash(afterRowKey, limit)` (a cursor, so a page whose file cannot be read is not fetched again in the same run) and `setHash(receiptId, fileName, sha256)` (every NULL row of that receipt naming that file, current and versions, in one transaction).
- **One transaction for every content change**, `replaceContent(...)` (`@Transaction`): reads the receipt (it must exist, and, for every change except `pages_added`, must not be in the trash, else `Gone`: ③c's rule that a note cannot change in the trash extends to every content change; only an add that started before a move to the trash still commits, C14) and its current pages; when the caller gives the expected page list, compares (else `Changed`); when a version is restored, checks that the version belongs to this receipt (else `Gone`); when the new content equals the current content, writes nothing and returns `Unchanged`; otherwise, unless it joins a version (moves, C2), inserts the earlier version (`kept_at` = now, the reason, the old note, a copy of the current page rows with file name and `sha256`), replaces the current page rows with the new list, sets `note` and `updated_at` = now. Returns `Done(versionId)`, `Unchanged`, `Changed` or `Gone`. Re-inserting page rows changes their local ids, which nothing uses (never exported; a constraint noted for ⑤, 13.2).
- `insertReceiptWithPages` takes pages with hashes; restore's insert also takes versions.
- `updateNote` goes through `replaceContent` with `note_edited` when the normalized text differs from the stored note, and does nothing (returns 1) when it is the same.
- Unchanged: the list and trash queries, `moveToTrash`, `restoreFromTrash`, `deleteIfTrashedAt` (versions cascade with the receipt), the purge's query.

---

## 3. How changes are saved

### 3.1 Rules

1. **Original first** (hard constraint 3, ③a): an added page is copied, checked and committed exactly like a new receipt's page; a failure records nothing and changes nothing.
2. **The row after the file** (②): no row names a file before the file is committed and re-checked.
3. **One transaction per change**: the earlier version and the new current content together or not at all.
4. **Files are shared, never copied or changed** for versions: deleting, moving and restoring change rows only.
5. **A page file is deleted only** (a) with its receipt, by a permanent delete (whole directory, ③/③c), (b) by the cleanup of an add whose rows were never written, right after a query proves no row of that receipt names it (3.2, 3.6), (c) by restore's leftover rule (④), or (d) only with Q1 (b) or (c): by deleting or pruning earlier versions. Deleting or moving a page, editing the note and restoring never delete a file.

### 3.2 Adding pages

`ReceiptRepository.addPages(receiptId, sources: List<Uri>, source: String): AddPagesResult` (`Added(firstNumber, count)`, `Gone`; throws `NoSpaceException` with the missing amount when known, other exceptions otherwise). It reuses `createReceipt`'s phases:

1. **Prepare, without the lock** (③a): into `staging/<operation-uuid>/` (a fresh random uuid, never a receipt's): copy each source, detect its format from its bytes (scanned pages must be JPEG), rename it to `<new-page-id>.<ext>`, check the header, sync. The SHA-256 is computed **while copying** (a `DigestOutputStream` on the written bytes). No photo time is read (Q2). Free space is checked before copying (the sources' sizes when known, plus ④'s headroom); a write failing with `ENOSPC` is "not enough space" too. A failure or cancellation deletes the staging directory; nothing else was touched.
2. **Commit, under `storageMutex`, not cancellable:**
   1. Database FAILED → stop (staging deleted).
   2. The receipt row exists (one query); else `Gone` (staging deleted; the scanner's output stays in `cacheDir`). It is committed even if the receipt is in the trash meanwhile (the pages go with it; impossible from the UI, which disables "Move to trash" during an add, C14).
   3. **Free names first:** `receipts/<uuid>/` is created if missing; **every target name must not exist** (checked without following links); if one exists, the add fails here, before any marker or move, and nothing in `receipts/` is touched.
   4. **Intent markers**, only for the names just checked: an empty marker `filesDir/pending-pages/<receipt-uuid>/<page-file-name>` for each, then `pending-pages/<receipt-uuid>/` and `pending-pages/` synced (as ③'s delete marker). So a marker never names a file that existed before this operation, and no cleanup can delete one.
   5. Each staged file is renamed in with `ATOMIC_MOVE`; then the directory is synced.
   6. Re-check every moved file (a regular file of its size); database status re-check.
   7. `replaceContent` with `pages_added`, no expected list (an add appends to whatever is current), new list = current pages + the new pages with their hashes.
   8. Remove the markers, then the receipt's marker directory if empty (best effort; leftovers are harmless, 3.6).
   9. Scanner temporary files are deleted best-effort after the commit, only for scans (as `createReceipt`).
3. **A failure in 2.4–2.7:** with the database FAILED, keep the files and markers (no query may run; the next start finishes it). Otherwise, for each file **this operation moved in** (never another file): delete it only after `rowsNamingFile` proves no row names it, then its marker ("leak rather than lose": if the query fails, keep both for the next start); markers of files not moved yet are removed.

**In the application scope.** Adds run in `PageAddJobs` (`AppContainer.appScope`, one per receipt at a time), like `GallerySaveJobs`, so leaving the Pages screen never stops one. While it runs, the Pages screen and that receipt's screen show it (1.2, 1.3), also when opened again. Its result is shown once, on the screen on top, with the texts of 1.3 (the receipt is named when that screen is not its Pages or receipt screen), the same host pattern as ④c's `GallerySaveOutcomeHost`.

**Scan and picker results.** The Pages screen registers its own scan and import launchers in its navigation entry, unconditionally. Unlike the list's launchers (registered by `MainActivity` before the database check, so their results arrive while the database is OPENING), an entry's launchers register only when the entry composes, which happens once the database is READY. A result that comes back after the activity or the process was recreated is still delivered: `ActivityResultRegistry` keeps a result whose launcher is not registered yet and hands it over when the launcher with the same saved key registers. The picked photos' read grant ends with the task (③a), so they are read right away. A restoration test covers this, including a start that upgrades the database (section 8).

### 3.3 Deleting, moving, restoring, editing the note

Each is one `replaceContent` transaction, without file changes, under `storageMutex` (so it never interleaves with an add's or a restore's commit of the same receipt; each takes milliseconds), except note writes, which stay outside the lock as today (③: a note write never waits behind a save; it copies the current page rows, whose files exist).

| Change | Expected list | New content | Reason |
|---|---|---|---|
| Delete page *n* | the list the screen showed | without that page; refused when it would leave no page (C4) | `page_deleted` |
| Move a page | the list the screen showed | that page at its new position; joins the visit's move version (C2) | `pages_moved` |
| Restore pages | none | the version's pages (with their hashes) and the current note | `pages_restored` |
| Restore note | none | the current pages and the version's note | `note_restored` |
| Note save | none | the new note | `note_edited` |

- **Not in the trash:** each of these is refused (`Gone`, nothing written) for a receipt in the trash, as ③c decided for the note; the screens are not reachable there anyway (C7).
- **No-op changes keep nothing:** a page dropped where it was, a restore of something equal to the current content (the buttons are hidden then), the same note again.
- **Moves in one visit:** the Pages view model keeps (in saved state) the id of the version its first move in this visit created; a later move joins it (keeps no new version) only while that version is still the receipt's newest and its reason is `pages_moved`; anything in between (a delete, an add, a restore, a note save) ends the joining.
- `Changed` (the current pages differ from what the screen showed, possible only if a restore committed meanwhile) writes nothing and shows the failure message; the grid then shows the new state from Room.
- Restoring pages does not check that their files exist: a missing file shows "This page can't be shown." as anywhere else, and the replaced pages are kept as an earlier version, so nothing is lost.
- `updated_at` is set to the clock's time on every change that writes (③c: it records the user's content edits). Moving to and from the trash, restore's page repairs, the fingerprint backfill and a restore adding earlier versions do not change it.

### 3.4 SHA-256 per page

- **When a page is saved** (`createReceipt`, `addPages`): computed while copying (3.2), stored with the row. **Restore** stores the backup's recorded hash (6.4).
- **Pages saved before v3** (Q4, recommended (a)): hashed from their bytes as they are at the **first start of this build** (`backfillPageHashes()`, in the start-up work after READY; it deletes nothing, so it also runs in the start that upgraded): one file at a time, each hash and its `setHash` under `storageMutex` (so it cannot interleave with a repair of the same file; a save waits at most for one file's hash), in the background, cancellable between files, walking with a cursor. A missing, empty or unreadable file keeps NULL and is tried again at each later start.
- **What the fingerprint decides** (C10, Q4): the export notices a page whose bytes no longer match (6.3); restore repairs a present file only back to the recorded bytes, and fills a missing file from any self-consistent backup copy (6.4). This closes ④'s known gap and ④'s residual repair risk (`docs/DECISIONS.md`, "Backup archive"; ④'s plan 5.6 planned exactly this: "then a repair copy must also match that stored hash").
- **Consequence of Q4 (a), stated in the README and R7:** a page that was already damaged before this build's first start gets the fingerprint of its damaged bytes; an older backup's good copy can then no longer replace it (④'s rule would have). Every page saved from now on, and every page from the first start on, is covered.

### 3.5 Page files and hard constraint 6

- Layout unchanged: `receipts/<uuid>/<page-id>.<ext>`. A receipt's directory holds every file any of its rows names.
- **Never copied for a version**; a version names the same file. Deleting page 2 keeps its file, because the earlier version names it. A file only earlier versions use stays until its receipt is deleted permanently (with Q1 (a)).
- **Hard constraint 6:** a permanent delete removes the receipt row (its page rows and versions cascade) and the whole directory, including pages only earlier versions use; ③'s marker path is unchanged. Tested by checking that every file is gone.
- **New file area** `filesDir/pending-pages/<receipt-uuid>/<page-file-name>` (empty intent markers): app-internal, never exported, shared or shown.

### 3.6 Interrupted operations

| Operation | Interrupted | Afterwards |
|---|---|---|
| Add pages | while preparing | `staging/` is wiped at the next start; nothing changed. The scanner's output stays in `cacheDir`, as for an unsaved scan today. |
| Add pages | after the markers, during the moves, before the transaction commits | At the next start (READY, not in a start that upgraded, after `finishPendingDeletes`, under `storageMutex`), `finishPendingPageAdds()` reads each marker: a file that no row of that receipt names is deleted, then the marker; a marker whose receipt row is gone: the file (if any) is deleted, then the marker; empty marker directories are removed. |
| Add pages | after the commit, before the markers are removed | The next start finds rows naming the files and removes only the markers. |
| Add pages | a power loss rolls back the committed transaction after the markers were removed | The files stay without rows (invisible; deleted with the receipt). Accepted like ③'s power-loss case ("leak rather than lose"). |
| Delete, move, restore, note | anywhere | One transaction: all or nothing. |
| Backup restore adding new files for earlier versions (6.4) | after the moves, before its transaction | The same markers and the same start-up cleanup. |
| Backfill | anywhere | NULL stays; the next start continues. |
| Permanent delete | anywhere | Unchanged (③, ③c). |

`finishPendingPageAdds` is not a sweep: it looks only at files a marker names, deletes a file only right after a successful query proved no row names it, never while the database is FAILED, and never touches a file without a marker. Marker names that are not a canonical receipt uuid / a valid page file name are logged and left alone (as `finishPendingDeletes`).

### 3.7 Locks and concurrency

- `storageMutex` serializes every operation that touches a receipt's files and rows (saves' and adds' commits, page deletes and moves, restores of pages or notes, backup restore commits, permanent deletes, the start-up cleanups, each backfill step). Note writes, trash moves and trash restores stay outside it (③, ③c).
- **Export** (④): its snapshot includes the versions (one read transaction). Only a permanent delete can remove a file a snapshot row names (3.1.5, with Q1 (a)), so `permanentDeleteGate` keeps covering the export unchanged. With Q1 (b) or (c), deleting earlier versions takes the gate too.
- **Gallery save and Share** read current files; no edit deletes a file, so they keep reading valid files. While a receipt saves to the gallery, "Pages" is disabled (like "Edit note"); while pages are added, "Move to trash" is disabled (C14).

---

## 4. History's lifetime (Q1)

The design assumes **Q1 (a): earlier versions are kept as long as their receipt exists, are in every backup, and are not deleted one by one**:

- no new automatic or manual deletion inside a receipt: earlier versions and pages only they use leave the phone only with their receipt;
- storage grows only by pages deleted from receipts (each keeps its file); notes and page lists cost a few bytes per version; moves in one visit keep one version, and no-op changes keep none;
- backups carry History (6.2), and the Backup panel says so (C15).

What the other answers change:

- **(b) as (a), plus "Delete this and earlier versions"** on an earlier version's screen, after a red "can't be undone" question: one transaction deletes that version and all older ones of that receipt, then each file no remaining row names is deleted (markers of 3.6 written first), under `permanentDeleteGate` and `storageMutex`. Its red button sits away from the restore buttons (top bar).
- **(c) 30 days:** at start-up after READY (never in a start that upgraded), versions whose `kept_at` is 30 days old are deleted with the pages only they use, under the gate and the lock, markers first. A version a restore adds then needs a second time column (when it was kept on this phone), or old backup versions would vanish at the next start. The delete question becomes "You can bring it back from History for 30 days.", and History shows days left per row.
- **(d) as (a), but backups hold only the current content:** `versions`, `other_pages` are not written (empty); a receipt restored on a new phone starts without History.

---

## 5. Trash, the 30-day rule, Share and Save to gallery

- **Trash** (③c): moving to and from the trash changes only `deleted_at`; versions are untouched. No "Pages" or History in trashed mode (C7).
- **30-day rule and Empty trash:** unchanged queries; the cascade removes versions; the directory delete removes every file. A purged receipt's `pending-pages/` markers, if any, are cleaned by 3.6.
- **Share** (④c): the current pages in their current order and numbers. `ReceiptShareProvider` is unchanged.
- **Save to gallery** (④c): current pages, as today.
- **Start-up order** (MainActivity's first creation, ④c): open (safety copy and migration) → READY → [not in a start that upgraded:] `finishPendingDeletes` → `finishPendingPageAdds` → purge → [always:] `backfillPageHashes`.

---

## 6. Backup archive: `format_version` 2

### 6.1 What changes (and why it is a new version)

- Each receipt carries its **earlier versions**, the **page files only they use**, the ids of pages the export had to **leave out**, and the pages it found **damaged** (6.3).
- Restore **adds a backup's differing content as an earlier version** instead of only counting it (owner decision, ④).
- Layout, entry order, manifest keys, times, identity, STORED images, the strict reader and every limit stay as in v1 (④, section 3).

### 6.2 `receipts.json` v2

Every v1 key keeps its meaning; four keys are added to each receipt and are always present:

```json
{
  "uuid": "3f2c0d6e-8b1a-4c1e-9f0a-2b7c5d4e1a90",
  "source": "scan",
  "captured_at": "2026-11-03T19:10:00.412-05:00",
  "added_at": "2026-11-04T00:10:00.412Z",
  "updated_at": "2026-12-01T14:20:05.310Z",
  "deleted_at": null,
  "note": "Warranty 2 years",
  "pages": [
    { "id": "a71e…", "file": "receipts/3f2c…/1.jpg", "bytes": 812331, "sha256": "…" },
    { "id": "c02b…", "file": "receipts/3f2c…/2.jpg", "bytes": 1834221, "sha256": "…" },
    { "id": "e9f4…", "file": "receipts/3f2c…/3.jpg", "bytes": 790112, "sha256": "…" }
  ],
  "versions": [
    { "kept_at": "2026-11-30T23:02:11.004Z", "reason": "pages_added", "note": "Warranty 2 years",
      "pages": ["a71e…", "e9f4…"] },
    { "kept_at": "2026-11-30T23:03:40.950Z", "reason": "pages_moved", "note": "Warranty 2 years",
      "pages": ["a71e…", "e9f4…", "c02b…"] },
    { "kept_at": "2026-12-01T14:14:02.118Z", "reason": "page_deleted", "note": "Warranty 2 years",
      "pages": ["a71e…", "c02b…", "e9f4…"] },
    { "kept_at": "2026-12-01T14:20:05.310Z", "reason": "pages_restored", "note": "Warranty 2 years",
      "pages": ["a71e…", "e9f4…"] }
  ],
  "other_pages": [],
  "left_out_pages": [],
  "damaged_pages": []
}
```

- `pages`: the current pages, exactly as in v1 (entries `1 … N`).
- `versions`: earlier versions, oldest first (`kept_at`, then the phone's insertion order). `kept_at` is UTC; `reason` one of the seven strings of 2.2; `note` a string or null; `pages` the version's page ids in order, each listed in `pages` or `other_pages` of the same receipt, none twice in one version; may be empty.
- `other_pages`: page objects (as in `pages`) for every page that only earlier versions use, in order of first use from the oldest version; entries numbered after the current pages (`N + 1 …`); each used by at least one version.
- `left_out_pages`: ids of pages the phone had but whose file was missing, empty or unreadable at the export; they appear in no other list. Usually empty.
- `damaged_pages`: `[{ "id": "…", "recorded_sha256": "…" }]` for pages whose bytes no longer matched the fingerprint the phone recorded. Such a page is in the archive with its **actual** bytes; its page object's `sha256` is the hash of those bytes (so the archive checks itself as always), and `recorded_sha256` is the fingerprint of the original. Each id is in `pages` or `other_pages`, at most once here, and `recorded_sha256` differs from its `sha256`. Usually empty.
- `manifest.json`: the same keys; `page_count` and `image_bytes` count every image entry (current and `other_pages`), which is also what they meant in v1.
- Version page references carry no extension: it comes from the page object.

### 6.3 Export

- The snapshot (`allReceiptsWithHistory`, one read transaction) and the first read of each **distinct** page file of a receipt (size, CRC-32, SHA-256), as in ④. A page id repeated within one list is dropped from that list and counted as unreadable (as ④ does for current pages).
- **Compare with the recorded fingerprint** (owner decision, ROADMAP ④d):
  - missing, empty or unreadable file → left out as in ④ ("Pages left out, unreadable"), removed from every list of its receipt, id in `left_out_pages`;
  - bytes that do not match the recorded `sha256` → **kept, with their actual bytes**, listed in `damaged_pages` with the recorded fingerprint, counted as **"Damaged pages"** (C10: a damaged page is usually still readable, and leaving it out would drop the only copy off the phone);
  - no recorded fingerprint (NULL) → exported with the hash of its bytes, as in v1.
- The second read while writing must give the same hash as the first (④'s `export-changed`), unchanged.
- The export's result: ④'s rows ("Pages" counts current pages); the row **"Pages only in History"** (pages only earlier versions use; its own row, so every sub-row stays a part of the row above it); the red row **"Damaged pages"**, without an advice line (1.6). The receipts are not named (as ④b decided for unreadable pages).
- `ArchiveReadmeTest`, the strict verify step and the 64 MiB `receipts.json` limit (checked by the dry run) cover the new keys.

### 6.4 Restore: merge rules

**Contents are compared, not times:** a content is (note, ordered page ids); two are equal when both parts are equal. The backup's notes are normalized as today. **A page's recorded fingerprint in the backup** is its `recorded_sha256` when it is listed in `damaged_pages`, otherwise its `sha256`; the rows a restore writes for a page file new to this phone always get this recorded fingerprint, so a damaged page stays marked as damaged (in a receipt added from scratch, for a new file of an added version, and for an identical leaked file reused under step 2); rows of a page the phone already has take that page's existing hash.

**A receipt that is not on the phone** (not expired): added with its current content, every earlier version (with its `kept_at` and `reason`) and every page file (`pages` and `other_pages`), staged and committed in one directory move and one transaction (④'s order). A current page that fails its checks fails the whole receipt (④: no partial receipts). An `other_pages` file that fails its checks leaves out only the versions that use it; the receipt is added and counted under both "Added" and "Couldn't be restored". This refines ④'s approved rule that a partly damaged backup adds every receipt whose images are all intact (④'s plan, Q2 a) and ③a's "no partial receipts": the receipt's current pages are all intact, only part of its History is missing, and restoring a good copy later adds the missing versions (step 1 below). Expired receipts as in ④.

**A receipt that is on the phone** (same uuid; in the list, the trash or with a delete marker). The phone wins for its current content, trash state and every receipt column (`updated_at` included), as ④ decided. Then:

1. **Versions added:** the phone's contents are its current content and every earlier version. For the comparison, page ids the backup could not hold are removed from the phone's lists: for a v2 backup the ids in `left_out_pages`; for a v1 backup every phone page id that the backup's receipt does not list (v1 has no list of left-out pages, and before ④d a page could not be added to a saved receipt, so such a page was left out by that export). Then each content of the backup, its earlier versions oldest first and its current content last, that equals no phone content is **added as an earlier version** with `reason` = `backup` ("From a backup") and `kept_at` = its own `kept_at` (for the backup's current content: the backup's `exported_at`, the time that content was current there), provided every page it names is available (step 2); an added content joins the comparison, so the same content twice in a backup is added once. A content that could not be added counts the receipt under "Couldn't be restored".
2. **Page files for added versions:** a page id that some row of this receipt names is shared (its rows' hash is used). Any other id is a new file: staged in phase A (`staging/<uuid>/`, checked like any restored page: size, SHA-256, format) after a free-space check. In phase B, under the lock, its target name is checked **before** any marker is written: absent → an intent marker (3.2, step 2.4) is written for it, then it is renamed in; present without a row naming it (a leaked file, R8) → no marker; the existing file is used if its SHA-256 equals the staged copy's, otherwise it is **left untouched** and the contents that need it are not added. A new file that is damaged or missing in the backup, or could not be staged (not enough space), makes the contents that need it not added. A failure deletes only files this restore moved in (3.2, step 3). No row ever names a file that is not committed (I2).
3. **Repair** (④'s owner rule, with the recorded fingerprint), for every page any row of this receipt names (current or earlier versions):
   - **File missing:** filled from the backup's copy whenever that copy is self-consistent (its bytes match its `sha256`). This is ④'s rule, **extended** to copies listed in `damaged_pages` (④ used only copies that match their own record; a damaged copy matches its own bytes but not the original's fingerprint): something is better than nothing (C10). The rows keep their recorded fingerprint, or, when they had none, get the backup's recorded fingerprint, so a damaged copy stays marked as damaged and a later backup can still repair it.
   - **File present, a fingerprint recorded on the phone:** repaired when its bytes differ from that fingerprint, and only from a copy whose bytes match it (so never from a `damaged_pages` copy). A backup whose copy differs from it cannot repair it; the page is counted under "Couldn't be restored" only when it needs a repair. This narrows ④'s rule in exactly the case ④'s plan foresaw (a backup that recorded damaged bytes can no longer replace a good file), and, with Q4 (a), for pages already damaged before this build's first start (3.4).
   - **File present, no fingerprint on the phone:** compared with the backup's recorded fingerprint (for a page in `damaged_pages`, its `recorded_sha256`, not the hash of the damaged bytes). Equal: the file is intact, nothing is copied, and its rows get that fingerprint. Different: repaired only from a copy whose bytes match the recorded fingerprint (④'s rule; a damaged copy never matches), else counted under "Couldn't be restored"; after a repair its rows get that fingerprint.
4. **Counted** (both sub-rows sit under "Already on this phone", do not overlap, and together count every receipt that differs; C9). A receipt **differs** when ④'s comparison finds a difference (any value or its current content) or step 1 added a version. A differing receipt is counted under:
   - **"Different, backup's in History"** when the backup's current content differs from the phone's (or a version was added) and every content of the backup is now among the receipt's contents (added now, or already an earlier version);
   - **"Different, phone's kept"** otherwise: only something a version does not hold differs (the trash state, a date, the source), or a content of the backup could not be added.
5. **Phase B re-checks under the lock:** the phone's contents are read again (`findHistoryByUuid`), and steps 1–4 are computed again, so a change between phase A and phase B is respected; a staged file whose page id the phone now names is not moved.

- **The preview** (the question) computes both sub-rows from the index and one database query, without reading files, assuming every page is available; for an intact backup with enough space they equal the result's.
- **Restoring the same backup twice** adds nothing the second time and shows the same rows. A backup made on this phone, restored after later edits, adds nothing (its contents are earlier versions here, with Q1 (a)) and counts the receipt under "Different, backup's in History".
- **Fingerprints a restore writes, per Q4:** with (a), as written above, a fingerprint a restore writes is final, also one from a v1 backup (taken from the bytes at that export, like the first-start backfill). With (b), the archive also lists the pages whose fingerprint was taken later (one more key per receipt), and every fingerprint a restore gives a page that had none is marked "taken later" unless the backup records it as taken when the page was saved; pages from a v1 backup are always marked; repairs of marked pages follow ④'s rule (the backup's `sha256`). With (c), the archive also lists the pages that had no fingerprint, a restore writes none for them nor for any page from a v1 backup, and a page without one keeps none after a fill, an equal comparison or a repair (④'s rule unchanged for it).
- **The leftover rule** (④) covers every file committed now (`pages` and `other_pages`).
- **Crash or process death** in phase B: as ④ (5.8), plus 3.6's add markers for new files of added versions; a leaked file that was present before is never marked and so never deleted by the next start.

### 6.5 Older formats, fixtures and tests

- **v1 stays readable forever:** its frozen reader maps a v1 receipt to the model with no versions and empty `other_pages`, `left_out_pages` and `damaged_pages`; 6.4 then applies, with its v1 rule for left-out pages. `format-v1.zip` and `ArchiveFormatV1FixtureTest` stay unchanged and keep passing.
- **v2 fixture:** `app/src/test/resources/archives/format-v2.zip` (synthetic content only), generated once by the v2 writer through a temporary generator test (in its own commit, then removed, as in ④): receipts with and without earlier versions, every reason, `other_pages`, `left_out_pages`, `damaged_pages`, a version without pages, a trashed receipt, a receipt without pages. `ArchiveFormatV2FixtureTest` restores it and checks every value, forever.
- A v3 app refuses `format_version` 3 and above ("made by a newer version"), as today.
- `ArchiveColumnCoverageTest` (6.6), `ArchiveReadmeTest` (README v2), `ArchiveRoundTripTest` (section 8).

### 6.6 Column mapping (schema v3)

| Column | In the archive |
|---|---|
| `receipt_pages.sha256` | the page's `"sha256"`; for a damaged page, `"recorded_sha256"` in `"damaged_pages"` |
| `receipt_versions.id` | not exported (local row id); sets the order of `"versions"` with `kept_at` |
| `receipt_versions.receipt_id` | implied by nesting in `"versions"` |
| `receipt_versions.kept_at` | the version's `"kept_at"` (UTC) |
| `receipt_versions.reason` | the version's `"reason"` |
| `receipt_versions.note` | the version's `"note"` |
| `receipt_version_pages.id` | not exported (local row id) |
| `receipt_version_pages.version_id` | implied by nesting |
| `receipt_version_pages.page_index` | the position in the version's `"pages"` |
| `receipt_version_pages.file_name` | the page id in the version's `"pages"` plus the extension of its page object |
| `receipt_version_pages.sha256` | as `receipt_pages.sha256` (the same for every row naming that file, I3) |

### 6.7 `README.txt`

Updated: current `format_version` 2; the four new keys; `page_count`/`image_bytes` count every image entry; History (what a version is, `kept_at`, every `reason`); the recorded SHA-256 and, for pages saved before the app recorded one, that it was taken from their bytes later (Q4); `left_out_pages` and `damaged_pages`; restore's merge (the phone's receipt stays as it is; a backup's differing content is added to its History; missing pages are filled; damaged pages are repaired only to their recorded bytes; restoring twice adds nothing); section 9 gets "2 — earlier versions of each receipt and the pages only they use (`versions`, `other_pages`), pages left out (`left_out_pages`) and damaged pages (`damaged_pages`); a page's SHA-256 is the one the app recorded".

---

## 7. Screens, navigation and strings

### 7.1 Navigation

Three new Navigation 3 keys (C11), each `@Serializable`, restored with the back stack after process death:

| Key | Opened from | Closes when |
|---|---|---|
| `ReceiptPagesKey(receiptId)` | "Pages" (only on top of `ReceiptDetailKey`) | Room reports the receipt gone or in the trash (then the receipt screen beneath closes too, as today) |
| `ReceiptHistoryKey(receiptId)` | "History" on the Pages screen (on top of `ReceiptPagesKey`) or in the expanded info strip (on top of `ReceiptDetailKey`) | as above |
| `ReceiptVersionKey(receiptId, versionId)` | a History row | as above, or the version row is gone; after "Restore pages" the app pops back to the screen History was opened from; after "Restore note" it pops back to the receipt screen (also closing the Pages screen when History was opened there) |

- The version screen is `ReceiptDetailScreen` in a third mode (`DetailMode.VERSION`).
- The open helpers follow `openReceipt`'s double-tap guard; the 350 ms tap guard covers the new screens, dialogs, the full-screen page and the messages (④b).
- `AppContent`'s remembered "strip expanded" flag applies to the active mode only; version mode opens collapsed.

### 7.2 Layout details

- **Viewer band** (`ReceiptDetailScreen.Viewer`): the band that today keeps the pill off the page is present for every receipt in active mode; the pill stays centred; "Pages" (`AppButtonStyle` tonal, small, `ic_pages`) sits at its end, 48 dp touch target; at very large font the band grows (pill above "Pages" if they would overlap). During an add, "Pages" swaps its icon for a spinner of the same width (as "To gallery" in ④c) and stays enabled. Not shown in trashed and version modes.
- **"History" in the info strip:** active mode, expanded, only when the receipt has earlier versions: a small tonal button at the start, as the last item of the strip's scrolling text (after the note, or after the time lines when there is no note), so it scrolls with the text when the strip is capped and never pushes the fixed button row; it consumes its own tap (the strip's toggle never sees it), 48 dp target.
- **Pages screen** (`ui/pages/`): `LazyVerticalGrid`, adaptive columns (min about 150 dp; one column below that, so tiles are never narrower than about 140 dp at 200 %); tile = a 3:4 frame with the page fitted on the desk colour (the shared thumbnail look: 2 dp corners, hairline, dimmed in dark mode), footer below on the surface colour: handle `ic_drag` (new), the number (700, tabular), bin `ic_trash` (48 dp targets). Drag starts on the handle only (`detectDragGestures` on the handle; no long press), the lifted tile drawn above the others with a 2 dp accent outline and 1.04 scale, the others animating (`animateItem`), auto-scroll near the grid's edges, the order committed on release. TalkBack: each tile is one node "Page 2 of 3" with custom actions "Move earlier", "Move later" (only where possible) and "Delete page 2". The header line uses the list's date and time format. The bottom bar is a new small component next to `CaptureBar` (same height, line and saving indicator, tonal buttons). New icons `ic_history`, `ic_drag`, drawn in the design's stroke style.
- **Full-screen page** (tap on a tile): a layer inside the Pages entry (saveable state), reusing `ZoomablePage`; Back closes it.
- **History screen** (`ui/history/`): rows like the trash rows (80 × 106 dp thumbnail, top-cropped), name 700, time, "3 pages · note" one line, "Same as now" in faded ink; whole row one click target.
- **Version mode strip:** neutral banner (surface-variant, not the trash's red), note, restore buttons tonal and full-width, stacked when both show.
- **Confirm dialog** "Delete page 2?": `ConfirmDialog` with the page as its thumbnail, `ConfirmStyle.Ink`.

### 7.3 Strings (proposal)

| Name | Text |
|---|---|
| `detail_pages` | Pages |
| `detail_pages_saving` | Pages, saving (TalkBack, while an add runs) |
| `detail_history` | History (the expanded strip's button) |
| `pages_title` | Pages |
| `pages_header` | Receipt from %1$s · %2$s ("Receipt from Tue, Nov 3, 2026, 7:10 PM · 3 pages"; the count from `receipt_page_count`) |
| `pages_empty` | No pages |
| `pages_history` | History |
| `pages_add_scan` / `pages_add_photos` | Add scan / Add photos |
| plurals `pages_saving` | Saving page… / Saving %d pages… |
| `pages_saving_description` | Saving pages (TalkBack) |
| plurals `pages_added` (quantity: added) | Added as page %1$d. / Added as pages %1$d to %2$d. ("Added as pages 3 and 4." for two, via a separate `pages_added_two`) |
| plurals `pages_added_elsewhere` | Added %1$d page to the receipt from %2$s. / Added %1$d pages to the receipt from %2$s. (%2$s: date and time, as in `pages_header`) |
| plurals `pages_save_failed` | Couldn't save the page. / Couldn't save the pages. |
| plurals `pages_scan_failed_elsewhere` | Couldn't save the scanned page for the receipt from %2$s. Scan it again. / Couldn't save the %1$d scanned pages for the receipt from %2$s. Scan them again. |
| plurals `pages_add_photos_failed` | Couldn't add the photo. Try again. / Couldn't add the photos. Try again. |
| plurals `pages_photos_failed_elsewhere` | Couldn't add the photo to the receipt from %2$s. Try again. / Couldn't add the %1$d photos to the receipt from %2$s. Try again. |
| plurals `pages_no_space_scan_elsewhere` | Not enough space for the scanned page of the receipt from %2$s. Free %3$s, then scan it again. / Not enough space for the %1$d scanned pages of the receipt from %2$s. Free %3$s, then scan them again. |
| plurals `pages_no_space_photos_elsewhere` | Not enough space for the photo for the receipt from %2$s. Free %3$s, then try again. / Not enough space for the %1$d photos for the receipt from %2$s. Free %3$s, then try again. |
| `pages_free_some_space` | some space (%3$s above when the amount is unknown: "Free some space, then …") |
| `pages_add_unsupported` | Nothing added. Only JPEG, PNG, WebP and HEIC are supported. |
| `pages_no_space_title` / `pages_no_space_free` | Not enough space / Free %1$s, then try again. |
| `pages_tile_description` | Page %1$d of %2$d (TalkBack) |
| `pages_delete_description` | Delete page %1$d (TalkBack) |
| `pages_move_earlier` / `pages_move_later` | Move earlier / Move later (TalkBack actions) |
| `pages_only_page` | Add another page first, or move the receipt to the trash. |
| `pages_move_failed` | Couldn't move the page. Try again. |
| `pages_delete_failed` | Couldn't delete the page. Try again. |
| `delete_page_dialog_title` | Delete page %1$d? |
| `delete_page_dialog_message` | You can bring it back from History. |
| `delete_page_dialog_confirm` | Delete |
| `history_title` | History |
| `history_empty` | No earlier versions |
| `history_reason_pages_added` | Before adding pages |
| `history_reason_page_deleted` | Before deleting page %1$d |
| `history_reason_pages_moved` | Before moving pages |
| `history_reason_note_edited` | Before editing the note |
| `history_reason_pages_restored` | Before restoring pages |
| `history_reason_note_restored` | Before restoring the note |
| `history_reason_backup` | From a backup |
| `history_row_detail` | %1$s · %2$s ("3 pages · Warranty 2 years") |
| `history_same_as_now` | Same as now |
| `version_no_note` | No note |
| `version_restore_pages` / `version_restore_note` | Restore pages / Restore note |
| `version_same_as_now` | Same as now. |
| `version_pages_restored` / `version_note_restored` | Pages restored. / Note restored. |
| `version_restore_failed` | Couldn't restore. Try again. |
| plurals `version_takes_out` (quantity: pages taken out) | Restoring takes out the current page %s. You can bring it back from History. / Restoring takes out the current pages %s. You can bring them back from History. (%s: the receipt's current page numbers, the locale's list, "4 and 5") |
| `backup_panel_back_up_detail` (text changed, C15) | One ZIP file of every receipt, including the trash and History. It isn't encrypted. |
| `stat_pages_only_in_history` | Pages only in History |
| `stat_damaged_pages` | Damaged pages |
| `stat_differing_in_history` | Different, backup's in History |

Reused: `scan_hint_*`, `scan_unavailable_*`, `import_picker_unavailable_*`, `receipt_page_count`, `delete_dialog_cancel`, `snackbar_dismiss`, `detail_page_unavailable`, `stat_differing` ("Different, phone's kept": unchanged text; it now counts only differing receipts whose difference History does not keep, C9).

Every text follows the UI text rule: a title plus at most one or two short lines saying what happened and what the user can do; "Try again" only where retrying can succeed (a re-pick, a transient failure; not for a scan, whose result is gone, and not for full storage).

---

## 8. Tests

All under `./gradlew assembleDebug testDebugUnitTest`; every screenshot is opened and checked (layout, clipping, overlap, dark-mode contrast).

| Test | Proves |
|---|---|
| `MigrationTest` (extended) | v2 from `2.json` with realistic rows (scans; imports with and without a photo time; notes with line breaks and non-ASCII; NULL notes; trashed and active receipts; a receipt without pages; pages inserted out of order; an id gap; the highest id deleted): `runMigrationsAndValidate(3, MIGRATION_2_3)` passes; **every v2 column of every row unchanged, `deleted_at` unchanged for every row, NULL included** (③c); `sha256` NULL everywhere; both new tables empty; the file opens with the real `ReceiptDatabase`; a new receipt's id is above the highest ever used; `ON DELETE CASCADE` removes versions and their pages with the receipt. Chained 1 → 3. **A real v2 file from the current `main` code** (`app/src/test/resources/databases/v2-from-main.db`, synthetic content only, made before the version bump by a temporary generator test through the real v2 `AppContainer` and repository, committed in its own early commit, the generator then removed): `user_version` 2 and v2's pinned hash asserted, then upgraded through the real start path (safety copy `0001-v2-to-v3` first), every value checked. A migration that throws, and one that fails Room's validation, leave v2 with every row and a complete copy. `1.json` and `2.json` still validate. |
| `SchemaIdentityHashTest` | v1 and v2 pins unchanged; v3 pinned. |
| `DatabaseBackupTest`, `DatabaseOpenFailureTest` (updated) | Copy label `v2-to-v3`; the "newer build" case writes `user_version` 4. |
| `ReceiptPageAddTest` (new) | Scan and import adds append in order, each file byte-identical to its source, `sha256` = the file's, one earlier version (`pages_added`), `updated_at` = the clock, `captured_at`/`added_at`/`source` unchanged (also an import with an earlier photo time); a scanned non-JPEG, an unsupported or unreadable photo, a failing header → nothing changed, staging gone; not enough space (free-space check and `ENOSPC`) → `NoSpaceException` with the amount; gone receipt → `Gone`, nothing in `receipts/`; a receipt moved to the trash meanwhile → committed; FAILED before and after the moves (seam) → files and markers kept, no query; a failing insert → moved files deleted only after `rowsNamingFile` = 0, markers removed; a failing proof query → files and markers kept; **a target name that already exists** (seam) → the add fails before any marker is written, and the existing file is still byte-identical after a restart with `finishPendingPageAdds` (no marker ever names it); a failure after some moves deletes only the files this add moved in; cancellation before the commit → nothing; it holds the lock only for its commit. |
| `PageAddJobsTest` (new) | One add per receipt at a time; it survives leaving the screen; its outcome is shown once on the screen on top with the right text (that receipt's Pages or receipt screen, or another screen naming the receipt); "Move to trash" is disabled and "Pages" shows its spinner but still opens the Pages screen (which shows the save) for that receipt while it runs, also after the receipt screen is reopened; the other-screen texts name the receipt with date and time, use the right plural, keep "Scan it again." / "Try again." and show not enough space as a message, not a dialog. |
| `PendingPageAddsTest` (new) | A marker whose file no row names → file and marker deleted; whose file a current or version row names → marker only; whose receipt is gone → file (if any) and marker deleted; empty marker directories removed; invalid names left alone; FAILED or a failing query → stops, keeps everything; **not run in a start that upgraded**; runs after `finishPendingDeletes`, before the purge; a file without a marker is never touched. |
| `ReceiptContentChangeTest` (new) | Delete, move, restore pages, restore note, note edit: exactly one earlier version with the previous content and reason, the new current content, `updated_at`; **no file deleted, created or changed** (every file under `receipts/` byte-identical, same set); `Changed` when the expected list differs; the last page cannot be deleted; **delete, move, restore pages, restore note and a note save on a receipt in the trash → `Gone`, nothing written** (③c's note rule), while an add that started before the move commits; no-op changes (a move to the same place, a restore of equal content, the same note) keep nothing and leave `updated_at`; restoring pages keeps the current note and vice versa; a version of another receipt → `Gone`; moves in one visit join one version, and a delete, add, restore or note save in between ends the joining; invariants I1–I4 after a random sequence of changes (fixed seed). |
| `PageHashBackfillTest` (new) | NULL hashes of current and version rows of the same file become the file's SHA-256; a missing or empty file keeps NULL, is not fetched again in the same run (cursor) and is retried at the next start; runs in a start that upgraded; does not interleave with a repair of the same file (seam); a save waits at most one file. |
| `ReceiptDeleteTest`, `TrashPurgeTest` (extended) | A permanent delete and the purge of a receipt with earlier versions remove the version rows and **every file, including pages only earlier versions use** (`File.exists() == false`); other receipts' files byte-identical. |
| `ReceiptRepositoryConcurrencyTest` (extended) | An add's commit, a page delete and a restore commit of the same receipt serialize; an export during adds, deletes, moves and restores writes a consistent backup whose every file matches its row. |
| Archive JSON and reader unit tests | v2 writer and strict reader: every new key, types, ordering, references (an unknown id, a duplicate in a version, an id in both `pages` and `other_pages`, an unused `other_pages` entry, a `left_out_pages` id that appears elsewhere, a `damaged_pages` id not in the pages or with `recorded_sha256` equal to its `sha256`, an unknown reason, entry numbering) → damaged; v1 still parsed by its frozen reader. |
| `ArchiveExportTest` (extended) | Versions and `other_pages` with the right entries; a repeated id within one version list dropped and counted; **a page whose bytes no longer match its fingerprint is exported with its actual bytes and listed in `damaged_pages`** with the recorded fingerprint and counted; an unreadable page is left out, removed from every list and listed in `left_out_pages`; a page without a fingerprint gets the hash of its bytes; the export never writes to the database. |
| `ArchiveRestoreMergeTest` (extended) | Same content on the phone (current or earlier) → nothing added; a differing note or page list → one "From a backup" version with `kept_at` = the backup's `exported_at`, the phone's content, trash state, columns and `updated_at` unchanged; the backup's own earlier versions added as "From a backup" with their `kept_at`; the same content twice in a backup → added once; restoring twice → nothing; a backup made on this phone before later edits → nothing; a trash-state-only difference → counted as "Different, phone's kept", no version; a content difference whose content is added or already an earlier version → "Different, backup's in History"; the two sub-rows never count the same receipt and together equal ④'s count of differing receipts (plus receipts that only gained versions); the example of 1.6 (B, C, D) gives 2 and 1; new files staged, committed with markers and verified; **a new file damaged or missing in the backup, or without space** → only the contents that need it are not added, counted as could not be restored, no row names a missing file; **a target name that already exists without a row** → no marker written, used when identical (its new rows get the backup's recorded fingerprint), left untouched and its contents not added when different, and still byte-identical after a crash and restart; a version restored from a backup that is dated between two local versions does not change which page "Before deleting page n" names; a v2 `left_out_pages` page and **a v1 backup that left out an unreadable page** (the v1 fixture, or a v1 archive from the test support code) → no version; the preview's counts equal the result's for an intact backup. |
| `ArchiveRestoreRepairTest` (extended) | A missing file is filled from any self-consistent copy, also a `damaged_pages` one, and keeps its recorded fingerprint; a present file differing from its fingerprint is repaired only from a copy matching it; a copy with another hash never replaces a present file (④'s residual-risk case); a page without a fingerprint follows ④'s rule and then gets the hash; **a good phone file without a fingerprint whose backup page is listed in `damaged_pages` is compared with `recorded_sha256`, counts as intact (not "Couldn't be restored") and gets that fingerprint**; a new file listed in `damaged_pages` gets `recorded_sha256` in its rows, in a receipt added from scratch and in an added version; **pages only earlier versions use are repaired too**. |
| `ArchiveRestoreLeftoverTest`, `ArchiveRestoreFailureTest` (extended) | The leftover rule with `other_pages` files; phase B interrupted after a version file was moved and before its transaction → the start-up cleanup deletes it; restoring again adds the version. |
| `ArchiveRoundTripTest` (extended) | Export → restore into an empty phone gives identical receipts, pages, fingerprints, versions (`kept_at`, `reason`, note, order), damaged pages with their recorded fingerprint, and byte-identical files, also for trashed receipts and receipts without pages. |
| `ArchiveFormatV1FixtureTest` (unchanged), `ArchiveFormatV2FixtureTest` (new), `ArchiveColumnCoverageTest`, `ArchiveReadmeTest` | Every value of each fixture, forever; section 6.6; README v2. |
| `ReceiptPagesViewModelTest`, `ReceiptPagesScreenTest` (new) | The header names the receipt; the grid in order; tapping a page opens it full screen; delete → the question (Cancel writes nothing; Delete deletes that page); the only page's bin shows its message; dragging by the handle commits (touch input), dragging elsewhere scrolls and moves nothing; TalkBack actions move and delete; failures return the tile and show their texts; Add scan / Add photos through fake launchers (as `HomeScreenTest`): "Saving page…", controls disabled, the new pages at the end, "Added as page 3.", each failure text, whether it stays, the "Not enough space" dialog; the first-scan hint once; F3 dialogs; "History" only with earlier versions, and the bar's layouts; the screen closes when the receipt is gone or in the trash; the question survives rotation. |
| `HistoryViewModelTest`, `HistoryScreenTest` (new) | Rows newest first with names (page numbers for deletes, found against the next version made on this phone or the current content, also with a backup version dated between them), thumbnails (the deleted page), times, counts, note lines and "Same as now" from a fixed clock; a row opens its version; the empty state. |
| `ReceiptDetailScreenTest`, `ReceiptDetailViewModelTest` (extended) | "Pages" in the band opens the Pages screen, shows a spinner during an add and still opens it, disabled during a gallery save, absent in trashed and version modes; the viewer follows its page after a delete or move. Version mode: banner, note or "No note", "Restore pages" / "Restore note" / "Same as now." as their contents differ, no "Restore pages" for a version without pages; "Restoring takes out the current page 4. You can bring it back from History." only when the current pages include pages the version lacks; "Restore pages" pops to the screen History was opened from and "Restore note" to the receipt screen, each with its message; a failure shows its text. Active mode: the expanded strip's "History" shows only with earlier versions, opens History and does not collapse the strip. |
| `NavigationTest`, `NavigationRestorationTest`, `DoubleTapTest`, `TransitionTapTest` (extended) | List → receipt → Pages → History → version → Restore pages → Pages with the message; receipt → expanded strip → History → version → Restore note → receipt with the note and the message (also from Pages → History, closing the Pages screen); Back at each step; every new key restored after process death (nothing popped while OPENING); **a scan or picker result delivered after process death while the database is OPENING, also in a start that upgrades, reaches the Pages entry once it is READY**; double taps open one screen. |
| `StatRowsTest`, backup surface tests (updated) | "Different, backup's in History" and "Different, phone's kept" in question and result, disjoint, summing to the differing receipts; "Pages only in History" as its own row and "Damaged pages" (no advice line) in the export result. |
| `ManifestPermissionsTest` | Unchanged allowlist. |
| Screenshots (Roborazzi), light and dark | Receipt screen with the band and "Pages" (one page, several pages, during an add, 200 % font at normal and narrow width); Pages (one page, five pages including a long receipt, no pages, while saving, a tile being dragged, the only-page message, the bottom bar with and without History, 200 %); the full-screen page; "Delete page 2?"; History (every name, "Same as now", a version without pages, empty, 200 %); version mode (both buttons, one, "Same as now.", collapsed and expanded, 200 %); restore question and result with both "Different" sub-rows; export result with "Pages only in History" and "Damaged pages"; the expanded strip with "History"; version mode with the "takes out" line; other-screen add messages on the list at 200 %; the Backup panel. |

**Only verifiable on the phone:** the real upgrade of the owner's database; the real scanner and photo picker returning into the Pages screen; dragging by the handle and scrolling one-handed on a real touch screen. **Only verifiable by tests:** a failed or interrupted migration, interrupted adds and their cleanup, the backfill, damaged pages in an export, every merge and repair rule; the PR description says so.

---

## 9. Manual test on device (planned PR text)

This step changes stored data, so it starts with explicit survival checks (`docs/DECISIONS.md`, "Repository and workflow"). Every change is made to a test receipt created in step 1 **before** installing, so it is a receipt from before the upgrade, and the owner's real receipts are only looked at.

**Before installing:**

1. Count the receipts in the list (scroll to the end) and in the trash, or take screenshots. Open one real receipt with several pages and a note and take a screenshot. Then, still in the installed app, scan a two-page test receipt and give it the note "Old test".

**Install and check the upgrade:**

2. Install the CI APK **over** the existing app (do not uninstall) and open it. The list and the trash show the same receipts, numbers, order, dates and notes (plus "Old test"). The real receipt from step 1 shows the same pages, note and time lines, and a "Pages" button below the page. If an error screen appears, do not uninstall; report it.

From now on install only builds from this PR or, after it is merged, from `main`.

**Pages on the receipt from before the upgrade:**

3. Open "Old test", tap **Pages**: the top says "Receipt from <its date and time> · 2 pages". Tap **Add scan** and scan one page: "Added as page 3." shows and the page is there.
4. Tap **Add photos** and pick two photos: "Added as pages 4 and 5." and they are pages 4 and 5, in the order you tapped them.
5. Holding the phone in one hand, scroll the grid by its pages: nothing moves. Then drag page 5 by its handle ⠿ to the front: it becomes page 1. Go back: the receipt shows the new order ("1 / 5").

Afterwards "Old test" can be moved to the trash and deleted permanently.

**PR note:** the safety copy, a failed migration, the fingerprint backfill, deleting a page, History and restoring pages or a note, interrupted page adds, damaged pages in an export, restoring older and newer backups and every merge and repair rule are covered by tests only (section 8). No backup is made in this test, so the new backup format is not frozen before the PR is merged.

---

## 10. Risks

- **R1 The second real migration.** `ADD COLUMN` and two new tables only, no row touched, one transaction rolled back on any failure; the safety copy first; a real v2 file from `main` upgraded through the real start path; explicit before-and-after checks on the phone. v3 is frozen once installed.
- **R2 The archive format v2 is frozen** once the owner holds one v2 backup. Mitigations: strict reader, committed v1 and v2 fixtures, README test, coverage test, reviews; the phone test makes no backup.
- **R3 Storage and backup size grow** by every deleted page (with Q1 (a)); the Backup panel says History is included; deleting a receipt permanently frees everything of it.
- **R4 A page deleted for privacy is not gone** (with Q1 (a)): it stays in History and in backups until its receipt is deleted permanently (Q1 says so).
- **R5 Dragging is custom code** (no library): gesture and scrolling bugs are possible; the handle-only drag keeps scrolling safe; TalkBack actions give a second way; touch-input tests and the phone test cover it.
- **R6 Results of the scanner or picker after a process restart** must reach the Pages screen; registry behaviour and a restoration test cover it (3.2). An add interrupted while copying is lost like an unsaved scan today (nothing said it was saved).
- **R7 Fingerprints of pages saved before this build** (Q4 (a)): one taken from damaged bytes makes that damage permanent for restore (an older backup's good copy can no longer replace it); missing pages are still filled. The first start after the update reads every page once in the background; it never blocks the screen or a save for more than one file.
- **R8 Power loss right after a change.** A committed transaction can be rolled back (③'s accepted case): an add's files then stay without rows (leaked; removed with the receipt; a restore never overwrites such a file, 6.4); a restore or page delete is undone as a whole. Accepted.
- **R9 Wrong clocks** order History oddly; nothing is lost.
- **R10 Backups restored in the wrong order** (for example on a new phone, the Dec 1 backup and then the Dec 5 one): the phone wins, as ④ decided, so each receipt keeps the Dec 1 content and gets the Dec 5 content in History, to be restored receipt by receipt. Before ④d the Dec 5 content was lost in this case; letting the newer content win would change ④'s owner decision and depend on the clocks of two phones, so this plan keeps it.
- **R11 Receipts counted by a restore or an export are not named** (as ④b decided for unreadable pages); History shows "From a backup" on each affected receipt.
- **R12 An older build after this one** cannot open v3; the phone test says to install only builds from this PR or `main`.
- **R13 Existing tests change:** insert signatures (hashes), the export snapshot query, the viewer band and the Backup panel screenshots, the newer-build version number. Expected and listed in section 8.

---

## 11. Questions for the owner

- **Q1 How long History keeps earlier versions, and whether backups carry them.** Every change keeps the receipt as it was before (its pages and note). (a) Keep them as long as the receipt exists, include them in every backup, and offer no way to delete them one by one: every change can be undone at any time and losing the phone loses no version; a page added by mistake (for example a private photo) and then deleted stays in History and in backups until the receipt is deleted permanently. (b) As (a), plus "Delete this and earlier versions" on an earlier version, after a red "can't be undone" question (it also deletes the older versions of that receipt that had nothing to do with the mistake). (c) Delete them automatically 30 days after the change, like the trash; the delete question then says "for 30 days". (d) As (a), but backups hold only each receipt's current pages and note; a receipt restored on a new phone starts without History (the Backup panel's line then stays "One ZIP file of every receipt, including the trash. It isn't encrypted.", and the export's result has no "Pages only in History" row). **Recommended: (a)**, because it keeps the roadmap's promise ("any edit can be rolled back") without a time limit, adds no new deletion inside a receipt, and costs only the files of deleted pages; (b) can be added later as its own small step without a schema change. What I checked: the app's only automatic deletions today are finishing deletes you confirmed and the 30-day trash purge, both at start-up only (③c); page files are never copied for versions; you chose that backups include the trash (③c Q2); conventions: Google Docs keeps version history as long as the document exists and lets a personal account delete "this and older versions" or all history, permanently (Google Docs Editors Help), Google Drive keeps older versions of uploaded files 30 days or 100 versions unless pinned, Dropbox's free plan keeps 30 days (their help pages).

- **Q2 What the receipt screen shows as source and times once pages are added later** (the roadmap's open note). (a) Unchanged: the receipt keeps the source and times of its first save ("Scanned …", or "Photo taken …" and "Imported …"); when and how its pages or note changed is in History. This departs from your ③a rule for photos added later: an added photo with an earlier photo time does not make "Photo taken" earlier, and a photo added to a scanned receipt still reads "Scanned …". The receipt never moves in the list because of an edit. (b) As (a), but adding photos to an imported receipt makes "Photo taken" the earliest photo time of all its photos, as when photos are combined at import; the receipt can then move down the list, and deleting that photo or undoing the add does not change it back. (c) Each page records whether it was scanned or imported and when it was added (stored for good and in backups); the band below the page shows it next to the pill, for example "Imported Mon, Nov 30, 2026" (at normal font in one line: the page's text at the start, the pill in the middle and, with Q3 (a), "Pages" at the end; at very large font the band takes two lines, the page's text above the pill and "Pages", and the page gets that much smaller). **Recommended: (a)**, because an added page is a correction rather than a new capture, the list order stays stable, and no new data is stored. What I checked: your decisions "an imported receipt's captured_at is the photo's own capture time … with several combined photos the earliest valid photo time" (③a) and "No per-page photo time for now"; the schema rule; the strip's time lines (`receiptTimeLines`); conventions: Google Keep shows only the last "Edited" time, and Google Drive's details show one created and one modified date per file, not per part.

- **Q3 Where "Pages" sits on the receipt screen.** (a) A small "Pages" button below the page, beside the "1 / 3" pill, in the band that already keeps the pill off the page; one-page receipts get that band too (their page gets about one button's height smaller); the info strip stays as it is; History opens from the Pages screen's bottom bar and from a "History" button under the note in the expanded info strip. (b) A fourth button in the info strip next to "Edit note"; four buttons do not fit one row on a 411 dp phone at normal font size (three just fit), so the strip needs two rows and every receipt's page gets smaller. (c) "Edit note" becomes "Edit", which opens a short sheet with "Note", "Pages" and "History"; editing a note takes one more tap. **Recommended: (a)**, because it costs the least space on the receipts you look at most, keeps every action one tap away and near the thumb, and puts the page control next to the page counter. What I checked: ④c's measured strip (three buttons fit one row at 411 dp, two rows at 320 dp); the viewer's code reserves room for the pill so it never covers the page, which keeps ④b's rule that nothing sits over the image; ④b's finding that a bare icon was not recognised; a labelled button in the top bar next to "Move to trash" does not fit from about 1.3× font size (an estimate from the button sizes).

- **Q4 Fingerprints for pages saved before this update.** From now on each page gets a fingerprint (SHA-256) when it is saved; the export uses it to notice a page that changed later, and restore repairs a page only back to it. For pages already on the phone: (a) take their fingerprint from their bytes at the first start of this build; from then on the fingerprint decides, also for them. This narrows your ④ repair rule in one case: a page that was already damaged before that start keeps its damage, because an older backup's good copy no longer matches its fingerprint. (b) Take it the same way but mark it as "taken later": the export uses it to notice later damage, and restore keeps your ④ rule for these pages (one more stored mark per page, also in backups). A fingerprint that a restore gives a page which had none, or that comes from a backup made before this update, gets the same mark. (c) Give them no fingerprint: they keep today's rules, and the export cannot notice damage to them. A restore gives them none either (also when it fills or repairs them), so they keep today's rules after a restore too; only pages saved from now on, or restored with a fingerprint recorded when they were saved, have one. Missing pages are filled from a backup in every option, as today. **Recommended: (a)**: one rule for every page; the case it gives up needs storage damage to a file the app wrote once and never changed, before the first start of this build. What I checked: your ④ decisions (repair a page whose file is missing or whose SHA-256 differs, from a copy that matches the backup's own record; the known gap closed by ④d storing a SHA-256 when a page is saved); ④'s plan, which planned that a repair copy must then also match the stored hash; that the app never rewrites a page file (I1); the roadmap's wording "when the page is saved", which pages from before this update cannot meet.

---

## 12. Coordinator decisions (for the owner to approve or comment on)

- **C1 A version is the receipt's content:** its pages in order and its note. Its dates, source and trash state are not versioned. Moving to or out of the trash, restore's page repairs and the fingerprint backfill keep no version.
- **C2 Every saved change keeps the content before it,** except changes that change nothing: adding pages (one version per add), deleting one page, moving pages (all moves in one visit to the Pages screen keep one version), saving a changed note, restoring. An earlier version restores its **pages** or its **note** separately ("Restore pages", "Restore note", shown only where they differ from now), so undoing a page delete never replaces a note written later. Restoring asks no question, because it can itself be undone.
- **C3 The Pages screen saves each action at once** (no Save button), and added pages are committed like a new receipt's pages, because a scanned page should be stored the moment it is scanned (hard constraint 3) and an unsaved list could be lost when Android ends the app in the background.
- **C4 Deleting a page asks first** ("Delete page 2?" / "You can bring it back from History." / Cancel, Delete in dark, not red), as you chose for moving to the trash. A receipt keeps at least one page: the only page's bin says "Add another page first, or move the receipt to the trash.", and an earlier version without pages (possible only for a receipt restored without pages) offers no "Restore pages".
- **C5 Several picked photos all become pages,** in the order tapped (no "Combine / Import as N" question); the first-scan hint shows once, whether the first scan starts from the list or the Pages screen.
- **C6 `updated_at` records every content change** (as ③c defined); added pages get no "New" mark (F1 marks new receipts and trash restores only); the receipt screen gets no "Edited" line (it would appear on receipts whose note was saved before this update and suggest the update changed them).
- **C7 Pages and History only for receipts outside the trash;** restore from the trash first (as for Share, ④c Q3).
- **C8 Share and "To gallery" send the current pages;** an earlier version cannot be shared or saved; restore it first.
- **C9 Restore and History** (implements your ④ decision that restore adds the backup's state as an older version): contents are compared, not times; a backup content that equals any content on the phone adds nothing; each differing content is added to History as "From a backup", dated when it was current in the backup. The question and the result still count every receipt that differs, as you decided in ④, but in two sub-rows that do not overlap: "Different, backup's in History" (the backup's differing content is in that receipt's History) and "Different, phone's kept" (only the trash state or a date differs, which a version does not hold, or the backup's content could not be added). **This changes the approved row "Different, phone's kept"**, which in ④ counted every differing receipt, and the count also includes a receipt that differs only because the backup holds an earlier version the phone lacks (impossible in ④). A content that needs a page the backup lacks or that cannot be stored is not added and is counted under "Couldn't be restored". **A receipt added from scratch whose History-only page fails** is added without the versions that need it and counted under both "Added" and "Couldn't be restored"; this refines ④'s approved rule (a partly damaged backup adds the receipts whose images are all intact) and ③a's "no partial receipts", because its current pages are all intact and a later restore of a good copy adds the missing versions. An existing file is never overwritten by a restore except by the repair rule, and a file that existed before is never marked for cleanup; for a v1 backup, phone pages its receipt does not list count as left out, so they add no version.
- **C10 Damaged pages** (goes beyond your decision that the export compares every page, and **extends ④'s repair rule** in one case): a page whose bytes no longer match its fingerprint is **kept in the backup with its actual bytes** and marked damaged with its recorded fingerprint, because it is usually still readable and leaving it out would drop the only copy off the phone; the export's result shows "Damaged pages" without an advice line (which older backup could repair it cannot be told, and restoring one also brings back receipts deleted permanently since). A restore never uses a damaged copy to replace a page. It fills a **missing** page with it, which extends ④'s rule (④ filled only from a copy that matches its own record) because something is better than nothing, and keeps the page marked damaged so a later backup can repair it. A phone page without a fingerprint is compared with the damaged page's recorded fingerprint, not with the damaged bytes.
- **C11 Three new screens with their own navigation keys** (Pages, History, an earlier version); an earlier version is shown on the receipt screen in a read-only third mode with its restore buttons in thumb reach. History also opens from a "History" button in the expanded info strip (the last item of its text, under the note or the time lines); "Restore note" returns to the receipt screen, where the note shows, and "Restore pages" to the screen History was opened from; when restoring pages would take out current pages, the version screen names them by their current numbers and says they can be brought back from History.
- **C12 Interrupted page adds are finished at the next start** with intent markers in `filesDir/pending-pages/`, like delete markers: a file no row names is deleted only right after a query proves it, never in a start that upgraded the database, and never without a marker (not a sweep).
- **C13 New tables are created with `CREATE TABLE`;** hard constraint 8's "only `ADD COLUMN` or a table rebuild" is read as applying to existing tables, and its wording is clarified (13.3).
- **C14 While pages are being added to a receipt,** its "Move to trash" is disabled and "Pages" shows progress but still opens the Pages screen, which shows the save, as during a gallery save (④c); the add's result is shown on whatever screen is on top and names the receipt by date and time when that is not its own screen; leaving the screen does not stop it. Every other content change is refused for a receipt in the trash, extending ③c's rule that a note cannot change in the trash; only an add that started before a move to the trash still commits.
- **C15 Texts:** the Pages screen names its receipt and its buttons say "Add scan" / "Add photos" in a neutral style, and every add ends with "Added as page 3.", so a scan never lands silently in an old receipt; failures follow the list's and ④c's wording ("Couldn't save the pages." for scans, "Not enough space" with the amount, "Try again" only where it can help); on another screen one message names the receipt by date and time and says what failed ("Scan it again." for a scan); the export's result gets its own row "Pages only in History"; this changes one approved ④b text, the Backup panel's line, to "One ZIP file of every receipt, including the trash and History. It isn't encrypted.", because deleted pages now travel in backups.
- **C16 Roadmap:** ④d's note "Open: how CI builds the release APK" is about preparing the `0.1.0` release, not ④d's code; it moves to the roadmap's Releases paragraph, to be settled when that release is prepared (approving this plan approves the move).

---

## 13. Doc updates

### 13.1 `docs/DECISIONS.md` (by the step-④d PR, as implemented and reviewed)

- The owner's answers to Q1–Q4 and C1–C16, each marked as an owner decision or approved by the owner.
- "Database": schema version 3 (`sha256`, `receipt_versions`, `receipt_version_pages`; ADD COLUMN and CREATE TABLE; v1 and v2 pins unchanged, v3 pinned; the v2 fixture); the `VersionReason` strings.
- "Offline and storage": amend the file-layout entry (`filesDir/pending-pages/`); amend the "no automatic sweep" entry (the add-marker cleanup is a targeted retry like finishing deletes; with Q1 (b) or (c), deleting earlier versions is listed there too).
- "Backup archive": format v2; the recorded fingerprint compared on export; damaged pages kept and marked; the merge by content and the two "Different" sub-rows; the repair rule with the fingerprint (and Q4); mark ④'s known gap and residual repair risk as closed by ④d.
- "Receipt screen and navigation": the "whole receipts" entry is already marked superseded; add the Pages screen, History and the version mode, and "Pages" in the viewer band.

### 13.2 `docs/ROADMAP.md`

- ④d: its "Open" note about source and times records the answer to Q2; the release-APK note moves (C16); tick ④d as the last commit.
- Notes for later steps (only constraints that follow from facts ④d creates, and open questions; they become roadmap notes with this plan's approval):
  - ⑤ Constraint: every content change rewrites a receipt's page rows (their local ids change), and earlier versions share page files by page id. Open: how OCR results attach to pages so that they survive these changes.
  - ⑥ Open: whether manual corrections are part of a receipt's versions, and how restore treats them.
  - ⑦ Open: whether search covers earlier versions.
  - ⑤–⑦ Constraint (hard constraint 8): every migration test also asserts that the version tables and every `sha256` are unchanged.

### 13.3 Proposed `CLAUDE.md` changes (approving this plan approves exactly these)

1. Hard constraint 8, the migrations bullet. Now:
   ```
      - Migrations use only `ADD COLUMN` or a table rebuild (create new table, copy, drop old, rename); never `RENAME COLUMN` or `DROP COLUMN` (Android 11 ships SQLite 3.28: `RENAME COLUMN` exists but stays disallowed for simplicity; `DROP COLUMN` needs SQLite 3.35, i.e. Android 14).
   ```
   Proposed:
   ```
      - Migrations change an existing table only with `ADD COLUMN` or a table rebuild (create new table, copy, drop old, rename) and add a new table with `CREATE TABLE`; never `RENAME COLUMN` or `DROP COLUMN` (Android 11 ships SQLite 3.28: `RENAME COLUMN` exists but stays disallowed for simplicity; `DROP COLUMN` needs SQLite 3.35, i.e. Android 14).
   ```
2. Key facts table: `| Backup archive | `format_version` 2, documented in `app/src/main/assets/archive/README.txt` |`.
3. Status line: in the implementation PR's first commit, "④d Pages and version history — plan approved, in progress (docs/plans/step-4d-pages-version-history.md)"; as the last commit, "④d done (PR #<n>). V0 is complete; next: release `0.1.0`, then ⑤".

---

## 14. Subagents and order of work

- **Plan reviews:** an independent plan review (data safety) and a UX review (both opus, high) were done and applied in this revision. A Fable review remains optional (CLAUDE.md allows it for data-safety plans) and is worth it, because v3 and archive v2 are frozen with the owner's first install or first new backup.
- **Implementation:** opus, **xhigh**, in its own worktree. Commits, each with its tests green:
  0. The `v2-from-main.db` generator and the committed fixture (before anything changes), then the generator removed.
  1. Schema v3: entities, `MIGRATION_2_3`, `3.json`, the pinned hash, the migration tests, the database-backup and open-failure updates.
  2. Repository: hashes at save, `replaceContent` (no-op, joining moves, version ownership), note versions, add/delete/move/restore, `PageAddJobs`, intent markers and `finishPendingPageAdds`, `backfillPageHashes`, the start-up order, permanent-delete tests with versions.
  3. Archive v2: writer, strict reader, v1 reader kept, export comparison (`left_out_pages`, `damaged_pages`), restore merge and repair, the v2 fixture generator in its own commit, then `format-v2.zip` and the generator removed, README, coverage, round trip.
  4. UI: viewer band and "Pages", Pages screen (grid, handle drag, TalkBack actions, full-screen page, bottom bar, launchers, outcome host), History, version mode, navigation keys, strings, icons, backup rows and panel text, screenshots.
  5. Docs: section 13 (DECISIONS, ROADMAP, the approved CLAUDE.md changes).
- **Code review:** opus, high, with `git diff main`, CLAUDE.md, `docs/ROADMAP.md`, `docs/DECISIONS.md`, `docs/IDEAS.md`, `docs/DEV-ENV.md`, this plan, and the ③c, ④ and ④c plans.
- **UX review before the PR:** opus, high, per CLAUDE.md (every screen's exact text in order, each failure case, dark mode, very large font, one-handed; including a scan at the till with the app left on a Pages screen).
