package com.receiptvault.app

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader

/**
 * Application entry point. Manual dependency injection: all long-lived objects
 * live in [container]; no Hilt/Dagger.
 *
 * Open only so that tests can prepare files before the container is created.
 */
open class ReceiptVaultApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.openDatabase()
    }

    /**
     * Coil decodes thumbnails from the image files into memory only. Its disk cache is turned off, so no derived
     * image files are ever written (hard constraints 2 and 6).
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .diskCache(null)
            .build()
}
