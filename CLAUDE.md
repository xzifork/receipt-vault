# CLAUDE.md — Receipt Vault long-term rules

> Read this whole file at the start of every session.
> The owner does not write or read code and only verifies results on a phone.
> **You own quality**: write the tests, run them, look at the screenshots, and only deliver when everything is verified.

## Project in one sentence

A native, fully offline (local-first) Android receipt vault: scan or import receipt images, keep them on the device, run on-device OCR, extract merchant/date/total with rules, search them, and export backups. Mainly for personal use; may be open-sourced later (no license yet).

## Product scope (do only this, never expand on your own)

- **V0**: ML Kit Document Scanner (multi-page), import from gallery, images stored in app-private storage, receipt list (sorted by transaction date), detail, delete, notes, ZIP export/restore (SAF)
- **V1**: ML Kit Text Recognition on-device OCR (runs in background via WorkManager), line reconstruction by coordinates (text on the left, amount on the right), rule-based extraction of merchant/date/total, manual correction, re-run OCR, FTS full-text search
- **Explicitly out of scope**: line-item structuring, product name parsing, bill splitting, bookkeeping, accounts, cloud sync, LLMs

If something outside this scope seems useful, ask the owner first. Do not add it yourself.

## Hard constraints (any violation is a bug)

1. **Fully offline**: never request `INTERNET` (nor `ACCESS_NETWORK_STATE`). After adding any library, confirm the merged manifest contains no network permission.
   - Guards: `ManifestPermissionsTest` (Robolectric reads the merged manifest) + CI checks the final APK with `aapt2 dump permissions`.
   - ML Kit must use the **bundled model** artifacts (e.g. `com.google.mlkit:text-recognition`, not the dynamically downloaded `play-services-mlkit-*`). Document Scanner only exists as a Play services library: when adding it, confirm it does not add network permissions to our manifest; if it does, remove them with `tools:node="remove"` and verify the feature still works.
2. **Images live only in `filesDir`**. Never write to MediaStore, the gallery, or external storage.
3. **Save the original image first, recognize later**: OCR or extraction failures must never prevent a receipt from being saved. A failure only records a status and can be retried.
4. **Capture time (`captured_at`) and transaction date (`transaction_date`) are separate fields.** The list is sorted by transaction date, falling back to capture time when there is no transaction date.
5. **Extracted values and manual corrections are stored separately** (e.g. `extracted_total` and `manual_total`). **Manual values win** when displaying. Re-running OCR only overwrites extracted values, never manual ones.
6. **Deleting a receipt also deletes its image files** (and any derived files such as thumbnails).
7. No cloud backup: `allowBackup=false`, and `data_extraction_rules.xml` excludes all data. Backups only go through the in-app ZIP export.
8. **Database upgrades never lose data.** Never use `fallbackToDestructiveMigration` (or any other "wipe on upgrade" shortcut). Room `exportSchema = true` with schema JSON files committed under `app/schemas/`. Every schema version bump ships an explicit `Migration` plus a migration test (Room `MigrationTestHelper`, run under Robolectric) proving that existing rows survive the upgrade with correct values.

## Architecture

```
Compose UI → ViewModel → Repository → Room / files
```

- Single module `:app`, package `com.receiptvault.app`.
- **No Hilt/Dagger**: manual dependency injection. Long-lived objects (database, repositories, file storage) live in `AppContainer`, created by `ReceiptVaultApp`. ViewModels get dependencies from the container via `ViewModelProvider.Factory`.
- Composables are stateless where possible (state + callback parameters) so they are easy to screenshot-test.
- Keep it simple: no interface layers, use-case layers or extra modules "for later".
- Directory conventions: `ui/<feature>/` for screens and ViewModels, `data/` for Room and repositories, `ocr/` and `extract/` for recognition and extraction logic (prefer pure Kotlin functions so they can be tested with plain JUnit).

## Tech stack and versions

All versions live in `gradle/libs.versions.toml`. Stable releases only (no alpha/beta/rc). Current:

