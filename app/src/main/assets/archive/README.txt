RECEIPT VAULT BACKUP
====================

This ZIP file is a backup made by the Receipt Vault Android app. It holds every
receipt that was on the phone when the backup was made (also the receipts in the
app's trash), with their notes, the shop names, dates and totals you typed or
checked, and their original images, byte for byte.

Current format_version: 2

THE BACKUP IS NOT ENCRYPTED. Anyone who has this file can see every receipt and
every note in it. Keep it somewhere safe, and keep a copy somewhere other than the
phone, such as a computer.

Do not change, add or remove files inside this ZIP file, and do not unzip it and
zip it again: import checks every file, reads the entries in the order the app
wrote them, and does not add what was changed. Keep the ZIP file exactly as it
was exported.


1. LAYOUT
---------

The entries are in this order:

  README.txt                  this description
  manifest.json               what this file is, its format_version, counts
  receipts.json               every receipt and its pages
  receipts/<uuid>/<n>.<ext>   page <n> (1, 2, 3, ...) of the receipt <uuid>,
                              the stored image file byte for byte

<ext> is "jpg" (JPEG), "png" (PNG), "webp" (WebP) or "heic" (HEIC/HEIF), taken
from the image's own bytes. Images are stored without ZIP compression (they are
already compressed) and are never decoded or re-encoded: EXIF data, orientation
and every other byte are exactly as the app stored them. The JSON files are UTF-8
without a byte order mark and use ZIP compression.


2. manifest.json
----------------

One JSON object. Every field is always present.

  "format"                 always "receipt-vault-archive": tells a Receipt Vault
                           backup from any other ZIP file.
  "format_version"         an integer: the version of this format (see section 10).
  "exported_at"            when the export started, with the phone's UTC offset at
                           that time (see section 5).
  "app_version_name"       the exporting app's version name, for information.
  "app_version_code"       the exporting app's version code, for information.
  "receipt_count"          how many receipts receipts.json holds.
  "trashed_receipt_count"  how many of them are in the trash.
  "page_count"             how many pages all receipts have together.
  "image_bytes"            the size of all page images together, in bytes.

Every future version of this format also starts with manifest.json (after an
optional README.txt) and always has "format" and "format_version", so an older app
can still tell that a backup was made by a newer version.


3. receipts.json
----------------

One JSON object with one field, "receipts": an array of receipt objects, in the
order the receipts were added to the phone. Every field is always present; only
"note", "deleted_at", the "manual_" fields and "assumed_currency" may be null.

  "uuid"         the receipt's permanent identity: a random UUID in lowercase.
                 It is also the name of its folder in receipts/.
  "source"       "scan" (the document scanner) or "import" (a photo imported
                 from the gallery).
  "captured_at"  when the receipt was captured, as local time with the phone's
                 UTC offset at that time. For a scan: when it was saved. For an
                 import: the photo's own capture time when one was found,
                 otherwise the import time. Not the date printed on the receipt.
  "added_at"     when the receipt was added to the app (UTC).
  "updated_at"   when the user last changed the receipt's own content, such as
                 its note (UTC). Equal to "added_at" until then. Moving a receipt
                 to the trash or out of it does not change it.
  "deleted_at"   when the receipt was moved to the trash (UTC), or null when it
                 is not in the trash (see section 7).
  "note"         the user's note (any text, including line breaks), or null.
  "manual_..."   (five fields) and "assumed_currency": what the user typed or
                 checked, and the currency the app assumed (see section 4).
  "pages"        the receipt's pages, in page order. May be empty.

Each page object:

  "id"           the page's permanent identity: a random UUID in lowercase. On
                 the phone the page's file is named "<id>.<ext>".
  "file"         the page's entry in this ZIP file: receipts/<uuid>/<n>.<ext>,
                 where <n> is the page's position, starting at 1.
  "bytes"        the size of the image file in bytes (above zero).
  "sha256"       the SHA-256 of the image file, as 64 lowercase hex digits.

For an imported receipt, "captured_at" equal to "added_at" (the same instant,
to the millisecond) means that no photo time was found and the import time was
used. A real photo time differs from it.


4. SHOP NAME, DATE AND TOTAL
----------------------------

These fields hold what the user typed or checked. For the first three, null means
that the user has not done so, and "" that they emptied the value.

  "manual_merchant"   the shop's name, one line of text.
  "manual_date"       the date on the receipt, as 2026-11-28.
  "manual_total"      the total: a whole number ("1200") or a number with exactly
                      two decimals ("-42.85"), without thousands separators, at
                      most 999999999.99.
  "manual_sign"       the currency sign printed on the receipt that belongs to
                      "manual_total" (at most 8 characters), or null.
  "manual_currency"   the currency of the total as a three-letter code ("USD"),
                      when the user picked one or the app assumed one, or null.
  "assumed_currency"  the currency of the phone's region when the app first read
                      the receipt and found no currency sign on it, as a
                      three-letter code, or null.

What the app itself read from the images is not in the backup: after an import it
reads them again. It never changes what the user typed or checked.


5. TIMES
--------

Times are ISO-8601 with exactly three fraction digits (milliseconds) and a UTC
offset, for example 2026-11-20T18:41:07.000-05:00. An offset of zero is written
"Z". "captured_at" carries the offset the phone had when the receipt was
captured, so it shows the local capture time. "added_at", "updated_at" and
"deleted_at" are instants the app records without an offset and are written in
UTC ("Z"). "exported_at" carries the phone's offset at the time of the export.
Importing gives back every time exactly, to the millisecond.


6. IDENTITY
-----------

A receipt is identified by its "uuid", a page by its receipt's "uuid" plus its
page "id". The SHA-256 only checks a file's bytes; it is never an identity: two
pages with the same bytes are still two pages.


7. THE TRASH
------------

A receipt with a "deleted_at" is in the app's trash. The app deletes a receipt
permanently 30 days (30 times 24 hours) after "deleted_at". The backup holds the
receipts in the trash with all their pages. An imported receipt from the trash
goes back into the trash with the days it had left; one whose 30 days are over
is not imported.


8. HOW IMPORT WORKS
-------------------

Import adds the receipts of this file that are not on the phone, by "uuid":

- A receipt that is not on the phone is added, with all its values and pages.
  This can bring back receipts that were deleted after the backup was made.
- A receipt that is already on the phone stays exactly as it is there: its
  note, its values, its trash state and its page files. Import never changes or
  deletes a receipt already on the phone, not even a page file that is missing or
  damaged there.
- A receipt from the trash whose 30 days are over is not added.
- Importing the same file twice adds nothing the second time.

Before adding anything, the app reads manifest.json and receipts.json and
refuses the whole file when they are damaged, made by a newer version, or not
from Receipt Vault, or when the phone does not have enough free space for what
would be added. When only some images are damaged or missing, the receipts
whose images are all intact are added and the others are counted. An import
that is cancelled keeps what it added; importing the file again adds the rest.


9. CHECKING THE FILES
---------------------

To check an image, unzip a copy of this file somewhere and compare the image's
SHA-256 with its "sha256" in receipts.json, for example:

  sha256sum receipts/<uuid>/1.jpg


10. VERSION HISTORY
-------------------

"format_version" changes whenever the content or the meaning of this format
changes; a value is never reused. It is independent of the app's version.

  1   The first version: README.txt, manifest.json, receipts.json and the
      original page images.
  2   Added the "manual_" fields and "assumed_currency" to every receipt.
