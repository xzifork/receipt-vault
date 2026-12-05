**Status: approved by the owner (2026-11-30); implemented on branch `feat/4b-ui-polish`.**

# Step ④b "UI polish": plan

Done; superseded where `docs/DECISIONS.md` says otherwise.

- Branch: `feat/4b-ui-polish`. This file is committed as `docs/plans/step-4b-ui-polish.md` on that branch.
- The approved design is **"Within Reach"** (`docs/plans/step-4b-design/within-reach.html`), with the owner's answers in `docs/DECISIONS.md` ("Roadmap", 2026-11-29 and 2026-11-30). Where the mockup and `docs/DECISIONS.md` differ, `docs/DECISIONS.md` wins (for example "Deleting soon", no "Keep a copy off this phone", the safety screen's title without "update", one short hint line on the empty list).
- The mockup's own section 7 questions are all answered in `docs/DECISIONS.md`. For ④b the owner delegated visual and interaction details to the design process and the coordinator (`docs/DECISIONS.md`, "Repository and workflow", 2026-11-30); points where the design was silent and the coordinator settled them are marked "Decided (coordinator, delegated by the owner)" where they apply. The one point left for the owner is in section 10.1.
- Acceptance criteria: `docs/ROADMAP.md`, step ④b (mapped in section 1.1).
- **No schema change, no archive change, no new library, no new permission, no new network use** (section 5).

---

## 1. What the owner will see on the phone

1. **The list** is titled "Receipt Vault". At the top right: a trash-can icon (opens the trash) and a labelled **"Backup"** button. There is no ⋮ menu any more.
2. **Receipts are grouped by month.** A month header ("November 2026") stays at the top while scrolling. Each row has, from the left: a large day number with the weekday under it (only on the first receipt of a day; later receipts of the same day repeat the day number in light grey), a larger thumbnail (80 × 106 dp, cropped from the top so the shop name shows), then the time, the page count and up to two lines of the note. A receipt whose first page is missing shows a hatched "No image" tile.
3. **Scan and Import sit in a bar at the bottom**, in thumb reach: Import on the left, a wider teal Scan on the right. While a receipt is saving, a thin moving line runs along the bar's top edge with "Saving receipt…"; Scan and Import keep working.
4. **New receipts are marked (F1).** After a save, every receipt that save created has a teal bar, a tinted row and a "New" tag; so has a receipt just restored from the trash. A mark goes away when that receipt is opened, or when the next arrival (the next save or the next restore from the trash) replaces the whole batch. Opening the trash or Backup, or leaving the app, does not clear it. Receipts added by restoring a backup file are not marked.
5. **The empty list** says "No receipts yet" with one short hint line under it, "Scan a paper receipt, or import a screenshot or photo.", no button.
6. **Questions while capturing slide up from the bottom:** the one-time first-scan hint ("Your first scan needs internet once", with "Not now" and "Scan now") and, after picking several photos, "5 photos picked" with two large choices ("1 receipt, 5 pages" / "5 receipts") and Cancel. The photo question cannot be closed by tapping outside or swiping down, only by Cancel or Back.
7. **Problems whose fix lies outside the app are dialogs with OK (F3):** "Scanner not available", "No photo picker", "No app can save files", "No app can open files". Other failures stay short messages above the bottom bar.
8. **A receipt** fills about three quarters of the screen with its page on a grey "desk"; the edges of the neighbouring pages peek in at the sides, and "1 / 2" shows at the bottom for several pages. Swipe and zoom work as before. Below the page is an **info strip**: collapsed, it shows the first time ("Scanned …" or "Photo taken …"), the note's first line and "Edit note" (one tap); tapping the strip expands it to all times and the whole note. The strip remembers whether it was expanded. At the top right is a labelled "Move to trash" button.
9. **The note editor is full screen** (✕, "Note", Save). Leaving it with changed text asks **"Discard changes?"** with "Keep editing" and a red "Discard" (F2). Saving shows "Saving…"; a failed save keeps the text and shows "Couldn't save the note."
10. **Confirmations are centred dialogs.** "Move to trash?" ("You can restore it for 30 days.") and "Delete permanently?" show the receipt's thumbnail; Move to trash confirms with a dark button, Delete permanently and Empty trash with a red one. Cancel is always the button nearest the thumb.
11. **The trash** lists receipts with a big "days left" number on the left (red at 3 days or fewer; a red warning icon and "Deleting soon" once the 30 days are over), the full date with year, the page count, one note line and a Restore button. A receipt opened from the trash shows a red banner ("In the trash, 12 days left", "Moved …"), a full-width Restore at the bottom and "Delete permanently" at the top right.
12. **Backup** opens a bottom panel with two items: "Back up" ("One ZIP file of every receipt, including the trash. It isn't encrypted.") and "Restore" ("Add receipts from a backup file.").
13. **Backup and restore run on one full screen** that changes in place: reading → question → progress → result. Progress shows numbered stages with a segmented bar, "412 MB of 412 MB" or "57 of 214 receipts", "Keep the app open. Leaving may stop it." and a full-width Cancel. Results are a list of labels on the left and numbers on the right, only the non-zero ones, with indented sub-lines, and a full-width Done or OK.
14. **The restore question also shows "Already on this phone" and "Skipped, expired in trash" (F4)**, so its numbers add up to the backup's total and match the result's labels. When the backup was made is the question's first row ("Made …"); under the rows are at most two short lines.
15. **The two safety screens** ("Receipts can't be opened"; "Couldn't make a safety copy") keep their meaning with shorter text; the first line under the title is always "Don't uninstall the app."
16. **Everywhere:** the phone's own font and font size, light and dark following the phone, neutral greys with one teal accent, receipt images slightly dimmed in dark mode, and every text short (a title plus at most one or two short lines, no reassurance lines except on the safety-copy-failed screen).

Not in this step: any new data feature, merchant/total/OCR slots (see section 2.10), Scan/Import sub-labels, naming the receipts whose pages could not be read during an export (all owner decisions, `docs/DECISIONS.md`, 2026-11-30).

### 1.1 Roadmap criteria for ④b

| Roadmap criterion | How this plan meets it |
|---|---|
| One consistent visual design for all V0 screens | Every screen, sheet, dialog, the job surface and both safety screens use the tokens and components of section 2. |
| Theme and list row settled now, with slots for merchant, total and OCR status | Theme tokens (2.6); row layout (2.3). Per owner decision there are no empty slots in V0; the row layout leaves room for later content (2.10). |
| Rows easier to identify: larger thumbnail from the top, date-only main line, month headers | 80 × 106 dp top-cropped thumbnail, sticky month headers; the date-only line is replaced by day stub + month header + time (owner decision). |
| Empty-list hint | "No receipts yet" plus one short hint line, no button (owner decision); wording "Scan a paper receipt, or import a screenshot or photo." (Decided (coordinator, delegated by the owner)). |
| Tapping a long note expands it | The info strip (2.4). |
| Possibly Scan/Import labels | Not added (owner decision). |
| Mockups before implementation | Done ("Within Reach"). |
| No new data features; light and dark screenshots for every screen | Section 5; section 6.1. |

---

## 2. How the design maps onto the code

### 2.1 Navigation (Navigation 3)

The back stack keeps exactly its four keys; **no key is added or removed**, so `NavigationRestorationTest`'s guarantees (the back stack restored on the first frame after process death) stay as they are.

