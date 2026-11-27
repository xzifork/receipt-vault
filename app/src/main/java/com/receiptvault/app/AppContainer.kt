package com.receiptvault.app

import android.content.Context

/**
 * 手动依赖注入容器。以后在这里创建 Room 数据库、Repository、文件存储等单例，
 * ViewModel 通过 ViewModelProvider.Factory 从这里取依赖。
 *
 * 骨架阶段还没有任何依赖。
 */
class AppContainer(
    @Suppress("unused") private val appContext: Context,
)
