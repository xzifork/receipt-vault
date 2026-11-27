# Step ③c "Trash": plan

**Status: draft — awaiting review and owner approval** (two questions for the owner in section 12).

- Branch: `feat/3c-trash`, started from `main` after step ③a was merged. This file is committed as `docs/plans/step-3c-trash.md` on that branch.
- Builds on step ② (schema v1, `ReceiptFiles`, `DatabaseStatus`, the open-helper factory that never deletes a corrupt database), step ③ (receipt screen, Navigation 3, `storageMutex`, the delete with markers in `filesDir/pending-deletes/`, the non-symlink-following delete, `finishPendingDeletes()`) and step ③a (two-phase save, the sealed `HomeMessage`, scrolling to a saved receipt).
- **This step brings the first schema upgrade (v1 → v2), the first migration that runs on the owner's phone, and the app's first automatic deletion of receipts.** Implementation subagent: opus, xhigh. Review subagent: opus, high. See section 14, including the plan review.
- Acceptance criteria: `docs/ROADMAP.md`, step ③c.
- No new library: WorkManager is not added (section 5.1). Only platform APIs are new (`android.database.sqlite` for the read-only version check, `android.text.format.Formatter` for sizes).
- minSdk is 30 (Android 11, SQLite 3.28), so the migration uses only `ADD COLUMN` (hard constraint 8).

---

## 1. What the owner will see on the phone

1. **After installing the new build over the old one**, nothing looks different: the same receipts, in the same order, with their pages, notes and dates. On its first start the app makes a safety copy of its database and then upgrades it (section 3). This happens once and takes a moment at most.
2. **Receipt screen:** the trash-can button now means **"Move to trash"**. Tapping it closes the receipt screen right away, without a question (owner question Q1). The receipt disappears from the list, and a message at the bottom says **"Moved to trash"** with an **"Undo"** button, shown for about 10 seconds. Undo puts the receipt back in its place in the list. Nothing is deleted from the phone's storage yet.
3. **Home list:** the top bar gets a **⋮** ("More options") button next to "Import", with one item, **"Trash"**. ④ adds export and restore to the same menu.
4. **Trash screen** (⋮ → Trash):
   - Top bar: back arrow, the title "Trash", and **"Empty trash"** (hidden while the trash is empty).
   - At the top, a short explanation: "Receipts in the trash are deleted permanently 30 days after they were moved here." Below it, a summary such as "3 receipts · 4.2 MB" (the storage they use).
   - One row per receipt, most recently moved to the trash first: thumbnail, the receipt's date (as in the list), the page count, the note's first line, and **"Deleted permanently in 12 days"** ("… in 1 day"; "Deleted permanently soon" once its 30 days are over and the app has not been restarted since).
   - A **"Restore"** button at the end of each row puts the receipt back in the list at once; a message says "Receipt restored".
   - When empty: "Trash is empty" and "Receipts you delete stay here for 30 days. You can restore them until then."
5. **A receipt in the trash** (tap its row): the same page viewer (swipe, pinch and double-tap zoom), a banner "In the trash · Deleted permanently in 12 days", its time lines plus "Moved to trash 27 Nov 2026, 14:03", and its note, read only (no "Add note" or "Edit note" in the trash). Two buttons:
   - **"Restore"**: back to the trash screen, which says "Receipt restored".
   - **"Delete permanently"**: asks first (item 6).
