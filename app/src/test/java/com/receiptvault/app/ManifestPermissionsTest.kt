package com.receiptvault.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Guards the hard constraint that the app is fully offline.
 * Robolectric reads the merged manifest, so permissions added by libraries are caught too.
 */
@RunWith(AndroidJUnit4::class)
class ManifestPermissionsTest {

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun requestedPermissions(): List<String> {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        return info.requestedPermissions?.toList().orEmpty()
    }

    @Test
    fun doesNotRequestInternet() {
        assertFalse(
            "INTERNET permission is not allowed. Requested permissions: ${requestedPermissions()}",
            Manifest.permission.INTERNET in requestedPermissions(),
        )
        assertFalse(Manifest.permission.ACCESS_NETWORK_STATE in requestedPermissions())
    }

    @Test
    fun applicationIdAndName() {
        assertEquals("com.receiptvault.app", context.packageName)
        assertEquals("Receipt Vault", context.getString(R.string.app_name))
    }
}
