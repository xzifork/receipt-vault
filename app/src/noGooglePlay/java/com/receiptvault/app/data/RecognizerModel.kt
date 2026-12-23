package com.receiptvault.app.data

import android.content.Context
import com.google.android.gms.common.api.OptionalModuleApi

/**
 * Build without Google Play services: the text recognition model is bundled in the APK, so it is always there and
 * nothing is requested.
 */
class RecognizerModel {

    /** Always ready to read: the model is part of the app. */
    suspend fun ensureAvailable(): ReadingState = ReadingState.READING

    companion object {
        /** The same signature as the standard build's; nothing of it is used. */
        @Suppress("UNUSED_PARAMETER")
        fun create(context: Context, api: () -> OptionalModuleApi, onInstalled: () -> Unit): RecognizerModel = RecognizerModel()
    }
}
