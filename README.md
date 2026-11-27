# Receipt Vault

A fully offline Android receipt vault: scan or import receipt photos and keep the images only on the phone (app-private storage, never in the gallery). Later versions add on-device text recognition, automatic extraction of merchant, date and total, search, and ZIP backups.

- No network access (the app requests no network permission), no account, no cloud sync
- Requires Android 11 (API 30) or later
- Progress: see the [roadmap](docs/ROADMAP.md)

## Download and install a test APK

Every pull request and every merge to `main` is built by GitHub Actions into a debug APK:

1. On your phone, sign in to GitHub in the browser and open this repository's **Actions** tab
2. Open the latest green ✅ **Android CI** run
3. Scroll down to **Artifacts** and tap `ReceiptVault-debug-runN-xxxxxxx.apk` (the APK itself, not a zip)
4. Open the downloaded file to install it; the first time, allow the browser to "install unknown apps"
5. Test builds are signed with a fixed key, so newer builds install over the old one and keep your data. One-time exception: before installing the first build signed with this key (roadmap step ①b), uninstall the old test build once, because it was signed with the old debug key. After that, if Android ever refuses to install a test build over the existing app, do not uninstall (that deletes all receipts); report it instead

The `screenshots-…` artifact on the same page contains the screenshots produced by the screenshot tests (zip), so you can preview the UI without installing.

> Artifacts are kept for 30 days.

## Development

```bash
./gradlew assembleDebug testDebugUnitTest
```

Local builds are signed with the public debug key and cannot update an app installed from CI, so never uninstall the phone's copy to install a local build.

Development rules and architecture constraints are in [CLAUDE.md](CLAUDE.md); the roadmap, decisions, ideas, step plans and cloud environment notes are in [docs/](docs/).
