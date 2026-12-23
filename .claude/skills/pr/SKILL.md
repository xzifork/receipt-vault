---
name: pr
description: Open, deliver and merge a pull request. Use for every PR, before any merge.
---

1. On the branch, without a PR: the required checks pass, the `reviewer` has reviewed the changes (and the `ux-reviewer` the screenshots when screens changed), the findings that hold up are fixed, and CI is green on the last commit (`gh workflow run android-ci.yml --ref <branch>`).
2. Tell the owner the device test steps, with the link to the CI run whose APK to install, and stop: only what automated tests cannot verify, no optional steps, no re-testing of earlier PRs, no smoke test; "None" if nothing is left. When stored data changes, one step is: install over the previous build and open it; the list and the trash still hold the receipts, and an image opens. A problem: have it fixed on the branch, then repeat steps 1 and 2.
3. Open the PR only when it is ready to merge: steps 1 and 2 are done, the owner's device test included. Its description has the test steps as **Manual test on device** and lists each review finding not fixed, with a one-line reason.
4. Subscribe to the PR's activity (`subscribe_pr_activity`), so CI results and comments come to you instead of being polled. CI must be green; have it fixed until it is. Then merge and start the next step.

**Merge**: before any merge, check item by item that the owner explicitly answered every open question about the PR; never assume an answer. A step's PR first gets a last commit that ticks the step in `docs/ROADMAP.md` and deletes the plan's design-concept images. Merge with `gh pr merge --squash`. A PR whose manual test is "None" needs no approval: merge it once that check holds and the reviews left nothing unresolved, then tell the owner.
