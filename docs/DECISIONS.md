# Decisions log

One line per decision, with the reason. "(owner decision)" marks decisions the owner made; unmarked entries are coordinator decisions the owner accepted through the PR that recorded them. Standing rules that follow from these decisions live in CLAUDE.md; this file records why. To change a decision, propose it to the owner first.

## Repository and workflow

- `main` was created as an empty root commit so PRs have a base; feature work happens on branches.
- CI runs on pull requests, pushes to `main` and manual dispatch (not on every feature-branch push), to avoid duplicate runs.
- PRs are squash-merged: one commit per roadmap step on `main`, while intermediate commits stay visible in the PR.
- Branches use `feat/`, `chore/`, `fix/` prefixes with the step id; the owner allowed pushing to branches named this way (owner decision).
- Roadmap ticks happen inside each step's PR, because `main` is never pushed to directly (owner decision).
- Review subagents may browse the repository read-only, so they can see code the diff touches (owner decision).
- Fable (`claude-fable-5-2`) is not a default: it is used when the same task has failed twice and opus at the highest effort is not enough, and optionally to review data-safety plans (owner decision).
- Subagents get an explicit model and effort per the table in CLAUDE.md, review and data-safety work never below opus, high (owner decision).
- Gradle build cache is disabled (`org.gradle.caching` unset) so screenshot PNGs are always regenerated rather than restored from cache without their files; configuration cache is enabled.
- The owner's personal details (where they live, which receipts they have, etc.) are never recorded anywhere in the repository (owner decision).
- If content that must not be in the repository gets committed, the branch history is rewritten (amend or rebuild) instead of adding a fix commit on top; `main` is never rewritten (owner decision).
- Docs are split: CLAUDE.md holds only standing rules, hard constraints, key facts and a one-line status, and states when each doc in `docs/` must be read; progress, decisions, ideas, step plans and environment notes live in `docs/`, so CLAUDE.md stays short (owner decision).
- The roadmap is a plan, not a KPI: the coordinator proposes a change only when a step genuinely turns out unreasonable, and changes it only with owner approval (owner decision).

## Roadmap

- The committed debug keystore was used for CI APKs during step ①; since step ①b it is only used for local builds and tests.
- The release-style signing key (①b) was done right after the skeleton, before any real data existed, because changing keys forces an uninstall that deletes all receipts.
- Step ② starts in plan mode because it fixes the database schema that every later step builds on (owner decision).
- Step ③ is split into ③ (detail, notes, delete) and ③a (gallery import), each its own PR, so each phone verification stays small; ③ starts in plan mode because delete is irreversible (owner decision).
- Step ⑦ starts in plan mode because it changes the schema and its index must be rebuilt after a restore.
- Step order stays ② → ③ → ③a → ③b → ④, because development is continuous and the app will not hold real data before the roadmap is complete; test data on the phone is still treated as real, and hard constraint 8 applies (owner decision).
- English receipts first: step ⑤ uses only the bundled Latin text recognizer, step ⑥ writes English rules first, and step ⑦ searches Latin/English text only; CJK search moved to general multi-language support in `docs/IDEAS.md`; Chinese is the first planned additional language (owner decision).
- A "page" is one scanner page and the scanner never stitches: a long receipt photographed in several overlapping parts is stored as several pages with no de-duplication, so OCR and extraction (⑤/⑥) must tolerate duplicated lines; stitching is only an idea in `docs/IDEAS.md` (owner decision).
- Before the first scan, the app shows a one-time hint that the first use needs a network connection so Google Play services can download the scanner module, because an offline first scan fails inside Google's screen and looks like a cancel (owner decision).

## Offline and storage

