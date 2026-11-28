# Step ④ "ZIP export / restore (SAF)": plan

**Status: draft, waiting for the owner's approval** (three questions in section 13). Nothing is implemented until the owner approves.

- Branch: `feat/4-zip-export-restore`, started from `main` after step ③c was merged (PR #6). This file is committed as `docs/plans/step-4-zip-export-restore.md` on that branch.
- Builds on step ② (`ReceiptFiles`, the `uuid` identity, "leak rather than lose"), step ③ (`storageMutex`, delete markers in `filesDir/pending-deletes/`, `finishPendingDeletes()`, the non-symlink-following delete in `FileTrees`), step ③a (the two-phase save with `staging/`, `commitStaging`, `ImageFormats` and the header check, `captured_at == added_at` meaning "no photo time") and step ③c (`deleted_at`, `updated_at`, the conditional permanent delete, the 30-day purge, `TrashRetention`, and section 7 of its plan, which proposed how backups treat the trash).
- **This step writes the first files the owner keeps outside the phone, and its restore writes into the owner's real vault.** The archive format is frozen the moment the owner holds one backup: every later app version must keep restoring it. Implementation subagent: opus, **xhigh** (data safety: export/restore). Review subagent: opus, high. See section 16.
- Acceptance criteria: `docs/ROADMAP.md`, step ④. Every "Input:" and "Decided:" note of step ④ is resolved in section 2.
- **No new library.** Platform and existing APIs only: `java.util.zip` (ZIP and ZIP64), `android.util.JsonWriter` / `JsonReader` (streaming JSON), the Storage Access Framework (`ActivityResultContracts.CreateDocument` / `OpenDocument`, `DocumentsContract`), a foreground `Service` (`ServiceCompat`) and a partial wake lock. No WorkManager (section 6.1).
- **No schema change** (section 10): Room stays at version 2; only DAO queries are added.
- **New install-time permissions** (no prompt, none is a network permission): `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`, only if the owner answers Q3 with (a) (section 6.1).

---

## 1. What the owner will see on the phone

1. **⋮ menu on the list** (owner-approved placement): **"Export backup"**, **"Restore from backup"**, a divider, then **"Trash"** as before. With Q1 (a), "Export backup" has a second line: "No backup yet", or "Last backup 12 days ago · 5 receipts added or edited since".
2. **Export backup** opens Android's own "save as" screen with a suggested name such as `receipt-vault-backup-2026-12-02-1403.zip`. The owner chooses where it goes (Downloads, a USB stick, a cloud folder: Android lists what the phone offers; the app never chooses) and taps Save. If the chosen file already exists (the save screen offers to replace it), nothing is written: a message asks to save under a new name, so the earlier backup stays until the new one is checked.
3. A **progress dialog** "Exporting backup" shows what it is doing ("Reading receipts…", "Saving the backup file…", "Checking the saved file…"), a progress bar, "120 MB of 1.2 GB", and **Cancel**. With Q3 (a) it says "You can leave the app or turn off the screen; it keeps going." and keeps running when the owner does so.
4. **When it is done:** "Backup saved. 120 receipts (3 of them in the trash), 300 pages, 1.2 GB. The saved file was read back and checked. Keep a copy somewhere other than this phone, such as a computer." **OK**. If some image could not be read on the phone (a rare damaged page), one more line says so: "1 page could not be read and is not in the backup." Such a backup still counts as the last backup. One more line always says: "The backup is not encrypted: anyone with the file can see every receipt and note."
5. **If it fails or is cancelled:** "Backup not saved. Nothing on this phone was changed. The unfinished file was deleted." (plus "An unfinished file named … may be left where you saved it; delete it" when the deletion did not work, and a short code to report). A failed or cancelled export never counts as a backup.
6. **Restore from backup** opens Android's "open" screen. After picking a file, a short "Reading backup…" dialog, then the **question**:
   > **Restore from this backup?**
   > Backup from 2 Dec 2026, 14:03 · 120 receipts.
   > 3 receipts are not on this phone and will be added. This can include receipts deleted after this backup was made.
   > Receipts already on this phone, also those in the trash, stay exactly as they are. Nothing is deleted.
   > Needs 12 MB of storage; 3.4 GB is free.
   > **Cancel** / **Restore**
7. A **progress dialog** "Restoring backup" ("Checking the backup…", then "Adding receipts… 2 of 3"), with **Cancel**.
8. **The summary:** "Restore finished. 3 receipts added (1 of them to the trash). 117 already on this phone." and, when they occur, "1 not restored: deleted by the 30-day trash rule." and "2 could not be restored (damaged in the backup, or could not be saved). Restore the same backup again to try them once more." **OK**.
9. **A file that cannot be restored** (not a Receipt Vault backup, made by a newer version, damaged index data, not enough storage, unreadable): one dialog "Can't restore this file", the reason, and "Nothing on this phone was changed."
10. Restored receipts look exactly as before: same dates (including "Photo taken …" / "Imported …"), note, pages and order; a restored receipt from the trash is back in the trash with the days it had left.
11. Restoring the same file twice adds nothing the second time.
12. **Not in this step:** encrypted backups, automatic or scheduled backups, exporting selected receipts only, repairing a receipt on the phone from a backup, an in-app view of a backup's contents, any change to receipts that already exist on the phone.

All user-visible text lives in `strings.xml` (section 8); the wording above is a proposal and may be polished in review. No runtime permission is requested.

---

## 2. The roadmap's notes for ④, and how this plan resolves them

| Roadmap note (step ④) | Resolution |
|---|---|
| Input: `format_version`; restore accepts all older versions | **Confirmed** (3.8): an integer, 1 now; every released version keeps a frozen reader and a committed fixture archive whose restore is tested forever. |
| Decided: `format_version` independent of the app version | **Honored** (3.8). Also independent of the Room schema version. |
| Input: every non-recomputable column and all original images | **Confirmed** (3.3): every Room column is mapped; only local ids and the random part of page file names are left out, because they are local by design (②). Every page file of every receipt, trash included. |
| Input: from ④ on, every schema change updates export/restore with a round-trip test | **Confirmed and guarded**: `ArchiveColumnCoverageTest` fails when a Room column has no archive mapping (11); a CLAUDE.md rule is proposed (14.4). |
| Input: merge by `uuid`, never delete local receipts, never silently overwrite local manual values | **Confirmed, made stricter:** restore never changes anything of a receipt that already exists on the phone, any column, trash state included (5.4). |
| Input: the phone test never requires uninstalling | **Confirmed** (12). |
| Input: export only Room data (datatransport keeps its own database) | **Confirmed** (3.7): rows are read through Room's DAO, never as database files. |
| Input: documented, versioned, plain JSON + original images, `uuid` identity, ISO-8601 with offsets, extracted and manual values separate | **Confirmed** (3): `README.txt` documents every field; v1 has no extracted or manual values yet, and the README states that later versions keep them in separate fields (⑥ note, 14.2). |
| Input: layout `README.txt`, `manifest.json`, `receipts.json`, `receipts/<uuid>/<n>.<ext>`; images byte-for-byte | **Confirmed** (3.1): `<n>` is the 1-based page number; images are STORED (no ZIP compression), byte-for-byte. |
| Input: backup reminder, state in preferences | **Q1** (section 7): recommended, the last checked backup's time in `AppPreferences` and a passive line under "Export backup"; a banner waits for ④b. |
| Input: summary of added / already present, and that merging brings back receipts deleted after the backup | **Confirmed and extended** (5.8): also "deleted by the 30-day rule" and "could not be restored"; the "brings back" sentence is in the question before restoring (1, item 6). |
| Input: large archives: progress, background and screen off, ZIP64, verified archive, storage shown | Progress: yes (6.2). Background and screen off: foreground service + wake lock (**Q3**, 6.1). ZIP64: yes (3.6). Verified: the whole written file is read back and compared (4.5). Storage: sizes and free space in the export and restore dialogs; a standing "storage used" line waits for ④b (**Q1**, section 7). |
| Decided: backups include receipts in the trash | **Honored** (3.3, 5.4). |
| Decided: "Export" and "Restore" in the list's ⋮ menu next to "Trash" | **Honored** (1, item 1). |
| Input (from ③c): `updated_at` / `deleted_at` exported; trashed receipts exported with images; restore adds a missing one with the archive's `deleted_at`; expired ones not restored and counted; never changes local trash state; `pending-deletes/` and `db-backups/` never exported; round-trip test includes the trash | **Confirmed**, all of it (3.3, 3.7, 5.4, 11). |
| Decided (from ③a): `captured_at == added_at` preserved exactly | **Honored**: millisecond-exact times (3.4), tested (11). |
| Input (from ③): `pending-deletes/` never exported; a receipt with a marker but no row is not exported; the start-up rule when restore re-creates a marked uuid; restore's file-and-row work takes `storageMutex` | **Confirmed** (3.7, 5.5, 5.6), plus the two leftover cases the input did not name (a directory without a row, with or without a marker; 5.6). |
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

### 3.3 `receipts.json` and every Room column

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
        { "file": "receipts/3f2c0d6e-8b1a-4c1e-9f0a-2b7c5d4e1a90/1.jpg", "bytes": 1834221, "sha256": "9b74c9897bac770ffc029102a200c5de…" }
      ]
    }
  ]
}
```

Receipts are listed in local row-id order (the order they were added to this phone), so a restore inserts them in the same relative order and receipts with the same capture time keep their order in the list (its tie-break is `id DESC`). Written with `JsonWriter`, indented by two spaces, UTF-8 without BOM. Every key is always present; only `note` and `deleted_at` may be `null`.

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
| `receipt_pages.page_index` | Position in `pages` (0-based); the file is `<position + 1>.<ext>`. The export sorts each receipt's pages by `page_index` (`@Relation` returns them in no particular order, as `ReceiptDetailViewModel` already handles). | The same position. |
| `receipt_pages.file_name` | Not exported: its random part is a local name; its extension becomes the entry's extension. | A new random `<uuid>.<ext>` from `ReceiptFiles.pageFileName`, as for every save. |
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
- **SHA-256 per page** in `receipts.json` (`sha256`, 64 lowercase hex digits) and its size (`bytes`). The ZIP's CRC-32 catches accidental damage; SHA-256 is what restore and the export's check compare, and lets a person check a file with `sha256sum`.
- Nothing is decoded or re-encoded: EXIF, orientation and every other byte stay as stored (③a: "the original is the record").

### 3.6 ZIP details

- `java.util.zip.ZipOutputStream`, which writes ZIP64 records by itself when the archive passes 4 GB or 65,535 entries. Single images never come near 4 GB, so local headers never need ZIP64 sizes; only the central directory and its end record do.
- Entry times are set to `exported_at` (they carry no meaning; restore ignores them).
- Restore accepts STORED and DEFLATE entries (an archive zipped again by a desktop tool may deflate images); any other method, encryption, or a STORED entry with a data descriptor makes the file unreadable from that point (5.3).

### 3.7 What is never exported

Only Room rows (read through the DAO) and the page files those rows name. Therefore never: local row ids; the random part of page file names; `filesDir/pending-deletes/` (a receipt with a delete marker but no row has no row to export; one whose row still exists is an intact receipt and is exported); `filesDir/db-backups/`; `filesDir/staging/`; files in a receipt directory that no page row names; `cacheDir` (scanner output); `AppPreferences` (`receipt_vault_prefs`, including the backup state of section 7); other databases in `databases/` (Google's datatransport) and the Room database file itself.

### 3.8 `format_version` policy

- An integer, written only in `manifest.json`. Version 1 is this step's format.
- **It changes whenever the archive's content or meaning changes** (a field added, removed or read differently, a new file). Values are never reused. The README lists every version and what changed. It does not follow the app version or the Room schema version: a schema change that adds only recomputable data might not change the archive, and an archive change does not need a schema change.
- **The writer writes only the current version.**
- **Fixed for every future version:** an archive always starts with (an optional `README.txt` and then) `manifest.json`, which always holds `format` and `format_version`, so every older app can still recognize a newer backup and say "made by a newer version" instead of "not a Receipt Vault backup".
- **Restore accepts every version from 1 to the current one.** Each released version keeps its own frozen reader (like a Room `Migration`): a newer reader converts an older archive into the current in-memory model with explicit, documented values for what the older format did not have. Each released version has a committed fixture archive (synthetic content only, never personal data) under `app/src/test/resources/archives/`, for example `format-v1.zip`, generated once by that version's code; its restore test asserts every value and stays forever (like `v1-from-main.db`).
- **A newer version is refused before anything is touched:** "This backup was made by a newer version of Receipt Vault. Install the newest version, then restore it again." Reason: an older app cannot know which new fields hold data (for example ⑥'s manual totals); restoring without them would add receipts that miss those values, and because a later restore never overwrites a receipt that already exists (local wins), the loss would become permanent.

### 3.9 `README.txt`

A plain-English description, written for a person or a future desktop viewer (see "Desktop access" in `docs/IDEAS.md`): what the file is; the layout; every field of `manifest.json` and `receipts.json` with its meaning; times and offsets; that `captured_at == added_at` for an import means "no photo time was found"; the trash (`deleted_at`, the 30-day rule, how restore treats it); how to check an image with `sha256sum`; that restore adds only receipts missing on the phone and never changes others; "do not change files inside: restore checks every one"; **that the archive is not encrypted, so anyone with the file can read every receipt and note**; the version history.

- Source: `app/src/main/assets/archive/README.txt`, copied into every archive as it is. It is the format's documentation, not in-app UI text, so it is English and not in `strings.xml` (like code comments and docs; translating a format specification would create a second, diverging specification). Coordinator decision, recorded in `docs/DECISIONS.md`.
- `ArchiveReadmeTest` fails when a key the writer emits is not mentioned in the README, or when the README's current version differs from the writer's.

---

## 4. Export

### 4.1 Flow

```
⋮ → Export backup
  → CreateDocument("application/zip"), suggested name receipt-vault-backup-<local yyyy-MM-dd-HHmm>.zip
  → no URI (Back): nothing happens
  → ArchiveJobs.startExport(uri)              one job at a time (6.3), keep-alive on (6.1)
       0. guard      the document must be empty: an existing file is never overwritten (4.4)
       1. snapshot   permanent deletes paused; all rows in one read transaction (4.2)
       2. pre-read   every page file once: size, CRC-32, SHA-256 (4.3)
       3. write      README, manifest, receipts.json, images (4.4); permanent deletes resume
       4. verify     read the whole written file back and compare (4.5)
       5. success    record the last checked backup (section 7); result dialog
     any failure or Cancel: delete the unfinished document (4.6); result dialog
