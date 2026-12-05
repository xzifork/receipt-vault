package com.receiptvault.app.testutil

import com.receiptvault.app.AppContainer
import com.receiptvault.app.ReceiptVaultApp
import com.receiptvault.app.data.GallerySaver

/**
 * The real app, except that Save to gallery writes to [FakeMediaStore] (install it in the test, before saving) and the
 * free space is unknown. Use with `@Config(application = GalleryTestApp::class)`.
 */
class GalleryTestApp : ReceiptVaultApp() {
    override fun createContainer(): AppContainer = AppContainer(
        this,
        gallerySaver = GallerySaver(contentResolver, { FakeMediaStore.COLLECTION }, { null }, GallerySaver.relativePathFor(this)),
    )
}
