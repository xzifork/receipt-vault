Draft — not approved

# Step ④d "Pages and version history": plan

- Branch: `feat/4d-pages-version-history`, started from `main` after ④c (PR #11) and the docs PR #12. This file is committed as `docs/plans/step-4d-pages-version-history.md` on that branch.
- Acceptance criteria: `docs/ROADMAP.md`, step ④d: pages can be added to, deleted from and reordered within a saved receipt; every change to a receipt keeps its previous version, so any edit can be rolled back; one PR with a schema upgrade, an explicit `Migration`, a migration test and the pre-upgrade safety copy.
- Builds on ② (`ReceiptFiles`, "leak rather than lose", the page file name `<page-id>.<ext>`), ③ (`storageMutex`, delete markers, `finishPendingDeletes`), ③a (the two-phase save, `ImageFormats`, the header check, `captured_at` of imports), ③c (`deleted_at`, `updated_at`, the safety copy, the purge, no automatic deletion in a start that upgraded), ④ (archive `format_version` 1, page ids, the repair and leftover rules, `permanentDeleteGate`), ④b ("Within Reach": the info strip, `ConfirmDialog`, `CaptureBar`, the tap guard, F2/F3) and ④c (Share, Save to gallery, start-up work only when the screen opens).
- **This step brings the second schema upgrade (v2 → v3) on the owner's phone and archive `format_version` 2.** Both are frozen once installed or once the owner holds one new backup. Implementation subagent: opus, **xhigh** (data safety: a migration, the archive format, restore merges). Review: opus, high. UX review: opus, high (also on this plan's screens before the owner answers). See section 14.
- No new library (drag to reorder is built on Compose Foundation), no new permission, no network.
- Sections 1–10 describe the recommended answer to every question in section 11; where another answer changes the design, section 11 says what changes.

Wherever this plan says "the receipt's content", it means **its pages in order and its note** (C1, section 12). Wherever it says "earlier version", it means the receipt's content as it was right before one saved change.

---

## 1. What the owner will see on the phone

Examples use **receipt B**: scanned Tue, Nov 3, 2026, 7:10 PM, 2 pages, note "Warranty 2 years". Dates and times are shown in the phone's format as today ("Tue, Nov 3, 2026, 7:10 PM").

### 1.1 After installing the new build

1. Nothing looks different at first: the same receipts in the same order, with their pages, notes and dates. On its first start the app makes its safety copy of the database and upgrades it (as in ③c); afterwards it records a fingerprint (SHA-256) of every stored page in the background (section 3.4). Nothing is shown for either.
2. From now on, only builds from this PR (or from `main` after it is merged) can open the database; an older build shows the "Receipts can't be opened" screen (as after ③c).

### 1.2 Receipt screen (opened from the list)

1. **The info strip's button row** gets a fourth button, **"Pages"** (the existing pages icon), next to "Edit note": editing buttons on the left ("Edit note", "Pages"), sending buttons on the right ("To gallery", "Share") (Q3). Where the four do not fit in one row, the row splits as in ④c: "Edit note" and "Pages" in the first row, "To gallery" and "Share" in the second row at the end; where a pair does not fit side by side, all four stack in that order. "Pages" is also shown for a receipt without stored pages (pages can be added to it). It is disabled while a move to the trash runs or while the receipt is being saved to the gallery, like "Edit note".
2. **The expanded strip's time lines** keep their meaning: they describe how the receipt was first saved ("Scanned …", or "Photo taken …" and "Imported …"; Q2). After them, a new line **"Edited  Tue, Dec 1, 2026, 9:20 AM"** shows when the receipt's content last changed (its `updated_at`), only when that differs from when it was added. When the receipt has earlier versions, the line ends in a chevron and opens **History** (TalkBack: "History, edited Tue, Dec 1, 2026, 9:20 AM"). A receipt whose note was changed before this update has the line without a chevron (those changes kept no version); one whose only earlier versions came from a backup (section 6.4) has no line and opens History from the Pages screen. The collapsed strip is unchanged.
3. **Saving a changed note** works as today; the note before the save is kept as an earlier version ("Before editing the note"). Saving the same text again changes nothing and keeps no version.
4. Nothing else changes: "Move to trash", Share and "To gallery" work on the receipt's current pages.

### 1.3 Pages screen

Opened by **"Pages"**. A full screen:

- **Top bar:** Back, the title "Pages" (left out at very large font sizes, as on the other screens), and on the right a labelled **"History"** button, shown when the receipt has earlier versions.
- **Under the bar** (only with two or more pages): "Hold a page to move it."
- **A grid of the pages** in order (two columns on a phone, more on wide screens), each tile showing the whole page (not cropped), its number in a small badge ("1", "2", …) and a **delete** button (bin icon; TalkBack "Delete page 2"). With only one page, its delete button is disabled: a receipt keeps at least one page; moving it to the trash is the way to remove all of it (C4).
- **At the bottom, the capture bar** used on the list: **Import** on the left, **Scan** (wider, teal) on the right, in thumb reach.
- **A receipt without stored pages** shows "No pages" in place of the grid, and the capture bar.
- **Every action is saved at once** (C3): there is no Save button and no "Discard changes?" here. Each saved action keeps the receipt as it was before it as an earlier version.

**Adding pages (scan).** Example: on Mon, Nov 30, 2026, 6:02 PM the owner opens receipt B → Pages → **Scan**.

1. Before the very first scan on this phone (from the list or from here), the one-time hint "Your first scan needs internet once" shows first, exactly as on the list (same stored flag).
2. Google's scanner opens. Scanning one page and finishing in the scanner returns to the Pages screen.
3. A thin moving line runs along the capture bar's top edge with **"Adding pages…"** (TalkBack: "Adding pages"); Import and Scan are disabled, and so are the delete buttons and moving, until it is done.
4. The new page appears as **page 3**, the grid scrolls to it, and the line disappears. No message (the new page is visible). Receipt B now has 3 pages; the list row says "3 pages" and the receipt screen's pill "1 / 3".
5. **Cancel** in the scanner: nothing happens.
6. **Scanner not available:** the F3 dialog "Scanner not available" / "Update Google Play services, then try again." / OK, as on the list.
7. **Saving fails** (unreadable file, full storage, any other error): **"Couldn't add the pages. Try again."**, which stays until dismissed (✕), like a failed scan on the list, because the paper may be thrown away right after. Nothing was added.

**Adding pages (import).** **Import** opens Android's photo picker (images only, numbered in tap order). Every picked photo is added as a page of this receipt, in tap order (no "Combine / Import as N" question; C5). "Adding pages…" as above; the pages appear at the end. Failures: a photo that is not JPEG, PNG, WebP or HEIC → **"Nothing added. Only JPEG, PNG, WebP and HEIC are supported."**; any other failure → "Couldn't add the pages. Try again." (disappears on its own, like the list's import failure); no picker on the phone → F3 "No photo picker" / "No app on this phone can pick photos." / OK. One failing photo fails the whole add (as an import does): nothing is added.

**Moving a page.** Example: at 6:03 PM the owner holds page 3 and drags it before page 2. The tile lifts, the others make room, and on release the new order is saved: pages "1, 3, 2" become pages 1, 2, 3 (the warranty photo is now page 2). TalkBack users get the actions "Move earlier" and "Move later" on each tile instead of dragging. If saving fails, the tile returns to where it was and **"Couldn't change the pages. Try again."** shows.

**Deleting a page.** Example: on Tue, Dec 1, 2026, 9:14 AM the owner taps the bin on page 2 by mistake. A question shows, with page 2 as its thumbnail (C4):

> **Delete page 2?**
> You can bring it back from History.
> **Cancel** / **Delete** (dark, not red: it can be undone)

**Delete** removes page 2 from the receipt: the grid shows pages 1 and 2 (the former page 3 is now page 2), "History" appears in the top bar (if it was not there yet). The page's file stays on the phone, because the earlier version uses it (section 3.5). A failure shows "Couldn't change the pages. Try again." and changes nothing.

**Back** returns to the receipt screen, which already shows the current pages.

### 1.4 History

Opened from the Pages screen's **"History"** or from the receipt screen's "Edited …" line. A full screen, title **"History"**, Back on the left. It lists the receipt's **earlier versions, newest first**. Each row: a thumbnail of that version's first page, its name in bold, the time of the change below it, then "3 pages" and the first line of that version's note:

After the example above (receipt B, Tue, Dec 1, 2026, 9:14 AM):

| Row | Name | Time | Pages, note |
|---|---|---|---|
| 1 | Before deleting a page | Tue, Dec 1, 2026, 9:14 AM | 3 pages · Warranty 2 years |
| 2 | Before moving a page | Mon, Nov 30, 2026, 6:03 PM | 3 pages · Warranty 2 years |
| 3 | Before adding pages | Mon, Nov 30, 2026, 6:02 PM | 2 pages · Warranty 2 years |

