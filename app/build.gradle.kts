import java.io.StringReader
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // Applied like the Compose plugin (AGP built-in Kotlin); never add org.jetbrains.kotlin.android.
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// Fixed signing key for CI APKs and releases.
// Android only installs an update over an app signed with the same key; a different key forces an
// uninstall, which deletes all receipts. CI therefore signs every APK with one fixed key that it
// receives from GitHub Secrets through these three environment variables. The key itself is never
// committed. Local builds and tests do not set them and fall back to the committed, public
// app/debug.keystore. Blank values count as unset, because GitHub Actions expands a missing secret
// to an empty string; CI then fails its certificate check instead of publishing a debug-signed APK.
// providers.environmentVariable keeps this configuration-cache compatible: Gradle records the
// variables as configuration inputs and reconfigures the build when they change.
fun nonBlankEnv(name: String): String? =
    providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }

val ciKeystoreFile = nonBlankEnv("SIGNING_KEYSTORE_FILE")
val ciKeyAlias = nonBlankEnv("SIGNING_KEY_ALIAS")
val ciPassword = nonBlankEnv("SIGNING_PASSWORD")
val useCiSigningKey = ciKeystoreFile != null && ciKeyAlias != null && ciPassword != null

// App version.
// Debug app: android-ci.yml passes the GitHub run number and the short commit SHA through VERSION_RUN_NUMBER and
// VERSION_COMMIT_SHA: versionCode = run number, so every CI APK installs as an update over the previous one, and
// versionName = "run<N>-<sha7>", so the phone's app info identifies the exact build. Local builds: 1 and "dev".
// Release app: versionCode comes from app/release.properties, which scripts/prepare-release.sh raises by 1 for each
// release; versionName is the release tag without the "v" (tag v0.1.0 -> "0.1.0"), passed by release.yml through
// VERSION_RELEASE_TAG. Release builds without a tag (local builds, android-ci.yml's build check) get "dev".
val versionRunNumber = nonBlankEnv("VERSION_RUN_NUMBER")
val versionCommitSha = nonBlankEnv("VERSION_COMMIT_SHA")
val versionReleaseTag = nonBlankEnv("VERSION_RELEASE_TAG")
if ((versionRunNumber == null) != (versionCommitSha == null)) {
    throw GradleException("Set both VERSION_RUN_NUMBER and VERSION_COMMIT_SHA, or neither")
}
// 2100000000 is Google Play's upper limit for versionCode.
fun parseVersionCode(value: String, source: String): Int =
    value.trim().toIntOrNull()?.takeIf { it in 1..2_100_000_000 }
        ?: throw GradleException("$source must be a positive integer, got '$value'")
val ciVersionCode: Int? = versionRunNumber?.let { parseVersionCode(it, "VERSION_RUN_NUMBER") }
if (versionCommitSha != null && !versionCommitSha.matches(Regex("[0-9a-f]{7}"))) {
    throw GradleException("VERSION_COMMIT_SHA must be 7 lowercase hex characters, got '$versionCommitSha'")
}
val debugVersionCode: Int = ciVersionCode ?: 1
val debugVersionName: String = ciVersionCode?.let { "run$it-$versionCommitSha" } ?: "dev"

val releaseVersionName: String = versionReleaseTag?.let { tag ->
    Regex("v([0-9]+\\.[0-9]+\\.[0-9]+)").matchEntire(tag)?.groupValues?.get(1)
        ?: throw GradleException("VERSION_RELEASE_TAG must look like v<major>.<minor>.<patch>, got '$tag'")
} ?: "dev"
val releaseVersionCode: Int = run {
    val text = providers.fileContents(layout.projectDirectory.file("release.properties")).asText.orNull
        ?: throw GradleException("app/release.properties is missing")
    val properties = Properties().apply { load(StringReader(text)) }
    val value = properties.getProperty("versionCode")
        ?: throw GradleException("app/release.properties has no versionCode")
    parseVersionCode(value, "versionCode in app/release.properties")
}

