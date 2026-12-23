Draft — not approved

# Step ⑥ — Merchant / date / total extraction + manual correction

Points marked **(open)** are questions for the owner; the text follows the recommended answer. Points marked **(default)** hold unless the owner objects. Numbers in brackets are the drawings in `docs/plans/step-6-extraction/`, light and dark **(open)**.

## What changes for the owner

- **Found values**: once a receipt's pages are read, the app finds merchant, date and total by rules, on the phone. A value they are not sure of stays empty. The merchant keeps the capitals of the paper.
- **Corrections**: each value can be corrected, typed in or emptied, also when reading failed. A correction is never overwritten, and an emptied value counts as typed.
- **Currency**: every total shows its sign in front: the one read from the receipt, else that of the phone's region **(default)**. A receipt keeps the region's sign it first got, also when the phone's region changes later **(default)**. A sign the user picks is a correction.
- **A date like 03/04** **(default)** is read as whichever date is closer to the day of the scan or photo and not after it. If neither fits, the date stays empty.
- **List (1, 14)**: rows of 76 dp, so eight whole receipts instead of five; merchant and total on one line, no time **(default)**, "2 pages" under the total. The day column shows only a date found or typed: it is empty until the receipt was read, then "– No date", and the row says "Added Tue, Nov 17".
- **Order** **(open)**: by the receipt's date, newest first; a receipt without a date stands at the day it was added.
  - "Last added" on top holds the latest save, in its saved order and not repeated below, until the next save or until the app is opened on a later day. A receipt restored from the trash goes to its own place with its "New" tag.
  - After a date is corrected, the list shows the receipt at its new place; in "Last added" it stays where it is.
  - During the one-time reading after the update, receipts move to their dates as they are read. When the topmost visible one moves, the list does not follow it.
- **Receipt (2, 3, 13, 17, 22)**: a low panel below the image, the note on one line; a tap on the panel shows the whole note and the times. "Edit" opens the first missing value, else Total; "Add note" opens the note. A page too long for the screen opens at full width and scrolls.
- **Editor (4–7, 9, 15, 16, 18–20)**: the receipt stays in view above one field at a time, with the tabs Merchant, Total, Date and Note. It replaces the note editor.
  - **Buttons**: up to three likely values, the found one included. The one in the field is marked; the buttons never move. An ambiguous date gives both readings.
  - **Image**: opens near the row the value was read from; otherwise on the first page, at its end for the total and at its top for the rest.
  - **Total**: opens with the amount selected, so typing replaces it. The sign's menu (18) also holds the receipt's and the region's own sign. "Refund" and the minus key are the same switch.
  - **Date**: a calendar in the keyboard's place. It opens at the month the receipt was added when there is no date; days after today cannot be picked.
  - **Keyboard key**: next while a later value is missing, else Save; a new line in the note. ⊗ empties the field.
  - **Messages**: "Enter an amount like 1234.50." under the red field, on whose tab Save lands; "Couldn't save. Try again." keeps everything typed; "Discard changes?" / "Your edits will be lost."
- **Trash (11, 21, 23)**: the same rows; values are read only, without "Edit", "Add note" or "Read again".
- **200 % font size (14–16, 22, 23)**: the total stands under the merchant and is never cut.
- **States (8, 10, 12, 12b)**: the list shows one only while merchant, date and total are all empty, the receipt while one of them is neither found nor typed.

  | Case | Shown | Receipt adds |
  |---|---|---|
  | Being read, or next in the queue | "Reading…" | |
  | Text recognition not on the phone | "Not read yet" | "Reading receipts needs internet once." |
  | Google Play services too old | "Not read yet" | "Update Google Play services." |
  | Reading stopped | "Not read yet" | "Close and reopen the app to have it read." |
  | No Google Play services, standard build **(open)** | "Needs Google Play services" | the other version, the warning not to uninstall, "Open download page" (12) |
  | Read, but no value found (faded paper) | "Couldn't be read" | |
  | Reading failed | "Couldn't be read", or "Page 2 couldn't be read" (receipt only) | "Read again"; after another failure hidden until the app restarts |
  | Image missing or broken | "No image"; in the list in the merchant's place, because the smaller thumbnail has no room for it | |

  - A strip on the list appears only when text recognition is missing (10) or Google Play services are too old (12b, "Update").
  - So that these texts hold, a reading run also starts whenever the app comes back to the screen, not only at its start.

## Data safety

