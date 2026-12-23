package com.receiptvault.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.receiptvault.app.data.ReceiptShareProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser

/**
 * Guards docs/CONSTRAINTS.md, rule 1: the app requests no network permission.
 * Robolectric reads the merged manifest, so permissions and components added by libraries are caught too.
 */
@RunWith(AndroidJUnit4::class)
class ManifestPermissionsTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun requestedPermissions(): List<String> {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        return info.requestedPermissions?.toList().orEmpty()
    }

    /**
     * Allowlist instead of a blocklist: any permission a future library adds fails this test and gets a
     * conscious review. androidx.core adds the only allowed one (a signature permission private to this app,
     * used for non-exported dynamic broadcast receivers).
     */
    @Test
    fun requestsOnlyAllowlistedPermissions() {
        val allowed = setOf("${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        val unexpected = requestedPermissions().filterNot { it in allowed }
        assertTrue(
            "The app may only request $allowed (fully offline, no runtime permissions). " +
                "Unexpected permissions: $unexpected",
            unexpected.isEmpty(),
        )
    }

    /**
     * The document scanner's dependencies register Google's telemetry upload backend ("cct"). The app manifest
     * removes that registration, so telemetry events are dropped before anything is stored or scheduled.
     */
    @Test
    fun telemetryUploadBackendIsNotRegistered() {
        val service = ComponentName(
            context.packageName,
            "com.google.android.datatransport.runtime.backends.TransportBackendDiscovery",
        )
        val metaData = context.packageManager.getServiceInfo(service, PackageManager.GET_META_DATA).metaData
        val backends = metaData?.keySet().orEmpty().filter { it.startsWith("backend:") }
        assertTrue("Telemetry backends must not be registered, found: $backends", backends.isEmpty())
    }

    /**
     * Save to gallery adds the app's own images without a permission (Android 10+): the app asks for no storage, media
     * or media-location permission, and no network permission.
     */
    @Test
    fun requestsNoStorageMediaLocationOrNetworkPermission() {
        val forbidden = setOf(
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.READ_MEDIA_IMAGES",
            "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
            "android.permission.ACCESS_MEDIA_LOCATION",
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
        )
        val requested = requestedPermissions().toSet()
        assertTrue("Forbidden permissions requested: ${requested intersect forbidden}", (requested intersect forbidden).isEmpty())
    }

    /**
     * Background text recognition runs through WorkManager without the permissions its manifest adds: no wake lock, no
     * start after a restart, no foreground service (docs/CONSTRAINTS.md, rules 1 and 2). This test runs for both builds
     * (the standard one and the one without Google Play services).
     */
    @Test
    fun requestsNoWakeLockBootOrForegroundServicePermission() {
        val forbidden = setOf(
            "android.permission.WAKE_LOCK",
            "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.FOREGROUND_SERVICE",
        )
        val requested = requestedPermissions().toSet()
        assertTrue("Forbidden permissions requested: ${requested intersect forbidden}", (requested intersect forbidden).isEmpty())
    }

    /**
     * The share provider: our own class, authority `<packageName>.share`, not exported, granting per-URI permissions
     * only, with exactly one root, `files-path` `receipts/`. No other provider of the app has that authority.
     */
    @Test
    fun shareProvider_isOurs_notExported_withOneReceiptsRoot() {
        val authority = "${context.packageName}.share"
        val pm = context.packageManager
        val info = pm.resolveContentProvider(authority, PackageManager.GET_META_DATA)!!
        assertEquals(ReceiptShareProvider::class.java.name, info.name)
        assertEquals(authority, info.authority)
        assertEquals(context.packageName, info.packageName)
        assertFalse(info.exported)
        assertTrue(info.grantUriPermissions)
        assertEquals(null, info.uriPermissionPatterns)

        val providers = pm.getPackageInfo(context.packageName, PackageManager.GET_PROVIDERS).providers.orEmpty()
        assertEquals(1, providers.count { authority in it.authority.split(';') })

        val paths = info.metaData.getInt("android.support.FILE_PROVIDER_PATHS")
        val roots = mutableListOf<List<String?>>()
        context.resources.getXml(paths).use { parser ->
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG && parser.name != "paths") {
                    roots += listOf(parser.name, parser.getAttributeValue(null, "name"), parser.getAttributeValue(null, "path"))
                }
            }
        }
        assertEquals(listOf(listOf("files-path", "receipts", "receipts/")), roots)
    }

    /**
     * Unit tests run against the debug build, which is a separate app with its own id and launcher label (owner
     * decision, 2026-12-05). The release APK's id (`com.receiptvault.app`) and label ("Receipt Vault") are checked
     * on the APK itself by the release workflow (`release.yml`, "Verify APK id, version and label").
     */
    @Test
    fun applicationIdAndName() {
        assertEquals("com.receiptvault.app.debug", context.packageName)
        assertEquals("Receipt Vault Debug", context.getString(R.string.app_name))
        assertEquals("Receipt Vault Debug", context.applicationInfo.loadLabel(context.packageManager).toString())
    }

    /**
     * The debug app's launcher icon is the release icon with an orange "DEV" label (owner decision, 2026-12-05): the
     * background stays the release teal and only the foreground is overridden in `src/debug/res`. The release
     * foreground is read from `src/main/res`, so this fails if the debug override is dropped.
     */
    @Test
    fun debugLauncherIconIsReleaseIconWithDevLabel() {
        assertEquals(0xFF0B6B70.toInt(), context.getColor(R.color.ic_launcher_background))
        val parser = context.resources.getXml(R.drawable.ic_launcher_foreground)
        var debugPaths = 0
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG && parser.name == "path") debugPaths++
        }
        val releaseForeground = java.io.File("src/main/res/drawable/ic_launcher_foreground.xml").readText()
        val releasePaths = Regex("<path").findAll(releaseForeground).count()
        assertEquals("release foreground: receipt and lines", 2, releasePaths)
        assertEquals("debug foreground: release paths plus ring, pill and DEV", releasePaths + 3, debugPaths)
    }
}
