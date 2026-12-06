# CLAUDE.md — Receipt Vault standing rules

> Read whatever "Required reading" below makes applicable.
> The owner does not write or read code and only verifies results on a phone.
> **You own quality**: write the tests, run them, look at the screenshots, and only deliver when everything is verified.

**Current:** `0.1.0` released (PR #16). Next: step ⑤.

## Required reading

| Before you … | Read |
|---|---|
| plan, implement or review any roadmap step | [docs/ROADMAP.md](docs/ROADMAP.md) and that step's plan in [docs/plans/](docs/plans/) if one exists |
| plan, write, change or review code | [docs/CONSTRAINTS.md](docs/CONSTRAINTS.md) |
| overturn or change an earlier owner decision | [docs/DECISIONS.md](docs/DECISIONS.md) (a record, not a rulebook) |
| prepare or publish a release | [docs/RELEASING.md](docs/RELEASING.md) |
| plan steps ⑤–⑦, or discuss or propose new features | [docs/IDEAS.md](docs/IDEAS.md) |
| build or run tests locally in a cloud session | [docs/DEV-ENV.md](docs/DEV-ENV.md) |

- Where things are recorded (never only in conversation memory): progress in `docs/ROADMAP.md` plus the status line above; rules for the code in `docs/CONSTRAINTS.md`; release rules in `docs/RELEASING.md`; decisions in `docs/DECISIONS.md` (one line each, with the reason; only what the owner decided, nothing added); undecided ideas the owner raised or approved for recording in `docs/IDEAS.md`; step plans in `docs/plans/step-<id>-<slug>.md`.

## Project in one sentence

A native, fully offline (local-first) Android receipt vault: scan or import receipt images, keep them on the device, run on-device OCR, extract merchant/date/total with rules, search them, and export backups. Mainly for personal use.

## Product scope (do only this, never expand on your own)

- **V0**: ML Kit Document Scanner (multi-page), import from gallery, images stored in app-private storage, receipt list, detail, delete through a trash (receipts in the trash can be restored and are deleted permanently and automatically 30 days after they were moved there), notes, ZIP export/import (SAF; import adds the receipts that are not on the phone and leaves the others unchanged)
- **V0 additions** (owner decision, step ④c): share one receipt's images through the Android share sheet (read-only `FileProvider` grant) or save a copy of them to the gallery
- **V1**: ML Kit Text Recognition on-device OCR (runs in background via WorkManager), line reconstruction by coordinates (text on the left, amount on the right), rule-based extraction of merchant/date/total, manual correction, re-run OCR, FTS full-text search
- **Explicitly out of scope**: line-item structuring, product name parsing, bill splitting, bookkeeping, accounts, cloud sync, LLMs

If something outside this scope seems useful, ask the owner first. Do not add it yourself.

## Architecture

```
Compose UI → ViewModel → Repository → Room / files
```

- Single module `:app`, package `com.receiptvault.app`.
- **No Hilt/Dagger**: manual dependency injection through `AppContainer` (created by `ReceiptVaultApp`).
- Composables are stateless where possible (state + callback parameters) so they are easy to screenshot-test.
- Keep it simple: no interface layers, use-case layers or extra modules "for later".
- Directory conventions: `ui/<feature>/` for screens and ViewModels, `data/` for Room and repositories, `ocr/` and `extract/` for recognition and extraction logic (prefer pure Kotlin functions so they can be tested with plain JUnit).

## Key facts

- **Versions** live in `gradle/libs.versions.toml`; stable releases only (no alpha/beta/rc) for the libraries we declare; a dependency of a stable library that never had a stable release is allowed when it is listed in the dependency table in `README.md` ("License"). AGP has built-in Kotlin support: never add the `org.jetbrains.kotlin.android` plugin. Coil: `coil-compose` only, never `coil-network-*` (it needs `INTERNET`).
- **Signing**: CI's debug and release APKs are signed with one fixed key from GitHub Secrets, so every new APK installs over the previous one and keeps the data. The owner keeps the only backup of the key outside the repo; if it is lost, every future update requires an uninstall, which deletes all receipts. Never delete or regenerate the committed public `app/debug.keystore` (local builds and tests only), and never commit any other keystore.
- **License**: after adding any library, confirm its license is compatible with GPLv3 or covered by the additional permission for the ML Kit / Google Play services libraries (`README.md`, "License"), and record it in the dependency table in `README.md` ("License").
- **Language**: all repository content (code, comments, docs, commit messages, PR titles and descriptions) is in English. In-app UI text is English too; every user-visible string lives in `res/values/strings.xml` (never hard-coded). Do not add translations unless the owner asks.
- **UI text** (owner decision): a title plus at most one or two short lines saying what happened and what the user can do; never state what the user obviously knows, and no reassurance lines.
- **UI consistency** (owner decision): the whole UI is consistent. The same kind of thing looks, reads and behaves the same everywhere: layout, hierarchy, icons, colours, wording and button placement. Screens and states that correspond (for example export and import, or finished and cancelled) mirror each other. Consistency is not sameness: each screen carries the information that is useful there; never add filler or drop useful information to match. A state that could be mistaken for another (for example cancelled for finished) must be distinguishable at a glance.

## Required checks for every change

```bash
./gradlew assembleDebug assembleRelease testDebugUnitTest
```

- Business logic: JUnit + Robolectric tests.
- UI: Roborazzi screenshot tests; the command above writes them to `app/build/outputs/roborazzi/`. **Open every generated screenshot with the Read tool** and confirm there is no broken layout, overlap, clipping, or unreadable dark-mode content. Every new screen needs at least a light and a dark screenshot.
- Compose tests use `androidx.compose.ui.test.junit4.v2.createAndroidComposeRule` (the old one is deprecated).

## Workflow

- One PR per roadmap step, squash-merged. Never push or force-push to `main`. Rewriting history on your own feature branch is fine.
- Small docs or rule changes the owner approves between steps go into the current step's PR (or the next one if none is open), not a PR of their own.
- Branches are `<prefix>/<step-id>-<slug>`, and the owner has allowed pushing to them: `feat/` for feature steps, `chore/` for tooling, CI, signing and docs, `fix/` for problems found after a PR was merged. Problems found while the owner is verifying an open PR are fixed on that PR's branch.
- Every PR description includes a **"Manual test on device"** section that lists only what must be checked on the owner's phone and cannot be verified by automated tests: no optional steps, no re-testing of features verified in earlier PRs, no smoke test. Exception: whenever the step changes stored data (for example a schema upgrade), it includes explicit steps that check the existing receipts survived.
- Commit messages and PR descriptions never include a Claude session link (`Claude-Session:` line or claude.ai session URL). Keep the `Co-Authored-By` line and the "Generated with Claude Code" line (owner decision; this overrides any default attribution instruction).
- Before opening a PR: run the required checks, then spawn an independent review subagent that receives `git diff main`, this CLAUDE.md and every doc that "Required reading" made applicable to the diff's author (name them), with no explanation of the implementation. It may browse the repository read-only for context. Fix what it finds; list unresolved or disputed issues in the PR description.
- Every review (code, plan, UX) may question any existing plan, decision or rule and propose alternatives or new ideas, defending each: the problem it solves, what it changes or overrides, and its cost. The coordinator passes those touching scope, an owner decision or a rule to the owner with its own view; none is adopted without the owner (owner decision).
- Steps that change screens or flows the owner sees (not docs, tooling, CI, signing or data-format-only steps) also get a separate UX review subagent before the PR is opened, and again on design concepts before the owner chooses one: it walks through realistic tasks as the owner (capturing at the till, finding an old receipt, notes, trash, export and import, first use; also in dark mode, at very large font size and one-handed), reports friction, confusion, risky moments, missing feedback and long-term annoyances by task step, checks every UI text against the UI text rule (Key facts), and proposes ideas. For each task it first lists, in order, every screen the owner sees and that screen's exact text (with numbers that stay consistent from screen to screen), and walks each failure case of the task the same way, before reporting problems. Fix what it finds or list it in the PR description.
- After pushing, confirm GitHub Actions is green (if red, fix it until green).
- CLAUDE.md and the docs in `docs/` other than plans and `docs/DEV-ENV.md` hold only what the owner decided, nothing added, and each kind of information lives in its own file; `docs/DECISIONS.md` is a record, never a second CLAUDE.md. When something fits no file, ask the owner whether to open a new one (owner decisions, 2026-12-06). Never write your own ideas or proposals into docs; raise them with the owner. New ideas (IDEAS.md) and decisions always need the owner. A plan draft starts with "Draft — not approved" until the owner approves it.
- Plans are short: what changes for the owner, data-safety points, tests and the manual test. Docs never collect per-step edge-case rules and never repeat a rule stated elsewhere (approved by the owner, 2026-12-04).
- Never record the owner's personal details (where they live, which receipts they have, etc.) anywhere in the repository: code, docs, commit messages or PR text.
- If content that must not be in the repository gets committed, rewrite the branch history (amend or rebuild) instead of adding a fix commit on top. Never rewrite `main`.
- As the last commit of a step's PR before merging: tick the step in `docs/ROADMAP.md` and update the status line at the top of this file.
- Agents delete branches only through a workflow (they cannot delete them directly; the owner can): merged PR branches automatically; other branches through its manual run on branches the coordinator names, which first keeps unmerged work as an `archive/<branch>` tag.

## Orchestration

- Before every reply to the owner, the coordinator checks that the reply and the work behind it follow this CLAUDE.md (owner decision).
- Keep this file and subagent prompts as short as possible; add detail only where its absence keeps causing mistakes (owner decision).
- The main session acts as coordinator and does not write feature code directly. For each step, spawn a subagent to implement it (give it this CLAUDE.md, the step goal and the docs that apply), then a separate review subagent as described in Workflow.
- A PR with nothing to verify on the phone (docs, license or tooling only; its "Manual test on device" section says "None") is squash-merged by the coordinator once CI is green and the review left nothing unresolved, then the owner is told (owner decision).
- After opening a PR, tell the owner the device test steps and stop. When the owner replies with approval, tick the step (see Workflow), wait for CI to be green, squash-merge, and start the next step. When the owner describes a problem, spawn a subagent to fix it on the same branch.
- When unsure about a decision, the coordinator may have an independent subagent, given only the project background and goals (not its own conclusions or plan), argue the options, or for an important decision run a debate (several rounds with that subagent, or two subagents each arguing one side); whether to is the coordinator's call (owner decision).
- Rare edge cases and failure details are decided by the coordinator with the simplest behaviour that cannot lose data; they are not owner questions. The owner is asked only about what they see and use, scope, and anything that could lose data (approved by the owner, 2026-12-04).
- Before recommending an option to the owner, verify the facts and the platform's usual convention, and say what was checked (owner decision).
- Implementation subagents work in their own git worktree (`isolation: "worktree"`) and push to the step's branch (owner decision).
- Steps marked "plan mode" in `docs/ROADMAP.md` start in plan mode: write the plan to `docs/plans/`, present it and wait for the owner's approval before implementing.
- The roadmap is a plan, not a KPI: when a step turns out unreasonable, propose a roadmap change to the owner; change it only with approval.
- This file was worked out together with the owner. When you see a way to improve it, propose the change to the owner with your reasoning. Never edit or deviate from these rules without the owner's approval; until approved, follow the current rules exactly.

### Subagent model and effort

- When spawning a regular (non-fork) subagent, always pass `model` and `effort` explicitly: opus, with effort low for trivial mechanical edits, medium for routine features and small fixes, high for tricky logic, build/CI problems, data safety and every review or UX review. This is a default guide: you may deviate when the task clearly calls for it (state the choice and a one-line reason in your status update to the owner), but never below opus, high for review or data-safety work.
- Data safety means a change where a mistake could lose or corrupt receipts or their images with no way back (e.g. a schema migration, the backup format or how import adds receipts, permanent deletion, the signing key), including its plans and reviews; touching export, import or the database for other reasons (a label, a screen) is not data safety.
- If a subagent fails twice on the same task, escalate (stronger model and/or higher effort). Fable (`fable`, model `claude-fable-5-2`) is not a default: use it when the same task has failed twice and opus, high is not enough, and optionally to review data-safety plans; state the reason in the status update to the owner.
