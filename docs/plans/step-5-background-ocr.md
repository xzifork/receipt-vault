# Step ⑤ — Background OCR + line reconstruction

Draft — not approved

## What changes for the owner

- Every page is read with ML Kit Text Recognition on the phone after it is saved: scans, gallery imports, receipts added by Import, and every receipt already on the phone (once, after the update), newest first. Saving is as fast as before (`docs/CONSTRAINTS.md`, rule 19).
- Recognition runs through WorkManager, one page after another (how far "background" reaches: question 3).
- Each page's text is rebuilt into rows by position: the words of one printed row become one line, the text on the left and the amount (or whatever stands at the far right) on the right. This also works for camera photos added with Photos: a moderate tilt (more than ±5°), skew that differs across the page, and background around the receipt, whose text never merges into the receipt's rows.
- The receipt screen shows the recognized text and its state (being read, no text found, could not be read); where and how: question 1. The home list does not change; ⑥ adds merchant, date and total.
- When the scanner is not available (phones without Google Play services), its message points to Photos: "Scanner not available" / "Take a photo of the receipt, then add it with Photos."
- Latin script only; other scripts are an idea in `docs/IDEAS.md` (multi-language).
- The APK grows (question 4). New libraries: `com.google.mlkit:text-recognition` 16.0.1 and WorkManager 2.12.0, recorded in `README.md` ("License"); one pre-release dependency needs the owner (question 6).

## Data safety

This step changes stored data (schema 2 → 3), so it counts as data safety.

- **Schema 3**: three columns on `receipt_pages`, `ADD COLUMN` only (rule 8): `ocr_status TEXT NOT NULL DEFAULT 'pending'` (stored values `'pending'`, `'reading'`, `'done'`, `'failed'`, rule 11), `ocr_text TEXT` (NULL until read, empty when no text was found, one line per row with the right-hand part after a tab) and `ocr_attempts INTEGER NOT NULL DEFAULT 0`. Existing pages become `'pending'` with 0 attempts. Receipt rows and `updated_at` are not touched.
- The pre-upgrade safety copy (rule 9) runs as for 1 → 2. Migration tests 2 → 3 and 1 → 3 show every receipt and page row survives with the same values (`deleted_at` included, NULL too); schema 2 stays frozen.
- **Backup**: OCR columns are not exported (they can be made again from the images); imported pages start `'pending'`. `format_version` stays 1; `COLUMN_MAPPING` records the columns as not exported (rule 13).
- **Recognition writes only the OCR columns of a page that still exists**, by page id; it never changes an image, a receipt row or a note, and writes no files: images are decoded in memory (rules 2 and 4).
- **No page can crash the app on every launch**: before a page is decoded, it is set to `'reading'` and its `ocr_attempts` raised by 1 (committed). A page still `'reading'` when a later run starts (the process was killed in the background, crashed or ran out of memory) goes back to `'pending'` and is read again, at most 3 attempts in total; after the third it becomes `'failed'`. So a process killed by chance costs nothing, and a page that kills it every time stops after 3 tries. When WorkManager stops the worker, its current page goes back to `'pending'` and the attempt is not counted. "Read again" resets the count to 0. Decoding applies EXIF orientation (gallery photos, HEIC) and is downsampled to a pixel cap.
- **Queue**: one unique job, `APPEND_OR_REPLACE`, empty input data. The worker re-queries until no page is `'pending'`. Saves, Import and "read again" enqueue it; app start enqueues it only after the database is READY. An ML Kit error on a page counts as an attempt: the page goes back to `'pending'` until its 3 attempts are used, then becomes `'failed'` (never `Result.retry()`); "model unavailable" leaves pages `'pending'`, uncounted, and ends the run.
- **Background start**: if the database is not READY in its process (never opened there, FAILED, BACKUP_FAILED), the worker returns success at once without touching the database, so it never opens, upgrades or writes a failed database, and never deletes or purges (rules 6 and 10). The earlier decision that a background-started process only serves shared images stands (question 3).

## Tests

- Line reconstruction (plain JUnit, synthetic layouts): two columns, tilted ±5° and ±15°, skew that differs across the page (perspective), text in the background beside the receipt kept out of its rows, row without amount, amount without text, empty page, words in random order.
- Worker (Robolectric, `work-testing`, fake recognizer): pending → done / no text / failed; missing or broken file; page deleted while read; page saved during a run is read in the same chain; newest receipt first; a page left `'reading'` is read again and becomes `'failed'` after its third attempt, never read a fourth time; an ML Kit error counts toward the same 3 attempts; a stopped run puts its page back to `'pending'` without counting; "read again" resets the count; "model unavailable" leaves pages `'pending'`; not READY / FAILED / BACKUP_FAILED → success without a database access; a background-started process never opens the database (extends `ShareBackgroundStartTest`).
- Decoding: an EXIF-rotated photo reaches the recognizer upright; an image above the pixel cap is downsampled.
- Migrations 2 → 3 and 1 → 3, `SchemaIdentityHashTest` (version 3), `ArchiveColumnCoverageTest`, import leaves pages `'pending'`, export unchanged.
- Save and Import succeed when enqueueing fails (rule 19).
- `ManifestPermissionsTest` per question 5; no network permission.
- The receipt screen's page and zoom stay where they are when text arrives.
- Screenshots of every new text state, light and dark, normal and largest font; the scanner-unavailable message, light and dark.

