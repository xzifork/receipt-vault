# Step ⑤ — Background OCR + line reconstruction

Draft — not approved

## What changes for the owner

- Every page is read with ML Kit Text Recognition on the phone, after it is saved: scans, gallery imports, receipts added by Import, and every receipt already on the phone (once, after the update). Nothing waits for it: saving is as fast as before (`docs/CONSTRAINTS.md`, rule 19).
- Recognition runs through WorkManager, one page after another, while the app is open or in the background (how far "background" reaches: question 3).
- Each page's text is rebuilt into rows by position: the words of one printed row become one line, the text on the left and the amount (or whatever stands at the far right) on the right, even when the page is slightly tilted.
- The receipt screen shows the recognized text and its state (being read, no text found, could not be read). Where and how it is shown is chosen by the owner from design concepts (question 1). The home list does not change in this step; ⑥ adds merchant, date and total.
- Latin script only (English and other Latin-alphabet receipts); other scripts are an idea in `docs/IDEAS.md` (multi-language).
- The APK grows (question 4). New libraries: `com.google.mlkit:text-recognition` and WorkManager, recorded in `README.md` ("License") with `com.google.android.odml:image` `1.0.0-beta1`, a dependency that never had a stable release.

## Data safety

This step changes stored data (schema version 2 → 3), so it counts as data safety.

- **Schema 3**: two columns are added to `receipt_pages` with `ADD COLUMN` only (rule 8): `ocr_status TEXT NOT NULL DEFAULT 'pending'` (stored values `'pending'`, `'done'`, `'failed'`, explicit strings, rule 11), `ocr_text TEXT` (NULL until read; empty when no text was found; one line per row, the right-hand part after a tab). Existing pages become `'pending'` and are read after the update. No receipt column changes; `updated_at` is not touched by recognition (it records the user's own changes).
- The existing pre-upgrade safety copy (rule 9) runs before the upgrade, as for 1 → 2. Migration tests 2 → 3 and 1 → 3 show every receipt and page row survives with the same values (including `deleted_at`, NULL included); schema 2 stays frozen (`SchemaIdentityHashTest`).
- **Backup**: the OCR columns are not exported; they can always be made again from the images. Imported pages start as `'pending'` and are read again. The exported data and its meaning do not change, so `format_version` stays 1; `COLUMN_MAPPING` records the new columns as "not exported" (rule 13).
- **Recognition writes only the OCR columns of a page that still exists**, matched by the page's id; it never deletes, moves or changes an image, a receipt row or a note, and writes no files: images are decoded in memory only (rules 2 and 4). A page deleted while it is being read is simply skipped.
- **Background start**: the worker never upgrades the database and never finishes deletes or purges the trash (rule 6). With question 3's recommended answer it does nothing in a process whose screen was never opened, so the earlier decision that such a process "only serves the image" stands.
- A failed or corrupt database is never written to (rule 10): the worker stops when the status is FAILED or BACKUP_FAILED.
- A page whose file cannot be read or decoded becomes `'failed'`; an ML Kit error is retried a few times and then becomes `'failed'`. One unique WorkManager job reads all `'pending'` pages; saves, Import and app start enqueue it, so a page saved while it runs is never left pending.

## Tests

- Line reconstruction (plain JUnit): two-column receipt, tilted ±5°, a row with no amount, an amount without left text, an empty page, words in random order.
- Worker (Robolectric, `work-testing`, fake recognizer): pending → done / no text / failed; a missing or broken file; a page deleted during recognition; a page saved during a run; stop and resume; nothing done when the database is not READY in the process, FAILED or BACKUP_FAILED; never opens or upgrades the database in a background-started process (extends `ShareBackgroundStartTest`).
- Migration 2 → 3 and 1 → 3 (`MigrationTestHelper`, `v1-from-main.db`), `SchemaIdentityHashTest` for version 3, `ArchiveColumnCoverageTest`, round trip: import leaves pages `'pending'`, export unchanged.
- Save and Import still succeed when enqueueing fails (rule 19).
- `ManifestPermissionsTest` updated for question 5's answer; no network permission.
- Screenshots, light and dark, normal and largest font, of every new text state on the receipt screen.

## Manual test on device

1. Before installing, note how many receipts the list and the trash show, and the note of one receipt.
2. Install the update over the current app and open it: the list and the trash show the same receipts, the note is unchanged, every image opens.
3. Wait a minute with the app open, then open an older receipt: its text is shown.
4. Turn on airplane mode. Scan a printed receipt and open it: within a few seconds its text is shown, and each printed row (item and price) is one line with the price on the right.
5. Scan another receipt, go to the home screen right away, come back after a minute and open it: its text is there.

## Questions for the owner

1. **How the text is shown.** Before you choose, design concepts get a UX review (CLAUDE.md). Options: (a) a "Text" button in the receipt screen's info strip that opens the text of all pages; (b) a switch between image and text on each page; (c) the text below the pages. To be decided: whether the text can be selected and copied.
2. **"Read again" in ⑤ or ⑥?** The product scope has "re-run OCR". Recommendation: ⑤, because it belongs to recognition and is the way out of a failed page; ⑥ adds manual correction of the extracted values.
3. **How far "background" reaches** (revisits the decision that a process started in the background only serves shared images, which says step ⑤ revisits it). (A) Recognition runs while the app's process is alive after the screen was opened (open, or in the background after you leave); a page left unread because the app was removed from Recents or the phone restarted is read at the next opening. (B) The worker may also open the database in a process Android starts in the background (never upgrading it, never deleting anything), so reading also finishes after Recents or a restart. Recommendation: A, because it keeps the earlier decision, and the difference only shows as text appearing at the next opening instead of earlier.
4. **Where the reading model comes from.** (a) Bundled in the APK: works offline from the first page; the APK grows by about 22 MB if it ships only for ARM phones (arm64-v8a and armeabi-v7a, which covers current phones; x86 emulators could not install it), or about 45 MB for every processor type. (b) Downloaded once by Google Play services (like the document scanner, a separate app): the APK hardly grows, but pages cannot be read until Play services has downloaded the model, which needs the internet once. Recommendation: (a) for ARM only.
5. **Permissions** (rule 2). WorkManager adds `WAKE_LOCK` (granted at install, no prompt; WorkManager uses it only for long work in the foreground, which this step does not use) plus `RECEIVE_BOOT_COMPLETED` and `FOREGROUND_SERVICE`. Recommendation: keep `WAKE_LOCK` and remove the other two, which this step does not need (with 3B, keep `RECEIVE_BOOT_COMPLETED` so work resumes after a restart without opening the app).
