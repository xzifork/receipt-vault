package com.receiptvault.app.testutil

import com.receiptvault.app.AppContainer
import com.receiptvault.app.ReceiptVaultApp

/**
 * The real app, except that backup documents (what Android's save and open screens would hand over) are files in a
 * temporary directory: [docs] maps `content://` URIs onto them. Use with `@Config(application = BackupTestApp::class)`.
 */
class BackupTestApp : ReceiptVaultApp() {
    val docs = TempDocuments()

    override fun createContainer(): AppContainer = AppContainer(this, archiveDocuments = docs.documents)
}
