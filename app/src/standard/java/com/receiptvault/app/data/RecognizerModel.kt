package com.receiptvault.app.data

import android.content.Context
import android.util.Log
import com.google.android.gms.common.api.OptionalModuleApi
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Standard build: text recognition uses the model Google Play services keeps and updates. Play services downloads it
 * once (the phone needs internet once; the app itself stays offline). When it is missing, this requests the download
 * from Play services (an urgent install) and, once it finishes, [onInstalled] starts a new run; until then the pages stay
 * pending. A new request is made only after the previous one ended without the model.
 *
 * @param isAvailable whether the model is on the phone.
 * @param requestInstall starts the download and calls back with whether the model is now installed.
 */
class RecognizerModel(
    private val isAvailable: suspend () -> Boolean,
    private val requestInstall: (onFinished: (installed: Boolean) -> Unit) -> Unit,
    private val onInstalled: () -> Unit,
) {
    private val requested = AtomicBoolean(false)

    /** True when the model is on the phone; otherwise requests it (unless a request is under way) and returns false. */
    suspend fun ensureAvailable(): Boolean {
        if (isAvailable()) return true
        if (requested.compareAndSet(false, true)) {
            Log.i(TAG, "The text recognition model is missing; requesting it from Google Play services")
            try {
                requestInstall { installed ->
                    requested.set(false)
                    if (installed) onInstalled() else Log.w(TAG, "The model download did not finish")
                }
            } catch (e: Exception) {
                requested.set(false)
                Log.w(TAG, "Could not request the text recognition model", e)
            }
        }
        return false
    }

    companion object {
        private const val TAG = "RecognizerModel"

        /** Through Google Play services' module install API, for [api] (the recognizer client, created on first use). */
        fun create(context: Context, api: () -> OptionalModuleApi, onInstalled: () -> Unit): RecognizerModel {
            // Created on first use: a Play services client starts a thread, which a process that only starts never needs.
            val modules by lazy { ModuleInstall.getClient(context.applicationContext) }
            return RecognizerModel(
                isAvailable = {
                    suspendCancellableCoroutine { continuation ->
                        modules.areModulesAvailable(api())
                            .addOnSuccessListener { continuation.resume(it.areModulesAvailable()) }
                            .addOnFailureListener { continuation.resumeWithException(it) }
                    }
                },
                requestInstall = { onFinished ->
                    val listener = object : InstallStatusListener {
                        override fun onInstallStatusUpdated(update: ModuleInstallStatusUpdate) {
                            val state = update.installState
                            if (state == ModuleInstallStatusUpdate.InstallState.STATE_COMPLETED ||
                                state == ModuleInstallStatusUpdate.InstallState.STATE_FAILED ||
                                state == ModuleInstallStatusUpdate.InstallState.STATE_CANCELED
                            ) {
                                modules.unregisterListener(this)
                                onFinished(state == ModuleInstallStatusUpdate.InstallState.STATE_COMPLETED)
                            }
                        }
                    }
                    val request = ModuleInstallRequest.newBuilder().addApi(api()).setListener(listener).build()
                    modules.installModules(request)
                        .addOnSuccessListener { response ->
                            if (response.areModulesAlreadyInstalled()) {
                                modules.unregisterListener(listener)
                                onFinished(true)
                            }
                        }
                        .addOnFailureListener {
                            modules.unregisterListener(listener)
                            onFinished(false)
                        }
                },
                onInstalled = onInstalled,
            )
        }
    }
}