```

A launch failure of the save screen shows "No app is available to save files", like the photo picker's (③a).

### 4.2 A consistent snapshot without blocking saves

- **Rows:** `ReceiptDao.allReceiptsWithPages()` (new: `@Transaction`, `SELECT * FROM receipts ORDER BY id` with the `@Relation` pages), so all rows and page rows come from one point in time, read through Room (the write-ahead log's contents included). Changes after that moment (a note edit, a move to the trash, a new receipt) are not in this backup.
- **Files: only a permanent delete can remove the files of a receipt that still has a row** (Delete permanently, Empty trash and the 30-day purge, all through `deletePermanently`). `finishPendingDeletes()`, the cleanup of a failed save and restore's leftover rule (5.6) delete only directories whose row a query has just proved gone, so never the files of a snapshot row. Saves only add new directories; note writes, moves to the trash and restores from the trash change one column and no file.
- **Therefore an export pauses permanent deletes and nothing else.** `ReceiptRepository` gets a second lock, `permanentDeleteGate`. `deletePermanently` takes it for each target, before `storageMutex` (lock order: gate, then `storageMutex`; nothing takes them the other way round). `withPermanentDeletesPaused { … }` holds the gate from before the snapshot until the last image is written; the verify step no longer needs it. Saves, note writes, moves to the trash and restores from the trash never wait for an export. A purge running at start-up waits per receipt until the write step ends (it then deletes as usual). In practice nothing else can wait: the export's dialog covers the app.
- Alternative rejected: holding `storageMutex` for the whole export. Simpler, but a save's commit would wait behind a long export to a slow destination, against ③a's rule that slow I/O never blocks saves.
- Alternative rejected: copying the files into app storage first. It doubles the space and time and is not needed.

### 4.3 First read of every page file

For each page row, in snapshot order: `ReceiptFiles.pageFile(uuid, fileName)` (validated, as everywhere), then one read that yields the size, CRC-32 and SHA-256. Progress counts these bytes.

- **A missing, empty or unreadable page file** (only after a damaged storage or ③'s accepted power-loss edge case) does not stop the backup: that page is left out of the archive, the receipt keeps its other pages (renumbered without a gap), and the result says "N pages could not be read and are not in the backup". The archive is always self-consistent: every page it lists is in it. A backup that could never complete because of one damaged page would be worse than one that leaves out what the phone itself can no longer show.
- **A page row whose file name fails `ReceiptFiles`' validation** is treated like an unreadable page: left out and counted. **A receipt row that cannot be written in the format** (a uuid that is not canonical, so its directory cannot be built and restore would refuse it; a time or offset outside 3.4) is left out with its pages and counted as "N receipts could not be read and are not in the backup", so the archive stays restorable. Neither can occur in practice; both are logged with the row id, so a bug is seen without making every backup fail.
- **A backup that left out pages or receipts still counts as the last backup** (section 7): it holds everything the phone can still read. Its result says how many pages and receipts were left out.

### 4.4 Writing

- **An existing backup is never overwritten.** Before opening the document for writing, the export reads its `OpenableColumns.SIZE`. When it is larger than 0 (the owner picked an existing file and the save screen offered to replace it), nothing is written and nothing is deleted; the job ends with the message "This file already exists. Save the backup under a new name, so the earlier backup stays until the new one is checked." Reason: writing would destroy the earlier backup before the new one is known to be good. A size of 0 or an unknown size (a provider that does not report it) is written as usual; the save screen normally creates a new, empty document.
- `contentResolver.openOutputStream(uri, "wt")` (write and truncate); when the provider refuses `"wt"`, `"w"`. Buffered, with a counting and hashing wrapper that computes the length and SHA-256 of the whole file as written.
- Entries in the order of 3.1. `receipts.json` is streamed by `JsonWriter` into its entry (never held as one string). A `receipts.json` above 64 MiB (about 60,000 receipts) fails the export with `export-too-large` instead of writing a file restore would refuse (5.3); that is far beyond a personal vault.
- Each image: a STORED entry with the size and CRC-32 from 4.3; the copy computes SHA-256 again and must equal 4.3's, else `export-changed` (a page changed or was damaged between the two reads).
- `finish()`, flush, then `fd.sync()` when the provider handed out a real file (best effort), then close. A failing close is a failure (some providers report write errors only then).

### 4.5 Verifying the written file

After closing, the export opens the document for reading (the save screen's grant includes reading) and reads it to the end:

1. **The whole file** must have the same length and SHA-256 as computed while writing. This covers every byte, including the central directory a stream reader never looks at.
2. **The structure,** with the same `ArchiveReader` restore uses (5.3), in verify mode: the manifest's values and the parsed `receipts.json` equal what was written, every expected image entry appears exactly once with the right size and SHA-256, ZIP CRC checks pass, and there is no other entry.

Only then does the export count as a backup. For a cloud destination the read-back may only check the provider's local copy (the upload happens later, in the provider app); the check proves what the provider accepted, not what reached its servers. A destination that cannot be read back right away fails the export (`export-verify`); the message suggests choosing another place, because an unchecked backup is not worth keeping.

### 4.6 Failure, cancellation, cleanup

- **Cancel** cancels the job; the streams close.
- Any failure or cancellation after writing started: close everything, then (not cancellable) `DocumentsContract.deleteDocument(resolver, uri)`, best effort. A document refused because it already existed (4.4) is never deleted. The result says whether the unfinished file was deleted, or names it (`OpenableColumns.DISPLAY_NAME`) so the owner can delete it.
- The gate is released in a `finally` block; preferences are not touched; nothing on the phone changes (an export never writes to the database or `filesDir`).
- Codes (identifiers for a report, not translated): `export-read` (snapshot read), `export-write`, `export-verify`, `export-changed`, `export-too-large`, `export-other`.

### 4.7 Crash or process death during an export

| When | Afterwards |
|---|---|
| Before writing starts | The save screen already created an empty file; it stays. |
| While writing or verifying | The unfinished file stays where the owner saved it (the app cannot delete it after a process death). It is never mistaken for a backup: the "last backup" state (section 7) is only written after the check passed, and a restore of it adds only the receipts that are complete in it and counts the cut-off ones as "could not be restored" (or refuses it when the index itself is cut off; 5.8). |
| Nothing else | An export never writes to the database or `filesDir`; permanent deletes resume with the new process. |

---

## 5. Restore

### 5.1 Flow

```
⋮ → Restore from backup
  → OpenDocument(["application/zip", "application/x-zip-compressed", "application/x-zip", "application/octet-stream"])
  → no URI: nothing happens
  → ArchiveJobs.checkRestore(uri)       keep-alive on; reads only README, manifest and receipts.json (5.2)
       refused → error dialog, nothing touched
       valid   → keep-alive off; the question of section 1, item 6, with counts from a query of local uuids
  → Restore tapped: ArchiveJobs.confirmRestore()   keep-alive on
       phase A  read the whole archive again from the start; check everything; stage what will be added (5.3)
       phase B  add receipt by receipt under storageMutex (5.5)
       summary (5.8)
