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
 * 守护硬性约束：App 完全离线。
 * Robolectric 读取的是合并后的清单，所以第三方库偷偷带进来的权限也会被发现。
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
            "不允许申请 INTERNET 权限，当前权限：${requestedPermissions()}",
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
