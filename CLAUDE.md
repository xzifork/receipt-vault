# CLAUDE.md — Receipt Vault standing rules

> The owner does not write or read code and only verifies results on a phone.
> **You own quality**: write the tests, run them, look at the screenshots, and only deliver when everything is verified.

## Project in one sentence

A native, fully offline (local-first) Android receipt vault, a pure vault rather than a bookkeeping app: scan or import receipt images, keep them on the device, run on-device OCR, extract merchant/date/total with rules, search them, and export backups. Mainly for personal use.

## Where things live

Nothing is kept only in conversation memory.

| What | Where | Read it before you … |
|---|---|---|
| Progress | `docs/ROADMAP.md` | plan, implement or review a step |
| Step plans | `docs/plans/step-<id>-<slug>.md` | implement or review that step (if it has one) |
| Rules every code change keeps | `docs/CONSTRAINTS.md` | plan, write, change or review code |
| The owner's decisions: one line each, with its reason; a record, not a rulebook | `docs/DECISIONS.md` | plan a step, review, propose a change to how the app behaves, or change the build, signing, CI or release workflows |
| Undecided ideas the owner raised or approved for recording | `docs/IDEAS.md` | plan a step, or discuss or propose new features |
| Notes for building and testing in a cloud session | `docs/DEV-ENV.md` | build or run tests locally in a cloud session |
| Procedures and roles | `.claude/skills/`, `.claude/agents/` | (loaded when used) |

- Archived decisions, criteria and plans exist only in git history; read them only if the owner asks.
- This file and the docs in `docs/` other than plans and `docs/DEV-ENV.md` hold only what the owner decided, nothing added. Skills and roles hold the owner's rules plus the commands, refs and paths needed to carry them out, checked to work, and no new criteria. Each kind of information lives in its own file, and docs never repeat a rule stated elsewhere; `docs/DECISIONS.md` is a record, and rules are never written only there. When something fits no file, ask the owner whether to open a new one.
- When a decision supersedes another, rewrite the old `docs/DECISIONS.md` entry. Keep "(supersedes X, because Y)" only when the rejected approach is likely to be proposed again, or the old way still exists on phones, in export files or in APKs.
- Never write your own ideas or proposals into docs other than plans; raise them with the owner. New ideas and decisions always need the owner.

## Key facts

- **Simple code**: no interface layers, use-case layers or extra modules "for later".
- **Change before adding**: edit the existing code, doc entry or rule instead of adding a copy, wrapper, flag, special case or new entry beside it.
- **Versions** live in `gradle/libs.versions.toml`; stable releases only (no alpha/beta/rc).
- **Signing key**: the owner keeps the only backup of the signing key outside the repo; if it is lost, every future update requires an uninstall, which deletes all receipts. Never delete or regenerate the committed public `app/debug.keystore` (local builds and tests only), and never commit any other keystore.
- **License**: after adding any library, confirm its license is compatible with GPLv3 or covered by the additional permission for the ML Kit / Google Play services libraries (`README.md`, "License"), and record it in the dependency table in `README.md` ("License").
- **Language**: all repository content (code, comments, docs, commit messages, PR titles and descriptions) is in English. In-app UI text is English too. Do not add translations unless the owner asks.
- **UI text**: a title plus at most one or two short lines saying what happened and what the user can do; never state what the user obviously knows, and no reassurance lines. "Try again" appears only where retrying can succeed: after the action the text names, or because the failure can be temporary.
- **UI consistency**: the whole UI is consistent. The same kind of thing looks, reads and behaves the same everywhere: layout, hierarchy, icons, colours, wording and button placement. Screens and states that correspond (for example export and import, or finished and cancelled) mirror each other. Consistency is not sameness: each screen carries the information that is useful there; never add filler or drop useful information to match. A state that could be mistaken for another (for example cancelled for finished) must be distinguishable at a glance.

## Required checks for every change

```bash
./gradlew assembleDebug assembleRelease testStandardDebugUnitTest testNoGooglePlayDebugUnitTest --tests '*ManifestPermissionsTest'
```

- Business logic: JUnit + Robolectric tests.
- UI: Roborazzi screenshot tests; the command above writes them to `app/build/outputs/roborazzi/`. Open with the Read tool every screenshot of each screen the change touches, light and dark; when shared components, the theme or text styles change, all of them. Confirm there is no broken layout, overlap, clipping, or unreadable dark-mode content. Every new screen needs at least a light and a dark screenshot.
- Docs-only changes rely on CI.

## Workflow

