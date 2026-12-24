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

JDK 21 is required (CI uses 21; bytecode target 17).

If the SDK cannot be installed, rely on GitHub Actions results and confirm CI is green.

## Gradle tips

- Maven Central is occasionally rate-limited by the proxy (HTTP 429). Retry with `--max-workers=2`. On a fresh container (empty dependency cache) it can take several retries about a minute apart; each attempt downloads more before hitting the limit, so keep retrying rather than concluding the setup is broken.
- If Maven Central keeps answering 429 (check with `curl -sSI <artifact URL>`: a long `retry-after`, e.g. 74806 s ≈ 21 h, means retrying is pointless), use Google's Maven Central mirror for this container only (owner decision, 2026-11-30). Create `~/.gradle/init.d/central-mirror.gradle` (outside the repository; never commit it, and CI keeps using Maven Central) with the content below, clear the configuration cache (below), and build again. The mirror serves the same artifacts; the project's own repositories still follow it unchanged.

  ```groovy
  def mirror = { repos ->
      repos.maven {
          name = "CentralGcsMirror"
          url = "https://maven-central.storage-download.googleapis.com/maven2/"
          content {
              excludeGroupByRegex("androidx.*")
              excludeGroupByRegex("com\\.android.*")
          }
      }
  }
  beforeSettings { settings ->
      mirror(settings.pluginManagement.repositories)
      mirror(settings.dependencyResolutionManagement.repositories)
  }
  ```
- After a failed download (for example HTTP 429), the configuration cache can replay the same failure on every later run without retrying the download. Delete `.gradle/configuration-cache/` (or run once with `--no-configuration-cache`) before retrying.
- After deleting `app/build/outputs/roborazzi/`, the screenshots are only regenerated if the tests actually run. When Gradle considers the tests up to date, force them with `--rerun`, e.g. `./gradlew :app:testStandardDebugUnitTest --rerun`.

## Testing how receipts are read

`lab/` holds the text ML Kit reads from 2,037 public receipt photos, most of them with the right answers, and scripts that score the rules on it in about a minute (`lab/README.md`, also with what was already tried). `gh workflow run lab.yml --ref <branch>` reads the photos again; needed only when a change comes before the rules.
