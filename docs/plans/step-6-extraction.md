Draft — not approved

# Step ⑥ — Merchant / date / total extraction + manual correction

Points marked **(open)** are questions for the owner; the text follows the recommended answer. Points marked **(default)** hold unless the owner objects.

## What changes for the owner

- **Found values**: once a receipt's pages are read, the app finds merchant, date and total by rules, on the phone. A value the rules are not sure of stays empty. The merchant keeps the capitals of the paper (IKEA stays IKEA). Totals have no currency sign **(default)**.
- **Corrections**: each value can be corrected, typed in or emptied, also when reading failed. A correction is never overwritten. In the trash the values are read only.
- **Where they show**: the list and the trash show merchant and total instead of the time **(default)**; the page count shows only for two or more pages. The times stay on the receipt screen.
- **A date like 03/04** **(default)** is read as whichever date is closer to the day of the scan or photo and not after it. If neither fits, the date stays empty.
- **List order** **(open)**:
  - Months and days follow the receipt's date, newest first. A receipt without a date stands at the day it was added, with that day in grey, because this is a receipt vault, not a photo gallery.
  - The receipts of the latest save stand on top under "Last added", in the order they were saved, and are not repeated under their month. The group stays until the next save or until the app is removed from Recents; opening a receipt removes only its "New" tag. A receipt restored from the trash goes to its own place, marked as today.
  - After a date is corrected, the list shows the receipt at its new place. A receipt under "Last added" stays there and only its date changes.
  - During the one-time reading after the update, receipts move to their dates as they are read. When the topmost visible one moves, the list does not follow it.
- **Design** **(open)**: concepts in `docs/plans/step-6-extraction/`, light and dark; list and receipt screen can be combined.
  - **A, recommended**: a compact list (about nine receipts on a screen); merchant, total and date below the image; "Edit" replaces "Edit note" and opens all values and the note together, with the receipt above.
  - **B, tap a value**: larger thumbnails with the total below the merchant; three labelled lines on the receipt screen, each edited on its own.
  - **C, values on top**: larger thumbnails; the values stand above the image and open a form with only a small picture of the receipt.
- **Editor (A)**:
  - It opens with the keyboard closed and no field selected. The image fills the width, scrolls, zooms, and its pages can be swiped, so a long receipt is readable.
  - The date is picked in a calendar that takes the keyboard's place. ✕ empties it; days after today cannot be picked.
  - The total takes a point or a comma; ± makes it a refund. An amount that cannot be read is marked "Enter an amount like 42.85." and nothing is saved until it is fixed.
  - "Discard changes?" says "Your edits will be lost."; a failed save says "Couldn't save the changes." and keeps what was typed.
  - At 200 % font size date and total stack and the form scrolls. The total is never cut, here or in the list. A long note scrolls inside its field.
- **Receipts without values**: any value, found or typed, is shown, and a missing one reads "No merchant", "No date" or "No total" in grey, also when all three are missing after a successful reading. A receipt that has no value and was not read shows a status in the merchant's place; "No date" may stand below it:

  | Case | List and trash | Receipt screen |
  |---|---|---|
  | Being read, or next in the queue | "Reading…" | "Reading…" |
  | The model is not on the phone yet | "Not read yet" | "Not read yet. Google Play services downloads text recognition once, which needs internet." |
  | Reading stopped | "Not read yet" | "Not read yet. The app tries again the next time it starts." |
  | Google Play services too old | "Not read yet" | "Update Google Play services to read receipts." |
  | Standard build, no Google Play services **(open)** | "Needs Google Play services" | "This version needs Google Play services to read receipts. Install the version without them; don't uninstall this one." and "Open download page" (in the browser) |
  | Reading failed | ⚠ "Couldn't read" | "Couldn't read this receipt." and "Read again" |
  | The image is missing or broken | ⚠ "Couldn't read" | "This receipt's image can't be read." |

  - When only some pages failed, the receipt screen shows the values and "Page 2 couldn't be read." with "Read again".
  - A failure message stays until merchant, date and total are all there. In the trash it has no button.
  - "Read again" is offered only after a failure **(default)**: the same image normally gives the same text, and better rules reach old receipts by themselves.

## Data safety

