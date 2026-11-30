# Step ④c "Share a receipt": plan

**Draft — not approved.** Open questions for the owner are in section 9.

- Branch: `feat/4c-share-receipt`, started from `main` after ④b (PR #10). This file is committed as `docs/plans/step-4c-share-receipt.md` on that branch.
- Acceptance criteria: `docs/ROADMAP.md`, step ④c: a receipt's images can be shared through the Android share sheet, with a read-only `FileProvider` grant; no network and nothing written outside `filesDir`.
- Builds on ③ (receipt screen), ③a (page formats `jpg`/`png`/`webp`/`heic`, `ReceiptFiles` path validation), ③c (trashed mode of the receipt screen), ④b (the "Within Reach" receipt screen: app bar with Back and "Move to trash", the info strip at the bottom with "Edit note", F3 blocking dialogs, the tap guard).
- No schema change, no archive change, no new library (`FileProvider` is in `androidx.core`, already a dependency), no new permission.
- Implementation subagent: opus, high (a content provider that exposes files of the vault to other apps; nothing may be writable or deletable through it). Review subagent: opus, high. UX review subagent: opus, high.

---

## 1. What the owner will see on the phone

1. **Receipt screen (opened from the list):** a **"Share"** button (share icon plus the word "Share") sits in the info strip at the bottom, next to "Edit note" / "Add note", in thumb reach (Q2). The app bar is unchanged (Back, "Move to trash").
2. **Tapping Share** opens Android's share sheet at once, with **every page of the receipt** in page order (Q1). No question, no progress, no message before it.
3. In the share sheet the owner picks an app (Gmail, Messages, WhatsApp, Files, Nearby Share, …). That app receives the images and does what it does with them (attach, send, save). The images are the **originals, byte for byte**: the same files the app keeps (JPEG for scans; JPEG, PNG, WebP or HEIC for imports).
4. **File names the other app sees** (Q4): `receipt-2026-11-03.jpg` for a one-page receipt; `receipt-2026-11-03-1.jpg`, `receipt-2026-11-03-2.jpg`, … for several pages. The date is the receipt's date as the list shows it (its `captured_at` in its recorded time zone).
5. **Coming back** from the share sheet or the other app returns to the same receipt and page. The app shows no message afterwards, because Android does not tell the app whether anything was sent.
6. **A page whose file is missing** (the receipt screen shows "This page can't be shown." for it) is left out; after the share sheet opens, a short message says "1 page couldn't be shared." / "2 pages couldn't be shared.". A receipt with no readable page at all shows the message "No images to share." and the share sheet does not open.
7. **No app can receive images** (practically impossible: Android's share sheet always exists): an F3 blocking dialog, title "Can't share", line "No app on this phone can share images.", button OK.
8. **Receipt in the trash** (opened from the trash): no Share button (Q3). Restore it first to share it.
9. **Works in airplane mode** for apps that work offline (for example "Save to Files" or a messaging app that queues). Our app never touches the network; the receiving app is a separate app.
10. **Nothing is copied or converted.** No file is written anywhere (no cache copy, no gallery, no Downloads); the other app reads the stored files directly through a temporary, read-only permission for exactly the shared images.
11. **What the other app can and cannot do:** it can read the shared images while Android keeps its permission (usually until its screen that received them is closed for good; for some apps until the phone restarts). It cannot change or delete them, and it cannot see any other receipt, page, note, the database or a backup.
12. **Known limitations:**
    - HEIC images are shared as HEIC; some apps or computers cannot show HEIC. Converting would mean writing a copy (not done, see section 2).
    - Imported photos keep their own metadata (EXIF) as stored; Android's photo picker usually removes location data when it hands a photo over (③a), the fallback document picker does not. Scanned pages carry no location.
    - The note is not shared (the scope says images; a note is private text).
13. **Not in this step:** sharing several receipts at once (that belongs to the multi-select idea in `docs/IDEAS.md`), sharing from the list, sharing one chosen page (unless the owner picks Q1 b), PDF export, receiving shares from other apps.

All user-visible text lives in `strings.xml`; counts use `<plurals>`. Wording follows the short-text rule (`docs/DECISIONS.md`, "Receipt screen and navigation").

---

## 2. How sharing works (and why it is safe)

**The intent.**

- One page: `Intent(ACTION_SEND)`, `EXTRA_STREAM` = its content URI, `type` = its MIME type.
- Several pages: `Intent(ACTION_SEND_MULTIPLE)`, `EXTRA_STREAM` = `ArrayList<Uri>` in page order, `type` = the common MIME type when all pages share one, otherwise `image/*`.
- `ClipData` holds every URI (first item as the primary clip, the rest added in order), so the grant covers all of them through the chooser on every Android version from 11.
- Flags: `FLAG_GRANT_READ_URI_PERMISSION` only. Never `FLAG_GRANT_WRITE_URI_PERMISSION`, `FLAG_GRANT_PERSISTABLE_URI_PERMISSION` or `FLAG_GRANT_PREFIX_URI_PERMISSION`.
- No `EXTRA_TEXT`, `EXTRA_SUBJECT` or other text: only images.
- Wrapped in `Intent.createChooser(send, title)` ("Share receipt"; Android 11+ may not show the title for images) and started from the activity. `ActivityNotFoundException` → the F3 dialog of section 1, item 7.

The intent is built by one pure function (`shareRequest(pages, date, …)` in `ui/detail/`, or `data/ShareIntents.kt`) that returns the URIs, display names, MIME type and the count of left-out pages, so it can be tested with plain JUnit/Robolectric without a chooser.

**The provider.**

- A subclass `ReceiptShareProvider : androidx.core.content.FileProvider` (a subclass, so it can never collide with another library's `FileProvider` entry in the merged manifest), declared with authority `${applicationId}.share`, `android:exported="false"`, `android:grantUriPermissions="true"`.
- Its paths file `res/xml/share_paths.xml` has exactly one entry: `<files-path name="receipts" path="receipts/" />`. The database, `db-backups/`, `staging/`, `pending-deletes/`, preferences and caches are outside every root, so no URI can name them. `FileProvider` already resolves the canonical path and refuses anything that leaves the root (symbolic links and `..` included).
- **Read only, even if a grant were wrong (defence in depth):**
  - `openFile` accepts only mode `"r"`; any other mode (`"w"`, `"wt"`, `"wa"`, `"rw"`, `"rwt"`) throws `SecurityException`.
  - `delete` is overridden to delete nothing and return 0 (`FileProvider.delete` would delete the file).
  - `insert` and `update` throw (as in `FileProvider`).
  - `openFile` also refuses a file that is not a valid page file of a valid receipt directory (`receipts/<uuid>/<page-uuid>.<ext>` per `ReceiptFiles.isCanonicalUuid` / `isValidPageFileName`), so a stray file in `receipts/` (for example a restore's leftover) is never served.
- **Display names:** `getUriForFile` gives `content://<authority>/receipts/<uuid>/<page>.<ext>`; the share code appends one query parameter, `name=receipt-2026-11-03-1.jpg`. `FileProvider` resolves files from the path only, so the parameter does not change which file is served. The overridden `query` returns `OpenableColumns.DISPLAY_NAME` from that parameter when it matches `^receipt-\d{4}-\d{2}-\d{2}(-\d{1,4})?\.(jpg|png|webp|heic)$` and the extension matches the file's; otherwise the stored file name. `SIZE` comes from the file as before.
- `getType` uses the stored extension: `jpg` → `image/jpeg`, `png` → `image/png`, `webp` → `image/webp`, `heic` → `image/heic`, set explicitly in the provider (not taken from the phone's `MimeTypeMap`, so it is the same on every phone).

**Why this meets the hard constraints.**

- Constraint 1 (offline): no permission is added; `ManifestPermissionsTest` and the CI `aapt2 dump permissions` check stay unchanged and green. The provider has no network code.
- Constraint 2 (images only in `filesDir`): nothing is written. The stored file is read by the receiving app through our provider; no copy in `cacheDir`, MediaStore or external storage. A test (section 7) proves that a share writes no file.
- Constraint 6 (permanent delete removes files): sharing creates no derived files, so there is nothing more to delete. A receipt deleted permanently while another app still holds a URI: the file is gone and the other app gets "file not found"; nothing is kept for it.
- Restore's page repair (④) replaces a page file under the same name; an app reading at that moment reads either the old or the new complete file (atomic rename).

**Grant lifetime.** A grant given through an activity intent lasts while the receiving activity's task exists (on some Android versions until the receiving app's process is killed or the phone restarts). The app does not revoke grants itself, because revoking when the receipt screen closes would break apps that read after a delay (for example an email draft or an upload). The grant is read-only and limited to the shared images.

---

## 3. Receipt screen changes

- `ReceiptDetailScreen` gets `onShareClick: () -> Unit`; the info strip (active mode only) shows "Share" next to "Edit note"/"Add note" in its button row, in both collapsed and expanded states, with the share icon (a new vector drawable in `res/drawable/`, no icon library). At very large font sizes the two buttons stack (Share above Edit note) instead of clipping. The exact look follows ④b's tokens and `AppButton` styles (secondary style, so "Edit note" keeps its weight).
- Taps on Share are covered by the shared tap guard; a second tap while the chooser is being started is ignored (a short "share in progress" flag in the route, reset when the activity resumes).
- `ReceiptDetailRoute` builds the request from the current `ReceiptDetail` (its `uuid`, `capturedAtMillis` with the stored offset, `pages`), starts the chooser, shows the left-out message in the screen's snackbar, and shows the F3 dialog when no activity is found.
- Trashed mode: no Share (Q3).
- TalkBack: "Share" is a button; the share sheet is the system's.
- `ReceiptDetail` gets the capture offset (`capturedUtcOffsetMin`) if it does not already carry it, so the display name uses the same date as the list.

---

## 4. Strings (proposal)

| Name | Text |
|---|---|
| `detail_share` | Share |
| `share_chooser_title` | Share receipt |
| plurals `share_pages_left_out` | %d page couldn't be shared. / %d pages couldn't be shared. |
| `share_no_images` | No images to share. |
| `share_unavailable_title` | Can't share |
| `share_unavailable_message` | No app on this phone can share images. |

File-name prefix `receipt` (section 1, item 4) is not a translatable UI string; it is a constant in code, like the backup's `receipt-vault-backup-….zip`.

---

## 5. Files touched

- `app/src/main/AndroidManifest.xml`: the `<provider>` entry (with a comment: read-only sharing, not exported, receipts only).
- `app/src/main/res/xml/share_paths.xml` (new).
- `app/src/main/java/com/receiptvault/app/data/ReceiptShareProvider.kt` (new).
- `app/src/main/java/com/receiptvault/app/ui/detail/` : `ShareRequest.kt` (new, pure), `ReceiptDetailScreen.kt`, `InfoStrip.kt`, `ReceiptDetailRoute.kt`, `ReceiptDetailViewModel.kt` (offset only, if needed).
- `app/src/main/res/drawable/ic_share.xml` (new), `app/src/main/res/values/strings.xml`.
- Tests and screenshots (section 7).
- `docs/DECISIONS.md` (as implemented, after review), `docs/ROADMAP.md` (tick and notes), CLAUDE.md status line (last commit).

---

## 6. Risks

- **R1 Receiving apps differ.** Some apps accept only one image or only JPEG, ignore `SEND_MULTIPLE`, or show their own file names. Nothing the app can fix without converting files; the phone test uses two common apps.
- **R2 HEIC not shown by the receiver.** Accepted limitation (section 1, item 12).
- **R3 Long-held grants.** An app that keeps the URI can read the image again until its grant ends. Accepted: read-only, limited to what the owner chose to share.
- **R4 Provider bugs expose more than intended.** Mitigated by a single `receipts/` root, `exported=false`, the strict mode and name checks, the `delete` override, and the tests in section 7.
- **R5 Robolectric and the chooser.** The chooser itself cannot be shown in Robolectric; tests check the started intent and its inner intent instead, and the real share sheet is checked on the phone.

---

## 7. Tests

All under `./gradlew assembleDebug testDebugUnitTest`.

| Test | What it proves |
|---|---|
| `ShareRequestTest` | One page → `ACTION_SEND` with one stream and its exact MIME type; three pages → `ACTION_SEND_MULTIPLE` with three streams in page order; mixed formats → `image/*`; `ClipData` holds every URI; flags are exactly `FLAG_GRANT_READ_URI_PERMISSION` (no write, persistable or prefix grant); no `EXTRA_TEXT`/`EXTRA_SUBJECT`; display names `receipt-YYYY-MM-DD.ext` and `-1`, `-2`, … using `captured_at` in its stored offset (a receipt captured at 23:30 at UTC+2 keeps its local date); missing/null page files are left out and counted; no readable page → "no images" result. |
| `ReceiptShareProviderTest` (Robolectric, provider built with `Robolectric.setupContentProvider`) | `openFile(uri, "r")` returns exactly the stored bytes; every other mode throws; `delete` returns 0 and the file still exists with the same SHA-256; `insert`/`update` throw; `query` returns the validated display name and the size, and falls back to the stored name for a bad or mismatching `name`; `getType` for all four extensions; a URI that tries to leave `receipts/` (`..`, encoded `%2e%2e`, a path to the database or `db-backups/`) and a file in `receipts/` that is not a valid page file are refused. |
| `ManifestShareProviderTest` (or an extension of `ManifestPermissionsTest`) | The merged manifest's provider: our class, authority `<applicationId>.share`, `exported=false`, `grantUriPermissions=true`, paths resource with exactly one `files-path` root `receipts/`; still no network permission. |
| Receipt screen interaction (`ReceiptDetailScreenTest` / route-level Robolectric test) | Tapping Share starts a chooser whose inner intent is the request above; a receipt with a missing page shows "1 page couldn't be shared."; no readable page shows "No images to share." and starts nothing; `ActivityNotFoundException` shows the "Can't share" dialog; trashed mode has no Share; a double tap starts one chooser. |
| No file written | Snapshot of every file under `filesDir` and `cacheDir` (names, sizes, mtimes) before and after a share is identical. |
| Screenshots (Roborazzi) | Receipt screen with Share: light, dark, collapsed and expanded strip, a very large font size (stacked buttons), the "Can't share" dialog light and dark. Every screenshot is opened and checked. |

---

## 8. Manual test on device (planned PR text)

Only what automated tests cannot show:

1. Open a receipt with one scanned page, tap **Share**, pick a mail or messaging app: the image arrives, named `receipt-<date>.jpg`, and looks like the receipt.
2. Open a receipt with several pages, tap **Share**, pick the same app: all pages arrive in order.
3. Open an imported receipt (a PNG or HEIC photo if you have one), tap **Share**, pick an app: it arrives (HEIC may not be shown by every app; that is expected).
4. After each share, go back: the receipt is unchanged in the app (pages and note).

No stored data changes in this step, so no survival check is needed.

---

## 9. Questions for the owner

- **Q1 Several pages.** (a) Share sends all pages at once (recommended: one tap; a receipt is one unit). (b) With several pages, Share first asks "This page / All 3 pages".
- **Q2 Where Share sits.** (a) In the info strip at the bottom, next to "Edit note" (recommended: thumb reach, like the rest of the "Within Reach" design; the top bar keeps only Back and "Move to trash"). (b) A share icon in the top bar next to "Move to trash".
- **Q3 Receipts in the trash.** (a) No Share in the trash; restore first (recommended: the trash means "deleted"). (b) Share also in the trash.
- **Q4 File names other apps see.** (a) `receipt-2026-11-03.jpg`, `receipt-2026-11-03-1.jpg`, … (recommended: readable in an email or a folder). (b) The stored names (random letters and digits).
