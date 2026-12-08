package com.receiptvault.app

import android.app.Application
import android.os.Process
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader

/**
 * Application entry point. Manual dependency injection: all long-lived objects
 * live in [container]; no Hilt/Dagger.
 *
 * Creating the application only creates the container (which wipes `staging/`); it does not open the database. The
 * start-up work ([AppContainer.openDatabase]: the safety copy and upgrade, opening, finishing interrupted deletes, the
 * 30-day purge) starts when [MainActivity] is first created in this process. A process that another app starts in the
 * background to read a shared image ([com.receiptvault.app.data.ReceiptShareProvider]) therefore only serves the image
 * and runs no irreversible work while nobody is looking (owner decision). The same holds for a process Android starts
 * for leftover text recognition work ([com.receiptvault.app.data.RecognitionWorker]): it reads nothing there.
 *
 * Open only so that tests can prepare files before the container is created, build the container with test seams,
 * and replace [endProcess].
 */
open class ReceiptVaultApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = createContainer()
    }

    /** The app's container; replaced only by tests. */
    protected open fun createContainer(): AppContainer = AppContainer(this)

    /**
     * Ends the app's process, after "Close app" on the database-error screen finished the task. A failed safety copy is
     * final for the process, so only a new process tries again. Safe there: the database was never opened and every
     * write path refuses. Replaced only by tests.
     */
    open fun endProcess() {
        Process.killProcess(Process.myPid())
    }

    /**
     * Coil decodes thumbnails from the image files into memory only. Its disk cache is turned off, so no derived
     * image files are ever written (docs/CONSTRAINTS.md, rules 2 and 4).
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .diskCache(null)
            .build()
}