## Manual test on device

In the debug app "Receipt Vault Debug". If it is empty, first install the current `main` build and add a few receipts: one with a note, one moved to the trash.

1. Before the update: Export and note the numbers on "Export finished" (receipts, in the trash, pages) and the note of one receipt.
2. Install this PR's build over it and open it. Export again: the numbers are the same; the note is unchanged; every image opens.
3. Open an older receipt and stay on it: its text appears (a "being read" state may show first) without leaving the screen.
4. Turn on airplane mode. Scan a printed receipt and open it: its text appears, each printed row (item and price) one line with the price on the right.
5. With the camera app, take a slightly tilted photo of a receipt with some background around it, add it with Photos and open it: its text appears, each printed row one line with the price on the right, with no background text mixed in.
6. Scan another receipt, go to the home screen right away, come back after a minute and open it: its text is there.
7. On a phone without Google Play services, in airplane mode: install this PR's build, add a receipt photo with Photos and open it: its text appears, and the scanner's message points to Photos.

## Questions for the owner

1. **How the text is shown.** Design concepts get a UX review before you choose (CLAUDE.md). Options: (a) a "Text" button in the info strip opening the text of all pages; (b) a switch between image and text on each page; (c) the text below the pages. Also: can the text be selected and copied?
2. **"Read again" in ⑤ or ⑥?** The product scope has "re-run OCR". Recommendation: ⑤, because it belongs to recognition and is the only way out of a `'failed'` page; ⑥ adds manual correction of extracted values.
3. **How far "background" reaches.** WorkManager's usual convention is work that survives the app's process ending and a phone restart (Android's guide: work "persist[s] across app restarts and device reboots") — option B. (A) Pages are read while the app's process lives after its screen was opened (open, or in the background after you leave); a page left unread after the app was removed from Recents or the phone restarted is read at the next opening. (B) The worker may also open the database in a process Android starts in the background (never upgrading or deleting), so reading also finishes after Recents or a restart; this overturns the earlier decision that such a process only serves shared images. Recommendation: A, despite the convention, because it keeps that decision and the simplest safe start-up, and recognition takes seconds per page, so the visible difference is text appearing at the next opening in rare cases. Checked: Android's persistent-work guide; WorkManager's source (`ForceStopRunnable` reschedules unfinished work when the app's process next starts).
4. **Where the reading model comes from.** Measured from the library files (native library per processor type plus model files; about 2.7 MB of library code comes on top): arm64-v8a 11.1 MB, armeabi-v7a 6.8 MB, x86 11.6 MB, x86_64 11.6 MB, models 1.5 MB. Options: (a) bundled, arm64-v8a only: about 15 MB more; a 32-bit-only phone cannot install the update and keeps the old app; (b) bundled, both ARM types: about 22 MB; (c) bundled, all types: about 45 MB; (d) downloaded once by Google Play services: the APK hardly grows, but pages cannot be read until the model is downloaded, which needs the internet once (not checked further). Recommendation: (a) if your phone is 64-bit (nearly every phone of recent years), else (b), because it reads offline from the first page at the smallest size. Checked: file sizes inside the AARs on Google Maven (not a built APK).
5. **Permissions** (rule 2). WorkManager's manifest adds `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED` and `FOREGROUND_SERVICE`; `ACCESS_NETWORK_STATE` is already removed from the app's manifest (rule 1) and no network constraint is used. Recommendation: keep `WAKE_LOCK` (granted at install, no prompt), remove the other two, which this step does not use (with 3B keep `RECEIVE_BOOT_COMPLETED`). Checked: WorkManager 2.12.0's manifest; in its source, wake locks are taken only for foreground work and work is rescheduled at the next app start when the boot permission is missing (`androidx-main`, to be confirmed on the phone).
6. **A pre-release library.** ML Kit Text Recognition needs `com.google.android.odml:image` `1.0.0-beta1`, Google's small image-container library for ML Kit's vision APIs (Android SDK License, covered by the additional permission in `README.md`). It cannot be avoided: text recognition 16.0.1 depends on it through `vision-common` (which has since 17.0.0) and the shared text recognition library, so the bundled and the Play services variants both need it, and Google Maven lists no other version of it. Allow it? Checked: the POMs and `maven-metadata.xml` on Google Maven.
