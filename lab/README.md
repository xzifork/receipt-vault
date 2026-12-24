# Testing how receipts are read

Real photos, read by the app itself, most of them with the answers: a change to the rules is scored in seconds. Not part of the app or of its checks.

## Scoring a change to the rules

Needs the libraries of an earlier Gradle build of the app.

```bash
mkdir -p /tmp/lab && tar -xJf lab/data.tar.xz -C /tmp/lab
bash lab/run.sh . /tmp/lab/new.txt /tmp/lab/words
python3 lab/score.py /tmp/lab/answers.json dev /tmp/lab/new.txt
```

To compare, run `run.sh` with a checkout of the older code as well and add its output at the end of the `score.py` line, with `-l 20` to list what changed.

- `dev` (842 photos): the rules were tuned on these, so their score flatters. Use only these for tuning.
- `mixed` (294): partly seen while tuning.
- `unseen` (901): never used while tuning. Scored once when step ⑥ was finished; then the photos behind 119 wrong results (some of them from another source) were looked at and seven small fixes made, so its score now flatters a little too. Still, score it only once, when a change is finished, and do not look at single photos; a really fair figure needs new ones.

Most answers come with the photos; 171 were read from the photos by an AI model, and the 102 `ee` photos have none. They are not always right: hotel and rental papers name the arrival, departure or print date without a pattern, and only some photos have all three values.

## Reading the photos again

A change to what happens before the rules (preparing the image, the ML Kit version) needs new words. `gh workflow run lab.yml --ref <branch>` downloads the photos and reads them with the app in an emulator; each artifact holds the `.words` of a part of them (kept one day).

## Where the photos come from

`ids.txt` names them; `fetch.py` downloads them. The repository holds only the text read from them and the answers. All three sets are published under the MIT license:

| In `ids.txt` | Source |
|---|---|
| `rb/` | [T0rl/ReceiptBench](https://huggingface.co/datasets/T0rl/ReceiptBench) |
| `dj/` | [docjay131/receipts-ocr-dataset](https://huggingface.co/datasets/docjay131/receipts-ocr-dataset) |
| `ee/` | [ExpressExpense.com](https://expressexpense.com/blog/free-receipt-images-ocr-machine-learning-dataset/) |

Never add the owner's own receipts.

## Results of step ⑥

On 1,099 photos never used for tuning, of which 198 come from sources that are not in this pack. "Before" is the app before the tuning; the seven last fixes are not in the figures. A total counts only where the answer is not 0 (hotel papers whose balance is paid), a name also when a letter or two differ. "Unmarked" are the values shown without "?".

| | Before | After |
|---|---|---|
| Totals right | 75 % | 82 % |
| Unmarked totals right | 96.0 % | 97.6 % |
| Dates right | 62 % | 66 % |
| Unmarked dates right | 82.8 % | 90.3 % |
| Names right | 64 % | 71 % |

Of 35 unmarked totals that differed from the answer, 22 had a wrong answer. Of 56 such dates, 29 were day-first dates from outside the US.

## What was tried

Scores in this part are on 1,374 tuning photos (`dev` and 532 that are not in this pack), of which 1,217 have a total, 915 a date and 1,137 a name.

Kept:

- Enlarging the photo 2x within 12 MP before ML Kit: totals 984 → 1,019. 3x gave 1,007, 4x 1,011.
- Reading pages at least three times as long as wide in overlapping pieces. On the 39 longest, ML Kit found about 6,000 characters in the whole page and 306,000 in the pieces; names 3 → 28 of 38, dates 2 → 14 of 39.
- Repairing misread labels and amounts; a total is marked only when its number was repaired and nothing confirms it.
- A total below the subtotal is replaced by the subtotal plus taxes and tips, unless something was taken off: totals 1,025 → 1,035. Wider conditions broke 4 to 25 right ones.
- Shop name: rows whose mean ML Kit confidence is below 0.45 are left out (flat from 0.42 to 0.5): right 675 → 695, wrong 423 → 387.
- Dates are marked on stay and rental papers with several dates, or when only an expiry date is printed: unmarked ones 617 of 715 right → 553 of 603.

Rejected:

- Shop name scored by the address or phone below it: 665 → 630. By text height: as many worse as better. A list of 93 chains, or a name printed twice: no gain or worse.
- Totals: letters inside numbers ("$1O2.00"), letters for the last decimal, item sums as proof: 0 or ±1.
- Dates by purpose ("Transaction date" first): no change. ML Kit's confidence for totals or dates: useless.
- Sharpening, contrast, levelling, reading twice and voting: no gain, or 40 % more readings.

What is left is mostly text that ML Kit misreads or does not find, and names printed as logos.
