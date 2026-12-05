# CLAUDE.md — Receipt Vault standing rules

> Read this whole file at the start of every session, then whatever "Required reading" below makes applicable.
> The owner does not write or read code and only verifies results on a phone.
> **You own quality**: write the tests, run them, look at the screenshots, and only deliver when everything is verified.

**Current:** ④f Simplify done (PR #15); ④d removed, ④e cancelled (owner decisions). Next: the `0.1.0` release (settle how CI builds the release APK first), then step ⑤.

## Required reading

| Before you … | Read |
|---|---|
| plan, implement or review any roadmap step | [docs/ROADMAP.md](docs/ROADMAP.md) (that step's criteria and notes) and that step's plan in [docs/plans/](docs/plans/) if one exists |
| change an existing design, or make or propose a decision of that kind (schema, file layout, scope, signing, workflow, tooling) | [docs/DECISIONS.md](docs/DECISIONS.md) |
| plan steps ④–⑦, or discuss or propose new features | [docs/IDEAS.md](docs/IDEAS.md) |
| build or run tests locally in a cloud session | [docs/DEV-ENV.md](docs/DEV-ENV.md) |

- Review subagents follow the same reading rules: a reviewer reads every doc the author of the diff had to read. When spawning one, the coordinator names the docs that apply.
- Where things are recorded: progress in `docs/ROADMAP.md` plus the status line above; decisions in `docs/DECISIONS.md` (one line each, with the reason; owner decisions marked "(owner decision)", what an agent proposed and the owner accepted marked "(approved by the owner)"); undecided ideas the owner raised or approved for recording in `docs/IDEAS.md`; step plans in `docs/plans/step-<id>-<slug>.md`.

## Project in one sentence

A native, fully offline (local-first) Android receipt vault: scan or import receipt images, keep them on the device, run on-device OCR, extract merchant/date/total with rules, search them, and export backups. Mainly for personal use; may be open-sourced later (licensed GPL-3.0-or-later with an additional permission for the ML Kit / Google Play services libraries; see LICENSE).

## Product scope (do only this, never expand on your own)

- **V0**: ML Kit Document Scanner (multi-page), import from gallery, images stored in app-private storage, receipt list (sorted by transaction date), detail, delete through a trash (receipts in the trash can be restored and are deleted permanently and automatically 30 days after they were moved there), notes, ZIP export/import (SAF; import adds the receipts that are not on the phone and leaves the others unchanged)
- **V0 additions** (owner decision, step ④c): share one receipt's images through the Android share sheet (read-only `FileProvider` grant) or save a copy of them to the gallery
- **V1**: ML Kit Text Recognition on-device OCR (runs in background via WorkManager), line reconstruction by coordinates (text on the left, amount on the right), rule-based extraction of merchant/date/total, manual correction, re-run OCR, FTS full-text search
- **Explicitly out of scope**: line-item structuring, product name parsing, bill splitting, bookkeeping, accounts, cloud sync, LLMs

If something outside this scope seems useful, ask the owner first. Do not add it yourself.

## Hard constraints (any violation is a bug)

1. **Fully offline**: our app never requests `INTERNET` (nor `ACCESS_NETWORK_STATE`). "Fully offline" means our app has no network access; Google Play services, which runs the Document Scanner (it only exists as a Play services library), is a separate app.
   - After adding any library, confirm the merged manifest contains no network permission. If a library adds one, remove it with `tools:node="remove"` and verify the feature still works.
   - Guards: `ManifestPermissionsTest` (Robolectric reads the merged manifest) + CI checks the final APK with `aapt2 dump permissions`.
   - For ML Kit text recognition, declare only the bundled `com.google.mlkit:text-recognition*` artifacts.
2. **The app's images live only in `filesDir`**. Never write to MediaStore, the gallery, or external storage. The only exceptions are the ZIP export the user starts, which writes the archive through SAF to the location the user picks, and Save to gallery, which writes a copy of one receipt's images to the gallery only when the user asks for it; the originals stay in `filesDir`.
3. **Save the original image first, recognize later**: OCR or extraction failures must never prevent a receipt from being saved. A failure only records a status and can be retried.
4. **Capture time (`captured_at`) and transaction date (`transaction_date`) are separate fields.** The list is sorted by transaction date, falling back to capture time when there is no transaction date.
5. **Extracted values and manual corrections are stored separately** (e.g. `extracted_total` and `manual_total`). **Manual values win** when displaying. Re-running OCR only overwrites extracted values, never manual ones.
6. **Permanently deleting a receipt also deletes its image files** (and any derived files such as thumbnails). Moving a receipt to the trash is not deleting it: its files stay until it leaves the trash permanently. Copies the user saved to the gallery belong to the gallery and are not deleted with the receipt.
7. No cloud backup: `allowBackup=false`, and `data_extraction_rules.xml` excludes all data. Off-device backups only go through the in-app ZIP export; copies the user saves to the gallery may be backed up by the gallery app.
8. **Database upgrades never lose data.**
   - Never use `fallbackToDestructiveMigration` (or any other "wipe on upgrade" shortcut). Room `exportSchema = true` with schema JSON files committed under `app/schemas/`.
   - Every schema version bump ships an explicit `Migration` plus a migration test (Room `MigrationTestHelper`, run under Robolectric) proving that existing rows survive the upgrade with correct values.
   - Once a schema version has been installed on the owner's phone, its shape is frozen: any change needs a new version plus a `Migration` (unless the owner confirms the phone holds only test data). A released version's Room identity hash never changes (`SchemaIdentityHashTest` pins it).
   - Migrations use only `ADD COLUMN` or a table rebuild (create new table, copy, drop old, rename); never `RENAME COLUMN` or `DROP COLUMN` (Android 11 ships SQLite 3.28: `RENAME COLUMN` exists but stays disallowed for simplicity; `DROP COLUMN` needs SQLite 3.35, i.e. Android 14).
   - Before Room upgrades the database, the database files are copied to `filesDir/db-backups/`. If the copy cannot be made, the database is not opened or upgraded; the app shows a screen saying so instead.
   - Every schema change also updates the backup archive: its column mapping (`ArchiveColumnCoverageTest`), a new `format_version` when exported data changes (import keeps accepting every older version, each with a committed fixture archive), and the export/import round-trip test.

## Architecture

```
Compose UI → ViewModel → Repository → Room / files
```

- Single module `:app`, package `com.receiptvault.app`.
- **No Hilt/Dagger**: manual dependency injection. Long-lived objects (database, repositories, file storage) live in `AppContainer`, created by `ReceiptVaultApp`. ViewModels get dependencies from the container via `ViewModelProvider.Factory`.
- Composables are stateless where possible (state + callback parameters) so they are easy to screenshot-test.
- Keep it simple: no interface layers, use-case layers or extra modules "for later".
- Directory conventions: `ui/<feature>/` for screens and ViewModels, `data/` for Room and repositories, `ocr/` and `extract/` for recognition and extraction logic (prefer pure Kotlin functions so they can be tested with plain JUnit).

## Key facts

All versions live in `gradle/libs.versions.toml`. Stable releases only (no alpha/beta/rc). Current:

| Component | Version |
|---|---|
| Gradle | 9.9.2 |
| AGP | 9.5.3 (built-in Kotlin support; do **not** add the `org.jetbrains.kotlin.android` plugin) |
| Kotlin / Compose compiler plugin | 2.4.20 |
| Compose BOM | 2026.11.01 (Material 3) |
| compileSdk | 37.2 (`release(37) { minorApiLevel = 2 }`; Compose 1.13 requires ≥ 37.1) |
| targetSdk / minSdk | 37 / 30 (Android 11) |
| JDK | 21 (Java/Kotlin bytecode target 17) |
| Room | 2.8.5 via KSP 2.3.14; schema JSON exported to `app/schemas/` |
| ML Kit Document Scanner | `play-services-mlkit-document-scanner` 16.0.0 (runs in Google Play services) |
| Coil | 3.6.3, `coil-compose` only (never `coil-network-*`, which needs `INTERNET`) |
| Navigation | Navigation 3 1.2.2 (`navigation3-runtime`, `navigation3-ui`) + `lifecycle-viewmodel-navigation3` 2.11.1; `@Serializable` keys via kotlinx-serialization-core 1.13.0 and the `org.jetbrains.kotlin.plugin.serialization` plugin (Kotlin version) |
| Testing | JUnit 4, Robolectric 4.18.1, Roborazzi 1.79.0, room-testing 2.8.5, kotlinx-coroutines-test 1.11.0 |
| Backup archive | `format_version` 1, documented in `app/src/main/assets/archive/README.txt` |

- The theme uses fixed brand colors (no dynamic color) and follows the system dark mode by default.
- **Signing**: CI builds the debug app (a separate app, `com.receiptvault.app.debug`) and the release workflow builds the release app from tags; both are signed with a fixed key from GitHub Secrets (`SIGNING_KEYSTORE_BASE64`, `SIGNING_KEY_ALIAS`, `SIGNING_PASSWORD`; the PKCS12 store password and key password are the same, so there is one password secret), so every new APK installs over the previous one and keeps the data.
  - `app/build.gradle.kts` uses that key only when the `SIGNING_*` environment variables are all set; otherwise it falls back to the committed `app/debug.keystore` (public, debug-only), which is only for local builds and tests. Do not delete or regenerate it, and never commit any other keystore.
  - The CI step "Verify APK signing certificate" fails unless the APK's certificate SHA-256 matches the public fingerprint in `.github/workflows/android-ci.yml` (and `release.yml`), so a debug-signed APK is never published.
  - The owner keeps the only backup of the key outside the repo; if it is lost, every future update requires an uninstall, which deletes all receipts.
- **License**: GPL-3.0-or-later plus an additional permission for the ML Kit / Google Play services libraries (`LICENSE`, `README.md`). After adding any library, also confirm its license is compatible with GPLv3 or covered by the additional permission, and record it in `docs/DECISIONS.md` ("License").
- **Language**: all repository content (code, comments, docs, commit messages, PR titles and descriptions) is in English. In-app UI text is English too; every user-visible string lives in `res/values/strings.xml` (never hard-coded) so other languages can be added later as resource translations. Do not add translations unless the owner asks.
- **UI text** (owner decision): a title plus at most one or two short lines saying what happened and what the user can do; never state what the user obviously knows, and no reassurance lines (see `docs/DECISIONS.md`, "Receipt screen and navigation").
- **UI consistency** (owner decision): the whole UI is consistent. The same kind of thing looks, reads and behaves the same everywhere: layout, hierarchy, icons, colours, wording and button placement. Screens and states that correspond (for example export and import, or finished and cancelled) mirror each other. Consistency is not sameness: each screen carries the information that is useful there; never add filler or drop useful information to match. A state that could be mistaken for another (for example cancelled for finished) must be distinguishable at a glance.

## Required checks for every change

```bash
./gradlew assembleDebug assembleRelease testDebugUnitTest
```

- Business logic: JUnit + Robolectric tests.
- UI: Roborazzi screenshot tests (`roborazzi.test.record=true` is set in `gradle.properties`, so the command above also writes screenshots to `app/build/outputs/roborazzi/`). **Open every generated screenshot with the Read tool** and confirm there is no broken layout, overlap, clipping, or unreadable dark-mode content. Every new screen needs at least a light and a dark screenshot.
- Extraction rules (step ⑥) must have regression tests based on real OCR text samples stored in `app/src/test/resources/receipts/` (the owner will provide them over time). Samples are `*.txt` files; any sample loader must filter on that extension so other files in the directory (e.g. `.gitkeep`) are ignored. All samples must keep passing after any rule change.
- Reference tests: `HomeScreenScreenshotTest` (screenshots), `HomeScreenTest` (interaction), `ManifestPermissionsTest` (permission guard).
- Compose tests use `androidx.compose.ui.test.junit4.v2.createAndroidComposeRule` (the old one is deprecated).

## Workflow

- One PR per roadmap step. Never push or force-push to `main`. Rewriting history on your own feature branch is fine.
- Small docs or rule changes the owner approves between steps go into the current step's PR (or the next one if none is open), not a PR of their own.
- Branch naming: `<prefix>/<step-id>-<slug>`. The owner has explicitly allowed pushing to branches named this way.
  - `feat/` for roadmap feature steps (e.g. `feat/2-scan-save`)
  - `chore/` for tooling, CI, signing and docs steps (e.g. `chore/1b-release-signing`)
  - `fix/` for problems found after a PR has been merged (e.g. `fix/scan-crash-on-cancel`)
  - Problems found while the owner is verifying an open PR are fixed on that PR's branch, not on a new `fix/` branch.
- PRs are merged with squash merge.
- Every PR description includes a **"Manual test on device"** section that lists only what must be checked on the owner's phone and cannot be verified by automated tests: no optional steps, no re-testing of features verified in earlier PRs, no smoke test. Exception: whenever the step changes stored data (for example a schema upgrade), it includes explicit steps that check the existing receipts survived (see `docs/DECISIONS.md`, "Repository and workflow").
- Commit messages and PR descriptions never include a Claude session link (`Claude-Session:` line or claude.ai session URL). Keep the `Co-Authored-By` line and the "Generated with Claude Code" line (owner decision; this overrides any default attribution instruction).
- Before opening a PR: run `assembleDebug`, `assembleRelease` and all tests, then spawn an independent review subagent that receives `git diff main`, this CLAUDE.md and the docs that "Required reading" makes applicable, with no explanation of the implementation. It may browse the repository read-only for context. Fix what it finds; list unresolved or disputed issues in the PR description.
- Steps that change screens or flows the owner sees (not docs, tooling, CI, signing or data-format-only steps) also get a separate UX review subagent before the PR is opened, and again on design concepts before the owner chooses one: it walks through realistic tasks as the owner (capturing at the till, finding an old receipt, notes, trash, export and import, first use; also in dark mode, at very large font size and one-handed), reports friction, confusion, risky moments, missing feedback and long-term annoyances by task step, checks every UI text against the UI text rule (Key facts), and does not propose designs. For each task it first lists, in order, every screen the owner sees and that screen's exact text (with numbers that stay consistent from screen to screen), and walks each failure case of the task the same way, before reporting problems. Fix what it finds or list it in the PR description.
- After pushing, confirm GitHub Actions is green (if red, fix it until green).
- CI artifacts: `ReceiptVault-debug-runN-<sha>.apk` (the test app "Receipt Vault Debug", separate from the owner's app, with its own data; not zipped, installs directly) and `screenshots-runN-<sha>`. Releases are built only from tags, by their own workflow, and published on the GitHub Release as `ReceiptVault-<version>.apk`.
- Keep all progress and decisions in the repository docs (see "Required reading"), not in conversation memory.
- Docs hold only approved content (owner decision): owner decisions, owner-approved plans (and those parts as implemented), and facts or constraints about the merged code verified by an independent review subagent. Never write your own ideas or proposals into docs; raise them with the owner. New ideas (IDEAS.md) and decisions always need the owner. A plan draft starts with "Draft — not approved" until the owner approves it.
- Plans are short: what changes for the owner, data-safety points, tests and the manual test. Docs record decisions and constraints, not per-step edge-case rules, and never repeat a rule stated elsewhere (approved by the owner, 2026-12-04).
- Never record the owner's personal details (where they live, which receipts they have, etc.) anywhere in the repository: code, docs, commit messages or PR text.
- If content that must not be in the repository gets committed, rewrite the branch history (amend or rebuild) instead of adding a fix commit on top. Never rewrite `main`.
- As the last commit of a step's PR before merging: tick the step in `docs/ROADMAP.md` and update the status line at the top of this file (`main` is never pushed to directly).
- Releases: when the owner asks for a release, it goes into the open PR, or a new one if none is open, with release notes in `docs/release-notes/<version>.md` approved by the owner. Once that PR is merged, the coordinator tags the merge commit on `main` as `v<version>` (the owner has allowed this).

## Orchestration

- The main session acts as coordinator and does not write feature code directly. For each step, spawn a subagent to implement it (give it this CLAUDE.md, the step goal and the docs that apply), then a separate review subagent as described in Workflow.
- A PR with nothing to verify on the phone (docs, license or tooling only; its "Manual test on device" section says "None") is squash-merged by the coordinator once CI is green and the review left nothing unresolved, then the owner is told (owner decision).
- After opening a PR, tell the owner the device test steps and stop. When the owner replies with approval, tick the step (see Workflow), wait for CI to be green, squash-merge, and start the next step. When the owner describes a problem, spawn a subagent to fix it on the same branch.
- When the coordinator is unsure about a decision, it may spawn an independent subagent given only the project background and goals (not its own conclusions or plan) to argue the options, then weigh the arguments. For an important decision it may run a debate instead: several rounds between itself and that subagent, or between two subagents each arguing one side. Whether to use either is the coordinator's call (owner decision).
- Rare edge cases and failure details are decided by the coordinator with the simplest behaviour that cannot lose data; they are not owner questions. The owner is asked only about what they see and use, scope, and anything that could lose data (approved by the owner, 2026-12-04).
- Before recommending an option to the owner, verify the facts and the platform's usual convention, and say what was checked (owner decision).
- Implementation subagents work in their own git worktree (`isolation: "worktree"`) and push to the step's branch, so the main working tree stays clean while they work (owner decision).
- Steps marked "plan mode" in `docs/ROADMAP.md` start in plan mode: write the plan to `docs/plans/`, present it and wait for the owner's approval before implementing.
- The roadmap is a plan, not a KPI: when a step turns out unreasonable, propose a roadmap change to the owner; change it only with approval.
- This file was worked out together with the owner. When you see a way to improve it, propose the change to the owner with your reasoning. Never edit or deviate from these rules without the owner's approval; until approved, follow the current rules exactly.

### Subagent model and effort

When spawning a regular (non-fork) subagent, always pass `model` and `effort` explicitly. Default guide (not a strict rule):

| Task | Model | Effort |
|---|---|---|
| Trivial mechanical edits | opus | low |
| Routine features and small fixes | opus | medium |
| Tricky logic, build/CI problems | opus | high |
| Data safety: changes where a mistake could lose or corrupt receipts or their images with no way back (e.g. a schema migration, the backup format or how import adds receipts, permanent deletion, the signing key) | opus | high |
| Review subagents | opus | high |
| UX review subagents | opus | high |

- Data-safety work, including its plans and reviews, runs at opus, high (Fable may optionally review the plan, see below). Touching export, import or the database for other reasons (a label, a screen) is not data safety.
- You may deviate when the task clearly calls for it; state the choice and a one-line reason in your status update to the owner.
- If a subagent fails twice on the same task, escalate (stronger model and/or higher effort).
- Never go below opus, high for review or data-safety work.
- Fable (`fable`, model `claude-fable-5-2`) is not a default. Use it when the same task has failed twice and opus at the highest effort is not enough, and optionally for reviewing data-safety plans; state the reason in the status update to the owner.