Names, one per kind of change: "Before adding pages", "Before deleting a page", "Before moving a page", "Before editing the note", "Before restoring a version", and **"From a backup"** for a version a restore added (section 6.4). TalkBack reads each row as one item: "Before deleting a page, Tue, Dec 1, 2026, 9:14 AM, 3 pages, note: Warranty 2 years".

**Tapping a row** opens that version on the receipt screen in a third, read-only mode (C11):

- Top bar: Back only.
- The viewer shows that version's pages ("1 / 3"), with swipe and zoom as usual. A page whose file is missing shows "This page can't be shown." as today.
- The info strip shows a neutral banner "Before deleting a page" / "Tue, Dec 1, 2026, 9:14 AM", the version's note (read only; expandable as today), and a full-width **"Restore this version"** at the bottom, in thumb reach (like Restore in the trash).
- No "Edit note", "Pages", "To gallery" or Share for an earlier version (C8).

**"Restore this version"** (at 9:20 AM) asks nothing (it can itself be undone; C2), makes that version the receipt's content again (3 pages, page 2 is the warranty photo again), returns to the receipt screen and shows **"Version restored"**. History now starts with a fourth row, "Before restoring a version" · Tue, Dec 1, 2026, 9:20 AM · 2 pages, so the restore can be undone the same way. The row that was restored stays in the list. A failure shows **"Couldn't restore the version. Try again."** and changes nothing.

An empty History (it can only be reached when there are earlier versions, so practically never) shows "No earlier versions".

### 1.5 Source and times when pages are added later (Q2)

The receipt keeps **one** source and one set of times, those of its first save: "Scanned …" for a scan; "Photo taken …" and "Imported …" for an import. Adding scanned pages to an imported receipt, or photos to a scanned one, does not change them, and does not move the receipt in the list (C6). What changed later and when is shown by the "Edited …" line and History ("Before adding pages · Mon, Nov 30, 2026, 6:02 PM"). No page records its own source or time.

### 1.6 Trash, sharing, gallery and backups

1. **A receipt in the trash** has no "Pages" and no History (restore it first), like Share (C7). Its earlier versions stay with it; restoring it from the trash brings them back with it.
2. **Delete permanently, Empty trash and the 30-day rule** delete the receipt with every earlier version and every page file, including pages only earlier versions use (hard constraint 6).
3. **Share and "To gallery"** send the receipt's current pages, in their current order. An earlier version cannot be shared or saved; restore it first (C8).
4. **Backups** (Q4) hold every receipt's earlier versions and the pages only they use; the export's result is unchanged, except one new red row when it applies: **"Pages left out, damaged"** (a page whose bytes no longer match the fingerprint recorded when it was saved; section 6.3).
5. **Restoring a backup:** the restore question and its result rename the sub-row under "Already on this phone" from "Different, phone's kept" to **"Different, both kept"**: the phone's receipt stays as it is, and the backup's differing content is added to the receipt's History as "From a backup" (section 6.4). Example: a backup "Made Fri, Nov 20, 2026, 8:30 PM" with 118 receipts, restored on Wed, Dec 2, 2026, 2:15 PM on a phone with 120 receipts, where receipt C's note was changed on Nov 25 (before this update, so without a version):

   | Question | | Result | |
   |---|---|---|---|
   | Made | Fri, Nov 20, 2026, 8:30 PM | Added | 0 |
   | In the backup | 118 | Already on this phone | 118 |
   | Nothing to add. | | · Different, both kept | 1 |
   | Already on this phone | 118 | | |
   | · Different, both kept | 1 | | |

   Receipt C's History then starts with "From a backup · Wed, Dec 2, 2026, 2:15 PM · 1 page · <the note from Nov 20>". Restoring the same backup again adds nothing.

### 1.7 Not in this step

Rotating or cropping a page, splitting or merging receipts, moving a page to another receipt, editing a receipt's dates or source, a per-page source or time (Q2), sharing or saving an earlier version, deleting single earlier versions (Q5), comparing two versions side by side, a history of trash moves, and undo inside the note editor. Each needs the owner.

All user-visible text lives in `strings.xml` (section 7.3); counts use `<plurals>`.

---

## 2. Data model: schema version 3

### 2.1 What a version is

- A version is a receipt's **content**: its pages in order (by page id) and its note. `captured_at`, `captured_utc_offset_min`, `added_at`, `source`, `updated_at` and `deleted_at` are not part of a version (C1).
- The receipt's **current** content stays where it is today (`receipts.note`, `receipt_pages`), so the list, the receipt screen, Share, the gallery save and the export keep their queries.
- An **earlier version** is a full snapshot (its note and its ordered page list) in two new tables. Snapshots are a few small rows; page files are shared by name, never copied (section 3.5).
- Each earlier version records **when** it was kept (`kept_at`, the time of the change that replaced it, or of the restore that added it) and **why** (`reason`, the kind of that change). History shows them as in 1.4. These two values are what the history needs and cannot be reconstructed later.

### 2.2 Tables and columns

**`receipt_pages`** gets one column:

| Column | Type | Meaning |
|---|---|---|
| `sha256` | TEXT, nullable | The page file's SHA-256 (64 lowercase hex digits), recorded when the page is saved (scan, import, added page, restore). NULL only for pages saved before v3 until the start-up backfill has recorded it (section 3.4). |

**`receipt_versions`** (new):

| Column | Type | Meaning |
|---|---|---|
| `id` | INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL | Local row id; never exported. |
| `receipt_id` | INTEGER NOT NULL, FK → `receipts(id)` ON DELETE CASCADE, indexed | The receipt. |
| `kept_at` | INTEGER NOT NULL | Epoch milliseconds (UTC) when this content was kept as an earlier version. |
| `reason` | TEXT NOT NULL | One of the `VersionReason` constants (below). |
| `note` | TEXT, nullable | The note of this version (normalized like `receipts.note`). |

**`receipt_version_pages`** (new):

| Column | Type | Meaning |
|---|---|---|
| `id` | INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL | Local row id; never exported. |
| `version_id` | INTEGER NOT NULL, FK → `receipt_versions(id)` ON DELETE CASCADE | The version. |
| `page_index` | INTEGER NOT NULL | 0-based order; unique index (`version_id`, `page_index`), which also covers the foreign key. |
| `file_name` | TEXT NOT NULL | `<page-id>.<ext>`, as in `receipt_pages`; the file lives in `receipts/<receipt uuid>/`. |
| `sha256` | TEXT, nullable | As in `receipt_pages`. |

`VersionReason` (stored as explicit strings, like `ReceiptSource`, so renaming code never changes stored data): `pages_added`, `page_deleted`, `page_moved`, `note_edited`, `version_restored`, `backup`. A later step that adds a kind of change adds a constant (and, if exported, a new `format_version`).

Invariants (tested, section 8):

