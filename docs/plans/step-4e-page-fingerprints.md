Draft — not approved

# Step ④e: Page fingerprints (minimal plan)

Roadmap: `docs/ROADMAP.md`, step ④e. This version replaces the earlier long draft (owner decision, 2026-12-04: keep it minimal; rare edge cases are settled here with the simplest behaviour that cannot lose data).
Implementation subagent: opus, xhigh (schema migration and backup format). Review subagent: opus, high. UX review subagent: opus, high.

## 1. What changes for the owner

- Nothing to do. The first start after the update records a fingerprint (SHA-256) for every existing page in the background.
- A receipt with a damaged page (its file no longer has the bytes it was saved with) shows a red "Damaged" tag in the home list and the trash, and the receipt screen's page pill reads "2 / 3 · Damaged" on that page.
- A backup still contains a damaged page as it is; the backup's result shows a red "Pages damaged" row.
- Restore repairs a page only with a copy that has exactly the bytes the page was saved with.
- No new explanatory or reassurance lines, and no text says a page can be repaired (owner decision).

## 2. Schema and migration (v2 → v3)

- `ReceiptPageEntity` gets `@ColumnInfo(name = "sha256") val sha256: String?` (64 lowercase hex digits, or NULL = no fingerprint yet).
- `MIGRATION_2_3`: `ALTER TABLE receipt_pages ADD COLUMN sha256 TEXT`; `VERSION = 3`; `MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3)`. No `fallbackToDestructiveMigration`, no auto-migration.
- ③c's pre-upgrade safety copy is reused unchanged (it runs because the file is at v2; the copy is labelled `v2-to-v3`).
- `app/schemas/.../3.json` is committed; `SchemaIdentityHashTest` pins v3, and the v1 and v2 pins stay.
- As ③c did for v1, a real v2 file made by `main`'s code is committed as `app/src/test/resources/databases/v2-from-main.db` (synthetic content only: several receipts, one with a note, one in the trash, one with several pages).
- New DAO queries only (no further schema change): the pages without a fingerprint; `UPDATE receipt_pages SET sha256 = :sha WHERE id = :id AND sha256 IS NULL`; one receipt's pages; `insertReceiptWithPages` takes each page's file name with its fingerprint.

## 3. Save and fill-in

- Scan and import: `copyAndSync` hashes the bytes while it copies them (a `DigestOutputStream` around the staged file), so the fingerprint is the hash of exactly the bytes written. The insert stores it with the page row. Nothing else in the save changes; hashing cannot fail on its own, so hard constraint 3 is untouched.
- Pages added by a restore take the backup's recorded value (section 5).
- Pages saved before the upgrade (owner's Q3 (i)): the start-up work fills each NULL fingerprint once, from the file as it is found, so a page already damaged before the upgrade is recorded as it is.
  - It runs after the status is READY, after finishing interrupted deletes and the purge. It also runs in the start that needed the safety copy (which skips the two delete steps), because it deletes nothing and only fills NULL columns.
  - One page at a time, under `storageMutex` (hash, then the conditional `UPDATE … AND sha256 IS NULL`), so it never races a restore's repair or a permanent delete; a save's commit waits at most one page.
  - A page whose file is missing, empty or unreadable stays NULL and is tried again at the next start. Nothing waits for the fill-in; a failure is logged only.
  - Each page re-checks `isDatabaseFailed()` under the lock before its `UPDATE`; once the database is FAILED the fill-in stops, as `finishPendingDeletesLocked` does.
- A page that is still NULL follows ④'s current rules everywhere (export, restore, display shows no tag).

## 4. Export and backup format 2

- `ArchiveExporter.preRead` already computes each page's SHA-256 on its first read. A page is **damaged** when its stored fingerprint is not NULL and differs from that hash. It is still exported as it is (left out only for ④'s reasons: missing, empty, unreadable, invalid name) and counted in a new `ExportResult.Saved.damagedPages`.
- Format 2 adds one key to each page object in `receipts.json`: `"saved_sha256"`, always present, the stored fingerprint or null. `"sha256"` keeps its v1 meaning (the hash of the bytes in this ZIP file), so a page is marked damaged when `"saved_sha256"` is not null and differs from `"sha256"`. Manifest and layout are unchanged apart from `format_version: 2`. The v2 reader accepts `"saved_sha256"` only as null or 64 lowercase hex digits (`ArchiveFormat.isSha256Hex`, as for `"sha256"`).
- `ArchiveFormat.CURRENT_VERSION = 2`; the writer writes only 2. `ArchiveJson`'s current receipts reader becomes the frozen v1 reader (unchanged code), and a v2 reader accepts the one extra key; restore picks the reader by the manifest's `format_version`. `ArchivePage` gets `savedSha256: String?` (always null from v1).
- `COLUMN_MAPPING` gets `"receipt_pages.sha256" to "\"saved_sha256\" (null when the phone had none)"`, so `ArchiveColumnCoverageTest` passes.
- The export result (`exportSavedLines`) gets one red count row, **"Pages damaged"** (`stat_pages_damaged`, `warning = true`), right after "Pages", shown only when non-zero like the other count rows. No explanatory line.
- `app/src/main/assets/archive/README.txt`: "Current format_version: 2", the `"saved_sha256"` field in section 3, the restore rule in section 7, and version 2 in section 9's history.

