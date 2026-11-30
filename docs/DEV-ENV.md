# Cloud development environment

Notes for building and testing in a Claude Code cloud session.

## Android SDK

The Android SDK is not in the image; install it to `/opt/android-sdk` (requires access to `dl.google.com`):

```bash
export ANDROID_HOME=/opt/android-sdk
mkdir -p $ANDROID_HOME/cmdline-tools && cd /tmp
curl -sSLo clt.zip https://dl.google.com/android/repository/commandlinetools-linux-16111833_latest.zip
unzip -qo clt.zip -d $ANDROID_HOME/cmdline-tools && mv $ANDROID_HOME/cmdline-tools/cmdline-tools $ANDROID_HOME/cmdline-tools/latest
$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager "platforms;android-37.2" "build-tools;37.0.0"
echo "sdk.dir=/opt/android-sdk" > local.properties   # run from the repository root
```

If the SDK cannot be installed, rely on GitHub Actions results and confirm CI is green.

## Gradle tips

- Maven Central is occasionally rate-limited by the proxy (HTTP 429). Retry with `--max-workers=2`. On a fresh container (empty dependency cache) it can take several retries about a minute apart; each attempt downloads more before hitting the limit, so keep retrying rather than concluding the setup is broken (seen in the step-④b session, 2026-11-29).
- After a failed download (for example HTTP 429), the configuration cache can replay the same failure on every later run without retrying the download. Delete `.gradle/configuration-cache/` (or run once with `--no-configuration-cache`) before retrying.
- After deleting `app/build/outputs/roborazzi/`, the screenshots are only regenerated if the tests actually run. When Gradle considers the tests up to date, force them with `--rerun`, e.g. `./gradlew :app:testDebugUnitTest --rerun`.
