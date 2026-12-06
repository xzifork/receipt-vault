# Constraints

Rules every change to the code must keep. Breaking one is a bug. Approved by the owner (2026-12-06); changing one needs the owner.

## Offline and storage

1. **No network for now.** The app requests no network permission (`INTERNET`, `ACCESS_NETWORK_STATE`), because no feature needs it; when a feature does, the owner decides whether to lift this. Google Play services, which runs the document scanner, is a separate app. After adding any library, confirm the merged manifest has no network permission (`ManifestPermissionsTest` and CI's `aapt2` check guard this); remove one a library adds with `tools:node="remove"` and verify the feature still works.
2. **Nothing unneeded is added.** The app's images live only in `filesDir`; nothing is written to MediaStore, the gallery or external storage, and no permission is requested, unless a feature needs it and the owner decided it. Decided so far: the ZIP export (through SAF, where the user picks) and Save to gallery (a copy of one receipt's images), each only when the user starts it.
3. **Every receipt file path is built and checked in `ReceiptFiles`** (it must stay inside `filesDir/receipts/`). App-internal state (`pending-deletes/`, `db-backups/`, `staging/`, preferences) is never exported, because an exported delete marker could delete a receipt on import.

## Deleting

4. **Permanently deleting a receipt also deletes its image files and any files derived from them.** Moving a receipt to the trash deletes nothing; its files stay until it leaves the trash permanently. Copies saved to the gallery belong to the gallery and are not deleted.
5. **A receipt's directory is deleted only once its row is proved gone**: a confirmed permanent delete (through its delete marker), the 30-day purge, or import's leftover rule. There is never a sweep of directories without a row, because a sweep while the database is empty or unreadable would delete every image. A delete runs marker → row → directory → marker removal, so an interrupted delete is finished later and a row never points at deleted images.
6. **Automatic permanent deletes (finishing interrupted deletes and the 30-day purge) start only when the app's screen opens**, never in a process started in the background (no irreversible work unseen), and never in the start that needed a pre-upgrade copy of the database, so a faulty migration is seen while every file still exists.
7. **A permanent delete removes a receipt only if it is still in the trash with the `deleted_at` the decision was based on**; no query can delete a receipt outside the trash. Moving to and from the trash changes only `deleted_at`.

## Database

8. **Database upgrades never lose data.** Every schema version bump ships an explicit `Migration` and a migration test showing every existing row survives with correct values, including `deleted_at` unchanged for every row (NULL included); never a destructive fallback. Once installed on the owner's phone a schema version is frozen (`SchemaIdentityHashTest`). Migrations use only `ADD COLUMN` or a table rebuild.
9. **Before an upgrade the database files are copied to `filesDir/db-backups/`, complete (with the WAL) and verified.** If the copy fails, the database is not opened.
10. **A database that cannot be opened or is corrupt is never deleted, recreated or modified** (SQLite's corruption handler only logs), and once the database has failed nothing more is written to it in that process.
11. **A receipt's identity is its `uuid`**; the local `id` is never exported or used in file names. **Stored values are explicit strings** (for example the source `'scan'` / `'import'`), never code names, so renaming code never changes stored data. For an imported receipt, `captured_at == added_at` means "no photo time was found", so both are kept to the millisecond everywhere, including the backup.

## Backup archive

12. **Import only adds**: it never changes or deletes anything of a receipt already on the phone.
13. **The archive format is versioned**: every schema change updates the column mapping (`ArchiveColumnCoverageTest`); a change of exported data or its meaning gets a new `format_version`, never reused; the writer writes only the current version; import keeps reading every older version (each with a committed fixture archive) and refuses a newer one before touching anything. A supported image extension is never removed, because stored pages and archives use it.
14. **An export is reported as saved only after the whole written file was read back and checked**, and every failure that can be known before writing is found before the file is opened, so an earlier backup the user chose to save over is left untouched by such a failure or a Cancel before writing.
15. **Permanent deletes pause while an export runs**, until its last image is written.

## Build

16. **Every CI and release APK is signed with the one fixed key and its certificate is checked before it is published; `versionCode` only grows**, because an APK with another key or a lower `versionCode` cannot update the app, and uninstalling deletes all receipts.
17. **No cloud backup**: Android's cloud backup is off (`allowBackup=false`, `data_extraction_rules.xml`); off-device backups go through the in-app ZIP export.

## Texts

18. **"Try again" appears only where retrying can succeed**: after the action the text names, or because the failure can be temporary.

## Recognition

19. **A receipt is saved first and recognized later**: a failure of text recognition or extraction never prevents or undoes a save; it only records a status and can be retried.