## 5. Restore

- Receipt not on the phone (added): staging checks each page's size and `"sha256"` as today. Each page's fingerprint is the backup's `"saved_sha256"` when not null, otherwise its `"sha256"` (always so for v1). A copy marked damaged therefore stays marked damaged on the new phone.
- **Format check rule (one line):** a page marked damaged in the backup skips only the "format matches its extension" check (its size and SHA-256 are still checked), so a damaged page never stops the receipt's other pages from being restored.
- Receipt already on the phone, page with a fingerprint F:
  - the page needs repair when its file is missing or its SHA-256 differs from F (not from the backup's hash);
  - it is repaired only with a backup copy whose `"sha256"` equals F (checked again when staged, as today); this closes ④'s residual repair risk;
  - when the backup has no such copy, the page is left as it is and nothing is counted (it keeps showing "Damaged").
- Page with a NULL fingerprint: ④'s rule unchanged (repair when missing or different from the backup's `"sha256"`); its fingerprint stays NULL and the next start's fill-in records it.
- A copy marked damaged is never used to repair or fill any page on the phone, whether the page has a fingerprint or not. ④'s question and result texts are unchanged.
- Two hashes stay separate: `RestoredReceipt.pageSha256` remains the backup's `"sha256"` (the staged bytes), which ④'s leftover rule compares; the fingerprint is a separate field. `repairLocked` takes F from the row it reads under the lock, not from phase A's snapshot.
- After a receipt's pages are repaired, its entries in the display check (section 6) are cleared, so it is checked again the next time its row appears.

## 6. Display

