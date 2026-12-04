Draft — not approved

# Step ④e "Page fingerprints": plan

Revised after an independent plan review and a UX review (both opus, high), then after the owner's answers and decisions of 2026-12-04: Q1 (a) with Q1b (i), Q2 (a count, no receipts listed), Q3 (i) and Q4 (B) are folded in, the owner's new request (check a receipt's pages when it is shown) is section 8, and no text says that a damaged page can be repaired (owner decision, 2026-12-04). Then revised after a final plan review (Fable) and a second UX review. Three questions remain (section 13): Q5, how a damaged receipt looks in the list; Q6, whether the phone test makes one backup and one restore; Q7, a confirmation of changes to rules the owner saw.

- Branch: `feat/4e-page-fingerprints`, from `main` after ④c (PR #11) and the docs PR #13. This file is `docs/plans/step-4e-page-fingerprints.md` on that branch.
- Acceptance criteria: `docs/ROADMAP.md`, step ④e. Each page's SHA-256 (its **fingerprint**: the app's record of the page as it was saved) is stored when the page is saved (scan, import, pages added by a restore). Pages saved before the upgrade get a fingerprint once. The export compares every page with its fingerprint and notices pages whose bytes changed. Restore repairs a page only to bytes that match the fingerprint, which closes ④'s known gap and its residual repair risk (④ plan, section 5.6) (owner decision, 2026-12-02). Added by the owner on 2026-12-04: a receipt's pages are also checked when it is shown in a list or opened, and a damaged page is marked (section 8; the ROADMAP lines are in section 15).
- Builds on ② (save: staging, then a commit under `storageMutex`), ③c (schema v2, the safety copy in `filesDir/db-backups/`, the start-up order, no automatic deletion in a start that upgraded), ④ (archive format 1, export, restore merge and repair rules), ④b (rows, tags, info strip, result rows), ④c (start-up work runs only when the app's screen opens).
- One schema upgrade (v2 → v3, one `ADD COLUMN`) and one archive format change (format 2). No new library, no new permission, no new screen.
- A narrow data-integrity step: nothing about page editing, versions or a history (the removed ④d) is in it.

## 1. What the owner sees

Example numbers (also used in the screenshot samples): 214 receipts, 3 of them in the trash, 391 pages, 412 MB. Page 2 of the 3-page receipt from Tue, Nov 3, 2026, 7:10 PM changed after it was saved.

No text anywhere says or suggests that a damaged page can be repaired; the marks only say that a page is damaged, and what is added is a label or a count, never an explanatory line (owner decision, 2026-12-04). This section shows Q5's recommended option (A).

- **First open after installing:** nothing new. The list, the trash and every receipt look as before. In the background the app reads each existing page once to record its fingerprint (section 5); there is no progress and no message. If the upgrade cannot run, the existing screens show ("Couldn't make a safety copy" with its lines, or "Receipts can't be opened"); their texts do not change.
- **Scan and import:** no change.
- **The list and the trash** (section 8): when a damaged receipt's row comes on screen, a moment later its page count "3 pages" becomes "Damaged" (in ink, not red); in the trash, "7:10 PM, 3 pages" becomes "7:10 PM, Damaged". The line keeps the height the longer text needs, so no row changes height and nothing moves under a finger. TalkBack keeps the page count: "…, 3 pages, damaged". A receipt whose pages are intact, or have no fingerprint, shows nothing new.

  ```
   3   [thumbnail]  7:10 PM
  Tue               Damaged
                    Test note
  ```

- **The receipt screen:** tapping that row opens the receipt on its first damaged page, page 2, and the page pill reads "2 / 3 · Damaged"; swiping to page 1 (intact) shows "1 / 3". A receipt opened before its check finished opens on page 1 as today; the result never moves the page. A damaged one-page receipt shows a pill reading "Damaged" in the same place; every one-page receipt keeps room for it under its page (Q5). Nothing else on the screen changes, and nothing moves or changes size when the mark appears. TalkBack reads the page as "Page 2 of 3, damaged" and announces the mark when it appears.

  ```
  [ page 2 on the desk ]
               ( 2 / 3 · Damaged )
  ───────────────────────────────────────────────
  Scanned                Tue, Nov 3, 2026, 7:10 PM
  Test note
  Edit note                     To gallery   Share
  ```

- **Share and To gallery** send or save a damaged page as it is, with no notice (intended; no text is added).
- **Back up, every page intact:** no change ("Backup saved and checked", Receipts 214, In the trash 3, Pages 391, File size 412 MB, "The file isn't encrypted. Anyone with it can see every receipt.").
- **Back up, one page damaged** (Q1 (a), Q2, C22):

  ```
  Backup saved and checked
  Receipts                          214
    In the trash                      3
  Pages                             391
  Receipts damaged on this phone      1     (red)
  File size                      412 MB
  (lock) The file isn't encrypted. Anyone with it can see every receipt.
  ```

  The count is of receipts, like the marks, and includes the trash; when any of them is in the trash, an "Of these, in the trash" row under it gives that number. No line is added. The page is in the backup as it is now, marked as damaged. From then on, for the rest of this run of the app, every damaged receipt is marked in the list, the trash and on its receipt screen, whether or not its row was on screen before (section 8.2). The row comes back on every later backup on this phone until the page is repaired, and it cannot be dismissed.
- **Restore the backup just made, on the same phone:** its copy of the page is the damaged one, so it is not used: "Restore finished", Added 0, Already on this phone 214, **Pages not repaired 1** (red), and no line.
- **Restore an older backup made before the damage** (205 receipts, all on the phone): its copy matches the fingerprint, so the page is repaired: "Restore finished", Added 0, Already on this phone 205, Pages repaired 1. The marks are gone at once and the page shows its repaired image (section 8.2); the next backup has no damaged row. The question before it still says "Nothing to add." and "Receipts already here stay as they are." (known since ④; kept by the owner's Q4 answer).
- **Restore this backup onto a new phone:** the receipt arrives with page 2 as it is, also when the damage hit the page's first bytes (section 7.2), still marked as damaged; that phone's list, receipt screen and backups mark it the same way ("on this phone"), and an older backup with the good page can still repair it there. If a phone has that receipt but page 2's file is missing or empty, the restore puts the damaged copy in place (Q1b (i)): the page shows again, keeps its marks and counts as "Pages not repaired".
- **Other restore results:** "Couldn't be restored" keeps counting receipts, as in ④. Its line "Restore the same backup again to retry." shows only when a second try can succeed (section 7.4); otherwise the row shows without it. "Restore the same backup again to repair the rest." (a stopped restore with nothing to add) shows only when a repair this backup can make is still left.

Failure cases and how they show:

| Case | What the owner sees |
|---|---|
| Safety copy fails at the upgrade | Existing "Couldn't make a safety copy" screen; nothing upgraded |
| Migration fails | Existing "Receipts can't be opened" screen; the old file and its copy stay |
| Backup or restore started while the first start is still recording fingerprints | "Backing up" at "Reading receipts", or "Restoring" at "Checking the backup", without an amount until it is done (seconds); Cancel works as before |
| A page cannot be read when its fingerprint would be recorded | Nothing; it is tried again at every later start (section 5); such a page is never marked |
| A page file is missing or empty | Existing "No image" in the list, "This page can't be shown." on the receipt screen, "Pages left out, unreadable" in a backup; never marked damaged |
| A page's bytes changed | "Damaged" in its receipt's row, the mark on the receipt screen, the backup's count |
| A page's bytes changed and it can no longer be shown as an image | Receipt screen: "This page can't be shown." with the mark; the row: "Damaged" (with the "No image" tile when it is the first page) |
| Restore: a damaged, missing or empty page and the backup has only a damaged copy | "Pages not repaired", no line; a missing or empty page is filled with the damaged copy |
| Restore: a copy that would repair a page could not be written (no space, a write error) | "Couldn't be restored" with "Restore the same backup again to retry." |
| A page gets damaged after it was checked in this run of the app | Its marks appear after the app is next opened (section 8) |
| A build from before this step is installed afterwards | It cannot open the upgraded database and shows its "Receipts can't be opened" screen (as after ③c) |

## 2. Schema version 3

### 2.1 The column

- `receipt_pages.sha256 TEXT`, nullable: the fingerprint, 64 lowercase hex digits, or NULL when none is recorded yet.
- `ReceiptPageEntity` gets `@ColumnInfo(name = "sha256") val sha256: String?` with no Kotlin default, so every constructor call decides.
- No new index (the backfill's query filters a small personal table; ②'s schema rule) and no other column (C10; where a fingerprint came from is not stored, Q7 item 6).

### 2.2 The migration

```kotlin
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE receipt_pages ADD COLUMN sha256 TEXT")
    }
}
```

- `VERSION = 3`, `MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3)`; `app/schemas/.../3.json` committed. No file I/O inside the migration: fingerprints are filled by the backfill after the open (section 5), so the migration stays one statement in Room's transaction.
- Hard constraint 8: `ADD COLUMN` only; no destructive fallback; v1 and v2 pinned hashes unchanged, v3 pinned in `SchemaIdentityHashTest`; v2 is installed on the owner's phone, so it is not changed in place.

### 2.3 Safety copy and start

- ③c's safety copy runs unchanged: the phone's file is version 2, so the first open of the new build copies it to `filesDir/db-backups/<NNNN>-v2-to-v3/` before Room upgrades. If the copy fails, the database is not opened (`BACKUP_FAILED`).
- In the start whose open required the copy, finishing interrupted deletes and the 30-day purge are skipped as before (③c). The backfill does run in that start (C4): it deletes nothing and changes no file, so ③c's reason (every file must still exist if a migration damaged `deleted_at`) is untouched.

### 2.4 DAO

- `insertReceiptWithPages(receipt, pages: List<NewPage>)` with `NewPage(fileName: String, sha256: String)`: a non-null fingerprint is required by the type for every row inserted from this step on.
- `pagesWithoutFingerprint(afterId: Long, limit: Int): List<PageRef>` (`id`, the receipt's `uuid`, `file_name`; `WHERE sha256 IS NULL AND id > :afterId ORDER BY id LIMIT :limit`) and `pageWithoutFingerprint(id)` (the same row, re-read under the lock).
- `setFingerprintIfMissing(id, sha256): Int`: `UPDATE receipt_pages SET sha256 = :sha256 WHERE id = :id AND sha256 IS NULL`. No other query writes the column. Its Kotlin wrapper requires 64 lowercase hex digits (`require`) before it writes (I2).
- `pageFingerprints(uuid): List<PageFingerprint>` (`file_name`, `page_index`, `sha256`) for the check of section 8 (read only).

## 3. Fingerprint rules and invariants

- **I1.** A page file's bytes never change for its page id (④), except a restore repair, which writes only bytes equal to the page's fingerprint (section 7.3), and a missing or empty file filled with a damaged copy (Q1b (i)), which keeps the page's fingerprint of the good version.
- **I2.** `sha256` is NULL or 64 lowercase hex digits. Once set it never changes and never goes back to NULL: it is written only by an insert with a value or by `setFingerprintIfMissing`.
- **I3.** Every page row inserted by this build carries a fingerprint. NULL exists only for rows from before the upgrade that have not been filled.
- **I4.** One file, one row: a file `receipts/<uuid>/<page id>.<ext>` is named by exactly one row (page ids are random per save; a backup's page ids are unique per receipt, which the strict reader checks). So all rows naming a file have the same fingerprint or are all NULL.
- **I5.** The export and the check of section 8 never write. For a receipt already on the phone, restore writes a fingerprint only for a page that has none: the backfill's value when its file can be fingerprinted, or the target right before it repairs or fills the page (section 7.3, C8).
- **I6.** An empty (0-byte) page file counts as missing everywhere: the backfill skips it, the export leaves it out, the check of section 8 does not mark it, and a restore may fill or repair it.

## 4. Fingerprint at save

| Write path | Fingerprint | How |
|---|---|---|
| Scan | SHA-256 of the bytes written | `copyAndSync` updates a `MessageDigest` in its copy loop (no second read); `PreparedReceipt` carries one per page; `moveRecheckAndInsert` inserts it with the rows |
| Gallery import | same | same code path |
| Receipt added by a restore | the backup's recorded fingerprint: `recorded_sha256`, or `sha256` when that is null or the backup is format 1 | staging already verifies the copy's `sha256` while reading the entry; no new hash |
| Page of a receipt on the phone, during a restore | unchanged when the row has one; when it has none, the backfill's value if its file can be fingerprinted, otherwise the target, written right before the repair or fill | section 7.3, C8 |
| Backfill (pages from before the upgrade) | SHA-256 of the bytes as found | section 5 |

The rename into `receipts/` (an atomic move) does not change bytes, so the hash taken while copying is the stored file's. A failed or cancelled save inserts no row, as before. Each of these paths also tells the check of section 8 the result it already knows (C19), so a page just hashed is not read again for it.

## 5. Pages saved before the upgrade (the backfill)

Every page gets **the hash of its bytes as found at the first start of this build** (owner's answer to Q3: (i), approved by the owner, 2026-12-04). A page that was already damaged before that start is taken as correct for good: no check, backup or restore reports it, and an older backup with the good copy no longer repairs it.

- **When:** in the start-up work, which runs only when the app's screen opens (④c), after READY. In a start whose open required the safety copy it runs right after READY (finishing deletes and the purge are skipped there); in other starts it runs after them, so it does not hash pages that are about to be deleted. It runs in every start; after the first complete pass only rows still NULL are left.
- **How:** `ReceiptRepository.backfillPageFingerprints()` walks `pagesWithoutFingerprint` with a cursor on the row id (batches of 50). For each page, under `storageMutex` and one page at a time: stop if the database status is FAILED; re-read the row (gone or already set: skip; a receipt deleted permanently meanwhile is simply gone); validate the path through `ReceiptFiles` (invalid: skip); require a regular file (not following symlinks), longer than zero bytes, whose format signature matches its extension (`ImageFormats.detect`, the same signature check restore applies to its own pages; JPEG, PNG, WebP and HEIC); hash it; `setFingerprintIfMissing`. Restore applies the same test to a page without a fingerprint (section 7.3), so a page gets the same fingerprint whether or not the app restarted first.
- **One update per page (C16):** a few hundred small write transactions on the first start, plus one row re-read per page; later starts only touch rows still NULL. Batching the updates would either hold `storageMutex` across 50 file reads (a save's commit would wait seconds) or hash outside the lock, which lets a restore repair slip between the hash and the update and the old bytes be recorded. Holding the lock for one file's hash keeps a save waiting at most that long. Each update makes Room re-run the list's and the trash's queries; their results are unchanged, and the view models' `stateIn` passes on only changed values, so the screens do not redraw.
- **Pages that cannot be fingerprinted** (missing, empty, unreadable, a symlink or directory, wrong signature): stay NULL, are logged with the receipt's uuid and page id, and are tried again at every later start. Such a page keeps ④'s rules: the export exports it as before (when readable and not empty) without comparing, a restore may repair it against the backup's recorded fingerprint (section 7.3), and the check of section 8 skips it.
- **Failures:** an I/O error on one file skips that page; a database error stops the pass for this start (logged, like finishing interrupted deletes); process death loses nothing (each update is its own transaction; the next start continues with the rows still NULL).
- **Backup and restore wait for the start-up work (C5, C17):**
  - `ArchiveJobs` waits for this process's start-up work before it calls the exporter (`startExport`) or the restorer's `restore` (`confirmRestore`). `checkRestore` does not wait: the question reads only the backup's list and the phone's rows (its "Space needed" counts only receipts to add), never fingerprints or page files.
  - The wait is outside `permanentDeleteGate`: the 30-day purge, part of the start-up work, takes that gate, so waiting inside it would never end.
  - It honours `CancelSignal`: on Cancel the wait ends and the exporter or restorer is called with the cancelled signal, so their existing cancel paths finish the job ("Backup cancelled", the new empty file deleted; "Restore cancelled", nothing changed).
  - Meanwhile the screen shows the job's first stage without an amount ("Backing up" at "Reading receipts"; "Restoring" at "Checking the backup"), which is what `BackupViewModel` shows before a first progress report.
  - If the start-up work stopped on a database error, the wait ends and the job runs as today (a FAILED database ends it as today; pages left without a fingerprint follow ④'s rules). If no start-up work was started in the process, nothing is waited for.
  - Once the pass is done, every page whose file is present and well formed has a fingerprint before an export compares it or a restore repairs it.

## 6. Export

The export reads all rows in one read transaction as before (now with `sha256`), and its first read of each page (size, CRC-32, SHA-256) is compared with the row's fingerprint:

| Phone row | Bytes read | In the archive | Counted |
|---|---|---|---|
| fingerprint F | hash F | the page, `sha256` F, `recorded_sha256` F | no |
| NULL (also with a wrong signature) | hash H | the page, `sha256` H, `recorded_sha256` null, as in ④ | no |
| fingerprint F | hash D ≠ F | the page with its current bytes, `sha256` D, `recorded_sha256` F (marked damaged) | its receipt, once, in "Receipts damaged on this phone"; logged with uuid and page id |
| any | missing, empty, unreadable | left out (④, unchanged) | "Pages left out, unreadable" (unchanged) |

- `ExportResult.Saved` and `BackupDialogState.ExportSaved` gain `damagedReceipts` and `damagedReceiptsInTrash` (receipts with at least one damaged page, and how many of them are in the trash).
- `exportSavedLines` adds the red top-level row "Receipts damaged on this phone" after "Receipts left out, unreadable" and before "File size", with the sub-row "Of these, in the trash" (the existing `stat_to_trash`, in faded ink like every sub-row) when any of them is in the trash; each only when not zero (C22). A receipt counts once however many of its pages are damaged, so the number matches the marks of section 8. The sub-row's label differs from the "In the trash" under "Receipts", so the two are not confused. No receipt is listed (Q2), and no line is added (owner decision, 2026-12-04): the screen keeps its title and its one line, "The file isn't encrypted. Anyone with it can see every receipt."
- **The export feeds the check of section 8:** for every page it compared with a fingerprint, it records the result (intact or damaged, keyed by the fingerprint it compared with) in the check's memo, so after a backup every damaged receipt is marked in the list, the trash and on its receipt screen for the rest of that run, and no page the export read is read again by the check in that run (section 8.2).
- Unchanged: the second read must match the first (else `export-changed`), the written file is verified by the strict reader, and an export never writes the database or `filesDir` (the memo is memory only).

## 7. Restore

### 7.1 Archive format 2

Owner's answer to Q1: (a), keep a damaged page in the backup, marked (approved by the owner, 2026-12-04).

- Format 1 plus one required key on every page: `"recorded_sha256"`, the fingerprint the phone had stored for the page (64 lowercase hex digits), or null when it had none. It is written for every page, not only damaged ones, so `receipt_pages.sha256` maps one to one (`COLUMN_MAPPING`: `"receipt_pages.sha256" to "\"recorded_sha256\""`) (C11). A page is marked damaged when `recorded_sha256` is not null and differs from `sha256`; `sha256` keeps its meaning (the hash of the bytes in this file).
- `manifest.json` is unchanged except `"format_version": 2`. The writer writes only 2. Restore reads 1 through a frozen v1 reader (exactly the four v1 page keys; `recordedSha256 = null`) and 2 through the v2 reader (exactly five keys, strict as before); 3 or higher is refused as "made by a newer version".
- `ArchivePage` gains `recordedSha256: String?` and `fingerprint = recordedSha256 ?: sha256`.
- `README.txt` (shipped in every archive): "Current format_version: 2"; section 3 documents `"recorded_sha256"` and the damaged mark; section 7 states the repair rule of 7.3, that a page marked damaged is restored as it is when its receipt is added, that it fills a page that is missing or empty on the phone, and that a page is required to be the format its extension names only when its `recorded_sha256` equals its `sha256` (C25); section 9 adds "2   Adds "recorded_sha256" to each page."
- Fixtures: `format-v1.zip` stays byte for byte and is restored by `ArchiveFormatV1FixtureTest` forever (its expectations gain fingerprint = the page's `sha256`). A new synthetic `format-v2.zip` (one page marked damaged with its first bytes zeroed, one with `recorded_sha256` null, one receipt in the trash) is made once by a temporary generator test, committed, and restored with every value by a new `ArchiveFormatV2FixtureTest`, kept forever. The writer goldens `expected-manifest.json` and `expected-receipts.json` become format 2.

### 7.2 Receipts the phone does not have

Added as in ④, each page row with the backup's fingerprint (`fingerprint` above; format 1: `sha256`). Staging still verifies each copy's size and `sha256`.

- **The format check (C25):** staging requires a page to be the format its extension names only when its `recorded_sha256` equals its `sha256`. A page marked damaged, or one without a recorded fingerprint (format 2 null, and every format 1 page), is staged without it: its size and `sha256` already prove these are the bytes the phone had, and refusing it would refuse its whole receipt (`stage()` returning false marks the receipt "Couldn't be restored"), losing every other page of it on a new phone. Such a page is stored as it is and shows "This page can't be shown." when this phone cannot decode it. This amends ④'s rule that a restored page must match "the format its extension names" (section 15).
- A page marked damaged is intact as a file in the archive, so its receipt is added with that page's current bytes and the recorded fingerprint; a later restore of an older backup with the good copy then repairs it on that phone. It counts only under "Added".
- The leftover rule is unchanged (C14): it compares a leftover directory's files with the staged copies' `sha256`, so a damaged-but-intact copy behaves like any other.

### 7.3 Pages of receipts already on the phone

For a backup page whose id the phone's receipt has, the **target** T is the phone row's fingerprint. When that is NULL, phase A and phase B first apply the backfill's test (section 5): if the phone's file can be fingerprinted (a regular, non-empty file whose signature matches its extension), its own hash is T, so it never needs repair; when phase B finds such a file under the lock, it records that fingerprint as the backfill would, and otherwise the next start's backfill does (Q3 (i); the same result as after a restart). Otherwise T is the backup's `fingerprint` (format 1: its `sha256`, which is ④'s rule).

- The page **needs repair** when the phone's file is missing, empty, not a regular file, or its SHA-256 is not T.
- The backup's copy is **usable** only when its `sha256` equals T. So a copy marked damaged is never used to repair a page without a fingerprint (T is its recorded value, which its bytes do not match), and for a page with one only if the phone recorded exactly those bytes.
- **A missing page with only a damaged copy is filled from it** (owner's answer to Q1b: (i), approved by the owner, 2026-12-04): the phone's file is missing, empty or not a regular file, and the backup's copy is intact in the archive but not usable. The row keeps (or gets, C8) the fingerprint of the good version, so the page stays marked and a later restore of a good copy repairs it. A page whose file exists and is not empty, damaged, is never overwritten with a different damaged copy.
- Phase A stages a copy when the page needs repair and the copy is usable, or when the phone's file is missing or empty and the copy is intact (the format check as in 7.2). As in ④, each staged page first checks free space for its own size; a copy that is not staged needs none. `check`'s "Space needed" counts only receipts to add (`bytesToAdd`, unchanged).
- **Phase B, per page, under `storageMutex`, in this order:**
  1. Stop if the database status is FAILED.
  2. Re-read the row, recompute T from that fresh row (the backfill may have set it meanwhile) and re-check the file. Go on only if the staged copy still equals T and the file still does not (repair), or the file is still missing or empty (fill).
  3. When the row has no fingerprint: `setFingerprintIfMissing(T)` (C8). If that write fails, nothing is replaced, and the receipt counts as "Couldn't be restored", with the retry line. Writing it first means a process death before the rename leaves the page with the good version's fingerprint and its old file, which the check marks and a later restore repairs; written after the rename, the next start's backfill could instead record a filled damaged copy as correct.
  4. Replace the file (the atomic rename). If that fails, the receipt counts as "Couldn't be restored", with the retry line.
  5. Tell the check of section 8 (C19): intact after a repair, damaged after a fill.
  6. Count it (7.4). A finished repair or fill is never also counted as a failure (④'s `repairLocked` counts any exception as a failed repair; from this step on it does so only for a failure before the rename).
- Restore writes no other page row of a receipt on the phone (I5). "Different, phone's kept" compares the receipt's columns and its list of page files as before, not fingerprints (C9). Nothing else of an existing receipt changes.
- Known and kept (owner's answer to Q4, case 2): the restore question cannot know about repairs, so it may say "Nothing to add." and the result "Pages repaired 1".

This closes ④'s residual risk: a backup that recorded a page's damaged bytes can no longer put them back over a good file with a fingerprint.

### 7.4 What the restore result counts, and its lines

Owner's answer to Q4: (B), approved by the owner, 2026-12-04; C23 and C24 (Q7 items 2 and 3).

- "Pages repaired" counts repairs to T.
- **"Pages not repaired"** (red, new) counts pages that needed repair and that this backup cannot repair, plus a missing or empty page filled with a damaged copy. Restoring the same file again gives the same answer, so this row has no line.
- "Couldn't be restored" keeps counting receipts: a receipt to add that could not be added (④'s causes), and a receipt on the phone for which a repair or fill this backup could make was not made.
- `RestoreSummary` gains `notRepairedPages`, `filledPages`, `retryHelps` and `repairsLeft`. "Restore the same backup again to retry." (`restore_done_retry`) shows only when `retryHelps`; a stopped restore with nothing to add shows "Restore the same backup again to repair the rest." (`restore_stopped_message_repairs`) only when `repairsLeft` (a staged repair to T was not made because the restore stopped first), and otherwise no line. "Restore the same backup again to add the rest." is unchanged. This follows the recorded rule "'Try again' only where retrying can succeed" (approved by the owner, 2026-11-30).
- `ArchiveStreamBrokenException` gains whether it came from a read error (`SourceReadException`, `SecurityException`) or from the file itself (it ends early, a malformed entry, an entry longer than declared, too many skipped bytes, a broken ZIP structure), so the restorer can tell the two apart.

| Cause | Receipt to add | Repair or fill on the phone | Retry helps |
|---|---|---|---|
| The copy does not match T (not usable) | (added as it is) | Pages not repaired; a missing or empty page is filled from it | no |
| SHORT: fewer bytes than declared, at the entry's normal end | Couldn't be restored | Pages not repaired | no |
| WRONG_SHA256: the right size, a different SHA-256 | Couldn't be restored | Pages not repaired | no |
| CORRUPT: a ZIP error inside the entry (CRC, invalid data; also a file cut off inside a stored entry) | Couldn't be restored | Pages not repaired | no |
| The page is twice in the file | Couldn't be restored | Pages not repaired | no |
| The page is listed but not in the file, which was read to its normal end | Couldn't be restored | Pages not repaired | no |
| The format does not match the extension (only checked when `recorded_sha256` equals `sha256`, C25) | Couldn't be restored | Pages not repaired | no |
| Not reached: the file ends early or its ZIP structure is broken | Couldn't be restored | Pages not repaired | no |
| Not reached: the file could not be read further (a read error from the app holding it, or no permission) | Couldn't be restored | Couldn't be restored | yes |
| No space for the staged copy | Couldn't be restored | Couldn't be restored | yes |
| SINK_FAILED or another error while staging (write, sync, rename) | Couldn't be restored | Couldn't be restored | yes |
| The fingerprint write before a repair or fill failed (7.3 step 3) | — | Couldn't be restored | yes |
| Replacing the file failed (7.3 step 4) | — | Couldn't be restored | yes |
| A leftover directory that does not match, without a delete marker | Couldn't be restored | — | no |
| A leftover directory that does not match, with a delete marker (the next start finishes that delete, ④ plan 5.7) | Couldn't be restored | — | yes |
| The receipt was deleted permanently on the phone during the restore | Couldn't be restored | — | yes |
| Another error while committing (an I/O error, a database error that is not FAILED) | Couldn't be restored | Couldn't be restored | yes |

- **A stopped restore** (Cancel during phase B, or a FAILED database): every row counts only the receipts handled before the stop, with their pages; a receipt not yet handled is counted nowhere. "Restore cancelled" (nothing changed) is shown only when nothing was added, repaired or filled; a fill counts as a change.
- Unverified: an app holding the file that ends its stream early without an error looks like a file cut off; the row then shows without the retry line.

## 8. Checking pages when they are shown

The owner asked on 2026-12-04 that a receipt's pages be checked when the receipt appears, not only at the next backup. This is detection only: nothing is written, nothing is repaired.

### 8.1 What is checked, and when

- **List and trash rows:** when a receipt's row is on screen in the list or the trash, its pages are checked in the background. The trash is included (C21): its receipts are in every backup and can be restored, and its rows and receipt screen already share the list's design.
- **Receipt screen:** when a receipt screen opens (active or trashed mode), all its pages are checked first, before any row's.
- **After a backup:** every page the backup compared is already known (section 6), so every damaged receipt is marked for the rest of the run, also those whose rows were never on screen, and nothing the backup read is read again.
- **Only pages with a fingerprint** are checked. A page whose row is NULL is skipped and never marked.
- **At most once per page per run of the app:** results are remembered until the process ends (C19).
- A page is **damaged** when its file is a regular, non-empty file whose SHA-256 differs from its fingerprint, whether or not it can still be shown as an image. A missing, empty or unreadable file is not marked damaged (I6): the existing "No image" and "This page can't be shown." already show it, and such a result is not remembered (the next showing tries again; a missing file costs one `stat`).

### 8.2 How

- `PageCheck` (in `data/`), one per process, created by `AppContainer` and handed to `HomeViewModel`, `TrashViewModel` and `ReceiptDetailViewModel` through their factories.
- `request(uuid)` from a row (a `LaunchedEffect` keyed by the uuid while the row is composed; leaving composition withdraws the request if its check has not started) and `requestFirst(uuid)` from the receipt screen. One worker coroutine on the IO dispatcher (`limitedParallelism(1)`) takes the newest request first, so the rows on screen go before rows flung past, and the receipt screen's pages go before both (C18). It reads one file at a time with a 64 KiB buffer, so it never competes with more than one thumbnail decode and never touches the UI thread.
- A receipt whose pages are all known for their current fingerprints is **done**: a request for it returns at once, without a query. Otherwise the worker reads `pageFingerprints(uuid)` (one query), skips NULL rows and pages already remembered with the same fingerprint, then hashes each remaining file (path validated through `ReceiptFiles`, no symlinks followed). A new fingerprint (backfill, C8) or a `forget` clears the receipt's done state.
- Before each request the worker checks `isDatabaseFailed()` and does nothing when it is FAILED. A query that throws drops that request (logged): nothing is marked, and the next showing asks again.
- Results: `damagedPages: StateFlow<Map<String, Set<String>>>` (receipt uuid → damaged page file names). The rows show the mark (Q5) when their uuid has an entry; the receipt screen shows the mark for the page on screen when its file name is in the set. No mark changes the size or place of anything, because it can appear a moment after the screen is shown, under a finger about to tap.
- **Opening on the damaged page:** when a receipt screen is created, `ReceiptDetailViewModel` reads `damagedPages` once; if the receipt has a known damaged page, the screen starts on the first one (`initialPage`, which `ReceiptDetailScreen` already takes; the current page is saved, so rotation keeps where the owner is). A result that arrives after the screen opened never moves the page.
- **TalkBack:** a list row's label ends with ", damaged"; a trash row, which TalkBack reads as its texts in order, reads its time-and-pages line as "7:10 PM, 3 pages, damaged". On the receipt screen the page reads "Page 2 of 3, damaged", and the pill is a polite live region, as it is today, so the mark is announced when it appears or changes while the page is on screen.
- **Memo (C19):** one entry per page, keyed by (receipt uuid, page file name, fingerprint), holding intact or damaged, for the life of the process. It is for the screens only: the export, the restore and the backfill never read it; they always read the files.
  - Seeded without reading: a save records its pages as intact (hashed while copying); the backfill records each page it fingerprints as intact; a restore records an added receipt's pages as intact, or damaged when marked so in the backup; an export records every page it compared with a fingerprint as intact or damaged (section 6). A seed carries the generation number the page had when its bytes were read and is dropped if `forget` ran since. Export and restore never run at the same time (④'s one job at a time), so an export's seeds cannot race a repair.
  - The worker reads a page's generation number before it opens the file and stores its result only if the number is unchanged.
  - A new fingerprint (backfill, C8) changes the key, so the old entry no longer applies.
  - A restore repair or fill calls `forget(uuid, fileName)` under `storageMutex` right after its rename. `forget` bumps the page's generation number, drops the page's entry, and removes the page from `damagedPages` at once, dropping the receipt's entry when no damaged page is left. The restore then records what it knows without a read, with the new generation: intact after a repair, damaged after a fill. So after "Pages repaired 1" the marks disappear at once, and a filled page is marked at once.
  - A permanent delete forgets the receipt's entries the same way (bumping their generation numbers) and its `damagedPages` entry (memory only; uuids are never reused).
  - `PageCheck`'s own lock guards only its maps; it is a leaf lock, never held across file I/O, a query or a call into anything else.
  - A page damaged after it was checked keeps its "intact" entry until the app's process ends; it is marked after the next start (accepted: at most once per run is the owner's cost bound).
- **A repaired page shows its new image:** `PageCheck` also exposes a per-receipt image version that `forget` bumps. Rows and the receipt screen pass it to `ReceiptImage` and `ZoomablePage` as part of their keys (the `remember` key and Coil's memory cache key), so a repaired or filled page is decoded again from its new bytes in the same run. Without it the old image could stay for the rest of the run (④ has the same gap: Coil's memory cache is keyed by the file, and whether Coil 3 adds the file's modification time to that key is unverified, so the plan does not rely on it). Coil's disk cache is off, so nothing else keeps the old image.
- **Locks and process rules (C20):** the check takes neither `storageMutex` nor `permanentDeleteGate`, like the thumbnails it sits next to: it only reads, a repair replaces a file by an atomic rename (a reader sees the whole old or the whole new file, and the generation number discards the old result), and a file deleted under it reads as missing (no mark, nothing remembered). It does nothing until the database status is READY and stops when it is FAILED or BACKUP_FAILED. It is started only by screens, so a process started only by the share provider (④c) never checks anything.

### 8.3 Cost

- Pages are about 0.3–2 MB each (step-2 plan, R6); this vault averages 1.8 pages per receipt (391 / 214).
- **Per screen of the list:** about 5–6 rows at the default font size (a row is about 122 dp: the 106 dp thumbnail plus padding), so 5–6 receipts × 1.8 pages × 0.3–2 MB ≈ 3–22 MB read and hashed, about 10–100 ms of background work at the speeds below. At a very large font about 3 rows fit, so less.
- **Per run of the app:** at most every page once. Scrolling the whole list of 214 receipts reads all 391 pages, about 120–780 MB, about 0.5–4 s of background work spread over the scroll. Opening one receipt reads its pages (up to a few MB). Pages hashed by the save, the backfill, a restore or a backup in the same run are not read again (after a backup, none at all), and a receipt already done costs no query.
- **Unverified on the owner's phone:** SHA-256 speed (Android's default provider uses the CPU's SHA instructions on ARMv8, typically several hundred MB/s or more) and file read speed of app storage (typically several hundred MB/s). Whether the extra reads make scrolling stutter is checked by manual steps (section 10, steps 3 and 7) and guarded in tests by the rule that the check never runs on the main thread and reads one file at a time (section 9).

## 9. Tests

`./gradlew assembleDebug testDebugUnitTest`, every screenshot opened and checked.

- **Migration** (`MigrationTest`): a v2 database from `2.json` with receipts (one in the trash, notes and nulls, several pages) migrated to 3 with Room's validation: every column of every row unchanged, `deleted_at` unchanged for every row (NULL included), every `sha256` NULL. Chained 1 → 3. A real version-2 file made once by `main`'s v2 code (`app/src/test/resources/databases/v2-from-main.db`, synthetic content, via a temporary generator test as in ③c) through the real start path: a `v2-to-v3` copy equal to the original, every value kept, no deletes and no purge in that start, the backfill fills the pages whose files the test placed and leaves the others NULL, nothing deleted. The existing v1 real-file test now ends at 3. A failing 2 → 3 migration leaves the original and its copy and shows the error screen.
- **Hashes and open:** `SchemaIdentityHashTest` (v1 and v2 unchanged, v3 pinned); the tests that use version 3 as "newer than the app" use 4 (`DatabaseOpenFailureTest`, `DatabaseBackupTest` around line 108, `DatabaseBackupStartTest` around line 229); `DatabaseBackupTest` and `DatabaseBackupStartTest` with the `v2-to-v3` label.
- **Save:** scan and import (JPEG, PNG, WebP, HEIC; several pages): each row's `sha256` equals the SHA-256 of its stored file; failed and cancelled saves insert nothing.
- **Backfill** (`PageFingerprintBackfillTest`): fills NULL rows with their file's hash, for a JPEG, a PNG, a WebP and a HEIC page; never changes a set fingerprint even when the file differs; missing, empty, directory, symlink, wrong-signature and unreadable pages stay NULL and are filled at a later pass once readable; more pages than one batch; a receipt deleted permanently during the pass (seam) gets no fingerprint and nothing of it comes back; runs in a start that needed the safety copy while deletes and the purge do not, and after them in other starts; stops when FAILED; a restore repair between the pass's read and its update cannot interleave (test seam under the lock); the wrapper refuses a value that is not 64 lowercase hex digits; runs only from the activity's start-up work (④c's start tests unchanged).
- **The wait** (`ArchiveJobsTest`): export and restore wait for the start-up work; `checkRestore` does not; with a purge pending in the start-up work (held at a seam) an export started meanwhile waits, then runs, with no deadlock; Cancel during the wait ends in "Backup cancelled" (the empty file deleted) or "Restore cancelled" with nothing changed; a start-up work that stopped on a database error ends the wait.
- **Archive JSON** (`ArchiveJsonTest`): v2 golden output; the v2 reader refuses a missing, extra or malformed `recorded_sha256` (uppercase, wrong length, a number); the v1 reader still reads format 1 and refuses `recorded_sha256` in it. `ArchiveColumnCoverageTest` reads `3.json`. `ArchiveReadmeTest` for the README.
- **Export** (`ArchiveExportTest`): intact page with a fingerprint; NULL page; a NULL page whose file has the wrong signature is still exported as in ④; changed bytes of the same and of a different size (kept, marked, counted); a receipt with two damaged pages counts once; a damaged receipt in the trash counts in `damagedReceipts` and in `damagedReceiptsInTrash`; missing and empty files still "unreadable", not "damaged"; the database rows are identical before and after an export; after an export the check's memo holds every compared page (damaged ones marked) and a later row request reads nothing.
- **Restore** (`ArchiveRestoreRepairTest`, `ArchiveRestoreMergeTest`, `ArchiveRestoreLeftoverTest`, `RestorePreviewCountsTest`):
  - ④'s residual-risk scenario with a format 2 and a format 1 backup (good file stays); a damaged phone file repaired from an older good backup; a damaged phone file with only a damaged copy (untouched, "Pages not repaired"); a missing and an empty phone file with only a damaged copy (filled, fingerprint kept, "Pages not repaired").
  - NULL phone rows: a file that can be fingerprinted gets the backfill's value and is not repaired, the same as after a restart; otherwise ④'s rule against the backup's recorded fingerprint, a copy marked damaged never repairs them, and after a repair or fill the row holds T.
  - The format check (C25): a page marked damaged with its first 4 KiB zeroed goes through export, a round trip onto an empty phone (added as it is, marked there) and a restore onto a phone where that page is missing (filled); a NULL page with a wrong signature is added on an empty phone; a page whose `recorded_sha256` equals its `sha256` and whose format does not match its extension is still refused.
  - The order of 7.3: a process death between the fingerprint write and the rename (seam) leaves the row with T and the old file, which the check marks and the next restore repairs; a failing fingerprint write replaces nothing and counts "Couldn't be restored" with `retryHelps`; FAILED before the write stops the restore; a finished repair or fill is never counted as failed.
  - The counts and lines of 7.4: one case per table row (its counter and `retryHelps`); `repairsLeft` only when a stop left a staged repair to T; a stop counts only the receipts handled before it; a Cancel after only fills shows "Restore stopped", not "Restore cancelled".
  - Unchanged: phase B uses the fresh row; no other page row of an existing receipt is written; added receipts carry `recorded_sha256`, else `sha256`; the leftover rule with a page marked damaged in the backup (an identical leftover is replaced, a different one is refused); a copy that is not staged needs no free space; the question's "Space needed" is unchanged; a repair or fill updates the check as in 8.2.
- **Round trip** (`ArchiveRoundTripTest`): export, then restore onto an empty phone: every value including fingerprints; a NULL fingerprint arrives as the export-time hash; a page marked damaged arrives with its bytes and recorded fingerprint and is reported by the next export there. `ArchiveFormatV2FixtureTest` and the updated `ArchiveFormatV1FixtureTest`.
- **Check** (`PageCheckTest`, plain JUnit with a test dispatcher and a counting file reader): match → intact; mismatch → damaged, also when the bytes are no longer an image; NULL → never read; missing, empty or unreadable → not marked and not remembered; a file deleted while it is read → not marked and not remembered; a second request reads nothing and queries nothing (done); a new fingerprint is checked again; seeding by save, backfill, restore and export → no read; a seed taken before a `forget` is dropped; `forget` removes the page from `damagedPages` at once (and the receipt's entry when it was its last damaged page) and bumps the image version; after a repair the page is intact and after a fill damaged, both without a read; a check that read before `forget` does not store its result (seam); a permanent delete forgets the receipt; newest request first and the receipt screen first; a withdrawn request is not read; one file at a time and never on the main thread; nothing before READY, nothing when FAILED; a failing query marks nothing; nothing written to the database or to `filesDir` (rows and files compared before and after).
- **Marks clear after a repair** (`HomeViewModelTest`, `ReceiptDetailViewModelTest`): a damaged receipt whose page a restore repairs loses its row's mark and its receipt screen's mark as soon as the restore's commit returns, with no new check, and its image key changes.
- **UI:**
  - The export line mapping and `StatRowsTest`: "Receipts damaged on this phone" is a red top-level row after "Receipts left out, unreadable" and before "File size", only when not zero, with its "Of these, in the trash" sub-row only when that is not zero; the export screen's only line stays the not-encrypted one. The restore line mapping: "Pages not repaired" only when not zero, red, with no line of its own; "Restore the same backup again to retry." only with `retryHelps` (also when "Pages not repaired" shows beside it); "Restore the same backup again to repair the rest." only with `repairsLeft`. `BackupViewModelTest`, `HomeViewModelTest`, `TrashViewModelTest` and `ReceiptDetailViewModelTest` pass the values through.
  - Interaction (`HomeScreenTest`, `TrashScreenTest`, `ReceiptDetailScreenTest`): the list row's TalkBack label ends with ", damaged"; the trash row's merged text reads "7:10 PM, 3 pages, damaged" right after the date, and its Restore button's label is unchanged; a row's height and its Restore button's position are the same before and after the mark appears, at font scale 1 and 2 on the narrow test phone; the receipt screen's viewer and info strip have the same bounds before and after the mark appears, with one page and with several; a one-page receipt's room under its page fits the pill at font scale 2; the mark follows the page on screen; a receipt with a known damaged page opens on it, a later result does not move the page, and rotation keeps the page; the page's label reads "Page 2 of 3, damaged" and the pill is a polite live region.
  - Screenshots, each light and dark, of the option the owner chooses in Q5: `HomeScreenScreenshotTest` (the example row marked; a row that is both "New" and marked; a marked receipt whose first page cannot be shown), `TrashScreenshotTest` (a marked row; a marked row that is also "Deleting soon"), `ReceiptDetailScreenshotTest` (page 2 of 3 damaged; a damaged one-page receipt; an intact one-page receipt with its room; trashed mode with the trash banner; a damaged page that cannot be shown, "This page can't be shown." with the mark), `BackupSurfaceScreenshotTest` (export-done with "Receipts damaged on this phone" and its "Of these, in the trash" sub-row; restore-done with "Pages not repaired" alone, and with "Couldn't be restored" and the retry line). `FontScaleScreenshotTest` at its largest font scale: the marked row, the receipt screen with the mark (one page and several), the export-done sample.
- `ManifestPermissionsTest` unchanged and passing.

## 10. Manual test on device (for the PR description)

Written for Q6 (a), recommended; with Q6 (b), steps 8 and 9 are left out and the PR keeps the rule "Do not make a backup with this build while this PR is open."

Format 2 counts as final from the moment this PR is opened: a change after that becomes format 3, which keeps reading format 2 (as format 1 was in ④).

Only what tests cannot cover: the real upgrade of the phone's database, a change to a receipt from before the upgrade, the changed copy from the real scanner and photo picker, whether the new background reads slow the list down (at the first start and later), and one backup and one restore on the phone's own receipts. Damaged pages cannot be made on the phone without changing files inside the app's storage; tests and screenshots cover the marks, the backup rows and the repair rules (section 9).

**Before installing** (the second database upgrade on the phone):

1. With the app you have now, make a fresh backup (Backup at the top of the list → Back up) and keep the file. Note the "Receipts" number in its result. This is your copy from before the upgrade.
2. Note the number of receipts in the list (scroll to the end) and the number in the trash (the Trash icon at the top of the list), or take screenshots. Open one receipt with several pages and a note, and one imported receipt with a "Photo taken" line, and take a screenshot of each.

**Install and check the upgrade:**

3. Install the CI APK over the existing app (do not uninstall) and open it. Right away, scroll the whole list quickly to the end and back to the top (the app is now reading every page once in the background): scrolling is as smooth as before and the thumbnails appear as quickly as before. The list shows the same receipts: the same number, order and dates. The trash shows the same number. The two receipts from step 2 show the same pages, note and time lines. No row says "Damaged". If any error screen appears, do not uninstall; report it.
4. Open the receipt with several pages and a note from step 2, move it to the trash, then open the trash (Trash icon), open it and tap Restore. It is back in its old place in the list with the same pages, note and time lines as in your screenshot.
5. Swipe the app away and open it again: everything is still there.

From now on, install only builds from this PR or, after it is merged, from `main`: an older build cannot open the upgraded database.

**New pages:**

6. Scan a test receipt (any piece of paper) and import one photo: each appears in the list and its page shows when opened. Move both to the trash.

**Speed after the first start:**

7. Swipe the app away and open it again. Right away, scroll the whole list quickly to the end and back to the top, then open the trash and scroll it. Scrolling is as smooth as before and the thumbnails appear as quickly as before. Then open a receipt with several pages and swipe through them: no delay.

**One backup and one restore** (Q6 (a)):

8. Backup → Back up, and save a new file. The result is "Backup saved and checked" with Receipts = the step 2 list number plus the trash number plus 2, "In the trash" = the step 2 trash number plus 2, and no "Receipts damaged on this phone" row. Then delete that file.
9. Backup → Restore, and pick the file from step 1. The result is "Restore finished", Added 0, "Already on this phone" = the "Receipts" number you noted in step 1, and no red row.

## 11. Risks

1. **A second schema upgrade on the owner's phone.** One nullable `ADD COLUMN`, the safety copy first, migration tests including a real v2 file, a fresh backup before installing (step 1). An older build cannot open v3 afterwards (section 10 says so).
2. **Format 2 is final once this PR is opened** (Q6). The fixture and the README are reviewed before the PR opens; a later change needs format 3.
3. **Pages damaged before the first start of this build** are taken as correct for good (Q3 (i)): no check, backup or restore reports them, and an older backup with the good copy can no longer repair them, which ④'s rule could. This applies to every page saved before the update, from its save until that first start; nothing can tell whether any page is affected.
4. **Pages without a fingerprint** (unreadable or malformed at every start) keep ④'s rule and its residual risk and are never marked. Pages added by restoring a format 1 backup take its `sha256`, which may describe bytes damaged before that export (④'s known gap, unchanged for old backups).
5. **The damaged marks repeat** on the list, the receipt screen and every backup until a backup with the good page is restored, and cannot be dismissed. An owner who has no such backup sees them for good. Under the owner's rule (no explanatory lines), nothing says what to do about them, and the backup result shows a red row under "Backup saved and checked" with no line; "on this phone" in its label is all that says the backup itself is fine.
6. **Extra reads while scrolling** (section 8.3): unverified on the owner's phone; one file at a time on a background thread, newest rows first, at most once per page per run; steps 3 and 7 of the phone test check for stutter at the first start and later.
7. **A page damaged after it was checked** in the same run is marked only after the next start; the backup still reports it at once.
8. **First-start I/O:** every page is read once by the backfill (seconds for a few hundred pages, unverified on the owner's phone) with one small write per page; a backup or restore started right away waits for it.
9. **A fingerprint proves bytes unchanged, not a decodable image:** a page saved truncated keeps a fingerprint of the truncated bytes (the save's header check is unchanged).
10. **A damaged mark travels to another phone** with a restore and is shown there "on this phone" until an older good backup repairs it.
11. **A page restored without the format check** (C25) may hold bytes that are not the format its extension names. It shows "This page can't be shown." and is shared or saved to the gallery as it is, as it already would be on the phone it came from.
12. **Many existing tests change** (about 19 `ReceiptPageEntity(` constructions, 17 `insertReceiptWithPages(` calls, the writer goldens, the v1 fixture's expectations, the view models' factories, the restore summary's mappings). The review checks that no assertion was dropped or weakened.

The second UX review's P1 and P2, about the repair hint lines, are resolved by removing those lines (owner decision, 2026-12-04).

## 12. Changes to earlier decisions

Labels as defined at the top of `docs/DECISIONS.md`.

Owner decisions this plan changes or extends:

- **Restore's repair rule** ("Restore repairs a page … whose file is missing or whose SHA-256 differs from the backup's, with the backup's copy when that copy matches its recorded SHA-256", owner decision): changed by the owner's ④e decision (owner decision, 2026-12-02) as section 7.3 describes, and narrowed for pages damaged before the update (Q3 (i), approved by the owner, 2026-12-04).
- **④e's "restore repairs a page only to bytes that match the stored fingerprint"** (owner decision, 2026-12-02), extended:
  - a page that has no fingerprint gets the backfill's value when its file can be fingerprinted, and otherwise keeps ④'s rule against the backup's recorded fingerprint (section 7.3; part of this plan, for the owner to approve with it);
  - a missing or empty page is filled with a damaged copy, which keeps the page marked (Q1b (i), approved by the owner, 2026-12-04);
  - a needed repair this backup cannot make is counted as "Pages not repaired" (Q4 (B), approved by the owner, 2026-12-04; what it counts: C23, Q7 item 2).
- **④e's criteria** (owner decision, 2026-12-02): extended by the owner on 2026-12-04 with the check of section 8 (owner decision, 2026-12-04); ROADMAP's ④e criteria get one added line and one note in this step's PR (section 15).
- **Q2 as decided earlier on 2026-12-04** (a count and one line on what to do): the line is dropped by the owner's later decision of the same day that no text says a damaged page can be repaired (owner decision, 2026-12-04); the count counts receipts instead of pages and becomes a top-level row (C22, Q7 item 1).
- **Known gap and residual repair risk** (owner decision, updated 2026-12-02): closed for every page with a fingerprint.
- **"A partly damaged backup adds every receipt whose images are all intact"** (approved by the owner; ④ plan Q2 a): refined by Q1 (a): a page marked damaged is intact as a file in the archive, so its receipt is added with it, also when its format no longer matches its extension (C25).
- **Nothing else of an existing receipt changes on restore** (owner decision): kept for everything the owner sees; restore writes the hidden fingerprint of a page that had none (I5).
- **"'Try again' only where retrying can succeed"** (approved by the owner, 2026-11-30): now applied to the restore result's lines, which until now showed after any failure (C24, Q7 item 3).

Other earlier decisions:

- **A restored page must match its recorded size and SHA-256 and the format its extension names** (step ④, `docs/DECISIONS.md`, "Gallery import"): the format part applies only when the page's recorded fingerprint equals its SHA-256 (C25, Q7 item 4).
- **Export: missing, empty or unreadable pages are left out and counted** (step ④): extended by the damaged case (Q1 (a)).
- **No purge and no finishing of deletes in a start that required the safety copy** (step ③c): kept; the backfill, which deletes nothing, runs there.
- **Start-up work only when the app's screen opens** (approved by the owner, 2026-11-30; ④c plan Q5): kept; the backfill is start-up work, and the check of section 8 runs only from screens.
- **Backup and restore run as one job at a time** (step ④): extended; a backup and a restore first wait for the start-up work (C17).
- **"Couldn't be restored" and its lines** (steps ④ and ④b): a repair this backup cannot make moves to "Pages not repaired" (C23); the lines follow C24.
- **List rows, the receipt screen and the result rows** (step ④b): a mark on rows and on the receipt screen, the room under a one-page receipt's page, a receipt opening on its damaged page and result rows are added (Q2, the owner's decision of 2026-12-04, C22; Q5 is asked, because the owner's delegation for ④b's visual details does not cover ④e).
- **`CLAUDE.md` Key facts** "Backup archive | `format_version` 1": becomes 2. This `CLAUDE.md` change needs the owner's approval (approving this plan approves exactly that line).

## 13. Owner answers and open questions

In these questions, a page's **fingerprint** is the app's record of the page exactly as it was saved; a page is **damaged** when its file on the phone no longer matches it.

Answered on 2026-12-04 (approved by the owner):

- **Q1:** (a) a backup keeps a damaged page, marked as damaged (archive format 2).
- **Q1b:** (i) a restore fills a missing page with a damaged copy; the page stays marked.
- **Q3:** (i) pages saved before the update get a fingerprint from the page as it is at the first start.
- **Q4:** (B) the restore result gets a red "Pages not repaired" row; the question's "Nothing to add." followed by "Pages repaired 1" stays as known.

Decided by the owner on 2026-12-04 (owner decision):

- **New request:** check a receipt's pages when it is shown (section 8).
- **Q2:** the backup result shows only a count, no receipts listed, because many damaged receipts would not fit and a date still means scrolling to find it; the backup's findings mark the receipts in the list (section 6).
- **No repair hint:** no text anywhere says or suggests that a damaged page can be repaired; the marks only say that a page is damaged; added text is kept to a label or a count, with no explanatory lines unless the owner asks. This removed "Restoring an older backup can repair it." from the receipt screen and "Damaged receipts are marked. Restoring an older backup can repair them." from the backup result.

Open:

**Q5. How should a damaged receipt look in the list and the trash?**

The receipt screen is the same in both options:

- The page pill reads "2 / 3 · Damaged" while a damaged page is on screen, and a receipt already known to be damaged opens on its first damaged page, so tapping a marked row shows the word next to the damaged page.
- A damaged one-page receipt shows a pill reading "Damaged" in the same place. So that nothing moves when it appears, every one-page receipt keeps room for it under its page, damaged or not: 32 dp more than today at the default font size. The room grows with the font size, so the pill never covers the page (today, with several pages, it covers about 8–10 dp of it at the largest font).
- TalkBack: "Page 2 of 3, damaged", announced when it appears.

Rows:

- **(A) "Damaged" in place of the page count (recommended).** In the list, "3 pages" becomes "Damaged"; in the trash, "7:10 PM, 3 pages" becomes "7:10 PM, Damaged". In ink, not red. The line keeps the height the longer of the two texts needs, so the row never changes height. The page count stays on the receipt screen and in TalkBack ("…, 3 pages, damaged").
- **(B) A badge on the thumbnail.** A round 24 dp badge in the thumbnail's bottom-right corner (away from the status-bar icons at the top of imported screenshots), in the page pill's dark glass with a thin white ring and a new white "torn page" glyph: a page outline split by a zigzag line, 16 dp with 2 dp strokes. It is not the alert triangle, which the trash uses for "Deleting soon". It is not drawn on a "No image" tile. The page count stays. The badge's meaning shows once the receipt is opened.

Recommendation: (A). The row says in a word what the receipt screen says, so nothing has to be learned, and it adds no symbol, no red in the trash and nothing over the receipt's thumbnail. Its cost: a damaged row shows "Damaged" instead of its page count.

What was checked:

- Rows (`HomeScreen.ReceiptListRow`, `TrashScreen.TrashListRow`): a tag after the time, or "3 pages · Damaged", wraps at a large font and changes the row's height (estimated from the type sizes: at font scale 2 on a 411 dp wide phone, the time, "New" and a "Damaged" tag need about 290 dp where the text column has about 234 dp). "Damaged" in place of "3 pages" is about as long; reserving the taller of the two makes it exact. The thumbnail is fixed at 80 × 106 dp.
- Receipt screen (`ReceiptDetailScreen.Viewer`, `PagePill`): the pill sits in a 44 dp room kept under the pages only when there are several; with one page the room is 12 dp. Other places were ruled out: `AppBar` leaves its title out at about font scale 1.5 and above, so a mark there would disappear; a banner in the info strip changes the viewer's height when it appears; a badge on the page covers part of the receipt (often its date or store number), which ④b keeps free. `ReceiptDetailScreen` already takes an `initialPage` and saves the current page.
- Contrast (WCAG formula, from the theme's colors): white on the pill's glass 10.2:1 over the light desk, 15.9:1 over the dark one; (A) ink text on the rows' backgrounds at least 8.7:1 (dark mode on a "New" row), 12.5:1 or more otherwise; (B) the badge's white glyph on its glass 9.3:1 over white paper and 17.6:1 over black, its edge at least 3.3:1 against any thumbnail (a mid-grey photo is the worst case).
- The trash's red stays its days-left stub and "Deleting soon" (`DaysLeftStub`, `trash_deleted_soon`); `ic_alert` (a triangle) is the stub's icon, so (B) uses a new glyph.
- Unverified: whether TalkBack on the phone announces a mark that appears while the page is already on screen (the tests check the live region and the labels); how the marks look on real receipts (the screenshots use the samples).

New strings (exact): `damaged_mark` "Damaged" (the one-page pill; in (A) also the rows); `detail_page_pill_damaged` "%1$d / %2$d · Damaged"; `detail_page_label_damaged` "Page %1$d of %2$d, damaged"; `home_row_description_damaged` "%1$s, damaged" (the list row's TalkBack label); `trash_row_time_pages_damaged` "%1$s, %2$s, damaged" (how TalkBack reads the trash row's line); `stat_receipts_damaged` "Receipts damaged on this phone" (with the existing `stat_to_trash` "Of these, in the trash" as its sub-row); `stat_not_repaired` "Pages not repaired" (Q4). (B) adds no other string (the badge is not read by TalkBack; the row's label says "damaged"). No other text is added.

**Q6. May the phone test make one backup and one restore with this build?**

- **(a) Yes (recommended).** Section 10 gets steps 8 and 9: one backup (no damaged row, the numbers of step 2; then the file is deleted) and a restore of the backup from step 1 ("Added 0", "Already on this phone" as noted, no red row). Format 2 then counts as final from the moment the PR is opened, as format 1 did in ④.
- **(b) No, as now.** The backup's comparison, the format 2 writer and the new restore rules first run on the phone's own receipts after merge.

Recommendation: (a). The database upgrade and the first start's fingerprints are already final on the phone once the build is installed; running the backup and the restore on the same receipts before merge finds a problem while it can still be fixed in this PR.

What was checked: section 10's current rule; ④'s plan ("the archive format is frozen the moment the owner holds one backup"); that the step 1 backup is format 1, so step 9 also runs the frozen v1 reader and the new restore rules against real files; the Backup button and its panel (`HomeScreen`, `backup_panel_back_up`, `backup_panel_restore`).

**Q7. Please confirm these changes to rules you saw or decided (recommended: confirm all).**

1. The backup counts damaged **receipts**, not pages, in a red row "Receipts damaged on this phone", with "Of these, in the trash" under it when some are in the trash, so the number matches the marks in the list and the trash (C22).
2. "Pages not repaired" also counts a page whose copy is damaged, missing or twice in the backup file, because restoring that file again cannot repair it either; "Couldn't be restored" counts a receipt on the phone only when a repair the file could make failed (C23).
3. "Restore the same backup again to retry." and "Restore the same backup again to repair the rest." show only when doing so can succeed (table in section 7.4), as the rule "'Try again' only where retrying can succeed" asks; until now they showed after any failure (C24).
4. A page restored as it is (marked damaged, or without a recorded fingerprint) no longer has to be the image format its extension names; otherwise one damaged page stops its whole receipt from being restored on a new phone (C25).
5. The "no repair hint" decision does not cover the restore result saying what it did: "Pages repaired", "Pages not repaired" and "Restore the same backup again to repair the rest." stay (the last only when true).
6. Where a fingerprint came from (save, first start, backup) is not stored. It cannot be added later for existing pages; it would matter only if Q3 (i) were ever revisited, and it would add a column to the database and the backup format.

- **(a) Confirm all six (recommended).**
- **(b) Change some:** name the items.

What was checked: 1, the marks are per receipt (section 8) and the backup's other red rows are top-level; `stat_to_trash` already exists. 2 and 3, every failure path in `ArchiveReader` (`PageReadResult`, its guarded reads) and `ArchiveRestorer` (`readImages`, `stage`, `phaseB`), the leftover rule in `ReceiptRepository.commitRestoredReceipt` and ④'s plan 5.7, and the rule in `docs/DECISIONS.md` (approved by the owner, 2026-11-30). 4, `ArchiveRestorer.stage()` refuses a copy whose signature does not match its extension, which refuses a receipt to add as a whole; size and SHA-256 already prove the bytes. 5, the owner's words ("Just don't say it can be repaired"): these rows report what was done. 6, C10 and `ArchiveColumnCoverageTest` (every column is mapped into the backup).

## 14. Coordinator decisions

- **C1.** The fingerprint is the SHA-256 of the page file's bytes, 64 lowercase hex digits, in `receipt_pages.sha256` (nullable); set once and never changed; every row inserted from this step on carries one.
- **C2.** At save it is computed from the bytes written while copying, without a second read.
- **C3.** Pages added by a restore take the backup's recorded fingerprint (`recorded_sha256`, else `sha256`), not a new hash of the staged bytes.
- **C4.** The backfill runs in the start-up work (only when the screen opens), also in the start that upgraded, otherwise after finishing deletes and the purge; one page at a time under `storageMutex`, with a cursor; missing, empty, unreadable, symlinked or malformed pages stay NULL and are retried at every start; it stops when the database is FAILED; nothing is hashed inside the migration.
- **C5.** Backup and restore wait for the process's start-up work before reading the phone's rows (details in C17).
- **C6.** The export treats a page without a fingerprint as before (no comparison, not counted) and still never writes the database.
- **C7.** Restore's target is the phone's fingerprint; for a page without one, the backfill's value when its file can be fingerprinted, else the backup's recorded fingerprint. The result's rows and lines follow C23 and C24.
- **C8.** Restore writes no page row of a receipt already on the phone, except a missing fingerprint: the backfill's value, or the target written right before repairing or filling the page, under the lock, after a FAILED check; a failed write means no repair or fill.
- **C9.** Fingerprints are not part of "Different, phone's kept".
- **C10.** No new index and no other column (the fingerprint's source is not stored).
- **C11.** `recorded_sha256` is required on every page of format 2, the phone's fingerprint or null; the manifest changes only its version; format 1 keeps a frozen reader.
- **C14.** The leftover rule is unchanged.
- **C15.** A real version-2 database file made once by `main`'s code is committed as a migration fixture, as ③c did for version 1.
- **C16.** The backfill writes one row per page under the lock (not per batch), accepting a few hundred small writes on the first start.
- **C17.** The wait is in `ArchiveJobs`, before the exporter and the restorer's `restore`, outside `permanentDeleteGate`, and ends on Cancel (the jobs' existing cancel paths finish them); `checkRestore` does not wait.
- **C18.** The check of section 8 has one background worker on the IO dispatcher that reads one file at a time, newest request first, the receipt screen's pages before rows, and drops a row's request when the row leaves the screen before its check started.
- **C19.** Its memo holds one entry per page, keyed by (receipt uuid, page file name, fingerprint), for the life of the process, for the screens only; save, backfill, restore and export seed it (a seed is dropped if the page was forgotten since its bytes were read); a restore repair or fill forgets the page under the lock, which also removes it from `damagedPages` at once and bumps the receipt's image version, then records the page as intact (repair) or damaged (fill) without a read; a generation number, read before the file is opened, stops an older read from storing its result; missing, empty or unreadable files are neither marked nor remembered; its lock is a leaf lock.
- **C20.** The check takes neither `storageMutex` nor `permanentDeleteGate`, writes nothing, waits for READY, stops on FAILED, and is started only by screens.
- **C21.** The trash's rows and trashed-mode receipt screens are checked and marked like the list's.
- **C22.** The backup's count is of receipts (a receipt counts once however many of its pages are damaged), including those in the trash, because the marks are per receipt; it is a red top-level row after the other red rows, with an "Of these, in the trash" sub-row when any of them is in the trash (Q7 item 1).
- **C23.** "Pages not repaired" counts every page that needed repair and that this backup cannot repair, plus a missing or empty page filled with a damaged copy; "Couldn't be restored" counts receipts: ④'s receipts to add, and receipts on the phone for which a repair or fill this backup could make was not made (section 7.4; Q7 item 2).
- **C24.** The retry lines show only where a second try can succeed, per the table of section 7.4 (Q7 item 3).
- **C25.** A page is required to be the format its extension names only when its `recorded_sha256` equals its `sha256` (Q7 item 4).
- **C26.** An empty page file counts as missing everywhere (I6).
- **C27.** A receipt with a known damaged page opens on the first one; the room under a one-page receipt's page and under several pages grows with the font size (both part of Q5's shared receipt screen).

(C12 and C13 of the first draft became Q2 and Q1b.)

## 15. Doc updates (in the PR)

- `docs/DECISIONS.md`: schema version 3 (`ADD COLUMN`, pins, the real v2 file); the fingerprint and its invariants; the backfill and what Q3 (i) means for pages from before the update; Q1 (a), Q1b (i), Q3 (i), Q4 (B) "(approved by the owner, 2026-12-04)"; Q2 (a count, no receipts listed, with the owner's reasons) and no repair hint (marks only say a page is damaged; added text only a label or a count) "(owner decision, 2026-12-04)"; Q5, Q6 and Q7 as answered; the check of section 8 "(owner decision, 2026-12-04)" with its details as unmarked entries; format 2; the repair rule and the known-gap entry updated with "Updated on <date>"; the "a page file never changes for its page id" entry extended with the repair and fill exceptions; the "Gallery import" entry's "a restored page must match … the format its extension names" amended by C25 with "Updated on <date>"; Q4's case 2 recorded as known; the C-decisions as unmarked entries.
- `docs/ROADMAP.md`, under ④e (approving this plan approves exactly these wordings):
  - one line added to the criteria: "When a receipt is shown in the list or the trash, or opened, its pages are compared with their fingerprints in the background, at most once per app run, and a damaged page is marked on its row and on the receipt screen; after a backup, every damaged page it found is marked the same way (owner decision, 2026-12-04)";
  - one note, because the criterion "Restore repairs a page only to bytes that match the stored fingerprint" does not cover two approved cases: "Decided: a missing page may be filled with a copy marked damaged, which keeps its fingerprint and stays marked (approved by the owner, 2026-12-04); a page without a stored fingerprint is repaired against the backup's recorded fingerprint, as in ④, unless its file can be fingerprinted, which then counts as correct (Q3 (i))."
  - Then tick ④e with its "Notes for later", and add to ⑤'s notes "Constraint (from ④e): ⑤'s migration test also asserts that `receipt_pages.sha256` is unchanged for every row, NULL included."
- `app/src/main/assets/archive/README.txt`: section 7.1.
- `CLAUDE.md` (needs the owner's approval): Key facts "Backup archive | `format_version` 2, documented in …". The status line is updated in the last commit as usual.
- `docs/IDEAS.md`: no change (its duplicate-import idea already names ④e's fingerprint).
- The PR also carries the owner-approved docs changes already on the branch (the narrowed "data safety" row of the subagent table, and the rule that small approved docs changes ride with the current step's PR), as that rule says.

## 16. Subagents and order of work

- **Before implementation:** a UX review (opus, high) of Q5's two options before the owner answers (CLAUDE.md: design concepts get one before the owner chooses); a further plan review (opus, high; Fable optionally, as a data-safety plan) once the answers are in, if they change the plan.
- **Implementation:** one subagent, opus, xhigh (the schema migration, the backup format and how restore merges are data safety by CLAUDE.md's definition), in its own worktree, pushing to `feat/4e-page-fingerprints`. Commits:
  0. Temporary generator test that writes `v2-from-main.db` with `main`'s code; the next commit removes the generator.
  1. Schema v3: entity, `MIGRATION_2_3`, `3.json`, pins, DAO, `COLUMN_MAPPING`, migration tests, every test call site.
  2. Fingerprint at save.
  3. Backfill, start-up order, the archive jobs' wait.
  4. Export and restore rules, format 2: writer, readers, README, goldens, then a generator commit for `format-v2.zip` and its removal, the fixture tests; the format check (C25), the order of 7.3 and the counts and summary fields of 7.4.
  5. The check of section 8 (`PageCheck`, its memo, seeding, `forget` and the image version) with its tests.
  6. Marks, the receipt screen's room and opening page, result rows and lines per Q2, Q5, C22–C24, strings, screenshot samples (every screenshot opened).
  7. Docs (section 15); `CLAUDE.md` only as approved; the ROADMAP tick and status line last.
- **Code review:** opus, high, given `git diff main`, `CLAUDE.md`, `docs/ROADMAP.md`, `docs/DECISIONS.md`, `docs/IDEAS.md`, this plan, ④'s, ③c's and ④b's plans.
- **UX review:** opus, high, on the list, trash, receipt screen, backup and restore flows with the new marks and rows (light, dark, very large font, one-handed).
- After the PR is open: the owner's phone test (section 10), then the ROADMAP tick and status line, CI green, squash merge.