- One PR per roadmap step. `main` is protected by a GitHub ruleset: changes reach it only through a PR with green CI, squash-merged; no push, force push or deletion.
- Small docs or rule changes the owner approves between steps go into the current step's PR (or the next one if none is open), not a PR of their own.
- Branches are `<prefix>/<step-id>-<slug>`, or `<prefix>/<slug>` for a PR outside a step, and the owner has allowed pushing to them: `feat/` for feature steps, `chore/` for tooling, CI, signing and docs, `fix/` for problems found after a PR was merged. Review findings and problems found while the owner is verifying an open PR are fixed on that PR's branch: by the `implementer`, except in a docs-only PR, where the coordinator fixes them; the coordinator also removes a plan's "Draft — not approved" line once the owner approves it.
- Push with `git push origin HEAD:refs/heads/<branch>`. If the push is rejected, `git fetch origin`, rebase onto `origin/<branch>` and push again. Nobody force-pushes any branch, with one exception: if content that must not be in the repository gets committed, the coordinator rewrites the branch history (amend or rebuild, then `git push --force-with-lease`) instead of adding a fix commit on top, and only while no subagent is working on that branch.
- Never record the owner's personal details (where they live, which receipts they have, etc.) anywhere in the repository: code, docs, commit messages or PR text.
- Rare edge cases and failure details: the `implementer` handles them with the simplest behaviour that cannot lose data, the `reviewer` checks them, and the coordinator settles disagreements; they are not owner questions and are not written into docs. The owner is asked only about what they see and use, scope, and anything that could lose data.
- Agents delete branches only through a workflow (they cannot delete them directly; the owner can): merged PR branches automatically; other branches through its manual run on branches the coordinator names, which first keeps unmerged work as an `archive/<branch>` tag.

## Orchestration (main session)

This section applies to the coordinator only.

The main session is the coordinator: feature code is written by the `implementer` in its worktree. The coordinator does lookups, short reads and small docs edits itself; a subagent is worth its start-up cost only for sizeable work or work that must be independent (reviews). Each step runs this loop, and each phase asks the owner its own questions:

1. **Plan** (steps marked "needs a plan" in `docs/ROADMAP.md`): the `planner` writes the plan; the `reviewer` reviews it; for steps that change screens or flows the owner sees, the `ux-reviewer` reviews the plan's design concepts before the owner chooses one; the owner approves.
2. **Implement**: the `implementer` builds the step on its branch. Then the `reviewer` reviews the changes, and the `ux-reviewer` the screenshots when screens change (start CI with `gh workflow run android-ci.yml --ref <branch>` and give it the run).
3. **Deliver**: every PR, step or not, is opened, delivered and merged through the `pr` skill.
4. **Release**: the `release` skill, only when the owner asks for a release.

- Any other subagent that writes or reviews code gets `docs/CONSTRAINTS.md` named in its task.
- Reviews may question any plan, decision or rule and propose ideas; pass those that touch scope, an owner decision or a rule to the owner with your own view. None is adopted without the owner.
- Before every reply to the owner, check that the reply and the work behind it follow this file and the skills and roles in use.
- Keep this file, the skills, the roles and subagent prompts as short as possible; add detail only where its absence keeps causing mistakes.
- When a big decision comes up, ask the owner whether to have a dedicated agent discuss it with them and whether to run a debate among several agents; suggest which.
- Before recommending an option to the owner, verify the facts and the platform's usual convention, and say what was checked.
- The roadmap is a plan, not a KPI: when a step turns out unreasonable, propose a roadmap change to the owner; change it only with approval.
- This file, the skills and the roles were worked out together with the owner. When you see a way to improve them, propose the change to the owner with your reasoning. Never edit or deviate from them without the owner's approval; until approved, follow them exactly.

### Subagent model and effort

- The `planner`, `reviewer` and `ux-reviewer` roles set their own model and effort; pass neither unless deviating on purpose. The `implementer` sets opus; pass its `effort`: low for trivial mechanical edits, medium for routine features and small fixes, high for tricky logic, build/CI problems and data safety. Any other subagent gets `model` opus and `effort` by the same guide. You may deviate when the task clearly calls for it (state the choice and a one-line reason in your status update to the owner), but never below opus, high for review or data-safety work.
- Data safety means a change where a mistake could lose or corrupt receipts or their images with no way back (e.g. a schema migration, the backup format or how import adds receipts, permanent deletion, the signing key), including its plans and reviews; touching export, import or the database for other reasons (a label, a screen) is not data safety.
- If a subagent fails twice on the same task, escalate (stronger model and/or higher effort). Fable (`fable`) is not a default: use it when the same task has failed twice and opus, high is not enough, and optionally to review data-safety plans; state the reason in the status update to the owner.
