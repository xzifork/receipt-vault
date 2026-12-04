Draft — not approved

# Step ④e "Page fingerprints": plan

Revised after an independent plan review and a UX review (both opus, high), then after the owner's answers of 2026-12-04: Q1 (a) with Q1b (i), Q2 (count and one line, no receipts listed), Q3 (i) and Q4 (B) are folded in, and the owner's new request (check a receipt's pages when it is shown) is section 8. One question remains (section 13: Q5, how the marks look).

- Branch: `feat/4e-page-fingerprints`, from `main` after ④c (PR #11) and the docs PR #13. This file is `docs/plans/step-4e-page-fingerprints.md` on that branch.
- Acceptance criteria: `docs/ROADMAP.md`, step ④e. Each page's SHA-256 (its **fingerprint**: the app's record of the page as it was saved) is stored when the page is saved (scan, import, pages added by a restore). Pages saved before the upgrade get a fingerprint once. The export compares every page with its fingerprint and notices pages whose bytes changed. Restore repairs a page only to bytes that match the fingerprint, which closes ④'s known gap and its residual repair risk (④ plan, section 5.6) (owner decision, 2026-12-02). Added by the owner on 2026-12-04: a receipt's pages are also checked when it is shown in a list or opened, and a damaged page is marked (section 8; the ROADMAP line is in section 15).
- Builds on ② (save: staging, then a commit under `storageMutex`), ③c (schema v2, the safety copy in `filesDir/db-backups/`, the start-up order, no automatic deletion in a start that upgraded), ④ (archive format 1, export, restore merge and repair rules), ④b (rows, tags, info strip, result rows), ④c (start-up work runs only when the app's screen opens).
- One schema upgrade (v2 → v3, one `ADD COLUMN`) and one archive format change (format 2). No new library, no new permission, no new screen.
- A narrow data-integrity step: nothing about page editing, versions or a history (the removed ④d) is in it.

## 1. What the owner sees

Example numbers (also used in the screenshot samples): 214 receipts, 3 of them in the trash, 391 pages, 412 MB. Page 2 of the 3-page receipt from Tue, Nov 3, 2026, 7:10 PM changed after it was saved.

- **First open after installing:** nothing new. The list, the trash and every receipt look as before. In the background the app reads each existing page once to record its fingerprint (section 5); there is no progress and no message. If the upgrade cannot run, the existing screens show ("Couldn't make a safety copy" with its lines, or "Receipts can't be opened"); their texts do not change.
- **Scan and import:** no change.
- **The list and the trash** (section 8; look per Q5, recommended (A)): when the damaged receipt's row comes on screen, a moment later a small red "Damaged" tag appears after its time:

  ```
   3   [thumbnail]  7:10 PM  [Damaged]
  Tue               3 pages
                    Test note
  ```

  The trash shows the same tag on its rows. A receipt whose pages are intact, or have no fingerprint, shows nothing new.
- **The receipt screen** (page 2 of 3 on screen): the "2 / 3" pill gets a small red alert icon, and the info strip starts with a red banner:

  ```
  [ page 2 on the desk ]                (!) 2 / 3
  ───────────────────────────────────────────────
  This page is damaged                      (red, bold, on the red wash)
  Restoring an older backup can repair it.
  Scanned                Tue, Nov 3, 2026, 7:10 PM
  Test note
  Edit note                     To gallery   Share
  ```

  Swiping to page 1 (intact) removes the banner and the pill's icon. In a receipt in the trash the banner sits under the trash banner.
- **Back up, every page intact:** no change ("Backup saved and checked", Receipts 214, In the trash 3, Pages 391, File size 412 MB, "The file isn't encrypted. Anyone with it can see every receipt.").
- **Back up, one page damaged** (Q1 (a), Q2):

  ```
  Backup saved and checked
  Receipts                       214
    In the trash                   3
  Pages                          391
    Damaged on this phone          1     (red)
  File size                   412 MB
  (!) Damaged receipts are marked. Restoring an older backup can repair them.
  (lock) The file isn't encrypted. Anyone with it can see every receipt.
  ```

  The page is in the backup as it is now, marked as damaged. From then on, for the rest of this run of the app, every damaged receipt shows its "Damaged" tag in the list and the trash and its banner on the receipt screen, whether or not its row was on screen before (section 8.2). The row and the line come back on every later backup on this phone until the page is repaired, and they cannot be dismissed.
- **Restore the backup just made, on the same phone:** its copy of the page is the damaged one, so it is not used: "Restore finished", Added 0, Already on this phone 214, **Pages not repaired 1** (red; no "Restore the same backup again to retry." line).
- **Restore an older backup made before the damage** (205 receipts, all on the phone): its copy matches the fingerprint, so the page is repaired: "Restore finished", Added 0, Already on this phone 205, Pages repaired 1. The tag and the banner are gone, and the next backup has no damaged row. The question before it still says "Nothing to add." and "Receipts already here stay as they are." (known since ④; kept by the owner's Q4 answer).
- **Restore this backup onto a new phone:** the receipt arrives with page 2 as it is, still marked as damaged; that phone's list, receipt screen and backups mark it the same way ("on this phone"), and an older backup with the good page can still repair it there. If a phone has that receipt but page 2's file is missing, the restore puts the damaged copy in place (Q1b (i)): the page shows again, keeps its marks and counts as "Pages not repaired".
- **Other restore results:** unchanged. "Couldn't be restored" keeps ④'s meaning (a good copy exists in the file but could not be used: damaged or missing in the file, no space, a write error), so its retry line stays true.

Failure cases and how they show:

| Case | What the owner sees |
|---|---|
| Safety copy fails at the upgrade | Existing "Couldn't make a safety copy" screen; nothing upgraded |
| Migration fails | Existing "Receipts can't be opened" screen; the old file and its copy stay |
| Backup or restore started while the first start is still recording fingerprints | "Backing up" at "Reading receipts", or "Restoring" at "Checking the backup", without a count until it is done (seconds); Cancel works as before |
| A page cannot be read when its fingerprint would be recorded | Nothing; it is tried again at every later start (section 5); such a page is never marked |
| A page file is missing | Existing "No image" in the list, "This page can't be shown." on the receipt screen, "Pages left out, unreadable" in a backup; never "Damaged" |
| A page's bytes changed | The tag, the banner, the backup row |
| Restore: a damaged or missing page and the backup has only a damaged copy | "Pages not repaired"; a missing page is filled with the damaged copy |
| A page gets damaged after it was checked in this run of the app | Its marks appear after the app is next opened (section 8) |
| A build from before this step is installed afterwards | It cannot open the upgraded database and shows its "Receipts can't be opened" screen (as after ③c) |

## 2. Schema version 3

### 2.1 The column

- `receipt_pages.sha256 TEXT`, nullable: the fingerprint, 64 lowercase hex digits, or NULL when none is recorded yet.
- `ReceiptPageEntity` gets `@ColumnInfo(name = "sha256") val sha256: String?` with no Kotlin default, so every constructor call decides.
- No new index (the backfill's query filters a small personal table; ②'s schema rule) and no other column (C10).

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
- `setFingerprintIfMissing(id, sha256): Int`: `UPDATE receipt_pages SET sha256 = :sha256 WHERE id = :id AND sha256 IS NULL`. No other query writes the column.
- `pageFingerprints(uuid): List<PageFingerprint>` (`file_name`, `page_index`, `sha256`) for the check of section 8 (read only).

## 3. Fingerprint rules and invariants

- **I1.** A page file's bytes never change for its page id (④), except a restore repair, which writes only bytes equal to the page's fingerprint (section 7.3), and a missing file filled with a damaged copy (Q1b (i)), which keeps the page's fingerprint of the good version.
- **I2.** `sha256` is NULL or 64 lowercase hex digits. Once set it never changes and never goes back to NULL: it is written only by an insert with a value or by `setFingerprintIfMissing`.
- **I3.** Every page row inserted by this build carries a fingerprint. NULL exists only for rows from before the upgrade that the backfill has not filled.
- **I4.** One file, one row: a file `receipts/<uuid>/<page id>.<ext>` is named by exactly one row (page ids are random per save; a backup's page ids are unique per receipt, which the strict reader checks). So all rows naming a file have the same fingerprint or are all NULL.
- **I5.** The export and the check of section 8 never write. Restore writes a fingerprint for a receipt already on the phone only right after it repaired or filled a page that had none (C8).

## 4. Fingerprint at save

| Write path | Fingerprint | How |
|---|---|---|
| Scan | SHA-256 of the bytes written | `copyAndSync` updates a `MessageDigest` in its copy loop (no second read); `PreparedReceipt` carries one per page; `moveRecheckAndInsert` inserts it with the rows |
| Gallery import | same | same code path |
| Receipt added by a restore | the backup's recorded fingerprint: `recorded_sha256`, or `sha256` when that is null or the backup is format 1 | staging already verifies the copy's `sha256` while reading the entry; no new hash |
| Page repaired or filled by a restore | unchanged when the row has one; set to the target (section 7.3) right after when it had none | C8 |
| Backfill (pages from before the upgrade) | SHA-256 of the bytes as found | section 5 |

The rename into `receipts/` (an atomic move) does not change bytes, so the hash taken while copying is the stored file's. A failed or cancelled save inserts no row, as before. Each of these paths also tells the check of section 8 the result it already knows (C19), so a page just hashed is not read again for it.

## 5. Pages saved before the upgrade (the backfill)

Every page gets **the hash of its bytes as found at the first start of this build** (owner's answer to Q3: (i), approved by the owner, 2026-12-04). A page that was already damaged before that start is taken as correct for good: no check, backup or restore reports it, and an older backup with the good copy no longer repairs it.

- **When:** in the start-up work, which runs only when the app's screen opens (④c), after READY. In a start whose open required the safety copy it runs right after READY (finishing deletes and the purge are skipped there); in other starts it runs after them, so it does not hash pages that are about to be deleted. It runs in every start; after the first complete pass only rows still NULL are left.
- **How:** `ReceiptRepository.backfillPageFingerprints()` walks `pagesWithoutFingerprint` with a cursor on the row id (batches of 50). For each page, under `storageMutex` and one page at a time: stop if the database status is FAILED; re-read the row (gone or already set: skip); validate the path through `ReceiptFiles` (invalid: skip); require a regular file (not following symlinks), longer than zero bytes, whose format signature matches its extension (`ImageFormats.detect`, the same signature check restore applies to its own pages); hash it; `setFingerprintIfMissing`.
- **One update per page (C16):** a few hundred small write transactions on the first start, plus one row re-read per page; later starts only touch rows still NULL. Batching the updates would either hold `storageMutex` across 50 file reads (a save's commit would wait seconds) or hash outside the lock, which lets a restore repair slip between the hash and the update and the old bytes be recorded. Holding the lock for one file's hash keeps a save waiting at most that long.
- **Pages that cannot be fingerprinted** (missing, empty, unreadable, a symlink or directory, wrong signature): stay NULL, are logged with the receipt's uuid and page id, and are tried again at every later start. Such a page keeps ④'s rules: the export exports it as before (when readable) without comparing, a restore may repair it against the backup's recorded fingerprint (section 7.3), and the check of section 8 skips it.
- **Failures:** an I/O error on one file skips that page; a database error stops the pass for this start (logged, like finishing interrupted deletes); process death loses nothing (each update is its own transaction; the next start continues with the rows still NULL).
- **Backup and restore wait for the start-up work (C5, C17):**
  - `ArchiveJobs` waits for this process's start-up work before it calls the exporter (`startExport`) or the restorer's `restore` (`confirmRestore`). `checkRestore` does not wait: the question reads only the backup's list and the phone's rows (its "Space needed" counts only receipts to add), never fingerprints or page files.
  - The wait is outside `permanentDeleteGate`: the 30-day purge, part of the start-up work, takes that gate, so waiting inside it would never end.
  - It honours `CancelSignal`: on Cancel the wait ends and the exporter or restorer is called with the cancelled signal, so their existing cancel paths finish the job ("Backup cancelled", the new empty file deleted; "Restore cancelled", nothing changed).
  - Meanwhile the screen shows the job's first stage without a count ("Backing up" at "Reading receipts"; "Restoring" at "Checking the backup"), which is what `BackupViewModel` shows before a first progress report.
  - If the start-up work stopped on a database error, the wait ends and the job runs as today (a FAILED database ends it as today; pages left without a fingerprint follow ④'s rules). If no start-up work was started in the process, nothing is waited for.
  - Once the pass is done, every page whose file is present and well formed has a fingerprint before an export compares it or a restore repairs it.

## 6. Export

The export reads all rows in one read transaction as before (now with `sha256`), and its first read of each page (size, CRC-32, SHA-256) is compared with the row's fingerprint:

| Phone row | Bytes read | In the archive | Counted |
|---|---|---|---|
| fingerprint F | hash F | the page, `sha256` F, `recorded_sha256` F | no |
| NULL (also with a wrong signature) | hash H | the page, `sha256` H, `recorded_sha256` null, as in ④ | no |
| fingerprint F | hash D ≠ F | the page with its current bytes, `sha256` D, `recorded_sha256` F (marked damaged) | "Damaged on this phone", logged with uuid and page id |
| any | missing, empty, unreadable | left out (④, unchanged) | "Pages left out, unreadable" (unchanged) |

- `ExportResult.Saved` and `BackupDialogState.ExportSaved` gain `damagedPages` (a count).
- `exportSavedLines` adds the red sub-row "Damaged on this phone" under "Pages", shown only when non-zero. No receipt is listed (owner decision, 2026-12-04: many damaged receipts would not fit, and a date still means scrolling to find it).
- Below the rows, only when the count is not zero, the line "Damaged receipts are marked. Restoring an older backup can repair them." (`JobLine` with the alert icon), above the existing "The file isn't encrypted. Anyone with it can see every receipt." (lock icon). The screen then has its title and exactly two lines, the most the UI text rule allows; without damage it keeps its one line as today.
- **The export feeds the check of section 8:** for every page it compared with a fingerprint, it records the result (intact or damaged, keyed by the fingerprint it compared with) in the check's memo, so after a backup every damaged receipt is marked in the list, the trash and on its receipt screen for the rest of that run, and no page the export read is read again by the check in that run (section 8.2).
- Unchanged: the second read must match the first (else `export-changed`), the written file is verified by the strict reader, and an export never writes the database or `filesDir` (the memo is memory only).

## 7. Restore

### 7.1 Archive format 2

Owner's answer to Q1: (a), keep a damaged page in the backup, marked (approved by the owner, 2026-12-04).

- Format 1 plus one required key on every page: `"recorded_sha256"`, the fingerprint the phone had stored for the page (64 lowercase hex digits), or null when it had none. It is written for every page, not only damaged ones, so `receipt_pages.sha256` maps one to one (`COLUMN_MAPPING`: `"receipt_pages.sha256" to "\"recorded_sha256\""`) (C11). A page is marked damaged when `recorded_sha256` is not null and differs from `sha256`; `sha256` keeps its meaning (the hash of the bytes in this file).
- `manifest.json` is unchanged except `"format_version": 2`. The writer writes only 2. Restore reads 1 through a frozen v1 reader (exactly the four v1 page keys; `recordedSha256 = null`) and 2 through the v2 reader (exactly five keys, strict as before); 3 or higher is refused as "made by a newer version".
- `ArchivePage` gains `recordedSha256: String?` and `fingerprint = recordedSha256 ?: sha256`.
- `README.txt` (shipped in every archive): "Current format_version: 2"; section 3 documents `"recorded_sha256"` and the damaged mark; section 7 states the repair rule of 7.3, that a page marked damaged is restored as it is when its receipt is added, and that it fills a page that is missing on the phone; section 9 adds "2   Adds "recorded_sha256" to each page."
- Fixtures: `format-v1.zip` stays byte for byte and is restored by `ArchiveFormatV1FixtureTest` forever (its expectations gain fingerprint = the page's `sha256`). A new synthetic `format-v2.zip` (one page marked damaged, one with `recorded_sha256` null, one receipt in the trash) is made once by a temporary generator test, committed, and restored with every value by a new `ArchiveFormatV2FixtureTest`, kept forever. The writer goldens `expected-manifest.json` and `expected-receipts.json` become format 2.

### 7.2 Receipts the phone does not have

Added as in ④, each page row with the backup's fingerprint (`fingerprint` above; format 1: `sha256`). Staging still verifies each copy's size and `sha256`. A page marked damaged is intact as a file in the archive, so its receipt is added with that page's current bytes and the recorded fingerprint; a later restore of an older backup with the good copy then repairs it on that phone. It counts only under "Added". The leftover rule is unchanged (C14): it compares a leftover directory's files with the staged copies' `sha256`, so a damaged-but-intact copy behaves like any other.

### 7.3 Pages of receipts already on the phone

For a backup page whose id the phone's receipt has, the **target** T is the phone row's fingerprint; when that is NULL, the backup's `fingerprint` (format 1: its `sha256`, which is ④'s rule).

- The page **needs repair** when the phone's file is missing, not a regular file, or its SHA-256 is not T.
- The backup's copy is **usable** only when its `sha256` equals T. So a copy marked damaged is never used to repair a page without a fingerprint (T is its recorded value, which its bytes do not match), and for a page with one only if the phone recorded exactly those bytes.
- **A missing page with only a damaged copy is filled from it** (owner's answer to Q1b: (i), approved by the owner, 2026-12-04): the phone's file is missing or not a regular file, and the backup's copy is intact in the archive but not usable. The row keeps (or gets, C8) the fingerprint of the good version, so the page stays marked and a later restore of a good copy repairs it. A page whose file exists, damaged, is never overwritten with a different damaged copy.
- Phase A stages a copy when the page needs repair and the copy is usable, or when the phone's file is missing and the copy is intact. As in ④, each staged page first checks free space for its own size; a copy that is not staged needs none. `check`'s "Space needed" counts only receipts to add (`bytesToAdd`, unchanged).
- Phase B re-reads the row under `storageMutex`, recomputes T from that fresh row (the backfill may have set it meanwhile) and re-checks the file. It repairs only if the staged copy still equals T and the file still does not; it fills only if the file is still missing. When the row had no fingerprint, it then sets it to T in the same locked step (`setFingerprintIfMissing`, C8): for a repair that is exactly what the next start's backfill would record for those bytes; for a fill it keeps the good version's value; and it closes the window in which a second restore with a different recorded value could replace the page again before that start. After either, it tells the check of section 8 to forget that page (C19).
- **Counting** (owner's answer to Q4: (B), approved by the owner, 2026-12-04): "Pages repaired" counts repairs to T. **"Pages not repaired"** (red, new) counts pages that needed repair whose copy in this backup is not usable, including a missing page filled with a damaged copy; it has no retry line, because restoring the same backup again cannot help. "Couldn't be restored" counts only a usable copy (or a damaged copy for a fill) that could not be used (damaged or missing in the archive, no space, a write error), ④'s meaning, with its retry line. A page id the backup does not have is never counted (④).
- Restore writes no other page row of a receipt on the phone (I5). "Different, phone's kept" compares the receipt's columns and its list of page files as before, not fingerprints (C9). Nothing else of an existing receipt changes.
- Known and kept (owner's answer to Q4, case 2): the restore question cannot know about repairs, so it may say "Nothing to add." and the result "Pages repaired 1".

This closes ④'s residual risk: a backup that recorded a page's damaged bytes can no longer put them back over a good file with a fingerprint.

## 8. Checking pages when they are shown

The owner asked on 2026-12-04 that a receipt's pages be checked when the receipt appears, not only at the next backup. This is detection only: nothing is written, nothing is repaired.

### 8.1 What is checked, and when

- **List and trash rows:** when a receipt's row is on screen in the list or the trash, its pages are checked in the background. The trash is included (C21): its receipts are in every backup and can be restored, and its rows and receipt screen already share the list's design.
- **Receipt screen:** when a receipt screen opens (active or trashed mode), all its pages are checked first, before any row's.
- **After a backup:** every page the backup compared is already known (section 6), so every damaged receipt is marked for the rest of the run, also those whose rows were never on screen, and nothing the backup read is read again.
- **Only pages with a fingerprint** are checked. A page whose row is NULL is skipped and never marked.
- **At most once per page per run of the app:** results are remembered until the process ends (C19).
- A page is **damaged** when its file is a regular file whose SHA-256 differs from its fingerprint. A missing, empty or unreadable file is not marked damaged: the existing "No image" and "This page can't be shown." already show it, and such a result is not remembered (the next showing tries again; a missing file costs one `stat`).

### 8.2 How

- `PageCheck` (in `data/`), one per process, created by `AppContainer` and handed to `HomeViewModel`, `TrashViewModel` and `ReceiptDetailViewModel` through their factories.
- `request(uuid)` from a row (a `LaunchedEffect` keyed by the uuid while the row is composed; leaving composition withdraws the request if its check has not started) and `requestFirst(uuid)` from the receipt screen. One worker coroutine on the IO dispatcher (`limitedParallelism(1)`) takes the newest request first, so the rows on screen go before rows flung past, and the receipt screen's pages go before both (C18). It reads one file at a time with a 64 KiB buffer, so it never competes with more than one thumbnail decode and never touches the UI thread.
- For each request it reads `pageFingerprints(uuid)` (one query), skips NULL rows and pages already remembered with the same fingerprint, then hashes each remaining file (path validated through `ReceiptFiles`, no symlinks followed).
- Results: `damagedPages: StateFlow<Map<String, Set<String>>>` (receipt uuid → damaged page file names). The list and trash rows show the tag when their uuid has an entry; the receipt screen shows the banner and the pill's icon for the page on screen when its file name is in the set.
- **Memo (C19):** one entry per page, keyed by (receipt uuid, page file name, fingerprint), holding intact or damaged, for the life of the process.
  - Seeded without reading: a save records its pages as intact (hashed while copying); the backfill records each page it fingerprints as intact; a restore records an added receipt's pages as intact, or damaged when marked so in the backup; an export records every page it compared with a fingerprint as intact or damaged (section 6). A seed carries the generation number the page had when its bytes were read and is dropped if `forget` ran since. Export and restore never run at the same time (④'s one job at a time), so an export's seeds cannot race a repair; a later repair or fill forgets the page as below, and the check reads it again the next time it is shown.
  - A new fingerprint (backfill, C8) changes the key, so the old entry no longer applies.
  - A restore repair or fill calls `forget(uuid, fileName)` under `storageMutex` right after its rename. A per-page generation number, bumped by `forget`, stops a check that read the file before the rename from storing its result afterwards.
  - A permanent delete forgets the receipt's entries (memory only; uuids are never reused).
  - A page damaged after it was checked keeps its "intact" entry until the app's process ends; it is marked after the next start (accepted: at most once per run is the owner's cost bound).
- **Locks and process rules (C20):** the check takes neither `storageMutex` nor `permanentDeleteGate`, like the thumbnails it sits next to: it only reads, a repair replaces a file by an atomic rename (a reader sees the whole old or the whole new file, and the generation number discards the old result), and a file deleted under it reads as missing (no mark). It does nothing until the database status is READY and stops when it is FAILED or BACKUP_FAILED. It is started only by screens, so a process started only by the share provider (④c) never checks anything.

### 8.3 Cost

- Pages are about 0.3–2 MB each (step-2 plan, R6); this vault averages 1.8 pages per receipt (391 / 214).
- **Per screen of the list:** about 5–6 rows at the default font size (a row is about 122 dp: the 106 dp thumbnail plus padding), so 5–6 receipts × 1.8 pages × 0.3–2 MB ≈ 3–22 MB read and hashed, about 10–100 ms of background work at the speeds below. At a very large font about 3 rows fit, so less.
- **Per run of the app:** at most every page once. Scrolling the whole list of 214 receipts reads all 391 pages, about 120–780 MB, about 0.5–4 s of background work spread over the scroll. Opening one receipt reads its pages (up to a few MB). Pages hashed by the save, the backfill, a restore or a backup in the same run are not read again (after a backup, none at all).
- **Unverified on the owner's phone:** SHA-256 speed (Android's default provider uses the CPU's SHA instructions on ARMv8, typically several hundred MB/s or more) and file read speed of app storage (typically several hundred MB/s). Whether the extra reads make scrolling stutter is checked by a manual step (section 10, step 7) and guarded in tests by the rule that the check never runs on the main thread and reads one file at a time (section 9).

## 9. Tests

`./gradlew assembleDebug testDebugUnitTest`, every screenshot opened and checked.

- **Migration** (`MigrationTest`): a v2 database from `2.json` with receipts (one in the trash, notes and nulls, several pages) migrated to 3 with Room's validation: every column of every row unchanged, `deleted_at` unchanged for every row (NULL included), every `sha256` NULL. Chained 1 → 3. A real version-2 file made once by `main`'s v2 code (`app/src/test/resources/databases/v2-from-main.db`, synthetic content, via a temporary generator test as in ③c) through the real start path: a `v2-to-v3` copy equal to the original, every value kept, no deletes and no purge in that start, the backfill fills the pages whose files the test placed and leaves the others NULL, nothing deleted. The existing v1 real-file test now ends at 3. A failing 2 → 3 migration leaves the original and its copy and shows the error screen.
- **Hashes and open:** `SchemaIdentityHashTest` (v1 and v2 unchanged, v3 pinned); `DatabaseOpenFailureTest` uses version 4 as "newer"; `DatabaseBackupTest` and `DatabaseBackupStartTest` with the `v2-to-v3` label.
- **Save:** scan and import (JPEG, PNG, WebP, HEIC; several pages): each row's `sha256` equals the SHA-256 of its stored file; failed and cancelled saves insert nothing.
- **Backfill** (`PageFingerprintBackfillTest`): fills NULL rows with their file's hash; never changes a set fingerprint even when the file differs; missing, empty, directory, symlink, wrong-signature and unreadable pages stay NULL and are filled at a later pass once readable; more pages than one batch; runs in a start that needed the safety copy while deletes and the purge do not, and after them in other starts; stops when FAILED; a restore repair between the pass's read and its update cannot interleave (test seam under the lock); runs only from the activity's start-up work (④c's start tests unchanged).
- **The wait** (`ArchiveJobsTest`): export and restore wait for the start-up work; `checkRestore` does not; with a purge pending in the start-up work (held at a seam) an export started meanwhile waits, then runs, with no deadlock; Cancel during the wait ends in "Backup cancelled" (the empty file deleted) or "Restore cancelled" with nothing changed; a start-up work that stopped on a database error ends the wait.
- **Archive JSON** (`ArchiveJsonTest`): v2 golden output; the v2 reader refuses a missing, extra or malformed `recorded_sha256` (uppercase, wrong length, a number); the v1 reader still reads format 1 and refuses `recorded_sha256` in it. `ArchiveColumnCoverageTest` reads `3.json`. `ArchiveReadmeTest` for the README.
- **Export** (`ArchiveExportTest`): intact page with a fingerprint; NULL page; a NULL page whose file has the wrong signature is still exported as in ④; changed bytes of the same and of a different size (kept, marked, counted); missing file still "unreadable", not "damaged"; the database rows are identical before and after an export; after an export the check's memo holds every compared page (damaged ones marked) and a later row request reads nothing.
- **Restore** (`ArchiveRestoreRepairTest`, `ArchiveRestoreMergeTest`, `ArchiveRestoreLeftoverTest`, `RestorePreviewCountsTest`): ④'s residual-risk scenario with a format 2 and a format 1 backup (good file stays); a damaged phone file repaired from an older good backup; a damaged phone file with only a damaged copy (untouched, "Pages not repaired"); a missing phone file with only a damaged copy (filled, fingerprint kept, "Pages not repaired"); NULL phone rows follow ④'s rule against the backup's recorded fingerprint, a copy marked damaged never repairs them, and after a repair or fill the row holds T; a usable copy damaged in the archive or with no space counts as "Couldn't be restored"; phase B uses the fresh row; no other page row of an existing receipt is written; added receipts carry `recorded_sha256`, else `sha256`; the leftover rule with a page marked damaged in the backup (an identical leftover is replaced, a different one is refused); a copy that is not staged needs no free space; the question's "Space needed" is unchanged; a repair or fill makes the check forget that page.
- **Round trip** (`ArchiveRoundTripTest`): export, then restore onto an empty phone: every value including fingerprints; a NULL fingerprint arrives as the export-time hash; a page marked damaged arrives with its bytes and recorded fingerprint and is reported by the next export there. `ArchiveFormatV2FixtureTest` and the updated `ArchiveFormatV1FixtureTest`.
- **Check** (`PageCheckTest`, plain JUnit with a test dispatcher and a counting file reader): match → intact; mismatch → damaged; NULL → never read; missing, empty or unreadable → not marked and not remembered; a second request reads nothing (memo); a new fingerprint is checked again; seeding by save, backfill, restore and export → no read; a seed taken before a `forget` is dropped; `forget` → read again; a check that read before `forget` does not store its result (seam); newest request first and the receipt screen first; a withdrawn request is not read; one file at a time and never on the main thread; nothing before READY, nothing when FAILED; nothing written to the database or to `filesDir` (rows and files compared before and after).
- **UI:**
  - The export line mapping and `StatRowsTest` (the row only when non-zero, red; the damaged line only then, above the not-encrypted line); the restore line mapping ("Pages not repaired" only when non-zero, red, and no retry line for it); `BackupViewModelTest`, `HomeViewModelTest`, `TrashViewModelTest` and `ReceiptDetailViewModelTest` pass the values through.
  - Interaction (`HomeScreenTest`, `TrashScreenTest`, `ReceiptDetailScreenTest`): the row's TalkBack label ends with ", damaged"; the banner follows the page on screen; the page's label reads "Page 2 of 3, damaged".
  - Screenshots, each light and dark: `HomeScreenScreenshotTest` (the example row with "Damaged", and with both "New" and "Damaged"), `TrashScreenshotTest` (a damaged row), `ReceiptDetailScreenshotTest` (page 2 of 3 with the banner and the pill icon; a one-page receipt with the banner; trashed mode with both banners), `BackupSurfaceScreenshotTest` (export-done with the damaged row and both lines; restore-done with "Pages not repaired"). `FontScaleScreenshotTest` at its largest font scale: the damaged row, the receipt screen with the banner, the export-done sample.
- `ManifestPermissionsTest` unchanged and passing.

## 10. Manual test on device (for the PR description)

**Do not make a backup with this build while this PR is open.** A backup made with it would fix the new backup format (version 2) before the review is finished, because every later build must keep restoring it. Once the PR is merged, backups are fine.

Only what tests cannot cover: the real upgrade of the phone's database, a change to a receipt from before the upgrade, the changed copy from the real scanner and photo picker, and whether the new background checks slow the list down. Damaged pages cannot be made on the phone without changing files inside the app's storage; tests and screenshots cover the marks, the backup rows and the repair rules (section 9).

**Before installing** (the second database upgrade on the phone):

1. With the app you have now, make a fresh backup (⋮ → Backup → Back up) and keep the file. This is your copy from before the upgrade.
2. Note the number of receipts in the list (scroll to the end) and the number in the trash (⋮ → Trash), or take screenshots. Open one receipt with several pages and a note, and one imported receipt with a "Photo taken" line, and take a screenshot of each.

**Install and check the upgrade:**

3. Install the CI APK over the existing app (do not uninstall) and open it. The list shows the same receipts: the same number, order and dates. The trash shows the same number. The two receipts from step 2 show the same pages, note and time lines. No receipt shows a red "Damaged" tag. If any error screen appears, do not uninstall; report it.
4. Open the receipt with several pages and a note from step 2, move it to the trash, then open ⋮ → Trash, open it and tap Restore. It is back in its old place in the list with the same pages, note and time lines as in your screenshot.
5. Swipe the app away and open it again: everything is still there.

From now on, install only builds from this PR or, after it is merged, from `main`: an older build cannot open the upgraded database.

**New pages:**

6. Scan a test receipt (any piece of paper) and import one photo: each appears in the list and its page shows when opened. Move both to the trash.

**Speed:**

7. Swipe the app away and open it again. Right away, scroll the whole list quickly to the end and back to the top, then open the trash and scroll it. Scrolling is as smooth as before and the thumbnails appear as quickly as before. Then open a receipt with several pages and swipe through them: no delay.

Remember: no backup with this build until this PR is merged.

## 11. Risks

1. **A second schema upgrade on the owner's phone.** One nullable `ADD COLUMN`, the safety copy first, migration tests including a real v2 file, a fresh backup before installing (step 1). An older build cannot open v3 afterwards (section 10 says so).
2. **Format 2 is frozen once the owner holds a v2 backup.** Hence no backup during the PR test; the fixture and the README are reviewed before merge.
3. **Pages damaged before the first start of this build** are taken as correct for good (Q3 (i)): no check, backup or restore reports them, and an older backup with the good copy can no longer repair them, which ④'s rule could. This applies to every page saved before the update, from its save until that first start; nothing can tell whether any page is affected.
4. **Pages without a fingerprint** (unreadable or malformed at every start) keep ④'s rule and its residual risk and are never marked. Pages added by restoring a format 1 backup take its `sha256`, which may describe bytes damaged before that export (④'s known gap, unchanged for old backups).
5. **The damaged marks repeat** on the list, the receipt screen and every backup until a backup with the good page is restored, and cannot be dismissed. An owner who has no such backup sees them for good.
6. **Extra reads while scrolling** (section 8.3): unverified on the owner's phone; one file at a time on a background thread, newest rows first, at most once per page per run; step 7 of the phone test checks for stutter.
7. **A page damaged after it was checked** in the same run is marked only after the next start; the backup still reports it at once.
8. **First-start I/O:** every page is read once by the backfill (seconds for a few hundred pages, unverified on the owner's phone) with one small write per page; a backup or restore started right away waits for it.
9. **A fingerprint proves bytes unchanged, not a decodable image:** a page saved truncated keeps a fingerprint of the truncated bytes (the save's header check is unchanged).
10. **A damaged mark travels to another phone** with a restore and is shown there "on this phone" until an older good backup repairs it.
11. **Many existing tests change** (about 19 `ReceiptPageEntity(` constructions, 17 `insertReceiptWithPages(` calls, the writer goldens, the v1 fixture's expectations, the view models' factories). The review checks that no assertion was dropped or weakened.

## 12. Changes to earlier decisions

Labels as defined at the top of `docs/DECISIONS.md`.

Owner decisions this plan changes or extends:

- **Restore's repair rule** ("Restore repairs a page … whose file is missing or whose SHA-256 differs from the backup's, with the backup's copy when that copy matches its recorded SHA-256", owner decision): changed by the owner's ④e decision (owner decision, 2026-12-02) as section 7.3 describes, and narrowed for pages damaged before the update (Q3 (i), approved by the owner, 2026-12-04).
- **④e's "restore repairs a page only to bytes that match the stored fingerprint"** (owner decision, 2026-12-02), extended:
  - a page that has no fingerprint (unreadable or malformed at every start) keeps ④'s rule against the backup's recorded fingerprint (section 7.3; part of this plan, for the owner to approve with it);
  - a missing page is filled with a damaged copy, which keeps the page marked (Q1b (i), approved by the owner, 2026-12-04);
  - a needed repair without a usable copy is counted as "Pages not repaired" (Q4 (B), approved by the owner, 2026-12-04).
- **④e's criteria** (owner decision, 2026-12-02): extended by the owner on 2026-12-04 with the check of section 8 (owner decision, 2026-12-04); ROADMAP's ④e criteria get one added line in this step's PR (section 15).
- **Known gap and residual repair risk** (owner decision, updated 2026-12-02): closed for every page with a fingerprint.
- **"A partly damaged backup adds every receipt whose images are all intact"** (approved by the owner; ④ plan Q2 a): refined by Q1 (a): a page marked damaged is intact as a file in the archive, so its receipt is added with it.
- **Nothing else of an existing receipt changes on restore** (owner decision): kept for everything the owner sees; restore writes the hidden fingerprint of a page it just repaired or filled when the page had none (C8).

Other earlier decisions:

- **Export: missing, empty or unreadable pages are left out and counted** (step ④): extended by the damaged case (Q1 (a)).
- **No purge and no finishing of deletes in a start that required the safety copy** (step ③c): kept; the backfill, which deletes nothing, runs there.
- **Start-up work only when the app's screen opens** (approved by the owner, 2026-11-30; ④c plan Q5): kept; the backfill is start-up work, and the check of section 8 runs only from screens.
- **Backup and restore run as one job at a time** (step ④): extended; a backup and a restore first wait for the start-up work (C17).
- **List rows, the receipt screen and the result rows** (step ④b): a tag, a banner, a pill icon, result rows and a result line are added (Q2, owner decision, 2026-12-04; Q5 is asked, because the owner's delegation for ④b's visual details does not cover ④e).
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
- **Q2:** the backup result shows only the count "Damaged on this phone" and one line on what to do, no receipts listed, because many damaged receipts would not fit and a date still means scrolling to find it; the backup's findings mark the receipts in the list (section 6).

**Q5. How should a damaged page be marked in the list and on the receipt screen?**

Both options use only the existing ④b parts (tags, the red wash and red ink of the trash banner, the info strip, the page pill), follow the UI text rule (a title plus one line saying what you can do), and apply the same way in the trash.

- **(A) A tag on the row, a banner on the receipt screen (recommended).**
  - List and trash row: a "Damaged" tag right after the time (and after "New" when both show), shaped like the "New" tag (6 dp corners, 11/14 sp bold, 6 × 1 dp padding) but red ink on the red wash. TalkBack: the row's label ends with ", damaged". At a very large font the tags wrap below the time instead of being cut.
  - Receipt screen, while a damaged page is on screen: at the top of the info strip (below the trash banner in the trash), a banner on the red wash with 8 dp corners and 12 × 8 dp padding, like the trash banner: "This page is damaged" (14/21 sp bold, red) and "Restoring an older backup can repair it." (12.5/18 sp, ink). For several pages, the "2 / 3" pill shows a 12 dp red alert icon before the numbers; TalkBack: "Page 2 of 3, damaged". Swiping to an intact page hides both.
- **(B) Quieter: red text instead of a tag, no pill icon.**
  - List and trash row: the page-count line reads "3 pages · Damaged", the second part in red ink.
  - Receipt screen: the same banner, shown while a damaged page is on screen; no icon on the pill.

Recommendation: (A). The tag is visible at a glance in a long list, as "New" is, and the pill's icon shows which page is damaged while you swipe, without drawing on the receipt image itself (④b keeps the image free of overlays).

What was checked: the "New" tag's look and place (`HomeScreen.ReceiptListRow`), the trash banner (`InfoStrip.TrashBanner`), the page pill (`ReceiptDetailScreen.PagePill`) and the ④b plan's sections 2.3–2.6 (rows, info strip, tokens); "This page can't be shown." and "No image" stay for missing files (`detail_page_unavailable`, `home_no_image`). Unverified: whether the red alert icon on the pill is clear enough in dark mode; the UX review and the screenshots check it.

New strings (both options unless noted): `home_damaged_mark` "Damaged" (A); `home_row_damaged` "%1$s · Damaged" (B); `home_row_description_damaged` "%1$s, damaged"; `detail_damaged_title` "This page is damaged"; `detail_damaged_message` "Restoring an older backup can repair it."; `detail_page_label_damaged` "Page %1$d of %2$d, damaged" (A); `stat_pages_damaged` "Damaged on this phone"; `export_damaged_line` "Damaged receipts are marked. Restoring an older backup can repair them."; `stat_not_repaired` "Pages not repaired" (these three are decided, Q2 and Q4).

## 14. Coordinator decisions

- **C1.** The fingerprint is the SHA-256 of the page file's bytes, 64 lowercase hex digits, in `receipt_pages.sha256` (nullable); set once and never changed; every row inserted from this step on carries one.
- **C2.** At save it is computed from the bytes written while copying, without a second read.
- **C3.** Pages added by a restore take the backup's recorded fingerprint (`recorded_sha256`, else `sha256`), not a new hash of the staged bytes.
- **C4.** The backfill runs in the start-up work (only when the screen opens), also in the start that upgraded, otherwise after finishing deletes and the purge; one page at a time under `storageMutex`, with a cursor; missing, empty, unreadable, symlinked or malformed pages stay NULL and are retried at every start; it stops when the database is FAILED; nothing is hashed inside the migration.
- **C5.** Backup and restore wait for the process's start-up work before reading the phone's rows (details in C17).
- **C6.** The export treats a page without a fingerprint as before (no comparison, not counted) and still never writes the database.
- **C7.** Restore's target is the phone's fingerprint, else the backup's recorded one; "Couldn't be restored" keeps ④'s meaning.
- **C8.** Restore writes no page row of a receipt already on the phone, except setting the fingerprint of a page that had none, under the lock, right after repairing or filling it.
- **C9.** Fingerprints are not part of "Different, phone's kept".
- **C10.** No new index and no other column.
- **C11.** `recorded_sha256` is required on every page of format 2, the phone's fingerprint or null; the manifest changes only its version; format 1 keeps a frozen reader.
- **C14.** The leftover rule is unchanged.
- **C15.** A real version-2 database file made once by `main`'s code is committed as a migration fixture, as ③c did for version 1.
- **C16.** The backfill writes one row per page under the lock (not per batch), accepting a few hundred small writes on the first start.
- **C17.** The wait is in `ArchiveJobs`, before the exporter and the restorer's `restore`, outside `permanentDeleteGate`, and ends on Cancel (the jobs' existing cancel paths finish them); `checkRestore` does not wait.
- **C18.** The check of section 8 has one background worker on the IO dispatcher that reads one file at a time, newest request first, the receipt screen's pages before rows, and drops a row's request when the row leaves the screen before its check started.
- **C19.** Its memo holds one entry per page, keyed by (receipt uuid, page file name, fingerprint), for the life of the process; save, backfill, restore and export seed it (a seed is dropped if the page was forgotten since its bytes were read); a restore repair or fill forgets the page under the lock, and a generation number stops an older read from storing its result; missing or unreadable files are neither marked nor remembered.
- **C20.** The check takes no lock, writes nothing, waits for READY, stops on FAILED, and is started only by screens.
- **C21.** The trash's rows and trashed-mode receipt screens are checked and marked like the list's.

(C12 and C13 of the first draft became Q2 and Q1b.)

## 15. Doc updates (in the PR)

- `docs/DECISIONS.md`: schema version 3 (`ADD COLUMN`, pins, the real v2 file); the fingerprint and its invariants; the backfill and what Q3 (i) means for pages from before the update; Q1 (a), Q1b (i), Q3 (i), Q4 (B) "(approved by the owner, 2026-12-04)"; Q2 (count and one line, no receipts listed, with the owner's reasons) "(owner decision, 2026-12-04)"; Q5 as answered; the check of section 8 "(owner decision, 2026-12-04)" with its details as unmarked entries; format 2; the repair rule and the known-gap entry updated with "Updated on <date>"; the "a page file never changes for its page id" entry extended with the repair and fill exceptions; Q4's case 2 recorded as known; the C-decisions as unmarked entries.
- `docs/ROADMAP.md`: one line added to ④e's criteria (approving this plan approves exactly this wording): "When a receipt is shown in the list or the trash, or opened, its pages are compared with their fingerprints in the background, at most once per app run, and a damaged page is marked on its row and on the receipt screen; after a backup, every damaged page it found is marked the same way (owner decision, 2026-12-04)". Then tick ④e with its "Notes for later", and add to ⑤'s notes "Constraint (from ④e): ⑤'s migration test also asserts that `receipt_pages.sha256` is unchanged for every row, NULL included."
- `app/src/main/assets/archive/README.txt`: section 7.1.
- `CLAUDE.md` (needs the owner's approval): Key facts "Backup archive | `format_version` 2, documented in …". The status line is updated in the last commit as usual.
- `docs/IDEAS.md`: no change (its duplicate-import idea already names ④e's fingerprint).

## 16. Subagents and order of work

- **Before implementation:** the UX review (opus, high) reads Q5's two options and the new rows and banner (as the step's design choices) before the owner answers; a second plan review (opus, high; Fable optionally, as a data-safety plan) runs on the plan once the answers are in.
- **Implementation:** one subagent, opus, xhigh (schema upgrade and archive format: data safety), in its own worktree, pushing to `feat/4e-page-fingerprints`. Commits:
  0. Temporary generator test that writes `v2-from-main.db` with `main`'s code; the next commit removes the generator.
  1. Schema v3: entity, `MIGRATION_2_3`, `3.json`, pins, DAO, `COLUMN_MAPPING`, migration tests, every test call site.
  2. Fingerprint at save.
  3. Backfill, start-up order, the archive jobs' wait.
  4. Export and restore rules, format 2: writer, readers, README, goldens, then a generator commit for `format-v2.zip` and its removal, the fixture tests.
  5. The check of section 8 (`PageCheck`, its memo and seeding) with its tests.
  6. Marks and result rows per Q2 and Q5, strings, screenshot samples (every screenshot opened).
  7. Docs (section 15); `CLAUDE.md` only as approved; the ROADMAP tick and status line last.
- **Code review:** opus, high, given `git diff main`, `CLAUDE.md`, `docs/ROADMAP.md`, `docs/DECISIONS.md`, `docs/IDEAS.md`, this plan, ④'s, ③c's and ④b's plans.
- **UX review:** opus, high, on the list, trash, receipt screen, backup and restore flows with the new marks and rows (light, dark, very large font, one-handed).
- After the PR is open: the owner's phone test (section 10), then the ROADMAP tick and status line, CI green, squash merge.
