# Step ③c "Trash": plan

Done; superseded where `docs/DECISIONS.md` says otherwise.

**Status: approved by the owner (2026-11-28)**, including owner-acceptance items A1 and A2 (section 12), the CLAUDE.md changes in section 15, and the ⋮-menu placement of ④'s export and restore.

Revised after an independent plan review (backup retention, no automatic deletion right after an upgrade, the backup-failed screen, clock handling, the phone test and smaller clarifications) and after the owner answered the two questions: moving to the trash asks first and has no Undo (Q1), and ④'s backups include the trash (Q2). A final review pass before approval added: no automatic deletion at all (neither finishing interrupted deletes nor the purge) in the start that needed a pre-upgrade copy; which files the "identical to the newest copy" comparison considers; the trash-time floor's effect on a restore and a second move to the trash; the floor after a clock that was ahead; the silent degraded mode of a version check that always fails (R10); and the order of checks in the v1 fixture test.

- Branch: `feat/3c-trash`, started from `main` after step ③a was merged. This file is committed as `docs/plans/step-3c-trash.md` on that branch.
- Builds on step ② (schema v1, `ReceiptFiles`, `DatabaseStatus`, the open-helper factory that never deletes a corrupt database), step ③ (receipt screen, Navigation 3, `storageMutex`, the delete with markers in `filesDir/pending-deletes/`, the non-symlink-following delete, `finishPendingDeletes()`) and step ③a (two-phase save, the sealed `HomeMessage`, scrolling to a saved receipt).
- **This step brings the first schema upgrade (v1 → v2), the first migration that runs on the owner's phone, and the app's first automatic deletion of receipts.** Implementation subagent: opus, xhigh. Review subagent: opus, high. See section 14, including the plan review.
- Acceptance criteria: `docs/ROADMAP.md`, step ③c.
- No new library: WorkManager is not added (section 5.1). Only platform APIs are new (`android.database.sqlite` for the read-only version check, `android.text.format.Formatter` for the storage amount on the backup-failed screen).
- minSdk is 30 (Android 11, SQLite 3.28), so the migration uses only `ADD COLUMN` (hard constraint 8).

---

## 1. What the owner will see on the phone

1. **After installing the new build over the old one**, nothing looks different: the same receipts, in the same order, with their pages, notes and dates. On its first start the app makes a safety copy of its database and then upgrades it (section 3). This happens once and takes a moment at most.
2. **Receipt screen:** the trash-can button now means **"Move to trash"**. It asks first (owner decision, Q1): "Move to trash? You can restore this receipt from the trash for 30 days. After that it is deleted permanently." with **Cancel** / **Move to trash**. After confirming, the receipt screen closes, the receipt is gone from the list, and a short message "Moved to trash" shows at the bottom (no Undo button; the trash is the way back). Nothing is deleted from the phone's storage yet.
3. **Home list:** the top bar gets a **⋮** ("More options") button next to "Import", with one item, **"Trash"**. ④ adds export and restore to the same menu.
4. **Trash screen** (⋮ → Trash):
   - Top bar: back arrow, the title "Trash", and **"Empty trash"** (hidden while the trash is empty).
   - At the top, a short explanation: "Receipts in the trash are deleted permanently 30 days after they were moved here." Below it, the count, such as "3 receipts". (How much storage the app uses is shown by ④, see its inputs.)
   - One row per receipt, most recently moved to the trash first: thumbnail, the receipt's date (as in the list), the page count, the note's first line, and **"Deleted permanently in 12 days"** ("… in 1 day"; "Deleted permanently soon" once its 30 days are over and the app has not been restarted since).
   - A **"Restore"** button at the end of each row puts the receipt back in the list at once; a message says "Receipt restored".
   - When empty: "Trash is empty" and "Receipts you delete stay here for 30 days. You can restore them until then."
5. **A receipt in the trash** (tap its row): the same page viewer (swipe, pinch and double-tap zoom), a banner "In the trash · Deleted permanently in 12 days", its time lines plus "Moved to trash 27 Nov 2026, 14:03", and its note, read only (no "Add note" or "Edit note" in the trash). Two buttons:
   - **"Restore"**: back to the trash screen, which says "Receipt restored".
   - **"Delete permanently"**: asks first (item 6).
