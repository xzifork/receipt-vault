---
name: pr
description: Open, deliver and merge a pull request. Use for every PR, before any merge.
---

1. Before opening: the required checks pass, the `reviewer` has reviewed the changes (and the `ux-reviewer` the screenshots when screens changed), and the `implementer` has fixed the findings that hold up.
2. Open the PR. Its description has a **Manual test on device** section with only what automated tests cannot verify: no optional steps, no re-testing of earlier PRs, no smoke test; "None" if nothing is left. When stored data changes, it also has this one step: install over the previous build and open it; the list and the trash still hold the receipts, and an image opens. List each review finding not fixed, with a one-line reason.
3. Subscribe to the PR's activity (`subscribe_pr_activity`), so CI results and comments come to you instead of being polled. After every push, CI must be green; the `implementer` fixes it until it is.
4. Tell the owner the device test steps with the link to the CI run whose APK to install, and stop. A problem: the `implementer` fixes it on the same branch. Approval: merge, then start the next step.

**Merge**: before any merge, check item by item that the owner explicitly answered every open question about the PR; never assume an answer. A step's PR first gets a last commit that ticks the step in `docs/ROADMAP.md` and deletes the plan's design-concept images. Merge with `gh pr merge --squash`. A PR whose manual test is "None" needs no approval: merge it once that check holds and the reviews left nothing unresolved, then tell the owner.
