package com.receiptvault.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Guards the hard constraint that the app is fully offline.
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

    @Test
    fun applicationIdAndName() {
        assertEquals("com.receiptvault.app", context.packageName)
        assertEquals("Receipt Vault", context.getString(R.string.app_name))
    }
}