6. **Delete permanently** asks "Delete permanently? This receipt and its 3 pages will be removed from this phone. This cannot be undone." with **Cancel** / **Delete permanently**. Afterwards you are back in the trash, the receipt is gone, and its image files are deleted from the phone's storage.
7. **Empty trash** asks "Empty trash? All 5 receipts in the trash will be removed from this phone. This cannot be undone." with **Cancel** / **Empty trash**. Afterwards the trash says "Trash is empty".
8. **A receipt stays in the trash for at least 30 days**, and is deleted permanently by itself the next time the app starts after that (section 5). Until then it can be restored, however long the app goes unopened.
9. All three questions (move to trash, delete permanently, empty trash) survive rotating the phone and Android closing the app in the background.
10. When something fails, a short message says so and nothing changes: "Could not move the receipt to the trash", "Could not restore the receipt", "Could not delete the receipt", "Could not delete 2 receipts. Try again." If Restore finds the receipt already deleted permanently (for example by the 30-day rule), the message is "This receipt was already deleted permanently".
11. **If the safety copy cannot be made** (normally only when the phone's storage is completely full), the app does not upgrade its database. It shows a full screen instead (section 3.5): "Receipt Vault could not update safely. … Your receipts are safe. … Do not uninstall the app …", then either how much storage to free up (when space was the cause, for example "Free up at least 15 MB") or, for any other cause, a short code to report, and a **"Close Receipt Vault"** button. Opening the app again after closing it tries again.
12. **Not in this step:** moving receipts to the trash from the list (swipe or multi-select; batch operations stay an idea), an Undo after moving to the trash (owner decision, Q1), searching the trash, emptying the trash in the background while the app is closed, an in-app way to use the safety copies, single pages in the trash.

No runtime permission is requested.

All user-visible text lives in `strings.xml` (counts and days use `<plurals>`, section 9). The wording above is a proposal and may be polished in review. The new icons `ic_more_vert` and `ic_restore` are vector drawables in `res/drawable/`; no icon library is added.

---

## 2. Data model: schema version 2

### 2.1 Two new columns on `receipts`

| Column | Type | Null | Existing rows after the upgrade | Meaning |
|---|---|---|---|---|
| `updated_at` | INTEGER, `DEFAULT 0` | no | `= added_at` | Epoch milliseconds (UTC) of the last change the user made to the receipt's own content: `added_at` when the receipt is saved, then the time of every note save (from ⑥ also every manual correction). Moving to the trash and restoring do not change it; `deleted_at` records those. Nothing shows it yet; ④ exports it. Deferred from ③ (owner decision). |
| `deleted_at` | INTEGER | yes | NULL | Epoch milliseconds (UTC) when the receipt was moved to the trash (never earlier than the latest time already recorded, section 5.3); NULL means it is not in the trash. The receipt is deleted permanently once `deleted_at` is at least 30 days in the past (section 5). |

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

- Only `ADD COLUMN` (hard constraint 8; supported by SQLite 3.28). No table rebuild, so there is no foreign-key handling, `receipt_pages` is not touched, and `sqlite_sequence` (where `AUTOINCREMENT` keeps the highest id ever used) is unchanged.
- Room runs the migration inside the open's transaction and then validates the whole schema against v2 in the same transaction. If any statement or the validation fails, everything is rolled back: the file stays at v1 with all its rows (and its pre-upgrade copy, section 3), and the database-error screen is shown. The database is never half-migrated. Both failure kinds are tested (section 10).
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
| `moveToTrash(id, now): Int` (new) | `UPDATE receipts SET deleted_at = MAX(:now, (SELECT MAX(MAX(added_at, updated_at, IFNULL(deleted_at, 0))) FROM receipts)) WHERE id = :id AND deleted_at IS NULL`: the trash time never lies before the latest time already recorded in the table (section 5.3). |
| `restoreFromTrash(id): Int` (new) | `UPDATE receipts SET deleted_at = NULL WHERE id = :id AND deleted_at IS NOT NULL` |
| `deleteIfTrashedAt(id, deletedAt): Int` (new) | `DELETE FROM receipts WHERE id = :id AND deleted_at = :deletedAt` (page rows cascade). **Replaces `deleteById`, which is removed:** no query in the app can delete a receipt that is not in the trash. |
| `observeTrash(): Flow<List<TrashListItem>>` (new) | The list query's columns plus `deleted_at`, `WHERE r.deleted_at IS NOT NULL ORDER BY r.deleted_at DESC, r.id DESC`. |
| `findTrashedUpTo(cutoff): List<TrashedRef>` (new) | `SELECT id, deleted_at FROM receipts WHERE deleted_at IS NOT NULL AND deleted_at <= :cutoff ORDER BY deleted_at, id` |
| `findById`, `countByUuid`, `observeReceiptWithPages` | Unchanged; the entity now carries both new columns. |

Receipt ids are `AUTOINCREMENT`, so SQLite never reuses an id, also across the upgrade (tested, section 10): a stale id (in saved state or in a list the user saw) can never point at a different receipt.

---

## 3. The safety copy before the upgrade (`filesDir/db-backups/`)

Hard constraint 8: "Before Room upgrades the database, the database files are copied to `filesDir/db-backups/`. This must exist before the first schema version bump." This step builds it.

### 3.1 Where it runs: inside the database's open helper

The check and the copy run in `ReceiptDatabase`'s own open-helper factory (the one that already keeps corrupt files, ②). The helper handed to Room is wrapped: its **first** `writableDatabase` or `readableDatabase` call in the process runs the pre-open check and, when needed, the copy, under a lock, **before** the framework opens the file and Room migrates it. Later calls go straight through.

Room 2.8.5's bytecode was checked in the plan review: with a custom `SupportSQLiteOpenHelper.Factory`, every open Room makes goes through that factory's helper and its two getters, so wrapping them intercepts every open. No fallback is planned; any other way of hooking the copy (for example inside an open callback) would need its own review.

Why there and not only in `AppContainer.openDatabase()`: every database access, whoever makes it first, goes through this helper. A scan result delivered right after a process restart can reach `insertReceiptWithPages` while `openDatabase()` is still starting (the save path checks only for FAILED, not for OPENING), and in ⑤ a WorkManager job may be the first to touch the database. With the check in the helper, **no code path can upgrade the database without the copy** (tested: a DAO call as the very first access still makes the copy before the migration).

**How the outcome reaches the app.** The wrapper reports to `AppContainer` through two hooks passed to `ReceiptDatabase.build`, like the existing `onCorruption`:

- **`onBackupFailed(failure)`** is called **before** the open throws `DatabaseBackupFailedException`, on whichever thread made the access. `AppContainer` stores the failure (its reason, for the screen in 3.5) and sets `DatabaseStatus.BACKUP_FAILED`. So whoever touches the database first, `openDatabase()` or a save committing while the status is still OPENING, the status is already BACKUP_FAILED by the time the exception reaches that caller, and the caller's own failure handling sees `isDatabaseFailed()` as true: the save keeps its committed directory without a cleanup query ("leak rather than lose", ②), and `openDatabase()`'s `OPENING → FAILED` step does nothing because the status is no longer OPENING. Relying on the hook, not on the exception type, also means it does not matter whether Room wraps the exception on its way out.
- **`copyRequired`**: the wrapper records whether this process's check required a copy (3.2), whether a new copy was made or the newest one was found identical (3.4, step 3). `AppContainer` reads it after a successful open and then skips both automatic deletions in this process, finishing interrupted deletes and the purge (5.1).

The wrapper remembers a failed copy for the rest of the process: every later open throws the same exception (and reports the same failure again) without trying again, so the outcome within one process is fixed. Only a new process tries again, which is why the backup-failed screen has a button that ends the process (3.5).

### 3.2 When a copy is required

| Database file (as read by the pre-open check) | Copy? | Then |
|---|---|---|
| Does not exist (fresh install) | No | Room creates v2. |
| `user_version` = 2 (already upgraded) | No | Normal open. Almost every start. |
| `user_version` > 2 (a newer build was installed earlier) | No | Room refuses (no downgrade path); the database-error screen is shown; the file is untouched (as today). |
| `user_version` < 2 (1, or 0 for a file Room never finished creating) | **Yes** | Upgrade. |
| The version cannot be read (the check's read-only open fails, for example on a corrupt file) | **Yes** (byte check only, 3.4) | Room tries to open it; a corrupt file shows the database-error screen and is kept (②), now with a copy beside it. |

In one line: **a copy is required whenever the file exists and its version is not known to be current or newer.** A required copy is skipped only when the newest complete copy already holds exactly the same bytes (3.4, step 3).

### 3.3 Reading the version without touching the file

- `SQLiteDatabase.openDatabase(path, null, OPEN_READONLY, errorHandler)` on Room's file (`context.getDatabasePath(name)`), with an `errorHandler` that only logs. **Never the platform's default handler**: it deletes the database file when SQLite reports corruption.
- It reads `PRAGMA user_version` and, when a copy will be made of a version-1 file, the number of rows in `receipts` and in `receipt_pages` (used to verify the copy), then closes.
- A read-only connection also reads the write-ahead log (WAL), so the version and the counts are current even when the latest changes were never checkpointed into the main file. That is common on phones, where the app's process is killed rather than closed. The version field in the file header is therefore not used.
- A read-only connection cannot change the main file or the content of the WAL. On a WAL database it may **create** an empty `-wal` file and the `-shm` index next to the main file when they are missing, because SQLite needs them to read a WAL database. Neither holds data (SQLite rebuilds `-shm` from the WAL anyway). Tests therefore compare the main file byte for byte and check that the WAL's content is unchanged (a WAL that existed is byte-identical; one that did not exist is absent or empty); `-shm` is never compared. `DatabaseOpenFailureTest` (a newer and a corrupt database) keeps guarding this.

### 3.4 Making the copy

1. **Number:** `NNNN` is one more than the highest number already in `db-backups/` (complete or partial), taken before anything is deleted, so a number is never reused. It is not a clock reading, so the names sort in creation order even when the phone's clock is wrong.
2. **Leftovers:** every `db-backups/*.partial` directory (left by a process death during an earlier copy) is deleted. Such a copy is incomplete, and the upgrade it was meant to guard never ran.
3. **Unchanged since the newest copy:** the files to copy (step 6) are hashed (SHA-256); a WAL or journal of length 0 counts as absent (it holds nothing and is not copied). The comparison considers, **on both sides**, only the main file plus a WAL or journal that is not empty; a `-shm` file and an empty `-wal` are ignored (the verification open in step 7 can create both inside the copy, and the version check can create both next to the live file, 3.3). If the newest complete copy, of any label, holds exactly the same set of these files with the same hashes (recomputed from the copy's files), no new copy is made and the open continues: that copy already holds these exact bytes and was verified when it was made, so hard constraint 8 is met. The process still counts as one that required a copy (3.1).
4. **Space:** the copy needs the source files' total size plus 10 MB of headroom on `filesDir`'s volume (`usableSpace`). Otherwise it fails (3.5) without writing anything, so the phone is never pushed to zero bytes; the failure records how much is missing (the needed amount minus the usable space), which the screen shows.
5. **Target:** `filesDir/db-backups/<NNNN>-v<from>-to-v<to>.partial/`, for example `0001-v1-to-v2.partial`, with `unknown` as `<from>` when the version could not be read. `v<from>-to-v<to>` is the copy's **label**.
6. **Files:** `receipt_vault.db` and, when they exist and are not empty, `receipt_vault.db-wal` (committed changes not yet in the main file) and `receipt_vault.db-journal` (a rollback journal of an interrupted transaction, used instead of a WAL on some low-memory phones). Not `-shm`: it is an index that SQLite rebuilds from the WAL. Each file is copied, flushed and fsynced, then the directory is fsynced. No connection is open while copying (the check's connection is closed and Room has not opened yet), so the files form a consistent snapshot.
7. **Verify:** each copy's SHA-256 equals its source's (computed in step 3). When the version could be read, the copy is also opened read-only (with the same log-only handler) and must report the same `user_version` and, for version 1, the same receipt and page counts.
8. **Complete:** the `.partial` directory is renamed to its final name (an atomic rename), and `db-backups/` is fsynced. Only now does the open continue to Room.
9. **Prune, within the label only:** of the complete copies with the **same label** as the new one, the newest 3 (by number) are kept and older ones are deleted. A copy with another label is never deleted. A failure while pruning is only logged.

**Why identical copies can never push out good ones.** Before this rule, a file that fails the same way at every start (a corrupt file, or a migration that keeps failing until a fixed build arrives) would have made one copy per start, and after three starts the copies taken before an earlier, successful upgrade would have been pruned, although they are the only record of the values before that upgrade. Two rules prevent it, each covering what the other cannot:

- **Unchanged files are not copied again (step 3).** A corrupt file is never modified (②), so it is copied once and every later start finds it identical. On its own this is not enough: a migration that fails is rolled back, and closing the failed connection can checkpoint the WAL into the main file, so the next start sees different bytes with the same content and makes one more copy.
- **Pruning stays within one label (step 9).** Repeated copies of a stuck upgrade share its label (for example `v2-to-v3`) and can only replace each other; they all hold the same state, because nothing can write to a database that cannot be opened. The copy taken before an earlier upgrade (`v1-to-v2`) has a different label and is never touched.

Disk use stays small: at most 3 copies per label, with a handful of labels over the app's life (one per schema upgrade, plus `unknown-to-v<N>` in rare cases), each kilobytes to a few megabytes.

The copy itself only reads the files in `databases/`: it never writes, renames or deletes anything there (the version check may create an empty `-wal` and `-shm`, 3.3). Deleting directories in `db-backups/` uses the app's one non-symlink-following delete: that walk moves out of `ReceiptFiles` into a small shared helper used by both, so the app still has exactly one recursive delete.

### 3.5 If the copy fails, the database is not opened

**Decision: no copy, no upgrade.** When a copy is required (3.2) and any step of 3.4 fails, the wrapper reports the failure (3.1), the open throws `DatabaseBackupFailedException`, the status becomes the new `DatabaseStatus.BACKUP_FAILED`, and a dedicated full screen is shown. The failure carries a reason:

| Reason | When | Shown |
|---|---|---|
| `NO_SPACE` (with the amount missing) | Step 4: not enough usable space | How much to free up |
| `copy-io` | An I/O error while hashing, copying, syncing or renaming | The code |
| `copy-hash` | A copy's SHA-256 differs from its source's | The code |
| `copy-check` | The reopened copy reports a different version or count | The code |
| `copy-other` | Anything else | The code |

The screen, in two variants:

> **Receipt Vault could not update safely**
>
> Before updating its database, Receipt Vault makes a safety copy of it. The copy could not be made, so nothing was changed. Your receipts are safe.
>
> Do not uninstall the app: uninstalling deletes all receipts.
>
> *Not enough space:* There is not enough free storage for the copy. Free up at least 15 MB, then close Receipt Vault and open it again.
>
> *Any other cause:* Close Receipt Vault and open it again. If this keeps happening, keep the app installed and report the problem with this code: copy-io
>
> **[Close Receipt Vault]**

- The amount is the missing amount from step 4, rounded up and formatted with `Formatter.formatShortFileSize` ("15 MB" is an example). The other variant gives no storage advice, because storage was not the cause.
- **"Close Receipt Vault"** finishes the task (`finishAndRemoveTask()`) and then ends the app's process. The failure is fixed for the life of the process (3.1), and Home or Back would leave the process running in the background, so reopening from the launcher would show the same screen without trying again; "close and open again" in the text would be misread as exactly that. Ending the process is safe here: the database was never opened, every write path refuses while the status is BACKUP_FAILED, and the only work that can still be running, a save copying into `staging/`, is wiped at the next start as always (②); a scan's output in `cacheDir` is kept.

Why block instead of opening the database anyway:

- Hard constraint 8 requires the copy *before* Room upgrades. Upgrading without it breaks the rule exactly when the copy matters: a faulty migration could then not be undone.
- Blocking loses nothing. The v1 file is untouched, every receipt is still there, and the next start tries again. The usual cause, a full phone, is fixed by the user; anything else by a fixed build, which is the same advice the database-error screen already gives.
- The copy is small (the database holds no images: kilobytes to a few megabytes), so a failure is rare.
- When no upgrade is pending (almost every start), no copy is required and nothing can block.

`BACKUP_FAILED` is treated like `FAILED` by every write path: `isDatabaseFailed()` returns true for both, so it stays the single check. **BACKUP_FAILED is final for the process:** it is set only from OPENING (an open that passed the check never reports it), `markDatabaseFailed()` does nothing while the status is BACKUP_FAILED (it moves only OPENING or READY to FAILED), and nothing moves it back. A "Try again" button inside the same process was considered and left out: it would add a re-open path to the start-up state machine for a rare case that "Close" plus a new start already covers.

### 3.6 Retention, export and recovery

- **The newest 3 copies of each label are kept** (3.4, step 9). Each schema upgrade adds one (③c now, later ⑤, ⑥ and ⑦).
- **Older copies can hold data the live database does not:** the state before an earlier upgrade, which is the only record of the original values if that migration is ever found to have damaged them, and rows deleted permanently since. That is why a copy is never pruned because of copies with another label, and why an unchanged file is not copied again (3.4).
- **Copies hold only the database, never image files.** A receipt whose files were deleted (deleted permanently, or by the 30-day rule) cannot be brought back from a copy; this is why no automatic deletion (neither finishing interrupted deletes nor the purge) runs in the process that upgraded the database (5.1).
- **Never exported** (④ exports only Room data and images), never shown in the app, and excluded from cloud backup like all of `filesDir` (hard constraint 7).
- **Recovery is not an app feature in this step.** If a faulty migration were ever discovered after it ran, a fix build can open a copy (it is a plain SQLite database at the old version). CI APKs are debuggable builds, so a developer could also read a copy with `adb shell run-as`. Building an in-app restore now would be code for a case that should never happen.

### 3.7 Start-up order

```
AppContainer created: filesDir/staging/ wiped (unchanged)
openDatabase(), in the background:
  1. database.openHelper.writableDatabase
       wrapper: pre-open check → copy if required (3.2–3.4) → the framework opens the file
       Room: MIGRATION_1_2 in one transaction, then schema validation
  2. status READY (or FAILED / BACKUP_FAILED, and nothing below runs)
  3. finishPendingDeletes()   (③, unchanged), skipped when this process's open required a copy (5.1)
  4. purgeExpiredTrash()      (new, section 5), skipped when this process's open required a copy (5.1)
```

---

## 4. Moving to the trash, restoring, deleting permanently

### 4.1 Principle

A receipt in the trash is an ordinary receipt with `deleted_at` set. Its row, its page rows and its files stay exactly where they are (`filesDir/receipts/<uuid>/`). Moving a receipt into or out of the trash changes one column, never a file. Files are deleted only when a receipt leaves the trash permanently, through ③'s delete path (marker → status re-check → row → status re-check → directory → marker).

This is how hard constraint 6 ("Deleting a receipt also deletes its image files") is read from now on: deleting a receipt means deleting it permanently; moving it to the trash is not deleting it. Section 15 proposes the matching CLAUDE.md wording.

Alternative rejected: a separate `filesDir/trash/` directory. Moving files and a row is a two-step change with crash windows that would need its own markers, and ④'s archive would have to handle two layouts. A column update is atomic.

### 4.2 Move to trash and restore: one-column updates

| Operation | Repository | SQL | Lock |
|---|---|---|---|
| Move to trash | `moveToTrash(id): Boolean` | `UPDATE … SET deleted_at = max(:now, latest recorded time) WHERE id = :id AND deleted_at IS NULL` (2.5, 5.3) | none |
| Restore | `restoreFromTrash(id): RestoreResult` | `UPDATE … SET deleted_at = NULL WHERE id = :id AND deleted_at IS NOT NULL` | none |

- Both refuse with `DatabaseFailedException` while the status is FAILED or BACKUP_FAILED; nothing is written.
- `moveToTrash` returns whether a row changed. `false` means "already in the trash, or gone", which is not an error: the screen closes through what Room reports (6.3).
- `restoreFromTrash` returns `RESTORED` when a row changed. When none did, it queries `findById(id)` and returns `ALREADY_RESTORED` (the row exists outside the trash; shown like a success) or `GONE` (no row: it was deleted permanently meanwhile; shown as "This receipt was already deleted permanently", 6.4). A failing query rethrows (shown as "Could not restore the receipt").
- Neither takes `storageMutex`: like note writes, they change one column and no files, and must never wait behind a save. Their safety against permanent deletes does not come from the lock but from the compare-and-delete in 4.3.
- `:now` is the injected `Clock`'s current instant (UTC epoch milliseconds).
- Each write is one SQL statement, so a process death leaves the receipt either fully in or fully out of the trash.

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

**The trash-time floor and a second move to the trash.** Because `moveToTrash` never sets `deleted_at` below the latest time already recorded (5.3), a receipt that is restored and moved to the trash again can get the same `deleted_at` as before when the floor dominates (for example when the clock has not moved past another receipt's `deleted_at`). A target taken before the restore then matches again, so a "Delete permanently" or "Empty trash" decided on the earlier state would delete it. This is accepted: the receipt is back in the trash with exactly the time the user saw. It cannot affect the purge, because expiry depends only on `deleted_at`, and the same `deleted_at` is expired or not either way. Tests of "moved to the trash again with a new time" therefore advance the clock past the floor.

What this guarantees:

- **Only a receipt that is still in the trash, exactly as it was when the decision was made, is ever deleted.** A restore that wins the race always keeps the receipt with all its files. A delete that wins makes the restore return `GONE`; the user sees the receipt gone, as after any delete.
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
| During a move to the trash or a restore | One statement: one state or the other, never half. A "Moved to trash" or "Receipt restored" message not yet seen is lost; the receipt is wherever the database says. |
| During a permanent delete | ③'s crash table applies to each receipt (its marker finishes it). With "Empty trash" or the purge, receipts already finished are gone, the one in progress is finished by its marker, and the rest stay in the trash (emptied again by the user, or purged at a later start once due). |
| Power loss right after a permanent delete | ③'s accepted edge case: SQLite's write-ahead log can bring the row back without its files. It comes back **in the trash** (the row was trashed), with "This page can't be shown" pages. "Delete permanently" again, or the purge, finishes it (a missing directory counts as already gone). |
| Power loss right after a move to the trash | The move can be rolled back: the receipt is back in the list. Harmless. |
| Power loss right after a restore | The restore can be rolled back: the receipt is back **in the trash** with its original `deleted_at` and all its files. If its 30 days are already over, the purge deletes it at the next start. **Accepted:** the same class as ③'s power-loss edge case (a committed change lost to a sudden power cut in the seconds after it), and only a receipt the user had moved to the trash is affected. |

---

## 5. Automatic deletion after 30 days

### 5.1 When it runs: at app start, not in the background

`purgeExpiredTrash()` runs once per process start, in the start-up job, **after** the status is READY and **after** `finishPendingDeletes()` (section 3.7). It never runs while the status is OPENING, FAILED or BACKUP_FAILED.

**Not in the process that upgraded the database.** When this process's open required a pre-upgrade copy (`copyRequired`, 3.1), the purge **and** finishing interrupted deletes (`finishPendingDeletes()`) are both skipped and run at the next start, so the start that upgrades the database deletes nothing automatically. The copies in `db-backups/` hold the database but no image files (3.6). If a migration, now or in ⑤–⑦, ever damaged `deleted_at` (for example set old times on receipts that were not in the trash), a purge in the same start would delete their image files, and no copy could bring them back. Skipping both means the first start with a new build never deletes anything automatically: the damage is visible in that start (receipts missing from the list, or unexpectedly in the trash, which the phone test checks, section 11, step 2) while the database can still be recovered from its copy and every file still exists. The cost is a delay of one start, also in the rare case where the copy was required only because the version could not be read (3.2; see R10 for a version check that fails at every start). Every later migration test also asserts that `deleted_at` is unchanged for every row (section 12, notes for later steps).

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
- **Clock behind when a receipt is moved to the trash** (the more common error: for example a phone whose clock was reset after its battery ran flat and that has not received the network time yet, or a date set by hand). `now` then lies in the past, so the receipt would look older than it is, and once the clock is corrected the purge could delete it at the next start, after almost no time in the trash. **Mitigation:** `moveToTrash` sets `deleted_at` to the later of `now` and the latest time the table already records (the newest `added_at`, `updated_at` or `deleted_at` of any receipt), in the same statement (2.5). Every saved receipt, every note save and every earlier move to the trash marks a moment the clock had already reached, so a trash time before it is certainly wrong. This is better than using only the newest `added_at`, because note edits and earlier moves are often more recent; it needs no new state (no preference, no second write), cannot race (one statement), and only ever moves `deleted_at` later, which keeps a receipt longer, never shorter.
- **Residual risk (owner acceptance A1, section 12):** when the clock is behind and nothing newer is recorded, the floor is the last recorded time, not the real time. The receipt then stays in the trash for 30 days counted from that last recorded time: for example, if the last receipt was saved 20 days ago and the clock is wrong when a receipt is moved to the trash, it is deleted about 10 days after the clock is corrected, not 30. A receipt saved and moved to the trash while the clock was behind, with nothing newer recorded, can be deleted at the first start after the correction. Only receipts the user moved to the trash are ever affected.
- **Clock ahead when a receipt is moved to the trash** (a wrong future date): `deleted_at` lies in the future, so the receipt is kept longer (its 30 days count from that time), and the screen shows at most 30 days left. Through the floor, later moves are kept longer too. The floor also rises when a receipt is saved or a note is edited while the clock is ahead (their `added_at` or `updated_at` lies in the future), so receipts moved to the trash after the clock is corrected are kept longer as well. Safe direction.
- **Clock ahead when the app starts** (a wrong future date at purge time): the purge can delete trashed receipts early. Only receipts the user already moved to the trash are affected, never others. Accepted and documented (risk R4): phones set their clock automatically, and a wrong future date cannot be told apart reliably from a long time without opening the app.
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
- The "Moved to trash" message is a new fixed `HomeMessage.MovedToTrash`, shown as a snackbar like the other home messages, **without an action** (owner decision, Q1: no Undo; the trash is the way back).
- Trashed receipts are not in the list. The empty state stays "No receipts yet" (④b reworks empty states; see the notes for ④b in section 12).

### 6.3 One receipt screen, two modes

`ReceiptDetailViewModel` gets a `mode`: `ACTIVE` when opened through `ReceiptDetailKey` (from the list), `TRASHED` when opened through `TrashedReceiptKey` (from the trash). Its content mapping is the one place that decides:

| Room reports | Mode `ACTIVE` | Mode `TRASHED` |
|---|---|---|
| No row | `Closed(Gone)`: close | `Closed(Gone)`: close |
| A row with `deleted_at` NULL | `Loaded` | `Closed(Restored)`: close; the trash screen shows "Receipt restored" |
| A row with `deleted_at` set | `Closed(MovedToTrash)`: close; the list shows "Moved to trash" | `Loaded`, with its trash information |

- ③'s rule carries over: the screen closes only on what Room successfully reports, never on the initial `Loading` state or on a query failure (a failure still marks the database FAILED).
- **Room drives the "Moved to trash" and "Receipt restored" messages, not the write's result.** The screen may close (and its view model be cleared) before the write returns, and after process death a restored back stack whose receipt changed state still tells the user what happened. The route calls `onMovedToTrash()` or `onRestored()` once, and closes the screen. `AppContent` forwards `onMovedToTrash` to the activity-scoped `HomeViewModel`, and turns `onRestored` into a one-shot "restored" notice that it holds in saveable state and that the trash screen shows (and clears) once it is on top again. A test proves that each move produces exactly one message, also with a rotation right after the move.

**Active mode** is unchanged from ③ and ③a, except:

- The trash-can button's description is "Move to trash". Tapping it opens the **move-to-trash question** (owner decision, Q1), which replaces ③'s delete question: its open state is kept in the `SavedStateHandle` under `move_to_trash_dialog_open` (replacing ③'s `delete_dialog_open`), so it survives rotation and process death. **Cancel** closes it; **Move to trash** closes it, disables the button and calls `moveToTrash(id)` in the application scope. On success the screen closes through `Closed(MovedToTrash)`. On failure the message "Could not move the receipt to the trash" is shown and the receipt stays.
- Note editing is unchanged; a note save now also sets `updated_at`.

**Trashed mode.** `ReceiptDetailScreen` (still stateless) gains a nullable `trash: TrashedReceiptInfo(movedAtMillis, daysLeft)`. When it is set:

- The top bar has the back arrow and the title "Receipt", and no trash-can button.
- A banner below the top bar (`secondaryContainer` colors): "In the trash · Deleted permanently in 12 days".
- Below the page: the usual time lines, plus "Moved to trash <date and time>".
- The note, read only: no "Add note" or "Edit note" button.
- Two buttons: **"Restore"** (filled tonal, with `ic_restore`) and **"Delete permanently"** (a text button in the error color).
- **Restore** calls `restoreFromTrash(id)` in the application scope; the screen closes through `Closed(Restored)`. A failure shows "Could not restore the receipt". No separate message is needed for `GONE`: Room then reports no row and the screen closes through `Closed(Gone)`, and the trash no longer lists the receipt. (That can happen only on a back stack restored at start, while the purge runs.)
- "Delete permanently" opens the confirmation; whether it is open is kept in the `SavedStateHandle`. Confirming runs `deletePermanently(listOf(TrashedRef(id, deletedAt)))` in the application scope, with the `deleted_at` the screen showed. On success the screen closes through `Closed(Gone)`. On failure the message "Could not delete the receipt" is shown. If the receipt was restored meanwhile, the delete is skipped and the screen closes through `Closed(Restored)`.
- Pager, zoom and the "This page can't be shown" placeholder work as in ③.

### 6.4 Trash screen

`TrashRoute`, the stateless `TrashScreen`, and an entry-scoped `TrashViewModel` (factory from `AppContainer`, like the receipt screen's).

- `TrashViewModel` observes `observeTrash()` and maps each row with its `daysLeft` (from the container's `Clock`, read at each emission) and its thumbnail file (as the home list does). The header shows the count only; nothing walks the receipts' directories.
- A failing query marks the database FAILED, like the other screens.
- A row's **Restore** runs `restoreFromTrash(id)` in the application scope; the row's button is disabled while it runs. `RESTORED` or `ALREADY_RESTORED`: the snackbar "Receipt restored". `GONE`: "This receipt was already deleted permanently". A failure: "Could not restore the receipt".
- **Empty trash** opens the dialog (its open state is in the `SavedStateHandle`). Confirming runs 4.4 with the rows shown; the action is disabled while it runs.
- The empty state as in section 1, item 4.
- The container exposes its `Clock` (`AppContainer.clock`) for this.

### 6.5 Backup-failed screen

`DatabaseBackupFailedScreen(failure, onClose)` is built like `DatabaseErrorScreen` (warning icon, title, message, "Do not uninstall", next step) plus the **"Close Receipt Vault"** button, and is stateless. `AppContent` shows it for `DatabaseStatus.BACKUP_FAILED`, with the failure the container stored (3.1): the "not enough space" variant with the amount to free, or the other variant with the reason code (3.5). `onClose` reaches `MainActivity`, which calls `finishAndRemoveTask()` and then ends the process through a replaceable function (so a test can check the call without ending its own process). Showing the screen touches no file.

---

## 7. Trashed receipts elsewhere, now and in later steps

| Where | Rule |
|---|---|
| Home list | Not shown (`deleted_at IS NULL`). |
| Scrolling to a saved receipt (③a) | Unaffected: a new receipt is never in the trash. |
| Receipt screen | Active mode for receipts opened from the list, trashed mode for receipts opened from the trash (6.3). |
| Notes | Editable only outside the trash (`updateNote … AND deleted_at IS NULL`); shown read only in the trash. A note save that updates 0 rows closes the dialog, as in ③. |
| `finishPendingDeletes()` | Unchanged (4.3). |
| ④ export / restore | **Owner decision (Q2): ④'s backups include receipts in the trash.** Proposed details, confirmed in ④'s plan: **export** includes trashed receipts with their images, `deleted_at` and `updated_at`, so a backup holds the whole vault, and a receipt deleted by accident shortly before a backup can still be restored from the trash after restoring the backup. **Restore** adds a missing receipt with the archive's `deleted_at`: a trashed one goes back into the trash and keeps its original 30 days. A trashed receipt whose 30 days are already over is not restored, and the result summary counts it separately. Restore never changes the trash state of a receipt that already exists on the phone (local wins). `pending-deletes/` and `db-backups/` are never exported. The round-trip test includes trashed receipts. |
| ⑤ OCR | Receipts in the trash are not queued for OCR; restoring one queues it if its OCR never ran. An OCR job for a receipt that is moved to the trash meanwhile may finish and store its result (the row still exists). A job whose receipt was deleted permanently writes nothing (0 rows) and does not fail because of it. ⑤'s schema upgrade (v2 → v3) reuses section 3, and the purge does not run in the start that upgrades (5.1). Its migration test asserts that `deleted_at` is unchanged for every row, NULL included. |
| ⑥ extraction | Like OCR. Manual corrections set `updated_at`. Its migration test asserts `deleted_at` unchanged, as in ⑤. |
| ⑦ search | Searches only receipts that are not in the trash. Its migration test asserts `deleted_at` unchanged, as in ⑤. |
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
| 6 | Delete removes the image files | Files are deleted when a receipt leaves the trash permanently (Delete permanently, Empty trash, the 30-day purge), through ③'s marker path; tests check that every file no longer exists. Moving to the trash is not deleting (section 15 proposes the wording). No derived files exist (Coil's disk cache stays off). |
| 7 | No cloud backup | Unchanged; `db-backups/` is inside `filesDir`, which the data extraction rules exclude. |
| 8 | No data loss on upgrade | v1 → v2 with `ADD COLUMN` only, in one transaction, tested with `MigrationTestHelper` under Robolectric; v1's hash stays pinned and v2 is pinned; the database files are copied to `filesDir/db-backups/` before Room upgrades them, and if the copy fails the database is not opened or upgraded. |

**Automatic deletion.** Until now the only automatic deletion of receipt data was finishing a delete the user had confirmed (③). The 30-day purge is the second and only other one. It deletes only receipts whose row says they have been in the trash for at least 30 days (owner decision), each through the same marker path with the compare-and-delete of 4.3, and never in the process that upgraded the database (5.1). It is not a sweep: it never looks at a directory without such a row. The step-③c PR records this in `docs/DECISIONS.md` as an amendment of the "no automatic sweep" entry.

---

## 9. Strings

All in `res/values/strings.xml`. The wording may be polished in review.

| Name | Text |
|---|---|
| `home_more_options` | More options |
| `home_menu_trash` | Trash |
| `detail_move_to_trash` (replaces `detail_delete`) | Move to trash |
| `move_to_trash_dialog_title` | Move to trash? |
| `move_to_trash_dialog_message` | You can restore this receipt from the trash for 30 days. After that it is deleted permanently. |
| `move_to_trash_dialog_confirm` | Move to trash |
| `detail_move_to_trash_failed` (replaces `detail_delete_failed`) | Could not move the receipt to the trash |
| `moved_to_trash` | Moved to trash |
| `receipt_restored` | Receipt restored |
| `restore_failed` | Could not restore the receipt |
| `receipt_already_deleted` | This receipt was already deleted permanently |
| `trash_title` | Trash |
| `trash_info` | Receipts in the trash are deleted permanently 30 days after they were moved here. |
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
| `delete_permanently_dialog_title` | Delete permanently? |
| plurals `delete_dialog_message` (kept) | one: This receipt and its page will be removed from this phone. This cannot be undone. / other: This receipt and its %d pages will be removed from this phone. This cannot be undone. |
| `delete_dialog_message_no_pages` (kept) | This receipt will be removed from this phone. This cannot be undone. |
| `delete_dialog_confirm` | Delete permanently (was "Delete") |
| `delete_dialog_cancel` (kept; the Cancel button of every question here) | Cancel |
| `delete_permanently_failed` | Could not delete the receipt |
| `database_backup_failed_title` | Receipt Vault could not update safely |
| `database_backup_failed_message` | Before updating its database, Receipt Vault makes a safety copy of it. The copy could not be made, so nothing was changed. Your receipts are safe. |
| `database_error_do_not_uninstall` (reused) | Do not uninstall the app: uninstalling deletes all receipts. |
| `database_backup_failed_no_space` | There is not enough free storage for the copy. Free up at least %1$s, then close Receipt Vault and open it again. |
| `database_backup_failed_other` | Close Receipt Vault and open it again. If this keeps happening, keep the app installed and report the problem with this code: %1$s |
| `database_backup_failed_close` | Close Receipt Vault |

Removed: `detail_delete`, `detail_delete_failed`, `delete_dialog_title` (replaced as listed). The reason codes (`copy-io`, …) are not translated: they are identifiers for a problem report.

---

## 10. Tests

All run with `./gradlew assembleDebug testDebugUnitTest`. Every generated PNG is opened and checked (layout, clipping, overlap, dark-mode contrast). Failure cases use small test seams in the style of ③ (for example the existing `beforeRowDeleteForTest`, a seam between the purge's candidate query and its first delete, replaceable copy, hash and free-space functions in the database copy, a replaceable migrations array in `ReceiptDatabase.build` for a failing migration, and a replaceable process-ending function behind "Close Receipt Vault").

Wherever a test below says a database file is "byte-identical", it means the main file byte for byte plus an unchanged WAL content (a WAL that existed is byte-identical; one that did not is absent or empty); `-shm` is never compared (3.3).

| Test | Kind | Proves |
|---|---|---|
| `MigrationTest` (new; takes over `DatabaseSchemaTest`'s open-with-the-real-database part) | Robolectric, `MigrationTestHelper` | v1 is created from `1.json` with: a scan; an import whose `captured_at != added_at` with a negative UTC offset; a note with line breaks and non-ASCII text; a NULL note; a receipt with 3 pages inserted out of order; a receipt without pages; a gap in the ids; and **the receipt with the highest id deleted**, so only `sqlite_sequence` remembers that id. `runMigrationsAndValidate(name, 2, validateDroppedTables = true, MIGRATION_1_2)` passes (tables, indices, foreign keys and the default value match `2.json`). **Every v1 column of every receipt row and every page row is unchanged**, `updated_at == added_at` for each receipt, and `deleted_at` is NULL for every row. The migrated file opens with the real `ReceiptDatabase` (Room checks the identity hash); the DAO list shows every receipt in the same order, the trash is empty, `ON DELETE CASCADE` still works, and **a receipt inserted after the migration gets an id above the highest ever used** (not above the highest remaining). A chained test migrates every exported version below `ReceiptDatabase.VERSION` with `ReceiptDatabase.MIGRATIONS` (later steps extend it). `1.json` still validates on its own. **A migration that throws** (test array passed to `ReceiptDatabase.build`) → the open throws, the file is still v1 with all its rows, and the complete copy exists. **A migration that succeeds but fails Room's validation** (a test migration that adds only `deleted_at`) → the open throws, the transaction is rolled back, the file is still v1 with all its rows and no new column, and the complete copy exists. **A real v1 file from the current `main` code:** `app/src/test/resources/databases/v1-from-main.db` (a few tens of KB, synthetic content only, never personal data) is generated once, before the version bump, by a temporary generator test that saves scans and imports with notes through the real v1 `AppContainer` and `ReceiptRepository` (fixed clock), deletes some receipts (an id gap and the highest id), and closes the database so the WAL is checkpointed; the generator is then removed (it cannot run on v2 code), and the expected values are written into the test. The fixture is copied into place; the test first asserts that its `user_version` is 1 and that `room_master_table` holds v1's pinned identity hash `dfe86b19d08ac0097f4527aa44e92018`, then opens it with the real v2 `ReceiptDatabase` and checks every value as above. The generator stays visible in an early commit of the PR (commit 0, section 14) and is removed in the commit that bumps the version. |
| `SchemaIdentityHashTest` (updated) | JUnit | v1's pin is unchanged; v2 is pinned. |
| `DatabaseBackupTest` (new) | Robolectric | Fresh install → no `db-backups/`. **A v1 database → `0001-v1-to-v2/` is complete before the migration runs** (the test's migration array records it), its files are byte-identical to the v1 files as they were before the start, it opens as v1 with the same rows, and the live database is v2. **A v1 database whose latest receipts exist only in the WAL** (made by copying a still-open database's main file and WAL with automatic checkpoints off, as a killed process leaves them) → the copy includes the WAL and opening it shows those receipts. A second start → no new copy. A newer file (`user_version` 3) → no copy, the database-error screen, the file byte-identical. A corrupt file → a copy is made (byte check only), the database-error screen, the file byte-identical and never deleted. **Unchanged file:** a start whose files equal the newest complete copy → no new copy, the open continues, and `copyRequired` is still true. **Retention:** (a) a corrupt file on three starts, with an earlier complete `0001-v1-to-v2` present → exactly one new copy (`0002-unknown-to-v2`; the later starts find it identical), and `0001` is untouched; (b) a v1 file whose migration fails (test array) on four starts, with a complete copy of another label present → that copy is untouched, at most 3 `v1-to-v2` copies remain, and each holds the v1 rows; (c) with 3 complete copies of one label, a fourth of that label removes only the oldest of that label; (d) a symbolic link inside `db-backups/` is deleted as a link and its target survives; (e) a v1 file with no WAL content whose migration fails (test array) on three starts → exactly one `v1-to-v2` copy (the later starts find it identical: the `-shm` and empty `-wal` that the version check and the verification open create are ignored on both sides). **The first access is a DAO call, not `openDatabase()`** (a save committing while OPENING) → the copy still comes before the migration. **The same with a failing copy** (seam) → the save fails, its committed `receipts/<uuid>/` directory stays with every file, no row exists and no cleanup query reached the database, the status is BACKUP_FAILED (and stays so after a later `markDatabaseFailed()` and after `openDatabase()` fails too), and the backup-failed screen shows. **Failures** (the copy throws; a SHA-256 mismatch; the reopened copy reports a different count; not enough space) → BACKUP_FAILED with the matching reason (`NO_SPACE` with the missing amount, `copy-io`, `copy-hash`, `copy-check`), the live file byte-identical and still v1, no complete copy left from the failed attempt; a later open in the same process fails the same way without a new attempt; the next start (a new container) without the failure upgrades normally. A leftover `.partial` directory → deleted, and the new copy is numbered after it. |
| `DatabaseOpenFailureTest` (updated) | Robolectric | The "newer build" case now writes `user_version` 3 (2 is current); its database helper builds a v2 file. All three cases still show the database-error screen and keep the file byte-identical (main file plus WAL content, as above). |
| `TrashRetentionTest` (new) | JUnit | `isExpired` at exactly 30 days (expired) and 30 days − 1 ms (not); `daysLeft` is 30 right after the move, rounds up, is 1 with half a day left, 0 when expired, and at most 30 for a `deleted_at` in the future; the same results with clocks in different zones and across a daylight-saving change. |
| `ReceiptTrashTest` (new, repository) | Robolectric | Move to trash: `deleted_at` = the fixed clock's time, the files and page rows are untouched (byte-identical), the list no longer has it, the trash does; a second move → `false`; FAILED and BACKUP_FAILED → nothing written; **it completes while a save holds `storageMutex`** (no lock). **Clock behind:** with another receipt's `added_at`, a note's `updated_at`, or an earlier `deleted_at` later than the clock, `deleted_at` = that latest time; with all of them earlier, `deleted_at` = the clock's time. Restore: back in the list with every column unchanged except `deleted_at`, `updated_at` unchanged, result `RESTORED`; a second restore → `ALREADY_RESTORED`; a receipt deleted permanently meanwhile → `GONE`; a failing query after 0 rows → throws. A note save sets `updated_at` to the clock's time; a note save in the trash updates 0 rows. |
| `ReceiptDeleteTest` (updated: permanent delete) | Robolectric | ③'s cases, now on trashed receipts through `deletePermanently`: **every page file and the directory no longer exist** (`File.exists() == false`), the other receipts' files are byte-identical, no marker is left; FAILED before and after the row delete; an unknown row-delete outcome; a failing directory delete → marker → finished at start-up; the power-loss case (directory already missing). New: **a receipt outside the trash is never deleted** (a target with a stale `deleted_at`; a restored receipt); **restored between the check and the row delete** (seam) → row, page rows and files intact, the receipt back in the list, no marker; **moved to the trash again with a new time** (the clock advanced past the floor, 4.3) → skipped; already gone → skipped, not an error; a batch with one failing target → the others deleted, one failure counted, its receipt still in the trash. |
| `TrashPurgeTest` (new) | Robolectric, fixed `Clock` | 30 days + 1 ms and exactly 30 days → deleted with every file; 30 days − 1 ms → kept; receipts outside the trash with `added_at` years in the past → kept; `deleted_at` in the future → kept; **restored between the candidate query and the delete** (seam) → kept with every file; restored and moved to the trash again (the clock advanced past the floor, 4.3) → kept; runs only after READY and after `finishPendingDeletes()`; FAILED during the purge → it stops and keeps the rest; a failing candidate query → nothing deleted; one failing directory delete → its marker kept, the next candidate still purged, finished at the next start; several expired receipts → all deleted; a time-zone change between the move and the purge → the same result. **Real start path** (custom Application class, as in `DatabaseOpenFailureTest`): an app started with expired and unexpired trashed receipts → only the expired ones and their files are gone. **Not after an upgrade:** a v1 file whose test migration also sets `deleted_at` to 31 days ago on every row (a simulated faulty migration) → in the upgrading start nothing is purged, an interrupted delete (a marker for a directory without a row) is not finished, and every file still exists; both run only at the next start. |
| `PendingDeletesTest` (extended) | Robolectric | A marker for a trashed receipt whose row exists → only the marker is removed; the receipt stays in the trash with its files. The sweep guard is unchanged. |
| `ReceiptDetailViewModelTest` (extended) | Robolectric | All six cells of the mode table in 6.3; a failing query → FAILED, never closed. Active mode: the move-to-trash question kept in the `SavedStateHandle`; Cancel writes nothing; confirming → `moveToTrash` → `Closed(MovedToTrash)` once Room reports it; a failure → the message, the receipt kept, the button disabled while running. Trashed mode: restore → `Closed(Restored)`; the delete-permanently question kept in the `SavedStateHandle`; confirming passes the shown `deleted_at`; success → `Closed(Gone)`; failure → the message. |
| `TrashViewModelTest` (new) | Robolectric | Rows sorted most recently trashed first, with days left from the fixed clock, and the count; restore `RESTORED` → "Receipt restored", `GONE` → "This receipt was already deleted permanently", a failure → "Could not restore the receipt"; Empty trash passes exactly the shown rows; its dialog kept in the `SavedStateHandle`; a partial failure → "Could not delete N receipts"; a failing query → FAILED. |
| `HomeViewModelTest` (extended) | Robolectric | `onMovedToTrash` → exactly one `MovedToTrash` message, without an action. |
| `HomeScreenTest` (extended) | Compose/Robolectric | ⋮ → Trash calls `onTrashClick`; the "Moved to trash" snackbar has no action button. |
| `TrashScreenTest` (new) | Compose/Robolectric | Rows show the date, page count, note and days left; the header shows the count; Restore calls back with the id; Empty trash opens the dialog, Cancel does nothing, confirming calls back; the empty state; "Empty trash" hidden when empty. |
| `ReceiptDetailScreenTest` (extended) | Compose/Robolectric | Active mode: the trash-can is labelled "Move to trash" and opens the question; its Cancel does nothing; confirming calls back. Trashed mode: the banner, the "Moved to trash" line, no note button, Restore and Delete permanently call back, the dialog's Cancel and confirm. |
| `NavigationTest` (extended) | Robolectric, whole activity | List → receipt → trash can → the question → Move to trash → back on the list, the row gone, the "Moved to trash" message. ⋮ → Trash → a row → the trashed receipt → Restore → the trash with "Receipt restored". Trash → a row → Delete permanently → confirm → back in the trash, the files gone. Empty trash. The double-tap guards of `openTrash` and `openTrashedReceipt`. Recreation (rotation) keeps the trash screen, the trashed receipt screen and all three questions. **Exactly one "Moved to trash" message, also with a recreation right after the move.** |
| `NavigationRestorationTest` (extended) | Compose/Robolectric, `StateRestorationTester` | Restored `[Home, Trash, TrashedReceipt(id)]` while OPENING → nothing popped and no query; READY with the receipt still in the trash → it is shown with its open delete question; with the receipt purged meanwhile → pops to Trash only after READY; with the receipt restored meanwhile → pops, and the trash shows "Receipt restored". Restored `[Home, Detail(id)]` with the move-to-trash question open → shown again after READY; with the receipt now in the trash → pops, and the list shows "Moved to trash". |
| `MainActivityTest` (extended) | Robolectric | `BACKUP_FAILED` shows the backup-failed screen (not the generic one) in both variants (the amount to free, or the reason code), no Scan button, and a scan result delivered then is not saved; "Close Receipt Vault" finishes the task and calls the process-ending function. |
| `ManifestPermissionsTest` | Robolectric | The unchanged allowlist still passes. |
| Screenshots (Roborazzi), each **light and dark** | Roborazzi | New: `home_menu_open`, `home_moved_to_trash_message`, `detail_move_to_trash_dialog` (replaces `detail_delete_dialog`), `trash_list` (3 rows: 30 days, 1 day, "soon"; one with a note; one with several pages; the count), `trash_empty`, `trash_empty_dialog`, `detail_trashed` (banner, both buttons, a note), `detail_delete_permanently_dialog`, `database_backup_failed_no_space`, `database_backup_failed_other`. Updated: the existing home shots now show the ⋮ button (expected change, each re-checked). |

Test utilities change too: `findReceiptByUuid` reads the two new columns, `DelegatingReceiptDao` forwards the new queries (and can count calls, for "no cleanup query"), and helpers that wrote a v1 database through `ReceiptDatabase.build` now get a v2 database (a v1 file comes from `MigrationTestHelper`, `1.json`'s SQL or the committed fixture). No receipt-directory size function is added to `ReceiptFiles` (the trash shows only the count).

**Only verifiable on the phone:** that the owner's real database upgrades with every receipt intact; how the questions, the messages and the trash look and feel.

**Only verifiable by tests:** a failed or interrupted safety copy, a failed migration, the purge's 30-day boundary and its races with restores, the skipped purge after an upgrade, and interrupted permanent deletes. They cannot be provoked on the phone in a controlled way; the PR description says so.

---

## 11. Manual test on device (for the PR description)

Every step that deletes permanently, empties the trash or changes the clock uses **only the four test receipts created in step 4**. The owner never deletes a real receipt permanently in this test.

**Before installing** (this is the first database upgrade on the phone):

1. In the currently installed app, count the receipts in the list (scroll to the end), or take screenshots of the whole list. Open one receipt that has a note and several pages, and one imported receipt with a "Photo taken" line, and take a screenshot of each.

**Install and check the upgrade:**

2. Install the CI APK **over** the existing app (do not uninstall) and open it. The list shows the same receipts: the same number, order, dates and notes. The two receipts from step 1 show the same pages, note and time lines. Tap **⋮** (top right) → **Trash**: it says "Trash is empty". Settings → Apps → Receipt Vault → Permissions: still none. If any error screen appears, do not uninstall; report it (nothing is lost: the database is kept as it was).
3. Swipe the app away and open it again: everything is still there.

From now on, install only builds from this PR or, after it is merged, from `main`: an older build cannot open the upgraded database and shows the "do not uninstall" screen.

**Test receipts (also the smoke test):**

4. Scan a test receipt (any piece of paper): it appears at the top of the list. Open it: its page and "Scanned …" show. Add the note "Test 1" and go back. Add three more test receipts the same way (scan or import; one with two pages), with the notes "Test 2", "Test 3" and "Test 4".

**Move to trash and restore, on a receipt from before the upgrade:**

5. Open the receipt with a note and several pages from step 1 and tap the trash can. The question "Move to trash? You can restore this receipt from the trash for 30 days …" shows. Rotate the phone (the question is still there) and tap **Cancel**: nothing changes. Tap the trash can again and tap **Move to trash**: you are back on the list, the receipt is gone, and "Moved to trash" shows at the bottom.
6. Tap **⋮** → **Trash**. The receipt is listed with "Deleted permanently in 30 days", and the top says "1 receipt". Tap it: its pages show (swipe, zoom), a banner says it is in the trash, there is a "Moved to trash …" line, its note shows, and there is no note button. Rotate the phone. Tap **Restore**: you are back in the trash, "Receipt restored" shows, and the trash says "Trash is empty". Go back: the receipt is in its old place in the list, with its note and all its pages.

**Delete permanently and empty the trash, with the test receipts only:**

7. Move "Test 1" and "Test 2" to the trash. In the trash, tap **Restore** on "Test 1": it disappears from the trash and is back in the list.
8. Note Settings → Apps → Receipt Vault → Storage → user data. In the trash, open "Test 2", tap **Delete permanently**, rotate the phone (the question is still there), tap **Cancel**: nothing changes. Tap **Delete permanently** again and confirm: you are back in the trash and it is gone. The user data size has dropped (it may take a moment to refresh).
9. Move "Test 1" and "Test 3" to the trash. Open the trash and check that it lists only these two. Tap **Empty trash**: the question says "All 2 receipts …"; confirm. The trash says "Trash is empty". Swipe the app away and reopen it: they stay gone; everything else is there.
10. Switch to **dark mode** and look at the list with the ⋮ menu open, the move-to-trash question, the trash (with receipts and empty), a receipt in the trash, and the other two questions: readable, nothing clipped.
11. Optional: Developer options → **"Don't keep activities"** on. Move "Test 4" to the trash, open it there, tap Delete permanently, switch to another app and back: the question is still there. Tap Cancel and turn the option off.
12. Optional (it changes the phone's clock): make sure the trash holds only "Test 4" (restore anything else first). Settings → System → Date & time: turn off automatic time and set the date 31 days ahead. Swipe Receipt Vault away and open it: "Test 4" is gone from the trash; nothing else changed. Turn automatic time back on. Do not scan, import or move anything to the trash while the date is wrong.

Afterwards, any test receipt that is left can be moved to the trash and deleted permanently.

**PR note:** the safety copy (and what happens when it cannot be made), a failed migration, the skipped purge in the start that upgrades, the 30-day boundary and its races with restores, and interrupted permanent deletes are covered by tests only (section 10); they cannot be triggered on the phone in a controlled way. The safety copy itself is not visible on the phone.

---

## 12. Decisions

### Owner decisions (applied in this plan; recorded in `docs/DECISIONS.md`)

- ③c comes right after ③a, before ④. Receipts in the trash are deleted permanently and automatically 30 days after they were moved there, plus manual "Delete permanently" and "Empty trash".
- **Q1, answered:** moving a receipt to the trash asks for confirmation first (③'s question, reworded: the receipt can be restored from the trash for 30 days). There is no Undo; after confirming, a short "Moved to trash" message is shown.
- **Q2, answered:** ④'s backups include receipts in the trash; ④'s plan confirms the details (section 7 proposes them).
- `updated_at` comes with the first schema upgrade, backfilled from `added_at` (from ③).
- Only whole receipts are deleted (from ③); there are no single pages in the trash.
- The list's ⋮ menu holds "Trash" now and ④'s export and restore later (approved by the owner with this plan, 2026-11-28; `docs/ROADMAP.md`, step ④, already says so).

### For owner acceptance (accepted by the owner on 2026-11-28 together with this plan)

- **A1. Residual clock risk** (section 5.3). **Accepted by the owner (2026-11-28):** "if the user changes the clock themselves, we don't handle it; basic protection is enough". A receipt moved to the trash while the phone's clock is behind gets the latest time the app already recorded, not the real time; if nothing recent was recorded, it can be deleted permanently sooner than 30 days after the move (in the worst case at the first start after the clock is corrected). A wrong clock that is ahead at start-up can likewise delete trashed receipts early. Only receipts already moved to the trash are ever affected, and phones normally set their clock automatically. Avoiding it fully would need a trusted time source, which an offline app does not have.
- **A2. CLAUDE.md changes** (section 15). **Approved by the owner (2026-11-28)** together with this plan. They bring the standing rules in line with the trash (hard constraint 6, the V0 scope), the failed-copy rule (hard constraint 8) and the decisions already made (③b removed; the "Manual test on device" format). The implementation PR applies them.

### Coordinator decisions (recorded in `docs/DECISIONS.md` by the step-③c PR)

- The trash is a nullable `deleted_at` column; a trashed receipt's rows and files stay where they are, and moving into or out of the trash changes one column. No `trash/` directory.
- Hard constraint 6 applies to permanent deletion: files are deleted when a receipt leaves the trash permanently, not when it enters it.
- `updated_at` records the user's content edits (the note now, manual values from ⑥); moving to the trash and restoring do not change it.
- Move to trash and restore are single conditional updates without `storageMutex`. `deleted_at` is never set earlier than the latest time already recorded in the table (`added_at`, `updated_at`, `deleted_at`), because a clock that is behind would otherwise shorten the 30 days; the residual risk is accepted by the owner (A1). A restore reports `RESTORED`, `ALREADY_RESTORED` or `GONE`, and `GONE` shows "This receipt was already deleted permanently".
- Permanent deletes run per receipt under `storageMutex` through ③'s marker path, with the row deleted only if it is still in the trash with the `deleted_at` the decision was based on. `deleteById` is removed, so no query can delete a receipt outside the trash.
- The 30-day purge runs once per process start, after READY and after `finishPendingDeletes()`, with UTC times and no WorkManager, and, like finishing interrupted deletes, **never in a process whose open required a pre-upgrade copy**, because the copies hold no image files and a migration that damaged `deleted_at` must not delete images before anyone has seen the result; a clock set forward can purge trashed receipts early (accepted). **Amend the "no automatic sweep" entry:** the purge is the second, and only other, automatic deletion; it deletes only receipts whose row says they have been in the trash for at least 30 days.
- Every later migration test asserts that `deleted_at` is unchanged for every row, NULL included, because a changed value would empty the trash early, hide receipts from the list, or bring trashed receipts back.
- The safety copy runs in the database's open helper before the first open of each process; a copy is required whenever the file exists and its version is not known to be current or newer; it copies the main file and a non-empty WAL or rollback journal (not `-shm`) while no connection is open, verifies them by SHA-256 and by reopening, and completes by an atomic rename. Copies are numbered and labelled `v<from>-to-v<to>`; a file identical to the newest complete copy is not copied again, and only the newest 3 copies **of the same label** are kept, so copies made by a repeatedly failing start can never push out the copy taken before an earlier upgrade; copies are never exported. **If a required copy fails, the database is not opened** (`BACKUP_FAILED`, reported through a hook before the open throws, so it also holds when a DAO call is the first access; final for the process). Its own screen says how much storage to free or shows a reason code, and its "Close Receipt Vault" button ends the process, because only a new process tries again. There is no in-app recovery from a copy.
- **Amend the file-layout entry:** `filesDir/db-backups/<NNNN>-v<from>-to-v<to>/` holds the pre-upgrade copies.
- **Amend the power-loss entry:** it now applies to permanent deletes (a row that comes back appears in the trash) and to restores (a rolled-back restore puts the receipt back in the trash, where the purge deletes it at the next start if its 30 days are over); both are accepted.
- One receipt screen with two modes (from the list, from the trash); it closes on what Room reports, and Room's report drives the "Moved to trash" and "Receipt restored" messages. The trash is reached through a ⋮ menu on the list.
- In a phone test, every step that deletes permanently, empties the trash or changes the clock uses only test receipts created during that test, never the owner's real receipts; a step that changes stored data also writes to a receipt from before the upgrade with a reversible action (here: move to trash and restore).

### Notes for later steps (added to `docs/ROADMAP.md` by the step-③c PR)

- ④: Decided (owner, Q2): backups include receipts in the trash (already recorded in `docs/ROADMAP.md` on this branch). Inputs: the export/restore rules for trashed receipts in section 7; `updated_at` and `deleted_at` are exported; `pending-deletes/` and `db-backups/` are never exported; restore takes `storageMutex`; the round-trip test includes trashed receipts; export and restore go into the list's ⋮ menu next to "Trash".
- ④b: the trash screen and the trashed receipt screen get the common design; when the list is empty but the trash is not, the empty state could mention the trash; the ⋮ menu's look (its placement is owner-approved).
- ⑤: trashed receipts are not OCR'd; restoring one queues it if needed; OCR jobs tolerate a receipt deleted permanently meanwhile; ⑤'s upgrade is v2 → v3 and reuses the safety copy (the purge does not run in the start that upgrades).
- ⑤, ⑥, ⑦ (every schema change): the migration test asserts that `deleted_at` is unchanged for every row, NULL included.
- ⑥: like ⑤; manual corrections set `updated_at`.
- ⑦: search excludes trashed receipts.

### Docs updated by the step-③c PR

- `docs/plans/step-3c-trash.md` (this plan).
- `docs/ROADMAP.md`: the notes for later steps above; at the end, tick ③c.
- `docs/DECISIONS.md`: the coordinator decisions above, including the three amended entries (the owner's answers to Q1 and Q2 are already recorded on this branch).
- `CLAUDE.md`: the changes in section 15, once approved.
- Last commit before merging: tick ③c and update the CLAUDE.md status line (section 15).

---

## 13. Risks

- **R1 The first real migration on the owner's phone.** Mitigations: `ADD COLUMN` only, in one transaction that is rolled back on any failure (also on a failed validation); a migration test with realistic rows checking every value, plus a real v1 file made by the current `main` code; a real start-path test from a v1 file whose latest rows are only in the WAL; the safety copy first; no automatic deletion in the start that upgrades (neither finishing interrupted deletes nor the purge); explicit before-and-after checks in the phone test (section 11).
- **R2 The safety copy blocks the app** (storage full, or a bug in the copy code). Nothing is lost; the dedicated screen says what to do (how much to free, or a code to report) and ends the process with "Close Receipt Vault"; the next start tries again; a bug is fixed by a new build. Every failure branch, and the success path on a realistic file, is tested.
- **R3 An older build installed after this one.** Once this build has upgraded the database to v2, a build without ③c (for example a CI APK from another branch with a higher run number) cannot open it and shows the database-error screen (Room has no downgrade path). Nothing is lost; installing this build or a newer one fixes it. The phone test says to install only builds from this PR or from `main` after the merge.
- **R4 A wrong clock.** Behind when a receipt is moved to the trash: mitigated by the floor at the latest recorded time; the residual risk (a shorter time in the trash when nothing recent was recorded) is owner acceptance item A1. Ahead at start-up: the purge can delete trashed receipts early (accepted). Either way only receipts already in the trash are affected (section 5.3).
- **R5 App not opened for months.** At the next start every receipt whose 30 days are over is deleted before the trash can be looked at. This is the rule; the trash screen states it.
- **R6 Power loss right after a permanent delete or a restore.** A deleted row can come back in the trash without its files (③'s accepted edge case; Delete permanently again, or the purge, finishes it). A restore can be rolled back, putting the receipt back in the trash, where an expired one is purged at the next start (accepted, same class).
- **R7 v2 is frozen once installed.** A mistake in the new columns found after the owner installed the build needs v3 and a migration. Mitigation: the plan review and the code review settle the columns before the PR is opened.
- **R8 Room's schema check of the default value.** If the entity did not declare `defaultValue = "0"`, a migrated table and a fresh v2 table could differ; the entity declares it, and `runMigrationsAndValidate` proves both shapes match.
- **R9 The open-helper wrapper must see every way Room opens the file.** Room 2.8.5's bytecode shows that every open goes through the factory's helper (checked in the plan review), and a test with a DAO call as the very first access proves the copy comes first; that test also guards future Room updates. No fallback is planned; any other hook for the copy needs its own review.
- **R10 A hot rollback journal on a low-memory phone.** A read-only connection cannot roll it back, so the version check may fail. That case is "version unknown": the main file and the journal are copied, and Room then opens and rolls back as usual (the purge and finishing interrupted deletes wait one start). **Silent degraded mode:** if the read-only version check failed at *every* start (for example a phone whose SQLite cannot open the file read-only), every start would require a copy (after the first, found identical and not repeated), and neither the purge nor finishing interrupted deletes would ever run, so trashed receipts would stay in the trash past 30 days. Nothing is lost in that mode, but nothing tells the user either. Device test step 12 (the purge after setting the date ahead) is the check that the purge runs on the owner's phone.
- **R11 "Close Receipt Vault" ends the process.** Safe because nothing writes to the database while the status is BACKUP_FAILED; an unfinished save's staging directory is wiped at the next start as always.
- **R12 Existing tests change.** Helpers that built a v1 database through `ReceiptDatabase.build` now get v2, the "newer build" case must use version 3, and ③'s delete question becomes the move-to-trash question (section 10). Expected, and each change is listed.

---

## 14. Subagents

- **Implementation:** opus, **xhigh** (data safety: the first migration on the owner's phone, the safety copy that gates every start, and an automatic, irreversible delete). Suggested order of commits, each with its tests green: (0) the committed v1 fixture, generated from the current code before anything changes (section 10); (1) the shared non-symlink-following delete helper, the safety copy and `BACKUP_FAILED` with its screen; (2) schema v2, `MIGRATION_1_2`, `2.json`, the pinned hash and the migration tests; (3) the DAO and repository trash operations and the conditional permanent delete; (4) the purge (including the skip after an upgrade); (5) navigation and screens, strings, screenshots; (6) the approved CLAUDE.md changes (section 15) and the docs.
- **Code review:** opus, **high** (CLAUDE.md: never below opus, high for review or data safety). It receives `git diff main`, CLAUDE.md, `docs/ROADMAP.md`, `docs/DECISIONS.md`, `docs/DEV-ENV.md`, this plan and the ③ plan (whose delete design this step changes).
- **Plan review (before the owner approves):** an independent opus, high review of this plan was done, and its findings are applied in this revision. **One Fable review is still recommended** (CLAUDE.md allows Fable for reviewing data-safety plans): this plan is where three irreversible-risk mechanisms meet for the first time, namely the first migration of the owner's real database, a safety copy that can block every start, and an automatic permanent delete. A flaw found in the plan costs a paragraph; the same flaw found after the owner installed v2 costs a v3 migration or worse. The code review itself stays opus, high, per the table.

---

## 15. Proposed CLAUDE.md changes (approved together with this plan, applied in the implementation PR)

CLAUDE.md changes only with the owner's approval (CLAUDE.md, Orchestration). Approving this plan (A2) approves exactly these edits; the implementation PR applies them word for word. Nothing else in CLAUDE.md changes.

**1. Product scope, V0** (the trash and its 30-day rule become part of V0).

Now:

```
- **V0**: ML Kit Document Scanner (multi-page), import from gallery, images stored in app-private storage, receipt list (sorted by transaction date), detail, delete, notes, ZIP export/restore (SAF)
```

Proposed:

```
- **V0**: ML Kit Document Scanner (multi-page), import from gallery, images stored in app-private storage, receipt list (sorted by transaction date), detail, delete through a trash (receipts in the trash can be restored and are deleted permanently and automatically 30 days after they were moved there), notes, ZIP export/restore (SAF)
```

**2. Hard constraint 6** (moving to the trash is not deleting).

Now:

```
6. **Deleting a receipt also deletes its image files** (and any derived files such as thumbnails).
```

Proposed:

```
6. **Permanently deleting a receipt also deletes its image files** (and any derived files such as thumbnails). Moving a receipt to the trash is not deleting it: its files stay until it leaves the trash permanently.
```

**3. Hard constraint 8, last bullet** (the copy now exists; a failed copy blocks the upgrade).

Now:

```
   - Before Room upgrades the database, the database files are copied to `filesDir/db-backups/`. This must exist before the first schema version bump.
```

Proposed:

```
   - Before Room upgrades the database, the database files are copied to `filesDir/db-backups/`. If the copy cannot be made, the database is not opened or upgraded; the app shows a screen saying so instead.
```

**4. Workflow, branch naming** (③b was removed from the roadmap).

Now:

```
  - `chore/` for tooling, CI, signing and docs steps (e.g. `chore/1b-release-signing`, `chore/3b-maestro-e2e`)
```

Proposed:

```
  - `chore/` for tooling, CI, signing and docs steps (e.g. `chore/1b-release-signing`)
```

**5. Workflow, "Manual test on device"** (points to the format already decided in `docs/DECISIONS.md`).

Now:

```
- Every PR description includes a **"Manual test on device"** section listing steps to verify on a real phone.
```

Proposed:

```
- Every PR description includes a **"Manual test on device"** section: the new feature's steps plus a short smoke test, and, whenever the step changes stored data (for example a schema upgrade), explicit steps that check the existing receipts survived (see `docs/DECISIONS.md`, "Repository and workflow").
```

**6. Status line.** In the implementation PR's first commit:

```
**Current:** step ③c trash — plan approved, in progress ([docs/plans/step-3c-trash.md](docs/plans/step-3c-trash.md)).
```

As the last commit before merging (with the PR's number):

```
**Current:** step ③c trash done (PR #<n>). Next: step ④ ZIP export / restore (plan mode).
```
