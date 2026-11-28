package com.receiptvault.app

import android.app.Application
import android.os.Process
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import kotlinx.coroutines.Job

/**
 * Application entry point. Manual dependency injection: all long-lived objects
 * live in [container]; no Hilt/Dagger.
 *
 * Open only so that tests can prepare files before the container is created, build the container with test seams,
 * and replace [endProcess].
 */
open class ReceiptVaultApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    /** The start-up work ([AppContainer.openDatabase]): open, finish interrupted deletes, purge. Tests join it. */
    internal var startupJob: Job? = null
        private set

    override fun onCreate() {
        super.onCreate()
        container = createContainer()
        startupJob = container.openDatabase()
    }

    /** The app's container; replaced only by tests. */
    protected open fun createContainer(): AppContainer = AppContainer(this)

    /**
     * Ends the app's process, after "Close Receipt Vault" on the backup-failed screen finished the task. A failed
     * safety copy is final for the process, so only a new process tries again (docs/plans/step-3c-trash.md,
     * section 3.5). Safe there: the database was never opened and every write path refuses. Replaced only by tests.
     */
    open fun endProcess() {
        Process.killProcess(Process.myPid())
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
