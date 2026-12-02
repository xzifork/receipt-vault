Draft — not approved

# Step ④e "Page fingerprints": plan

- Branch: `feat/4e-page-fingerprints`, from `main` after ④c (PR #11) and the docs PR #13. This file is `docs/plans/step-4e-page-fingerprints.md` on that branch.
- Acceptance criteria: `docs/ROADMAP.md`, step ④e. Each page's SHA-256 (its **fingerprint**) is stored when the page is saved (scan, import, pages added by a restore). Pages saved before the upgrade get a fingerprint once. The export compares every page with its fingerprint and notices pages whose bytes changed. Restore repairs a page only to bytes that match the fingerprint, which closes ④'s known gap and its residual repair risk (④ plan, section 5.6) (owner decision, 2026-12-02).
- Builds on ② (save: staging, then a commit under `storageMutex`), ③c (schema v2, the safety copy in `filesDir/db-backups/`, the start-up order, no automatic deletion in a start that upgraded), ④ (archive format 1, export, restore merge and repair rules), ④b (export result rows), ④c (start-up work runs only when the app's screen opens).
- One schema upgrade (v2 → v3, one `ADD COLUMN`). The archive gets a new `format_version` only if the owner picks Q1 (a) (section 12). No new library, no new permission, no new screen.
- This is a narrow data-integrity step: nothing about page editing, versions or a history (the removed ④d) is in it.

## 1. What the owner sees

Example numbers (also used in the screenshot samples): 214 receipts, 3 of them in the trash, 391 pages, one page whose file changed after it was saved.

- **First open after installing:** nothing new. The list, the trash and every receipt look as before. In the background, the app reads each existing page once to record its fingerprint (section 5); there is no progress and no message. If the upgrade cannot run, the existing screens show ("Couldn't make a safety copy" with its lines, or "Receipts can't be opened"); their texts do not change.
- **Scan and import:** no change.
- **Back up, every page intact:** no change ("Backup saved and checked", Receipts 214, In the trash 3, Pages 391, File size 412 MB, "The file isn't encrypted. Anyone with it can see every receipt.").
- **Back up, one page changed after it was saved** (with Q1 (a), recommended), one new red sub-row under "Pages":

  ```
  Backup saved and checked
  Receipts                 214
    In the trash             3
  Pages                    391
    Damaged on this phone    1     (red)
  File size             412 MB
  The file isn't encrypted. Anyone with it can see every receipt.
  ```

  The page is in the backup as it is now, marked as damaged. With Q1 (b) the row is instead a red top-level row "Pages left out, damaged 1", and "Pages" is 390. No advice line and no receipt is named, like the existing "Pages left out, unreadable" row (C12).
- **Restore that backup on the same phone:** the damaged copy is never used to "repair" anything, so nothing is counted: "Restore finished", Added 0, Already on this phone 214.
- **Restore an older backup made before the damage** (205 receipts, all on the phone): its copy matches the fingerprint, so the page is repaired: "Restore finished", Added 0, Already on this phone 205, Pages repaired 1. The next backup has no "Damaged on this phone" row.
- **Restore question and other restore results:** no new row or text. "Couldn't be restored" keeps ④'s meaning (a copy that should repair a page is damaged or missing in the file, or there is no space or a write error), so its line "Restore the same backup again to retry." stays true.

Failure cases and how they show:

| Case | What the owner sees |
|---|---|
| Safety copy fails at the upgrade | Existing "Couldn't make a safety copy" screen; nothing upgraded |
| Migration fails | Existing "Receipts can't be opened" screen; the old file and its copy stay |
| A page cannot be read when its fingerprint would be recorded | Nothing; it is tried again at every later start (section 5) |
| A page file is missing at export | Existing "Pages left out, unreadable" row (not "damaged") |
| A page's bytes changed | "Damaged on this phone" (Q1 a) or "Pages left out, damaged" (Q1 b) |
| Restore: a page on the phone is damaged and the backup has no matching copy | Nothing counted; the page stays as it is |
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

## 3. Fingerprint rules and invariants

- **I1.** A page file's bytes never change for its page id (④), except a restore repair, which writes only bytes equal to the page's fingerprint (section 7).
- **I2.** `sha256` is NULL or 64 lowercase hex digits. Once set it never changes and never goes back to NULL: it is written only by an insert with a value or by `setFingerprintIfMissing`.
- **I3.** Every page row inserted by this build carries a fingerprint (I2's insert). NULL exists only for rows from before the upgrade that the backfill has not filled.
- **I4.** One file, one row: a file `receipts/<uuid>/<page id>.<ext>` is named by exactly one row (page ids are random per save; a backup's page ids are unique per receipt, which the strict reader checks). So all rows naming a file have the same fingerprint or are all NULL.
- **I5.** Export and restore never write a fingerprint of a receipt already on the phone; only the save, a restore's added receipts and the backfill write the column.

## 4. Fingerprint at save

| Write path | Fingerprint | How |
|---|---|---|
| Scan | SHA-256 of the bytes written | `copyAndSync` updates a `MessageDigest` in its copy loop (no second read); `PreparedReceipt` carries one per page; `moveRecheckAndInsert` inserts it with the rows |
| Gallery import | same | same code path |
| Receipt added by a restore | the backup's recorded fingerprint: `recorded_sha256`, or `sha256` when that is null or the backup is format 1 | staging already verifies the copy's `sha256` while reading the entry; no new hash |
| Page repaired by a restore | none written (I5) | the repaired bytes equal the target fingerprint (section 7); a page without one gets it from the next start's backfill |
| Backfill (pages from before the upgrade) | SHA-256 of the bytes as found | section 5 |

The rename into `receipts/` (an atomic move) does not change bytes, so the hash taken while copying is the stored file's. A failed or cancelled save inserts no row, as before.

## 5. Pages saved before the upgrade (the backfill)

The roadmap leaves "how" to this plan. Default, decided here (C4): **fingerprint the bytes as found at the first start of this build.** The owner's wording ("give pages saved before the upgrade a fingerprint once") settles that it happens once from what is on the phone, and no other source of the original bytes exists on the phone. Older backups are not consulted.

- **When:** in the start-up work, which runs only when the app's screen opens (④c), after READY. In a start whose open required the safety copy it runs right after READY (finishing deletes and the purge are skipped there); in other starts it runs after them, so it does not hash pages that are about to be deleted. It runs in every start, but after the first complete pass only rows still NULL are left.
- **How:** `ReceiptRepository.backfillPageFingerprints()` walks `pagesWithoutFingerprint` with a cursor on the row id (batches of 50). For each page, under `storageMutex` and one page at a time: stop if the database status is FAILED; re-read the row (gone or already set: skip); validate the path through `ReceiptFiles` (invalid: skip); require a regular file (not following symlinks), longer than zero bytes, whose format signature matches its extension (`ImageFormats.detect`, the same signature check restore applies to its own pages); hash it; `setFingerprintIfMissing`. The lock keeps the pass and a restore repair of the same page in order (otherwise the pass could record bytes a repair replaces a moment later); holding it for one file's hash keeps saves waiting at most that long.
- **Pages that cannot be fingerprinted** (missing, empty, unreadable, a symlink or directory, wrong signature): stay NULL, are logged with the receipt's uuid and page id, and are tried again at every later start. Such a page keeps ④'s rules: the export treats it as before, and a restore may repair it against the backup's recorded fingerprint (section 7).
- **Failures:** an I/O error on one file skips that page; a database error stops the pass for this start (logged, like finishing interrupted deletes); process death loses nothing (each update is its own transaction; the next start continues with the rows still NULL).
- **Backup and restore wait for it:** `ArchiveJobs` joins the process's start-up work before it reads the phone's rows (C5). On the first start this takes seconds for a few hundred pages, shown as the job's existing first progress state. So once the pass is done, every page whose file is present and well formed has a fingerprint before an export compares or a restore repairs.
- **Consequence for ④'s repair rule (stated for the owner):** a page whose bytes were already damaged before this first start gets the damaged bytes as its fingerprint. From then on, restoring an older backup with the good copy no longer repairs it, because restore repairs only to the fingerprint (section 7). ④'s rule repaired such a page. This follows from the owner's ④e decision; the window is the time between a page's save in an earlier build and the first start of this one.

## 6. Export

The export reads all rows in one read transaction as before (now with `sha256`), and its first read of each page (size, CRC-32, SHA-256) is compared with the row's fingerprint:

| Phone row | Bytes read | In the archive | Counted |
|---|---|---|---|
| fingerprint F | hash F | the page, `sha256` F, `recorded_sha256` F | no |
| NULL | hash H | the page, `sha256` H, `recorded_sha256` null | no |
| fingerprint F | hash D ≠ F | Q1 (a): the page with its current bytes, `sha256` D, `recorded_sha256` F. Q1 (b): left out. Q1 (c): the page, `sha256` D, no mark | "Damaged on this phone" (a, c) / "Pages left out, damaged" (b), logged with uuid and page id |
| any | missing, empty, unreadable | left out (④, unchanged) | "Pages left out, unreadable" (unchanged) |

`recorded_sha256` exists only in format 2 (Q1 a).
- `ExportResult.Saved` and `BackupDialogState.ExportSaved` gain `damagedPages`; `exportSavedLines` adds the row of section 1 (shown only when non-zero, red).
- Unchanged: the second read must match the first (else `export-changed`), the written file is verified by the strict reader, and an export never writes the database or `filesDir`.

## 7. Restore

### 7.1 Archive format 2 (only with Q1 (a))

- Format 1 plus one required key on every page: `"recorded_sha256"`, the fingerprint the phone had stored for the page (64 lowercase hex digits), or null when it had none. It is written for every page, not only damaged ones, so `receipt_pages.sha256` maps one to one (`COLUMN_MAPPING`: `"receipt_pages.sha256" to "\"recorded_sha256\""`) (C11). A page is marked damaged when `recorded_sha256` is not null and differs from `sha256`; `sha256` keeps its meaning (the hash of the bytes in this file).
- `manifest.json` is unchanged except `"format_version": 2`. The writer writes only 2. Restore reads 1 through a frozen v1 reader (exactly the four v1 page keys; `recordedSha256 = null`) and 2 through the v2 reader (exactly five keys, strict as before); 3 or higher is refused as "made by a newer version".
- `ArchivePage` gains `recordedSha256: String?` and `fingerprint = recordedSha256 ?: sha256`.
- `README.txt` (shipped in every archive): "Current format_version: 2"; section 3 documents `"recorded_sha256"` and the damaged mark; section 7 states the new repair rule (7.3) and that a page marked damaged is restored as it is when its receipt is added; section 9 adds "2   Adds "recorded_sha256" to each page."
- Fixtures: `format-v1.zip` stays byte for byte and is restored by `ArchiveFormatV1FixtureTest` forever (its expectations gain fingerprint = the page's `sha256`). A new synthetic `format-v2.zip` (one page marked damaged, one with `recorded_sha256` null, one receipt in the trash) is made once by a temporary generator test, committed, and restored with every value by a new `ArchiveFormatV2FixtureTest`, kept forever. The writer goldens `expected-manifest.json` and `expected-receipts.json` become format 2.

With Q1 (b) or (c) the format stays 1: `COLUMN_MAPPING` maps `receipt_pages.sha256` to the page's `"sha256"`, and restore stores it as the added page's fingerprint (with (c), a damaged page's fingerprint is therefore not exported).

### 7.2 Receipts the phone does not have

Added as in ④, each page row with the backup's fingerprint (`fingerprint` above; format 1: `sha256`). Staging still verifies each copy's size and `sha256`. A page marked damaged is intact as a file in the archive, so its receipt is added with that page's current bytes and the recorded fingerprint, counted only under "Added" (C12); a later restore of an older backup with the good copy then repairs it on that phone. The leftover rule is unchanged (C14).

### 7.3 Pages of receipts already on the phone

For a backup page whose id the phone's receipt has, the **target** T is the phone row's fingerprint; when that is NULL, the backup's `fingerprint` (format 1: its `sha256`, which is ④'s rule).

- The page **needs repair** when the phone's file is missing, not a regular file, or its SHA-256 is not T.
- The backup's copy is **usable** only when its `sha256` equals T. So a copy marked damaged is never used for a page without a fingerprint (T is its recorded value, which its bytes do not match), and for a page with one only if the phone recorded exactly those bytes.
- Phase A stages a copy only when the page needs repair and the copy is usable. Phase B re-reads the row under `storageMutex`, recomputes T from that fresh row (the backfill may have set it meanwhile), re-checks the file, and replaces it only if the staged copy still equals T and the file still does not.
- Counting: "Pages repaired" as before. "Couldn't be restored" only when a usable copy existed but could not be used (damaged or missing in the archive, no space, a write error), ④'s meaning. A page that needs repair but has no usable copy in this backup is not counted (C7): retrying the same backup could never repair it, so the retry line would be wrong.
- A missing phone file is filled only from a usable copy; when the backup's only copy is a damaged one, the file stays missing (C13): the owner's rule is "only to bytes that match the stored fingerprint".
- Restore writes no page row of a receipt on the phone (C8, I5). "Different, phone's kept" compares the receipt's columns and its list of page files as before, not fingerprints (C9). Nothing else of an existing receipt changes.

This closes ④'s residual risk: a backup that recorded a page's damaged bytes can no longer put them back over a good file with a fingerprint.

## 8. Tests

`./gradlew assembleDebug testDebugUnitTest`, every screenshot opened and checked.

- **Migration** (`MigrationTest`): a v2 database from `2.json` with receipts (one in the trash, notes and nulls, several pages) migrated to 3 with Room's validation: every column of every row unchanged, `deleted_at` unchanged for every row (NULL included), every `sha256` NULL. Chained 1 → 3. A real version-2 file made once by `main`'s v2 code (`app/src/test/resources/databases/v2-from-main.db`, synthetic content, via a temporary generator test as in ③c) through the real start path: a `v2-to-v3` copy equal to the original, every value kept, no deletes and no purge in that start, the backfill fills the pages whose files the test placed and leaves the others NULL, nothing deleted. The existing v1 real-file test now ends at 3. A failing 2 → 3 migration leaves the original and its copy and shows the error screen.
- **Hashes and open:** `SchemaIdentityHashTest` (v1 and v2 unchanged, v3 pinned); `DatabaseOpenFailureTest` uses version 4 as "newer"; `DatabaseBackupTest` and `DatabaseBackupStartTest` with the `v2-to-v3` label.
- **Save:** scan and import (JPEG, PNG, WebP, HEIC; several pages): each row's `sha256` equals the SHA-256 of its stored file; failed and cancelled saves insert nothing.
- **Backfill** (`PageFingerprintBackfillTest`): fills NULL rows with their file's hash; never changes a set fingerprint even when the file differs; missing, empty, directory, symlink, wrong-signature and unreadable pages stay NULL and are filled at a later pass once readable; more pages than one batch; runs in a start that needed the safety copy while deletes and the purge do not, and after them in other starts; stops when FAILED; a restore repair between the pass's read and its update cannot interleave (test seam under the lock); runs only from the activity's start-up work (④c's start tests unchanged); `ArchiveJobsTest`: export and restore wait for the start-up work.
- **Archive JSON** (`ArchiveJsonTest`, with Q1 a): v2 golden output; the v2 reader refuses a missing, extra or malformed `recorded_sha256` (uppercase, wrong length, a number); the v1 reader still reads format 1 and refuses `recorded_sha256` in it. `ArchiveColumnCoverageTest` reads `3.json`. `ArchiveReadmeTest` for the v2 README.
- **Export** (`ArchiveExportTest`): intact page with a fingerprint; NULL page; changed bytes of the same and of a different size (kept and marked, or left out, per Q1; counted); missing file still "unreadable", not "damaged"; the database rows are identical before and after an export.
- **Restore** (`ArchiveRestoreRepairTest`, `ArchiveRestoreMergeTest`, `RestorePreviewCountsTest`): ④'s residual-risk scenario with a format 2 and a format 1 backup (good file stays, nothing counted); a damaged phone file repaired from an older good backup; a damaged or missing phone file with only a damaged copy (untouched, nothing counted); NULL phone rows follow ④'s rule against the backup's recorded fingerprint, and a copy marked damaged is never used; a usable copy damaged in the archive or with no space counts as "Couldn't be restored"; phase B uses the fresh row; no page row of an existing receipt is written; added receipts carry `recorded_sha256`, else `sha256`; space needed counts only usable repairs.
- **Round trip** (`ArchiveRoundTripTest`): export, then restore onto an empty phone: every value including fingerprints; a NULL fingerprint arrives as the export-time hash; a page marked damaged arrives with its bytes and recorded fingerprint and is counted "Damaged on this phone" by the next export there. `ArchiveFormatV2FixtureTest` and the updated `ArchiveFormatV1FixtureTest`.
- **UI:** `StatRowsTest` / export line mapping (the row only when non-zero, red, in its place); `BackupViewModelTest` passes the count through; `BackupSurfaceScreenshotTest` export-done sample with "Damaged on this phone 1", light and dark.
- `ManifestPermissionsTest` unchanged and passing.

## 9. Manual test on device (for the PR description)

Only what tests cannot cover: the real upgrade of the phone's database and the changed copy from the real scanner and photo picker. The fingerprints, the backfill, the damaged-page row and the new repair rule cannot be triggered on the phone without changing files inside the app's storage; tests cover them (section 8).

**Before installing** (the second database upgrade on the phone):

1. In the installed app, note the number of receipts in the list (scroll to the end) and the number in the trash (⋮ → Trash), or take screenshots. Open one receipt with several pages and a note, and one imported receipt with a "Photo taken" line, and take a screenshot of each.

**Install and check the upgrade:**

2. Install the CI APK over the existing app (do not uninstall) and open it. The list shows the same receipts: the same number, order and dates. The trash shows the same number. The two receipts from step 1 show the same pages, note and time lines. If any error screen appears, do not uninstall; report it.
3. Swipe the app away and open it again: everything is still there.

From now on, install only builds from this PR or, after it is merged, from `main`: an older build cannot open the upgraded database.

**New pages:**

4. Scan a test receipt (any piece of paper) and import one photo: each appears in the list and its page shows when opened. Move both to the trash.

**Do not back up with this build while this PR is open.** A backup made now would fix the new archive format (version 2) before the review is finished, because every later build must keep restoring it. Once the PR is merged, backups are fine. (With Q1 (b) or (c) the format does not change and this note is dropped.)

## 10. Risks

1. **A second schema upgrade on the owner's phone.** One nullable `ADD COLUMN`, the safety copy first, migration tests including a real v2 file. An older build cannot open v3 afterwards (step 9 says so).
2. **Format 2 is frozen once the owner holds a v2 backup.** Hence no backup during PR testing; the fixture and the README are reviewed before merge.
3. **Pages damaged before the first start of this build** keep their damage as their fingerprint and can no longer be repaired from an older backup (section 5). Small window; the alternative needs a second column to mark fingerprints taken by the backfill and a rule for when a backup may override them, which this plan does not propose.
4. **Pages without a fingerprint** (unreadable or malformed at every start, or restored from a format 1 backup before this build ran) keep ④'s rule and its residual risk. A format 1 backup's pages added by a restore take its `sha256`, which may describe bytes damaged before that export (④'s known gap, unchanged for old backups).
5. **A missing page with only a damaged copy in the backup stays missing** ("This page can't be shown") instead of getting the damaged bytes (C13). A damaged image is often still partly readable; the owner may prefer otherwise.
6. **First-start I/O:** every page is read once (seconds for a few hundred pages); a backup or restore started right away waits for it.
7. **A fingerprint proves bytes unchanged, not a decodable image:** a page saved truncated keeps a fingerprint of the truncated bytes (the save's header check is unchanged).
8. **A damaged mark travels to another phone** with a restore and is reported by every export there until an older good backup repairs it (intended).
9. **Many existing tests change** (about 19 `ReceiptPageEntity(` constructions, 17 `insertReceiptWithPages(` calls, the writer goldens, the v1 fixture's expectations). The review checks that no assertion was dropped or weakened.

## 11. Changes to earlier decisions

Labels as defined at the top of `docs/DECISIONS.md`.

- **Restore's repair rule** ("Restore repairs a page … whose file is missing or whose SHA-256 differs from the backup's, with the backup's copy when that copy matches its recorded SHA-256", owner decision): changed by the owner's ④e decision (owner decision, 2026-12-02) as section 7.3 describes. This plan extends it: a page without a fingerprint keeps ④'s rule against the backup's recorded fingerprint; a missing file is filled only from a copy that matches the target, not from a damaged one; a needed repair with no usable copy is not counted.
- **Known gap and residual repair risk** (owner decision, updated 2026-12-02): closed for every page with a fingerprint. The plan's "how" for old pages narrows ④'s repair rule for pages damaged before the upgrade (section 5, last point).
- **"A partly damaged backup adds every receipt whose images are all intact"** (approved by the owner; ④ plan Q2 a): refined with Q1 (a): a page marked damaged is intact as a file in the archive, so its receipt is added with it.
- **Export: missing, empty or unreadable pages are left out and counted** (step ④): extended by the damaged case (Q1).
- **Nothing else of an existing receipt changes on restore** (owner decision): kept; restore writes no page row of a receipt on the phone.
- **No purge and no finishing of deletes in a start that required the safety copy** (step ③c): kept; the backfill, which deletes nothing, runs there.
- **Start-up work only when the app's screen opens** (approved by the owner, 2026-11-30; ④c plan Q5): kept; the backfill is start-up work.
- **Backup and restore run as one job at a time** (step ④): extended; they first wait for the start-up work (C5).
- **Export result rows** (④b; the owner delegated ④b's visual details to the coordinator): one row added; its wording is part of Q1.
- **`CLAUDE.md` Key facts** "Backup archive | `format_version` 1": becomes 2 with Q1 (a). This `CLAUDE.md` change needs the owner's approval (approving this plan with Q1 (a) approves exactly that line).

## 12. Questions for the owner

**Q1. What should a backup do with a page whose bytes changed after it was saved?**

Before ④e the app could not notice this; now the export can.

- **(a) Keep it, marked as damaged (recommended).** The backup holds the page as it is now and records what it should be. The result shows "Damaged on this phone 1" under "Pages". On a new phone the page arrives as it is and stays marked, so an older backup that has the good copy can still repair it there. Cost: the backup file format goes to version 2 (older builds cannot restore it; this build restores both).
- **(b) Leave it out.** The result shows "Pages left out, damaged 1", like unreadable pages today. The format stays 1. Cost: on a new phone that receipt arrives without the page, and no later restore can add it back, because restore never adds a page to a receipt already on the phone.
- **(c) Keep it without a mark.** Same result row as (a), format stays 1. Cost: on a new phone the damaged bytes become that page's fingerprint, so an older good backup can no longer repair it there.

What was checked: ④'s export leaves out only missing, empty or unreadable pages (`ArchiveExporter`); ④'s restore skips page ids that the phone's receipt does not have (`ArchiveRestorer.needsRepair`, `ReceiptRepository.repairLocked`), so (b)'s loss on a new phone is permanent; format 1 defines `"sha256"` as the hash of the bytes in the archive (`README.txt`, section 3), so a mark needs a new key, and ④'s format rule says any change of content or meaning gets a new `format_version` (`docs/DECISIONS.md`, "Backup archive"). No Android convention applies: this is the app's own format. Recommendation (a): a damaged receipt image is usually still partly readable, and (a) is the only option that keeps both the page and the way to repair it.

## 13. Coordinator decisions

- **C1.** The fingerprint is the SHA-256 of the page file's bytes, 64 lowercase hex digits, in `receipt_pages.sha256` (nullable); set once and never changed; every row inserted from this step on carries one.
- **C2.** At save it is computed from the bytes written while copying, without a second read.
- **C3.** Pages added by a restore take the backup's recorded fingerprint (`recorded_sha256`, else `sha256`), not a new hash of the staged bytes.
- **C4.** Pages saved before the upgrade get the hash of their bytes as found, in the start-up work (only when the screen opens), also in the start that upgraded, otherwise after finishing deletes and the purge; one page at a time under `storageMutex`, with a cursor; missing, empty, unreadable, symlinked or malformed pages stay NULL and are retried at every start; it stops when the database is FAILED; nothing is hashed inside the migration.
- **C5.** Backup and restore wait for the process's start-up work before reading the phone's rows.
- **C6.** The export treats a page without a fingerprint as before (no mark, not counted) and still never writes the database.
- **C7.** Restore's target is the phone's fingerprint, else the backup's recorded one; a needed repair without a usable copy is not counted; "Couldn't be restored" keeps ④'s meaning.
- **C8.** Restore writes no page row of a receipt already on the phone; a page without a fingerprint that a restore repaired gets one from the next start's backfill.
- **C9.** Fingerprints are not part of "Different, phone's kept".
- **C10.** No new index and no other column.
- **C11.** (Q1 a) `recorded_sha256` is required on every page of format 2, the phone's fingerprint or null; the manifest changes only its version; format 1 keeps a frozen reader.
- **C12.** The damaged count is a red sub-row under "Pages" with no advice line and no receipt named (like "Pages left out, unreadable"); the restore result gets no new row.
- **C13.** A missing page is filled only from a copy that matches its target, not from a damaged one (the owner's "only to bytes that match the stored fingerprint", read strictly).
- **C14.** The leftover rule is unchanged.
- **C15.** A real version-2 database file made once by `main`'s code is committed as a migration fixture, as ③c did for version 1.

## 14. Doc updates (in the PR)

- `docs/DECISIONS.md`: schema version 3 (one `ADD COLUMN`, pins, the real v2 file); the fingerprint and its invariants; the backfill and its consequence; the export's damaged case (Q1, labeled "(approved by the owner)" if the owner picks the recommendation); format 2 if Q1 (a); the repair rule and the known-gap entry updated with "Updated on <date>"; the "a page file never changes for its page id" entry extended with the repair-to-fingerprint exception; the C-decisions as unmarked entries.
- `docs/ROADMAP.md`: tick ④e with its "Notes for later"; add to ⑤'s notes "Constraint (from ④e): ⑤'s migration test also asserts that `receipt_pages.sha256` is unchanged for every row, NULL included."
- `app/src/main/assets/archive/README.txt`: section 7.1 (Q1 a), or only section 7's repair rule (Q1 b or c).
- `CLAUDE.md` (needs the owner's approval): Key facts "Backup archive | `format_version` 2, documented in …" (Q1 a only). The status line is updated in the last commit as usual.
- `docs/IDEAS.md`: no change (its duplicate-import idea already names ④e's fingerprint).

## 15. Subagents and order of work

- **Plan review** before the owner sees this plan: opus, high (Fable optionally, as a data-safety plan). The UX review (opus, high) also reads Q1's three options before the owner answers, since they are the step's only design choices.
- **Implementation:** one subagent, opus, xhigh (schema upgrade and archive format: data safety), in its own worktree, pushing to `feat/4e-page-fingerprints`. Commits:
  0. Temporary generator test that writes `v2-from-main.db` with `main`'s code; the next commit removes the generator.
  1. Schema v3: entity, `MIGRATION_2_3`, `3.json`, pins, DAO, `COLUMN_MAPPING`, migration tests, every test call site.
  2. Fingerprint at save.
  3. Backfill, start-up order, archive jobs waiting for the start-up work.
  4. Export and restore rules; with Q1 (a) also format 2: writer, readers, README, goldens, then a generator commit for `format-v2.zip` and its removal, the fixture tests.
  5. Export result row, string, screenshot samples (every screenshot opened).
  6. Docs (section 14); `CLAUDE.md` only as approved; the ROADMAP tick and status line last.
- **Code review:** opus, high, given `git diff main`, `CLAUDE.md`, `docs/ROADMAP.md`, `docs/DECISIONS.md`, this plan, ④'s and ③c's plans.
- **UX review:** opus, high, on the backup and restore flows with the new row (light, dark, very large font).
- After the PR is open: the owner's phone test (section 9), then the ROADMAP tick and status line, CI green, squash merge.