```

- The pre-check and the question exist so the owner sees which backup it is and what will happen before anything changes, and so a wrong file, a newer version or a lack of space is reported before a long job starts. Phase A reads everything again from scratch: the question's counts are only a preview, and nothing from the pre-check is trusted later.
- The pending question is kept in memory only (like a pending multi-photo import, ③a); after a process death the owner picks the file again.
- A file opened from a cloud provider may first be downloaded by that provider; "Reading backup…" then takes longer, and Cancel works.

### 5.2 Checks before anything is touched

Nothing in `receipts/`, `pending-deletes/` or the database is written until every check of this table has passed. Phase A writes only into `filesDir/staging/`, which never holds committed data and is wiped at every start (②).

| Check | When it fails |
|---|---|
| The file opens and is a ZIP stream | "The file could not be read" (unreadable) or "not a Receipt Vault backup" (garbage, empty file) |
| Before the first image entry: only `README.txt` and directory entries before `manifest.json`, then `receipts.json`; an image or any other entry earlier | "Not a Receipt Vault backup" at the first wrong entry, so a large foreign ZIP is rejected without reading it |
| `manifest.json` ≤ 64 KiB, strict JSON (3.2), `format` matches | Not a backup / damaged |
| `format_version` | Newer: "made by a newer version"; invalid: damaged |
| `receipts.json` ≤ 64 MiB, strict JSON: required keys, exact types (`JsonReader.peek()` before every value, because `nextLong()` would also accept a quoted number), no unknown or duplicate keys | Damaged |
| Every receipt: canonical uuid, unique; `source` known; times valid (3.4); `note` string or null; `pages` an array; each page `file` exactly `receipts/<uuid>/<position + 1>.<ext>` with `ext` in `ReceiptFiles.KNOWN_EXTENSIONS`; `bytes` an integer > 0; `sha256` 64 lowercase hex | Damaged |
| The manifest's counts equal `receipts.json`'s totals | Damaged |
| Free space: `filesDir`'s usable space ≥ the bytes of the receipts that will be added (not on the phone, not expired) + 100 MB | "Not enough free storage. Free up at least X" |

All of these refuse the whole file ("Nothing on this phone was changed"). What happens when the index is valid but an image is damaged is Q2 (5.8).

### 5.3 Reading the stream safely

The archive is read once, front to back, with `ZipInputStream` over `contentResolver.openInputStream(uri)`. No random access (a provider may only offer a stream) and no local copy of the archive (it would double the space needed).

- **No path ever comes from the archive (zip-slip is impossible by construction).** The reader builds the expected entry names itself from the validated uuids, page positions and known extensions, and matches entries by exact string comparison. A staged page gets a new random name through `ReceiptFiles.stagingPartFile` and `renameStagedPart`; the entry's name is never used as a path. An entry named `../x`, `/x`, `receipts/<uuid>/../../x`, with backslashes or with a NUL can never match, so it is skipped like any unknown entry. On the phone (Android 14+, targetSdk ≥ 34), `ZipInputStream.getNextEntry()` itself throws a `ZipException` for names containing `..` or starting with `/` (the platform's zip-path-traversal guard, which is kept on); that is treated as a broken stream (it ends phase A). Robolectric runs the host JDK's `java.util.zip`, which skips them instead; both outcomes are safe, and the tests accept either.
- **Unknown entries after the index** (for example `__MACOSX/…` from a Mac) are skipped by reading through them; all skipped entries together (including `README.txt` and directory entries before the index) may hold at most 16 MiB, so a highly compressed decoy cannot keep the phone busy.
- **`manifest.json` and `receipts.json` are read to the end of their entries** (the ZIP CRC-32 is only checked when an entry is read to its end, and it is the only checksum these two files have), only whitespace may follow the JSON value (`peek()` must be `END_DOCUMENT`), and their UTF-8 is decoded with malformed input reported, not replaced, so a damaged byte in a note is caught instead of silently becoming U+FFFD. `JsonReader.skipValue()` is never used on archive input.
- **An expected image entry is read up to its declared `bytes` plus one byte.** More bytes than declared stops the reading of the whole archive at once (the rest is not decompressed; `closeEntry()`, which would read through it, is not used), so the bytes written to the phone can never exceed what `receipts.json` declares, which the free-space check already allowed for. Fewer bytes, a wrong SHA-256, a duplicate entry or a ZIP error (CRC, truncation, unsupported method) mark the affected receipt as damaged, and a broken stream ends phase A.
- **Each staged page** must match its size and SHA-256, and `ImageFormats.detect` on its first bytes must give the format its extension names (a `.jpg` must be JPEG); otherwise the receipt is damaged. `readHeader` moves from `ReceiptRepository` into `ImageFormats` so both use it. **The phone-dependent header check (`hasImageBounds`) does not fail a restore:** a page that passes the checks above but whose header this phone cannot read is restored anyway (logged) and shows the existing "This page can't be shown" state. Reason: the SHA-256 proves the bytes are exactly what the app once stored, and refusing them would drop the original because of this phone's decoder; a save, by contrast, checks the header because a new file that no phone can read is not worth storing (③a). The scanner's "scanned pages are JPEG" rule is a save-time rule about the scanner's output and is not applied either: the archive records what was saved.
- Pages of a receipt may arrive in any order (a re-zipped archive may order `1.jpg, 10.jpg, 2.jpg`); a receipt is ready once every page of it has passed.
- **One failing page fails its whole receipt** (no partial receipts, ③a): its staging directory is deleted at once.
- Entries of receipts that will not be added (already on the phone, expired) are read through without being written or hashed, bounded like expected entries (declared `bytes` + 1).
- **Staged pages are made durable like a save's copy** (`fd.sync()` per file, then the staging directory synced before the commit), because after the insert a restored receipt with an empty or missing file after a power loss could not be repaired by restoring again (local wins).

### 5.4 Merge rules: local wins

| Receipt in the backup | On the phone | Result |
|---|---|---|
| Not in the trash | No receipt with this uuid | **Added** to the list. |
| In the trash, its 30 days not over (`!TrashRetention.isExpired(deleted_at, now)`) | No receipt with this uuid | **Added to the trash** with the backup's `deleted_at`, so it keeps the days it had left and the purge deletes it on time. |
| In the trash, its 30 days over | No receipt with this uuid | **Not restored**, counted as "deleted by the 30-day trash rule" (it would be purged at the next start anyway). |
| Any | A receipt with this uuid exists, in any state (list, trash, with a delete marker) | **Nothing changes**, counted as "already on this phone". No column, file or trash state of a local receipt is ever changed, also when the backup's note or trash state differs. |

- Expiry is decided at commit time with the injected `Clock` (UTC), like the purge. A wrong clock has the effects ③c already accepted (A1).
- **A receipt whose `added_at`, `updated_at` or `deleted_at` is later than now + 48 hours is not restored** and counts as "could not be restored" (decided at commit time with the injected `Clock`; the same margin as ③a's rule for photo times). Reason: the trash-time floor (③c, 5.3) sets every later `deleted_at` to at least the newest recorded time, so one far-future value from a damaged backup or a phone whose clock was far ahead would keep every receipt moved to the trash afterwards from ever being purged, and a far-future `deleted_at` would keep that receipt in the trash indefinitely. Up to 48 hours ahead (a small clock error) is restored as it is and only makes later moves to the trash keep receipts slightly longer. `captured_at` is not limited: it plays no part in the floor, and a save already limits photo times.
- A receipt deleted permanently after the backup was made is added again: that is how a merge by uuid works, and the question says so before restoring.
- Restore never deletes a local receipt and never touches a receipt directory that belongs to a row.

### 5.5 Adding one receipt: staging, then one commit

Phase A leaves each receipt that will be added complete in `filesDir/staging/<uuid>/` (named by the backup's uuid; saves use fresh random uuids, so they never collide). Before staging a receipt, a stale `staging/<uuid>/` (only possible from an earlier restore in the same process whose cleanup failed) is deleted with `FileTrees.deleteTree`; staging never holds committed data. A receipt without pages (3.3) gets an empty staging directory, so the commit creates its (empty) `receipts/<uuid>/` like for any other receipt. Phase B adds them in archive order, each under `storageMutex` and, from the first file move on, not cancellable. New `ReceiptRepository.commitRestoredReceipt(staged)`, which shares the move, re-check, insert and cleanup code with the save's `commitLocked`:

1. Database FAILED or BACKUP_FAILED: stop phase B (the remaining staging is deleted; the error screen takes over).
2. `countByUuid(uuid) != 0`: **already on this phone**; delete its staging; nothing else is touched.
3. `receipts/<uuid>/` exists although no row has this uuid: the leftover rule (5.6); if it does not allow going on, **could not be restored**, and that directory stays untouched.
4. `commitStaging(uuid)`: one atomic rename into `receipts/`, then a directory sync.
5. Re-check every page file (a regular file with exactly its declared size) and the database status.
6. `insertReceiptWithPages(entity, pageFileNames)` with the backup's values (3.3): receipt and pages in one transaction. The DAO's "at least one page" check moves to `createReceipt`, which already requires at least one source, so a restored receipt without pages (3.3) can be inserted.
7. A failure in 5 or 6: with the database FAILED, keep the files (no query may run); otherwise `removeUnreferencedReceiptDir(uuid)` (deletes the directory only after a query shows no row), exactly as a failed save (②).

Restore never writes or removes delete markers and never takes `permanentDeleteGate` (export and restore never run at the same time, 6.3). Because restore takes `storageMutex` for steps 2–7, it can never re-create a uuid between a permanent delete's row delete and its directory delete (③c, 4.3).

### 5.6 A directory without a row, and delete markers

**The leftover rule.** `commitStaging` refuses to replace an existing directory. A `receipts/<uuid>/` without a row can exist after a process death between step 4 and step 6 (of a restore, or of the original save), after a power loss that rolled back an insert, or after an interrupted permanent delete. Unlike a save, a restore must use the backup's uuid, so without a rule that receipt could never be restored again. Under `storageMutex`, right after step 2's query proved there is no row:

- The directory must be a real directory (not a link), and every entry in it a regular file (no link, no subdirectory), **each byte-identical (SHA-256) to one of the pages being committed for this receipt.**
- Then it is deleted with `FileTrees.deleteTree` (and `receipts/` synced), and the commit continues.
- Otherwise nothing is deleted and the receipt counts as "could not be restored"; the reason is logged.

Why this is safe: a page never changes once saved (owner decision: whole receipts only), so a leftover of this receipt holds the same bytes as its backup, and the rule deletes only files whose exact bytes are committed in the same step. Nothing unique can be lost. It is not a sweep: it looks only at the one uuid being restored, only after a successful query, and never at any other directory. The step-④ PR amends the "no automatic sweep" entry in `docs/DECISIONS.md` accordingly.

**Delete markers** (`filesDir/pending-deletes/<uuid>`):

| On the phone | What restore does | Afterwards |
|---|---|---|
| Marker, row exists | "Already on this phone"; nothing changes. | Start-up rule as always. |
| Marker, no row, no directory (the delete finished except for the marker) | Adds the receipt; the marker stays. | **Start-up rule: "row exists → remove the marker only"**, so the next start keeps the restored receipt and only removes the stale marker. |
| Marker, no row, directory exists (an interrupted permanent delete) | The leftover rule: its files are this receipt's own pages, so they match, are replaced by the backup's copy, and the marker stays (then as above). If they do not match: "could not be restored", nothing touched. | Then the next normal start finishes that delete (`finishPendingDeletes`), and restoring again adds the receipt. |

`finishPendingDeletes()` runs only at start-up and under `storageMutex`. If it runs while a restore is in phase B, the lock orders them: before the restore's commit it finds no row and deletes what the marker names (nothing that belongs to a row); after it, it finds the row and removes the marker only. Both orders keep the restored receipt.

### 5.7 Crash or process death during a restore

| When | After the restart |
|---|---|
| Pre-check, question, phase A | Only `staging/` was written; it is wiped at the start. Nothing on the phone changed. |
| Phase B, between receipts | The receipts added so far are complete (row and files); the rest are not added. Restoring the same file again adds them; the others count as already on the phone. |
| Phase B, after the rename and before the insert's commit (milliseconds per receipt), or a power loss that rolls back an insert | `receipts/<uuid>/` without a row: invisible and harmless ("leak rather than lose", ②). The next restore of the same backup replaces it through the leftover rule (5.6). |
| Phase B, a uuid with a delete marker | The start-up rule keeps the receipt (5.6). |

### 5.8 Result summary

Counts: **added** (and how many of them to the trash), **already on this phone**, **not restored: deleted by the 30-day trash rule**, **could not be restored** (a damaged or missing image, a time more than 48 hours in the future, a leftover directory that did not match, an I/O error while saving). Details go to the log, not to the dialog.

**Damaged backups (Q2).** When the index (`manifest.json`, `receipts.json`) is valid but some images are damaged, missing or cut off (for example a file from an interrupted export, or bit rot on a USB stick), phase A still checks everything before phase B starts. Recommended (Q2 a): phase B adds every receipt whose pages all passed, and the summary counts the rest as "could not be restored". With Q2 (b), phase B does not start when any receipt that would be added failed, and the dialog says the backup is damaged. Either way nothing on the phone changes except the receipts added, and an invalid index, a foreign file or a newer version restores nothing.

**Cancel** in phase A: everything staged is deleted; "Restore cancelled. Nothing was changed." In phase B: it stops after the current receipt; "Restore stopped: 40 of 117 receipts were added. Restore the same backup again to add the rest."

---

## 6. Running in the background, progress, one job at a time

### 6.1 Background and screen off (Q3)

A coroutine in `AppContainer.appScope` alone does not meet the roadmap's input: once the owner switches apps, Android may freeze the cached process (the cached-app freezer, on by default on recent versions) or kill it, and with the screen off the CPU may sleep, because nothing holds a wake lock.

**Recommended (Q3 a): a small foreground service plus a partial wake lock, only while a job runs.**

- `ArchiveService` (root package, next to `MainActivity`), declared `android:exported="false"` with `android:foregroundServiceType="dataSync"`, the type Android documents for "backup-and-restore operations, import or export operations". It holds no logic: it is started when a job starts, calls `ServiceCompat.startForeground(…, FOREGROUND_SERVICE_TYPE_DATA_SYNC)` at once, acquires a `PARTIAL_WAKE_LOCK` (6-hour timeout as a backstop), observes `ArchiveJobs.state`, and releases the wake lock and stops itself when no job runs. It is started only while the app is on screen (after the save or open screen returns, or after "Restore"), which Android allows.
- Its notification ("Exporting backup… 45%", channel "Backup and restore", low importance, updated at most once a second, tapping opens the app) is required by Android for a foreground service. The app does **not** ask for the notification permission: on Android 13+ the notification then does not appear in the shade, but the service runs, and Android lists Receipt Vault among the active apps. Progress is shown in the app.
- On Android 15+ a data-sync service may run 6 hours a day; `onTimeout` cancels the job (an export fails and deletes its file; a restore stops between receipts) and stops the service at once (Android requires `stopSelf` within seconds of `onTimeout`; the job's cleanup does not wait for it). Far beyond any personal vault.
- `onStartCommand` returns `START_NOT_STICKY`: after a process death the system must not restart the service, because there is no job to resume.
- **Permissions:** `android.permission.FOREGROUND_SERVICE`, `android.permission.FOREGROUND_SERVICE_DATA_SYNC` (Android 14+), `android.permission.WAKE_LOCK`. All are install-time (no prompt, not shown under Settings → Apps → Permissions), none is a network permission. `ManifestPermissionsTest`'s allowlist adds exactly these three, each with its reason, and a new test checks the service declaration; CI's `aapt2 dump permissions` network check is unchanged. The implementation confirms against the API 37 behavior changes that `dataSync` may still be started by a visible app; if not, it stops and reports to the coordinator instead of choosing another type.
- **Alternative (Q3 b):** no service and no new permission; the progress dialog keeps the screen on, and leaving the app pauses the job or, if Android ends the app, stops it (an export then leaves an unfinished file, a restore stops between receipts).
- **WorkManager is not used:** it is not a dependency yet (it arrives with ⑤), it adds `ACCESS_NETWORK_STATE` (to be removed), `RECEIVE_BOOT_COMPLETED`, `WAKE_LOCK` and its own database, and its strength, retrying persisted work after a process death, does not fit here: a half-written export cannot be resumed, and retrying a restore unattended is not wanted.

### 6.2 Progress

- `ArchiveJobs.state: StateFlow<ArchiveJobState>` in `AppContainer`, so it survives rotation and the activity being recreated: Idle, Exporting(phase, bytes done, bytes total), ExportFinished(result), RestoreChecking, RestoreReady(preview), RestoreRefused(reason), Restoring(phase, done, total), RestoreFinished(summary). A finished state stays until the owner taps OK.
- Export: one bar across the first read, the write and the check (each counts the image bytes once), with the phase as text and the sizes. Restore phase A: bytes read of the declared total; phase B: receipts added of those to add.
- Updates are throttled (at most every 100 ms or 256 KiB).

### 6.3 One job at a time

`ArchiveJobs` starts a job only while it is Idle; the dialog covers the app while a job runs, so the menu cannot start a second one. Export and restore therefore never run together (which 5.5 relies on).

---

## 7. Backup reminder and storage display (Q1)

**Recommended (Q1 a): record the state now, show it passively, design the reminder in ④b.**

- `AppPreferences.lastCheckedBackupAt` (epoch milliseconds, written only after an export's check passed, 4.5). The value stored is the clock reading taken right before the snapshot (4.2), not the time the check finished, so a receipt added or edited while the export was running counts as "since" the backup. Preferences, not Room (roadmap input); not exported and not restored, so a new phone says "No backup yet" until its first export.
- "Export backup" in the ⋮ menu gets a second line: "No backup yet", or "Last backup 12 days ago" (`DateUtils.getRelativeTimeSpanString`), followed by "· 5 receipts added or edited since" when there are any. That count is a new DAO query, `countAddedOrEditedSince(t)`: receipts whose `added_at` or `updated_at` is later than `t`, trash included (restored receipts keep their old times, so they do not count as new).
- **Storage:** the export dialogs show the backup's size ("120 MB of 1.2 GB", "1.2 GB" in the result), and the restore question shows the space needed and the free space. This is what large archives need. A standing "Receipt Vault uses 1.3 GB" line (③c's trash plan pointed to ④ for it) has no natural place before ④b designs the screens.
- **Deferred to ④b (roadmap note):** a reminder banner on the list (for example when no backup exists yet, or the last one is older than 14 days and receipts were added or edited since) and the standing storage line, both using the state recorded now.

Q1 (b) adds the banner now; Q1 (c) shows nothing in ④ and only records the time.

---

## 8. Screens and strings

### 8.1 Screens

- **`HomeScreen`:** the ⋮ menu gets the two items and the divider (`HomeTestTags.MENU_EXPORT`, `MENU_RESTORE`), callbacks `onExportClick` and `onRestoreClick`, and, with Q1 (a), a nullable `lastBackup` line text. Still stateless apart from whether the menu is open.
- **Launchers** (`ui/backup/BackupLaunchers.kt`): `rememberExportLauncher` (`CreateDocument("application/zip")`) and `rememberRestoreLauncher` (`OpenDocument`), built like `rememberImportLauncher`: created in `MainActivity` from the first frame, so a result delivered after the activity was recreated still arrives; a launch failure calls back instead of crashing. No persistable URI grant is taken.
- **`BackupViewModel`** (`ui/backup/`, activity-scoped like `HomeViewModel`, factory from `AppContainer`): receives the launchers' results, calls `ArchiveJobs`, maps `ArchiveJobState` to the dialog's state, formats sizes (`Formatter.formatShortFileSize`) and dates.
- **`BackupDialog`** (`ui/backup/BackupDialogs.kt`, stateless): one composable for every state: progress (determinate or "Reading backup…" indeterminate, phase text, sizes, the "keeps going" hint with Q3 a, Cancel), the restore question (Cancel / Restore), the export result, the restore summary, and the error. It is shown by `AppContent` over every screen while the status is READY and a job state is not Idle; it cannot be dismissed by tapping outside or Back while a job runs (Cancel is the way out). If the database becomes FAILED during a restore, the error screen replaces everything, as for any other write.
- Icons: new vector drawables `ic_backup` (Material "backup") and `ic_backup_restore` (Material "settings_backup_restore"), Apache 2.0 like the existing ones; `ic_backup` is also the notification's small icon.

### 8.2 Strings (all in `res/values/strings.xml`; wording may be polished)

| Name | Text |
|---|---|
| `home_menu_export` | Export backup |
| `home_menu_restore` | Restore from backup |
| `backup_none_yet` (Q1 a) | No backup yet |
| `backup_last` (Q1 a) | Last backup %1$s |
| plurals `backup_changed_since` (Q1 a) | · %d receipt added or edited since / · %d receipts added or edited since |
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
| `backup_keeps_going` (Q3 a) | You can leave the app or turn off the screen; it keeps going. |
| `backup_cancel` | Cancel |
| `backup_ok` | OK |
| `export_done_title` | Backup saved |
| plurals `export_done_message` | %1$d receipt (%2$d of them in the trash), %3$d pages, %4$s. The saved file was read back and checked. / … receipts … |
| `export_done_hint` | Keep a copy somewhere other than this phone, such as a computer. |
| `export_not_encrypted` | The backup is not encrypted: anyone with the file can see every receipt and note. |
| plurals `export_done_skipped_receipts` | %d receipt could not be read and is not in the backup. / %d receipts could not be read and are not in the backup. |
| `export_existing_file` | This file already exists. Save the backup under a new name, so the earlier backup stays until the new one is checked. |
| plurals `export_done_unreadable` | %d page could not be read and is not in the backup. / %d pages could not be read and are not in the backup. |
| `export_failed_title` | Backup not saved |
| `export_failed_message` | Nothing on this phone was changed. Try again, or choose another place to save the backup. |
| `export_failed_deleted` | The unfinished file was deleted. |
| `export_failed_file_left` | An unfinished file named %1$s may be left where you saved it. Delete it: it is not a complete backup. |
| `export_cancelled` | Backup cancelled. |
| `backup_error_code` | Code: %1$s |
| `restore_confirm_title` | Restore from this backup? |
| plurals `restore_confirm_backup` | Backup from %1$s · %2$d receipt / … receipts |
| plurals `restore_confirm_adds` | %d receipt is not on this phone and will be added. This can include receipts deleted after this backup was made. / %d receipts are not … |
| `restore_confirm_nothing` | Every receipt in this backup is already on this phone. Nothing will be added. |
| `restore_confirm_unchanged` | Receipts already on this phone, also those in the trash, stay exactly as they are. Nothing is deleted. |
| `restore_confirm_space` | Needs %1$s of storage; %2$s is free. |
| `restore_confirm_action` | Restore |
| `restore_done_title` | Restore finished |
| `restore_stopped_title` | Restore stopped |
| plurals `restore_done_added` | %d receipt added / %d receipts added |
| plurals `restore_done_added_trash` | (%d of them to the trash) |
| plurals `restore_done_present` | %d already on this phone |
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
| `backup_channel_name` (Q3 a) | Backup and restore |
| `backup_notification_export` / `_restore` (Q3 a) | Exporting backup… / Restoring backup… |

---

## 9. Data safety and hard constraints

| # | Constraint | How ④ complies |
|---|---|---|
| 1 | No network permission | No new library. The only new permissions (Q3 a) are the three install-time ones of 6.1; the allowlist test names them, CI's network check is unchanged, and restore and export never open a network connection (a cloud destination is the provider app's business, as the scanner is Play services'). |
| 2 | Images only in `filesDir` | Export writes only the archive, through SAF, to the place the owner picks (the constraint's exception). Restore writes images only into `filesDir/staging/` and `filesDir/receipts/`. |
| 3 | Save first, recognize later | Unchanged; restored receipts have no OCR state yet (⑤ queues them, 14.2). |
| 4 | Capture time vs transaction date | Both times are exported and restored exactly; no transaction date exists yet. |
| 5 | Extracted vs manual values | None yet; the README and the ⑥ note fix that later versions keep them in separate fields and that restore never overwrites local values. |
| 6 | Permanent delete removes the files | Export never deletes. Restore deletes only staging and, with proof, a leftover directory of the uuid it commits (5.6); no derived files are written. |
| 7 | No cloud backup | Unchanged: `allowBackup=false`, the extraction rules exclude everything; the ZIP export is the only way off the phone. |
| 8 | Upgrades never lose data | No schema change (section 10). |

Plus: a backup is **checked before it counts** (4.5); restore **validates before it touches anything** (5.2) and **never changes or deletes a local receipt** (5.4); every file-and-row change keeps ②'s order (files complete, then the row) under `storageMutex`; FAILED and BACKUP_FAILED stop every restore write ("leak rather than lose").

---

## 10. Schema impact

**None.** Room stays at version 2; no entity, column or index changes, so `SchemaIdentityHashTest`'s pins and `app/schemas/` stay unchanged and no migration or safety copy is involved.

Code-only changes in the data layer:

- `ReceiptDao`: new queries `allReceiptsWithPages()`, `allUuids()`, `countAddedOrEditedSince(since)` (Q1 a). Queries do not change the identity hash.
- `ReceiptDao.insertReceiptWithPages`: its non-empty check moves to `createReceipt` (5.5).
- `ReceiptRepository`: `permanentDeleteGate` and `withPermanentDeletesPaused` (4.2), `commitRestoredReceipt` (5.5, 5.6); `readHeader` moves to `ImageFormats`.
- `AppPreferences`: `lastCheckedBackupAt` (SharedPreferences, not Room).
- New package `com.receiptvault.app.data.archive` (`app/src/main/java/com/receiptvault/app/data/archive/`): `TimeCodec`, `ArchiveFormat` (constants, the v1 model and column mapping), `ArchiveWriter`, `ArchiveReader`, `ArchiveDocuments` (the SAF seam), `ArchiveExporter`, `ArchiveRestorer`, `ArchiveJobs` (the one-job state machine, held by `AppContainer`). `ArchiveService` lives in `com.receiptvault.app` (next to `MainActivity`); the launchers, `BackupViewModel` and `BackupDialog` in `com.receiptvault.app.ui.backup`.

Because stored data keeps its shape, the phone test needs no upgrade checks; it still checks that the real receipts are unchanged after a restore, because restore writes into the real vault (section 12).

---

## 11. Tests

All run with `./gradlew assembleDebug testDebugUnitTest`. Every generated screenshot is opened and checked (layout, clipping, overlap, dark-mode contrast).

**Robolectric constraints and seams.** There is no system save or open screen under Robolectric, so the launchers stay thin and the flows are tested from `BackupViewModel`'s callbacks with a URI, as ③a's import is tested from `onImagesPicked`. The exporter and restorer reach the document through a small `ArchiveDocuments` class with replaceable functions (`openOutput`, `openInput`, `delete`, `displayName`), in the style of `DatabaseBackup`'s seams; the defaults use `ContentResolver`, `DocumentsContract` and `OpenableColumns`; tests pass functions over temp files, or use `ShadowContentResolver`'s registered streams for the `ContentResolver` path. `DocumentsContract.deleteDocument` needs a real provider, so only the seam is tested. `java.util.zip` under Robolectric is the host JDK's, not Android's; the phone test runs the real one at normal sizes. HEIC headers use the existing `hasReadableImageHeader` seam. Other seams: failing or corrupting streams, a replaceable `usableSpace`, a hook between `commitStaging` and the insert (to leave a leftover directory), and a blocking output stream (to hold an export in its write step).

| Test | Kind | Proves |
|---|---|---|
| `TimeCodecTest` | JUnit | Round trip of epoch milliseconds with offsets −05:00, +05:45, +14:00, zero (`Z`), `.000`, years 0001 and 9999; `captured_at` gives back both columns; rejects: no offset, four fraction digits, offset seconds, beyond ±18:00, malformed. |
| `ArchiveJsonTest` | Robolectric (`android.util.Json*`) | Writer output for a known model equals a committed expected JSON; reader: every required key, every type error (including a quoted number), unknown and duplicate keys, null rules, uuid, source, page `file` names and extensions, sha256 form, count mismatches, size caps. |
| `ArchiveColumnCoverageTest` | Robolectric | Every column of every entity in the current schema JSON (`ReceiptDatabase.VERSION`) appears in the archive's column mapping; fails when a later step adds a column without deciding its archive treatment. |
| `ArchiveReadmeTest` | Robolectric | Every key the writer emits is named in `assets/archive/README.txt`; the README names the current `format_version`. |
| `ArchiveRoundTripTest` | Robolectric, real `ReceiptRepository` | A vault with: scans; an import whose `captured_at != added_at` with a negative offset; an import with `captured_at == added_at`; notes with line breaks, non-ASCII and emoji; a NULL note; a note edited later (`updated_at > added_at`); receipts with 1 and 3 pages in JPEG, PNG, WebP and HEIC; a receipt in the trash for 5 days; one whose 30 days are over but not yet purged. Export, check with `java.util.zip.ZipFile` (central directory valid) and the entry order, **wipe** (new container on empty `filesDir` and database), restore: **every column of every restored receipt equals the original** (all of 3.3; ids and the random part of file names excluded), pages in the same order with the same extension and **byte-identical files**, `captured_at == added_at` exactly where it was, the trashed receipt in the trash with its `deleted_at` and days left, the expired one not restored and counted, the list order identical. Summary counts as expected. |
| `ArchiveRestoreMergeTest` | Robolectric | **Restore twice → the second adds nothing**; rows and the file listing of `filesDir` identical. A local receipt with a different note, moved to the trash, or with a delete marker and its row → unchanged, counted as present. A receipt deleted permanently after the export → added again with all its files. A trashed receipt restored while local → stays where it is locally. **Future times:** `added_at`, `updated_at` or `deleted_at` exactly now + 48 h → added; 1 ms later (each of the three) → not restored, counted as could not be restored, nothing of it written; `captured_at` far in the future → added. |
| `ArchiveRestoreRejectTest` | Robolectric | Each refuses the whole file with its reason, and afterwards the database, `receipts/`, `pending-deletes/` and `staging/` are unchanged (staging empty): random bytes; an empty file; a ZIP of photos (foreign; rejected at its first entry without reading the rest); `format` wrong; `format_version` 0, 2 (newer), `"1"`; invalid `receipts.json` in each way of `ArchiveJsonTest`; metadata after an image; counts mismatch; not enough space (seam), with the amount to free; a truncated file inside the metadata. |
| `ArchiveRestoreDamageTest` | Robolectric | With a valid index: a flipped byte in one image; an image shorter and one longer than declared (the longer stops reading at declared + 1; bytes written never exceed declared); a missing image entry; a duplicate entry; PNG bytes in a `.jpg`; a file cut off in the images (as an interrupted export leaves it). Per Q2 (a): the intact receipts are added, the damaged ones counted, their staging deleted; per Q2 (b): nothing added. **Kept:** a page whose size, SHA-256 and format match but whose header fails `hasImageBounds` (seam) → the receipt is added with that page, and its receipt screen shows "This page can't be shown". |
| `ArchiveZipSlipTest` | Robolectric | Entries named `../x`, `/abs`, `receipts/<uuid>/../../evil.jpg`, with backslashes or NUL → skipped (host JDK; on the phone the platform ends the stream instead, 5.3); no file is created anywhere outside `staging/`'s own random names (listing of the app's data directory before and after). |
| `ArchiveBombTest` | Robolectric | Unknown entries beyond 16 MiB in total, and a highly compressed decoy, stop the reading early (bytes read bounded). |
| `ArchiveZip64Test` | Robolectric | The archive writer with more than 65,535 tiny entries → ZIP64 end records (`ZipFile` reads them) and the stream reader reads every entry. |
| `ArchiveRestoreLeftoverTest` | Robolectric | A process death between the rename and the insert (seam) → leftover directory; the next restore deletes it by the leftover rule and adds the receipt. A leftover with one non-matching file, a link or a subdirectory → untouched, counted as could not be restored. Marker without row or directory → added; then `finishPendingDeletes()` (new container) removes only the marker and the receipt stays with every file. Marker plus leftover directory → replaced, marker kept, the next start removes only the marker. `finishPendingDeletes()` running during phase B (both orders) → the restored receipt is kept. |
| `ArchiveRestoreFailureTest` | Robolectric | Database FAILED before phase B and between receipts → stops; committed receipts complete; remaining staging deleted; no query after FAILED (the counting `DelegatingReceiptDao`). An insert that fails → `removeUnreferencedReceiptDir` path. Cancel in phase A → nothing added, staging empty; Cancel in phase B → stops after the current receipt. |
| `ArchiveExportTest` | Robolectric | The verify step catches: an output stream that flips one byte, one that drops the tail, one that appends bytes (the `"w"` non-truncating case), and a destination that cannot be read back → failure, the document deleted (seam), preferences unchanged. Cancel during the write → document deleted, the gate released. A missing and an empty page file, and a page row with an invalid file name → left out, counted; a receipt row with a non-canonical uuid (raw SQL) → left out with its pages, counted; the archive valid and restorable, and such a backup still sets `lastCheckedBackupAt`. **No overwrite:** a destination whose size is above 0 → nothing written, nothing deleted, its bytes unchanged, the "already exists" message, preferences unchanged; size 0 or unknown → written. `export-changed` when a page's bytes differ between the two reads (seam). `receipts.json` above the cap → `export-too-large` (cap lowered by a seam). A successful export sets `lastCheckedBackupAt`, a failed one never does. |
| `ArchiveExportConcurrencyTest` | Robolectric | While an export is held in its write step (blocking stream): a save completes and its receipt is not in the archive; a note edit and a move to the trash complete; `deletePermanently` waits, and afterwards the archive holds every page of that receipt and the delete then completes with its files gone. The purge at start-up waits likewise. |
| `ArchiveFormatV1FixtureTest` | Robolectric | `app/src/test/resources/archives/format-v1.zip` (synthetic, a few hundred KB, generated once by a temporary generator test in an early commit and then removed, like ③c's `v1-from-main.db`) restores with every value as written in the test. Stays forever. |
| `ArchiveJobsTest` | Robolectric | One job at a time; state transitions; finished states stay until acknowledged; keep-alive started for working states and stopped otherwise. |
| `ArchiveServiceTest` (Q3 a) | Robolectric | Starts in the foreground with type `dataSync` and a notification; holds a partial wake lock while a job runs; releases it and stops itself when the job ends; `onTimeout` cancels the job. |
| `BackupViewModelTest` | Robolectric | Export URI → job; restore URI → pre-check → question with the preview counts; Restore → job; Cancel; launch failures → messages; nothing happens for a null URI. |
| `HomeScreenTest` (extended) | Compose | ⋮ → Export backup / Restore from backup call back; the last-backup line (Q1 a). |
| `BackupDialogTest` | Compose | Each state's texts and buttons; Cancel and Restore call back; no dismissal while a job runs. |
| `NavigationTest` / `MainActivityTest` (extended) | Robolectric, whole activity | ⋮ → Export → (URI) → progress → "Backup saved" → OK; ⋮ → Restore → (URI) → question → Restore → summary → the receipts in the list; a rotation during each dialog keeps it; a foreign file → the error dialog. |
| `ManifestPermissionsTest` (updated) | Robolectric | The allowlist is exactly the androidx.core permission plus the three of 6.1 (Q3 a); `ArchiveService` is not exported and has type `dataSync`. |
| `SchemaIdentityHashTest`, `MigrationTest` | — | Unchanged and still green (no schema change). |
| Screenshots (Roborazzi), each **light and dark** | Roborazzi | New: `backup_export_progress`, `backup_export_done` (with the unreadable-page and skipped-receipt lines and the not-encrypted line), `backup_export_existing_file`, `backup_export_failed` (file left, code), `backup_restore_reading`, `backup_restore_confirm`, `backup_restore_progress`, `backup_restore_done` (all four counts), `backup_restore_error_newer`, `backup_restore_error_no_space`. Updated: `home_menu_open` (both new items, and the last-backup line with Q1 a). |

**Only verifiable on the phone:** the real save and open screens and providers; Android's own ZIP code on the device; the foreground service, wake lock and freezer with the screen off; the look and feel. **Only verifiable by tests:** damaged, foreign, newer and hostile files; interrupted exports and restores; leftover directories and markers; concurrency with deletes and saves; ZIP64.

---

## 12. Manual test on device (for the PR description)

Only test receipts created in this test are ever deleted (`docs/DECISIONS.md`, Trash). Never uninstall the app.

**Before:**

1. Count the receipts in the list and in the trash (scroll to the end), or take screenshots.
2. Create three test receipts: scan "Test A" (note "Test A"); import one photo from the gallery as "Test B" (note "Test B") and take a screenshot of its receipt screen (its "Photo taken …" / "Imported …" lines); scan "Test C" with two pages (note "Test C") and move it to the trash. In the trash, note its "Deleted permanently in … days".

**Export (real save screen, screen off, real ZIP code):**

3. ⋮ → **Export backup** (with Q1 a, the item says "No backup yet"). The save screen suggests a name like `receipt-vault-backup-…zip`; choose Downloads (or a USB stick) and tap Save. As soon as the progress dialog shows, press the power button; wait 30 seconds, then turn the screen on and unlock: **"Backup saved"** shows, with the number of receipts (everything from step 1 plus 3, "1 of them in the trash"), a size and the "not encrypted" line. Tap OK. (With Q1 a: ⋮ now says "Last backup" with a time a moment ago.) Honest limit: this shows background running only when the export takes longer than the moment it takes to press the button, that is with a vault of a few hundred MB or more; with a small vault it only shows that the result survives the screen turning off. Do not swipe Receipt Vault away from Recents during an export: on some phones that stops it; the export then fails safely (the unfinished file is deleted or named, nothing on the phone changes) and can be repeated.
4. In the Files app, the backup is in Downloads with about that size.

**Restore (real open screen, merge on the real vault):**

5. Delete the three test receipts permanently, one by one: move "Test A" and "Test B" to the trash; in the trash, open each of "Test A", "Test B" and "Test C" and tap **Delete permanently** (do not use "Empty trash" if the trash holds other receipts).
6. ⋮ → **Restore from backup**, pick the file. The question shows the backup's date and count, "3 receipts are not on this phone and will be added …", and the space. Tap **Restore**. The summary says "3 receipts added (1 of them to the trash)" and the rest "already on this phone".
7. "Test A" and "Test B" are back in their places with their notes and pages; "Test B"'s time lines match the screenshot from step 2 exactly. In the trash, "Test C" has both pages, its note and the same days left as in step 2 (or one day less if a day has passed). The counts from step 1 are unchanged apart from the test receipts; open one real receipt with a note: unchanged.
8. Swipe the app away and open it again: everything is still there. Settings → Apps → Receipt Vault → Permissions: still none.

Afterwards, the test receipts can be deleted permanently as in step 5, and the backup file kept or deleted.

**PR note:** restoring the same file twice, damaged, foreign, newer and hostile files, replacing an existing file, cancellation, interrupted exports and restores, leftover directories and delete markers, concurrency with deletes and saves, and ZIP64 are covered by tests only (section 11); they cannot be produced on the phone in a controlled way.

---

## 13. Open questions for the owner

**Q1. Backup reminder and storage display.**
- **(a) Recommended:** "Export backup" in the ⋮ menu shows "No backup yet" or "Last backup 12 days ago · 5 receipts added or edited since"; the export and restore dialogs show sizes and free space. A reminder banner on the list and a permanent "storage used" line are designed with ④b's home screen, using the state recorded now.
- (b) As (a), plus a banner on the list now when a backup is due (none yet, or the last one is older than 14 days and receipts were added or edited since), with "Back up now" and "Later".
- (c) Nothing visible in ④; only the time of the last checked backup is recorded.

**Q2. A backup file that is partly damaged** (an image is damaged or missing, for example a file from an interrupted export or an old USB stick).
- **(a) Recommended:** add every receipt whose images are all intact and say how many could not be restored. Restoring later from a good copy adds the rest without duplicates.
- (b) Add nothing if anything that would be added is damaged.
- In both cases nothing on the phone is changed or deleted, and a file that is not a backup, comes from a newer version or has a damaged index restores nothing.

**Q3. Leaving the app during a long export or restore.**
- **(a) Recommended:** it keeps going when you switch apps or the screen turns off. Android needs three install-time permissions for this (a "data sync" foreground task, and keeping the processor awake): no prompt, none is a network permission, and while it runs Android lists Receipt Vault among the active apps. There is no progress notification unless you allow notifications for the app; the app does not ask.
- (b) It runs only while the app is open; the screen stays on meanwhile; leaving the app can pause or stop it (an export then fails, a restore stops between receipts). No new permissions.

---

## 14. Decisions and doc updates

### 14.1 `docs/DECISIONS.md` (new section "Backup archive", recorded by the step-④ PR)

- Archive format v1: `README.txt`, `manifest.json`, `receipts.json`, `receipts/<uuid>/<n>.<ext>` (1-based page numbers), in that order so restore can read it as a stream; every Room column mapped, local ids and the random part of page file names not exported; `format` identifier `receipt-vault-archive`.
- `format_version` is an integer that changes with any change of the archive's content or meaning; the writer writes only the current one; restore accepts every version from 1 through frozen per-version readers, each with a committed synthetic fixture archive; a newer version is refused before anything is touched, because restoring without its fields and then "local wins" would lose them permanently.
- Times: ISO-8601 with milliseconds and an offset; `captured_at` with its recorded offset (so it carries `captured_utc_offset_min`), the other instants in UTC; strict parsing, so every value round-trips exactly (`captured_at == added_at` stays meaningful).
- Images are STORED byte-for-byte with their CRC-32 and size in the local header, plus size and SHA-256 per page in `receipts.json`; text is DEFLATEd; ZIP64 comes from `ZipOutputStream` by itself.
- Never exported: local ids, page file name bases, `pending-deletes/`, `db-backups/`, `staging/`, preferences, other databases (datatransport), caches; rows are read through Room.
- JSON is written and read with the platform's streaming `android.util.JsonWriter` / `JsonReader` (no new library; strict reading by explicit type checks). The archive's `README.txt` lives in `assets/archive/`, is the format's documentation in English and is not in `strings.xml`.
- An export reads all rows in one read transaction and pauses only permanent deletes (`permanentDeleteGate`, taken before `storageMutex`) until its last image is written, because only a permanent delete can remove files of a receipt that has a row; saves, notes and trash moves never wait for an export.
- A backup counts only after the whole written file was read back with the same length and SHA-256 and parsed by the restore reader; any failure or cancellation deletes the unfinished document (best effort) and leaves the "last backup" state untouched.
- A missing, unreadable or invalidly named page, and a receipt row the format cannot hold, are left out of an export and reported, instead of making every backup fail; such a backup still counts as the last backup.
- An export never overwrites an existing file: a destination whose size is above 0 is refused before anything is written, because overwriting would destroy the earlier backup before the new one is checked.
- Restore applies the format and SHA-256 checks to every page but not the phone-dependent header check: a page whose bytes are proved to be the stored original is restored even if this phone cannot read its header (it shows "This page can't be shown"); this amends the "every page passes the same header check" entry for restores.
- Restore refuses a receipt whose `added_at`, `updated_at` or `deleted_at` lies more than 48 hours in the future (③a's margin), because through the trash-time floor one far-future value would stop the 30-day purge for every receipt moved to the trash later.
- Backups are not encrypted, and the app says so plainly (the export result and the README); encryption stays an idea.
- Restore reads the archive once as a stream (no random access, no local copy), checks the whole index before anything, never takes a path from the archive (zip-slip impossible by construction), bounds the bytes it reads, stages what it adds in `staging/`, and adds each receipt under `storageMutex` with ②'s order (files, re-check, rows in one transaction); local wins for every column and the trash state; a trashed receipt keeps its `deleted_at`, an expired one is not restored.
- **Amend the "no automatic sweep" entry:** restore deletes a `receipts/<uuid>/` without a row only for the uuid it is committing, right after a query proved no row, and only when every file in it is byte-identical to a page it commits in the same step; otherwise that receipt is not restored and the directory stays.
- **Amend the file-layout entry:** `filesDir/staging/<uuid>/` also holds a restore's staged receipts (named by the backup's uuid).
- Q2's answer (damaged backups).
- Q3's answer: with (a), a `dataSync` foreground service and a partial wake lock only while a job runs, with three install-time permissions allowlisted; no notification permission is requested; WorkManager is not used for this.
- Q1's answer: the last checked backup's time is stored in `AppPreferences`, not Room, and is neither exported nor restored.

### 14.2 `docs/ROADMAP.md`

- Step ④: each note becomes "Decided:" or is marked resolved as in section 2; at the end, tick ④.
- ④b, new inputs: the backup dialogs get the common design; the reminder banner and a standing storage line (if Q1 a), using `lastCheckedBackupAt`.
- ⑤, ⑥, ⑦ (every schema change): update the archive's column mapping (`ArchiveColumnCoverageTest` fails otherwise), bump `format_version` when exported data changes, keep every older reader, add the new version's fixture archive, and extend the round-trip test.
- ⑤: decide whether OCR results are exported or recomputed after a restore; restored receipts outside the trash are queued for OCR when it never ran.
- ⑥: manual values are always exported, extracted ones kept in separate fields; restore never overwrites local values (local wins).
- ⑦: the full-text index is rebuilt or updated after a restore (already noted).

### 14.3 `docs/IDEAS.md`

- New "Encrypted backups (not decided)": a password-protected archive; today's archive is plain, so anyone with the file can read the receipts.
- New "Repair from a backup (not decided)": restoring missing image files of a receipt that exists on the phone; today local wins, and the way is to delete the damaged receipt permanently and restore it.
- "Desktop access", option 1: the archive format is now documented in the archive's `README.txt`. Option 2 (automatic export to a synced folder) would need a persistable folder grant and scheduled work.
- "Batch operations": "export selected" would need a partial-archive flag in a later `format_version`.

### 14.4 Proposed `CLAUDE.md` changes (approving this plan approves exactly these)

1. Hard constraint 8, a new last bullet:
   ```
      - Every schema change also updates the backup archive: its column mapping (`ArchiveColumnCoverageTest`), a new `format_version` when exported data changes (restore keeps accepting every older version, each with a committed fixture archive), and the export/restore round-trip test.
   ```
2. Key facts table, a new row:
   ```
   | Backup archive | `format_version` 1, documented in `app/src/main/assets/archive/README.txt` |
   ```
3. Status line, in the implementation PR's first commit: `**Current:** step ④ ZIP export / restore — plan approved, in progress ([docs/plans/step-4-zip-export-restore.md](docs/plans/step-4-zip-export-restore.md)).`; as the last commit before merging: `**Current:** step ④ ZIP export / restore done (PR #<n>). Next: step ④b UI polish (plan mode).`

---

## 15. Risks

- **R1 The format is frozen once the owner holds a backup.** A mistake found later needs format v2 and a converter, never a silent change. Mitigations: the plan and code reviews, strict parsing, `ArchiveReadmeTest`, `ArchiveColumnCoverageTest`, and the committed v1 fixture.
- **R2 Device ZIP code and very large archives.** Tests run the host JDK's `java.util.zip`; Android's (OpenJDK-based since Android 7) runs only in the phone test, at normal sizes. ZIP64 is tested by entry count; an archive above 4 GB is not tested anywhere. Single images stay far below 4 GB, so only the central directory's ZIP64 records are involved, which the stream reader does not use.
- **R3 Provider quirks** (`"w"` without truncation, no read-back, no delete, no size). The whole-file check catches every write problem; a provider that cannot be read back cannot hold a backup; a cloud provider's read-back may only check its local copy; a failed delete is named in the message. A provider that reports no size cannot be checked for an existing file before writing (4.4); the save screen normally creates a new document, and a non-truncating overwrite would fail the check.
- **R4 An unfinished file after a process death** stays in the chosen folder. It never counts as a backup (the last-backup line, Q1 a), and a restore of it adds only its complete receipts and counts the rest as "could not be restored" (4.7).
- **R5 Memory and size limits.** `receipts.json` is capped at 64 MiB (about 60,000 receipts); the export refuses beyond it instead of writing a file restore would refuse. Parsed metadata needs memory in proportion to the receipts (about 10 MB for 10,000).
- **R6 The `dataSync` foreground service type** may be restricted in a future Android version; the 6-hour limit (Android 15+) cancels a job cleanly. Q3 (b) is the fallback.
- **R7 A merge brings back receipts deleted permanently after the backup.** By design; the question says so before restoring.
- **R8 A leftover directory with unexpected content** keeps that one receipt from being restored (counted, logged); nothing is deleted without proof.
- **R9 The archive is not encrypted.** Anyone with the file can read every receipt and note; the export result and the README say so plainly. Where it is kept is the owner's choice; encryption is an idea (14.3).
- **R10 A backup kept only on the phone** is lost with the phone; the result dialog says to keep a copy elsewhere.
- **R11 A damaged receipt on the phone** (missing image files) is not repaired by a restore, because local wins; deleting it permanently and restoring brings it back complete.
- **R12 Battery.** The wake lock is held only while a job runs, with a timeout.

---

## 16. Subagents and order of work

- **Implementation:** opus, **xhigh** (CLAUDE.md: data safety, export/restore). Suggested commits, each with its tests green: (0) `TimeCodec`, the v1 JSON writer and reader, the README, `ArchiveColumnCoverageTest`, `ArchiveReadmeTest`; (1) the ZIP writer and stream reader with its limits, `ArchiveZip64Test`; (2) export: DAO snapshot, `permanentDeleteGate`, first read, write, verify, cleanup, with its tests; (3) restore: `allUuids`, `commitRestoredReceipt` with the leftover rule, pre-check, phases A and B, the round-trip, merge, reject, damage, zip-slip, bomb, leftover and failure tests; the fixture generator in its own commit, then the committed `format-v1.zip` and the generator removed; (4) `ArchiveJobs`, `ArchiveService`, the permissions and the manifest test (per Q3); (5) launchers, `BackupViewModel`, dialogs, menu, strings, icons, screenshots; (6) the backup line (per Q1), the docs of section 14 and the approved CLAUDE.md changes.
- **Code review:** opus, **high**. It receives `git diff main`, CLAUDE.md, `docs/ROADMAP.md`, `docs/DECISIONS.md`, `docs/IDEAS.md`, `docs/DEV-ENV.md`, this plan, and the ③ and ③c plans (delete markers, the trash and its section 7).
- **Plan review before the owner approves:** an independent opus, high review of this plan is recommended; one Fable review is optional (CLAUDE.md allows it for data-safety plans), and worth it here because the archive format becomes permanent with the owner's first backup.
