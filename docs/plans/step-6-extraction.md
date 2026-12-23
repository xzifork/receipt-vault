Draft — not approved

# Step ⑥ — Merchant / date / total extraction + manual correction

Points marked **(open)** are questions for the owner; the text follows the recommended answer. Points marked **(default)** hold unless the owner objects.

## What changes for the owner

- **Found values**: once a receipt's pages are read, the app finds merchant, date and total by rules, on the phone. A value the rules are not sure of stays empty. The merchant keeps the capitals of the paper, because changing them would spoil names such as IKEA. Totals have no currency sign **(default)**.
- **Corrections**: each value can be corrected, typed in or emptied, also when reading failed. A correction always wins and is never overwritten. In the trash the values are read only, like the note.
- **Where they show**: the list and the trash show merchant and total instead of the time **(default)**; the page count shows only for two or more pages. The times stay in the receipt's details.
- **A date like 03/04** **(default)** is read as whichever date is closer to the day of the scan or photo and not after it; when both are equally close, in the phone's day/month order.
- **List order** **(open)**:
  - Months and days follow the receipt's date, newest first. A receipt without a date stays at the day of its scan or photo, as today, with the day in grey and "No date".
  - The receipts of the latest save, or one just restored, stand on top under "Last added", each with its own date, until the next save or until the app is closed. So a receipt just saved does not jump away when its date is found, and opening one does not move the others. The "New" tag still goes away on opening.
  - After a date is corrected, the list shows the receipt at its new place.
  - During the one-time reading after the update, only receipts whose date differs from the day of the scan or photo move; what is on screen stays in place.
- **Design** **(open)**: concepts in `docs/plans/step-6-extraction/`, light and dark; list and receipt screen can be combined across them.
  - **A, recommended**: a compact list (about nine receipts on a screen); merchant, total and date below the image; "Edit" replaces "Edit note" and opens all values and the note together, with the receipt above. The note takes one tap more than today.
  - **B, tap a value**: larger thumbnails with the total below the merchant; three labelled lines on the receipt screen, each edited on its own. The lines always take space from the image.
  - **C, values on top**: larger thumbnails; the values stand above the image and open a form with only a small picture of the receipt.
- **Editor (A)**:
  - It opens with the keyboard closed and no field selected. The image fills the width, scrolls, zooms, and its pages can be swiped, so a long receipt is readable. (The receipt screen still fits the whole page.)
  - The date is picked in a calendar that takes the keyboard's place, so the receipt stays visible. ✕ empties it; days after today cannot be picked.
  - The total takes a point or a comma; ± makes it a refund. An amount that cannot be read is marked "Enter an amount like 42.85." and nothing is saved until it is fixed.
  - A long note grows to five lines, then scrolls inside its field.
  - "Discard changes?" says "Your edits will be lost."; a failed save says "Couldn't save the changes." and keeps what was typed.
  - At 200 % font size date and total stack and the form scrolls. The total is never cut, here or in the list.
- **Receipts without text**: any value, found or typed, is shown, and a missing one reads "No merchant", "No date" or "No total" in grey. Only a receipt with no value at all shows a status instead:

  | Case | List and trash | Receipt screen |
  |---|---|---|
  | Being read, or next in the queue | "Reading…" | "Reading…" |
  | The model is not on the phone yet | "Not read yet" | "Not read yet. Google Play services downloads text recognition once, which needs internet." |
  | Reading stopped until the app starts again | "Not read yet" | "Not read yet. It is read the next time the app starts." |
  | Google Play services too old | "Not read yet" | "Update Google Play services to read receipts." |
  | Standard build, no Google Play services **(open)** | "Needs Google Play services" | "This version needs Google Play services to read receipts. Install the version without them; don't uninstall this one." and "Open download page" (in the browser) |
  | Reading failed | ⚠ "Couldn't read" | "Couldn't read this receipt." and "Read again" |
  | The image is missing or broken | ⚠ "Couldn't read" | "This receipt's image can't be read." |

  - When only some pages failed, the receipt screen shows the values and "Page 2 couldn't be read." with "Read again".
  - A failure message stays until merchant, date and total are all there, found or typed. In the trash it has no button.
  - "Read again" is offered only after a failure, not on every receipt **(default)**: the same image normally gives the same text, and better rules reach old receipts by themselves.

## Data safety

This step changes stored data (schema and export file), so it counts as data safety.

