# Step ③a "Gallery import": plan

Done; superseded where `docs/DECISIONS.md` says otherwise.

**Status: approved by the owner** (no open questions; the owner's decisions are applied, see section 11).

Revised after the second review: wording, tests and failure-mode clarifications only; no design change.

- Branch: `feat/3a-gallery-import`, started from `main` after step ③ is merged. This file is committed as `docs/plans/step-3a-gallery-import.md` on that branch.
- Builds on step ② (schema v1 with `captured_at`, `captured_utc_offset_min`, `added_at`, `source`; `ReceiptRepository.createReceipt(uris, source)`; `ReceiptFiles`) and step ③ (navigation, detail screen, `storageMutex`, the non-symlink-following delete in `ReceiptFiles`, the activity-scoped `HomeViewModel` passed into the Home entry).
- Implementation subagent: opus, xhigh (this step changes the shared save path, which is data-safety work). Review subagent: opus, high.
- Acceptance criteria: `docs/ROADMAP.md`, step ③a.
- Library versions were checked on 2026-11-27 against dl.google.com; manifests were read from the downloaded AARs.
- minSdk is 30 (Android 11). Version-dependent behavior is called out where it matters (photo picker availability and ordered selection on Android 11–12; reading a HEIC photo's date).

---

## 1. What the owner will see on the phone

1. **Home list:** the top bar gets an **"Import"** button (a gallery icon plus the word "Import"). The "Scan" button stays bottom-right.
2. **Import** opens Android's photo picker (the system's own screen; **no permission prompt**). The picker numbers the photos in the order you tap them. Tap "Add"/"Done".
3. **One photo picked:** it is imported right away as a new receipt with one page.
4. **Several photos picked:** the app asks "Import 3 images" with three choices:
   - **Combine into one receipt:** one receipt whose pages are the photos, in the order you tapped them.
   - **Import as 3 receipts:** each photo becomes its own one-page receipt.
   - **Cancel:** nothing is imported (Back does the same).
   The question survives rotating the phone.
5. While the photos are copied, the thin progress bar shows. Then the new receipt appears and **the list scrolls to it** (with "Import as N receipts", to the first new one).
6. **Its date is the photo's own date** (when the photo was taken), not today, so an older photo lands at its date in the list, not at the top. Photos without a recorded date (for example screenshots) use the import time. A combined receipt uses the **earliest** photo date among its pages.
7. **Receipt screen** for an imported receipt shows, under the image, "Photo taken 3 Nov 2026, 18:22" and "Imported 27 Nov 2026, 14:03". When no photo date was found, it shows only "Imported 27 Nov 2026, 14:03". Scanned receipts keep "Scanned …".
8. **Cancelling the picker** changes nothing and shows no message.
9. **The photos are copied** into the app exactly as the picker hands them over (Android's photo picker may remove location data from what it hands over; the app changes nothing). Deleting or editing the originals in the gallery later does not affect the receipt, and deleting the receipt does not touch the originals.
10. **Supported formats: JPEG, PNG, WebP and HEIC/HEIF.** Anything else (AVIF, GIF, BMP, RAW/DNG, …) is rejected with a message naming the supported formats.
    - One photo, or "Combine": if any photo is unsupported or unreadable (for example a Google Photos cloud photo while offline), **nothing** is imported and a short message says so. A receipt never has missing pages.
    - "Import as N receipts": each photo succeeds or fails on its own. If some fail, a message says how many were imported, for example "Imported 2 of 3 images. The others couldn't be read or aren't JPEG, PNG, WebP or HEIC."
11. **Works without Google Play services' scanner and in airplane mode** (for photos stored on the phone). It is the way in for phones that cannot scan.
12. **Known limitation (from ③):** a very long image, such as a long scrolling screenshot, imports fine, but on the receipt screen it is shrunk to 4096 pixels in height and can be unreadable when zoomed in. The stored file keeps its full resolution.
13. **Not in this step:** reordering or removing single pages (owner decision: whole receipts only; a wrong import is deleted and imported again), other ways of grouping the picked photos (future idea only, section 11), editing images, sharing, OCR (⑤).

No runtime permission is requested. The photo picker grants access only to the photos the user selects, without any storage or media permission.

All user-visible text, including the question and its buttons, lives in `strings.xml` (counts use `<plurals>`). The wording above is a proposal and may be polished in review. The Import icon is a vector drawable in `res/drawable/`; no icon library is added.

---

## 2. Photo picker

- `rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia())` with `PickVisualMediaRequest(mediaType = ImageOnly, isOrderedSelection = true)`. This is in `androidx.activity` 1.13.0, which the app already uses. Its manifest adds nothing (checked), and the contract needs **no permission**. `ImageOnly` means the picker offers no videos.
- **Availability on minSdk 30.** On Android 13+ the system photo picker is part of the OS. On Android 11 and 12 it arrives through Google Play system updates (the MediaProvider module; androidx detects it with `SdkExtensions.getExtensionVersion(R) >= 2`), which practically every Android 11–12 phone with Google Play has. Only where it is missing, androidx falls back to Google Play services' picker if installed, and otherwise to the system document picker (`ACTION_OPEN_DOCUMENT`, `image/*`, multiple). The fallbacks also need no permission. The optional Play-services backport `<service>` manifest entry is **not** added (keeps the manifest unchanged; the fallbacks are acceptable).
- **Picker launch failure.** If no app can handle the picker intent (`ActivityNotFoundException`, for example a stripped-down phone without any of the pickers above), the launch is caught, the double-launch guard is reset, and the message "No app is available to choose photos" is shown (from `strings.xml`). No crash.
- **Ordered selection.** `isOrderedSelection` sets `android.provider.extra.PICK_IMAGES_IN_ORDER`. The system photo picker honors it in its current versions, which reach Android 11–14 phones through Google Play system updates (confirmed in the phone test, section 10). An older picker version or a fallback picker may ignore it; the pages then follow that picker's own order (risk R1). No reorder feature is added (owner decision); a wrong order is fixed by deleting and re-importing.
- The default maximum (`MediaStore.getPickImagesMaxLimit()`, usually 100) is used, with no app page limit (consistent with ② D4).
- **Double-launch guard**, like the scanner's: Import taps are ignored while the picker launch is in progress or the picker is open. The guard is reset by the result (including cancel) and by a launch failure.
- The launcher is registered in `MainActivity` before the database check, next to the scan launcher, and the result goes to the activity-scoped `HomeViewModel` that ③ passes into the Home entry. A result delivered after the activity was recreated is still handled.
- **Read access is temporary.** The URIs are read only by the save path, immediately after the result (one photo) or after the user's choice (several). `takePersistableUriPermission` is never called, and nothing is ever written to the URIs. A read grant delivered with an activity result lasts while the receiving activity's task (`MainActivity`) exists, not while the process lives. It can end while the process lives on (for example when the user presses Back on the list, which on Android 11 finishes the root activity). It may survive a background process kill (the task stays in Recents and the activity is restored), but that cannot be relied on: removing the task, a force-stop or a reboot end it. So picked URIs are never stored for later, and a save still opening photos when the grant ends fails as described in risks R6 and R7.
- **A revoked grant is logged distinctly.** A `SecurityException` from `openInputStream` is logged with its own message ("read permission for the picked photo is gone"), separate from other read failures, so a device log shows this case clearly. It is handled like any other unreadable photo (section 4.6).
- **Cloud photos** (the picker on Android 14+ can show Google Photos cloud items): fetching them is done by the picker/Photos app, not by our app, so hard constraint 1 is unaffected. Offline, opening such a URI fails, and that photo's import fails (section 3).

---

## 3. One photo or several: what gets imported

A tiny pure function (`importSelection(uris)`, tested like ②'s `scannedPagesToSave`) decides:

| Picker result | Action |
|---|---|
| Empty (cancel) | Nothing; no message. |
| One URI | Import it directly as one receipt (no question). |
| Two or more URIs | Show the question (section 1, item 4). |

**The pending selection** (the URIs and the question's visibility) is kept in the activity-scoped `HomeViewModel`, so it survives rotation. It is deliberately **not** kept across process death: the picker's read grant lasts while `MainActivity`'s task exists. It may survive a background process kill (task in Recents, activity restored), but that cannot be relied on (removing the task, a force-stop or a reboot end it), so a selection is not kept across process death. If Android closes the app while the question is shown, the question is gone when the app reopens, and the user picks again (risk R6).

**Combine into one receipt:** one `createReceipt(uris, IMPORT)` call with all URIs in tap order. All-or-nothing (section 4.6).

**Import as N receipts:** N `createReceipt(listOf(uri), IMPORT)` calls, one per photo, **one after another in tap order**.

- Each receipt is all-or-nothing on its own; there are never partial receipts.
- A failed photo does not stop the others.
- The progress bar shows until the last one finishes.
- **Outcome message:** all succeed → no message (like scans, ② D6); some or all fail → "Imported K of N images. The others couldn't be read or aren't JPEG, PNG, WebP or HEIC."
- If the database becomes FAILED during the batch, the remaining photos are not attempted (the database-error screen replaces everything).
- After the batch, the list scrolls to the first receipt that was created (in tap order).

**Cancel** (button or Back): the pending selection is dropped; nothing is read.

---

## 4. Save path: the shared `createReceipt(uris, source)`

Import calls the existing `ReceiptRepository.createReceipt(uris, ReceiptSource.IMPORT)` in the application scope, with the `isSaving` progress bar, as for scans. Scans and imports keep **one** save path. The changes:

### 4.1 Prepare outside the lock, commit under it

In ②, the whole save (including reading the source URIs) runs under the save mutex, now ③'s `storageMutex`. Reading a picked URI can be slow or stall (a large photo, a cloud photo on a slow connection), and while it held the lock, deletes and other saves would wait. ③a therefore splits the save into two phases. **This changes ②'s save design and is recorded in `docs/DECISIONS.md`.**

**Phase 1, prepare (no lock):**

1. If the database status is FAILED: throw `DatabaseFailedException`; nothing is touched.
2. Read the clock once (as in ②): this is `added_at` and, for a scan, also `captured_at`.
3. Generate the receipt `uuid` and create `filesDir/staging/<uuid>/`. The uuid is new for every save, so concurrent saves never share a staging directory.
4. For each page, in order:
   - Copy the URI into `staging/<uuid>/<page-uuid>.part` and `fsync` it (section 4.2).
   - The file must be non-empty.
   - Detect the format from the staged file and rename it to its final name `<page-uuid>.<ext>` (section 4.2).
   - Header check (section 4.3).
   - For imports only: read the photo time from the staged file (section 5).
5. `fsync` `staging/<uuid>/`.

Any failure or cancellation in phase 1 deletes `staging/<uuid>/` with ③'s non-symlink-following delete and rethrows. Staging never holds committed data, so this is always safe.

The same cleanup also covers the wait for `storageMutex` between the phases: if the coroutine is cancelled or fails while waiting for the lock, `staging/<uuid>/` is deleted too. The implementation wraps `withLock` in the same `try` that cleans staging, so cancellation while waiting cleans staging and commits nothing, and there is no gap where a prepared staging directory is left behind until the next start.

**Phase 2, commit (under `storageMutex`, `NonCancellable`):**

6. If the database status is FAILED: delete `staging/<uuid>/` and throw. Nothing was committed.
7. Move `staging/<uuid>` to `receipts/<uuid>` atomically and `fsync` `receipts/` (as in ②).
8. Re-check that every page file exists and is non-empty; re-check the status (FAILED → no insert, files kept, as in ②); insert all rows in one transaction.
9. On a re-check or insert failure: ②'s "leak rather than lose" cleanup (delete `receipts/<uuid>` only after a successful query shows no row; uses ③'s `deleteReceiptDir`).

**After the commit:** best-effort delete of the scanner's temporary files, **for scans only** (`source == SCAN`; defence in depth, since it already ignores `content://` URIs).

The startup wipe of `staging/` (synchronous, before any save can start) is unchanged, so a process death during phase 1 leaves nothing behind after the next start.

### 4.2 Page format from the staged file's own bytes (ROADMAP ③a input)

The source stream is copied as it is; nothing is peeked while copying. **After** the copy, the first bytes of the staged file (up to 4 KB, read with `RandomAccessFile` in a loop until that many bytes or the end of the file) are passed to a pure function `ImageFormats.detect(header)`:

| Format | Signature | Extension |
|---|---|---|
| JPEG | `FF D8 FF` | `jpg` |
| PNG | `89 50 4E 47 0D 0A 1A 0A` | `png` |
| WebP | `RIFF????WEBP` | `webp` |
| HEIF/HEIC | ISO-BMFF `ftyp` box (sane box size) whose major or compatible brands include `heic`, `heix`, `heim`, `heis`, `hevc`, `hevx`, `mif1` or `msf1`, **and none of** `avif` / `avis` | `heic` |
| **AVIF** (`ftyp` with brand `avif` or `avis`, even if `mif1` is also listed) | | **rejected** (owner decision: not supported) |
| anything else (GIF, BMP, DNG/RAW, TIFF, SVG, video, garbage, too short) | | rejected |

- A rejected page throws `UnsupportedImageException`, which drives the "unsupported format" message.
- The final name `<page-uuid>.<ext>` is chosen and the staged `.part` file renamed **before** the commit. The `.part` name is accepted only by a staging-only builder in `ReceiptFiles` and is never a valid page name in `receipts/`.
- Reading the header from the staged file, not from the source stream, means detection never depends on how the source stream delivers its bytes (tested with a stream that returns one byte per read).
- The MIME type from `ContentResolver.getType` is **not** trusted. The bytes are the single source of truth, matching the ② decision that the validated extension replaces a `mime_type` column.
- `ReceiptFiles.KNOWN_EXTENSIONS` becomes `{jpg, png, webp, heic}`. **New rule: an extension is never removed once released**, because stored files and ④ archives use it.
- Scans go through the same detection and must be JPEG (they always are: `RESULT_FORMAT_JPEG`). A scan page in any other format is rejected.

### 4.3 Header check: one rule for every page

Every page, scanned or imported, must pass ②'s bounds check on this phone: `BitmapFactory` with `inJustDecodeBounds` gives width and height > 0.

- **What it proves:** this phone recognizes the format and can read the image's dimensions from its header. It reads only the header, so it is cheap even for large photos.
- **What it does not prove:** that the whole image decodes. No pixel data is decoded, so a file with an intact header but truncated or corrupt image data passes. Such a page later shows ③'s "This page can't be shown" placeholder; nothing else is affected, and the user can delete the receipt.
- All four supported formats are readable on every supported Android version (HEIC from Android 9; minSdk is 30), so there is no version-dependent rejection.
- Robolectric cannot read HEIC headers, so the check is passed into `ReceiptRepository` as a function (default: the `BitmapFactory` check), and tests replace it for HEIC. This replaces ②'s "imports skip the decode check" comment.
- **A failed header check is a read failure, not a format failure.** The page has a supported signature (section 4.2 already accepted it), so the "only JPEG, PNG, WebP and HEIC" message would be misleading. It does **not** throw `UnsupportedImageException`; it fails like an unreadable photo and gives the read-failure messages of section 4.5 ("Import failed. Nothing was saved." for one photo or "Combine"; with "Import as N receipts" it counts as a photo that "couldn't be read").

### 4.4 Large images

- Copying is streamed (`copyTo`), with no decoding and no size limit. Storage-full fails cleanly through the existing path.
- Display uses ③'s decode at up to 4096 px; list thumbnails decode at row size, as in ②. Very long images are unreadable when zoomed (accepted limitation, ③).

### 4.5 Messages

| Case | Message |
|---|---|
| One photo or "Combine": a photo is not JPEG, PNG, WebP or HEIC (including AVIF), detected from its signature | "Nothing was imported. Only JPEG, PNG, WebP and HEIC images are supported." |
| One photo or "Combine": any other failure (unreadable URI, revoked read grant, offline cloud photo, a supported signature whose header can't be read, storage full) | "Import failed. Nothing was saved." |
| "Import as N receipts": one or more failed | "Imported K of N images. The others couldn't be read or aren't JPEG, PNG, WebP or HEIC." |
| The picker cannot be opened | "No app is available to choose photos." |
| Database FAILED | No message; the database-error screen is shown (as in ②). |

### 4.6 All-or-nothing per receipt (unchanged from ②)

Within one `createReceipt` call, one unreadable, unsupported or header-failing image fails the whole receipt: no partial receipt, staging is cleaned, and a message is shown. A partial receipt would silently drop pages of a receipt the user meant to keep whole. With "Import as N receipts", each call contains one image, so one bad photo affects only its own receipt.

---

## 5. Capture time from the photo (owner decision)

Owner decision: an imported receipt's `captured_at` is the photo's own capture time when available, otherwise the import time; `added_at` is always the import time.

### 5.1 Reading EXIF: `androidx.exifinterface`

| Option | Verdict |
|---|---|
| **`androidx.exifinterface:exifinterface` 1.4.2** | **Recommended.** It is **already in the APK**: Coil 3.6.3 depends on exactly this version (runtime scope). It is declared as an `implementation` dependency so the app can compile against it; this adds no new code to the APK, and its manifest adds nothing (checked). It parses JPEG, PNG and WebP metadata in its own bundled Java code, so it behaves the same on every Android version and under Robolectric. |
| Framework `android.media.ExifInterface` | Behavior and supported formats differ between Android versions (fixes ship only with OS updates). |
| Hand-written EXIF parser | Rejected: correct TIFF/EXIF parsing inside JPEG, PNG, WebP and HEIF containers is exactly what a maintained library is for. |
| `MediaStore` "date taken" column of the picked URI | Rejected: availability differs between the system picker, the Play-services picker and the document picker, and MediaStore may derive it from the file's modification time rather than the photo itself. |

**HEIC is different.** For HEIF/HEIC files, `androidx.exifinterface` does not parse the container itself; it asks the framework's `MediaMetadataRetriever` for the EXIF block. Whether a HEIC photo's date is found therefore depends on the Android version and the phone. Under Robolectric it yields nothing, so tests can only prove the fallback ("no photo time"). The phone test checks a real HEIC photo's "Photo taken" date (section 10). If it is missing on the owner's phone, the receipt uses the import time; nothing else is affected (risk R4).

### 5.2 Reading without modifying the stored file

- EXIF is read in phase 1 (outside the lock) from the **staged copy**, not from the picker URI, so the URI is opened only once and a cloud photo is not fetched twice (tested, section 9).
- The staged file is opened through a read-only `FileInputStream`, which is passed to `ExifInterface`. In `androidx.exifinterface` 1.4.2 the stream's file descriptor is used only by `saveAttributes()`; for HEIF, the library feeds `MediaMetadataRetriever` through a `MediaDataSource` that wraps the stream (a `BufferedInputStream` marked with `Integer.MAX_VALUE`, so a large HEIC can be buffered fully in heap; an `OutOfMemoryError` there is covered by the `catch (Throwable)` below). The read-only `FileInputStream` is kept on purpose: it makes `saveAttributes()` unable to write. `saveAttributes()` is never called anyway.
- Only two tags are read with `getAttribute`: `DateTimeOriginal` and `OffsetTimeOriginal`. Sub-seconds are ignored.
- **The whole read is wrapped in `catch (Throwable)`**, rethrowing only `CancellationException`. Corrupt or hostile metadata can make the parser throw unusual errors (for example a PNG `eXIf` chunk whose declared length is about 2 GB, or negative, can lead to `OutOfMemoryError` or `NegativeArraySizeException`). Any such failure means "no photo time" for that page and is logged. **It never fails the import** (the spirit of hard constraint 3: metadata problems never prevent saving).
- Tests prove the committed file is byte-identical to what the content resolver returned, after the read (section 9).

The library's own `getDateTimeOriginal()` is not used, because without an offset it silently treats the local time as UTC. The tag strings are interpreted by a small pure function instead (`PhotoCaptureTime.parse`), unit-tested with plain JUnit.

### 5.3 Rules

For each page:

1. `DateTimeOriginal` must parse as `yyyy:MM:dd HH:mm:ss` (the EXIF form) or `yyyy-MM-dd HH:mm:ss` (written by some apps and editors). Blank, all-zero (`0000:00:00 00:00:00`) or malformed values mean "no photo time".
2. **With a valid `OffsetTimeOriginal`** (`+HH:MM` / `-HH:MM`, within ±14:00): the instant is the local time at that offset, and `captured_utc_offset_min` is that offset.
3. **Without an offset** (common for older phones, many cameras and edited images): the local time is interpreted in **the phone's time zone at import** (the injected `Clock`'s zone, with that zone's rules for that date, so daylight saving time is handled; a time in a DST gap moves forward, an ambiguous time takes the earlier offset). `captured_utc_offset_min` is that zone's offset at that moment.
   - Result: the stored local date and time (`captured_at` + `captured_utc_offset_min`) equals the clock reading recorded in the photo, except for a time inside a DST gap, which does not exist in that zone and is moved forward by the gap (usually one hour). This local date and time is an input for ⑥ (for example a fallback when no transaction date is extracted); today the list sorts by the `captured_at` instant. Only if the photo was taken in another time zone can the instant be off by the zone difference (risk R3).
4. **Plausibility:** a time before 2000-01-01 or later than the import time plus 48 hours means "no photo time" (a camera with an unset clock). The 48 hours cover any time-zone mismatch from rule 3.

For the receipt:

- **Several pages ("Combine"): the earliest valid photo time among all pages is `captured_at`**, with that page's offset. It is the moment closest to the purchase, it does not depend on tap order, and it still works when the first image has no date (for example a screenshot as page 1).
- **No page has a valid photo time:** `captured_at` = import time, with the phone's current offset (as for a scan), so `captured_at == added_at`.
- `added_at` = import time in every case. `source = 'import'`.

**Convention recorded for ④:** for an imported receipt, `captured_at == added_at` means "no photo time was found". (A real photo time has whole seconds and never coincides with the import's millisecond reading in practice.) ④'s export/restore must preserve both values exactly, so this stays true after a restore.

---

## 6. Screens

### Home list

- The Import button (section 1). `HomeScreen` stays stateless and gains `onImportClick` plus the question's state and callbacks (`importChoiceCount`, `onCombine`, `onImportSeparately`, `onImportChoiceDismiss`).
- **The question** is an `AlertDialog` with a title ("Import 3 images"), one line of text, and three stacked full-width buttons ("Combine into one receipt", "Import as 3 receipts", "Cancel"), so long labels never get cut off.
- **After a successful save, the list scrolls to the new receipt** (scans and imports alike, one code path). Needed because an imported receipt with an old photo date is not at the top. No "Saved" message is added (② D6). The contract:
  - `ReceiptRow` gains the `uuid` (already projected by ②'s list query). `createReceipt` already returns the new uuid.
  - `HomeViewModel` exposes the target as `scrollToReceiptUuid: String?` in its UI state. A single save (scan, one photo, "Combine") sets it to its new receipt. An "Import as N" batch sets it **once, after its last photo**, to its first created receipt (in tap order); the single-photo saves inside the batch do not set it.
  - `HomeScreen` gains the parameters `scrollToReceiptUuid: String?` and `onScrolledToReceipt: (uuid: String) -> Unit`. It scrolls in a `LaunchedEffect` keyed on the target and the current `receipts`: once a row with that uuid is in `receipts`, it scrolls the list to that row's index and then calls `onScrolledToReceipt(uuid)`. While the row is not in the list yet (Room's update arrives after the save returns), nothing happens and the target stays.
  - `HomeViewModel` clears the target **only** in `onScrolledToReceipt(uuid)` when `uuid` is still the current target, or replaces it when a newer separate save (a scan or another import) succeeds. Nothing else clears it.
- **Messages become a sealed type.** `HomeMessage` is today an enum of fixed `@StringRes` values, which cannot carry the K and N of "Imported K of N images". It becomes a sealed interface: the existing fixed messages stay as objects (each with its `@StringRes`), and a new `ImportedSome(imported: Int, total: Int)` carries the counts and is shown with a `<plurals>` resource. The other new messages (unsupported format, import failed, no picker app) are fixed objects.
- Rows are otherwise unchanged; they show `captured_at` (for imports, the photo time) in the phone's current time zone, as in ②.

### Receipt screen (from ③)

- Time lines: `source = 'scan'` → "Scanned <captured_at>"; `source = 'import'` → "Photo taken <captured_at>" and "Imported <added_at>", or only "Imported <added_at>" when `captured_at == added_at` (no photo time was found).
- `ReceiptDetail` today carries only `capturedAtMillis`; it gains `source` and `addedAtMillis`. The rule "an import whose `captured_at != added_at` has a photo time" is evaluated in **one** function in the ViewModel's mapping (`toDetail()`), which produces the time lines the stateless screen shows, and is tested in `ReceiptDetailViewModelTest` (section 9). The screen itself does not compare timestamps.

### EXIF orientation

Imported photos are stored exactly as handed over, so the EXIF orientation tag is kept, and portrait phone photos must be rotated when shown. On API 29+ (all supported versions, minSdk 30) Coil 3.6.3 decodes by default with its `StaticImageDecoder`, which uses the platform's `ImageDecoder.createSource(File)`; the platform decoder applies the EXIF orientation from the file's own bytes, whatever the extension. So the extension is not what makes portrait photos upright. Coil's MIME-based rule (`ExifOrientationStrategy.RESPECT_PERFORMANCE`, which applies orientation for `image/jpeg`, `image/webp`, `image/heic` and `image/heif`, with the MIME type derived from the file extension) matters only on its fallback `BitmapFactory` path; the correct extension (section 4.2) keeps that path right too. Upright display is checked on the phone (section 10, step 3). Note for ⑤: OCR must apply EXIF orientation too (`InputImage.fromFilePath` does).

---

## 7. Data safety and hard constraints

| # | Constraint | How ③a complies |
|---|---|---|
| 1 | No network permission | The photo picker contract and `androidx.exifinterface` (already in the APK through Coil) add no manifest entries (checked). Cloud photos are fetched by the picker/Photos app, not by us. Allowlist test and CI's `aapt2` check keep guarding. |
| 2 | Images only in `filesDir` | Imports are copied into `filesDir/receipts/<uuid>/` through `filesDir/staging/`. Nothing is written to the picked URIs, MediaStore or external storage; no persistable URI grants are kept. |
| 3 | Save first, recognize later | The EXIF read can never fail an import (`catch (Throwable)`); a failure only means "use the import time". |
| 4 | Capture time vs transaction date | `captured_at` is the photo time (or the import time); `added_at` is separate; the transaction date stays for ⑥. |
| 5 | Extracted vs manual values | Nothing extracted. |
| 6 | Delete removes the image files | Imported receipts use the same directory layout, so ③'s delete covers them, whatever their extensions. |
| 7 | No cloud backup | Unchanged. |
| 8 | No data loss on upgrade | **No schema change**: `source = 'import'`, `captured_at`, `captured_utc_offset_min` and `added_at` already exist in v1. Only `KNOWN_EXTENSIONS` grows (never shrinks). |

The app stores exactly the bytes the picker hands over: no re-encoding, no EXIF rewrite, no orientation baking. (Android's photo picker may itself remove location data from what it hands over.)

The two-phase save keeps every ② guarantee: a row is written only after its files are committed and re-checked; staging never holds committed data; FAILED blocks every database write; a failed insert removes its directory only after a "no row" query.

---

## 8. Libraries

| Library | Version | Why | Manifest adds |
|---|---|---|---|
| `androidx.exifinterface:exifinterface` | **1.4.2** (already a runtime dependency of Coil 3.6.3; now declared explicitly) | Reading the photo's capture time | nothing (checked) |
| `androidx.activity` (existing, 1.13.0) | unchanged | `PickMultipleVisualMedia` | nothing |

No other new dependency.

---

## 9. Tests

All run with `./gradlew assembleDebug testDebugUnitTest`. Every generated PNG is opened and checked (layout, clipping, overlap, dark-mode contrast).

| Test | Kind | Proves |
|---|---|---|
| `ImageFormatsTest` (new) | JUnit | Each signature in section 4.2 maps to its extension (including HEIF with its brand only in the compatible list). **AVIF is rejected**: major brand `avif`, `avis`, and `mif1` + compatible `avif`. GIF, BMP, TIFF/DNG, `RIFF…WAVE`, `ftyp isom`/`mp42`, an `ftyp` box with a nonsense size, short and empty headers are rejected. |
| `PhotoCaptureTimeTest` (new) | JUnit | Both date forms (`2026:11:03 18:22:05` and `2026-11-03 18:22:05`) give the same result; with offset (`+09:00`, `-05:30`); without offset in a fixed zone (normal; DST gap → moved forward by the gap; DST overlap → the earlier offset); invalid offset → treated as missing; blank, all-zero, malformed and out-of-range dates → none; before 2000 / later than import + 48 h → none; several pages → earliest valid one with its own offset; none valid → import time with the current offset. |
| `ImportSelectionTest` (new) | JUnit | Empty → nothing; one URI → import directly; two or more → ask. |
| `ReceiptFilesTest` (extended) | JUnit/Robolectric | `jpg`, `png`, `webp`, `heic` are accepted; `avif` and other unknown extensions are rejected; the `.part` name is accepted only by the staging builder, never as a page name in `receipts/`. |
| `ReceiptRepositoryImportTest` (new) | Robolectric | Import via `content://` URIs (registered with Robolectric's content resolver) of JPEG, PNG, WebP and HEIC fixtures (header check replaced by the test seam for HEIC) → files `<uuid>.jpg/.png/.webp/.heic` **byte-identical to what the content resolver returned**, in `receipts/<uuid>/`; `source = 'import'`; pages in the given order; **a JPEG with `DateTimeOriginal` + `OffsetTimeOriginal` gives that `captured_at` and offset, while `added_at` is the fixed `Clock`'s time**; **a PNG with an `eXIf` chunk and a WebP with an EXIF chunk, each with `DateTimeOriginal`, give that photo time** (`saveAttributes` can write both); several pages → the earliest valid time; without EXIF, `captured_at == added_at`; **a HEIC fixture gives no photo time under Robolectric** (`captured_at == added_at`); the stored file still has its EXIF and identical bytes after the read; **a source stream that returns one byte per read** gives the right format and identical bytes; the source files are untouched; **each source URI is opened exactly once** per save (counted in the `registerInputStreamSupplier` supplier), including when EXIF is read; nothing is written outside `filesDir`; no scanner-temp deletion is attempted for imports. Scans still produce `.jpg` with `captured_at == added_at`. EXIF fixtures are generated in the test from a bitmap and tagged with `ExifInterface.saveAttributes` on the test's own source file, never on app data. |
| `ReceiptRepositoryFailureTest` (extended) | Robolectric | One unsupported image (GIF, and AVIF) among valid ones → `UnsupportedImageException`, no row, no `receipts/<uuid>`, staging clean. `headerCheck_rejectsValidSignatureWithCorruptHeader` → rejected as unreadable, **not** as `UnsupportedImageException` (section 4.3): no row, no `receipts/<uuid>`, staging clean. `headerCheck_acceptsIntactHeaderWithTruncatedData` → accepted (documents that only the header is checked). One unreadable URI among valid ones → no row. A URI whose `openInputStream` throws `SecurityException` (revoked grant) → no row, staging clean, handled like an unreadable photo. A scan that is PNG → rejected. **EXIF failures never fail the import:** corrupt EXIF, **a PNG `eXIf` chunk with a declared length of about 2 GB, and one with a negative length** → the import succeeds with the import time. |
| `ReceiptRepositoryConcurrencyTest` (new) | Robolectric | **A source stream that blocks** (until the test releases it) does not hold `storageMutex`: while it blocks, a delete of another receipt and a second save both complete; after release, the first import completes. The status becoming FAILED during phase 1 → nothing committed, staging clean. **A save cancelled while waiting for `storageMutex`** → staging clean, nothing committed. (`storageMutex` is private, so the test holds it with a first save blocked in `afterCommitForTest`, or a delete blocked in `beforeRowDeleteForTest`.) Two saves preparing at the same time use separate staging directories. |
| `HomeViewModelTest` (extended) | Robolectric | One URI → `createReceipt([uri], IMPORT)` directly; several → the question state with the count; **Combine** → one call with all URIs in order; **Import as N** → N calls of one URI each, in order; some fail → the "K of N" message with the right counts; all succeed → no message; all fail → "0 of N"; **Cancel** → nothing read; `isSaving` stays on for the whole batch; unsupported (single/Combine) → the format message; other failure, including a failed header check → the generic message; double-launch guard; **a picker launch that throws `ActivityNotFoundException` → the guard is reset and the "no app" message is shown**; FAILED status → nothing saved and the rest of a batch is skipped; after a save `scrollToReceiptUuid` names the new receipt; a batch sets it only once, after its last photo, to its first created receipt; **it survives list updates that do not contain the row yet and is cleared only by `onScrolledToReceipt` with that uuid** (a callback with an older uuid leaves it unchanged); a newer save replaces it; "K of N" is an `ImportedSome` message carrying both counts. |
| `HomeScreenTest` (extended) | Compose/Robolectric | The Import action calls its callback; the question's three buttons call their callbacks and Back dismisses it; the list scrolls to the named receipt and then calls `onScrolledToReceipt` with its uuid; **with a target that is not in the first list, nothing scrolls and no callback is made; when a later list update contains the row, the list scrolls to it and calls back once**. |
| `ReceiptDetailViewModelTest` (extended) | Robolectric | The mapping's time-line rule: scan → "Scanned"; import with `captured_at != added_at` → photo time and import time; import with `captured_at == added_at` → import time only. |
| `ReceiptDetailScreenTest` (extended) | Compose/Robolectric | Import with a photo time shows both lines; import without shows only "Imported"; scan shows "Scanned". |
| `MainActivityTest` or `NavigationTest` (extended) | Robolectric, whole activity | Following ③'s precedent (`scenario.recreate()`, `registerInputStreamSupplier`): **Import tap → the picker intent is started** (`shadowOf(activity).nextStartedActivityForResult`) → a result with two `content://` URIs in `ClipData` is delivered → the question shows → `recreate()` → it still shows → **Combine** → one receipt with 2 pages in the list. **No picker app:** with Robolectric's `checkActivities(true)` and nothing resolving the picker intent, the Import tap shows "No app is available to choose photos", and a second tap tries again (the guard was reset) and shows the message again. |
| `ManifestPermissionsTest` | Robolectric | The unchanged allowlist still passes with `exifinterface` declared. |
| `HomeScreenScreenshotTest` (updated) | Roborazzi | Existing shots now show the Import action (expected change; each re-checked in light and dark). New `home_import_choice_light` / `home_import_choice_dark` (the question for 3 images). |
| `ReceiptDetailScreenshotTest` (extended) | Roborazzi | New `detail_imported_light` / `detail_imported_dark` (both time lines, a portrait page). |

CI's existing `aapt2 dump permissions` check keeps guarding the final APK.

**Only verifiable on the phone:** the real photo picker and its ordered selection; cloud photos; HEIC photos from a real camera and whether their date is read; EXIF-rotated portrait photos; the photo date from a real camera; how a long screenshot looks when zoomed; the read grant ending when Back finishes the activity during a long save (R6).

---

## 10. Manual test on device (for the PR description)

1. Install the CI APK **over** the existing app (no uninstall). Existing receipts are still there. Settings → Apps → Receipt Vault → Permissions: still none.
2. Tap **Import**, select **one** photo of a receipt and confirm. There is no question; one new receipt with "1 page" appears and the list scrolls to it. Open it: "Photo taken …" (when the photo was taken) and "Imported …" (now).
3. Take 3 photos of a receipt with the camera app (or use existing ones). Tap **Import**, select the 3 photos in a chosen order (they show numbers 1–3) and confirm. The question "Import 3 images" appears; **rotate the phone** (it is still there), then tap **Combine into one receipt**. One new receipt with "3 pages" appears. Open it: the pages are in the order you tapped them, portrait photos are upright, and "Photo taken" shows the earliest of the three photo dates.
4. Import 3 photos again and tap **Import as 3 receipts**. Three new one-page receipts appear, each at its own photo date.
5. Select 2 photos and tap **Cancel** on the question: nothing is imported.
6. Import a single **older** photo (taken days ago). The new receipt appears at that photo's date in the list (the list scrolls to it), not at the top. Its receipt screen shows the older "Photo taken" date and today's "Imported" date.
7. Import a **screenshot**. Its receipt usually shows only "Imported …" and sits at the top of the list. A "Photo taken" line with the time the screenshot was taken is also correct (some screenshots and edited images carry a recorded date).
8. If the camera app can save HEIC ("High efficiency" pictures), import such a photo: it shows normally. Check its receipt screen: it should show "Photo taken …" with the photo's date. If it shows only "Imported …", note it in the PR (reading a HEIC photo's date depends on the Android version; known risk R4).
9. Import a **long scrolling screenshot** if you have one. It imports. On its receipt screen, zooming in looks blurry or unreadable: this is the known, accepted limitation (very long images are shrunk to 4096 pixels in height for display; the stored file is complete).
10. Open the picker and cancel: nothing changes, no message.
11. If the picker offers a GIF: select it together with a normal photo and tap **Combine into one receipt**: nothing is imported and a message names the supported formats. Repeat with **Import as 2 receipts**: the normal photo is imported and the message says "Imported 1 of 2 images …". (Skip if there is no GIF.)
12. Turn on **Airplane mode** and import a photo stored on the phone: it works. Turn Airplane mode off.
13. Delete one of the imported originals in Google Photos/Gallery (and empty its trash, if you like): the receipt in Receipt Vault still shows it. Open Google Photos/Gallery and the Files app: no copies made by Receipt Vault appear.
14. Delete an imported receipt (trash can on its receipt screen): it disappears, and the originals still in the gallery are untouched.
15. Switch to **dark mode** and look at the list with the Import button, the "Import 3 images" question and an imported receipt's screen: readable, nothing clipped.
16. Optional: Developer options → **"Don't keep activities"** on; tap Import, pick 2 photos, confirm, choose **Combine into one receipt**. The receipt still appears. Turn the option off.
17. Optional, **Android 11 only** (known limitation, risk R6): select many large photos (for example 20), tap **Import as 20 receipts**, and press **Back** on the list right away, while the progress bar still shows. Reopen the app: the receipts imported before Back are there, each complete; the rest may be missing and no message is shown. Nothing else is affected; import the missing photos again. On Android 12 and newer, Back (like Home) keeps the app's screen, and all 20 should be imported. (If Android kills the app in the background during the import, the visible result is the same; that is risk R7, not R6.)

---

## 11. Decisions

### Questions for the owner

None. Please approve or comment on the coordinator decisions below.

### Owner decisions (applied in this plan)

- **One photo picked → imported directly. Several → the app asks "Combine into one receipt" or "Import as N receipts"** (plus Cancel). "Import as N receipts" creates one receipt per image, each all-or-nothing on its own; when some fail, the app reports how many were imported; there are never partial receipts. More complex grouping is a future idea only.
- **AVIF is not supported.** Accepted formats: JPEG, PNG, WebP, HEIC/HEIF; AVIF and anything else is rejected with the "unsupported format" message.
- The receipt screen shows "Photo taken …" plus "Imported …" for imports. With several combined photos, the earliest valid photo time is `captured_at`. After a save, the list scrolls to the new receipt.
- Already decided earlier and not re-asked: `captured_at` = the photo's own capture time when available, otherwise the import time; `added_at` = import time; whole receipts only (no page reordering).

### Coordinator decisions (recorded in `docs/DECISIONS.md` by the step-③a PR)

- Gallery import via the Android photo picker (`PickMultipleVisualMedia`, images only, ordered selection, no permission, no persistable grants, no backport manifest entry). A picker launch failure shows a message instead of crashing. A pending multi-photo selection is not kept across process death: the picker's read grant lasts while `MainActivity`'s task exists; it may survive a background process kill (task in Recents, activity restored), but that cannot be relied on (removing the task, a force-stop or a reboot end it).
- On Android 11, Back during a long multi-photo save can silently skip the photos not yet opened; accepted, no data loss (no persistable grants, per the existing decision). See risk R6.
- **Change to ②'s save design:** a save copies, detects the format and reads metadata in its own `staging/<uuid>/` **outside** `storageMutex`; the lock covers only the FAILED check, the commit move, the re-check and the insert. Reason: a slow or stalled source (a large or cloud photo) must not block deletes and other saves. All ② guarantees are kept.
- Page format detected from the staged file's bytes; the final file name is chosen before the commit; supported `jpg/png/webp/heic`; an extension is never removed once released; everything else, including AVIF, is rejected; imported files are stored exactly as the picker hands them over (EXIF kept).
- Every page must pass the header check on the phone; it proves only a readable header, not a fully decodable image.
- One failing image fails its whole receipt (no partial receipts).
- The photo time comes from EXIF `DateTimeOriginal` (+ `OffsetTimeOriginal`) read with `androidx.exifinterface` 1.4.2 from the staged copy, read-only, inside `catch (Throwable)`; without an offset, the phone's time zone at import is assumed; implausible times are ignored; with several combined photos, the earliest valid time is used; a failed read falls back to the import time and never fails the import. HEIC dates depend on the platform (`MediaMetadataRetriever`).
- After a save, the list scrolls to the new receipt (scans and imports).

### Notes for later steps (added to `docs/ROADMAP.md` by the step-③a PR)

- ④: for an imported receipt, `captured_at == added_at` means "no photo time was found"; export/restore must preserve both values exactly.
- ⑤: OCR must apply EXIF orientation (`InputImage.fromFilePath` does).
- ③b: use an emulator image with the system photo picker; test images need known (or no) EXIF dates, because imported receipts are placed by photo date; selecting several images shows the "Combine / Import as N" question, which the flow must answer.

### Idea (not decided; already in `docs/IDEAS.md`)

- **More flexible grouping of picked photos**, for example splitting one selection into several multi-page receipts. Today the choice is only "all in one receipt" or "one receipt per photo". Already recorded in `docs/IDEAS.md` as "Flexible grouping on import (not decided)"; the step-③a PR does not change it.

### Docs updated by the step-③a PR

- `docs/plans/step-3a-gallery-import.md` (this plan).
- `docs/ROADMAP.md`: ③a's criteria gain the owner's "one photo → direct; several → ask" and "AVIF not supported" decisions as "Decided:" notes; the ③a input about extensions is resolved; the notes for ④, ⑤ and ③b above.
- `docs/DECISIONS.md`: the owner and coordinator decisions above, including the change to ②'s save design.
- Last commit before merging: tick ③a and update the CLAUDE.md status line.

---

## 12. Risks

- **R1 Picker order on older pickers.** A phone without a current system photo picker uses a fallback picker that may not return photos in tap order. Mitigation: the receipt screen shows the order; delete and re-import. No reorder feature (owner decision).
- **R2 Cloud photos.** Offline, a cloud-only photo cannot be opened: with one photo or "Combine", nothing is imported ("Import failed. Nothing was saved."); with "Import as N", only that photo fails. Retry online, or download the photo to the phone first.
- **R3 Photos without a time-zone offset taken in another time zone** (for example while travelling, imported later at home): the stored instant can be off by the zone difference; the local date and time recorded in the photo is preserved. Photos from current phones usually carry the offset.
- **R4 HEIC differences between phones.** Reading a HEIC photo's date goes through the platform's `MediaMetadataRetriever` and may find nothing on some Android versions (then the import time is used). The header check uses `BitmapFactory`, the display uses Coil; if a phone passes one and fails the other, the page shows ③'s "can't be shown" placeholder; nothing is lost. Both are checked in the phone test.
- **R5 Very large photos and very long images.** 50 MP+ photos are copied in full and shown at up to 4096 px (slightly soft at maximum zoom). Very long images (long screenshots) are unreadable when zoomed; accepted (③, tiled decoding is only an idea).
- **R6 Picker permission lifetime.** The read grant for picked photos is temporary. It lasts while the task of the activity that received the result (`MainActivity`) exists, not while the process lives. It may survive a background process kill (task in Recents, activity restored), but that cannot be relied on (removing the task, a force-stop or a reboot end it), so a selection is not kept across process death. The URIs are read right away and never stored. If Android closes the app while the "Combine / Import as N" question is shown, the selection is gone; the user picks again. **The grant can also end while the process lives on:** on Android 11, Back on the list finishes the root activity. If Back is pressed while a long "Combine" or "Import as N" save (running in the application scope) is still opening photos, `openInputStream` throws `SecurityException`: "Combine" saves nothing, "Import as N" misses the photos not yet opened, and no message is shown (the activity-scoped `HomeViewModel` is gone with the activity). No data is lost: committed receipts are complete, and staging is cleaned. The `SecurityException` is logged distinctly (section 2); the phone test covers it as an optional step (section 10, step 17). **Accepted (coordinator decision; owner informed in the PR)**; the user imports the missing photos again.
- **R7 Process death or a revoked grant during the copy.** The partial copy is in `staging/`, which the next start wipes (after a revoked grant, phase 1's cleanup removes it at once); nothing half-saved appears. With "Import as N receipts", receipts already committed before the process died or the grant ended (R6) stay (each complete), and the rest are missing; the user imports the missing photos again (re-importing all of them would create duplicates).
- **R8 Header check passes truncated image data** (section 4.3): such a page shows the "can't be shown" placeholder; the user deletes the receipt and imports a good copy.
- **R9 Concurrent saves.** Phase 1 runs outside the lock, so two saves can copy at the same time; each uses its own staging directory and the commit is still serialized. Storage use is temporarily higher during parallel copies; acceptable.
- **R10 ③b Maestro.** The photo picker is system UI that differs across Android and emulator images, and imported receipts are placed by photo date. ③b's plan must pick an emulator image with the system photo picker, use test images with known (or no) EXIF dates, and answer the multi-photo question.
