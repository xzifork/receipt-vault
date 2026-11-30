package com.receiptvault.app.testutil

import androidx.core.content.FileProvider

/**
 * Drops the share roots [FileProvider] caches per authority in a static map for the life of a process. On a phone
 * that is one process with one data directory; Robolectric gives every test a new data directory in the same JVM, so
 * a test that shares must clear the cache first (before the provider is created or a URI is built), or the roots of an
 * earlier test's directory are used.
 */
fun clearFileProviderRootCache() {
    val field = FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }
    val cache = field.get(null) as MutableMap<*, *>
    synchronized(cache) { cache.clear() }
}
