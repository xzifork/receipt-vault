---
name: pr
description: Deliver a Receipt Vault step as a pull request and see it through to the squash-merge - checks, PR description with the manual test, CI, the owner's device test, ticking the roadmap, merging. Use once a step's implementation has passed its reviews, and before any merge.
---

# Pull request

## Open

1. Run the required checks (CLAUDE.md) on the branch's final state; the reviews of the final diff are done and what they found is fixed.
2. Push the branch and open the PR. Its description includes:
   - **Manual test on device**: only what must be checked on the owner's phone and cannot be verified by automated tests: no optional steps, no re-testing of features verified in earlier PRs, no smoke test; "None" when nothing is left. When the step changes stored data (for example a schema upgrade), it has this one step: install over the previous build and open it; the list and the trash still hold the receipts, and an image opens.
   - The review findings left unresolved or disputed, if any.
3. After every push, confirm GitHub Actions is green; if it is red, fix it until green.
4. Tell the owner the device test steps and stop.

## Owner's answer

- A problem: spawn a subagent to fix it on the same branch, then continue from step 3.
- Approval: merge (below), then start the next step.

## Merge

Always a squash-merge, with CI green on the last commit. Before any merge:

- A step's PR gets one last commit that ticks the step in `docs/ROADMAP.md` and updates the status line at the top of CLAUDE.md.
- Check item by item in the conversation that the owner explicitly answered every open question about the PR; never assume an answer.

A PR whose manual test says "None" (docs, license or tooling only) is merged by the coordinator without waiting for the owner's approval, once the reviews left nothing unresolved; then the owner is told.
