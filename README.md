# Receipt Vault

A fully offline Android receipt vault: scan or import receipt photos and keep the images only on the phone (app-private storage, never in the gallery). Later versions add on-device text recognition, automatic extraction of merchant, date and total, search, and ZIP backups.

- No network access (the app requests no network permission), no account, no cloud sync
- Requires Android 8.0 (API 26) or later
- Progress: see the roadmap in [CLAUDE.md](CLAUDE.md)

## Download and install a test APK

Every pull request and every merge to `main` is built by GitHub Actions into a debug APK:

1. On your phone, sign in to GitHub in the browser and open this repository's **Actions** tab
2. Open the latest green ✅ **Android CI** run
3. Scroll down to **Artifacts** and tap `ReceiptVault-debug-runN-xxxxxxx.apk` (the APK itself, not a zip)
4. Open the downloaded file to install it; the first time, allow the browser to "install unknown apps"
5. Newer test builds install over the old one and keep your data (all test builds share the same signature). Exception: when the fixed release-style signing key is introduced (roadmap step ①b) the app must be uninstalled once

The `screenshots-…` artifact on the same page contains the screenshots produced by the screenshot tests (zip), so you can preview the UI without installing.

> Artifacts are kept for 30 days.

## Development

```bash
./gradlew assembleDebug testDebugUnitTest
```

Development rules, architecture constraints and the roadmap are in [CLAUDE.md](CLAUDE.md).
