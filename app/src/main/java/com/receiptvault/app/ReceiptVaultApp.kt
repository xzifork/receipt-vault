package com.receiptvault.app

import android.app.Application

/**
 * Application 入口。手动依赖注入：所有长生命周期对象都放在 [container] 里，
 * 不使用 Hilt/Dagger。
 */
class ReceiptVaultApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