6. **Delete permanently** asks "Delete permanently? This receipt and its 3 pages will be removed from this phone. This cannot be undone." with **Cancel** / **Delete permanently**. Afterwards you are back in the trash, the receipt is gone, and its image files are deleted from the phone's storage.
7. **Empty trash** asks "Empty trash? All 5 receipts in the trash will be removed from this phone. This cannot be undone." with **Cancel** / **Empty trash**. Afterwards the trash says "Trash is empty".
8. **After 30 days in the trash**, a receipt is deleted permanently by itself the next time the app starts (section 5). If the app is not opened for a while, the receipt stays in the trash, still restorable, until the app next starts.
9. Both questions survive rotating the phone and Android closing the app in the background.
10. When something fails, a short message says so and nothing changes: "Could not move the receipt to the trash", "Could not restore the receipt", "Could not delete the receipt", "Could not delete 2 receipts. Try again."
11. **If the safety copy cannot be made** (normally only when the phone's storage is completely full), the app does not upgrade its database. It shows a full screen instead (section 3.5): "Receipt Vault could not update safely. … Your receipts are safe. … Do not uninstall the app … Free up some storage, then close Receipt Vault and open it again."
12. **Not in this step:** moving receipts to the trash from the list (swipe or multi-select; batch operations stay an idea), searching the trash, emptying the trash in the background while the app is closed, an in-app way to use the safety copies, single pages in the trash.

No runtime permission is requested.

All user-visible text lives in `strings.xml` (counts and days use `<plurals>`, section 9). The wording above is a proposal and may be polished in review. The new icons `ic_more_vert` and `ic_restore` are vector drawables in `res/drawable/`; no icon library is added.

---

## 2. Data model: schema version 2

### 2.1 Two new columns on `receipts`

| Column | Type | Null | Existing rows after the upgrade | Meaning |
|---|---|---|---|---|
| `updated_at` | INTEGER, `DEFAULT 0` | no | `= added_at` | Epoch milliseconds (UTC) of the last change the user made to the receipt's own content: `added_at` when the receipt is saved, then the time of every note save (from ⑥ also every manual correction). Moving to the trash and restoring do not change it; `deleted_at` records those. Nothing shows it yet; ④ exports it. Deferred from ③ (owner decision). |
| `deleted_at` | INTEGER | yes | NULL | Epoch milliseconds (UTC) when the receipt was moved to the trash; NULL means it is not in the trash. The receipt is deleted permanently once `deleted_at` is at least 30 days in the past (section 5). |

- `DEFAULT 0` exists only because SQLite's `ADD COLUMN … NOT NULL` needs a default. Every insert sets `updated_at`, and the migration backfills every existing row. The entity declares `@ColumnInfo(name = "updated_at", defaultValue = "0")`, so a fresh v2 table and a migrated v1 table have exactly the same shape; `runMigrationsAndValidate` proves it (section 10).
- Entity fields, appended after `note` in this order: `val updatedAt: Long` (no Kotlin default, so every caller must set it) and `val deletedAt: Long? = null`.
- No new index. The list filters on `deleted_at IS NULL` and sorts as before; a personal list is small enough (the same reasoning as ②'s decision not to index `captured_at`).
- `receipt_pages` is unchanged.

### 2.2 What else was deferred to "the first schema upgrade"

Checked in `docs/ROADMAP.md`, `docs/DECISIONS.md`, `docs/IDEAS.md` and the ②, ③ and ③a plans:

| Item | Part of v2? |
|---|---|
| `updated_at`, backfilled from `added_at` (owner decision in ③) | **Yes** (above). |
| The pre-upgrade copy to `filesDir/db-backups/` (hard constraint 8: "must exist before the first schema version bump") | **Yes** (section 3). |
| OCR status and text columns | No: ⑤ adds them (its upgrade becomes v2 → v3 and reuses section 3). |
| `extracted_*` / `manual_*` columns, a possible currency | No: ⑥ (the owner decides about a currency then). |
| A content hash per page | No: only the "duplicate import warning" idea. |
| A photo time per page | No: owner decision (receipt-level `captured_at` is enough). |
| An index on `captured_at` | No: not needed (②). |
| The UTC offset when a receipt is moved to the trash | No: the 30 days are counted in UTC time, so no local time is needed. |

Nothing else was deferred to the first upgrade. This follows ②'s schema rule: a column is added only when the current step needs it or it records a fact that cannot be reconstructed; `deleted_at` is needed, `updated_at` is the owner's decision.

### 2.3 The migration

```kotlin
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE receipts ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE receipts SET updated_at = added_at")
        db.execSQL("ALTER TABLE receipts ADD COLUMN deleted_at INTEGER")
    }
}
```

- Only `ADD COLUMN` (hard constraint 8; supported by SQLite 3.28). No table rebuild, so there is no foreign-key handling, and `receipt_pages` is not touched.
- Room runs the migration inside the open's transaction and then validates the whole schema against v2 in the same transaction. If any statement or the validation fails, everything is rolled back: the file stays at v1 with all its rows (and its pre-upgrade copy, section 3), and the database-error screen is shown. The database is never half-migrated.
- `@Database(version = ReceiptDatabase.VERSION)` with `const val VERSION = 2`, which the pre-upgrade check also uses (section 3.2). `MIGRATIONS = arrayOf(MIGRATION_1_2)`. Still no `fallbackToDestructiveMigration` and no auto-migration.
- `app/schemas/com.receiptvault.app.data.ReceiptDatabase/2.json` is committed; `1.json` stays byte-identical. `SchemaIdentityHashTest` keeps v1's pin `dfe86b19d08ac0097f4527aa44e92018` unchanged and pins v2's new hash (taken from the first build).

### 2.4 v2 is frozen once installed

v2 is frozen the moment a build containing it is installed on the owner's phone (hard constraint 8). The columns above are therefore settled by the plan review and the code review, before the PR is opened and the owner installs anything. Any later change to them needs v3 and a migration (unless the owner confirms the phone holds only test data).

### 2.5 DAO

Only queries change, besides the entity:

| Member | SQL / change |
|---|---|
| `observeReceiptList()` | Adds `WHERE r.deleted_at IS NULL`; otherwise unchanged. |
| `insertReceiptWithPages(…)` | The entity carries `updatedAt = addedAt` and `deletedAt = null`. |
| `updateNote(id, note, updatedAt): Int` | `UPDATE receipts SET note = :note, updated_at = :updatedAt WHERE id = :id AND deleted_at IS NULL` (a note cannot change in the trash). |
| `moveToTrash(id, deletedAt): Int` (new) | `UPDATE receipts SET deleted_at = :deletedAt WHERE id = :id AND deleted_at IS NULL` |
| `restoreFromTrash(id): Int` (new) | `UPDATE receipts SET deleted_at = NULL WHERE id = :id AND deleted_at IS NOT NULL` |
| `deleteIfTrashedAt(id, deletedAt): Int` (new) | `DELETE FROM receipts WHERE id = :id AND deleted_at = :deletedAt` (page rows cascade). **Replaces `deleteById`, which is removed:** no query in the app can delete a receipt that is not in the trash. |
| `observeTrash(): Flow<List<TrashListItem>>` (new) | The list query's columns plus `deleted_at`, `WHERE r.deleted_at IS NOT NULL ORDER BY r.deleted_at DESC, r.id DESC`. |
| `findTrashedUpTo(cutoff): List<TrashedRef>` (new) | `SELECT id, deleted_at FROM receipts WHERE deleted_at IS NOT NULL AND deleted_at <= :cutoff ORDER BY deleted_at, id` |
| `findById`, `countByUuid`, `observeReceiptWithPages` | Unchanged; the entity now carries both new columns. |

Receipt ids are `AUTOINCREMENT`, so SQLite never reuses an id: a stale id (in saved state or in a list the user saw) can never point at a different receipt.

---

## 3. The safety copy before the upgrade (`filesDir/db-backups/`)

Hard constraint 8: "Before Room upgrades the database, the database files are copied to `filesDir/db-backups/`. This must exist before the first schema version bump." This step builds it.

### 3.1 Where it runs: inside the database's open helper

The check and the copy run in `ReceiptDatabase`'s own open-helper factory (the one that already keeps corrupt files, ②). The helper handed to Room is wrapped: its **first** `writableDatabase` or `readableDatabase` call in the process runs the pre-open check and, when needed, the copy, under a lock, **before** the framework opens the file and Room migrates it. Later calls go straight through.

Why there and not only in `AppContainer.openDatabase()`: every database access, whoever makes it first, goes through this helper. A scan result delivered right after a process restart can reach `insertReceiptWithPages` while `openDatabase()` is still starting (the save path checks only for FAILED, not for OPENING), and in ⑤ a WorkManager job may be the first to touch the database. With the check in the helper, **no code path can upgrade the database without the copy** (tested: a DAO call as the very first access still makes the copy before the migration).

The wrapper remembers a failed copy for the rest of the process: every later open throws the same `DatabaseBackupFailedException` without trying again, so the outcome within one session is fixed.

### 3.2 When a copy is made

| Database file (as read by the pre-open check) | Copy? | Then |
|---|---|---|
| Does not exist (fresh install) | No | Room creates v2. |
| `user_version` = 2 (already upgraded) | No | Normal open. Almost every start. |
| `user_version` > 2 (a newer build was installed earlier) | No | Room refuses (no downgrade path); the database-error screen is shown; the file is untouched (as today). |
| `user_version` < 2 (1, or 0 for a file Room never finished creating) | **Yes** | Upgrade. |
| The version cannot be read (the check's read-only open fails, for example on a corrupt file) | **Yes** (byte check only, 3.4) | Room tries to open it; a corrupt file shows the database-error screen and is kept (②), now with a copy beside it. |

In one line: **a copy is made whenever the file exists and its version is not known to be current or newer.**

### 3.3 Reading the version without touching the file

- `SQLiteDatabase.openDatabase(path, null, OPEN_READONLY, errorHandler)` on Room's file (`context.getDatabasePath(name)`), with an `errorHandler` that only logs. **Never the platform's default handler**: it deletes the database file when SQLite reports corruption.
- It reads `PRAGMA user_version` and, when a copy will be made of a version-1 file, the number of rows in `receipts` and in `receipt_pages` (used to verify the copy), then closes.
- A read-only connection also reads the write-ahead log (WAL), so the version and the counts are current even when the latest changes were never checkpointed into the main file. That is common on phones, where the app's process is killed rather than closed. The version field in the file header is therefore not used.
- A read-only connection cannot write the database file. `DatabaseOpenFailureTest` (a newer and a corrupt database stay byte-identical) keeps guarding this.

### 3.4 Making the copy

1. **Number:** `NNNN` is one more than the highest number already in `db-backups/` (complete or partial), taken before anything is deleted, so a number is never reused. It is not a clock reading, so the names sort in creation order even when the phone's clock is wrong.
2. **Leftovers:** every `db-backups/*.partial` directory (left by a process death during an earlier copy) is deleted. Such a copy is incomplete, and the upgrade it was meant to guard never ran.
3. **Space:** the copy needs the source files' total size plus 10 MB of headroom on `filesDir`'s volume (`usableSpace`). Otherwise it fails (3.5) without writing anything, so the phone is never pushed to zero bytes.
4. **Target:** `filesDir/db-backups/<NNNN>-v<from>-to-v<to>.partial/`, for example `0001-v1-to-v2.partial`, with `unknown` as `<from>` when the version could not be read.
5. **Files:** `receipt_vault.db` and, when they exist, `receipt_vault.db-wal` (committed changes not yet in the main file) and `receipt_vault.db-journal` (a rollback journal of an interrupted transaction, used instead of a WAL on some low-memory phones). Not `-shm`: it is an index that SQLite rebuilds from the WAL. Each file is copied, flushed and fsynced, then the directory is fsynced. No connection is open while copying (the check's connection is closed and Room has not opened yet), so the files form a consistent snapshot.
6. **Verify:** each copy's SHA-256 equals its source's. When the version could be read, the copy is also opened read-only (with the same log-only handler) and must report the same `user_version` and, for version 1, the same receipt and page counts.
7. **Complete:** the `.partial` directory is renamed to its final name (an atomic rename), and `db-backups/` is fsynced. Only now does the open continue to Room.
8. **Prune:** the newest 3 complete copies (by number) are kept; older ones are deleted. A failure while pruning is only logged.

The copy never writes, renames or deletes anything in the `databases/` directory. Deleting directories in `db-backups/` uses the app's one non-symlink-following delete: that walk moves out of `ReceiptFiles` into a small shared helper used by both, so the app still has exactly one recursive delete.

### 3.5 If the copy fails, the database is not opened

**Decision: no copy, no upgrade.** When a copy is required (3.2) and any step of 3.4 fails (not enough space, an I/O error, a verification mismatch), the open throws `DatabaseBackupFailedException`, the status becomes the new `DatabaseStatus.BACKUP_FAILED`, and a dedicated full screen is shown:

> **Receipt Vault could not update safely**
>
> Before updating its database, Receipt Vault makes a safety copy of it. The copy could not be made, so nothing was changed. Your receipts are safe.
>
> Do not uninstall the app: uninstalling deletes all receipts.
>
> Free up some storage, then close Receipt Vault and open it again. If this keeps happening, keep the app installed and report the problem.

Why block instead of opening the database anyway:

- Hard constraint 8 requires the copy *before* Room upgrades. Upgrading without it breaks the rule exactly when the copy matters: a faulty migration could then not be undone.
- Blocking loses nothing. The v1 file is untouched, every receipt is still there, and the next start tries again. The usual cause, a full phone, is fixed by the user; anything else by a fixed build, which is the same advice the database-error screen already gives.
- The copy is small (the database holds no images: kilobytes to a few megabytes), so a failure is rare.
- When no upgrade is pending (almost every start), no copy is made and nothing can block.

`BACKUP_FAILED` is treated like `FAILED` by every write path: `isDatabaseFailed()` returns true for both, so it stays the single check. Once set, it never changes to `FAILED` or back for the rest of the session. A "Try again" button was considered and left out: it would add a re-open path to the start-up state machine for a rare case that restarting the app already covers.

### 3.6 Retention, export and recovery

- **The newest 3 copies are kept.** Each schema upgrade adds one (③c now, later ⑤, ⑥ and ⑦). A migration that keeps failing until a fixed build arrives makes one copy per start; keeping 3 bounds that, and such copies all hold the same pre-upgrade state. Older copies hold nothing the live database does not.
- **Never exported** (④ exports only Room data and images), never shown in the app, and excluded from cloud backup like all of `filesDir` (hard constraint 7).
- **Recovery is not an app feature in this step.** If a faulty migration were ever discovered after it ran, a fix build can open a copy (it is a plain SQLite database at the old version). CI APKs are debuggable builds, so a developer could also read a copy with `adb shell run-as`. Building an in-app restore now would be code for a case that should never happen.

### 3.7 Start-up order

```
AppContainer created: filesDir/staging/ wiped (unchanged)
openDatabase(), in the background:
  1. database.openHelper.writableDatabase
       wrapper: pre-open check → copy if needed (3.2–3.4) → the framework opens the file
       Room: MIGRATION_1_2 in one transaction, then schema validation
  2. status READY (or FAILED / BACKUP_FAILED, and nothing below runs)
  3. finishPendingDeletes()   (③, unchanged)
  4. purgeExpiredTrash()      (new, section 5)
```

---

## 4. Moving to the trash, restoring, deleting permanently

### 4.1 Principle

A receipt in the trash is an ordinary receipt with `deleted_at` set. Its row, its page rows and its files stay exactly where they are (`filesDir/receipts/<uuid>/`). Moving a receipt into or out of the trash changes one column, never a file. Files are deleted only when a receipt leaves the trash permanently, through ③'s delete path (marker → status re-check → row → status re-check → directory → marker).

This is how hard constraint 6 ("Deleting a receipt also deletes its image files") is read from now on: deleting a receipt means deleting it permanently; moving it to the trash is not deleting it.

Alternative rejected: a separate `filesDir/trash/` directory. Moving files and a row is a two-step change with crash windows that would need its own markers, and ④'s archive would have to handle two layouts. A column update is atomic.

### 4.2 Move to trash and restore: one-column updates

| Operation | Repository | SQL | Lock |
|---|---|---|---|
| Move to trash | `moveToTrash(id): Boolean` | `UPDATE … SET deleted_at = :now WHERE id = :id AND deleted_at IS NULL` | none |
| Restore | `restoreFromTrash(id): Boolean` | `UPDATE … SET deleted_at = NULL WHERE id = :id AND deleted_at IS NOT NULL` | none |

- Both refuse with `DatabaseFailedException` while the status is FAILED or BACKUP_FAILED; nothing is written.
- Both return whether a row changed. `false` means "already in that state, or gone", which is not an error: a double tap is harmless.
- Neither takes `storageMutex`: like note writes, they change one column and no files, and must never wait behind a save. Their safety against permanent deletes does not come from the lock but from the compare-and-delete in 4.3.
- `:now` is the injected `Clock`'s current instant (UTC epoch milliseconds).
- Each is one SQL statement, so a process death leaves the receipt either fully in or fully out of the trash.

### 4.3 Delete permanently: ③'s delete, made conditional

`deletePermanently(targets: List<TrashedRef>)`, where each `TrashedRef(id, deletedAt)` is a receipt **as the caller saw it in the trash**: one target for "Delete permanently", the shown rows for "Empty trash", the expired ones for the purge. Each target is handled on its own, under `storageMutex`, and `NonCancellable` from the marker on:

1. Status FAILED or BACKUP_FAILED: throw; nothing is touched.
2. `findById(id)`. No row: **skip** (already gone, for example purged or emptied meanwhile). `deleted_at` differs from the target's (restored, or restored and moved to the trash again): **skip**; nothing is touched.
3. Validate `ReceiptFiles.receiptDir(uuid)` before deleting anything (as in ③).
4. Write the delete marker and fsync `pending-deletes/`.
5. Re-check the status. FAILED: throw. The marker stays; the next start that reaches READY sees the row and removes it.
6. **`deleteIfTrashedAt(id, deletedAt)`**: SQLite deletes the row only if it is still in the trash with the same `deleted_at`, checked in the same statement.
   - Returns 1: continue.
   - Returns 0: query `countByUuid(uuid)`. 0 proves the row is gone: continue to the files (as in ③). Any other answer means the receipt changed between steps 2 and 6 (restored, or restored and moved to the trash again): remove the marker and **skip**; its files are untouched.
   - Throws (the outcome is unknown): keep the marker and rethrow; the start-up rule decides later by querying (③).
7. Re-check the status. FAILED: keep the files **and** the marker (③).
8. Delete `receipts/<uuid>/` (a missing directory counts as already gone), then (9.) the marker, exactly as in ③.

The result counts deleted, skipped and failed targets. Skipped targets are not failures.

What this guarantees:

- **Only a receipt that is still in the trash, exactly as it was when the decision was made, is ever deleted.** A restore that wins the race always keeps the receipt with all its files. A delete that wins makes the restore return `false`; the user sees the receipt gone, as after any delete.
- The lock is taken per receipt, so a long "Empty trash" or purge blocks a save's commit for at most one receipt's delete.
- `finishPendingDeletes()` at start-up is unchanged and still correct: its rule "row exists → remove the marker only" now also covers "restored before the row delete". Such a receipt stays where it is (in the list or in the trash).
- ④'s restore keeps taking `storageMutex` for its file-and-row work (already an input for ④), so it can never re-create a uuid between a permanent delete's row delete and its directory delete.

### 4.4 Empty trash

- Confirming the dialog passes the rows the trash screen showed (`id` and `deleted_at` of each). A receipt moved to the trash after the screen loaded is not included; one restored meanwhile is skipped.
- One `deletePermanently(targets)` call in the application scope, so leaving the screen does not cancel it.
- Outcome: everything deleted or skipped → no message (the empty state shows). Some failed → "Could not delete N receipts. Try again."; those receipts stay in the trash.

### 4.5 Crash, process death and power loss

| When | After the restart |
|---|---|
| During a move to the trash or a restore | One statement: one state or the other, never half. An "Undo" message not yet seen is lost; the receipt is in the trash and can be restored there. |
| During a permanent delete | ③'s crash table applies to each receipt (its marker finishes it). With "Empty trash" or the purge, receipts already finished are gone, the one in progress is finished by its marker, and the rest stay in the trash (emptied again by the user, or purged at the next start once due). |
| Power loss right after a permanent delete | ③'s accepted edge case: SQLite's write-ahead log can bring the row back without its files. It comes back **in the trash** (the row was trashed), with "This page can't be shown" pages. "Delete permanently" again, or the purge, finishes it (a missing directory counts as already gone). |
| Power loss right after a move to the trash | The receipt can be back in the list. Harmless. |

---

## 5. Automatic deletion after 30 days

### 5.1 When it runs: at app start, not in the background

`purgeExpiredTrash()` runs once per process start, in the start-up job, **after** the status is READY and **after** `finishPendingDeletes()` (section 3.7). It never runs while the status is OPENING, FAILED or BACKUP_FAILED.

WorkManager is deliberately not used:

- It is not a dependency yet. It comes with ⑤, together with the `ACCESS_NETWORK_STATE` permission it adds, which then has to be removed.
- A periodic job would run irreversible deletes in a background process that nobody is looking at, only to free storage on time.
- Running at start keeps the promise: a receipt stays restorable for **at least** 30 days. If the app is not opened for a while, trashed receipts simply stay restorable longer and are deleted at the next start.

It also does not run when the trash screen opens: one place and one moment are easier to reason about and to test. A receipt whose 30 days end while the app stays open shows "Deleted permanently soon" and can still be restored until the next start.

### 5.2 Which receipts

- `cutoff = now − 30 days`, with `now` read once from the injected `Clock` when the purge starts, and 30 days = `Duration.ofDays(30)` (30 × 24 hours of UTC time).
- Candidates come from `findTrashedUpTo(cutoff)` (`deleted_at IS NOT NULL AND deleted_at <= cutoff`). A receipt outside the trash (`deleted_at` NULL) is never a candidate, however old it is.
- Each candidate goes through `deletePermanently` (4.3), so it is deleted only if it is still in the trash with the same `deleted_at`. **A receipt restored, or restored and moved to the trash again, after the candidates were read is never deleted.** The candidates are read once; the per-receipt check under the lock makes a stale list harmless.
- A failing query or a FAILED status stops the purge and keeps everything; the next start tries again. A failed directory delete keeps its marker (③), and the purge continues with the next receipt.
- The purge logs how many receipts it deleted, skipped and failed to delete.

### 5.3 Clocks and time zones

- All times are UTC instants (epoch milliseconds), so **time-zone changes and daylight saving time do not matter**. The days left are counted in 24-hour periods from `deleted_at`, not in calendar days.
- **Clock set back** (for example a wrong future date corrected): a receipt can have a `deleted_at` in the future. It is simply kept longer (its 30 days count from that time), and the screen shows at most 30 days left.
- **Clock set forward** (a wrong future date): the purge can delete trashed receipts early. Only receipts the user already moved to the trash are affected, never others. Accepted and documented (risk R4): phones set their clock automatically, and a wrong future date cannot be told apart reliably from a long time without opening the app.
- **App not opened for months:** at the next start, every receipt whose 30 days are over is deleted before the trash can be looked at. That is the rule (owner decision), and the trash screen's explanation states it.

### 5.4 Days left: one pure function

`TrashRetention` (pure Kotlin, plain JUnit tests), used by the purge and by both screens:

- `PERIOD = Duration.ofDays(30)`.
- `isExpired(deletedAt, now)`: `deletedAt <= now − PERIOD`.
- `daysLeft(deletedAt, now)`: the remaining time `deletedAt + PERIOD − now`, rounded **up** to whole days and clamped to 0…30. Just moved: 30. 29.2 days left: 30. Half a day left: 1. Expired: 0, shown as "Deleted permanently soon".

---

## 6. Screens and navigation

### 6.1 Navigation keys

- New `@Serializable data object TrashKey : NavKey` and `@Serializable data class TrashedReceiptKey(val receiptId: Long) : NavKey`. `ReceiptDetailKey` is unchanged.
- `openTrash()` adds `TrashKey` only when the top of the back stack is `HomeKey`; `openTrashedReceipt(id)` adds `TrashedReceiptKey(id)` only when the top is `TrashKey`. This is ③'s double-tap guard. `close(key)` is unchanged.
- The back stack survives rotation and process death as in ③.

### 6.2 Home

- `HomeScreen` gains `onTrashClick`. The ⋮ button opens a `DropdownMenu` with "Trash"; whether the menu is open is `rememberSaveable` UI state inside the screen.
- The "Moved to trash" message is a new `HomeMessage.MovedToTrash(receiptId, uuid)`, shown as a snackbar with the action "Undo" and `SnackbarDuration.Long`. Undo calls `HomeViewModel.onUndoMoveToTrash(id, uuid)`, which runs `restoreFromTrash(id)` in the application scope. On success the list scrolls to the receipt (③a's `scrollToReceiptUuid`); on failure the message "Could not restore the receipt" is shown.
- Trashed receipts are not in the list. The empty state stays "No receipts yet" (④b reworks empty states; see the notes for ④b in section 12).

### 6.3 One receipt screen, two modes

`ReceiptDetailViewModel` gets a `mode`: `ACTIVE` when opened through `ReceiptDetailKey` (from the list), `TRASHED` when opened through `TrashedReceiptKey` (from the trash). Its content mapping is the one place that decides:

| Room reports | Mode `ACTIVE` | Mode `TRASHED` |
|---|---|---|
| No row | `Closed(Gone)`: close | `Closed(Gone)`: close |
| A row with `deleted_at` NULL | `Loaded` | `Closed(Restored)`: close; the trash screen shows "Receipt restored" |
| A row with `deleted_at` set | `Closed(MovedToTrash)`: close; the list shows "Moved to trash" with "Undo" | `Loaded`, with its trash information |

- ③'s rule carries over: the screen closes only on what Room successfully reports, never on the initial `Loading` state or on a query failure (a failure still marks the database FAILED).
- **Room drives the "Moved to trash" and "Receipt restored" messages, not the write's result.** The screen may close (and its view model be cleared) before the write returns, and after process death a restored back stack whose receipt changed state still tells the user what happened. The route calls `onMovedToTrash(id, uuid)` or `onRestored()` once, and closes the screen. `AppContent` forwards `onMovedToTrash` to the activity-scoped `HomeViewModel`, and turns `onRestored` into a one-shot "restored" notice that it holds in saveable state and that the trash screen shows (and clears) once it is on top again. A test proves that each move produces exactly one message, also with a rotation right after the move.

**Active mode** is unchanged from ③ and ③a, except:

- The trash-can button's description is "Move to trash". Tapping it calls `moveToTrash(id)` in the application scope, without a dialog (Q1). The button is disabled while the write runs. On success the screen closes through `Closed(MovedToTrash)`. On failure the message "Could not move the receipt to the trash" is shown and the receipt stays.
- ③'s delete dialog and its `delete_dialog_open` saved state are removed from this mode.
- Note editing is unchanged; a note save now also sets `updated_at`.

**Trashed mode.** `ReceiptDetailScreen` (still stateless) gains a nullable `trash: TrashedReceiptInfo(movedAtMillis, daysLeft)`. When it is set:

- The top bar has the back arrow and the title "Receipt", and no trash-can button.
- A banner below the top bar (`secondaryContainer` colors): "In the trash · Deleted permanently in 12 days".
- Below the page: the usual time lines, plus "Moved to trash <date and time>".
- The note, read only: no "Add note" or "Edit note" button.
- Two buttons: **"Restore"** (filled tonal, with `ic_restore`) and **"Delete permanently"** (a text button in the error color).
- "Delete permanently" opens the confirmation; whether it is open is kept in the `SavedStateHandle`, as ③'s delete dialog was. Confirming runs `deletePermanently(listOf(TrashedRef(id, deletedAt)))` in the application scope, with the `deleted_at` the screen showed. On success the screen closes through `Closed(Gone)`. On failure the message "Could not delete the receipt" is shown. If the receipt was restored meanwhile, the delete is skipped and the screen closes through `Closed(Restored)`.
- Pager, zoom and the "This page can't be shown" placeholder work as in ③.

### 6.4 Trash screen

`TrashRoute`, the stateless `TrashScreen`, and an entry-scoped `TrashViewModel` (factory from `AppContainer`, like the receipt screen's).

- `TrashViewModel` observes `observeTrash()` and maps each row with its `daysLeft` (from the container's `Clock`, read at each emission) and its thumbnail file (as the home list does).
- **Storage used** is computed on `Dispatchers.IO` whenever the list changes: the sum of the sizes of the regular files below each trashed receipt's directory (`ReceiptFiles.receiptDirSize(uuid)`, walking without following symbolic links; a missing directory counts as 0). It is shown with `Formatter.formatShortFileSize`. Until it is known, the summary shows only the count.
- A failing query marks the database FAILED, like the other screens.
- A row's **Restore** runs `restoreFromTrash(id)` in the application scope. Success: the snackbar "Receipt restored". Failure: "Could not restore the receipt". The row's button is disabled while its restore runs.
- **Empty trash** opens the dialog (its open state is in the `SavedStateHandle`). Confirming runs 4.4 with the rows shown; the action is disabled while it runs.
- The empty state as in section 1, item 4.
- The container exposes its `Clock` (`AppContainer.clock`) for this.

### 6.5 Backup-failed screen

`DatabaseBackupFailedScreen` is built like `DatabaseErrorScreen` (warning icon, title, message, "Do not uninstall", next step) and is shown by `AppContent` for `DatabaseStatus.BACKUP_FAILED`. Showing it touches no file.

---

## 7. Trashed receipts elsewhere, now and in later steps

| Where | Rule |
|---|---|
| Home list | Not shown (`deleted_at IS NULL`). |
| Scrolling to a saved receipt (③a) | Unaffected: a new receipt is never in the trash. Undo scrolls to the restored receipt. |
| Receipt screen | Active mode for receipts opened from the list, trashed mode for receipts opened from the trash (6.3). |
| Notes | Editable only outside the trash (`updateNote … AND deleted_at IS NULL`); shown read only in the trash. A note save that updates 0 rows closes the dialog, as in ③. |
| `finishPendingDeletes()` | Unchanged (4.3). |
| ④ export / restore (proposal, owner question Q2, confirmed in ④'s plan) | **Export** includes trashed receipts with their images, `deleted_at` and `updated_at`, so a backup holds the whole vault, and a receipt deleted by accident shortly before a backup can still be restored from the trash after restoring the backup. **Restore** adds a missing receipt with the archive's `deleted_at`: a trashed one goes back into the trash and keeps its original 30 days. A trashed receipt whose 30 days are already over is not restored, and the result summary counts it separately. Restore never changes the trash state of a receipt that already exists on the phone (local wins). `pending-deletes/` and `db-backups/` are never exported. The round-trip test includes trashed receipts. |
| ⑤ OCR | Receipts in the trash are not queued for OCR; restoring one queues it if its OCR never ran. An OCR job for a receipt that is moved to the trash meanwhile may finish and store its result (the row still exists). A job whose receipt was deleted permanently writes nothing (0 rows) and does not fail because of it. ⑤'s schema upgrade (v2 → v3) reuses section 3. |
| ⑥ extraction | Like OCR. Manual corrections set `updated_at`. |
| ⑦ search | Searches only receipts that are not in the trash. |
| Batch operations (idea) | Multi-select can now use "move to trash". |

---

## 8. Data safety and hard constraints

| # | Constraint | How ③c complies |
|---|---|---|
| 1 | No network permission | No new library; the merged manifest is unchanged. `ManifestPermissionsTest` and CI's `aapt2 dump permissions` keep guarding. |
| 2 | Images only in `filesDir` | Trashed receipts keep their files in `filesDir/receipts/<uuid>/`; the database copy goes to `filesDir/db-backups/`. Nothing is written anywhere else. |
| 3 | Save first, recognize later | Unchanged. |
| 4 | Capture time vs transaction date | Unchanged. The trash shows the same date as the list; `deleted_at` is a separate column. |
| 5 | Extracted vs manual values | Nothing extracted yet; `updated_at` is ready for ⑥'s manual values. |
| 6 | Delete removes the image files | Files are deleted when a receipt leaves the trash permanently (Delete permanently, Empty trash, the 30-day purge), through ③'s marker path; tests check that every file no longer exists. Moving to the trash is not deleting. No derived files exist (Coil's disk cache stays off). |
| 7 | No cloud backup | Unchanged; `db-backups/` is inside `filesDir`, which the data extraction rules exclude. |
| 8 | No data loss on upgrade | v1 → v2 with `ADD COLUMN` only, in one transaction, tested with `MigrationTestHelper` under Robolectric; v1's hash stays pinned and v2 is pinned; the database files are copied to `filesDir/db-backups/` before Room upgrades them, and if the copy fails the database is not upgraded. |

**Automatic deletion.** Until now the only automatic deletion of receipt data was finishing a delete the user had confirmed (③). The 30-day purge is the second and only other one. It deletes only receipts whose row says they have been in the trash for at least 30 days (owner decision), each through the same marker path with the compare-and-delete of 4.3. It is not a sweep: it never looks at a directory without such a row. The step-③c PR records this in `docs/DECISIONS.md` as an amendment of the "no automatic sweep" entry.

---

## 9. Strings

All in `res/values/strings.xml`. The wording may be polished in review.

| Name | Text |
|---|---|
| `home_more_options` | More options |
| `home_menu_trash` | Trash |
| `detail_move_to_trash` (replaces `detail_delete`) | Move to trash |
| `detail_move_to_trash_failed` (replaces `detail_delete_failed`) | Could not move the receipt to the trash |
| `moved_to_trash` | Moved to trash |
| `moved_to_trash_undo` | Undo |
| `receipt_restored` | Receipt restored |
| `restore_failed` | Could not restore the receipt |
| `trash_title` | Trash |
| `trash_info` | Receipts in the trash are deleted permanently 30 days after they were moved here. |
| plurals `trash_summary` | one: %1$d receipt · %2$s / other: %1$d receipts · %2$s |
| plurals `trash_count` | one: %d receipt / other: %d receipts |
| plurals `trash_days_left` | one: Deleted permanently in %d day / other: Deleted permanently in %d days |
| `trash_deleted_soon` | Deleted permanently soon |
| `trash_restore` | Restore |
| `trash_empty_title` | Trash is empty |
| `trash_empty_message` | Receipts you delete stay here for 30 days. You can restore them until then. |
| `trash_empty_action` | Empty trash |
| `empty_trash_dialog_title` | Empty trash? |
| plurals `empty_trash_dialog_message` | one: The receipt in the trash will be removed from this phone. This cannot be undone. / other: All %d receipts in the trash will be removed from this phone. This cannot be undone. |
| `empty_trash_dialog_confirm` | Empty trash |
| plurals `empty_trash_failed` | one: Could not delete %d receipt. Try again. / other: Could not delete %d receipts. Try again. |
| plurals `trashed_banner` | one: In the trash · Deleted permanently in %d day / other: In the trash · Deleted permanently in %d days |
| `trashed_banner_soon` | In the trash · Deleted permanently soon |
| `detail_moved_to_trash_at` | Moved to trash %1$s |
| `delete_permanently` | Delete permanently |
| `delete_permanently_dialog_title` (replaces `delete_dialog_title`) | Delete permanently? |
| plurals `delete_dialog_message` (kept) | one: This receipt and its page will be removed from this phone. This cannot be undone. / other: This receipt and its %d pages will be removed from this phone. This cannot be undone. |
| `delete_dialog_message_no_pages` (kept) | This receipt will be removed from this phone. This cannot be undone. |
| `delete_dialog_confirm` | Delete permanently (was "Delete") |
| `delete_dialog_cancel` (kept) | Cancel |
| `delete_permanently_failed` | Could not delete the receipt |
| `database_backup_failed_title` | Receipt Vault could not update safely |
| `database_backup_failed_message` | Before updating its database, Receipt Vault makes a safety copy of it. The copy could not be made, so nothing was changed. Your receipts are safe. |
| `database_error_do_not_uninstall` (reused) | Do not uninstall the app: uninstalling deletes all receipts. |
| `database_backup_failed_next_step` | Free up some storage, then close Receipt Vault and open it again. If this keeps happening, keep the app installed and report the problem. |

Removed: `detail_delete`, `detail_delete_failed`, `delete_dialog_title` (replaced as listed). With Q1 answered "ask first", add `move_to_trash_dialog_title` ("Move to trash?"), `move_to_trash_dialog_message` ("You can restore it from the trash for 30 days.") and `move_to_trash_dialog_confirm` ("Move to trash"), and drop `moved_to_trash_undo`.

---

## 10. Tests

All run with `./gradlew assembleDebug testDebugUnitTest`. Every generated PNG is opened and checked (layout, clipping, overlap, dark-mode contrast). Failure cases use small test seams in the style of ③ (for example the existing `beforeRowDeleteForTest`, a seam between the purge's candidate query and its first delete, replaceable copy, hash and free-space functions in the database copy, and a replaceable migrations array in `ReceiptDatabase.build` for a failing migration).

| Test | Kind | Proves |
|---|---|---|
| `MigrationTest` (new; takes over `DatabaseSchemaTest`'s open-with-the-real-database part) | Robolectric, `MigrationTestHelper` | v1 is created from `1.json` with: a scan; an import whose `captured_at != added_at` with a negative UTC offset; a note with line breaks and non-ASCII text; a NULL note; a receipt with 3 pages inserted out of order; a receipt without pages; a gap in the ids. `runMigrationsAndValidate(name, 2, validateDroppedTables = true, MIGRATION_1_2)` passes (tables, indices, foreign keys and the default value match `2.json`). **Every v1 column of every receipt row and every page row is unchanged**, `updated_at == added_at` for each receipt, and `deleted_at` is NULL. The migrated file opens with the real `ReceiptDatabase` (Room checks the identity hash); the DAO list shows every receipt in the same order, the trash is empty, and `ON DELETE CASCADE` still works. A chained test migrates every exported version below `ReceiptDatabase.VERSION` with `ReceiptDatabase.MIGRATIONS` (later steps extend it). `1.json` still validates on its own. **A migration that throws** (test array passed to `ReceiptDatabase.build`) → the open throws, the file is still v1 with all its rows, and the complete copy exists. |
| `SchemaIdentityHashTest` (updated) | JUnit | v1's pin is unchanged; v2 is pinned. |
| `DatabaseBackupTest` (new) | Robolectric | Fresh install → no `db-backups/`. **A v1 database → `0001-v1-to-v2/` is complete before the migration runs** (the test's migration array records it), its files are **byte-identical** to the v1 files, it opens as v1 with the same rows, and the live database is v2. **A v1 database whose latest receipts exist only in the WAL** (made by copying a still-open database's main file and WAL with automatic checkpoints off, as a killed process leaves them) → the copy includes the WAL and opening it shows those receipts. A second start → no new copy. A newer file (`user_version` 3) → no copy, the database-error screen, the file byte-identical. A corrupt file → a copy is made (byte check only), the database-error screen, the file byte-identical and never deleted. **The first access is a DAO call, not `openDatabase()`** (a save committing while OPENING) → the copy still comes before the migration. **Failures** (the copy throws; a SHA-256 mismatch; the copy reports a different count; not enough space) → `BACKUP_FAILED`, the backup-failed screen, the live file byte-identical and still v1, no complete copy left from the failed attempt; the next start without the failure upgrades normally. A leftover `.partial` directory → deleted, and the new copy is numbered after it. Retention: with 3 complete copies, a fourth removes the oldest; a symbolic link inside `db-backups/` is deleted as a link and its target survives. |
| `DatabaseOpenFailureTest` (updated) | Robolectric | The "newer build" case now writes `user_version` 3 (2 is current); its database helper builds a v2 file. All three cases still show the database-error screen and keep the file byte-identical. |
| `TrashRetentionTest` (new) | JUnit | `isExpired` at exactly 30 days (expired) and 30 days − 1 ms (not); `daysLeft` is 30 right after the move, rounds up, is 1 with half a day left, 0 when expired, and at most 30 for a `deleted_at` in the future; the same results with clocks in different zones and across a daylight-saving change. |
| `ReceiptTrashTest` (new, repository) | Robolectric | Move to trash: `deleted_at` = the fixed clock's time, the files and page rows are untouched (byte-identical), the list no longer has it, the trash does; a second move → `false`; FAILED and BACKUP_FAILED → nothing written; **it completes while a save holds `storageMutex`** (no lock). Restore: back in the list with every column unchanged except `deleted_at`, `updated_at` unchanged; a second restore → `false`. A note save sets `updated_at` to the clock's time; a note save in the trash updates 0 rows. |
| `ReceiptDeleteTest` (updated: permanent delete) | Robolectric | ③'s cases, now on trashed receipts through `deletePermanently`: **every page file and the directory no longer exist** (`File.exists() == false`), the other receipts' files are byte-identical, no marker is left; FAILED before and after the row delete; an unknown row-delete outcome; a failing directory delete → marker → finished at start-up; the power-loss case (directory already missing). New: **a receipt outside the trash is never deleted** (a target with a stale `deleted_at`; a restored receipt); **restored between the check and the row delete** (seam) → row, page rows and files intact, the receipt back in the list, no marker; **moved to the trash again with a new time** → skipped; already gone → skipped, not an error; a batch with one failing target → the others deleted, one failure counted, its receipt still in the trash. |
| `TrashPurgeTest` (new) | Robolectric, fixed `Clock` | 30 days + 1 ms and exactly 30 days → deleted with every file; 30 days − 1 ms → kept; receipts outside the trash with `added_at` years in the past → kept; `deleted_at` in the future → kept; **restored between the candidate query and the delete** (seam) → kept with every file; restored and moved to the trash again → kept; runs only after READY and after `finishPendingDeletes()`; FAILED during the purge → it stops and keeps the rest; a failing candidate query → nothing deleted; one failing directory delete → its marker kept, the next candidate still purged, finished at the next start; several expired receipts → all deleted; a time-zone change between the move and the purge → the same result. **Real start path** (custom Application class, as in `DatabaseOpenFailureTest`): an app started with expired and unexpired trashed receipts → only the expired ones and their files are gone. |
| `PendingDeletesTest` (extended) | Robolectric | A marker for a trashed receipt whose row exists → only the marker is removed; the receipt stays in the trash with its files. The sweep guard is unchanged. |
| `ReceiptDetailViewModelTest` (extended) | Robolectric | All six cells of the mode table in 6.3; a failing query → FAILED, never closed. Active mode: move to trash → `Closed(MovedToTrash)` once Room reports it; a failure → the message, the receipt kept, the button disabled while running. Trashed mode: restore → `Closed(Restored)`; the delete-permanently dialog kept in the `SavedStateHandle`; confirming passes the shown `deleted_at`; success → `Closed(Gone)`; failure → the message. |
| `TrashViewModelTest` (new) | Robolectric | Rows sorted most recently trashed first, with days left from the fixed clock; storage = the sum of the trashed receipts' file sizes (a symbolic link inside a directory is not followed); restore success and failure messages; Empty trash passes exactly the shown rows; its dialog kept in the `SavedStateHandle`; a partial failure → "Could not delete N receipts"; a failing query → FAILED. |
| `HomeViewModelTest` (extended) | Robolectric | `onMovedToTrash` → exactly one `MovedToTrash` message; Undo → restore and the scroll target; an Undo failure → the message. |
| `HomeScreenTest` (extended) | Compose/Robolectric | ⋮ → Trash calls `onTrashClick`; the snackbar's Undo calls back. |
| `TrashScreenTest` (new) | Compose/Robolectric | Rows show the date, page count, note and days left; Restore calls back with the id; Empty trash opens the dialog, Cancel does nothing, confirming calls back; the empty state; "Empty trash" hidden when empty. |
| `ReceiptDetailScreenTest` (extended) | Compose/Robolectric | Active mode: the trash-can is labelled "Move to trash" and opens no dialog. Trashed mode: the banner, the "Moved to trash" line, no note button, Restore and Delete permanently call back, the dialog's Cancel and confirm. |
| `NavigationTest` (extended) | Robolectric, whole activity | List → receipt → Move to trash → back on the list, the row gone, the "Moved to trash" snackbar → Undo → the row back. ⋮ → Trash → a row → the trashed receipt → Restore → the trash with "Receipt restored". Trash → a row → Delete permanently → confirm → back in the trash, the files gone. Empty trash. The double-tap guards of `openTrash` and `openTrashedReceipt`. Recreation (rotation) keeps the trash screen, the trashed receipt screen and both dialogs. **Exactly one "Moved to trash" message, also with a recreation right after the move.** |
| `NavigationRestorationTest` (extended) | Compose/Robolectric, `StateRestorationTester` | Restored `[Home, Trash, TrashedReceipt(id)]` while OPENING → nothing popped and no query; READY with the receipt still in the trash → it is shown with its open delete dialog; with the receipt purged meanwhile → pops to Trash only after READY; with the receipt restored meanwhile → pops, and the trash shows "Receipt restored". Restored `[Home, Detail(id)]` with the receipt now in the trash → pops, and the list shows "Moved to trash" with Undo. |
| `MainActivityTest` (extended) | Robolectric | `BACKUP_FAILED` shows the backup-failed screen (not the generic one), no Scan button, and a scan result delivered then is not saved. |
| `ManifestPermissionsTest` | Robolectric | The unchanged allowlist still passes. |
| Screenshots (Roborazzi), each **light and dark** | Roborazzi | New: `home_menu_open`, `home_moved_to_trash_snackbar`, `trash_list` (3 rows: 30 days, 1 day, "soon"; one with a note; one with several pages; the summary), `trash_empty`, `trash_empty_dialog`, `detail_trashed` (banner, both buttons, a note), `detail_delete_permanently_dialog`, `database_backup_failed`. Updated: the existing home shots now show the ⋮ button (expected change, each re-checked); `detail_delete_dialog` is replaced by `detail_delete_permanently_dialog`. |

Test utilities change too: `findReceiptByUuid` reads the two new columns, `DelegatingReceiptDao` forwards the new queries, and helpers that wrote a v1 database through `ReceiptDatabase.build` now get a v2 database (a v1 file comes from `MigrationTestHelper` or `1.json`'s SQL).

**Only verifiable on the phone:** that the owner's real database upgrades with every receipt intact; how the Undo message and the trash look and feel.

**Only verifiable by tests:** a failed or interrupted safety copy, a failed migration, the purge's 30-day boundary and its races with restores, and interrupted permanent deletes. They cannot be provoked on the phone in a controlled way; the PR description says so.

---

## 11. Manual test on device (for the PR description)

**Before installing** (this is the first database upgrade on the phone):

1. In the currently installed app, count the receipts in the list (scroll to the end), or take screenshots of the whole list. Open one receipt that has a note and several pages, and one imported receipt with a "Photo taken" line, and take a screenshot of each.

**Install and check the upgrade:**

2. Install the CI APK **over** the existing app (do not uninstall) and open it. The list shows the same receipts: the same number, order, dates and notes. The two receipts from step 1 show the same pages, note and time lines. Settings → Apps → Receipt Vault → Permissions: still none. If any error screen appears, do not uninstall; report it (nothing is lost: the database is kept as it was).
3. Swipe the app away and open it again: everything is still there.

From now on, install only builds from this PR or, after it is merged, from `main`: an older build cannot open the upgraded database and shows the "do not uninstall" screen.

**The new feature:**

4. Open a receipt and tap the trash can. The receipt screen closes, the receipt is gone from the list, and "Moved to trash" with "Undo" shows at the bottom. Tap **Undo**: the receipt is back in its place.
5. Move it to the trash again and let the message disappear. Tap **⋮** (top right) → **Trash**. The receipt is listed with "Deleted permanently in 30 days", and the top says "1 receipt · <size>".
6. Tap the receipt in the trash: its pages show (swipe, zoom), a banner says it is in the trash, there is a "Moved to trash …" line, and there is no note button. Rotate the phone. Tap **Restore**: you are back in the trash, "Receipt restored" shows, and the trash says "Trash is empty". Go back: the receipt is in the list with its note.
7. Move two receipts to the trash. In the trash, tap **Restore** on one row: it disappears from the trash and is back in the list.
8. Note Settings → Apps → Receipt Vault → Storage → user data. Open the other receipt in the trash, tap **Delete permanently**, rotate the phone (the question is still there), tap **Cancel**: nothing changes. Tap **Delete permanently** again and confirm: you are back in the trash and it is gone. The user data size has dropped (it may take a moment to refresh).
9. Move two receipts to the trash and tap **Empty trash**: the question says "All 2 receipts …"; confirm. The trash says "Trash is empty". Swipe the app away and reopen it: they stay gone; everything else is there.
10. Switch to **dark mode** and look at the list with the ⋮ menu open, the trash (with receipts and empty), a receipt in the trash, and both questions: readable, nothing clipped.
11. Optional: Developer options → **"Don't keep activities"** on. Open the trash, open a receipt there, tap Delete permanently, switch to another app and back: the question is still there. Tap Cancel and turn the option off.
12. Optional, **only if the trash holds nothing you want to keep** (it changes the phone's clock): move one test receipt to the trash. Settings → System → Date & time: turn off automatic time and set the date 31 days ahead. Swipe Receipt Vault away and open it: the test receipt is gone from the trash; nothing else changed. Turn automatic time back on. Do not scan or import while the date is wrong.

**Smoke test:**

13. Scan one receipt: it appears at the top of the list. Open it: its page and "Scanned …" show. Go back.

**PR note:** the safety copy (and what happens when it cannot be made), a failed migration, the 30-day boundary and its races with restores, and interrupted permanent deletes are covered by tests only (section 10); they cannot be triggered on the phone in a controlled way. The safety copy itself is not visible on the phone.

---

## 12. Decisions

### Questions for the owner (recommendation in bold)

- **Q1. Move to trash right away, or ask first?** **Recommendation: right away, with an "Undo" message for about 10 seconds.** The receipt stays restorable from the trash for 30 days anyway, so a question would only slow down every delete. Alternative: keep a question ("Move to trash? You can restore it from the trash for 30 days."); the trash-can then opens that question, and there is no Undo message.
- **Q2. Should ④'s backups include receipts that are in the trash?** **Recommendation: yes.** They are exported with their trash date and go back into the trash when the backup is restored; ones whose 30 days are already over are not restored (section 7). Alternative: leave the trash out of backups; then a receipt deleted shortly before a backup cannot be brought back after restoring that backup. ④'s plan confirms the details.

### Owner decisions (applied in this plan)

- ③c comes right after ③a, before ④. Receipts in the trash are deleted permanently and automatically 30 days after they were moved there, plus manual "Delete permanently" and "Empty trash".
- `updated_at` comes with the first schema upgrade, backfilled from `added_at` (from ③).
- Only whole receipts are deleted (from ③); there are no single pages in the trash.

### Coordinator decisions (recorded in `docs/DECISIONS.md` by the step-③c PR)

- The trash is a nullable `deleted_at` column; a trashed receipt's rows and files stay where they are, and moving into or out of the trash changes one column. No `trash/` directory.
- Hard constraint 6 applies to permanent deletion: files are deleted when a receipt leaves the trash permanently, not when it enters it.
- `updated_at` records the user's content edits (the note now, manual values from ⑥); moving to the trash and restoring do not change it.
- Move to trash and restore are single conditional updates without `storageMutex`. Permanent deletes run per receipt under `storageMutex` through ③'s marker path, with the row deleted only if it is still in the trash with the `deleted_at` the decision was based on. `deleteById` is removed, so no query can delete a receipt outside the trash.
- The 30-day purge runs once per process start, after READY and after `finishPendingDeletes()`, with UTC times and no WorkManager; a clock set forward can purge trashed receipts early (accepted). **Amend the "no automatic sweep" entry:** the purge is the second, and only other, automatic deletion; it deletes only receipts whose row says they have been in the trash for at least 30 days.
- The safety copy runs in the database's open helper before the first open of each process; a copy is made whenever the file exists and its version is not known to be current or newer; it copies the main file, WAL and rollback journal (not `-shm`) while no connection is open, verifies them by SHA-256 and by reopening, and completes by an atomic rename; copies are numbered, the newest 3 are kept, and they are never exported. **If a required copy fails, the database is not opened** (`BACKUP_FAILED`, with its own screen); there is no in-app recovery from a copy.
- **Amend the file-layout entry:** `filesDir/db-backups/<NNNN>-v<from>-to-v<to>/` holds the pre-upgrade copies.
- **Amend the power-loss entry:** it now applies to permanent deletes; a row that comes back appears in the trash.
- One receipt screen with two modes (from the list, from the trash); it closes on what Room reports, and Room's report drives the "Moved to trash" and "Receipt restored" messages. The trash is reached through a ⋮ menu on the list.

### Notes for later steps (added to `docs/ROADMAP.md` by the step-③c PR)

- ④: the export/restore rules for trashed receipts in section 7 (as answered in Q2); `updated_at` and `deleted_at` are exported; `pending-deletes/` and `db-backups/` are never exported; restore takes `storageMutex`; the round-trip test includes trashed receipts.
- ④b: the trash screen and the trashed receipt screen get the common design; when the list is empty but the trash is not, the empty state could mention the trash; placement of the ⋮ menu.
- ⑤: trashed receipts are not OCR'd; restoring one queues it if needed; OCR jobs tolerate a receipt deleted permanently meanwhile; ⑤'s upgrade is v2 → v3 and reuses the safety copy.
- ⑥: like ⑤; manual corrections set `updated_at`.
- ⑦: search excludes trashed receipts.

### Docs updated by the step-③c PR

- `docs/plans/step-3c-trash.md` (this plan).
- `docs/ROADMAP.md`: the notes for later steps above; at the end, tick ③c.
- `docs/DECISIONS.md`: the coordinator decisions above, including the three amended entries, and the answers to Q1 and Q2.
- Last commit before merging: tick ③c and update the CLAUDE.md status line.

---

## 13. Risks

- **R1 The first real migration on the owner's phone.** Mitigations: `ADD COLUMN` only, in one transaction that is rolled back on any failure; a migration test with realistic rows checking every value; a real start-path test from a v1 file whose latest rows are only in the WAL; the safety copy first; explicit before-and-after checks in the phone test (section 11).
- **R2 The safety copy blocks the app** (storage full, or a bug in the copy code). Nothing is lost; the dedicated screen says what to do; the next start tries again; a bug is fixed by a new build. Every failure branch, and the success path on a realistic file, is tested.
- **R3 An older build installed after this one.** Once this build has upgraded the database to v2, a build without ③c (for example a CI APK from another branch with a higher run number) cannot open it and shows the database-error screen (Room has no downgrade path). Nothing is lost; installing this build or a newer one fixes it. The phone test says to install only builds from this PR or from `main` after the merge.
- **R4 Clock set forward.** The purge can delete trashed receipts early; only receipts already in the trash are affected (section 5.3). Clock set back: they are kept longer.
- **R5 App not opened for months.** At the next start every receipt whose 30 days are over is deleted before the trash can be looked at. This is the rule; the trash screen states it.
- **R6 Power loss right after a permanent delete.** The row can come back in the trash without its files (③'s accepted edge case); Delete permanently again, or the purge, finishes it.
- **R7 v2 is frozen once installed.** A mistake in the new columns found after the owner installed the build needs v3 and a migration. Mitigation: the plan review and the code review settle the columns before the PR is opened.
- **R8 Room's schema check of the default value.** If the entity did not declare `defaultValue = "0"`, a migrated table and a fresh v2 table could differ; the entity declares it, and `runMigrationsAndValidate` proves both shapes match.
- **R9 The open-helper wrapper must see every way Room opens the file.** Both getters are wrapped, and a test with a DAO call as the very first access proves the copy comes first. Fallback, if Room 2.8 turns out to open the file some other way: run the check and the copy in the callback's `onConfigure` (before Room reads the version), when the connection is open but idle and no transaction has started; the same tests apply.
- **R10 A hot rollback journal on a low-memory phone.** A read-only connection cannot roll it back, so the version check may fail. That case is "version unknown": the main file and the journal are copied, and Room then opens and rolls back as usual.
- **R11 The Undo message can be missed** (about 10 seconds). The trash is the fallback for 30 days.
- **R12 Storage computation.** The trash screen walks the trashed receipts' directories whenever the list changes; negligible for a personal trash.
- **R13 Existing tests change.** Helpers that built a v1 database through `ReceiptDatabase.build` now get v2, and the "newer build" case must use version 3 (section 10). Expected, and each change is listed.

---

## 14. Subagents

- **Implementation:** opus, **xhigh** (data safety: the first migration on the owner's phone, the safety copy that gates every start, and an automatic, irreversible delete). Suggested order of commits, each with its tests green: (1) the shared non-symlink-following delete helper, the safety copy and `BACKUP_FAILED`; (2) schema v2, `MIGRATION_1_2`, `2.json`, the pinned hash and the migration tests; (3) the DAO and repository trash operations and the conditional permanent delete; (4) the purge; (5) navigation and screens, strings, screenshots.
- **Code review:** opus, **high** (CLAUDE.md: never below opus, high for review or data safety). It receives `git diff main`, CLAUDE.md, `docs/ROADMAP.md`, `docs/DECISIONS.md`, `docs/DEV-ENV.md`, this plan and the ③ plan (whose delete design this step changes).
- **Plan review (before the owner approves):** an opus, high review of this plan, and **one Fable review is recommended** (CLAUDE.md allows Fable for reviewing data-safety plans). This plan is where three irreversible-risk mechanisms meet for the first time: the first migration of the owner's real database, a safety copy that can block every start, and an automatic permanent delete. A flaw found in the plan costs a paragraph; the same flaw found after the owner installed v2 costs a v3 migration or worse. The code review itself stays opus, high, per the table.
