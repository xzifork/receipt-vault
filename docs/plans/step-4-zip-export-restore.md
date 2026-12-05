# Step ④ "ZIP export / restore (SAF)": plan

Done; superseded where `docs/DECISIONS.md` says otherwise.

**Status: approved by the owner (2026-11-29) and implemented on this branch; implementation notes and deviations in section 17.**

- Branch: `feat/4-zip-export-restore`, started from `main` after step ③c was merged (PR #6). This file is committed as `docs/plans/step-4-zip-export-restore.md` on that branch.
- Builds on step ② (`ReceiptFiles`, the `uuid` identity, "leak rather than lose"), step ③ (`storageMutex`, delete markers in `filesDir/pending-deletes/`, `finishPendingDeletes()`, the non-symlink-following delete in `FileTrees`), step ③a (the two-phase save with `staging/`, `commitStaging`, `ImageFormats` and the header check, `captured_at == added_at` meaning "no photo time") and step ③c (`deleted_at`, `updated_at`, the conditional permanent delete, the 30-day purge, `TrashRetention`, the trash-time floor, and section 7 of its plan, which proposed how backups treat the trash).
- **This step writes the first files the owner keeps outside the phone, and its restore writes into the owner's real vault.** The archive format is frozen the moment the owner holds one backup: every later app version must keep restoring it. Implementation subagent: opus, **xhigh** (data safety: export/restore). Review subagent: opus, high. See section 16.
- Acceptance criteria: `docs/ROADMAP.md`, step ④. Every "Input:" and "Decided:" note of step ④ is resolved in section 2.
- **No new library.** Platform and existing APIs only: `java.util.zip` (ZIP and ZIP64), `android.util.JsonWriter` / `JsonReader` (streaming JSON), the Storage Access Framework (`ActivityResultContracts.CreateDocument` / `OpenDocument`, `DocumentsContract`). No foreground service, no wake lock, no WorkManager (section 6.1).
- **No schema change** (section 10): Room stays at version 2; only DAO queries are added.
- **No new permission** (owner decision, Q3 b): the manifest and `ManifestPermissionsTest` stay unchanged.
- **No push to back up** (owner decision, 2026-11-29): there is no reminder of any kind; anything that simply helps the owner while exporting or restoring stays (section 13, item 12).

---

## 1. What the owner will see on the phone

1. **⋮ menu on the list** (owner-approved placement): **"Export backup"**, **"Restore from backup"**, a divider, then **"Trash"** as before. There is no reminder, no "last export" line and no notification (owner decision).
2. **Export backup** opens Android's own "save as" screen with a suggested name such as `receipt-vault-backup-2026-12-02-1403.zip`. The owner chooses where it goes (Downloads, a USB stick, a cloud folder: Android lists what the phone offers; the app never chooses) and taps Save. Saving over an existing file is allowed (owner decision); Android's save screen asks before it replaces one.
3. A **progress dialog** "Exporting backup" shows what it is doing ("Reading receipts…", "Saving the backup file…", "Checking the saved file…"), a progress bar, "120 MB of 1.2 GB", "Keep the app open until it is done.", and **Cancel**. The screen stays on meanwhile.
4. **When it is done:** "Backup saved. 120 receipts (3 of them in the trash), 300 pages, 1.2 GB. The saved file was read back and checked. Keep a copy somewhere other than this phone, such as a computer. The backup is not encrypted: anyone with the file can see every receipt and note." **OK**. If some image could not be read on the phone (a rare damaged page), one more line says so: "1 page could not be read and is not in the backup."
5. **If it fails or is cancelled:** "Backup not saved. Export again. Nothing on this phone was changed." plus "The unfinished file was deleted." (or "An unfinished file named … may be left where you saved it. Delete it: it is not a complete backup." when the deletion did not work), and a short code to report.
6. **Restore from backup** opens Android's "open" screen. After picking a file, a short "Reading backup…" dialog (nothing is changed), then the **question**:
   > **Restore from this backup?**
   > Backup from 2 Dec 2026, 14:03 · 120 receipts.
   > 3 receipts are not on this phone and will be added. This can include receipts deleted after this backup was made.
   > 4 receipts on this phone differ from the backup; the phone's version will be kept. *(only when there are any)*
   > Receipts already on this phone keep their notes, dates and trash state; only missing or damaged pages are repaired from the backup. Nothing is deleted.
   > Needs 12 MB of storage; 3.4 GB is free.
   > **Cancel** / **Restore**
7. A **progress dialog** "Restoring backup" ("Checking the backup… 120 MB of 1.2 GB", then "Adding receipts… 2 of 3"), "Keep the app open until it is done.", and **Cancel**. The screen stays on meanwhile.
8. **The summary:** "Restore finished. 3 receipts added (1 of them to the trash). 117 already on this phone." and, when they occur: "2 pages repaired from the backup.", "4 receipts differ from the backup; the phone's version was kept.", "1 not restored: deleted by the 30-day trash rule.", "2 could not be restored (damaged in the backup, or could not be saved). Restore the same backup again to try them once more." **OK**.
9. **A file that cannot be restored** (not a Receipt Vault backup, made by a newer version, damaged index data, not enough storage, unreadable): found while "Reading backup…", before the question; one dialog "Can't restore this file", the reason, and "Nothing on this phone was changed."
10. Restored receipts look exactly as before: same dates (including "Photo taken …" / "Imported …"), note, pages and order; a restored receipt from the trash is back in the trash with the days it had left.
11. Restoring the same file twice adds nothing the second time.
12. **Not in this step:** a reminder to back up (not planned), encrypted backups (an idea), automatic or scheduled backups, keeping an export running after leaving the app, exporting selected receipts only (an idea, next to multi-select), an in-app view of a backup's contents, keeping a backup's differing version of a receipt (④d's version history), any change to a receipt on the phone other than repairing its missing or damaged pages.

All user-visible text lives in `strings.xml` (section 8); the wording above may be polished in review. No runtime permission is requested.

---

## 2. The roadmap's notes for ④, and how this plan resolves them

| Roadmap note (step ④) | Resolution |
|---|---|
| Input: `format_version`; restore accepts all older versions | **Confirmed** (3.8): an integer, 1 now; every released version keeps a frozen reader and a committed fixture archive whose restore is tested forever. |
| Decided: `format_version` independent of the app version | **Honored** (3.8). Also independent of the Room schema version. |
| Input: every non-recomputable column and all original images | **Confirmed** (3.3): every Room column is mapped; only local row ids are left out (local by design, ②). Each page's file name is exported as its stable page id (owner decision). Every page file of every receipt, trash included. |
| Input: from ④ on, every schema change updates export/restore with a round-trip test | **Confirmed and guarded**: `ArchiveColumnCoverageTest` fails when a Room column has no archive mapping (11); a CLAUDE.md rule is proposed (14.4). |
| Input: merge by `uuid`, never delete local receipts, never silently overwrite local manual values | **Confirmed, made stricter:** the phone wins for every value and the trash state of a receipt that already exists (owner decision); the summary says how many differ from the backup (5.9). The only change restore makes to an existing receipt is repairing a missing or damaged page file from a verified copy of the same page (owner decision, 5.6). |
| Input: the phone test never requires uninstalling | **Confirmed** (12). |
| Input: export only Room data (datatransport keeps its own database) | **Confirmed** (3.7): rows are read through Room's DAO, never as database files. |
| Input: documented, versioned, plain JSON + original images, `uuid` identity, ISO-8601 with offsets, extracted and manual values separate | **Confirmed** (3): `README.txt` documents every field; v1 has no extracted or manual values yet, and the README states that later versions keep them in separate fields (⑥ note, 14.2). |
| Input: layout `README.txt`, `manifest.json`, `receipts.json`, `receipts/<uuid>/<n>.<ext>`; images byte-for-byte | **Confirmed** (3.1): `<n>` is the 1-based page number; images are STORED (no ZIP compression), byte-for-byte. |
| Input: backup reminder, state in preferences | **Not planned** (owner decision, Q1): no reminder, no stored last-export time; recorded in `docs/IDEAS.md` as not planned (section 7). |
| Input: summary of added / already present, and that merging brings back receipts deleted after the backup | **Confirmed and extended** (5.9): also repaired pages, receipts that differ, "deleted by the 30-day rule" and "could not be restored"; the question before restoring already shows how many will be added (with the "can include receipts deleted after this backup" sentence) and how many differ (1, item 6). |
| Input: large archives: progress, background and screen off, ZIP64, verified archive, storage shown | Progress: a bar, the phase and the sizes (6.2). Background and screen off: **changed** (owner decision, Q3 b): the job runs while the app is open, the screen stays on, and leaving the app may stop it safely (6.1). ZIP64: yes (3.6). Verified: the whole written file is read back and compared (4.5). Storage: the sizes in the progress dialogs and the export's result, and the space needed and free in the restore question; no standing storage display (section 7). |
| Decided: backups include receipts in the trash | **Honored** (3.3, 5.4). |
| Decided: "Export" and "Restore" in the list's ⋮ menu next to "Trash" | **Honored** (1, item 1). |
| Input (from ③c): `updated_at` / `deleted_at` exported; trashed receipts exported with images; restore adds a missing one with the archive's `deleted_at`; expired ones not restored and counted; never changes local trash state; `pending-deletes/` and `db-backups/` never exported; round-trip test includes the trash | **Confirmed**, all of it (3.3, 3.7, 5.4, 11). |
| Decided (from ③a): `captured_at == added_at` preserved exactly | **Honored**: millisecond-exact times (3.4), tested (11). |
| Input (from ③): `pending-deletes/` never exported; a receipt with a marker but no row is not exported; the start-up rule when restore re-creates a marked uuid; restore's file-and-row work takes `storageMutex` | **Confirmed** (3.7, 5.5, 5.7), plus the two leftover cases the input did not name (a directory without a row, with or without a marker; 5.7). |
| Note from ② ("export must checkpoint the WAL, or copy through Room") | **Resolved**: export reads through Room, so the write-ahead log's contents are included and no database file is copied. |

---

## 3. The archive format (`format_version` 1)

### 3.1 Layout and entry order

```
receipt-vault-backup-2026-12-02-1403.zip
├── README.txt                      what this file is, every field, how to check it (plain English)
├── manifest.json                   format id, format_version, exported_at, app version, counts
├── receipts.json                   every receipt and its pages
└── receipts/
    └── <receipt-uuid>/
        ├── 1.jpg                   page 1, the stored file byte for byte
        ├── 2.png                   page 2
        └── …
```

- **Order inside the ZIP:** `README.txt`, `manifest.json`, `receipts.json`, then the images, receipt by receipt in `receipts.json` order and page by page. Restore reads the archive as a stream (5.3), so the index must come before the images. This order is also the alphabetical order (`R` < `m` < `r`, and `receipts.json` < `receipts/`), but an archive unzipped and zipped again by a desktop tool often does not keep it (tools add entries in directory-listing order, add `__MACOSX/` entries, or put everything under a top-level folder); restore then refuses it before touching anything, and the README says to keep the ZIP file exactly as exported.
- No directory entries are written (they are not needed); restore ignores them.
- All names are ASCII.

### 3.2 `manifest.json`

```json
{
  "format": "receipt-vault-archive",
  "format_version": 1,
  "exported_at": "2026-12-02T14:03:12.345+01:00",
  "app_version_name": "0.1.0-run61-1a2b3c4",
  "app_version_code": 61,
  "receipt_count": 120,
  "trashed_receipt_count": 3,
  "page_count": 300,
  "image_bytes": 1288490188
}
```

| Field | Meaning | Restore checks |
|---|---|---|
| `format` | Always `receipt-vault-archive`: tells a backup from any other ZIP. | Exact string, else "not a Receipt Vault backup". |
| `format_version` | Integer, 1 for this step (3.8). | JSON integer, 1 ≤ value ≤ the app's current version; above: "made by a newer version"; below 1: damaged. |
| `exported_at` | When the export started, with the phone's UTC offset at that time. | Valid time (3.4); shown in the question. |
| `app_version_name`, `app_version_code` | The exporting app (from `PackageManager`, no build change). Information only. | Types only. |
| `receipt_count`, `trashed_receipt_count`, `page_count`, `image_bytes` | Totals of `receipts.json`. | Must equal the totals of `receipts.json`. |

Every field is required; an unknown field means the file is damaged (a v1 reader knows all v1 fields, and a newer version is refused before its fields matter). Because JSON key order is not guaranteed, the reader first reads the whole (≤ 64 KiB) manifest into name/value pairs, checks `format` and `format_version`, and only then rejects unknown or missing fields, so a newer manifest with new fields is reported as "made by a newer version", never as damaged.

### 3.3 `receipts.json`, identity, and every Room column

```json
{
  "receipts": [
    {
      "uuid": "3f2c0d6e-8b1a-4c1e-9f0a-2b7c5d4e1a90",
      "source": "import",
      "captured_at": "2026-11-20T18:41:07.000-05:00",
      "added_at": "2026-11-28T13:03:12.345Z",
      "updated_at": "2026-11-28T13:05:40.002Z",
      "deleted_at": null,
      "note": "Hardware store\nwarranty 2 years",
      "pages": [
        {
          "id": "a71e44d2-0c35-4f5b-8e0e-6d1f2b9c3e10",
          "file": "receipts/3f2c0d6e-8b1a-4c1e-9f0a-2b7c5d4e1a90/1.jpg",
          "bytes": 1834221,
          "sha256": "9b74c9897bac770ffc029102a200c5de…"
        }
      ]
    }
  ]
}
```

Receipts are listed in local row-id order (the order they were added to this phone), so a restore inserts them in the same relative order and receipts with the same capture time keep their order in the list (its tie-break is `id DESC`). Written with `JsonWriter`, indented by two spaces, UTF-8 without BOM. Every key is always present; only `note` and `deleted_at` may be `null`.

**Identity (owner decision).** A receipt is its `uuid`. A page is its receipt's `uuid` plus its page `id`: the random UUID part of its stored file name (`<id>.<ext>`), set when the page is saved and never changed, so a page can be matched between a backup and the phone (5.6). The SHA-256 is only for checking bytes, never identity: two pages with the same bytes are still two pages.

**Every column of schema version 2:**

| Room column | In the archive | On restore |
|---|---|---|
| `receipts.id` | Not exported (local only, ②). Sets the order of `receipts`. | A new id (`AUTOINCREMENT`), in archive order. |
| `receipts.uuid` | `uuid` | The same; canonical lowercase UUID required (`ReceiptFiles.isCanonicalUuid`), unique in the file. |
| `receipts.captured_at` | The instant of `captured_at` | Exact epoch milliseconds. |
| `receipts.captured_utc_offset_min` | The offset of `captured_at` | Offset in whole minutes. |
| `receipts.added_at` | `added_at` (UTC) | Exact milliseconds. |
| `receipts.source` | `source`: `"scan"` or `"import"` | One of `ReceiptSource.ALL`, else that receipt is damaged. |
| `receipts.note` | `note`, a string or `null` | Through `ReceiptRepository.normalizeNote` (trimmed, blank → NULL); unchanged for anything the app wrote, because stored notes are already normalized. |
| `receipts.updated_at` | `updated_at` (UTC) | Exact. |
| `receipts.deleted_at` | `deleted_at` (UTC) or `null` | Exact; an expired one is not restored (5.4). |
| `receipt_pages.id` | Not exported (local). | New. |
| `receipt_pages.receipt_id` | Implied by nesting. | The new receipt's id. |
| `receipt_pages.page_index` | Position in `pages` (0-based); the entry is `<position + 1>.<ext>`. The export sorts each receipt's pages by `page_index` (`@Relation` returns them in no particular order, as `ReceiptDetailViewModel` already handles). | The same position. |
| `receipt_pages.file_name` | `id` (its UUID part) plus the extension of `file` | Exactly `<id>.<ext>`, built by `ReceiptFiles.pageFileName(id, ext)`. |
| The page file's bytes | `receipts/<uuid>/<n>.<ext>`, STORED; `bytes` and `sha256` of the file | Byte-identical (checked by size and SHA-256). |

`ArchiveColumnCoverageTest` (section 11) reads the current schema JSON and fails when a column is missing from this mapping, so ⑤–⑦ cannot add a column without deciding how the archive treats it.

A receipt whose pages are all unreadable (4.3) is still exported with `"pages": []`: its dates and note are data. Restore accepts it; the receipt screen already shows a placeholder for a receipt without pages.

### 3.4 Times

- **Format:** ISO-8601 with exactly three fraction digits and an offset: `2026-11-20T18:41:07.000-05:00`; offset zero is written `Z`. Writer pattern `uuuu-MM-dd'T'HH:mm:ss.SSSXXX`; years 0001–9999.
- **`captured_at`** is written with the receipt's own recorded offset (`captured_utc_offset_min`), so the string is the local capture time and restore recovers both columns from it.
- **`added_at`, `updated_at`, `deleted_at`** are instants the app records without an offset, so they are written in UTC (`Z`): an offset invented at export time would carry no information.
- **`exported_at`** uses the phone's offset at export (information for people).
- **Restore is strict:** an offset is required, at most three fraction digits (no sub-millisecond part), an offset with seconds or beyond ±18:00 is rejected. Every value round-trips to the same epoch milliseconds, so `captured_at == added_at` (an import without a photo time, ③a) stays true after a restore, and a photo time stays different. The app only ever stores offsets within ±14:00; a receipt with a time or offset outside what the format can hold is left out of the export and reported (4.3), never changed.
- `TimeCodec` (pure Kotlin, plain JUnit tests) is the one place that formats and parses these strings.

### 3.5 Images: byte for byte, STORED, with checksums

- **Decision: STORED (ZIP method 0) for images, DEFLATE for the three text files.** JPEG, HEIC, WebP and PNG are already compressed (DEFLATE would save about 1 % and cost CPU on every export and restore); STORED entries keep the stored bytes visible as they are, a damaged byte only damages its own image, and every ZIP tool reads them.
- `ZipOutputStream` needs a STORED entry's CRC-32 and size before it writes the entry. They come from a first read of each file (4.3), so the local header holds the real size and CRC and there is no data descriptor, which `ZipInputStream` needs for STORED entries.
- **SHA-256 per page** in `receipts.json` (`sha256`, 64 lowercase hex digits) and its size (`bytes`). The ZIP's CRC-32 catches accidental damage; SHA-256 is what restore and the export's check compare, and lets a person check a file with `sha256sum`. It is computed when the export reads the file (the known gap in 4.3).
- Nothing is decoded or re-encoded: EXIF, orientation and every other byte stay as stored (③a: "the original is the record").

### 3.6 ZIP details

- `java.util.zip.ZipOutputStream`, which writes ZIP64 records by itself when the archive passes 4 GB or 65,535 entries. Single images never come near 4 GB, so local headers never need ZIP64 sizes; only the central directory and its end record do.
- Entry times are set to `exported_at` (they carry no meaning; restore ignores them).
- Restore accepts STORED and DEFLATE entries (an archive zipped again by a desktop tool may deflate images); any other method, encryption, or a STORED entry with a data descriptor makes the file unreadable from that point (5.3).

### 3.7 What is never exported

Only Room rows (read through the DAO) and the page files those rows name. Therefore never: local row ids; `filesDir/pending-deletes/` (a receipt with a delete marker but no row has no row to export; one whose row still exists is an intact receipt and is exported); `filesDir/db-backups/`; `filesDir/staging/`; files in a receipt directory that no page row names; `cacheDir` (scanner output); `AppPreferences` (`receipt_vault_prefs`); other databases in `databases/` (Google's datatransport) and the Room database file itself.

### 3.8 `format_version` policy

- An integer, written only in `manifest.json`. Version 1 is this step's format.
- **It changes whenever the archive's content or meaning changes** (a field added, removed or read differently, a new file). Values are never reused. The README lists every version and what changed. It does not follow the app version or the Room schema version: a schema change that adds only recomputable data might not change the archive, and an archive change does not need a schema change. ④d's page editing and version history will need a new version (14.2).
- **The writer writes only the current version.**
- **Fixed for every future version:** an archive always starts with (an optional `README.txt` and then) `manifest.json`, which always holds `format` and `format_version`, so every older app can still recognize a newer backup and say "made by a newer version" instead of "not a Receipt Vault backup".
- **Restore accepts every version from 1 to the current one.** Each released version keeps its own frozen reader (like a Room `Migration`): a newer reader converts an older archive into the current in-memory model with explicit, documented values for what the older format did not have. Each released version has a committed fixture archive (synthetic content only, never personal data) under `app/src/test/resources/archives/`, for example `format-v1.zip`, generated once by that version's code; its restore test asserts every value and stays forever (like `v1-from-main.db`).
- **A newer version is refused before anything is touched:** "This backup was made by a newer version of Receipt Vault. Install the newest version, then restore it again." Reason: an older app cannot know which new fields hold data (for example ⑥'s manual totals); restoring without them would add receipts that miss those values, and because a later restore never overwrites a receipt that already exists (the phone wins), the loss would become permanent.

### 3.9 `README.txt`

A plain-English description, written for a person or a future desktop viewer (see "Desktop access" in `docs/IDEAS.md`): what the file is; the layout; every field of `manifest.json` and `receipts.json` with its meaning; times and offsets; that `captured_at == added_at` for an import means "no photo time was found"; receipt and page identity; the trash (`deleted_at`, the 30-day rule, how restore treats it); how to check an image with `sha256sum`; that restore adds receipts missing on the phone, repairs missing or damaged pages of receipts on the phone and changes nothing else; "do not change files inside: restore checks every one"; **that the archive is not encrypted, so anyone with the file can read every receipt and note**; the version history.

- Source: `app/src/main/assets/archive/README.txt`, copied into every archive as it is. It is the format's documentation, not in-app UI text, so it is English and not in `strings.xml` (like code comments and docs; translating a format specification would create a second, diverging specification). Coordinator decision, recorded in `docs/DECISIONS.md` by the step-④ PR.
- `ArchiveReadmeTest` fails when a key the writer emits is not mentioned in the README, or when the README's current version differs from the writer's.

---

## 4. Export

### 4.1 Flow

```
⋮ → Export backup
  → CreateDocument("application/zip"), suggested name receipt-vault-backup-<local yyyy-MM-dd-HHmm>.zip
  → no URI (Back): nothing happens
  → ArchiveJobs.startExport(uri)              one job at a time (6.3), in the app scope (6.1)
       1. snapshot   permanent deletes paused; all rows in one read transaction (4.2)
       2. pre-read   every page file once: size, CRC-32, SHA-256 (4.3)
       3. write      README, manifest, receipts.json, images (4.4); permanent deletes resume
       4. verify     read the whole written file back and compare (4.5)
       5. success    result dialog
     any failure or Cancel: delete the unfinished document (4.6); result dialog
```

A launch failure of the save screen shows "No app is available to save files", like the photo picker's (③a).

### 4.2 A consistent snapshot without blocking saves

- **Rows:** `ReceiptDao.allReceiptsWithPages()` (new: `@Transaction`, `SELECT * FROM receipts ORDER BY id` with the `@Relation` pages), so all rows and page rows come from one point in time, read through Room (the write-ahead log's contents included). Changes after that moment (a note edit, a move to the trash, a new receipt) are not in this backup.
- **Files: only a permanent delete can remove the files of a receipt that still has a row** (Delete permanently, Empty trash and the 30-day purge, all through `deletePermanently`). `finishPendingDeletes()`, the cleanup of a failed save and restore's leftover rule (5.7) delete only directories whose row a query has just proved gone, so never the files of a snapshot row. Saves only add new directories; note writes, moves to the trash and restores from the trash change one column and no file. A restore's page repair (5.6) replaces files, but export and restore never run at the same time (6.3).
- **Therefore an export pauses permanent deletes and nothing else.** `ReceiptRepository` gets a second lock, `permanentDeleteGate`. `deletePermanently` takes it for each target, before `storageMutex` (lock order: gate, then `storageMutex`; nothing takes them the other way round). `withPermanentDeletesPaused { … }` holds the gate from before the snapshot until the last image is written; the verify step no longer needs it. Saves, note writes, moves to the trash and restores from the trash never wait for an export. A purge running at start-up waits per receipt until the write step ends (it then deletes as usual). In practice nothing else can wait: the export's dialog covers the app.
- Alternative rejected: holding `storageMutex` for the whole export. Simpler, but a save's commit would wait behind a long export to a slow destination, against ③a's rule that slow I/O never blocks saves.
- Alternative rejected: copying the files into app storage first. It doubles the space and time and is not needed.

### 4.3 First read of every page file

For each page row, in snapshot order: `ReceiptFiles.pageFile(uuid, fileName)` (validated, as everywhere), then one read that yields the size, CRC-32 and SHA-256. Progress counts these bytes.

- **A missing, empty or unreadable page file** (only after a damaged storage or ③'s accepted power-loss edge case) does not stop the backup: that page is left out of the archive, the receipt keeps its other pages (renumbered without a gap; each keeps its page id), and the result says "N pages could not be read and are not in the backup". The archive is always self-consistent: every page it lists is in it. A backup that could never complete because of one damaged page would be worse than one that leaves out what the phone itself can no longer show.
- **A page row whose file name fails `ReceiptFiles`' validation** is treated like an unreadable page: left out and counted. **A receipt row that cannot be written in the format** (a uuid that is not canonical, so its directory cannot be built and restore would refuse it; a time or offset outside 3.4) is left out with its pages and counted as "N receipts could not be read and are not in the backup", so the archive stays restorable. Neither can occur in practice; both are logged with the row id, so a bug is seen without making every backup fail.
- **A backup that left out pages or receipts is still reported as saved:** it holds everything the phone can still read. Its result says how many pages and receipts were left out.
- **Known gap (owner decision: deferred to ④d).** The app does not store a page's SHA-256 when the page is saved; the export computes it from the file as it is now. A page that was damaged on the phone before the export is therefore exported with the hash of its damaged bytes, and nothing can tell. ④d adds a stored per-page SHA-256 (a schema change), and the export then compares every page against it.

### 4.4 Writing

- **Saving over an existing file is allowed** (owner decision). Android's save screen asks before it replaces a file, so the owner has confirmed it. If such an export fails, the earlier backup in that file is gone (it was being replaced); the message says the backup was not saved and to export again, and nothing on the phone changes.
- `contentResolver.openOutputStream(uri, "wt")` (write and truncate); when the provider refuses `"wt"`, `"w"`. A provider whose `"w"` does not truncate leaves old bytes at the end of a replaced file; the check (4.5) catches that, and the export fails and asks to export again (a new file name then works). Buffered, with a counting and hashing wrapper that computes the length and SHA-256 of the whole file as written.
- Entries in the order of 3.1. `receipts.json` is streamed by `JsonWriter` into its entry (never held as one string). A `receipts.json` above 64 MiB (about 60,000 receipts) fails the export with `export-too-large` instead of writing a file restore would refuse (5.3); that is far beyond a personal vault.
- Each image: a STORED entry with the size and CRC-32 from 4.3; the copy computes SHA-256 again and must equal 4.3's, else `export-changed` (a page changed or was damaged between the two reads).
- `finish()`, flush, then `fd.sync()` when the provider handed out a real file (best effort), then close. A failing close is a failure (some providers report write errors only then).

### 4.5 Verifying the written file

After closing, the export opens the document for reading (the save screen's grant includes reading) and reads it to the end:

1. **The whole file** must have the same length and SHA-256 as computed while writing. This covers every byte, including the central directory a stream reader never looks at, and leftover bytes of a replaced file.
2. **The structure,** with the same `ArchiveReader` restore uses (5.3), in verify mode: the manifest's values and the parsed `receipts.json` equal what was written, every expected image entry appears exactly once with the right size and SHA-256, ZIP CRC checks pass, and there is no other entry.

Only then is the export reported as saved. For a cloud destination the read-back may only check the provider's local copy (the upload happens later, in the provider app); the check proves what the provider accepted, not what reached its servers. A destination that cannot be read back right away fails the export (`export-verify`), because an unchecked backup is not worth keeping.

### 4.6 Failure, cancellation, cleanup

- **Cancel** cancels the job; the streams close.
- Any failure or cancellation while the app runs: close everything, then (not cancellable) `DocumentsContract.deleteDocument(resolver, uri)`, best effort. The result says "Backup not saved. Export again. Nothing on this phone was changed.", and either that the unfinished file was deleted or, when that did not work, its name (`OpenableColumns.DISPLAY_NAME`) so the owner can delete it.
- The gate is released in a `finally` block; nothing on the phone changes (an export never writes to the database or `filesDir`).
- Codes (identifiers for a report, not translated): `export-read` (snapshot read), `export-write`, `export-verify`, `export-changed`, `export-too-large`, `export-other`.

### 4.7 Crash or process death during an export

| When | Afterwards |
|---|---|
| Before writing starts | The save screen already created an empty file (or kept the replaced one); it stays. |
| While writing or verifying (also when Android ends the app after the owner left it, 6.1) | The unfinished file stays where the owner saved it (the app cannot delete it after its process ended). It was never reported as saved, and a restore of it adds only the receipts that are complete in it and counts the cut-off ones as "could not be restored" (or refuses it when the index itself is cut off; 5.9). |
| Nothing else | An export never writes to the database or `filesDir`; permanent deletes resume with the new process. |

---

## 5. Restore

### 5.1 Flow

```
⋮ → Restore from backup
  → OpenDocument(["application/zip", "application/x-zip-compressed", "application/x-zip", "application/octet-stream"])
  → no URI: nothing happens
  → ArchiveJobs.checkRestore(uri)       one job at a time (6.3), in the app scope (6.1); reads only README,
                                        manifest and receipts.json (5.2), plus one database query
       refused → error dialog, nothing touched
       valid   → the question of section 1, item 6, with its preview (below)
  → Restore tapped: ArchiveJobs.confirmRestore()
       phase A  read the whole archive again from the start; check everything; stage what will be
                added and the pages that will be repaired (5.3, 5.6)
       phase B  receipt by receipt under storageMutex: add, or compare and repair (5.5, 5.6)
       summary (5.9)
```

- **The pre-check** exists so the owner sees which backup it is and what will happen before anything changes, and so a wrong file, a newer version or a lack of space is reported before a long job starts. It reads only the index and `allReceiptsWithPages()` (the export's snapshot query), and computes in that one pass: the backup's date and receipt count; how many receipts will be added (not on the phone, not expired); how many receipts on the phone differ from the backup (the comparison of 5.4, made from the index and the rows, no file is read); and the space needed for the additions against the free space. How many pages would be repaired is not previewed, because finding out means reading every page file on the phone; the summary reports it (5.9).
- Phase A reads everything again from scratch: the question's counts are only a preview, and nothing from the pre-check is trusted later.
- The pending question is kept in memory only (like a pending multi-photo import, ③a); after a process death the owner picks the file again.
- A file opened from a cloud provider may first be downloaded by that provider; "Reading backup…" then takes longer, and Cancel works.

### 5.2 Checks before anything is touched

The pre-check (5.1) and phase A both make every check of this table; nothing in `receipts/`, `pending-deletes/` or the database is written until they have passed. Phase A writes only into `filesDir/staging/`, which never holds committed data and is wiped at every start (②).

| Check | When it fails |
|---|---|
| The file opens and is a ZIP stream | "The file could not be read" (unreadable) or "not a Receipt Vault backup" (garbage, empty file) |
| Before the first image entry: only `README.txt` and directory entries before `manifest.json`, then `receipts.json`; an image or any other entry earlier | "Not a Receipt Vault backup" at the first wrong entry, so a large foreign ZIP is rejected without reading it |
| `manifest.json` ≤ 64 KiB, strict JSON (3.2), `format` matches | Not a backup / damaged |
| `format_version` | Newer: "made by a newer version"; invalid: damaged |
| `receipts.json` ≤ 64 MiB, strict JSON: required keys, exact types (`JsonReader.peek()` before every value, because `nextLong()` would also accept a quoted number), no unknown or duplicate keys | Damaged |
| Every receipt: canonical uuid, unique; `source` known; times valid (3.4); `note` string or null; `pages` an array; each page: `id` a canonical uuid, unique within its receipt; `file` exactly `receipts/<uuid>/<position + 1>.<ext>` with `ext` in `ReceiptFiles.KNOWN_EXTENSIONS`; `bytes` an integer > 0; `sha256` 64 lowercase hex | Damaged |
| The manifest's counts equal `receipts.json`'s totals | Damaged |
| Free space: `filesDir`'s usable space ≥ the bytes of the receipts that will be added (not on the phone, not expired) + 100 MB | "Not enough free storage. Free up at least X" |

All of these refuse the whole file ("Nothing on this phone was changed"). When the index is valid but an image is damaged, only that receipt is affected (owner decision, Q2; 5.9).

### 5.3 Reading the stream safely

The archive is read once, front to back, with `ZipInputStream` over `contentResolver.openInputStream(uri)`. No random access (a provider may only offer a stream) and no local copy of the archive (it would double the space needed).

- **No path ever comes from the archive (zip-slip is impossible by construction).** The reader builds the expected entry names itself from the validated uuids, page positions and known extensions, and matches entries by exact string comparison. A staged page is written as `ReceiptFiles.stagingPartFile(uuid, id)` and renamed with `renameStagedPart(uuid, id, ext)`, both of which validate the uuid and page id; the entry's name is never used as a path. An entry named `../x`, `/x`, `receipts/<uuid>/../../x`, with backslashes or with a NUL can never match, so it is skipped like any unknown entry. On the phone (Android 14+, targetSdk ≥ 34), `ZipInputStream.getNextEntry()` itself throws a `ZipException` for names containing `..` or starting with `/` (the platform's zip-path-traversal guard, which is kept on); that is treated as a broken stream (it ends phase A). Robolectric runs the host JDK's `java.util.zip`, which skips them instead; both outcomes are safe, and the tests accept either.
- **Unknown entries after the index** (for example `__MACOSX/…` from a Mac) are skipped by reading through them; all skipped entries together (including `README.txt` and directory entries before the index) may hold at most 16 MiB, so a highly compressed decoy cannot keep the phone busy.
- **`manifest.json` and `receipts.json` are read to the end of their entries** (the ZIP CRC-32 is only checked when an entry is read to its end, and it is the only checksum these two files have), only whitespace may follow the JSON value (`peek()` must be `END_DOCUMENT`), and their UTF-8 is decoded with malformed input reported, not replaced, so a damaged byte in a note is caught instead of silently becoming U+FFFD. `JsonReader.skipValue()` is never used on archive input.
- **An expected image entry is read up to its declared `bytes` plus one byte.** More bytes than declared stops the reading of the whole archive at once (the rest is not decompressed; `closeEntry()`, which would read through it, is not used), so the bytes written to the phone can never exceed what `receipts.json` declares. Fewer bytes, a wrong SHA-256, a duplicate entry or a ZIP error (CRC, truncation, unsupported method) mark the affected receipt as damaged, and a broken stream ends phase A.
- **Each staged page** must match its size and SHA-256, and `ImageFormats.detect` on its first bytes must give the format its extension names (a `.jpg` must be JPEG); otherwise the receipt (or the repair, 5.6) is damaged. `readHeader` moves from `ReceiptRepository` into `ImageFormats` so both use it. **The phone-dependent header check (`hasImageBounds`) does not fail a restore:** a page that passes the checks above but whose header this phone cannot read is restored anyway (logged) and shows the existing "This page can't be shown" state. Reason: the SHA-256 proves the bytes are exactly what the app once stored, and refusing them would drop the original because of this phone's decoder; a save, by contrast, checks the header because a new file that no phone can read is not worth storing (③a). The scanner's "scanned pages are JPEG" rule is a save-time rule about the scanner's output and is not applied either: the archive records what was saved.
- Pages of a receipt may arrive in any order (a re-zipped archive may order `1.jpg, 10.jpg, 2.jpg`); a receipt is ready once every page of it has passed.
- **One failing page fails its whole receipt** (no partial receipts, ③a): its staging directory is deleted at once.
- Entries of receipts that will not be added are handled by 5.6 (receipts already on the phone) or read through without being written (expired receipts), bounded like expected entries (declared `bytes` + 1).
- **Staged pages are made durable like a save's copy** (`fd.sync()` per file, then the staging directory synced before the commit), so a power loss right after a commit cannot leave an empty or missing page.

### 5.4 Merge rules: the phone wins

| Receipt in the backup | On the phone | Result |
|---|---|---|
| Not in the trash | No receipt with this uuid | **Added** to the list. |
| In the trash, its 30 days not over (`!TrashRetention.isExpired(deleted_at, now)`) | No receipt with this uuid | **Added to the trash** with the backup's `deleted_at`, so it keeps the days it had left and the purge deletes it on time. |
| In the trash, its 30 days over | No receipt with this uuid | **Not restored**, counted as "deleted by the 30-day trash rule" (it would be purged at the next start anyway). |
| Any | A receipt with this uuid exists, in any state (list, trash, with a delete marker) | **The phone wins** (owner decision): no column and no trash state changes; counted as "already on this phone", and also as "differs from the backup" when any value of 3.3 or its list of page ids differs. Its missing or damaged pages are repaired (5.6). |

- Expiry is decided at commit time with the injected `Clock` (UTC), like the purge. A wrong clock has the effects ③c already accepted (A1).
- **Times in the future are restored as they are** (owner decision): a `deleted_at`, `added_at` or `updated_at` later than now (a phone whose clock was ahead) is kept. Accepted effect: through the trash-time floor (③c, 5.3), every receipt moved to the trash afterwards gets at least that time, so it stays in the trash longer than 30 days until the clock passes it, and a future `deleted_at` keeps that receipt in the trash longer. This is the safe direction (nothing is deleted early), and "Delete permanently" and "Empty trash" still work at any time.
- "Differs" is information only; nothing of the backup's version is kept. Once ④d's version history exists, a later `format_version` makes restore add the backup's differing state as an older version of the receipt instead (KeePass-style), so nothing is lost either way (14.2).
- A receipt deleted permanently after the backup was made is added again: that is how a merge by uuid works, and the question says so before restoring.
- Restore never deletes a local receipt or changes its rows; the only file change to an existing receipt is a page repair (5.6).

### 5.5 Adding one receipt: staging, then one commit

Phase A leaves each receipt that will be added complete in `filesDir/staging/<uuid>/` (named by the backup's uuid; saves use fresh random uuids, so they never collide), each page under its own file name `<id>.<ext>`. Before staging a receipt, a stale `staging/<uuid>/` (only possible from an earlier restore in the same process whose cleanup failed) is deleted with `FileTrees.deleteTree`; staging never holds committed data. A receipt without pages (3.3) gets an empty staging directory, so the commit creates its (empty) `receipts/<uuid>/` like for any other receipt. Phase B handles the receipts in archive order, each under `storageMutex` and, from the first file move on, not cancellable. New `ReceiptRepository.commitRestoredReceipt(staged)`, which shares the move, re-check, insert and cleanup code with the save's `commitLocked`:

1. Database FAILED or BACKUP_FAILED: stop phase B (the remaining staging is deleted; the error screen takes over).
2. A row with this uuid exists (`findWithPagesByUuid`): **already on this phone**. Compare it with the backup for the "differs" count, apply its staged page repairs (5.6), delete its remaining staging; nothing else is touched.
3. `receipts/<uuid>/` exists although no row has this uuid: the leftover rule (5.7); if it does not allow going on, **could not be restored**, and that directory stays untouched.
4. `commitStaging(uuid)`: one atomic rename into `receipts/`, then a directory sync.
5. Re-check every page file (a regular file with exactly its declared size) and the database status.
6. `insertReceiptWithPages(entity, pageFileNames)` with the backup's values (3.3), page file names included: receipt and pages in one transaction. The DAO's "at least one page" check moves to `createReceipt`, which already requires at least one source, so a restored receipt without pages (3.3) can be inserted.
7. A failure in 5 or 6: with the database FAILED, keep the files (no query may run); otherwise `removeUnreferencedReceiptDir(uuid)` (deletes the directory only after a query shows no row), exactly as a failed save (②).

Restore never writes or removes delete markers and never takes `permanentDeleteGate` (export and restore never run at the same time, 6.3). Because restore takes `storageMutex` for steps 2–7, it can never re-create a uuid between a permanent delete's row delete and its directory delete (③c, 4.3).

### 5.6 Repairing missing or damaged pages (owner decision)

A page on the phone is repaired from the backup when all of these hold:

- the same receipt `uuid` is on the phone, and it has a page row whose `file_name` is exactly the backup page's `<id>.<ext>` (the same page, 3.3);
- the phone's file for it is missing, or its SHA-256 differs from the SHA-256 the backup records;
- the backup's copy passes every check of 5.3 (size, SHA-256 as recorded, format matching the extension).

How:

- **Phase A:** when such a page's entry arrives, the phone's file is checked first (`ReceiptFiles.pageFile`, then a SHA-256 of the file). Equal: the entry is read through and nothing is written. Missing or different: the entry is staged like any page (5.3) into `staging/<uuid>/<id>.<ext>` and synced, after a free-space check for that page plus the 100 MB headroom (not enough space: that repair is counted as could not be restored).
- **Phase B, under `storageMutex`, not cancellable:** the row and the page row still exist, and the phone's file is still missing or different (checked again under the lock); then `receipts/<uuid>/` is created if it is missing (and `receipts/` synced), the staged file is renamed over the phone's file with `ATOMIC_MOVE` (on Android's file systems a rename replaces the old file in one step, so a power loss leaves the old or the new file, never a partial one; a test checks the replacement), and the receipt directory is synced. Counted as "page repaired from the backup".
- **Nothing else changes:** no column (not `updated_at`), no trash state, no other page. A delete marker is left as it is (the start-up rule keeps a receipt whose row exists). There is no quarantine folder (owner decision): the damaged file is replaced, because the backup's copy is proved to be the original by its SHA-256.
- **Not repaired:** a page whose id the phone does not have, or a phone page the backup does not have (the phone wins; ④d handles changed pages); a page whose backup copy is damaged (the receipt counts as could not be restored, its phone file is untouched); a receipt deleted permanently between phase A and phase B (nothing is written; restoring again adds it).
- **Why this is safe:** a page file never changes once saved (in ④; ④d keeps one page id per unchanged file, 14.2), so a phone file that differs from the backup's verified copy of the same page is damaged, and replacing it with that copy restores the original. Because of the known gap (4.3), a page that was already damaged when the backup was made is exported damaged and its hash matches, so it is not repaired; ④d's stored hash closes this.
- **Residual risk (accepted until ④d; behavior unchanged):** the rule trusts the backup's recorded hash, and because of the known gap (4.3) that hash may describe bytes that were already damaged on the phone when the backup was made. If such a backup is restored after the page was repaired from another (older) backup, or after the damage was otherwise undone, restore sees a difference and replaces the good file with the damaged bytes that backup recorded. Nothing tells the two apart until ④d stores each page's hash when it is saved; then a repair copy must also match that stored hash, which closes this.

### 5.7 A directory without a row, and delete markers

**The leftover rule.** `commitStaging` refuses to replace an existing directory. A `receipts/<uuid>/` without a row can exist after a process death between step 4 and step 6 of 5.5 (of a restore, or of the original save), after a power loss that rolled back an insert, or after an interrupted permanent delete. Unlike a save, a restore must use the backup's uuid, so without a rule that receipt could never be restored again. Under `storageMutex`, right after step 2's query proved there is no row:

- The directory must be a real directory (not a link), and every entry in it a regular file (no link, no subdirectory), **each byte-identical (SHA-256) to one of the pages being committed for this receipt.**
- Then it is deleted with `FileTrees.deleteTree` (and `receipts/` synced), and the commit continues.
- Otherwise nothing is deleted and the receipt counts as "could not be restored"; the reason is logged.

Why this is safe: a page file never changes once saved (5.6), so a leftover of this receipt holds the same bytes as its backup, and the rule deletes only files whose exact bytes are committed in the same step. Nothing unique can be lost. It is not a sweep: it looks only at the one uuid being restored, only after a successful query, and never at any other directory. The step-④ PR amends the "no automatic sweep" entry in `docs/DECISIONS.md` accordingly.

**Delete markers** (`filesDir/pending-deletes/<uuid>`):

| On the phone | What restore does | Afterwards |
|---|---|---|
| Marker, row exists | "Already on this phone"; pages may be repaired (5.6); nothing else changes. | Start-up rule as always. |
| Marker, no row, no directory (the delete finished except for the marker) | Adds the receipt; the marker stays. | **Start-up rule: "row exists → remove the marker only"**, so the next start keeps the restored receipt and only removes the stale marker. |
| Marker, no row, directory exists (an interrupted permanent delete) | The leftover rule: its files are this receipt's own pages, so they match, are replaced by the backup's copy, and the marker stays (then as above). If they do not match: "could not be restored", nothing touched. | Then the next normal start finishes that delete (`finishPendingDeletes`), and restoring again adds the receipt. |

`finishPendingDeletes()` runs only at start-up and under `storageMutex`. If it runs while a restore is in phase B, the lock orders them: before the restore's commit it finds no row and deletes what the marker names (nothing that belongs to a row); after it, it finds the row and removes the marker only. Both orders keep the restored receipt.

### 5.8 Crash or process death during a restore

| When | After the restart |
|---|---|
| Pre-check, question, phase A | Only `staging/` was written; it is wiped at the start. Nothing on the phone changed. |
| Phase B, between receipts | The receipts added and the pages repaired so far are complete; the rest are not done. Restoring the same file again does them; the others count as already on the phone. |
| Phase B, after the rename and before the insert's commit (milliseconds per receipt), or a power loss that rolls back an insert | `receipts/<uuid>/` without a row: invisible and harmless ("leak rather than lose", ②). The next restore of the same backup replaces it through the leftover rule (5.7). |
| Phase B, during a page repair | The atomic rename leaves either the old (damaged or missing) file or the backup's copy; restoring again repairs it if needed. |
| Phase B, a uuid with a delete marker | The start-up rule keeps the receipt (5.7). |

### 5.9 Result summary

Counts: **added** (and how many of them to the trash), **already on this phone**, **pages repaired from the backup**, **receipts that differ from the backup** (the phone's version was kept), **not restored: deleted by the 30-day trash rule**, **could not be restored** (a damaged or missing image in the backup, a leftover directory that did not match, not enough space for a repair, an I/O error while saving). Details go to the log, not to the dialog.

**Damaged backups (owner decision, Q2 a).** When the index (`manifest.json`, `receipts.json`) is valid but some images are damaged, missing or cut off (for example a file from an interrupted export, or bit rot on a USB stick), phase A still checks everything before phase B starts; phase B then adds every receipt whose pages all passed and makes every repair whose copy passed, and the summary counts the rest as "could not be restored". Restoring later from a good copy adds the rest without duplicates. An invalid index, a foreign file or a newer version restores nothing.

**Cancel** in phase A: everything staged is deleted; "Restore cancelled. Nothing was changed." In phase B: it stops after the current receipt; "Restore stopped: 40 of 117 receipts were added. Restore the same backup again to add the rest."

---

## 6. Running in the background, progress, one job at a time

### 6.1 Running while the app is open (owner decision, Q3 b)

- The job runs in `AppContainer.appScope`, so rotating the phone and the activity being recreated never stop it; its state lives in `ArchiveJobs` (6.2).
- While a job runs, the progress dialog keeps the screen on (`View.keepScreenOn`, the Compose form of `FLAG_KEEP_SCREEN_ON`, set while the dialog shows a running job and cleared when it ends), so the phone does not go to sleep during a long export or restore. The dialog says "Keep the app open until it is done."
- **No foreground service, no wake lock, no new permission.** Leaving the app (Home, another app, the power button) may pause or stop the job, because Android freezes or ends apps in the background. A paused job continues when the owner comes back. If Android ends the app: an export does not finish, its unfinished file stays where it was saved and was never reported as saved (4.7); a restore stops between receipts, what was added is complete, and restoring the same file again adds the rest (5.8). An export that fails while the app still runs is reported as failed and its file is deleted (best effort, 4.6).
- Alternative rejected (Q3 a, owner decision): a `dataSync` foreground service with a wake lock and three install-time permissions. It would keep long jobs running in the background; the owner chose to keep the app open instead.
- **WorkManager is not used:** it is not a dependency yet (it arrives with ⑤), it adds `ACCESS_NETWORK_STATE` (to be removed), `RECEIVE_BOOT_COMPLETED`, `WAKE_LOCK` and its own database, and its strength, retrying persisted work after a process death, does not fit here: a half-written export cannot be resumed, and retrying a restore unattended is not wanted.

### 6.2 Progress

- `ArchiveJobs.state: StateFlow<ArchiveJobState>` in `AppContainer`, so it survives rotation and the activity being recreated: Idle, Exporting(phase, bytes done, bytes total), ExportFinished(result), RestoreChecking, RestoreReady(preview), RestoreRefused(reason), Restoring(phase, done, total), RestoreFinished(summary). A finished state stays until the owner taps OK.
- Export: one bar across the first read, the write and the check (each counts the image bytes once), with the phase as text and the sizes. Restore phase A: bytes read of the declared total; phase B: receipts done of those in the backup.
- Updates are throttled (at most every 100 ms or 256 KiB).

### 6.3 One job at a time

`ArchiveJobs` starts a job only while it is Idle; the dialog covers the app while a job runs, so the menu cannot start a second one. Export and restore therefore never run together (which 4.2 and 5.5 rely on).

---

## 7. No backup reminder; sizes where they help (owner decision, Q1)

- No reminder of any kind: no "last export" line, no stored last-export time, no count of receipts added since, no banner, no notification. There is no push to back up (owner decision, 2026-11-29); a reminder is recorded in `docs/IDEAS.md` as not planned.
- **Storage:** sizes appear where they help: the progress dialogs ("120 MB of 1.2 GB"), the export's result ("1.2 GB"), and the restore question (the space needed and the free space). No standing "storage used" display is added.

---

## 8. Screens and strings

### 8.1 Screens

- **`HomeScreen`:** the ⋮ menu gets the two items and the divider (`HomeTestTags.MENU_EXPORT`, `MENU_RESTORE`), and callbacks `onExportClick` and `onRestoreClick`. Still stateless apart from whether the menu is open.
- **Launchers** (`com.receiptvault.app.ui.backup`, `BackupLaunchers.kt`): `rememberExportLauncher` (`CreateDocument("application/zip")`) and `rememberRestoreLauncher` (`OpenDocument`), built like `rememberImportLauncher`: created in `MainActivity` from the first frame, so a result delivered after the activity was recreated still arrives; a launch failure calls back instead of crashing. No persistable URI grant is taken.
- **`BackupViewModel`** (`ui/backup/`, activity-scoped like `HomeViewModel`, factory from `AppContainer`): receives the launchers' results, calls `ArchiveJobs`, maps `ArchiveJobState` (including the restore preview, held in memory) to the dialog's state, formats sizes (`Formatter.formatShortFileSize`) and dates.
- **`BackupDialog`** (`ui/backup/BackupDialogs.kt`, stateless): one composable for every state: progress (determinate or "Reading backup…" indeterminate, phase text, sizes, "Keep the app open until it is done.", Cancel; it keeps the screen on while a job runs, 6.1), the restore question with its preview (Cancel / Restore), the export result, the restore summary, and the error. It is shown by `AppContent` over every screen while the status is READY and a job state is not Idle; it cannot be dismissed by tapping outside or Back while a job runs (Cancel is the way out). If the database becomes FAILED during a restore, the error screen replaces everything, as for any other write.
- Icons: new vector drawables `ic_backup` (Material "backup") and `ic_backup_restore` (Material "settings_backup_restore"), Apache 2.0 like the existing ones.

### 8.2 Strings (all in `res/values/strings.xml`; wording may be polished)

| Name | Text |
|---|---|
| `home_menu_export` | Export backup |
| `home_menu_restore` | Restore from backup |
| `export_file_name` (`translatable="false"`) | receipt-vault-backup-%1$s.zip |
| `export_picker_unavailable` | No app is available to save files |
| `restore_picker_unavailable` | No app is available to open files |
| `export_title` | Exporting backup |
| `restore_title` | Restoring backup |
| `backup_phase_reading_receipts` | Reading receipts… |
| `backup_phase_writing` | Saving the backup file… |
| `backup_phase_verifying` | Checking the saved file… |
| `backup_phase_reading_backup` | Reading backup… |
| `backup_phase_checking` | Checking the backup… |
| plurals `backup_phase_adding` | Adding receipts… %1$d of %2$d (one/other on the total) |
| `backup_progress_size` | %1$s of %2$s |
| `backup_keep_open` | Keep the app open until it is done. |
| `backup_cancel` | Cancel |
| `backup_ok` | OK |
| `export_done_title` | Backup saved |
| plurals `export_done_message` | %1$d receipt (%2$d of them in the trash), %3$d pages, %4$s. The saved file was read back and checked. / … receipts … |
| `export_done_hint` | Keep a copy somewhere other than this phone, such as a computer. |
| `export_not_encrypted` | The backup is not encrypted: anyone with the file can see every receipt and note. |
| plurals `export_done_unreadable` | %d page could not be read and is not in the backup. / %d pages could not be read and are not in the backup. |
| plurals `export_done_skipped_receipts` | %d receipt could not be read and is not in the backup. / %d receipts could not be read and are not in the backup. |
| `export_failed_title` | Backup not saved |
| `export_failed_message` | Export again. Nothing on this phone was changed. |
| `export_failed_deleted` | The unfinished file was deleted. |
| `export_failed_file_left` | An unfinished file named %1$s may be left where you saved it. Delete it: it is not a complete backup. |
| `export_failed_file_left_unnamed` | If an unfinished file is left where you saved it, delete it: it is not a complete backup. (when the provider reports no name) |
| `export_cancelled` | Backup cancelled. |
| `backup_error_code` | Code: %1$s |
| `restore_confirm_title` | Restore from this backup? |
| plurals `restore_confirm_backup` | Backup from %1$s · %2$d receipt / … receipts |
| plurals `restore_confirm_adds` | %d receipt is not on this phone and will be added. This can include receipts deleted after this backup was made. / %d receipts are not … |
| `restore_confirm_nothing` | Every receipt in this backup is already on this phone. Nothing will be added. |
| plurals `restore_confirm_differ` | %d receipt on this phone differs from the backup; the phone's version will be kept. / %d receipts on this phone differ … |
| `restore_confirm_unchanged` | Receipts already on this phone keep their notes, dates and trash state; only missing or damaged pages are repaired from the backup. Nothing is deleted. |
| `restore_confirm_space` | Needs %1$s of storage; %2$s is free. |
| `restore_confirm_action` | Restore |
| `restore_done_title` | Restore finished |
| `restore_stopped_title` | Restore stopped |
| plurals `restore_done_added` | %d receipt added / %d receipts added |
| plurals `restore_done_added_trash` | (%d of them to the trash) |
| plurals `restore_done_present` | %d already on this phone |
| plurals `restore_done_repaired` | %d page repaired from the backup / %d pages repaired from the backup |
| plurals `restore_done_differ` | %d receipt differs from the backup; the phone's version was kept / %d receipts differ from the backup; the phone's version was kept |
| plurals `restore_done_expired` | %d not restored: deleted by the 30-day trash rule |
| plurals `restore_done_failed` | %d could not be restored (damaged in the backup, or could not be saved). Restore the same backup again to try once more. |
| `restore_stopped_message` | Restore the same backup again to add the rest. |
| `restore_cancelled` | Restore cancelled. Nothing was changed. |
| `restore_error_title` | Can't restore this file |
| `restore_error_not_backup` | This file is not a Receipt Vault backup. |
| `restore_error_newer` | This backup was made by a newer version of Receipt Vault. Install the newest version, then restore it again. |
| `restore_error_damaged` | This backup is damaged and cannot be restored. |
| `restore_error_unreadable` | The file could not be read. If it is stored online, make sure it is available, then try again. |
| `restore_error_no_space` | There is not enough free storage. Free up at least %1$s, then try again. |
| `restore_error_nothing_changed` | Nothing on this phone was changed. |

---

## 9. Data safety and hard constraints

| # | Constraint | How ④ complies |
|---|---|---|
| 1 | No network permission | No new library and no new permission: the manifest, `ManifestPermissionsTest` and CI's network check are unchanged, and restore and export never open a network connection (a cloud destination is the provider app's business, as the scanner is Play services'). |
| 2 | Images only in `filesDir` | Export writes only the archive, through SAF, to the place the owner picks (the constraint's exception). Restore writes images only into `filesDir/staging/` and `filesDir/receipts/`. |
| 3 | Save first, recognize later | Unchanged; restored receipts have no OCR state yet (⑤ queues them, 14.2). |
| 4 | Capture time vs transaction date | Both times are exported and restored exactly; no transaction date exists yet. |
| 5 | Extracted vs manual values | None yet; the README and the ⑥ note fix that later versions keep them in separate fields and that restore never overwrites values on the phone. |
| 6 | Permanent delete removes the files | Export never deletes. Restore deletes only staging and, with proof, a leftover directory of the uuid it commits (5.7); it replaces a missing or damaged page file only with a verified copy of the same page (5.6); no derived files are written. |
| 7 | No cloud backup | Unchanged: `allowBackup=false`, the extraction rules exclude everything; the ZIP export is the only way off the phone. |
| 8 | Upgrades never lose data | No schema change (section 10). |

Plus: a backup is **checked before it counts** (4.5); restore **validates before it touches anything** (5.2), **never deletes a local receipt or changes its rows** (5.4), and repairs only provably damaged page files (5.6); every file-and-row change keeps ②'s order (files complete, then the row) under `storageMutex`; FAILED and BACKUP_FAILED stop every restore write ("leak rather than lose").

---

## 10. Schema impact and code layout

**No schema change.** Room stays at version 2; no entity, column or index changes, so `SchemaIdentityHashTest`'s pins and `app/schemas/` stay unchanged and no migration or safety copy is involved. (④d's stored per-page hash is that step's schema change.)

Code-only changes:

- `ReceiptDao`: new queries `allReceiptsWithPages()` (the export's snapshot and the restore pre-check) and `findWithPagesByUuid(uuid)`. Queries do not change the identity hash.
- `ReceiptDao.insertReceiptWithPages`: its non-empty check moves to `createReceipt` (5.5).
- `ReceiptRepository`: `permanentDeleteGate` and `withPermanentDeletesPaused` (4.2), `commitRestoredReceipt` with the comparison, page repairs and the leftover rule (5.5–5.7); `readHeader` moves to `ImageFormats`.
- `ReceiptFiles`: `replacePageFile(uuid, fileName)` (validated: renames `staging/<uuid>/<fileName>` over `receipts/<uuid>/<fileName>` with `ATOMIC_MOVE`, creating the receipt directory when missing, and syncs).
- New package `com.receiptvault.app.data.archive` (`app/src/main/java/com/receiptvault/app/data/archive/`): `TimeCodec`, `ArchiveFormat` (constants, the v1 model and column mapping), `ArchiveWriter`, `ArchiveReader`, `ArchiveDocuments` (the SAF seam), `ArchiveExporter`, `ArchiveRestorer`, `ArchiveJobs` (the one-job state machine, held by `AppContainer`). The launchers, `BackupViewModel` and `BackupDialog` live in `com.receiptvault.app.ui.backup`. No service, no manifest change.

Because stored data keeps its shape, the phone test needs no upgrade checks; it still checks that the real receipts are unaffected by a restore, because restore writes into the real vault (section 12).

---

## 11. Tests

All run with `./gradlew assembleDebug testDebugUnitTest`. Every generated screenshot is opened and checked (layout, clipping, overlap, dark-mode contrast).

**Robolectric constraints and seams.** There is no system save or open screen under Robolectric, so the launchers stay thin and the flows are tested from `BackupViewModel`'s callbacks with a URI, as ③a's import is tested from `onImagesPicked`. The exporter and restorer reach the document through a small `ArchiveDocuments` class with replaceable functions (`openOutput`, `openInput`, `delete`, `displayName`), in the style of `DatabaseBackup`'s seams; the defaults use `ContentResolver`, `DocumentsContract` and `OpenableColumns`; tests pass functions over temp files, or use `ShadowContentResolver`'s registered streams for the `ContentResolver` path. `DocumentsContract.deleteDocument` needs a real provider, so only the seam is tested. `java.util.zip` under Robolectric is the host JDK's, not Android's; the phone test runs the real one at normal sizes. HEIC headers use the existing `hasReadableImageHeader` seam. Other seams: failing or corrupting streams, a replaceable `usableSpace`, a hook between `commitStaging` and the insert (to leave a leftover directory), and a blocking output stream (to hold an export in its write step).

| Test | Kind | Proves |
|---|---|---|
| `TimeCodecTest` | JUnit | Round trip of epoch milliseconds with offsets −05:00, +05:45, +14:00, zero (`Z`), `.000`, years 0001 and 9999; `captured_at` gives back both columns; rejects: no offset, four fraction digits, offset seconds, beyond ±18:00, malformed. |
| `ArchiveJsonTest` | Robolectric (`android.util.Json*`) | Writer output for a known model equals a committed expected JSON; reader: every required key, every type error (including a quoted number), unknown and duplicate keys, null rules, uuid, page id (canonical, unique within its receipt), source, page `file` names and extensions, sha256 form, count mismatches, size caps, malformed UTF-8, trailing content. |
| `ArchiveColumnCoverageTest` | Robolectric | Every column of every entity in the current schema JSON (`ReceiptDatabase.VERSION`) appears in the archive's column mapping; fails when a later step adds a column without deciding its archive treatment. |
| `ArchiveReadmeTest` | Robolectric | Every key the writer emits is named in `assets/archive/README.txt`; the README names the current `format_version`. |
| `ArchiveRoundTripTest` | Robolectric, real `ReceiptRepository` | A vault with: scans; an import whose `captured_at != added_at` with a negative offset; an import with `captured_at == added_at`; notes with line breaks, non-ASCII and emoji; a NULL note; a note edited later (`updated_at > added_at`); receipts with 1 and 3 pages in JPEG, PNG, WebP and HEIC; a receipt in the trash for 5 days; one whose 30 days are over but not yet purged. Export, check with `java.util.zip.ZipFile` (central directory valid) and the entry order, **wipe** (new container on empty `filesDir` and database), restore: **every column of every restored receipt and page equals the original** (all of 3.3, page file names included; only local row ids excluded), pages in the same order and **byte-identical files**, `captured_at == added_at` exactly where it was, the trashed receipt in the trash with its `deleted_at` and days left, the expired one not restored and counted, the list order identical. Summary counts as expected. |
| `ArchiveRestoreMergeTest` | Robolectric | **Restore twice → the second adds nothing**; rows and the file listing of `filesDir` identical; nothing counted as differing or repaired. A local receipt with a different note, moved to the trash, or with a delete marker and its row → unchanged, counted as present and as differing (the note case and the trash case each). A receipt deleted permanently after the export → added again with all its files. **Future times:** `added_at`, `updated_at` and `deleted_at` in the future → restored exactly; a receipt moved to the trash afterwards gets at least that time (the floor), and "Delete permanently" of it still works. |
| `ArchiveRestoreRepairTest` | Robolectric | For a receipt on the phone: a missing page file → replaced, byte-identical to the backup, counted as repaired; a page file with one flipped byte → replaced; the whole receipt directory missing (row present) → recreated and repaired; an intact page → untouched (same bytes, not rewritten), not counted; the backup's copy damaged → the phone's file untouched, counted as could not be restored; a page id the phone does not have, and a phone page the backup does not have → nothing; the receipt in the local trash or with a delete marker → repaired, its trash state, marker and every column unchanged; the receipt deleted permanently between phase A and phase B (seam) → nothing written; a failure between staging and the rename (seam) → the phone's file unchanged and staging wiped at the next start; the rename replaces an existing file atomically. |
| `ArchiveRestoreRejectTest` | Robolectric | Each refuses the whole file with its reason, both in the pre-check and in phase A (called directly), and afterwards the database, `receipts/`, `pending-deletes/` and `staging/` are unchanged (staging empty): random bytes; an empty file; a ZIP of photos (foreign; rejected at its first entry without reading the rest); `format` wrong; `format_version` 0, 2 (newer, also with unknown manifest fields), `"1"`; invalid `receipts.json` in each way of `ArchiveJsonTest`; metadata after an image; counts mismatch; not enough space (seam), with the amount to free; a truncated file inside the metadata. |
| `ArchiveRestoreDamageTest` | Robolectric | With a valid index: a flipped byte in one image; an image shorter and one longer than declared (the longer stops reading at declared + 1; bytes written never exceed declared); a missing image entry; a duplicate entry; PNG bytes in a `.jpg`; a file cut off in the images (as an interrupted export leaves it) → the intact receipts are added, the damaged ones counted, their staging deleted. **Kept:** a page whose size, SHA-256 and format match but whose header fails `hasImageBounds` (seam) → the receipt is added with that page, and its receipt screen shows "This page can't be shown". |
| `ArchiveZipSlipTest` | Robolectric | Entries named `../x`, `/abs`, `receipts/<uuid>/../../evil.jpg`, with backslashes or NUL → skipped (host JDK; on the phone the platform ends the stream instead, 5.3); no file is created anywhere outside `staging/`'s validated names (listing of the app's data directory before and after). |
| `ArchiveBombTest` | Robolectric | Unknown entries beyond 16 MiB in total, and a highly compressed decoy, stop the reading early (bytes read bounded). |
| `ArchiveZip64Test` | Robolectric | The archive writer with more than 65,535 tiny entries → ZIP64 end records (`ZipFile` reads them) and the stream reader reads every entry. |
| `ArchiveRestoreLeftoverTest` | Robolectric | A process death between the rename and the insert (seam) → leftover directory; the next restore deletes it by the leftover rule and adds the receipt. A leftover with one non-matching file, a link or a subdirectory → untouched, counted as could not be restored. Marker without row or directory → added; then `finishPendingDeletes()` (new container) removes only the marker and the receipt stays with every file. Marker plus leftover directory → replaced, marker kept, the next start removes only the marker. `finishPendingDeletes()` running during phase B (both orders) → the restored receipt is kept. |
| `ArchiveRestoreFailureTest` | Robolectric | Database FAILED before phase B and between receipts → stops; committed receipts complete; remaining staging deleted; no query after FAILED (the counting `DelegatingReceiptDao`). An insert that fails → `removeUnreferencedReceiptDir` path. Cancel in phase A → nothing added, staging empty; Cancel in phase B → stops after the current receipt. |
| `ArchiveExportTest` | Robolectric | The verify step catches: an output stream that flips one byte, one that drops the tail, one that leaves old bytes after the end (a replaced file under a non-truncating `"w"`), and a destination that cannot be read back → failure, "export again", the document deleted (seam). **Saving over an existing, longer file** with `"wt"` → written, checked, the old content gone. Cancel during the write → document deleted, the gate released. A missing and an empty page file, and a page row with an invalid file name → left out, counted; a receipt row with a non-canonical uuid (raw SQL) → left out with its pages, counted; the archive valid and restorable, and the export reported as saved with those counts. `export-changed` when a page's bytes differ between the two reads (seam). `receipts.json` above the cap → `export-too-large` (cap lowered by a seam). |
| `ArchiveExportConcurrencyTest` | Robolectric | While an export is held in its write step (blocking stream): a save completes and its receipt is not in the archive; a note edit and a move to the trash complete; `deletePermanently` waits, and afterwards the archive holds every page of that receipt and the delete then completes with its files gone. The purge at start-up waits likewise. |
| `ArchiveFormatV1FixtureTest` | Robolectric | `app/src/test/resources/archives/format-v1.zip` (synthetic, a few hundred KB, generated once by a temporary generator test in an early commit and then removed, like ③c's `v1-from-main.db`) restores with every value as written in the test. Stays forever. |
| `ArchiveJobsTest` | Robolectric | One job at a time; state transitions; finished states stay until acknowledged; a job keeps running when the activity is recreated. |
| `BackupViewModelTest` | Robolectric | Export URI → job; restore URI → pre-check → question with the preview (date, count, to be added, differing, space needed and free); a refusal → the error dialog, nothing written; Restore → job; Cancel; launch failures → messages; nothing happens for a null URI. |
| `HomeScreenTest` (extended) | Compose | ⋮ → Export backup / Restore from backup call back. |
| `BackupDialogTest` | Compose | Each state's texts and buttons; Cancel and Restore call back; no dismissal while a job runs; the screen is kept on (`keepScreenOn`) only while a job runs. |
| `NavigationTest` / `MainActivityTest` (extended) | Robolectric, whole activity | ⋮ → Export → (URI) → progress → "Backup saved" → OK; ⋮ → Restore → (URI) → question → Restore → summary → the receipts in the list; a rotation during each dialog keeps it; a foreign file → the error dialog. |
| `ManifestPermissionsTest`, `SchemaIdentityHashTest`, `MigrationTest` | — | Unchanged and still green (no new permission, no schema change). |
| Screenshots (Roborazzi), each **light and dark** | Roborazzi | New: `backup_export_progress`, `backup_export_done` (with the unreadable-page, skipped-receipt and not-encrypted lines), `backup_export_failed` (file left with its name, code), `backup_restore_reading`, `backup_restore_confirm` (with the differing line), `backup_restore_progress`, `backup_restore_done` (every count, repaired and differing included), `backup_restore_error_newer`, `backup_restore_error_no_space`. Updated: `home_menu_open` (both new items). |

**Only verifiable on the phone:** the real save and open screens and providers; Android's own ZIP code on the device; the look and feel. **Only verifiable by tests:** damaged, foreign, newer and hostile files; page repairs; receipts that differ; interrupted exports and restores; leftover directories and markers; concurrency with deletes and saves; ZIP64.

---

## 12. Manual test on device (for the PR description)

Only what automated tests cannot cover: the real save and open screens, a real storage provider and Android's own ZIP code. The receipt deleted here is a test receipt created in this test (`docs/DECISIONS.md`, Trash). Never uninstall the app.

1. Note how many receipts the list and the trash show. Scan a test receipt and give it the note "Test".
2. ⋮ → **Export backup**; in the save screen choose Downloads and tap Save. Keep the app open: **"Backup saved"** shows with the number of receipts.
3. Move "Test" to the trash, open it in the trash and tap **Delete permanently**.
4. ⋮ → **Restore from backup**, pick the file: the question shows the backup's date and "1 receipt is not on this phone and will be added". Tap **Restore**: the summary says 1 receipt added and the rest already on this phone. "Test" is back with its note and page, and the counts from step 1 are the same again.

Afterwards "Test" can be deleted permanently again. Leaving the app during an export may stop it; the export then fails safely (nothing on the phone changes) and can simply be repeated.

**PR note:** everything else (restoring twice, receipts in the trash, photo times, page repairs, receipts that differ, damaged, foreign, newer and hostile files, saving over an existing file, cancellation, interrupted exports and restores, leftover directories and delete markers, concurrency, ZIP64) is covered by tests only (section 11).

---

## 13. Owner decisions (2026-11-29)

The three open questions are answered, and the owner decided further points while reviewing the plan. All are applied above and recorded in `docs/DECISIONS.md`, `docs/ROADMAP.md` and `docs/IDEAS.md` on this branch. No open question remains.

1. **Q1, no reminder at all:** no "last export" line, no stored last-export time, no counts, no banner, no notification; a reminder is recorded in `docs/IDEAS.md` as not planned (section 7).
2. **Q2 (a):** a partly damaged backup adds every intact receipt and counts the damaged ones (5.9).
3. **Q3 (b):** a job runs while the app is open, the screen stays on, and leaving the app may stop it safely; no foreground service, no wake lock, no new permission (6.1).
4. **Saving over an existing file is allowed;** Android's save screen confirms the replacement. On failure the message says the backup was not saved and to export again; data on the phone is untouched (4.4).
5. **Times in the future are restored as they are;** the trash-time floor's effect (trash kept longer) is accepted as the safe direction, and manual deletes still work (5.4).
6. **Page identity:** each page's stable id (the random part of its file name) is exported, so pages can be matched between a backup and the phone. A receipt's identity stays its `uuid`; SHA-256 is only for checking, never identity (3.3).
7. **Repair:** for the same receipt and page id, a phone file that is missing or whose SHA-256 differs from the backup's is replaced by the backup's copy when that copy matches its recorded SHA-256 (staged, synced, atomic rename, under `storageMutex`); no quarantine folder; the summary says "N pages repaired from the backup"; nothing else of an existing receipt changes (5.6).
8. **The phone wins** when a receipt differs between the phone and the backup (note, trash state); the summary says "N receipts differ from the backup; the phone's version was kept". Once ④d's version history exists, a later `format_version` adds the backup's differing state as an older version instead (5.4).
9. **Exporting selected receipts** is not part of ④; it is an idea next to multi-select in `docs/IDEAS.md`.
10. **Known gap, deferred to ④d:** a page's SHA-256 is not stored when it is saved, so a page damaged on the phone before an export is exported with a freshly computed hash; ④d stores a per-page hash and the export compares against it (4.3).
11. **Roadmap** (recorded in `docs/ROADMAP.md` and `docs/DECISIONS.md`): the order after ④ is a license chore, ④b, ④c "Share a receipt", ④d "Add, delete and reorder pages, with version history", then ⑤–⑦; `0.1.0` follows ④d (V0 complete: backup, UI, sharing, page editing and version history) and `0.2.0` follows ⑦ (V1: OCR, extraction, search), then `1.0.0` by its criteria, which do not depend on regular backups; SemVer decides which digit a release bumps, not how often releases are made; ④d stays one PR (one phone test round and one schema upgrade; version history is what makes page deletes safe); ③'s "only whole receipts can be deleted" is superseded by ④d.
12. **No push to back up** (owner clarification): "not a headline feature" means only that nothing pushes the owner to back up (no reminder, item 1); things that simply help while exporting or restoring stay: the restore pre-check and its preview, the sizes in the progress dialogs, and naming an unfinished file in the failure message. The foreground service is left out by Q3 (b), not for this reason.

---

## 14. Decisions and doc updates

### 14.1 `docs/DECISIONS.md`

**Already recorded on this branch** (owner decisions, section 13): a new section "Backup archive" with items 1–10 and 12, the roadmap entries of item 11, the new release plan, and the superseded "whole receipts" entry.

**Recorded by the step-④ PR** (coordinator decisions, in the same "Backup archive" section):

- Archive format v1: `README.txt`, `manifest.json`, `receipts.json`, `receipts/<uuid>/<n>.<ext>` (1-based page numbers), in that order so restore can read it as a stream; every Room column mapped, only local row ids not exported; `format` identifier `receipt-vault-archive`; `manifest.json` with `format` and `format_version` always comes first, in every future version.
- `format_version` is an integer that changes with any change of the archive's content or meaning; the writer writes only the current one; restore accepts every version from 1 through frozen per-version readers, each with a committed synthetic fixture archive; a newer version is refused before anything is touched, because restoring without its fields and then "the phone wins" would lose them permanently.
- Times: ISO-8601 with milliseconds and an offset; `captured_at` with its recorded offset (so it carries `captured_utc_offset_min`), the other instants in UTC; strict parsing, so every value round-trips exactly (`captured_at == added_at` stays meaningful).
- Images are STORED byte-for-byte with their CRC-32 and size in the local header, plus size and SHA-256 per page in `receipts.json`; text is DEFLATEd; ZIP64 comes from `ZipOutputStream` by itself.
- Never exported: local row ids, `pending-deletes/`, `db-backups/`, `staging/`, preferences, other databases (datatransport), caches; rows are read through Room.
- JSON is written and read with the platform's streaming `android.util.JsonWriter` / `JsonReader` (no new library; strict reading by explicit type checks, strict UTF-8, entries read to their end). The archive's `README.txt` lives in `assets/archive/`, is the format's documentation in English and is not in `strings.xml`.
- An export reads all rows in one read transaction and pauses only permanent deletes (`permanentDeleteGate`, taken before `storageMutex`) until its last image is written, because only a permanent delete can remove files of a receipt that has a row; saves, notes and trash moves never wait for an export.
- An export is reported as saved only after the whole written file was read back with the same length and SHA-256 and parsed by the restore reader; any failure or cancellation while the app runs deletes the unfinished document (best effort).
- A missing, unreadable or invalidly named page, and a receipt row the format cannot hold, are left out of an export and reported, instead of making every backup fail; such an export is still reported as saved.
- Restore applies the size, SHA-256 and format checks to every page but not the phone-dependent header check: a page whose bytes are proved to be the stored original is restored even if this phone cannot read its header (it shows "This page can't be shown"); this amends the "every page passes the same header check" entry for restores.
- Restore reads the archive once as a stream (no random access, no local copy), checks the whole index before anything, never takes a path from the archive (zip-slip impossible by construction), bounds the bytes it reads, stages what it adds or repairs in `staging/` (synced), and commits each receipt under `storageMutex` with ②'s order (files, re-check, rows in one transaction); a trashed receipt keeps its `deleted_at`, an expired one is not restored.
- **Amend the "no automatic sweep" entry:** restore deletes a `receipts/<uuid>/` without a row only for the uuid it is committing, right after a query proved no row, and only when every file in it is byte-identical to a page it commits in the same step; and it replaces a page file only when the owner-decided repair rule holds (item 7 of section 13).
- **Amend the file-layout entry:** `filesDir/staging/<uuid>/` also holds a restore's staged receipts and repaired pages (named by the backup's uuid and page ids).
- A job runs in `AppContainer.appScope`; WorkManager is not used for it (a half-written export cannot be resumed, and an unattended restore is not wanted).
- Backups are not encrypted, and the app says so plainly (the export result and the README); encryption stays an idea.

### 14.2 `docs/ROADMAP.md`

**Already changed on this branch:** the new order and steps (license chore, ④c, ④d), the release plan, the plan link and the owner decisions in ④'s notes (the reminder marked not planned, the background input changed), the ④d notes (stored per-page SHA-256 compared by the export; restore adds a backup's differing state as an older version; page files stay immutable per page id, so restore's repair and leftover rules keep holding; a new `format_version`), and ③'s superseded "whole receipts" note.

**Changed by the step-④ PR:**

- Step ④: tick it.
- ④b, new input: the backup dialogs get the common design.
- ⑤, ⑥, ⑦ (every schema change): update the archive's column mapping (`ArchiveColumnCoverageTest` fails otherwise), bump `format_version` when exported data changes, keep every older reader, add the new version's fixture archive, and extend the round-trip test.
- ⑤: decide whether OCR results are exported or recomputed after a restore; restored receipts outside the trash are queued for OCR when it never ran.
- ⑥: manual values are always exported, extracted ones kept in separate fields; restore never overwrites values on the phone (the phone wins).
- ⑦: the full-text index is rebuilt or updated after a restore (already noted).

### 14.3 `docs/IDEAS.md`

**Already changed on this branch:** "Backup reminder (not planned)" and "Encrypted backups (not decided)" added; "Export selected receipts" added to "Batch operations" (not part of ④, owner decision); "Add a page to an existing receipt" and "Share a single receipt" removed (they became ④d and ④c); "Duplicate import warning" notes that ④d's stored per-page hash can serve it.

**Changed by the step-④ PR:** "Desktop access", option 1: the archive format is documented in the archive's `README.txt`; option 2 (automatic export to a synced folder) would need a persistable folder grant and scheduled work.

### 14.4 Proposed `CLAUDE.md` changes (approving this plan approves exactly these)

1. Hard constraint 8, a new last bullet:
   ```
      - Every schema change also updates the backup archive: its column mapping (`ArchiveColumnCoverageTest`), a new `format_version` when exported data changes (restore keeps accepting every older version, each with a committed fixture archive), and the export/restore round-trip test.
   ```
2. Key facts table, a new row:
   ```
   | Backup archive | `format_version` 1, documented in `app/src/main/assets/archive/README.txt` |
   ```
3. Product scope, V0: the owner added sharing a receipt (④c) and adding, deleting and reordering pages with version history (④d) to the roadmap. CLAUDE.md's product scope ("do only this, never expand on your own") lists them under "V0 additions": applied in the step-④ PR by owner decision (2026-11-29, the owner agreed to the new roadmap).
4. Status line, in the implementation PR's first commit: `**Current:** step ④ ZIP export / restore — plan approved, in progress ([docs/plans/step-4-zip-export-restore.md](docs/plans/step-4-zip-export-restore.md)).`; as the last commit before merging: `**Current:** step ④ ZIP export / restore done (PR #<n>). Next: license (`chore/license`).`

---

## 15. Risks

- **R1 The format is frozen once the owner holds a backup.** A mistake found later needs a new `format_version` and a converter, never a silent change. Mitigations: the plan and code reviews, strict parsing, `ArchiveReadmeTest`, `ArchiveColumnCoverageTest`, and the committed v1 fixture.
- **R2 Device ZIP code and very large archives.** Tests run the host JDK's `java.util.zip`; Android's (OpenJDK-based since Android 7) runs only in the phone test, at normal sizes. ZIP64 is tested by entry count; an archive above 4 GB is not tested anywhere. Single images stay far below 4 GB, so only the central directory's ZIP64 records are involved, which the stream reader does not use.
- **R3 Provider quirks** (`"w"` without truncation, no read-back, no delete). The whole-file check catches every write problem, including old bytes left in a replaced file; a provider that cannot be read back cannot hold a backup; a cloud provider's read-back may only check its local copy; a failed delete is named in the message.
- **R4 An unfinished file after a process death** stays in the chosen folder. It was never reported as saved, and a restore of it adds only its complete receipts and counts the rest as "could not be restored" (4.7).
- **R5 Saving over an existing backup** (owner decision): if that export fails, the earlier backup in that file is gone. Android's save screen asks first, and the message says to export again.
- **R6 Memory and size limits.** `receipts.json` is capped at 64 MiB (about 60,000 receipts); the export refuses beyond it instead of writing a file restore would refuse. Parsed metadata needs memory in proportion to the receipts (about 10 MB for 10,000).
- **R7 Leaving the app during a long job may stop it** (owner decision, Q3 b): an export then fails or stays unfinished (never reported as saved), and a restore stops between receipts and can be repeated. The screen stays on so that a job left alone is not stopped by the phone going to sleep.
- **R8 A merge brings back receipts deleted permanently after the backup.** By design; the question says so before restoring.
- **R9 A leftover directory with unexpected content** keeps that one receipt from being restored (counted, logged); nothing is deleted without proof.
- **R10 The archive is not encrypted.** Anyone with the file can read every receipt and note; the export result and the README say so plainly. Where it is kept is the owner's choice; encryption is an idea.
- **R11 Pages damaged before an export** are exported with their damaged bytes and a matching hash, so neither the export nor a later repair can notice (the known gap, 4.3). ④d's stored per-page hash closes it.
- **R12 Repair and the leftover rule rely on page files never changing for a page id.** True in ④; ④d must keep it (an edited page gets a new id), which its roadmap notes require.
- **R13 Future times from a backup** keep later trashed receipts longer than 30 days until the clock passes them (owner decision; safe direction).
- **R14 A backup kept only on the phone** is lost with the phone; the result dialog says to keep a copy elsewhere.
- **R15 Battery.** The screen stays on only while a job runs.

---

## 16. Subagents and order of work

- **Implementation:** opus, **xhigh** (CLAUDE.md: data safety, export/restore). Suggested commits, each with its tests green: (0) `TimeCodec`, the v1 JSON writer and reader, the README, `ArchiveColumnCoverageTest`, `ArchiveReadmeTest`; (1) the ZIP writer and stream reader with its limits, `ArchiveZip64Test`; (2) export: DAO snapshot, `permanentDeleteGate`, first read, write, verify, cleanup, with its tests; (3) restore: the pre-check and its preview, `findWithPagesByUuid`, `commitRestoredReceipt` with the comparison, page repair and the leftover rule, phases A and B, the round-trip, merge, repair, reject, damage, zip-slip, bomb, leftover and failure tests; the fixture generator in its own commit, then the committed `format-v1.zip` and the generator removed; (4) `ArchiveJobs`; (5) launchers, `BackupViewModel`, dialogs (keeping the screen on), menu, strings, icons, screenshots; (6) the remaining docs of section 14 and the approved CLAUDE.md changes.
- **Code review:** opus, **high**. It receives `git diff main`, CLAUDE.md, `docs/ROADMAP.md`, `docs/DECISIONS.md`, `docs/IDEAS.md`, `docs/DEV-ENV.md`, this plan, and the ③ and ③c plans (delete markers, the trash and its section 7).
- **Plan review:** an independent opus, high review of this plan was done and applied. One Fable review is optional (CLAUDE.md allows it for data-safety plans), and worth it here because the archive format becomes permanent with the owner's first backup.

---

## 17. Implementation notes (step-④ PR)

Where the implementation refines or departs from this plan; every guarantee above is kept.

- **Cancel is cooperative.** A `CancelSignal` is checked between chunks (export, restore phase A, also on every read of the picked document) and between receipts (phase B); the job then cleans up itself. No stream is ever closed from another thread (a concurrently closed file descriptor can be reused by another open, so a late write could land in another file). The progress dialog shows "Cancelling…" until the job has stopped. A pre-check writes nothing, so Cancel ends it at once and its late result is ignored. A Cancel that arrives after phase A read its last entry, or in phase B before any receipt was added or any page repaired, reports "Restore cancelled. Nothing was changed."; a stopped restore that had nothing to add (only repairs) shows no "0 of 0 added" line.
- **A document is deleted only if the export opened it for writing, or if it is empty** (4.6 refined). A failure or Cancel before writing (while reading receipts, a failed database read, an unreadable README, `receipts.json` above its limit) leaves a non-empty chosen file, such as an earlier backup the owner chose to save over, exactly as it was ("The file you chose was not changed."); the empty file the save screen created is still deleted. `receipts.json`'s size limit is checked by a counting dry run before the document is opened, so `export-too-large` never truncates a file. After a failure the ZIP writer is also closed (after the document itself), so its Deflater is released.
- **Unexpected failures of a restore** (for example the phone's own receipts cannot be read) are reported as a refusal with the reason `restore-other` ("Something went wrong while reading this file."). Every refusal dialog also shows its code, like the export's failure.
- **What an export leaves out** (4.3) also covers a receipt row with an unknown `source` (logged with its uuid) and a page row that repeats a page id within its receipt (counted as an unreadable page). A note with an unpaired UTF-16 surrogate (UTF-8 cannot encode one) does not drop its receipt: the export writes U+FFFD in its place, logs the uuid and leaves the phone's note untouched. None of these can occur in practice.
- **The JSON reader also refuses a UTF-8 byte order mark** (Android's `JsonReader` would skip one silently); the README says the files have none.
- **Summary counts:** a receipt on the phone with a needed repair that failed (also when the backup is cut off inside that page) counts as "already on this phone" and as "could not be restored"; a receipt on the phone in phase A that was deleted permanently before phase B counts as "could not be restored" (nothing is written; restoring again adds it). Phase B's progress counts every receipt of the backup (6.2). The export's result shows the saved file's size.
- **Strings:** a few were added or reshaped so every line is a complete sentence (`export_done_receipts`, `export_done_trashed`, `export_done_summary`, `export_done_checked`, `restore_done_added_trash`, `restore_stopped_added`, `restore_cancelled_title`, `restore_error_other`, `backup_cancelling`, `export_failed_file_untouched`, `restore_stopped_message_repairs`); sizes use a no-break space so "250 MB" never breaks.
- **Tests:** the whole-activity flows are a new `MainActivityBackupTest` (with a test application whose picked documents are temporary files) instead of additions to `NavigationTest` / `MainActivityTest`; `ArchiveJobsActivityTest` covers a job surviving activity recreation. The v1 fixture is 43 KB.
- **Docs:** the approved `CLAUDE.md` changes of 14.4 (items 1–3) and the status line are applied by the coordinator in this PR.

