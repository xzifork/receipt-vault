---
name: release
description: Prepare and publish a release of Receipt Vault. Only when the owner asks for a release.
---

A release is made whenever the owner asks for one. SemVer (`MAJOR.MINOR.PATCH`) decides which digit it bumps: minor for features, patch for fixes. One release can hold several steps.

1. In the open PR, or a new one if none is open: write `docs/release-notes/<version>.md` (a public text the owner does not review), then run `scripts/prepare-release.sh <version>` and commit the notes with `app/release.properties`. Also draft a tidied `docs/DECISIONS.md` for the owner to approve.
2. Have the `reviewer` review the notes as a public text, every statement checked against the app, and fix what holds up. Once the owner approves the tidied decisions, deliver and merge the PR through the `pr` skill.
3. Run `gh workflow run release.yml --ref main -f version=<version>`. It tags main's head `v<version>` and publishes a GitHub Release with two APKs: `ReceiptVault-<version>.apk` (standard) and `ReceiptVault-<version>-no-google-play.apk` (without Google Play services); missing, empty or still-draft notes fail it. Confirm the run is green and the Release holds both APKs, then give the owner its link.