- **I1** A page file's bytes never change for its page id (④'s constraint). Nothing writes into an existing `receipts/<uuid>/<id>.<ext>` except ④'s repair, which puts back the verified original.
- **I2** Every row (current or earlier version) names a file that was committed before the row was written.
- **I3** Every row of a receipt that names the same file has the same `sha256` (or NULL).
- **I4** No row of any receipt names a file of another receipt (file names are resolved only inside their own receipt's directory).

The schema rule (`docs/DECISIONS.md`, "Database") is met: the version tables are what this step needs; `sha256` is the owner's decision; `kept_at` and `reason` record facts that cannot be reconstructed later. Nothing else is added: no per-page source or time (Q2), no page size (the file has it), no index on `file_name` (the per-receipt tables are small).

### 2.3 The migration

```kotlin
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE receipt_pages ADD COLUMN sha256 TEXT")
        db.execSQL(/* receipt_versions: the exact createSql from 3.json */)
        db.execSQL(/* index_receipt_versions_receipt_id: exact SQL from 3.json */)
        db.execSQL(/* receipt_version_pages: exact createSql from 3.json */)
        db.execSQL(/* index_receipt_version_pages_version_id_page_index: exact SQL from 3.json */)
    }
}
```

- Existing tables change only by `ADD COLUMN`; the two new tables are created with `CREATE TABLE` (hard constraint 8 restricts how existing tables change; a proposed clarification of its wording is in section 13.3). No row is touched: no backfill in the migration (the page hashes are recorded after the open, section 3.4; existing receipts start without earlier versions).
- Room runs it inside the open's transaction and validates the whole v3 schema in it; any failure rolls back to the untouched v2 file, which the safety copy (`db-backups/<NNNN>-v2-to-v3/`) also holds (③c). The CREATE statements are copied from `3.json`, so a fresh v3 table and a migrated one are identical; `runMigrationsAndValidate` proves it.
- `ReceiptDatabase.VERSION = 3`, `MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3)`; `3.json` is committed; `1.json` and `2.json` stay byte-identical; `SchemaIdentityHashTest` keeps both pins and pins v3.
- In the start that upgrades, nothing is deleted automatically (③c): finishing interrupted deletes, the purge and the new cleanup of interrupted page additions (3.6) all wait for the next start. The hash backfill (3.4) deletes nothing and runs.

### 2.4 Entities and DAO

- `ReceiptPageEntity` gets `@ColumnInfo(name = "sha256") val sha256: String? = null`. New entities `ReceiptVersionEntity`, `ReceiptVersionPageEntity`; `@Database(entities = [...four...])`.
- `ReceiptWithPages` keeps its shape; new `ReceiptVersionWithPages` (`@Embedded` version + `@Relation` pages) and `ReceiptWithHistory` (receipt, pages, versions with pages) for the export snapshot and the restore comparison.
- New queries (queries only; they do not change the identity hash):
  - `observeHistory(receiptId): Flow<List<HistoryRow>>`: id, `kept_at`, `reason`, `note`, the first page's file name, the page count; `ORDER BY kept_at DESC, id DESC`.
  - `observeVersion(versionId): Flow<ReceiptVersionWithPages?>` (plus the receipt's uuid and `deleted_at`, so the preview can close like the receipt screen).
  - `observeVersionCount(receiptId): Flow<Int>` (the "History" button and the "Edited" line's chevron).
  - `allReceiptsWithHistory()` (`@Transaction`, every receipt in id order with its pages and versions; replaces `allReceiptsWithPages()` for the export snapshot and the restore pre-check).
  - `findHistoryByUuid(uuid)` (restore's comparison under the lock).
  - `rowsNamingFile(receiptId, fileName): Int` (counts current and version rows; the cleanups' proof).
  - `pagesWithoutHash(limit)` / `setHash(receiptId, fileName, sha256)` (the backfill; updates every NULL row of that receipt naming that file, current and versions, in one transaction).
- **One transaction for every content change**, `replaceContent(...)` (`@Transaction`, open function): reads the receipt (it must exist and not be in the trash) and its current pages; compares them with the caller's expected page list when given (else `Changed`); inserts the earlier version (`kept_at` = now, the reason, the old note) with a copy of the current page rows (file name and `sha256`); deletes the current page rows and inserts the new list; sets `note` and `updated_at` = now. Returns `Done`, `Changed` or `Gone`. Deleting and re-inserting the page rows changes their local ids, which nothing uses (never exported; noted for ⑤, section 13.2).
- `insertReceiptWithPages` takes the pages with their hashes (`List<PageRow(fileName, sha256)>`); restore's insert also takes the versions.
- `updateNote` becomes a transaction through `replaceContent` with reason `note_edited` when the normalized text differs from the stored note, and does nothing (returns 1) when it is the same.
- Unchanged: the list and trash queries, `moveToTrash`, `restoreFromTrash`, `deleteIfTrashedAt` (versions go with the receipt through `ON DELETE CASCADE`), the purge's query.

---

## 3. How changes are saved

### 3.1 Rules

1. **Original first** (hard constraint 3, ③a): an added page is copied, checked and committed exactly like a new receipt's page; a failure records nothing and changes nothing.
2. **The row after the file** (②): no row names a file before the file is committed and re-checked.
3. **One transaction per change**: the earlier version and the new current content are written together or not at all (`replaceContent`).
4. **Files are shared, never copied or changed** for versions: deleting, moving and restoring versions change rows only.
5. **A page file is deleted only** (a) with its receipt, by a permanent delete (whole directory, ③/③c), (b) by the cleanup of an add whose rows were never written, after a query proves no row of that receipt names it (3.2, 3.6), (c) by restore's leftover rule (④), or (d) by pruning or deleting earlier versions, only if the owner chooses Q1 (b) or (c), or Q5 (b). Deleting a page from a receipt, moving one, editing the note and restoring a version never delete a file.

### 3.2 Adding pages

`ReceiptRepository.addPages(receiptId, sources: List<Uri>, source: String): AddPagesResult` (`Added(count)`, `Gone` (no row, or in the trash); throws on failure). It reuses `createReceipt`'s phases:

1. **Prepare, without the lock** (③a): into `staging/<operation-uuid>/` (a fresh random uuid, never a receipt's): copy each source, detect its format from its bytes (scanned pages must be JPEG), rename to `<new-page-id>.<ext>`, check the header, sync. The SHA-256 is computed **while copying** (a `DigestOutputStream` on the written bytes), so no extra read. No photo time is read (C6). A failure or cancellation deletes the staging directory; nothing else was touched.
2. **Commit, under `storageMutex`, not cancellable:**
   1. Database FAILED → stop (staging deleted).
   2. The receipt exists and is not in the trash (one query); else `Gone` (staging deleted).
   3. **Intent markers:** for each new file, an empty marker `filesDir/pending-pages/<receipt-uuid>/<page-file-name>`, then `pending-pages/<receipt-uuid>/` and `pending-pages/` synced (as ③'s delete marker).
   4. `receipts/<uuid>/` is created if missing (a receipt restored without pages has an empty one; a missing one is a damaged storage); each staged file is renamed into it with `ATOMIC_MOVE` onto a name that must not exist yet; then the directory is synced.
   5. Re-check every moved file (regular, its size); database status re-check.
   6. `replaceContent` with reason `pages_added`, no expected list (an add appends to whatever is current), new list = current pages + the new pages with their hashes; `updated_at` = now.
   7. Remove the markers (best effort; a marker left behind is harmless, 3.6).
   8. Scanner temporary files are deleted best-effort after the commit, only for scans (as `createReceipt`).
3. **A failure in 2.4–2.6:** with the database FAILED, keep the files and markers (no query may run; the next start finishes it). Otherwise, for each new file: delete it only after `rowsNamingFile` proves no row names it, then its marker ("leak rather than lose": if the query fails, keep both for the next start).

Adding runs in the application scope (`PageAddJobs`, one per receipt at a time, in `AppContainer.appScope`, like `GallerySaveJobs`), so leaving the Pages screen never stops it. While it runs, the Pages screen (also when opened again) shows "Adding pages…"; its failure is shown once, on the Pages screen or that receipt's screen if one of them is on top, otherwise on the list (the same host pattern as `GallerySaveOutcomeHost`).

**Scan and picker results.** The Pages screen registers its own scan and import launchers (`rememberScanLauncher`, `rememberImportLauncher`) in its navigation entry, unconditionally, so a result delivered after the activity was recreated (or the process restarted while the scanner was open) reaches the same entry's view model, as on the list (③a). The picked photos' read grant ends with the task (③a), so they are read right away.

### 3.3 Deleting, moving, restoring a version, editing the note

All are one `replaceContent` transaction, without files, under `storageMutex` (so they never interleave with an add's commit or a restore's commit of the same receipt; each takes milliseconds) except note writes, which stay outside the lock as today (③: a note write never waits behind a long save; it changes no file and its transaction copies the current page rows, whose files exist).

| Change | Expected list | New content | Reason |
|---|---|---|---|
| Delete page *n* | the list the screen showed | without that page id; refused if it would leave no page while the screen showed some (C4) | `page_deleted` |
| Move a page | the list the screen showed | that page id at its new position | `page_moved` |
| Restore a version | none | the version's note and page list (with their hashes) | `version_restored` |
| Note save | none | the new note; pages unchanged | `note_edited` (none when the text is unchanged) |

- `Changed` (the current pages differ from what the screen showed, possible only if a restore committed meanwhile) writes nothing and shows "Couldn't change the pages. Try again."; the grid shows the new state from Room.
- Restoring a version does not check that its files exist: a missing file shows "This page can't be shown." as anywhere else, and the restore itself is kept as an earlier version, so nothing is lost.
- `updated_at` is set to the clock's time on every change (③c: it records the user's content edits). Moving to and from the trash, restore's page repairs, the hash backfill and a backup restore adding earlier versions do not change it.

### 3.4 SHA-256 per page

- **When a page is saved** (`createReceipt`, `addPages`): computed while copying into staging (3.2), stored with the row. **Restore** stores the backup's SHA-256, which the staged bytes were proved to match (④).
- **Pages saved before v3** are hashed from their bytes as they are at the **first start of this build** (`backfillPageHashes()`, in the start-up work after READY; it deletes nothing, so it also runs in the start that upgraded): one file at a time, each hash and its `setHash` under `storageMutex` (so it cannot interleave with restore's repair of the same file; a save waits at most for one file's hash), in the background, cancellable between files. A missing, empty or unreadable file keeps NULL and is tried again at each later start (one cheap check per such page). **Limit, stated in the README and here:** a page that was already damaged before this first start gets the hash of its damaged bytes, so that damage cannot be detected; every page saved from now on is covered.
- **Export** compares (6.3); **restore** repairs only to the recorded bytes (6.4). This closes ④'s known gap and ④'s residual repair risk (`docs/DECISIONS.md`, "Backup archive").
- The stored hash is also what the "Duplicate import warning" idea could reuse later (`docs/IDEAS.md`); nothing of it is built here.

### 3.5 Page files and hard constraint 6

- Layout unchanged: `receipts/<uuid>/<page-id>.<ext>`. A receipt's directory holds every file any of its rows (current or earlier versions) names.
- **Never copied for a version**; a version names the same file. Deleting page 2 keeps its file, because the earlier version names it. A file only earlier versions use stays until its receipt is deleted permanently (with Q1 (a)).
- **Hard constraint 6:** a permanent delete (Delete permanently, Empty trash, the 30-day rule) removes the receipt row (its page rows and versions cascade) and the whole directory, including pages only earlier versions use; ③'s marker path is unchanged. Tested by checking that every file is gone.
- **New file area** `filesDir/pending-pages/<receipt-uuid>/<page-file-name>` (empty intent markers, 3.6): app-internal, never exported, never shared, never shown.

### 3.6 Interrupted operations

| Operation | Interrupted | Afterwards |
|---|---|---|
| Add pages | while preparing (copying into staging) | `staging/` is wiped at the next start; nothing changed. The scanner's output stays in `cacheDir`, as for an unsaved scan today. |
| Add pages | after the markers, during the moves, before the transaction commits | At the next start (READY, not in a start that upgraded, after `finishPendingDeletes`, under `storageMutex`): `finishPendingPageAdds()` reads each marker; a file that no row of that receipt names is deleted, then the marker. A marker whose receipt row is gone: the file is deleted if present, then the marker. |
| Add pages | after the commit, before the markers are removed | The next start finds rows naming the files and removes only the markers. |
| Add pages | a power loss rolls back the committed transaction after the markers were removed | The files stay without rows (invisible; deleted with the receipt). Accepted like ③'s power-loss case ("leak rather than lose"). |
| Delete, move, restore a version, note | anywhere | One transaction: all or nothing. |
| Restore adding earlier versions with new files (6.4) | as for an add | The same markers and the same start-up cleanup. |
| Backfill | anywhere | NULL stays; the next start continues. |
| Permanent delete | anywhere | Unchanged (③, ③c). |

`finishPendingPageAdds` is not a sweep: it looks only at files a marker names, deletes a file only right after a successful query proved no row names it, never while the database is FAILED, and never touches a file without a marker. Marker names that are not a canonical receipt uuid / a valid page file name are logged and left alone (as `finishPendingDeletes`). `docs/DECISIONS.md`'s "no automatic sweep" entry is amended accordingly (section 13.1).

### 3.7 Locks and concurrency

- `storageMutex` serializes every operation that touches files and rows of a receipt (saves' commits, adds' commits, page deletes and moves, version restores, restore's commits, permanent deletes, the start-up cleanups, each backfill step). Note writes, trash moves and trash restores stay outside it (③, ③c).
- **Export** (④): its snapshot now includes the versions (one read transaction). Only a permanent delete can remove a file that a snapshot row names (rule 3.1.5; with Q1 (a) there is no pruning), so `permanentDeleteGate` keeps covering the export unchanged.
- **Gallery save and Share** read current files; no edit deletes a file, so a save or share that is running keeps reading valid files. "Pages" is disabled while the receipt saves to the gallery (1.2), like "Edit note".
- **Restore** (④) and edits never run at the same time in practice (the job surface covers the app); both commit under `storageMutex` per receipt and re-check under the lock.

---

## 4. Retention of earlier versions (Q1)

The roadmap leaves the retention to this plan. The design above assumes **Q1 (a): every earlier version is kept as long as its receipt exists**, so:

- no new automatic deletion: earlier versions and pages only they use leave the phone only with their receipt (permanent delete, Empty trash, the 30-day rule);
- storage grows only by pages deleted from receipts (each keeps its file); notes and page lists cost a few bytes per version;
- backups carry the same history (Q4).

What the other answers change:

- **(b) 30 days after `kept_at`, like the trash:** a third automatic deletion, at start-up after READY (never in a start that upgraded), per receipt under `permanentDeleteGate` and `storageMutex`: delete expired version rows, then each file no remaining row names, with the 3.6 markers written first. A restore that adds a backup's versions needs a second time column (when the version was kept on this phone), or old backup versions would be pruned at the next start. The clock floor of ③c applies. "Any edit can be rolled back" then holds for 30 days.
- **(c) The newest 20 earlier versions per receipt:** pruning runs inside the change that creates the 21st version (same file rule and markers as (b)); no clock involved.

---

## 5. Trash, the 30-day rule, Share and Save to gallery

- **Trash** (③c): moving to the trash and restoring from it change only `deleted_at`; versions are untouched. A receipt opened from the trash shows no "Pages" and no History (C7). Hard constraint 6 as in 3.5.
- **30-day rule and Empty trash:** unchanged queries; the cascade removes versions; the directory delete removes every file. A purged receipt's `pending-pages/` markers, if any, are cleaned by the start-up rule (3.6).
- **Share** (④c): `ShareRequest` uses the current pages in their current order and their current page numbers (`receipt-…-page-1-of-3.jpg`). `ReceiptShareProvider` is unchanged (it serves any valid page file of a valid receipt directory, for a grant the app gave).
- **Save to gallery** (④c): current pages, as today.
- **Start-up order** (MainActivity's first creation, ④c): open (safety copy and migration) → READY → [not in a start that upgraded:] `finishPendingDeletes` → `finishPendingPageAdds` → purge → [always:] `backfillPageHashes`.

---

## 6. Backup archive: `format_version` 2

### 6.1 What changes (and why it is a new version)

- Each receipt carries its **earlier versions**, the **page files only they use**, and the ids of pages the export had to **leave out** (Q4). The page `sha256` now means "recorded when the page was saved" where the phone has one.
- Restore **adds a backup's differing content as an earlier version** instead of only counting it (owner decision, ④).
- The layout, the entry order, the manifest's keys, times, identity, STORED images, the strict reader and every limit stay as in v1 (④, section 3).

### 6.2 `receipts.json` v2

Every v1 key keeps its meaning; three keys are added to each receipt and are always present:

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
    { "kept_at": "2026-11-30T23:03:40.950Z", "reason": "page_moved", "note": "Warranty 2 years",
      "pages": ["a71e…", "e9f4…", "c02b…"] },
    { "kept_at": "2026-12-01T14:14:02.118Z", "reason": "page_deleted", "note": "Warranty 2 years",
      "pages": ["a71e…", "c02b…", "e9f4…"] },
    { "kept_at": "2026-12-01T14:20:05.310Z", "reason": "version_restored", "note": "Warranty 2 years",
      "pages": ["a71e…", "e9f4…"] }
  ],
  "other_pages": [],
  "left_out_pages": []
}
```

- `pages`: the current pages, exactly as in v1 (their entries are `1 … N`).
- `versions`: earlier versions, oldest first (`kept_at`, then the phone's insertion order). `kept_at` is UTC like `updated_at`; `reason` is one of the six strings of 2.2; `note` a string or null; `pages` the version's page ids in order, each one listed in `pages` or `other_pages` of the same receipt, none twice in one version; may be empty.
- `other_pages`: page objects (as in `pages`) for every page that only earlier versions use, in order of first use from the oldest version; their entries are numbered after the current pages (`N + 1 …`). Every one of them is used by at least one version.
- `left_out_pages`: ids of pages the phone had but could not put into this backup (6.3). They appear in no other list of the archive. Usually empty.
- `manifest.json`: the same keys; `page_count` and `image_bytes` count every image entry (current and `other_pages`), which is also what they meant in v1.
- Version page references carry no extension: it comes from the page object, so a reference cannot disagree with its file.

### 6.3 Export

- The snapshot (`allReceiptsWithHistory`, one read transaction) and the first read of each **distinct** page file of a receipt (size, CRC-32, SHA-256), as in ④.
- **Compare with the stored hash** (owner decision): a page whose file is missing, empty or unreadable is left out as in ④ ("Pages left out, unreadable"); a page whose bytes do not match its stored `sha256` is **left out** and counted as **"Pages left out, damaged"** (new red row in the export's result), because a damaged page written with its stored hash would fail restore's check and make its whole receipt unrestorable, and written with a fresh hash it would hide the damage. A page with no stored hash yet (backfill pending) is exported with the hash of its bytes, as in v1.
- A left-out page is removed from every list of its receipt (current and versions) and its id is written to `left_out_pages`, so the archive stays self-consistent (every page a list names is in it) and restore can tell a left-out page from a page the phone added later (6.4).
- The second read while writing must give the same hash as the first (④'s `export-changed`), unchanged.
- The export's result rows: unchanged ("Pages" counts current pages), plus "Pages left out, damaged". The receipts' earlier versions add size, shown in "File size".
- `ArchiveReadmeTest`, the strict verify step and the 64 MiB `receipts.json` limit (checked by the dry run) cover the new keys.

### 6.4 Restore: merge rules

A receipt **is compared by its content**: (note, ordered page ids). Two contents are equal when both are equal; times and reasons do not matter. The backup's note is normalized as today.

| Receipt in the backup | On the phone | Result |
|---|---|---|
| Not in the trash, or in the trash with days left | No receipt with this uuid | **Added** with its current content, every earlier version (with their `kept_at` and `reason`) and every page file (`pages` and `other_pages`), all staged and committed in one directory move and one transaction (④'s order). Trash state and the 30-day rule as in ④. |
| In the trash, 30 days over | No receipt | Not restored, counted as expired (④). |
| Any | Same uuid exists (list, trash, delete marker) | **The phone wins** for its current content, trash state and every receipt column. Then each content of the backup (its earlier versions, oldest first, then its current content) that equals **no** content on the phone (current or earlier, after removing the backup's `left_out_pages` from the phone's lists for the comparison) is **added as an earlier version**: a backup version keeps its own `kept_at` and `reason`; the backup's current content gets `reason` = `backup` and `kept_at` = the time of this restore. Counted under "Already on this phone" and, if at least one was added, under **"Different, both kept"**. Nothing else changes, and `updated_at` does not change. |

- **Page files for added versions:** a page id that no row of that receipt names on the phone is a new file: staged in phase A (`staging/<uuid>/`, checked like any restored page: size, SHA-256, format), and in phase B renamed into `receipts/<uuid>/` with the intent markers of 3.2 before the transaction that inserts the versions. A page id the phone has is shared, not copied (its hash comes from the phone's rows).
- **Repair** (④'s owner-decided rule, now with the stored hash): a phone page file is repaired when it is missing or does not match the phone's stored `sha256` (or, where none is stored yet, the backup's), and only from a backup copy that matches the backup's recorded SHA-256 **and**, when the phone stores one, the phone's. When the phone had no stored hash, its rows of that page get the backup's hash after the repair. A backup whose recorded hash differs from the phone's stored hash cannot repair that page (counted as could not be restored only when the phone's file needs a repair).
- **Phase B re-checks under the lock**: the phone's contents are read again (`findHistoryByUuid`) and the versions to add are computed again, so a change made between phase A and phase B is respected; a staged file whose page id the phone now has is not moved.
- **Restoring the same backup twice** adds nothing the second time (the added versions now equal). A backup made on this phone, restored after later edits, adds nothing either (its contents are earlier versions here, with Q1 (a)).
- **Differences only in receipt columns or the trash state** (for example a receipt moved to the trash after the backup) add no version and are no longer counted as different: the phone wins, and there is nothing of the backup's to keep (C9).
- **The leftover rule** (④) covers every file committed now (`pages` and `other_pages`).
- **The preview** (question) computes "Different, both kept" from the index and one database query, no file read, as today; "Space needed" includes the new files of added versions.
- **Crash or process death** in phase B: as ④ (5.8), plus the add-marker rule of 3.6 for new files of added versions.

### 6.5 Older formats, fixtures and tests

- **v1 stays readable forever:** its frozen reader maps a v1 receipt to the model with no versions, no `other_pages` and no `left_out_pages`; the merge rules above then apply (a differing v1 receipt adds its content as "From a backup"). `format-v1.zip` and `ArchiveFormatV1FixtureTest` stay unchanged and keep passing.
- **v2 fixture:** `app/src/test/resources/archives/format-v2.zip` (synthetic content only), generated once by the v2 writer through a temporary generator test (kept visible in its own commit, then removed, as in ④): receipts with and without earlier versions, every reason, `other_pages`, `left_out_pages`, an empty version, a trashed receipt, a receipt without pages. `ArchiveFormatV2FixtureTest` restores it and checks every value, forever.
- **A v3 app refuses `format_version` 3 and above** ("made by a newer version"), as today.
- `ArchiveColumnCoverageTest`: every new column mapped (section 6.6).
- `ArchiveReadmeTest`: every key the writer emits is in the README; the README's current version is 2.
- `ArchiveRoundTripTest` extended (section 8).

### 6.6 Column mapping (schema v3)

| Column | In the archive |
|---|---|
| `receipt_pages.sha256` | the page's `"sha256"` (the stored hash; a page whose bytes no longer match it is left out and listed in `"left_out_pages"`) |
| `receipt_versions.id` | not exported (local row id); sets the order of `"versions"` with `kept_at` |
| `receipt_versions.receipt_id` | implied by nesting in `"versions"` |
| `receipt_versions.kept_at` | the version's `"kept_at"` (UTC) |
| `receipt_versions.reason` | the version's `"reason"` |
| `receipt_versions.note` | the version's `"note"` |
| `receipt_version_pages.id` | not exported (local row id) |
| `receipt_version_pages.version_id` | implied by nesting |
| `receipt_version_pages.page_index` | the position in the version's `"pages"` |
| `receipt_version_pages.file_name` | the page id in the version's `"pages"` plus the extension of its page object |
| `receipt_version_pages.sha256` | the `"sha256"` of its page object |

### 6.7 `README.txt`

Updated: current `format_version` 2; the three new keys (3); `page_count`/`image_bytes` count every image entry; the history (what a version is, `kept_at`, every `reason`, "From a backup"); the stored SHA-256 and its limit for pages saved before the app recorded it; `left_out_pages`; restore's merge (the phone's receipt stays as it is, a backup's differing content is added to its history, restoring twice adds nothing); section 9 gets "2 — earlier versions of each receipt and the pages only they use (`versions`, `other_pages`), pages left out of the backup (`left_out_pages`); a page's SHA-256 is the one the app recorded when the page was saved".

---

## 7. Screens, navigation and strings

### 7.1 Navigation

Three new Navigation 3 keys (C11), each `@Serializable`, restored with the back stack after process death:

| Key | Opened from | Closes when |
|---|---|---|
| `ReceiptPagesKey(receiptId)` | the receipt screen's "Pages" (only on top of `ReceiptDetailKey`) | Room reports the receipt gone or in the trash (as the receipt screen; the receipt screen beneath closes too and the list shows "Moved to trash" as today) |
| `ReceiptHistoryKey(receiptId)` | "History" on the Pages screen, or the receipt screen's "Edited …" line | as above |
| `ReceiptVersionKey(receiptId, versionId)` | a History row | as above, or the version row is gone; after "Restore this version" the app pops back to the receipt screen |

- The receipt screen in version mode is the same `ReceiptDetailScreen` with a third mode (`DetailMode.VERSION`): viewer + strip with a neutral banner and "Restore this version"; nothing else of the active mode.
- The open helpers follow `openReceipt`'s double-tap guard (each opens only on top of the expected key), and the 350 ms tap guard covers the new screens, dialogs and the snackbar (④b).
- `AppContent`'s remembered "strip expanded" flag applies to the active mode only, as today; version mode opens collapsed.

### 7.2 Layout details

- **Strip row** (`InfoStrip`, `StripButtons`): four buttons, layout rule in 1.2; spinner rules of ④c unchanged; "Pages" uses `ic_pages`.
- **Pages screen** (`ui/pages/`): `LazyVerticalGrid`, adaptive columns (min about 150 dp), tiles with `ContentScale.Fit` on the desk colour, 2 dp corners and hairline (the shared thumbnail look), number badge top-left, bin button top-right (48 dp target). Drag: `detectDragGesturesAfterLongPress` on each tile, the dragged tile drawn above the others and following the finger, the others animating (`animateItem`), auto-scroll near the grid's edges, the new order committed on release; no third-party library. Each tile has TalkBack custom actions "Move earlier", "Move later" (only where possible) and "Delete page n". `CaptureBar` reused with "Adding pages…". New icon `ic_history` (drawn in the design's stroke style, like the ④b icons).
- **History screen** (`ui/history/`): rows like the trash rows (80 × 106 dp thumbnail, top-cropped), name 700, time, "n pages · note" one line; whole row one click target.
- **Confirm dialog** "Delete page 2?": `ConfirmDialog` with the page as its thumbnail, `ConfirmStyle.Ink`.
- **Large font (200 %)**: the strip row stacks as in 1.2; the Pages grid falls back to one column when two tiles would be narrower than about 140 dp; the History rows wrap; the top bar drops the title before any label (④b).

### 7.3 Strings (proposal)

| Name | Text |
|---|---|
| `detail_pages` | Pages |
| `detail_edited` | Edited (time-line label; the date follows on the right) |
| `detail_edited_history_description` | History, edited %1$s (TalkBack) |
| `version_restored` | Version restored |
| `pages_title` | Pages |
| `pages_history` | History |
| `pages_move_hint` | Hold a page to move it. |
| `pages_empty` | No pages |
| `pages_tile_description` | Page %1$d of %2$d (TalkBack) |
| `pages_delete_description` | Delete page %1$d (TalkBack) |
| `pages_move_earlier` / `pages_move_later` | Move earlier / Move later (TalkBack actions) |
| `pages_adding` / `pages_adding_description` | Adding pages… / Adding pages (TalkBack) |
| `delete_page_dialog_title` | Delete page %1$d? |
| `delete_page_dialog_message` | You can bring it back from History. |
| `delete_page_dialog_confirm` | Delete |
| `pages_add_failed` | Couldn't add the pages. Try again. |
| `pages_add_unsupported` | Nothing added. Only JPEG, PNG, WebP and HEIC are supported. |
| `pages_change_failed` | Couldn't change the pages. Try again. |
| `history_title` | History |
| `history_empty` | No earlier versions |
| `history_reason_pages_added` | Before adding pages |
| `history_reason_page_deleted` | Before deleting a page |
| `history_reason_page_moved` | Before moving a page |
| `history_reason_note_edited` | Before editing the note |
| `history_reason_version_restored` | Before restoring a version |
| `history_reason_backup` | From a backup |
| `history_row_pages` | %1$s · %2$s ("3 pages · Warranty 2 years"; the page count from `receipt_page_count`) |
| `version_restore` | Restore this version |
| `version_restore_failed` | Couldn't restore the version. Try again. |
| `stat_pages_damaged` | Pages left out, damaged |
| `stat_differing` (text changed) | Different, both kept |

Reused: `scan_hint_*`, `scan_unavailable_*`, `import_picker_unavailable_*`, `receipt_page_count`, `delete_dialog_cancel`, `snackbar_dismiss`, `detail_page_unavailable`.

Every text follows the UI text rule: a title plus at most one or two short lines saying what happened and what the user can do; nothing obvious, no reassurance. "You can bring it back from History." says what the user can do and where.

---

## 8. Tests

All under `./gradlew assembleDebug testDebugUnitTest`; every screenshot is opened and checked (layout, clipping, overlap, dark-mode contrast).

| Test | Proves |
|---|---|
| `MigrationTest` (extended) | v2 from `2.json` with realistic rows (scans; imports with and without a photo time; notes with line breaks and non-ASCII; NULL notes; trashed receipts with `deleted_at` and active ones with NULL; a receipt without pages; pages inserted out of order; an id gap; the highest id deleted): `runMigrationsAndValidate(3, MIGRATION_2_3)` passes; **every v2 column of every receipt and page row is unchanged, `deleted_at` unchanged for every row, NULL included** (③c); `receipt_pages.sha256` NULL everywhere; both new tables empty; the file opens with the real `ReceiptDatabase`; a receipt inserted afterwards gets an id above the highest ever used; `ON DELETE CASCADE` removes versions and their pages with the receipt. The chained test migrates 1 → 3. **A real v2 file from the current `main` code:** `app/src/test/resources/databases/v2-from-main.db` (synthetic content only), generated before the version bump by a temporary generator test through the real v2 `AppContainer` and repository (fixed clock; scans, imports, notes, receipts in the trash, deleted receipts), committed in its own early commit, the generator then removed; the test asserts `user_version` 2 and v2's pinned hash, upgrades it through the real start path (safety copy `0001-v2-to-v3` first) and checks every value. A migration that throws, and one that fails Room's validation, leave v2 with every row and a complete copy (③c's two cases, now for v3). `1.json` and `2.json` still validate on their own. |
| `SchemaIdentityHashTest` | v1 and v2 pins unchanged; v3 pinned. |
| `DatabaseBackupTest`, `DatabaseOpenFailureTest` (updated) | The copy is labelled `v2-to-v3`; the "newer build" case writes `user_version` 4. |
| `ReceiptPageAddTest` (new, repository) | Scan and import adds: pages appended in order, each file byte-identical to its source, `sha256` equal to the file's SHA-256, one earlier version with the previous list and note (`pages_added`), `updated_at` = the clock, `captured_at`/`added_at`/`source` unchanged (also an import with an earlier photo time); a scanned non-JPEG, an unsupported or unreadable photo, a failing header → nothing changed, staging gone; trashed or gone receipt → `Gone`, nothing in `receipts/`; FAILED before, and after the moves (seam) → files and markers kept, no query; a failing insert → the moved files deleted only after `rowsNamingFile` = 0, markers removed; a failing proof query → files and markers kept; cancellation before the commit → nothing; it waits for the lock only for its commit; a receipt with an empty or missing directory gets one. |
| `PendingPageAddsTest` (new) | A marker whose file no row names → file and marker deleted; whose file a current or version row names → marker only; whose receipt is gone → file (if any) and marker deleted; invalid marker names left alone; FAILED or a failing query → stops, keeps everything; **not run in a start that upgraded**; runs after `finishPendingDeletes`, before the purge; a file without a marker is never touched. |
| `ReceiptContentChangeTest` (new) | Delete, move, restore a version, note edit: exactly one earlier version with the previous content and the right reason, the new current list, `updated_at`; **no file deleted, created or changed** (every file under `receipts/` byte-identical, same set); `Changed` when the expected list differs (nothing written); the last page cannot be deleted; a note save with unchanged text keeps no version and does not change `updated_at`; a version restore keeps the restored row and copies `sha256`; invariants I1–I4 after a random sequence of changes (property-style test with a fixed seed). |
| `PageHashBackfillTest` (new) | NULL hashes of current and version rows of the same file become the file's SHA-256; a missing or empty file keeps NULL and is retried at the next start; runs in a start that upgraded; does not interleave with a repair of the same file (seam: the repair waits for the lock); a save is never blocked longer than one file. |
| `ReceiptDeleteTest`, `TrashPurgeTest` (extended) | A permanent delete and the purge of a receipt with earlier versions remove the version rows and **every file, including pages only earlier versions use** (`File.exists() == false`); other receipts' files byte-identical. |
| `ReceiptRepositoryConcurrencyTest` (extended) | An add's commit, a page delete and a restore commit of the same receipt serialize; an export running during adds, deletes, moves and version restores writes a consistent backup whose every file matches its row's hash. |
| `ArchiveJsonTest`, `ArchiveReaderTest`-style unit tests | v2 writer and strict reader: every new key, types, ordering, references (unknown id, duplicate in a version, id in both `pages` and `other_pages`, an unused `other_pages` entry, a `left_out_pages` id that appears elsewhere, an unknown reason, entry numbering) → damaged; v1 still parsed by its frozen reader. |
| `ArchiveExportTest` (extended) | Versions and `other_pages` exported with the right entries; **a page whose bytes no longer match its stored hash is left out**, removed from every list, listed in `left_out_pages` and counted as damaged; a page without a stored hash is exported with its computed hash; the export never writes to the database. |
| `ArchiveRestoreMergeTest` (extended) | Same content on the phone (current or earlier) → nothing added; a differing note or page list → one "From a backup" version with `kept_at` = the clock, phone's current content, trash state and every column unchanged, `updated_at` unchanged; the backup's own earlier versions added with their `kept_at` and `reason`; restoring twice adds nothing; a backup made on this phone before later edits adds nothing; a trash-state-only difference adds nothing and is not counted; new page files staged, committed with markers and verified; a left-out page on the backup's side does not create a version; the preview's "Different, both kept" equals the result's. |
| `ArchiveRestoreRepairTest` (extended) | Repair uses the phone's stored hash: a damaged phone page whose stored hash equals the backup's → repaired; a backup whose recorded hash differs from the phone's stored hash → no repair (counted only when the phone's file needs one); a phone page without a stored hash → repaired against the backup's and its rows then carry that hash; ④'s residual-risk scenario (a later backup with a recorded damaged hash) no longer replaces a good file. |
| `ArchiveRoundTripTest` (extended) | Export → restore into an empty phone gives identical receipts, pages, `sha256`, versions (`kept_at`, `reason`, note, page order) and byte-identical files, also for trashed receipts and receipts without pages. |
| `ArchiveFormatV1FixtureTest` (unchanged), `ArchiveFormatV2FixtureTest` (new) | Every value of each committed fixture, forever. |
| `ArchiveColumnCoverageTest`, `ArchiveReadmeTest` (updated) | Section 6.6; README v2. |
| `ReceiptPagesViewModelTest`, `ReceiptPagesScreenTest` (new) | The grid in order; delete → the question (Cancel writes nothing; Delete deletes that page), the last page's delete disabled; drag (touch input: long press, move, release) commits the new order; TalkBack actions move and delete; a failure returns the tile and shows the message; Scan and Import through fake launchers (as `HomeScreenTest`): "Adding pages…", the controls disabled while adding, the new pages at the end, each failure text and whether it stays; the first-scan hint once; F3 dialogs; "History" shown only with earlier versions; the screen closes when the receipt is moved to the trash or gone; the question survives rotation. |
| `HistoryViewModelTest`, `HistoryScreenTest` (new) | Rows newest first with names, times, counts and note lines from a fixed clock; a row opens its version; the empty state. |
| `ReceiptDetailScreenTest`, `ReceiptDetailViewModelTest` (extended) | Version mode: viewer, banner, read-only note, "Restore this version" restores and pops to the receipt screen with "Version restored"; a failure shows its message; no Edit note, Pages, Share or To gallery. Active mode: "Pages" opens the Pages screen, is disabled during a gallery save or a write; the "Edited" line appears only when `updated_at` ≠ `added_at` and opens History only with earlier versions. |
| `NavigationTest`, `NavigationRestorationTest`, `DoubleTapTest`, `TransitionTapTest` (extended) | List → receipt → Pages → History → version → Restore this version → receipt with the message; Back at each step; restored after process death on every new key (nothing popped while OPENING); a scan result delivered after the Pages entry was recreated is added; double taps open one screen. |
| `StatRowsTest`, backup surface tests (updated) | "Different, both kept" in question and result; "Pages left out, damaged". |
| `ManifestPermissionsTest` | Unchanged allowlist. |
| Screenshots (Roborazzi), light and dark | Receipt screen strip with four buttons (collapsed, expanded with "Edited …", 200 % font at normal and narrow width, during a gallery save); Pages (one page, five pages, no pages, while adding, a tile being dragged, 200 % font); "Delete page 2?"; History (one row of each name, empty, 200 %); version mode (collapsed, expanded, 200 %); restore question and result with "Different, both kept"; export result with "Pages left out, damaged". |

**Only verifiable on the phone:** the real upgrade of the owner's database; the real scanner and photo picker returning into the Pages screen; dragging on a real touch screen; the look and feel. **Only verifiable by tests:** a failed or interrupted migration, interrupted adds and their cleanup, the backfill's races, damaged pages in an export, every merge rule; the PR description says so.

---

## 9. Manual test on device (planned PR text)

This step changes stored data, so it starts with explicit survival checks (`docs/DECISIONS.md`, "Repository and workflow"). Only test receipts created in this test are changed irreversibly; on a receipt from before the upgrade, only reversible changes are made.

**Before installing:**

1. Count the receipts in the list (scroll to the end) and in the trash, or take screenshots. Open one receipt with several pages and a note, and one imported receipt with a "Photo taken" line, and take a screenshot of each.

**Install and check the upgrade:**

2. Install the CI APK **over** the existing app (do not uninstall) and open it. The list and the trash show the same receipts, numbers, order, dates and notes. The two receipts from step 1 show the same pages, note and time lines. If an error screen appears, do not uninstall; report it.

From now on install only builds from this PR or, after it is merged, from `main`.

**Adding, moving and deleting pages (test receipt):**

3. Scan a test receipt (one page) and add the note "Test". Open it, tap **Pages**, tap **Scan** and scan one more page: it appears as page 2.
4. Tap **Import** and pick two photos: they appear as pages 3 and 4, in the order you tapped them.
5. Hold page 4 and drag it to the front: it becomes page 1, and the receipt screen shows the new order.
6. Tap the bin on page 2, then **Delete**: it is gone. Tap **History**: the newest row is "Before deleting a page". Open it, tap **Restore this version**: you are back on the receipt with "Version restored", and the page is back.

**A receipt from before the upgrade (reversible only):**

7. Open the receipt with several pages from step 1, tap **Pages**, hold page 2 and drag it to the front. Tap **History**, open "Before moving a page" and tap **Restore this version**: the original order is back. Expand the info strip: the "Edited …" line shows today's time.

**Backup with the new format:**

8. **Backup** → **Back up**, save the file: "Backup saved and checked" appears (the app read the new file back with the restore code on this phone).

Afterwards the test receipt from step 3 can be moved to the trash and deleted permanently.

**PR note:** the safety copy, a failed migration, the fingerprint backfill, interrupted page additions, damaged pages in an export, restoring older and newer backups and every merge rule are covered by tests only (section 8).

---

## 10. Risks

- **R1 The second real migration.** `ADD COLUMN` and two new tables only, no row touched, one transaction rolled back on any failure; the safety copy first; a real v2 file from `main` upgraded through the real start path; explicit before-and-after checks on the phone. v3 is frozen once installed: a mistake found later needs v4.
- **R2 The archive format v2 is frozen** once the owner holds one v2 backup. Mitigations: strict reader, committed v1 and v2 fixtures, README test, coverage test, the plan and code reviews.
- **R3 Storage and backup size grow** by every deleted page (with Q1 (a)): each deleted page keeps its file, on the phone and in backups. The owner can see the app's size in Android's app info; deleting a receipt permanently frees everything of it.
- **R4 A page deleted for privacy is not gone** (with Q1 (a) and Q5 (a)): it stays in History and in backups until its receipt is deleted permanently. Stated in Q5.
- **R5 Drag to reorder is custom code** (no library): gesture and scrolling bugs are possible; TalkBack actions give a second way; touch-input tests cover the commit; the phone test checks the feel.
- **R6 Results of the scanner or picker after a process restart** must reach the Pages screen: launchers registered unconditionally in the entry; a restoration test covers it (3.2). An add interrupted while copying is lost like an unsaved scan today (the page was not yet saved; nothing says it was).
- **R7 The backfill hashes damaged bytes** for pages already damaged before this build's first start (unavoidable; stated). The first start after the update reads every page once in the background (time in proportion to the vault's size); it never blocks the screen or a save for more than one file.
- **R8 Power loss right after a change.** A committed transaction can be rolled back (③'s accepted case): an add's files then stay without rows (leaked, removed with the receipt); a version restore or page delete is undone as a whole. Accepted.
- **R9 Wrong clocks** order History oddly (`kept_at`) and stamp "From a backup" with the wrong time; nothing is lost.
- **R10 An older build after this one** cannot open v3 (Room has no downgrade); the phone test says to install only builds from this PR or `main`.
- **R11 Existing tests change:** insert signatures (hashes), the export snapshot query, the strip layout screenshots, the "Different" label, the newer-build version number. Expected and listed in section 8.

---

## 11. Questions for the owner

- **Q1 How long earlier versions are kept.** (a) As long as the receipt exists: every edit can be rolled back at any time; an earlier version and the pages only it uses leave the phone only with the receipt (deleted permanently, Empty trash, or the 30-day rule). (b) 30 days after the change, like the trash; then they and the pages only they use are deleted automatically at start-up. (c) The newest 20 per receipt; older ones are deleted when a change makes the 21st. **Recommended: (a)**, because it keeps the roadmap's promise ("any edit can be rolled back") without a time limit, adds no new automatic, irreversible deletion (today the only ones are finishing deletes you confirmed and the 30-day trash purge, both kept narrow and at start-up only by ③c), and costs storage only for deleted pages: a version is a few bytes of rows, and a deleted page keeps exactly the file it had. What I checked: the app's code (the only automatic deletions are finishing confirmed deletes and the 30-day trash purge; page files are never copied, so versions share them); the usual conventions: Google Docs keeps its version history for as long as the document exists (versions may be merged to save space), Google Drive keeps older versions of uploaded files for 30 days or 100 newer versions unless pinned ("Keep forever"), and Dropbox's free plan keeps 30 days (Google Drive Help and Dropbox Help pages). So both "keep" and "30 days" are common; (a) is the one that never loses a version on its own.

- **Q2 How the receipt screen shows source and times once pages are added later** (the roadmap's open note). (a) The receipt keeps one source and the times of its first save ("Scanned …", or "Photo taken …" and "Imported …"), unchanged; a new line "Edited <time>" shows when its content last changed and opens History, where each change has its time ("Before adding pages · Mon, Nov 30, 2026, 6:02 PM"); pages store nothing of their own. (b) Each page also stores whether it was scanned or imported and when it was added (two new columns, kept for good and included in backups); the viewer shows it under the page, for example "Page 3 · Imported Mon, Nov 30, 2026". **Recommended: (a)**, because it adds no stored data and no text over the image, follows your decision that an imported receipt keeps one receipt-level photo time, and History already records when pages were added (with Q1 (a), for good). What I checked: your decision "No per-page photo time for now" and the schema rule (`docs/DECISIONS.md`); the strip's current time lines (`receiptTimeLines`); the usual convention: Google Keep shows "Edited <time>" for the last change, and Google Drive's file details show one created and one modified date per file, not per part.

- **Q3 Where "Pages" and "History" sit.** (a) "Pages" is a fourth button in the info strip next to "Edit note" (editing on the left, To gallery and Share on the right; two rows where four do not fit, as in ④c); History opens from a labelled "History" button on the Pages screen and from the receipt screen's "Edited …" line. (b) "Edit note" becomes "Edit", which opens a short sheet with "Note", "Pages" and "History"; the strip keeps three buttons, and editing a note takes one more tap. **Recommended: (a)**, because every action stays one tap and in thumb reach, like ④c's Share and "To gallery", and the delete question points to History. A labelled "History" in the receipt screen's top bar next to "Move to trash" was ruled out: by an estimate from the buttons' sizes, two labelled buttons do not fit there next to Back from about 1.3× font size on a 360 dp phone, and ④b found a bare icon for Backup unrecognised. What I checked: ④c's measured layout (three buttons fit one row at 411 dp at normal font; two rows at 320 dp), ④b's top-bar rule (labels are never dropped) and your earlier choices for Share (④c Q2) and "To gallery" (④c Q7).

- **Q4 Whether backups include earlier versions.** (a) Yes: every receipt's earlier versions and the pages only they use, so a backup still holds the whole vault (as you decided for the trash) and losing the phone loses no version. (b) No: only each receipt's current pages and note; earlier versions stay on the phone only, and a receipt restored on a new phone starts without history. Restore still adds a backup's differing content as an earlier version either way. **Recommended: (a)**, because a backup's purpose is that nothing on the phone is lost with it, and you chose the same for the trash (③c Q2). Its cost is backup size for deleted pages only. What I checked: ③c's decision that backups include the trash, ④'s rule that the export holds every Room column, and that earlier versions share page files (only pages deleted from receipts add bytes).

- **Q5 Removing earlier versions for good.** (a) Not in this step: an earlier version, and a page only it uses, leaves the phone only with its receipt; a page added by mistake (for example a private photo) and then deleted stays in History and in backups until the receipt is deleted permanently (the only way out is to save the good pages to the gallery, delete the receipt permanently and import them again as a new receipt, which loses its scan date). (b) On an earlier version's screen, "Delete this and earlier versions", after a red "can't be undone" question; pages that only those versions use are deleted with them (with the intent markers of 3.6, under the permanent-delete gate, like a permanent delete). **Recommended: (a)**, because it keeps "an accidental delete is harmless" true everywhere and adds no second irreversible delete inside a receipt, while the case it serves is rare (pages are added only by an explicit scan or pick); (b) can be added later as its own small step without a schema change. What I checked: the roadmap's wording for ④d; ③c's reasons for keeping irreversible deletes few, confirmed and at start-up; and the usual convention: Google Docs lets the owner of a personal account delete version history ("Delete history" for all unnamed versions, or "Delete this and older versions"), permanently, but not a single version in the middle (Google Docs Editors Help, "Find what's changed in a file"); (b) follows that model.

---

## 12. Coordinator decisions (for the owner to approve or comment on)

- **C1 A version is the receipt's content:** its pages in order and its note. Its dates, its source and its trash state are not versioned. Moving to or out of the trash, restore's page repairs and the fingerprint backfill keep no version.
- **C2 Every saved change keeps the content before it as an earlier version:** adding pages (one version per add, however many pages), deleting one page, moving one page, saving a changed note (the same text again changes nothing), and restoring a version. "Restore this version" asks no question, because it can itself be undone from History.
- **C3 The Pages screen saves each action at once** (no Save button, no "Discard changes?"), and added pages are copied and committed like a new receipt's pages, because a scanned page should be stored the moment it is scanned (hard constraint 3: the original first) and an unsaved list of new pages could be lost when Android ends the app in the background.
- **C4 Deleting a page asks first** ("Delete page 2?" / "You can bring it back from History." / Cancel, Delete in dark, not red), as you chose for moving to the trash; a receipt keeps at least one page (the last page's delete is disabled; Move to trash removes the whole receipt).
- **C5 Several picked photos are all added as pages,** in the order tapped (no "Combine / Import as N" question); the first-scan hint shows once, whether the first scan starts from the list or from the Pages screen.
- **C6 A receipt's `captured_at`, `added_at` and `source` stay as first saved;** adding a photo with an earlier photo time does not move the receipt in the list; `updated_at` records every content change; added pages get no "New" mark (F1 marks new receipts and trash restores only).
- **C7 Pages and History only for receipts outside the trash;** restore from the trash first (as for Share, ④c Q3).
- **C8 Share and "To gallery" send the current pages;** an earlier version cannot be shared or saved; restore it first.
- **C9 Restore compares contents, not times:** a backup's content that equals any content on the phone (current or earlier) adds nothing; a difference only in dates or the trash state adds no version and is no longer counted as different (the phone wins, and there is nothing of the backup's to keep); the sub-row "Different, phone's kept" becomes "Different, both kept".
- **C10 The fingerprint (SHA-256):** recorded when a page is saved; pages from before this update get it from their bytes at this build's first start, in the background; the export leaves out a page whose bytes no longer match it, counts it as "Pages left out, damaged" and names its id in the backup; restore repairs a page only to the bytes the phone recorded.
- **C11 Three new screens with their own navigation keys** (Pages, History, an earlier version); the earlier version is shown on the receipt screen in a read-only third mode with a full-width "Restore this version".
- **C12 Interrupted page additions are finished at the next start** with intent markers in `filesDir/pending-pages/`, like delete markers: a file no row names is deleted only right after a query proves it, never in a start that upgraded the database, and never without a marker (not a sweep).
- **C13 New tables are created with `CREATE TABLE`;** hard constraint 8's "only `ADD COLUMN` or a table rebuild" is read as applying to existing tables, and its wording is clarified (section 13.3).

---

## 13. Doc updates

### 13.1 `docs/DECISIONS.md` (by the step-④d PR, as implemented and reviewed)

- The owner's answers to Q1–Q5 and C1–C13, each marked as an owner decision or approved by the owner.
- "Database": schema version 3 (`sha256`, `receipt_versions`, `receipt_version_pages`; ADD COLUMN and CREATE TABLE; v1 and v2 pins unchanged, v3 pinned; the v2 fixture); the `VersionReason` strings.
- "Offline and storage": amend the file-layout entry (`filesDir/pending-pages/`); amend the "no automatic sweep" entry (the add-marker cleanup is a targeted retry, like finishing deletes; with Q1 (b) or (c), pruning becomes another automatic deletion and is listed there; with Q5 (b), deleting earlier versions joins the user-confirmed permanent deletes).
- "Backup archive": format v2 (keys, numbering, `left_out_pages`, the stored hash compared on export, the merge by content, "Different, both kept"); mark ④'s known gap and the repair's residual risk as closed by ④d.
- "Receipt screen and navigation": the "whole receipts" entry is already marked superseded; add the Pages screen, History and the version mode; the strip's four-button layout.

### 13.2 `docs/ROADMAP.md`

- ④d: tick it as the last commit; its "Open" note about source and times becomes the answer to Q2.
- Notes for later (proposed; they become roadmap notes only with this plan's approval):
  - ⑤: page rows are rewritten by every content change (their local ids change), so OCR results belong to a page by its receipt's uuid and page id (its file), which versions share; restoring a version changes only which pages are current.
  - ⑥: a manual correction is a content change: it keeps an earlier version (a new `VersionReason`), the version tables get the manual columns, and the archive a new `format_version`.
  - ⑦: search covers each receipt's current content only.
  - ⑤–⑦: every migration test also asserts that the version tables and every `sha256` are unchanged.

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

- **Plan review before the owner answers:** an independent opus, high review of this plan (data model, migration, merge rules, crash cases), and a UX review (opus, high) of sections 1 and 7 (walking the tasks "add a forgotten page at the till", "undo a mistaken delete", "fix a note", "restore an old backup", at large font, one-handed and in dark mode, listing every screen's exact text). A Fable review is optional (CLAUDE.md allows it for data-safety plans); it is worth it here, because a mistake in v3 or archive v2 is frozen with the owner's first install or first new backup.
- **Implementation:** opus, **xhigh**, in its own worktree. Commits, each with its tests green:
  0. The `v2-from-main.db` generator and the committed fixture (before anything changes), then the generator removed.
  1. Schema v3: entities, `MIGRATION_2_3`, `3.json`, the pinned hash, the migration tests, the database-backup and open-failure test updates.
  2. Repository: hashes at save, `replaceContent`, note versions, add/delete/move/restore-version, `PageAddJobs`, intent markers and `finishPendingPageAdds`, `backfillPageHashes`, the start-up order, permanent-delete tests with versions.
  3. Archive v2: writer, strict reader, v1 reader kept, export comparison and `left_out_pages`, restore merge and repair with the stored hash, the v2 fixture generator in its own commit, then `format-v2.zip` and the generator removed, README, coverage, round trip.
  4. UI: strip row and "Edited" line, Pages screen (grid, drag, TalkBack actions, capture bar, launchers), History, version mode, navigation keys, strings, icons, backup rows, screenshots.
  5. Docs: section 13 (DECISIONS, ROADMAP, the approved CLAUDE.md changes).
- **Code review:** opus, high, with `git diff main`, CLAUDE.md, `docs/ROADMAP.md`, `docs/DECISIONS.md`, `docs/IDEAS.md`, `docs/DEV-ENV.md`, this plan, and the ③c, ④ and ④c plans (safety copy and trash, archive v1 and its merge rules, the strip and Share).
- **UX review before the PR:** opus, high, per CLAUDE.md (every screen's exact text in order, each failure case, dark mode, very large font, one-handed).
