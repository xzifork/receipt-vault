Draft — not approved

# Step ④e "Page fingerprints": plan

Revised after an independent plan review and a UX review (both opus, high): the choices that belong to the owner are now four questions (section 12); the rest was fixed in place (the phone test, the wait before backup and restore, the fingerprint after a repair, the tests).

- Branch: `feat/4e-page-fingerprints`, from `main` after ④c (PR #11) and the docs PR #13. This file is `docs/plans/step-4e-page-fingerprints.md` on that branch.
- Acceptance criteria: `docs/ROADMAP.md`, step ④e. Each page's SHA-256 (its **fingerprint**: the app's record of the page as it was saved) is stored when the page is saved (scan, import, pages added by a restore). Pages saved before the upgrade get a fingerprint once. The export compares every page with its fingerprint and notices pages whose bytes changed. Restore repairs a page only to bytes that match the fingerprint, which closes ④'s known gap and its residual repair risk (④ plan, section 5.6) (owner decision, 2026-12-02).
- Builds on ② (save: staging, then a commit under `storageMutex`), ③c (schema v2, the safety copy in `filesDir/db-backups/`, the start-up order, no automatic deletion in a start that upgraded), ④ (archive format 1, export, restore merge and repair rules), ④b (export and restore result rows), ④c (start-up work runs only when the app's screen opens).
- One schema upgrade (v2 → v3, `ADD COLUMN` only). The archive gets a new `format_version` only with Q1 (a). No new library, no new permission, no new screen.
- Where this plan depends on an owner answer it says "per Qn" and describes the recommended option first.
- A narrow data-integrity step: nothing about page editing, versions or a history (the removed ④d) is in it.

## 1. What the owner sees

Example numbers (also used in the screenshot samples): 214 receipts, 3 of them in the trash, 391 pages, 412 MB; one page, page 2 of the receipt from Nov 3, 2026, 7:10 PM, changed after it was saved.

- **First open after installing:** nothing new. The list, the trash and every receipt look as before. In the background the app reads each existing page once to record its fingerprint (section 5); there is no progress and no message. If the upgrade cannot run, the existing screens show ("Couldn't make a safety copy" with its lines, or "Receipts can't be opened"); their texts do not change.
- **Scan and import:** no change.
- **Back up, every page intact:** no change ("Backup saved and checked", Receipts 214, In the trash 3, Pages 391, File size 412 MB, "The file isn't encrypted. Anyone with it can see every receipt.").
- **Back up, one page changed after it was saved** (recommended Q1 (a) with Q2 (B)):

  ```
  Backup saved and checked
  Receipts                       214
    In the trash                   3
  Pages                          391
    Damaged on this phone          1     (red)
      Nov 3, 2026, 7:10 PM · page 2
  File size                   412 MB
  Restoring an older backup can repair damaged pages.
  The file isn't encrypted. Anyone with it can see every receipt.
  ```

  The row comes back on every later backup on this phone until the page is repaired, and it cannot be dismissed. Variants: Q1 (b) shows a red top-level row "Pages left out, damaged 1" and "Pages 390"; Q1 (c) looks like (a); Q2 (A) shows only the number; Q2 (C) the number and the line, without the receipt.
- **Restore the backup just made, on the same phone:** its copy of the page is the damaged one, so it is not used.
  - Q1 (a) or (c), with Q4 (B): "Restore finished", Added 0, Already on this phone 214, **Pages not repaired 1** (red, no retry line). With Q4 (A): Added 0, Already on this phone 214, nothing about the page.
  - Q1 (b): Added 0, Already on this phone 214, **Different, phone's kept 1** (the backup lists one page fewer for that receipt), nothing about the page.
- **Restore an older backup made before the damage** (205 receipts, all on the phone): its copy matches the fingerprint, so the page is repaired: "Restore finished", Added 0, Already on this phone 205, Pages repaired 1. The next backup has no damaged row. The question before it still says "Nothing to add." and "Receipts already here stay as they are." (unchanged since ④; Q4).
- **Restore question and other restore results:** otherwise unchanged. "Couldn't be restored" keeps ④'s meaning (a good copy exists in the file but could not be used: damaged or missing in the file, no space, a write error), so its line "Restore the same backup again to retry." stays true.

Failure cases and how they show:

| Case | What the owner sees |
|---|---|
| Safety copy fails at the upgrade | Existing "Couldn't make a safety copy" screen; nothing upgraded |
| Migration fails | Existing "Receipts can't be opened" screen; the old file and its copy stay |
| Backup or restore started while the first start is still recording fingerprints | "Backing up" at "Reading receipts", or "Restoring" at "Checking the backup", without a count until it is done (seconds); Cancel works as before |
| A page cannot be read when its fingerprint would be recorded | Nothing; it is tried again at every later start (section 5) |
| A page file is missing at export | Existing "Pages left out, unreadable" row (not "damaged") |
| A page's bytes changed | The damaged row (Q1, Q2) |
| Restore: a page on the phone is damaged or missing and the backup has only a damaged copy | Q4 (B): "Pages not repaired"; Q4 (A): nothing. A missing page is filled with the damaged copy or stays missing per Q1b |
| A build from before this step is installed afterwards | It cannot open the upgraded database and shows its "Receipts can't be opened" screen (as after ③c) |

## 2. Schema version 3

### 2.1 The column

- `receipt_pages.sha256 TEXT`, nullable: the fingerprint, 64 lowercase hex digits, or NULL when none is recorded yet.
- `ReceiptPageEntity` gets `@ColumnInfo(name = "sha256") val sha256: String?` with no Kotlin default, so every constructor call decides.
- No new index (the backfill's query filters a small personal table; ②'s schema rule) and no other column (C10), except with Q3 (ii): `receipt_pages.sha256_from_upgrade INTEGER NOT NULL DEFAULT 0` (1 for a fingerprint the backfill recorded), kept on this phone only (`COLUMN_MAPPING`: "not exported (local only)", which changes ④'s "only local row ids are not exported").

### 2.2 The migration

```kotlin
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE receipt_pages ADD COLUMN sha256 TEXT")
        // Q3 (ii) only: db.execSQL("ALTER TABLE receipt_pages ADD COLUMN sha256_from_upgrade INTEGER NOT NULL DEFAULT 0")
    }
}
```

- `VERSION = 3`, `MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3)`; `app/schemas/.../3.json` committed. No file I/O inside the migration: fingerprints are filled by the backfill after the open (section 5), so the migration stays one or two statements in Room's transaction.
- Hard constraint 8: `ADD COLUMN` only; no destructive fallback; v1 and v2 pinned hashes unchanged, v3 pinned in `SchemaIdentityHashTest`; v2 is installed on the owner's phone, so it is not changed in place.

### 2.3 Safety copy and start

- ③c's safety copy runs unchanged: the phone's file is version 2, so the first open of the new build copies it to `filesDir/db-backups/<NNNN>-v2-to-v3/` before Room upgrades. If the copy fails, the database is not opened (`BACKUP_FAILED`).
- In the start whose open required the copy, finishing interrupted deletes and the 30-day purge are skipped as before (③c). The backfill does run in that start (C4): it deletes nothing and changes no file, so ③c's reason (every file must still exist if a migration damaged `deleted_at`) is untouched.

### 2.4 DAO

- `insertReceiptWithPages(receipt, pages: List<NewPage>)` with `NewPage(fileName: String, sha256: String)`: a non-null fingerprint is required by the type for every row inserted from this step on.
- `pagesWithoutFingerprint(afterId: Long, limit: Int): List<PageRef>` (`id`, the receipt's `uuid`, `file_name`; `WHERE sha256 IS NULL AND id > :afterId ORDER BY id LIMIT :limit`) and `pageWithoutFingerprint(id)` (the same row, re-read under the lock).
- `setFingerprintIfMissing(id, sha256): Int`: `UPDATE receipt_pages SET sha256 = :sha256 WHERE id = :id AND sha256 IS NULL`. No other query writes the column (with Q3 (ii), one more: section 7.3).

## 3. Fingerprint rules and invariants

- **I1.** A page file's bytes never change for its page id (④), except a restore repair, which writes only bytes equal to the page's fingerprint (section 7.3), and, with Q1b (i), a missing file filled with a damaged copy that keeps the page's fingerprint.
- **I2.** `sha256` is NULL or 64 lowercase hex digits. Once set it never changes and never goes back to NULL: it is written only by an insert with a value or by `setFingerprintIfMissing`. (Q3 (ii) adds one exception for fingerprints the backfill recorded: section 7.3.)
- **I3.** Every page row inserted by this build carries a fingerprint. NULL exists only for rows from before the upgrade that the backfill has not filled.
- **I4.** One file, one row: a file `receipts/<uuid>/<page id>.<ext>` is named by exactly one row (page ids are random per save; a backup's page ids are unique per receipt, which the strict reader checks). So all rows naming a file have the same fingerprint or are all NULL.
- **I5.** Export never writes a fingerprint. Restore writes a fingerprint for a receipt already on the phone only right after it repaired (or, with Q1b (i), filled) a page that had none (C8).

## 4. Fingerprint at save

| Write path | Fingerprint | How |
|---|---|---|
| Scan | SHA-256 of the bytes written | `copyAndSync` updates a `MessageDigest` in its copy loop (no second read); `PreparedReceipt` carries one per page; `moveRecheckAndInsert` inserts it with the rows |
| Gallery import | same | same code path |
| Receipt added by a restore | the backup's recorded fingerprint: `recorded_sha256`, or `sha256` when that is null or the backup is format 1 | staging already verifies the copy's `sha256` while reading the entry; no new hash |
| Page repaired by a restore | unchanged when the row has one; set to the target (section 7.3) right after the repair when it had none | the repaired bytes are the target's (C8) |
| Backfill (pages from before the upgrade) | SHA-256 of the bytes as found | section 5 |

The rename into `receipts/` (an atomic move) does not change bytes, so the hash taken while copying is the stored file's. A failed or cancelled save inserts no row, as before.

## 5. Pages saved before the upgrade (the backfill)

The roadmap leaves "how" to this plan. Every page gets **the hash of its bytes as found at the first start of this build**: the owner's wording ("give pages saved before the upgrade a fingerprint once") and the fact that the phone holds no other copy of the original bytes leave no other source. What a restore may then do with such a page, if it was already damaged before the update, is Q3.

- **When:** in the start-up work, which runs only when the app's screen opens (④c), after READY. In a start whose open required the safety copy it runs right after READY (finishing deletes and the purge are skipped there); in other starts it runs after them, so it does not hash pages that are about to be deleted. It runs in every start; after the first complete pass only rows still NULL are left.
- **How:** `ReceiptRepository.backfillPageFingerprints()` walks `pagesWithoutFingerprint` with a cursor on the row id (batches of 50). For each page, under `storageMutex` and one page at a time: stop if the database status is FAILED; re-read the row (gone or already set: skip); validate the path through `ReceiptFiles` (invalid: skip); require a regular file (not following symlinks), longer than zero bytes, whose format signature matches its extension (`ImageFormats.detect`, the same signature check restore applies to its own pages); hash it; `setFingerprintIfMissing` (with Q3 (ii) also marking it as recorded by the upgrade).
- **One update per page (C16):** a few hundred small write transactions on the first start, plus one row re-read per page; later starts only touch rows still NULL. Batching the updates would either hold `storageMutex` across 50 file reads (a save's commit would wait seconds) or hash outside the lock, which lets a restore repair slip between the hash and the update and the old bytes be recorded. Holding the lock for one file's hash keeps a save waiting at most that long.
- **Pages that cannot be fingerprinted** (missing, empty, unreadable, a symlink or directory, wrong signature): stay NULL, are logged with the receipt's uuid and page id, and are tried again at every later start. Such a page keeps ④'s rules: the export exports it as before (when readable) without comparing, and a restore may repair it against the backup's recorded fingerprint (section 7.3).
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
| fingerprint F | hash F | the page, `sha256` F (`recorded_sha256` F with Q1 a) | no |
| NULL (also with a wrong signature) | hash H | the page, `sha256` H (`recorded_sha256` null with Q1 a), as in ④ | no |
| fingerprint F | hash D ≠ F | Q1 (a): the page with its current bytes, `sha256` D, `recorded_sha256` F. Q1 (b): left out. Q1 (c): the page, `sha256` D, no mark | the damaged row (Q1, Q2), logged with uuid and page id |
| any | missing, empty, unreadable | left out (④, unchanged) | "Pages left out, unreadable" (unchanged) |

- `ExportResult.Saved` and `BackupDialogState.ExportSaved` gain the damaged pages: a count (Q2 A), or with Q2 (B) also each one's receipt time (as the list shows it) and page number.
- Unchanged: the second read must match the first (else `export-changed`), the written file is verified by the strict reader, and an export never writes the database or `filesDir`.

## 7. Restore

### 7.1 The archive format

**With Q1 (a): format 2.**

- Format 1 plus one required key on every page: `"recorded_sha256"`, the fingerprint the phone had stored for the page (64 lowercase hex digits), or null when it had none. It is written for every page, not only damaged ones, so `receipt_pages.sha256` maps one to one (`COLUMN_MAPPING`: `"receipt_pages.sha256" to "\"recorded_sha256\""`) (C11). A page is marked damaged when `recorded_sha256` is not null and differs from `sha256`; `sha256` keeps its meaning (the hash of the bytes in this file).
- `manifest.json` is unchanged except `"format_version": 2`. The writer writes only 2. Restore reads 1 through a frozen v1 reader (exactly the four v1 page keys; `recordedSha256 = null`) and 2 through the v2 reader (exactly five keys, strict as before); 3 or higher is refused as "made by a newer version".
- `ArchivePage` gains `recordedSha256: String?` and `fingerprint = recordedSha256 ?: sha256`.
- `README.txt` (shipped in every archive): "Current format_version: 2"; section 3 documents `"recorded_sha256"` and the damaged mark; section 7 states the repair rule of 7.3 and that a page marked damaged is restored as it is when its receipt is added; section 9 adds "2   Adds "recorded_sha256" to each page."
- Fixtures: `format-v1.zip` stays byte for byte and is restored by `ArchiveFormatV1FixtureTest` forever (its expectations gain fingerprint = the page's `sha256`). A new synthetic `format-v2.zip` (one page marked damaged, one with `recorded_sha256` null, one receipt in the trash) is made once by a temporary generator test, committed, and restored with every value by a new `ArchiveFormatV2FixtureTest`, kept forever. The writer goldens `expected-manifest.json` and `expected-receipts.json` become format 2.

**With Q1 (b) or (c): format 1 stays.** `COLUMN_MAPPING` maps `receipt_pages.sha256` to the page's `"sha256"`, and restore stores it as the added page's fingerprint. This needs no new version under ④'s rule (a new `format_version` when the archive's content or meaning changes): the file's content and the meaning of `"sha256"` ("the SHA-256 of the image file", `README.txt` section 3) stay exactly as in format 1, and files made by ④'s builds are read the same way. What changes is only what this app does with a value it already reads; for a page exported before ④e, or exported damaged with (c), that value describes the bytes as they were at export, which is exactly the cost (c) states in Q1.

### 7.2 Receipts the phone does not have

Added as in ④, each page row with the backup's fingerprint (`fingerprint` above; format 1: `sha256`). Staging still verifies each copy's size and `sha256`. With Q1 (a), a page marked damaged is intact as a file in the archive, so its receipt is added with that page's current bytes and the recorded fingerprint; a later restore of an older backup with the good copy then repairs it on that phone. It counts only under "Added". The leftover rule is unchanged (C14): it compares a leftover directory's files with the staged copies' `sha256`, so a damaged-but-intact copy behaves like any other.

### 7.3 Pages of receipts already on the phone

For a backup page whose id the phone's receipt has, the **target** T is the phone row's fingerprint; when that is NULL, the backup's `fingerprint` (format 1: its `sha256`, which is ④'s rule).

- The page **needs repair** when the phone's file is missing, not a regular file, or its SHA-256 is not T.
- The backup's copy is **usable** only when its `sha256` equals T. So a copy marked damaged is never used for a page without a fingerprint (T is its recorded value, which its bytes do not match), and for a page with one only if the phone recorded exactly those bytes.
- Phase A stages a copy only when the page needs repair and the copy is usable (and, with Q1b (i), also a damaged copy for a missing file). As in ④, each staged page first checks free space for its own size; a copy that is not staged needs none. `check`'s "Space needed" counts only receipts to add (`bytesToAdd`, unchanged).
- Phase B re-reads the row under `storageMutex`, recomputes T from that fresh row (the backfill may have set it meanwhile), re-checks the file, and replaces it only if the staged copy still equals T and the file still does not. When the row had no fingerprint, it then sets it to T in the same locked step (`setFingerprintIfMissing`, C8): that is exactly what the next start's backfill would record for those bytes (the staged copy passed the same checks), and it closes the window in which a second restore with a different recorded value could replace the page again before that start.
- **Missing file, only a damaged copy (Q1b):** (i) the damaged copy is put in place; the row keeps (or gets) the fingerprint of the good version, so later backups keep reporting the page and a good backup can still repair it; (ii) the file stays missing ("This page can't be shown.").
- **Counting:** "Pages repaired" as before (only repairs to T). "Couldn't be restored" only when a usable copy existed but could not be used (damaged or missing in the archive, no space, a write error), ④'s meaning. A page that needs repair whose copy in this backup is not usable (including a missing page filled per Q1b (i)): Q4 (B) counts it as "Pages not repaired" (red, no retry line); Q4 (A) counts nothing. A page id the backup does not have is never counted (④).
- **Q3 (ii) only:** for a page whose fingerprint the backfill recorded (`sha256_from_upgrade` = 1), T is the backup's `fingerprint` instead (④'s rule); after a repair to it, the row's fingerprint becomes that value and the mark is cleared.
- Restore writes no other page row of a receipt on the phone (I5). "Different, phone's kept" compares the receipt's columns and its list of page files as before, not fingerprints (C9). Nothing else of an existing receipt changes.

This closes ④'s residual risk: a backup that recorded a page's damaged bytes can no longer put them back over a good file with a fingerprint (with Q3 (ii), only for pages saved after the update).

## 8. Tests

`./gradlew assembleDebug testDebugUnitTest`, every screenshot opened and checked. Variants follow the owner's answers.

- **Migration** (`MigrationTest`): a v2 database from `2.json` with receipts (one in the trash, notes and nulls, several pages) migrated to 3 with Room's validation: every column of every row unchanged, `deleted_at` unchanged for every row (NULL included), every `sha256` NULL. Chained 1 → 3. A real version-2 file made once by `main`'s v2 code (`app/src/test/resources/databases/v2-from-main.db`, synthetic content, via a temporary generator test as in ③c) through the real start path: a `v2-to-v3` copy equal to the original, every value kept, no deletes and no purge in that start, the backfill fills the pages whose files the test placed and leaves the others NULL, nothing deleted. The existing v1 real-file test now ends at 3. A failing 2 → 3 migration leaves the original and its copy and shows the error screen.
- **Hashes and open:** `SchemaIdentityHashTest` (v1 and v2 unchanged, v3 pinned); `DatabaseOpenFailureTest` uses version 4 as "newer"; `DatabaseBackupTest` and `DatabaseBackupStartTest` with the `v2-to-v3` label.
- **Save:** scan and import (JPEG, PNG, WebP, HEIC; several pages): each row's `sha256` equals the SHA-256 of its stored file; failed and cancelled saves insert nothing.
- **Backfill** (`PageFingerprintBackfillTest`): fills NULL rows with their file's hash; never changes a set fingerprint even when the file differs; missing, empty, directory, symlink, wrong-signature and unreadable pages stay NULL and are filled at a later pass once readable; more pages than one batch; runs in a start that needed the safety copy while deletes and the purge do not, and after them in other starts; stops when FAILED; a restore repair between the pass's read and its update cannot interleave (test seam under the lock); runs only from the activity's start-up work (④c's start tests unchanged).
- **The wait** (`ArchiveJobsTest`): export and restore wait for the start-up work; `checkRestore` does not; with a purge pending in the start-up work (held at a seam) an export started meanwhile waits, then runs, with no deadlock; Cancel during the wait ends in "Backup cancelled" (the empty file deleted) or "Restore cancelled" with nothing changed; a start-up work that stopped on a database error ends the wait.
- **Archive JSON** (`ArchiveJsonTest`, Q1 a): v2 golden output; the v2 reader refuses a missing, extra or malformed `recorded_sha256` (uppercase, wrong length, a number); the v1 reader still reads format 1 and refuses `recorded_sha256` in it. `ArchiveColumnCoverageTest` reads `3.json`. `ArchiveReadmeTest` for the README.
- **Export** (`ArchiveExportTest`): intact page with a fingerprint; NULL page; a NULL page whose file has the wrong signature is still exported as in ④; changed bytes of the same and of a different size (per Q1; counted, and with Q2 (B) named by receipt time and page); missing file still "unreadable", not "damaged"; the database rows are identical before and after an export.
- **Restore** (`ArchiveRestoreRepairTest`, `ArchiveRestoreMergeTest`, `ArchiveRestoreLeftoverTest`, `RestorePreviewCountsTest`): ④'s residual-risk scenario with a format 2 and a format 1 backup (good file stays); a damaged phone file repaired from an older good backup; a damaged phone file with only a damaged copy (untouched; counted per Q4); a missing phone file with only a damaged copy (per Q1b; counted per Q4); NULL phone rows follow ④'s rule against the backup's recorded fingerprint, a copy marked damaged is never used for them, and after a repair the row holds T; a usable copy damaged in the archive or with no space counts as "Couldn't be restored"; phase B uses the fresh row; no other page row of an existing receipt is written; added receipts carry `recorded_sha256`, else `sha256`; the leftover rule with a page marked damaged in the backup (an identical leftover is replaced, a different one is refused); an unusable copy is not staged and needs no free space; the question's "Space needed" is unchanged.
- **Round trip** (`ArchiveRoundTripTest`): export, then restore onto an empty phone: every value including fingerprints; a NULL fingerprint arrives as the export-time hash; with Q1 (a) a page marked damaged arrives with its bytes and recorded fingerprint and is reported by the next export there. `ArchiveFormatV2FixtureTest` and the updated `ArchiveFormatV1FixtureTest`.
- **UI:** the export line mapping and `StatRowsTest` (the row only when non-zero, red, in its place; Q2's names and line); the restore line mapping (Q4's row, and no retry line for it); `BackupViewModelTest` passes the values through; `BackupSurfaceScreenshotTest` export-done sample with the damaged row (and, with Q4 B, a restore-done sample with "Pages not repaired"), light and dark; `FontScaleScreenshotTest` gets the same export-done sample at its largest font scale.
- `ManifestPermissionsTest` unchanged and passing.

## 9. Manual test on device (for the PR description)

**Do not make a backup with this build while this PR is open.** A backup made with it would fix the new backup format (version 2) before the review is finished, because every later build must keep restoring it. Once the PR is merged, backups are fine. (Only with Q1 (a); with (b) or (c) the format does not change and this note is dropped.)

Only what tests cannot cover: the real upgrade of the phone's database, a change to a receipt from before the upgrade, and the changed copy from the real scanner and photo picker. The fingerprints, the backfill, the damaged row and the new repair rule cannot be triggered on the phone without changing files inside the app's storage; tests cover them (section 8).

**Before installing** (the second database upgrade on the phone):

1. With the app you have now, make a fresh backup (⋮ → Backup → Back up) and keep the file. This is your copy from before the upgrade.
2. Note the number of receipts in the list (scroll to the end) and the number in the trash (⋮ → Trash), or take screenshots. Open one receipt with several pages and a note, and one imported receipt with a "Photo taken" line, and take a screenshot of each.

**Install and check the upgrade:**

3. Install the CI APK over the existing app (do not uninstall) and open it. The list shows the same receipts: the same number, order and dates. The trash shows the same number. The two receipts from step 2 show the same pages, note and time lines. If any error screen appears, do not uninstall; report it.
4. Open the receipt with several pages and a note from step 2, move it to the trash, then open ⋮ → Trash, open it and tap Restore. It is back in its old place in the list with the same pages, note and time lines as in your screenshot.
5. Swipe the app away and open it again: everything is still there.

From now on, install only builds from this PR or, after it is merged, from `main`: an older build cannot open the upgraded database.

**New pages:**

6. Scan a test receipt (any piece of paper) and import one photo: each appears in the list and its page shows when opened. Move both to the trash.

Remember: no backup with this build until this PR is merged.

## 10. Risks

1. **A second schema upgrade on the owner's phone.** One nullable `ADD COLUMN` (two with Q3 (ii)), the safety copy first, migration tests including a real v2 file, a fresh backup before installing (step 1). An older build cannot open v3 afterwards (section 9 says so).
2. **Format 2 is frozen once the owner holds a v2 backup** (Q1 a). Hence no backup during the PR test; the fixture and the README are reviewed before merge.
3. **Pages damaged before the first start of this build** (Q3). With (i) they are taken as correct for good: no backup reports them and an older backup with the good copy can no longer repair them, which ④'s rule could. This applies to every page saved before the update, from its save until that first start; nothing can tell whether any page is affected. With (ii) ④'s residual risk stays for all of those pages instead.
4. **Pages without a fingerprint** (unreadable or malformed at every start) keep ④'s rule and its residual risk. Pages added by restoring a format 1 backup take its `sha256`, which may describe bytes damaged before that export (④'s known gap, unchanged for old backups).
5. **The damaged row repeats** on every backup until a backup with the good page is restored, and cannot be dismissed (Q1, Q2). An owner who has no such backup sees it for good.
6. **First-start I/O:** every page is read once (seconds for a few hundred pages, unverified on the owner's phone) with one small write per page; a backup or restore started right away waits for it.
7. **A fingerprint proves bytes unchanged, not a decodable image:** a page saved truncated keeps a fingerprint of the truncated bytes (the save's header check is unchanged).
8. **A damaged mark travels to another phone** with a restore (Q1 a) and is reported there "on this phone" until an older good backup repairs it.
9. **Many existing tests change** (about 19 `ReceiptPageEntity(` constructions, 17 `insertReceiptWithPages(` calls, the writer goldens, the v1 fixture's expectations). The review checks that no assertion was dropped or weakened.

## 11. Changes to earlier decisions

Labels as defined at the top of `docs/DECISIONS.md`.

Owner decisions this plan changes or extends (each needs the owner's answer or approval):

- **Restore's repair rule** ("Restore repairs a page … whose file is missing or whose SHA-256 differs from the backup's, with the backup's copy when that copy matches its recorded SHA-256", owner decision): changed by the owner's ④e decision (owner decision, 2026-12-02) as section 7.3 describes, and narrowed for pages saved before the update per Q3 (i).
- **④e's "restore repairs a page only to bytes that match the stored fingerprint"** (owner decision, 2026-12-02), extended in three places:
  - a page that has no fingerprint (unreadable or malformed at every start) keeps ④'s rule against the backup's recorded fingerprint (section 7.3);
  - Q1b (i) would fill a missing page with a damaged copy, an exception to the rule for missing pages only;
  - Q4 (A) would leave a needed repair without a usable copy uncounted.
- **Known gap and residual repair risk** (owner decision, updated 2026-12-02): closed for every page with a fingerprint; with Q3 (ii) not for pages saved before the update.
- **"A partly damaged backup adds every receipt whose images are all intact"** (approved by the owner; ④ plan Q2 a): refined with Q1 (a): a page marked damaged is intact as a file in the archive, so its receipt is added with it.
- **Nothing else of an existing receipt changes on restore** (owner decision): kept for everything the owner sees; restore writes the hidden fingerprint of a page it just repaired when the page had none (C8).

Other earlier decisions:

- **Export: missing, empty or unreadable pages are left out and counted** (step ④): extended by the damaged case (Q1).
- **No purge and no finishing of deletes in a start that required the safety copy** (step ③c): kept; the backfill, which deletes nothing, runs there.
- **Start-up work only when the app's screen opens** (approved by the owner, 2026-11-30; ④c plan Q5): kept; the backfill is start-up work.
- **Backup and restore run as one job at a time** (step ④): extended; a backup and a restore first wait for the start-up work (C17).
- **Export and restore result rows** (step ④b): new rows per Q2 and Q4.
- **Every Room column is mapped and only local row ids are not exported** (step ④): changed only with Q3 (ii) (its mark stays on the phone).
- **`CLAUDE.md` Key facts** "Backup archive | `format_version` 1": becomes 2 with Q1 (a). This `CLAUDE.md` change needs the owner's approval (approving this plan with Q1 (a) approves exactly that line).

## 12. Questions for the owner

In these questions, a page's **fingerprint** is the app's record of the page exactly as it was saved. A page is **damaged** when its image file on the phone no longer matches that record (for example a storage error); it may still look fine on screen.

**Q1. A backup finds a damaged page. What should the backup do with it?**

In every option the backup result shows a red row, and that row comes back on every later backup on this phone until the page is repaired; it cannot be dismissed. Only restoring a backup that holds the page as it was saved repairs it (Q2 decides how the row looks).

- **(a) Keep the page in the backup as it is now, marked as damaged (recommended).**
  - On this phone: the red row "Damaged on this phone".
  - On a new phone after restoring this backup: the page arrives as it is and stays marked. That phone's backups show the same red row, saying "on this phone" although the damage came with the backup. An older backup with the good page can still repair it there.
  - Lasting cost: the backup file format becomes version 2. Builds from before this step cannot restore these backups (this build and later ones restore both versions). No backup may be made with this build during the phone test.
- **(b) Leave the page out of the backup.**
  - On this phone: the red row "Pages left out, damaged". Restoring this backup here later also shows "Different, phone's kept 1" for that receipt, because the backup lists one page fewer.
  - On a new phone: the receipt arrives one page short, with no message. A receipt whose only page is damaged arrives with no image at all ("No image" in the list, "This page can't be shown." when opened). No later restore can add the page back, because restore never adds a page to a receipt that is already on the phone.
  - The backup format stays 1.
- **(c) Keep the page as it is now, without a mark.**
  - On this phone: the same red row as (a).
  - On a new phone: the damaged page is silently taken as correct. No backup there ever reports it, and an older backup with the good page can no longer repair it.
  - The backup format stays 1.

**Q1b (matters mostly with (a) or (c)).** When you restore a backup onto a receipt that is on the phone but whose page is missing entirely, and the backup has only a damaged copy of that page:

- **(i) Put the damaged copy in place (recommended).** The page shows again (perhaps with visible damage). It stays known as damaged, so backups keep showing the red row, and a backup with the good page can still repair it later. This is an exception to your ④e rule ("repair only with a copy that matches the fingerprint"), for missing pages only.
- **(ii) Leave the page missing** ("This page can't be shown.") until a backup with the good page is restored.

Recommendation: (a) with (i). A damaged receipt image is usually still partly readable, and (a) is the only option that keeps the page and also the way to repair it, on this phone and on a new one; (i) shows what can still be shown without giving up the later repair.

What was checked: ④'s export leaves out only missing, empty or unreadable pages (`ArchiveExporter.preRead`); ④'s restore skips page ids the phone's receipt does not have (`ArchiveRestorer.needsRepair`, `ReceiptRepository.repairLocked`), so (b)'s loss on a new phone is permanent; "Different, phone's kept" compares each receipt's list of pages (`ArchiveRestorer.differs`); a receipt without pages shows "No image" in the list (`ReceiptImage`) and "This page can't be shown." when opened (`ReceiptDetailViewModel.toDetail`); format 1 defines `"sha256"` as the hash of the bytes in the file (`README.txt`, section 3), so a mark needs a new key, and ④'s format rule gives any change of content or meaning a new `format_version` (`docs/DECISIONS.md`, "Backup archive"). No Android convention applies: this is the app's own format. Unverified: how a damaged page looks, which depends on the damage.

**Q2. How should the backup result show damaged pages?**

The title stays "Backup saved and checked" with its check mark in every option, because the backup file itself was saved and checked; the red row is about the phone. Two different red rows can then appear together: "Pages left out, unreadable" (the phone could not read the file at all, so it is not in the backup) and the new damaged row (readable but changed; in the backup with Q1 (a) or (c)). The row's wording follows Q1: "Damaged on this phone" with (a) or (c), "Pages left out, damaged" with (b).

- **(A) The number only**, like the existing "unreadable" row. The row repeats on every backup, and you cannot tell which receipt it is or what to do.
- **(B) The number, the receipts under it, and one line on what to do (recommended).** Under the row, each damaged page by its receipt's date and time as the list shows it, and its page, for example "Nov 3, 2026, 7:10 PM · page 2" (the exact date format follows the list; at most three, then "and 2 more"). Below the rows: "Restoring an older backup can repair damaged pages." You can open the receipt, see whether it still looks fine, and you know the one fix. Cost: a new kind of row on this screen; the "unreadable" rows stay number-only unless you want the same there.
- **(C) The number and the line, without the receipts.**

The line in (B) and (C) is the second of the two lines the UI text rule allows (the first is "The file isn't encrypted. Anyone with it can see every receipt.").

Recommendation: (B), because the row repeats until something is done, and without the receipt and the fix it gives you nothing to act on.

What was checked: ④b's export result shows numbers only, with no names and no advice line, for "Pages left out, unreadable" (`BackupStats.exportSavedLines`); the result surface shows the check-mark title and the not-encrypted line (`BackupSurface.ExportSavedContent`); the UI text rule (`docs/DECISIONS.md`, "Receipt screen and navigation"). The line says "can" because a repair works only if an older backup holds the page as it was saved (section 7.3).

**Q3. Pages saved before this update: what if one is already damaged?**

This update gives every page saved before it a fingerprint once, from the page as it is at the first start. Nothing can tell whether a page was already damaged then; this covers every receipt on the phone today. Today a restore repairs a page whenever the backup's copy differs from the phone's file and the copy is intact in the backup.

- **(i) Take each page as it is at the update (recommended).** From then on every page is fully protected: later damage is reported by the next backup, and a restore can never replace a good page with a damaged copy. Lasting cost: a page that was already damaged before the update is taken as correct for good. No backup ever reports it, and an older backup with the good page can no longer repair it (today it could).
- **(ii) Take each page as it is, but remember that its fingerprint came from the update.** Later damage is still reported. A restore keeps today's rule for these pages: it replaces the page with the backup's copy whenever they differ, and then takes that copy as correct. Lasting cost: for every receipt saved before the update, today's known risk stays for good: restoring a backup that was made while a page was damaged can put the damage back over a good page. One more stored value per page, kept on this phone only.

Recommendation: (i). (ii) keeps, for all of today's receipts and permanently, the risk that ④e is meant to close, in exchange for covering damage that may never have happened.

What was checked: today `ArchiveRestorer.needsRepair` compares the phone's file with the backup's recorded hash and `ReceiptRepository.repairLocked` replaces it when the backup's copy matches its own hash, so an older good backup repairs a page damaged before the update; under (i) the comparison is with the phone's fingerprint, which is the damaged version, so it does not. The risk (ii) keeps is ④'s plan, section 5.6, and the known-gap entry in `docs/DECISIONS.md`. Unverified: how often stored files are damaged on a phone; there is no data on it in the repository or the app.

**Q4. Restore feedback about repairs.**

Two cases where a restore says nothing useful:

1. New with ④e: a page on the phone is damaged or missing, and this backup has no good copy of it (for example, the backup made right after the damaged row appeared). Nothing is repaired, and the result says only "Restore finished", Added 0, Already on this phone 214. You may think it worked; the next backup shows the red row again.
2. Since ④: the restore question can say "Nothing to add." and "Receipts already here stay as they are.", and then the result says "Pages repaired 1". The question reads only the backup's list of receipts, not its images or the phone's files, so it cannot know about repairs.

- **(A) Leave both as they are** (recorded as known).
- **(B) Add a red result row "Pages not repaired"** for case 1 (only pages the backup has, but not as they were saved; without "Restore the same backup again to retry.", because retrying the same backup cannot help). Leave case 2 as it is (recorded as known). **(Recommended.)**
- **(C) (B), and in the question also a row "Pages to repair".** Cost: before the question appears, the app reads every page on the phone that the backup also has (seconds to minutes on a large vault; unverified estimate).

Recommendation: (B). Case 1 becomes likely as soon as damage is reported (restoring the newest backup is the obvious first try), while case 2 only under-promises and fixing it slows down every restore.

What was checked: `ArchiveRestorer.check` builds the question from the backup's index and the phone's rows only (`plan`, `bytesToAdd`); "Receipts already here stay as they are." shows whenever receipts are already on the phone and the retry line whenever "Couldn't be restored" is not zero (`BackupSurface`); the result rows (`BackupStats.restoreDoneLines`).

## 13. Coordinator decisions

- **C1.** The fingerprint is the SHA-256 of the page file's bytes, 64 lowercase hex digits, in `receipt_pages.sha256` (nullable); set once and never changed (Q3 (ii) aside); every row inserted from this step on carries one.
- **C2.** At save it is computed from the bytes written while copying, without a second read.
- **C3.** Pages added by a restore take the backup's recorded fingerprint (`recorded_sha256`, else `sha256`), not a new hash of the staged bytes.
- **C4.** Pages saved before the upgrade get the hash of their bytes as found, in the start-up work (only when the screen opens), also in the start that upgraded, otherwise after finishing deletes and the purge; one page at a time under `storageMutex`, with a cursor; missing, empty, unreadable, symlinked or malformed pages stay NULL and are retried at every start; it stops when the database is FAILED; nothing is hashed inside the migration.
- **C5.** Backup and restore wait for the process's start-up work before reading the phone's rows (details in C17).
- **C6.** The export treats a page without a fingerprint as before (no comparison, not counted) and still never writes the database.
- **C7.** Restore's target is the phone's fingerprint, else the backup's recorded one; "Couldn't be restored" keeps ④'s meaning.
- **C8.** Restore writes no page row of a receipt already on the phone, except setting the fingerprint of a page that had none, under the lock, right after repairing it (the value the next start's backfill would record).
- **C9.** Fingerprints are not part of "Different, phone's kept".
- **C10.** No new index and no other column (Q3 (ii) aside).
- **C11.** (Q1 a) `recorded_sha256` is required on every page of format 2, the phone's fingerprint or null; the manifest changes only its version; format 1 keeps a frozen reader.
- **C14.** The leftover rule is unchanged.
- **C15.** A real version-2 database file made once by `main`'s code is committed as a migration fixture, as ③c did for version 1.
- **C16.** The backfill writes one row per page under the lock (not per batch), accepting a few hundred small writes on the first start.
- **C17.** The wait is in `ArchiveJobs`, before the exporter and the restorer's `restore`, outside `permanentDeleteGate`, and ends on Cancel (the jobs' existing cancel paths finish them); `checkRestore` does not wait.

(C12 and C13 of the first draft became Q2 and Q1b.)

## 14. Doc updates (in the PR)

- `docs/DECISIONS.md`: schema version 3 (`ADD COLUMN`, pins, the real v2 file); the fingerprint and its invariants; the backfill and, per Q3, what it means for pages from before the update; Q1–Q4 as answered (labeled "(approved by the owner)" when the owner picks a recommendation, "(owner decision)" otherwise); format 2 if Q1 (a); the repair rule and the known-gap entry updated with "Updated on <date>"; the "a page file never changes for its page id" entry extended with the repair exception (and Q1b (i) if chosen); with Q4 (A) or (B), case 2 recorded as known; the C-decisions as unmarked entries.
- `docs/ROADMAP.md`: tick ④e with its "Notes for later"; add to ⑤'s notes "Constraint (from ④e): ⑤'s migration test also asserts that `receipt_pages.sha256` is unchanged for every row, NULL included."
- `app/src/main/assets/archive/README.txt`: section 7.1 (Q1 a), or only section 7's repair rule (Q1 b or c).
- `CLAUDE.md` (needs the owner's approval): Key facts "Backup archive | `format_version` 2, documented in …" (Q1 a only). The status line is updated in the last commit as usual.
- `docs/IDEAS.md`: no change (its duplicate-import idea already names ④e's fingerprint).

## 15. Subagents and order of work

- **Before the owner answers:** the UX review (opus, high) has read Q1's and Q2's options as the step's design choices; a second plan review (opus, high; Fable optionally, as a data-safety plan) runs on the plan once the answers are in.
- **Implementation:** one subagent, opus, xhigh (schema upgrade and archive format: data safety), in its own worktree, pushing to `feat/4e-page-fingerprints`. Commits:
  0. Temporary generator test that writes `v2-from-main.db` with `main`'s code; the next commit removes the generator.
  1. Schema v3: entity, `MIGRATION_2_3`, `3.json`, pins, DAO, `COLUMN_MAPPING`, migration tests, every test call site.
  2. Fingerprint at save.
  3. Backfill, start-up order, the archive jobs' wait.
  4. Export and restore rules; with Q1 (a) also format 2: writer, readers, README, goldens, then a generator commit for `format-v2.zip` and its removal, the fixture tests.
  5. Result rows per Q2 and Q4, strings, screenshot samples (every screenshot opened).
  6. Docs (section 14); `CLAUDE.md` only as approved; the ROADMAP tick and status line last.
- **Code review:** opus, high, given `git diff main`, `CLAUDE.md`, `docs/ROADMAP.md`, `docs/DECISIONS.md`, this plan, ④'s and ③c's plans.
- **UX review:** opus, high, on the backup and restore flows with the new rows (light, dark, very large font, one-handed).
- After the PR is open: the owner's phone test (section 9), then the ROADMAP tick and status line, CI green, squash merge.
