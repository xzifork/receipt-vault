# Step ⑤ — Background OCR + line reconstruction

Draft — not approved

## What changes for the owner

- Nothing new is visible except the scanner-unavailable message: the app reads every page and stores its text, but shows it nowhere yet. ⑥ shows merchant, date and total and adds "Read again".
- Every page is read with ML Kit Text Recognition on the phone after it is saved: scans, gallery imports, receipts added by Import, and every receipt already on the phone (once, after the update), newest first. Recognition never delays or blocks a save (`docs/CONSTRAINTS.md`, rule 18).
- Recognition runs through WorkManager, one page after another, while the app's process lives after its screen was opened (open, or in the background after leaving it). A page left unread when the app was removed from Recents or the phone restarted is read at the next opening.
- Each page's text is rebuilt into rows by position: the words of one printed row become one line, the text on the left and the amount (or whatever stands at the far right) on the right. This also works for camera photos added with Photos: a tilt up to about ±15°, skew that differs across the page, and background around the receipt, whose text is kept out of the receipt's rows.
- When the scanner is not available, its message depends on why: without Google Play services, or with Play services turned off, it points to Photos ("Scanner not available" / "Take a photo of the receipt, then add it with Photos."); with Play services too old, it keeps "Update Google Play services, then try again." (`GoogleApiAvailability`; screenshots of both, light and dark).
- Latin script only; other scripts are an idea in `docs/IDEAS.md` (multi-language).
- **Two release APKs**, same package name, signing key and `versionCode`, so either installs over the other and keeps the receipts:
  - **Standard** `ReceiptVault-<version>.apk`: text recognition through Google Play services (`com.google.android.gms:play-services-mlkit-text-recognition` 19.0.2). Play services downloads the shared model once (the phone needs internet once; the app itself stays offline, rule 1); the APK hardly grows. When the model is missing, the app requests the download from Play services (`ModuleInstallClient`, urgent install); until it is there, pages stay `'pending'` and are read once it arrives (when the download finishes while the app runs, otherwise at the next opening or save).
  - **Without Google Play services** `ReceiptVault-<version>-no-google-play.apk`: the model is bundled (`com.google.mlkit:text-recognition` 16.0.1), arm64-v8a only, about 13 MB more (an 11 MB native library, 1.5 MB of model files, 1 MB of code); a 32-bit-only phone cannot install it.
  - `text-recognition` 16.0.1 itself depends on `play-services-mlkit-text-recognition` (19.0.1, resolved to 19.0.2), so the build without Google Play services holds both backends; ML Kit uses the bundled one because its module descriptor is in the APK (`TextRecognizerOptions` asks `DynamiteModule.getLocalVersion` for `com.google.mlkit.dynamite.text.latin`). `ModuleInstallClient` (in `play-services-base` 18.5.0) is called only from the standard build's source set.
- New libraries: the two above, WorkManager 2.12.0, and the pre-release `com.google.android.odml:image` 1.0.0-beta1 that both text recognition libraries need (approved by the owner, 2026-12-06). `README.md`'s dependency table ("License") lists every new library that ends up in either APK, transitive ones included (`play-services-mlkit-text-recognition-common`, `vision-common`, `vision-interfaces`, `text-recognition-bundled-common`, odml image).
- WorkManager's `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` and `FOREGROUND_SERVICE` permissions are removed, like its `ACCESS_NETWORK_STATE` (rules 1 and 2).
- Other docs: `docs/CONSTRAINTS.md` gets rule 19 (see "Data safety"). The `release` skill: the two release APKs; `release.yml` builds, checks (as today) and attaches both. `android-ci.yml` builds and checks both (manifest, permissions, APK contents, recognizer wiring as in "Tests"), runs the full unit and screenshot suite for the standard build only, and uploads the standard debug APK only. `CLAUDE.md`: the required-checks command covers both builds (owner decision, 2026-12-08).

## Data safety

This step changes stored data (schema 2 → 3), so it counts as data safety.

