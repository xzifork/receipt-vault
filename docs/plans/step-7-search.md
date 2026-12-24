Draft — not approved

# Step ⑦ — Search and filters

This describes the recommended version; the owner has not chosen yet. Numbers in brackets are its drawings in `docs/plans/step-7-search/`, each light and dark; the alternatives are drawn as `entry-b-…`, `date-b-…`, `date-c-…` and `total-b-…`.

## What changes for the owner

- **Search field (1)**: "Search receipts" stands where the title "Receipt Vault" was, beside ⋮. With no receipts yet, the title stays and there is no field.
- **Searching (2, 3)**: a tap opens the keyboard, and the list shrinks with every letter typed. Merchant, note, total and the text read from the receipt are searched together; several words must all match. Words of one to three letters are found only at the start of a word, longer ones anywhere ("mark" finds "Supermarket"). "42" finds totals from 42.00 to 42.99.
- **Results (3)**, newest first: merchant, note and total matches, then "Found in the text" with the line that matches, the word in bold there and in notes. A few shops spelled almost the same ("FRESH MARKEI") follow under "Similar spelling".
- **Date (4, 5)**: the "Date" button lies directly on the keyboard, or on the Photos and Scan bar. It shows the months of a year; a tap filters by that month, a second tap on it removes it, and "All of 2026" takes the year. The arrows reach every year that has a receipt, also a wrongly read future one.
- **Total (6, 7)**: "From" and "To", either of which may stay empty. A total marked "?" inside the range is a result; one outside it is in the line "with total missing or unsure" below. Currencies are not converted. Words, date and total work together.
- **Filter buttons**: a chosen filter shows on its button, "Oct 2026 ✕". ✕ removes it; a tap on the text only opens its panel again. While the panel is open the button shows "Oct 2026 ⌃", and a tap closes the panel; so does scrolling the results. In landscape and on small phones the panel has a limited height and scrolls, as in the editor.
- **Empty field**: it names the filter, so a filtered list does not pass for the whole one:

| Filter set | Button | Empty field |
|---|---|---|
| A month | "Oct 2026" | "Search in Oct 2026" |
| A year | "2026" | "Search in 2026" |
| From and To | "40 – 60" | "Search totals 40 – 60" |
| Only From | "From 40" | "Search totals from 40" |
| Only To | "Up to 60" | "Search totals up to 60" |
| Date and total | both buttons | "Search with 2 filters" |

- **What a search cannot judge (8, 9)** stands below the results, one line each, which opens in place: "12 with date missing or unsure", "8 with total missing or unsure", "1 couldn't be read", "120 not read yet". "3 with other dates" removes the date.
  - "Couldn't be read" also counts a receipt with only some pages that couldn't be read.
  - With a date chosen, the date, "couldn't be read" and "not read yet" lines leave out receipts added before that month or year, since they cannot be from later. The date line lists those added soonest after it first.
  - A wrong date or total without a "?" can still hide a receipt. "3 with other dates" helps with a wrong date when words or a total are set too.
- **Trash (10)**: with words typed, "1 in the trash" opens the matches there, with the matching line and the days left. A tap opens the receipt with its Restore button; after restoring, the search is still there and says "Receipt restored".
- **No match (11, 12, 13)**: "No receipts found", with the lines above below it. With words only, the tip "Try fewer letters, the total or a word on the receipt.", unless receipts are not read yet. With words and a filter, "Remove a filter or change the words." and the button "Remove filters", which keeps the words; with only filters, just the button. The "Update Google Play services" card stays visible during a search.
- **Leaving**: "←" ends the search and its filters, and the list is where it was. The phone's Back first closes the keyboard or panel, then ends the search. After opening a result or using another app, the search is still there; removing the app from Recents ends it. Saving a scan or photos started during a search ends it, so the new receipt is seen. A result moved to the trash leaves the results.
- **200 % font size (14)**: the same, with the months in three columns; long filter buttons scroll sideways.

## Alternatives drawn

| Drawing | What it does | Cost, and why not recommended |
|---|---|---|
| `entry-b` | A 🔍 button beside Photos and Scan; the title stays | Easier to reach with one hand, but Scan gets narrower and a lone icon is easier to overlook than a field |
| `date-b` | No date filter: a tap on a month header jumps to another month | Replaces the date filter of the 2026-12-24 decision, and the total filter goes too. Serves browsing, but "this shop in October" still means scrolling |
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
- **Short words**, same photos: one letter matches the text of about 73 % of receipts, two letters 23 %, three 2 %. Numbers are similar: "20" stands at the start of a word in the text of 77 %, "42" of 12 %. All these stand below the merchant, note and total matches and get fewer as more is typed. Typing a second word that is on the receipt never emptied the list.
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
- Groups and lines: each receipt appears once; each count equals what its line opens, or what removing the date shows; unread, partly read and unreadable receipts, also with no match and when added before the chosen month.
- Filters: month, year, total from, to and both ("From" above "To" while typing never flashes "No receipts found"), "?" and missing values, with and without words.
- Trash: open, restore, delete permanently, and "Receipt restored" shown once.
- State: result and back, Back in each state, rotation, killed process, removed from Recents; a save, failed save and cancelled scan started inside and outside a search; a result corrected or deleted.
- Safety: a search leaves every table and file unchanged; an export during a search holds every receipt; a failing query shows the error screen.
- Speed: 5,000 receipts with texts as long as those in `lab/`: prepared within 2 seconds, each search under 300 ms on CI, off the main thread.
- Screenshots, light and dark: every drawing of the chosen version, each also at 200 % font size.

## Manual test on device

In "Receipt Vault Debug" with your receipts:

1. Search for a shop, then for a word printed on another receipt. The list keeps up with your typing.
2. With one hand, choose a month and then a total from 20 to 50. The buttons lie directly on the keyboard, and the results stay readable above it.
