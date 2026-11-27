plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.roborazzi)
}

// Fixed signing key for CI APKs (roadmap step 1b).
// Android only installs an update over an app signed with the same key; a different key forces an
// uninstall, which deletes all receipts. CI therefore signs every APK with one fixed key that it
// receives from GitHub Secrets through these three environment variables. The key itself is never
// committed. Local builds and tests do not set them and fall back to the committed, public
// app/debug.keystore. Blank values count as unset, because GitHub Actions expands a missing secret
// to an empty string; CI then fails its certificate check instead of publishing a debug-signed APK.
// providers.environmentVariable keeps this configuration-cache compatible: Gradle records the
// variables as configuration inputs and reconfigures the build when they change.
fun signingEnv(name: String): String? =
    providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }

val ciKeystoreFile = signingEnv("SIGNING_KEYSTORE_FILE")
val ciKeyAlias = signingEnv("SIGNING_KEY_ALIAS")
val ciPassword = signingEnv("SIGNING_PASSWORD")
val useCiSigningKey = ciKeystoreFile != null && ciKeyAlias != null && ciPassword != null

android {
    namespace = "com.receiptvault.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.receiptvault.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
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
        // CI APKs stay debug builds (debuggable test builds are fine for this personal app);
        // only the signing key differs between CI and local builds.
        debug {
            signingConfig = signingConfigs.getByName(if (useCiSigningKey) "ci" else "debug")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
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

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
}
