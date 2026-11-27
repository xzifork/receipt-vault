package com.receiptvault.app

import android.app.Application

/**
 * Application entry point. Manual dependency injection: all long-lived objects
 * live in [container]; no Hilt/Dagger.
 */
class ReceiptVaultApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
