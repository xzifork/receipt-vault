# Step ② handoff (coordinator TODO)

Read this before continuing step ② in a new session. Delete this file in the last commit before the step ② PR is merged.

## State
- Branch `feat/2-scan-save` holds WIP snapshots (single commit on top of main, replaced on every snapshot, never stacked).
- The step ② plan (`docs/plans/step-2-scan-save.md`) is approved by the owner. Implementation was in progress by an opus/xhigh subagent; check what is done against the plan's "Definition of done" before continuing.

## Remaining work, in order
1. Finish/verify the implementation: `./gradlew assembleDebug testDebugUnitTest` green, every screenshot opened and checked, APK has no INTERNET / ACCESS_NETWORK_STATE, datatransport backend meta-data removed, v1 schema JSON committed and pinned by the identity-hash test, versionCode from CI run number.
2. Apply the docs-review fixes (coordinator does these directly; docs are not feature code):
   - IDEAS.md: remove the "Offline constraint" section (already a decision in DECISIONS.md); move "keep modules from blocking multi-language, no language parameters now" into the ⑤/⑥/⑦ notes in ROADMAP.md.
   - CLAUDE.md required reading: IDEAS.md trigger becomes "before planning steps ④–⑦, or discussing/proposing new features". Add: "A reviewer reads every doc the author of the diff had to read."
   - ROADMAP.md: mark notes as "Decided:" vs "Input:"; drop inline status text (keep checkbox + plan link). Workflow keeps status only in the CLAUDE.md status line and ROADMAP checkboxes.
   - DECISIONS.md: remove reasons that the owner never gave (branch prefixes, subagent model/effort, roadmap-not-KPI, debug keystore) — keep the entries, marked "(owner decision)" where the owner decided. Mark "roadmap can change with owner approval; propose only when genuinely needed, not as a KPI" as an owner decision. Step-order entry: add "test data on the phone is still treated as real; constraint 8 applies".
   - Constraint 7: "Off-device backups only go through the in-app ZIP export". Constraint 8: remove step-specific wording ("step ② adds…"); say "a JUnit test (SchemaIdentityHashTest) pins it".
   - Step ② plan: rule (b) wording → "V0 features CLAUDE.md lists"; replace U+2011 non-breaking hyphens with ASCII "-".
   - Make sure the step ② decisions from the plan's DECISIONS section are recorded in DECISIONS.md.
3. Add two owner rules to CLAUDE.md (and DECISIONS.md as owner decisions):
   - Never record the owner's personal details (where they live, which receipts they have, etc.) anywhere in the repository.
   - If content that must not be in the repository gets committed, rewrite the branch history (amend/rebuild) instead of adding a fix commit on top; never rewrite `main`.
4. Spawn the independent review subagent (opus, high; gives it `git diff main`, CLAUDE.md and the docs CLAUDE.md requires). Fix findings.
5. Rebuild the branch into clean commits (e.g. "Restructure docs" + "Implement step 2"), push, open the PR (English, with "Manual test on device"). In the PR description list for explicit owner confirmation the hard-constraint changes the coordinator proposed and the owner delegated: constraint 1 wording ("fully offline" = our app; bundled ML Kit wording; removal procedure for any library), constraint 2 SAF export exception, constraint 8 additions (frozen schema once installed, identity hash, ADD COLUMN/rebuild-only migrations, pre-migration DB backup), step ⑦ in plan mode.
6. Wait for CI green, send the owner a push notification, stop. On owner approval: tick ② in ROADMAP.md, update the CLAUDE.md status line, delete this handoff file, wait for CI, squash-merge.

## Notes
- Owner usage was tight; keep subagent use minimal but never below opus/high for review or data-safety work.
- The owner's personal details must not appear in commits, PR text or docs.

## Step ③ planning (in progress)
- Draft plan: kept outside the repo until the step ③ branch is created (not approved yet).
- Owner answered: delete whole receipts only (no single-page delete or reordering in ③).
- Owner decided: imported photos use the photo's own capture time for `captured_at` when present, else the import time; `added_at` (time the receipt entered the app) is stored for every receipt (done in step ②, schema v1).
- Coordinator recommendation, to confirm with the owner in the ③ plan: defer `updated_at` to the first schema upgrade (backfill = `added_at`).
- Owner answered: ③ is split into ③ (detail, notes, delete) and ③a (gallery import); Maestro E2E is ③b; minSdk 30 (done in step ②).
