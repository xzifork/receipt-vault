package com.receiptvault.app.testutil

import com.receiptvault.app.AppContainer
import com.receiptvault.app.ReceiptVaultApp
import com.receiptvault.app.data.GallerySaver

/**
 * The real app with [BackupTestApp]'s file-backed backup documents and a gallery whose free space is 1 byte, so every
 * save to the gallery ends at once with "Not enough space" (nothing is inserted). Use with
 * `@Config(application = GalleryBackupTestApp::class)`.
 */
class GalleryBackupTestApp : ReceiptVaultApp() {
    val docs = TempDocuments()

    override fun createContainer(): AppContainer = AppContainer(
        this,
        archiveDocuments = docs.documents,
        gallerySaver = GallerySaver(contentResolver, { FakeMediaStore.COLLECTION }, { 1L }),
    )
}
