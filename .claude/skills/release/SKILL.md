---
name: release
description: Prepare and publish a release of Receipt Vault. Only when the owner asks for a release.
disable-model-invocation: true
---

# Release

## When and how

- A release is made whenever the owner asks for one. SemVer (`MAJOR.MINOR.PATCH`) decides which digit it bumps: minor for features, patch for fixes. One release can hold several steps.
- It goes into the open PR, or a new one if none is open, with release notes in `docs/release-notes/<version>.md` approved by the owner and `app/release.properties` from `scripts/prepare-release.sh <version>`. Once that PR is merged, the coordinator starts `.github/workflows/release.yml` on `main` with the version (`gh workflow run release.yml --ref main -f version=<version>`); it tags the merge commit as `v<version>` and publishes a GitHub Release with the APK attached as `ReceiptVault-<version>.apk`. Missing, empty or still-draft notes fail the release.

## Two apps, two workflows

- **Release app** `com.receiptvault.app`: built only by `release.yml`, from the `release` build type, signed with the same fixed key as the debug app (the `SIGNING_*` secrets), R8/minify off. `versionName` is the tag without the `v`; `versionCode` is kept in `app/release.properties` and raised by 1 for each release by `scripts/prepare-release.sh` (checked by `scripts/check-release.sh`). Before publishing, `release.yml` checks the APK: no network permission, the certificate SHA-256 against `EXPECTED_CERT_SHA256`, the package name, not debuggable, `versionName` and `versionCode`. Only the job that tags and publishes has `contents: write`.
- **Debug app** `com.receiptvault.app.debug` ("Receipt Vault Debug", the release icon with an orange "DEV" label): built by `.github/workflows/android-ci.yml` on pull requests, pushes to `main` and manual runs; `versionCode` is that workflow's run number and `versionName` is `run<N>-<sha7>`. That workflow runs `assembleRelease` only as a build check and publishes no release APK.
