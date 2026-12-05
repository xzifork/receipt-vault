# Step ② "Scan + save": plan

Done; superseded where `docs/DECISIONS.md` says otherwise.

**Status: approved** by the owner.

- Branch: `feat/2-scan-save`.
- Implementation subagent: opus, xhigh (this step fixes the schema and the save path, which is data-safety work). Review subagent: opus, high.
- Acceptance criteria: `docs/ROADMAP.md`, step ②.

---

## 1. What the owner will see on the phone

1. **Home screen, empty:** unchanged: title "Receipts", "No receipts yet" in the middle, "Scan" button bottom-right.
2. **First tap on "Scan" ever:** a one-time hint explains that the first scan needs an internet connection once, so Google Play services can download the scanner; Receipt Vault itself never uses the network. After "OK" the scanner opens. The hint is never shown again.
3. **Tap "Scan":** Google's document scanner opens full-screen. It is provided by Google Play services, not drawn by our app. It finds the receipt edges, crops and straightens the image, and lets you retake, add more pages (multi-page), rotate, crop and apply filters.
4. **Tap the scanner's save/done button:** you return to Receipt Vault. A thin progress bar shows briefly while the images are copied, then the new receipt appears **at the top of the list**.
5. **Each list row shows:** a small thumbnail of the first page, the capture date and time (in the phone's date format), and the page count ("1 page" / "3 pages").
6. **Long receipts:** a "page" is one scanner page; the scanner never stitches. A long receipt photographed in several overlapping parts is stored as several pages, with no de-duplication.
7. **Cancel the scanner** (back button or close): you return to the home screen and nothing changes. No empty receipt is created and no message is shown. If Google's screen could not download the scanner (offline on first use), it also returns like a cancel; connect once and retry.
8. **Kill the app and reopen it:** every receipt is still there.
9. **Images stay private:** scanned pages never appear in Google Photos, the gallery or the Files app.
10. **If the scanner cannot start** (Google Play services missing or too old, or a low-memory device): a short message at the bottom says "Document scanner is not available. It needs an up-to-date Google Play services." No crash, no receipt is created.
11. **If saving fails** (for example, storage is full): a short message says "Could not save the receipt". No half-saved receipt appears.
12. **If the database cannot be opened** (for example, after installing an older build over a newer one): instead of crashing, a full screen says not to uninstall (that would delete all receipts) and to install the newest build.
13. **App version:** Settings → Apps → Receipt Vault shows a version like `0.1.0-run42-abc1234`, matching the APK's run number and commit.
14. **Not in this step:** tapping a row does nothing (the detail screen is step ③). There is no delete or note editing yet (step ③) and no gallery import yet (step ③a).

No runtime permission is requested. Our app does not need the CAMERA permission, because Google Play services operates the camera inside its scanner screen.

All user-visible text (including the hint, the error messages and the database-error screen) lives in `strings.xml`. The exact wording above is a proposal and may be polished in review.

---

## 2. Database schema (Room, version 1)

### Rule for what goes in now

A column is added in step ② only if it meets at least one of these conditions:

- **(a)** This step needs it.
- **(b)** It is a V0 feature CLAUDE.md lists: the note (step ③), and whether the receipt came from a scan or an import (step ③a).
- **(c)** It records a fact that cannot be reconstructed later if we don't store it from day one.

Columns for OCR (step ⑤) and extraction (step ⑥) are **not** added now. Both steps start in plan mode, so guessing their shape today risks columns that turn out wrong. A wrong column is harder to remove than a missing one is to add: migrations may only use `ADD COLUMN` or a full table rebuild (CLAUDE.md, hard constraint 8), while adding a column later is a trivial `ALTER TABLE ... ADD COLUMN` migration with a `MigrationTestHelper` test.

Once version 1 is installed on the owner's phone, its shape is frozen (hard constraint 8).

### Table `receipts`

| Column | Type | Null | Notes |
|---|---|---|---|
| `id` | INTEGER PRIMARY KEY AUTOINCREMENT | no | Local row id. **Never exported, never used in file names.** |
| `uuid` | TEXT, UNIQUE | no | Random UUID v4, canonical lowercase. This is the receipt's permanent identity: it names the image directory, and ZIP export/restore uses it to detect duplicates (④). |
| `captured_at` | INTEGER | no | Epoch milliseconds (UTC) when the receipt was captured. A scan: when the scan is saved (the same clock reading as `added_at`). A gallery import (③a): the photo's own capture time when available, otherwise the import time. Not the transaction date (hard constraint 4). |
| `captured_utc_offset_min` | INTEGER | no | The phone's UTC offset in minutes at capture time, e.g. -300. Rule (c): without it, the local capture date cannot be recovered after the user travels or after a DST change. In SQL, ⑥ can compute the fallback sort date as `date(captured_at/1000 + captured_utc_offset_min*60, 'unixepoch')`. |
| `added_at` | INTEGER | no | Epoch milliseconds (UTC) when the receipt was added to the app (scan saved, or import time). Rule (c): once imports set `captured_at` to the photo's own time, the moment a receipt entered the app cannot be recovered later (owner decision to store both times). The list does not use it; it keeps sorting by `captured_at`. |
| `source` | TEXT | no | `'scan'` or `'import'` (`'import'` is used from ③a). Stored as explicit string constants, not Kotlin enum names, so renaming code never corrupts data. Rules (b) and (c): the origin cannot be recovered later. |
| `note` | TEXT | yes | User note, editable from ③. A blank note is stored as NULL. Rule (b): adding it now saves a migration in ③. |

**Why an integer `id` plus a `uuid`, instead of only a UUID primary key?**

- **UUID for identity.** Restoring a ZIP twice must not create duplicates (④), and a backup must restore onto another phone or a reinstall. An auto-increment number cannot guarantee either. The UUID can.
- **Integer primary key for SQLite.** Without an `INTEGER PRIMARY KEY`, SQLite's hidden `rowid` may change on `VACUUM`. Full-text search in ⑦ most simply uses Room's `@Fts4(contentEntity = ...)`, which links search rows by `rowid`. An integer primary key makes `rowid` stable, keeps foreign keys small, and makes navigation arguments simple.
- **Rule:** `id` is local only and never leaves the database. `uuid` is the identity used in files and backups.

### Table `receipt_pages`

| Column | Type | Null | Notes |
|---|---|---|---|
| `id` | INTEGER PRIMARY KEY AUTOINCREMENT | no | Local id. |
| `receipt_id` | INTEGER, FK → `receipts.id` **ON DELETE CASCADE** | no | |
| `page_index` | INTEGER | no | 0-based page order, as the scanner returned it. |
| `file_name` | TEXT | no | Only the file name, e.g. `3f2c…e1.jpg` (random lowercase UUID + known extension). The full path is always derived as `filesDir/receipts/<receipts.uuid>/<file_name>` by `ReceiptFiles` (section 3). |

### Indices

- `UNIQUE(receipts.uuid)`
- `UNIQUE(receipt_pages.receipt_id, page_index)`. This also covers the foreign-key column, so Room does not warn about it.

**Why pages are their own table:** a receipt has 1..n pages. ③ swipes through pages, ⑤ runs OCR per page (per-page OCR text and status can be added to this table later), and ④ exports per file.

**Why only a file name, never an absolute path:**

- `filesDir` can resolve to a different absolute path on another device, user profile or restore.
- A relative layout lets a ZIP export (④) mirror the on-disk tree exactly, and lets restore work anywhere.

**Why random file names instead of `page1.jpg`:** a later change (re-scan, replace a page) can never collide with an existing file or with a file still waiting for cleanup.

**What is deliberately left out:**

- No `updated_at`. Step ② does not need it, and ④'s restore merges by `uuid` instead of comparing edit times. When note editing lands in ③, the coordinator proposes to the owner whether to add it (backfill = `added_at`).
- No `mime_type`. The type follows from the file name's validated extension; a second column would be a second source of truth.
- No index on `captured_at`. A personal receipt list is small enough to sort without one; an index can be added later by migration if needed.
- No `page_count` column. It is derived with `COUNT(*)`, which avoids two sources of truth.
- No width/height/hash. They can be read from the file when needed, and ZIP entries already carry CRC32 for corruption checks in ④.
- No `transaction_date`, merchant or total. These come in ⑥, as separate `extracted_*` and `manual_*` columns (hard constraints 4 and 5).

### Room settings

- Room 2.8.5. `@Database(version = 1, exportSchema = true)`. The Room Gradle plugin is configured with `room { schemaDirectory("$projectDir/schemas") }`, so `app/schemas/com.receiptvault.app.data.ReceiptDatabase/1.json` is committed.
- **No** `fallbackToDestructiveMigration` anywhere (hard constraint 8). Room then throws on a missing migration instead of wiping data; section 4 turns that into the database-error screen.
- Database file name: `receipt_vault.db`, in Room's default `databases/` directory.
- Room's default WAL journal mode stays on. Note for ④: export must checkpoint the WAL, or copy through Room, before reading the file.
- Room enables `PRAGMA foreign_keys=ON` automatically for entities that declare a foreign key, so the CASCADE takes effect.
- DAO:
  - `observeReceiptList(): Flow<List<ReceiptListItem>>`: a single query that projects each receipt's columns, its thumbnail file name (the page with the lowest `page_index`) and its page count (`COUNT(*)`), ordered by `captured_at DESC, id DESC` (newest first, with a deterministic tie-break). No `@Relation` loading of all pages. In ⑥ the order becomes "transaction date, falling back to capture date".
  - `insertReceiptWithPages(...)`, which runs in one `@Transaction`.
  - `countByUuid(uuid)`, used by the failed-insert cleanup (section 3).

### How later steps build on this

| Step | Use of the v1 schema | Migration needed |
|---|---|---|
| ③ detail/notes/delete and ③a import | `note` and `source='import'` already exist. Pages are ordered by `page_index`. Delete removes the row (pages CASCADE), then the directory. Import (③a) reuses `createReceipt(uris, source)`, extends `ReceiptFiles`' list of known extensions, sets `captured_at` to the photo's own capture time when available (otherwise the import time) and `added_at` to the import time. Whether to add `updated_at` is proposed to the owner. | none expected (one `ADD COLUMN` if `updated_at` is approved) |
| ③b Maestro | Maestro drives the real gallery import with test images pushed to the emulator's gallery, so the tests exercise the real save code. No hidden injection hook. | none |
| ④ ZIP export/restore | ZIP layout mirrors `receipts/<uuid>/<file_name>` next to a versioned data JSON. Restore merges by `uuid` (restoring twice gives no duplicates), never deletes local receipts and never silently overwrites local manual values. Local `id`s are re-assigned on restore. | none expected |
| ⑤ OCR | Adds OCR status and text columns (per page and/or per receipt) with defaults such as `ocr_status='pending'`, so receipts saved in ② to ③a are OCR'd retroactively by WorkManager. | v1→v2 `ADD COLUMN`s + test; pre-migration backup to `filesDir/db-backups/` must exist first |
| ⑥ extraction | Adds `extracted_*` / `manual_*` columns (date as ISO `YYYY-MM-DD` TEXT, amounts as integer minor units, to be decided in ⑥'s plan). The fallback sort uses `captured_at + captured_utc_offset_min`. | `ADD COLUMN`s + test |
| ⑦ FTS | An FTS table with `contentEntity` over a table with a stable integer `rowid`. The tokenizer choice is decided in ⑦. | add FTS table + test |

### Schema guards and migration test harness

There is no migration yet, but the harness is set up now so later steps only add test cases:

- `room-testing` is added.
- The exported schemas are made visible to Robolectric unit tests. The Room plugin wires them only to instrumented tests by default. Preferred: a unit-test-only source (test assets/resources of the unit-test source set), so the schema JSON never ships in the APK. If only debug assets turn out to work, that is done consciously and stated in the PR description.
- `DatabaseSchemaTest` creates the v1 database from `1.json` with `MigrationTestHelper`, inserts a row with raw SQL, opens it with the real `ReceiptDatabase` class (Room validates the schema), and reads the row back. This proves the committed JSON matches the entities and the database opens without data loss.
- `SchemaIdentityHashTest` (plain JUnit) pins Room's `identityHash` for every released schema version in `app/schemas/`. A released version's hash never changes; changing an entity without a new version fails this test.
- Optional: a CI step `git diff --exit-code app/schemas` after the build, so a schema JSON regenerated but not committed turns CI red.

---

## 3. On-disk layout and the save flow

```
filesDir/
  receipts/<receipt-uuid>/<page-file-uuid>.jpg   committed images (only place images live)
  staging/<receipt-uuid>/...                     in-progress saves; wiped synchronously at app start
databases/receipt_vault.db (+ -wal, -shm)        Room
cacheDir/mlkit_docscan_ui_client/...             scanner's own output; we delete the files we copied
                                                 after the commit; never wiped at startup
```

`filesDir/db-backups/` (copy of the database before a schema upgrade, hard constraint 8) is not needed in ②; it must exist before the first schema version bump.

One directory per receipt means delete (③) is one recursive delete, and export (④) maps 1:1 onto ZIP entries. Nothing is ever written to MediaStore or external storage (hard constraint 2). Thumbnails in ② are decoded on the fly by Coil into memory, so there are **no derived files** to keep in sync. If a later step ever writes derived files, they go inside the receipt's own directory so that deleting the receipt deletes them too (hard constraint 6).

### `ReceiptFiles`: one place for every path

A single `ReceiptFiles` function builds and validates every receipt path; nothing else concatenates paths:

- The receipt `uuid` must be a canonical lowercase UUID (`UUID.fromString(s).toString() == s`).
- `file_name` must be `<lowercase-uuid>.<ext>` with `ext` from a known list (`jpg` in ②; ③a extends the list for imported formats).
- The resolved canonical path must stay inside `filesDir/receipts/`.
- Deleting the scanner's temporary files uses the same kind of containment check: only `file://` URIs whose canonical path is inside our own `cacheDir` are deleted; content URIs (③ import) are never touched.
- Any violation throws before a file is read, written or deleted.

### Save flow

Function: `ReceiptRepository.createReceipt(sources: List<Uri>, source)`. It runs in an application-scoped coroutine on `Dispatchers.IO`, serialized by a `Mutex`.

0. **At app start**, `filesDir/staging/` is wiped synchronously while `AppContainer` is created (in `ReceiptVaultApp`), before any save can start. (Acceptable alternative: run the wipe under the same `Mutex` as `createReceipt`, before the first save.) Nothing else is wiped at startup.
1. Generate `uuid` and one random file name per page through `ReceiptFiles`. Read the current time and the UTC offset from an injected `Clock`, so tests can control them. That one reading is stored as `added_at` and, for a scan, also as `captured_at`.
2. Create `filesDir/staging/<uuid>/`.
3. For each page:
   - Copy `contentResolver.openInputStream(uri)` into the staging file. This works for both `file://` and `content://` URIs, so ③a import reuses it.
   - Call `FileOutputStream.fd.sync()` before closing.
   - The shared save path requires only that the file is non-empty. Scans additionally get a decode check (`BitmapFactory` with `inJustDecodeBounds` must give width and height > 0). Imports (③a) skip the decode check here, because their checks depend on the image type (for example, `BitmapFactory` cannot decode AVIF on Android 11).
4. Move `staging/<uuid>` to `receipts/<uuid>` with `Files.move(..., ATOMIC_MOVE)` (available on every supported Android version), or with `renameTo` whose result is checked (`false` is a failure). Both are in `filesDir`, so the move is atomic. Then fsync the `receipts/` directory so the rename survives a power loss.
5. Right before the insert, re-check that every page file in `receipts/<uuid>/` exists and is non-empty.
6. Insert the `receipts` row and all `receipt_pages` rows in **one Room transaction**.
   - If the re-check or the insert fails: query `countByUuid(uuid)`. Delete `receipts/<uuid>` only if the query succeeds and shows no row with that uuid. If the query itself fails, leave the directory ("leak rather than lose"). Report failure.
   - Right before the transaction (and once at the start of the save), the save re-checks the database status under the `Mutex`. If it is FAILED, nothing is inserted and no cleanup query runs: files already in `receipts/<uuid>` stay, and the scanner's output stays in `cacheDir`.
7. Only after the commit: best-effort delete of the scanner's temporary files (containment check above).

### Failure and crash analysis

| Crash/failure point | Result | Handling |
|---|---|---|
| During steps 2–3 (copy) | Partial files in `staging/` only, no DB row. User never saw "saved". | The next app start wipes `staging/`. The scan must be redone. The copy takes well under a second, so this window is small. |
| Copy error (storage full, unreadable URI, empty file, undecodable scan) | Exception before step 4 | `staging/<uuid>` is deleted. Message "Could not save the receipt". No row is created. |
| Move fails (step 4) | Nothing in `receipts/` | `staging/<uuid>` is deleted; failure message. |
| Between step 4 and the commit of step 6 (crash) | A complete directory in `receipts/` with no row (an "orphan") | Left alone (see below). It wastes some space but loses nothing, and is extremely unlikely. |
| Re-check or insert fails (steps 5–6) | Directory in `receipts/`, no row | Deleted only after a successful query shows no row with that uuid; otherwise kept. |
| After the commit | Saved | The scanner's cache files may survive a crash. They are in our private `cacheDir`, and Android clears the cache under storage pressure. |

The database row is always written **after** the files are complete and re-checked. So there is never a receipt row pointing at missing images (the "broken receipt" case). The worst case is unreferenced files on disk.

**Why there is no automatic sweep of unreferenced `receipts/` directories.** A sweep that deletes every directory without a matching row would be the single most dangerous piece of code in the app. If the database were ever empty or unreadable (a bug, a half-finished restore in ④, a future migration mistake), it would silently delete every image. The rare orphan from a crash is harmless by comparison. Startup cleanup therefore deletes only `staging/`, which by design never contains committed data. Step ③'s delete follows the same principle: delete the row first, then the directory, and accept a rare leak over any chance of loss.

**Process death and cancellation:**

- The save is launched in an application-scope `CoroutineScope(SupervisorJob() + Dispatchers.IO)` owned by `AppContainer`, not `viewModelScope`. Leaving the screen does not cancel it.
- The ViewModel exposes `isSaving` and one-shot error events for the UI.

---

## 4. Scanner integration

**Library:** `com.google.android.gms:play-services-mlkit-document-scanner:16.0.0` (the only stable release, 2025-09-29).

### Options

```kotlin
GmsDocumentScannerOptions.Builder()
    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)   // decision D3
    .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG) // JPEG only, no PDF
    .setGalleryImportAllowed(false)                                 // decision D2
    // no setPageLimit: no app page limit (decision D4)
    .build()
```

### Launch

1. **First scan only:** show the one-time hint (decision D7). A "hint shown" flag is kept in app-private storage; after "OK" the launch continues.
2. `GmsDocumentScanning.getClient(options).getStartScanIntent(activity)` returns a `Task<IntentSender>`.
3. On success, launch it with `rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult())`, using `LocalActivity` from activity-compose 1.13 to get the activity.
4. `getStartScanIntent` fails only when Google Play services is missing or older than version 233900000 (`MlKitException` code 14), or on a low-RAM device. Then the snackbar "Document scanner is not available. It needs an up-to-date Google Play services." is shown. No crash, no receipt.
5. A missing scanner module does **not** fail here: Google's screen downloads it. If that download fails (for example offline), Google's screen returns `RESULT_CANCELED`, which cannot be told apart from a user cancel, so it is handled as a cancel. The one-time hint covers this case.
6. **Double-launch guard:** `ExtendedFloatingActionButton` has no `enabled` parameter, so the button is not disabled. Instead, Scan taps are ignored while a launch is in progress or the scanner is open. A running save does not block a new scan; saves are serialized by the `Mutex`.

### Result

- If `resultCode != RESULT_OK`, or `GmsDocumentScanningResult.fromActivityResultIntent(data)` is null, or `pages` is empty → do nothing. This is the "Cancel creates no receipt" acceptance criterion.
- Otherwise, map `pages.map { it.imageUri }` (in the scanner's order) to `createReceipt(uris, SOURCE_SCAN)`.
- This decision logic is a small pure function so it can be unit-tested.

### Play services availability

- The scanner UI and models live in Google Play services (the "FEATURE_DOCSCAN_UI" module), which downloads them on first use. That download is done by Play services, not by our app ("fully offline" covers our app only; CLAUDE.md, hard constraint 1).
- Phones without Google Play services cannot scan at all. Gallery import in ③a is their path in.

### Process death while the scanner is open

- Our activity may be destroyed while the scanner screen is in front ("Don't keep activities" or low memory).
- `rememberLauncherForActivityResult` re-registers under a saveable key after recreation, so the result is still delivered.
- After a process restart, the scanner's delegate activity copies the results into `cacheDir/mlkit_docscan_ui_client/`, and the copy starts immediately. **Never add a startup wipe of that directory**; it would delete those results.
- If the process dies **during** the short copy, the scan is lost (section 3). The user simply rescans.

### Database-open failure

- The database is opened at app start, before the home screen reads it. If opening fails (for example a newer schema version left by a newer build, for which Room has no downgrade path), the app shows a full-screen `DatabaseErrorScreen` instead of crashing: "Receipt Vault could not open its receipts. Do not uninstall the app: uninstalling deletes all receipts. Install the newest build. If that does not help, keep the app installed and report the problem." The same screen is shown when SQLite reports the file as corrupt (DECISIONS.md, D9 entry).
- The error path never deletes, recreates or modifies the database file. Once the status is FAILED, no save writes to the database (see step 6 below).

### Activity code

- Only `MainActivity` and a thin `ui/home/ScanLauncher` composable touch ML Kit classes.
- `HomeScreen` stays stateless: it takes `receipts`, `isSaving`, `onScanClick` and the hint-dialog state and callbacks.

### What "original image" means here

The scanner returns its processed result (cropped, deskewed, optionally filtered). It does not expose the raw camera photo. That processed JPEG is stored **byte-for-byte** as the receipt's original, with no re-encoding, so quality is not lost.

---

## 5. Hard-constraint compliance

### Constraint 1: no network permission. Verified by downloading the AARs.

Manifests merged in by the scanner's dependency tree (versions as resolved from its POM):

| Artifact | Adds |
|---|---|
| `play-services-mlkit-document-scanner:16.0.0` | `GmsDocumentScanningDelegateActivity` (not exported), no permissions |
| `com.google.android.datatransport:transport-backend-cct:2.3.3` | **`INTERNET`**, **`ACCESS_NETWORK_STATE`**, and the `TransportBackendDiscovery` service with meta-data `backend:com.google.android.datatransport.cct.CctBackendFactory` |
| `com.google.android.datatransport:transport-runtime:2.2.6` | **`ACCESS_NETWORK_STATE`**, `JobInfoSchedulerService`, `AlarmManagerSchedulerBroadcastReceiver` |
| `com.google.mlkit:common:18.11.0` | `MlKitInitProvider`, `MlKitComponentDiscoveryService`, no permissions |
| `play-services-base:18.5.0`, `-basement:18.4.0`, `-tasks:18.2.0`, `firebase-components`, `firebase-encoders-json`, `transport-api` | no permissions |

So the scanner **does** pull in both forbidden permissions through Google's telemetry transport ("datatransport", which ML Kit uses to upload usage logs). Planned handling in `app/src/main/AndroidManifest.xml`:

```xml
<uses-permission android:name="android.permission.INTERNET" tools:node="remove" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" tools:node="remove" />

<!-- Unregister ML Kit's telemetry upload backend so telemetry events are dropped before they are
     stored or scheduled (see risk R1). -->
<service android:name="com.google.android.datatransport.runtime.backends.TransportBackendDiscovery"
         android:exported="false">
    <meta-data android:name="backend:com.google.android.datatransport.cct.CctBackendFactory"
               tools:node="remove" />
</service>
```

`JobInfoSchedulerService` and `AlarmManagerSchedulerBroadcastReceiver` are kept (not removed).

**Why also unregister the backend:**

- `transport-runtime`'s `SchedulerConfig` calls `JobInfo.Builder.setRequiredNetworkType(...)` (confirmed in its bytecode).
- For apps targeting API 34+, Android throws `SecurityException` from `JobScheduler.schedule` with a network constraint if `ACCESS_NETWORK_STATE` is missing. We target 37.
- The call probably runs on the library's `SafeLoggingExecutor`, which logs and swallows exceptions. But relying on that is fragile.
- With the CCT backend unregistered, `DefaultScheduler` sees "Transport backend 'cct' is not registered" and drops the event (that string is in the 2.2.6 bytecode). So no job is ever scheduled and no telemetry queue builds up.
- Scanning itself does not depend on telemetry.

**Guards:**

1. `ManifestPermissionsTest` (Robolectric, merged manifest) is tightened from "not INTERNET / ACCESS_NETWORK_STATE" to an **allowlist**. The requested permissions must be a subset of `{ com.receiptvault.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION }`, which androidx.core adds. Any new permission from any future library then fails the test and gets a conscious review. Implementation order: first add the dependency without the removals and see the test go red, then add the removals and see it go green. This proves the test actually catches the library.
2. A second test asserts that the merged manifest's `TransportBackendDiscovery` service has no meta-data whose name starts with `backend:`.
3. CI's existing `aapt2 dump permissions` step keeps checking the final APK.

**Limitation:** the scanner screen runs inside Google Play services, a separate app with its own permissions. It may use the network on its own, to download the scanner module or for its own telemetry. Our app's process has no network permission (decision D1).

### Other constraints

| # | Constraint | How step ② complies |
|---|---|---|
| 2 | Images only in `filesDir` | Copied from the scanner's cache output to `filesDir/receipts/`. Nothing goes to MediaStore or external storage, and no `FileProvider` is added. Tested by checking file locations. |
| 3 | Save first, recognize later | ② has no OCR. The save path does no recognition at all, so ⑤ cannot block saving. |
| 4 | `captured_at` separate from transaction date | `captured_at` (plus offset) exists now. The transaction date arrives in ⑥ as its own columns. The list sorts by `captured_at` until then. |
| 5 | Extracted vs manual values | Nothing extracted yet. ⑥ adds separate columns. |
| 6 | Deleting deletes files | No delete in ②. The one-directory-per-receipt layout makes ③'s delete a single recursive delete. |
| 7 | No cloud backup | Unchanged. The database and `filesDir` stay excluded by `data_extraction_rules.xml` (domains `database`, `file` and `root`). |
| 8 | No data loss on upgrade | `exportSchema`, committed `1.json`, no destructive fallback, migration harness and identity-hash guard in place; database-open failures show a screen and never touch the file. |

---

## 6. Libraries and build (exact stable versions, verified 2026-11-27 against dl.google.com / repo1.maven.org)

| Library | Version | Why | Notes |
|---|---|---|---|
| `com.google.android.gms:play-services-mlkit-document-scanner` | **16.0.0** | Scanner | Only stable release. Permissions handled as in section 5. |
| `androidx.room:room-runtime` / `room-compiler` (KSP) / `room-testing` | **2.8.5** | Persistence + migration tests | Stable since 2026-09-09. See the note below on Room 3. |
| Room Gradle plugin `androidx.room` | **2.8.5** | `schemaDirectory` for exported schemas | |
| KSP plugin `com.google.devtools.ksp` | **2.3.14** | Room annotation processing | KSP 2.3.x versions are independent of the Kotlin version. 2.3.14 was released 2026-11-13. If it misbehaves with AGP 9.5.3 built-in Kotlin, fall back to 2.3.13. |
| `io.coil-kt.coil3:coil-compose` | **3.6.3** | Thumbnail decoding from local files | No permissions in `coil-android`, `coil-core-android` or `coil-compose-core-android` manifests (checked). **Do not add `coil-network-*`**, which would need INTERNET. |
| `androidx.lifecycle:lifecycle-runtime-compose` | **2.11.1** (existing `lifecycle` ref) | `collectAsStateWithLifecycle` | |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test` (test) | **1.11.0** | `runTest` | |

**Not added:** Navigation (one screen in ②), WorkManager (⑤), `kotlinx-coroutines-play-services` (a listener on the Task is enough).

**Room 2.8.5 vs Room 3.0.3.** Room 3 is a new major version: package `androidx.room3`, driver-only, stable since 2026-07-01. Recommendation: **Room 2.8.5**, because it is mature and well documented, it is what the implementing and reviewing agents know best, and its `MigrationTestHelper` under Robolectric is a well-trodden path. Moving to Room 3 later is a code change on the same SQLite file, verified with migration and open tests at that time.

**Version numbers (decision D8):** CI sets `versionCode` = `github.run_number` and `versionName` = `"<semantic>-run<N>-<sha7>"` (currently `0.1.0`; the semantic part only changes on real releases). Local builds default to `versionCode` 1. The run number only grows, so every CI APK installs as an update, and the version shown in the phone's app info identifies the exact build.

---

## 7. Tests

All tests run with `./gradlew assembleDebug testDebugUnitTest`.

| Test | Kind | Proves |
|---|---|---|
| `ManifestPermissionsTest` (extended) | Robolectric | Permission allowlist. `TransportBackendDiscovery` has no `backend:*` meta-data. |
| `ReceiptFilesTest` | JUnit/Robolectric | Accepts canonical lowercase UUIDs and `<uuid>.jpg`; rejects uppercase or non-canonical UUIDs, unknown extensions, `..`, separators and any path that resolves outside `filesDir/receipts/`; refuses to delete scanner files outside `cacheDir` or non-`file://` URIs. |
| `ReceiptRepositoryTest` | Robolectric | Fake JPEGs in `cacheDir` → `createReceipt` → files exist under `filesDir/receipts/<uuid>/` with identical bytes; rows have correct `uuid`, `page_index`, `file_name`, `source`, `captured_at`, offset and `added_at` (fixed `Clock`; a scan's `added_at` equals its `captured_at`); `staging/` is empty; the scanner's cache files are deleted. Nothing is written outside `filesDir`. |
| `ReceiptRepositoryFailureTest` | Robolectric | One unreadable URI, a 0-byte file, or a non-image file on the scan path → no row, no `receipts/<uuid>`, `staging` cleaned. A page file missing at the pre-insert re-check → no row. A forced insert failure → the directory is removed when the uuid query shows no row, and **kept** when the uuid query also fails. |
| `StartupCleanupTest` | Robolectric | A leftover `staging/x` is deleted synchronously when `AppContainer` is created, before a save can start. **An unreferenced `receipts/<uuid>` directory is NOT deleted**, and **`cacheDir/mlkit_docscan_ui_client/` is NOT wiped** (guards against anyone later adding a dangerous sweep). |
| `ReceiptPersistenceTest` | Robolectric | Save, close the database, build a new database instance on the same file → the receipt and its pages are still there (simulates kill and reopen). |
| `DatabaseSchemaTest` | Robolectric + `MigrationTestHelper` | `1.json` matches the entities, the database opens, rows survive (every column, including `added_at` different from `captured_at`). Harness for future migrations. |
| `SchemaIdentityHashTest` | JUnit | The pinned `identityHash` of every released schema version matches `app/schemas/`. |
| `DatabaseOpenFailureTest` | Robolectric | A database file with a newer `user_version` → the error state is shown, no crash, and the file is byte-for-byte unchanged. |
| `ScanResultHandlingTest` | JUnit | The pure result-mapping function: cancelled, null result or zero pages → no save; N pages → N URIs in order. |
| `HomeViewModelTest` | Robolectric | The list flows from the database, newest first, with thumbnail = lowest `page_index` and the page count from the projection; `isSaving` toggles; a save error emits a one-shot message; a second Scan tap during a launch is ignored; the first-scan hint is shown once. |
| `HomeScreenTest` (updated) | Compose/Robolectric | The empty state is unchanged; the list shows rows with date and page-count text (`<plurals>`); the Scan FAB calls the callback; the hint dialog's OK continues. The old "Toast" test is replaced, because the Toast is gone. |
| `HomeScreenScreenshotTest` (extended) | Roborazzi | `home_empty_light/dark` (existing), plus `home_list_light/dark` (3 receipts, 1 and 3 pages), `home_saving_light/dark` (progress bar), `home_scan_hint_light/dark` (one-time hint) and `database_error_light/dark`. Coil gets `LocalInspectionMode` (preview handler) so thumbnails are deterministic; locale and time zone are fixed so dates are deterministic. Every PNG is opened and checked for layout, clipping and dark-mode contrast. |

**Manual only** (Robolectric cannot run Google Play services):

- The real scanner UI and multi-page flow, and the module download on first use.
- Actual JPEG output from the scanner.
- Process death while the scanner is open.
- That scans do not show up in the gallery.
- That there is no crash from telemetry with the permissions removed.
- The "scanner not available" message (needs a phone without an up-to-date Google Play services) and the database-error screen (covered by tests and screenshots only).

---

## 8. Manual test on device (for the PR description)

Any paper document works if no receipt is at hand.

1. Install the CI APK `ReceiptVault-debug-runN-<sha>.apk` **over** the existing app. It must install as an update, with no uninstall. Open it: you see "Receipts" and "No receipts yet".
2. Open phone **Settings → Apps → Receipt Vault**. The version looks like `0.1.0-runN-<sha>` with the same run number and commit as the APK file name. While there, open **Permissions**: no permissions are listed (not even Camera).
3. With Wi-Fi or mobile data on, tap **Scan**. A one-time hint about the first scan needing the internet appears; tap **OK**. Google's scanner opens. If it shows a download or closes without scanning, wait a minute on Wi-Fi and tap Scan again (Google Play services downloads the scanner, not our app).
4. Scan a receipt, tap **+ / Add page** and scan a second page, then tap **Save/Done**. You are back in the app and a new row appears at the top with a thumbnail, today's date and time, and "2 pages".
5. Tap **Scan** again: the hint does not appear again. Scan a single-page receipt. It appears above the previous one with "1 page".
6. Tap **Scan**, then press back or close the scanner without saving. No new row appears and no message is shown.
7. Swipe Receipt Vault away from Recents and reopen it. Both receipts are still there. Optionally restart the phone and check again.
8. Open Google Photos / Gallery and the Files app (Images, Recent, Downloads, Documents). None of the scanned pages appear.
9. Turn on **Airplane mode** and scan another receipt. It saves normally. Turn Airplane mode off.
10. Switch the phone to **dark mode**. The list is readable, and the thumbnails and text are not clipped. Rotate the phone and check that the list is still fine.
11. Use the app for a while and leave it idle for a few minutes; it must not crash in the background (checks risk R1 on Android 14+).
12. Optional (advanced): Developer options → turn on **"Don't keep activities"**, scan a receipt and save. It still appears. Turn the option off again afterwards.

---

## 9. Decisions

| # | Decision | Status |
|---|---|---|
| D1 | Scanning is done by **Google Play services** (a separate Google app that may use the network for its own download and telemetry). Our app has no network permission, and its own ML Kit telemetry is stripped. Phones without Play services cannot scan (they will use gallery import from ③a). | Accepted (approved by the owner with this plan). There is no fully offline, open-source scanner of comparable quality without big extra work. |
| D2 | Gallery import **inside the scanner** (`setGalleryImportAllowed`) | Off (coordinator decision). Gallery import is step ③a with its own design (multiple images as one receipt). |
| D3 | Scanner mode: FULL (auto-crop, filters, ML cleanup of stains/fingers) vs BASE (crop only) | FULL (coordinator decision): Google's default, best-looking receipts. The user can still choose the "original" filter inside the scanner. |
| D4 | Page limit per receipt | None (coordinator decision): long receipts may need several pages. |
| D5 | Schema scope | Only columns this step needs, V0 features CLAUDE.md lists, and irrecoverable facts (section 2); `updated_at`, `mime_type` and the `captured_at` index are left out. OCR/extraction columns come in ⑤/⑥ with tested migrations. |
| D6 | List order and row content in ② | Newest capture first. Row = first-page thumbnail + date/time + page count. No "Saved" message on success (the new row is the feedback); messages only on errors. |
| D7 | One-time hint before the first scan that the first use needs the network (for Google Play services' download) | Agreed by the owner. |
| D8 | CI version numbers: `versionCode` = run number, `versionName` = `"<semantic>-run<N>-<sha7>"`, local `versionCode` 1 | Coordinator decision, part of this plan. |
| D9 | Database-open failure, corruption or a failing list query shows the "do not uninstall" screen instead of crashing; nothing is written while it is shown | Coordinator decision, part of this plan; corruption handling (never delete the file) is an owner decision (see `docs/DECISIONS.md`). |

---

## 10. Risks and open questions

- **R1 Telemetry with stripped permissions.** Removing `INTERNET` / `ACCESS_NETWORK_STATE` from a library that expects them is a supported technique, but an unusual configuration for Google's code. Unregistering the CCT backend should stop ML Kit telemetry before it reaches `JobScheduler`. This must still be confirmed on a real Android 14+ phone (no crash after several scans, and after leaving the app idle). If a crash ever appears, fixing it goes on the step-② branch.
- **R2 Play services dependency.** De-Googled or Huawei phones cannot scan. The first scan on a fresh phone needs Play services to download the module while online; offline, Google's screen returns as if cancelled (covered by the one-time hint).
- **R3 KSP + AGP 9.5 built-in Kotlin.** KSP must support AGP's built-in Kotlin (no `org.jetbrains.kotlin.android` plugin). The latest KSP 2.3.x should, but this is confirmed only by the first build. The fallback is an earlier 2.3.x. Do **not** add the Kotlin Android plugin.
- **R4 Room schemas in Robolectric tests.** The Room Gradle plugin adds schemas to instrumented-test assets only. They must also be made visible to unit tests, preferably through a unit-test-only source (section 2), otherwise `MigrationTestHelper` cannot find `1.json`.
- **R5 Orphan directories** from a crash between the move and the DB commit, or from a failed insert whose uuid query also failed, are left on disk on purpose (section 3). Open question for later: a manual "repair storage" tool. Not proposed now.
- **R6 Storage size.** Scanner JPEGs are roughly 0.3–2 MB per page. Nothing is compressed further, by design ("save the original"). Fine for personal use, but it is worth knowing for ④'s ZIP size.
- **R7 Time zones.** Display uses the phone's current time zone. The stored offset preserves the capture-time local date for ⑥'s fallback sort. Confirm in ⑥'s plan.
- **R8 Scanner cache files.** If the app crashes before cleanup, scanner JPEGs can stay in our private `cacheDir`. They remain app-private, and Android clears the cache under storage pressure. They are never wiped at startup (section 4). Acceptable.
- **R9 Room 2 vs 3.** See section 6. Recommendation: Room 2.8.5 now.

---

## 11. To record in `docs/DECISIONS.md` after approval

The step-② PR adds these entries:

- The schema rule (needed now / V0-fixed / irrecoverable facts only), and why `updated_at`, `mime_type` and the `captured_at` index were left out.
- `uuid` = identity, `id` = local only.
- Relative file names only, built and validated by `ReceiptFiles`.
- The file layout (`receipts/<uuid>/`, `staging/`, scanner cache never wiped at startup).
- No automatic sweep of `receipts/`; a failed insert deletes its directory only after a query shows no row ("leak rather than lose").
- The scanner telemetry/permission removal.
- Scanner options D2–D4, version numbers D8, and the database-error screen D9.