- **Schema 4, migration 3 → 4** **(open)**; schema 3 stays frozen (changing it would force an uninstall of the debug app on the owner's phone). Only `ADD COLUMN`s on `receipts`: `extracted_` and `manual_` `merchant`, `date`, `total` and `currency`, `assumed_currency` (all `TEXT`, NULL), and `extraction_version INTEGER NOT NULL DEFAULT 0`. In a `manual_` column NULL means "not corrected" and an empty text "emptied by the user".
- **Stored forms**: a date is `2026-11-28`. A total is a whole number or has exactly two decimals (`1200`, `-42.85`), at most 999999999.99, without thousands separators. "1,234" can mean two amounts, so it counts as one that cannot be read, in the rules and in the editor. A currency is the sign itself (`$`, `CHF`), at most 8 characters, no digits or spaces.
- **Amount and sign are one value**: a correction of either stores both, so a later rule can never put another sign on a typed amount.
- **`assumed_currency`** gets the sign of the phone's region when the rules first run on a receipt and find no sign; it is written only while NULL.
- **Extraction and corrections never write the same column.** Extraction writes only `extracted_*`, `assumed_currency` and `extraction_version`, never `updated_at`. A correction writes, in one statement with `updated_at` and only outside the trash, the values that differ from what the editor showed when it opened, so an untouched value is never stored, also when reading finishes meanwhile.
- **No receipt is left unextracted**: storing a page's result sets its receipt's `extraction_version` to 0 in the same transaction. Extraction takes every receipt without pending pages whose version is older than the app's rules, after each page result and at the end of every run, also when the run had no page to read or stopped early. When the rules fail on a receipt, the version is stored all the same, so it is tried again only when the rules change or a page is read again.
- Extraction runs in the recognition worker and writes only while the database is READY (rules 6 and 10); its failure affects nothing else (rule 18).
- **"Read again"** sets a failed page to `'pending'` with one attempt left, so a page that crashes the app does so at most once per tap. The rules then run on all pages again: found values may change, corrections never. A page whose file is missing, or whose header is read but whose image cannot be decoded, gets the new `ocr_status` value `'unreadable'` (no schema change) and is not offered again. Other failures are retried as today.
- **Export** **(open)**: what cannot be made again from the images is exported: the corrections and `assumed_currency`; found values and page text are not. This is `format_version` 2. Version 1 files are still imported. The released 0.1.0 refuses a version 2 file ("It was made by a newer version…") and changes nothing.
  - Saving and importing check the same stored forms, so a correction can never block an export or a file. "No day after today" is a rule of the editor only.
  - Import stays add-only (rule 12): a receipt already on the phone takes nothing from the file.
- "Last added" is UI state, kept beside the "New" marks in the list's saved state (the receipts in order, and the day of the save), never in the database or an export. Removing the app from Recents ends it too, as it does the marks.
- Docs: the README in the export file and `README.md` are updated; the schema 3 line in `docs/DECISIONS.md` is rewritten, and the entries this step settles leave `docs/IDEAS.md` (re-reading any receipt and the default currency symbol stay there).

## Tests

- **Real samples** **(open)**: the first commit, before any schema change, adds "Copy text" to the debug app's ⋮ menu (code in `src/debug`).
  - It copies words and whole-number positions of the 10 newest read receipts, trash excluded; the owner pastes them into the chat. Positions are not stored, so it reads the pages again, through a new entry point in `PageRecognition` with the same lock, timeout and export/import check. It writes nothing, and only a tap starts it.
  - The repository is public: before anything is committed, every merchant, address, name, number, item, date and amount is replaced by an invented one of the same shape and position. The samples go to `app/src/test/resources/receipts/` with their expected values; all must pass after every change of the rules or of the line reconstruction.
- **Measured in the PR**, on these samples and the English receipts of the public SROIE data set (nothing of it is committed): right / wrong / empty for merchant, date and total; how often the right total is the first button and among the three; right / wrong / none for the sign.
- Rules (JUnit), for the values and the buttons (both come from the stored `ocr_text`): total against subtotal, tax, cash and change; tax tables; refunds; decimal comma, "1,234", no decimals; signs, codes such as "EUR", none; several pages; a merchant below a logo or an address; date formats, 03/04, impossible and future dates; nothing found.
- Migrations 3 → 4, 2 → 4 and 1 → 4: every row and value kept, `deleted_at` NULL included; `SchemaIdentityHashTest` (4); `ArchiveColumnCoverageTest`.
- Extraction: never changes a correction; interrupted; rules that fail; "Read again" meanwhile; runs without a pending page, without the model and after the recognizer failed; new rules reach old receipts; the phone's region changes; database not READY → no write.
- "Read again" after a missing file, an undecodable image, an unreadable header, too little memory, attempts used up, and a second failure.
- Editor: reading finishes while it is open; untouched, changed and emptied values; only the sign changed; invalid amounts; buttons, refund and keyboard key; typed text survives rotation and a killed process.
- Export and import: corrections and signs survive the round trip, emptied values, a date after today and another region included; version 1 fixture and a new version 2 fixture; version 3 refused; an invalid correction in a file is refused before anything is added.
- List: order and months with and without a date; "Last added" after opening, correcting, restoring, the next save and the next day; the topmost visible receipt moves; a time-zone change.
- Every case of the table, and a run when the app comes back to the screen.
- Screenshots, light and dark: every drawn screen and state.

## Manual test on device

In the debug app "Receipt Vault Debug" (standard build):

1. Install this PR's build over the previous one and open it: the list and the trash still hold the receipts, and an image opens.
2. Scan three paper receipts from different shops: each shows merchant, date and total with its sign. Correct a wrong or empty value, and report which value it was and what the paper says.
3. While correcting, the receipt stays readable above the keyboard and the calendar.