android {
    namespace = "com.receiptvault.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.receiptvault.app"
        minSdk = 30
        targetSdk = 37
        // The debug app's version; the release app's is set in androidComponents below.
        versionCode = debugVersionCode
        versionName = debugVersionName
    }

    signingConfigs {
        // Committed debug key (public, not a secret) for local builds and tests, so they work
        // without access to the CI key. Not used for the APKs that CI publishes.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        // Fixed CI key from GitHub Secrets (see the comment at the top of this file).
        if (useCiSigningKey) {
            create("ci") {
                storeFile = file(ciKeystoreFile!!)
                storeType = "pkcs12"
                // One password for both: a PKCS12 keystore protects the store and the key with the
                // same password (keytool ignores a separate key password for PKCS12).
                storePassword = ciPassword
                keyAlias = ciKeyAlias
                keyPassword = ciPassword
            }
        }
    }

    buildTypes {
        // Both build types are signed with the same key: the fixed CI key when CI provides it, otherwise the
        // committed debug key (local builds and tests).
        // Debug builds are a separate app ("Receipt Vault Debug", com.receiptvault.app.debug), so test builds never
        // replace the real app or touch its receipts (owner decision, 2026-12-05). Its launcher label comes from
        // src/debug/res/values/strings.xml.
        debug {
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName(if (useCiSigningKey) "ci" else "debug")
        }
        // The real app (com.receiptvault.app). Releases are built from this build type, without R8, by
        // .github/workflows/release.yml (owner decisions, 2026-12-05).
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (useCiSigningKey) "ci" else "debug")
        }
    }

    // Two builds of the same app (same id, signing key and versionCode, so either installs over the other and keeps the
    // receipts), which differ only in where text recognition's model comes from (docs/plans/step-5-background-ocr.md):
    // - standard: the model Google Play services keeps and updates (downloaded once by Play services; the APK hardly
    //   grows). The owner's build.
    // - noGooglePlay: the model is bundled, for phones without Google Play services; arm64-v8a only (about 13 MB more).
    flavorDimensions += "ocr"
    productFlavors {
        create("standard") {
            dimension = "ocr"
        }
        create("noGooglePlay") {
            dimension = "ocr"
            ndk {
                abiFilters += "arm64-v8a"
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    sourceSets {
        // Room's MigrationTestHelper reads the exported schemas from assets. Robolectric unit tests only see the
        // debug variant's merged assets (a unit-test-only assets directory is not packaged for them), so the
        // committed schemas are added to the debug assets. They are a few KB of table definitions with no user
        // data; release builds do not include them.
        getByName("debug") {
            assets.directories.add("$projectDir/schemas")
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("robolectric.graphicsMode", "NATIVE")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                // ReleaseScriptsTest runs the release scripts, so changing one reruns the unit tests.
                it.inputs.dir(layout.projectDirectory.dir("../scripts"))
                    .withPropertyName("releaseScripts")
                    .withPathSensitivity(PathSensitivity.RELATIVE)
            }
        }
    }
}

// The release app's version (see "App version" above). A build type cannot set versionCode or versionName, so the
// release variant's output gets them here.
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.outputs.forEach { output ->
            output.versionCode.set(releaseVersionCode)
            output.versionName.set(releaseVersionName)
        }
    }
}

// Room exports every schema version as JSON into app/schemas/, which is committed, so CI can check that a released schema version never changes (docs/CONSTRAINTS.md, rule 8).
room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.mlkit.document.scanner)
    // Text recognition's API, in both builds; the build without Google Play services adds the bundled model.
    implementation(libs.mlkit.text.recognition.play.services)
    "noGooglePlayImplementation"(libs.mlkit.text.recognition.bundled)
    implementation(libs.androidx.work.runtime)
    // Only coil-compose: never add coil-network-*, which needs the INTERNET permission.
    implementation(libs.coil.compose)
    // Reads an imported photo's capture time (EXIF); already a runtime dependency of Coil.
    implementation(libs.androidx.exifinterface)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.androidx.room.testing)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.work.testing)
}
