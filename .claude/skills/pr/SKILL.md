---
name: pr
description: Open, deliver and merge a pull request. Use for every PR, before any merge.
---

1. The branch passes the required checks and its reviews are done and fixed.
2. Open the PR. Its description has a **Manual test on device** section with only what automated tests cannot verify: no optional steps, no re-testing of earlier PRs, no smoke test; "None" if nothing is left. When stored data changes, it has one step: install over the previous build and open it; the list and the trash still hold the receipts, and an image opens. List any review findings left unresolved.
3. After every push, CI must be green; fix it until it is.
4. Tell the owner the device test steps and stop. A problem: fix it on the same branch. Approval: merge.

**Merge**: squash, with CI green. A step's PR first gets a last commit that ticks the step in `docs/ROADMAP.md` and updates CLAUDE.md's status line. Before any merge, check item by item that the owner explicitly answered every open question about the PR; never assume an answer. A PR whose manual test is "None" needs no approval: merge it once that check holds and the reviews left nothing unresolved, then tell the owner.
