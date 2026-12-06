package com.receiptvault.app

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/**
 * docs/CONSTRAINTS.md, rules 2 and 4: thumbnails are decoded into memory only. The app's image loader has no disk
 * cache, so no file derived from a receipt's images is written that a permanent delete would have to find.
 */
@RunWith(AndroidJUnit4::class)
class ImageLoaderDiskCacheTest {

    @Test
    fun theImageLoaderHasNoDiskCache() {
        val app = ApplicationProvider.getApplicationContext<ReceiptVaultApp>()
        assertNull(app.newImageLoader(app).diskCache)
    }
}