- `PageChecks` (in `AppContainer`, in memory only, one per process): when a receipt's row appears in the home list or the trash, the row asks for a check of that receipt once per app run. Checks run one at a time on a background dispatcher, each receipt under `storageMutex`, only while the status is READY. A page counts as damaged when it has a fingerprint and its file is missing, unreadable or hashes differently. The result is a `StateFlow` of known-damaged page row ids by receipt id; nothing is stored.
- Home list row: a red "Damaged" tag (`damaged_mark`) right after the time, the same shape, style and padding as "New", in `colors.red` on `colors.onRed` (contrast about 6.5:1 light, 7.5:1 dark; an owner exception to ④b's "red only for what cannot be undone"). The row's red marking is the tag only; the "New" wash and bar stay as they are.
- When "New" and "Damaged" do not both fit on the time's line (for example at a very large font), only "Damaged" is shown (a small layout that drops "New" when the line overflows).
- Trash row: the same tag right after the "time, N pages" line's text.
- Receipt screen: the pill reads "2 / 3 · Damaged" (`detail_page_pill_damaged`) while the current page is damaged. A one-page receipt still has no pill, except when its page is damaged: then a pill reading "Damaged" appears and the page gets the same bottom room as a receipt with several pages.
- TalkBack: list and trash rows end with ", damaged" (`home_row_description_damaged`, the same for trash rows; after ", new" when both apply). The pill reads "Page 2 of 3, damaged"; the one-page pill reads "Damaged". The page itself keeps "Page 2 of 3".
- Composables stay stateless: rows get `isDamaged` and an `onShown` callback; the ViewModels combine their lists with `PageChecks`.

## 7. Tests

- Unit (Robolectric): save stores the hash of the stored bytes (scan and import); the fill-in fills NULL pages from the file as found, leaves missing or unreadable ones NULL and fills them on a later run, never overwrites a fingerprint, and also runs in a start that needed a safety copy; `PageChecks` marks a page with one flipped byte or a missing file, ignores NULL pages, checks once per process, and clears after a repair.
- Migration: v2 → v3 with `MigrationTestHelper`: every row and every column of both tables survives with its value, every `sha256` is NULL, and `deleted_at` is unchanged for every row, NULL included; the committed `v2-from-main.db` is upgraded with every value after its safety copy; every exported version (1 and 2) migrates to 3; identity hashes pinned for 1, 2 and 3.
- Archive: the round-trip test covers fingerprints (a damaged page, a NULL page, a trashed receipt); a new committed `format-v2.zip` fixture (one damaged page whose header no longer matches its extension, one NULL page) restored with every value by `ArchiveFormatV2FixtureTest`; `ArchiveFormatV1FixtureTest` unchanged and passing; repair tests: no repair from a copy that differs from F, repair from one that equals F, NULL pages keep ④'s rule, a v1 backup that recorded damaged bytes never puts them back; `ArchiveColumnCoverageTest` and `ArchiveReadmeTest` updated.
- Screenshots (light, dark and large font): home row with "Damaged", with "New" and "Damaged", and at large font with only "Damaged"; trash row with "Damaged"; receipt screen pill "2 / 3 · Damaged" and the one-page "Damaged" pill; export result with "Pages damaged". Every new screenshot is opened and checked.

## 8. Manual test on device

1. Before updating, with the installed build: Backup, Back up. Keep this file (the "pre-update backup"). Note the number of receipts in the list and in the trash.
2. Install the new APK over the existing app and open it. The list and the trash show the same numbers; open a receipt with several pages and a note: all pages and the note are there.
3. Move a receipt from before the update to the trash, then open the trash and Restore it.
4. Backup, Back up to a new file. The result has no "Pages damaged" row, and its receipts and pages match the list and the trash. Then delete that new file.
5. Backup, Restore, pick the pre-update backup and confirm. The result shows "Added 0" and no red rows.
6. Scroll the list quickly from top to bottom and back. It does not stutter.

## 9. Risks

- A page damaged before the upgrade is recorded as damaged-as-found: it is never marked, and a restore no longer repairs it from an older backup (main repairs it today) (owner's Q3 (i), accepted).
- The first start after the update hashes every page once in the background; on a large vault this takes seconds and delays nothing.
- The display check reads whole page files; it runs one receipt at a time off the main thread, so scrolling must stay smooth (manual step 6).
- A backup restored on a phone with an app older than this step is refused as "made by a newer version" (format 2), as designed in ④.
- Hashing under `storageMutex` can delay a save's commit by one page or one receipt check; this is short and nothing is lost.

## 10. Doc updates in the PR

- `docs/ROADMAP.md` ④e: one line for the display check (the red "Damaged" tag in the list and trash, and the page pill), then ticked as the last commit.
- `app/src/main/assets/archive/README.txt` as in section 4.
- `CLAUDE.md` Key facts: "Backup archive | `format_version` 2", and the status line when ticking.
- `docs/DECISIONS.md`, decisions only (no edge-case rules, per the 2026-12-04 rule): Database (schema v3 adds the nullable `receipt_pages.sha256`; existing pages are fingerprinted as found, owner's Q3 (i)); Backup archive (format 2 with `"saved_sha256"`; repair only to the stored fingerprint; the "Known gap" line marked closed by ④e); Receipt screen and navigation (the red "Damaged" tag, an owner exception to "red only for what cannot be undone").