| Surface | Where it lives | Why |
|---|---|---|
| List | `HomeKey` entry (unchanged). | |
| Receipt / trashed receipt | `ReceiptDetailKey` / `TrashedReceiptKey` entries (unchanged), one `ReceiptDetailScreen` with two modes. | |
| Trash | `TrashKey` entry (unchanged); opened by the top-bar trash icon through `openTrash()` (only from the list). | |
| **Backup panel** | A `ModalBottomSheet` inside the list's entry; its open state is `rememberSaveable` in `HomeScreen` (as the ⋮ menu's is today). | It is opened only from the list and holds no state of its own. |
| **Job surface** | A full-screen overlay drawn by `AppContent` above `NavDisplay` while `ArchiveJobs` is not `Idle` (replacing today's `BackupRoute` dialogs at the same place). Today's dialogs are separate windows, which block touches and TalkBack on the screens beneath; the overlay keeps both guarantees: it fills the window, consumes every pointer event (a `pointerInput` that consumes all changes, not only clicks) and hides `NavDisplay`'s content from accessibility while it shows (`Modifier.semantics { isTraversalGroup = true }` on the overlay and `clearAndSetSemantics {}` / `invisibleToUser` on the content beneath). It registers a `BackHandler` composed after `NavDisplay`, so Back never reaches the screen beneath: Back on the question = Cancel; Back while reading, running or on a result does nothing (Cancel, Done or OK are the ways out, as today). On the list the back stack has one entry and `NavDisplay`'s own back handling is off, so if this handler lost priority Back would leave the app; the tests in 6.2 prove it does not. | Its state is the job's state (`ArchiveJobs`, in memory, application scope), not navigation; a job keeps running when the activity is recreated, as today. |
| **Note editor** | A full-screen layer inside the receipt entry, driven by `ReceiptDetailViewModel`'s saved state (open flag and draft, as today) plus F2's state (section 3). Its own `BackHandler`. | Keeps step ③'s rule that the open state and draft are screen-level saved state. |
| Capture sheets (scan hint, several photos) | `ModalBottomSheet`s in `HomeScreen`, driven by `HomeUiState` (`showScanHint`, `importChoiceCount`, as today). The photo sheet uses `confirmValueChange` that refuses `Hidden`, the back-press property of `ModalBottomSheetProperties` set to off (its exact name in Compose BOM 2026.11.01 is checked when implementing) and a `BackHandler` placed **inside the sheet's content**, because the sheet is its own window and a handler in `HomeScreen` would not see its Back; that handler calls Cancel. The scan-hint sheet's swipe, scrim tap and Back call "Not now". | Same view-model state as today; only the presentation changes. |
| Confirm and blocking dialogs | Compose `Dialog`s with the shared layout of 2.5 (not `AlertDialog`, see risk R2). | |
| Safety screens | Unchanged position: `AppContent`'s status switch. | |

### 2.2 Screens: today → new

| Today (file) | New |
|---|---|
| `HomeScreen.kt`: `TopAppBar` "Receipts" with Import and ⋮ (Export backup, Restore from backup, Trash); `ExtendedFloatingActionButton` Scan; `LinearProgressIndicator` on top; `ListItem` rows with a 48 × 64 dp thumbnail; `AlertDialog`s for the scan hint and the photo question. | App bar "Receipt Vault" + trash icon + "Backup" button; sticky month headers and stub rows (2.3); capture bar at the bottom (2.5) with the saving line; snackbars above the capture bar; capture sheets; Backup panel sheet; blocking dialogs (F3); "New" marks (F1). |
| `ReceiptDetailScreen.kt`: `TopAppBar` "Receipt" with a trash icon; pager on `surfaceContainerHighest`; details column (times, page label, note up to 4 lines, Edit note / Restore + Delete permanently); `AlertDialog` note editor. | App bar with Back only and "Move to trash" (labelled) or "Delete permanently" (red text, trashed mode); viewer on the desk colour with neighbour peeks and the "n / N" pill; info strip (2.4); full-screen note editor with F2; confirm dialogs with the thumbnail. `ZoomablePage` and `ZoomMath` are reused unchanged (1–5×, double tap 2.5×, swipes only at 1×). |
| `TrashScreen.kt`: `ListItem` rows with text Restore; info text + count header; centred empty text. | Days-left stub rows with tonal Restore (2.3); header line "N receipts. Each is …"; empty state; "Empty trash" in red text in the app bar, hidden while the trash is empty (as today). |
| `BackupDialogs.kt`: `AlertDialog`s for progress, question, results, refusal. | `BackupSurface.kt`: the job surface (2.5). `BackupDialogs.kt` is removed. |
| `DatabaseErrorScreen.kt`, `DatabaseBackupFailedScreen.kt`: centred icon, title, paragraphs (one in `FontWeight.SemiBold`, i.e. 600). | The shared safety-screen layout (2.5): icon tile, title, a list of short lines with icons, "Don't uninstall the app." in bold (700), a bottom "Close app" button only on the safety-copy-failed screen. |

### 2.3 Rows

**Receipt row** (`ui/home/`): stub column (min 48 dp wide, grows with the font), thumbnail 80 × 106 dp, text column (time 15/20 700 tnum; page count, meta; note up to 2 lines, line breaks become spaces as today via `asOneLine()`). The whole row is one click target whose TalkBack label is "Receipt, ‹weekday date year, time›, ‹n pages›[, note: ‹note›][, new]"; the stub and thumbnail are hidden from TalkBack. Marked rows (F1): a 4 dp accent bar at the left edge, the accent-wash background, and a "New" tag after the time.

The list items are computed in `HomeViewModel` by a pure function `receiptListItems(rows, zone)` (in `ui/home/ReceiptListItems.kt`): a `MonthHeader(yearMonth)` item before the first row of each month, and each row with `dayStub = FIRST | CONTINUATION` for the first and later rows of a day. Months and days are taken from `captured_at` in the phone's current time zone, as the dates are displayed today; the sort order is unchanged (newest `captured_at` first). The `LazyColumn` uses `stickyHeader` for month headers; month name and year are formatted by the system (month in 700, year in 400).

**Scrolling to a new receipt** (today's behaviour, kept): the target uuid is mapped to its index in `receiptListItems`'s output, so month headers before it are counted, and the scroll leaves the target row below the pinned month header instead of under it (scroll to the row with an offset of the header's height, or to the row's own month header when it is the first row of its month).

**Trash row** (`ui/trash/`): stub with the days left (22/24 700 number, "day left" / "days left" under it; red when `daysLeft` is 1–3; a red warning icon when it is 0, with "Deleting soon" in red in the text column), thumbnail 80 × 106 dp, full date with year (14 sp 700, per the mockup), "time, n pages", one note line, tonal "Restore" (TalkBack "Restore receipt from ‹date›"). Order unchanged (most recently moved first). The app bar's "Empty trash" is shown only while the trash has receipts (as today). `TrashRow` gains `uuid` (for F1; UI model only).

**Shared thumbnail** (`ui/components/ReceiptImage.kt`): Coil `AsyncImage`, `ContentScale.Crop`, `Alignment.TopCenter`, decoded at the target size, 2 dp corners and a 1 dp hairline, a 0.9 brightness `ColorFilter` in dark mode (also on the viewer's pages); a missing file or no page draws the hatched "No image" tile. Coil's disk cache stays off (no derived files).

### 2.4 Info strip

`ui/detail/InfoStrip.kt`, below the viewer (never over the image, so it cannot clash with pan gestures).

- **Active mode, collapsed:** grab handle, the first time line (label left, value right: "Scanned" / "Photo taken" / "Imported" and the date with weekday and year), the note's first line (ellipsis), "Edit note" or "Add note". **Expanded:** every time line from `receiptTimeLines()` (unchanged), the full note, Edit/Add note. Tapping the strip outside the button toggles it; 200 ms height animation (instant when animations are off). TalkBack: "Show details" / "Show less". Expanded, it takes at most 60 % of the screen height and scrolls inside.
- **Remembered:** whether the strip is expanded is one `rememberSaveable` flag in `AppContent`, passed to every active-mode receipt screen, so it holds across receipts, rotation and a restored process within this run of the app (design 6, Q6 "this run"); it is not stored anywhere else.
- **Trashed mode, collapsed:** the red banner ("In the trash, N days left" / "In the trash. Deleting soon." and "Moved ‹date›") and a full-width filled "Restore", so the page is fully visible at 1×; **expanded:** additionally the time lines and the note (read only). Trashed mode always opens collapsed and does not change the remembered flag (Decided (coordinator, delegated by the owner)).
- The page count: a pill "n / N" centred at the bottom of the viewer for receipts with several pages, announced politely when it changes; each page keeps the TalkBack label "Page n of N" (also "Page 1 of 1").

### 2.5 Shared components (`ui/components/`)

| Component | Rules (from the design's component table) |
|---|---|
| `CaptureBar` | Surface colour, 1 dp line on top, padded by `WindowInsets.navigationBars`; Import tonal, Scan accent-filled and wider, both 56 dp high with icon and label. While saving: a 3 dp line at the top edge (moving; static at 30–70 % when the animator duration scale is 0) and "Saving receipt…" (TalkBack "Saving a receipt"). When the two buttons do not fit side by side (large font), they stack: Import above, Scan below. |
| `AppBar` | 54 dp-class bar; title 19/24 700; actions are labelled where the design labels them ("Backup", "Move to trash", "Delete permanently", "Empty trash"). When the title does not fit next to the actions (about font scale ≥ 1.5), the title is left out instead of being cut ("Receipt Vault" on the list, "Trash" on the trash); action labels are never dropped. |
| `CaptureSheet` | `ModalBottomSheet`, 22 dp top corners, grab handle, title plus at most two lines, buttons in thumb reach. |
| `ConfirmDialog` | Centred, 16 dp corners; optional 48 × 64 dp receipt thumbnail beside the title (Move to trash, Delete permanently); title plus one line; buttons side by side, Cancel left and confirm right; when they do not fit, stacked with confirm on top and Cancel at the bottom. Confirm style: ink-filled (Move to trash), red-filled (Delete, Empty trash, Discard). Tapping outside = Cancel, as today. |
| `BlockingDialog` (F3) | Title plus one line, one "OK". |
| `StatRows` | Surface card of rows "label … number" (numbers 700, tnum), sub-rows indented 16 dp in faded ink, warning rows in red; when a label and its number do not fit on one line the number moves below the label, never truncated. Built from a pure list of `StatRow(label, value, indent, warning)`. |
| `JobSurface` | Full screen: title 24/30 700 with icon; content scrolls; the bottom button(s) stay fixed. Progress: segmented bar (one segment per stage), numbered stage list (done ✓, current accent, upcoming outlined) with the current amount under the current stage, the "Keep the app open…" card, full-width Cancel ("Cancelling…", disabled, after a tap). `AnimatedContent` cross-fades 150 ms between states. Keeps the screen on (`View.keepScreenOn`, as today) only while reading or running. |
| `SafetyScreen` | Full screen, 56 dp icon tile, title, lines each with an icon, first line "Don't uninstall the app. That deletes all receipts." (first sentence bold), content scrolls, optional bottom button. |
| Snackbar | Text only; light mode ink background, dark mode tray background with a 1 dp hairline. On the list it sits above the capture bar (a `Box` overlay, not `Scaffold`'s default slot). |

Icons: new vector drawables drawn from the design file's own stroke icons (scan, image, trash, bin-in, backup, back, close, restore, pages, split, pen, up, down, alert, check-circle, lock, broken image, info, phone, stop, update, file, storage). They are part of this repository's design, so no third-party license applies. Drawables that are no longer used (`ic_more_vert`, `ic_backup_restore`, …) are removed.

### 2.6 Theme tokens (`ui/theme/`)

All colours are fixed (no dynamic colour); light and dark follow the system as today. The mockup's frames are 300 px for a 360 dp phone: **dp and sp values come from the design-system section, never from the mockup's CSS pixel sizes** (CSS box sizes are about 0.83 × dp; CSS font sizes equal sp).

**Colours** (`ReceiptVaultColors`, provided by a `CompositionLocal` and also mapped onto Material 3's `ColorScheme` so that no component falls back to Material's default palette):

| Token | Light | Dark | Use | M3 role |
|---|---|---|---|---|
| bg | #F2F3F3 | #1B1C1E | screen background | background, surfaceDim |
| surface | #FFFFFF | #242528 | capture bar, strip, sheets, dialogs | surface, surfaceContainer* (low) |
| tray (surface2) | #E6E7E8 | #303135 | tonal buttons, choice tiles | surfaceVariant, surfaceContainerHigh/Highest |
| ink | #1E1F21 | #E8E8EA | text, notes, reversible actions | onBackground, onSurface |
| faded ink (ink2) | #5C5F64 | #A9ABB0 | secondary text | onSurfaceVariant, outline |
| hairline | #D5D7DA | #3A3B40 | dividers | outlineVariant |
| accent | #0B6B70 | #7CD2CF | Scan, Restore, Save, progress, New mark | primary |
| on accent | #FFFFFF | #00363A | text on accent | onPrimary |
| accent wash | #D3ECEC | #1E4446 | marked row, icon tiles | primaryContainer (on: ink) |
| red | #B3261E | #FF8A80 | irreversible actions, ≤ 3 days | error |
| on red | #FFFFFF | #3B0907 | text on red | onError |
| red wash | #F7DEDB | #4A2422 | trash banner, error tiles | errorContainer (on: ink) |
| desk | #D9DADC | #2E2F33 | viewer background | (extension) |
| paper | #FFFFFF | #FFFFFF | behind a receipt image | (extension) |
| scrim | rgba(20,21,24,.5) | rgba(0,0,0,.6) | behind dialogs and sheets | scrim |
| snackbar | #1E1F21 / text #F2F3F3 | #303135 / text #E8E8EA, line #4A4B50 | snackbar | inverseSurface / inverseOnSurface |
| disabled | #9EA0A5 | #62646A | disabled text | (extension) |
| image dim | 1.0 | 0.9 | receipt images | (extension) |

Secondary and tertiary roles are set to the neutral tokens. `values/colors.xml` and `values-night/colors.xml` `window_background` become bg (#F2F3F3 / #1B1C1E). The launcher icon's background (`ic_launcher_background` in `values/colors.xml`) changes from #1F6E5C to the accent teal #0B6B70, so the icon matches the app; the foreground and monochrome drawables are unchanged (Decided (coordinator, delegated by the owner)).

**Type scale** (`ReceiptVaultType`; no `FontFamily` is set anywhere, so the phone's font is used; weights only 400, 500 and 700; numbers use `fontFeatureSettings = "tnum"`):

| Style | Size / line height (sp) | Weight | M3 mapping |
|---|---|---|---|
| Surface title | 24 / 30 | 700 | headlineSmall |
| Day stub | 22 / 24 | 700, tnum | (extension) |
| App bar | 19 / 24 | 700 | titleLarge |
| Dialog and sheet title | 19 / 25 | 700 | titleMedium |
| Row time, month header | 15 / 20 | 700 (year 400), tnum | titleSmall |
| Button label | 14 / 20 (capture bar 15 / 20) | 500 | labelLarge |
| Body | 14 / 21 | 400 | bodyLarge, bodyMedium |
| Meta | 12.5 / 18 | 400 | bodySmall |
| Small label (stub weekday, "days left", New tag) | 11 / 14 | 500 (tag 700) | labelSmall |

Mockup font sizes outside this scale (13, 13.5, 20 px) use the nearest step; the UX review checks the result. The existing `FontWeight.SemiBold` in both safety screens goes away.

**Spacing:** a 4 dp grid (4 / 8 / 12 / 16 / 24); row padding 8 dp × 12 dp; screen side margins 12–16 dp; touch targets ≥ 48 dp (capture buttons 56 dp).
**Shapes:** receipt images 2 dp; buttons 12 dp (small 10, capture 14); dialogs 16 dp; sheets 22 dp top; New tag 6 dp. No torn edges, zigzags or "paper" shapes.

### 2.7 Edge-to-edge

`enableEdgeToEdge()` stays. The capture bar extends under the navigation bar and pads its content by the navigation-bar inset; screens without it pad by `safeDrawing`; the viewer's desk does not draw under the status bar.

### 2.8 Large font (200 %)

As the design's section 5: list rows grow in height (thumbnail stays 80 dp wide, note stays 2 lines, stub widens); the capture bar stacks (Scan at the bottom); app-bar titles are left out instead of cut; the expanded strip is capped at 60 % and scrolls; stat numbers wrap below their labels; dialog buttons stack (confirm on top, Cancel at the bottom); full-screen surfaces scroll with their bottom buttons fixed.

### 2.9 Strings and dates

Every user-visible string is in `strings.xml` (section 4). Dates and times come from the phone (`DateUtils.formatDateTime` with the phone's 12/24-hour setting and current time zone, as today; the mockup's British 24-hour examples are illustrations). Sizes keep the platform formatter with a no-break space. Counts use plurals.

### 2.10 Later steps

No empty slots are drawn in V0 (owner decision); the row layout leaves room for later content, and the later steps decide its form.

---

## 3. F1–F4, exactly as approved

| | Approved behaviour (`docs/DECISIONS.md`, 2026-11-30) | Where its state lives | Code |
|---|---|---|---|
| **F1** "New" mark | Every receipt created by the latest save, and a receipt just restored from the trash, carries a "New" mark until it is opened or the next arrival replaces the batch; opening the trash or Backup, or leaving the app, does not clear it, so the mark never relates to backups. | UI state only: a list of receipt uuids in `HomeViewModel`'s `SavedStateHandle` (key `new_marks`), so it survives rotation and process death while the task is kept. Not in the database, the archive or the preferences; **no schema change**. | `HomeViewModel` gets a `SavedStateHandle` (`createSavedStateHandle()` in its activity-scoped factory). A save **replaces** the batch with the receipts it created when the whole save ends (the replacement is done on the main thread, `withContext(Dispatchers.Main)`, because `SavedStateHandle.set` is `@MainThread` and the save itself runs off it), together with the existing scroll (for "Import as N", after the last photo; Decided (coordinator, delegated by the owner)); a save that created nothing leaves the batch. `onReceiptOpened(uuid)` removes one uuid; it is called only when `openReceipt()` actually added the receipt to the back stack (it returns whether it did), so an ignored second tap never clears a mark. `onRestoredFromTrash(uuid)` replaces the batch with that uuid and is fired **by the restore's result, not by the snackbar**: (a) a trash row's Restore: `TrashViewModel`'s write already runs in the application scope; its result (RESTORED or ALREADY_RESTORED) calls an `onRestored(uuid)` callback passed from `AppContent` (bound to the activity-scoped `HomeViewModel`) from within that application-scope block, so the mark is set even when the user left the trash before the result arrived; (b) a trashed receipt's screen: when Room reports the receipt out of the trash, `ReceiptDetailViewModel` turns `content` into `Closed(RESTORED)`; it keeps the uuid of the last `Loaded` receipt and the route passes it to `onRestored(uuid)`, where `AppContent` stores it in a `rememberSaveable` next to `restoredNotice` and hands it to `HomeViewModel.onRestoredFromTrash` at once. A receipt restored from the trash is marked but the list does not scroll to it (today's behaviour; Decided (coordinator, delegated by the owner)). Restoring a backup file never touches the batch. The rows' `isNew` is derived (`uuid in batch`); uuids no longer in the list are simply not shown. The logic is a small pure class `NewMarks` (replace / remove / contains). `TrashRow` and `ReceiptDetail` gain the receipt's `uuid` (UI models only). |
| **F2** "Discard changes?" | Leaving the note editor with edited text asks "Discard changes?" first. | `ReceiptDetailViewModel`'s `SavedStateHandle`, next to the existing open flag and draft: `note_original` (the text when the editor opened) and `discard_dialog_open`. Survives rotation and process death. | ✕ and Back call `onNoteCancel()`: if `draft != original` (exact text comparison, pure function `noteHasChanges`) it opens the question, otherwise it closes as today. "Keep editing" closes the question; "Discard" closes the editor and drops the draft; the stored note is never touched. While a save runs, ✕ and Back stay disabled (as today). |
| **F3** Blocking failures as dialogs | Failures that block a task and whose fix lies outside the app (scanner unavailable, no photo picker, no app to save or open files) are dialogs with OK instead of short messages. | Scanner and photo picker: `HomeViewModel` `SavedStateHandle` key `blocking_problem` (`SCANNER_UNAVAILABLE`, `PICKER_UNAVAILABLE`). Save and open screens: `BackupViewModel` gets a `SavedStateHandle` (activity-scoped factory) with the same pattern (`SAVE_PICKER_UNAVAILABLE`, `OPEN_PICKER_UNAVAILABLE`). OK clears it. | `HomeMessage.ScannerUnavailable` / `PickerUnavailable` and `BackupMessage` (both values) become states instead of snackbar messages; the launch-in-progress guards are unchanged. The backup ones are shown by the job-surface overlay's route over every screen. |
| **F4** Restore question counts | The restore question also shows how many receipts are already on the phone and how many are skipped because their trash time is over, so its counts add up to the backup's total. | In memory, in the existing `ArchiveJobs` state (`RestoreReady`), as the rest of the preview today. | `RestorePreview` gains `present` and `expired`, counted in `ArchiveRestorer.check()` from the plan it already builds (`Action.PRESENT`, `Action.EXPIRED`), so `toAdd + present + expired == receiptCount`; `differing` stays a subset of `present`. Nothing else in the restorer changes; nothing is written. `BackupDialogState.RestoreQuestion` gets the two numbers. The question shows non-zero rows only; "In the backup" and "To add" (or "Nothing to add…") always show (Decided (coordinator, delegated by the owner)). |

---

## 4. Strings

The owner's text rule applies everywhere: a title plus at most one or two short lines saying what happened or will happen and what the user can do; no reassurance lines except on the safety-copy-failed screen; one verb per action ("Back up" → "Backup saved and checked" → "Back up again"). New texts are the design's coverage table and mockups, with `docs/DECISIONS.md`'s corrections. Names are kept where the meaning stays; renamed or new names are marked.

### 4.1 List, capture and import

| Name | Today | New |
|---|---|---|
| `app_name` | Receipt Vault | unchanged |
| `home_title` | Receipts | Receipt Vault |
| `home_empty` | No receipts yet | unchanged |
| `home_empty_hint` (new) | — | Scan a paper receipt, or import a screenshot or photo. (Decided (coordinator, delegated by the owner)) |
| `home_scan` / `home_import` | Scan / Import | unchanged |
| `home_saving` | Saving receipt (TalkBack only) | Saving receipt… (visible) |
| `home_saving_description` (new) | — | Saving a receipt |
| `home_trash` (renamed from `home_menu_trash`) | Trash | Trash (icon's TalkBack label) |
| `home_backup` (new) | — | Backup |
| `home_new_mark` (new) | — | New |
| `home_no_image` (new) | — | No image |
| `home_row_description` (new) | — | Receipt, %1$s, %2$s |
| `home_row_description_note` (new) | — | %1$s, note: %2$s |
| `home_row_description_new` (new) | — | %1$s, new |
| plurals `receipt_page_count` | %d page / %d pages | unchanged (also "0 pages") |
| `moved_to_trash` | Moved to trash | unchanged |
| `scan_hint_title` | Before your first scan | Your first scan needs internet once |
| `scan_hint_message` | The first scan needs an internet connection once, so Google Play services can download the document scanner. Receipt Vault itself never uses the network. | Google Play services downloads the scanner. Receipt Vault stays offline. ("stays offline" is information, not reassurance: step ②'s hint was decided to say the app itself never uses the network; Decided (coordinator, delegated by the owner)) |
| `scan_hint_retry` (new) | — | If the scanner closes right away, connect and try again. |
| `scan_hint_scan_now` (renamed from `scan_hint_ok`) | OK | Scan now |
| `scan_hint_not_now` (new) | — | Not now |
| `scan_unavailable_title` (new, F3) | — | Scanner not available |
| `scan_unavailable_message` (replaces `scan_unavailable`) | Document scanner is not available. It needs an up-to-date Google Play services. | Update Google Play services, then try again. |
| `save_failed` | Could not save the receipt | Couldn't save the receipt. |
| plurals `import_choice_title` | Import %d image(s) | %d photo picked / %d photos picked |
| plurals `import_choice_combine` (was a string) | Combine into one receipt | 1 receipt, %d page / 1 receipt, %d pages |
| `import_choice_combine_detail` (new) | — | In the order you picked them |
| plurals `import_choice_separately` | Import as %d receipt(s) | %d receipt / %d receipts |
| `import_choice_separately_detail` (new) | — | One per photo |
| `import_choice_cancel` | Cancel | unchanged |
| `import_unsupported` | Nothing was imported. Only JPEG, PNG, WebP and HEIC images are supported. | Nothing imported. Only JPEG, PNG, WebP and HEIC are supported. |
| `import_failed` | Import failed. Nothing was saved. | Import failed. Try again. |
| plurals `import_partial` (quantity: total) | Imported %1$d of %2$d image(s). The others couldn't be read or aren't JPEG, PNG, WebP or HEIC. | %1$d of %2$d photo imported. %3$d couldn't be read or aren't JPEG, PNG, WebP or HEIC. / %1$d of %2$d photos imported. %3$d couldn't be read or aren't JPEG, PNG, WebP or HEIC. |
| `import_picker_unavailable_title` (new, F3) | — | No photo picker |
| `import_picker_unavailable_message` (replaces `import_picker_unavailable`) | No app is available to choose photos. | No app on this phone can pick photos. |
| `blocking_ok` (new) | — | OK |

### 4.2 Receipt screen and note

| Name | Today | New |
|---|---|---|
| `detail_back` | Back | unchanged |
| `detail_move_to_trash` | Move to trash (icon's label) | Move to trash (visible) |
| `detail_page_label` | Page %1$d of %2$d | unchanged (each page's TalkBack label) |
| `detail_page_pill` (new) | — | %1$d / %2$d |
| `detail_scanned` (replaces `detail_scanned_at`) | Scanned %1$s | Scanned |
| `detail_photo_taken` (replaces `detail_photo_taken_at`) | Photo taken %1$s | Photo taken |
| `detail_imported` (replaces `detail_imported_at`) | Imported %1$s | Imported |
| `detail_page_unavailable` | This page can't be shown | This page can't be shown. |
| `detail_add_note` / `detail_edit_note` | Add note / Edit note | unchanged |
| `detail_show_details` / `detail_show_less` (new) | — | Show details / Show less |
| `detail_move_to_trash_failed` | Could not move the receipt to the trash | Couldn't move to trash. Try again. |
| `detail_moved_to_trash_at` | Moved to trash %1$s | Moved %1$s |
| plurals `trashed_banner` | In the trash · Deleted permanently in %d day(s) | In the trash, %d day left / In the trash, %d days left |
| `trashed_banner_soon` | In the trash · Deleted permanently soon | In the trash. Deleting soon. |
| `delete_permanently` | Delete permanently | unchanged |
| `delete_permanently_failed` | Could not delete the receipt | Couldn't delete the receipt. |
| `note_dialog_title` | Note | unchanged |
| `note_dialog_save` | Save | unchanged |
| `note_saving` (new) | — | Saving… |
| `note_dialog_cancel` | Cancel | unchanged (✕'s TalkBack label) |
| `note_save_failed` | Could not save the note | Couldn't save the note. |
| `discard_dialog_title` (new, F2) | — | Discard changes? |
| `discard_dialog_message` (new) | — | Your edits to this note will be lost. |
| `discard_dialog_keep` (new) | — | Keep editing |
| `discard_dialog_confirm` (new) | — | Discard |
| `move_to_trash_dialog_title` | Move to trash? | unchanged |
| `move_to_trash_dialog_message` | You can restore this receipt from the trash for 30 days. After that it is deleted permanently. | You can restore it for 30 days. |
| `move_to_trash_dialog_confirm` | Move to trash | unchanged |
| `delete_permanently_dialog_title` | Delete permanently? | unchanged |
| plurals `delete_dialog_message` | This receipt and its (%d) page(s) will be removed from this phone. This cannot be undone. | This receipt and its page will be removed. This can't be undone. / This receipt and its %d pages will be removed. This can't be undone. |
| `delete_dialog_message_no_pages` | This receipt will be removed from this phone. This cannot be undone. | This receipt will be removed. This can't be undone. |
| `delete_dialog_confirm` | Delete permanently | Delete |
| `delete_dialog_cancel` | Cancel | unchanged |

### 4.3 Trash

| Name | Today | New |
|---|---|---|
| `trash_title` | Trash | unchanged |
| plurals `trash_count` | %d receipt(s) | %d receipt. / %d receipts. (bold, before `trash_info`) |
| `trash_info` | Receipts in the trash are deleted permanently 30 days after they were moved here. | Each is deleted permanently 30 days after it was moved here. |
| plurals `trash_days_left_label` (replaces `trash_days_left`) | Deleted permanently in %d day(s) | day left / days left (under the stub's number) |
| plurals `trash_days_left_description` (new) | — | %d day left / %d days left (TalkBack for the stub) |
| `trash_deleted_soon` | Deleted permanently soon | Deleting soon |
| `trash_restore` | Restore | unchanged |
| `trash_restore_description` | Restore the receipt from %1$s | Restore receipt from %1$s |
| `trash_empty_title` | Trash is empty | The trash is empty |
| `trash_empty_message` | Receipts you delete stay here for 30 days. You can restore them until then. | Deleted receipts stay here for 30 days. You can restore them until then. |
| `trash_empty_action` | Empty trash | unchanged |
| `receipt_restored` | Receipt restored | unchanged |
| `restore_failed` | Could not restore the receipt | Couldn't restore the receipt. |
| `receipt_already_deleted` | This receipt was already deleted permanently | Already deleted permanently |
| `empty_trash_dialog_title` | Empty trash? | Empty the trash? |
| plurals `empty_trash_dialog_message` | The receipt in the trash will be removed from this phone. … / All %d receipts in the trash will be removed from this phone. This cannot be undone. | This receipt will be removed. This can't be undone. / All %d receipts will be removed. This can't be undone. |
| `empty_trash_dialog_confirm` | Empty trash | unchanged |
| plurals `empty_trash_failed` | Could not delete %d receipt(s). Try again. | Couldn't delete %d receipt. Try again. / Couldn't delete %d receipts. Try again. |

### 4.4 Backup panel, job surface, results

| Name | Today | New |
|---|---|---|
| `backup_panel_title` (new) | — | Backup |
| `backup_panel_back_up` (new; replaces `home_menu_export`) | Export backup | Back up |
| `backup_panel_back_up_detail` (new) | — | One ZIP file of every receipt, including the trash. It isn't encrypted. |
| `backup_panel_restore` (new; replaces `home_menu_restore`) | Restore from backup | Restore |
| `backup_panel_restore_detail` (new) | — | Add receipts from a backup file. |
| `export_file_name` | receipt-vault-backup-%1$s.zip | unchanged |
| `export_picker_unavailable_title` (new, F3) | — | No app can save files |
| `export_picker_unavailable_message` (replaces `export_picker_unavailable`) | No app is available to save files. | Install a file manager, then try again. |
| `restore_picker_unavailable_title` (new, F3) | — | No app can open files |
| `restore_picker_unavailable_message` (replaces `restore_picker_unavailable`) | No app is available to open files. | Install a file manager, then try again. (Decided (coordinator, delegated by the owner)) |
| `export_title` | Exporting backup | Backing up |
| `restore_title` | Restoring backup | Restoring |
| `backup_phase_reading_receipts` | Reading receipts… | Reading receipts |
| `backup_phase_writing` | Saving the backup file… | Saving the backup file |
| `backup_phase_verifying` | Checking the saved file… | Checking the saved file |
| `backup_phase_reading_backup` | Reading backup… | Reading the backup |
| `backup_phase_checking` | Checking the backup… | Checking the backup |
| `backup_phase_adding` (was plurals) | Adding receipts… %1$d of %2$d | Adding receipts |
| plurals `backup_progress_receipts` (new; quantity: total) | — | %1$d of %2$d receipt / %1$d of %2$d receipts |
| `backup_progress_size` | %1$s of %2$s | unchanged |
| `backup_keep_open` | Keep the app open until it is done. | Keep the app open. Leaving may stop it. |
| `backup_cancel` / `backup_cancelling` | Cancel / Cancelling… | unchanged |
| `backup_ok` | OK | unchanged |
| `backup_done` (new) | — | Done |
| `backup_problem_code` (replaces `backup_error_code`) | Code: %1$s | Problem code %1$s (code in 500) |
| `export_done_title` | Backup saved | Backup saved and checked |
| `stat_receipts` (new) | — | Receipts |
| `stat_in_trash` (new, sub-row) | — | In the trash |
| `stat_pages` (new) | — | Pages |
| `stat_pages_unreadable` (new) | — | Pages left out, unreadable |
| `stat_receipts_unreadable` (new) | — | Receipts left out, unreadable |
| `stat_file_size` (new) | — | File size |
| `export_not_encrypted` | The backup is not encrypted: anyone with the file can see every receipt and note. | The file isn't encrypted. Anyone with it can see every receipt. |
| `export_failed_title` | Backup not saved | unchanged |
| `export_cancelled_title` (new; replaces `export_cancelled`) | The backup was cancelled. Nothing on this phone was changed. | Backup cancelled (the surface then shows only this title and the file-fate line: no "Back up again.", no code; Decided (coordinator, delegated by the owner)) |
| `export_failed_message` | Export again. Nothing on this phone was changed. | Back up again. |
| `export_failed_file_untouched` | The file you chose was not changed. | Your earlier file wasn't touched. |
| `export_failed_deleted` | The unfinished file was deleted. | unchanged |
| `export_failed_file_left` | An unfinished file named %1$s may be left where you saved it. Delete it: it is not a complete backup. | Delete %1$s. It's incomplete. |
| `export_failed_file_left_unnamed` | If an unfinished file is left where you saved it, delete it: it is not a complete backup. | Delete the unfinished file. |
| `restore_confirm_title` | Restore from this backup? | Restore this backup? |
| `stat_made` (new; replaces plurals `restore_confirm_backup`) | Backup from %1$s · %2$d receipt(s). | Made (a stat row, first in the question, the date as its value; Decided (coordinator, delegated by the owner)) |
| `stat_in_backup` (new) | — | In the backup |
| `stat_to_add` (new; replaces plurals `restore_confirm_adds`) | %d receipt(s) … will be added. This can include receipts deleted after this backup was made. | To add |
| `restore_confirm_nothing` | Every receipt in this backup is already on this phone. Nothing will be added. | Nothing to add. Every receipt is already here. |
| `stat_present` (new, F4; also in the result) | — | Already on this phone |
| `stat_differing` (new, sub-row; replaces plurals `restore_confirm_differ` and `restore_done_differ`) | %d receipt(s) … differ(s) from the backup; the phone's version will be / was kept. | Different, phone's kept |
| `stat_expired` (new, F4; replaces plurals `restore_done_expired`) | %d not restored: deleted by the 30-day trash rule. | Skipped, expired in trash |
| `stat_space_needed` / `stat_free` (new, sub-row; replace `restore_confirm_space`) | Needs %1$s of storage; %2$s is free. | Space needed / Free |
| `restore_confirm_unchanged` | Receipts already on this phone keep their notes, dates and trash state; only missing or damaged pages are repaired from the backup. Nothing is deleted. | Receipts already here stay as they are. |
| `restore_confirm_deleted_since` (new) | — | To add can include receipts you deleted after this backup. (With `restore_confirm_unchanged`, the question's only two explanation lines; Decided (coordinator, delegated by the owner)) |
| `restore_confirm_action` | Restore | unchanged |
| `restore_done_title` / `restore_stopped_title` / `restore_cancelled_title` | Restore finished / Restore stopped / Restore cancelled | unchanged |
| `stat_added` (new; replaces plurals `restore_done_added`, `restore_done_added_trash`) | %d receipt(s) added (…to the trash). | Added (always shown) |
| `stat_added_of` (new; replaces plurals `restore_stopped_added`) | %1$d of %2$d receipt(s) was/were added. | %1$d of %2$d |
| `stat_to_trash` (new, sub-row) | — | To the trash |
| `stat_repaired` (new; replaces plurals `restore_done_repaired`) | %d page(s) repaired from the backup. | Pages repaired |
| `stat_failed` (new, red; replaces plurals `restore_done_failed`) | %d could not be restored (damaged in the backup, or could not be saved). Restore the same backup again to try (it/them) once more. | Couldn't be restored |
| `restore_done_retry` (new; when `failed > 0`) | — | Restore the same backup again to retry. |
| `restore_stopped_message` / `restore_stopped_message_repairs` | Restore the same backup again to add the rest. / …to repair the rest. | unchanged |
| `restore_error_title` | Can't restore this file | unchanged |
| `restore_error_not_backup` | This file is not a Receipt Vault backup. | This isn't a Receipt Vault backup. |
| `restore_error_newer` | This backup was made by a newer version of Receipt Vault. Install the newest version, then restore it again. | It was made by a newer version. Install the newest version, then restore again. |
| `restore_error_damaged` | This backup is damaged and cannot be restored. | The file is damaged. |
| `restore_error_unreadable` | The file could not be read. If it is stored online, make sure it is available, then try again. | The file couldn't be read. If it's stored online, make it available and try again. |
| `restore_error_no_space` | There is not enough free storage. Free up at least %1$s, then try again. | Not enough storage. Free %1$s and try again. |
| `restore_error_other` | Something went wrong while reading this file. | Something went wrong reading it. |

### 4.5 Safety screens

| Name | Today | New |
|---|---|---|
| `database_error_title` | Receipts could not be opened | Receipts can't be opened |
| `do_not_uninstall` (new; replaces `database_error_do_not_uninstall`) | Do not uninstall the app: uninstalling deletes all receipts. | Don't uninstall the app. |
| `do_not_uninstall_reason` (new) | — | That deletes all receipts. |
| `database_error_next_step` | Install the newest build. If that does not help, keep the app installed and report the problem. | Install the newest build. If that doesn't help, keep the app and report the problem. |
| `database_backup_failed_title` | Receipt Vault could not update safely | Couldn't make a safety copy (no "update", owner decision; wording Decided (coordinator, delegated by the owner)) |
| `database_backup_failed_message` | Before updating its database, Receipt Vault makes a safety copy of it. The copy could not be made, so nothing was changed. Your receipts are safe. | Nothing was changed. Your receipts are safe. (The owner allows reassurance on this screen only; its lines are kept; Decided (coordinator, delegated by the owner)) |
| `database_backup_failed_no_space` | There is not enough free storage for the copy. Free up at least %1$s, then close Receipt Vault and open it again. | Free %1$s, then close and reopen the app. |
| `database_backup_failed_other` | Close Receipt Vault and open it again. If this keeps happening, keep the app installed and report the problem with this code: %1$s | Close and reopen the app. If it keeps happening, report code %1$s. |
| `database_backup_failed_close` | Close Receipt Vault | Close app |

### 4.6 Removed strings

`home_more_options`, `home_menu_export`, `home_menu_restore`, `home_menu_trash` (renamed), `scan_hint_ok` (renamed), `scan_unavailable`, plurals `import_choice_message`, `import_choice_combine` (string; now plurals), `import_picker_unavailable`, `detail_title` (the receipt screen has no title), `detail_scanned_at`, `detail_photo_taken_at`, `detail_imported_at`, plurals `trash_days_left`, `export_picker_unavailable`, `restore_picker_unavailable`, plurals `backup_phase_adding` (now a string), `backup_error_code`, plurals `export_done_receipts`, `export_done_trashed`, `export_done_summary`, `export_done_checked`, `export_done_hint` (owner decision: no "Keep a copy off this phone"), plurals `export_done_unreadable`, plurals `export_done_skipped_receipts`, `export_cancelled`, plurals `restore_confirm_backup`, plurals `restore_confirm_adds`, plurals `restore_confirm_differ`, `restore_confirm_space`, plurals `restore_done_added`, `restore_done_added_trash`, `restore_done_present`, `restore_done_repaired`, `restore_done_differ`, `restore_done_expired`, `restore_done_failed`, `restore_stopped_added`, `restore_error_nothing_changed`, `database_error_message`, `database_error_do_not_uninstall`.

---

## 5. Data safety

| Check | Result |
|---|---|
| Schema | **No change.** Room stays at version 2; no entity, column, index or query that changes the identity hash; `SchemaIdentityHashTest`, `MigrationTest` and `app/schemas/` unchanged. F1's marks, F2's original text, F3's problems and the strip's expanded flag are UI state (saved state or `rememberSaveable`), never database rows. |
| Backup archive | **No change.** `format_version` stays 1; `ArchiveFormat`, the writer, the reader and `README.txt` are untouched; `ArchiveFormatV1FixtureTest`, `ArchiveRoundTripTest`, `ArchiveColumnCoverageTest` stay green unchanged. F4 adds two counts to the in-memory `RestorePreview` in `ArchiveRestorer.check()`, which reads only, as today. Restore and export behaviour, merge rules and results are unchanged; only their presentation changes. |
| Libraries | **None added.** `ModalBottomSheet` (material3), `stickyHeader` (foundation), `AnimatedContent` (animation) and Coil's `ColorFilter` are in artifacts the app already uses. |
| Permissions and network | **None added**; the manifest is untouched; `ManifestPermissionsTest` and CI's `aapt2` check unchanged. |
| Files | No new files written anywhere: thumbnails stay in memory (Coil disk cache off); nothing is written outside `filesDir`; the scan-hint preference is unchanged. |
| Stored values | No stored value changes meaning. F2 only asks before dropping typed text; the stored note changes only through Save, as today. |

Because stored data keeps its shape, the PR's phone test needs no upgrade checks (section 8). Nothing above turned out to need a data change.

---

## 6. Tests

All run with `./gradlew assembleDebug testDebugUnitTest`; every screenshot is opened and checked (layout, overlap, clipping, dark-mode contrast, 200 % font). Screenshots use the existing `en-rUS` Pixel 7 qualifiers; animations are frozen (`mainClock.autoAdvance = false` where an infinite animation runs) so images are stable.

### 6.1 Screenshots (Roborazzi), each in light and dark

| File | Names (`_light` / `_dark`) |
|---|---|
| `HomeScreenScreenshotTest` | `home_list` (two months, first and continuation days, two-line note, a "No image" row, "0 pages"), `home_saving`, `home_new_marks` (three marked rows plus the partial-import snackbar), `home_empty` (with the hint line), `home_backup_panel`, `home_scan_hint`, `home_import_choice`, `home_scanner_unavailable`, `home_picker_unavailable`, `home_moved_to_trash_message`, `home_list_scrolled` (scrolled partway, a month header pinned over the rows), `database_error` |
| `ReceiptDetailScreenshotTest` | `detail_scan_collapsed` (2 pages, pill, peeks), `detail_imported_expanded` (two time lines, long note), `detail_single_page`, `detail_page_unavailable`, `detail_no_pages`, `detail_note_editor`, `detail_note_editor_saving`, `detail_note_editor_error`, `detail_discard_dialog`, `detail_move_to_trash_dialog`, `detail_trashed_collapsed`, `detail_trashed_expanded`, `detail_trashed_deleting_soon`, `detail_delete_permanently_dialog` |
| `TrashScreenshotTest` | `trash_list` (27, 12, 2 days and an expired row), `trash_empty`, `trash_empty_dialog` (several), `trash_empty_dialog_one`, `trash_restored_message`, `trash_row_restoring` (one row's Restore running) |
| `BackupSurfaceScreenshotTest` (replaces `BackupDialogScreenshotTest`) | `backup_export_reading` (indeterminate), `backup_export_progress`, `backup_export_cancelling`, `backup_export_done` (every row), `backup_export_failed` (file left, code), `backup_export_failed_untouched`, `backup_export_cancelled`, `backup_save_picker_unavailable`, `backup_open_picker_unavailable`, `backup_restore_reading`, `backup_restore_question` (every row), `backup_restore_question_nothing`, `backup_restore_checking` ("Checking the backup" with sizes), `backup_restore_progress`, `backup_restore_done` (every row), `backup_restore_stopped`, `backup_restore_stopped_repairs` (stopped after repairs only), `backup_restore_cancelled`, `backup_restore_error_newer`, `backup_restore_error_no_space` |
| `DatabaseBackupFailedScreenshotTest` | `database_backup_failed_no_space`, `database_backup_failed_other` |
| `LauncherIconScreenshotTest` | `launcher_icon` re-recorded with the teal background (it reads `ic_launcher_background`; its comment is updated), `launcher_icon_monochrome` unchanged |

**200 % font set** (`FontScaleScreenshotTest`, light, plus `home_list` in dark). The font scale is set through the configuration with Robolectric's `@Config(fontScale = 2f)` (or `RuntimeEnvironment.setFontScale(2f)` before the content is set, whichever Robolectric 4.18.1 supports), not by a `LocalDensity` override inside the composition, so dialogs and sheets, which are separate windows, are scaled too; the confirm-button test of 6.2 uses the same mechanism: `font200_home_list` (stacked capture bar, no title), `font200_home_empty`, `font200_home_import_choice`, `font200_detail_collapsed`, `font200_detail_expanded` (strip capped and scrolling), `font200_move_to_trash_dialog` (stacked buttons), `font200_trash_list` (no title, "Empty trash" kept), `font200_backup_panel`, `font200_restore_question` (wrapped numbers), `font200_export_done`, `font200_restore_done`, `font200_database_backup_failed`.

### 6.2 Interaction tests (Compose, Robolectric)

| Area | Tests |
|---|---|
| F1 | `HomeViewModelTest`: a scan → its uuid marked; "Import as N" with a failure → exactly the created ones; a second save replaces the batch; a save that fails or creates nothing leaves it; `onReceiptOpened` removes one; `onRestoredFromTrash` replaces the batch; a backup restore leaves it; a new view model on the same `SavedStateHandle` keeps the batch. `HomeScreenTest`: a marked row shows "New" and its label ends with ", new"; an unmarked one does not. `NavigationTest` (whole activity): scan → marked → open the trash and back, open Backup and close → still marked → open the receipt and back → unmarked; restore from a trash row and from a trashed receipt's screen → marked in the list, and the list does not scroll. A restore from a trash row whose result arrives after the user went back to the list still marks the receipt; a second tap on a row while the first is opening does not clear another mark. `HomeScreenTest`: after a save the list scrolls to a target in an older month, counting month headers, and the target row is fully visible below the pinned header. `NavigationRestorationTest`: marks survive activity recreation and a restored process (saved state). |
| F2 | `ReceiptDetailViewModelTest`: ✕/Back without a change closes; with a change opens the question; "Keep editing" keeps the draft; "Discard" closes and the stored note is unchanged; question and original survive recreation from saved state; ✕/Back ignored while saving; Save unchanged. `ReceiptDetailScreenTest`: system Back and ✕ with a change show "Discard changes?"; the stored note is untouched after Discard. `NavigationRestorationTest` (whole activity): with the editor open on a real `ReceiptDetailKey` entry, the text changed and "Discard changes?" showing, a process death and restore bring back the editor, the draft and the question; "Keep editing" then keeps the draft. |
| F3 | `HomeViewModelTest` / `HomeScreenTest`: scanner unavailable and no photo picker → dialog, OK clears it, Scan/Import work again; `BackupViewModelTest`: no save or open screen → dialog, OK clears it; each survives recreation. No snackbar is sent for them. |
| F4 | `RestorePreviewCountsTest` (Robolectric, archive fixtures): a backup with receipts to add, present (one differing) and expired → `toAdd`, `present`, `differing`, `expired` as expected and `toAdd + present + expired == receiptCount`; nothing written (database and `filesDir` listing unchanged). `BackupViewModelTest`: the question state carries both counts. `BackupSurfaceTest`: the rows and "Nothing to add" variant. |
| Info strip | Tap toggles; "Edit note" works in one tap while collapsed; TalkBack labels; the expanded state carries to the next receipt and across recreation; trashed mode opens collapsed with banner and Restore even when the remembered flag is expanded, and expanding it there leaves the flag unchanged. |
| Confirmations | Move to trash, Delete permanently (one page, several, none), Empty trash (one, several), Discard: texts, thumbnail present where required, confirm and Cancel call back, tap outside cancels; at font scale 2 the confirm button's bounds are above Cancel's. |
| Capture sheets | Scan hint: "Scan now" records and launches; "Not now", Back and swipe do not record. Photo question: Cancel and Back drop the selection; a scrim tap and a swipe do not close it. |
| Backup panel | Opens from "Backup"; "Back up" and "Restore" start the save/open screens and close the panel; both are disabled while a job is not idle. |
| Job surface over the app (whole activity, `MainActivityBackupTest`) | While a job runs: a click at the Scan button's position does nothing (no scanner launch, no hint) and the list's nodes are not in the accessibility tree; Back on the list (back stack of one entry), dispatched through the activity's real `OnBackPressedDispatcher` as Navigation 3 receives it, leaves the activity neither finished nor moved to the background (`isFinishing` false, `moveTaskToBack` not called; the same test with the question showing cancels the question instead); the same Back over a receipt screen does not pop it. |
| Job surface | Each state's texts and rows (only non-zero rows; "Added" always; "40 of 120" when stopped; "Restore the same backup again to retry." only when something failed); Cancel → "Cancelling…" disabled; Back during reading, running and on a result does nothing and does not pop the screen beneath; Back on the question cancels; Done/OK acknowledges; "Backup cancelled" shows only its title and the file-fate line; the question hides zero rows except "In the backup" and "To add" / "Nothing to add"; `keepScreenOn` only while reading or running. `MainActivityBackupTest` (whole activity) updated to the panel and the surface. |
| List and trash | Stub and month header semantics hidden; the row label; Restore's label; `trash_count` and info; expired row shows "Deleting soon". |

### 6.3 Unit tests for pure logic (JUnit)

- `ReceiptListItemsTest`: month headers per month in a fixed zone; first and continuation days; a year boundary; one row; empty; the same instants in another zone regroup accordingly; order unchanged.
- `NewMarksTest`: replace, remove, contains, replace with an empty save is ignored.
- `NoteChangesTest`: `noteHasChanges` for equal, edited, whitespace-only differences.
- `StatRowsTest`: export and restore results → rows (non-zero only, sub-rows after their parent, "Added" always, warning rows). `RestoreSummary.failed` can include failed page repairs of receipts already on the phone, so no row, line or test may claim "Added + Couldn't be restored = To add"; only the question's "To add + Already on this phone + Skipped = In the backup" (F4) is an invariant.
- `TrashUrgencyTest`: 30…4 normal, 3…1 red, 0 "Deleting soon".
- `ThemeTokensTest`: every text style uses weight 400, 500 or 700 and no font family; each of these foreground/background pairs reaches at least 4.5:1 in light and in dark (guards typos in the hex values): ink on bg, surface, tray, accent wash, red wash and desk; faded ink on bg, surface, tray and accent wash; accent on bg, surface and accent wash; on accent on accent; red on bg, surface and red wash; on red on red; snackbar text on snackbar; bg on ink (ink-filled button). The disabled colour is excluded (disabled text is exempt from WCAG contrast). All pairs pass with the design's values (lowest: faded ink on accent wash in dark, 4.6:1).

### 6.4 Existing tests

Updated for the new layout, tags and strings (keeping every behaviour they prove): `HomeScreenTest` (Import in the capture bar, trash icon and Backup panel instead of ⋮), `HomeScreenScreenshotTest`, `HomeViewModelTest` (F1, F3, the partial-import message with the failed count), `HomeListLoadFailureTest`, `ReceiptDetailScreenTest` (labelled Move to trash, pill, strip, full-screen editor), `ReceiptDetailScreenshotTest`, `ReceiptDetailViewModelTest`, `TrashScreenTest`, `TrashScreenshotTest`, `TrashViewModelTest` (uuid in rows), `BackupDialogTest` → `BackupSurfaceTest`, `BackupDialogScreenshotTest` → `BackupSurfaceScreenshotTest`, `BackupViewModelTest`, `DatabaseBackupFailedScreenTest` and its screenshots, `DatabaseOpenFailureTest`, `MainActivityTest`, `MainActivityBackupTest`, `NavigationTest`, `NavigationRestorationTest`. Test tags of elements that still exist keep their names. Unchanged and green: `ManifestPermissionsTest`, `SchemaIdentityHashTest`, `MigrationTest`, every `data/` and `data/archive/` test, `ZoomMathTest`, `ImportSelectionTest`, `ScanResultHandlingTest`, `StartupCleanupTest`.

---

## 7. UX review subagent (before the PR)

As CLAUDE.md requires (opus, high), after the implementation and its code review are fixed and before the PR is opened. It receives CLAUDE.md, the approved design, this plan's section 1, `strings.xml` and every generated screenshot (light, dark, 200 %), with no explanation of the implementation, and may browse the repository read-only. It walks through realistic tasks as the owner: capturing at the till (one-handed, Scan in reach, saving line, New mark), finding an old receipt by month and day, adding and editing a note (including Back with unsaved text), moving to the trash and restoring, emptying the trash, backing up and restoring (a new phone with an empty list, a backup with receipts to add, present and expired), first use (scan hint), each in dark mode, at very large font size and one-handed. It reports friction, confusion, risky moments, missing feedback and long-term annoyances by task step, without proposing designs. Its findings are fixed or listed in the PR description.

---

## 8. Manual test on device (for the PR description)

Only what automated tests cannot verify: the phone's real font, the real system bars and gestures, and real receipt photos. No stored data changes in this step, so there are no upgrade checks.

1. Open the list. If your phone uses its own font, the app shows that font. The Scan/Import bar sits fully above the phone's navigation bar or gesture line, and the status-bar icons are readable, in light and in dark mode.
2. Look at a few of your receipts in the list: the thumbnails show the top of each receipt (usually the shop's name) and are readable enough to recognise it.
3. Open a receipt with two pages: swipe to page 2, pinch to zoom and pan; while zoomed, a sideways drag moves the image, not the page.
4. On that receipt tap "Edit note", type a word, then swipe Back from the screen's edge: "Discard changes?" appears. (✕ and the Discard path are covered by tests.)

**PR note:** everything else (F1's marks across navigation, rotation and recreation; F2's ✕, Keep editing and Discard; F3's dialogs; F4's counts; every dialog, sheet and job-surface state; dark mode; 200 % font) is covered by tests and screenshots only (section 6).

---

## 9. Implementation subagents

The step is large, so it is done in four sequential parts on this branch, each a commit (or a few) with `assembleDebug testDebugUnitTest` green and its screenshots checked before the next starts. Each subagent gets CLAUDE.md, this plan, the design file, `docs/ROADMAP.md` (④b), `docs/DECISIONS.md` and `docs/DEV-ENV.md`.

| Part | Content | Model, effort |
|---|---|---|
| 1. Foundation | Theme tokens (colours, type, shapes, spacing), window colours, the launcher icon's background, shared components (2.5), icons, both safety screens, `ThemeTokensTest`, `StatRowsTest` scaffolding. | opus, high (shared base for every screen; large-font behaviour) |
| 2. List, capture, trash | `HomeScreen` (app bar, sticky months, stub rows, capture bar, sheets, Backup panel, snackbars), `receiptListItems`, F1 (`NewMarks`, saved state, the restore-from-trash hook), F3 for scanner and photo picker, `TrashScreen`, their strings, tests and screenshots. | opus, high (state across process death, many tests) |
| 3. Receipt screen | Viewer (desk, peeks, pill), info strip and its remembered state, full-screen note editor with F2, confirm dialogs with thumbnail, trashed mode, strings, tests and screenshots. | opus, high (gestures and saved state) |
| 4. Backup | Job surface, Backup panel actions, F3 for the save and open screens, F4 in `ArchiveRestorer.check()` / `RestorePreview` / `BackupViewModel`, strings, `MainActivityBackupTest`, screenshots, the 200 % set. | opus, **xhigh** (CLAUDE.md: data safety, export/restore code) |

Then: the independent code review (opus, high; it receives `git diff main`, CLAUDE.md, this plan, the design file, `docs/ROADMAP.md`, `docs/DECISIONS.md`, `docs/IDEAS.md`, `docs/DEV-ENV.md`), fixes, the UX review (section 7), fixes, then the PR. A part that fails twice is escalated per CLAUDE.md.

---

## 10. Risks and open points

### 10.1 Open point for the owner

| # | Point | Smallest option | Decides |
|---|---|---|---|
| O5 | F1 marks live in saved state (design section 5): they survive rotation, backgrounding and a process killed in the background, but not removing the app from Recents, a force-stop or a reboot. `docs/DECISIONS.md` says "leaving the app does not clear it". | Saved state, as the design specifies (no stored data). The alternative, keeping the batch in `AppPreferences`, would survive everything but is new stored state. | **Decided (owner, 2026-11-30): saved state.** The mark is only a short-term aid; losing it after removal from Recents, a force-stop or a reboot is fine. |

### 10.2 Risks

- **R1 Robolectric is not the phone.** Robolectric renders with its own font and without system bars or the real gesture navigation; the phone test (section 8) covers the font, the insets, real gestures and real photos.
- **R2 Material 3 defaults differ from the design.** `AlertDialog` wraps its buttons with confirm below Cancel, which contradicts "confirm on top, Cancel at the bottom"; dialogs therefore use a custom `Dialog` layout. `ModalBottomSheet`'s "cannot be dismissed" needs `confirmValueChange`, the back-press property and a `BackHandler` together; interaction tests cover each way out.
- **R3 Large test churn.** Most UI tests change; a removed assertion could weaken coverage. The code review checks that every behaviour an old test proved is still proved, and test tags of surviving elements keep their names.
- **R4 F1 marks after the task is removed** (O5): accepted by the owner; the mark is a short-term aid.
- **R5 F4 touches export/restore code.** The change is a read-only count in `check()`; all archive tests stay unchanged and green, and part 4 runs at opus xhigh.
- **R6 Pager peeks and zoom.** Showing neighbour edges narrows each page; the zoomed page stays clipped to its own bounds, and the swipe-only-at-1× rule is unchanged (`ZoomablePage` reused).
- **R7 Grouping follows the current time zone.** Month headers and day stubs come from `captured_at` in the phone's current zone, as dates are shown today; after travelling, a receipt near midnight can move to the neighbouring day.
- **R8 Dimmed images in dark mode** apply to the viewer too, as designed (about 90 % brightness); zoomed text is slightly darker.
- **R10 Notes from the plan's final review for the implementer:** the trash row's `onRestored(uuid)` runs inside the application-scope block on `Dispatchers.IO` and must switch to the main thread before writing the `SavedStateHandle` (F1's main-thread rule); `invisibleToUser` is deprecated, so the job surface hides the content beneath with `hideFromAccessibility()` or `clearAndSetSemantics {}`.
- **R9 Fonts without a 500 weight** fall back to the nearest weight on some phones; the design limited itself to 400/500/700 for this reason.

---

## 11. Doc updates in the step's PR (approving this plan approves exactly these)

- `docs/ROADMAP.md`: tick ④b (last commit) with short notes of what this plan settled as implemented. No notes are added to later steps: how their content fits the row is theirs to decide.
- `docs/DECISIONS.md`, "Receipt screen and navigation": the Backup panel is a sheet of the list and the job surface an overlay above the back stack driven by the job's state (no new navigation key); the note editor is a full-screen layer of the receipt screen with its state in that screen's saved state; F1's marks, F2's original text, F3's problems and the strip's flag are UI state only (no database, archive or preference). Under "Roadmap": the theme rules (fixed tokens of section 2.6, no `FontFamily`, weights 400/500/700, `ThemeTokensTest` guards them).
- `CLAUDE.md`: the status line (by the coordinator, as for every step). No other CLAUDE.md change.
- `docs/IDEAS.md`: no change.
