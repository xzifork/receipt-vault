Draft — not approved

# Step ⑦ — Search and filters

This describes the recommended version; the owner has not chosen yet. Numbers in brackets are its drawings in `docs/plans/step-7-search/`, each light and dark; the alternatives are drawn as `entry-b-…`, `date-b-…`, `date-c-…` and `total-b-…`.

## What changes for the owner

- **Search field (1)**: "Search receipts" stands where the title "Receipt Vault" was, beside ⋮. With no receipts yet, the title stays and there is no field.
- **Searching (2, 3)**: a tap opens the keyboard, and the list shrinks with every letter typed. Merchant, note, total and the text read from the receipt are searched together; several words must all match. Words of one to three letters are found only at the start of a word, longer ones anywhere ("mark" finds "Supermarket"). "42" finds totals from 42.00 to 42.99.
- **Results (3)**, newest first: merchant, note and total matches, then "Found in the text" with the line that matches, the word in bold there and in notes. A few shops spelled almost the same ("FRESH MARKEI") follow under "Similar spelling".
- **Date (4, 5)**: the "Date" button lies directly on the keyboard, or on the Photos and Scan bar. It shows the months of a year; a tap filters by that month, a second tap on it removes it, and "All of 2026" takes the year. The arrows reach every year that has a receipt, also a wrongly read future one.
- **Total (6, 7)**: "From" and "To", either of which may stay empty. A total marked "?" counts as shown; currencies are not converted. Words, date and total work together.
- **Filter buttons**: a chosen filter shows on its button, "Oct 2026 ✕", and ✕ removes it. While its panel is open the button shows "Oct 2026 ⌃" and closes the panel; so does scrolling the results. The empty field says "Search in Oct 2026", so a filtered list does not pass for the whole one.
- **What a search cannot judge (8, 9)** stands below the results, one line each, which opens in place: "12 with date missing or unsure", "8 with total missing or unsure", "1 couldn't be read", "120 not read yet". "3 with other dates" removes the date. A wrong date or total without a "?" cannot be recognized: "3 with other dates" still leads to a wrong date when words or a total are set too, but nothing does with only a date set, or for a wrong total.
- **Trash (10)**: with words typed, "1 in the trash" opens the matches there, with the days left. A tap opens the receipt with its Restore button; after restoring, the search is still there and says "Receipt restored".
- **No match (11, 12, 13)**: "No receipts found" with a tip, with "Remove filters", or with "120 receipts not read yet." The "Update Google Play services" card stays visible during a search.
- **Leaving**: "←" ends the search and its filters. The phone's Back first closes the keyboard or panel, then ends the search. After opening a result or using another app, the search is still there; removing the app from Recents ends it. Saving a scan or photos started during a search ends it, so the new receipt is seen.
- **200 % font size (14)**: the same, with the months in three columns; long filter buttons scroll sideways.

## Alternatives drawn

| Drawing | What it does | Cost, and why not recommended |
|---|---|---|
| `entry-b` | A 🔍 button beside Photos and Scan; the title stays | Easier to reach with one hand, but Scan gets narrower and a lone icon is easier to overlook than a field |
| `date-b` | No date filter: a tap on a month header jumps to another month | Replaces the date filter of the 2026-12-24 decision. Serves browsing, but "this shop in October" still means scrolling |
| `date-c` | A second tap makes a span, such as Aug – Oct 2026 | Covers "sometime in autumn", but changing from October to September then takes an extra step, and what a tap does depends on the one before |
| `total-b` | "Highest total" sorts instead of From and To | Replaces the price filter of that decision. One tap and no typing, but finds a known amount only by scrolling, and misread totals come first |

Differences of the recommended version from the 2026-12-24 decision:

- Dates are chosen by month or year, not by day.
- The price filter is called "Total", the app's word.
- Note and total matches stand together with the merchant's, before the text.
- Added: "Similar spelling", the lines below the results, and matches in the trash.
- It also changes the top bar: the field takes the title's place, and ⋮ is hidden during a search.

## Facts checked

- **Code**: everything searched is already stored (schema 5); the list does not load the receipt texts today, so a search loads them.
- **Speed**: searching 5,000 receipts took 2–34 ms per letter on the development machine, after 60–90 ms of preparation. Not measured on a phone.
- **Similar spelling**, on the 1,136 test photos of `lab/`: "charger" brings 252 unrelated receipts when the text is included and 1 with the merchant alone. With the merchant alone, a shop's name finds 89.7 % of its receipts instead of 87.3 %.
- **Short words**, same photos: one letter matches the text of about 73 % of receipts, two letters 23 %, three 2 %. These stand below the merchant matches and go as more is typed. Typing a second word that is on the receipt never emptied the list.
- **Missing or unsure**, same photos: about a third of dates (311 of 975) and of totals (377 of 953), hence the lines below the results. Without a "?", 32 dates were in the wrong month and 9 totals wrong.
- **Usual practice**: Material 3 puts the search field at the top, shows results while typing and allows filter chips with it; Gmail on Android has its filters below the field. Here they are at the bottom, within reach of the thumb.

## Data safety

- **No change to the database or the backup**: no new column, index or migration; schema 5, `format_version` 2 and the export stay as they are.
- **Searching only reads.** It writes nothing, changes no `updated_at` and starts no reading of pages. Texts and trash are loaded only while a search is open, so only when the database is READY and the screen was opened.
- **A search never narrows an action**: Export always holds every receipt, and "Empty trash" exists only on the trash screen, which has no search.
- **A receipt opened from "in the trash" is the trash's own screen**: "Delete permanently" keeps its question and deletes only a receipt still in the trash with the `deleted_at` shown.
- **A saved receipt never looks lost**: the search ends only after the save succeeded. While the texts load, merchant, note and total matches show at once; "No receipts found" appears only after the texts were searched too.
- Words and filters are kept only in saved UI state: not in the database, the preferences, an export or the log.

Docs changed with the step: `README.md` ("A later version adds search"), and `docs/DECISIONS.md` and `docs/IDEAS.md` as the owner chooses.

## Tests

- Matching: each searched field, typed and found values, several words, short and long words, amounts, one letter different.
- Groups and lines: each receipt appears once; each count equals what its line opens, or what removing the date shows; unread, partly read and unreadable receipts, also with no match.
- Filters: month, year, total from, to and both, "?" and missing values, with and without words.
- Trash: open, restore, delete permanently, and "Receipt restored" shown once.
- State: result and back, Back in each state, rotation, killed process, removed from Recents; a save, failed save and cancelled scan started inside and outside a search; a result corrected or deleted.
- Safety: a search leaves every table and file unchanged; an export during a search holds every receipt; a failing query shows the error screen.
- Speed: 5,000 receipts with texts as long as those in `lab/`: prepared within 2 seconds, each search under 300 ms on CI, off the main thread.
- Screenshots, light and dark: every drawing of the chosen version, each also at 200 % font size.

## Manual test on device

In "Receipt Vault Debug" with your receipts:

1. Search for a shop, then for a word printed on another receipt. The list keeps up with your typing.
2. With one hand, choose a month and then a total from 20 to 50. The buttons lie directly on the keyboard, and the results stay readable above it.
