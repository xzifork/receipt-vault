# CLAUDE.md — Receipt Vault standing rules

> The owner does not write or read code and only verifies results on a phone.
> **You own quality**: write the tests, run them, look at the screenshots, and only deliver when everything is verified.

**Current:** `0.1.0` released (PR #16). Next: step ⑤.

## Project in one sentence

A native, fully offline (local-first) Android receipt vault: scan or import receipt images, keep them on the device, run on-device OCR, extract merchant/date/total with rules, search them, and export backups. Mainly for personal use.

## Where things live

Nothing is kept only in conversation memory.

| What | Where | Read it before you … |
|---|---|---|
| Progress | `docs/ROADMAP.md` and the status line above | plan, implement or review a step |
| Step plans | `docs/plans/step-<id>-<slug>.md` | implement or review that step (if it has one) |
| Rules every code change keeps | `docs/CONSTRAINTS.md` | plan, write, change or review code |
| The owner's decisions: one line each, with its reason; a record, not a rulebook | `docs/DECISIONS.md` | review a plan or a change, or overturn or change an earlier owner decision |
| Undecided ideas the owner raised or approved for recording | `docs/IDEAS.md` | plan a step, or discuss or propose new features |
| Notes for building and testing in a cloud session | `docs/DEV-ENV.md` | build or run tests locally in a cloud session |
| Procedures and roles | `.claude/skills/`, `.claude/agents/` | (loaded when used) |

- This file, the skills and roles, and the docs in `docs/` other than plans and `docs/DEV-ENV.md` hold only what the owner decided, nothing added. Each kind of information lives in its own file, and docs never repeat a rule stated elsewhere; `docs/DECISIONS.md` is a record, and rules are never written only there. When something fits no file, ask the owner whether to open a new one.
- Never write your own ideas or proposals into docs; raise them with the owner. New ideas and decisions always need the owner.

## Key facts

- **Simple code**: no interface layers, use-case layers or extra modules "for later".
- **Versions** live in `gradle/libs.versions.toml`; stable releases only (no alpha/beta/rc).
- **Signing key**: the owner keeps the only backup of the signing key outside the repo; if it is lost, every future update requires an uninstall, which deletes all receipts. Never delete or regenerate the committed public `app/debug.keystore` (local builds and tests only), and never commit any other keystore.
- **License**: after adding any library, confirm its license is compatible with GPLv3 or covered by the additional permission for the ML Kit / Google Play services libraries (`README.md`, "License"), and record it in the dependency table in `README.md` ("License").
- **Language**: all repository content (code, comments, docs, commit messages, PR titles and descriptions) is in English. In-app UI text is English too. Do not add translations unless the owner asks.
- **UI text**: a title plus at most one or two short lines saying what happened and what the user can do; never state what the user obviously knows, and no reassurance lines. "Try again" appears only where retrying can succeed: after the action the text names, or because the failure can be temporary.
- **UI consistency**: the whole UI is consistent. The same kind of thing looks, reads and behaves the same everywhere: layout, hierarchy, icons, colours, wording and button placement. Screens and states that correspond (for example export and import, or finished and cancelled) mirror each other. Consistency is not sameness: each screen carries the information that is useful there; never add filler or drop useful information to match. A state that could be mistaken for another (for example cancelled for finished) must be distinguishable at a glance.

## Required checks for every change

```bash
./gradlew assembleDebug assembleRelease testDebugUnitTest
```

- Business logic: JUnit + Robolectric tests.
- UI: Roborazzi screenshot tests; the command above writes them to `app/build/outputs/roborazzi/`. **Open every generated screenshot with the Read tool** and confirm there is no broken layout, overlap, clipping, or unreadable dark-mode content. Every new screen needs at least a light and a dark screenshot.

## Workflow

- One PR per roadmap step, squash-merged. Never push or force-push to `main`. Rewriting history on your own feature branch is fine.
- Small docs or rule changes the owner approves between steps go into the current step's PR (or the next one if none is open), not a PR of their own.
- Branches are `<prefix>/<step-id>-<slug>`, and the owner has allowed pushing to them: `feat/` for feature steps, `chore/` for tooling, CI, signing and docs, `fix/` for problems found after a PR was merged. Problems found while the owner is verifying an open PR are fixed on that PR's branch.
- Never record the owner's personal details (where they live, which receipts they have, etc.) anywhere in the repository: code, docs, commit messages or PR text.
- If content that must not be in the repository gets committed, rewrite the branch history (amend or rebuild) instead of adding a fix commit on top. Never rewrite `main`.
- Agents delete branches only through a workflow (they cannot delete them directly; the owner can): merged PR branches automatically; other branches through its manual run on branches the coordinator names, which first keeps unmerged work as an `archive/<branch>` tag.

## Orchestration

The main session is the coordinator and does not write feature code itself. Each step runs this loop, and each phase asks the owner its own questions:

1. **Plan** (steps marked "plan mode" in `docs/ROADMAP.md`): the `planner` writes the plan (`step-plan` skill); the `reviewer` reviews it; for steps that change screens or flows the owner sees, the `ux-reviewer` reviews the plan's design concepts before the owner chooses one; the owner approves.
2. **Implement**: an implementation subagent works in its own git worktree (`isolation: "worktree"`) and pushes to the step's branch; give it this file, the step goal and the docs that apply. Then the `reviewer` reviews the diff, and the `ux-reviewer` the screenshots when screens change (give it the screenshot folder, or start the CI workflow on the branch and give it the run). Fix what they find.
3. **Deliver**: the `pr` skill. Every PR, step or not, is opened, delivered and merged through the `pr` skill.
4. **Release**: the `release` skill, only when the owner asks for a release.

- Reviews may question any plan, decision or rule and propose ideas; pass those that touch scope, an owner decision or a rule to the owner with your own view. None is adopted without the owner.
- Before every reply to the owner, check that the reply and the work behind it follow this file and the skills in use.
- Keep this file, the skills, the roles and subagent prompts as short as possible; add detail only where its absence keeps causing mistakes.
- When unsure about a decision, the coordinator may have an independent subagent, given only the project background and goals (not its own conclusions or plan), argue the options, or for an important decision run a debate (several rounds with that subagent, or two subagents each arguing one side); whether to is the coordinator's call.
- Rare edge cases and failure details are decided by the coordinator with the simplest behaviour that cannot lose data; they are not owner questions. The owner is asked only about what they see and use, scope, and anything that could lose data.
- Before recommending an option to the owner, verify the facts and the platform's usual convention, and say what was checked.
- The roadmap is a plan, not a KPI: when a step turns out unreasonable, propose a roadmap change to the owner; change it only with approval.
- This file, the skills and the roles were worked out together with the owner. When you see a way to improve them, propose the change to the owner with your reasoning. Never edit or deviate from them without the owner's approval; until approved, follow them exactly.

### Subagent model and effort

- When spawning a regular (non-fork) subagent, always pass `model` and `effort` explicitly (for the `reviewer`, `ux-reviewer` and `planner` roles pass neither, so their own settings apply, unless deviating on purpose): opus, with effort low for trivial mechanical edits, medium for routine features and small fixes, high for tricky logic, build/CI problems, data safety and every review or UX review. This is a default guide: you may deviate when the task clearly calls for it (state the choice and a one-line reason in your status update to the owner), but never below opus, high for review or data-safety work.
- Data safety means a change where a mistake could lose or corrupt receipts or their images with no way back (e.g. a schema migration, the backup format or how import adds receipts, permanent deletion, the signing key), including its plans and reviews; touching export, import or the database for other reasons (a label, a screen) is not data safety.
- If a subagent fails twice on the same task, escalate (stronger model and/or higher effort). Fable (`fable`, model `claude-fable-5-2`) is not a default: use it when the same task has failed twice and opus, high is not enough, and optionally to review data-safety plans; state the reason in the status update to the owner.
