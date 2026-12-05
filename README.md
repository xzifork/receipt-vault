# Receipt Vault

A fully offline Android receipt vault: scan or import receipt photos and keep the images on the phone, in app-private storage; a copy goes to the gallery only when you ask for one. Receipts can be exported to a ZIP file and imported back. Later versions add on-device text recognition, automatic extraction of merchant, date and total, and search.

- No network access (the app requests no network permission), no account, no cloud sync
- Requires Android 11 (API 30) or later
- Progress: see the [roadmap](docs/ROADMAP.md)

## Download and install

Releases are published on this repository's **Releases** page as `ReceiptVault-<version>.apk`. Open the file on the phone to install it; the first time, allow the browser to "install unknown apps". Every release is signed with the same key, so a newer release installs over the older one and keeps your receipts. If Android ever refuses to install a release over the existing app, do not uninstall (that deletes all receipts); report it instead.

## Test builds

Every pull request and every merge to `main` is built by GitHub Actions into the test app "Receipt Vault Debug": a separate app next to Receipt Vault, with its own receipts and its own gallery album ("Receipt Vault Debug"). To install one, open the latest green **Android CI** run in the **Actions** tab and tap the artifact `ReceiptVault-debug-runN-xxxxxxx.apk` (the APK itself, not a zip). The `screenshots-…` artifact on the same page holds the screenshot tests' images (zip). Artifacts are kept for 30 days.

## Development

```bash
./gradlew assembleDebug assembleRelease testDebugUnitTest
```

Local builds are signed with the public debug key and cannot update an app installed from GitHub, so never uninstall the phone's copy to install a local build.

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
