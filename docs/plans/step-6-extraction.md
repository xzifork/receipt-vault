Draft — not approved

# Step ⑥ — Merchant / date / total extraction + manual correction

Numbers in brackets are the drawings in `docs/plans/step-6-extraction/`, light and dark.

## What changes for the owner

- **Found values**: once a receipt's pages are read, the app finds shop name, date and total by rules, on the phone.
  - **Total**: the amount paid, a printed tip included; English words only, never "DUE" alone. It is marked "?" when nothing else on the paper confirms it (the payment, subtotal plus tax, cash minus change, the sum of the items, or being the only amount on it, beside a total word). While a page is failed or unread, a found total is always marked.
  - **Date**: 03/04 is read in the order of the phone's region. It is marked "?" only when something contradicts that order: the paper shows a foreign currency, the date would lie after the day of the scan or photo (then the other reading is filled in), or the other reading lies only days before that day and this one months. If no reading fits, the date stays empty.
  - **Shop name**: a well-known chain from a built-in list ("Tests"), else the first line that can be a name, in the capitals of the paper. Never marked, as nothing on the paper can confirm it.
- **Checking (30, 32, 48, 49)**: a "?" value is shown in lighter type in the list, on the receipt and in the trash. One link level with the date opens the editor: "Check total", else "Check date", else "Add note". The mark goes for good once the value is changed, one of its buttons is tapped, the keyboard key is pressed on it, or Save is tapped while its tab is showing; a tab only opened and left does not count. TalkBack says "not sure" for "?", and "no date" for "–".
- **Corrections**: each value can be corrected, typed in or emptied, also when reading failed; an emptied value counts as typed. New rules never change a corrected or checked value.
- **Currency (18, 25)**: shown as printed ("$" stays "$"). Without a printed sign it is the currency of the phone's region, which the receipt then keeps. The user can pick another; only a picked or assumed one is shown in Android's short form ("CA$24.00", "ALL 146.50"). The full list comes from Android, without currencies no longer in use; its right column shows what will stand before the amount ("CA$"), empty where that is the code. Without a printed sign it has no "On the receipt" row.
- **List (1, 14, 48)**: rows of 76 dp; name and total on one line, no time. Ordered by the receipt's date; a receipt without a date stands at the day it was added and says so. The day stands once for receipts of the same day; "–" means no date is known, with "No date" once the receipt was read.
- **"Last added" (1)** on top holds the latest save in its saved order, not repeated below, with its own dates. It ends at the next save, or when the app is removed from Recents, force-stopped or the phone restarts. A receipt restored from the trash goes to its own place with its "New" tag.
- The list shows a receipt at its new place after its date was corrected (in "Last added" it stays). When receipts move because they were read, the list does not follow the topmost visible one.
- **Receipt (2, 12d, 13, 32)**: a low panel below the image; a tap on it shows the whole note and the times. "Edit" opens the first missing value, else the first marked one, else Total; an emptied value is not missing. A page too long for the screen opens at full width and scrolls.
- **Editor (4, 5, 7, 15, 20)** replaces the note editor. The receipt stays in view above one field with the tabs Merchant, Total, Date and Note, and scrolls, zooms and swipes as on the receipt screen.
  - One Save stores all tabs; if a value is invalid, it opens that tab instead. A dot marks a changed tab and replaces its "?".
  - Up to three buttons with likely values, the found one included; they never move. A date with two readings gives both.
  - The image opens near the row the value was read from; otherwise on the first page, at its end for the total and at its top for the rest.
  - The total opens selected, so typing replaces it; a printed minus is kept and one can be typed (`KeyboardType.DecimalSigned`; the field is checked only on Save, because Samsung's keyboard sends "." before "−"). The date is picked in a calendar, never after today; without a date it opens at the month the receipt was added.
  - The keyboard key goes to the next missing or marked value, else saves; in a note it makes a new line.
  - "Enter an amount like 1234.50." and "Couldn't save. Try again." stand in red under the field; nothing typed is lost. Leaving asks "Discard changes?" / "Your edits will be lost."
- **Trash (11)**: values and marks are shown, nothing can be edited.
- **200 % font size (14, 15, 30, 48)**: the total stands under the name; neither it nor a "?" is ever cut.
- **States**: the list shows one only while name, date and total are all empty; the receipt while one of them is neither found nor typed, or is marked. As a found total is always marked while a page is failed or unread, that state shows until the user has dealt with the total.

  | Case | Shown | Receipt adds |
  |---|---|---|
  | Being read, or next in the queue | "Reading…" | |
  | Text recognition not on the phone (10) | "Not read yet" | "Reading receipts needs internet once." |
  | Google Play services too old (12f) | "Not read yet" | "Update Google Play services to have it read." and "Update" |
  | Reading stopped (12e) | "Not read yet" | "Close the app from Recents, then open it again." |
  | Standard build without Google Play services (12c) | "Needs Google Play services" | "Without them, install the no-google-play version over this one. Don't uninstall the app. That deletes all receipts." and "Open download page" |
  | Read, but nothing found (43) | "Couldn't be read" | |
  | Reading failed | "Couldn't be read", or "Page 2 couldn't be read" (12d) | "Read again", not when the image file is missing; after another failure hidden until the app restarts |

  - Without its image, a receipt has no "To gallery" and "Share" and says "This page can't be shown." as today.
  - So that these texts hold, a reading run also starts whenever the app comes back to the screen.

## Data safety

- **Schema 4, migration 3 → 4**; schema 3 stays frozen, so the debug app on the phone updates without an uninstall. Only `ADD COLUMN`s on `receipts`, all `TEXT` NULL unless noted:
  - found: `extracted_merchant`, `extracted_date`, `extracted_total`, `extracted_sign`; `extracted_date_unsure`, `extracted_total_unsure` and `extraction_version` (`INTEGER NOT NULL DEFAULT 0`);
  - the user's: `manual_merchant`, `manual_date`, `manual_total` (NULL: not corrected, empty: emptied), `manual_sign`, `manual_currency`;
  - `assumed_currency`.
- **Stored forms**: a date is `2026-11-28`. A total is a whole number or has exactly two decimals (`1200`, `-42.85`), at most 999999999.99. Found or typed alike: "12.5" is 12.50; a comma before exactly three digits separates thousands ("1,234" is 1234); an amount ending in a point and three digits ("1.234") is refused. Not after a leading zero ("0,750" is refused). Currencies with three decimals are not supported and not in the list (`getDefaultFractionDigits`). A sign is stored as printed, at most 8 characters without digits or spaces; a currency as three letters (`[A-Z]{3}`), and one the phone does not know is shown as that code. A shop name is one trimmed line of valid UTF-16.
- **A checked value becomes the user's value**: Save writes the values that were changed, and the marked ones checked as described above, as they were shown. So the check survives new rules, an export and an import without a column of its own. An untouched value is never stored, also when reading finishes meanwhile.
- **A total is stored with the currency it was shown in**: `manual_currency` if picked or assumed, else `manual_sign`. No rule can later put another sign on it. A currency picked while there is no amount is stored alone, never with an empty total.
- `assumed_currency` is written only while NULL, when the rules first run on a receipt and find no sign. A region without a currency leaves it NULL: the amount is shown without a sign, and the rules go on.
- **Extraction never writes a `manual_` column or `updated_at`**, and Save writes only the user's values, the note and `updated_at`, in one statement and only outside the trash.
- **No receipt is left unextracted**: storing a page's result sets its receipt's `extraction_version` to 0 in the same transaction. Extraction takes every receipt without pending pages whose version is older than the app's rules, after each page result and at the end of every run, also when the run had no page to read or stopped early. When the rules themselves throw on a receipt (any `Throwable`), the version is stored all the same; a stopped worker (`CancellationException`) or a failed write does not store it.
- Extraction runs in the recognition worker and writes only while the database is READY (rules 6 and 10); its failure affects nothing else (rule 18).
- **"Read again"** sets a failed page to `'pending'` with one attempt left, so a page that crashes the app does so at most once per tap. Found values may change, the user's never.
- **Export**: `format_version` 2 adds what cannot be made again from the images: the `manual_` values and `assumed_currency`. Found values are not exported. Version 1 files are still imported. The released 0.1.0 refuses a version 2 file ("It was made by a newer version…") and changes nothing.
  - Saving and importing check the same stored forms, so a correction can never block an export or a file. `isWritable` leaves out a whole receipt, so the new values are not checked there: `preRead` repairs an unwritable one, as it does the note, or leaves out that value alone. "Never after today" is a rule of the editor only.
  - Import stays add-only (rule 12): a receipt already on the phone takes nothing from the file.
- "Last added" is UI state kept like the "New" marks, never in the database or an export.
- The owner's receipts and everything they show stay out of the repository; all fixtures are invented.
- Docs: the README in the export file and `README.md` are updated; in `docs/DECISIONS.md` the schema 3 line and the entries on "Edit note" and the note editor are rewritten, and the owner's decisions of this step added; the entries this step settles leave `docs/IDEAS.md`.

## Tests

- Rules (JUnit):
  - Total: subtotal, tax, cash and change, tax tables; a tip row with an amount and the sum on a payment row; a second total after a tip row; "Total saved", "Total coupons" and a misread "Subtotal" are none; cash handed over is not the total when there is change; a card payment larger than the found total marks it; decimal comma, no decimals, minus, "12.5", "1,234" and "1.234"; "Total Wine & More" is never a total's label; the only amount with and without a total word; label and amount on separate rows; several pages; sure and unsure for each kind of evidence.
  - Date: both region orders, each contradiction, month names ("Dec.21'13", "Jun 24 20:49:53 2018", "0ct" read for "Oct"), other and mixed dashes, a time glued on; a later return or expiry date, a unit number ("02-12/13") and long digit rows are no date; a date beside a time or "Date" comes before others.
  - Name: "Welcome to", "The" and "#1234" dropped; rows that are no name (receipt words such as "Tax invoice" or "Duplicate", addresses, phone numbers, web addresses, survey and coupon texts, "Items sold"), branch numbers; every chain of the list, and near misses (a street, an item, another shop's web address).
- **The list of chains.** A name counts only when it stands alone (after dropping the same words) on a row, or on two or three rows below each other, above the first row with an amount, and matches exactly apart from case, spaces and punctuation. On 2,332 public receipt photos the list named 313, none wrongly. Left out are ordinary words and first names, delivery services, cards, fuel brands and Ace Hardware (they also stand on other shops' receipts); such a shop gets its name from the first line. Brands also sold in groceries may stay, as an item is hardly ever the bare name above the first amount.
  - 7-Eleven, 99 Ranch Market, Albertsons, Aldi, Applebee's, AutoZone, Best Buy, BevMo, BJ's Wholesale Club, Buca di Beppo, Burger King, Carl's Jr., Chick-fil-A, Chili's, Chipotle Mexican Grill, Corner Bakery Cafe, Costco, Cracker Barrel, CVS Pharmacy, Dairy Queen, Dick's Sporting Goods, Dollar General, Domino's Pizza, Dunkin' Donuts, El Pollo Loco, Family Dollar, Five Guys, Food 4 Less, Food Lion, Foot Locker, GameStop, H Mart, Harbor Freight Tools, Hobby Lobby, Home Depot, IHOP, IKEA, In-N-Out Burger, Jack in the Box, JCPenney, Jersey Mike's, Jimmy John's, Jollibee, KFC, Kohl's, Kroger, Little Caesars, LongHorn Steakhouse, Lowe's, McDonald's, Meijer, Menards, Micro Center, MOD Pizza, Neiman Marcus, Nordstrom, Nordstrom Rack, O'Reilly Auto Parts, Office Depot, Olive Garden, Outback Steakhouse, Panda Express, Panera Bread, Papa John's, Pappadeaux, Petco, PetSmart, Pizza Hut, Popeyes, Publix, Raising Cane's, Rite Aid, Ross Dress for Less, Safeway, Sam's Club, Shake Shack, ShopRite, Smart & Final, Steak 'n Shake, Taco Bell, Texas Roadhouse, TGI Fridays, Total Wine & More, Tractor Supply, Trader Joe's, Uniqlo, Waffle House, Walgreens, Walmart, Wegmans, Whole Foods Market, WinCo Foods, Wingstop. The name shown is always the one in this list.
  - Also as printed: "Costco Wholesale", "OSTCO" (the logo without its C), "Walmart Supercenter", "WM Supercenter", "In-N-Out", "McDonald's Restaurant", "Lowe's Home Centers" (also with ", LLC"), "Raising Cane's Chicken Fingers", "Applebee's Neighborhood Grill & Bar", "Chili's Grill & Bar", "Little Caesars Pizza", "Rite Aid Pharmacy", "Cracker Barrel Store", "Pappadeaux Seafood Kitchen", "Chipotle".
  - By what only that chain prints, anywhere on the paper, when no listed name stands at the top; the whole slogan or address only (a slogan also over two rows; "www." before and a path after an address count, a longer domain such as "myhomedepot.com" does not):
    - Slogans: "How doers get more done" and "More saving. More doing." (Home Depot), "Expect more. Pay less." (Target; the bare word "Target" does not count), "Save money. Live better." (Walmart, also at the end of a row).
    - Addresses: homedepot.com, costco.com, survey.walmart.com, mcdvoice.com (McDonald's), chipotle.com, wincofoods.com, yoshinoyaamerica.com (Yoshinoya). They do not count on a receipt with a gift card among its items, as another shop may have sold it.
    - An entry is added only when the slogan or address belongs to that chain alone and named no other shop's receipt on the photos.
- **Measured in the PR** on public receipt photos (nothing of them is committed): right / wrong / empty per value, right total among the buttons, and how many unmarked totals are right. On 596 photos never used for tuning, the prototype had 90 % of the totals right; 69 % were unmarked, and 98 % of those right. It had 88 % of the dates (most others were misread) and 80 % of the shop names. On the same photos the app must get at least 88 % of the totals right, at least 96 % of the unmarked ones, and no shop name from the list wrong.
- Migrations 3 → 4, 2 → 4 and 1 → 4: every row and value kept, `deleted_at` NULL included; `SchemaIdentityHashTest` (4); `ArchiveColumnCoverageTest`.
- Extraction: never changes the user's values; stopped during the rules; rules that fail; a region without a currency; one page failed and all values found: total marked, the page's state and "Read again" shown; runs without a pending page, without the model and after the recognizer failed; new rules; another region; database not READY → no write.
- "Read again" during an extraction, after each kind of failure, and after a second one.
- Editor: reading finishes while it is open; changed, emptied, checked and untouched values; a marked tab opened and left; each way to pick a currency, also without an amount; invalid amounts; a minus; typed text survives rotation and a killed process.
- Export and import: the user's values, checks and currencies survive the round trip, a date after today and another region included; version 1 fixture and a new version 2 fixture; version 3 refused; an unknown currency code is kept; an invalid value in a file is refused before anything is added; an unwritable user's or assumed value in the database never leaves out its receipt (`preRead`, `isWritable`).
- List: order and days; "Last added" after opening, correcting, restoring, a killed process and the next save; the topmost visible receipt moves; a time-zone change.
- Every case of the table.
- Screenshots, light and dark: every screen this step changes, and the rows of drawing 48 at normal and at 200 % font size, where the "?" beside the day has only a few dp.

## Manual test on device

1. Install this PR's build of "Receipt Vault Debug" over the previous one and open it: the list and the trash still hold the receipts, and an image opens.
2. In the released app: ⋮, Export. In the debug app: ⋮, Import that file. When all receipts are read, compare name, date and total with the paper, and report each wrong one and whether it had a "?".
3. Correct one total: the receipt stays readable above the keyboard. Type a minus in front and save it. (Some Samsung keyboards have "." and "−" on one key: press it twice.)
