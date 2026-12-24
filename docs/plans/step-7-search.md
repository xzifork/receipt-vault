Draft — not approved

# Step ⑦ — Search and filters

Part 1 describes the recommended version; the owner has not chosen yet. Numbers in brackets are its drawings in `docs/plans/step-7-search/` (each light and dark). The alternatives drawn beside it are `entry-b-…`, `date-b-…` and `price-b-…`.

## What changes for the owner

- **Search field (1)**: "Search receipts" stands where the title "Receipt Vault" was, beside ⋮. Without any receipt the title stays and there is no field.
- **Searching (2, 3)**: a tap opens the keyboard. The list stays as it is until the first letter, then shows only what matches, with every letter. "←" ends the search; ⋮ is hidden meanwhile.
- **What is searched**: merchant, note, total and the text read from the receipt. Several words must all match. Capitals and accents do not matter.
  - "mark" also finds "Supermarket". Fewer than four letters are looked for only at the start of a word in the receipt's text, and one or two letters not in the text at all.
  - "42" finds totals from 42.00 to 42.99, and "42.85" exactly that. A short number is found in the text only as a whole number.
- **Order of the results (3)**, the newest first in each group, with month and year under the day:
  1. merchant, note or total matches, without a header;
  2. "Found in the text", with the line of the receipt that matches;
  3. "Similar spelling", for words of five letters or more with one letter different ("FRESH MARKEI").
  - When the match in a note lies below the two lines a row shows, the row shows the part that matches.
- **Date (4)**: a "Date" button lies on top of the keyboard, or of the Photos and Scan bar when the keyboard is closed. It puts the twelve months of a year where the keyboard was.
  - One tap on a month filters by it at once, a second month makes it a span, and "All of 2026" takes the year. The button then reads "Oct 2026 ✕"; ✕ removes the date.
  - With words typed, a line such as "3 more with other dates" removes the date, because a date can be read wrongly without a "?".
  - Without words, the results stand under their months, as in the list.
- **Price (5)**: a "Price" button beside it, with "From" and "To"; one of them may stay empty. The button reads "40 – 60 ✕", "From 100 ✕" or "Up to 60 ✕". A total marked "?" counts as shown, a refund by its size, and currencies are not converted. Date, price and words work together (6).
- **Nothing is left out silently (6, 7)**: after the results come
  - "Date missing or unsure", when a date is chosen: receipts without a date, or with a marked one outside the chosen months. Not those added before the first chosen month, because they cannot be from later;
  - "Total missing", when a price is set;
  - one line such as "120 receipts not read yet" while receipts wait to be read; it replaces the card above the list during a search.
- **Trash (8)**: matching receipts in the trash stand last, under "In the trash". A tap opens the receipt with "Restore"; after that the search is still there, says "Receipt restored" and shows the receipt among the others.
- **No match (9)**: "No receipts found" / "Try fewer letters, the total or a word on the receipt.", or with a filter "Remove a filter or change the words." and the button "Remove filters". Receipts that could not be read follow under "Couldn't be searched", as one of them may be the one.
- **Coming back**: after a result was opened, or another app used, words, filters and place in the list are still there. The search ends when a new scan or import was saved, so the new receipt is seen, and when the app is removed from Recents, like the "New" marks. A receipt corrected during a search keeps its place until the words or filters change.
- **200 % font size (10)**: the same groups; rows as in the list today, and the months in three columns.

## Data safety

- **No change to the database or the backup**: merchant, date, total, note, the page texts, `added_at` and `deleted_at` are stored since schema 5. No new column, index or migration; schema 5, `format_version` 2 and the export stay as they are.
- **Searching only reads.** It writes nothing, changes no `updated_at` and starts no reading of pages. The page texts and the trash are loaded only while a search is open, so only when the database is READY and the screen was opened (rules 6 and 10); a failing query is treated like a failing list query today.
- **A search never narrows an action**: Export always holds every receipt, and "Empty trash" stays on the trash screen, which has no search.
- **The receipt opened from "In the trash" is the trash's own screen**, "Delete permanently" with its question included. It still deletes only a receipt that is in the trash with the `deleted_at` shown (rule 7).
- **A saved receipt never looks lost**: the search ends only after the save; what a search cannot judge (unread, undated, without a total) is shown or counted, never silently missing; "No receipts found" appears only once the texts are loaded and searched.
- The words and filters are kept only in saved UI state, like the "New" marks: not in the database, the preferences, an export or the log.
- Docs: `README.md` ("A later version adds search"); `docs/DECISIONS.md` once the owner has chosen; the idea "Jumping to an older month" leaves `docs/IDEAS.md` if the owner agrees.

## Tests

- Matching (JUnit): merchant, note, total and text, typed and found values; the user's value wins over the found one, and an emptied one is not found; several words across fields; capitals, accents, punctuation; word starts and inside words at each length; one letter wrong, missing or extra, and words that must not match; "42", "42.85", "42,85", "1,234", a minus, "365" and "7-Eleven".
- Groups: each receipt once, in its first group; the order in each; the matching line, also on a second page and in a long note.
- Date: a month, a span across years, a year, "?" inside and outside it, no date, the limit by the day added (time zones included); "more with other dates" counts what removing the date shows.
- Price: each field alone, both, marked, missing, refund, whole amounts; an amount half typed.
- Unread, partly unread and unreadable receipts, with words, with filters only and with no match; pages that get read while the search is open.
- Trash: a match opens there; restored, "Receipt restored" shows once on the list and not at the next visit to the trash; permanently deleted; a double tap.
- State: opened result and back, rotation, killed process, removed from Recents; a scan saved, failed and cancelled; a result corrected, moved to the trash; no scroll to a corrected receipt after the search ended.
- Safety: a search leaves every table and file unchanged; an export during a search holds everything; a failing query shows the error screen.
- Speed: 5,000 receipts with texts as long as those in `lab/`, searched off the main thread; a letter typed meanwhile replaces the search that runs.
- Matching measured on `lab/` in the PR: how many receipts the first letters of their real shop name find, and how many others.
- Screenshots, light and dark: every drawing of the chosen version, first use without receipts, and each at 200 % font size.

## Manual test on device

In "Receipt Vault Debug" with your receipts:

1. Search for a shop and then for a word printed on another receipt. The list keeps up with your typing.
2. With one hand, choose a month and then a price from 20 to 50: the buttons lie directly on the keyboard, and the results stay readable above it.
3. Open a result, switch to another app for a moment, and come back: the search is still there.