| Component | Version |
|---|---|
| Gradle | 9.9.2 |
| AGP | 9.5.3 (built-in Kotlin support; do **not** add the `org.jetbrains.kotlin.android` plugin) |
| Kotlin / Compose compiler plugin | 2.4.20 |
| Compose BOM | 2026.11.01 (Material 3) |
| compileSdk | 37.2 (`release(37) { minorApiLevel = 2 }`; Compose 1.13 requires ≥ 37.1) |
| targetSdk / minSdk | 37 / 26 |
| JDK | 21 (Java/Kotlin bytecode target 17) |
| Testing | JUnit 4, Robolectric 4.18.1, Roborazzi 1.79.0 |

- The theme uses fixed brand colors (no dynamic color) and follows the system dark mode by default.
- Signing: CI APKs (still the debug build type) are signed with a fixed key from GitHub Secrets (`SIGNING_KEYSTORE_BASE64`, `SIGNING_KEY_ALIAS`, `SIGNING_PASSWORD`; the PKCS12 store password and key password are the same, so there is one password secret), so every new APK installs over the previous one and keeps the data. `app/build.gradle.kts` uses that key only when the `SIGNING_*` environment variables are all set; otherwise it falls back to the committed `app/debug.keystore` (public, debug-only), which is now only for local builds and tests. Do not delete or regenerate it, and never commit any other keystore. The CI step "Verify APK signing certificate" fails unless the APK's certificate SHA-256 matches the public fingerprint in `.github/workflows/android-ci.yml`, so a debug-signed APK is never published. The owner keeps the only backup of the key outside the repo; if it is lost, every future update requires an uninstall, which deletes all receipts.

## Language

- All repository content (code, comments, docs, commit messages, PR titles and descriptions) must be in English.
- Every PR description includes a **"Manual test on device"** section listing steps to verify on a real phone.
- In-app UI text is English too. Every user-visible string lives in `res/values/strings.xml` (never hard-coded) so other languages can be added later as resource translations.
- Multi-language support is possible future work; do not add translations unless the owner asks.

## Required checks for every change

```bash
./gradlew assembleDebug testDebugUnitTest
```

- Business logic: JUnit + Robolectric tests.
- UI: Roborazzi screenshot tests (`roborazzi.test.record=true` is set in `gradle.properties`, so the command above also writes screenshots to `app/build/outputs/roborazzi/`). **Open every generated screenshot with the Read tool** and confirm there is no broken layout, overlap, clipping, or unreadable dark-mode content. Every new screen needs at least a light and a dark screenshot.
- Extraction rules (step ⑥) must have regression tests based on real OCR text samples stored in `app/src/test/resources/receipts/` (the owner will provide them over time). Samples are `*.txt` files; any sample loader must filter on that extension so other files in the directory (e.g. `.gitkeep`) are ignored. All samples must keep passing after any rule change.
- Reference tests: `HomeScreenScreenshotTest` (screenshots), `HomeScreenTest` (interaction), `ManifestPermissionsTest` (permission guard).
- Compose tests use `androidx.compose.ui.test.junit4.v2.createAndroidComposeRule` (the old one is deprecated).

## Workflow

- One PR per roadmap step. Never push or force-push to `main`. Rewriting history on your own feature branch is fine.
- Branch naming: `<prefix>/<step-id>-<slug>`. The owner has explicitly allowed pushing to branches named this way.
  - `feat/` for roadmap feature steps (e.g. `feat/2-scan-save`)
  - `chore/` for tooling, CI, signing and docs steps (e.g. `chore/1b-release-signing`, `chore/3a-maestro-e2e`)
  - `fix/` for problems found after a PR has been merged (e.g. `fix/scan-crash-on-cancel`)
  - Problems found while the owner is verifying an open PR are fixed on that PR's branch, not on a new `fix/` branch.