- `allowBackup=false` and the data extraction rules exclude everything, so no data leaves the phone through cloud backup (hard constraint 7).
- Until multi-language work starts, modules must not block it, but no language parameters are added now (owner decision).
- Hard constraint 1 exists because the network is not needed now, not as a selling point; it may be relaxed in a future update if a feature needs the network, and the owner decides then (owner decision).
- "Fully offline" means our app has no network access; Google Play services, which runs the Document Scanner, is a separate app, because the scanner only exists as a Play services library. (owner decision)
- Hard constraint 1 says "declare only the bundled `com.google.mlkit:text-recognition*` artifacts" instead of "not `play-services-mlkit-*`", because the bundled artifact itself depends on a thin `play-services-mlkit-text-recognition` layer; the permission-removal procedure applies to any library, because any library can add network permissions.
- Hard constraint 2 has an exception for the user-started SAF export, because the export must write the archive where the user chooses. (owner decision: the user always chooses where the ZIP is saved)
- The document scanner's dependencies (Google's "datatransport" telemetry) add `INTERNET` and `ACCESS_NETWORK_STATE`; the app manifest removes both and also unregisters ML Kit's "cct" telemetry upload backend, so telemetry events are dropped before anything is stored or scheduled, because Android rejects network-constrained jobs from apps targeting API 34+ that lack `ACCESS_NETWORK_STATE`; `ManifestPermissionsTest` checks the merged manifest against an allowlist, so any permission a future library adds fails the build (step ②).
- Page rows store only a file name (`<lowercase-uuid>.<ext>`), and every receipt path is built and validated in one place, `ReceiptFiles` (canonical path must stay inside `filesDir/receipts/`), because `filesDir` resolves differently on another device or after a restore, and a single validating builder prevents path escapes (step ②).
- File layout: one directory per receipt (`filesDir/receipts/<uuid>/`), in-progress saves in `filesDir/staging/` (wiped at app start, never holds committed data), and the scanner's output in `cacheDir` is never wiped at startup, because delete then is one recursive delete, export maps 1:1 onto ZIP entries, and a scan result delivered after a process restart must survive (step ②).
- There is no automatic sweep of unreferenced `receipts/` directories, and a failed save deletes its committed directory only after a query shows no row with that uuid ("leak rather than lose"), because a sweep would delete every image if the database were ever empty or unreadable (step ②).
- Thumbnails are decoded by Coil into memory only, with Coil's disk cache turned off, so there are no derived image files to keep in sync with deletes (hard constraints 2 and 6; step ②).

## Database

