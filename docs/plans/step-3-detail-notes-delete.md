# Step ③ "Detail / notes / delete": plan

Done; superseded where `docs/DECISIONS.md` says otherwise.

**Status: approved by the owner** (one question for the owner in section 10).

- Branch: `feat/3-detail-notes-delete`. This file is committed as `docs/plans/step-3-detail-notes-delete.md` on that branch.
- Builds on step ② (`feat/2-scan-save`): schema v1 (`receipts` with `captured_at`, `captured_utc_offset_min`, `added_at`, `source`, `note`; `receipt_pages` with `ON DELETE CASCADE`), `ReceiptRepository`, `ReceiptFiles`, `ReceiptDao`, `HomeScreen`/`HomeViewModel`, `AppContainer` with its `DatabaseStatus` (OPENING / READY / FAILED).
- Gallery import is a separate step and PR (③a, `docs/plans/step-3a-gallery-import.md`). ③a builds on this step (navigation, detail screen, `storageMutex`, the non-symlink-following delete in `ReceiptFiles`).
- Implementation subagent: opus, xhigh (delete is irreversible; data-safety work). Review subagent: opus, high.
- Acceptance criteria: `docs/ROADMAP.md`, step ③.
- Library versions were checked on 2026-11-27 against dl.google.com and repo1.maven.org; manifests were read from the downloaded AARs.
- minSdk is 30 (Android 11). Only the predictive-back animation depends on the Android version (section 1, item 5).

---

## 1. What the owner will see on the phone

1. **Home list:** unchanged, except:
   - Each row gets a third line with the note (one line, cut off with "…") when the receipt has a note.
   - Tapping a row opens the receipt.
2. **Receipt screen (detail):**
   - Top bar: a back arrow, the title "Receipt" and a trash-can button ("Delete receipt").
   - Most of the screen shows the page image, fitted to the screen. With several pages, **swipe left/right** to change page; a small "Page 2 of 3" label shows where you are (hidden for one-page receipts).
   - **Zoom:** pinch to zoom (up to 5×), drag to move around while zoomed, **double-tap** to zoom in at that spot or back out. While zoomed, dragging moves the image instead of changing page; zoom out (double-tap or pinch) to swipe to the next page. Changing page resets the zoom.
   - Under the image: "Scanned 27 Nov 2026, 14:03" (the receipt's capture time, in the phone's date format, as in the list).
   - **Note:** an "Add note" button if there is none; otherwise the note (up to 4 lines, then "…") with an "Edit note" button.
   - A page whose file is missing or unreadable shows a grey box with "This page can't be shown". Nothing is deleted or changed because of it.
3. **Notes:** "Add note" / "Edit note" opens a dialog with a multi-line text box and **Cancel** / **Save**.
   - Tapping outside the dialog does not close it, so typed text is not lost by accident. Back or Cancel discards the edit.
   - **Save** keeps the dialog open (buttons briefly disabled) until the note is stored, then closes it. If storing fails, the dialog stays open with the typed text still in the box and shows "Could not save the note"; tap Save again to retry.
   - Typed text survives rotating the phone, and also the app being closed by Android in the background.
   - Clearing all text and saving removes the note.
   - After going back, the note is visible in the list.
4. **Delete:** the trash-can button asks "Delete receipt? This receipt and its 3 pages will be removed from this phone. This cannot be undone." with **Cancel** / **Delete**. The question also survives rotating the phone.
   - After Delete you are back on the list and the receipt is gone. Its image files are deleted from the phone's storage.
   - There is no undo. Only whole receipts can be deleted (owner decision); single pages cannot be deleted or reordered.
   - If the delete fails, a short message says "Could not delete the receipt" and the receipt stays as it was.
5. **System back** (button or gesture) on the receipt screen returns to the list. On **Android 14 and newer**, a slow back gesture shows the list peeking in behind the receipt screen (predictive back). On older versions, Back simply returns to the list.
6. **Not in this step:** gallery import (③a), deleting or reordering single pages, undo after delete, editing images (crop/rotate), sharing. OCR, extraction and search come in ⑤–⑦.

**Known limitation (accepted for ③ and ③a, owner decision):** the receipt screen decodes each page at most 4096 pixels on its longest side (section 3). Normal receipt pages are well within that. A very long image, for example a long scrolling screenshot imported in ③a, is shrunk to fit and can be unreadable when zoomed in. Nothing is lost: the stored file keeps its full resolution.

No runtime permission is requested, and nothing new appears under Settings → Apps → Receipt Vault → Permissions.

All user-visible text lives in `strings.xml` (the page label and the page count in the delete dialog use `<plurals>` / format arguments). The wording above is a proposal and may be polished in review. New icons (back, delete, edit) are vector drawables in `res/drawable/`, like ②'s scan icon; no icon library is added.

---

## 2. Navigation

### Choice: Navigation 3 (recommended)