- **Schema 4, migration 3 → 4** **(open)**; schema 3 stays frozen. (The alternative, changing schema 3 in place, leaves the debug app on the owner's phone on the database-error screen until it is uninstalled.) Only `ADD COLUMN`s on `receipts`: `extracted_merchant`, `extracted_date`, `extracted_total`, `manual_merchant`, `manual_date`, `manual_total` (`TEXT`, NULL) and `extraction_version INTEGER NOT NULL DEFAULT 0`. Dates are stored as `2026-11-28`, totals as `42.85` or `-42.85`. In a `manual_` column NULL means "not corrected" and an empty text "emptied by the user".
- **Extraction and corrections never write the same column.** Extraction writes only `extracted_*` and `extraction_version`, never `updated_at`. A correction writes, in one statement with `updated_at` and only outside the trash, the fields that differ from what the editor showed when it opened, so a field the user did not touch is never stored, also when reading finishes meanwhile.
- **No receipt is left unextracted**: storing a page's result, read or failed, sets its receipt's `extraction_version` to 0 in the same transaction. Extraction takes every receipt without pending pages whose version is older than the app's rules, after each page result and at the end of every run, also when the run had no page to read or stopped early. Better rules in a later version thus reach old receipts without reading images again.
- Extraction runs in the recognition worker and checks before every write that the database is READY (rules 6 and 10). A failure in it leaves the values empty and affects nothing else (rule 18).
- **"Read again"** sets a failed page to `'pending'` with one attempt left, so a page that crashes the app does so at most once per tap. A page whose image is missing or cannot be decoded gets the new `ocr_status` value `'unreadable'` (no schema change) and is not read again.
- **Export** **(open)**: corrections are exported; found values and page text are not (they are made again from the images). New `format_version` 2 with `manual_merchant`, `manual_date` and `manual_total` per receipt. Version 1 files are still imported. The released 0.1.0 refuses a version 2 file ("It was made by a newer version…") and changes nothing.
  - A correction is checked and brought into its stored form when it is saved, so it can never cause a receipt to be left out of an export or a file to be refused.
  - Import stays add-only (rule 12): a receipt already on the phone takes no corrections from the file.
- The README in the export file and the first paragraph of `README.md` are updated.

## Tests

- **Real samples** **(open)**: the first commit, before any schema change, adds "Copy text" to the debug app only, in the list's ⋮ menu.
  - Word positions are not stored, so it runs recognition again on pages already read, newest first, through the same lock, timeout and export/import check. It starts only on a tap, so a crash cannot repeat at every start, and it writes nothing to disk or the database.
  - It copies words and positions of as many receipts as fit in 200,000 characters and says how many (Android's limit for one transfer is 1 MB, shared with everything else in progress). The owner pastes them into the chat.
  - The repository is public: before anything is committed, every merchant, address, name, number, item, date and amount is replaced by an invented one of the same shape and position. The samples go to `app/src/test/resources/receipts/`, each with its expected values, and all must pass after every change of the rules or of the line reconstruction.
- **Public receipts**: the rules are also run on the English receipts of the public SROIE data set (624 were usable), and the PR reports right / wrong / empty for merchant, date and total. Nothing of the data set is committed. A first run with step ⑤'s line reconstruction showed that its stored text is sufficient:
  - The right total ends a row labelled as a total in 87 %. Rows with three or more parts (tax tables) are the limit that matters, so the rules look at every amount in a row.
  - The merchant is in the first three rows in 97 %, but is the tallest line in only 39 %, so no word sizes are stored.
- Rules (JUnit): total against subtotal, tax, savings, cash and change; label and amount on separate rows; refunds; decimal comma; several pages; a merchant below a logo or an address; date formats, two-digit years, ambiguous, impossible and future dates; nothing found.
- Migrations 3 → 4, 2 → 4 and 1 → 4: every row and value kept, `deleted_at` NULL included; `SchemaIdentityHashTest` (4); `ArchiveColumnCoverageTest`.
- Extraction: never changes a correction; interrupted and finished later; "Read again" while an extraction runs; runs without a pending page, without the model and after the recognizer failed; new rules reach old receipts; database not READY → no write.
- Editor: reading finishes while it is open; untouched, changed and emptied fields; invalid amounts; typed text survives rotation and a killed process.
- Export and import: corrections survive the round trip, emptied ones too; version 1 fixture and a new version 2 fixture; version 3 refused; an invalid correction in a file is refused before anything is added.
- List: order and months with and without a date, "Last added", after a correction, on a time-zone change.
- Every case of the table; "Copy text" is not in the release builds.
- Screenshots, light and dark: list, trash, receipt and editor in every state, a long receipt, and 200 % font size.

## Manual test on device

In the debug app "Receipt Vault Debug" (standard build):

1. Install this PR's build over the previous one and open it: the list and the trash still hold the receipts, and an image opens.
2. Scan three paper receipts from different shops: each shows merchant, date and total. Correct a wrong or empty value, and report which value it was and what the paper says.
3. While correcting, the receipt stays readable above the keyboard and the calendar.