- Database migrations are a hard constraint (no destructive migration), because losing data is the main risk of this app (owner decision).
- Once a schema version has been installed on the owner's phone its shape is frozen (unless the owner confirms the phone holds only test data), because changing a released shape in place breaks the upgrade path for real data. (owner delegated this decision to the coordinator)
- Migrations use only `ADD COLUMN` or a table rebuild: Android 11 (minSdk 30) ships SQLite 3.28, which has no `DROP COLUMN` (SQLite 3.35, Android 14); `RENAME COLUMN` exists there but stays disallowed for simplicity, so every migration uses one of the same two patterns. (owner delegated this decision to the coordinator)
- The database files are copied to `filesDir/db-backups/` before Room upgrades the database, so a faulty migration can be recovered from; this must exist before the first version bump. (owner delegated this decision to the coordinator)
- Schema rule: a column is added only if the current step needs it, it serves a V0 feature CLAUDE.md lists (the note, scan or import source), or it records a fact that cannot be reconstructed later (the capture UTC offset, the time a receipt was added); OCR and extraction columns come with their steps through tested `ADD COLUMN` migrations, because a wrong column is harder to remove than a missing one is to add. Version 1 therefore leaves out `updated_at` (not needed yet; restore merges by `uuid`; proposed again with note editing in ③), `mime_type` (the validated file extension is the single source of truth) and an index on `captured_at` (a personal list is small enough to sort without one) (step ②).
- Each receipt has a random lowercase UUID as its permanent identity (image directory name, backups) and an integer `id` that is local only and never exported or used in file names, because restore must recognize the same receipt on another phone while SQLite and ⑦'s full-text search need a stable integer row id (step ②).
- The receipt source is stored as the explicit strings `'scan'` / `'import'`, not Kotlin enum names, so renaming code can never change stored data (step ②).
- Each receipt stores two times: `captured_at`, when the receipt was captured (a scan: when it is saved; a gallery import from ③a: the photo's own capture time when available, otherwise the import time), and `added_at`, when it was added to the app (a scan sets both from one clock reading), because once imports use the photo's time, the moment a receipt entered the app could not be reconstructed later (schema rule: irrecoverable fact) (owner decision). The list keeps sorting by `captured_at` (from ⑥, the fallback when there is no transaction date). `added_at` was added to schema version 1 in place and the pinned version-1 hash in `SchemaIdentityHashTest` was changed once, because version 1 had not been installed on the owner's phone yet; this one re-pin is the only exception, and any later change needs a new schema version (step ②).
- If the database cannot be opened (for example a newer schema left by a newer build), the app shows a full-screen "do not uninstall; install the newest build, and if that does not help, keep the app installed and report the problem" message and never deletes, recreates or modifies the database file, because a crash invites an uninstall, which deletes all receipts (step ②, plan decision D9). This includes a corrupt database file, whether SQLite reports it while opening or in a later query: it is never deleted, recreated or modified, and the app shows the same "do not uninstall" screen; SQLite's default corruption handling (delete the file, so Room silently starts an empty database) is replaced by one that only logs, because a database file must always be kept, never deleted (owner decision). A failing home-list query after a successful open also sets the status to FAILED. Once the status is FAILED nothing is written to the database for the rest of the session: a save in progress re-checks the status right before its transaction (best-effort: a status change during the transaction itself cannot be prevented), a scan result arriving later is not saved, and files already moved into `receipts/` are kept without a cleanup query ("leak rather than lose"), because writing to a failing or corrupt file risks making it worse.
- The exported schema JSON is added to the debug variant's assets so Robolectric migration tests can read it; the debug APK (including CI APKs) therefore carries a few KB of table definitions, no user data. Unit-test-only assets would be preferable, but AGP does not package them for Robolectric unit tests (tried `src/test/assets` and Android's `ResourcesLoader`; neither is visible) (step ②).

## Scanner

- The scanner runs in full mode (automatic crop, filters, cleanup of stains and fingers), because it is Google's default and gives the best-looking receipts; the user can still choose the "original" filter inside the scanner (step ②, plan decision D3).
- Gallery import inside the scanner is off, because gallery import is step ③a with its own design (several images as one receipt) (step ②, plan decision D2).
- There is no page limit per receipt, because long receipts may need several pages (step ②, plan decision D4).

## Build and signing

- compileSdk is 37.2 because Compose 1.13 requires at least 37.1.
- minSdk is 30 (Android 11), because devices older than Android 11 are rare and it removes special cases: HEIC decoding (`BitmapFactory` reads HEIC from Android 9), old SQLite versions (Android 11 ships SQLite 3.28) and the photo-picker fallback (Android 11+ phones get the system photo picker through Google system updates) (owner decision).
- CI APKs are signed with a fixed key from GitHub Secrets instead of the committed debug keystore (①b), so every APK installs over the previous one. They stay debug builds (no extra build types or flavors); only the key changed. CI verifies the certificate fingerprint before uploading the APK, and missing secrets turn CI red instead of publishing a debug-signed APK.
- CI signing uses three secrets (`SIGNING_KEYSTORE_BASE64`, `SIGNING_KEY_ALIAS`, `SIGNING_PASSWORD`), with one password because PKCS12 requires store and key passwords to match (owner decision).
- CI APKs carry `versionCode` = the GitHub run number and `versionName` = `"<semantic>-run<N>-<sha7>"` (local builds: `versionCode` 1), because the run number only grows, so every CI APK installs as an update, and the version in the phone's app info identifies the exact build; CI checks the version inside the APK, because an APK with a lower `versionCode` cannot be installed over the app without an uninstall (step ②, plan decision D8).
