package com.receiptvault.app

import android.content.Context

/**
 * Manual dependency injection container. Singletons such as the Room database,
 * repositories and file storage will be created here; ViewModels get their
 * dependencies from it via ViewModelProvider.Factory.
 *
 * The skeleton has no dependencies yet.
 */
class AppContainer(
    @Suppress("unused") private val appContext: Context,
)
