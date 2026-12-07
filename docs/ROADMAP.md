# Roadmap

Each step is one PR. A new session picks up a step in progress from the open PRs (`gh pr list`), the step branches (`git branch -r`) and the first line of the step's plan, which says whether the owner has approved it.

## Done

- [x] **① Skeleton** (PR #1)
- [x] **①b Fixed release-style signing key** (PR #2)
- [x] **② Scan + save** (PR #3)
- [x] **③ Detail / notes / delete** (PR #4)
- [x] **③a Gallery import** (PR #5)
- [x] **③c Trash** (PR #6)
- [x] **④ ZIP export / restore (SAF)** (PR #7)
- [x] **License** (PR #9)
- [x] **④b UI polish** (PR #10)
- [x] **④c Share a receipt** (PR #11)
- [x] **④f Simplify** (PR #15)

## Next

- [ ] **Next session:** run `/simplify` over the whole codebase (behaviour unchanged), reviewed, as its own PR on branch `chore/simplify-codebase`, before step ⑤
- [ ] **⑤ Background OCR + line reconstruction** — needs a plan
- [ ] **⑥ Merchant / date / total extraction + manual correction** — needs a plan
- [ ] **⑦ FTS full-text search** — needs a plan
