package com.receiptvault.app.ui

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import com.receiptvault.app.data.ReceiptFiles
import java.io.File
import java.io.IOException
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async

/**
 * A Compose snapshot state (so the UI reads and writes it synchronously) whose every value is also kept in [this] under
 * [key], so it survives rotation and process death; [initial] when nothing is saved yet.
 */
internal fun <T> SavedStateHandle.savedState(key: String, initial: T): ReadWriteProperty<Any?, T> =
    object : ReadWriteProperty<Any?, T> {
        private var state by mutableStateOf(get<T>(key) ?: initial)

        override fun getValue(thisRef: Any?, property: KProperty<*>): T = state

        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            state = value
            this@savedState[key] = value
        }
    }

/**
 * Runs [block] in [writeScope] (the application scope), so leaving the screen never cancels the write, and waits for it
 * here. Returns its result, or null if it failed (logged under [tag] with [failureMessage]). If the caller is cancelled
 * meanwhile, the outcome is dropped. [afterSuccess] then runs with the result in the same application-scope block; it is
 * outside [block]'s failure handling, so a failure in it is only logged and never turns a successful write into a
 * failed one.
 */
internal suspend fun <T : Any> runInWriteScope(
    writeScope: CoroutineScope,
    tag: String,
    failureMessage: String,
    afterSuccess: suspend (T) -> Unit = {},
    block: suspend () -> T,
): T? =
    writeScope.async {
        val result = try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(tag, failureMessage, e)
            null
        }
        if (result != null) {
            try {
                afterSuccess(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(tag, "A callback after a successful write failed", e)
            }
        }
        result
    }.await()

/**
 * The stored path of page [fileName] of receipt [uuid] if its stored name is valid (whether or not the file exists);
 * otherwise null, logged under [tag] naming the receipt as [logId] (the identifier the caller's other logs use). A path that cannot be resolved (canonicalFile can fail on a broken filesystem) is
 * a page that cannot be shown, not a failed database.
 */
internal fun ReceiptFiles.pageFileOrNull(uuid: String, fileName: String, tag: String, logId: Long): File? =
    try {
        pageFile(uuid, fileName)
    } catch (e: IllegalArgumentException) {
        Log.w(tag, "Invalid page file name in receipt $logId", e)
        null
    } catch (e: IOException) {
        Log.w(tag, "Could not resolve a page file of receipt $logId", e)
        null
    }
