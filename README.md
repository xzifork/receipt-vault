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

## License

Receipt Vault is licensed under the GNU General Public License, version 3 or (at your option) any later version (`GPL-3.0-or-later`), with an additional permission under GPLv3 section 7 for the Google ML Kit and Google Play services libraries it uses. The full license text is in [LICENSE](LICENSE).

```text
Copyright (C) 2026 The Receipt Vault authors

This program is free software; you can redistribute it and/or modify it
under the terms of the GNU General Public License as published by the Free
Software Foundation; either version 3 of the License, or (at your option)
any later version.

This program is distributed in the hope that it will be useful, but
WITHOUT ANY WARRANTY; without even the implied warranty of MERCHANTABILITY
or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
for more details.

You should have received a copy of the GNU General Public License along
with this program; if not, see <https://www.gnu.org/licenses>.

Additional permission under GNU GPL version 3 section 7

If you modify this Program, or any covered work, by linking or combining
it with the Google ML Kit and Google Play services libraries (the
artifacts in the Maven groups com.google.mlkit, com.google.android.gms
and com.google.android.odml, such as
com.google.android.gms:play-services-mlkit-document-scanner,
com.google.mlkit:common, com.google.android.gms:play-services-base,
com.google.android.gms:play-services-basement,
com.google.android.gms:play-services-tasks and
com.google.mlkit:text-recognition, and any library they depend on that
is covered by the same terms), or modified versions of those libraries,
containing parts covered by the terms of the ML Kit Terms of Service or
the Android Software Development Kit License, the licensors of this
Program grant you additional permission to convey the resulting work.
```