- **Schema 4, migration 3 → 4** **(open)**; schema 3 stays frozen. (Changing schema 3 in place would force an uninstall of the debug app on the owner's phone.) Only `ADD COLUMN`s on `receipts`: `extracted_` and `manual_` `merchant`, `date` and `total` (`TEXT`, NULL), and `extraction_version INTEGER NOT NULL DEFAULT 0`. In a `manual_` column NULL means "not corrected" and an empty text "emptied by the user".
- **Stored forms**: a date is `2026-11-28`. A total is a whole number or has exactly two decimals (`1200`, `42.85`, `-42.85`), at most 999999999.99, without thousands separators. "1,234" can mean two amounts, so it counts as one that cannot be read, in the rules and in the editor.
- **Extraction and corrections never write the same column.** Extraction writes only `extracted_*` and `extraction_version`, never `updated_at`. A correction writes, in one statement with `updated_at` and only outside the trash, the fields that differ from what the editor showed when it opened, so an untouched field is never stored, also when reading finishes meanwhile.
- **No receipt is left unextracted**: storing a page's result sets its receipt's `extraction_version` to 0 in the same transaction. Extraction takes every receipt without pending pages whose version is older than the app's rules, after each page result and at the end of every run, also when the run had no page to read or stopped early. When the rules fail on a receipt, its values stay empty and the version is stored all the same, so it is tried again only when the rules change or a page is read again.
- Extraction runs in the recognition worker and writes only while the database is READY (rules 6 and 10); its failure affects nothing else (rule 18).
- **"Read again"** sets a failed page to `'pending'` with one attempt left, so a page that crashes the app does so at most once per tap. A page whose file is missing, or whose header is read but whose image cannot be decoded, gets the new `ocr_status` value `'unreadable'` (no schema change) and is not offered again. A page that used up its attempts stays `'failed'`; too little memory and an unreadable header are retried as today.
- **Export** **(open)**: corrections are exported; found values and page text are not. New `format_version` 2 with the three `manual_` values per receipt. Version 1 files are still imported. The released 0.1.0 refuses a version 2 file ("It was made by a newer version…") and changes nothing.
  - Saving and importing check the same stored forms, so a correction can never block an export or a file. "No day after today" is a rule of the editor only.
  - Import stays add-only (rule 12): a receipt already on the phone takes no corrections from the file.
- Docs: the README in the export file and `README.md` are updated; the schema 3 line in `docs/DECISIONS.md` is rewritten, and the entries this step settles leave `docs/IDEAS.md` (re-reading any receipt stays there).

## Tests

- **Real samples** **(open)**: the first commit, before any schema change, adds "Copy text" to the debug app's ⋮ menu (code in `src/debug`).
  - It copies words and whole-number positions of the 10 newest read receipts, trash excluded; the owner pastes them into the chat. Positions are not stored, so it reads the pages again, through a new entry point in `PageRecognition` with the same lock, timeout and export/import check. It writes nothing, and only a tap starts it, so a crash cannot repeat at every start.
  - The repository is public: before anything is committed, every merchant, address, name, number, item, date and amount is replaced by an invented one of the same shape and position. The samples go to `app/src/test/resources/receipts/` with their expected values, and all must pass after every change of the rules or of the line reconstruction.
- **Public receipts**: the PR reports right / wrong / empty for merchant, date and total on the English receipts of the public SROIE data set (624 were usable); nothing of it is committed. A first run showed that the text step ⑤ stores is sufficient: the right total ends a row labelled as a total in 87 %, and the merchant is in the first three rows in 97 %.
- Rules (JUnit): total against subtotal, tax, cash and change; tax tables; refunds; decimal comma, "1,234", no decimals; several pages; a merchant below a logo or an address; date formats, 03/04, impossible and future dates; nothing found.
- Migrations 3 → 4, 2 → 4 and 1 → 4: every row and value kept, `deleted_at` NULL included; `SchemaIdentityHashTest` (4); `ArchiveColumnCoverageTest`.
- Extraction: never changes a correction; interrupted; rules that fail; "Read again" meanwhile; runs without a pending page, without the model and after the recognizer failed; new rules reach old receipts; database not READY → no write.
- Page results and "Read again": missing file, undecodable image, unreadable header, too little memory, attempts used up.
- Editor: reading finishes while it is open; untouched, changed and emptied fields; invalid amounts; typed text survives rotation and a killed process.
- Export and import: corrections survive the round trip, emptied ones and a date after today too; version 1 fixture and a new version 2 fixture; version 3 refused; an invalid correction in a file is refused before anything is added.
- List: order and months with and without a date; "Last added" after opening, correcting, restoring and the next save; the topmost visible receipt moves; a time-zone change.
- Every case of the table, and a reading that found nothing.
- Screenshots, light and dark: every screen in every state, a long receipt, 200 % font size.

## Manual test on device

In the debug app "Receipt Vault Debug" (standard build):

1. Install this PR's build over the previous one and open it: the list and the trash still hold the receipts, and an image opens.
2. Scan three paper receipts from different shops: each shows merchant, date and total. Correct a wrong or empty value, and report which value it was and what the paper says.
3. While correcting, the receipt stays readable above the keyboard and the calendar.