| Artifact | Version | Released | Manifest adds |
|---|---|---|---|
| `androidx.navigation3:navigation3-runtime` | **1.2.2** | 2026-11-19 | nothing (checked) |
| `androidx.navigation3:navigation3-ui` | **1.2.2** | 2026-11-19 | nothing (checked) |
| `androidx.lifecycle:lifecycle-viewmodel-navigation3` | **2.11.1** (the existing `lifecycle` version ref) | 2026-11-19 | nothing (checked) |
| transitive `androidx.navigationevent:navigationevent(-compose)` | 1.1.1 | | nothing (checked) |
| Gradle plugin `org.jetbrains.kotlin.plugin.serialization` | **2.4.20** (`version.ref = "kotlin"`) | | build-time only |
| `org.jetbrains.kotlinx:kotlinx-serialization-core` | **1.13.0** (2026-11-11) | | plain JAR, no manifest. Navigation 3 already pulls in 1.7.3 transitively; it is declared explicitly because the app uses its annotations directly. |

1.3.0 of Navigation 3 and 2.12.0 of lifecycle are still alpha, so they are not used (stable releases only).

Why Navigation 3:

- It is Google's current navigation library for Compose. The back stack is a plain list the app owns, which keeps navigation easy to reason about and test.
- Per-screen ViewModels (through `lifecycle-viewmodel-navigation3`'s entry decorator) and per-screen saved state come built in, so the detail ViewModel is cleared when its screen leaves the back stack. Rotation and process death restore the open receipt, its page and its open dialogs.
- Predictive back works without extra code (targetSdk 37 enables it by default; the animation shows on Android 14+).
- It needs Compose ≥ 1.10; the app has 1.13 through BOM 2026.11.01.

### How it is wired

- **Keys:** `@Serializable data object HomeKey : NavKey` and `@Serializable data class ReceiptDetailKey(val receiptId: Long) : NavKey`. The local `id` is fine here: it only lives in the app's saved state and is never exported or used in file names (consistent with the ② `id`/`uuid` rule).
- **The activity's content becomes one composable** (`AppContent`), so navigation and restoration can be tested without the real activity. It takes the database status, the activity-scoped `HomeViewModel`, the launchers and the container.
- **The back stack is created before the database check.** `rememberNavBackStack(HomeKey)` is called at the top of `AppContent`, next to the `HomeViewModel`, **outside** the `when (databaseStatus)`. After process death it is therefore restored on the very first frame, whatever the status is. `NavDisplay` (with the saveable-state and ViewModel-store entry decorators) is composed only in the `READY` branch. While the status is `OPENING`, the plain background is shown and no screen exists yet, so no detail query runs. When the status becomes `FAILED`, the database-error screen replaces everything, as in ②.
- **`HomeViewModel` stays activity-scoped and is passed explicitly into the Home entry.** `MainActivity` creates it with the activity's `ViewModelStore` (as in ②, before the database check, so the scan launcher is registered from the first frame). The Home entry is `entry<HomeKey> { HomeRoute(homeViewModel, …) }` with that instance; it never calls `viewModel()` for `HomeViewModel`. Inside `NavDisplay`, `viewModel()` would resolve against the entry's own `ViewModelStore` and create a **second** instance, which would not see a scan result delivered to the activity's instance (no progress bar, no error message). A test covers this (section 8). ③a registers the photo-picker launcher the same way.
- **Row taps while a detail screen is on top are ignored.** `onReceiptClick(id)` adds `ReceiptDetailKey(id)` only when the top of the back stack is `HomeKey`, so a double tap, or a tap during the exit animation, never stacks two receipt screens.
- **Closing the detail screen** removes its key only if it is still on top, so a delete that finishes while the user is already pressing Back never pops twice.
- `ReceiptDetailViewModel` is entry-scoped and gets the `receiptId` and a `SavedStateHandle` through its factory (`AppContainer` + id; still no Hilt). The entry decorators provide the saved state that `SavedStateHandle` needs; the restoration tests in section 8 prove it. Fallback, if `SavedStateHandle` turns out not to be available in entry ViewModels: keep the same flags and draft with `rememberSaveable` at the detail route level (outside the dialogs), with the write outcome still exposed as ViewModel state.
- The serialization compiler plugin is applied like the Compose plugin (AGP 9.5 built-in Kotlin; do **not** add `org.jetbrains.kotlin.android`).

**Alternatives considered:**

- **Navigation Compose 2.10.2** (2026-09-23): mature, but type-safe routes need the same serialization plugin, and string routes are the legacy style.
- **No library** (`rememberSaveable` holding the open receipt id, plus `BackHandler`): zero dependencies, but per-screen ViewModel clearing, per-screen saved state and the predictive-back animation would have to be hand-built. ④ adds a settings screen, so a real back stack pays off soon.

**Fallback** if the serialization plugin misbehaves with AGP 9.5 built-in Kotlin: keep Navigation 3, but hold the back stack in a hand-written `rememberSaveable` saver (keys encoded as longs) instead of `rememberNavBackStack`. Never fall back to adding the Kotlin Android plugin.

---

## 3. Detail screen, pager and zoom

### Data

New DAO members (queries only; **no entity change, so the schema and its identity hash stay the same**):

- `observeReceiptWithPages(id): Flow<ReceiptWithPages?>`: **one** `@Transaction @Query("SELECT * FROM receipts WHERE id = :id")` returning `ReceiptWithPages(@Embedded receipt: ReceiptEntity, @Relation(parentColumn = "id", entityColumn = "receipt_id") pages: List<ReceiptPageEntity>)`. Room reads the receipt and its pages in one transaction, so they are always consistent, and the flow re-emits when either table changes. `@Relation` does not guarantee order, so the ViewModel sorts pages by `page_index`.
- `findById(id): ReceiptEntity?`, `updateNote(id, note): Int`, `deleteById(id): Int` (page rows go with it through the existing `ON DELETE CASCADE`). The existing `countByUuid(uuid)` is reused.

`ReceiptDetailViewModel` turns the flow into a UI state with three cases:

| State | When | Screen |
|---|---|---|
| `Loading` | Initial value, before Room's first emission | Empty background (no spinner flash for a fast query) |
| `Loaded(receipt, pages)` | Room emitted a row | The detail screen |
| `NotFound` | Room **successfully** emitted `null` (the row does not exist: deleted, or a stale id restored after process death) | Pops back to the list |

- **The screen pops only on `NotFound`**, never on the initial `Loading` value and never on a query failure.
- If the query throws, the ViewModel calls `AppContainer.markDatabaseFailed()`, exactly like ②'s home list; the state stays `Loading`, the database-error screen replaces everything, and nothing more is written.
- **Empty page list** (should not happen: every save has at least one page): the pager shows one "This page can't be shown" placeholder, the page label is hidden, and delete still works. The delete dialog then uses a variant without the page count.
- Every page path is built through `ReceiptFiles.pageFile(uuid, fileName)`. An invalid stored name shows the "can't be shown" placeholder instead of crashing.

### Pager

- Foundation `HorizontalPager`, pages keyed by file name, `beyondViewportPageCount = 0`, so only the visible page (and its neighbour during a swipe) is decoded.
- `rememberPagerState` is saveable, so the current page survives rotation and process death.

### Zoom: no new dependency (recommended)

Compose Foundation 1.13 has no ready-made zoomable image (only `transformable` / `detectZoom` / `animateZoomBy` exist), but `Modifier.transformable(state, canPan = …)` is enough:

- `canPan = { scale > 1f }`: at 1× a one-finger drag is not consumed, so the pager swipes normally. A pinch always zooms.
- `HorizontalPager(userScrollEnabled = scale == 1f)`: while zoomed, drags pan the image instead of changing page.
- `detectTapGestures(onDoubleTap = …)` toggles 1× ↔ 2.5× around the tap point (animated with `animateZoomBy` / `animatePanBy`).
- Scale is clamped to 1×–5×, and the offset is clamped so the image cannot be dragged off-screen. Zoom resets when the page changes.
- The clamping and toggle math lives in a small pure function (`ZoomMath`) with plain JUnit tests.

### Resolution for zooming, and its limit

Coil normally decodes to the view's size, which looks blurry at 3×. The detail image therefore requests the original size (`Size.ORIGINAL`, `Precision.INEXACT`). **Coil caps every decode at its maximum bitmap size of 4096 × 4096 pixels** (checked in its bytecode), so each page is decoded at full resolution up to 4096 px on its longest side:

- Scanner pages (typically 2000–3500 px) and phone photos downscaled to 4096 px stay sharp at 2–3× on a phone screen.
- **A very long image** (for example a 1080 × 12 000 px scrolling screenshot) is shrunk to fit 4096 px in height, so it becomes about 370 px wide and is unreadable when zoomed. **Accepted for ③ and ③a** (coordinator decision; the owner is informed). The stored file is untouched; only the on-screen decode is limited. A fix would need tiled decoding (see "Idea" in section 10).
- The disk cache stays off (② decision), so nothing derived is written. Thumbnails in the list keep decoding at row size.

**Alternative considered:** `me.saket.telephoto:zoomable-image-coil3` 0.19.0 (no manifest entries). It tiles huge images at full resolution and hands pans off to the pager more smoothly. It is not used now: it is a third-party 0.x library compiled against older Compose and Coil versions, and the built-in approach covers receipts. It is the natural candidate if tiled decoding is ever decided.

---

## 4. Notes

### Storage and write

- **Storage:** the existing `receipts.note` column (schema v1). **No schema change.**
- **Write:** `ReceiptRepository.updateNote(id, text)`:
  - Normalizes with `text.trim().ifEmpty { null }`, so whitespace-only text becomes NULL (the ② rule "a blank note is stored as NULL").
  - Refuses with `DatabaseFailedException` when the database status is FAILED (nothing is written, as for saves).
  - Runs `UPDATE receipts SET note = :note WHERE id = :id` in the application scope, so leaving the screen does not cancel it.
  - **Does not take `storageMutex`** (section 5). A note write touches one column of one row and no files; Room already serializes database writes. A note write therefore never waits behind a long save.
  - Returns the number of updated rows. `0` means the receipt no longer exists (deleted meanwhile); the dialog closes and the screen pops through the `NotFound` state.
  - No length limit (a personal note; ⑦ will index it).

### Editing: the draft survives a failed save, rotation and process death

All dialog state is **screen-level state in `ReceiptDetailViewModel`**, not inside the dialog composable:

| State | Kept in | Survives |
|---|---|---|
| `noteDialogOpen: Boolean` | `SavedStateHandle` | rotation and process death |
| `noteDraft: String` | `SavedStateHandle`, updated on every keystroke | rotation and process death |
| `noteSaving: Boolean`, `noteSaveFailed: Boolean` | ViewModel memory | rotation (a write cannot survive process death anyway) |

The dialog composable is stateless (`text`, `isSaving`, `showError`, callbacks), so it is easy to screenshot and test.

- **Add / Edit note** sets `noteDialogOpen = true` and `noteDraft` = the current note (or empty).
- **Save** sets `noteSaving = true`; Save, Cancel and Back are disabled while it runs (a single `UPDATE`, normally milliseconds). The write runs in the application scope; its outcome updates ViewModel state directly (no one-shot event that a rotation could lose).
  - **Success:** `noteDialogOpen = false`, the draft is cleared, the note on screen updates through the Room flow.
  - **Failure:** `noteSaving = false`, `noteSaveFailed = true`; **the dialog stays open with the draft still in the text box** and shows "Could not save the note" inside the dialog. Typing or Save again clears the error.
- **Cancel / Back** closes the dialog and discards the draft. A tap outside never dismisses it.
- After process death, the dialog reopens with the draft once the receipt has loaded (it is shown only in the `Loaded` state).

### List display

`ReceiptRow` gains `note: String?` (already projected by ②'s `observeReceiptList()`), shown as a third `ListItem` line with `maxLines = 1` and an ellipsis.

### `updated_at` (owner question Q1)

**Recommendation: do not add it now; add it with the first schema upgrade (backfill = `added_at`).** Reasons:

- Schema rule (c) from ② says a column is added early when it records a fact that cannot be reconstructed later. The time of a note edit is such a fact, so this is a genuine trade-off, not an obvious "no".
- But no V0/V1 feature reads it. The list sorts by capture date (from ⑥ by transaction date). ④'s restore merges by `uuid` and "never silently overwrites local manual values", so it needs no last-writer-wins timestamp.
- Adding it in ③ would make this step the **first schema version bump**: schema v2, a `Migration`, a `MigrationTestHelper` test, a second pinned identity hash, **and** the pre-migration database backup to `filesDir/db-backups/` (hard constraint 8, which must exist before the first bump). That machinery is better built once, together with ⑤, which needs v2 anyway for its OCR columns.
- What waiting loses is small: only the edit times of notes written before the column exists, and those would be backfilled with `added_at` either way.

If the owner wants it in ③ anyway, ③ additionally ships (still opus, xhigh):

- Schema v2: `ALTER TABLE receipts ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0`, then `UPDATE receipts SET updated_at = added_at`. It is set at creation and on every note save. `2.json` is committed and `SchemaIdentityHashTest` pins v1 and v2.
- `MIGRATION_1_2` test (`MigrationTestHelper`, Robolectric): v1 rows with and without notes and with several pages survive with all values, `updated_at == added_at`, and the real `ReceiptDatabase` opens the migrated file.
- The pre-migration backup in `AppContainer.openDatabase()` before Room's first open: read `PRAGMA user_version` through a read-only open; if it is below the code's version, copy `receipt_vault.db`, `-wal` and `-shm` to `filesDir/db-backups/<UTC timestamp>-v1-to-v2/`, fsync and verify sizes; **if the backup fails, the database is not upgraded** and the database-error screen is shown. Backups are never deleted automatically and are not part of ④'s export. Tests: byte-identical backup that opens as v1; no backup on a fresh install or equal versions; a failed backup leaves v1 untouched.

---

## 5. Delete, with data safety

### `storageMutex`: file-and-row operations only

②'s `saveMutex` is renamed `storageMutex`. It serializes the operations that touch **both files and rows**, so they never interleave their file steps:

- saves (in ③ still the whole save, as in ②; ③a narrows the locked part to the commit),
- deletes,
- the startup finishing of interrupted deletes.

Note writes do **not** take it (section 4); they keep the FAILED check.

### One non-symlink-following recursive delete

`ReceiptFiles` gets one private recursive delete used for **every** recursive delete in the app:

- It walks with `java.nio.file.Files.walkFileTree` without `FOLLOW_LINKS`: a symlink entry is deleted as a link, never its target. Kotlin's `File.deleteRecursively` is no longer used anywhere, because its walk follows symlinked directories.
- The root must be a real directory, not a symlink (checked with `NOFOLLOW_LINKS`); a symlinked root is refused and logged, and nothing is deleted.
- A root that does not exist counts as **already gone** (returns `true`).
- It returns whether the root is gone afterwards.

Public entry points, each resolving its root only through the validating builders:

- `deleteReceiptDir(uuid)`: `filesDir/receipts/<uuid>/`, then fsyncs `receipts/`.
- `deleteStagingDir(uuid)`: ②'s failed-save cleanup of `staging/<uuid>/`.
- ②'s failed-insert cleanup of `receipts/<uuid>` (after the "no row" query) switches to `deleteReceiptDir`.
- `wipeStaging()` at app start uses the same walk on `filesDir/staging/`.

### Delete markers

A marker is an empty file `filesDir/pending-deletes/<uuid>`. Its path is built and validated by `ReceiptFiles` like every other path (canonical lowercase uuid, canonical path inside `filesDir/pending-deletes/`). A marker records "the user confirmed deleting this receipt"; it lets an interrupted delete be finished later, and it is the **only** thing that ever lets the app delete a `receipts/<uuid>/` directory outside a running delete or a failed save.

### Order of operations

`ReceiptRepository.deleteReceipt(id)`, under `storageMutex`, `NonCancellable` once the marker is written:

1. If the database status is FAILED: throw `DatabaseFailedException`; nothing is touched.
2. `findById(id)`. No row: return (idempotent; a double tap is harmless). If the query throws: rethrow; nothing is touched.
3. **Validate before deleting anything:** `ReceiptFiles.receiptDir(uuid)` must succeed. If not, throw; nothing is touched.
4. **Write the marker** (create it, or keep it if it already exists from an earlier failed attempt) and fsync `pending-deletes/`.
5. **Re-check the database status.** FAILED: throw `DatabaseFailedException`. The row and files are untouched and **the marker stays**; the next start that reaches READY sees the row and removes the marker.
6. **Delete the row** (`deleteById`; page rows cascade):
   - **Returns 1:** continue.
   - **Returns 0** (the row vanished after step 2): re-query `countByUuid(uuid)`. `0` proves the row is gone: continue. Any other answer, or a throw: keep the marker and throw.
   - **Throws** (the outcome is unknown: the row may or may not be gone): **keep the marker** and rethrow. The startup rule decides later by querying. The user sees "Could not delete the receipt"; if the row did disappear, the screen closes as for a successful delete.
7. **Re-check the database status** before touching files. FAILED: keep the files **and** the marker, log, and return. (The row is gone; the database-error screen is showing; the next start that reaches READY finishes the files.)
8. **Delete `receipts/<uuid>/`** with `deleteReceiptDir(uuid)`. A missing directory counts as already gone.
9. **Remove the marker** only when step 8 confirmed the directory is gone, and fsync `pending-deletes/`. Otherwise the marker stays, a warning is logged, and the delete still counts as done for the user (the row is gone; the files are retried at the next start).

**Why the row goes first:** deleting files first could leave a row pointing at missing images (the "broken receipt" ② rules out). Row-first can only leave unreferenced files, and the marker makes even that self-healing.

### Finishing interrupted deletes at app start (not a sweep)

Once the database status is `READY` (never while OPENING or FAILED), `AppContainer` runs `repository.finishPendingDeletes()` in the application scope under `storageMutex`. For each marker, in turn:

| Marker state | Action |
|---|---|
| Name is not a canonical lowercase uuid | Log and skip. Nothing is deleted; the marker is left. |
| Database status is FAILED (checked before each marker) | Stop. Keep every remaining marker and directory ("leak rather than lose"). |
| `countByUuid(uuid)` throws | Stop. Keep the marker and the directory. |
| Row exists (for example a crash between steps 4 and 6, or a step-6 failure that left the row) | Remove the marker only. The receipt is intact and visible, and the user can delete it again. |
| No row | **Re-check the status**; FAILED: stop and keep everything. Otherwise `deleteReceiptDir(uuid)` (a missing directory counts as gone); if gone, remove the marker, else keep it for the next start. |

This is consistent with the ② decision "no automatic sweep", and is recorded as its one, narrow exception:

- It only ever touches receipts the user explicitly confirmed for deletion (a marker exists).
- It deletes files only right after a successful query proves the row is gone, and only while the status is not FAILED.
- An unreferenced directory **without** a marker is never deleted (tested).

### Crash / process-death analysis

| Point | State after restart | Result |
|---|---|---|
| Before step 4 | Unchanged | Receipt still there; the user can retry. |
| Between 4 and 6, or step 6 failed with the row kept | Marker + row + files | Startup removes the marker; the receipt is intact. |
| After 6, before or during 8 (some files left) | Marker, no row, (some) files | Startup deletes the directory, then the marker. Hard constraint 6 holds eventually. |
| Between 8 and 9 | Marker, no row, no directory | Startup treats the missing directory as gone and removes the marker. |
| Database FAILED at step 5 or 7, or at startup | Marker kept, files kept | Finished on a later start that reaches READY. |

### Power loss right after a delete (accepted edge case)

Room keeps SQLite's write-ahead log (WAL). Depending on the sync mode the platform uses for WAL databases, a transaction that has **committed** may not yet be on the storage chip until a later checkpoint. An app crash or a force-stop does not matter (the operating system still writes the data out), but a **sudden power loss** (battery pulled, hard shutdown, kernel crash) in the seconds after a delete can roll the row delete back, while the file deletes (steps 8–9) have already reached the disk.

- **Result:** after the phone restarts, the deleted receipt reappears in the list, and its pages show "This page can't be shown" (thumbnail missing). Nothing the user wanted to keep is lost; the files were meant to be deleted.
- **Fix for the user:** delete it again. `deleteReceiptDir` treats the missing directory as already gone, so this delete succeeds and leaves no marker (tested).
- **Chosen option: document it; no checkpoint.** A `PRAGMA wal_checkpoint(FULL)` between steps 6 and 8 would close the window, but a FULL checkpoint can return "busy" while the home list's flow is reading, so the delete would need a retry or "keep files" branch with its own tests, on the most sensitive code path, to avoid an outcome that is visible, self-explaining and harmless. Documenting the edge and making a repeat delete always work is the simplest sound option.

### UI flow

- Tapping **Delete** in the dialog closes the dialog, disables the trash-can button, and runs `deleteReceipt` in the application scope, so leaving the screen does not cancel it. The dialog's visibility is kept in the ViewModel's `SavedStateHandle`, so the question survives rotation and process death.
- On success, the detail flow emits `null` (`NotFound`) and the screen pops back to the list.
- On failure, a message on the detail screen says "Could not delete the receipt", and the receipt is unchanged. If the user has already left the screen, the message is dropped; the receipt is still in the list.
- Coil holds decoded pages in memory only (disk cache off), so no derived files survive a delete (hard constraint 6). A new receipt never reuses a path, so a stale memory-cache entry can never show the wrong image.

### Interaction with later steps

- `pending-deletes/` is app-internal state, never exported. A receipt with a pending marker and no row is not exported by ④.
- If ④'s restore re-creates a uuid that still has a marker, the startup rule "row exists → remove marker only" keeps the restored receipt. ④'s plan must note this, and must take `storageMutex` for its file-and-row work.
- `data_extraction_rules.xml` already excludes all of `filesDir`, including `pending-deletes/`.

---

## 6. Schema and migrations

- **Recommended plan (Q1 = defer): none.** Schema stays v1. Only DAO queries are added, which do not change Room's identity hash; `SchemaIdentityHashTest` stays green and guards against accidental entity edits.
- Once ②'s APK is on the owner's phone, v1 is frozen (hard constraint 8). Nothing in ③ needs to change it.
- If Q1 = add now: v1 → v2 as specified in section 4, including `db-backups/`.

---

## 7. Hard-constraint compliance

| # | Constraint | How ③ complies |
|---|---|---|
| 1 | No network permission | Navigation 3, lifecycle-viewmodel-navigation3, navigationevent and kotlinx-serialization add no manifest entries (checked). `ManifestPermissionsTest`'s allowlist and CI's `aapt2 dump permissions` keep guarding. |
| 2 | Images only in `filesDir` | Nothing new is written except the empty marker files in `filesDir/pending-deletes/`. |
| 3 | Save first, recognize later | Unchanged (no recognition yet). |
| 4 | Capture time vs transaction date | Unchanged; the detail screen shows the capture time and labels it "Scanned". |
| 5 | Extracted vs manual values | Nothing extracted yet. |
| 6 | Delete removes the image files | Row, then directory, with a marker that finishes interrupted deletes; tested by checking that every file no longer exists. No derived files exist (Coil disk cache off). After a rare power loss the row can come back without its files (section 5); the files are still gone. |
| 7 | No cloud backup | Unchanged. |
| 8 | No data loss on upgrade | No schema change (recommended). If Q1 = add now: v2 with migration, test and pre-migration backup. |

---

## 8. Tests

All run with `./gradlew assembleDebug testDebugUnitTest`. Every generated PNG is opened and checked (layout, clipping, overlap, dark-mode contrast). Failure cases use small test seams in the style of ②'s `afterCommitForTest` (for example hooks before and after the row delete, and a way to make `deleteById` throw or return 0).

| Test | Kind | Proves |
|---|---|---|
| `ReceiptFilesTest` (extended) | JUnit/Robolectric | The shared recursive delete: rejects bad uuids and `..` before touching anything; deletes the whole directory; **a symlink inside the directory pointing outside is removed as a link while its target survives**; a symlinked root is refused; **a missing directory returns "gone"**. The same symlink case holds for `wipeStaging()` and `deleteStagingDir`. Marker paths are validated like receipt paths. |
| `ReceiptDeleteTest` (new) | Robolectric | Create two receipts → delete one → its row and page rows are gone, **every page file and its directory no longer exist** (`File.exists() == false`), the other receipt's files are byte-identical, and no marker is left. Unknown id → no-op. FAILED at the start → nothing touched. **FAILED right before `deleteById`** → row, files and marker kept; a later READY start removes the marker and the receipt is intact. **`deleteById` throws** → marker kept, row and files intact; `finishPendingDeletes()` then removes only the marker. **`deleteById` throws after the row is gone** → marker kept; `finishPendingDeletes()` deletes the directory and the marker. **`deleteById` returns 0** with the row gone → files deleted, no marker. **FAILED after `deleteById`, before the file delete** → files and marker kept; a later READY start deletes both. Directory delete fails (seam) → row gone, marker kept; then `finishPendingDeletes()` on a fresh container → directory and marker gone. **A receipt whose directory is already missing** (the power-loss case) → delete succeeds, row gone, no marker. |
| `PendingDeletesTest` (new) | Robolectric | Marker with existing row → marker removed, receipt intact. Marker while `countByUuid` throws → nothing deleted, marker kept. **Status becomes FAILED between the "no row" query and the directory delete** (seam) → directory and marker kept. Invalid marker name → ignored. Runs only after READY, never while OPENING or FAILED. **An unreferenced `receipts/<uuid>` without a marker is NOT deleted** (sweep guard). |
| `StartupCleanupTest` (extended) | Robolectric | The existing staging/scanner-cache assertions still hold with the new non-symlink-following wipe. |
| `ReceiptNoteTest` (new, repository) | Robolectric | Save, edit and clear; `"  "` → NULL; leading/trailing whitespace trimmed; FAILED status → nothing written; the list projection returns the note; a deleted receipt → 0 rows; **a note write completes while `storageMutex` is held** (a save blocked by a seam), proving notes do not take the lock. |
| `ZoomMathTest` | JUnit | Clamping of scale (1–5) and offset; double-tap toggle; reset on page change. |
| `HomeViewModelTest` (extended) | Robolectric | Rows carry the note. |
| `ReceiptDetailViewModelTest` (new) | Robolectric | Starts in `Loading`; a row → `Loaded` with pages sorted by `page_index`; an empty page list → `Loaded` with one placeholder; **Room's `null` → `NotFound`**; **a failing query → database marked FAILED, state stays `Loading`, never `NotFound`**. Notes: open/draft/close; normalization; **a failing write keeps the dialog open with the draft and the error flag**; success closes it; 0 rows → closes. Delete: success → `NotFound`; failure → message, receipt unchanged; dialog visibility kept in `SavedStateHandle`. |
| `ReceiptDetailScreenTest` (new) | Compose/Robolectric | "Page 2 of 3" after a swipe; no label for one page; the delete dialog appears, Cancel does nothing, Delete calls the callback; the note dialog's Save passes the text, Cancel does not; a click outside does not dismiss it; Save/Cancel disabled while saving; the error text shows with the typed text still in the field; the placeholder shows for a missing page file. |
| `NavigationTest` (new) | Robolectric (`ActivityScenario`) | Tap a row → detail; **a second tap on a row while detail is on top is ignored** (back stack size stays 2); system back → list. **Activity recreation (rotation) keeps** the detail screen, the current page, an open note dialog **with its typed draft**, and an open delete dialog. **`HomeViewModel` identity:** open detail, go back, then deliver a scan result to the activity's `HomeViewModel` (an unreadable URI) → the Home screen shows the progress bar and then "Could not save the receipt". |
| `NavigationRestorationTest` (new) | Compose/Robolectric (`StateRestorationTester`, which saves and restores all saveable state as after process death) | Restored back stack `[Home, Detail(id)]` with a status flow that starts `OPENING`: **nothing is popped and no detail query runs**; when the status goes `READY`, the receipt is shown, with an open note dialog and its draft restored. Same with an id whose row no longer exists: it pops to Home **only after READY** and Room's `null`. Same with a failing detail query: the error screen shows and nothing is popped. |
| `SchemaIdentityHashTest` | JUnit | Unchanged and green: proves no entity changed. |
| `ManifestPermissionsTest` | Robolectric | The unchanged allowlist still passes after adding Navigation 3 and serialization. |
| `HomeScreenScreenshotTest` (extended) | Roborazzi | New `home_list_notes_light` / `home_list_notes_dark` (a long note ellipsized, a row without a note). Existing shots unchanged. |
| `ReceiptDetailScreenshotTest` (new) | Roborazzi | Light **and** dark for each: `detail_single_page`, `detail_multi_page_with_note` (page label + 4-line note), `detail_page_unavailable`, `detail_delete_dialog`, `detail_note_dialog`, `detail_note_dialog_error` (error text with the draft in the field). Coil preview handler, fixed locale and time zone, as in ②. |

**Only verifiable on the phone:** how pinch, double-tap and swipe feel; memory and sharpness with real pages; predictive back on Android 14+; that deleted receipts free storage.

**Only verifiable by tests:** recovery of interrupted deletes (crash or power loss between the steps of section 5) and failed note saves. They cannot be provoked on the phone in a controlled way; the PR description says so.

---

## 9. Manual test on device (for the PR description)

1. Install the CI APK **over** the existing app (no uninstall). Receipts from step ② are still there. Settings → Apps → Receipt Vault → Permissions: still none. If there are fewer than two receipts, scan a few (one with 3 pages).
2. Tap a receipt with several pages. Swipe between pages; "Page 2 of 3" changes. Pinch to zoom in, drag around, double-tap to zoom out, then swipe to the next page. Rotate the phone: the same page is shown. Text on the page is sharp when zoomed in.
3. Tap **Add note**, type two lines, rotate the phone (the dialog and the text are still there), tap **Save**. The dialog closes and the note shows on the receipt screen. Go back: the list row shows the note's first line.
4. Open the receipt again, **Edit note**, change it, tap outside the dialog (it stays open), then **Save**; check the list. Edit again, delete all text, **Save**: the note is gone from both screens.
5. Open **Edit note**, type something, press **Cancel**: the note is unchanged.
6. Note Settings → Apps → Receipt Vault → Storage → user data size. Open a receipt, tap the trash can, rotate the phone (the question is still there), tap **Cancel**: nothing happens. Tap the trash can again, tap **Delete**: you are back on the list and it is gone. The user data size has dropped (it may take a moment to refresh).
7. Swipe the app away and reopen: the deleted receipt stays gone; everything else is there.
8. Open Google Photos / Gallery and the Files app: no receipt images appear anywhere.
9. Switch to **dark mode** and look at the list, the receipt screen and both dialogs: readable, nothing clipped.
10. Back gesture: on **Android 14 or newer**, swipe back slowly on the receipt screen: the list peeks in behind it (predictive back); release: you are on the list. On older Android versions there is no peek animation; Back simply returns to the list.
11. Optional: Developer options → **"Don't keep activities"** on; open a receipt, open **Edit note**, type something, switch to another app and back: the receipt, the dialog and the typed text are still there. Turn the option off.

**PR note:** recovery from an interrupted delete and from a failed note save is covered by tests only (section 8); it cannot be triggered on the phone.

---

## 10. Decisions

### Question for the owner (recommendation in bold)

- **Q1. `updated_at`:** add a "last edited" timestamp to receipts now? **Recommendation: no, defer it to the first database upgrade (⑤), with existing receipts backfilled from `added_at`.** Under the schema rule's point (c) ("record facts that cannot be reconstructed later") an edit time is such a fact, so this is a real trade-off. But nothing uses it yet, and adding it now would make this step the first database upgrade, with its backup machinery. The only thing lost by waiting is the edit time of notes written before then, which would be backfilled with `added_at` anyway.

Already decided by the owner, not re-asked: only whole receipts can be deleted; no single-page delete or page reordering.

### Coordinator decisions (recorded in `docs/DECISIONS.md` by the step-③ PR)

- Navigation 3 (1.2.2) with entry-scoped ViewModels and the serialization plugin; the local `id` is used as a navigation argument only. The back stack is created before the database check so it is restored on the first frame; the detail screen pops only when Room reports that the row does not exist, never on its initial state or a query failure.
- `HomeViewModel` stays activity-scoped and is passed explicitly into the Home entry, because a second, entry-scoped instance would miss scan (and, from ③a, import) results.
- Zoom built on Foundation `transformable` (no third-party library); pager swipes only at 1×; detail pages decode at up to Coil's 4096 px cap. **Very long images are unreadable when zoomed; accepted for ③/③a (owner informed).**
- Delete order: marker → FAILED re-check → row → FAILED re-check → directory → marker. An unknown row-delete outcome keeps the marker and lets the startup rule decide. Interrupted deletes are finished at startup only after a successful "no row" query and only while the status is not FAILED.
- **Amend the "no automatic sweep" entry:** finishing a delete the user confirmed (a marker exists) is the one exception; it is a targeted retry, not a sweep.
- **Amend the file-layout entry:** `filesDir/pending-deletes/<uuid>` holds empty delete markers; app-internal, never exported.
- One recursive delete for receipts and staging that never follows symlinks; a missing directory counts as already gone.
- `saveMutex` becomes `storageMutex` and serializes only operations that touch both files and rows (saves, deletes, finishing interrupted deletes). Note writes do not take it.
- Power loss right after a delete can bring the row back without its files; accepted and documented instead of forcing a WAL checkpoint, because a repeat delete always works and a checkpoint adds a "busy" branch to the most sensitive code path.
- Notes are trimmed, blank is stored as NULL, no length limit; note writes are refused while the database is FAILED. The note dialog closes only after a successful write; its open state and draft are screen-level saved state.

### Idea (not decided; added to `docs/IDEAS.md` by the step-③ PR)

- **Tiled decoding for very long images.** Show very long images (for example long scrolling screenshots) at full resolution when zoomed, by decoding only the visible region (for example with telephoto's sub-sampling). Not decided.

### Docs updated by the step-③ PR

- `docs/plans/step-3-detail-notes-delete.md` (this plan).
- `docs/ROADMAP.md`: ③ links this plan; ③a links its own plan (instead of "covered by the ③ plan"); the `updated_at` input is replaced by the owner's answer.
- `docs/DECISIONS.md`: the entries above (including the two amended entries), and the `updated_at` answer.
- `docs/IDEAS.md`: the tiled-decoding idea.
- Last commit before merging: tick ③ and update the CLAUDE.md status line.

---

## 11. Risks

- **R1 Serialization plugin with AGP 9.5 built-in Kotlin.** Expected to work like the Compose plugin; confirmed by the first build. Fallback in section 2 (never the Kotlin Android plugin).
- **R2 Very long or very large pages.** Coil's 4096 px decode cap makes very long images (long screenshots) unreadable when zoomed; accepted (section 3). A 4096 × 4096 page also takes up to ~64 MB of bitmap memory while shown (at most two during a swipe). If the phone test shows memory trouble or the limitation matters in practice, propose tiled decoding (idea above).
- **R3 Zoom/pager gesture conflict.** Avoided by disabling pager swipes while zoomed; the user must zoom out to change page. To be judged on the phone.
- **R4 Leftover files after a failed directory delete** (for example an I/O error): the marker retries at every start. If it can never succeed, the files stay (logged). Acceptable; it never deletes anything unconfirmed.
- **R5 Power loss right after a delete:** the receipt can reappear with "can't be shown" pages; delete it again (section 5).
- **R6 Mutex contention.** A delete waits behind a large save's copy (seconds at most) in ③; ③a shortens the locked part of a save to the commit. Note writes never wait. The UI stays responsive because all work is off the main thread.
- **R7 `SavedStateHandle` in entry ViewModels.** Expected to work through the entry decorators; proven by the restoration tests. Fallback in section 2.
- **R8 Freshness of Navigation 3 1.2.2** (released 8 days ago). If a regression shows up, 1.2.1 is the fallback (same API).