- PRs are merged with squash merge.
- Before opening a PR: run `assembleDebug` and all tests, then spawn an independent review subagent that receives `git diff main` and this CLAUDE.md, with no explanation of the implementation. It may browse the repository read-only for context. Fix what it finds; list unresolved or disputed issues in the PR description.
- After pushing, confirm GitHub Actions is green (if red, fix it until green).
- CI artifacts: `ReceiptVault-debug-runN-<sha>.apk` (not zipped, can be downloaded and installed directly on the phone) and `screenshots-runN-<sha>` (zip of screenshots).
- Keep all progress and decisions in this file, not in conversation memory.
- Tick the roadmap step in the step's own PR, as the last commit before merging (`main` is never pushed to directly).

## Orchestration

- The main session acts as coordinator and does not write feature code directly. For each step, spawn a subagent to implement it (give it this CLAUDE.md and the step goal), then a separate review subagent as described in Workflow.
- After opening a PR, tell the owner the device test steps and stop. When the owner replies with approval, tick the step (see Workflow), wait for CI to be green, squash-merge, and start the next step. When the owner describes a problem, spawn a subagent to fix it on the same branch.
- Steps ②, ④, ⑤ and ⑥ start in plan mode: present the plan and wait for the owner's approval before implementing. (Step ② is included because it defines the database schema that every later step builds on.)
- This file was worked out together with the owner. When you see a way to improve it, propose the change to the owner with your reasoning. Never edit or deviate from these rules without the owner's approval; until approved, follow the current rules exactly.

### Subagent model and effort

When spawning a regular (non-fork) subagent, always pass `model` and `effort` explicitly. Default guide (not a strict rule):

| Task | Model | Effort |
|---|---|---|
| Trivial mechanical edits | haiku | low |
| Routine features and small fixes | sonnet | medium |
| Tricky logic, build/CI problems | opus | high |
| Data safety (export/restore, migrations, signing) | opus | xhigh |
| Review subagents | opus | high |

- You may deviate when the task clearly calls for it; state the choice and a one-line reason in your status update to the owner.
- If a subagent fails twice on the same task, escalate (stronger model and/or higher effort).
- Never go below opus, high for review or data-safety work.

## Cloud development environment notes

- The Android SDK is not in the image; install it to `/opt/android-sdk` (requires access to `dl.google.com`):
  ```bash
  export ANDROID_HOME=/opt/android-sdk
  mkdir -p $ANDROID_HOME/cmdline-tools && cd /tmp
  curl -sSLo clt.zip https://dl.google.com/android/repository/commandlinetools-linux-16111833_latest.zip
  unzip -qo clt.zip -d $ANDROID_HOME/cmdline-tools && mv $ANDROID_HOME/cmdline-tools/cmdline-tools $ANDROID_HOME/cmdline-tools/latest
  $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager "platforms;android-37.2" "build-tools;37.0.0"
  echo "sdk.dir=/opt/android-sdk" > local.properties   # run from the repository root
  ```
- Maven Central is occasionally rate-limited by the proxy (HTTP 429). Retry with `--max-workers=2`.
- If the SDK cannot be installed, rely on GitHub Actions results and confirm CI is green.

## Decisions log

