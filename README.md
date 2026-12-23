# Receipt Vault

A fully offline Android receipt vault: scan or import receipt photos and keep the images on the phone, in app-private storage; a copy goes to the gallery only when you ask for one. The text is read on the phone: shop name, date and total are filled in by rules and can be corrected. Receipts and your corrections can be exported to a ZIP file and imported back. A later version adds search.

- No network access (the app requests no network permission), no account, no cloud sync
- Requires Android 11 (API 30) or later
- Progress: see the [roadmap](docs/ROADMAP.md)

## Download and install

Releases are published on this repository's **Releases** page as `ReceiptVault-<version>.apk`, and as `ReceiptVault-<version>-no-google-play.apk` for phones without Google Play services (64-bit ARM only; the text recognition model is in the APK). Either installs over the other. Open the file on the phone to install it; the first time, allow the browser to "install unknown apps". Every release is signed with the same key, so a newer release installs over the older one and keeps your receipts. If Android ever refuses to install a release over the existing app, do not uninstall (that deletes all receipts); report it instead.

## Test builds

Every pull request and every merge to `main` is built by GitHub Actions into the test app "Receipt Vault Debug": a separate app next to Receipt Vault, with its own receipts and its own gallery album ("Receipt Vault Debug"). To install one, open the latest green **Android CI** run in the **Actions** tab and tap the artifact `ReceiptVault-debug-runN-xxxxxxx.apk` (the APK itself, not a zip). The `screenshots-…` artifact on the same page holds the screenshot tests' images (zip). The APK is kept for 5 days, the screenshots for 30.

## Development

```bash
./gradlew assembleDebug assembleRelease testStandardDebugUnitTest testNoGooglePlayDebugUnitTest --tests '*ManifestPermissionsTest'
```

Local builds are signed with the public debug key and cannot update an app installed from GitHub, so never uninstall the phone's copy to install a local build.

Development rules are in [CLAUDE.md](CLAUDE.md), and the procedures for plans, reviews, pull requests and releases with the agent roles that run them in [.claude/](.claude/); the constraints every code change keeps, the roadmap, decisions, ideas, step plans and cloud environment notes are in [docs/](docs/).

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

### Dependency licenses

Every library in the APKs (release and debug runtime classpaths of both builds), from the POMs of the resolved artifacts:

| Dependencies (direct and transitive) | License | GPLv3 |
|---|---|---|
| AndroidX: core, activity, lifecycle, Compose (ui, foundation, material3, ui-tooling, ui-test-manifest, …), Navigation 3, navigationevent, Room runtime, SQLite, exifinterface, savedstate, WorkManager (`work-runtime`) and other transitive `androidx.*` | Apache-2.0 | compatible |
| Kotlin stdlib, kotlinx-coroutines, kotlinx-serialization-core, `org.jetbrains:annotations`, `org.jetbrains.compose.*` / `org.jetbrains.androidx.*` (via Coil) | Apache-2.0 | compatible |
| Coil (`io.coil-kt.coil3:*`), Okio, accompanist-drawablepainter, guava `listenablefuture`, `javax.inject`, JSpecify | Apache-2.0 | compatible |
| `com.google.android.datatransport:*`, `com.google.firebase:firebase-components`, `-encoders`, `-encoders-json`, `-annotations` (via the document scanner) | Apache-2.0 | compatible |
| `com.google.android.gms:play-services-mlkit-document-scanner`, `-mlkit-text-recognition`, `-mlkit-text-recognition-common`, `com.google.mlkit:common`, `vision-common`, `vision-interfaces`; in the build without Google Play services also `com.google.mlkit:text-recognition`, `text-recognition-bundled-common` | ML Kit Terms of Service (non-free) | covered by the additional permission |
| `com.google.android.gms:play-services-base`, `-basement`, `-tasks`, `com.google.android.odml:image` | Android Software Development Kit License (non-free) | covered by the additional permission |

Build-time and test-only dependencies (Room compiler via KSP, the Gradle plugins, JUnit, Robolectric, Roborazzi, room-testing, work-testing, kotlinx-coroutines-test, androidx.test) do not end up in the APK and need no check.
