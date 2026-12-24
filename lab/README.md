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
- `unseen` (901): never looked at. Score them once, when a change is finished, and do not look at single photos. Once rules were tuned on them, they are used up.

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