- `main` was created as an empty root commit so PRs have a base; feature work happens on branches.
- `allowBackup=false` + data extraction rules exclude everything (no cloud backup, see hard constraint 7).
- The committed debug keystore was used for CI APKs during step ①; since step ①b it is only used for local builds and tests.
- compileSdk is 37.2 because Compose 1.13 requires at least 37.1.
- The release-style signing key (①b) is done right after the skeleton, before any real data exists, because changing keys forces an uninstall that deletes all receipts.
- CI runs on pull requests, pushes to `main` and manual dispatch (not on every feature-branch push) to avoid duplicate runs.
- PRs are squash-merged: one commit per roadmap step on `main`, intermediate commits stay visible in the PR.
- Branches use `feat/`, `chore/`, `fix/` prefixes with the step id (owner decision).
- Database migrations are a hard constraint (no destructive migration) because losing data is the main risk of this app (owner decision).
- Step ② starts in plan mode because it fixes the database schema (owner decision).
- CI signing uses three secrets (`SIGNING_KEYSTORE_BASE64`, `SIGNING_KEY_ALIAS`, `SIGNING_PASSWORD`); one password because PKCS12 requires store and key passwords to match (owner decision).
- Roadmap ticks happen inside each step's PR, because `main` is never pushed to directly (owner decision).
- Review subagents may browse the repository read-only, so they can see code the diff touches (owner decision).
- Subagents get an explicit model and effort per the table in Orchestration; review and data-safety work never below opus, high (owner decision).
- Gradle build cache is disabled (`org.gradle.caching` unset) so screenshot PNGs are always regenerated rather than restored from cache without their files; configuration cache is enabled.
- CI APKs are signed with a fixed key from GitHub Secrets instead of the committed debug keystore (①b). They stay debug builds (no extra build types or flavors); only the key changed. CI verifies the certificate fingerprint before uploading the APK, and missing secrets turn CI red instead of publishing a debug-signed APK.

## Roadmap and acceptance criteria

Each step is one PR.

- [x] **① Skeleton** (PR #1)
  - Project builds; home screen shows the title "Receipts" at the top, "No receipts yet" in the center, and a "Scan" button in the bottom-right that shows a Toast when tapped
  - Follows system dark mode; requests no network permission
  - CI builds, tests and takes screenshots on push/PR, and uploads the APK and screenshots
- [x] **①b Fixed release-style signing key** (PR #2; moved before step ② by owner decision, while the app held no data)
  - A fixed signing key is stored in GitHub Secrets and used by CI, so new APKs update the installed app without uninstalling (uninstalling deletes all receipts)
  - Switching keys forces exactly one uninstall; that is why it happens before any real receipts exist
  - After this step the committed debug keystore is no longer used for CI APKs
- [ ] **② Scan + save** — starts in plan mode
  - Tapping scan opens the ML Kit document scanner with multi-page support; afterwards the receipt appears in the home list
  - Images are stored in `filesDir` and do not show up in the gallery; capture time is recorded
  - After killing and reopening the app the receipt is still there (Room persistence)
  - Cancelling the scan does not create an empty receipt
- [ ] **③ Detail / delete / notes / gallery import**
  - Tapping a list item opens the detail screen; pages can be swiped and zoomed
  - Notes can be added and edited; the note is visible in the list after going back
  - Delete asks for confirmation; afterwards the receipt disappears from the list and its image files are deleted (verified by a test that the files no longer exist)
  - One or more images can be imported from the gallery as one receipt (copied into `filesDir`, independent of the originals)
- [ ] **③a Maestro E2E tests**
  - Maestro tests bypass the document scanner by injecting test images
  - Cover import → save → list → detail → delete
  - Run on an emulator in GitHub Actions
- [ ] **④ ZIP export / restore (SAF)** — starts in plan mode
  - "Export" in settings saves one ZIP (data JSON + all images) through the system file picker
  - "Restore" fully restores data and images from a chosen ZIP; restoring twice does not create duplicates
  - A corrupt or foreign ZIP shows a friendly message and does not damage existing data
- [ ] **⑤ Background OCR + line reconstruction** — starts in plan mode
  - After saving, WorkManager runs on-device OCR in the background without blocking the UI; works in airplane mode
  - Text blocks are rebuilt into lines by coordinates (text on the left and amount on the right end up on the same line)
  - The detail screen shows the recognized text; an OCR failure shows a status and offers "re-run OCR"
- [ ] **⑥ Merchant / date / total extraction** — starts in plan mode
  - Rules extract merchant, transaction date and total, shown in the list and detail screen
  - Values can be corrected manually; manual values win and re-running OCR never overwrites them
  - The list is sorted by transaction date
  - All real OCR sample regression tests (`app/src/test/resources/receipts/`) pass
- [ ] **⑦ FTS full-text search**
  - A search box on the home screen searches OCR text, merchant and notes; results update instantly
  - Search works for CJK text as well as Latin text
