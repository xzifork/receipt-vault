Draft — not approved

# Step ⑥ — Merchant / date / total extraction + manual correction

Points marked **(open)** are questions for the owner; the text follows the recommended answer and changes with the decision.

## What changes for the owner

- After a receipt's pages are read, the app finds its merchant, date and total by rules, on the phone. A value the rules are not sure of stays empty rather than being guessed. Totals show as a number without a currency sign.
- The list and the trash show merchant and total instead of the time, and the receipt screen shows merchant, date and total. The times ("Scanned", "Photo taken", "Imported") stay in the receipt's details.
- Merchant, date and total can be corrected or typed in, also when the receipt could not be read. A correction always wins and the app never overwrites it; an emptied value stays empty. In the trash they are read only, like the note.
- **List order** **(open)**: months and days follow the receipt's date (corrected, else found), newest first; a receipt without a date counts as the day it was added. A receipt just saved is at the top and moves to its own date a moment later, once read. After the update the list reorders while the existing receipts are read once.
- A date such as 03/04 is read in the phone's own day/month order, or the other way round when that date is impossible or later than the day the receipt was added.
- **Receipts without text** (the wording may still change in the UX review):

  | Case | List | Receipt screen |
  |---|---|---|
  | Being read or in the queue | "Reading…" | "Reading…" |
  | The model is not downloaded yet | "Not read" | "Not read yet. Google Play services needs internet once to download text recognition." |
  | Reading failed | "Not read" | "Couldn't read this receipt." and "Read again" **(open)** |
  | Standard build, no Google Play services **(open)** | "Not read" | "Reading text needs Google Play services. Install the version without Google Play over this one." and a button that opens the releases page in the browser |
  | Read, but no merchant found | "No merchant" | the value is empty and can be added |

- **Design** **(open)**: three concepts in `docs/plans/step-6-extraction/`, light and dark, each with the list, a receipt, correcting the total, and a receipt that could not be read. List and receipt screen can be combined across concepts.
  - **A, one Edit**: merchant and total on one line; "Edit" replaces "Edit note" and opens merchant, date, total and note together, with the receipt still visible above. The note takes one tap more than today.
  - **B, tap a value**: three labelled lines on the receipt screen; tapping one edits only that one, with the most room for the receipt. The lines take space from the image all the time; several corrections mean several rounds.
  - **C, values on top**: a compact list (about ten receipts on a screen instead of six) with small thumbnails; the values stand above the image and open a form of their own, with only a small picture of the receipt while typing.

## Data safety

This step changes stored data (schema and export file), so it counts as data safety.

- **Schema 4 with a migration 3 → 4** **(open)**; schema 3 stays frozen. New columns on `receipts`, `ADD COLUMN` only: `extracted_merchant`, `extracted_date`, `extracted_total`, `manual_merchant`, `manual_date`, `manual_total` (all `TEXT`, NULL) and `extraction_version INTEGER NOT NULL DEFAULT 0`. Dates are stored as `2026-11-28`, totals as `42.85`. In a `manual_` column NULL means "not corrected" and an empty text means "emptied by the user".
- The migration also sets every page back to `'pending'` with no text and 0 attempts. Only the debug app has pages read so far (0.1.0 has schema 2), and the rows may be rebuilt differently after tuning. No other value of any row changes. The safety copy (rule 9) runs as before.
- **Extraction and corrections never write the same column.** Extraction writes only `extracted_*` and `extraction_version`, never `updated_at`. A correction writes only the values the user changed, with `updated_at`, in one statement, and only outside the trash.
- **Extraction runs in the recognition worker**, under the same checks (database READY before every write, rules 6 and 10), for every receipt whose pages are all read or failed and whose `extraction_version` is older than the app's rules. So an interrupted run is finished later, and better rules in a later version reach old receipts without reading the images again. A failure in it leaves the values empty and never affects the save, the page's text or the other receipts (rule 18).
- "Read again" sets only failed pages back to `'pending'` with 0 attempts, and the receipt's `extraction_version` back to 0. A page that crashes the app still stops after 3 attempts.
- **Leaving the editor with changes asks "Discard changes?"**, a failed save keeps what was typed, and typed text survives rotation and a killed process, as in the note editor.
- **Export** **(open)**: corrections are exported, found values and the page text are not (they are made again from the images). New `format_version` 2: each receipt has `manual_merchant`, `manual_date`, `manual_total`. Version 1 files are still imported (the committed fixture stays; a version 2 fixture is added). The released 0.1.0 refuses a version 2 file with "It was made by a newer version" and changes nothing.
  - A correction is checked and brought into its stored form when it is saved, so it can never cause its receipt to be left out of an export or an exported file to be refused.
  - Import stays add-only (rule 12): a receipt already on the phone does not take corrections from the file.
  - The README in the export file is updated; its line that later versions may also hold extracted values is corrected.

## Tests

- **Real samples** **(open)**: the first commit on the branch, before any schema change, adds a "Copy text" button to the debug app only. It copies the words of a receipt and their positions to the clipboard, and writes no file. The owner pastes the text of real receipts into the chat. Before anything reaches the repository, which is public, every merchant, address, name, number, item, date and amount is replaced by an invented one of the same shape and position; the original stays out of the code, commits and PR texts. The invented samples go to `app/src/test/resources/receipts/`, each with its expected merchant, date and total, and all must pass after every change of the rules or of the line reconstruction.
- The stored form of the page text stays as step ⑤ made it. Checked by running `LineReconstruction` on 624 public English receipts (the SROIE data set, its lines split into words; not ML Kit output, nothing of it committed):
  - In 87 % the right total stands at the right end of a row labelled as a total. The limit that matters is a row with three or more parts (tax tables), where only the last one stands after the tab, so the rules look at every amount in a row.
  - The merchant is in the first row in 82 % and in the first three rows in 97 %, but the tallest line at the top in only 39 %, so no word sizes are stored.
  - Taking simply the last row labelled as a total gives a wrong amount in 17 %, so the rules need tuning on real receipts.
  - Another paper beside the receipt with the same print and line spacing still cannot be told apart; a wrong value is corrected by hand.
- Rules (JUnit): total against subtotal, tax, savings, cash and change; several amounts in one row (tax tables); label and amount on separate rows; several pages; a merchant below a logo line or an address; date formats, two-digit years, the phone's day/month order, impossible and future dates; nothing found.
- Migrations 3 → 4, 2 → 4 and 1 → 4: every row and value kept, `deleted_at` NULL included; `SchemaIdentityHashTest` (4), `ArchiveColumnCoverageTest`.
- Extraction never changes a correction, also when both run at once or the page is read again; an interrupted extraction is finished; new rules reach old receipts; database not READY → no write.
- Corrections: only changed values are stored, an emptied value stays empty, none in the trash.
- Export and import: corrections survive the round trip (an emptied one too); version 1 and 2 fixtures; version 3 refused; an invalid correction in a file is refused before anything is added.
- List: order and month groups with and without a date, after a correction, and on a time-zone change.
- Every case in the table above; "Read again"; the debug "Copy text" is not in the release builds.
- Screenshots, light and dark: list, trash, receipt and editor in every state, and at 200 % font size.

## Manual test on device

In the debug app "Receipt Vault Debug" (standard build):

1. Install this PR's build over the previous one and open it: the list and the trash still hold the receipts, and an image opens.
2. Scan three paper receipts from different shops: within a few seconds each shows its merchant, date and total, right or empty.
3. Correct a total: the receipt stays visible above the keyboard while you type.
