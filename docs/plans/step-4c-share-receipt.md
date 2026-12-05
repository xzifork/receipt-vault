# Step ④c "Share a receipt": plan

Done; superseded where `docs/DECISIONS.md` says otherwise.

**Status: approved by the owner (2026-11-30).** The owner chose (a) for every question in section 9.

**Implemented in PR #11; where the implementation departs from sections 1–10, section 11 says so (sections 1–10 are kept as approved).**

**Section 10 (Save to gallery) is an addendum, approved by the owner (2026-11-30)**: the owner asked to add it to ④c after the phone test showed that their share sheet offers no way to save images on the phone, and chose (a) for Q7–Q11 and (b) for Q12 (section 10.9).

Revised after the first plan review and the UX review of the design options (both opus, high): file names use the phone's current time zone like the list, keep the original page numbers and include the time; a receipt with unreadable pages asks before sharing; a background start through the provider no longer runs start-up work (Q5); the EXIF question goes to the owner (Q6); the phone test names its targets and drops steps automated tests cover. Revised again after the second plan review: "readable" no longer includes the header check; the start-up tests and doc wording that Q5 a changes are listed; Q6 b states its real cost.

- Branch: `feat/4c-share-receipt`, started from `main` after ④b (PR #10). This file is committed as `docs/plans/step-4c-share-receipt.md` on that branch.
- Acceptance criteria: `docs/ROADMAP.md`, step ④c: a receipt's images can be shared through the Android share sheet, with a read-only `FileProvider` grant; no network and nothing written outside `filesDir`.
- Builds on ③ (receipt screen), ③a (page formats `jpg`/`png`/`webp`/`heic`, the header check, `ReceiptFiles` path validation), ③c (trashed mode, start-up work: finishing interrupted deletes and the 30-day purge), ④b (the "Within Reach" receipt screen, F3 blocking dialogs, the tap guard).
- No schema change, no archive change, no new library (`FileProvider` is in `androidx.core`, already a dependency), no new permission.
- Implementation subagent: opus, xhigh (a content provider that exposes vault files to other apps, and a change to when start-up work runs; both are data-safety work). Review subagent: opus, high. UX review subagent: opus, high (also run on this plan's design options before the owner chooses).

---

## 1. What the owner will see on the phone

Examples use receipt B: scanned Tue, Nov 3, 2026, 7:10 PM, 3 pages.

1. **Receipt screen (opened from the list):** a **"Share"** button (share icon plus the word "Share") sits in the info strip at the bottom, next to "Edit note" / "Add note", in thumb reach (Q2). The app bar is unchanged (Back, "Move to trash").
2. **Tapping Share** opens Android's share sheet at once with **every page of the receipt** in page order (Q1). No question, no message.
3. The owner picks an app (Gmail, Messages, Files, Nearby Share, …). That app receives the images and does what it does with them. The images are the **originals, byte for byte**: JPEG for scans; JPEG, PNG, WebP or HEIC for imports (Q6).
4. **File names** (Q4), in the phone's current time zone, so they match the date and time the list shows:
   - one page: `receipt-2026-11-03-1910.jpg`;
   - several pages: `receipt-2026-11-03-1910-page-1-of-3.jpg`, `…-page-2-of-3.jpg`, `…-page-3-of-3.jpg`; with 10 or more pages the number is zero-padded (`page-01-of-12`) so names sort in page order.
   - Messaging apps often recompress images and replace the name; mail apps and "Save to Files" keep it.
5. **Coming back** from the other app returns to the same receipt and page. The app shows no message, because Android does not tell it whether anything was sent.
6. **A page that cannot be read** (its file is missing, is not a regular file, is empty or cannot be opened, checked when Share is tapped) is never shared silently. Before the share sheet, a dialog asks:
   - title "Share 2 of 3 pages?", line "Page 2 can't be read." (several: "Pages 2 and 3 can't be read."), buttons Cancel / Share.
   - Share sends the readable pages with their **original** page numbers in the names (`page-1-of-3`, `page-3-of-3`), so the recipient can see a page is missing.
   - No readable page at all: a short message "No images to share." and no share sheet. A receipt with no stored pages shows no Share button (changed after the implementation's UX review).
   - A page this phone cannot decode (the screen shows "This page can't be shown.") is still shared when its file exists: its bytes are the stored original and another app or computer may show it. This follows ④'s rule that a page is never dropped because of one phone's decoder (`docs/DECISIONS.md`, "Gallery import"), so ③a's header check is not used here.
7. **The share sheet cannot be opened:** no app can receive images (practically impossible) → F3 blocking dialog "Can't share" / "No app on this phone can share images." / OK; any other failure to start it (for example a receipt with hundreds of pages exceeding Android's limit) → the short message "Couldn't open the share sheet.".
8. **Receipt in the trash** (opened from the trash): no Share button (Q3). Restore it first.
9. **Works in airplane mode** for apps that work offline (for example "Save to Files"). Our app never touches the network; the receiving app is a separate app.
10. **Nothing is copied or converted.** No file is written anywhere; the other app reads the stored files directly through a temporary, read-only permission for exactly the shared images.
11. **What the other app can and cannot do:** it can read the shared images while Android keeps its permission (until the receiving screen's task is gone; possibly longer, Android decides). It can pass that permission on to another app, and "Copy" in the share sheet puts the link on the clipboard. It cannot change or delete the images or reach any other receipt, page, note, the database or a backup. A receipt moved to the trash afterwards can still be read through a permission already given; once it is deleted permanently, the file is gone.
12. **Known limitations:**
    - HEIC images are shared as HEIC; some apps or computers cannot show HEIC, and apps that do not accept HEIC (or several images) may be missing from the share sheet for such receipts.
    - Some apps take only the first of several images without saying so.
    - Sharing does not record anything: the app cannot tell later whether or when a receipt was shared.
    - The note is not shared (the scope says images).
    - A big multi-page receipt can exceed a mail app's attachment limit (Gmail then offers a Drive link; that is the mail app's upload, chosen there).
    - Standard Android behaviour: the receiving app's screen (for example a mail draft) may open inside Receipt Vault's task, so tapping Receipt Vault's icon while the draft is open shows the draft.
13. **Not in this step** (out of scope; each needs the owner): sharing several receipts at once, sharing from the list, sharing one chosen page (unless Q1 b), PDF export, receiving shares from other apps.

All user-visible text lives in `strings.xml`; counts use `<plurals>`. Wording follows the short-text rule (`docs/DECISIONS.md`, "Receipt screen and navigation").

---

## 2. How sharing works (and why it is safe)

**The intent.**

- One page: `Intent(ACTION_SEND)`, `EXTRA_STREAM` = its content URI, `type` = its MIME type.
- Several pages: `Intent(ACTION_SEND_MULTIPLE)`, `EXTRA_STREAM` = `ArrayList<Uri>` in page order, `type` = the common MIME type when all pages share one, otherwise `image/*`.
- `ClipData` holds every URI in page order, so the grant covers all of them through the chooser.
- Flags: `FLAG_GRANT_READ_URI_PERMISSION` only. Never `FLAG_GRANT_WRITE_URI_PERMISSION`, `FLAG_GRANT_PERSISTABLE_URI_PERMISSION` or `FLAG_GRANT_PREFIX_URI_PERMISSION`.
- No `EXTRA_TEXT`, `EXTRA_SUBJECT` or other text: only images.
- Wrapped in `Intent.createChooser(send, title)` ("Share receipt"; Android may not show the title for images) and started from the activity. `ActivityNotFoundException` → F3 dialog; any other `RuntimeException` from starting it (for example a too-large transaction) → "Couldn't open the share sheet.".

The request is built in `ui/detail/ShareRequest.kt`: a pure part (which pages, their display names, MIME type, the left-out page numbers) tested with plain JUnit, and a thin part that turns files into URIs with `FileProvider.getUriForFile` (needs a `Context`; tested under Robolectric).

**The provider.**

- A subclass `ReceiptShareProvider : androidx.core.content.FileProvider` (so it can never collide with another library's `FileProvider` entry in the merged manifest), declared with authority `${applicationId}.share` (built from the package name in code, never hard-coded), `android:exported="false"`, `android:grantUriPermissions="true"`.
- Its paths file `res/xml/share_paths.xml` has exactly one entry: `<files-path name="receipts" path="receipts/" />`. The database, `db-backups/`, `staging/`, `pending-deletes/`, preferences and caches are outside the root, so no URI can name them. `FileProvider` resolves the canonical path and refuses anything that leaves the root (`..` and symbolic links included).
- **Read only, even if a grant were wrong (defence in depth):**
  - `openFile` accepts only mode `"r"`; any other mode throws `SecurityException` (the platform already refuses writes for a read-only grant).
  - `delete` is overridden to delete nothing and return 0 (`FileProvider.delete` would delete the file).
  - `insert` and `update` throw (as in `FileProvider`).
  - `openFile`, `query` and `getType` accept only a valid page file of a valid receipt directory (`receipts/<uuid>/<page-uuid>.<ext>`, per `ReceiptFiles.isCanonicalUuid` / `isValidPageFileName`); `getType` decides from the name alone and never checks whether the file exists (it can be called without a grant on newer Android versions).
- **Display names:** `FileProvider.getUriForFile(context, authority, file, displayName)` (androidx.core ≥ 1.9; the implementer confirms it in 1.19.1) appends a `displayName` query parameter that `query` returns as `OpenableColumns.DISPLAY_NAME`. The override accepts it only when it matches the name pattern of section 1, item 4 and its extension matches the file's; otherwise the stored file name. `SIZE` comes from the file.
- `getType`: `jpg` → `image/jpeg`, `png` → `image/png`, `webp` → `image/webp`, `heic` → `image/heic`, set explicitly (not from the phone's `MimeTypeMap`).
- The provider never touches the database or the container.

**Start-up work and background starts (Q5).** The provider is the first part of the app another app can start without the owner opening it: a mail app that reads a shared image later (for example when sending from its outbox) can start Receipt Vault's process in the background. Today every process start runs the start-up work in `ReceiptVaultApp.onCreate`: opening the database (after an app update: the safety copy and the migration), finishing interrupted deletes and the 30-day trash purge. `docs/DECISIONS.md` ("Trash") keeps the purge at start-up precisely because "a periodic background job would run irreversible deletes nobody is looking at". Recommended (Q5 a): this step's start-up work moves from `ReceiptVaultApp.onCreate` to `MainActivity.onCreate` (before the database check; `openDatabase()` already runs only once per process, so a recreated activity starts nothing twice), and `startupJob` moves with it. A process started by the provider serves the file and opens no database; the container is still created, and its constructor still wipes `staging/` (harmless: a fresh process has no save running). Nothing else changes: the order (copy, open, finish deletes, purge) and every rule of ③c stay as they are. Step ⑤'s background OCR (WorkManager) will open the database without an activity again; its plan revisits this.

  Wording that changes with Q5 a: `docs/DECISIONS.md`, "Trash" ("once per process start" becomes "once per process, when the app's screen is first created") and "Database" (the safety copy's "whoever opens first (the start-up, …)"), and the KDoc of `ReceiptVaultApp` and `AppContainer.openDatabase`.

**Why this meets the hard constraints.**

- Constraint 1 (offline): no permission is added; `ManifestPermissionsTest` and CI's `aapt2 dump permissions` check stay unchanged and green.
- Constraint 2 (images only in `filesDir`): nothing is written. A test (section 7) proves that a share writes no file.
- Constraint 6 (permanent delete removes files): sharing creates no derived files. An app that still holds a permission for a permanently deleted receipt gets "file not found" (a file it already had open can be read to its end, but the file is deleted).
- Constraint 8: no schema or archive change. Q5 a only changes which component starts the unchanged start-up work.
- Restore's page repair (④) replaces a page file under the same name by an atomic rename; an app reading at that moment reads either the old or the new complete file.

**Grant lifetime.** The app does not revoke grants itself, because revoking when the receipt screen closes would break apps that read after a delay (a mail draft, an upload).

---

## 3. Receipt screen changes

- `ReceiptDetailScreen` gets `onShareClick`; the info strip (active mode only) gets a button row (today it has a single button) with "Share" next to "Edit note"/"Add note", collapsed and expanded, with a share icon (new vector drawable, no icon library), in a secondary `AppButton` style so "Edit note" keeps its weight. At very large font sizes the two buttons stack instead of clipping.
- The "Share 2 of 3 pages?" question uses ④b's shared `ConfirmDialog` with the first readable page as its thumbnail; its open state and the left-out page numbers are saved state, like the other dialogs. Its Share button re-checks the files before starting the chooser (after a pause or process death the saved numbers may be stale; if the result changed, the question is shown again with the new numbers). The F3 dialog's state is saved state too (`docs/DECISIONS.md`, "Receipt screen and navigation").
- When Share is tapped, the route re-checks every page file (exists, regular file, non-empty, opens for reading) off the main thread, then asks or starts the chooser. A "share starting" flag ignores further taps; it is reset when the activity resumes, when the question is cancelled, and on every failure path. The shared tap guard covers the dialogs as usual.
- Trashed mode: no Share (Q3).
- TalkBack: "Share" is a button; the question is a normal dialog.

---

## 4. Strings (proposal)

| Name | Text |
|---|---|
| `detail_share` | Share |
| `share_chooser_title` | Share receipt |
| plurals `share_partial_title` (quantity: the total, %2$d) | Share %1$d of %2$d page? / Share %1$d of %2$d pages? |
| plurals `share_partial_message` (quantity: the number of unreadable pages) | Page %s can't be read. / Pages %s can't be read. (the page list comes from `android.icu.text.ListFormatter` for the current locale, e.g. "2 and 3") |
| `share_partial_confirm` | Share |
| `share_no_images` | No images to share. |
| `share_failed` | Couldn't open the share sheet. |
| `share_unavailable_title` | Can't share |
| `share_unavailable_message` | No app on this phone can share images. |

The file-name pattern (`receipt-…-page-1-of-3.jpg`) is a constant in code, not a translatable string, like the backup's `receipt-vault-backup-….zip`.

---

## 5. Files touched

- `app/src/main/AndroidManifest.xml`: the `<provider>` entry (with a comment: read-only sharing, not exported, receipts only).
- `app/src/main/res/xml/share_paths.xml` (new).
- `app/src/main/java/com/receiptvault/app/data/ReceiptShareProvider.kt` (new).
- `app/src/main/java/com/receiptvault/app/ui/detail/`: `ShareRequest.kt` (new), `ReceiptDetailScreen.kt`, `InfoStrip.kt`, `ReceiptDetailRoute.kt`.
- Q5 a: `ReceiptVaultApp.kt`, `MainActivity.kt`, `AppContainer.kt` (KDoc), and the tests that rely on the database opening at Application start without an activity: `TrashPurgeStartTest` in `TrashPurgeTest.kt` (joins `app.startupJob`; launches `MainActivity` instead) and `ReceiptRepositoryTest.kt` (waits for the status to leave OPENING; opens the database itself or launches the activity, and its comment is corrected). The implementer searches for any other such test.
- `app/src/main/res/drawable/ic_share.xml` (new), `app/src/main/res/values/strings.xml`.
- Tests and screenshots (section 7).
- `docs/DECISIONS.md` (as implemented, after review), `docs/ROADMAP.md` (tick and notes), CLAUDE.md status line (last commit).

---

## 6. Risks

- **R1 Receiving apps differ** (one image only, JPEG only, own file names, recompression). Nothing the app can fix without converting files; the phone test uses Gmail and Files, which keep names and bytes.
- **R2 HEIC not shown by the receiver.** Accepted limitation (section 1, item 12).
- **R3 Long-held or passed-on grants.** Accepted: read-only and limited to what the owner chose to share.
- **R4 Provider bugs expose more than intended.** Mitigated by a single `receipts/` root, `exported=false`, the strict mode and name checks, the `delete` override, and the tests in section 7.
- **R5 Robolectric and the chooser.** The chooser cannot be shown in Robolectric; tests check the started intent and its inner intent, and the real share sheet is checked on the phone.
- **R6 Moving start-up work (Q5 a).** Every existing start-up test (safety copy, finishing deletes, purge, the database-error and backup-failed screens) must keep passing with the work started from the activity; a test proves a provider-only start opens no database.

---

## 7. Tests

All under `./gradlew assembleDebug testDebugUnitTest`.

| Test | What it proves |
|---|---|
| `ShareRequestTest` | One page → `ACTION_SEND` with one stream and its exact MIME type; three pages → `ACTION_SEND_MULTIPLE` with three streams in page order; mixed formats → `image/*`; `ClipData` holds every URI; flags are exactly `FLAG_GRANT_READ_URI_PERMISSION`; no `EXTRA_TEXT`/`EXTRA_SUBJECT`; names `receipt-YYYY-MM-DD-HHmm.ext` and `…-page-N-of-M.ext` in the phone's zone (the same date and time the list shows, including near midnight in another zone than the capture's), zero-padded from 10 pages; a missing, empty, non-regular or unopenable page is left out with its original number kept in the others' names, while a page with a valid file that fails ③a's header check is shared; no readable page and zero stored pages → "no images". |
| `ReceiptShareProviderTest` (Robolectric) | `openFile(uri, "r")` returns exactly the stored bytes; every other mode throws; `delete` returns 0 and the file keeps its SHA-256; `insert`/`update` throw; `query` returns the validated display name and size, and the stored name for a bad or mismatching name; `getType` for all four extensions without the file existing; URIs that try to leave `receipts/` (`..`, encoded `%2e%2e`, the database, `db-backups/`) and a non-page file in `receipts/` are refused by `openFile`, `query` and `getType`. |
| End to end | URIs built by `ShareRequest` resolve through the real merged-manifest provider and paths file to the exact stored bytes and display names; the authority equals `<packageName>.share`. |
| Manifest | The merged manifest's provider: our class, authority, `exported=false`, `grantUriPermissions=true`, one `files-path` root `receipts/`; still no network permission. |
| Background start (Q5 a) | A process with the application created but no activity serves a shared page through the provider and opens no database: no Room open, no `db-backups/` copy, no finished delete, no purge; the next activity start runs them all, once. The start-up tests listed in section 5 are adapted to start the activity and keep asserting the same outcomes. |
| Receipt screen interaction | Share starts one chooser (also after a double tap) whose inner intent is the request above; a missing page asks "Share 2 of 3 pages?" (Cancel starts nothing; Share starts the chooser with pages 1 and 3); no readable page shows "No images to share."; `ActivityNotFoundException` shows "Can't share"; another start failure shows "Couldn't open the share sheet." and Share works again; the question's Share re-checks the files and asks again when they changed; trashed mode has no Share; the question survives rotation. |
| No file written | Every file under `filesDir` and `cacheDir` (names, sizes, modification times) is the same before and after a share. |
| Screenshots (Roborazzi) | Receipt screen with Share: light, dark, collapsed and expanded strip, very large font (stacked buttons); "Share 2 of 3 pages?" and "Can't share" light and dark. Every screenshot is opened and checked. |

---

## 8. Manual test on device (planned PR text)

Only what automated tests cannot show:

1. Open a receipt with one scanned page, tap **Share**, choose **Gmail**: the draft has one attachment named `receipt-<date>-<time>.jpg` matching the receipt's date and time in the list (the time in 24-hour form: 7:10 PM is `1910`), and it looks like the receipt.
2. Open a receipt with several pages, tap **Share**, choose **Gmail**: the draft has every page, named `…-page-1-of-N.jpg` to `…-page-N-of-N.jpg`.
3. Open the same multi-page receipt, tap **Share**, choose **Files** ("Save to Files" / Files by Google), save into a folder: the files appear there with the same names.

No stored data changes in this step, so no survival check is needed.

---

## 9. Questions for the owner

- **Q1 Several pages.** **Owner decision (2026-11-30): (a).** (a) Share sends all pages at once (recommended: one tap; a receipt is one unit). (b) With several pages, Share first asks "This page / All 3 pages" (the "page" depends on which page is on screen, so the wrong one can be sent).
- **Q2 Where Share sits.** **Owner decision (2026-11-30): (a).** (a) In the info strip at the bottom, next to "Edit note" (recommended: thumb reach; at very large font sizes the two buttons stack and the image gets a little smaller). (b) A share icon in the top bar next to "Move to trash" (out of one-handed reach; a bare icon was not recognised for Backup in ④b).
- **Q3 Receipts in the trash.** **Owner decision (2026-11-30): (a).** (a) No Share in the trash; restore first (recommended: the trash means "deleted"; the cost is a detour, and moving it back to the trash restarts its 30 days). (b) Share also in the trash.
- **Q4 File names other apps see.** **Owner decision (2026-11-30): (a).** (a) `receipt-2026-11-03-1910.jpg` and `receipt-2026-11-03-1910-page-1-of-3.jpg` (recommended: readable, sorted, and a missing page is visible). (b) The stored names (random letters and digits, in random order).
- **Q5 Background start.** **Owner decision (2026-11-30): (a).** Another app reading a shared image later can start Receipt Vault in the background. (a) Then the app only serves the image; database upgrades, finishing deletes and the 30-day trash cleanup run only when you open the app (recommended: no irreversible work while nobody is looking, as decided for the trash; step ⑤'s background OCR will revisit this). (b) Keep today's start-up: they also run in such a background start.
- **Q6 Photo metadata.** **Owner decision (2026-11-30): (a).** Shared images are the stored originals. Scans carry no location. Imported photos keep what the photo picker handed over: Android's photo picker normally removes location; only the fallback picker on phones without it keeps it, along with camera model and time. (a) Share the originals as they are (recommended: nothing is written; if your phone has the photo picker, imported photos carry no location). (b) Remove metadata before sharing: needs a stripped copy of each shared image in `filesDir`; Android never tells the app when the other app has finished reading, so the copy cannot be deleted right away (a mail outbox may read it later) and needs its own cleanup rule. This plan avoids it.

---

## 10. Addendum: Save to gallery

The owner asked to fold "Save to gallery" (recorded in `docs/IDEAS.md`) into ④c (2026-11-30), because on their phone the share sheet offers no way to save images on the phone, and accepted that this needs a narrow exception to hard constraint 2. Revised after a plan review and a UX review (both opus, high).

### 10.1 What the owner will see

Example: receipt B, scanned Tue, Nov 3, 2026, 7:10 PM, 3 pages.

1. **Receipt screen (opened from the list):** a **"To gallery"** button (download icon; TalkBack "Save to gallery") joins the strip's button row: "Edit note" on the left, "To gallery" and "Share" on the right (Q7). Same rules as Share: not in the trash, not shown for a receipt without stored pages; where the row does not fit, the buttons stack, in the same order as in the row.
2. **Tapping it asks first** (Q10): "Save 3 pages to gallery?" / "Other apps and photo backups can see the copies. Deleting the receipt won't delete them." / Cancel, Save. With unreadable pages the same question says "Save 2 of 3 pages to gallery?" / "Page 2 is missing." / "Other apps and photo backups can see the copies. Deleting the receipt won't delete them." (the one case with three short lines, because both warnings matter). No readable page: "No images to save." and no question.
3. **Save** copies the pages into the album **"Receipt Vault"** (folder `Pictures/Receipt Vault`) (Q8), byte for byte as stored (Q11), with the same names as sharing (`receipt-2026-11-03-1910-page-1-of-3.jpg`). In the gallery's timeline a scan appears at the day it was saved, like any image saved from another app; an imported photo appears at its own photo date, because it carries it (Q12).
4. While it saves, the button shows a small progress indicator and is disabled; then the short message **"Saved to the Receipt Vault album."**.
5. **All or nothing (as far as Android allows):** the pages appear in the gallery together, only after all are written and checked. A failure before that (the gallery refuses a file, a check fails) removes what this attempt wrote and says **"Couldn't save to gallery."**; not enough storage is an F3 dialog instead: "Not enough space" / "Free some space on your phone, then try again." / OK, like restore's. Leaving the receipt screen while it saves cancels it the same way, without a message. A failure in the last instant, while the pages are being made visible, may leave a page in the gallery (logged).
6. **Saving the same receipt again** adds new copies; the gallery shows both (Android may add "(1)" to a name) (Q9).
7. **The copies belong to the gallery**, not to Receipt Vault: deleting the receipt (trash or permanently), restoring a backup or uninstalling the app does not delete them; a gallery app may back them up to the cloud; apps that can read photos can read them. The app keeps no record of what it saved and never reads, changes or deletes a gallery copy afterwards.
8. **No permission is asked**: from Android 10 an app can add its own images to the gallery without one. Works in airplane mode.
9. Where to find them: Google Photos lists device folders under Library ("Photos on device"); other gallery apps show an album "Receipt Vault".

### 10.2 How it works

- The images collection of the primary volume (`MediaStore.Images.Media.getContentUri(VOLUME_EXTERNAL_PRIMARY)`); no primary volume counts as a failure.
- For each chosen page in page order: insert with `DISPLAY_NAME`, `MIME_TYPE` (as in section 2), `RELATIVE_PATH = "Pictures/Receipt Vault"` and `IS_PENDING = 1`, and no `DATE_TAKEN` (Q12 b: the system and the gallery date the copy from the image's own metadata, otherwise the save time; setting an older `DATE_TAKEN` is also unreliable, because some galleries sort by other fields); a null result is a failure; the stored file is streamed into the item and the stream closed; the item is read back in full and its size compared with the stored file's (size only, because Android may remove location data from what an app reads back, which would make a hash differ while the copy is correct).
- Only when every page is written and checked: `IS_PENDING = 0` for each, then the message. Any failure or cancellation before that deletes every item this attempt inserted (in a `NonCancellable` block). The publishing phase and its clean-up run entirely in `NonCancellable`, so leaving the screen cannot interrupt it; a failure while publishing deletes the items too (best effort; one already published may stay and is logged). A write failing for lack of space (`IOException` with `ENOSPC`, or free space below the page sizes checked before the first insert) is reported as "Not enough space".
- **Delete guard:** the saver deletes only URIs from this attempt's own list of inserted items, each required to be exactly the collection URI plus a positive id, with no selection; it never deletes on the collection URI, so earlier copies the app saved can never be removed.
- **Crash or process death mid-save** leaves pending items, which Android removes after about a week; nothing is shown in the gallery meanwhile. Accepted.
- Runs in the receipt screen's view-model scope, off the main thread, outside `storageMutex` (it only reads receipt files, like an export); a page file removed meanwhile (permanent delete) fails the attempt.
- The readable-page check, the name builder and the "N of M" logic are shared with Share (`ShareRequest`).
- Nothing is written in `filesDir`, `cacheDir` or anywhere else; no new permission, no network.

### 10.3 Constraint and doc changes (with the owner's approval of section 10)

CLAUDE.md, hard constraints (owner decision, 2026-11-30):

- 2. "**The app's images live only in `filesDir`**. Never write to MediaStore, the gallery, or external storage. The only exceptions are the ZIP export the user starts, which writes the archive through SAF to the location the user picks, and Save to gallery, which writes a copy of one receipt's images to the gallery only when the user asks for it; the originals stay in `filesDir`."
- 6. adds: "Copies the user saved to the gallery belong to the gallery and are not deleted with the receipt."
- 7. "No cloud backup: … Off-device backups only go through the in-app ZIP export; copies the user saves to the gallery may be backed up by the gallery app."
- Product scope, "V0 additions": "share one receipt's images through the Android share sheet (read-only `FileProvider` grant) or save a copy of them to the gallery".

Also: `docs/DECISIONS.md` (the exception and its reasons as owner decisions, the design as implemented); `docs/IDEAS.md` (the idea is removed, it became work); `docs/ROADMAP.md` ④c (the criterion).

### 10.4 Strings (proposal)

| Name | Text |
|---|---|
| `detail_save_to_gallery` | To gallery |
| `detail_save_to_gallery_description` | Save to gallery (TalkBack) |
| plurals `save_question_title` (quantity: the pages saved) | Save %d page to gallery? / Save %d pages to gallery? |
| plurals `save_partial_title` (quantity: the total) | Save %1$d of %2$d page to gallery? / Save %1$d of %2$d pages to gallery? |
| `save_question_message` | Other apps and photo backups can see the copies. Deleting the receipt won't delete them. |
| plurals `save_partial_message` (quantity: unreadable pages; shown above `save_question_message`) | Page %s is missing. / Pages %s are missing. (the existing share string can be reused) |
| `save_no_space_title` / `save_no_space_message` | Not enough space / Free some space on your phone, then try again. |
| `save_confirm` | Save |
| `save_done` | Saved to the Receipt Vault album. |
| `save_no_images` | No images to save. |
| `save_failed` | Couldn't save to gallery. |

### 10.5 Risks

- **R7 Copies outlive the receipt.** Intended; the question says so every time (10.1 items 2 and 7).
- **R8 Gallery apps and HEIC.** Android 11+ shows HEIC; a gallery app may still not. Accepted.
- **R9 Robolectric has no real MediaStore.** Tests use a fake provider for the `media` authority (its bytes stored outside `filesDir` and `cacheDir`) that records inserts, values, writes, updates and deletes: it proves our call sequence, values and clean-up. Phone-only: the path and name rules, " (1)" renaming, location redaction on read-back, pending-item expiry, how the gallery lists the album (10.8).

### 10.6 Tests

| Test | What it proves |
|---|---|
| `GallerySaverTest` (fake MediaStore) | A write failing with `ENOSPC` reports "not enough space"; publishing is not interrupted by cancellation; one insert per chosen page in page order with name, MIME type, `RELATIVE_PATH` and `IS_PENDING = 1` and no `DATE_TAKEN`; bytes equal the stored file; `IS_PENDING = 0` for all only after all are written and checked; a failing insert (null), write or size check, and a cancellation, each delete exactly the items of this attempt; every delete is an item URI this attempt inserted, with no selection, never the collection; earlier copies in the fake are never touched; no primary volume → failure; nothing written under `filesDir` or `cacheDir`. |
| Receipt screen interaction | The question (all pages / "Save 2 of 3 pages to gallery?" with the missing-page line) and Cancel; "No images to save."; "Saved to the Receipt Vault album."; "Couldn't save to gallery."; progress and disabled button while saving; leaving the screen cancels without a message; no button in the trash or without stored pages; a double tap asks once; the question survives rotation. |
| Manifest | Still no network permission and no storage or media-location permission. |
| Screenshots | The strip with three buttons: light, dark, expanded, saving; 200 % font at normal, narrow and tiny width; both questions light and dark. |

### 10.7 Files touched

`ui/detail/` (`InfoStrip.kt`, `ReceiptDetailScreen.kt`, `ReceiptDetailRoute.kt`, `ReceiptDetailViewModel.kt`, `ShareRequest.kt`), a new `data/GallerySaver.kt`, a new download icon in `res/drawable/`, `strings.xml`, tests and screenshots, CLAUDE.md, `docs/DECISIONS.md`, `docs/IDEAS.md`, `docs/ROADMAP.md`.

### 10.8 Manual test on device (added to the PR)

4. Open a **scanned** receipt with several pages, tap **To gallery**, then **Save**: "Saved to the Receipt Vault album." appears. In Google Photos, the device folder "Receipt Vault" (in the Library or Collections tab, under the phone's own folders) holds every page; each opens and looks like the receipt.
5. Open an **imported** receipt (import a photo from the gallery first if you have none), tap **To gallery**, then **Save**: it appears in the same folder and opens.

### 10.9 Questions for the owner

- **Q7 Where the button sits.** **Owner decision (2026-11-30): (a).** (a) A third button in the strip: "Edit note" left, "To gallery" and "Share" right (recommended: one tap plus the question, in thumb reach; the row stacks earlier at large font sizes). (b) Share first asks "Share… / Save to gallery" (one extra step on every share).
- **Q8 Album.** **Owner decision (2026-11-30): (a).** (a) An album "Receipt Vault" (`Pictures/Receipt Vault`) (recommended: receipts stay out of the camera folders and are easy to find or delete together). (b) Straight into `Pictures`.
- **Q9 Saving the same receipt again.** **Owner decision (2026-11-30): (a).** (a) Saves new copies each time (recommended: simple; the app keeps no record of gallery copies). (b) The app remembers what it saved and skips it (stored state, and wrong once you delete the copy in the gallery).
- **Q10 The question before saving.** **Owner decision (2026-11-30): (a).** (a) Every time (recommended: a copy leaving the vault can't be undone from the app, and it prevents a mis-tap next to Share). (b) Only the first time (stored state; a mis-tap later saves at once).
- **Q11 Photo metadata in gallery copies.** **Owner decision (2026-11-30): (a).** (a) Copies are byte for byte, like sharing (recommended: scans have no location; photos imported through Android's photo picker normally have none either). (b) Remove location data from the copy (only possible for JPEG, PNG and WebP; HEIC would stay as it is).
- **Q12 Date in the gallery.** **Owner decision (2026-11-30): (b).** (a) The receipt's date (an old receipt appears at its own date). (b) The day you saved it (the usual convention for saved images, and setting an older date is unreliable across gallery apps) (this changes only scans; imported photos carry their own date either way).

---

## 11. Implementation notes (PR #11)

Where the implementation departs from sections 1–10.

**Approved by the owner (2026-11-30), after the implementation's UX review of Save to gallery:**

- A confirmed save is not cancelled when the receipt screen closes: it runs as an app-scoped job (`GallerySaveJobs` in `AppContainer.appScope`, one per receipt), and its result is shown once, on the list or receipt screen on top (`GallerySaveOutcomeHost`; not while the backup job surface is up, not on the trash screen). Process death still loses an unpublished save (Android expires its pending items).
- While a receipt saves, its "Move to trash", "Share" and "Edit note" are disabled (also when the receipt is opened again).
- The success message is "Saved to the Receipt Vault folder." (Google Photos lists it as a device folder, not an album).
- "Not enough space" says how much to free when the free space is known.
- When the three strip buttons do not fit in one row, "Edit note" takes the first row and "To gallery" and "Share" the second, at the end; only when those two do not fit side by side do all three stack.

**Owner decision (2026-11-30): UI texts never state what the user obviously knows.** Therefore:

- The gallery question is its title alone ("Save 3 pages to gallery?"), or the title and "Page 2 is missing." (no line about other apps, backups or deleting).
- "Not enough space" has no line when the amount is unknown, and "Free 12 MB, then try again." when it is known.
- "Can't share" says "No app on this phone can share images.".

**Approved by the owner (2026-11-30): "Try again" where a retry can succeed.** "Couldn't save to gallery. Try again." (a MediaStore or I/O failure is often temporary), and, outside this step's plan, "Couldn't restore the receipt. Try again." and "Couldn't delete the receipt. Try again." (like "Couldn't move to trash. Try again.").

**From the implementation's reviews (step ④c):**

- The question before sharing or saving with unreadable pages says "Page 2 is missing." / "Pages 2 and 3 are missing." (not "can't be read"), and Share and "To gallery" are not shown for a receipt without stored pages.
- A finished file check or a confirmed question starts nothing when the screen has meanwhile started a write, opened the note editor or a question, or closed.
- MediaStore: the saver builds each item URI itself from the collection URI and the id it was given (never relying on how Android spells the returned URI) and deletes only those; a free-space reading of 0 or one that cannot be read counts as unknown; the busy spinner has the icon's width, so the strip cannot change layout while saving.
- String names for Save to gallery carry a `gallery_` prefix (`save_failed` already existed); `gallery_save_cancel`, `share_partial_cancel` and `detail_save_to_gallery_saving` ("Saving…", TalkBack) were added.
- At normal font size, all three buttons fit in one row on a 411 dp wide phone; on a 320 dp phone they use the two-row layout.

