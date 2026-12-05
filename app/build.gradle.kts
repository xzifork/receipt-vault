plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    // Applied like the Compose plugin (AGP built-in Kotlin); never add org.jetbrains.kotlin.android.
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// Fixed signing key for CI APKs and releases (roadmap step 1b).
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

// App version (roadmap step 2; releases: docs/DECISIONS.md, "Versions and releases"). CI passes the GitHub run number
// and the short commit SHA through VERSION_RUN_NUMBER and VERSION_COMMIT_SHA: versionCode = run number, so every CI APK
// installs as an update over the previous one, and versionName = "<semantic>-run<N>-<sha7>", so the phone's app info
// identifies the exact build. A tag build (push of tag v<semantic>) also passes VERSION_RELEASE_TAG: its release APK
// gets versionName = exactly the semantic version, and its versionCode stays the run number, which the tag build shares
// with every other CI run because it runs in the same workflow. Local builds set none of them and get versionCode 1.
// The semantic part only changes on real releases.
val semanticVersion = "0.1.0"
val versionRunNumber = nonBlankEnv("VERSION_RUN_NUMBER")
val versionCommitSha = nonBlankEnv("VERSION_COMMIT_SHA")
val versionReleaseTag = nonBlankEnv("VERSION_RELEASE_TAG")
if ((versionRunNumber == null) != (versionCommitSha == null)) {
    throw GradleException("Set both VERSION_RUN_NUMBER and VERSION_COMMIT_SHA, or neither")
}
val ciVersionCode: Int? = versionRunNumber?.let { value ->
    // Google Play's upper limit for versionCode; a run number never gets close to it.
    value.toIntOrNull()?.takeIf { it in 1..2_100_000_000 }
        ?: throw GradleException("VERSION_RUN_NUMBER must be a positive integer, got '$value'")
}
if (versionCommitSha != null && !versionCommitSha.matches(Regex("[0-9a-f]{7}"))) {
    throw GradleException("VERSION_COMMIT_SHA must be 7 lowercase hex characters, got '$versionCommitSha'")
}
if (versionReleaseTag != null) {
    // A release needs the run number as its versionCode, or it could not be installed over the CI APKs.
    if (ciVersionCode == null) {
        throw GradleException("VERSION_RELEASE_TAG needs VERSION_RUN_NUMBER and VERSION_COMMIT_SHA")
    }
    if (versionReleaseTag != "v$semanticVersion") {
        throw GradleException(
            "Tag '$versionReleaseTag' does not match semanticVersion '$semanticVersion' in app/build.gradle.kts " +
                "(expected tag 'v$semanticVersion')",
        )
    }
}
// "-run<N>-<sha7>" on every CI APK except the release APK of a tag build; nothing on local builds.
val ciVersionSuffix: String? = ciVersionCode?.let { "-run$it-$versionCommitSha" }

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
        versionCode = ciVersionCode ?: 1
        versionName = semanticVersion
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
            ciVersionSuffix?.let { versionNameSuffix = it }
            signingConfig = signingConfigs.getByName(if (useCiSigningKey) "ci" else "debug")
        }
        // The real app (com.receiptvault.app, the id of the app already on the owner's phone, so a release installs
        // over it and keeps the receipts). Releases are built from this build type, without R8 (owner decision,
        // 2026-12-05).
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (versionReleaseTag == null) {
                ciVersionSuffix?.let { versionNameSuffix = it }
            }
            signingConfig = signingConfigs.getByName(if (useCiSigningKey) "ci" else "debug")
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
            }
        }
    }
}

// Room exports every schema version as JSON into app/schemas/, which is committed (hard constraint 8).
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
    // Only coil-compose: never add coil-network-*, which needs the INTERNET permission.
    implementation(libs.coil.compose)
    // Reads an imported photo's capture time (EXIF, step 3a); already a runtime dependency of Coil.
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
}