- **Schema 3**: three columns on `receipt_pages`, `ADD COLUMN` only (rule 8): `ocr_status TEXT NOT NULL DEFAULT 'pending'` (stored values `'pending'`, `'done'`, `'failed'`, rule 11), `ocr_text TEXT` (NULL until read, empty when no text was found, one line per row with the right-hand part after a tab) and `ocr_attempts INTEGER NOT NULL DEFAULT 0`. Existing pages become `'pending'` with 0 attempts. Receipt rows and `updated_at` are not touched.
- The pre-upgrade safety copy (rule 9) runs as for 1 → 2. Migration tests 2 → 3 and 1 → 3 show every receipt and page row survives with the same values (`deleted_at` included, NULL too); schema 2 stays frozen.
- **Backup**: OCR columns are not exported (they can be made again from the images); imported pages start `'pending'`. `format_version` stays 1; `COLUMN_MAPPING` records the columns as not exported (rule 13).
- **Recognition writes only the OCR columns of a page that still exists**, by page id; it never changes an image, a receipt row or a note, and writes no files: images are decoded in memory (rules 2 and 4).
- **No page can crash the app on every launch** (recognition starts with the app, so such a page would keep it from opening, and no export could be made): before a page is decoded, its `ocr_attempts` is raised by 1 and committed; that is the crash marker, with no separate status. A `'pending'` page is decoded only while it has fewer than 3 attempts; one with 3 attempts that is still `'pending'` (the process was killed, crashed or ran out of memory on its last attempt) becomes `'failed'` at the next run without being decoded.
- **Background start** (new rule 19 in `docs/CONSTRAINTS.md`: a process Android starts in the background never opens or upgrades the database until the app's screen opens in that process): if the database is not READY in its process (never opened there, FAILED, BACKUP_FAILED), the worker returns at once without touching the database. It checks again before every write and stops when the database is not READY (rule 10). So it never opens, upgrades or writes a failed database, and never deletes or purges (rules 6 and 10).
- **Recognition pauses while an export or import runs** (`ArchiveJobs.state` not idle) and resumes after it: recognition runs in the app's process, and a crash there during an export over an earlier backup (opened with `"wt"`, which truncates it) would leave neither backup.

## Tests

- Line reconstruction (plain JUnit, synthetic layouts): two columns, tilted ±5° and ±15°, skew that differs across the page (perspective), text in the background beside the receipt kept out of its rows, row without amount, amount without text, empty page, words in random order.
- Worker (Robolectric, `work-testing`, fake recognizer): pending → done / no text / failed; missing or broken file; page deleted while read; page saved during a run is read in the same chain; newest receipt first; the attempt is committed before decoding, a page left `'pending'` with fewer than 3 attempts is read again, one with 3 becomes `'failed'` and is never decoded a fourth time; a missing model leaves pages `'pending'` without using an attempt, and in the standard build requests the download once and enqueues the worker when it completes (fake install client); not READY / FAILED / BACKUP_FAILED → no database access; the database stops being READY during a run → no further write; a background-started process never opens the database (extends `ShareBackgroundStartTest`); no page is decoded while an export or import runs, and recognition resumes after it.
- Recognizer errors, timeouts, a run stopped by WorkManager, photo orientation and very large images: tests for the behaviour the implementer chooses.
- Migrations 2 → 3 and 1 → 3, `SchemaIdentityHashTest` (version 3), `ArchiveColumnCoverageTest`, import leaves pages `'pending'`, export unchanged.
- Save and Import succeed when enqueueing fails (rule 18).
- Both builds: manifest, permissions and APK contents are checked; the full unit and screenshot suite runs for the standard build only.
- Recognizer wiring (CI, both APKs): the build without Google Play services contains the classes `com.google.android.gms.dynamite.descriptors.com.google.mlkit.dynamite.text.latin.ModuleDescriptor` (selects the bundled model) and `com.google.mlkit.vision.text.bundled.common.BundledTextRecognizerCreator`, the files `lib/arm64-v8a/libmlkit_google_ocr_pipeline.so` and `assets/mlkit-google-ocr-models/`, and no other `lib/<abi>/`; the standard APK contains none of them. Class names come from the APK's dex files, file names from its file list.
- `ManifestPermissionsTest`, both builds: no network permission, no `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` or `FOREGROUND_SERVICE`. Background work runs without them: in WorkManager 2.12.0 the only wake lock is taken for foreground work (`Processor.startForeground`), which this step does not use; the ML Kit and Play services libraries in the build take none; after a restart, unfinished work is rescheduled when the app next starts (`ForceStopRunnable`).
- Screenshots: the scanner-unavailable message, light and dark.

## Manual test on device

In the debug app "Receipt Vault Debug" (standard build), which holds only test data. If it is empty, first install the current `main` build and add a few receipts.

1. Install this PR's build over it and open it: the list and the trash still hold the receipts, and an image opens.
